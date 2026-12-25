/**
 * Thingory backup 插件 — blob 垃圾回收（src/plugins/backup/gc.ts）。
 *
 * 目标：防孤儿 blob 膨胀。候选口径（三条件同时满足才删）：
 *  1) 未被任何 items.cover_image_hash 引用——含软删行：LWW 有「软删后更新复活」语义
 *     （lww.ts resurrect），墓碑仍可能复活，故软删行的引用照常保护（保守，宁少删）；
 *  2) 判龄超过 7 天：createdAt（blobs_meta.created_at）优先，为 NULL 时回退 blob 文件
 *     mtime（W1.2 起 blobs 插件上传已写该列，旧行/导入行仍可能为 NULL），
 *     两者皆缺 → 保守保留；
 *  3) 文件仍存在于磁盘（文件缺失的行只清 meta 行，计 removed 不计 freedBytes）。
 *
 * 风险控制：删除前把候选清单落 data/gc-last-run.json 审计；支持 dryRun 预演（只出清单不删）。
 */
import fsp from 'node:fs/promises'
import path from 'node:path'
import type { Context } from 'cordis'
import { config } from '@thingory/shared'
import { dbOf } from './core'

/** 未引用 blob 的保护期：7 天 */
export const BLOB_GC_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000

/** 审计文件：{dataDir}/gc-last-run.json */
export function gcAuditFile(dataDir: string = config.dataDir): string {
  return path.resolve(process.cwd(), dataDir, 'gc-last-run.json')
}

/** blob 文件路径（与 blobs 插件 BlobService.pathOf 同口径：{dataDir}/blobs/{前2位}/{hash}） */
export function blobFilePath(hash: string, dataDir: string = config.dataDir): string {
  return path.resolve(process.cwd(), dataDir, 'blobs', hash.slice(0, 2), hash)
}

/** GC 输入行：blobs_meta 行 + 文件 mtime（文件缺失为 null），由 runner 组装，纯函数可测 */
export interface GcInputRow {
  hash: string
  size: number
  /** blobs_meta.created_at；旧行/导入行可能为 null */
  createdAt: Date | null
  /** blob 文件 mtime（ms）；文件缺失为 null */
  mtimeMs: number | null
}

export interface GcCandidate {
  hash: string
  size: number
  /** 判龄依据的时刻（epoch ms）：createdAt 优先，回退 mtime */
  at: number
  /** 判龄来源：meta（created_at 列）/ file（mtime 回退） */
  atSource: 'meta' | 'file'
}

/**
 * 有效「写入时刻」（epoch ms）：createdAt 优先，NULL 回退文件 mtime；两者皆缺 → null（保守保留）。
 */
export function blobEffectiveAt(row: GcInputRow): { at: number; source: 'meta' | 'file' } | null {
  if (row.createdAt && Number.isFinite(row.createdAt.getTime())) {
    return { at: row.createdAt.getTime(), source: 'meta' }
  }
  if (row.mtimeMs != null && Number.isFinite(row.mtimeMs)) {
    return { at: row.mtimeMs, source: 'file' }
  }
  return null
}

/**
 * 候选计算（纯函数）：未被引用 且 判龄超过 maxAge 的行。
 * rows 与 referenced 的交集运算不碰 fs/db，便于单测。
 */
export function gcCandidates(
  rows: GcInputRow[],
  referencedHashes: ReadonlySet<string>,
  now: number,
  maxAgeMs: number = BLOB_GC_MAX_AGE_MS,
): GcCandidate[] {
  const out: GcCandidate[] = []
  for (const row of rows) {
    if (referencedHashes.has(row.hash)) continue
    const eff = blobEffectiveAt(row)
    if (!eff) continue // 判不了龄 → 保守保留
    if (now - eff.at < maxAgeMs) continue // 保护期内
    out.push({ hash: row.hash, size: row.size, at: eff.at, atSource: eff.source })
  }
  return out
}

export interface GcStats {
  /** 扫描的 blobs_meta 行数 */
  scanned: number
  /** 实际删除的行数（dryRun 时为 0） */
  removed: number
  /** 释放的字节数（按被删文件实际 unlink 成功计；文件本就缺失不计 freedBytes） */
  freedBytes: number
}

export interface GcAudit {
  at: string
  dryRun: boolean
  maxAgeMs: number
  stats: GcStats
  /** 全部候选（含 dryRun 预演；正式执行时为本次删除清单） */
  candidates: GcCandidate[]
}

export interface GcResult extends GcStats {
  dryRun: boolean
  /** 审计文件路径（data/gc-last-run.json） */
  auditFile: string
  /** dryRun 时返回候选预览；正式执行时也返回本次删除的清单 */
  candidates: GcCandidate[]
}

/**
 * 执行 GC：收集引用 → 算候选 → 落审计 → （非 dryRun）删文件删行。
 * 文件删除失败（如已被外部清理）不阻塞 meta 行删除：blob 存储以 meta+文件双轨，
 * 行在文件不在时 GET /blobs/:hash 本就 404。
 * dataDir 可由插件配置覆盖（缺省 env/./data，与单测的 THINGS_DATA 注入口径一致）。
 */
export async function runBlobGc(ctx: Context, opts: { dryRun?: boolean; dataDir?: string } = {}): Promise<GcResult> {
  const dryRun = opts.dryRun === true
  const dataDir = opts.dataDir ?? config.dataDir
  const db = dbOf(ctx)
  const now = Date.now()

  // 引用集合：全量 items 的 coverImageHash（含软删行，见文件头「保守」口径）。
  // 自托管单用户体量小，全量拉取后内存过滤即可，不必引入原生 JOIN。
  const items = await db.get('items', {}, { fields: ['coverImageHash'] }) as { coverImageHash: string | null }[]
  const referenced = new Set<string>()
  for (const it of items) {
    if (it.coverImageHash) referenced.add(it.coverImageHash)
  }

  const metas = await db.get('blobs_meta', {}) as { hash: string; size: number; createdAt?: Date | null }[]
  const rows: GcInputRow[] = []
  for (const meta of metas) {
    let mtimeMs: number | null = null
    try {
      mtimeMs = (await fsp.stat(blobFilePath(meta.hash, dataDir))).mtimeMs
    } catch {
      mtimeMs = null // 文件缺失：走「仅清行」路径
    }
    rows.push({ hash: meta.hash, size: meta.size, createdAt: meta.createdAt ?? null, mtimeMs })
  }

  const candidates = gcCandidates(rows, referenced, now)
  const audit: GcAudit = {
    at: new Date(now).toISOString(),
    dryRun,
    maxAgeMs: BLOB_GC_MAX_AGE_MS,
    stats: { scanned: metas.length, removed: 0, freedBytes: 0 },
    candidates,
  }

  const auditFile = gcAuditFile(dataDir)
  const writeAudit = async (): Promise<void> => {
    await fsp.mkdir(path.dirname(auditFile), { recursive: true })
    await fsp.writeFile(auditFile, JSON.stringify(audit, null, 2))
  }

  // 风险控制：删除前先落候选清单（审计要求）；执行后再补写终态 stats。
  // 审计写失败不阻塞 GC，但告警（审计缺失时可通过日志复核）。
  try {
    await writeAudit()
  } catch (err) {
    ctx.logger('thingory:gc').warn('write gc audit file failed: %s', err)
  }

  if (!dryRun) {
    for (const c of candidates) {
      const file = blobFilePath(c.hash, dataDir)
      let freed = false
      try {
        await fsp.unlink(file)
        freed = true
      } catch {
        // 文件已缺失：仍清 meta 行（行在文件不在时接口本就 404）
      }
      await db.remove('blobs_meta', { hash: c.hash })
      audit.stats.removed += 1
      if (freed) audit.stats.freedBytes += c.size
    }
    try {
      await writeAudit() // 终态（removed/freedBytes）
    } catch (err) {
      ctx.logger('thingory:gc').warn('update gc audit file failed: %s', err)
    }
  }

  ctx.logger('thingory:gc').info(
    'blob gc %s: scanned=%d candidates=%d removed=%d freedBytes=%d',
    dryRun ? '(dryRun)' : '', audit.stats.scanned, candidates.length, audit.stats.removed, audit.stats.freedBytes,
  )
  return { ...audit.stats, dryRun, auditFile, candidates }
}

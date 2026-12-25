/**
 * Thingory export 插件 — 导出/导入服务层（直连 minato Database，路由层薄封装）。
 *
 * 导出包结构：
 *  manifest.json   { app:"thingory", schema:1, exportedAt, counts:{items,events,blobs} }
 *  items.json      全量 items（serializeItem 形状，含软删墓碑——导入侧靠 LWW 合并）
 *  items.csv       扁平表（UTF-8 BOM，Excel 友好）
 *  images/{hash}   仅打包被 items.coverImageHash 引用且文件存在的 blob（控制体积）
 *
 * 导入：校验 manifest.app → 图片按 hash 幂等落库（sha256 校验）→ items 按 uuid LWW 合并。
 * 租户（W1.1）：options.userId 提供时，导出按用户过滤、导入落库盖 userId 章；
 * blobs 为公共内容寻址（不隔离），见 README-W1。
 */
import { createHash } from 'node:crypto'
import fs from 'node:fs/promises'
import path from 'node:path'
import type { Database } from 'minato'
import { config } from '@thingory/shared'
import { serializeItem, toMs } from '@thingory/shared'
import { buildItemsCsv } from './csv'
import {
  EXPORT_APP,
  EXPORT_SCHEMA_VERSION,
  isSerializedItem,
  type ExportManifest,
  type ImportResult,
  type SerializedItem,
} from './model'
import { buildZip, parseImageEntryName, readZipEntries, type ZipEntry } from './zip'

export interface ExportOptions {
  /** 租户过滤/落库归属（routes 层传 uidOf(req)）；缺省不过滤（直连工具/测试用） */
  userId?: number
  /** blobs 根目录（{blobDir}/{hash前2位}/{hash}）；缺省走 config.dataDir/blobs */
  blobDir?: string
}

/** 导入侧可预期的坏包（→ 路由层 400） */
export class ImportError extends Error {
  constructor(public readonly code: string, message: string) {
    super(message)
    this.name = 'ImportError'
  }
}

function defaultBlobDir(): string {
  return path.resolve(process.cwd(), config.dataDir, 'blobs')
}

// ---------------------------------------------------------------- 导出

/** （按租户）全量导出为 zip 字节 */
export async function exportData(db: Database, options: ExportOptions = {}): Promise<Buffer> {
  const rows = options.userId === undefined
    ? await db.get('items', {})
    : await db.get('items', { userId: options.userId })
  const items: SerializedItem[] = rows.map(serializeItem)

  // item_events W1 无导出需求（未启用则 0）；直连 harness 可能未建该表 → 容错为 0
  let events = 0
  try {
    events = options.userId === undefined
      ? (await db.get('item_events', {})).length
      : (await db.get('item_events', { userId: options.userId })).length
  } catch {
    events = 0
  }

  const blobDir = options.blobDir ?? defaultBlobDir()
  const imageEntries: ZipEntry[] = []
  const referenced = new Set(
    items.map((it) => it.coverImageHash).filter((h): h is string => typeof h === 'string' && h !== ''),
  )
  for (const hash of referenced) {
    try {
      const data = await fs.readFile(path.join(blobDir, hash.slice(0, 2), hash))
      imageEntries.push({ name: `images/${hash}`, data })
    } catch {
      // 被引用但文件缺失：跳过不阻塞导出
    }
  }

  const manifest: ExportManifest = {
    app: EXPORT_APP,
    schema: EXPORT_SCHEMA_VERSION,
    exportedAt: new Date().toISOString(),
    counts: { items: items.length, events, blobs: imageEntries.length },
  }
  const entries: ZipEntry[] = [
    { name: 'manifest.json', data: Buffer.from(JSON.stringify(manifest, null, 2), 'utf8') },
    { name: 'items.json', data: Buffer.from(JSON.stringify(items, null, 2), 'utf8') },
    { name: 'items.csv', data: buildItemsCsv(items) },
    ...imageEntries,
  ]
  return buildZip(entries)
}

// ---------------------------------------------------------------- 导入

function toDateOrNull(iso: string | null, fallback: Date): Date {
  if (iso == null) return fallback
  const t = Date.parse(iso)
  return Number.isNaN(t) ? fallback : new Date(t)
}

/** 序列化形状 → items 列（bigint/Date 边界回转；userId 提供时盖租户章） */
function rowFromSerialized(s: SerializedItem, now: Date, userId?: number): Record<string, unknown> {
  return {
    ...(userId === undefined ? {} : { userId }),
    uuid: s.uuid,
    name: s.name,
    categoryId: s.categoryId ?? null,
    roomId: s.roomId ?? null,
    tagIds: Array.isArray(s.tagIds) ? s.tagIds : [],
    purchasePrice: s.purchasePrice ?? null,
    currency: s.currency || 'CNY',
    purchaseAt: s.purchaseAt == null ? null : BigInt(Math.round(s.purchaseAt)),
    channel: s.channel ?? null,
    coverImageHash: s.coverImageHash ?? null,
    notes: s.notes ?? null,
    createdAt: toDateOrNull(s.createdAt, now),
    updatedAt: toDateOrNull(s.updatedAt, now),
    deletedAt: s.deletedAt == null ? null : toDateOrNull(s.deletedAt, now),
  }
}

async function commitItemUpsert(
  db: Database,
  s: SerializedItem,
  mode: 'insert' | 'update',
  userId?: number,
): Promise<void> {
  const now = new Date()
  const row = rowFromSerialized(s, now, userId)
  // update 载荷不能带主键（minato 拒绝修改 PK）
  const cols: Record<string, unknown> = { ...row }
  delete cols.uuid
  await db.transact(async (tx) => {
    if (mode === 'insert') {
      await tx.create('items', row as never)
    } else {
      await tx.set('items', { uuid: s.uuid }, cols as never)
    }
    // 写 change_log：让增量同步客户端能看到导入结果（与 items/sync 写路径同语义）
    await tx.create('change_log', {
      entity: 'item',
      uuid: s.uuid,
      op: 'upsert',
      at: now,
      ...(userId === undefined ? {} : { userId }),
    })
  })
}

/** zip 字节 → 幂等导入目标库 */
export async function importData(db: Database, zipBytes: Buffer, options: ExportOptions = {}): Promise<ImportResult> {
  // 1) 解包 + manifest 校验
  let entries: Map<string, Buffer>
  try {
    entries = await readZipEntries(zipBytes)
  } catch {
    throw new ImportError('invalid_zip', 'body is not a readable zip file')
  }
  const manifestRaw = entries.get('manifest.json')
  if (!manifestRaw) throw new ImportError('missing_manifest', 'manifest.json not found in zip')
  let manifest: ExportManifest
  try {
    manifest = JSON.parse(manifestRaw.toString('utf8'))
  } catch {
    throw new ImportError('invalid_manifest', 'manifest.json is not valid JSON')
  }
  if (manifest?.app !== EXPORT_APP) {
    throw new ImportError('invalid_manifest', `manifest.app must be "${EXPORT_APP}"`)
  }
  const itemsRaw = entries.get('items.json')
  if (!itemsRaw) throw new ImportError('missing_items', 'items.json not found in zip')
  let importedItems: unknown
  try {
    importedItems = JSON.parse(itemsRaw.toString('utf8'))
  } catch {
    throw new ImportError('invalid_items', 'items.json is not valid JSON')
  }
  if (!Array.isArray(importedItems)) throw new ImportError('invalid_items', 'items.json must be an array')

  // 2) images：hash 名即 sha256 → 校验内容 → 幂等落盘（已有 meta 即跳过，秒传语义）
  const blobDir = options.blobDir ?? defaultBlobDir()
  let imagesImported = 0
  for (const [name, data] of entries) {
    const hash = parseImageEntryName(name)
    if (!hash) continue
    const actual = createHash('sha256').update(data).digest('hex')
    if (actual !== hash) {
      throw new ImportError('image_hash_mismatch', `images/${hash} content sha256=${actual}`)
    }
    const [meta] = await db.get('blobs_meta', { hash })
    if (meta) continue
    const file = path.join(blobDir, hash.slice(0, 2), hash)
    await fs.mkdir(path.dirname(file), { recursive: true })
    await fs.writeFile(file, data)
    await db.create('blobs_meta', { hash, size: data.byteLength, mime: 'application/octet-stream' })
    imagesImported++
  }

  // 3) items 按 uuid LWW 合并：缺失→插入；导入版 updatedAt 严格更新→覆盖；否则跳过
  let added = 0
  let skipped = 0
  let updated = 0
  let conflicts = 0
  for (const raw of importedItems) {
    if (!isSerializedItem(raw)) {
      skipped++
      continue
    }
    const existing = options.userId === undefined
      ? await db.get('items', { uuid: raw.uuid })
      : await db.get('items', { uuid: raw.uuid, userId: options.userId })
    const [mine] = existing
    if (!mine) {
      // 租户模式下 uuid 主键全局唯一：被其他用户占用时不覆盖也不报错
      if (options.userId !== undefined) {
        const [occupied] = await db.get('items', { uuid: raw.uuid })
        if (occupied) {
          conflicts++
          continue
        }
      }
      await commitItemUpsert(db, raw, 'insert', options.userId)
      added++
      continue
    }
    const incomingMs = toMs(raw.updatedAt) ?? 0
    if (incomingMs > (toMs(mine.updatedAt) ?? 0)) {
      await commitItemUpsert(db, raw, 'update', options.userId)
      updated++
    } else {
      skipped++
    }
  }

  return { added, skipped, updated, imagesImported, conflicts }
}

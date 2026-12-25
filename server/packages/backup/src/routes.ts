/**
 * Thingory backup 插件 — 管理端点（src/plugins/backup/routes.ts）。
 *
 * 鉴权语义：自托管单用户，admin 专属端点与普通用户接口共用同一道全局 Bearer 门禁
 * （auth 插件对 /api/v1/* 校验 access token，admin/* 无独立角色/口令）。
 * 能拿到有效 access token 即视为管理员——单用户部署下二者天然同一人，不另设角色表。
 *
 * 端点：
 *  GET  /api/v1/admin/backups → { backups:[{file,size,at}] }（时间倒序）
 *  POST /api/v1/admin/backup  → 立即备份 → 201 {file,size,at,pruned}
 *  POST /api/v1/admin/gc-blobs?dryRun=true → 预演/执行 blob GC → {scanned,removed,freedBytes,...}
 *  GET  /api/v1/admin/stats   → { items,events,blobs,backups }（管理台顶部统计卡汇总）
 *
 * 备份目录/保留份数/数据目录由插件 apply 显式下发（per-plugin config 解析产物），
 * 本文件不做 env/config 二次解析。
 */
import type { Context } from 'cordis'
import type { Database } from 'minato'
import { sendError } from '@thingory/shared'
import { listBackups, runBackup, type BackupResult } from './core'
import { runBlobGc } from './gc'

export interface BackupRouteOptions {
  /** 数据根目录（gc 审计/blob 路径口径） */
  dataDir: string
  /** 备份目录 */
  dir: string
  /** 保留份数 */
  keep: number
}

export function registerBackupRoutes(ctx: Context, options: BackupRouteOptions): void {
  const db = (): Database => ctx.db

  ctx.server.get('/api/v1/admin/backups', async (_req, res) => {
    res.json({ backups: await listBackups(options.dir) })
  })

  ctx.server.post('/api/v1/admin/backup', async (_req, res) => {
    let result: BackupResult
    try {
      result = await runBackup(ctx, 'manual', options.dir, new Date(), options.keep)
    } catch (err) {
      sendError(res, 500, 'backup_failed', { reason: String(err) })
      return
    }
    res.status = 201
    res.json(result)
  })

  // dryRun=true / dryRun=1 均视为预演（只算候选+落审计，不删）
  ctx.server.post('/api/v1/admin/gc-blobs', async (req, res) => {
    const dry = req.query.get('dryRun')
    const dryRun = dry === 'true' || dry === '1'
    try {
      res.json(await runBlobGc(ctx, { dryRun, dataDir: options.dataDir }))
    } catch (err) {
      sendError(res, 500, 'gc_failed', { reason: String(err) })
    }
  })

  ctx.server.get('/api/v1/admin/stats', async (_req, res) => {
    const [items, events, blobs, backups] = await Promise.all([
      db().get('items', {}, { fields: ['uuid'] }),
      db().get('item_events', {}, { fields: ['uuid'] }),
      db().get('blobs_meta', {}, { fields: ['hash'] }),
      listBackups(options.dir),
    ])
    res.json({
      items: items.length,
      events: events.length,
      blobs: blobs.length,
      backups: backups.length,
    })
  })
}

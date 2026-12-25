/**
 * Thingory backup 插件 — 插件入口：定时备份 + GC + admin 端点 + webui 备份/GC 页。
 *
 * 依赖（全部声明为服务注入）：db（database：VACUUM INTO 与 GC 扫表）、
 * server（web）、auth（auth：admin 端点走全局门禁）、blobs（blobs：数据目录口径）。
 *
 * 功能：
 *  a) 注册即备份一次（startup；fire-and-forget，失败告警不阻塞启动）——可用 config.startup 关掉；
 *  b) 定时备份（默认 24h）——取舍：cordis 4.0.0-rc.9 无 ctx.setInterval（grep 实证
 *     cordis/lib 无该 API），用原生 setInterval + unref()（不阻止进程退出；自托管
 *     常驻进程内定时器随进程生灭，随插件卸载而废弃——进程级资源，不挂在 fiber 上）；
 *  c) VACUUM INTO 快照（core.ts，含单引号转义）；
 *  d) 保留最近 keep 份（默认 14，core.ts pruneBackups）；
 *  e) 管理端点见 routes.ts（/api/v1/admin/*）；
 *  f) webui 备份/GC entry（token 门禁 RPC + stats-changed 事件，见 webui.ts——
 *     子插件形态随 webui 就绪注册；dev 链路未装 webui 时静默挂起，REST 行为不变）。
 *
 * config（cordis.yml per-plugin，均可省略）：
 *  dataDir:    数据根目录（env THINGS_DATA > './data'）
 *  keep:       备份保留份数（默认 14）
 *  intervalMs: 定时备份周期 ms（默认 86400000 = 24h）
 *  startup:    启动即备份一次的开关（默认 true）
 */
import path from 'node:path'
import type { Context } from 'cordis'
import { BACKUP_INTERVAL_MS, BACKUP_KEEP, backupDir, runBackup } from './core'
import { registerBackupRoutes } from './routes'

export const name = 'backup'

export const inject = ['db', 'server', 'auth', 'blobs']

export interface Config {
  dataDir?: string
  keep?: number
  intervalMs?: number
  startup?: boolean
}

export { registerBackupRoutes } from './routes'
export {
  BACKUP_INTERVAL_MS,
  BACKUP_KEEP,
  backupDir,
  backupFileName,
  dbOf,
  isBackupFileName,
  listBackups,
  pruneBackups,
  runBackup,
  sqlLiteral,
  sqliteDriverOf,
} from './core'
export {
  BLOB_GC_MAX_AGE_MS,
  blobEffectiveAt,
  blobFilePath,
  gcAuditFile,
  gcCandidates,
  runBlobGc,
} from './gc'
export type { BackupEntry, BackupResult } from './core'
export type { GcCandidate, GcInputRow, GcResult } from './gc'

export function apply(ctx: Context, config: Config): void {
  const dataDir = path.resolve(process.cwd(), config.dataDir ?? process.env.THINGS_DATA ?? './data')
  const dir = backupDir(dataDir)
  const keep = config.keep ?? BACKUP_KEEP
  const intervalMs = config.intervalMs ?? BACKUP_INTERVAL_MS

  registerBackupRoutes(ctx, { dataDir, dir, keep })

  // a) 启动即备份一次（异步，不阻塞启动；失败仅告警）
  if (config.startup !== false) {
    runBackup(ctx, 'startup', dir, new Date(), keep)
      .catch((err) => {
        ctx.logger('thingory:backup').warn('startup backup failed: %s', err)
      })
  }

  // b) 定时备份（取舍见文件头）
  const timer = setInterval(() => {
    runBackup(ctx, 'schedule', dir, new Date(), keep).catch((err) => {
      ctx.logger('thingory:backup').warn('scheduled backup failed: %s', err)
    })
  }, intervalMs)
  timer.unref?.()

  ctx.logger('thingory:backup').info('backup jobs ready: dir=%s interval=%dms keep=%d', dir, intervalMs, keep)
}

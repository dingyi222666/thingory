/**
 * Thingory backup 插件 — 备份核心（src/plugins/backup/core.ts）。
 *
 * 备份方式：SQLite `VACUUM INTO '<file>'`——在线、一致性快照、不锁库不中断服务。
 *
 * raw SQL 执行入口（缓存实证，禁止新增依赖的替代路径）：
 *  - node_modules/minato/lib/database.d.ts —— `Database.drivers: Driver[]` 公开字段；
 *  - node_modules/@minatojs/driver-sqlite/lib/index.d.ts ——
 *    `SQLiteDriver.db: DatabaseSync`（node:sqlite）、`_run(sql, params?)`、`_all(sql, params?)`
 *    均为公开成员（下划线前缀但非 private）；实现（lib/index.js）里
 *    `_run → _exec → this.db.prepare(sql).run()`，VACUUM INTO 属单条可 prepare 语句，实测可用。
 *
 * ctx 解析口径（dbOf）：插件化后本插件的 ctx 只注入了 'db' 服务（database
 * 就绪屏障），`ctx.database` 属性访问在插件 ctx 上会因未注入而抛错；而单测传入的是
 * 裸根 Context（minato 提供 'database'、无 'db'）。dbOf 两种形态统一兼容：
 * ctx.get('db', false)（不命中注入，直接查服务注册表）?? ctx.database。
 */
import fs from 'node:fs'
import fsp from 'node:fs/promises'
import path from 'node:path'
import type { Context } from 'cordis'
import type { Database } from 'minato'
import type { SQLiteDriver } from '@minatojs/driver-sqlite'
import { config } from '@thingory/shared'

/** 备份保留份数（超过即从旧到新清理） */
export const BACKUP_KEEP = 14
/** 定时备份周期：24h */
export const BACKUP_INTERVAL_MS = 24 * 60 * 60 * 1000

/** 统一取数据库：优先 database 的 'db' 服务（插件形态），回退 'database'（单测裸 ctx） */
export function dbOf(ctx: Context): Database {
  const db = ctx.get('db', false)
  return db ?? ctx.database
}

/** 备份目录：{dataDir}/backups（dataDir 可由插件配置覆盖，缺省 env/./data） */
export function backupDir(dataDir: string = config.dataDir): string {
  return path.resolve(process.cwd(), dataDir, 'backups')
}

/** thingory-YYYYMMDD-HHmmss.db（本地时间；文件名即时间戳，字典序=时间序） */
export function backupFileName(d: Date): string {
  const p = (n: number) => (n < 10 ? '0' : '') + n
  return (
    `thingory-${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}` +
    `-${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}.db`
  )
}

const BACKUP_FILE_RE = /^thingory-\d{8}-\d{6}\.db$/

/** 只认我们自己命名的备份文件（目录里混入的其它文件不进列表、不参与清理） */
export function isBackupFileName(name: string): boolean {
  return BACKUP_FILE_RE.test(name)
}

export interface BackupEntry {
  /** 文件名（不含路径——不向 HTTP 客户端泄漏服务器绝对路径） */
  file: string
  size: number
  /** ISO 时间（取自文件名中的时间戳，非 mtime，避免 cp/同步破坏语义） */
  at: string
}

function parseNameDate(name: string): Date | null {
  const m = /^thingory-(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})\.db$/.exec(name)
  if (!m) return null
  return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]), Number(m[4]), Number(m[5]), Number(m[6]))
}

/** 列出备份（按时间倒序）；目录不存在视为空。非本插件命名的文件忽略。 */
export async function listBackups(dir: string = backupDir()): Promise<BackupEntry[]> {
  let names: string[]
  try {
    names = await fsp.readdir(dir)
  } catch {
    return []
  }
  const entries: (BackupEntry & { ts: number })[] = []
  for (const name of names) {
    if (!isBackupFileName(name)) continue
    const d = parseNameDate(name)
    if (!d) continue
    let size = 0
    try {
      size = (await fsp.stat(path.join(dir, name))).size
    } catch {
      continue // stat 失败（竞态删除）→ 跳过，不出现在列表里
    }
    entries.push({ file: name, size, at: d.toISOString(), ts: d.getTime() })
  }
  entries.sort((a, b) => b.ts - a.ts)
  return entries.map(({ ts, ...e }) => e)
}

/**
 * 保留策略（纯函数）：按给定顺序（约定：新→旧）保留前 keep 份，其余进入 remove。
 * 排序责任在调用方（listBackups 已保证倒序），本函数只做切分，便于单测。
 */
export function pruneBackups<T>(entries: T[], keep: number = BACKUP_KEEP): { keep: T[]; remove: T[] } {
  return { keep: entries.slice(0, keep), remove: entries.slice(keep) }
}

/** 取 sqlite 驱动实例（见文件头实证注释）。minato 单驱动场景取 drivers[0]。 */
export function sqliteDriverOf(db: Database): SQLiteDriver {
  const driver = db.drivers[0] as SQLiteDriver | undefined
  if (!driver || typeof driver._run !== 'function') {
    // 兜底：若未来换驱动，可退回 driver.db.exec(sql)（node:sqlite DatabaseSync.exec）
    throw new Error('sqlite driver with raw _run() not available')
  }
  return driver
}

/** SQL 字面量转义：单引号翻倍；VACUUM INTO 的目标路径以字符串字面量内联 */
export function sqlLiteral(s: string): string {
  return `'${s.replace(/'/g, "''")}'`
}

export interface BackupResult {
  file: string
  size: number
  at: string
  /** 本轮保留策略清理掉的旧备份文件名 */
  pruned: string[]
  /** 触发来源：startup（启动即备份）/ schedule（24h 定时）/ manual（POST /admin/backup） */
  reason: 'startup' | 'schedule' | 'manual'
}

/**
 * 执行一次备份：VACUUM INTO → 清理超额旧备份。
 * 任一步失败向上抛出，由调用方决定是否吞掉（定时/启动路径吞并告警，手动路径回 5xx）。
 */
export async function runBackup(
  ctx: Context,
  reason: BackupResult['reason'],
  dir: string = backupDir(),
  now: Date = new Date(),
  keep: number = BACKUP_KEEP,
): Promise<BackupResult> {
  await fsp.mkdir(dir, { recursive: true })
  const file = backupFileName(now)
  const target = path.join(dir, file)
  if (fs.existsSync(target)) {
    // 同秒内重复触发：直接复用已有快照，避免 VACUUM INTO 对已存在文件报错
    const size = (await fsp.stat(target)).size
    return { file, size, at: now.toISOString(), pruned: [], reason }
  }
  sqliteDriverOf(dbOf(ctx))._run(`VACUUM INTO ${sqlLiteral(target)}`)
  const size = (await fsp.stat(target)).size

  const { remove } = pruneBackups(await listBackups(dir), keep)
  const pruned: string[] = []
  for (const entry of remove) {
    try {
      await fsp.unlink(path.join(dir, entry.file))
      pruned.push(entry.file)
    } catch (err) {
      ctx.logger('thingory:backup').warn('prune backup %s failed: %s', entry.file, err)
    }
  }
  ctx.logger('thingory:backup').info('backup(%s) -> %s (%d bytes), pruned %d', reason, file, size, pruned.length)
  return { file, size, at: now.toISOString(), pruned, reason }
}

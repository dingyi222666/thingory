/**
 * Thingory — change_log 写入/游标辅助（跨插件共享的同步管道工具库）。
 *
 * change_log 是 sync 域的账本：items（插件 items）、item_events（插件 items/sync）、
 * 导入（插件 export）都往里记；rev 由 minato 自增保证严格递增。
 * 放在共享库而非某个插件内部：它操作的是跨域表，不是任何单一插件的私有实现。
 */
import type { Database } from 'minato'
import type { ChangeOp } from '../types'

/** change_log 当前 max(rev)，作为同步 cursor；空表为 0 */
export async function maxRev(db: Database): Promise<number> {
  const [last] = await db.get('change_log', {}, { sort: { rev: 'desc' }, limit: 1 })
  return last ? last.rev : 0
}

/** 某用户名下某条目最新 change_log rev（拒绝时回给客户端做基准） */
export async function latestRevOf(db: Database, uuid: string, userId: number): Promise<number> {
  const [last] = await db.get('change_log', { uuid, userId }, { sort: { rev: 'desc' }, limit: 1 })
  return last ? last.rev : 0
}

/**
 * 原子写：业务写入 + change_log 在同一事务，rev 由 minato 自增严格递增。
 * change_log 带 userId，sync.pull 据此做租户过滤。
 * 返回本次写入的 rev。
 */
export async function commitChange(
  db: Database,
  entity: string,
  uuid: string,
  op: ChangeOp,
  userId: number,
  write: (tx: Database) => Promise<void>,
): Promise<number> {
  let rev = 0
  await db.transact(async (tx) => {
    await write(tx)
    const log = await tx.create('change_log', { entity, uuid, op, at: new Date(), userId })
    rev = log.rev
  })
  return rev
}

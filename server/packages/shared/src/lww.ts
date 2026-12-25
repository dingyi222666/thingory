/**
 * Thingory W1 — LWW（Last-Writer-Wins）合并决策，抽成纯函数便于单测。
 *
 * 规则（时间均为 epoch ms）：
 *  - 服务端无该条目：
 *      upsert → 接受，写入 'insert'
 *      delete → 接受，只写墓碑 change_log（'log'），不建 items 行
 *  - 服务端已有该条目：
 *      upsert：incoming.updatedAt  **严格大于** server.updatedAt 才接受
 *              （若 server 已软删则为 'resurrect'，否则 'update'）；平级/更旧 → 拒绝 'stale'
 *      delete：server 已软删 → 幂等接受（'none'，不重复写日志）
 *              incoming.updatedAt **大于等于** server.updatedAt 接受（平级时删除胜，
 *              避免僵尸复活），否则拒绝 'stale'
 */

export type SyncOp = 'upsert' | 'delete'

export type LwwWrite = 'insert' | 'update' | 'resurrect' | 'tombstone' | 'log' | 'none'

export interface LwwDecision {
  accepted: boolean
  /** 落库动作：insert/update/resurrect=写 items+log；tombstone=软删+log；log=仅写 change_log；none=不动 */
  write: LwwWrite
  reason?: 'stale' | 'unknown_entity' | 'invalid'
}

export interface LwwServerState {
  updatedAt: number
  deletedAt: number | null
}

export function lwwDecide(
  op: SyncOp,
  incomingUpdatedAt: number,
  server: LwwServerState | null,
): LwwDecision {
  if (!Number.isFinite(incomingUpdatedAt)) {
    return { accepted: false, write: 'none', reason: 'invalid' }
  }
  if (op !== 'upsert' && op !== 'delete') {
    return { accepted: false, write: 'none', reason: 'unknown_entity' }
  }

  // 服务端尚无此条目
  if (server === null) {
    if (op === 'upsert') return { accepted: true, write: 'insert' }
    return { accepted: true, write: 'log' }
  }

  if (op === 'delete') {
    if (server.deletedAt !== null) return { accepted: true, write: 'none' } // 幂等
    if (incomingUpdatedAt >= server.updatedAt) {
      return { accepted: true, write: 'tombstone' }
    }
    return { accepted: false, write: 'none', reason: 'stale' }
  }

  // op === 'upsert'：严格更新才接受
  if (incomingUpdatedAt > server.updatedAt) {
    return { accepted: true, write: server.deletedAt !== null ? 'resurrect' : 'update' }
  }
  return { accepted: false, write: 'none', reason: 'stale' }
}

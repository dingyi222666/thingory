/**
 * sync 插件 — /api/v1/sync/*：push（逐条 LWW 合并）/ pull（change_log 增量）。
 *
 * 依赖：db（database）、server（web）、auth（auth，uid）、items（items，
 * 写路径复用 LWW/insert 语义，保证与 REST 一致）。
 *
 * 租户隔离（W1.1）：
 *  - change_log 每行带 userId；pull 只返回该用户的变更，cursor 为「已扫描水印」
 *    （按 rev 升序扫过全局日志后取最后扫描的 rev，别人的行只是过滤掉、也计入水印推进）；
 *  - push 的条目查找一律带 userId：别人的 uuid 视作「本用户新条目」走 insert；
 *    但 uuid 已被其他用户占用时拒绝 uuid_conflict（items 主键是 uuid，不能重复建），
 *    全程不读取、不返回他人数据。
 *
 * config：无。
 */
import type { Context } from 'cordis'
import type { Database } from 'minato'
import type { ChangeLogRow, ItemEventRow, ItemRow } from '@thingory/shared'
import { lwwDecide } from '@thingory/shared'
import { msToIso, serializeItem, serializeItemEvent, toMs } from '@thingory/shared'
import { latestRevOf, maxRev, commitChange } from '@thingory/shared'
import { parseBody } from '@thingory/shared'
import { pushSchema } from '@thingory/shared'
import type { ItemInput } from '@thingory/shared'

export const name = 'sync'

export const inject = ['db', 'server', 'auth', 'items']

type PushResult = { uuid: string; accepted: boolean; reason?: string; serverRev?: number }

/** push 单条 item_event：occurredAt 兼作 LWW 时钟（事件无 updatedAt 字段） */
async function pushEventChange(db: Database, uid: number, change: {
  op: 'upsert' | 'delete'
  data: {
    uuid: string
    itemUuid?: string
    type?: string
    amount?: number
    occurredAt: number
    note?: string | null
  }
}): Promise<PushResult> {
  const { uuid } = change.data
  const [row] = await db.get('item_events', { uuid, userId: uid }) as ItemEventRow[]
  const serverState = row
    ? { updatedAt: toMs(row.occurredAt) ?? 0, deletedAt: null }
    : null
  const decision = lwwDecide(change.op, change.data.occurredAt, serverState)

  if (!decision.accepted) {
    return {
      uuid,
      accepted: false,
      reason: decision.reason,
      serverRev: row ? await latestRevOf(db, uuid, uid) : await maxRev(db),
    }
  }

  switch (decision.write) {
    case 'insert': {
      const { itemUuid, type, amount } = change.data
      if (!itemUuid || !type || amount === undefined) {
        return { uuid, accepted: false, reason: 'invalid', serverRev: await maxRev(db) }
      }
      // 事件必须挂在本人名下的 item 上（item 已软删也放行：离线端可能在墓碑后补传，
      // LWW 允许 item 复活；丢事件比多事件代价高）
      const [item] = await db.get('items', { uuid: itemUuid, userId: uid }) as ItemRow[]
      if (!item) {
        return { uuid, accepted: false, reason: 'invalid', serverRev: await maxRev(db) }
      }
      const rev = await commitChange(db, 'item_event', uuid, 'upsert', uid, async (tx) => {
        await tx.create('item_events', {
          uuid,
          itemUuid,
          userId: uid,
          type,
          amount,
          occurredAt: new Date(change.data.occurredAt),
          note: change.data.note ?? null,
        } as never)
      })
      return { uuid, accepted: true, serverRev: rev }
    }
    case 'update': {
      // 部分字段缺省时保留服务端现值（合并语义）
      const cols = {
        type: change.data.type ?? row.type,
        amount: change.data.amount ?? row.amount,
        occurredAt: new Date(change.data.occurredAt),
        note: change.data.note !== undefined ? change.data.note : row.note,
      }
      const rev = await commitChange(db, 'item_event', uuid, 'upsert', uid, async (tx) => {
        await tx.set('item_events', { uuid, userId: uid }, cols as never)
      })
      return { uuid, accepted: true, serverRev: rev }
    }
    case 'tombstone':
    case 'log': {
      // tombstone=删行+墓碑；log=事件已不存在，只写墓碑 change_log
      const rev = await commitChange(db, 'item_event', uuid, 'delete', uid, async (tx) => {
        if (decision.write === 'tombstone') {
          await tx.remove('item_events', { uuid, userId: uid })
        }
      })
      return { uuid, accepted: true, serverRev: rev }
    }
    default: {
      // 'none'：幂等（如重复删除），不落新日志
      return { uuid, accepted: true, serverRev: row ? await latestRevOf(db, uuid, uid) : await maxRev(db) }
    }
  }
}

export function apply(ctx: Context): void {
  const db = () => ctx.db
  const auth = () => ctx.auth
  const items = () => ctx.items

  /** POST /sync/push { changes:[{entity,op,data}] } → { results:[{uuid,accepted,reason?,serverRev}] } */
  ctx.server.post('/api/v1/sync/push', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const body = await parseBody(req, res, pushSchema)
    if (!body) return

    const results: PushResult[] = []
    for (const change of body.changes) {
      const { uuid } = change.data

      if (change.entity === 'item_event') {
        results.push(await pushEventChange(db(), uid, change))
        continue
      }
      if (change.entity !== 'item') {
        results.push({ uuid, accepted: false, reason: 'unknown_entity', serverRev: await maxRev(db()) })
        continue
      }

      // 只在「自己名下」找条目：别人的 uuid = 本用户视角不存在
      const [row] = await db().get('items', { uuid, userId: uid }) as ItemRow[]
      const decision = lwwDecide(change.op, change.data.updatedAt, items().serverStateOf(row))

      if (!decision.accepted) {
        results.push({
          uuid,
          accepted: false,
          reason: decision.reason,
          serverRev: row ? await latestRevOf(db(), uuid, uid) : await maxRev(db()),
        })
        continue
      }

      const input = change.data as ItemInput
      let rev: number
      switch (decision.write) {
        case 'insert': {
          if (!input.name) {
            results.push({ uuid, accepted: false, reason: 'invalid', serverRev: await maxRev(db()) })
            break
          }
          // uuid 已被其他用户占用 → 拒绝（items 主键为 uuid，不能以本用户名义重复建；
          // 也不回读他人数据。uuid v4 下正常客户端不会命中此分支）
          const [occupied] = await db().get('items', { uuid }) as ItemRow[]
          if (occupied) {
            results.push({ uuid, accepted: false, reason: 'uuid_conflict', serverRev: await maxRev(db()) })
            break
          }
          const now = Date.now()
          const newRow: ItemRow = {
            uuid,
            userId: uid,
            name: input.name,
            categoryId: input.categoryId ?? null,
            roomId: input.roomId ?? null,
            tagIds: input.tagIds ?? [],
            purchasePrice: input.purchasePrice ?? null,
            currency: input.currency ?? 'CNY',
            purchaseAt: input.purchaseAt == null ? null : BigInt(Math.round(input.purchaseAt)),
            channel: input.channel ?? null,
            coverImageHash: input.coverImageHash ?? null,
            notes: input.notes ?? null,
            createdAt: new Date(change.data.updatedAt || now),
            updatedAt: new Date(change.data.updatedAt),
            deletedAt: null,
          }
          rev = await items().insert(newRow)
          results.push({ uuid, accepted: true, serverRev: rev })
          break
        }
        case 'update':
        case 'resurrect': {
          const cols = {
            ...items().columns(input),
            updatedAt: new Date(change.data.updatedAt),
            deletedAt: null,
          }
          rev = await commitChange(db(), 'item', uuid, 'upsert', uid, async (tx) => {
            await tx.set('items', { uuid, userId: uid }, cols as never)
          })
          results.push({ uuid, accepted: true, serverRev: rev })
          break
        }
        case 'tombstone': {
          const at = new Date(change.data.updatedAt)
          rev = await commitChange(db(), 'item', uuid, 'delete', uid, async (tx) => {
            await tx.set('items', { uuid, userId: uid }, { deletedAt: at, updatedAt: at } as never)
          })
          results.push({ uuid, accepted: true, serverRev: rev })
          break
        }
        case 'log': {
          // 删除不存在的条目：只写墓碑 change_log
          rev = await commitChange(db(), 'item', uuid, 'delete', uid, async () => {})
          results.push({ uuid, accepted: true, serverRev: rev })
          break
        }
        default: {
          // 'none'：幂等（如重复删除），不落新日志
          rev = row ? await latestRevOf(db(), uuid, uid) : await maxRev(db())
          results.push({ uuid, accepted: true, serverRev: rev })
        }
      }
    }
    res.json({ results })
  })

  /** GET /sync/pull?since=<rev>&limit=500 → { changes:[{rev,entity,uuid,op,data}], cursor }（仅本用户变更） */
  ctx.server.get('/api/v1/sync/pull', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const since = Number(req.query.get('since') ?? '0') || 0
    const limitRaw = Number(req.query.get('limit') ?? '500') || 500
    const limit = Math.min(Math.max(Math.trunc(limitRaw), 1), 1000)

    // 全局按 rev 升序扫描，内存里过滤出本用户的行：
    // cursor = 最后扫描到的 rev（水印推过别人的行，避免每次 pull 都重扫同一段）
    const logs = await db().get('change_log', { rev: { $gt: since } }, {
      sort: { rev: 'asc' },
      limit,
    }) as ChangeLogRow[]
    const mine = logs.filter((l) => l.userId === uid)

    const changes: Array<{ rev: number; entity: string; uuid: string; op: string; data: unknown }> = []
    for (const log of mine) {
      if (log.entity === 'item_event') {
        if (log.op === 'delete') {
          const [ev] = await db().get('item_events', { uuid: log.uuid, userId: uid }) as ItemEventRow[]
          changes.push({
            rev: log.rev,
            entity: log.entity,
            uuid: log.uuid,
            op: 'delete',
            data: { uuid: log.uuid, itemUuid: ev?.itemUuid ?? null, deletedAt: msToIso(log.at) },
          })
          continue
        }
        const [ev] = await db().get('item_events', { uuid: log.uuid, userId: uid }) as ItemEventRow[]
        if (!ev) continue // 数据不一致时跳过，避免下发空 upsert
        changes.push({ rev: log.rev, entity: log.entity, uuid: log.uuid, op: 'upsert', data: serializeItemEvent(ev) })
        continue
      }
      if (log.op === 'delete') {
        const [row] = await db().get('items', { uuid: log.uuid, userId: uid }) as ItemRow[]
        changes.push({
          rev: log.rev,
          entity: log.entity,
          uuid: log.uuid,
          op: 'delete',
          data: { uuid: log.uuid, deletedAt: msToIso(row?.deletedAt ?? log.at) },
        })
        continue
      }
      const [row] = await db().get('items', { uuid: log.uuid, userId: uid }) as ItemRow[]
      if (!row) continue // 数据不一致时跳过，避免下发空 upsert
      changes.push({ rev: log.rev, entity: log.entity, uuid: log.uuid, op: 'upsert', data: serializeItem(row) })
    }

    const scannedRev = logs.length > 0 ? logs[logs.length - 1].rev : await maxRev(db())
    const cursor = Math.max(scannedRev, since) // since 超前（理论上不该发生）时不回退，避免重复下发
    res.json({ changes, cursor })
  })

  ctx.logger('sync').info('sync routes ready')
}

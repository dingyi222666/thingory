/**
 * items 插件 — /api/v1 items 的生命周期事件（「记一件东西的一生」）。
 *
 *  POST   /api/v1/items/:uuid/events  {type, amount, occurredAt?, note?} → 201
 *  GET    /api/v1/items/:uuid/events  → {events:[...]}（按 occurredAt 升序）
 *  DELETE /api/v1/events/:uuid        → 200（物理删，见下）
 *
 * 隔离与一致性：
 *  - 事件行带 userId，写路径同事务记 change_log(entity:'item_event', userId)，进 sync pull；
 *  - 挂载/查询先按 (uuid, userId) 校验 item 归属，非本用户/不存在/已软删的 item 一律 404
 *    （不暴露存在性）；
 *  - amount 口径：恒为非负整数（最小货币单位），支出为正、sell 收入也存正数，方向由 type 表达。
 */
import { randomUUID } from 'node:crypto'
import type { Context } from 'cordis'
import type { ItemEventRow, ItemRow } from '@thingory/shared'
import { serializeItemEvent } from '@thingory/shared'
import { commitChange } from '@thingory/shared'
import { parseBody, sendError } from '@thingory/shared'
import { eventInputSchema } from '@thingory/shared'

export function registerEventRoutes(ctx: Context): void {
  const db = () => ctx.db
  const auth = () => ctx.auth

  /** 校验 item 归属当前用户且未软删；否则写好 404 并返回 undefined */
  async function ownedLiveItem(uuid: string, userId: number): Promise<ItemRow | undefined> {
    const [item] = await db().get('items', { uuid, userId }) as ItemRow[]
    if (!item || item.deletedAt !== null) {
      return undefined
    }
    return item
  }

  /** POST /items/:uuid/events → 201（uuid 服务端生成 uuid v4） */
  ctx.server.post('/api/v1/items/:uuid/events', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const { uuid } = req.params as { uuid: string }
    const item = await ownedLiveItem(uuid, uid)
    if (!item) {
      sendError(res, 404, 'not_found')
      return
    }
    const body = await parseBody(req, res, eventInputSchema)
    if (!body) return
    const now = Date.now()
    const row: ItemEventRow = {
      uuid: randomUUID(),
      itemUuid: uuid,
      userId: uid,
      type: body.type,
      amount: body.amount,
      occurredAt: new Date(body.occurredAt ?? now),
      note: body.note ?? null,
    }
    await commitChange(db(), 'item_event', row.uuid, 'upsert', uid, async (tx) => {
      await tx.create('item_events', row as never)
    })
    res.status = 201
    res.json(serializeItemEvent(row))
  })

  /** GET /items/:uuid/events → { events }（occurredAt 升序） */
  ctx.server.get('/api/v1/items/:uuid/events', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const { uuid } = req.params as { uuid: string }
    const item = await ownedLiveItem(uuid, uid)
    if (!item) {
      sendError(res, 404, 'not_found')
      return
    }
    const rows = await db().get('item_events', { itemUuid: uuid, userId: uid }, {
      sort: { occurredAt: 'asc' },
    }) as ItemEventRow[]
    res.json({ events: rows.map(serializeItemEvent) })
  })

  /**
   * DELETE /events/:uuid → 200 / 404。
   * 取舍：物理删（remove 行）+ change_log 墓碑（op:'delete'）同步到其他端。
   * 不做软删列：事件是 item 的生命周期流水，W1 无编辑/复活语义，软删只增加列与分支；
   * 删除史可由 change_log 追溯，客户端按墓碑移除即可。
   */
  ctx.server.delete('/api/v1/events/:uuid', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const { uuid } = req.params as { uuid: string }
    const [row] = await db().get('item_events', { uuid, userId: uid }) as ItemEventRow[]
    if (!row) {
      sendError(res, 404, 'not_found')
      return
    }
    await commitChange(db(), 'item_event', uuid, 'delete', uid, async (tx) => {
      await tx.remove('item_events', { uuid, userId: uid })
    })
    res.json({ uuid, itemUuid: row.itemUuid, deleted: true })
  })
}

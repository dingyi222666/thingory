/**
 * items 插件 — /api/v1/items CRUD（LWW：updatedAt 严格更新才接受，否则 409 回服务端版本）
 * 以及 /api/v1/categories（公开，数据由 database seed）。
 *
 * 租户隔离（W1.1）：
 *  - uid 一律取自 ctx.auth.uidOf(req)（token payload 的 sub）；
 *  - GET/PUT/DELETE /items/:uuid 只命中本用户条目，非本用户的 uuid 一律 404（不暴露存在性）；
 *  - GET /items?since 与 change_log 均按 userId 过滤；
 *  - blobs 读取例外（公共内容寻址，见 blobs 插件）。
 */
import type { Context } from 'cordis'
import type { ItemRow } from '@thingory/shared'
import { serializeItem } from '@thingory/shared'
import { lwwDecide } from '@thingory/shared'
import { parseBody, sendError } from '@thingory/shared'
import type { ItemInput } from './service'
import { itemInputSchema } from '@thingory/shared'

export function registerItemRoutes(ctx: Context): void {
  const db = () => ctx.db
  const auth = () => ctx.auth
  const items = () => ctx.items

  /** GET /items?since=<rev> → { items, cursor }（cursor = change_log max(rev)；不含软删条目；仅本用户） */
  ctx.server.get('/api/v1/items', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const since = Number(req.query.get('since') ?? '0') || 0
    const logs = await db().get('change_log', { rev: { $gt: since }, userId: uid })
    const uuids = [...new Set(logs.map((l) => l.uuid))]
    const rows = uuids.length
      ? await db().get('items', { uuid: { $in: uuids }, userId: uid })
      : []
    const list = (rows as ItemRow[])
      .filter((r) => r.deletedAt === null)
      .map(serializeItem)
    const [last] = await db().get('change_log', {}, { sort: { rev: 'desc' }, limit: 1 })
    res.json({ items: list, cursor: last ? last.rev : 0 })
  })

  /** POST /items → 201（uuid 缺省服务端生成 uuid v4；归属当前用户） */
  ctx.server.post('/api/v1/items', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const body = await parseBody(req, res, itemInputSchema)
    if (!body) return
    const input = body as ItemInput
    const now = Date.now()
    const row: ItemRow = {
      uuid: items().newUuid(),
      userId: uid,
      name: input.name!,
      categoryId: input.categoryId ?? null,
      roomId: input.roomId ?? null,
      tagIds: input.tagIds ?? [],
      purchasePrice: input.purchasePrice ?? null,
      currency: input.currency ?? 'CNY',
      purchaseAt: input.purchaseAt == null ? null : BigInt(Math.round(input.purchaseAt)),
      channel: input.channel ?? null,
      coverImageHash: input.coverImageHash ?? null,
      notes: input.notes ?? null,
      createdAt: new Date(now),
      updatedAt: new Date(input.updatedAt ?? now),
      deletedAt: null,
    }
    await items().insert(row)
    res.status = 201
    res.json(serializeItem(row))
  })

  /** GET /items/:uuid — 仅本用户可见（他人的 uuid 与不存在的 uuid 同样 404） */
  ctx.server.get('/api/v1/items/:uuid', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const { uuid } = req.params as { uuid: string }
    const [row] = await db().get('items', { uuid, userId: uid }) as ItemRow[]
    if (!row || row.deletedAt !== null) {
      sendError(res, 404, 'not_found')
      return
    }
    res.json(serializeItem(row))
  })

  /** PUT /items/:uuid — LWW：客户端 updatedAt 严格更新才接受；非本用户条目 404 */
  ctx.server.put('/api/v1/items/:uuid', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const { uuid } = req.params as { uuid: string }
    const body = await parseBody(req, res, itemInputSchema)
    if (!body) return
    const input = body as ItemInput
    if (input.updatedAt === undefined) {
      sendError(res, 400, 'updatedAt_required', { detail: 'PUT must carry updatedAt for LWW' })
      return
    }
    const [row] = await db().get('items', { uuid, userId: uid }) as ItemRow[]
    if (!row || row.deletedAt !== null) {
      sendError(res, 404, 'not_found')
      return
    }
    const decision = lwwDecide('upsert', input.updatedAt, items().serverStateOf(row))
    if (!decision.accepted) {
      sendError(res, 409, 'stale_update', { server: serializeItem(row) })
      return
    }
    const cols = { ...items().columns(input), updatedAt: new Date(input.updatedAt) }
    await db().transact(async (tx) => {
      await tx.set('items', { uuid, userId: uid }, cols as never)
      await tx.create('change_log', { entity: 'item', uuid, op: 'upsert', userId: uid })
    })
    res.json(serializeItem({ ...row, ...cols } as ItemRow))
  })

  /** DELETE /items/:uuid — 软删（deletedAt + 墓碑 change_log），幂等；非本用户条目 404 */
  ctx.server.delete('/api/v1/items/:uuid', async (req, res) => {
    const uid = auth().requireUid(req, res)
    if (uid === undefined) return
    const { uuid } = req.params as { uuid: string }
    const [row] = await db().get('items', { uuid, userId: uid }) as ItemRow[]
    if (!row) {
      sendError(res, 404, 'not_found')
      return
    }
    if (row.deletedAt !== null) {
      res.json({ uuid, deletedAt: serializeItem(row).deletedAt })
      return
    }
    const now = new Date()
    await db().transact(async (tx) => {
      await tx.set('items', { uuid, userId: uid }, { deletedAt: now, updatedAt: now } as never)
      await tx.create('change_log', { entity: 'item', uuid, op: 'delete', userId: uid })
    })
    res.json({ uuid, deletedAt: now.toISOString() })
  })

  /** GET /categories — W1-lite 默认分类（公开：鉴权门禁豁免；数据由 database seed） */
  ctx.server.get('/api/v1/categories', async (_req, res) => {
    const rows = await db().get('categories', {}, { sort: { id: 'asc' } })
    res.json({ categories: rows.map((r) => ({ id: r.id, name: r.name })) })
  })
}

/**
 * W1.1 单测 — item_events：输入校验（zod）与序列化（Date → epoch ms），
 * 以及事件 push 复用 lwwDecide 时以 occurredAt 为时钟的语义文档化用例。
 * 运行：yarn test
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { eventInputSchema, pushEventChangeSchema, pushSchema, EVENT_TYPES } from '@thingory/shared'
import { serializeItemEvent } from '@thingory/shared'
import { lwwDecide } from '@thingory/shared'
import type { ItemEventRow } from '@thingory/shared'

const T0 = 1_700_000_000_000

// —— eventInputSchema ——

test('eventInputSchema: 合法 buy 事件（amount 非负整数）通过', () => {
  const parsed = eventInputSchema.parse({ type: 'buy', amount: 129900, occurredAt: T0, note: '京东' })
  assert.equal(parsed.type, 'buy')
  assert.equal(parsed.amount, 129900)
  assert.equal(parsed.occurredAt, T0)
})

test('eventInputSchema: occurredAt 缺省合法（服务端补 now）；ISO 字符串也能解析', () => {
  const noTime = eventInputSchema.safeParse({ type: 'repair', amount: 0 })
  assert.equal(noTime.success, true)
  const iso = eventInputSchema.safeParse({ type: 'sell', amount: 500, occurredAt: '2026-01-02T03:04:05.000Z' })
  assert.ok(iso.success)
  if (iso.success) assert.equal(iso.data.occurredAt, Date.parse('2026-01-02T03:04:05.000Z'))
})

test('eventInputSchema: 非法 type 拒绝（白名单）', () => {
  assert.equal(eventInputSchema.safeParse({ type: 'steal', amount: 1 }).success, false)
  assert.equal(eventInputSchema.safeParse({ type: 'BUY', amount: 1 }).success, false)
  assert.deepEqual([...EVENT_TYPES], ['buy', 'maintenance', 'repair', 'accessory', 'sell'])
})

test('eventInputSchema: amount 口径 — 必填、整数、非负（支出/收入均存正数）', () => {
  assert.equal(eventInputSchema.safeParse({ type: 'buy' }).success, false, 'amount 必填')
  assert.equal(eventInputSchema.safeParse({ type: 'buy', amount: -1 }).success, false, '负数拒绝')
  assert.equal(eventInputSchema.safeParse({ type: 'buy', amount: 1.5 }).success, false, '小数拒绝')
  assert.equal(eventInputSchema.safeParse({ type: 'sell', amount: 0 }).success, true, '0 合法')
})

test('eventInputSchema: note 超长拒绝', () => {
  assert.equal(eventInputSchema.safeParse({ type: 'buy', amount: 1, note: 'x'.repeat(1001) }).success, false)
})

// —— pushSchema 对 item_event 的接纳 ——

test('pushSchema: entity=item_event 的 upsert/delete 变更可通过校验', () => {
  const upsert = pushSchema.safeParse({
    changes: [{ entity: 'item_event', op: 'upsert', data: { uuid: 'e-1', itemUuid: 'i-1', type: 'buy', amount: 100, occurredAt: T0 } }],
  })
  assert.equal(upsert.success, true)
  const del = pushEventChangeSchema.safeParse({
    entity: 'item_event',
    op: 'delete',
    data: { uuid: 'e-1', occurredAt: T0 },
  })
  assert.equal(del.success, true, 'delete 只需 uuid + occurredAt（时钟）')
})

// —— 事件 push 的 LWW 语义（occurredAt 为时钟，复用同一纯函数） ——

test('event upsert 以 occurredAt 为时钟：严格更新才接受', () => {
  const server = { updatedAt: T0, deletedAt: null }
  assert.equal(lwwDecide('upsert', T0 + 1, server).accepted, true)
  const stale = lwwDecide('upsert', T0, server)
  assert.equal(stale.accepted, false)
  assert.equal(stale.reason, 'stale')
})

test('event delete 以 occurredAt 为时钟：平级删除胜（防僵尸复活）', () => {
  const d = lwwDecide('delete', T0, { updatedAt: T0, deletedAt: null })
  assert.deepEqual(d, { accepted: true, write: 'tombstone' })
})

// —— serializeItemEvent ——

test('serializeItemEvent: Date → epoch ms，note null 保留，输出不含 userId', () => {
  const row: ItemEventRow = {
    uuid: 'ev-1',
    itemUuid: 'it-1',
    userId: 7,
    type: 'sell',
    amount: 20000,
    occurredAt: new Date(T0),
    note: null,
  }
  const json = serializeItemEvent(row)
  assert.deepEqual(json, {
    uuid: 'ev-1',
    itemUuid: 'it-1',
    type: 'sell',
    amount: 20000,
    occurredAt: T0,
    note: null,
  })
  assert.equal('userId' in json, false, 'userId 不外发（客户端即本人）')
})

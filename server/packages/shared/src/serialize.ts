/**
 * Thingory W1 — 行 <-> JSON 序列化辅助（bigint / Date 与 JSON 的边界转换）。
 */
import type { ItemEventRow, ItemRow } from './types'

/** 宽松解析 epoch ms：Date | number(ms) | ISO 字符串 | bigint → number；无效返回 null */
export function toMs(value: unknown): number | null {
  if (value === null || value === undefined) return null
  if (value instanceof Date) {
    const t = value.getTime()
    return Number.isFinite(t) ? t : null
  }
  if (typeof value === 'bigint') return Number(value)
  if (typeof value === 'number' && Number.isFinite(value)) return Math.round(value)
  if (typeof value === 'string') {
    if (/^\d+$/.test(value)) return Number(value)
    const t = Date.parse(value)
    return Number.isNaN(t) ? null : t
  }
  return null
}

export function msToIso(value: unknown): string | null {
  const t = toMs(value)
  return t === null ? null : new Date(t).toISOString()
}

/** items 行 → API JSON（日期转 ISO，bigint 转 ms number） */
export function serializeItem(row: ItemRow) {
  return {
    uuid: row.uuid,
    name: row.name,
    categoryId: row.categoryId ?? null,
    roomId: row.roomId ?? null,
    tagIds: Array.isArray(row.tagIds) ? row.tagIds : [],
    purchasePrice: row.purchasePrice ?? null,
    currency: row.currency ?? 'CNY',
    purchaseAt: toMs(row.purchaseAt),
    channel: row.channel ?? null,
    coverImageHash: row.coverImageHash ?? null,
    notes: row.notes ?? null,
    createdAt: msToIso(row.createdAt),
    updatedAt: msToIso(row.updatedAt),
    deletedAt: msToIso(row.deletedAt),
  }
}

/**
 * item_events 行 → API JSON。
 * occurredAt 输出 epoch ms number（与 items.purchaseAt 口径一致；userId 不外发，客户端即本人）。
 */
export function serializeItemEvent(row: ItemEventRow) {
  return {
    uuid: row.uuid,
    itemUuid: row.itemUuid,
    type: row.type,
    /** 最小货币单位，恒为非负正数；方向（支出/收入）由 type 表达 */
    amount: row.amount ?? 0,
    occurredAt: toMs(row.occurredAt),
    note: row.note ?? null,
  }
}

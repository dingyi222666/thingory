/**
 * Thingory W1 — 请求体 zod 校验模式。
 */
import { z } from 'zod'

/** 时间字段：ISO 字符串或 epoch ms 数字 → 统一为 ms number（null 合法） */
const epochMs = z.union([z.number(), z.string()]).transform((v, ctx) => {
  if (typeof v === 'number' && Number.isFinite(v)) return Math.round(v)
  if (typeof v === 'string') {
    if (/^\d+$/.test(v)) return Number(v)
    const t = Date.parse(v)
    if (!Number.isNaN(t)) return t
  }
  ctx.addIssue({ code: 'custom', message: 'invalid datetime (expect ISO string or epoch ms)' })
  return z.NEVER
})

export const registerSchema = z.object({
  email: z.string().email().max(255),
  password: z.string().min(6).max(128),
})

export const loginSchema = z.object({
  email: z.string().max(255),
  password: z.string().min(1).max(128),
})

export const itemInputSchema = z.object({
  name: z.string().min(1).max(200),
  categoryId: z.number().int().nullable().optional(),
  roomId: z.string().max(36).nullable().optional(),
  tagIds: z.array(z.number().int()).optional(),
  purchasePrice: z.number().int().min(0).nullable().optional(),
  currency: z.enum(['CNY', 'USD']).optional(),
  purchaseAt: epochMs.nullable().optional(),
  channel: z.string().max(100).nullable().optional(),
  coverImageHash: z.string().length(64).nullable().optional(),
  notes: z.string().max(10000).nullable().optional(),
  /** LWW 时钟：POST 可省（服务端 now）；PUT / sync.push 必带 */
  updatedAt: epochMs.optional(),
})

export const pushItemChangeSchema = z.object({
  entity: z.literal('item'),
  op: z.enum(['upsert', 'delete']),
  data: z.object({
    uuid: z.string().min(1).max(36),
    name: z.string().min(1).max(200).optional(),
    categoryId: z.number().int().nullable().optional(),
    roomId: z.string().max(36).nullable().optional(),
    tagIds: z.array(z.number().int()).optional(),
    purchasePrice: z.number().int().min(0).nullable().optional(),
    currency: z.enum(['CNY', 'USD']).optional(),
    purchaseAt: epochMs.nullable().optional(),
    channel: z.string().max(100).nullable().optional(),
    coverImageHash: z.string().length(64).nullable().optional(),
    notes: z.string().max(10000).nullable().optional(),
    updatedAt: epochMs,
  }),
})

/** 事件类型：买/保养/维修/配件/卖出 */
export const EVENT_TYPES = ['buy', 'maintenance', 'repair', 'accessory', 'sell'] as const

/**
 * item_events 输入校验。
 * amount 口径：恒为非负整数（最小货币单位），支出为正、sell 收入也存正数，方向由 type 表达。
 */
export const eventInputSchema = z.object({
  type: z.enum(EVENT_TYPES),
  amount: z.number().int().min(0),
  /** 缺省 = 服务端 now */
  occurredAt: epochMs.optional(),
  note: z.string().max(1000).nullable().optional(),
})

/** sync.push 的 item_event 变更：occurredAt 兼作 LWW 时钟（事件无 updatedAt 字段） */
export const pushEventChangeSchema = z.object({
  entity: z.literal('item_event'),
  op: z.enum(['upsert', 'delete']),
  data: z.object({
    uuid: z.string().min(1).max(36),
    itemUuid: z.string().min(1).max(36).optional(),
    type: z.enum(EVENT_TYPES).optional(),
    amount: z.number().int().min(0).optional(),
    occurredAt: epochMs,
    note: z.string().max(1000).nullable().optional(),
  }),
})

export const pushSchema = z.object({
  changes: z.array(z.discriminatedUnion('entity', [pushItemChangeSchema, pushEventChangeSchema])).max(1000),
})

export const blobCheckSchema = z.object({
  hashes: z.array(z.string().regex(/^[0-9a-f]{64}$/)).max(1000),
})

export const sha256Pattern = /^[0-9a-f]{64}$/

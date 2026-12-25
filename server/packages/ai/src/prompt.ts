import { z } from 'zod'
import type { Box2D, ReceiptItem, ReceiptParseResult } from './types'

export const PHOTO_CATEGORIES = ['数码', '服饰', '家居', '户外', '其他'] as const

const box2dSchema = z
  .tuple([z.number(), z.number(), z.number(), z.number()])
  .nullable()
  .optional()
  .default(null)

/**
 * Accepts both major-unit decimal amounts (`paidAmount`, `estimatedAmount`, `orderPaidAmount`)
 * and legacy minor-unit integers (`paidPrice`, `estimatedPrice`, `orderPaid`).
 * Major-unit decimal fields take priority to eliminate 100x cent-conversion hallucinations.
 */
export const rawReceiptResultSchema = z.object({
  mode: z
    .enum(['order', 'photo'])
    .nullable()
    .optional()
    .transform((m) => m ?? 'order'),
  channel: z.string().nullable().optional().default(null),
  orderTime: z.string().nullable().optional().default(null),
  currency: z.enum(['CNY', 'USD']).nullable().optional().default(null),
  orderPaidAmount: z.number().nullable().optional().default(null),
  orderPaid: z.number().nullable().optional().default(null),
  items: z.array(
    z.object({
      name: z.string(),
      paidAmount: z.number().nullable().optional().default(null),
      paidPrice: z.number().nullable().optional().default(null),
      quantity: z.number().nullable().optional().default(1),
      shop: z.string().nullable().optional().default(null),
      purchasedAt: z.string().nullable().optional().default(null),
      confidence: z.number().optional().default(0.8),
      brand: z.string().nullable().optional().default(null),
      model: z.string().nullable().optional().default(null),
      category: z.string().nullable().optional().default(null),
      color: z.string().nullable().optional().default(null),
      description: z.string().nullable().optional().default(null),
      estimatedAmount: z.number().nullable().optional().default(null),
      estimatedPrice: z.number().nullable().optional().default(null),
      estimateNote: z.string().nullable().optional().default(null),
      box_2d: box2dSchema,
    }),
  ),
})

export const segmentSchema = z.array(
  z.object({
    label: z.string(),
    box_2d: z.tuple([z.number(), z.number(), z.number(), z.number()]),
    mask: z.string().nullable().optional(),
  }),
)

export function buildParsePrompt(categories: readonly string[] = PHOTO_CATEGORIES): string {
  const catList = categories.length > 0 ? categories : PHOTO_CATEGORIES
  return `你是专业家当资产录入助手。请判断图片类型并严格按 JSON 输出，禁止输出 Markdown 代码块或任何解释文字。

先判断 mode（必填）：
- "order"：电商订单截图、支付账单、纸质小票、发票（图中包含价格/店铺/订单文字）
- "photo"：实物商品照片（图中无订单价格文字，主体是一个或多个实物物品）

所有金额字段使用「主货币单位数字」（如 ¥1,899.00 填 1899，¥29.90 填 29.9，$129.99 填 129.99），不要换算成分；看不出填 null，禁止填 0。

【mode="order" 规则】
- channel: 平台名（如 淘宝、京东、拼多多、Apple Store、Amazon），看不出填 null
- orderTime: 订单日期 YYYY-MM-DD（仅允许日期文本），看不出填 null
- currency: "CNY" 或 "USD"，看不出填 null
- orderPaidAmount: 订单实付总额（主单位数字），看不出填 null
- items: 商品数组。每项包含：
  - name: 精简清晰的商品名称（去掉促销词/满减广告语）
  - paidAmount: 单品实付价（主单位数字），看不出填 null
  - quantity: 购买数量，默认 1
  - shop: 店铺名称，看不出填 null
  - purchasedAt: YYYY-MM-DD，看不出填 null
  - category: 从 [${catList.join('、')}] 中选最贴切的一个，无法判断填 null
  - box_2d: 图中该商品缩略图的归一化边界框 [ymin, xmin, ymax, xmax]（0-1000 整数）；找不到缩略图填 null
  - confidence: 0-1 自评置信度
  - brand/model/color/description/estimatedAmount/estimateNote 填 null

【mode="photo" 规则】
识别图中核心商品主体，items 输出恰好 1 个商品：
- name: 品牌+型号+品类完整名（如 "Sony WH-1000XM5 头戴式降噪耳机"）
- brand / model / color: 尽量准确识别，不确定填 null
- category: 从 [${catList.join('、')}] 中选最贴切的一个
- quantity: 同款数量，默认 1
- description: 一句话外观/规格特征描述
- estimatedAmount: 市场参考单价（主单位数字，如 1899）；毫无把握填 null
- estimateNote: 估价依据一句话；estimatedAmount 为 null 时本项也填 null
- box_2d: 图中该商品主体的紧致归一化边界框 [ymin, xmin, ymax, xmax]（0-1000 整数）
- paidAmount / shop / purchasedAt / channel / orderTime / orderPaidAmount 一律填 null
- currency: 按销售地习惯填 "CNY" 或 "USD"
- confidence: 0-1 自评置信度

必须严格返回以下 JSON 结构：
{
  "mode": "order" | "photo",
  "channel": string | null,
  "orderTime": string | null,
  "currency": "CNY" | "USD" | null,
  "orderPaidAmount": number | null,
  "items": [
    {
      "name": string,
      "paidAmount": number | null,
      "quantity": number | null,
      "shop": string | null,
      "purchasedAt": string | null,
      "confidence": number,
      "brand": string | null,
      "model": string | null,
      "category": string | null,
      "color": string | null,
      "description": string | null,
      "estimatedAmount": number | null,
      "estimateNote": string | null,
      "box_2d": [number, number, number, number] | null
    }
  ]
}`
}

export function buildSegmentPrompt(label: string): string {
  return `Give the segmentation masks for the "${label}" in the image.
Output ONLY a JSON array (no markdown fence). Each entry:
{"label": string, "box_2d": [ymin, xmin, ymax, xmax], "mask": string}
- box_2d coordinates are normalized to 0-1000.
- "mask" is a PNG image encoded as a data URL ("data:image/png;base64,...") with the same aspect ratio as the input image, where the masked object area is white (255) and the background is black (0).
If no "${label}" is found, output [].`
}

/** Extract JSON from raw model text, stripping optional markdown fences or stray prose. */
export function extractJsonPayload(text: string): unknown {
  const trimmed = text.trim()
  if (!trimmed) throw new Error('empty model response')

  const fenceMatch = /```(?:json)?\s*([\s\S]*?)```/i.exec(trimmed)
  const candidate = fenceMatch ? fenceMatch[1].trim() : trimmed
  try {
    return JSON.parse(candidate)
  } catch {
    const objStart = candidate.indexOf('{')
    const arrStart = candidate.indexOf('[')
    const start =
      objStart >= 0 && arrStart >= 0 ? Math.min(objStart, arrStart) : Math.max(objStart, arrStart)
    if (start < 0) throw new Error('no JSON structure found in model response')
    const open = candidate[start]
    const close = open === '{' ? '}' : ']'
    const end = candidate.lastIndexOf(close)
    if (end <= start) throw new Error('unterminated JSON structure in model response')
    return JSON.parse(candidate.slice(start, end + 1))
  }
}

export function majorAmountToMinor(amount: number | null | undefined): number | null {
  if (amount == null || !Number.isFinite(amount) || amount < 0) return null
  return Math.round(amount * 100)
}

export function isValidBox2d(box: readonly number[] | null | undefined): box is Box2D {
  if (!box || box.length !== 4) return false
  const [ymin, xmin, ymax, xmax] = box
  if (![ymin, xmin, ymax, xmax].every((n) => Number.isFinite(n))) return false
  const clamped = [ymin, xmin, ymax, xmax].every((n) => n >= 0 && n <= 1000)
  return clamped && ymax - ymin >= 10 && xmax - xmin >= 10
}

export function normalizeRawParseResult(raw: unknown): ReceiptParseResult {
  const parsed = rawReceiptResultSchema.safeParse(raw)
  if (!parsed.success) {
    throw new Error(`parse-receipt schema mismatch: ${parsed.error.issues.map((i) => i.path.join('.')).join(';')}`)
  }
  const data = parsed.data
  const orderPaid =
    data.orderPaidAmount != null ? majorAmountToMinor(data.orderPaidAmount) : data.orderPaid

  const items: ReceiptItem[] = data.items.map((it) => ({
    name: it.name,
    paidPrice: it.paidAmount != null ? majorAmountToMinor(it.paidAmount) : it.paidPrice,
    quantity: it.quantity,
    shop: it.shop,
    purchasedAt: it.purchasedAt,
    confidence: Math.min(1, Math.max(0, Number.isFinite(it.confidence) ? it.confidence : 0.8)),
    brand: it.brand,
    model: it.model,
    category: it.category,
    color: it.color,
    description: it.description,
    estimatedPrice:
      it.estimatedAmount != null ? majorAmountToMinor(it.estimatedAmount) : it.estimatedPrice,
    estimateNote: it.estimateNote,
    box_2d: isValidBox2d(it.box_2d)
      ? [Math.round(it.box_2d[0]), Math.round(it.box_2d[1]), Math.round(it.box_2d[2]), Math.round(it.box_2d[3])]
      : null,
  }))

  return sanitizeParsed({
    mode: data.mode,
    channel: data.channel,
    orderTime: data.orderTime,
    currency: data.currency,
    orderPaid,
    items,
  })
}

const DATE_PREFIX_RE = /^\d{4}-\d{2}-\d{2}/
const NULLISH_STRING_RE = /^(null|none|n\/a|无|没有|未知|不确定)?$/i

function dateOrNull(v: string | null): string | null {
  if (!v) return null
  return DATE_PREFIX_RE.test(v.trim()) ? v.trim() : null
}

function stringOrNull(v: string | null): string | null {
  const s = v?.trim()
  if (!s || NULLISH_STRING_RE.test(s)) return null
  return s
}

function priceOrNull(v: number | null): number | null {
  return v !== null && Number.isFinite(v) && v >= 0 ? Math.round(v) : null
}

function sanitizeProfileText<T extends {
  shop: string | null
  brand: string | null
  model: string | null
  category: string | null
  color: string | null
  description: string | null
  estimateNote: string | null
}>(item: T): T {
  return {
    ...item,
    shop: stringOrNull(item.shop),
    brand: stringOrNull(item.brand),
    model: stringOrNull(item.model),
    category: stringOrNull(item.category),
    color: stringOrNull(item.color),
    description: stringOrNull(item.description),
    estimateNote: stringOrNull(item.estimateNote),
  }
}

export function sanitizeParsed<T extends {
  mode: 'order' | 'photo'
  channel: string | null
  orderTime: string | null
  orderPaid: number | null
  items: Array<{
    shop: string | null
    purchasedAt: string | null
    paidPrice: number | null
    estimatedPrice: number | null
    brand: string | null
    model: string | null
    category: string | null
    color: string | null
    description: string | null
    estimateNote: string | null
    box_2d?: Box2D | null
  }>
}>(raw: T): T {
  const mode = raw.mode
  const items = raw.items.map((it) => {
    const clean = {
      ...it,
      purchasedAt: dateOrNull(it.purchasedAt),
      paidPrice: priceOrNull(it.paidPrice),
      estimatedPrice: priceOrNull(it.estimatedPrice),
      ...(it.box_2d !== undefined ? { box_2d: isValidBox2d(it.box_2d) ? it.box_2d : null } : {}),
    }
    if (mode === 'photo') {
      clean.paidPrice = null
      return sanitizeProfileText({ ...clean, shop: null })
    }
    return sanitizeProfileText(clean)
  })
  if (mode === 'photo') {
    return { ...raw, channel: null, orderTime: null, orderPaid: null, items }
  }
  return {
    ...raw,
    channel: stringOrNull(raw.channel),
    orderTime: dateOrNull(raw.orderTime),
    orderPaid: priceOrNull(raw.orderPaid),
    items,
  }
}

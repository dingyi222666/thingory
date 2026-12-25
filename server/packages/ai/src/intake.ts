import { randomUUID } from 'node:crypto'
import type { Context } from 'cordis'
import { sendError, serializeItem } from '@thingory/shared'
import type { ItemRow } from '@thingory/shared'
import { runCutoutPipeline } from './cutout'
import { createAiProvider, parseCutoutStrategy } from './factory'
import { prepareImageForAi } from './preprocess'
import { errReason, withRetry } from './retry'
import type { AiUsage, CutoutResultMode, ReceiptItem, ReceiptParseResult } from './types'

export type SegmentMode = 'first' | 'all' | 'none'

export const SEGMENT_ALL_CAP = 5

export function parseSegmentMode(raw: string | null | undefined): SegmentMode {
  const v = raw?.trim().toLowerCase()
  return v === 'all' || v === 'none' ? v : 'first'
}

export function planSegmentIndexes(mode: SegmentMode, itemCount: number): number[] {
  if (itemCount <= 0 || mode === 'none') return []
  if (mode === 'first') return [0]
  return Array.from({ length: Math.min(itemCount, SEGMENT_ALL_CAP) }, (_, i) => i)
}

export function purchasedAtToMs(value: string | null): number | null {
  if (!value) return null
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(value.trim())
  if (!m) return null
  const [y, mo, d] = [Number(m[1]), Number(m[2]), Number(m[3])]
  const t = Date.UTC(y, mo - 1, d)
  const dt = new Date(t)
  if (dt.getUTCFullYear() !== y || dt.getUTCMonth() !== mo - 1 || dt.getUTCDate() !== d) return null
  return t
}

export function normalizePrice(v: number | null): number | null {
  if (v === null || !Number.isFinite(v)) return null
  const n = Math.round(v)
  return n < 0 ? null : n
}

export function normalizeName(name: string): string {
  const s = name.replace(/\s+/g, ' ').trim().slice(0, 200)
  return s || '未命名商品'
}

export function channelOf(shop: string | null, channel: string | null): string | null {
  const s = (shop ?? channel ?? '').trim().slice(0, 100)
  return s || null
}

export function currencyOf(c: 'CNY' | 'USD' | null): string {
  return c ?? 'CNY'
}

export interface CategoryOption {
  id: number
  name: string
}

export function matchCategoryId(rows: CategoryOption[], label: string | null): number | null {
  const s = (label ?? '').trim()
  if (!s) return null
  const exact = rows.find((r) => r.name === s)
  if (exact) return exact.id
  const partial = rows.find((r) => s.includes(r.name) || r.name.includes(s))
  return partial?.id ?? null
}

export function buildPhotoNotes(
  item: {
    brand: string | null
    model: string | null
    color: string | null
    quantity: number | null
    description: string | null
    estimatedPrice: number | null
    estimateNote: string | null
    confidence: number
  },
  currency: string,
): string | null {
  const parts: string[] = []
  if (item.brand) parts.push(`品牌：${item.brand}`)
  if (item.model) parts.push(`型号：${item.model}`)
  if (item.color) parts.push(`颜色：${item.color}`)
  if (item.quantity !== null && item.quantity > 1) parts.push(`数量：${item.quantity}`)
  if (item.description) parts.push(item.description)
  if (item.estimatedPrice !== null) {
    const basis = item.estimateNote ? `，${item.estimateNote}` : ''
    const symbol = currency === 'USD' ? '$' : '¥'
    parts.push(`AI 参考估价 ${symbol}${(item.estimatedPrice / 100).toFixed(2)}${basis}`)
  }
  parts.push(`置信度 ${Math.round(item.confidence * 100)}%`)
  return parts.length > 0 ? `AI 拍照识别 · ${parts.join(' · ')}` : null
}

export function buildIntakeItemRow(input: {
  uid: number
  item: ReceiptItem
  parsed: ReceiptParseResult
  coverImageHash: string | null
  categoryId?: number | null
  now?: number
}): ItemRow {
  const now = input.now ?? Date.now()
  const isPhoto = input.parsed.mode === 'photo'
  const paidOrEstimate =
    normalizePrice(input.item.paidPrice) ?? (isPhoto ? normalizePrice(input.item.estimatedPrice) : null)
  const currency = currencyOf(input.parsed.currency)
  // Order mode keeps categoryId null unless explicitly matched from model category in photo mode
  // (existing unit test contract expects order mode categoryId to stay null if item.category is null)
  const resolvedCategoryId = isPhoto
    ? input.categoryId ?? null
    : input.item.category
      ? input.categoryId ?? null
      : null

  return {
    uuid: randomUUID(),
    userId: input.uid,
    name: normalizeName(input.item.name),
    categoryId: resolvedCategoryId,
    roomId: null,
    tagIds: [],
    purchasePrice: paidOrEstimate,
    currency,
    purchaseAt: purchasedAtToMs(input.item.purchasedAt ?? input.parsed.orderTime),
    channel: channelOf(input.item.shop, input.parsed.channel),
    coverImageHash: input.coverImageHash,
    notes: isPhoto ? buildPhotoNotes(input.item, currency) : null,
    createdAt: new Date(now),
    updatedAt: new Date(now),
    deletedAt: null,
  }
}

export function registerIntakeRoutes(ctx: Context): void {
  const log = () => ctx.logger('thingory:ai')

  ctx.server.post('/api/v1/ai/intake', async (req, res) => {
    const uid = ctx.auth.requireUid(req, res)
    if (uid === undefined) return

    const bytes = Buffer.from(await req.bytes())
    if (bytes.length === 0) {
      sendError(res, 400, 'empty_image')
      return
    }
    const mimeType = req.headers.get('content-type')?.split(';')[0]?.trim() || 'image/png'
    const providerOverride = req.headers.get('x-thingory-ai-provider')?.trim() || undefined
    const byok = req.headers.get('x-thingory-ai-key')?.trim() || undefined
    const modelOverride = req.headers.get('x-thingory-ai-model')?.trim() || undefined
    const baseUrlOverride = req.headers.get('x-thingory-ai-base-url')?.trim() || undefined
    const segMode = parseSegmentMode(req.headers.get('x-thingory-ai-segment'))
    const cutoutStrategy = parseCutoutStrategy(
      req.headers.get('x-thingory-ai-cutout') ?? process.env.AI_CUTOUT_STRATEGY,
    )
    const rembgUrl = process.env.REMBG_URL?.trim() || undefined

    let provider
    try {
      provider = createAiProvider({
        provider: providerOverride,
        apiKey: byok,
        model: modelOverride,
        baseUrl: baseUrlOverride,
      })
    } catch (err) {
      sendError(res, errReason(err).includes('missing ') ? 400 : 500, 'ai_not_configured', {
        reason: errReason(err),
      })
      return
    }

    const t0 = Date.now()
    const prepared = await prepareImageForAi(bytes, { fallbackMime: mimeType })

    let categories: CategoryOption[] = []
    try {
      categories = (await ctx.db.get('categories', {})) as CategoryOption[]
    } catch (err) {
      log().warn('categories query failed: %s', errReason(err))
    }

    let parsed
    try {
      parsed = await withRetry(() =>
        provider.parseReceipt(prepared.inferenceBuffer, {
          mimeType: prepared.inferenceMime,
          categories: categories.map((c) => c.name),
        }),
      )
    } catch (err) {
      res.status = 502
      res.json({ error: 'ai_upstream_failed', reason: errReason(err) })
      return
    }

    const segIdx = new Set(planSegmentIndexes(segMode, parsed.result.items.length))
    const itemsOut: ReturnType<typeof serializeItem>[] = []
    const created: Array<
      | { uuid: string; name: string; cutout: { mode: CutoutResultMode; hash?: string }; status: 'created' }
      | { name: string; status: 'failed'; reason: string }
    > = []
    const segUsage: AiUsage[] = []

    for (let i = 0; i < parsed.result.items.length; i++) {
      const ri = parsed.result.items[i]
      let mode: CutoutResultMode = 'none'
      let coverHash: string | null = null

      if (segIdx.has(i)) {
        const cut = await runCutoutPipeline({
          source: prepared.orientedSource,
          inferenceImage: prepared.inferenceBuffer,
          inferenceMime: prepared.inferenceMime,
          label: ri.name,
          hintBox: ri.box_2d,
          provider,
          strategy: cutoutStrategy,
          rembgUrl,
          warn: (m) => log().warn('intake[%d]: %s', i, m),
        })
        if (cut.usage) segUsage.push(cut.usage)
        mode = cut.mode
        if (cut.png) {
          try {
            coverHash = (await ctx.blobs.put(cut.png, 'image/png')).hash
          } catch (err) {
            log().warn('intake[%d]: blob put failed: %s', i, errReason(err))
            mode = 'none'
            coverHash = null
          }
        }
      }

      const row = buildIntakeItemRow({
        uid,
        item: ri,
        parsed: parsed.result,
        coverImageHash: coverHash,
        categoryId: matchCategoryId(categories, ri.category),
      })
      try {
        await ctx.items.insert(row)
        itemsOut.push(serializeItem(row))
        created.push({
          uuid: row.uuid,
          name: row.name,
          cutout: mode === 'none' ? { mode } : { mode, hash: coverHash! },
          status: 'created',
        })
      } catch (err) {
        created.push({ name: row.name, status: 'failed', reason: errReason(err) })
      }
    }

    res.status = 201
    res.json({
      items: itemsOut,
      created,
      usage: { parse: parsed.usage, segment: segUsage, totalMs: Date.now() - t0 },
    })
  })
}

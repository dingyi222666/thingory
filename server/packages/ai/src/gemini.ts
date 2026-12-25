import { GoogleGenAI, Type } from '@google/genai'
import {
  buildParsePrompt,
  buildSegmentPrompt,
  extractJsonPayload,
  normalizeRawParseResult,
  segmentSchema,
} from './prompt'
import type { AiCallOptions, AiProvider, AiUsage, ReceiptParseResult, SegmentObject } from './types'

export const MODEL_CANDIDATES = [
  'gemini-2.5-flash',
  'gemini-2.5-pro',
  'gemini-2.0-flash',
] as const

export interface GeminiProviderConfig {
  apiKey: string
  baseUrl?: string
  model?: string
}

export class GeminiProvider implements AiProvider {
  readonly kind = 'gemini' as const
  readonly supportsMask = true
  private readonly client: GoogleGenAI
  private readonly preferred: string | null
  private stickyModel: string | null = null

  constructor(cfg: GeminiProviderConfig) {
    this.client = new GoogleGenAI({
      apiKey: cfg.apiKey,
      ...(cfg.baseUrl ? { httpOptions: { baseUrl: cfg.baseUrl } } : {}),
    })
    this.preferred = cfg.model ?? null
  }

  private async generate(model: string, parts: unknown[], config: Record<string, unknown>, opts?: AiCallOptions) {
    return this.client.models.generateContent({
      model: opts?.model ?? model,
      contents: [{ role: 'user', parts }] as never,
      config: config as never,
    })
  }

  private async generateWithFallback(
    parts: unknown[],
    config: Record<string, unknown>,
    opts?: AiCallOptions,
  ): Promise<{ response: Awaited<ReturnType<GeminiProvider['generate']>>; model: string }> {
    if (opts?.model) {
      const r = await this.generate(opts.model, parts, config, opts)
      return { response: r, model: opts.model }
    }
    const chain = this.stickyModel ? [this.stickyModel] : [...MODEL_CANDIDATES]
    if (this.preferred && !chain.includes(this.preferred)) chain.unshift(this.preferred)
    let lastErr: unknown
    for (const model of chain) {
      try {
        const r = await this.generate(model, parts, config, opts)
        this.stickyModel = model
        return { response: r, model }
      } catch (err) {
        lastErr = err
        const msg = err instanceof Error ? err.message : String(err)
        if (!/404|not.?found|model_not_found/i.test(msg)) throw err
      }
    }
    throw lastErr instanceof Error ? lastErr : new Error(String(lastErr))
  }

  private usageOf(model: string, ms: number, usage: unknown): AiUsage {
    const u = (usage ?? {}) as { promptTokenCount?: number; totalTokenCount?: number }
    return {
      provider: this.kind,
      model,
      promptTokens: u.promptTokenCount ?? 0,
      totalTokens: u.totalTokenCount ?? 0,
      ms,
    }
  }

  private imagePart(image: Buffer, opts?: AiCallOptions) {
    return {
      inlineData: {
        mimeType: opts?.mimeType ?? 'image/webp',
        data: image.toString('base64'),
      },
    }
  }

  async parseReceipt(
    image: Buffer,
    opts?: AiCallOptions,
  ): Promise<{ result: ReceiptParseResult; usage: AiUsage }> {
    const t0 = Date.now()
    const prompt = buildParsePrompt(opts?.categories)
    const { response, model } = await this.generateWithFallback(
      [this.imagePart(image, opts), { text: prompt }],
      {
        responseMimeType: 'application/json',
        responseSchema: {
          type: Type.OBJECT,
          properties: {
            mode: { type: Type.STRING, enum: ['order', 'photo'], nullable: false },
            channel: { type: Type.STRING, nullable: true },
            orderTime: { type: Type.STRING, nullable: true },
            currency: { type: Type.STRING, enum: ['CNY', 'USD'], nullable: true },
            orderPaidAmount: { type: Type.NUMBER, nullable: true },
            items: {
              type: Type.ARRAY,
              items: {
                type: Type.OBJECT,
                properties: {
                  name: { type: Type.STRING, nullable: false },
                  paidAmount: { type: Type.NUMBER, nullable: true },
                  quantity: { type: Type.INTEGER, nullable: true },
                  shop: { type: Type.STRING, nullable: true },
                  purchasedAt: { type: Type.STRING, nullable: true },
                  confidence: { type: Type.NUMBER, nullable: false },
                  brand: { type: Type.STRING, nullable: true },
                  model: { type: Type.STRING, nullable: true },
                  category: { type: Type.STRING, nullable: true },
                  color: { type: Type.STRING, nullable: true },
                  description: { type: Type.STRING, nullable: true },
                  estimatedAmount: { type: Type.NUMBER, nullable: true },
                  estimateNote: { type: Type.STRING, nullable: true },
                  box_2d: {
                    type: Type.ARRAY,
                    nullable: true,
                    items: { type: Type.INTEGER, nullable: false },
                  },
                },
                required: ['name', 'confidence'],
              },
            },
          },
          required: ['mode', 'items'],
        },
      },
      opts,
    )
    const ms = Date.now() - t0
    const raw = extractJsonPayload(response.text ?? '')
    return {
      result: normalizeRawParseResult(raw),
      usage: this.usageOf(model, ms, response.usageMetadata),
    }
  }

  async segment(
    image: Buffer,
    label: string,
    opts?: AiCallOptions,
  ): Promise<{ objects: SegmentObject[]; usage: AiUsage }> {
    const t0 = Date.now()
    const { response, model } = await this.generateWithFallback(
      [this.imagePart(image, opts), { text: buildSegmentPrompt(label) }],
      {
        responseMimeType: 'application/json',
        responseSchema: {
          type: Type.ARRAY,
          items: {
            type: Type.OBJECT,
            properties: {
              label: { type: Type.STRING, nullable: false },
              box_2d: {
                type: Type.ARRAY,
                nullable: false,
                items: { type: Type.INTEGER, nullable: false },
              },
              mask: { type: Type.STRING, nullable: true },
            },
            required: ['label', 'box_2d', 'mask'],
          },
        },
      },
      opts,
    )
    const ms = Date.now() - t0
    const raw = extractJsonPayload(response.text ?? '')
    const parsed = segmentSchema.safeParse(raw)
    if (!parsed.success) {
      throw new Error(`gemini: segment schema mismatch: ${parsed.error.issues.map((i) => i.path.join('.')).join(';')}`)
    }
    const objects: SegmentObject[] = parsed.data.map((o) => ({
      label: o.label,
      box_2d: [o.box_2d[0], o.box_2d[1], o.box_2d[2], o.box_2d[3]],
      mask: o.mask ?? null,
    }))
    return { objects, usage: this.usageOf(model, ms, response.usageMetadata) }
  }
}

export function resolveProviderConfig(overrides: { apiKey?: string; model?: string; baseUrl?: string } = {}): GeminiProviderConfig {
  const apiKey = overrides.apiKey ?? process.env.GEMINI_API_KEY
  if (!apiKey) throw new Error('missing GEMINI_API_KEY (env) or x-thingory-ai-key (BYOK header)')
  return {
    apiKey,
    baseUrl: overrides.baseUrl ?? (process.env.GEMINI_BASE_URL || undefined),
    model: overrides.model ?? (process.env.GEMINI_MODEL || undefined),
  }
}

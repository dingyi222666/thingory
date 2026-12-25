export type AiProviderKind = 'gemini' | 'openai' | 'qwen-vl'

export type CutoutStrategy = 'auto' | 'rembg' | 'mask' | 'crop' | 'none'

export type CutoutResultMode = 'rembg' | 'mask' | 'crop' | 'none'

export type ParseMode = 'order' | 'photo'

export type Box2D = [number, number, number, number]

export interface ReceiptItem {
  name: string
  paidPrice: number | null
  quantity: number | null
  shop: string | null
  purchasedAt: string | null
  confidence: number
  brand: string | null
  model: string | null
  category: string | null
  color: string | null
  description: string | null
  estimatedPrice: number | null
  estimateNote: string | null
  box_2d?: Box2D | null
}

export interface ReceiptParseResult {
  mode: ParseMode
  channel: string | null
  orderTime: string | null
  currency: 'CNY' | 'USD' | null
  orderPaid: number | null
  items: ReceiptItem[]
}

export interface SegmentObject {
  label: string
  box_2d: Box2D
  mask: string | null
}

export interface AiUsage {
  provider?: AiProviderKind
  model: string
  promptTokens: number
  totalTokens: number
  ms: number
}

export interface AiCallOptions {
  apiKey?: string
  model?: string
  mimeType?: string
  categories?: string[]
  timeoutMs?: number
}

export interface AiProvider {
  readonly kind: AiProviderKind
  readonly supportsMask: boolean
  parseReceipt(image: Buffer, opts?: AiCallOptions): Promise<{ result: ReceiptParseResult; usage: AiUsage }>
  segment?(image: Buffer, label: string, opts?: AiCallOptions): Promise<{ objects: SegmentObject[]; usage: AiUsage }>
}

export interface AiRuntimeOverrides {
  provider?: string
  apiKey?: string
  model?: string
  baseUrl?: string
}

export interface AiStatus {
  provider: AiProviderKind
  model: string
  configured: boolean
  supportsMask: boolean
  cutoutStrategy: CutoutStrategy
  rembgConfigured: boolean
}

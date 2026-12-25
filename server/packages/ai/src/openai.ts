import { buildParsePrompt, extractJsonPayload, normalizeRawParseResult } from './prompt'
import type { AiCallOptions, AiProvider, AiProviderKind, AiUsage, ReceiptParseResult } from './types'

export interface OpenAiCompatibleConfig {
  kind: Extract<AiProviderKind, 'openai' | 'qwen-vl'>
  apiKey: string
  baseUrl: string
  model: string
}

interface ChatCompletionResponse {
  model?: string
  choices?: Array<{
    message?: {
      content?: string | Array<{ type?: string; text?: string }>
    }
  }>
  usage?: {
    prompt_tokens?: number
    total_tokens?: number
  }
  error?: { message?: string }
}

function readMessageText(data: ChatCompletionResponse): string {
  const content = data.choices?.[0]?.message?.content
  if (typeof content === 'string') return content
  if (Array.isArray(content)) {
    return content
      .map((part) => (typeof part.text === 'string' ? part.text : ''))
      .join('')
  }
  return ''
}

export class OpenAiCompatibleProvider implements AiProvider {
  readonly kind: Extract<AiProviderKind, 'openai' | 'qwen-vl'>
  readonly supportsMask = false
  private readonly cfg: OpenAiCompatibleConfig

  constructor(cfg: OpenAiCompatibleConfig) {
    this.kind = cfg.kind
    this.cfg = {
      ...cfg,
      baseUrl: cfg.baseUrl.replace(/\/+$/, ''),
    }
  }

  private async request(
    body: Record<string, unknown>,
    timeoutMs: number,
  ): Promise<ChatCompletionResponse> {
    const res = await fetch(`${this.cfg.baseUrl}/chat/completions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${this.cfg.apiKey}`,
      },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(timeoutMs),
    })
    const text = await res.text()
    let json: ChatCompletionResponse | null = null
    try {
      json = JSON.parse(text) as ChatCompletionResponse
    } catch {
      json = null
    }
    if (!res.ok) {
      const msg = json?.error?.message ?? (text.slice(0, 200) || res.statusText)
      throw new Error(`${this.kind} HTTP ${res.status}: ${msg}`)
    }
    if (!json) throw new Error(`${this.kind}: invalid JSON response`)
    return json
  }

  async parseReceipt(
    image: Buffer,
    opts?: AiCallOptions,
  ): Promise<{ result: ReceiptParseResult; usage: AiUsage }> {
    const t0 = Date.now()
    const model = opts?.model ?? this.cfg.model
    const mime = opts?.mimeType ?? 'image/webp'
    const dataUrl = `data:${mime};base64,${image.toString('base64')}`
    const prompt = buildParsePrompt(opts?.categories)
    const timeoutMs = opts?.timeoutMs ?? 60_000

    const baseBody = {
      model,
      temperature: 0.1,
      messages: [
        {
          role: 'user',
          content: [
            { type: 'image_url', image_url: { url: dataUrl } },
            { type: 'text', text: prompt },
          ],
        },
      ],
    }

    let data: ChatCompletionResponse
    try {
      data = await this.request({ ...baseBody, response_format: { type: 'json_object' } }, timeoutMs)
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err)
      if (/response_format|json_object|400/i.test(msg)) {
        data = await this.request(baseBody, timeoutMs)
      } else {
        throw err
      }
    }

    const ms = Date.now() - t0
    const raw = extractJsonPayload(readMessageText(data))
    const result = normalizeRawParseResult(raw)
    const usage: AiUsage = {
      provider: this.kind,
      model: data.model ?? model,
      promptTokens: data.usage?.prompt_tokens ?? 0,
      totalTokens: data.usage?.total_tokens ?? 0,
      ms,
    }
    return { result, usage }
  }
}

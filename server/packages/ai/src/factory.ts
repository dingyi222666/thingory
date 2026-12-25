import { GeminiProvider, MODEL_CANDIDATES } from './gemini'
import { OpenAiCompatibleProvider } from './openai'
import type { AiProvider, AiProviderKind, AiRuntimeOverrides, AiStatus, CutoutStrategy } from './types'

const DASHSCOPE_DEFAULT_BASE_URL = 'https://dashscope.aliyuncs.com/compatible-mode/v1'
const DASHSCOPE_DEFAULT_MODEL = 'qwen-vl-max-latest'
const OPENAI_DEFAULT_BASE_URL = 'https://api.openai.com/v1'
const OPENAI_DEFAULT_MODEL = 'gpt-4o-mini'

export function normalizeProviderKind(raw?: string | null): AiProviderKind | null {
  const v = raw?.trim().toLowerCase()
  if (!v) return null
  if (v === 'gemini' || v === 'google') return 'gemini'
  if (v === 'qwen-vl' || v === 'qwen' || v === 'dashscope' || v === 'bailian') return 'qwen-vl'
  if (v === 'openai' || v === 'openai-compatible' || v === 'custom') return 'openai'
  return null
}

export function parseCutoutStrategy(raw?: string | null): CutoutStrategy {
  const v = raw?.trim().toLowerCase()
  if (v === 'rembg' || v === 'local') return 'rembg'
  if (v === 'mask' || v === 'gemini-mask') return 'mask'
  if (v === 'crop' || v === 'bbox') return 'crop'
  if (v === 'none') return 'none'
  return 'auto'
}

export function resolveProviderKind(
  overrides: Pick<AiRuntimeOverrides, 'provider'> = {},
  env: NodeJS.ProcessEnv = process.env,
): AiProviderKind {
  const explicit = normalizeProviderKind(overrides.provider) ?? normalizeProviderKind(env.AI_PROVIDER)
  if (explicit) return explicit
  if (!env.GEMINI_API_KEY && env.DASHSCOPE_API_KEY) return 'qwen-vl'
  if (!env.GEMINI_API_KEY && (env.OPENAI_API_KEY || env.AI_API_KEY)) return 'openai'
  return 'gemini'
}

export function createAiProvider(
  overrides: AiRuntimeOverrides = {},
  env: NodeJS.ProcessEnv = process.env,
): AiProvider {
  const kind = resolveProviderKind(overrides, env)

  if (kind === 'qwen-vl') {
    const apiKey = overrides.apiKey ?? env.DASHSCOPE_API_KEY ?? env.AI_API_KEY
    if (!apiKey) {
      throw new Error('missing DASHSCOPE_API_KEY (env) or x-thingory-ai-key (BYOK header)')
    }
    return new OpenAiCompatibleProvider({
      kind: 'qwen-vl',
      apiKey,
      baseUrl: overrides.baseUrl ?? (env.DASHSCOPE_BASE_URL || env.AI_BASE_URL || DASHSCOPE_DEFAULT_BASE_URL),
      model: overrides.model ?? (env.QWEN_VL_MODEL || env.AI_MODEL || DASHSCOPE_DEFAULT_MODEL),
    })
  }

  if (kind === 'openai') {
    const apiKey = overrides.apiKey ?? env.OPENAI_API_KEY ?? env.AI_API_KEY
    if (!apiKey) {
      throw new Error('missing OPENAI_API_KEY (env) or x-thingory-ai-key (BYOK header)')
    }
    return new OpenAiCompatibleProvider({
      kind: 'openai',
      apiKey,
      baseUrl: overrides.baseUrl ?? (env.OPENAI_BASE_URL || env.AI_BASE_URL || OPENAI_DEFAULT_BASE_URL),
      model: overrides.model ?? (env.OPENAI_MODEL || env.AI_MODEL || OPENAI_DEFAULT_MODEL),
    })
  }

  const apiKey = overrides.apiKey ?? env.GEMINI_API_KEY ?? env.AI_API_KEY
  if (!apiKey) {
    throw new Error('missing GEMINI_API_KEY (env) or x-thingory-ai-key (BYOK header)')
  }
  return new GeminiProvider({
    apiKey,
    baseUrl: overrides.baseUrl ?? (env.GEMINI_BASE_URL || env.AI_BASE_URL || undefined),
    model: overrides.model ?? (env.GEMINI_MODEL || env.AI_MODEL || undefined),
  })
}

export function getAiStatus(env: NodeJS.ProcessEnv = process.env): AiStatus {
  const provider = resolveProviderKind({}, env)
  const cutoutStrategy = parseCutoutStrategy(env.AI_CUTOUT_STRATEGY)
  const rembgConfigured = Boolean(env.REMBG_URL?.trim())

  if (provider === 'qwen-vl') {
    return {
      provider,
      model: env.QWEN_VL_MODEL || env.AI_MODEL || DASHSCOPE_DEFAULT_MODEL,
      configured: Boolean(env.DASHSCOPE_API_KEY || env.AI_API_KEY),
      supportsMask: false,
      cutoutStrategy,
      rembgConfigured,
    }
  }
  if (provider === 'openai') {
    return {
      provider,
      model: env.OPENAI_MODEL || env.AI_MODEL || OPENAI_DEFAULT_MODEL,
      configured: Boolean(env.OPENAI_API_KEY || env.AI_API_KEY),
      supportsMask: false,
      cutoutStrategy,
      rembgConfigured,
    }
  }
  return {
    provider: 'gemini',
    model: env.GEMINI_MODEL || env.AI_MODEL || MODEL_CANDIDATES[0],
    configured: Boolean(env.GEMINI_API_KEY || env.AI_API_KEY),
    supportsMask: true,
    cutoutStrategy,
    rembgConfigured,
  }
}

import type { Context } from 'cordis'
import { getAiStatus } from './factory'
import { registerAiRoutes } from './routes'

export const name = 'ai'

export const inject = ['db', 'server', 'auth', 'items', 'blobs']

export type {
  AiProvider,
  AiProviderKind,
  AiRuntimeOverrides,
  AiStatus,
  AiUsage,
  Box2D,
  CutoutResultMode,
  CutoutStrategy,
  ParseMode,
  ReceiptItem,
  ReceiptParseResult,
  SegmentObject,
} from './types'
export type { SegmentMode } from './intake'
export { GeminiProvider, MODEL_CANDIDATES, resolveProviderConfig } from './gemini'
export { OpenAiCompatibleProvider } from './openai'
export {
  createAiProvider,
  getAiStatus,
  normalizeProviderKind,
  parseCutoutStrategy,
  resolveProviderKind,
} from './factory'
export {
  PHOTO_CATEGORIES,
  buildParsePrompt,
  extractJsonPayload,
  isValidBox2d,
  majorAmountToMinor,
  normalizeRawParseResult,
  sanitizeParsed,
} from './prompt'
export { prepareImageForAi } from './preprocess'
export { looksLikeImage, padBox2d, pickSegmentObject, runCutoutPipeline, runRembg } from './cutout'
export { errReason, isRetryableError, withRetry } from './retry'
export {
  SEGMENT_ALL_CAP,
  buildIntakeItemRow,
  buildPhotoNotes,
  channelOf,
  currencyOf,
  matchCategoryId,
  normalizeName,
  normalizePrice,
  parseSegmentMode,
  planSegmentIndexes,
  purchasedAtToMs,
} from './intake'

export function apply(ctx: Context): void {
  registerAiRoutes(ctx)
  const status = getAiStatus()
  ctx
    .logger('thingory:ai')
    .info(
      'ai routes ready (provider=%s, model=%s, cutout=%s, configured=%s)',
      status.provider,
      status.model,
      status.cutoutStrategy,
      status.configured,
    )
}

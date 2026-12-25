import sharp from 'sharp'
import { applyMask, cropByBox, decodeDataUrl } from '@thingory/shared'
import { errReason, withRetry } from './retry'
import type { AiProvider, AiUsage, Box2D, CutoutResultMode, CutoutStrategy, SegmentObject } from './types'

const IMAGE_MAGIC_RE = [/^89504e47/, /^ffd8ff/, /^52494646/]

export function looksLikeImage(buf: Buffer): boolean {
  if (buf.length < 4) return false
  const head = buf.subarray(0, 12).toString('hex')
  return IMAGE_MAGIC_RE.some((re) => re.test(head))
}

export function pickSegmentObject(objects: SegmentObject[]): SegmentObject | null {
  return objects.find((o) => o.mask) ?? objects[0] ?? null
}

/** Expand a normalized [ymin, xmin, ymax, xmax] box slightly so edges aren't clipped tightly. */
export function padBox2d(box: Box2D, padRatio = 0.05): Box2D {
  const [ymin, xmin, ymax, xmax] = box
  const h = ymax - ymin
  const w = xmax - xmin
  const dy = Math.round(h * padRatio)
  const dx = Math.round(w * padRatio)
  return [
    Math.max(0, ymin - dy),
    Math.max(0, xmin - dx),
    Math.min(1000, ymax + dy),
    Math.min(1000, xmax + dx),
  ]
}

/**
 * Call an external self-hosted rembg HTTP service (supports standard rembg /api/remove multipart or raw).
 * Returns trimmed transparent PNG on success, or null when unconfigured/failed.
 */
export async function runRembg(
  image: Buffer,
  rembgUrl: string,
  opts: { timeoutMs?: number } = {},
): Promise<Buffer> {
  const form = new FormData()
  form.append('file', new Blob([new Uint8Array(image)], { type: 'image/png' }), 'item.png')
  const res = await fetch(rembgUrl, {
    method: 'POST',
    body: form,
    signal: AbortSignal.timeout(opts.timeoutMs ?? 20_000),
  })
  if (!res.ok) {
    throw new Error(`rembg HTTP ${res.status}`)
  }
  const out = Buffer.from(await res.arrayBuffer())
  if (!looksLikeImage(out)) {
    throw new Error('rembg returned non-image payload')
  }
  return sharp(out, { failOn: 'none' })
    .ensureAlpha()
    .trim({ background: { r: 0, g: 0, b: 0, alpha: 0 }, threshold: 8 })
    .png()
    .toBuffer()
}

export interface CutoutExecutionResult {
  mode: CutoutResultMode
  png: Buffer | null
  box_2d: Box2D | null
  usage: AiUsage | null
}

/**
 * Combined "1 + 2" cutout pipeline:
 *  - strategy='none'  → skip
 *  - strategy='crop'  → single-pass box_2d crop (0 extra LLM tokens)
 *  - strategy='rembg' → (optional bbox crop) → rembg → fallback bbox crop
 *  - strategy='mask'  → Gemini native mask → fallback bbox crop
 *  - strategy='auto'  → rembg (if REMBG_URL configured) → Gemini native mask (if provider supportsMask) → single-pass box_2d crop → none
 */
export async function runCutoutPipeline(input: {
  source: Buffer
  inferenceImage: Buffer
  inferenceMime: string
  label: string
  hintBox?: Box2D | null
  provider: AiProvider
  strategy: CutoutStrategy
  rembgUrl?: string
  warn?: (msg: string) => void
}): Promise<CutoutExecutionResult> {
  const warn = input.warn ?? (() => {})
  const { source, hintBox, provider, strategy } = input
  if (strategy === 'none') {
    return { mode: 'none', png: null, box_2d: hintBox ?? null, usage: null }
  }

  let bestBox: Box2D | null = hintBox ?? null
  let segUsage: AiUsage | null = null

  // 1) Local / self-hosted rembg (highest quality + 0 LLM tokens)
  const wantRembg = strategy === 'rembg' || (strategy === 'auto' && Boolean(input.rembgUrl))
  if (wantRembg && input.rembgUrl) {
    try {
      const target = bestBox ? await cropByBox(source, padBox2d(bestBox, 0.08)) : source
      const png = await runRembg(target, input.rembgUrl)
      return { mode: 'rembg', png, box_2d: bestBox, usage: null }
    } catch (err) {
      warn(`rembg failed, falling back: ${errReason(err)}`)
    }
  }

  // 2) Gemini native mask segmentation
  const wantMask =
    (strategy === 'mask' || strategy === 'auto') &&
    provider.supportsMask &&
    typeof provider.segment === 'function'
  if (wantMask && provider.segment) {
    try {
      const seg = await withRetry(() =>
        provider.segment!(input.inferenceImage, input.label, { mimeType: input.inferenceMime }),
      )
      segUsage = seg.usage
      const obj = pickSegmentObject(seg.objects)
      if (obj) {
        bestBox = obj.box_2d
        if (obj.mask) {
          const maskBytes = decodeDataUrl(obj.mask)
          if (looksLikeImage(maskBytes)) {
            try {
              const png = await applyMask(source, maskBytes, { trim: true })
              return { mode: 'mask', png, box_2d: bestBox, usage: segUsage }
            } catch (err) {
              warn(`applyMask failed, falling back to crop: ${errReason(err)}`)
            }
          } else {
            warn('mask payload is not a valid image, falling back to crop')
          }
        }
      }
    } catch (err) {
      warn(`segment failed, falling back to crop: ${errReason(err)}`)
    }
  }

  // 3) Smart BBox crop fallback (0 extra LLM tokens when hintBox came from parseReceipt)
  if (bestBox) {
    try {
      const png = await cropByBox(source, padBox2d(bestBox, 0.03))
      return { mode: 'crop', png, box_2d: bestBox, usage: segUsage }
    } catch (err) {
      warn(`cropByBox failed: ${errReason(err)}`)
    }
  }

  return { mode: 'none', png: null, box_2d: bestBox, usage: segUsage }
}

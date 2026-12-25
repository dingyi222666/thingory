import sharp from 'sharp'

const DEFAULT_MAX_EDGE = 1536
const DEFAULT_QUALITY = 86

export interface PreparedImage {
  orientedSource: Buffer
  inferenceBuffer: Buffer
  inferenceMime: string
  width: number
  height: number
}

/**
 * Normalize EXIF rotation so BBox/mask coordinates align with visual orientation,
 * and downscale oversized photos before VLM inference to cut tokens & latency.
 */
export async function prepareImageForAi(
  raw: Buffer,
  opts: { maxEdge?: number; fallbackMime?: string } = {},
): Promise<PreparedImage> {
  const maxEdge = opts.maxEdge ?? DEFAULT_MAX_EDGE
  try {
    const rotated = sharp(raw, { failOn: 'none' }).rotate()
    const oriented = await rotated.toBuffer({ resolveWithObject: true })
    const width = oriented.info.width
    const height = oriented.info.height
    const needsResize = width > maxEdge || height > maxEdge

    const pipeline = sharp(oriented.data, { failOn: 'none' })
    if (needsResize) {
      pipeline.resize({ width: maxEdge, height: maxEdge, fit: 'inside', withoutEnlargement: true })
    }
    const inferenceBuffer = await pipeline.webp({ quality: DEFAULT_QUALITY }).toBuffer()

    return {
      orientedSource: oriented.data,
      inferenceBuffer,
      inferenceMime: 'image/webp',
      width,
      height,
    }
  } catch {
    return {
      orientedSource: raw,
      inferenceBuffer: raw,
      inferenceMime: opts.fallbackMime || 'image/png',
      width: 0,
      height: 0,
    }
  }
}

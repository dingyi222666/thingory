import type { Context } from 'cordis'
import { sendError } from '@thingory/shared'
import { runCutoutPipeline } from './cutout'
import { createAiProvider, getAiStatus, parseCutoutStrategy } from './factory'
import { registerIntakeRoutes } from './intake'
import { prepareImageForAi } from './preprocess'
import { errReason, withRetry } from './retry'

export function registerAiRoutes(ctx: Context): void {
  registerIntakeRoutes(ctx)

  ctx.server.get('/api/v1/ai/status', async (_req, res) => {
    res.json(getAiStatus())
  })

  ctx.server.post('/api/v1/ai/parse-receipt', async (req, res) => {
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
    const label = req.headers.get('x-thingory-ai-label')?.trim() || ''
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

    let categories: Array<{ name: string }> = []
    try {
      categories = (await ctx.db.get('categories', {}, { fields: ['name'] })) as Array<{ name: string }>
    } catch {
      categories = []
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

    const firstItem = parsed.result.items[0]
    const cut = await runCutoutPipeline({
      source: prepared.orientedSource,
      inferenceImage: prepared.inferenceBuffer,
      inferenceMime: prepared.inferenceMime,
      label: label || firstItem?.name || '商品',
      hintBox: firstItem?.box_2d,
      provider,
      strategy: cutoutStrategy,
      rembgUrl,
      warn: (m) => ctx.logger('thingory:ai').warn('parse-receipt cutout: %s', m),
    })

    res.json({
      result: parsed.result,
      cutout: {
        mode: cut.mode,
        pngBase64: cut.png ? cut.png.toString('base64') : null,
        box_2d: cut.box_2d,
      },
      usage: { ...parsed.usage, totalMs: Date.now() - t0 },
    })
  })
}

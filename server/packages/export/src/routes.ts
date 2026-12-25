/**
 * Thingory export/import 插件 — HTTP 路由。
 *
 *  GET  /api/v1/export               → zip 字节（manifest.json + items.json + items.csv + images/{hash}）
 *  POST /api/v1/import               → body = zip 字节 → { added, skipped, updated, imagesImported }
 *  POST /api/v1/import/xiaoxiaojiwu  → body = CSV/JSON 文本 → { mapped, unmappedRows, warnings }
 *
 * 鉴权由全局 Bearer 门禁负责（/api/v1/*），租户过滤经 ctx.auth.uidOf；
 * blob 目录与 meta 口径统一经 ctx.blobs（内容寻址，与 blobs 插件共享）。
 */
import type { Context } from 'cordis'
import type { Response } from '@cordisjs/plugin-server'
import { sendError } from '@thingory/shared'
import { convertXiaoxiaojiwu } from './xiaoxiaojiwu'
import { exportData, importData, ImportError } from './service'

export function registerExportRoutes(ctx: Context): void {
  const db = () => ctx.db

  /** GET /export → 整包 zip（当前用户；个人物品库体量小，整包缓冲，取舍见 zip.ts 头注释） */
  ctx.server.get('/api/v1/export', async (req, res) => {
    try {
      const zip = await exportData(db(), { userId: ctx.auth.uidOf(req), blobDir: ctx.blobs.dir })
      const day = new Date().toISOString().slice(0, 10)
      res.headers.set('content-type', 'application/zip')
      res.headers.set('content-disposition', `attachment; filename="thingory-export-${day}.zip"`)
      res.bytes(zip)
    } catch (err) {
      sendError(res, 500, 'export_failed', { reason: String(err) })
    }
  })

  /** POST /import ← zip 字节；manifest 校验失败 / 坏包 → 400 */
  ctx.server.post('/api/v1/import', async (req, res) => {
    const bytes = await req.bytes()
    if (bytes.byteLength === 0) {
      sendError(res, 400, 'empty_body')
      return
    }
    try {
      res.json(await importData(db(), Buffer.from(bytes), { userId: ctx.auth.uidOf(req), blobDir: ctx.blobs.dir }))
    } catch (err) {
      if (err instanceof ImportError) sendError(res, 400, err.code, { reason: err.message })
      else sendError(res, 500, 'import_failed', { reason: String(err) })
    }
  })

  /** POST /import/xiaoxiaojiwu ← CSV/JSON 文本（转换预览，不写库） */
  ctx.server.post('/api/v1/import/xiaoxiaojiwu', async (req, res) => {
    const bytes = await req.bytes()
    if (bytes.byteLength === 0) {
      sendError(res, 400, 'empty_body')
      return
    }
    const text = Buffer.from(bytes).toString('utf8').replace(/^\uFEFF/, '')
    try {
      res.json(convertXiaoxiaojiwu(text))
    } catch (err) {
      sendError(res, 500, 'convert_failed', { reason: String(err) })
    }
  })
}

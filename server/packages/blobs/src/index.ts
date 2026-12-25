/**
 * blobs 插件 — /api/v1/blobs/*：内容寻址存储（sha256），提供 blobs 服务。
 *
 *  POST /blobs/check { hashes:[sha256] } → { missing:[...] }（秒传探测）
 *  PUT  /blobs/:hash（raw body；sha256 不符 → 400）→ { hash, size }
 *  GET  /blobs/:hash → 原始字节（Content-Type 取自 blobs_meta）
 *
 * 依赖：db（database）、server（web）、auth（auth 门禁 + uid）。
 * 存储实现收敛在 BlobService（./service），ai（intake 产物落盘）、export（打包）、
 * backup（GC）均经 ctx.blobs 消费同一套路径/meta 口径。
 *
 * config（cordis.yml per-plugin，均可省略）：
 *  dataDir: 数据根目录（env THINGS_DATA > './data'）
 */
import { createHash } from 'node:crypto'
import fs from 'node:fs/promises'
import type { Context } from 'cordis'
import { sendError, parseBody } from '@thingory/shared'
import { blobCheckSchema, sha256Pattern } from '@thingory/shared'
import { BlobService, type Config } from './service'

export const name = 'blobs'

export const inject = ['db', 'server', 'auth']

export { BlobService }

export function apply(ctx: Context, config: Config): void {
  // 直接 new：Service 构造器把 provide 落在本插件自己的 fiber 上，ctx.blobs 随即可用
  const blobs = new BlobService(ctx, config)
  const db = () => ctx.db

  /** POST /blobs/check { hashes:[sha256] } → { missing:[...] }（秒传探测） */
  ctx.server.post('/api/v1/blobs/check', async (req, res) => {
    const body = await parseBody(req, res, blobCheckSchema)
    if (!body) return
    const found = await db().get('blobs_meta', { hash: { $in: body.hashes } })
    const have = new Set(found.map((b) => b.hash))
    res.json({ missing: body.hashes.filter((h) => !have.has(h)) })
  })

  /** PUT /blobs/:hash（raw body；sha256 不符 → 400）→ { hash, size } */
  ctx.server.put('/api/v1/blobs/:hash', async (req, res) => {
    const { hash } = req.params as { hash: string }
    if (!sha256Pattern.test(hash)) {
      sendError(res, 400, 'invalid_hash')
      return
    }
    const bytes = await req.bytes()
    const actual = createHash('sha256').update(bytes).digest('hex')
    if (actual !== hash) {
      sendError(res, 400, 'hash_mismatch', { expected: hash, actual })
      return
    }
    const mime = req.headers.get('content-type')?.split(';')[0]?.trim() || 'application/octet-stream'
    const result = await blobs.put(Buffer.from(bytes), mime)
    res.status = result.created ? 201 : 200
    res.json({ hash: result.hash, size: result.size })
  })

  /** GET /blobs/:hash → 原始字节（Content-Type 取自 blobs_meta） */
  ctx.server.get('/api/v1/blobs/:hash', async (req, res) => {
    const { hash } = req.params as { hash: string }
    if (!sha256Pattern.test(hash)) {
      sendError(res, 400, 'invalid_hash')
      return
    }
    const [meta] = await db().get('blobs_meta', { hash })
    if (!meta) {
      sendError(res, 404, 'not_found')
      return
    }
    try {
      const buf = await fs.readFile(blobs.pathOf(hash))
      res.headers.set('content-type', meta.mime || 'application/octet-stream')
      res.bytes(buf)
    } catch {
      sendError(res, 404, 'not_found')
    }
  })

  ctx.logger('blobs').info('blobs ready: %s', blobs.dir)
}

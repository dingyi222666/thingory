/**
 * blobs 插件 — BlobService（ctx.blobs）：内容寻址存储的领域核心。
 *
 * 路径规则：{dataDir}/blobs/{hash前2位}/{sha256}；meta 落 blobs_meta 表。
 * 服务面（其它插件只经 ctx.blobs 消费，禁止 import 本文件）：
 *  - dir：blobs 根目录（export 打包 / backup GC 复用同一口径）；
 *  - pathOf(hash)：hash → 文件路径；
 *  - put(bytes, mime)：内容寻址写盘 + meta upsert（返回 {hash,size}）。
 *
 * W1.2 修复：meta 创建时写入 createdAt（此前为 NULL，只能靠 GC 回退文件 mtime 判龄）。
 */
import type { Context } from 'cordis'
import { Service } from 'cordis'
import { createHash } from 'node:crypto'
import fs from 'node:fs/promises'
import path from 'node:path'

export interface Config {
  /** blobs 与数据根目录（相对 cwd；env THINGS_DATA > './data'） */
  dataDir?: string
}

declare module 'cordis' {
  interface Context {
    blobs: BlobService
  }
}

export class BlobService extends Service {
  static provide = 'blobs'
  static inject = ['db']

  readonly dataDir: string

  constructor(ctx: Context, config: Config = {}) {
    super(ctx, 'blobs')
    this.dataDir = path.resolve(process.cwd(), config.dataDir ?? process.env.THINGS_DATA ?? './data')
  }

  /** blobs 根目录：{dataDir}/blobs */
  get dir(): string {
    return path.join(this.dataDir, 'blobs')
  }

  /** hash → 文件路径（{dir}/{前2位}/{hash}） */
  pathOf(hash: string): string {
    return path.join(this.dir, hash.slice(0, 2), hash)
  }

  /**
   * 内容寻址写 blob：sha256 校验由调用方保证（HTTP 层已校验；AI 抠图产物天然一致），
   * 文件 + blobs_meta upsert。meta 创建即写 createdAt（GC 判龄主依据，W1.2 修复点）。
   * 返回 created=false 表示命中已有 meta（秒传/重复上传，HTTP 层据此回 200 而非 201）。
   */
  async put(bytes: Buffer, mime: string): Promise<{ hash: string; size: number; created: boolean }> {
    const hash = createHash('sha256').update(bytes).digest('hex')
    const file = this.pathOf(hash)
    await fs.mkdir(path.dirname(file), { recursive: true })
    await fs.writeFile(file, bytes)
    const [existing] = await this.ctx.db.get('blobs_meta', { hash })
    if (existing) {
      await this.ctx.db.set('blobs_meta', { hash }, { size: bytes.byteLength, mime })
      return { hash, size: bytes.byteLength, created: false }
    }
    await this.ctx.db.create('blobs_meta', { hash, size: bytes.byteLength, mime, createdAt: new Date() })
    return { hash, size: bytes.byteLength, created: true }
  }
}

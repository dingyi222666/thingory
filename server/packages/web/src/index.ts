/**
 * web 插件 — HTTP 与静态资源的门面（装载清单里的第一个业务插件）。
 *
 * 职责：
 *  - 挂载 @cordisjs/plugin-server（host/port 来自 per-plugin config，env 可覆盖缺省）；
 *  - GET 直读静态目录（public/，含管理页 public/admin/index.html），未命中交给后续
 *    中间件/路由；
 *  - /healthz（公开，{"ok":true} 契约）与 /readyz（DB ping）。
 *
 * 依赖注入：无（inject: []）——HTTP 必须最先起；其余插件经 inject ['server'] 获得它。
 * 注意 plugin-server 的 use() 是 prepend 语义：后注册的中间件先于先注册者、也先于
 * 全部路由执行，因此 auth 的鉴权门禁（稍后注册）天然罩住所有 /api/v1 路由；
 * 本插件的 healthz/readyz 是路由（非 use），同样被门禁按路径豁免放行。
 *
 * 实现注记（cordis 语义）：apply 必须同步返回（cordis 以 new 调用 apply），Server
 * 子插件的异步启动经内部 bootstrap() 接续；Server 提供的 'server' 服务落在其自身
 * 子 fiber 上，本插件用 ctx.get('server') 取实例（不声明 inject，避免自等待死锁）。
 *
 * config（cordis.yml per-plugin，均可省略）：
 *  host: 监听地址（env HOST > '127.0.0.1'）
 *  port: 监听端口（env PORT > 8787）
 *  publicDir: 静态根目录（相对 cwd，默认 './public'）
 */
import fs from 'node:fs'
import path from 'node:path'
// .env 自动加载（幂等，见 @thingory/shared/config）：本插件是 cordis.yml 里第一个读
// HOST/PORT 的插件，ESM 保证依赖求值先于本模块求值、更先于 apply() —— 官方 CLI 并行
// import 各 entry 的前提下，这让 .env 的命中对本插件是确定性的。
import '@thingory/shared'
import Server from '@cordisjs/plugin-server'
import type { Context } from 'cordis'
import type { Database } from 'minato'

export interface Config {
  host?: string
  port?: number
  publicDir?: string
}

export const name = 'web'

export const inject = []

export function apply(ctx: Context, config: Config): void {
  const host = config.host ?? process.env.HOST ?? '127.0.0.1'
  // env PORT 为空串/非法时回退缺省（Number('')===0 会让 plugin-server 报 No open ports）
  const envPort = Number(process.env.PORT)
  const port = config.port ?? (Number.isInteger(envPort) && envPort > 0 ? envPort : 8787)
  const publicDir = path.resolve(process.cwd(), config.publicDir ?? './public')

  void bootstrap(ctx, { host, port, publicDir }).catch((err) => {
    ctx.logger('web').error(err)
  })
}

async function bootstrap(ctx: Context, opts: { host: string; port: number; publicDir: string }): Promise<void> {
  const server = await ctx.plugin(Server, { host: opts.host, port: opts.port })
    .then(() => ctx.get('server')!)

  const MIME: Record<string, string> = {
    '.html': 'text/html; charset=utf-8',
    '.js': 'text/javascript; charset=utf-8',
    '.css': 'text/css; charset=utf-8',
    '.json': 'application/json; charset=utf-8',
    '.svg': 'image/svg+xml',
    '.png': 'image/png',
    '.jpg': 'image/jpeg',
    '.jpeg': 'image/jpeg',
    '.gif': 'image/gif',
    '.ico': 'image/x-icon',
    '.txt': 'text/plain; charset=utf-8',
  }

  /** GET /healthz（公开健康检查） */
  server.get('/healthz', async (_req, res) => {
    res.json({ ok: true })
  })

  /** GET /readyz — DB ping（database 未就绪时报 down） */
  server.get('/readyz', async (_req, res) => {
    const db = ctx.get('db', false) as Database | undefined
    if (!db) {
      res.status = 503
      res.json({ ok: false, db: 'down' })
      return
    }
    try {
      await db.get('categories', {}, { limit: 1 })
      res.json({ ok: true, db: 'up' })
    } catch {
      res.status = 503
      res.json({ ok: false, db: 'down' })
    }
  })

  // 根路径重定向到 /dashboard（控制台首屏）
  server.get('/', async (_req, res) => {
    res.status = 302
    res.headers.set('location', '/dashboard')
  })

  // 静态文件：可选读取 public/，未命中交给后续路由（含 Cordis WebUI SPA）
  server.use(async (req, res, next) => {
    if (req.method !== 'GET') return next()
    if (req.path.startsWith('/api/') || req.path === '/healthz' || req.path === '/readyz') return next()
    let rel: string
    try {
      rel = decodeURIComponent(req.path.replace(/^\/+/, ''))
    } catch {
      return next()
    }
    if (!rel) return next()
    let file = path.resolve(opts.publicDir, rel)
    if (file !== opts.publicDir && !file.startsWith(opts.publicDir + path.sep)) return next()
    if (!path.extname(file)) file = path.join(file, 'index.html')
    try {
      const data = await fs.promises.readFile(file)
      res.status = 200
      res.headers.set('Content-Type', MIME[path.extname(file).toLowerCase()] ?? 'application/octet-stream')
      res.bytes(data)
    } catch {
      await next()
    }
  })

  ctx.logger('web').info('http ready on http://%s:%d (public=%s)', opts.host, server.port, opts.publicDir)
}

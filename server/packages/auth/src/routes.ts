/**
 * auth 插件 — 路由与全局鉴权门禁。
 *
 *  POST /api/v1/auth/register | login | refresh（公开：门禁按前缀豁免）
 *
 * 全局门禁（use 中间件，prepend 语义 → 先于全部路由执行）：
 *  /api/v1/* 需 Bearer access token，豁免 /api/v1/auth/* 与 /api/v1/categories。
 *  校验通过把 payload 挂到 req（后续插件经 ctx.auth.uidOf(req) 消费）。
 *
 * refresh 一次性轮换（W1.2）：黑名单落 refresh_revocations 表（跨重启生效）：
 *  - 查：命中黑名单的 refresh 重放 → 401（不再续发）；
 *  - 写：轮换成功即插入该 refresh 的 sha256（不落原始凭据）；
 *  - 清理：服务启动时顺手删除 revokedAt 早于 now-REFRESH_TTL(30d) 的行——expires 口径：
 *    被吊销的 refresh 其本身 exp 最迟为「被使用时刻 + 30d」（signToken 已固化 iat/exp），
 *    因此 revokedAt+30d 之后的行即便不删也无法通过 verifyToken，纯占位。
 *    启动清理 fire-and-forget，失败仅告警不阻塞启动。
 */
import { createHash } from 'node:crypto'
import type { Context } from 'cordis'
import type { Request, Response } from '@cordisjs/plugin-server'
import { hashPassword, verifyPassword } from './auth/passwords'
import { sendError, parseBody } from '@thingory/shared'
import { loginSchema, registerSchema } from '@thingory/shared'
import type { UserRow } from '@thingory/shared'

function refreshHash(raw: string): string {
  return createHash('sha256').update(raw).digest('hex')
}

/** 全局鉴权门禁：/api/v1/* 需 Bearer access token（豁免清单见文件头） */
function authGate(ctx: Context) {
  return async (req: Request, res: Response, next: () => Promise<void>) => {
    if (!req.path.startsWith('/api/v1/')) return next()
    if (req.path.startsWith('/api/v1/auth/')) return next()
    if (req.path === '/api/v1/categories') return next()

    const header = req.headers.get('authorization') ?? ''
    const m = /^Bearer\s+(.+)$/i.exec(header)
    const result = m ? ctx.auth.verify(m[1].trim()) : { ok: false as const, reason: 'malformed' as const }
    if (!result.ok || result.payload.typ !== 'access') {
      res.status = 401
      res.json({ error: 'unauthorized' })
      return
    }
    ;(req as unknown as { auth?: unknown }).auth = result.payload
    await next()
  }
}

export function registerAuthRoutes(ctx: Context): void {
  const db = () => ctx.db

  // 启动顺手清理过期吊销记录（非关键路径，失败不影响服务）
  ctx.auth.pruneRevocations()
    .then((n) => {
      if (n > 0) ctx.logger('core-auth').info('pruned %d expired refresh revocations', n)
    })
    .catch((err) => {
      ctx.logger('core-auth').warn('prune refresh_revocations failed: %s', err)
    })

  ctx.server.post('/api/v1/auth/register', async (req, res) => {
    const body = await parseBody(req, res, registerSchema)
    if (!body) return
    const [existing] = await db().get('users', { email: body.email })
    if (existing) {
      sendError(res, 409, 'email_exists')
      return
    }
    const { passHash, salt } = hashPassword(body.password)
    const user = await db().create('users', { email: body.email, passHash, salt, createdAt: new Date() })
    res.status = 201
    res.json(ctx.auth.issue(user))
  })

  ctx.server.post('/api/v1/auth/login', async (req, res) => {
    const body = await parseBody(req, res, loginSchema)
    if (!body) return
    const [user] = await db().get('users', { email: body.email }) as UserRow[]
    if (!user || !verifyPassword(body.password, user.salt, user.passHash)) {
      sendError(res, 401, 'invalid_credentials')
      return
    }
    res.json(ctx.auth.issue(user))
  })

  // refreshToken 换新 token 对（一次性：用后旧 refreshToken 作废，重放 401）
  ctx.server.post('/api/v1/auth/refresh', async (req, res) => {
    let raw: any
    try {
      raw = await req.json()
    } catch {
      sendError(res, 400, 'invalid_json')
      return
    }
    if (typeof raw?.refreshToken !== 'string') {
      sendError(res, 400, 'invalid_body')
      return
    }
    const result = ctx.auth.verify(raw.refreshToken)
    if (!result.ok || result.payload.typ !== 'refresh') {
      sendError(res, 401, 'invalid_refresh_token')
      return
    }
    const hash = refreshHash(raw.refreshToken)
    const [revoked] = await db().get('refresh_revocations', { tokenHash: hash })
    if (revoked) {
      // 已轮换过的旧 refresh 被重放：拒绝（疑似泄漏，不再续发）
      sendError(res, 401, 'invalid_refresh_token')
      return
    }
    const [user] = await db().get('users', { id: result.payload.sub }) as UserRow[]
    if (!user) {
      sendError(res, 401, 'invalid_refresh_token')
      return
    }
    // 先落黑名单再签发新对：保证「用后即废」在崩溃场景下也不放行重放。
    // tokenHash 是主键：并发同 token 双请求时后到者 create 违反 PK 报错（拒绝方向安全），
    // 自托管单用户下不做更细的并发控制。
    await db().create('refresh_revocations', { tokenHash: hash, revokedAt: new Date() })
    res.json(ctx.auth.issue(user))
  })
}

export { authGate }

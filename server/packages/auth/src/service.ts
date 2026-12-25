/**
 * auth 插件 — AuthService（ctx.auth）。
 *
 * 服务面（其它插件只经这层消费鉴权能力，禁止 import 本插件的内部实现）：
 *  - verify(token)：校验 access/refresh token（HMAC + exp）；
 *  - issue(user)：签发 access + refresh token 对（register/login/refresh 共用）；
 *  - authOf/uidOf(req)：读取请求门禁挂到 req 上的 payload/uid；
 *  - requireUid(req, res)：取 uid，缺失时写好 401；
 *  - pruneRevocations()：清理已不可能重放的 refresh 吊销记录。
 */
import type { Context } from 'cordis'
import { Service } from 'cordis'
import type { Request, Response } from '@cordisjs/plugin-server'
import { DEFAULT_REFRESH_TTL_MS, signToken, verifyToken } from './auth/tokens'
import type { TokenPayload, VerifyResult } from './auth/tokens'
import type { UserRow } from '@thingory/shared'

export interface Config {
  /** HMAC 签名密钥（env THINGORY_SECRET > 'dev-secret'） */
  secret?: string
}

declare module 'cordis' {
  interface Context {
    auth: AuthService
  }
}

export class AuthService extends Service {
  static provide = 'auth'
  static inject = ['db']

  readonly secret: string

  constructor(ctx: Context, config: Config = {}) {
    super(ctx, 'auth')
    this.secret = config.secret ?? process.env.THINGORY_SECRET ?? 'dev-secret'
  }

  verify(token: string): VerifyResult {
    return verifyToken(token, this.secret)
  }

  issue(user: UserRow): { user: { id: number; email: string }; token: string; refreshToken: string } {
    const now = Date.now()
    return {
      user: { id: user.id, email: user.email },
      token: signToken({ sub: user.id, email: user.email, typ: 'access' }, this.secret, now),
      refreshToken: signToken(
        { sub: user.id, email: user.email, typ: 'refresh' },
        this.secret,
        now,
        DEFAULT_REFRESH_TTL_MS,
      ),
    }
  }

  /** 鉴权门禁挂到 req 上的 payload（auth/routes.ts 的 use 中间件写入） */
  authOf(req: Request): TokenPayload | undefined {
    return (req as Request & { auth?: TokenPayload }).auth
  }

  /** 当前请求的用户 id（租户隔离主键 = payload.sub），未过门禁时 undefined */
  uidOf(req: Request): number | undefined {
    return this.authOf(req)?.sub
  }

  /** 取 uid，缺失（理论上不会发生：中间件已门禁）时写好 401 并返回 undefined */
  requireUid(req: Request, res: Response): number | undefined {
    const uid = this.uidOf(req)
    if (uid === undefined) {
      res.status = 401
      res.json({ error: 'unauthorized' })
      return undefined
    }
    return uid
  }

  /**
   * 清理已不可能再被重放的吊销记录（revokedAt + 30d < now，expires 口径见 routes.ts）。
   */
  async pruneRevocations(now = Date.now()): Promise<number> {
    const cutoff = new Date(now - DEFAULT_REFRESH_TTL_MS)
    const result = await this.ctx.db.remove('refresh_revocations', { revokedAt: { $lt: cutoff } })
    return result.removed ?? 0
  }
}

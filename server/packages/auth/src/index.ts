/**
 * auth 插件 — users + register/login/refresh + token 服务（提供 auth 服务）。
 *
 * 装载内容（顺序有意为之）：
 *  1. 实例化 AuthService（直接 new：Service 构造器把 provide 落在本插件自己的
 *     fiber 上，ctx.auth 随即可用；且随插件卸载自动注销）；
 *  2. 注册全局鉴权门禁（use 中间件）：plugin-server 的 use 为 prepend 语义，
 *     无论何时注册都先于全部路由执行，因此后续 items/sync/blobs/... 的路由
 *     天然被罩住；门禁在请求期经 ctx.auth 解引用（服务必已就绪）；
 *  3. 注册 auth 路由（register/login/refresh，门禁按路径豁免）；
 *  4. 注册 webui 登录守卫页 entry（子插件形态，随 webui 服务就绪；dev 链路未装
 *     webui 时子 fiber 静默挂起，REST 行为不变——见 webui.ts 文件头）。
 *
 * config（cordis.yml per-plugin，均可省略）：
 *  secret: HMAC 密钥（env THINGORY_SECRET > 'dev-secret'）
 */
import type { Context } from 'cordis'
import { AuthService, type Config } from './service'
import { authGate, registerAuthRoutes } from './routes'

export const name = 'core-auth'

export const inject = ['db', 'server']

export { AuthService }

// token 纯函数出口（包化前 tests/token.test.ts 直引 src/auth/tokens；导出面不涉 HTTP 契约）
export {
  DEFAULT_ACCESS_TTL_MS,
  DEFAULT_REFRESH_TTL_MS,
  signToken,
  verifyToken,
} from './auth/tokens'
export type { TokenPayload, VerifyResult, TokenType } from './auth/tokens'
export { hashPassword, verifyPassword } from './auth/passwords'

export function apply(ctx: Context, config: Config): void {
  new AuthService(ctx, config)
  ctx.server.use(authGate(ctx))
  registerAuthRoutes(ctx)
  ctx.logger('core-auth').info('auth service ready (secret=%s)', ctx.auth.secret === 'dev-secret' ? 'dev-secret(default)' : '(set)')
}

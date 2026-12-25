/**
 * Thingory W1 — 自签 token（HMAC-SHA256，零外部依赖）。
 *
 * 格式：base64url(JSON payload) + '.' + hex(HMAC-SHA256(payloadPart, secret))
 * payload：{ sub, email, typ: 'access'|'refresh', iat, exp }（iat/exp 均为 epoch ms）
 * 注意：`sub` 即签发时的 user id（自增），路由层租户隔离直接用 payload.sub 当 uid，
 * 不再单独加 uid 字段（避免同一身份两个来源）。
 *
 * 纯函数 + 可注入时钟，便于 node:test 覆盖签发/校验/过期。
 */
import { createHmac, timingSafeEqual } from 'node:crypto'

export type TokenType = 'access' | 'refresh'

export interface TokenPayload {
  sub: number
  email: string
  typ: TokenType
  iat: number
  /** 过期时间（epoch ms） */
  exp: number
}

export type VerifyResult =
  | { ok: true; payload: TokenPayload }
  | { ok: false; reason: 'malformed' | 'bad_signature' | 'expired' }

function b64url(input: string | Uint8Array): string {
  return Buffer.from(input).toString('base64url')
}

function hmacHex(data: string, secret: string): string {
  return createHmac('sha256', secret).update(data).digest('hex')
}

export const DEFAULT_ACCESS_TTL_MS = 2 * 60 * 60 * 1000 // 2h
export const DEFAULT_REFRESH_TTL_MS = 30 * 24 * 60 * 60 * 1000 // 30d

export function signToken(
  base: { sub: number; email: string; typ: TokenType },
  secret: string,
  now: number = Date.now(),
  ttlMs: number = DEFAULT_ACCESS_TTL_MS,
): string {
  const payload: TokenPayload = { ...base, iat: now, exp: now + ttlMs }
  const body = b64url(JSON.stringify(payload))
  return `${body}.${hmacHex(body, secret)}`
}

export function verifyToken(token: string, secret: string, now: number = Date.now()): VerifyResult {
  const dot = token.lastIndexOf('.')
  if (dot <= 0) return { ok: false, reason: 'malformed' }
  const body = token.slice(0, dot)
  const sig = token.slice(dot + 1)

  let expected: string
  try {
    expected = hmacHex(body, secret)
  } catch {
    return { ok: false, reason: 'malformed' }
  }
  const a = Buffer.from(sig)
  const b = Buffer.from(expected)
  if (a.length !== b.length || !timingSafeEqual(a, b)) {
    return { ok: false, reason: 'bad_signature' }
  }

  let payload: TokenPayload
  try {
    payload = JSON.parse(Buffer.from(body, 'base64url').toString('utf8')) as TokenPayload
  } catch {
    return { ok: false, reason: 'malformed' }
  }
  if (
    typeof payload?.sub !== 'number' ||
    typeof payload?.email !== 'string' ||
    (payload.typ !== 'access' && payload.typ !== 'refresh') ||
    typeof payload?.exp !== 'number'
  ) {
    return { ok: false, reason: 'malformed' }
  }
  if (payload.exp <= now) return { ok: false, reason: 'expired' }
  return { ok: true, payload }
}

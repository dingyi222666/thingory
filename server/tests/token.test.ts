/**
 * W1 单测 — HMAC token：签发 / 校验 / 过期 / 篡改 / 格式错误。
 * 运行：yarn test
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { DEFAULT_ACCESS_TTL_MS, signToken, verifyToken } from '@thingory/auth'

const SECRET = 'test-secret'

test('sign + verify roundtrip (access token)', () => {
  const now = 1_700_000_000_000
  const token = signToken({ sub: 42, email: 'a@b.c', typ: 'access' }, SECRET, now)
  const result = verifyToken(token, SECRET, now + 1000)
  assert.equal(result.ok, true)
  if (result.ok) {
    assert.equal(result.payload.sub, 42)
    assert.equal(result.payload.email, 'a@b.c')
    assert.equal(result.payload.typ, 'access')
    assert.equal(result.payload.iat, now)
    assert.equal(result.payload.exp, now + DEFAULT_ACCESS_TTL_MS)
  }
})

test('expired token rejected with reason "expired"', () => {
  const now = 1_700_000_000_000
  const token = signToken({ sub: 1, email: 'x@y.z', typ: 'access' }, SECRET, now, 60_000)
  // 过期前 1ms 仍有效
  assert.equal(verifyToken(token, SECRET, now + 59_999).ok, true)
  // 恰好到期即失效
  const expired = verifyToken(token, SECRET, now + 60_000)
  assert.equal(expired.ok, false)
  if (!expired.ok) assert.equal(expired.reason, 'expired')
})

test('tampered payload rejected with reason "bad_signature"', () => {
  const token = signToken({ sub: 1, email: 'x@y.z', typ: 'access' }, SECRET, 0, 60_000)
  const [body, sig] = token.split('.')
  // 伪造 payload（换 sub）但保留原签名
  const forged = Buffer.from(JSON.stringify({ sub: 999, email: 'x@y.z', typ: 'access', iat: 0, exp: 60_000 })).toString('base64url')
  const tampered = verifyToken(`${forged}.${sig}`, SECRET, 1000)
  assert.equal(tampered.ok, false)
  if (!tampered.ok) assert.equal(tampered.reason, 'bad_signature')
  void body
})

test('wrong secret rejected', () => {
  const token = signToken({ sub: 1, email: 'x@y.z', typ: 'access' }, SECRET, 0, 60_000)
  const result = verifyToken(token, 'other-secret', 1000)
  assert.equal(result.ok, false)
  if (!result.ok) assert.equal(result.reason, 'bad_signature')
})

test('malformed tokens rejected', () => {
  for (const bad of ['', 'no-dot', 'a.b.c', '###.deadbeef']) {
    const result = verifyToken(bad, SECRET, 1000)
    assert.equal(result.ok, false, `expected reject: ${JSON.stringify(bad)}`)
  }
})

test('refresh token typ survives roundtrip', () => {
  const token = signToken({ sub: 7, email: 'r@y.z', typ: 'refresh' }, SECRET, 1000, 86_400_000)
  const result = verifyToken(token, SECRET, 2000)
  assert.equal(result.ok, true)
  if (result.ok) assert.equal(result.payload.typ, 'refresh')
})

// —— W1.1 租户隔离：payload.sub 即 uid ——

test('uid (= sub) roundtrips for access and refresh tokens', () => {
  const now = 1_700_000_000_000
  const access = signToken({ sub: 42, email: 'a@b.c', typ: 'access' }, SECRET, now)
  const refresh = signToken({ sub: 42, email: 'a@b.c', typ: 'refresh' }, SECRET, now, 86_400_000)
  for (const token of [access, refresh]) {
    const result = verifyToken(token, SECRET, now + 1000)
    assert.equal(result.ok, true)
    if (result.ok) assert.equal(result.payload.sub, 42, 'sub 必须原样保留，路由层以其为 uid')
  }
})

test('different users (sub) produce different tokens and payloads', () => {
  const now = 1_700_000_000_000
  const t1 = signToken({ sub: 1, email: 'u1@x.y', typ: 'access' }, SECRET, now)
  const t2 = signToken({ sub: 2, email: 'u2@x.y', typ: 'access' }, SECRET, now)
  assert.notEqual(t1, t2)
  const r1 = verifyToken(t1, SECRET, now)
  const r2 = verifyToken(t2, SECRET, now)
  assert.ok(r1.ok && r2.ok)
  if (r1.ok && r2.ok) {
    assert.equal(r1.payload.sub, 1)
    assert.equal(r2.payload.sub, 2)
  }
})

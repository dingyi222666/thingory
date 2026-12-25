/**
 * Thingory W1 — 密码哈希（node:crypto scrypt，零外部依赖）。
 *
 * 存储格式：salt = 16 字节随机 hex；passHash = scrypt(password, salt, 64) hex。
 * 校验用 timingSafeEqual 防时序侧信道。
 */
import { randomBytes, scryptSync, timingSafeEqual } from 'node:crypto'

const KEY_LEN = 64

export function hashPassword(password: string, saltHex?: string): { passHash: string; salt: string } {
  const salt = saltHex ?? randomBytes(16).toString('hex')
  const passHash = scryptSync(password, salt, KEY_LEN).toString('hex')
  return { passHash, salt }
}

export function verifyPassword(password: string, saltHex: string, passHashHex: string): boolean {
  const candidate = scryptSync(password, saltHex, KEY_LEN)
  const expected = Buffer.from(passHashHex, 'hex')
  if (candidate.length !== expected.length) return false
  return timingSafeEqual(candidate, expected)
}

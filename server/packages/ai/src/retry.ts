const NON_RETRYABLE_RE = /\b(400|401|403|invalid.?api.?key|unauthorized|forbidden|missing\s+\w+_API_KEY|permission_denied)\b/i

export function isRetryableError(err: unknown): boolean {
  const msg = err instanceof Error ? err.message : String(err)
  return !NON_RETRYABLE_RE.test(msg)
}

export function errReason(err: unknown): string {
  const msg = err instanceof Error ? err.message : String(err)
  return msg
    .replace(/sk-[A-Za-z0-9_-]+/g, 'sk-****')
    .replace(/AIza[A-Za-z0-9_-]+/g, 'AIza****')
    .slice(0, 300)
}

export async function withRetry<T>(
  fn: () => Promise<T>,
  opts: { retries?: number; baseDelayMs?: number } = {},
): Promise<T> {
  const retries = opts.retries ?? 1
  const baseDelayMs = opts.baseDelayMs ?? 350
  let lastErr: unknown
  for (let attempt = 0; attempt <= retries; attempt++) {
    try {
      return await fn()
    } catch (err) {
      lastErr = err
      if (attempt >= retries || !isRetryableError(err)) throw err
      await new Promise((r) => setTimeout(r, baseDelayMs * (attempt + 1)))
    }
  }
  throw lastErr instanceof Error ? lastErr : new Error(String(lastErr))
}

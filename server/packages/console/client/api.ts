import { clearSession, getToken } from './auth'

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message?: string,
  ) {
    super(message || code)
  }
}

export async function apiRequest<T>(
  path: string,
  init: RequestInit & { skipAuth?: boolean } = {},
): Promise<T> {
  const headers = new Headers(init.headers)
  if (!init.skipAuth) {
    const token = getToken()
    if (token) headers.set('Authorization', `Bearer ${token}`)
  }
  if (init.body && !(init.body instanceof Blob) && !(init.body instanceof ArrayBuffer) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json')
  }

  const res = await fetch(path, { ...init, headers })
  const text = await res.text()
  let data: Record<string, unknown> = {}
  if (text) {
    try {
      data = JSON.parse(text) as Record<string, unknown>
    } catch {
      data = { raw: text }
    }
  }
  if (!res.ok) {
    if (res.status === 401 && !init.skipAuth) {
      clearSession()
    }
    const code = typeof data.error === 'string' ? data.error : `http_${res.status}`
    const reason = typeof data.reason === 'string' ? data.reason : undefined
    throw new ApiError(res.status, code, reason ? `${code}: ${reason}` : code)
  }
  return data as T
}

export async function fetchBlobObjectUrl(hash: string): Promise<string> {
  const headers = new Headers()
  const token = getToken()
  if (token) headers.set('Authorization', `Bearer ${token}`)
  const res = await fetch(`/api/v1/blobs/${encodeURIComponent(hash)}`, { headers })
  if (!res.ok) throw new ApiError(res.status, 'blob_fetch_failed')
  const blob = await res.blob()
  return URL.createObjectURL(blob)
}

export async function downloadExportZip(): Promise<void> {
  const headers = new Headers()
  const token = getToken()
  if (token) headers.set('Authorization', `Bearer ${token}`)
  const res = await fetch('/api/v1/export.zip', { headers })
  if (!res.ok) {
    if (res.status === 401) clearSession()
    throw new ApiError(res.status, 'export_failed')
  }
  const blob = await res.blob()
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  const stamp = new Date().toISOString().slice(0, 10)
  a.href = url
  a.download = `thingory-${stamp}.thingory.zip`
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 5_000)
}

export function formatMoney(minor: number | null | undefined, currency = 'CNY'): string {
  if (minor === null || minor === undefined || !Number.isFinite(minor)) return '—'
  const sym = currency === 'USD' ? '$' : '¥'
  return `${sym}${(minor / 100).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

export function formatDate(msOrIso: number | string | null | undefined): string {
  if (msOrIso === null || msOrIso === undefined || msOrIso === '') return '—'
  const d = new Date(msOrIso)
  if (Number.isNaN(d.getTime())) return '—'
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${y}-${m}-${day}`
}

export function formatDateTime(msOrIso: number | string | null | undefined): string {
  if (msOrIso === null || msOrIso === undefined || msOrIso === '') return '—'
  const d = new Date(msOrIso)
  if (Number.isNaN(d.getTime())) return '—'
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) return '0 B'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
}

export interface ConsoleRpc {
  app: string
  stats: {
    items: number
    events: number
    blobs: number
    backups: number
    ai: {
      provider: string
      model: string
      configured: boolean
      supportsMask: boolean
      cutoutStrategy: string
      rembgConfigured: boolean
    }
    atMs: number
  } | null
  refreshStats?: (token: string) => Promise<ConsoleRpc['stats']>
  listBackups?: (token: string) => Promise<{ backups: Array<{ file: string; size: number; at: string }> }>
  createBackup?: (token: string) => Promise<{ file: string; size: number; at: string; pruned: number }>
  runGc?: (
    token: string,
    dryRun: boolean,
  ) => Promise<{
    scanned: number
    removed: number
    freedBytes: number
    dryRun: boolean
    candidates?: Array<{ hash: string; size: number }>
  }>
}

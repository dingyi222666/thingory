import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import type { Context } from 'cordis'
import type {} from '@cordisjs/plugin-webui'
import { getAiStatus } from '@thingory/ai'
import { BACKUP_KEEP, backupDir, listBackups, runBackup, runBlobGc } from '@thingory/backup'

declare module 'cordis' {
  interface Events {
    'thingory:stats-changed'(): void
  }
}

export interface Config {
  dataDir?: string
  keep?: number
}

export const name = 'console'
export const inject = ['webui', 'db', 'auth']

const STATS_INTERVAL_MS = 30_000
const STATS_CHANGED_EVENT = 'thingory:stats-changed'
const PKG_ROOT = fileURLToPath(new URL('..', import.meta.url))

export interface ConsoleStats {
  items: number
  events: number
  blobs: number
  backups: number
  ai: ReturnType<typeof getAiStatus>
  atMs: number
}

function ensureAdmin(ctx: Context, token: unknown) {
  const result = typeof token === 'string' && token !== '' ? ctx.auth.verify(token) : { ok: false as const }
  if (!result.ok || result.payload.typ !== 'access') {
    throw new Error('unauthorized')
  }
  return result.payload
}

export function apply(ctx: Context, config: Config = {}): void {
  const logger = ctx.logger('thingory:console')
  const dataDir = path.resolve(process.cwd(), config.dataDir ?? process.env.THINGS_DATA ?? './data')
  const dir = backupDir(dataDir)
  const keep = config.keep ?? BACKUP_KEEP

  async function readStats(): Promise<ConsoleStats> {
    const [items, events, blobs, backups] = await Promise.all([
      ctx.db.get('items', {}, { fields: ['uuid', 'deletedAt'] }),
      ctx.db.get('item_events', {}, { fields: ['uuid'] }),
      ctx.db.get('blobs_meta', {}, { fields: ['hash'] }),
      listBackups(dir),
    ])
    return {
      items: items.filter((r) => !r.deletedAt).length,
      events: events.length,
      blobs: blobs.length,
      backups: backups.length,
      ai: getAiStatus(),
      atMs: Date.now(),
    }
  }

  const entry = ctx.webui.addEntry(
    {
      baseUrl: import.meta.url,
      source: pathToFileURL(path.join(PKG_ROOT, 'client/index.ts')).href,
      manifest: pathToFileURL(path.join(PKG_ROOT, 'dist/manifest.json')).href,
      modulePath: 'thingory-console',
      routes: ['/login', '/dashboard', '/items{/*path}', '/intake', '/backup{/*path}'],
    },
    {
      app: 'thingory-console',
      stats: null as ConsoleStats | null,

      async refreshStats(token: unknown) {
        ensureAdmin(ctx, token)
        const s = await readStats()
        entry.mutate((d) => {
          d.stats = s
        })
        return s
      },

      async listBackups(token: unknown) {
        ensureAdmin(ctx, token)
        return { backups: await listBackups(dir) }
      },

      async createBackup(token: unknown) {
        ensureAdmin(ctx, token)
        const result = await runBackup(ctx, 'manual', dir, new Date(), keep)
        ctx.emit(STATS_CHANGED_EVENT)
        return result
      },

      async runGc(token: unknown, dryRun: unknown) {
        ensureAdmin(ctx, token)
        const result = await runBlobGc(ctx, { dryRun: dryRun === true, dataDir })
        ctx.emit(STATS_CHANGED_EVENT)
        return result
      },
    },
  )

  const pushStats = () =>
    readStats()
      .then((stats) => {
        entry.mutate((d) => {
          d.stats = stats
        })
      })
      .catch((err) => {
        logger.warn('stats refresh failed: %s', err)
      })

  void pushStats()
  const timer = setInterval(() => void pushStats(), STATS_INTERVAL_MS)
  timer.unref?.()
  ctx.on('dispose' as never, () => clearInterval(timer))
  ctx.on(STATS_CHANGED_EVENT, () => void pushStats())

  logger.info('console webui entry ready (modulePath=thingory-console)')
}

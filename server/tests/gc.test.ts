/**
 * W1.2 单测 — blob GC（src/plugins/backup/gc.ts）。
 * 覆盖：判龄回退（createdAt → 文件 mtime → 保守保留）、候选计算纯函数（引用保护/7 天
 * 边界）、以及 runBlobGc 全流程（dryRun 预演不删 + 正式执行删文件删行 + 审计落盘），
 * blobs_meta 走真实 minato/sqlite（含 W1.2 新增 created_at 列）。
 * 运行：yarn test
 *
 * 注：本文件在顶部设置 THINGS_DATA 指向临时目录后再动态 import（config 在模块求值时读
 * env）；node:test 每个测试文件独立子进程，不影响其它测试文件。
 */
import assert from 'node:assert/strict'
import fsp from 'node:fs/promises'
import os from 'node:os'
import path from 'node:path'
import { test } from 'node:test'

process.env.THINGS_DATA = await fsp.mkdtemp(path.join(os.tmpdir(), 'thingory-gc-data-'))

const gc = await import('@thingory/backup')
const { BLOB_GC_MAX_AGE_MS, blobEffectiveAt, gcCandidates } = gc
const { runBlobGc } = gc
const { blobFilePath, gcAuditFile } = gc

const NOW = 1_800_000_000_000
const DAY = 24 * 60 * 60 * 1000

// —— blobEffectiveAt：判龄依据 ——

test('blobEffectiveAt: created_at 优先；NULL 回退文件 mtime；皆缺 → null（保守保留）', () => {
  const meta = blobEffectiveAt({ hash: 'h', size: 1, createdAt: new Date(NOW - DAY), mtimeMs: NOW - 10 * DAY })
  assert.deepEqual(meta, { at: NOW - DAY, source: 'meta' })

  const file = blobEffectiveAt({ hash: 'h', size: 1, createdAt: null, mtimeMs: NOW - 10 * DAY })
  assert.deepEqual(file, { at: NOW - 10 * DAY, source: 'file' })

  const none = blobEffectiveAt({ hash: 'h', size: 1, createdAt: null, mtimeMs: null })
  assert.equal(none, null)

  // 非法 Date 与非法 mtime 同样视为缺失
  const bad = blobEffectiveAt({ hash: 'h', size: 1, createdAt: new Date(Number.NaN), mtimeMs: Number.NaN })
  assert.equal(bad, null)
})

// —— gcCandidates：候选计算纯函数 ——

test('gcCandidates: 未引用且超 7 天才入选；被引用（含软删行的哈希）保护', () => {
  const rows = [
    { hash: 'referenced', size: 10, createdAt: new Date(NOW - 30 * DAY), mtimeMs: null },
    { hash: 'orphan-old', size: 20, createdAt: new Date(NOW - 8 * DAY), mtimeMs: NOW - 1 * DAY },
    { hash: 'orphan-new', size: 30, createdAt: new Date(NOW - 1 * DAY), mtimeMs: null },
  ]
  const out = gcCandidates(rows, new Set(['referenced']), NOW)
  assert.deepEqual(out, [{ hash: 'orphan-old', size: 20, at: NOW - 8 * DAY, atSource: 'meta' }])
})

test('gcCandidates: 7 天边界——恰好等于保护期视为「已超期」可入选', () => {
  const rows = [
    { hash: 'boundary', size: 1, createdAt: new Date(NOW - BLOB_GC_MAX_AGE_MS), mtimeMs: null },
    { hash: 'inside', size: 1, createdAt: new Date(NOW - BLOB_GC_MAX_AGE_MS + 1), mtimeMs: null },
  ]
  const out = gcCandidates(rows, new Set(), NOW)
  assert.deepEqual(out.map((c) => c.hash), ['boundary'])
})

test('gcCandidates: 判龄回退到 mtime；判不了龄的行保守保留', () => {
  const rows = [
    { hash: 'by-mtime', size: 5, createdAt: null, mtimeMs: NOW - BLOB_GC_MAX_AGE_MS - 1 },
    { hash: 'unknown-age', size: 5, createdAt: null, mtimeMs: null },
  ]
  const out = gcCandidates(rows, new Set(), NOW)
  assert.deepEqual(out, [{ hash: 'by-mtime', size: 5, at: NOW - BLOB_GC_MAX_AGE_MS - 1, atSource: 'file' }])
})

// —— runBlobGc：真实 minato + 文件系统全流程 ——

test('runBlobGc: dryRun 只出候选；正式执行删文件删行、保护期内与被引用项不删、审计落盘', async () => {
  const { Context } = await import('cordis')
  const Minato = (await import('minato')).default
  const SQLiteDriver = (await import('@minatojs/driver-sqlite')).default
  const { defineModels } = await import('@thingory/database')

  const ctx = new Context()
  ctx.baseUrl = 'file://' + process.cwd() + '/'
  ctx.reflect.provide('logger', ctx.logger as never)
  await ctx.plugin(Minato)
  await ctx.plugin(SQLiteDriver, { path: path.join(process.env.THINGS_DATA!, 'gc.db') })
  defineModels(ctx)

  // runBlobGc 内部以 Date.now() 判龄，这里所有时刻相对真实当前时间构造
  const NOW_MS = Date.now()
  const OLD = new Date(NOW_MS - 30 * DAY)
  const NEW = new Date(NOW_MS - 1 * DAY)
  // 引用方：一个存活 item 引用 h-alive，一个软删 item 引用 h-tomb（墓碑也可能复活 → 保护）
  await ctx.database.create('items', {
    uuid: 'item-alive', userId: 1, name: 'A', coverImageHash: 'h-alive',
    createdAt: NEW, updatedAt: NEW,
  })
  await ctx.database.create('items', {
    uuid: 'item-tomb', userId: 1, name: 'B', coverImageHash: 'h-tomb',
    createdAt: NEW, updatedAt: NEW, deletedAt: NEW,
  })

  const mkBlob = async (hash: string, body: string, createdAt: Date | null, mtime?: number) => {
    const file = blobFilePath(hash)
    await fsp.mkdir(path.dirname(file), { recursive: true })
    await fsp.writeFile(file, body)
    if (mtime != null) {
      await fsp.utimes(file, new Date(mtime), new Date(mtime))
    }
    await ctx.database.create('blobs_meta', { hash, size: body.length, ...(createdAt ? { createdAt } : {}) })
  }
  await mkBlob('h-alive', 'a'.repeat(100), OLD)
  await mkBlob('h-tomb', 't'.repeat(100), OLD)
  await mkBlob('h-old-file', 'o'.repeat(50), OLD) // 未引用+超期+文件在 → 删文件删行，free 50
  await mkBlob('h-old-nofile', 'n'.repeat(40), OLD) // 未引用+超期+文件缺 → 只删行，free 0
  await fsp.unlink(blobFilePath('h-old-nofile'))
  await mkBlob('h-new', 'w'.repeat(10), NEW) // 保护期内 → 保留
  await mkBlob('h-mtime-old', 'm'.repeat(20), null, NOW_MS - 8 * DAY) // created_at 缺失回退 mtime → 删，free 20
  await mkBlob('h-unknown', 'u'.repeat(5), null) // 无列值且文件刚写入（mtime=now）→ 回退 mtime → 保护期内保留

  // dryRun：只出候选 + 审计，不删
  const dry = await runBlobGc(ctx, { dryRun: true })
  assert.equal(dry.scanned, 7)
  assert.deepEqual(
    dry.candidates.map((c) => c.hash).sort(),
    ['h-mtime-old', 'h-old-file', 'h-old-nofile'],
  )
  assert.equal(dry.removed, 0)
  assert.equal(dry.freedBytes, 0)
  const metaAfterDry = await ctx.database.get('blobs_meta', {})
  assert.equal(metaAfterDry.length, 7, 'dryRun 不得删行')

  // 正式执行
  const result = await runBlobGc(ctx, {})
  assert.equal(result.dryRun, false)
  assert.equal(result.removed, 3)
  assert.equal(result.freedBytes, 70, '只按实际 unlink 成功的文件计（50+20；缺失文件 40 不计）')
  const metas = await ctx.database.get('blobs_meta', {})
  const hashes = metas.map((m) => m.hash).sort()
  assert.deepEqual(hashes, ['h-alive', 'h-new', 'h-tomb', 'h-unknown'], '引用/保护期/判不了龄的行保留')
  await assert.rejects(fsp.access(blobFilePath('h-old-file'))) // 文件已删
  assert.ok(await fsp.access(blobFilePath('h-new')).then(() => true, () => false), '保护期内文件保留')

  // 审计文件：删除前已写候选清单，终态含 stats
  const audit = JSON.parse(await fsp.readFile(gcAuditFile(), 'utf8'))
  assert.equal(audit.dryRun, false)
  assert.equal(audit.stats.scanned, 7)
  assert.equal(audit.stats.removed, 3)
  assert.equal(audit.stats.freedBytes, 70)
  assert.equal(audit.candidates.length, 3)
})

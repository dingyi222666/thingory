/**
 * W3 提前 — 数据导出/导入 round-trip 单测。
 *
 * 直连 minato（不走 HTTP，参照 src/db-test.ts 的裸 Context 模式，:memory: 库），
 * 只依赖 items 表现有列；harness 自带 extend 定义，不受并行团队改 schema 影响。
 * 运行：yarn test
 */
import assert from 'node:assert/strict'
import crypto from 'node:crypto'
import fs from 'node:fs/promises'
import os from 'node:os'
import path from 'node:path'
import { pathToFileURL } from 'node:url'
import { test } from 'node:test'
import { Context } from 'cordis'
import Minato from 'minato'
import SQLiteDriver from '@minatojs/driver-sqlite'
import type { Database } from 'minato'
import { exportData, importData, ImportError, buildZip, readZipEntries, parseCsv, ITEMS_CSV_COLUMNS } from '@thingory/export'

// ---------------------------------------------------------------- harness

async function createDb(): Promise<{ ctx: Context; db: Database }> {
  const ctx = new Context()
  ctx.baseUrl = pathToFileURL(process.cwd()).href + '/'
  ctx.reflect.provide('logger', ctx.logger as never)
  await ctx.plugin(Minato)
  await ctx.plugin(SQLiteDriver, { path: ':memory:' })
  // 与 src/schema.ts 的 items/blobs_meta/change_log/item_events 现有列一致（W1.1 含 userId；harness 自持）
  ctx.model.extend('items', {
    uuid: { type: 'string', length: 36 },
    userId: { type: 'integer' },
    name: { type: 'string', length: 200 },
    categoryId: { type: 'integer', nullable: true },
    roomId: { type: 'string', length: 36, nullable: true },
    tagIds: { type: 'json', initial: [] },
    purchasePrice: { type: 'integer', nullable: true },
    currency: { type: 'string', length: 8, initial: 'CNY' },
    purchaseAt: { type: 'bigint', nullable: true },
    channel: { type: 'string', length: 100, nullable: true },
    coverImageHash: { type: 'string', length: 64, nullable: true },
    notes: { type: 'text', nullable: true },
    createdAt: 'timestamp',
    updatedAt: 'timestamp',
    deletedAt: { type: 'timestamp', nullable: true },
  }, { primary: 'uuid', autoInc: false })
  ctx.model.extend('blobs_meta', {
    hash: { type: 'string', length: 64 },
    size: { type: 'integer', initial: 0 },
    mime: { type: 'string', length: 100, initial: 'application/octet-stream' },
  }, { primary: 'hash', autoInc: false })
  ctx.model.extend('change_log', {
    rev: { type: 'integer', initial: 1 },
    entity: { type: 'string', length: 32 },
    uuid: { type: 'string', length: 36 },
    op: { type: 'string', length: 8 },
    at: 'timestamp',
    userId: { type: 'integer' },
  }, { primary: 'rev', autoInc: true })
  ctx.model.extend('item_events', {
    uuid: { type: 'string', length: 36 },
    itemUuid: { type: 'string', length: 36 },
    userId: { type: 'integer' },
    type: { type: 'string', length: 32 },
    amount: { type: 'integer', initial: 0 },
    occurredAt: 'timestamp',
    note: { type: 'text', nullable: true },
  }, { primary: 'uuid', autoInc: false })
  return { ctx, db: ctx.database }
}

async function tmpDir(prefix: string): Promise<string> {
  return fs.mkdtemp(path.join(os.tmpdir(), prefix))
}

interface SeedRow {
  uuid: string
  name: string
  coverImageHash?: string | null
  purchasePrice?: number
  tagIds?: number[]
  notes?: string | null
  channel?: string | null
  deletedAt?: Date | null
  updatedAt?: Date
}

async function seedThreeItems(db: Database, userId = 7): Promise<{ h1: string; blobData: Buffer; uuids: string[] }> {
  const T0 = Date.UTC(2026, 0, 15, 8, 0, 0)
  const blobData = Buffer.from('PNG-mock-image-bytes-for-thingory-export-test')
  const h1 = crypto.createHash('sha256').update(blobData).digest('hex')
  const rows: SeedRow[] = [
    {
      uuid: crypto.randomUUID(),
      name: '机械键盘',
      coverImageHash: h1,
      purchasePrice: 39900,
      tagIds: [1, 2],
      notes: '青轴, 带"引号"与\n换行', // 顺便验证 CSV 转义
      channel: '京东',
      updatedAt: new Date(T0),
    },
    {
      uuid: crypto.randomUUID(),
      name: '帐篷',
      coverImageHash: 'f'.repeat(64), // 被引用但文件缺失 → 导出容错跳过
      purchasePrice: 45900,
      tagIds: [],
      notes: null,
      channel: null,
      updatedAt: new Date(T0 + 1000),
    },
    {
      uuid: crypto.randomUUID(),
      name: '旧水杯',
      coverImageHash: null,
      purchasePrice: 2590,
      tagIds: [3],
      notes: null,
      channel: '淘宝',
      deletedAt: new Date(T0 + 2000), // 软删墓碑也要进导出
      updatedAt: new Date(T0 + 2000),
    },
  ]
  for (const r of rows) {
    await db.create('items', {
      uuid: r.uuid,
      userId,
      name: r.name,
      categoryId: r.name === '机械键盘' ? 1 : null,
      roomId: null,
      tagIds: r.tagIds ?? [],
      purchasePrice: r.purchasePrice ?? null,
      currency: 'CNY',
      purchaseAt: BigInt(T0),
      channel: r.channel ?? null,
      coverImageHash: r.coverImageHash ?? null,
      notes: r.notes ?? null,
      createdAt: new Date(T0),
      updatedAt: r.updatedAt ?? new Date(T0),
      deletedAt: r.deletedAt ?? null,
    } as never)
  }
  return { h1, blobData, uuids: rows.map((r) => r.uuid) }
}

// ---------------------------------------------------------------- 导出

test('export: zip 含 4 类成员、manifest counts、CSV 行数与转义', async () => {
  const { db } = await createDb()
  const blobDir = await tmpDir('thingory-export-a-')
  const { h1, blobData, uuids } = await seedThreeItems(db)
  await fs.mkdir(path.join(blobDir, h1.slice(0, 2)), { recursive: true })
  await fs.writeFile(path.join(blobDir, h1.slice(0, 2), h1), blobData)
  // 未被引用的 blobs_meta（无文件）→ 不应进 zip
  await db.create('blobs_meta', { hash: 'a'.repeat(64), size: 1, mime: 'image/png' } as never)

  const zip = await exportData(db, { blobDir, userId: 7 })
  const entries = await readZipEntries(zip)
  assert.deepEqual([...entries.keys()].sort(), ['images/' + h1, 'items.csv', 'items.json', 'manifest.json'])

  const manifest = JSON.parse(entries.get('manifest.json')!.toString('utf8'))
  assert.equal(manifest.app, 'thingory')
  assert.equal(manifest.schema, 1)
  assert.deepEqual(manifest.counts, { items: 3, events: 0, blobs: 1 })
  assert.ok(typeof manifest.exportedAt === 'string' && !Number.isNaN(Date.parse(manifest.exportedAt)))

  const items = JSON.parse(entries.get('items.json')!.toString('utf8'))
  assert.equal(items.length, 3)
  assert.deepEqual(items.map((i: { uuid: string }) => i.uuid).sort(), [...uuids].sort())
  const kb = items.find((i: { name: string }) => i.name === '机械键盘')
  assert.equal(kb.purchasePrice, 39900)
  assert.equal(Number(kb.purchaseAt), Date.UTC(2026, 0, 15, 8, 0, 0))

  const csvRaw = entries.get('items.csv')!.toString('utf8')
  assert.ok(csvRaw.startsWith('\uFEFF'), 'items.csv 应带 UTF-8 BOM')
  const rows = parseCsv(csvRaw.replace(/^\uFEFF/, ''))
  assert.equal(rows.length, 4) // 表头 + 3 条（含软删墓碑）
  assert.deepEqual(rows[0], [...ITEMS_CSV_COLUMNS])
  const col = (name: string) => rows[0].indexOf(name)
  const kbRow = rows.find((r) => r[0] === kb.uuid)!
  assert.equal(kbRow[col('name')], '机械键盘')
  assert.equal(kbRow[col('tagIds')], '1;2') // tagIds 分号拼接
  assert.equal(kbRow[col('purchasePrice')], '39900')
  assert.equal(kbRow[col('notes')], '青轴, 带"引号"与\n换行') // 转义无损
})

// ---------------------------------------------------------------- 导入

test('import: 空库还原 3 条 + 图片落盘；二次导入 skipped=3', async () => {
  const a = await createDb()
  const blobDirA = await tmpDir('thingory-export-b-')
  const { h1, blobData } = await seedThreeItems(a.db)
  await fs.mkdir(path.join(blobDirA, h1.slice(0, 2)), { recursive: true })
  await fs.writeFile(path.join(blobDirA, h1.slice(0, 2), h1), blobData)
  const zip = await exportData(a.db, { blobDir: blobDirA })

  const b = await createDb()
  const blobDirB = await tmpDir('thingory-import-b-')
  const r1 = await importData(b.db, zip, { blobDir: blobDirB, userId: 8 })
  assert.equal(r1.added, 3)
  assert.equal(r1.skipped, 0)
  assert.equal(r1.updated, 0)
  assert.equal(r1.conflicts, 0)
  assert.equal(r1.imagesImported, 1)

  const rows = await b.db.get('items', { userId: 8 })
  assert.equal(rows.length, 3)
  assert.ok(rows.every((r) => r.userId === 8), '导入行应盖目标用户章')
  const kb = rows.find((r) => r.name === '机械键盘') as { purchasePrice: number; purchaseAt: bigint; tagIds: number[] }
  assert.equal(kb.purchasePrice, 39900)
  assert.equal(Number(kb.purchaseAt), Date.UTC(2026, 0, 15, 8, 0, 0))
  assert.deepEqual(kb.tagIds, [1, 2])
  const cup = rows.find((r) => r.name === '旧水杯') as { deletedAt: Date | null }
  assert.ok(cup.deletedAt, '软删墓碑应一并还原')

  // 图片按内容寻址落盘
  const restored = await fs.readFile(path.join(blobDirB, h1.slice(0, 2), h1))
  assert.ok(restored.equals(blobData))
  // 导入写入 change_log（增量同步可见）
  const logs = await b.db.get('change_log', { userId: 8 })
  assert.equal(logs.length, 3)
  assert.ok(logs.every((l) => l.entity === 'item' && l.op === 'upsert' && l.userId === 8))

  // 二次导入：幂等
  const r2 = await importData(b.db, zip, { blobDir: blobDirB, userId: 8 })
  assert.equal(r2.added, 0)
  assert.equal(r2.skipped, 3)
  assert.equal(r2.imagesImported, 0)
})

test('import: LWW——单条严格更新的 zip 覆盖本地，旧条目跳过', async () => {
  const a = await createDb()
  const blobDirA = await tmpDir('thingory-export-c-')
  const { h1, blobData } = await seedThreeItems(a.db)
  await fs.mkdir(path.join(blobDirA, h1.slice(0, 2)), { recursive: true })
  await fs.writeFile(path.join(blobDirA, h1.slice(0, 2), h1), blobData)
  const zip = await exportData(a.db, { blobDir: blobDirA, userId: 7 })

  const b = await createDb()
  const blobDirB = await tmpDir('thingory-import-c-')
  await importData(b.db, zip, { blobDir: blobDirB, userId: 8 })

  // 篡改 items.json：仅推进「机械键盘」1 小时 → 重打包
  const entries = await readZipEntries(zip)
  const items = JSON.parse(entries.get('items.json')!.toString('utf8'))
  for (const it of items) {
    if (it.name === '机械键盘') {
      it.name = '机械键盘·导入更新'
      it.updatedAt = new Date(Date.parse(it.updatedAt) + 3_600_000).toISOString()
    }
  }
  const zip2 = await buildZip([
    { name: 'manifest.json', data: entries.get('manifest.json')! },
    { name: 'items.json', data: Buffer.from(JSON.stringify(items), 'utf8') },
    { name: 'items.csv', data: entries.get('items.csv')! },
    { name: `images/${h1}`, data: blobData },
  ])
  const r = await importData(b.db, zip2, { blobDir: blobDirB, userId: 8 })
  assert.deepEqual({ added: r.added, skipped: r.skipped, updated: r.updated }, { added: 0, skipped: 2, updated: 1 })
  const rows = await b.db.get('items', { userId: 8 })
  assert.ok(rows.some((row) => row.name === '机械键盘·导入更新'))
})

test('import: 坏包与非 thingory manifest → 400 语义的 ImportError', async () => {
  const { db } = await createDb()
  await assert.rejects(
    () => importData(db, Buffer.from('this is not a zip')),
    (err: unknown) => err instanceof ImportError && err.code === 'invalid_zip',
  )
  const fake = await buildZip([{ name: 'manifest.json', data: Buffer.from(JSON.stringify({ app: 'other-app', schema: 1 })) }])
  const blobDirD = await tmpDir('thingory-import-d-')
  await assert.rejects(
    () => importData(db, fake, { blobDir: blobDirD }),
    (err: unknown) => err instanceof ImportError && err.code === 'invalid_manifest',
  )
  // 图片 hash 与内容不符 → 拒绝
  const zip = await buildZip([
    { name: 'manifest.json', data: Buffer.from(JSON.stringify({ app: 'thingory', schema: 1 })) },
    { name: 'items.json', data: Buffer.from('[]') },
    { name: `images/${'b'.repeat(64)}`, data: Buffer.from('tampered') },
  ])
  const blobDirE = await tmpDir('thingory-import-e-')
  await assert.rejects(
    () => importData(db, zip, { blobDir: blobDirE }),
    (err: unknown) => err instanceof ImportError && err.code === 'image_hash_mismatch',
  )
})

test('import/export: 租户隔离——导出按用户过滤；uuid 被他人占用记 conflicts', async () => {
  const a = await createDb()
  const blobDirA = await tmpDir('thingory-export-f-')
  const { h1, blobData, uuids } = await seedThreeItems(a.db, 7)
  await fs.mkdir(path.join(blobDirA, h1.slice(0, 2)), { recursive: true })
  await fs.writeFile(path.join(blobDirA, h1.slice(0, 2), h1), blobData)
  const zip = await exportData(a.db, { blobDir: blobDirA, userId: 7 })

  // 用户 9 抢先占住导出包里的一个 uuid
  const b = await createDb()
  const blobDirB = await tmpDir('thingory-import-f-')
  await b.db.create('items', {
    uuid: uuids[0],
    userId: 9,
    name: '他人同uuid',
    categoryId: null,
    roomId: null,
    tagIds: [],
    purchasePrice: null,
    currency: 'CNY',
    purchaseAt: null,
    channel: null,
    coverImageHash: null,
    notes: null,
    createdAt: new Date(),
    updatedAt: new Date(),
    deletedAt: null,
  } as never)

  const r = await importData(b.db, zip, { blobDir: blobDirB, userId: 10 })
  assert.equal(r.conflicts, 1)
  assert.equal(r.added, 2)
  const mine = await b.db.get('items', { userId: 10 })
  assert.equal(mine.length, 2)
  assert.ok(mine.every((row) => row.userId === 10))
  // 他人数据原封不动
  assert.equal((await b.db.get('items', { userId: 9 })).length, 1)

  // 用户 10 的导出只包含自己的条目（items.csv 同步过滤）
  const zip2 = await exportData(b.db, { blobDir: blobDirB, userId: 10 })
  const entries = await readZipEntries(zip2)
  const manifest = JSON.parse(entries.get('manifest.json')!.toString('utf8'))
  assert.deepEqual(manifest.counts, { items: 2, events: 0, blobs: 0 })
  const items = JSON.parse(entries.get('items.json')!.toString('utf8'))
  assert.ok(items.every((i: { uuid: string }) => i.uuid !== uuids[0]))
})

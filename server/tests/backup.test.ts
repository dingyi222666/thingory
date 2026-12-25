/**
 * W1.2 单测 — 备份插件（src/plugins/backup/）。
 * 覆盖：文件名/过滤纯函数、保留策略切分、SQL 字面量转义、listBackups（真实临时目录）、
 *       以及 VACUUM INTO 落盘实证（cordis+minato+@minatojs/driver-sqlite 自建 Context，
 *       驱动 `_run` 原生执行 `VACUUM INTO '<file>'`——零新依赖的 raw exec 入口）。
 * 运行：yarn test
 */
import assert from 'node:assert/strict'
import fs from 'node:fs'
import fsp from 'node:fs/promises'
import os from 'node:os'
import path from 'node:path'
import { test } from 'node:test'
import { pathToFileURL } from 'node:url'

import {
  BACKUP_KEEP,
  backupFileName,
  isBackupFileName,
  listBackups,
  pruneBackups,
  runBackup,
  sqlLiteral,
} from '@thingory/backup'

// —— 纯函数：文件名与过滤 ——

test('backupFileName: thingory-YYYYMMDD-HHmmss.db（本地时间补零）', () => {
  const d = new Date(2026, 8, 5, 7, 8, 9) // 本地 2026-09-05 07:08:09
  assert.equal(backupFileName(d), 'thingory-20260905-070809.db')
  const d2 = new Date(2026, 11, 31, 23, 59, 59)
  assert.equal(backupFileName(d2), 'thingory-20261231-235959.db')
})

test('isBackupFileName: 只认本插件命名，混入文件不进备份列表', () => {
  assert.equal(isBackupFileName('thingory-20260905-070809.db'), true)
  assert.equal(isBackupFileName('smoke.db'), false)
  assert.equal(isBackupFileName('thingory-20260905-070809.db-wal'), false)
  assert.equal(isBackupFileName('thingory-20260905.db'), false)
  assert.equal(isBackupFileName(''), false)
})

// —— 纯函数：保留策略（排序责任在调用方：约定入参为新→旧） ——

test('pruneBackups: 默认保留 14 份，其余进入 remove（新→旧切前 N）', () => {
  const files = Array.from({ length: 20 }, (_, i) => `b-${20 - i}`) // b-20 最新 … b-1 最旧
  const { keep, remove } = pruneBackups(files)
  assert.equal(keep.length, BACKUP_KEEP)
  assert.equal(keep[0], 'b-20')
  assert.equal(keep[BACKUP_KEEP - 1], 'b-7')
  assert.deepEqual(remove, ['b-6', 'b-5', 'b-4', 'b-3', 'b-2', 'b-1'])
})

test('pruneBackups: 不足 keep 时全部保留、remove 为空', () => {
  const { keep, remove } = pruneBackups(['a', 'b'], 14)
  assert.deepEqual(keep, ['a', 'b'])
  assert.deepEqual(remove, [])
})

// —— 纯函数：SQL 字面量转义（VACUUM INTO 路径内联） ——

test('sqlLiteral: 单引号翻倍并包引号，路径含引号不破坏语句', () => {
  assert.equal(sqlLiteral("/tmp/a'b/c.db"), "'/tmp/a''b/c.db'")
  assert.equal(sqlLiteral('/tmp/plain.db'), "'/tmp/plain.db'")
})

// —— listBackups（真实临时目录） ——

test('listBackups: 倒序、带 size/at，忽略非本插件命名文件；目录缺失视为空', async () => {
  const dir = await fsp.mkdtemp(path.join(os.tmpdir(), 'thingory-list-'))
  try {
    for (const name of ['thingory-20260101-000000.db', 'thingory-20260102-000000.db']) {
      await fsp.writeFile(path.join(dir, name), name) // size = 文件名长度
    }
    await fsp.writeFile(path.join(dir, 'junk.db'), 'junk')
    const list = await listBackups(dir)
    assert.equal(list.length, 2)
    assert.equal(list[0].file, 'thingory-20260102-000000.db') // 新的在前
    assert.equal(list[0].size, 'thingory-20260102-000000.db'.length)
    // at 来自文件名按「本地时间」解析（与 backupFileName 对称），转 ISO 比较
    assert.equal(list[0].at, new Date(2026, 0, 2, 0, 0, 0).toISOString())

    const missing = await listBackups(path.join(dir, 'not-exist'))
    assert.deepEqual(missing, [])
  } finally {
    await fsp.rm(dir, { recursive: true, force: true })
  }
})

// —— VACUUM INTO + 保留清理（自建 cordis Context，独立于 src/index.ts） ——

/** 与 src/db-test.ts 同款裸 cordis 引导（baseUrl + provide logger，缺一不可） */
async function bootstrapSqlite(dbPath: string) {
  const { Context } = await import('cordis')
  const Minato = (await import('minato')).default
  const SQLiteDriver = (await import('@minatojs/driver-sqlite')).default
  const { defineModels } = await import('@thingory/database')

  const ctx = new Context()
  ctx.baseUrl = pathToFileURL(process.cwd()).href + '/'
  ctx.reflect.provide('logger', ctx.logger as never)
  await ctx.plugin(Minato)
  await ctx.plugin(SQLiteDriver, { path: dbPath })
  defineModels(ctx) // 业务表（含 W1.2 refresh_revocations / blobs_meta.createdAt）
  return ctx
}

test('runBackup: VACUUM INTO 落盘为合法 SQLite 快照，且超量旧备份被清理', async () => {
  const tmp = await fsp.mkdtemp(path.join(os.tmpdir(), 'thingory-backup-'))
  const dbPath = path.join(tmp, 'app.db')
  const bakDir = path.join(tmp, 'backups')
  try {
    const ctx = await bootstrapSqlite(dbPath) // 驱动对绝对路径按 ctx.baseUrl 解析结果不变
    // 写一行数据，保证快照非空库
    await ctx.database.create('refresh_revocations', { tokenHash: 'a'.repeat(64), revokedAt: new Date() })

    // 15 次备份（显式传入错开的 now，规避同名去重；每次 VACUUM INTO 落盘一次）
    const base = new Date(2026, 8, 1, 0, 0, 0)
    let last
    for (let i = 0; i < 15; i++) {
      last = await runBackup(ctx, 'manual', bakDir, new Date(base.getTime() + i * 1000))
    }
    assert.equal(last.file, 'thingory-20260901-000014.db')
    assert.ok(last.size > 0, '备份文件应有内容')
    assert.equal(last.pruned.length, 1, '第 15 份触发保留策略，清理最旧 1 份')
    assert.equal(last.pruned[0], 'thingory-20260901-000000.db')
    assert.ok(!fs.existsSync(path.join(bakDir, 'thingory-20260901-000000.db')), '最旧备份应已被删除')

    const list = await listBackups(bakDir)
    assert.equal(list.length, BACKUP_KEEP, '目录里应只剩 14 份')
    // 备份文件头应为 SQLite 魔数（快照可被 sqlite 工具直接打开）
    const head = await fsp.readFile(path.join(bakDir, last.file))
    assert.ok(head.subarray(0, 15).toString('utf8').startsWith('SQLite format 3'), '应为 SQLite 文件头')
  } finally {
    await fsp.rm(tmp, { recursive: true, force: true })
  }
})

test('runBackup: 同秒重复触发复用已有快照（VACUUM INTO 不覆盖已存在文件）', async () => {
  const tmp = await fsp.mkdtemp(path.join(os.tmpdir(), 'thingory-backup2-'))
  try {
    const ctx = await bootstrapSqlite(path.join(tmp, 'app.db'))
    const same = new Date(2026, 8, 1, 12, 0, 0)
    const first = await runBackup(ctx, 'startup', path.join(tmp, 'backups'), same)
    const second = await runBackup(ctx, 'manual', path.join(tmp, 'backups'), same)
    assert.equal(second.file, first.file)
    assert.equal(second.size, first.size)
    assert.deepEqual(second.pruned, [])
  } finally {
    await fsp.rm(tmp, { recursive: true, force: true })
  }
})

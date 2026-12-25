/**
 * Thingory W1 spike — minato 4.0.1 + @minatojs/driver-sqlite 5.0.3 通过 cordis Context 装载
 *
 * 验证：建表 / 插入 3 条 / 查询 / 更新 / 删除 / 自增 rev 递增 / 事务（提交与回滚）
 * 运行：yarn tsx src/db-test.ts
 *
 * 注：表名带 spike_ 前缀，避免与 src/types.ts 的业务表（items/change_log 等）
 *     全局 module augmentation 冲突；验证语义与原 spike 完全一致。
 */
import crypto from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { Context } from 'cordis'
import Minato from 'minato'
import SQLiteDriver from '@minatojs/driver-sqlite'

interface SpikeItemRow {
  uuid: string
  name: string
  price: number
  updated_at: Date | null
}

interface SpikeChangeLogRow {
  rev: number
  entity: string
  uuid: string
  op: string
}

declare module 'minato' {
  interface Tables {
    spike_items: SpikeItemRow
    spike_change_log: SpikeChangeLogRow
  }
}

const here = path.dirname(fileURLToPath(import.meta.url))
const dbPath = path.resolve(here, '../data/spike.db')

async function main() {
  // 从全新数据库开始，保证 rev 证据确定性
  fs.mkdirSync(path.dirname(dbPath), { recursive: true })
  for (const suffix of ['', '-wal', '-shm']) {
    const f = dbPath + suffix
    if (fs.existsSync(f)) fs.rmSync(f)
  }

  const ctx = new Context()
  // 裸 cordis 引导（对齐 cordis CLI bin.js 的做法）：
  // 1. baseUrl：driver-sqlite 用 new URL(path, ctx.baseUrl) 解析数据库文件路径
  ctx.baseUrl = pathToFileURL(process.cwd()).href + '/'
  // 2. driver-sqlite 声明 Inject('logger', false)，需要 registry 中存在 logger 服务，
  //    而裸 cordis 的 ctx.logger 不走服务注册，故手动 provide
  ctx.reflect.provide('logger', ctx.logger as never)
  await ctx.plugin(Minato)
  await ctx.plugin(SQLiteDriver, { path: './data/spike.db' })

  const db = ctx.database
  console.log('[1] drivers registered:', ctx.model.drivers.length)

  // 建表
  ctx.model.extend('spike_items', {
    uuid: { type: 'string', length: 36 },
    name: 'string',
    price: { type: 'float', initial: 0 },
    updated_at: { type: 'timestamp' },
  }, { primary: 'uuid', autoInc: false })

  ctx.model.extend('spike_change_log', {
    rev: { type: 'integer', initial: 1 },
    entity: 'string',
    uuid: 'string',
    op: 'string',
  }, { primary: 'rev', autoInc: true })
  console.log('[2] tables defined: spike_items(uuid PK), spike_change_log(rev autoInc PK)')

  // 插入 3 条（spike_items + spike_change_log），观察 rev 是否递增
  const uuids = [0, 1, 2].map(() => crypto.randomUUID())
  for (let i = 0; i < 3; i++) {
    const row = await db.create('spike_items', {
      uuid: uuids[i],
      name: `item-${i + 1}`,
      price: 10.5 * (i + 1),
      updated_at: new Date(),
    })
    const log = await db.create('spike_change_log', { entity: 'items', uuid: row.uuid, op: 'insert' })
    console.log(`[3] insert #${i + 1}: uuid=${row.uuid} name=${row.name} price=${row.price} -> change_log rev=${log.rev}`)
  }

  // 查询
  const rows = await db.get('spike_items', {})
  console.log(`[4] query all: ${rows.length} rows`)
  for (const r of rows) console.log('   ', JSON.stringify(r))

  // 更新
  await db.set('spike_items', { uuid: uuids[0] }, { price: 199.5, updated_at: new Date() })
  const logUpd = await db.create('spike_change_log', { entity: 'items', uuid: uuids[0], op: 'update' })
  const afterUpd = await db.get('spike_items', { uuid: uuids[0] })
  console.log(`[5] update spike_items[${uuids[0]}].price -> ${afterUpd[0]?.price} (updated_at type = ${Object.prototype.toString.call(afterUpd[0]?.updated_at)}), change_log rev=${logUpd.rev}`)

  // 删除
  await db.remove('spike_items', { uuid: uuids[2] })
  const logDel = await db.create('spike_change_log', { entity: 'items', uuid: uuids[2], op: 'delete' })
  const afterDel = await db.get('spike_items', {})
  console.log(`[6] remove spike_items[${uuids[2]}] -> remaining ${afterDel.length} rows, change_log rev=${logDel.rev}`)

  // rev 全量核对
  const logs = await db.get('spike_change_log', {})
  console.log('[7] change_log revs:', logs.map(l => l.rev).join(', '))

  // 事务：提交
  const txUuid = crypto.randomUUID()
  await db.transact(async (tx) => {
    await tx.create('spike_items', { uuid: txUuid, name: 'tx-committed', price: 1, updated_at: new Date() })
  })
  const committed = await db.get('spike_items', { uuid: txUuid })
  console.log(`[8] transaction COMMIT: row visible after transact = ${committed.length === 1}`)

  // 事务：回滚
  const rbUuid = crypto.randomUUID()
  try {
    await db.transact(async (tx) => {
      await tx.create('spike_items', { uuid: rbUuid, name: 'tx-rollback', price: 1, updated_at: new Date() })
      throw new Error('boom: force rollback')
    })
  } catch (e) {
    console.log('[9] transaction ROLLBACK triggered:', (e as Error).message)
  }
  const rolledBack = await db.get('spike_items', { uuid: rbUuid })
  console.log(`[9] after rollback, row exists = ${rolledBack.length === 1}（期望 false）`)

  const finalRows = await db.get('spike_items', {})
  console.log(`[10] final items count = ${finalRows.length}（期望 3：原 3 条 - 删 1 + 事务提交 1）`)

  console.log('[done] all db checks finished')
  process.exit(0)
}

main().catch((e) => {
  console.error('[db-test] FAILED:', e)
  process.exitCode = 1
})

/**
 * W1 单测 — LWW 合并纯函数（lwwDecide）。
 * 运行：yarn test
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { lwwDecide } from '@thingory/shared'

const T0 = 1_000
const T1 = 2_000

test('upsert on missing server row → insert', () => {
  assert.deepEqual(lwwDecide('upsert', T1, null), { accepted: true, write: 'insert' })
})

test('delete on missing server row → log-only tombstone', () => {
  assert.deepEqual(lwwDecide('delete', T1, null), { accepted: true, write: 'log' })
})

test('upsert strictly newer → update', () => {
  const d = lwwDecide('upsert', T1, { updatedAt: T0, deletedAt: null })
  assert.equal(d.accepted, true)
  assert.equal(d.write, 'update')
})

test('upsert equal timestamp → stale (reject)', () => {
  const d = lwwDecide('upsert', T0, { updatedAt: T0, deletedAt: null })
  assert.equal(d.accepted, false)
  assert.equal(d.write, 'none')
  assert.equal(d.reason, 'stale')
})

test('upsert older → stale (reject)', () => {
  const d = lwwDecide('upsert', T0, { updatedAt: T1, deletedAt: null })
  assert.equal(d.accepted, false)
  assert.equal(d.reason, 'stale')
})

test('upsert newer over soft-deleted → resurrect', () => {
  const d = lwwDecide('upsert', T1 + 1, { updatedAt: T1, deletedAt: T1 })
  assert.equal(d.accepted, true)
  assert.equal(d.write, 'resurrect')
})

test('upsert older than tombstone → stale', () => {
  const d = lwwDecide('upsert', T0, { updatedAt: T1, deletedAt: T1 })
  assert.equal(d.accepted, false)
  assert.equal(d.reason, 'stale')
})

test('delete newer than server → tombstone', () => {
  const d = lwwDecide('delete', T1, { updatedAt: T0, deletedAt: null })
  assert.equal(d.accepted, true)
  assert.equal(d.write, 'tombstone')
})

test('delete ties go to delete (avoid zombie resurrection)', () => {
  const d = lwwDecide('delete', T0, { updatedAt: T0, deletedAt: null })
  assert.equal(d.accepted, true)
  assert.equal(d.write, 'tombstone')
})

test('delete older than server → stale', () => {
  const d = lwwDecide('delete', T0, { updatedAt: T1, deletedAt: null })
  assert.equal(d.accepted, false)
  assert.equal(d.reason, 'stale')
})

test('delete on already-deleted row → idempotent none', () => {
  const d = lwwDecide('delete', T1, { updatedAt: T1, deletedAt: T1 })
  assert.equal(d.accepted, true)
  assert.equal(d.write, 'none')
})

test('invalid timestamps rejected', () => {
  assert.equal(lwwDecide('upsert', Number.NaN, null).accepted, false)
  assert.equal(lwwDecide('delete', Number.NaN, { updatedAt: T0, deletedAt: null }).accepted, false)
})

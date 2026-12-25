/**
 * database 插件 — minato 表模型定义（行类型 + Tables 扩充 + 默认分类 seed）。
 *
 * 表清单：
 *  users(id 自增 PK, email 唯一, passHash, salt, createdAt)
 *  items(uuid PK, userId, name, categoryId, roomId, tagIds(json), purchasePrice(int 最小货币单位),
 *        currency, purchaseAt(bigint ms|null), channel, coverImageHash, notes,
 *        createdAt, updatedAt, deletedAt|null)
 *  item_events(uuid PK, itemUuid, userId, type, amount, occurredAt, note)
 *  change_log(rev 自增 PK, entity, uuid, op, at, userId)
 *  blobs_meta(hash PK, size, mime, created_at|null)
 *  refresh_revocations(tokenHash PK, revokedAt)
 *  categories(id 自增 PK, name 唯一, createdAt)
 *
 * W1.2 口径（沿用）：blobs_meta.created_at 可空 —— 旧行经 ALTER 补列后为 NULL，
 * GC 对 NULL 回退文件 mtime 判龄（见 backup/gc.ts）；新上传路径（blobs 插件）已写该列。
 */
import type { Context } from 'cordis'
import type { Database } from 'minato'
// DEFAULT_CATEGORIES 收进共享库（export 插件的分类映射也消费）；这里转发导出保兼容
import { DEFAULT_CATEGORIES } from '@thingory/shared'
import type { BlobsMetaRow, CategoryRow } from '@thingory/shared'

export { DEFAULT_CATEGORIES }

/** W1.2 — refresh 轮换黑名单行（token 只存 sha256，不落原始凭据） */
export interface RefreshRevocationRow {
  /** sha256(refreshToken) hex，主键 */
  tokenHash: string
  /** 作废时间（= 该 refresh 被使用/轮换的时刻） */
  revokedAt: Date
}

/**
 * Tables 注册 refresh_revocations（blobs_meta.createdAt 可空口径已并入
 * @thingory/shared 的 BlobsMetaRow——跨包 module augmentation 不可行）。
 */
declare module 'minato' {
  interface Tables {
    refresh_revocations: RefreshRevocationRow
  }
}

export function defineModels(ctx: Context): void {
  const model = ctx.get('model', false) as Database
  model.extend('users', {
    id: { type: 'integer', initial: 1 },
    email: { type: 'string', length: 255 },
    passHash: { type: 'string', length: 128 },
    salt: { type: 'string', length: 32 },
    createdAt: 'timestamp',
  }, { primary: 'id', autoInc: true, unique: ['email'] })

  model.extend('items', {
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

  model.extend('item_events', {
    uuid: { type: 'string', length: 36 },
    itemUuid: { type: 'string', length: 36 },
    userId: { type: 'integer' },
    type: { type: 'string', length: 32 },
    amount: { type: 'integer', initial: 0 },
    occurredAt: 'timestamp',
    note: { type: 'text', nullable: true },
  }, { primary: 'uuid', autoInc: false })

  model.extend('change_log', {
    rev: { type: 'integer', initial: 1 },
    entity: { type: 'string', length: 32 },
    uuid: { type: 'string', length: 36 },
    op: { type: 'string', length: 8 },
    at: 'timestamp',
    userId: { type: 'integer' },
  }, { primary: 'rev', autoInc: true })

  model.extend('blobs_meta', {
    hash: { type: 'string', length: 64 },
    size: { type: 'integer', initial: 0 },
    mime: { type: 'string', length: 100, initial: 'application/octet-stream' },
    // W1.2：blob GC 判龄依据。可空：旧库经 ALTER 补列后旧行为 NULL；
    // 新上传路径（blobs 插件 BlobService.put）已写入该列。
    createdAt: { type: 'timestamp', nullable: true },
  }, { primary: 'hash', autoInc: false })

  // W1.2：refresh 轮换黑名单（见 auth/routes.ts）。清理口径：revokedAt + REFRESH_TTL(30d)
  // 之后该行对应的 refresh 无论如何都已过期（exp 口径），可安全删除。
  model.extend('refresh_revocations', {
    tokenHash: { type: 'string', length: 64 },
    revokedAt: 'timestamp',
  }, { primary: 'tokenHash', autoInc: false })

  model.extend('categories', {
    id: { type: 'integer', initial: 1 },
    name: { type: 'string', length: 100 },
    createdAt: 'timestamp',
  }, { primary: 'id', autoInc: true, unique: ['name'] })
}

/**
 * 启动时若分类表为空则 seed 默认分类（W1-lite）。
 * 取库口径：ctx.get(name, false) 直查服务注册表 —— 插件 ctx 未注入 'database' 时
 * 属性访问会抛错，get 兼容根 Context（单测直传）与插件 ctx 两种形态。
 */
export async function seedCategories(ctx: Context): Promise<void> {
  const db = ctx.get('database', false) as Database
  const existing = await db.get('categories', {}) as CategoryRow[]
  if (existing.length > 0) return
  for (const name of DEFAULT_CATEGORIES) {
    await db.create('categories', { name, createdAt: new Date() })
  }
  ctx.logger('core-database').info('seeded default categories: %s', DEFAULT_CATEGORIES.join('/'))
}

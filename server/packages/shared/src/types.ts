/**
 * Thingory W1 — minato 表模型定义（行类型 + Tables 扩充）
 *
 * 表清单：
 *  users(id 自增 PK, email 唯一, passHash, salt, createdAt)
 *  items(uuid PK, userId, name, categoryId, roomId, tagIds(json), purchasePrice(int 最小货币单位),
 *        currency, purchaseAt(bigint ms|null), channel, coverImageHash, notes,
 *        createdAt, updatedAt, deletedAt|null)
 *  item_events(uuid PK, itemUuid, userId, type, amount, occurredAt, note)
 *  change_log(rev 自增 PK, entity, uuid, op, at, userId)
 *  blobs_meta(hash PK, size, mime)
 *  categories(id 自增 PK, name 唯一, createdAt)
 *
 * 包化迁移注记：原 src/types.ts 冻结口径下，blobs_meta.createdAt 由
 * database/models.ts 以 `declare module '../../types'` 补充；共享库化后
 * augmentation 跨包不再可行，该可选字段直接并入本文件（HTTP 契约不变——
 * createdAt 仅是 GC 判龄的内部列，从不外发）。
 */

export interface UserRow {
  id: number
  email: string
  passHash: string
  salt: string
  createdAt: Date
}

export interface ItemRow {
  uuid: string
  /** 归属用户（租户隔离；token payload 的 sub） */
  userId: number
  name: string
  categoryId: number | null
  roomId: string | null
  tagIds: number[]
  purchasePrice: number | null
  currency: string
  purchaseAt: bigint | number | null
  channel: string | null
  coverImageHash: string | null
  notes: string | null
  createdAt: Date
  updatedAt: Date
  deletedAt: Date | null
}

export interface ItemEventRow {
  uuid: string
  itemUuid: string
  /** 归属用户（与所属 item 的 userId 一致） */
  userId: number
  type: string
  /** 最小货币单位；支出为正，sell 收入也为正，方向由 type 表达 */
  amount: number
  occurredAt: Date
  note: string | null
}

export type ChangeOp = 'upsert' | 'delete'

export interface ChangeLogRow {
  /** 自增主键，minato/driver 保证严格递增（spike 已实测） */
  rev: number
  entity: string
  uuid: string
  op: ChangeOp
  at: Date
  /** 变更归属用户（sync pull 按此过滤，实现租户隔离） */
  userId: number
}

export interface BlobsMetaRow {
  hash: string
  size: number
  mime: string
  /** 上传/导入时刻；旧行与未传值的行均为 null/undefined，GC 回退文件 mtime（W1.2） */
  createdAt?: Date | null
}

/**
 * items 写入输入（items REST body / sync.push data / AI intake 共用的列级载荷）。
 * 原居 items/service.ts：sync（push LWW 合并）按类型复用，收进共享库；
 * items/service.ts 转发导出以保兼容。
 */
export interface ItemInput {
  name?: string
  categoryId?: number | null
  roomId?: string | null
  tagIds?: number[]
  purchasePrice?: number | null
  currency?: string
  purchaseAt?: number | null
  channel?: string | null
  coverImageHash?: string | null
  notes?: string | null
  updatedAt?: number
}

export interface CategoryRow {
  id: number
  name: string
  createdAt: Date
}

declare module 'minato' {
  interface Tables {
    users: UserRow
    items: ItemRow
    item_events: ItemEventRow
    change_log: ChangeLogRow
    blobs_meta: BlobsMetaRow
    categories: CategoryRow
  }
}

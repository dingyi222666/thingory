/**
 * Thingory export 插件 — 导出/导入共用数据形状。
 *
 * SerializedItem 与 src/serialize.ts 的 serializeItem() 输出严格同形
 * （Date→ISO 字符串、purchaseAt bigint→epoch ms number）；插件内部只依赖这个
 * 本地形状，不 import src/types.ts，规避并行团队改表结构时的类型耦合。
 */

/** items 行的「序列化后」形状（= serializeItem 的返回） */
export interface SerializedItem {
  uuid: string
  name: string
  categoryId: number | null
  roomId: string | null
  tagIds: number[]
  purchasePrice: number | null
  currency: string
  purchaseAt: number | null
  channel: string | null
  coverImageHash: string | null
  notes: string | null
  createdAt: string | null
  updatedAt: string | null
  deletedAt: string | null
}

export const EXPORT_APP = 'thingory' as const
export const EXPORT_SCHEMA_VERSION = 1 as const

/** manifest.json 形状；counts.blobs = 实际打进 zip 的图片数（被引用且文件存在） */
export interface ExportManifest {
  app: typeof EXPORT_APP
  schema: typeof EXPORT_SCHEMA_VERSION
  exportedAt: string
  counts: {
    items: number
    events: number
    blobs: number
  }
}

/** POST /api/v1/import 响应 */
export interface ImportResult {
  added: number
  /** 已存在且导入版本不比本地新（LWW stale） */
  skipped: number
  /** 已存在但导入版本更新（LWW 覆盖） */
  updated: number
  imagesImported: number
  /** 租户模式下 uuid 已被其他用户占用（不覆盖、不报错） */
  conflicts: number
}

export function isSerializedItem(value: unknown): value is SerializedItem {
  if (typeof value !== 'object' || value === null) return false
  const v = value as Record<string, unknown>
  return typeof v.uuid === 'string' && typeof v.name === 'string'
}

/** items.csv 表头（与 SerializedItem 字段一一对应） */
export const ITEMS_CSV_COLUMNS = [
  'uuid', 'name', 'categoryId', 'roomId', 'tagIds',
  'purchasePrice', 'currency', 'purchaseAt', 'channel', 'coverImageHash',
  'notes', 'createdAt', 'updatedAt', 'deletedAt',
] as const

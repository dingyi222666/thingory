/**
 * Thingory export/import 插件 — 插件入口 + 出口。
 *
 * 依赖（全部声明为服务注入）：db（database，items/item_events/blobs_meta 直读）、
 * server（web）、auth（auth，uidOf 租户过滤）、blobs（blobs，导出打包/导入落盘
 * 的内容寻址目录与 meta 口径）。
 *
 *  GET  /api/v1/export               → zip 字节（manifest.json + items.json + items.csv + images/{hash}）
 *  POST /api/v1/import               → body = zip 字节 → { added, skipped, updated, imagesImported }
 *  POST /api/v1/import/xiaoxiaojiwu  → body = CSV/JSON 文本 → { mapped, unmappedRows, warnings }
 *
 * config：无。
 */
import type { Context } from 'cordis'
import { registerExportRoutes } from './routes'
import { exportData, importData, ImportError, type ExportOptions } from './service'
import {
  convertXiaoxiaojiwu,
  mapCategory,
  matchColumns,
  normalizeHeader,
  parseMoney,
  parsePurchaseAt,
  type MoneyParse,
  type XxjConvertResult,
  type XxjMappedItem,
  type XxjUnmapped,
} from './xiaoxiaojiwu'
import { buildItemsCsv, csvEscape, parseCsv } from './csv'
import { buildZip, parseImageEntryName, readZipEntries, type ZipEntry } from './zip'
import {
  EXPORT_APP,
  EXPORT_SCHEMA_VERSION,
  ITEMS_CSV_COLUMNS,
  isSerializedItem,
  type ExportManifest,
  type ImportResult,
  type SerializedItem,
} from './model'

export const name = 'export'

export const inject = ['db', 'server', 'auth', 'blobs']

export { exportData, importData, ImportError, registerExportRoutes }
export type { ExportOptions, MoneyParse, XxjConvertResult, XxjMappedItem, XxjUnmapped }
export type { ExportManifest, ImportResult, SerializedItem }
export { convertXiaoxiaojiwu, mapCategory, matchColumns, normalizeHeader, parseMoney, parsePurchaseAt }
export { buildItemsCsv, csvEscape, parseCsv }
export { buildZip, parseImageEntryName, readZipEntries }
export type { ZipEntry }
export { EXPORT_APP, EXPORT_SCHEMA_VERSION, ITEMS_CSV_COLUMNS, isSerializedItem }

export function apply(ctx: Context): void {
  registerExportRoutes(ctx)
  ctx.logger('export').info('export/import routes ready')
}

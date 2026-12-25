/**
 * Thingory export 插件 — CSV 读写（零依赖：自写状态机解析，不引入 csv 库）。
 *
 * 输出面向 Excel：UTF-8 BOM + CRLF 行尾 + 最小转义（含逗号/引号/换行才加引号）。
 */
import type { SerializedItem } from './model'
import { ITEMS_CSV_COLUMNS } from './model'

/**
 * CSV 解析状态机：支持 "引号字段"、"" 转义、逗号、CRLF/LF；
 * 引号仅在字段起始处视为定界符（其余位置按字面量，容错优先）；
 * 空尾行不产出空记录。
 */
export function parseCsv(text: string): string[][] {
  const rows: string[][] = []
  let row: string[] = []
  let field = ''
  let inQuotes = false
  let i = 0
  const pushField = () => { row.push(field); field = '' }
  const pushRow = () => { pushField(); rows.push(row); row = [] }
  while (i < text.length) {
    const ch = text[i]
    if (inQuotes) {
      if (ch === '"') {
        if (text[i + 1] === '"') { field += '"'; i += 2; continue }
        inQuotes = false; i++; continue
      }
      field += ch; i++; continue
    }
    if (ch === '"' && field === '') { inQuotes = true; i++; continue }
    if (ch === ',') { pushField(); i++; continue }
    if (ch === '\r') { if (text[i + 1] === '\n') i++; pushRow(); i++; continue }
    if (ch === '\n') { pushRow(); i++; continue }
    field += ch; i++
  }
  // 文件末尾没有换行时收尾；全空输入不产出空行
  if (field !== '' || row.length > 0) pushRow()
  return rows
}

/** 最小转义：仅当值含逗号/引号/换行时加引号 */
export function csvEscape(value: string): string {
  return /[",\r\n]/.test(value) ? '"' + value.replace(/"/g, '""') + '"' : value
}

/** SerializedItem → items.csv（首列 BOM + 表头 + 数据行，CRLF）；purchaseAt 输出 ISO */
export function buildItemsCsv(items: SerializedItem[]): Buffer {
  const lines: string[] = [ITEMS_CSV_COLUMNS.join(',')]
  for (const it of items) {
    const cells = [
      it.uuid,
      it.name,
      it.categoryId ?? '',
      it.roomId ?? '',
      (it.tagIds ?? []).join(';'),
      it.purchasePrice ?? '',
      it.currency ?? '',
      it.purchaseAt == null ? '' : new Date(it.purchaseAt).toISOString(),
      it.channel ?? '',
      it.coverImageHash ?? '',
      it.notes ?? '',
      it.createdAt ?? '',
      it.updatedAt ?? '',
      it.deletedAt ?? '',
    ]
    lines.push(cells.map((c) => csvEscape(String(c))).join(','))
  }
  // UTF-8 BOM：Excel 直接打开不乱码
  return Buffer.from('\uFEFF' + lines.join('\r\n') + '\r\n', 'utf8')
}

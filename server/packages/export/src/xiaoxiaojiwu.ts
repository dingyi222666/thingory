/**
 * Thingory export 插件 — 「小小记物」容错导入转换器（纯函数，无 DB / HTTP 依赖）。
 *
 * 官方 schema 无公开资料，采用列名模糊映射 + 多口径金额/时间解析。
 * 这是「转换预览」端点：只返回映射结果，不直接写库（客户端确认后再走 items API）。
 */
import { DEFAULT_CATEGORIES } from '@thingory/shared'
import { parseCsv } from './csv'

// ---------------------------------------------------------------- 列名模糊映射

export type XxjField = 'name' | 'price' | 'date' | 'shop' | 'category'

/** 字段别名表（匹配前先 normalizeHeader：小写、去空白/标点）；顺序即精确匹配优先级 */
const COLUMN_ALIASES: Record<XxjField, readonly string[]> = {
  name: ['商品名称', '商品名', '名称', '品名', '物品名称', '物品名', '标题', '商品', 'name', 'itemname', 'productname', 'product', 'item', 'title'],
  price: ['实付价格', '实付金额', '实付', '付款金额', '花费金额', '花费', '金额', '价格', '总价', '小计', 'paidprice', 'paidamount', 'totalprice', 'price', 'paid', 'amount', 'cost'],
  date: ['购买时间', '下单时间', '购买日期', '下单日期', '日期', '时间', 'purchasetime', 'purchasedate', 'buytime', 'ordertime', 'date', 'time'],
  shop: ['店铺', '店铺名', '商家', '商家名', '渠道', '购买渠道', '平台', 'shopname', 'shop', 'store', 'merchant', 'channel', 'platform'],
  category: ['分类', '类别', '类目', '分类名', '类别名', '类型', 'category', 'type'],
}

const FIELD_ORDER: readonly XxjField[] = ['name', 'price', 'date', 'shop', 'category']

/** 表头归一化：小写 + 去空白/常见标点（全半角都处理） */
export function normalizeHeader(header: string): string {
  return header.trim().toLowerCase().replace(/[\s_\-—~()（）[\]【】：:、.·，,？?#*/]/g, '')
}

function matchField(header: string): XxjField | null {
  const n = normalizeHeader(header)
  if (n === '') return null
  for (const field of FIELD_ORDER) {
    if (COLUMN_ALIASES[field].some((a) => a === n)) return field
  }
  for (const field of FIELD_ORDER) {
    if (COLUMN_ALIASES[field].some((a) => a.length >= 2 && n.includes(a))) return field
  }
  return null
}

export type ColumnMap = Partial<Record<XxjField, number>>

/** CSV 表头 → 字段 → 列下标（同字段取首个命中列） */
export function matchColumns(header: readonly string[]): ColumnMap {
  const cols: ColumnMap = {}
  header.forEach((cell, idx) => {
    const field = matchField(cell)
    if (field && cols[field] === undefined) cols[field] = idx
  })
  return cols
}

// ---------------------------------------------------------------- 金额解析（三种口径）

export interface MoneyParse {
  /** 最小货币单位（分/cent）；无法解析为 null */
  amount: number | null
  currency: string
  warning: string | null
}

/**
 * 「¥1,899.00」→ 189900/CNY（带小数点按元×100）；「1899」→ 189900/CNY（纯整数 <10000 按元）；
 * 「189900」→ 189900/CNY + warning（纯整数 ≥10000 视为已是分）；「$129.99」→ 12999/USD。
 */
export function parseMoney(raw: unknown): MoneyParse {
  const s = raw == null ? '' : String(raw).trim()
  if (s === '') return { amount: null, currency: 'CNY', warning: null }
  let currency = 'CNY'
  if (/\$|usd/i.test(s)) currency = 'USD'
  else if (/¥|￥|rmb|cny/i.test(s) || s.endsWith('元')) currency = 'CNY'
  const cleaned = s.replace(/[¥￥$，,\s元]/g, '')
  if (!/^\d+(\.\d+)?$/.test(cleaned)) {
    return { amount: null, currency, warning: `无法解析金额「${s}」` }
  }
  if (cleaned.includes('.')) {
    return { amount: Math.round(Number.parseFloat(cleaned) * 100), currency, warning: null }
  }
  const n = Number.parseInt(cleaned, 10)
  if (n >= 10000) {
    return { amount: n, currency, warning: `金额「${s}」≥10000，按最小货币单位（分）处理` }
  }
  return { amount: n * 100, currency, warning: null }
}

// ---------------------------------------------------------------- 时间解析（多格式）

/**
 * 支持：epoch ms(13位)/s(10位)、ISO 8601、YYYY-M-D、YYYY/M/D、YYYY年M月D日，
 * 可带「 HH:mm(:ss)」。不带时区一律按 UTC 组装（跨机器确定性，取舍见 README）。
 */
export function parsePurchaseAt(raw: unknown): number | null {
  if (raw == null) return null
  if (raw instanceof Date) {
    const t = raw.getTime()
    return Number.isFinite(t) ? t : null
  }
  const s = String(raw).trim()
  if (s === '') return null
  if (/^\d{13}$/.test(s)) return Number(s)
  if (/^\d{10}$/.test(s)) return Number(s) * 1000
  const m = /^(\d{4})[年\-/.](\d{1,2})[月\-/.](\d{1,2})日?(?:[T\s](\d{1,2}):(\d{1,2})(?::(\d{1,2}))?)?$/.exec(s)
  if (m && !/[zZ]$|[+-]\d{2}:?\d{2}$/.test(s)) {
    const [, y, mo, d, h, mi, se] = m
    return Date.UTC(Number(y), Number(mo) - 1, Number(d), Number(h ?? 0), Number(mi ?? 0), Number(se ?? 0))
  }
  const t = Date.parse(s) // 带时区/其他 ISO 变体交给引擎
  return Number.isNaN(t) ? null : t
}

// ---------------------------------------------------------------- 分类尽力映射

/** 分类关键词（包含即命中；按 DEFAULT_CATEGORIES 顺序先到先得） */
const CATEGORY_KEYWORDS: Record<string, readonly string[]> = {
  数码: ['数码', '电子', '手机', '电脑', '笔记本', '平板', '相机', '耳机', '音箱', '键盘', '鼠标', '屏幕', '显示器', '硬盘', '充电', '智能', '3c'],
  服饰: ['服饰', '服装', '衣', '裤', '鞋', '帽', '袜', '恤', '衫', '裙', '围巾', '手套', '配饰', '首饰'],
  家居: ['家居', '家具', '厨', '寝', '床', '沙发', '桌', '椅', '灯', '收纳', '清洁', '家纺', '杯', '锅', '毛巾'],
  户外: ['户外', '露营', '登山', '徒步', '骑行', '运动', '健身', '野营', '帐篷', '球'],
  其他: ['其他', '其它', '杂项', 'other', 'misc'],
}

/** 映射到 DEFAULT_CATEGORIES 之一；映射不上返回 null（不硬塞「其他」） */
export function mapCategory(text: string): string | null {
  const n = text.trim().toLowerCase()
  if (n === '') return null
  for (const cat of DEFAULT_CATEGORIES) {
    const keywords = CATEGORY_KEYWORDS[cat] ?? [cat.toLowerCase()]
    if (keywords.some((k) => n.includes(k))) return cat
  }
  return null
}

// ---------------------------------------------------------------- 转换主流程

export interface XxjMappedItem {
  name: string
  /** 最小货币单位（分/cent） */
  purchasePrice: number | null
  currency: string
  /** epoch ms；无法解析为 null */
  purchaseAt: number | null
  channel: string | null
  /** DEFAULT_CATEGORIES 命中名；未命中 null（categoryId 由客户端按分类表解析） */
  category: string | null
}

export interface XxjUnmapped {
  /** 输入中的 1-based 行号：CSV 含表头（表头=1）；JSON 数组为 index+1 */
  row: number
  reason: string
}

export interface XxjConvertResult {
  mapped: XxjMappedItem[]
  /** 前 20 条 */
  unmappedRows: XxjUnmapped[]
  warnings: string[]
}

const MAX_UNMAPPED = 20
const RECORD_LIST_KEYS = ['items', 'data', 'list', 'records', 'rows', 'orders'] as const

function isRecord(v: unknown): v is Record<string, unknown> {
  return typeof v === 'object' && v !== null && !Array.isArray(v)
}

/** JSON 输入 → 记录数组（支持单对象 / {items:[…]} 等常见包装） */
function toRecordList(parsed: unknown): Array<Record<string, unknown>> {
  if (Array.isArray(parsed)) return parsed.filter(isRecord)
  if (isRecord(parsed)) {
    for (const key of RECORD_LIST_KEYS) {
      const v = parsed[key]
      if (Array.isArray(v)) return v.filter(isRecord)
    }
    return [parsed]
  }
  return []
}

/** JSON 单条记录按字段取值（值为 null/空串视为缺失） */
function pickField(record: Record<string, unknown>, field: XxjField): unknown {
  const keys = Object.keys(record)
  const find = (pred: (normalized: string, alias: string) => boolean): unknown => {
    for (const alias of COLUMN_ALIASES[field]) {
      const hit = keys.find((k) => pred(normalizeHeader(k), alias))
      if (hit !== undefined) {
        const v = record[hit]
        if (v != null && String(v).trim() !== '') return v
      }
    }
    return undefined
  }
  return find((n, a) => n === a) ?? find((n, a) => a.length >= 2 && n.includes(a))
}

interface Sink {
  mapped: XxjMappedItem[]
  unmappedRows: XxjUnmapped[]
  warnings: string[]
}

/** 共享的单条转换：name 缺失 → unmapped；金额/时间解析失败 → warning 但不丢行 */
function convertOne(
  sink: Sink,
  row: number,
  name: string,
  priceRaw: string,
  dateRaw: string,
  shopRaw: string,
  categoryRaw: string,
): void {
  if (name === '') {
    sink.unmappedRows.push({ row, reason: 'missing_name' })
    return
  }
  let amount: number | null = null
  let currency = 'CNY'
  if (priceRaw !== '') {
    const money = parseMoney(priceRaw)
    currency = money.currency
    if (money.amount == null) sink.warnings.push(`row ${row}: ${money.warning}`)
    else {
      amount = money.amount
      if (money.warning) sink.warnings.push(`row ${row}: ${money.warning}`)
    }
  }
  let purchaseAt: number | null = null
  if (dateRaw !== '') {
    purchaseAt = parsePurchaseAt(dateRaw)
    if (purchaseAt == null) sink.warnings.push(`row ${row}: 无法解析时间「${dateRaw}」`)
  }
  sink.mapped.push({
    name,
    purchasePrice: amount,
    currency,
    purchaseAt,
    channel: shopRaw || null,
    category: mapCategory(categoryRaw),
  })
}

/**
 * 「小小记物」CSV / JSON 文本 → 映射结果。
 * JSON 识别：去 BOM 后以 { 或 [ 开头；解析失败回退 CSV（容错优先）。
 */
export function convertXiaoxiaojiwu(text: string): XxjConvertResult {
  const sink: Sink = { mapped: [], unmappedRows: [], warnings: [] }
  const bare = text.replace(/^\uFEFF/, '')
  const trimmed = bare.trim()
  if (trimmed === '') {
    sink.warnings.push('输入为空')
    return { mapped: [], unmappedRows: [], warnings: sink.warnings }
  }

  let records: Array<Record<string, unknown>> | null = null
  if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
    try {
      records = toRecordList(JSON.parse(trimmed))
    } catch {
      sink.warnings.push('输入疑似 JSON 但解析失败，已回退按 CSV 解析')
    }
  }

  if (records) {
    records.forEach((record, idx) => {
      const str = (field: XxjField): string => {
        const v = pickField(record, field)
        return v == null ? '' : String(v).trim()
      }
      convertOne(sink, idx + 1, str('name'), str('price'), str('date'), str('shop'), str('category'))
    })
    return { mapped: sink.mapped, unmappedRows: sink.unmappedRows.slice(0, MAX_UNMAPPED), warnings: sink.warnings }
  }

  const rows = parseCsv(bare)
  if (rows.length < 2) {
    sink.warnings.push('CSV 只有表头（或为空），没有数据行')
    return { mapped: [], unmappedRows: [], warnings: sink.warnings }
  }
  const cols = matchColumns(rows[0])
  if (cols.name === undefined) sink.warnings.push('未识别到名称列（可用列名见映射表）')
  const cell = (cells: string[], field: XxjField): string => {
    const idx = cols[field]
    return idx === undefined ? '' : (cells[idx] ?? '').trim()
  }
  for (let i = 1; i < rows.length; i++) {
    const cells = rows[i]
    if (cells.every((c) => c.trim() === '')) continue // 空行容错跳过
    convertOne(
      sink,
      i + 1,
      cell(cells, 'name'),
      cell(cells, 'price'),
      cell(cells, 'date'),
      cell(cells, 'shop'),
      cell(cells, 'category'),
    )
  }
  return { mapped: sink.mapped, unmappedRows: sink.unmappedRows.slice(0, MAX_UNMAPPED), warnings: sink.warnings }
}

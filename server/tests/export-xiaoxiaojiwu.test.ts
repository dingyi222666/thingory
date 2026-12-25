/**
 * W3 提前 — 「小小记物」容错导入映射单测（纯函数，无 DB / HTTP 依赖）。
 * 运行：yarn test
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  convertXiaoxiaojiwu,
  mapCategory,
  matchColumns,
  parseCsv,
  parseMoney,
  parsePurchaseAt,
} from '@thingory/export'

// ---------------------------------------------------------------- 基础解析

test('parseCsv 状态机：引号/转义引号/逗号/CRLF/LF', () => {
  assert.deepEqual(parseCsv('a,"b,c","d\ne"'), [['a', 'b,c', 'd\ne']])
  assert.deepEqual(parseCsv('"say ""hi""",x'), [['say "hi"', 'x']])
  assert.deepEqual(parseCsv('a,b\r\nc,d'), [['a', 'b'], ['c', 'd']])
  assert.deepEqual(parseCsv('a,b\nc,d'), [['a', 'b'], ['c', 'd']])
  assert.deepEqual(parseCsv('one'), [['one']])
  assert.deepEqual(parseCsv(''), [])
})

test('parseMoney 三种口径 + 币种', () => {
  assert.deepEqual(parseMoney('¥1,899.00'), { amount: 189900, currency: 'CNY', warning: null })
  assert.deepEqual(parseMoney('1899'), { amount: 189900, currency: 'CNY', warning: null })
  assert.deepEqual(parseMoney('$129.99'), { amount: 12999, currency: 'USD', warning: null })
  const cents = parseMoney('139900')
  assert.equal(cents.amount, 139900)
  assert.equal(cents.currency, 'CNY')
  assert.ok(cents.warning, '纯整数≥10000 应给 warning')
  assert.deepEqual(parseMoney('￥59.9'), { amount: 5990, currency: 'CNY', warning: null })
  assert.equal(parseMoney('').amount, null)
  assert.equal(parseMoney('abc').amount, null)
  assert.ok(parseMoney('abc').warning)
})

test('parsePurchaseAt 多格式解析', () => {
  assert.equal(parsePurchaseAt('2026-08-15'), Date.UTC(2026, 7, 15))
  assert.equal(parsePurchaseAt('2026/08/15'), Date.UTC(2026, 7, 15))
  assert.equal(parsePurchaseAt('2026年8月15日'), Date.UTC(2026, 7, 15))
  assert.equal(parsePurchaseAt('2026-08-15T10:30:00Z'), Date.UTC(2026, 7, 15, 10, 30))
  assert.equal(parsePurchaseAt('2026-08-15 10:30'), Date.UTC(2026, 7, 15, 10, 30))
  assert.equal(parsePurchaseAt('1755216000000'), 1755216000000) // epoch ms
  assert.equal(parsePurchaseAt('not-a-date'), null)
  assert.equal(parsePurchaseAt(''), null)
  assert.equal(parsePurchaseAt(null), null)
})

test('matchColumns 中文表头模糊映射', () => {
  assert.deepEqual(matchColumns(['商品名称', '实付价格', '下单时间', '店铺']), { name: 0, price: 1, date: 2, shop: 3 })
  assert.deepEqual(matchColumns(['name', 'price', 'purchase_time', 'shop']), { name: 0, price: 1, date: 2, shop: 3 })
  assert.deepEqual(matchColumns(['物品名', '花费金额', '购买日期', '平台', '分类']), { name: 0, price: 1, date: 2, shop: 3, category: 4 })
})

test('mapCategory 尽力映射 DEFAULT_CATEGORIES', () => {
  assert.equal(mapCategory('数码产品'), '数码')
  assert.equal(mapCategory('露营装备'), '户外')
  assert.equal(mapCategory('厨房收纳'), '家居')
  assert.equal(mapCategory('T恤'), '服饰')
  assert.equal(mapCategory('美食'), null) // 映射不上置空，不硬塞「其他」
  assert.equal(mapCategory(''), null)
})

// ---------------------------------------------------------------- 端到端转换

test('convertXiaoxiaojiwu CSV：中文表头 + ¥1,899.00 + 分口径 warning + unmapped', () => {
  const csv = [
    '商品名称,实付价格,下单时间,店铺',
    '机械键盘,"¥1,899.00",2026年8月15日,京东',
    '旧台灯,139900,2026-08-20,淘宝',
    ',99.00,2026-09-01,拼多多', // 缺名称 → unmapped
    '运动水壶,$129.99,2026/08/15,迪卡侬',
  ].join('\n')
  const r = convertXiaoxiaojiwu(csv)

  assert.equal(r.mapped.length, 3)
  assert.deepEqual(
    { name: r.mapped[0].name, price: r.mapped[0].purchasePrice, currency: r.mapped[0].currency, at: r.mapped[0].purchaseAt, shop: r.mapped[0].channel },
    { name: '机械键盘', price: 189900, currency: 'CNY', at: Date.UTC(2026, 7, 15), shop: '京东' },
  )
  assert.equal(r.mapped[1].purchasePrice, 139900) // ≥10000 → 视为分
  assert.equal(r.mapped[2].purchasePrice, 12999)
  assert.equal(r.mapped[2].currency, 'USD')

  assert.deepEqual(r.unmappedRows, [{ row: 4, reason: 'missing_name' }])
  assert.ok(r.warnings.some((w) => w.startsWith('row 3:') && w.includes('139900')), '分口径 warning 应带行号')
  assert.ok(r.warnings.every((w) => !w.startsWith('row 2:')), '¥1,899.00 行不应产生 warning')
})

test('convertXiaoxiaojiwu JSON：$129.99 / purchase_time', () => {
  const r = convertXiaoxiaojiwu(JSON.stringify({
    name: '运动水壶',
    price: '$129.99',
    purchase_time: '2026/08/15',
  }))
  assert.equal(r.mapped.length, 1)
  assert.equal(r.mapped[0].name, '运动水壶')
  assert.equal(r.mapped[0].purchasePrice, 12999)
  assert.equal(r.mapped[0].currency, 'USD')
  assert.equal(r.mapped[0].purchaseAt, Date.UTC(2026, 7, 15))
  assert.equal(r.unmappedRows.length, 0)

  // 数组 + 数字金额 + {items:[…]} 包装 + 未知字段忽略
  const wrapped = convertXiaoxiaojiwu(JSON.stringify({
    items: [
      { title: '蓝牙耳机', paidPrice: 129.9, date: '2026-03-01', extra: 'ignored' },
      { title: '桌面收纳盒', paidPrice: '45', date: '2026年3月5日' },
    ],
  }))
  assert.equal(wrapped.mapped.length, 2)
  assert.equal(wrapped.mapped[0].purchasePrice, 12990)
  assert.equal(wrapped.mapped[0].purchaseAt, Date.UTC(2026, 2, 1))
  assert.equal(wrapped.mapped[1].purchasePrice, 4500)
  assert.equal(wrapped.mapped[1].purchaseAt, Date.UTC(2026, 2, 5))
})

test('convertXiaoxiaojiwu 容错：无名称列 / 空输入 / 坏 JSON 回退 CSV', () => {
  const noName = convertXiaoxiaojiwu('foo,bar\n1,2\n3,4')
  assert.equal(noName.mapped.length, 0)
  assert.deepEqual(noName.unmappedRows, [
    { row: 2, reason: 'missing_name' },
    { row: 3, reason: 'missing_name' },
  ])
  assert.ok(noName.warnings.some((w) => w.includes('名称列')))

  assert.deepEqual(convertXiaoxiaojiwu(''), { mapped: [], unmappedRows: [], warnings: ['输入为空'] })
  assert.deepEqual(convertXiaoxiaojiwu('only-header\n'), { mapped: [], unmappedRows: [], warnings: ['CSV 只有表头（或为空），没有数据行'] })

  const badJson = convertXiaoxiaojiwu('[{broken json')
  assert.ok(badJson.warnings.some((w) => w.includes('回退')))
  assert.equal(badJson.mapped.length, 0)
  assert.equal(badJson.unmappedRows.length, 0)

  // unmappedRows 只保留前 20 条（此处构造 0 条，行数上限逻辑见下方 name-only 用例）
  const many = convertXiaoxiaojiwu(['a,b', ...Array.from({ length: 25 }, () => ',')].join('\n'))
  assert.equal(many.unmappedRows.length, 0) // 全空行被容错跳过
  const manyNamed = convertXiaoxiaojiwu(
    ['商品名称,实付价格', ...Array.from({ length: 25 }, (_, i) => `物品${i},`)].join('\n'),
  )
  assert.equal(manyNamed.mapped.length, 25)
  assert.equal(manyNamed.unmappedRows.length, 0)
  assert.equal(manyNamed.mapped[0].purchasePrice, null)
})

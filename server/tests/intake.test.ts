/**
 * AI intake 单元测试 — 只测纯函数（segment 策略解析、金额/日期/渠道口径、抠图目标挑选、
 * blob 路径规则、ItemRow 组装、photo 商品主体画像/分类映射/字段消毒），不耗 API。
 * 运行：yarn test（node --test）
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import sharp from 'sharp'
import {
  SEGMENT_ALL_CAP,
  buildIntakeItemRow,
  buildPhotoNotes,
  channelOf,
  createAiProvider,
  currencyOf,
  errReason,
  extractJsonPayload,
  getAiStatus,
  isRetryableError,
  isValidBox2d,
  majorAmountToMinor,
  matchCategoryId,
  normalizeName,
  normalizePrice,
  normalizeRawParseResult,
  padBox2d,
  parseCutoutStrategy,
  parseSegmentMode,
  pickSegmentObject,
  planSegmentIndexes,
  prepareImageForAi,
  purchasedAtToMs,
  resolveProviderKind,
  runCutoutPipeline,
  sanitizeParsed,
} from '@thingory/ai'
import type { AiProvider, ReceiptItem, ReceiptParseResult, SegmentObject } from '@thingory/ai'

function receiptItem(over: Partial<ReceiptItem> = {}): ReceiptItem {
  return {
    name: 'Sony WH-1000XM5 头戴式无线降噪耳机',
    paidPrice: 189900,
    quantity: 1,
    shop: '索尼官方旗舰店',
    purchasedAt: '2026-08-15',
    confidence: 0.99,
    brand: null,
    model: null,
    category: null,
    color: null,
    description: null,
    estimatedPrice: null,
    estimateNote: null,
    ...over,
  }
}

function parsed(over: Partial<ReceiptParseResult> = {}): ReceiptParseResult {
  return {
    mode: 'order',
    channel: '淘宝',
    orderTime: '2026-08-15',
    currency: 'CNY',
    orderPaid: 189900,
    items: [receiptItem()],
    ...over,
  }
}

// —— segment 策略解析 ——

test('parseSegmentMode: 缺省/空/非法值一律 first', () => {
  assert.equal(parseSegmentMode(undefined), 'first')
  assert.equal(parseSegmentMode(null), 'first')
  assert.equal(parseSegmentMode(''), 'first')
  assert.equal(parseSegmentMode('sometimes'), 'first')
})

test('parseSegmentMode: first|all|none 大小写与空白宽容', () => {
  assert.equal(parseSegmentMode('first'), 'first')
  assert.equal(parseSegmentMode(' ALL '), 'all')
  assert.equal(parseSegmentMode('None'), 'none')
})

// —— 抠图计划 ——

test('planSegmentIndexes: first 只抠第 0 个（即使解析出多个商品）', () => {
  assert.deepEqual(planSegmentIndexes('first', 3), [0])
  assert.deepEqual(planSegmentIndexes('first', 1), [0])
})

test('planSegmentIndexes: all 抠 min(count,5) 个；none 为空；空列表为空', () => {
  assert.deepEqual(planSegmentIndexes('all', 2), [0, 1])
  assert.equal(planSegmentIndexes('all', 8).length, SEGMENT_ALL_CAP)
  assert.deepEqual(planSegmentIndexes('all', 8), [0, 1, 2, 3, 4])
  assert.deepEqual(planSegmentIndexes('none', 5), [])
  assert.deepEqual(planSegmentIndexes('first', 0), [])
  assert.deepEqual(planSegmentIndexes('all', 0), [])
})

// —— 金额口径 ——

test('normalizePrice: 最小货币单位整数直通；小数收敛；负数/非有限/null → null', () => {
  assert.equal(normalizePrice(189900), 189900)
  assert.equal(normalizePrice(1899.4), 1899)
  assert.equal(normalizePrice(1899.5), 1900)
  assert.equal(normalizePrice(0), 0)
  assert.equal(normalizePrice(-1), null)
  assert.equal(normalizePrice(Number.NaN), null)
  assert.equal(normalizePrice(Number.POSITIVE_INFINITY), null)
  assert.equal(normalizePrice(null), null)
})

// —— 日期口径 ——

test('purchasedAtToMs: YYYY-MM-DD → UTC 零点 ms；带时间后缀取日期；非法/空 → null', () => {
  assert.equal(purchasedAtToMs('2026-08-15'), Date.UTC(2026, 7, 15))
  assert.equal(purchasedAtToMs('2026-08-15 12:30'), Date.UTC(2026, 7, 15))
  assert.equal(purchasedAtToMs('2026-02-30'), null) // 不存在的日期不编造
  assert.equal(purchasedAtToMs('08/15/2026'), null)
  assert.equal(purchasedAtToMs(''), null)
  assert.equal(purchasedAtToMs(null), null)
})

// —— 名称/渠道/币种口径 ——

test('normalizeName: 压缩空白、截断 200、空名兜底', () => {
  assert.equal(normalizeName('  Sony   XM5 \n'), 'Sony XM5')
  assert.equal(normalizeName('a'.repeat(300)), 'a'.repeat(200))
  assert.equal(normalizeName('   '), '未命名商品')
})

test('channelOf: 商品级 shop 优先、回退订单级 channel、空为 null、截断 100', () => {
  assert.equal(channelOf('索尼官方旗舰店', '淘宝'), '索尼官方旗舰店')
  assert.equal(channelOf(null, '淘宝'), '淘宝')
  assert.equal(channelOf(null, null), null)
  assert.equal(channelOf('  ', '  '), null)
  assert.equal(channelOf('x'.repeat(120), null), 'x'.repeat(100))
})

test('currencyOf: null 落 CNY，枚举直通', () => {
  assert.equal(currencyOf(null), 'CNY')
  assert.equal(currencyOf('USD'), 'USD')
  assert.equal(currencyOf('CNY'), 'CNY')
})

// —— 抠图目标挑选（与 parse-receipt 路由同口径） ——

test('pickSegmentObject: 优先带 mask 的对象，否则第一个，空数组 null', () => {
  const boxOnly: SegmentObject = { label: 'a', box_2d: [0, 0, 100, 100], mask: null }
  const withMask: SegmentObject = { label: 'b', box_2d: [1, 1, 200, 200], mask: 'data:image/png;base64,xxx' }
  assert.equal(pickSegmentObject([boxOnly, withMask]), withMask)
  assert.equal(pickSegmentObject([boxOnly]), boxOnly)
  assert.equal(pickSegmentObject([]), null)
})

// —— ItemRow 组装 ——

test('buildIntakeItemRow: 口径收敛 + userId/coverImageHash 正确落位', () => {
  const now = 1_757_000_000_000
  const row = buildIntakeItemRow({
    uid: 7,
    item: receiptItem(),
    parsed: parsed(),
    coverImageHash: 'ab'.repeat(32),
    now,
  })
  assert.equal(row.userId, 7)
  assert.equal(row.name, 'Sony WH-1000XM5 头戴式无线降噪耳机')
  assert.equal(row.purchasePrice, 189900)
  assert.equal(row.currency, 'CNY')
  assert.equal(row.purchaseAt, Date.UTC(2026, 7, 15))
  assert.equal(row.channel, '索尼官方旗舰店')
  assert.equal(row.coverImageHash, 'ab'.repeat(32))
  assert.equal(row.deletedAt, null)
  assert.deepEqual(row.tagIds, [])
  assert.equal(row.createdAt.getTime(), now)
  assert.equal(row.updatedAt.getTime(), now)
})

test('buildIntakeItemRow: 商品级字段缺失时回退订单级（日期/渠道），价格缺失为 null', () => {
  const row = buildIntakeItemRow({
    uid: 1,
    item: receiptItem({ purchasedAt: null, shop: null, paidPrice: null, name: '' }),
    parsed: parsed({ channel: '京东', orderTime: '2026-01-02', currency: null }),
    coverImageHash: null,
  })
  assert.equal(row.purchaseAt, Date.UTC(2026, 0, 2))
  assert.equal(row.channel, '京东')
  assert.equal(row.currency, 'CNY')
  assert.equal(row.purchasePrice, null)
  assert.equal(row.coverImageHash, null)
  assert.equal(row.name, '未命名商品')
})

test('buildIntakeItemRow: USD 订单原样落 currency', () => {
  const row = buildIntakeItemRow({
    uid: 1,
    item: receiptItem({ paidPrice: 129900 }),
    parsed: parsed({ currency: 'USD' }),
    coverImageHash: null,
  })
  assert.equal(row.currency, 'USD')
  assert.equal(row.purchasePrice, 129900)
})

// —— photo 模式：商品主体画像 ——

test('buildIntakeItemRow: photo 模式落 categoryId + notes 画像，估价回退 purchasePrice 且 notes 标注', () => {
  const row = buildIntakeItemRow({
    uid: 3,
    item: receiptItem({
      name: 'Sony WH-1000XM5 头戴式耳机',
      paidPrice: null,
      shop: null,
      purchasedAt: null,
      brand: 'Sony',
      model: 'WH-1000XM5',
      category: '数码',
      color: '银白色',
      quantity: 2,
      description: '银白色头戴式无线降噪耳机',
      estimatedPrice: 189900,
      estimateNote: '同型号官方定价参考',
      confidence: 0.92,
    }),
    parsed: parsed({ mode: 'photo', channel: null, orderTime: null, orderPaid: null }),
    coverImageHash: 'cd'.repeat(32),
    categoryId: 1,
  })
  assert.equal(row.categoryId, 1)
  assert.equal(row.purchasePrice, 189900)
  assert.equal(row.channel, null)
  assert.equal(row.purchaseAt, null)
  assert.ok(row.notes!.startsWith('AI 拍照识别 · '))
  assert.ok(row.notes!.includes('品牌：Sony'))
  assert.ok(row.notes!.includes('型号：WH-1000XM5'))
  assert.ok(row.notes!.includes('数量：2'))
  assert.ok(row.notes!.includes('AI 参考估价 ¥1899.00'))
  assert.ok(row.notes!.includes('同型号官方定价参考'))
})

test('buildIntakeItemRow: order 模式不落 notes/categoryId，估价不参与价格', () => {
  const row = buildIntakeItemRow({
    uid: 1,
    item: receiptItem({ paidPrice: null, estimatedPrice: 189900 }),
    parsed: parsed(),
    coverImageHash: null,
    categoryId: 1,
  })
  assert.equal(row.notes, null)
  assert.equal(row.purchasePrice, null)
  assert.equal(row.categoryId, null)
})

test('buildPhotoNotes: 空画像也有置信度；单数量不写；USD 符号', () => {
  const minimal = buildPhotoNotes(
    { brand: null, model: null, color: null, quantity: 1, description: null, estimatedPrice: null, estimateNote: null, confidence: 0.4 },
    'CNY',
  )
  assert.equal(minimal, 'AI 拍照识别 · 置信度 40%')
  const usd = buildPhotoNotes(
    { brand: null, model: null, color: null, quantity: 1, description: null, estimatedPrice: 129900, estimateNote: null, confidence: 0.9 },
    'USD',
  )
  assert.ok(usd!.includes('AI 参考估价 $1299.00'))
})

// —— photo 品类 → seed 分类映射 ——

test('matchCategoryId: 精确 → 包含 → null；空标签 null', () => {
  const cats = [
    { id: 1, name: '数码' },
    { id: 2, name: '服饰' },
    { id: 5, name: '其他' },
  ]
  assert.equal(matchCategoryId(cats, '数码'), 1)
  assert.equal(matchCategoryId(cats, ' 数码产品 '), 1)
  assert.equal(matchCategoryId(cats, '家具用品'), null)
  assert.equal(matchCategoryId(cats, ''), null)
  assert.equal(matchCategoryId(cats, null), null)
})

// —— sanitizeParsed：日期/价格字段消毒 + photo 模式订单字段清空 ——

test('sanitizeParsed: 思考泄漏的日期文本拦回 null，字符串 "null" 拦回 null，photo 模式清订单字段', () => {
  const dirty = parsed({
    mode: 'photo',
    channel: 'photo',
    orderTime: 'currency\n null string check...',
    orderPaid: 0,
    items: [
      receiptItem({
        paidPrice: 0, // 实测：photo 分支模型仍会塞 paidPrice 0 → 必须清空
        shop: 'null',
        estimatedPrice: Number.NaN,
        purchasedAt: '明天',
        brand: 'Sony',
        model: 'null',
        color: '无',
      }),
    ],
  })
  const clean = sanitizeParsed(dirty)
  assert.equal(clean.mode, 'photo')
  assert.equal(clean.channel, null)
  assert.equal(clean.orderTime, null)
  assert.equal(clean.orderPaid, null)
  assert.equal(clean.items[0]!.purchasedAt, null)
  assert.equal(clean.items[0]!.paidPrice, null)
  assert.equal(clean.items[0]!.shop, null)
  assert.equal(clean.items[0]!.estimatedPrice, null)
  assert.equal(clean.items[0]!.model, null)
  assert.equal(clean.items[0]!.color, null)
  // 画像字段不受消毒误伤
  assert.equal(clean.items[0]!.brand, 'Sony')
  assert.equal(clean.items[0]!.name, 'Sony WH-1000XM5 头戴式无线降噪耳机')
})

test('sanitizeParsed: order 模式合法值直通，坏日期拦 null，负 orderPaid 拦 null', () => {
  const clean = sanitizeParsed(
    parsed({ orderTime: '2026-08-15', orderPaid: 189900, items: [receiptItem({ purchasedAt: '2026-08-15 12:30', paidPrice: 189900 })] }),
  )
  assert.equal(clean.orderTime, '2026-08-15')
  assert.equal(clean.orderPaid, 189900)
  assert.equal(clean.items[0]!.purchasedAt, '2026-08-15 12:30')
  const bad = sanitizeParsed(parsed({ orderTime: '8月15日', orderPaid: -1 }))
  assert.equal(bad.orderTime, null)
  assert.equal(bad.orderPaid, null)
})

// —— 金额元转分 / box_2d / JSON 提取 / normalizeRawParseResult ——

test('majorAmountToMinor: 小数元精准转整数分，负数/非有限返回 null', () => {
  assert.equal(majorAmountToMinor(19.9), 1990)
  assert.equal(majorAmountToMinor(1899), 189900)
  assert.equal(majorAmountToMinor(0.01), 1)
  assert.equal(majorAmountToMinor(-5), null)
  assert.equal(majorAmountToMinor(null), null)
})

test('isValidBox2d + padBox2d: 校验区间且外扩不越界', () => {
  assert.equal(isValidBox2d([100, 200, 800, 900]), true)
  assert.equal(isValidBox2d([500, 200, 500, 900]), false)
  assert.equal(isValidBox2d([-1, 0, 100, 100]), false)
  assert.deepEqual(padBox2d([10, 10, 990, 990], 0.05), [0, 0, 1000, 1000])
})

test('extractJsonPayload: 支持纯 JSON 与 Markdown fence / 前后干扰文本', () => {
  assert.deepEqual(extractJsonPayload('{"a":1}'), { a: 1 })
  assert.deepEqual(extractJsonPayload('好的，结果如下：\n```json\n{"mode":"photo","items":[]}\n```'), {
    mode: 'photo',
    items: [],
  })
})

test('normalizeRawParseResult: 元金额字段自动换算为分，保留合法 box_2d', () => {
  const res = normalizeRawParseResult({
    mode: 'order',
    channel: '淘宝',
    orderTime: '2026-08-15',
    currency: 'CNY',
    orderPaidAmount: 199.9,
    items: [
      {
        name: '机械键盘',
        paidAmount: 199.9,
        confidence: 0.95,
        box_2d: [120, 80, 620, 580],
      },
    ],
  })
  assert.equal(res.orderPaid, 19990)
  assert.equal(res.items[0]!.paidPrice, 19990)
  assert.deepEqual(res.items[0]!.box_2d, [120, 80, 620, 580])
})

// —— Provider 工厂与策略 ——

test('resolveProviderKind & parseCutoutStrategy & getAiStatus', () => {
  assert.equal(resolveProviderKind({}, {}), 'gemini')
  assert.equal(resolveProviderKind({}, { DASHSCOPE_API_KEY: 'sk-test' }), 'qwen-vl')
  assert.equal(resolveProviderKind({ provider: 'openai' }, {}), 'openai')
  assert.equal(parseCutoutStrategy('REMBG'), 'rembg')
  assert.equal(parseCutoutStrategy('bbox'), 'crop')
  assert.equal(parseCutoutStrategy('unknown'), 'auto')

  const st = getAiStatus({
    AI_PROVIDER: 'qwen-vl',
    DASHSCOPE_API_KEY: 'sk-test',
    REMBG_URL: 'http://127.0.0.1:7000/api/remove',
  })
  assert.equal(st.provider, 'qwen-vl')
  assert.equal(st.configured, true)
  assert.equal(st.supportsMask, false)
  assert.equal(st.rembgConfigured, true)

  const p = createAiProvider({ provider: 'openai', apiKey: 'sk-abc', model: 'gpt-4o-mini' }, {})
  assert.equal(p.kind, 'openai')
  assert.equal(p.supportsMask, false)
})

// —— 图像预处理 + 1+2 抠图管线 ——

test('prepareImageForAi: 缩放超大图片为 <=1536 WebP 并保留原分辨率用于抠图', async () => {
  const big = await sharp({
    create: { width: 2000, height: 1000, channels: 3, background: { r: 200, g: 120, b: 80 } },
  })
    .png()
    .toBuffer()
  const prepared = await prepareImageForAi(big, { maxEdge: 1536 })
  assert.equal(prepared.width, 2000)
  assert.equal(prepared.height, 1000)
  assert.equal(prepared.inferenceMime, 'image/webp')
  const infMeta = await sharp(prepared.inferenceBuffer).metadata()
  assert.equal(infMeta.width, 1536)
  assert.equal(infMeta.height, 768)
})

test('runCutoutPipeline: auto 在非 mask provider 下直接用 hintBox 零额外 token 裁剪', async () => {
  const img = await sharp({
    create: { width: 400, height: 400, channels: 4, background: { r: 50, g: 100, b: 180, alpha: 1 } },
  })
    .png()
    .toBuffer()
  const stubProvider: AiProvider = {
    kind: 'qwen-vl',
    supportsMask: false,
    async parseReceipt() {
      throw new Error('unused')
    },
  }
  const cut = await runCutoutPipeline({
    source: img,
    inferenceImage: img,
    inferenceMime: 'image/png',
    label: '耳机',
    hintBox: [100, 100, 500, 500],
    provider: stubProvider,
    strategy: 'auto',
  })
  assert.equal(cut.mode, 'crop')
  assert.ok(cut.png && cut.png.length > 0)
  assert.equal(cut.usage, null)

  const skipped = await runCutoutPipeline({
    source: img,
    inferenceImage: img,
    inferenceMime: 'image/png',
    label: '耳机',
    hintBox: [100, 100, 500, 500],
    provider: stubProvider,
    strategy: 'none',
  })
  assert.equal(skipped.mode, 'none')
  assert.equal(skipped.png, null)
})

test('retry 工具: 401/403/missing key 不重试且 errReason 脱敏 sk-/AIza', () => {
  assert.equal(isRetryableError(new Error('HTTP 401 Unauthorized')), false)
  assert.equal(isRetryableError(new Error('missing GEMINI_API_KEY')), false)
  assert.equal(isRetryableError(new Error('HTTP 429 rate limit')), true)
  const redacted = errReason(new Error('failed with AIzaSyAbCdEfGhIjKlMnOpQrStUvWxYz and sk-1234567890abcdef'))
  assert.ok(!redacted.includes('AIzaSy'))
  assert.ok(!redacted.includes('sk-1234567890abcdef'))
})


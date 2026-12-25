/**
 * AI 管线端到端实测（真实 Gemini API，不 mock）。运行：node --import tsx tests/e2e-ai.ts
 *  a) sharp 渲染 SVG 合成订单截图 → parseReceipt → 断言商品/价格/日期/店铺
 *  b) Wikimedia Commons 公版耳机照片 → segment("耳机") → applyMask → data/ai-test/cutout.png
 *  c) 抓两次调用的 promptTokens/totalTokens/耗时 → 生成 server/AI-TEST.md
 * key 来源：.env（GEMINI_API_KEY，来自 opencode 配置，已脱敏）；只存在于进程 env，不落盘、不打印。
 */
import fs from 'node:fs'
import path from 'node:path'
import assert from 'node:assert/strict'
import sharp from 'sharp'
import { GeminiProvider, resolveProviderConfig } from '@thingory/ai'
import { applyMask, cropByBox, decodeDataUrl } from '@thingory/shared'
import type { AiUsage, ReceiptParseResult, SegmentObject } from '@thingory/ai'

// —— env：读项目根 .env（不覆盖已有进程 env），直连不走代理 ——
const ROOT = path.resolve(new URL('..', import.meta.url).pathname)
for (const line of fs.readFileSync(path.join(ROOT, '.env'), 'utf8').split('\n')) {
  const m = /^([A-Z0-9_]+)=(.*)$/.exec(line.trim())
  if (m && !process.env[m[1]]) process.env[m[1]] = m[2]
}
process.env.no_proxy = '*'
process.env.NO_PROXY = '*'

const OUT_DIR = path.join(ROOT, 'data', 'ai-test')
fs.mkdirSync(OUT_DIR, { recursive: true })

const failures: string[] = []
function check(name: string, ok: boolean, detail: string): void {
  console.log(`  ${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? ` (${detail})` : ''}`)
  if (!ok) failures.push(`${name}: ${detail}`)
}

// —— a) 合成订单截图 ——
async function makeReceiptPng(): Promise<Buffer> {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="760" height="460">
  <rect width="760" height="460" fill="#ffffff"/>
  <text x="40" y="70" font-size="36" font-weight="bold" font-family="PingFang SC" fill="#111111">淘宝订单详情</text>
  <text x="40" y="140" font-size="26" font-family="PingFang SC" fill="#222222">商品：Sony WH-1000XM5 头戴式无线降噪耳机</text>
  <text x="40" y="200" font-size="26" font-family="PingFang SC" fill="#222222">实付金额：¥1,899.00</text>
  <text x="40" y="260" font-size="26" font-family="PingFang SC" fill="#222222">下单时间：2026-08-15</text>
  <text x="40" y="320" font-size="26" font-family="PingFang SC" fill="#222222">店铺：索尼官方旗舰店</text>
  <text x="40" y="380" font-size="22" font-family="PingFang SC" fill="#888888">订单编号：2026081512345678</text>
</svg>`
  return sharp(Buffer.from(svg)).png().toBuffer()
}

// —— b) Wikimedia 公版商品图（多候选，curl 验证过的 Commons 直链）——
const IMAGE_CANDIDATES = [
  'https://upload.wikimedia.org/wikipedia/commons/thumb/4/4b/Sony-WH-1000XM3-kabellose-Bluetooth-Noise-Cancelling-Kopfhoerer.jpg/960px-Sony-WH-1000XM3-kabellose-Bluetooth-Noise-Cancelling-Kopfhoerer.jpg',
  'https://upload.wikimedia.org/wikipedia/commons/thumb/a/a2/Sony_S_Wireless_Headphones_%2847103208%29.jpeg/960px-Sony_S_Wireless_Headphones_%2847103208%29.jpeg',
]

async function fetchProductImage(): Promise<{ buf: Buffer; url: string }> {
  // upload.wikimedia.org 直连可能失败（本机网络需代理）：先直连 curl，失败回退走系统代理
  const { execFile } = await import('node:child_process')
  const { promisify } = await import('node:util')
  const run = promisify(execFile)
  const viaCurl = async (url: string, direct: boolean): Promise<Buffer> => {
    const env = { ...process.env, no_proxy: direct ? '*' : '', NO_PROXY: direct ? '*' : '' }
    const { stdout } = await run(
      'curl',
      ['-sfL', '--max-time', '40', '-A', 'thingory-ai-test/0.1 (local e2e)', '-o', '-', url],
      { encoding: 'buffer', maxBuffer: 32 * 1024 * 1024, env },
    )
    return Buffer.from(stdout)
  }
  let lastErr = 'none'
  for (const url of IMAGE_CANDIDATES) {
    for (const direct of [true, false]) {
      try {
        const buf = await viaCurl(url, direct)
        if (buf.length < 10000) {
          lastErr = `too small: ${buf.length}`
          continue
        }
        return { buf, url }
      } catch (e) {
        lastErr = `${direct ? 'direct' : 'proxy'}: ${e instanceof Error ? e.message.split('\n')[0] : String(e)}`
      }
    }
  }
  throw new Error(`所有 Wikimedia 候选图下载失败: ${lastErr}`)
}

function fmtUsage(u: AiUsage): string {
  return `model=${u.model}, promptTokens=${u.promptTokens}, totalTokens=${u.totalTokens}, ms=${u.ms}`
}

// ================= main =================
const provider = new GeminiProvider(resolveProviderConfig())
const lines: string[] = []
console.log('== a) 合成订单截图 → parseReceipt ==')
const receiptPng = await makeReceiptPng()
const receiptStat = await sharp(receiptPng).stats()
check('合成订单图有文字内容（非空白）', receiptStat.channels[0]!.stdev > 10, `stdev=${receiptStat.channels[0]!.stdev.toFixed(1)}`)

const parse = await provider.parseReceipt(receiptPng, { mimeType: 'image/png' })
const r: ReceiptParseResult = parse.result
console.log('  result:', JSON.stringify(r))
// OCR 常见歧义：连字符可能被读成 en-dash 等，断言前归一化（如实披露）
const norm = (s: string) => s.replace(/[\u2010-\u2015\u2212]/g, '-')
check('name 含 WH-1000XM5', r.items.some((i) => norm(i.name).toUpperCase().includes('WH-1000XM5')), r.items.map((i) => i.name).join('|'))
const price = r.items[0]?.paidPrice ?? null
check('paidPrice ≈ ¥1,899.00', price === 189900 || price === 1899, `paidPrice=${price}（如实记录口径）`)
check('orderTime = 2026-08-15', r.orderTime?.includes('2026-08-15') === true, `orderTime=${r.orderTime}`)
check('shop 含 索尼', (r.items[0]?.shop ?? '').includes('索尼'), `shop=${r.items[0]?.shop}`)
console.log('  usage:', fmtUsage(parse.usage))

console.log('== b) Wikimedia 耳机照片 → segment("耳机") → applyMask ==')
const img = await fetchProductImage()
console.log('  source:', img.url)
const meta = await sharp(img.buf).metadata()
const srcW = meta.width!
const srcH = meta.height!
fs.writeFileSync(path.join(OUT_DIR, 'source.jpg'), img.buf)
const seg = await provider.segment(img.buf, '耳机', { mimeType: meta.format === 'jpeg' ? 'image/jpeg' : 'image/png' })
const objects: SegmentObject[] = seg.objects
console.log('  objects:', JSON.stringify(objects.map((o) => ({ label: o.label, box_2d: o.box_2d, hasMask: !!o.mask }))))
const withMask = objects.find((o) => o.mask)
check('segment 返回目标对象', objects.length > 0, `count=${objects.length}`)

let mode = 'none'
if (withMask?.mask) {
  const maskBuf = decodeDataUrl(withMask.mask)
  console.log(`  mask bytes=${maskBuf.length} magic=${maskBuf.subarray(0, 8).toString('hex')}`)
  fs.writeFileSync(path.join(OUT_DIR, 'mask-raw.png'), maskBuf)
  let cutFull: Buffer | null = null
  let cutTrim: Buffer | null = null
  try {
    cutFull = await applyMask(img.buf, maskBuf) // trim 前
    cutTrim = await applyMask(img.buf, maskBuf, { trim: true })
  } catch (e) {
    console.log(`  applyMask 失败（如实记录）: ${e instanceof Error ? e.message : e}`)
  }
  if (cutFull && cutTrim) {
    const cutPath = path.join(OUT_DIR, 'cutout.png')
    fs.writeFileSync(cutPath, cutFull)
    fs.writeFileSync(path.join(OUT_DIR, 'cutout-trimmed.png'), cutTrim)
    const cutMeta = await sharp(cutFull).metadata()
    check('cutout.png hasAlpha', cutMeta.hasAlpha === true, `format=${cutMeta.format}`)
    check('cutout.png 尺寸与原图一致（trim 前口径）', cutMeta.width === srcW && cutMeta.height === srcH, `${cutMeta.width}x${cutMeta.height} vs ${srcW}x${srcH}`)
    mode = 'mask'
    lines.push(`- cutout.png（trim 前，与原图同尺寸）: server/data/ai-test/cutout.png（hasAlpha=${cutMeta.hasAlpha}, ${cutMeta.width}x${cutMeta.height}）`)
    lines.push(`- cutout-trimmed.png（紧贴前景）: server/data/ai-test/cutout-trimmed.png`)
  } else {
    // mask 无效 → 降级 cropByBox（与路由行为一致），如实标注
    const crop = await cropByBox(img.buf, withMask.box_2d)
    fs.writeFileSync(path.join(OUT_DIR, 'cutout-crop.png'), crop)
    const cropMeta = await sharp(crop).metadata()
    check('降级 cutout-crop.png 生成', cropMeta.width !== undefined, `${cropMeta.width}x${cropMeta.height}`)
    mode = 'crop'
    lines.push(`- mask PNG 无法解码（magic=${maskBuf.subarray(0, 8).toString('hex')}，bytes=${maskBuf.length}，已存 mask-raw.png），降级 cropByBox → server/data/ai-test/cutout-crop.png（${cropMeta.width}x${cropMeta.height}）`)
  }
} else if (objects[0]) {
  lines.push(`- 模型未返回 mask 数据，仅 box_2d=${JSON.stringify(objects[0].box_2d)}（如实记录）`)
}
console.log('  usage:', fmtUsage(seg.usage))

// —— c) 生成 AI-TEST.md ——
const now = new Date().toISOString()
const md = `# AI 管线端到端实测报告（AI-TEST）

- 实测时间：${now}
- key 来源：opencode 配置（已脱敏，形如 sk-****，只经进程 env 注入，不落盘）
- 网关：\`GEMINI_BASE_URL=https://newapi.mikumiku.love\`（Gemini 原生协议 /v1beta）
- 模型：\`${parse.usage.model}\`（候选链首位实测可用后锁定；候选链见 src/plugins/ai/gemini.ts）
- 实现：@google/genai@2.x（responseSchema 结构化输出），sharp@0.35.4 掩膜合成

## a) 订单截图识别（合成 SVG 订单图）

| 指标 | 值 |
|---|---|
| channel | ${r.channel} |
| orderTime | ${r.orderTime} |
| currency | ${r.currency} |
| orderPaid | ${r.orderPaid} |
| items[0] | ${JSON.stringify(r.items[0])} |

断言：name 含 WH-1000XM5 / paidPrice≈189900（最小货币单位口径）/ 日期 2026-08-15 / shop 含「索尼」 → ${failures.length === 0 ? '通过' : failures.join('; ')}

- parseReceipt 用量：promptTokens=${parse.usage.promptTokens}, totalTokens=${parse.usage.totalTokens}, 耗时=${parse.usage.ms}ms

## b) 掩膜抠图（Wikimedia Commons 公版 Sony 耳机照片）

- 源图：${img.url}（${srcW}x${srcH}，存 server/data/ai-test/source.jpg）
- segment 返回 ${objects.length} 个对象，${withMask?.mask ? '含 mask' : '不含 mask（如实记录）'}
${lines.join('\n')}
- segment 用量：promptTokens=${seg.usage.promptTokens}, totalTokens=${seg.usage.totalTokens}, 耗时=${seg.usage.ms}ms
- cutoutMode：${mode}

## 成本校准小结

| 调用类型 | promptTokens | totalTokens | 耗时 |
|---|---|---|---|
| parseReceipt（订单识别） | ${parse.usage.promptTokens} | ${parse.usage.totalTokens} | ${parse.usage.ms}ms |
| segment（掩膜抠图） | ${seg.usage.promptTokens} | ${seg.usage.totalTokens} | ${seg.usage.ms}ms |

> 备注：totalTokens 含思考 token（gemini-3 系默认开思考，usageMetadata.thoughtsTokenCount 计入）。
`
fs.writeFileSync(path.join(ROOT, 'AI-TEST.md'), md)
console.log('== AI-TEST.md 已写入 server/AI-TEST.md ==')
if (failures.length > 0) {
  console.error(`E2E FAILED: ${failures.length} 项断言未过`)
  process.exit(1)
}
console.log('E2E ALL PASS')

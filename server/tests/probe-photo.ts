/**
 * 探针（一次性诊断）：商品照片 → 真 Gemini parseReceipt + segment 原始返回观察。
 * 运行：node --import tsx tests/probe-photo.ts
 * 观察点：
 *  1) parse 对「无文字商品照片」的 items 丰富度（现在只有 name？）；
 *  2) segment 返回的 mask 是否可用（corrupt header 的真身）、box_2d 是否靠谱。
 */
import fs from 'node:fs'
import path from 'node:path'
import sharp from 'sharp'

const ROOT = path.resolve(new URL('..', import.meta.url).pathname)
for (const line of fs.readFileSync(path.join(ROOT, '.env'), 'utf8').split('\n')) {
  const m = /^([A-Z0-9_]+)=(.*)$/.exec(line.trim())
  if (m && !process.env[m[1]]) process.env[m[1]] = m[2]
}
process.env.no_proxy = '*'
process.env.NO_PROXY = '*'

const { GeminiProvider } = await import('../packages/ai/src/gemini')

// —— 合成「商品照片」：深色渐变背景 + 白色耳机产品渲染（无任何订单文字） ——
async function makeProductPhoto(): Promise<Buffer> {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="900" height="1200">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#3a3f4a"/><stop offset="1" stop-color="#14161b"/>
    </linearGradient>
    <radialGradient id="glow" cx="0.5" cy="0.42" r="0.55">
      <stop offset="0" stop-color="#5a6272"/><stop offset="1" stop-color="#3a3f4a" stop-opacity="0"/>
    </radialGradient>
  </defs>
  <rect width="900" height="1200" fill="url(#bg)"/>
  <rect width="900" height="1200" fill="url(#glow)"/>
  <ellipse cx="450" cy="1010" rx="300" ry="46" fill="#0b0c0f" opacity="0.55"/>
  <g transform="translate(450,560)">
    <path d="M -210 40 A 210 210 0 0 1 210 40 L 150 40 A 150 150 0 0 0 -150 40 Z" fill="#e8e9ec"/>
    <rect x="-235" y="20" width="90" height="230" rx="42" fill="#dfe1e6"/>
    <rect x="145" y="20" width="90" height="230" rx="42" fill="#dfe1e6"/>
    <rect x="-215" y="60" width="50" height="150" rx="24" fill="#2c2e33"/>
    <rect x="165" y="60" width="50" height="150" rx="24" fill="#2c2e33"/>
    <path d="M -80 -170 Q 0 -230 80 -170 L 80 -120 Q 0 -170 -80 -120 Z" fill="#cfd2d8"/>
  </g>
  <text x="450" y="1130" font-size="44" font-family="Helvetica" fill="#9aa0ab" text-anchor="middle">SONY</text>
</svg>`
  return sharp(Buffer.from(svg)).png().toBuffer()
}

const img = await makeProductPhoto()
fs.writeFileSync('/tmp/thingory-product-photo.png', img)
console.log('photo bytes:', img.length)

const provider = new GeminiProvider({
  apiKey: process.env.GEMINI_API_KEY!,
  baseUrl: process.env.GEMINI_BASE_URL || undefined,
})

console.log('\n=== parseReceipt（现状提示词，商品照片分支观察）===')
const t0 = Date.now()
const parsed = await provider.parseReceipt(img, { mimeType: 'image/png' })
console.log(JSON.stringify(parsed.result, null, 1))
console.log('usage:', JSON.stringify(parsed.usage), 'totalMs:', Date.now() - t0)

const label = parsed.result.items[0]?.name ?? 'Sony WH-1000XM5 耳机'
console.log('\n=== segment(%s) ===', label)
const t1 = Date.now()
const seg = await provider.segment(img, label, { mimeType: 'image/png' })
for (const o of seg.objects) {
  const info: Record<string, unknown> = { label: o.label, box_2d: o.box_2d }
  if (o.mask) {
    const head = Buffer.from(o.mask.slice(0, 60), 'utf8').toString()
    const bytes = Buffer.from(o.mask.replace(/^data:[^,]*,/, ''), 'base64')
    info.maskPrefix = head
    info.maskBytes = bytes.length
    info.magic = bytes.subarray(0, 8).toString('hex')
    fs.writeFileSync('/tmp/thingory-mask-raw.png', bytes)
  } else {
    info.mask = null
  }
  console.log(JSON.stringify(info, null, 1))
}
console.log('usage:', JSON.stringify(seg.usage), 'totalMs:', Date.now() - t1)

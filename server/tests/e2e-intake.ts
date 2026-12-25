/**
 * intake 闭环端到端实测（真实 Gemini API，不 mock）。运行：node --import tsx tests/e2e-intake.ts
 *
 * 流程：child_process 起 `tsx src/index.ts`（干净库 data/e2e-intake.db）→ 等 healthz
 *  → 注册用户拿 token → sharp 渲染合成订单图（Sony WH-1000XM5 耳机，¥1,899.00，
 *  2026-08-15，索尼官方旗舰店）→ POST /api/v1/ai/intake（segment=first）
 *  → 断言 201/created=1/名称/coverImageHash/blob 下载 200 且 hasAlpha(sips)/items?since=0 可见
 *  → 同图二次 intake（segment=none）→ 断言走解析不抠图（usage.segment 空、coverImageHash null）。
 * key 来源：项目根 .env（GEMINI_API_KEY），只经进程 env 注入子进程，不打印、不落盘。
 * 结果追加写入 server/AI-TEST.md「intake 闭环」小节。
 */
import fs from 'node:fs'
import path from 'node:path'
import { execFile, spawn } from 'node:child_process'
import { promisify } from 'node:util'
import assert from 'node:assert/strict'
import sharp from 'sharp'

// —— env：读项目根 .env（不覆盖已有进程 env），回环直连不走代理 ——
const ROOT = path.resolve(new URL('..', import.meta.url).pathname)
for (const line of fs.readFileSync(path.join(ROOT, '.env'), 'utf8').split('\n')) {
  const m = /^([A-Z0-9_]+)=(.*)$/.exec(line.trim())
  if (m && !process.env[m[1]]) process.env[m[1]] = m[2]
}
process.env.no_proxy = '*'
process.env.NO_PROXY = '*'
if (!process.env.GEMINI_API_KEY) {
  console.error('缺少 GEMINI_API_KEY（.env），无法做真实 API 实测')
  process.exit(1)
}

const PORT = Number(process.env.E2E_PORT ?? 8873)
const BASE = `http://127.0.0.1:${PORT}`
const DB_REL = 'data/e2e-intake.db'
const OUT_DIR = path.join(ROOT, 'data', 'ai-test')
fs.mkdirSync(OUT_DIR, { recursive: true })

const failures: string[] = []
function check(name: string, ok: boolean, detail: string): void {
  console.log(`  ${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? ` (${detail})` : ''}`)
  if (!ok) failures.push(`${name}: ${detail}`)
}
const norm = (s: string) => s.replace(/[\u2010-\u2015\u2212]/g, '-')

// —— 合成订单图（与 e2e-ai 同款，PNG） ——
async function makeReceiptPng(): Promise<Buffer> {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="760" height="460">
  <rect width="760" height="460" fill="#ffffff"/>
  <text x="40" y="70" font-size="36" font-weight="bold" font-family="PingFang SC" fill="#111111">淘宝订单详情</text>
  <text x="40" y="140" font-size="26" font-family="PingFang SC" fill="#222222">商品：Sony WH-1000XM5 耳机</text>
  <text x="40" y="200" font-size="26" font-family="PingFang SC" fill="#222222">实付金额：¥1,899.00</text>
  <text x="40" y="260" font-size="26" font-family="PingFang SC" fill="#222222">下单时间：2026-08-15</text>
  <text x="40" y="320" font-size="26" font-family="PingFang SC" fill="#222222">店铺：索尼官方旗舰店</text>
  <text x="40" y="380" font-size="22" font-family="PingFang SC" fill="#888888">订单编号：2026081512345678</text>
</svg>`
  return sharp(Buffer.from(svg)).png().toBuffer()
}

// —— sips（macOS）验证 PNG hasAlpha；sips 不可用时回退 sharp 元数据 ——
async function verifyAlpha(file: string): Promise<{ ok: boolean; evidence: string }> {
  const run = promisify(execFile)
  try {
    const { stdout } = await run('sips', ['-g', 'hasAlpha', file], { timeout: 15000 })
    const m = /hasAlpha:\s*(yes|no)/i.exec(stdout)
    if (m) return { ok: m[1].toLowerCase() === 'yes', evidence: `sips -g hasAlpha → ${m[1]}` }
  } catch {
    /* sips 缺失/失败 → sharp 兜底 */
  }
  const meta = await sharp(file).metadata()
  return { ok: meta.hasAlpha === true, evidence: `sharp metadata.hasAlpha → ${meta.hasAlpha}（sips 不可用，兜底口径）` }
}

async function waitHealthz(): Promise<void> {
  for (let i = 0; i < 120; i++) {
    try {
      const r = await fetch(`${BASE}/healthz`)
      if (r.ok) return
    } catch {
      /* not up yet */
    }
    await new Promise((r) => setTimeout(r, 300))
  }
  throw new Error('服务 60s 内未就绪（healthz 不通）')
}

interface IntakeResponse {
  items: Array<Record<string, unknown>>
  created: Array<{ uuid?: string; name: string; cutout: { mode: string; hash?: string }; status: string; reason?: string }>
  usage: { parse: { model: string; promptTokens: number; totalTokens: number; ms: number }; segment: Array<{ model: string; promptTokens: number; totalTokens: number; ms: number }>; totalMs: number }
}

async function postIntake(token: string, png: Buffer, segment: 'first' | 'none'): Promise<{ status: number; body: IntakeResponse }> {
  const r = await fetch(`${BASE}/api/v1/ai/intake`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'image/png',
      'x-thingory-ai-segment': segment,
    },
    body: new Uint8Array(png),
  })
  const body = (await r.json()) as IntakeResponse
  return { status: r.status, body }
}

// ================= main =================
for (const suffix of ['', '-wal', '-shm']) {
  fs.rmSync(path.join(ROOT, DB_REL + suffix), { force: true })
}

const child = spawn('node', ['--import', 'tsx', 'src/index.ts'], {
  cwd: ROOT,
  env: {
    ...process.env,
    // 与 yarn dev 同口径（NODE_OPTIONS 注入 thingory-src condition → workspace 包命中 TS 源）
    NODE_OPTIONS: '--conditions thingory-src',
    PORT: String(PORT),
    THINGS_DB: DB_REL,
    THINGS_DATA: './data',
    THINGORY_SECRET: 'e2e-intake-secret',
    no_proxy: '*',
    NO_PROXY: '*',
  },
  stdio: ['ignore', 'pipe', 'pipe'],
})
const serverLog: string[] = []
child.stdout.on('data', (d) => serverLog.push(String(d)))
child.stderr.on('data', (d) => serverLog.push(String(d)))
const cleanup = (): void => {
  child.kill('SIGTERM')
}
process.on('exit', cleanup)
try {
  console.log('== [0] 启动服务并注册用户 ==')
  await waitHealthz()
  check('healthz 就绪', true, BASE)

  const email = `intake-e2e-${Date.now()}@thingory.dev`
  const reg = await fetch(`${BASE}/api/v1/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password: 'secret-123' }),
  })
  const regBody = (await reg.json()) as { token?: string }
  const token = regBody.token ?? ''
  check('register → 201 且拿到 token', reg.status === 201 && token.length > 0, `status=${reg.status}`)

  console.log('== [1] 合成订单图 → POST /api/v1/ai/intake（segment=first） ==')
  const png = await makeReceiptPng()
  fs.writeFileSync(path.join(OUT_DIR, 'intake-receipt.png'), png)
  const t0 = Date.now()
  const first = await postIntake(token, png, 'first')
  console.log('  response:', JSON.stringify(first.body, null, 2))
  check('第一次 intake → 201', first.status === 201, `status=${first.status}`)
  check('created = 1 且 status=created', first.body.created?.length === 1 && first.body.created[0]?.status === 'created', JSON.stringify(first.body.created?.[0]?.status))
  const item0 = (first.body.items?.[0] ?? {}) as Record<string, unknown>
  check('item.name 含 WH-1000XM5', norm(String(item0.name ?? '')).toUpperCase().includes('WH-1000XM5'), String(item0.name))
  check('purchasePrice ≈ ¥1,899.00（189900 分口径）', item0.purchasePrice === 189900, String(item0.purchasePrice))
  const hash = String(item0.coverImageHash ?? '')
  check('coverImageHash 非空（64 位 sha256）', /^[0-9a-f]{64}$/.test(hash), hash || '(empty)')
  const mode1 = first.body.created?.[0]?.cutout?.mode ?? 'none'
  check('cutout.mode ∈ {mask, crop}', mode1 === 'mask' || mode1 === 'crop', `mode=${mode1}`)
  const uuid1 = String(first.body.created?.[0]?.uuid ?? '')

  console.log('== [2] blob 下载 + hasAlpha 验证 ==')
  const blobRes = await fetch(`${BASE}/api/v1/blobs/${hash}`, { headers: { Authorization: `Bearer ${token}` } })
  check('GET /api/v1/blobs/{hash} → 200', blobRes.status === 200, `status=${blobRes.status}`)
  const cutPath = path.join(OUT_DIR, 'intake-cutout.png')
  fs.writeFileSync(cutPath, Buffer.from(await blobRes.arrayBuffer()))
  const alpha = await verifyAlpha(cutPath)
  check('抠图产物 hasAlpha', alpha.ok, `${alpha.evidence}, sha256=${hash.slice(0, 12)}…, bytes=${fs.statSync(cutPath).size}`)

  console.log('== [3] GET /api/v1/items?since=0 可见该物品 ==')
  const listRes = await fetch(`${BASE}/api/v1/items?since=0`, { headers: { Authorization: `Bearer ${token}` } })
  const list = (await listRes.json()) as { items: Array<Record<string, unknown>> }
  const found = list.items.find((i) => i.uuid === uuid1)
  check('items 列表含新物品', listRes.status === 200 && !!found, `count=${list.items.length}, uuid=${uuid1}`)
  check('列表条目 coverImageHash 与抠图一致', String(found?.coverImageHash ?? '') === hash, String(found?.coverImageHash))
  check('渠道落到店铺（channel=索尼官方旗舰店）', String(found?.channel ?? '').includes('索尼'), String(found?.channel))
  check('purchaseAt = 2026-08-15（UTC ms）', found?.purchaseAt === Date.UTC(2026, 7, 15), String(found?.purchaseAt))

  console.log('== [4] 同图二次 intake（segment=none）→ 走解析不抠图 ==')
  const second = await postIntake(token, png, 'none')
  console.log('  response:', JSON.stringify(second.body, null, 2))
  check('第二次 intake → 201', second.status === 201, `status=${second.status}`)
  check('第二次 created=1 且 status=created', second.body.created?.length === 1 && second.body.created[0]?.status === 'created', '')
  const mode2 = second.body.created?.[0]?.cutout?.mode ?? 'mask'
  check('cutout.mode = none（未抠图）', mode2 === 'none', `mode=${mode2}`)
  check('coverImageHash 为 null（无抠图不入库 blob）', second.body.items?.[0]?.coverImageHash === null, String(second.body.items?.[0]?.coverImageHash))
  check('usage.segment 为空数组（零 segment 调用）', Array.isArray(second.body.usage?.segment) && second.body.usage.segment.length === 0, `len=${second.body.usage?.segment?.length}`)
  check('usage.parse 有 token 消耗（确实走了解析）', (second.body.usage?.parse?.totalTokens ?? 0) > 0, `totalTokens=${second.body.usage?.parse?.totalTokens}`)
  check('两次调用产生两个独立物品 uuid', second.body.created?.[0]?.uuid !== uuid1, String(second.body.created?.[0]?.uuid))

  // —— 结果写入 AI-TEST.md（追加 intake 闭环小节） ——
  const now = new Date().toISOString()
  const p1 = first.body.usage.parse
  const s1 = first.body.usage.segment[0]
  const p2 = second.body.usage.parse
  const totalWall = ((Date.now() - t0) / 1000).toFixed(1)
  const segTokens = first.body.usage.segment.reduce((a, u) => a + u.totalTokens, 0)
  const md = `

## intake 闭环（POST /api/v1/ai/intake 实测）

- 实测时间：${now}；脚本：tests/e2e-intake.ts（child_process 起 tsx src/index.ts，干净库 data/e2e-intake.db，端口 ${PORT}）
- key 经 .env → 进程 env 注入（不打印、不落盘）；全程 wall ≈ ${totalWall}s（含 segment 掩膜调用）
- 输入：sharp 合成订单图（商品「Sony WH-1000XM5 耳机，¥1,899.00，2026-08-15，索尼官方旗舰店」），存 server/data/ai-test/intake-receipt.png

| 断言 | 结果 |
|---|---|
| 第一次 intake（segment=first）→ 201 | ${first.status === 201 ? 'PASS' : 'FAIL'} |
| created=1 且 status=created | ${first.body.created?.length === 1 && first.body.created[0]?.status === 'created' ? 'PASS' : 'FAIL'} |
| item.name 含 WH-1000XM5 | ${norm(String(item0.name ?? '')).toUpperCase().includes('WH-1000XM5') ? 'PASS' : 'FAIL'}（name=${item0.name}） |
| purchasePrice=189900（最小货币单位） | ${item0.purchasePrice === 189900 ? 'PASS' : 'FAIL'} |
| coverImageHash 非空（sha256） | ${/^[0-9a-f]{64}$/.test(hash) ? 'PASS' : 'FAIL'}（\`${hash}\`） |
| GET /api/v1/blobs/{hash} → 200 | ${blobRes.status === 200 ? 'PASS' : 'FAIL'} |
| 抠图 PNG hasAlpha | ${alpha.ok ? 'PASS' : 'FAIL'}（${alpha.evidence}） |
| GET /api/v1/items?since=0 可见 | ${!!found ? 'PASS' : 'FAIL'}（channel=${found?.channel}, purchaseAt=${found?.purchaseAt}） |
| 二次 intake（segment=none）→ 201、cutout=none、hash=null、usage.segment 空 | ${second.status === 201 && mode2 === 'none' && second.body.items?.[0]?.coverImageHash === null && second.body.usage.segment.length === 0 ? 'PASS' : 'FAIL'} |

- 抠图产物：server/data/ai-test/intake-cutout.png（cutoutMode=${mode1}，${fs.statSync(cutPath).size} bytes）
- 入库物品 uuid：\`${uuid1}\`（items 表经 insertItem 写入，change_log 带 userId，GET /items?since=0 可见）

### token 用量（usageMetadata 口径）

| 调用 | model | promptTokens | totalTokens | ms |
|---|---|---|---|---|
| 第1次 parseReceipt | ${p1.model} | ${p1.promptTokens} | ${p1.totalTokens} | ${p1.ms} |
| 第1次 segment（first：仅 1 个商品） | ${s1?.model ?? '-'} | ${s1?.promptTokens ?? '-'} | ${s1?.totalTokens ?? '-'} | ${s1?.ms ?? '-'} |
| 第2次 parseReceipt（segment=none，无 segment 调用） | ${p2.model} | ${p2.promptTokens} | ${p2.totalTokens} | ${p2.ms} |

> 第 1 次请求合计 totalTokens ≈ ${p1.totalTokens + segTokens}（parse + segment）；segment=none 时每次请求可省 ~${segTokens} tokens 与 ~${s1 ? Math.round(s1.ms / 1000) : '?'}s 延迟，验证了默认 first / 显式 none 的成本取舍。
> 本节由 tests/e2e-intake.ts 自动追加；上方「AI 管线端到端实测报告」由 tests/e2e-ai.ts 维护。
`
  fs.appendFileSync(path.join(ROOT, 'AI-TEST.md'), md)
  console.log('== AI-TEST.md 已追加「intake 闭环」小节 ==')
} catch (err) {
  console.error('E2E 异常:', err instanceof Error ? err.message : err)
  failures.push(`异常: ${err instanceof Error ? err.message : String(err)}`)
} finally {
  cleanup()
  await new Promise((r) => setTimeout(r, 300))
  if (failures.length > 0 && serverLog.length > 0) {
    console.error('---- server log tail ----')
    console.error(serverLog.join('').split('\n').slice(-30).join('\n'))
  }
  for (const suffix of ['', '-wal', '-shm']) {
    fs.rmSync(path.join(ROOT, DB_REL + suffix), { force: true })
  }
}
if (failures.length > 0) {
  console.error(`E2E FAILED: ${failures.length} 项断言未过`)
  process.exit(1)
}
console.log('E2E ALL PASS')

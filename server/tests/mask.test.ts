/**
 * AI 插件单元测试 — 只测纯函数（sharp 掩膜合成），不耗 API。
 * 运行：yarn test（node --test）
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import sharp from 'sharp'
import { applyMask, cropByBox } from '@thingory/shared'

/** 400x300 红色方块图 + 中央白方块掩膜（程序合成，无外部依赖） */
async function syntheticPair(): Promise<{ src: Buffer; mask: Buffer }> {
  const src = await sharp({
    create: { width: 400, height: 300, channels: 3, background: { r: 200, g: 30, b: 30 } },
  })
    .png()
    .toBuffer()
  const mask = await sharp({
    create: { width: 400, height: 300, channels: 3, background: { r: 0, g: 0, b: 0 } },
  })
    .composite([
      {
        input: Buffer.from(
          '<svg xmlns="http://www.w3.org/2000/svg" width="400" height="300"><rect x="150" y="90" width="100" height="120" fill="#ffffff"/></svg>',
        ),
        blend: 'over',
      },
    ])
    .png()
    .toBuffer()
  return { src, mask }
}

test('applyMask: 输出 PNG 带 alpha、四角透明、中心不透明、尺寸与原图一致', async () => {
  const { src, mask } = await syntheticPair()
  const out = await applyMask(src, mask)
  const meta = await sharp(out).metadata()
  assert.equal(meta.format, 'png')
  assert.equal(meta.hasAlpha, true)
  assert.equal(meta.width, 400)
  assert.equal(meta.height, 300)

  const raw = await sharp(out).raw().toBuffer() // RGBA = 400*300*4
  assert.equal(raw.length, 400 * 300 * 4)
  const alphaAt = (x: number, y: number) => raw[(y * 400 + x) * 4 + 3]
  assert.equal(alphaAt(0, 0), 0)
  assert.equal(alphaAt(399, 0), 0)
  assert.equal(alphaAt(0, 299), 0)
  assert.equal(alphaAt(399, 299), 0)
  assert.ok(alphaAt(200, 150) > 200, `中心 alpha 应 >200，实际 ${alphaAt(200, 150)}`)
})

test('applyMask: trim 选项裁掉全透明边（尺寸小于原图）', async () => {
  const { src, mask } = await syntheticPair()
  const out = await applyMask(src, mask, { trim: true })
  const meta = await sharp(out).metadata()
  // 注意：trim 后边缘软 alpha 被裁掉、内部全不透明时，sharp 会省略 alpha 通道（合法 PNG）
  assert.ok((meta.width ?? 0) < 400 && (meta.height ?? 0) < 300, 'trim 后应小于原图')
  assert.ok((meta.width ?? 0) > 50 && (meta.height ?? 0) > 50, 'trim 后仍应保留前景')
  const raw = await sharp(out).removeAlpha().raw().toBuffer()
  const r0 = raw[0]
  assert.ok(r0 > 120, `trim 后中心区域应仍是前景（红色），实际 r=${r0}`)
})

test('cropByBox: 按归一化 box_2d 裁剪', async () => {
  const { src } = await syntheticPair()
  const out = await cropByBox(src, [250, 250, 750, 750]) // 中央 50% 区域
  const meta = await sharp(out).metadata()
  assert.equal(meta.width, 200) // 400 * (0.75-0.25)
  assert.equal(meta.height, 150) // 300 * (0.75-0.25)
})

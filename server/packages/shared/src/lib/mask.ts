/**
 * Thingory lib — 掩膜合成纯函数（sharp）。
 *
 * applyMask: 解码 mask → 取灰度单通道 → resize 到原图尺寸(fit:fill) → 轻微 blur
 *            → 作为 alpha joinChannel → (可选) trim 透明边。
 *            默认不 trim（保持与原图同尺寸，便于断言/前端自由处理）；
 *            需要"紧贴前景"的成品时传 { trim: true }。
 * cropByBox: mask 缺失时按 box_2d（归一化 0-1000，[ymin,xmin,ymax,xmax]）兜底裁剪。
 */
import sharp from 'sharp'

export interface ApplyMaskOptions {
  /** true 时裁掉四周全透明像素，输出紧贴前景 */
  trim?: boolean
}

/** mask 可为 data URL 或纯 base64；抽出二进制 */
export function decodeDataUrl(mask: string): Buffer {
  const i = mask.indexOf('base64,')
  const b64 = i >= 0 ? mask.slice(i + 'base64,'.length) : mask
  return Buffer.from(b64, 'base64')
}

export async function applyMask(src: Buffer, maskPng: Buffer, opts: ApplyMaskOptions = {}): Promise<Buffer> {
  const meta = await sharp(src).metadata()
  const width = meta.width
  const height = meta.height
  if (!width || !height) throw new Error('applyMask: 无法读取源图尺寸')

  // 取红/灰单通道：flatten 合并 mask 自身 alpha（避免透明区域被当纯黑误判），再灰度化。
  // failOn:'none'：模型生成的 mask PNG 常有轻微不规范，宽容加载避免误伤有效掩膜。
  const alpha = await sharp(maskPng, { failOn: 'none' })
    .flatten({ background: { r: 0, g: 0, b: 0 } })
    .greyscale()
    .resize(width, height, { fit: 'fill' })
    .blur(1.2)
    .raw()
    .toBuffer()

  // 坑（实测）：sharp 管线顺序固定，removeAlpha 会在 joinChannel 之后执行，
  // 同管线写会把拼进来的 alpha 又删掉——必须拆成两段。
  const base = await sharp(src).removeAlpha().png().toBuffer()
  let joined = await sharp(base)
    .joinChannel(alpha, { raw: { width, height, channels: 1 } })
    .png()
    .toBuffer()
  // 同理 trim 属于早期 stage，若与 joinChannel 同管线会在 alpha 拼接前空转，需再拆一段
  if (opts.trim) {
    joined = await sharp(joined)
      .trim({ background: { r: 0, g: 0, b: 0, alpha: 0 }, threshold: 8 })
      .png()
      .toBuffer()
  }
  return joined
}

function clamp(n: number, lo: number, hi: number): number {
  return Math.min(hi, Math.max(lo, n))
}

/** box_2d（0-1000，[ymin,xmin,ymax,xmax]）→ 按像素框裁剪，输出 PNG */
export async function cropByBox(src: Buffer, box2d: readonly number[]): Promise<Buffer> {
  const meta = await sharp(src).metadata()
  const W = meta.width
  const H = meta.height
  if (!W || !H) throw new Error('cropByBox: 无法读取源图尺寸')
  const [ymin, xmin, ymax, xmax] = box2d
  const left = clamp(Math.round((xmin / 1000) * W), 0, W - 1)
  const top = clamp(Math.round((ymin / 1000) * H), 0, H - 1)
  const right = clamp(Math.round((xmax / 1000) * W), left + 1, W)
  const bottom = clamp(Math.round((ymax / 1000) * H), top + 1, H)
  return sharp(src)
    .extract({ left, top, width: right - left, height: bottom - top })
    .png()
    .toBuffer()
}

/**
 * Thingory W1 — 运行时配置（env 可覆盖，均有开发期默认值）。
 *
 * .env 可选加载：启动时若 cwd 存在 .env，则把其中的 KEY=VALUE 注入 process.env
 * （不覆盖已显式设置的环境变量；零依赖、不引 dotenv）。.env 已被 gitignore。
 */
import fs from 'node:fs'
import path from 'node:path'

const envFile = path.join(process.cwd(), '.env')
if (fs.existsSync(envFile)) {
  for (const line of fs.readFileSync(envFile, 'utf8').split('\n')) {
    const m = line.match(/^\s*([A-Za-z0-9_]+)\s*=\s*(.*)\s*$/)
    if (m && process.env[m[1]] === undefined) {
      process.env[m[1]] = m[2].replace(/^["']|["']$/g, '')
    }
  }
}

export const config = {
  host: process.env.HOST ?? '127.0.0.1',
  port: Number(process.env.PORT ?? 8787),
  /** HMAC 签名密钥 */
  secret: process.env.THINGORY_SECRET ?? 'dev-secret',
  /** SQLite 相对路径（相对 cwd，由 ctx.baseUrl 解析） */
  dbPath: process.env.THINGS_DB ?? './data/app.db',
  /** blobs 与 db 的根目录 */
  dataDir: process.env.THINGS_DATA ?? './data',
} as const

export const API = '/api/v1'

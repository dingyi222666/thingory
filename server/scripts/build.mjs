/**
 * Thingory — 生产构建：yarn workspaces 一键构建。
 *
 * 布局：每个插件是 packages/ 下的独立 package（@thingory/*），构建产物为
 * packages/<pkg>/dist/index.js esbuild bundle，与 cordis.yml 的包名装载对齐
 * （官方 loader 经 Node exports.default 解析到 dist/index.js）。
 *
 * 要点：
 *  - --packages=external：cordis/minato/@cordisjs/plugin-server/@thingory/shared
 *    等全部走 node_modules（单一实例语义：所有插件与官方 bin 共享同一份 cordis
 *    Context/Service 实现与同一份共享库模块）；
 *  - 插件间禁止互相 import（只经 ctx 服务通信），因此各自独立打包即可，无需共享 chunk；
 *  - shared 先行构建（插件 bundle 运行时引用其 dist）；
 *  - @thingory/admin 不走 esbuild：src/index.js 零构建纯 ESM JS（exports 直指，
 *    官方 loader 直载）；其 client/ 走 @cordisjs/client 官方 build()（webui 客户端
 *    产物 dist/manifest.json + hash chunks，随包提交）。
 *
 * 运行：yarn build（= node scripts/build.mjs）
 */
import { spawnSync } from 'node:child_process'
import { build } from 'esbuild'
import { mkdir } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.dirname(path.dirname(fileURLToPath(import.meta.url)))
const packagesDir = path.join(root, 'packages')

/** 与 cordis.yml 同序（改动两边同步；顺序即官方链路的装载顺序） */
const PLUGINS = [
  'core',
  'web',
  'database',
  'auth',
  'items',
  'sync',
  'blobs',
  'ai',
  'export',
  'backup',
  'console',
]

/** 需要 esbuild bundle 的包（shared 先行：插件 bundle 运行时经 node_modules 引用） */
const BUNDLED = ['shared', ...PLUGINS]

// 统一 WebUI 控制台包：先跑 client 构建（@cordisjs/client build() 会清空 dist/），
// 再跑 esbuild 补服务端 dist/index.js。
const CLIENT_PACKAGES = ['console']
for (const name of CLIENT_PACKAGES) {
  const pkgDir = path.join(packagesDir, name)
  const r = spawnSync('node', ['build.mjs'], { cwd: pkgDir, stdio: 'inherit' })
  if (r.status !== 0) {
    console.error(`[build] ${name} client build failed`)
    process.exitCode = 1
  }
}

for (const name of BUNDLED) {
  const pkgDir = path.join(packagesDir, name)
  await mkdir(path.join(pkgDir, 'dist'), { recursive: true })
  await build({
    entryPoints: [path.join(pkgDir, 'src/index.ts')],
    outfile: path.join(pkgDir, 'dist/index.js'),
    bundle: true,
    platform: 'node',
    format: 'esm',
    target: 'node20',
    packages: 'external',
    sourcemap: true,
    logLevel: 'info',
  })
}

console.log(`[build] ${BUNDLED.length} packages bundled to packages/*/dist + ${CLIENT_PACKAGES.length} client entries built`)

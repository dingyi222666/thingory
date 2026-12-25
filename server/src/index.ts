/**
 * Thingory — dev 引导入口（tsx 直跑源码的热路径，`yarn dev`）。
 *
 * 生产/官方链路：`yarn build` 后走 cordis 官方 CLI（`yarn start` = cordis bin），
 * 插件清单见 ./cordis.yml（全部为 @thingory/* 包名，装载各包 dist bundle）。
 *
 * 本文件与 cordis.yml 保持同一份 @thingory 插件清单与装载顺序（官方启动链路由
 * `bash scripts/smoke.sh` 的 SMOKE_START=cli 模式全量断言，若两处清单漂移会在
 * smoke 中暴露）：
 *   core → web → database → auth → items → sync → blobs → ai → export → backup
 *
 * 包化形态：静态 import workspace 包名（@thingory/*）。dev/test 经
 * NODE_OPTIONS=--conditions thingory-src 命中各包 exports 的 thingory-src 分支
 * （= 包内 TS 源，tsx 直载，改码即生效）；官方 CLI 无此 condition，命中 default
 * 分支（= 各包 dist bundle）。
 * webui（@cordisjs/plugin-webui + @thingory/admin）与现状一致不进
 * dev 清单：仅官方 CLI 链路装载（inject 依赖 webui 服务，dev 下未提供不 apply）。
 *
 * .env 说明：@thingory/shared 的 config 模块带幂等 .env 加载器（只填未设置的
 * env）。静态 import 的依赖求值先于本文件函数体、更先于任何 apply() —— dev 链路
 * 的 .env 命中是确定性的；官方链路由 web/database/… 各包引用 shared 同样
 * 保证（见 web/src/index.ts 注记）。
 *
 * config 说明：dev 模式全部走缺省值（env 可覆盖：HOST/PORT/THINGS_DB/THINGS_DATA/
 * THINGORY_SECRET）；生产在 cordis.yml 里给每个插件写 per-plugin config。
 */
import { pathToFileURL } from 'node:url'
import { Context } from 'cordis'
import type { Plugin } from 'cordis'
import * as coreLogger from '@thingory/core'
import * as web from '@thingory/web'
import * as coreDatabase from '@thingory/database'
import * as coreAuth from '@thingory/auth'
import * as items from '@thingory/items'
import * as sync from '@thingory/sync'
import * as blobs from '@thingory/blobs'
import * as ai from '@thingory/ai'
import * as exportPlugin from '@thingory/export'
import * as backup from '@thingory/backup'

/** 与 cordis.yml 同序（改动两边同步；见文件头） */
const PLUGINS: Plugin[] = [
  coreLogger,
  web,
  coreDatabase,
  coreAuth,
  items,
  sync,
  blobs,
  ai,
  exportPlugin,
  backup,
]

const ctx = new Context()
// driver-sqlite 用 new URL(path, ctx.baseUrl) 解析数据库文件路径（对齐 db-test/官方 bin）
ctx.baseUrl = pathToFileURL(process.cwd()).href + '/'

for (const plugin of PLUGINS) {
  await ctx.plugin(plugin, {})
}

ctx.logger('thingory').info('dev bootstrap done: %d plugins loaded', PLUGINS.length)

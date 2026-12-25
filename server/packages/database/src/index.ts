/**
 * database 插件 — minato 装载 + 三表模型 + seed，提供 `db` 服务；
 * 附带 webui 仪表盘 entry（stats 推送，见 webui.ts——子插件形态，不影响 db 就绪屏障）。
 *
 * 装载顺序（内部 bootstrap 串行 await，完成时序确定）：
 * Minato（提供 model/database）→ SQLiteDriver（driver.start() 完成后才提供 database）
 * → defineModels → seedCategories → 最后 provide('db', database)。
 *
 * `db` 服务就是 minato Database 实例本身，但它是一个「就绪信号」：driver 起来只代表
 * 连接可用，模型注册与 seed 完成要等 bootstrap 走完 —— 官方 bin 对 cordis.yml 的插件
 * 是并行装载的，下游若直接 inject minato 的 'database' 可能在建表前就开始查询。
 * 以 inject: ['db'] 表达「等 database 完全就绪」，时序即确定。
 * （minato 4.0.1 对 cordis 4.0.0-rc.9 原生兼容，无需 yarn patch。）
 *
 * 实现注记（cordis 语义）：apply 必须同步返回（cordis 以 new 调用 apply），异步链在
 * 内部 bootstrap() 接续，失败打日志并保持 'db' 不提供（下游插件不启动 = 快速暴露）。
 *
 * config（cordis.yml per-plugin，均可省略）：
 *  path: SQLite 文件（相对 cwd；env THINGS_DB > './data/app.db'）
 *  seed: 是否 seed 默认分类（默认 true，开关）
 */
import Minato from 'minato'
import type { Database } from 'minato'
import SQLiteDriver from '@minatojs/driver-sqlite'
import type { Context } from 'cordis'
import { defineModels, seedCategories } from './models'

export interface Config {
  path?: string
  seed?: boolean
}

export const name = 'core-database'

export const inject = []

// 表模型出口（tests/backup|gc 单测自建裸 cordis Context 时复用同一份建表/seed 实现）
export { defineModels, seedCategories } from './models'
export type { RefreshRevocationRow } from './models'

// minato 的 database 服务即 Database 实例；本插件以 'db' 名复提供（见文件头就绪信号说明）
declare module 'cordis' {
  interface Context {
    db: Database
  }
}

export function apply(ctx: Context, config: Config): void {
  void bootstrap(ctx, config).catch((err) => {
    ctx.logger('core-database').error(err)
  })
}

async function bootstrap(ctx: Context, config: Config): Promise<void> {
  const dbPath = config.path ?? process.env.THINGS_DB ?? './data/app.db'

  // 数据库（对齐 db-test：Minato → 驱动 → extend 建表，extend 在驱动加载后触发建表）
  await ctx.plugin(Minato)
  await ctx.plugin(SQLiteDriver, { path: dbPath })
  defineModels(ctx)
  if (config.seed !== false) await seedCategories(ctx)

  ctx.provide('db', ctx.get('database') as Database)
  ctx.logger('core-database').info('sqlite ready: %s', dbPath)
}

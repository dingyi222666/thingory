/**
 * items 插件 — items CRUD + item_events + LWW + categories（提供 items 服务）
 * + webui 物品页 entry（子插件形态，见 webui.ts）。
 *
 * 依赖（全部声明为服务注入，插件间不 import 内部实现）：
 *  - db（database）：数据面；
 *  - server（web）：路由挂载；
 *  - auth（auth）：uid（租户隔离）与门禁。
 *
 * config：无。
 */
import type { Context } from 'cordis'
import { ItemService } from './service'
import { registerItemRoutes } from './routes'
import { registerEventRoutes } from './events'

export const name = 'items'

export const inject = ['db', 'server', 'auth']

export { ItemService }

export function apply(ctx: Context): void {
  // 直接 new：Service 构造器把 provide 落在本插件自己的 fiber 上，ctx.items 随即可用
  new ItemService(ctx)
  registerItemRoutes(ctx)
  registerEventRoutes(ctx)
  ctx.logger('items').info('items routes ready')
}

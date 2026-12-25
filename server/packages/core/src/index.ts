/**
 * core 插件（logger 基础服务） — 根 logger 服务的接线员（一切皆插件的第一块拼图）。
 *
 * 职责（全部走 cordis 官方 API，本插件不实现任何日志功能）：
 *  1. provide('logger')：把 cordis 内建的 ctx.logger（LoggerService）注册为名为
 *     'logger' 的服务。这是 minato driver-sqlite（Inject('logger', false)）等声明
 *     依赖的注入门 —— 官方 cordis bin.js 的根 Context 恰好缺这一步，导致带 logger
 *     依赖的插件永远 INACTIVE、装载错误被吞成静默 exit 0（W1 spike 实测）。
 *  2. 在内建 logger 上注册 console exporter：内建 LoggerService 默认只把消息写入
 *     内存环形缓冲（不打印），这是「静默失败」的直接原因。注册 exporter 后框架与
 *     插件的所有 ctx.logger.* 输出均可见。
 *  3. 冲洗缓冲：官方 bin 的 loader 对 cordis.yml 里的插件是并行 import 的，其它插件
 *     的装载错误可能落在第 2 步之前 —— 启动时把缓冲里已积压的消息全部倒出来，
 *     保证「装载错误必须可见」是确定性的，而非看 import 竞速运气。
 *  4. process 级兜底：uncaughtException / unhandledRejection 打到 logger。
 *
 * 为什么不是 @cordisjs/logger：实测（2026-09-05，cordis 4.0.0-rc.9）——Context 构造
 * 时已把内建 LoggerService 挂为自身属性，属性访问 `ctx.logger` 恒定命中内建实例
 * （proxy get 先查 Reflect.has(target)），@cordisjs/logger 提供的 reggol 服务只能被
 * inject 拿到；而 loader/framework 的错误路径全部走 `ctx.logger.error(...)` 属性访问
 * → 仍进内建缓冲、仍然静默。且其 peer 依赖 @cordisjs/core（仅发布到 beta，无 rc.9），
 * 会往依赖树里引入第二份 core 实现。故采用本接线插件 + 官方 Logger.format 格式化。
 *
 * config：无（cordis.yml 里 config: {} 占位）。
 */
import { Logger } from 'cordis'
import type { Context } from 'cordis'
import type { Exporter, Message } from 'cordis'

export const name = 'core-logger'

export const inject = []

export function apply(ctx: Context): void {
  const native = ctx.logger

  // 1) 注入门：把内建 logger 注册为 'logger' 服务（随本插件卸载自动注销）
  ctx.reflect.provide('logger', native as never)

  // 2) console exporter（消息体用官方格式化器，含 Error 堆栈/%o/%C 等）
  const exporter: Exporter = {
    colors: 3,
    export(message: Message) {
      console.error(format(message))
    },
  }
  native.exporter(exporter)

  // 3) 冲洗此前积压在环形缓冲里的消息（loader 并行 import 的早期错误）
  const buffered = (native as unknown as { buffer: Message[] }).buffer
  for (const message of buffered.splice(0)) console.error(format(message))

  // 4) 进程级兜底
  process.on('uncaughtException', (err) => ctx.logger('app').error(err))
  process.on('unhandledRejection', (err) => ctx.logger('app').error(err))

  ctx.logger('core-logger').info('logger service ready (exporter + buffer flush installed)')
}

function format(message: Message): string {
  const levels = ['E', 'W', 'I', 'D'] as const
  const head = `${new Date(message.ts).toISOString()} [${levels[message.level] ?? '?'}] [${message.name}] `
  return head + Logger.format({ colors: 3, export: () => {} }, message)
}

/**
 * @thingory/shared — 跨插件共享的纯工具库（不属于任何插件）。
 *
 * 收编范围（包化迁移，杜绝跨包深路径 import）：
 *  - config     运行时配置 + .env 自动加载（幂等：只填未设置的 env；两种启动方式都命中）
 *  - defaults   跨插件共享常量（DEFAULT_CATEGORIES）
 *  - types      minato 行类型 + Tables 扩充 + ItemInput（REST/sync/intake 共用载荷）
 *  - validation zod 请求体校验模式
 *  - serialize  行 <-> JSON 序列化（bigint/Date 边界）
 *  - lww        Last-Writer-Wins 合并决策（纯函数）
 *  - lib/http   HTTP 路由层共享辅助（parseBody/sendError）
 *  - lib/changelog   change_log 写入/游标辅助（同步管道）
 *  - lib/mask   掩膜合成纯函数（sharp）
 *
 * 全部为无模块级副作用冲突的纯工具（唯一副作用：config.ts 的 .env 加载，幂等）；
 * 插件 bundle 以 packages:external 引用本包（运行时经 node_modules 单实例解析）。
 */
export * from './config'
export * from './defaults'
export * from './types'
export * from './validation'
export * from './serialize'
export * from './lww'
export * from './lib/http'
export * from './lib/changelog'
export * from './lib/mask'

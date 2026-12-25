/**
 * @cordisjs/client 类型垫片 — 该包把源码 .ts 当 types 发布（client/index.ts），
 * 直接引入会把 schemastery(-vue) 等未编译依赖源码整个拖进程序图，tsc 按 strict
 * 全量检查后噪音不可用。客户端代码只用了它很小一块 API 面（0.8.2 运行时实证，
 * 见 node_modules/@cordisjs/client/client/plugins/router.ts：RouterService 暴露
 * { records, currentRoute, router }，push/replace/beforeEach 挂在其 .router
 * mini-router 上），这里按该实证面手写声明，让 `tsc -p tsconfig.client.json`
 * 能严格检查我们的 client 入口——auth 的 isAuthed 裸引用、items 的
 * router.currentRoute 错位访问这类「构建期转译不报错、浏览器里炸活动栏」的
 * 问题从此在 typecheck 阶段即被拦下。
 *
 * 升级 @cordisjs/client 时需同步核对本垫片与实际 API 的差异（运行时 probe：
 * Object.keys(RouterService) = [ctx, views, cache, pages, router]）。
 */
import type { Component, Ref } from 'vue'

declare module '@cordisjs/client' {
  /** mini-router 记录（RouterService.records 元素，与 currentRoute.matched 元素同引用） */
  export interface ClientRouteRecord {
    path: string
    name?: string | symbol
    [key: string]: unknown
  }

  export interface ClientLocation {
    path: string
    fullPath?: string
    matched: ClientRouteRecord[]
    [key: string]: unknown
  }

  /** RouterService.router（mini-router，push/replace/beforeEach 所在层） */
  export interface ClientRouter {
    records: ClientRouteRecord[]
    currentRoute: Ref<ClientLocation>
    beforeEach(guard: (to: ClientLocation) => unknown): void
    push(to: string): Promise<unknown>
    replace(to: string): Promise<unknown>
    ready(): Promise<unknown>
  }

  /** RouterService（ctx.client.router）：page/slot 注册表 + mini-router 引用 */
  export interface ClientRouterService {
    page(options: {
      id?: string
      path: string
      name?: string
      order?: number
      component: Component
      icon?: unknown
      disabled?: () => boolean
    }): void
    slot(options: { type: string; component: Component; order?: number; disabled?: () => boolean }): void
    router: ClientRouter
    [key: string]: unknown
  }

  export interface ClientService {
    router: ClientRouterService
    [key: string]: unknown
  }

  export interface Context {
    client: ClientService
    [key: string]: unknown
  }

  /** 页面组件内取 mini-router（Login.vue 的 push/replace） */
  export function useRouter(): ClientRouter
  /** entry 数据面：ctx.$entry.data（WS entry:data 推送的响应式 Ref） */
  export function useRpc<T>(): Ref<T>
  export function useContext(): Context
}

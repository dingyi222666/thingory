/**
 * client typecheck 垫片 — tsc 不编译 .vue SFC（vite/@vitejs/plugin-vue 职责），
 * 这里把 *.vue 声明为任意组件模块，使 client/*.ts 入口（router.page 注册等）
 * 能被 `tsc -p tsconfig.client.json` 完整类型检查——此前 client 目录不在任何
 * tsconfig include 里，entry 里的裸引用（如 auth 的 isAuthed 未 import）只能
 * 在浏览器运行时才炸，且炸点在活动栏 disabled() 回调 → 整个 shell 侧边栏消失。
 */
declare module '*.vue' {
  import type { DefineComponent } from 'vue'
  const component: DefineComponent<Record<string, never>, Record<string, never>, unknown>
  export default component
}

declare module '*.css' {}

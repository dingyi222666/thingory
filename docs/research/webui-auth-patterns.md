# cordis/koishi webui 控制台的鉴权与多插件页面组织模式

- 日期：2026-09-05
- 范围：cordis 4.0.0-rc.9 / @cordisjs/plugin-server 1.7.0 / @cordisjs/plugin-webui 0.8.2（本地解包实证）+ koishi dashboard 生态（npm 解包 + GitHub 源码）
- 方法：npm 包 tarball 解包比对源码、GitHub raw 文件抓取、本地 node_modules 实读。全部结论附证据（URL / 包名 / 文件行号）。本地行号以本仓库 `server/node_modules` 实际安装版本为准。
- 本文档为只读研究产出，未改动任何代码。

---

## 0. 结论速览

1. **koishi 的 auth（@koishijs/plugin-auth 4.1.7）不是握手鉴权**：WS 握手对任何人开放，登录是"连上 WS 后发 `login/password` 消息 → 服务端在 `Client` 对象上记 `client.auth` → 之后每条消息/每个数据服务用 `console/intercept` 钩子按 `authority` 拦截"。token 经 **WS 消息**下发，浏览器存 localStorage（不是 cookie）。
2. **cordis 0.8.2 没有任何内置鉴权**，也没有 `console/intercept` 等价钩子。npm 上 `@cordisjs/plugin-auth` 不存在（registry 404）。**生态内的 cordis 等价物是 `@cordisjs/plugin-webui-sso` 0.2.6**（cordiverse/sso 仓库，Shigma 出品）：它干脆不走 WS 鉴权，而是**控制台页面内 fetch 同源 REST `/sso/*` + Bearer 存 localStorage**——与我们 Thingory 现在的做法同构，是最直接的官方先例。
3. **多插件页面注册惯例**（cordis 0.8.x，`@cordisjs/client` 0.8.2）：服务端 `ctx.webui.addEntry({ baseUrl, source, manifest, routes }, data?)`，客户端 `ctx.client.router.page({ path, name, icon, order, position, disabled, component })` + `icons.register('activity:<插件名>', Icon)`。**客户端 `Activity` 模型里 `authority` 字段存在但 0.8.2 没有任何东西消费它**；显隐走 `disabled()` = `ctx.bail('activity', activity) || options.disabled?.()`。
4. **WS 安全边界**：`/cordis-ws` 握手无任何校验；连上即收 `entry:init`（所有 entry 的 data + chunk 清单）、可对任意 entry 方法发 `rpc:request`、收全部 `entry:delta` 广播。技术上可以挂 `server/upgrade` 瀑布事件（@cordisjs/plugin-server 1.7.0 官方钩子，官方 plugin-server-webui 就在用）做握手 Bearer/cookie 校验，**但生态里没有任何插件这么做**——原因见 §3.3 的"bootstrap 死锁"：登录页本身就靠这条不鉴权的 WS 引导加载。
5. **推荐**：短期方案 A（现状强化，零风险，已完成大半）；若要求"未登录连控制台 shell/JS 都不可见"或将来要经 entry data 下发敏感数据，上方案 B（cookie 会话 + upgrade/静态资源门禁 + 独立静态登录页）；多用户/权限分级需求出现时才考虑方案 C（移植 koishi auth 到 cordis）。

---

## 1. Q1：Koishi 的 auth 模式，及 cordis 体系的对应物

### 1.1 @koishijs/plugin-auth 的工作机制（源码实证）

包：`@koishijs/plugin-auth@4.1.7`（npm latest；registry 元数据 `repository: github.com/koishijs/webui, directory: plugins/ogin`——目录名是历史 typo）。源码已解包至本地比对：`/tmp/webui-auth-research/koishi-auth/package/src/index.ts`；线上同文件 <https://github.com/koishijs/webui/blob/main/plugins/auth/src/index.ts>。

**登录流程（服务端，src/index.ts）**：

- 三种登录方式：`login/password`（用户名+sha256 密码，L168-173）、`login/token`（持久 token 重放，L175-182）、`login/platform`（平台账号验证码绑定，L184-205）。全部是 **console WS 消息监听器**（`ctx.console.addListener(...)`），不是 HTTP 端点。
- 登录成功 `createToken()`（L151-161）：生成 40 位随机 token，写入数据库 `token` 表（含 `expiredAt`、userAgent、地址），然后 `setAuth()` 把 `{ id, name, authority, config, expiredAt, token }` 存到**服务端 `Client` 对象的 `client.auth` 字段**，并**经 WS 下发**：
  ```js
  client.send({ type: 'data', body: { key: 'user', value: { ...auth, bindings, tokens } } })   // L143
  ```
  **不是 cookie**，是 WS `data` 消息。

**客户端（plugins/auth/client/）**：

- `utils.ts`：`export const shared = useStorage<SharedConfig>('auth', 2, ...)` —— token 持久化在 **localStorage**（`useStorage` 是 @koishijs/client 的 localStorage 封装）。
- `index.ts` L22-24：启动时若有持久化 token，自动 `send('login/token', id, token)` 重放登录——即"页面间共享登录态"靠 localStorage + 开机重放，而非 cookie/session。
- 路由守卫：`router.beforeEach`（client/index.ts L26-38）检查 `route.meta.activity.authority` 与全局 `store.user`，未登录跳 `/login`、权限不足报错。
- 菜单显隐：`ctx.on('activity', (data) => data.authority > 0 && (!store.user || store.user.authority < data.authority))`（L25-27）——客户端监听 `activity` bail 事件，让不满足权限的页面从活动栏消失。

**权限等级（authority）执行点（服务端，src/index.ts L223-228）**：

```ts
ctx.on('console/intercept', async (client, listener) => {
  if (!listener.authority) return false        // 未声明 authority 的监听器不拦
  if (!client.auth) return true                // 未登录 → 拦
  if (client.auth.expiredAt <= Date.now()) return true
  if (client.auth.authority < listener.authority) return true
})
```

`console/intercept` 在框架层（`packages/console/src/client.ts`，koishijs/webui）被消费于两处：
1. 每条入站 WS 消息：`if (await this.ctx.serial('console/intercept', this, listener)) return this.send({ ..., error: 'unauthorized' })`；
2. 每个数据服务（`DataService`，`options.authority`）推送前：被拦截则推 `value: null`。

即 **koishi 的模型 = 握手开放 + 连接后消息级/数据级权限门**。内置 admin 账号 authority=5（src/index.ts L123-133）；token 默认一周过期（`authTokenExpire: Time.week`，L303）。

### 1.2 cordis 0.8.2 体系里的对应物

- **`@cordisjs/plugin-auth` 不存在**：`GET https://registry.npmjs.org/@cordisjs/plugin-auth` → 404（2026-09-05 实测）。npm 搜 "cordis auth" 亦无 authority 型 auth 插件。
- **实际等价物：`@cordisjs/plugin-webui-sso@0.2.6`**（"SSO login / register / account management for the Cordis webui console"，peerDependencies `@cordisjs/plugin-webui: ^0.8.2`）。配套三件套：
  - `@cordisjs/plugin-sso@0.2.3`（core：用户/身份/会话表 + Provider 抽象，credentials/oauth/totp/webauthn 等）；
  - `@cordisjs/plugin-sso-server@0.2.2`（把登录做成 **REST**：`POST /sso/sessions/:provider`、`GET /sso/me`、`DELETE /sso/sessions`，Bearer 由 `authorization` 头解析）；
  - `@cordisjs/plugin-webui-sso@0.2.6`（控制台 `/sso` 页面）。
  仓库：<https://github.com/cordiverse/sso>（packages/core、packages/server、packages/webui-sso）。
- **关键差异**：webui-sso **没有做 authority/页面拦截**——它就是一个登录+账号页（`/sso` 页内 `store.user ? <User> : <Login>`，client/index.vue），登录态存 `localStorage['cordis:webui-sso:token']`（client/store.ts `TOKEN_KEY`），后续全部走 REST `fetch(..., { headers: { authorization: Bearer ... } })`（client/store.ts `request()`）。**它与 Thingory 现状（管理页自带登录、Bearer 存 localStorage、401 跳登录）是同一模式**——说明在 cordis 生态里，这就是被接受的做法。
- cordis 客户端（@cordisjs/client 0.8.2）**继承了 koishi 的 authority 数据结构但无人消费**：`Activity.Options` 含 `authority?: number`，`Activity.setup()` 里 `this.authority ??= 0`（本地实证：`server/node_modules/@cordisjs/plugin-webui/dist/client-DlZX3-GF.js`，压缩后仍可辨识 `this.authority??=0`；源码 <https://github.com/cordiverse/webui/blob/main/packages/client/client/plugins/router.ts>）。全 dist 包 `authority` 仅此 1 处，无 auth 服务、无 store.user、无 intercept。**0.8.2 里页面显隐唯一可用开关是 `disabled()` = `ctx.bail('activity', this) || options.disabled?.()`**（同 bundle 可辨识；shell 里活动栏渲染前 `Object.values(pages).filter(([,x]) => !x.disabled())`，`dist/index-CQhQ4Hu8.js`）。
- 社区佐证（koishi 侧）："公网部署前请先启用 Auth 插件"（koishi-plugin-leak-alert 0.2.0 的 npm 描述）、koishi-plugin-better-auth 0.0.6（"基于 @koishijs/plugin-auth，新增批量会话管理、登录限流…适用于公网部署的 Koishi 控制台"）——生态共识是 koishi 控制台裸奔是常态、装 auth 插件是自选加固。官方文档站（koishi.chat）auth 页面在本次研究环境不可达（404/网络失败），以上全部以源码为证。

---

## 2. Q2：多插件页面注册惯例（一插件一页面）

### 2.1 服务端：`ctx.webui.addEntry()`

官方惯例（cordiverse/webui 仓库各 webui 插件 + cordiverse/sso 一致）：

```ts
const entry = ctx.webui.addEntry<Data>({
  baseUrl: import.meta.url,          // 恒为 import.meta.url
  source: '../client/index.ts',      // dev 入口（devMode 才用）
  manifest: '../dist/manifest.json', // prod 构建产物清单
  routes: ['/server/routes', '/server/requests'],  // SPA 回退白名单（未知路径返回 shell）
}, { /* 初始 data，可选 */ })         // data 经 WS 广播给所有客户端，可含方法（rpc 调用）
```

- 证据 1（官方 server 监控插件，含 entry data + `clear()` 方法 + `entry.mutate()` 增量广播）：<https://github.com/cordiverse/webui/blob/main/plugins/server-webui/src/index.ts>（`export const inject = ['server', 'timer', 'webui']`；`addEntry<Data>(..., { listening, host, port, routes, requests, requestLimit, async clear() {...} })`）。
- 证据 2（webui-sso，纯列表数据 + `entry.mutate()`）：`packages/webui-sso/src/index.ts`，`routes: ['/sso']`。
- 本仓对照：`server/src/plugins/webui/admin.js` 同构（addEntry + routes 白名单 + modulePath 显式）。
- 机制根源（本地 0.8.2 实证）：`server/node_modules/@cordisjs/plugin-webui/lib/base/index.js` L234-236 `addEntry()` → `Entry`；L16-19 连接即发 `entry:init`（含每个 entry 的 `toJSON()`，其中带 `data`）；L169 `entry:delta` 广播。

### 2.2 客户端：`ctx.client.router.page()` + icons

```ts
import { icons } from '@cordisjs/client'

icons.register('activity:server', IconServer)        // 图标：'activity:<插件短名>' 命名空间

export default (ctx: Context) => {
  ctx.client.router.page({
    path: '/server/routes',
    name: 'Routes',            // 页面标题：纯字符串或 MaybeRefOrGetter<string>
    icon: 'activity:server',   // 缺省 'activity:default'
    order: 540,                // 排序（官方值参考：home=1000, settings=-100, server 系 535/540, webui-sso 账号页 -110）
    position: 'top',           // 'top' | 'bottom'（bottom 放账号/设置类，webui-sso 用 bottom）
    disabled: () => boolean,   // 返回 true 则活动栏隐藏（显隐钩子，见下）
    // authority: number,       // 0.8.2 存在此字段但无消费者（见 §1.2）
    component: Routes,
  })
}
```

- 证据：`packages/client/client/plugins/router.ts`（`page(options: Activity.Options)` → `new Activity(...)` → `addRoute({ path, name, component, meta: { activity } })`）；官方用例 `plugins/server-webui/client/index.ts`（整文件即 icons.register + 两个 page）；webui-sso `client/index.ts`（`path:'/sso', name:'账号', icon:'activity:webui-sso', position:'bottom', order:-110`）。
- **i18n**：cordis 0.8.x 客户端**没有内置 i18n 框架**——shell 自带页面名是硬编码中文（`name:"欢迎"`、`name:"用户设置"`，`dist/index-CQhQ4Hu8.js` 可辨识），官方插件用英文/中文纯字符串。`name` 接受 getter，想 i18n 就自己包一层响应式。**不要期待 koishi 的 i18n 体系**。
- 客户端入口形态：entry 的 default 导出被当作 cordis 客户端插件 `apply(ctx)`（本仓 admin-web/client/index.ts 已如此）；webui-sso 客户端入口是 `export default async (ctx) => {...}`。

### 2.3 页面间共享登录态

- **同一 entry 内**（Thingory 现状、webui-sso 同款）：模块级响应式 store（webui-sso `client/store.ts`：`export const store = reactive<SsoStore>({ token, user, ready })`，token 进 localStorage）——所有页面 import 同一模块，天然共享。
- **跨 entry**：0.8.2 **没有官方共享机制**（各 entry 独立模块图，只共享 vendor 依赖）。koishi 时代的解法是服务端 `DataService`（'user'）按客户端推送 + 客户端全局 `store.user`；cordis 0.8.2 的 entry data 是**无客户端概念的一对多广播**（`broadcast()` 无过滤，base/index.js L253-258），不能承载 per-client 登录态。结论：登录态留在自己的 entry 里（localStorage + 模块 store）即可，这也是 webui-sso 的选择。

---

## 3. Q3：ws hub 的安全边界

### 3.1 现状：`/cordis-ws` 握手零校验，连上即全量

本地 0.8.2 实证（`server/node_modules/@cordisjs/plugin-webui/`）：

- `lib/index.js` L119-122：`this.ctx.server.ws(this.config.apiPath, async (req, next) => { const socket = await next(); this.accept(socket); })` —— **handler 不看 req.headers，无条件 accept**。
- `lib/base/index.js` L10-19：`new Client(...)` 构造即 `send({ type: 'entry:init', body: { entries: 全部 entry 的 toJSON()（含 data）, version } })`。
- L30-38：入站消息直接查 `listeners[type]` 调用，**无鉴权、无拦截钩子**（koishi 的 `console/intercept` 在 cordis 中不存在）。
- L203-217：内置 `rpc:request` 监听器可调用**任意 entry 的任意 data 方法**，无权限检查。
- L253-258：`broadcast()` 发给所有客户端，无过滤。
- 客户端侧（`dist/index-CQhQ4Hu8.js`）：`qr(He, () => new WebSocket(e.replace(/^http/,"ws")))` —— **裸连，不带 token**。dist 全文无 login/authority/sec-websocket-protocol。
- 静态资源：`lib/index.js` L152-235 `serveAssets()` 是 `GET {/*path}` catch-all，无鉴权；SPA 回退 L220-233。

即：**任何能访问端口的人**都可以 (a) 拿到 shell/全部 entry 的 JS chunk，(b) 连 WS 收 entry 元数据与 data、听全部 delta，(c) 调用 entry 方法。今天 Thingory 的唯一 entry（thingory-admin）**没传 data、没注册方法**（admin.js 只传 files），所以 (b)(c) 暂无敏感面——这是现状安全的根本原因，值得写成约定。

### 3.2 握手挂校验的技术可行性（hooks 存在且官方在用）

`@cordisjs/plugin-server` 1.7.0（本地 `lib/index.js`）：

- L380-383：`this._http.on("upgrade", async (_req, socket, head) => { const req = new Request(_req); ... await this.ctx.waterfall(this, "server/upgrade", req, async () => { /* 路由匹配+handleUpgrade */ }) })` —— **`server/upgrade` 是瀑布事件，监听器签名 `(req, next)`，先于所有 ws 路由匹配执行**。
- `Request`（L55-80）暴露 `headers`（WHATWG Headers，可 `req.headers.get('authorization')`）和原始 `_req`（可 `req._req.socket` 写回 HTTP 响应/destroy）。
- waterfall 语义（`cordis/lib/index.js` L327-337）：监听器不调 `next()` 就不会进入默认升级逻辑。注意：**只不调 next() 会让 raw socket 悬挂**，正确拒绝姿势是自行写 `HTTP/1.1 401` 后 `req._req.socket.destroy()`，或抛错（plugin-server 会 `logger.error` + destroy socket，L412-418 的 handle 错误路径）。
- ws 路由 handler 内也可拦：`route.handle(matched, accept)` 里不调用 `accept` 即拒绝（L418-421 会 warn + destroy）。但 webui 已自己注册了 `/cordis-ws` 路由，第三方插件更干净的位置就是 `server/upgrade`。
- **官方使用先例**：`@cordisjs/plugin-server-webui` 的 `ctx.on('server/upgrade', async (req, next) => { ...观察/记录...; await next(); ... })`（<https://github.com/cordiverse/webui/blob/main/plugins/server-webui/src/index.ts>，含失败路径 status=500 rethrow）——证明该钩子可用，但它只做观测，**生态内没有任何插件在握手上做鉴权**（koishi 官方 console 同样不拦握手：`this.layer = ctx.server.ws(config.apiPath, (socket, request) => this.accept(socket, request))`，<https://github.com/koishijs/webui/blob/main/plugins/console/src/node/index.ts>；`accept` 后才可能有 auth）。
- 服务端 `addListener` 消息有无身份概念：cordis 0.8.2 **无**（listener 以 `Client` 为 `this` 被调用，base/index.js L37，但 Client 只有随机 `id`，无 user 字段，无携带身份的入站机制）；koishi **有**（`client.auth` 由 auth 插件挂上，框架不感知）。

### 3.3 为什么生态不在握手鉴权：bootstrap 死锁

浏览器 `new WebSocket(url)` **无法设置 Authorization 头**（浏览器 API 限制），可选的只有 cookie（同源自动携带）或 URL query/子协议。更根本的：**webui 控制台的自举依赖这条不鉴权的 WS**——shell 挂载后立刻连 WS 等 `entry:init`，登录页（本仓 Login.vue、webui-sso 的 /sso、koishi 的 /login）本身都是 entry 的一部分。若握手要求"先有 token"，未登录浏览器拿不到 `entry:init` → 登录页 chunk 加载不了 → 永远无法登录。要打破死锁只能：token 放 URL（泄漏进日志/历史）、或登录页独立于 entry 体系（见方案 B）。koishi auth 选择绕开握手、在消息层做门，正与此相关。

---

## 4. Q4：webui 控制台 + 自有 REST 共存的真实案例

1. **`@cordisjs/plugin-webui-sso` + `@cordisjs/plugin-sso-server`**（cordiverse/sso，Shigma/koishi 作者）——**最直接先例**：控制台 `/sso` 页面内 `fetch('/sso/me'|'/sso/sessions/...', { authorization: Bearer })`，token 存 `localStorage['cordis:webui-sso:token']`，401 即清 token（client/store.ts `request()`/`refresh()`）；REST 路由挂在 `ctx.server.get/post/delete('/sso/...')`（packages/server/src/index.ts），Bearer 解析 `req.headers.get('authorization')` 模式（`extractToken(req)`）。证据：<https://github.com/cordiverse/sso/tree/main/packages/webui-sso>、<https://github.com/cordiverse/sso/tree/main/packages/server>。
2. **`@cordisjs/plugin-server-webui`**（cordiverse/webui 官方）——"一个插件=一个页面"标板：服务端 `ctx.webui.addEntry(..., data)` 走 WS 通道推送路由/请求统计 + `clear()` 方法（rpc），客户端两个 page；同时演示 `server/upgrade`/`server/request` 观测钩子。证据：<https://github.com/cordiverse/webui/tree/main/plugins/server-webui>。
3. **`@tsqurt/dsh-plugin-studio@0.1.3-alpha`**（第三方，DSH/cordis 插件生态，npm 可装）——控制台页面内 `fetch("/studio-rpc", ...)` 调插件自己注册的 HTTP 端点（其宿主侧注册 `POST /studio-rpc` + `/studio-diag2.json`，解包实证 `/tmp/webui-auth-research/dsh-studio/package/src/host/65-diag-http.js`、`src/build.js` L105-107、L278 注释）。**注意：其 HTTP 端点同样无鉴权**——第三方生态里"webui 页 + 裸 REST"是普遍形态，登录保护普遍缺席，进一步说明 Thingory 自带登录页属于生态先进行列。
4. （反面/背景）koishi 第三方管理类插件（如 koishi-plugin-sleep-manage 等）几乎全走 console WS 监听器而非 REST；"公网部署先装 auth"是社区常识（koishi-plugin-leak-alert 的包描述即此警告）。

---

## 5. 结论：Thingory 控制台登录保护的候选方案

前提事实：数据面（/api/v1）已 Bearer 保护；WS 面（/cordis-ws）与静态面（shell + admin chunk）当前只暴露"界面代码 + entry 元数据"，不含业务数据（thingory-admin 未传 data/方法）。

### 方案 A：现状强化——客户端守卫 + "WS 面保持无敏感数据" 约定

- 做法：保留并夯实现有 router.beforeEach 守卫与 401 登出；用 `disabled: () => !isAuthed()`（或客户端 `ctx.on('activity', a => !isAuthed() && a.path !== '/login')`）让未登录时活动栏只剩登录页；把"thingory-admin entry 永不携带敏感 data/方法"写成约定（admin.js 注释已有部分说明）。
- 生态先例：**webui-sso 完全同款**（登录页是 entry、守卫在客户端、数据走 Bearer REST）；koishi auth 的客户端半（beforeEach + activity 显隐）亦然。
- 成本：≈0（现已在做，补显隐 + 文档约定即可）。
- 安全边界：纯 UI 层。业务数据安全由 Bearer REST 独立保证；shell/管理页 JS 代码、entry 元数据对未登录者可见；WS 面以后一旦有人往 entry 塞 data 就会破防（靠约定而非机制）。

### 方案 B：服务端全门禁——cookie 会话 + `server/upgrade`/静态资源门 + 独立静态登录页

- 做法：新增一个小 cordis 插件：登录改由**独立静态页**（webui 之外的普通 HTML，挂在 `/api/v1` 同一 server 下，如 `/login.html`）调既有 `/api/v1/auth/login`，成功后除 Bearer 外另发 **HttpOnly cookie**；插件监听 `server/upgrade`，对 `/cordis-ws` 校验 cookie，失败写 401 + destroy；并包住 webui 的 catch-all 静态路由（`server.use`/前置中间件）放行 `/login.html` 与 auth API、其余要求 cookie。
- 生态先例：**无直接先例**（生态无人拦握手；拦握手的钩子 `server/upgrade` 是官方公开 API 且有官方使用）。cookie+独立登录页是通用自托管实践（常见形态是外挂 nginx basic auth，社区默认建议）。
- 成本：中。新增插件 + 登录页改造 + cookie 下发/清理；需处理 logout、token 过期与 Bearer 双轨一致性。
- 安全边界：最强。未登录者看不到任何控制台 HTML/JS/WS（连管理页代码都不可见），WS 元数据/rpc 面一并关闭；HttpOnly cookie 兼顾 XSS 面。浏览器 WS 自动带 cookie，无需改 webui 客户端。

### 方案 C：移植 koishi auth 模式到 cordis（消息级 mini-auth）

- 做法：保持握手开放（与 koishi 官方一致）；在插件里包装 `ctx.webui.listeners`：注册 `thingory:auth/login` 监听器校验凭据并把 `client.auth` 挂到 Client（listener 以 Client 为 `this`，base/index.js L37）；覆写 `rpc:request` 与自有监听器为"无 `client.auth` 即拒绝"；客户端登录页改走 WS 登录、token 存 localStorage 并开机重放（koishi 的 login/token 模式）。
- 生态先例：模式先例 = koishi auth（官方）；实现位置是 cordis 私有扩展（0.8.2 无 intercept 钩子，`listeners` 是可变普通对象，覆写可行但属非公开契约，升级 webui 需回归）。
- 成本：中偏高（双端 + 会话存储 + 测试）。
- 安全边界：WS 消息级（与 koishi 官方产品同级）；握手、entry 元数据、静态资源仍公开；`broadcast()` 仍无法按客户端过滤——**entry data 的 per-client 隔离在 0.8.2 做不到**（koishi 靠 DataService.get(forced, client) per-client 取数，cordis entry data 无客户端概念），这是该方案在 cordis 下的硬上限。

### 推荐

- **主线：方案 A**。Thingory 的实际安全边界在 Bearer REST，A 把 UI 面收敛到位且与生态惯例（webui-sso）完全同构，风险与维护成本趋近于零。把 §3.1 的结论落成两条仓库约定：(1) thingory-admin entry 永不携带敏感 data/方法；(2) 新增 webui 页面沿用 `addEntry + router.page + disabled 守卫` 模板。
- **触发条件成立时升级到方案 B**：需要"控制台本体（HTML/JS/WS）对未登录不可见"，或任何敏感数据计划经 webui entry data/rpc 下发。B 是唯一能真正关闭 §3.1 全部三面的方案，且不破坏 webui 自举（登录页独立于 entry）。
- 方案 C 仅在出现多用户/authority 分级需求、且接受"与 koishi 官方产品同级（握手仍开放）"的边界时考虑；在 cordis 0.8.2 下其广播无法按人过滤，不建议为单管理员自托管场景引入。

---

## 附：证据清单

**本地文件（/Users/dingyi/projects/kotlin_projects/thingory/server/）**

| 证据 | 位置 |
|---|---|
| webui WS 路由无鉴权、serveAssets catch-all、Config(apiPath 默认 /api) | `node_modules/@cordisjs/plugin-webui/lib/index.js` L119-122, L152-235, L440-455 |
| Client 构造即发 entry:init（含 data）、listeners 无拦截、rpc:request 无鉴权、broadcast 无过滤 | `node_modules/@cordisjs/plugin-webui/lib/base/index.js` L10-38, L196-258（rpc L203-217，accept L225-233，broadcast L253-258） |
| upgrade → `server/upgrade` 瀑布（先于 ws 路由）；Request.headers/_req；handle 错误 destroy；`ws()` 注册 | `node_modules/@cordisjs/plugin-server/lib/index.js` L380-424, L55-80, L483-485 |
| 客户端 Activity.authority 存在（`this.authority??=0`）但无消费者；`disabled()`=bail('activity')；shell 过滤 `!x.disabled()`；`new WebSocket(endpoint)` 裸连；shell 内置页 "欢迎/用户设置" | `node_modules/@cordisjs/plugin-webui/dist/client-DlZX3-GF.js`、`dist/index-CQhQ4Hu8.js`（grep `authority`/`activity`/`WebSocket`） |
| waterfall 实现（middleware 链，不调 next 即短路） | `node_modules/cordis/lib/index.js` L327-337 |
| Thingory 现状：entry 注册、守卫、Bearer localStorage | `src/plugins/webui/admin.js`、`admin-web/client/index.ts`、`admin-web/client/auth.ts`、`admin-web/client/api.ts` |

**npm 包（registry 实测 + tarball 解包 /tmp/webui-auth-research/）**

| 包 | 结论 | 证据 |
|---|---|---|
| @koishijs/plugin-auth 4.1.7 | 登录=WS 消息；token WS 下发；client.auth；console/intercept 按 authority | 解包 `koishi-auth/package/src/index.ts`（L168-205 登录，L135-161 token/setAuth，L223-228 intercept）；repo github.com/koishijs/webui |
| @cordisjs/plugin-auth | **不存在（404）** | GET registry.npmjs.org/@cordisjs/plugin-auth |
| @cordisjs/plugin-webui-sso 0.2.6 / @cordisjs/plugin-sso 0.2.3 / @cordisjs/plugin-sso-server 0.2.2 | cordis 控制台鉴权等价物：REST+Bearer+localStorage 登录页 | github.com/cordiverse/sso（packages/webui-sso/client/store.ts、client/index.vue、packages/server/src/index.ts） |
| @cordisjs/plugin-server-webui 0.5.0 | 官方 addEntry+page 模板；server/upgrade 观测先例 | github.com/cordiverse/webui → plugins/server-webui/{src,client}/index.ts |
| @tsqurt/dsh-plugin-studio 0.1.3-alpha | 第三方 webui 页 + 自有 HTTP 端点（且无鉴权） | 解包 `dsh-studio/package/src/host/65-diag-http.js`、`src/build.js` |
| koishi-plugin-better-auth 0.0.6 / koishi-plugin-leak-alert 0.2.0 | 社区共识：公网部署需 auth 加固 | npm 搜索结果描述 |

**GitHub 源码（raw 抓取）**

- <https://github.com/koishijs/webui/blob/main/plugins/auth/src/index.ts>（intercept、createToken、setAuth）
- <https://github.com/koishijs/webui/blob/main/plugins/auth/client/index.ts>（beforeEach 守卫、activity 显隐、login/token 重放）
- <https://github.com/koishijs/webui/blob/main/plugins/auth/client/utils.ts>（useStorage('auth') = localStorage）
- <https://github.com/koishijs/webui/blob/main/packages/console/src/client.ts>（intercept 消费点：消息 + 数据服务）
- <https://github.com/koishijs/webui/blob/main/packages/console/src/service.ts>（DataService.Options.authority）
- <https://github.com/koishijs/webui/blob/main/plugins/console/src/node/index.ts>（koishi 官方 console 同样不拦握手）
- <https://github.com/cordiverse/webui/blob/main/packages/client/client/plugins/router.ts>（page()/Activity/authority 字段）
- <https://github.com/cordiverse/webui/blob/main/packages/client/client/plugins/rpc.ts>（rpc:request 客户端侧）
- <https://github.com/cordiverse/sso/tree/main/packages/webui-sso>（client/index.ts、store.ts、index.vue）

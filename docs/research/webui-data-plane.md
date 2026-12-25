# cordis webui 原生数据面研究 — 把管理台从「页面内 fetch REST」迁到「webui 原生通道」

> 研究日期：2026-09-05。对象：`@cordisjs/plugin-webui` 0.8.2（npm latest）+ `@cordisjs/client` 0.8.2 + `@cordisjs/muon` 0.2.2 + `@cordisjs/plugin-server` 1.7.0，全部为**本机解包实包源码实证**（`/tmp/cordis-research/{webui,client,muon,server,kconsole}`，npm pack 下载）；Koishi 对照取 `@koishijs/console` 5.30.11 实包与 koishijs/webui（main）`plugins/auth` 源码；cordis 参照插件取 cordiverse/webui（main）`plugins/notifier`、`plugins/logger-webui`、`plugins/loader-webui`。
> 本文只做研究，不改任何代码。文件:行号均指上述解包包内路径，Thingory 本仓文件以 `server/` 相对路径标注。

---

## 0. 结论速览

1. **webui 原生数据面 = 三条通道**：`entry:data`（服务端可变状态，`entry:delta` 增量推送，客户端拿到的是 Vue 响应式 Ref）；**entry data 顶层函数 = RPC 方法**（客户端同名词用 → WS `rpc:request`/`rpc:response`，Promise 语义）；**自定义 WS 事件**（`ctx.webui.broadcast(type, body)` → 客户端 `ctx.on(type, cb)`；或定向 `client.send`）。
2. **整个数据面 0.8.2 没有任何鉴权钩子**：未登录者连上 `/cordis-ws` 即收到全部 entry data 快照与后续增量；任何顶层函数可被任意连接调用；WS upgrade 路径不经过 Thingory 的 `authGate`（只扫 `/api/v1/`）。Koishi 的 `console/intercept` 钩子、per-client entry data、listener authority 在 cordis webui 中**均不存在**。
3. **迁移可行但要按敏感度切分**：统计卡/备份列表等「服务端真相的只读视图」适合 `entry:data` 推送；管理动作适合 RPC（自带 token 首参校验）；二进制/文件/多端共享契约（blobs、export/import、sync、AI、auth）**必须留 REST**。
4. 主要坑：`modulePath` 必须显式（已做，勿删）；`mutate` 中给键赋函数会把客户端已注入的 RPC 方法打成 `undefined`；循环引用/bigint 会让 `JSON.stringify` 在广播链路上直接抛异常；断线重连 = 整页 reload。

---

## 1. 机制全景（实证）

### 1.1 服务端（@cordisjs/plugin-webui 0.8.2）

- `NodeWebUI` 以 `@Inject("server")` 复用 plugin-server 的 HTTP 实例（`lib/index.js:72`），在 `[Service.init]` 里挂 WS 端点：`ctx.server.ws(config.apiPath, async (req, next) => { const socket = await next(); this.accept(socket) })`（`lib/index.js:119-122`）。Thingory 的 `cordis.yml` 已把 `apiPath` 定为 `/cordis-ws`、`uiPath` 定为 `''`。
- catch-all 静态/shell 路由 `GET {/*path}` **先 `next()` 再兜底**（`lib/index.js:152-235`），SPA 回退 200/404 由 `matchPath()`（shell 路径 + 各 entry 的 `files.routes`）决定（`lib/index.js:231`、`lib/base/index.js:242-252`）。
- `ctx.webui.addEntry(files, data?)`（`lib/base/index.js:234-236`）→ `new Entry(ctx, files, data)`：
  - `initialize()`：解析 manifest、推导模块路径，成功后注册进 `webui.entries[id]` 并 `_broadcast()`（`lib/base/index.js:83-101`）。
  - `mutate(fn)`：`observe(this.data, fn)`（muon 代理捕获变更）→ `state.dump(mutation)` → `broadcast("entry:delta", { id, ...delta })`（`lib/base/index.js:162-170`）。这是**服务端向浏览器推送增量的唯一官方入口**。
  - `toJSON()`：`{ files, entryId, data: this.data, cursor: state.snapshot(), methods: extractMethods(this.data) }`（`lib/base/index.js:171-183`）。`data` **整个对象**随 `entry:init` 下发；函数成员经 `JSON.stringify` 自然丢弃，只以 `methods: string[]` 名单形式下发。
- 每个新 WS 连接构造 `Client`，构造器**立即**推送全量快照：`entry:init = { entries: mapValues(webui.entries, e => e.toJSON()), version }`（`lib/base/index.js:11-20`）。晚接入者拿全量，不做差量补发（不依赖此前 delta 历史）。
- `rpc:request` 内置监听（`lib/base/index.js:203-217`）：

```js
const { sn, entryId, method, args } = body;
const entry = this.ctx.webui.entries[entryId];
const fn = entry?.data?.[method];
if (typeof fn !== "function") return this.send({ type: "rpc:response", body: { sn, ok: false, message: `no such method: ${entryId}.${method}` } });
try {
  const value = await Reflect.apply(fn, entry, args);          // this === Entry 实例！
  this.send({ type: "rpc:response", body: { sn, ok: true, value } });
} catch (e) {
  this.send({ type: "rpc:response", body: { sn, ok: false, message: e?.message ?? String(e) } });
}
```

  要点：**`this` 绑定为 Entry 实例**（可通过 `this.ctx`、`this.data` 访问注册时上下文，但**拿不到发起调用的 Client**）；错误只回传 `message` 字符串；参数 `args` 原样来自客户端 JSON。
- `broadcast(type, body)` 发给 `webui.clients` 里**全部**连接，无逐连接过滤（`lib/base/index.js:253-258`）；`accept()` 时 emit `webui/connection` 事件、close 时再 emit（`lib/base/index.js:225-233`）。自定义消息按 `listeners[type]` 派发且 `this = Client`（`lib/base/index.js:30-38`），`listeners` 是公开 Dict，`ping/pong` 就是内置样例（`lib/base/index.js:200-202`）。

### 1.2 传输与序列化

- 所有帧都是 `JSON.stringify({ type, body })` 文本帧（`lib/base/index.js:27-29`）。
- `@cordisjs/muon` 0.2.2：`trackable(v)` 仅认 `Array` 与 plain object（`lib/index.js:11-13`）——`Date/Map/Set/TypedArray/Buffer/类实例` 不被跟踪，任何触及都会整值 `replace`（功能可用，无细粒度增量）；字符串命中 `startsWith` 前缀优化时走 `APPEND`（`lib/index.js:310-314`）；数组 `push` 记为 `APPEND`、`shift/splice/sort/...` 触发整体失效替换（`lib/index.js:83-91, 192-210`）。Delta 操作集 = `SET/APPEND/TRUNCATE/DELETE/BATCH`（`lib/index.js:718-759`），客户端 `load + apply` 原位改写（`lib/index.js:374-436`）。
- plugin-server 1.7.0 的 WS 为 `new WebSocketServer({ noServer: true })`，**未配 maxPayload**（`lib/index.js:379`），`ws` 默认 100 MiB/帧——大 payload 不会被拒，但序列化阻塞事件循环的风险自担。upgrade 路径只走 `server/upgrade` waterfall 事件（`lib/index.js:382+`），**不经过任何 HTTP 中间件**。

### 1.3 浏览器端（@cordisjs/client 0.8.2，npm 包内含 TS 源码）

- 入口装配：`connect()` 建立 WS，任何消息 `ctx.emit(data.type, data.body)`（`client/data.ts:37-44`）——**服务端 `webui.broadcast` 的自定义事件在这里天然变成 cordis 事件**；心跳 ping/超时断开（`client/data.ts:13-25`）；断线 1s 后重连，**成功即 `location.reload()`**（`client/data.ts:27-35`）。
- `entry:init` 处理（`client/plugins/loader.ts:163-247`）：版本不一致 → `window.location.reload()`（166-168）；为每个 entry 建 `LoadState{ data: ref(data), state: DeltaState, fibers, done }`（199-207）；**`injectMethods(ctx, key, $entry.data.value, methods)` 把 methods 名单里的每个名字注入为数据对象上的非枚举属性**，值为 `(...args) => ctx.client.rpc.call(entryRandomId, name, args)`（68-83）；随后 `ctx.extend({ $entry })` 并对每个 chunk URL 动态 `import`，`jsLoader` 执行 `ctx.plugin(unwrapExports(exports), ctx.$entry.data)`（25-27）——**入口插件的第二参数（config）就是包着 entry data 的 Vue Ref**。官方 `@cordisjs/plugin-logger-webui` 的签名即铁证：`export function apply(ctx: Context, data: Ref<Data>)`（cordiverse/webui main，plugins/logger-webui/client/index.ts）。
- `entry:delta` 处理（`client/plugins/loader.ts:151-161`）：`state.load(delta)` → `apply(entry.data.value, mutation)` 原位改写（经 Vue reactive 代理，触发响应式更新）；**根替换**（delta path 为空且 kind=replace）时重新 `injectMethods`（156-160）。
- RPC 客户端（`client/plugins/rpc.ts`）：`call()` 无 socket 直接 reject `'socket not connected'`（37-39）；`rpc:response` 按 `sn` 配对，`ok` → resolve(value)，否则 **reject `new Error(body.message)`**（20-26）；**socket 断开时 reject 所有在途请求**（29-34）。
- 组件侧官方取数 API：`useRpc<T>(): Ref<T>` 即 `ctx.$entry.data`（`client/context.ts:34-36`）；页面插件/组件均可拿到同一个响应式 Ref。

### 1.4 官方参照实现（cordiverse/webui main）

- `plugins/notifier/src/index.ts`（通知服务，标准「推送 + RPC」范本）：
  - `ctx.webui.addEntry({ baseUrl, source, manifest }, { notifiers: [], async button(id) { return self.actions[id]?.() } })`——顶层 `button` 函数即 RPC 方法，闭包引用 service；
  - 推送：`this.entry?.mutate((d) => { d.notifiers = this.store.map(...) })`；
  - 自定义事件：`message()` 里 `ctx.get('console').broadcast('notifier/message', options)`（注：该写法依赖 `console` 服务别名，cordis 0.8.2 的 WebUI 服务名是 `webui`，**等价官方通道应为 `ctx.webui.broadcast(type, body)`**，客户端 `ctx.on(type, cb)` 收）。
- `plugins/loader-webui/client/index.ts`：Manager 服务大量 `await this.data.value.createConfig({...})` / `updateConfig` / `removeConfig`——**对象字面量参数、await 返回值**的 RPC 调用实态。
- 仓库**无 docs/ 与 examples/**（GitHub API 实证，root 仅 packages/plugins/tests 等），`tests/` 只有 vitest 的 element-plus mock（tests/setup-client.ts）。

---

## 2. 问题 a：data 里放函数后，浏览器端怎么调用？

**形态**。服务端 `addEntry(files, { foo: 1, async doThing(x) {...} })` 下发后，客户端入口插件签名是：

```ts
export default function apply(ctx: Context, data: Ref<AdminData>) {
  data.value.foo            // 响应式数据（entry:init 全量 + entry:delta 增量）
  await data.value.doThing(x)   // 注入的 RPC 闭包 → WS rpc:request → Promise
}
// Vue 组件内等价：const data = useRpc<AdminData>(); data.value.doThing(...)
```

**调用语义**：

| 维度 | 行为 | 证据 |
|---|---|---|
| 同步/异步 | 调用立即返回 Promise；`rpc.call` 发 `{type:'rpc:request', body:{sn, entryId, method, args}}`，按 `sn` 配对 resolve/reject | rpc.ts:37-48, 20-26 |
| 错误传播 | 服务端方法 throw → `{sn, ok:false, message}` → 客户端 `reject(new Error(message))`。**只有 message 字符串**，无 error code/cause/stack | lib/base/index.js:214-216; rpc.ts:24-25 |
| `this` 绑定 | 方法内 `this` = Entry 实例（`this.ctx` 可达注册插件上下文；`this.data` 是数据对象本体）。**拿不到调用方 Client** | lib/base/index.js:212 |
| 方法范围 | **仅 data 顶层**函数（`extractMethods` 只扫 `Object.keys(data)`）；嵌套对象的函数不会被注入也不会被调用 | lib/base/index.js:46-49 |
| 断线 | socket 未连 → 立即 reject `'socket not connected'`；连接断开 → 在途全部 reject `'socket disconnected'` | rpc.ts:37-39, 29-34 |
| 版本切换 | 服务端 webui 版本变化 → 客户端直接 `location.reload()` | loader.ts:166-168 |

**参数/返回值序列化限制**（全线 `JSON.stringify`，无二进制通道）：

- ✅ 可传：JSON 安全值（对象/数组/字符串/数值/bool/null）。`undefined` 返回值 → 帧中省略 `v`/`value` → 客户端 resolve `undefined`（可接受）。
- ⚠️ `Buffer` 返回会变成 `{type:'Buffer', data:[...]}`（放大 ~5 倍且不是真二进制）；`Uint8Array` 变成数字键对象。**二进制一律别走 RPC**。
- ❌ `bigint` → `JSON.stringify` 直接 TypeError；**循环引用** → 同样 TypeError（在 `broadcast`/`send` 链路上抛，见风险 4.3）。
- ⚠️ `Date` 会被 stringify 成 ISO 字符串（客户端拿到的是 string 不是 Date）；`Map/Set/RegExp` 退化成 `{}`。
- ⚠️ 大小：无协议层限制（ws 默认 100 MiB/帧），但整帧 JSON 序列化在 Node 主线程上执行，**实用上限建议数十 KB**；大列表用分页/游标。
- ❌ **嵌套函数成员**：`JSON.stringify` 丢弃后客户端拿到 `undefined`；若经 `mutate` 写入函数值，delta 的 `v` 被丢弃 → 客户端 `apply` 把该键替换为 `undefined`，且 `methods` 名单不重算 → **可能把顶层已注入方法打成 undefined**（见 4.3-2）。函数只能在 `addEntry` 时一次性放顶层。

---

## 3. 问题 b：鉴权钩子与「登录后才能用」

### 3.1 实证：0.8.2 数据面全程无鉴权

1. `Client` 构造器无条件发送全量 `entry:init`（含所有 entry 的 `data`）（`lib/base/index.js:11-20`）；此后每次 `mutate` 的 `entry:delta` 同样全员广播（`lib/base/index.js:162-170, 253-258`）。**未登录者打开控制台就能拿到全部 entry data**。
2. `rpc:request` 只查 `entries[entryId].data[method]` 存在即执行，无任何身份检查（`lib/base/index.js:203-217`），且 `this` 不含调用方信息。
3. WS upgrade 路径只触发 `server/upgrade` waterfall（plugin-server `lib/index.js:382+`），**不执行 HTTP 中间件**——Thingory 的 `authGate`（`server/src/plugins/core-auth/routes.ts:31-48`，仅拦 `/api/v1/*`）对 `/cordis-ws` 完全不生效。无 Origin/Referer 校验（浏览器外任意程序可连，浏览器内跨源页面也能连）。
4. 客户端 `Activity.Options.authority?: number` 字段存在但**没有任何执行点**（仅 `??= 0`，`client/plugins/router.ts:226, 251`）——Koishi 遗产的字段壳。

### 3.2 Koishi 对照（标注「cordis 已有 / Koishi 才有 / 不存在」）

| 能力 | Koishi console 5.30.11 | cordis webui 0.8.2 |
|---|---|---|
| listener 权限钩子 | `addListener(event, callback, options)`；收包时 `ctx.serial('console/intercept', client, listener)` 命中即回 `{error:'unauthorized'}` | **不存在**（listeners 是裸 Dict，无 options、无拦截点） |
| 数据推送过滤 | `broadcast` 对每个 client 过 `console/intercept`；DataService 刷新同样逐服务拦截（拦截则发 `value:null`） | **不存在**（`broadcast` 纯全员） |
| per-client entry data | `Entry.data` 可以是**函数** `data?.(client)`，按连接算数据 | **不存在**（`data` 是静态对象，全员同份） |
| 官方登录插件 | `@koishijs/plugin-auth`：`client.auth` 会话态 + `login/password`/`login/token` listener + token 表 + `console/intercept` 校验 authority | **不存在**（npm 无 `@cordisjs/plugin-auth`，webui 仓库亦无 auth 插件） |
| 自定义事件 | `console.broadcast(type, body)` | **已有**：`ctx.webui.broadcast(type, body)` → 客户端 `ctx.on(type)`；定向推送可用 `Object.values(ctx.webui.clients)` + `client.send({type, body})`（均为公开字段/方法） |
| 连接事件 | `console/connection`（带 `client.request` 即握手 HTTP 请求） | **已有**：`ctx.on('webui/connection')`，但 Client 上**没有** request/headers（Koishi 的 auth 在握手期建会话，cordis 无此原料） |

### 3.3 「登录后才能用」在 cordis 0.8.2 下的标准做法

官方没有标准做法；Koishi 的做法（握手期 cookie/token → `client.auth` → intercept）在 cordis 缺 `client.request` 与 intercept 两个前提，无法平移。**可行做法按工程量排序**：

- **方案 A（推荐，零侵入、纯公开 API）——「空白 data + token 首参 RPC」**：entry data 初始只放非敏感占位（`{ stats: null, backups: [] }`），不放任何秘密；每个管理方法首参收 access token，服务端用既有 `ctx.auth.verify()` 校验（与 `authGate` 同一语义，`core-auth/routes.ts:37-44`），失败 `throw new Error('unauthorized')`（客户端识别 message 前缀→登出）。数据「拉取」也走鉴权 RPC（如 `loadAdminData(token)` 返回统计+备份），而非塞进共享 data。实时推送若需敏感值，配合方案 B 的定向 send，或接受「全员可收统计」（单用户自托管场景下统计卡敏感度低）。
- **方案 B（进阶，公共扩展面）——per-client 会话 + 定向推送**：利用自定义 listener `this = Client` 的保证（`lib/base/index.js:30-38`）注册 `ctx.webui.listeners['thingory/login']`，验证后把标志挂在 `client._thingoryAuthed`，并用 `client.send({type:'thingory/stats', body})` 定向推送；再**包装** `ctx.webui.listeners['rpc:request']`（先验 `this._thingoryAuthed` 再调原逻辑，原逻辑可复用内置实现）。依赖 `listeners`/`clients`/`send` 这些公开但非「文档化扩展点」的字段，升级需回归（风险 4.6）。
- **方案 C（不推荐）——upgrade 层拦截**：`server/upgrade` listener 里检查 token 后再 `next()`。问题：拒绝路径拿不到 raw socket（`webui.accept` 前的 `Request` 无裸 socket 句柄），listener 抛错会变成 upgrade 处理器上的未处理 rejection（plugin-server 无 try/catch 包裹 waterfall，`lib/index.js:382-426`），有进程崩溃风险。

---

## 4. 问题 d：0.8.2 风险清单

1. **无鉴权（最高优先）**：见 3.1。数据快照全员可见 + RPC 裸奔 + `/cordis-ws` 绕过 authGate。任何迁移必须先按 3.3-A 落鉴权约定，否则等于把 `/api/v1` 门禁拆了。
2. **`modulePath` 推导坑（已踩过，回归项）**：`_resolvePath` 从 baseUrl 逐级向上找带 `name` 的 package.json 推导（`lib/base/index.js:136-161`）；本仓结构会推出带 `../` 的路径，浏览器归一化后绕过 `/-/v1/modules/` 网关拿到未改写导入的原始文件。`server/src/plugins/webui/admin.js:37` 已显式 `modulePath: 'thingory-admin'`——**勿删**；产物 URL 形如 `{uiPath}/-/v1/modules/{modulePath}/{chunk}`（`lib/index.js:141`），由 catch-all 里 `-v1/modules/` 分支服务并改写 `vue`/`@cordisjs/client` 裸导入到 `/-/vendors/*`（`lib/index.js:169-195, 242-262`）。
3. **DeltaState/JSON 边界**：
   - 函数只能放 data 顶层且只在 `addEntry` 时放；**`mutate` 里给任何键赋函数值 → JSON 丢 `v` → 客户端 replace 成 `undefined`，方法永久失效**（根替换才会重新注入，loader.ts:156-160）。
   - 循环引用/bigint → `JSON.stringify` throw：`Client` 构造器 send、`_broadcast`、`mutate` 的广播路径均无 try/catch 保护（`lib/base/index.js:19, 27-29, 109-116, 169`），一次坏数据足以让 `entry:init` 广播中断/accept 抛错。服务端写入 data 的值必须过「JSON 安全」审计。
   - `Date/Map/Set/TypedArray` 不可跟踪（muon `trackable`，`lib/index.js:11-13`）→ 触碰即整值替换；日期一律存 ISO 字符串。
   - 数组用 `push` 有 `APPEND` 增量；`splice/sort/reverse` 等触发**整个数组 replace**（muon `lib/index.js:83-91`）——日志/列表类数据只 append，排序在客户端做。
4. **RPC 语义弱契约**：错误只传 `message` 字符串（业务错误码需自行编码进 message）；`this = Entry` 不是 ctx/data（要 ctx 用 `this.ctx`，方法间调用别用 `this.xxx`，用闭包）；args 是客户端构造的纯 JSON，方法体内必须自行校验（复用 `server/src/validation.ts` 思路）。
5. **断线语义**：重连成功即 `location.reload()`（client/data.ts:31）——页面状态全丢（可接受，但不要往 WS 会话里放不可重建状态）；`call()` 在 socket 未就绪时立即 reject，页面需处理「启动早期调用失败」。
6. **版本锁定与扩展面**：0.8.2 = npm latest；peer 锁 `@cordisjs/client` 0.8.2、`cordis ^4.0.0-rc.6`。`shellPaths` 默认 `['/', '/settings{/*name}']`（`lib/base/index.js:241`），Thingory 的 SPA 回退全靠 `admin.js` 的 `routes` 数组——**新增页面路由必须同步更新**，否则深链接 404（`lib/index.js:231`）。方案 B 依赖 `listeners` Dict 覆写，属非文档化扩展面，升级 0.9.x 需重点回归。
7. **客户端构建约束**：入口产物仅外部化 `vue` 与 `@cordisjs/client`（`server/admin-web/client/index.ts:9-10` 注释），页面代码只能 import 这两个包（`useRpc`/`Context` 等），其余依赖会被内联进 chunk。

---

## 5. 问题 c：Thingory 管理台迁移方案

### 5.1 现状与目标形态

现状（`server/admin-web/client/api.ts`）：页面 onMounted 后 fetch `/api/v1/*` + Bearer；401 统一登出（api.ts:78-82）；`beforeEach` 未登录回 `/login`（index.ts:28-30）。数据单向拉取，无推送。

目标（文字架构图）：

```
浏览器 admin-web SPA（Vue3, cordis webui 客户端）
│
├─ 鉴权面（不变）：POST /api/v1/auth/login|refresh → token 存 localStorage（auth.ts）
│    └─ RPC 层鉴权：每个管理 RPC 首参 token → ctx.auth.verify（同 authGate 语义）
│
├─ webui 原生通道（WS /cordis-ws）
│    ├─ entry:data（useRpc() 响应式只读视图）
│    │     stats: {items,events,blobs,backups} | null   ← entry:delta 实时推送
│    │     backups: BackupInfo[]                        ← 备份/GC 后 mutate
│    ├─ RPC 方法（data 顶层函数，首参 token）
│    │     loadAdminData(token) → {stats, backups}      // 登录后首拉
│    │     runBackup(token) / runGcBlobs(token, dryRun) // 长任务，无 HTTP 超时问题
│    └─ 自定义事件（可选）：'thingory/admin:changed' → 客户端触发局部刷新
│
├─ REST 面（保留）：blobs PUT/GET、sync push/pull、export zip 下载、import zip 上传、
│    ai intake/parse-receipt（图片字节 + x-thingory-* 头）、auth、categories、items CRUD
│
服务端
├─ src/plugins/webui/admin.js：addEntry(files, data) 增加 data（占位 + 方法集）；
│    方法体内不复制业务逻辑，转调既有 core 函数（backup/core.ts、backup/gc.ts、db 查询）
├─ 新增推送触发（小插件或 admin.js 内 effect）：
│    items/sync 写入 change_log 处（items/routes.ts:109、sync/index.ts 逐条 LWW 后）、
│    backup/gc 完成处 → entry.mutate(d => { d.stats = ...; d.backups = ... })
│    + 低频定时兜底（如 60s）对齐
└─ REST 门禁 authGate 不动；/cordis-ws 依赖 RPC 层鉴权（3.3-A）
```

### 5.2 数据面分派表

| 数据/操作 | 去向 | 理由 |
|---|---|---|
| 仪表盘统计卡（`admin/stats`） | **entry:data 推送**（初始 `null`，鉴权 RPC 首拉 + mutate 推送） | 读多写少、变更可推送、单值小；`GET /api/v1/admin/stats`（backup/routes.ts:62-75）可退役为内部函数 |
| 备份列表（`admin/backups`） | **entry:data 推送**（同上） | 列表小、备份/GC 后变；`mutate` 全量替换数组即可（列表短，无需 append 优化） |
| 立即备份 / GC（`admin/backup`、`admin/gc-blobs`） | **RPC 方法**（token 首参） | 长任务不受 HTTP 客户端超时影响；结果可直接 mutate 回推（备份完成后列表自动刷新） |
| 登录/refresh | **留 REST** | refresh 轮换黑名单语义在 REST 层固化；token 属浏览器凭据，不宜进 WS 帧（会随日志/调试面板泄露） |
| items CRUD / 事件 | **留 REST（本期不迁）** | 多端（手机 sync）共享同一 LWW/幂等契约；管理台只是其中一个客户端 |
| sync push/pull | **留 REST** | 游标分页 + 批量 + 客户端 SDK 既有契约 |
| blobs 上传/下载 | **留 REST** | 二进制、可流式/Range，WS 全 JSON 无二进制通道 |
| export zip / import zip/CSV | **留 REST** | 附件下载（content-disposition）与 `req.bytes()` 上传；zip 可达数十 MB |
| AI intake / parse-receipt | **留 REST** | 图片字节 + `x-thingory-ai-key/model` 自定义头 |
| categories | **留 REST** | 公开豁免路径、极低频 |

### 5.3 分步迁移清单（每步可独立交付、可回滚）

1. **服务端 admin.js 注入 data**：`addEntry(files, { stats: null, backups: [], loadAdminData: async (token) => {...}, runBackup: async (token) => {...}, runGcBlobs: async (token, dryRun) => {...} })`。方法体闭包引用 `ctx`（勿依赖 `this`），鉴权统一走小工具 `ensureAdmin(ctx, token)`（`ctx.auth.verify` + `typ === 'access'`，失败 `throw new Error('unauthorized')`）；业务逻辑转调 `listBackups/runBackup/runBlobGc` 与 stats 查询（从 backup/routes.ts 抽取为可复用函数或直接调用）。routes 数组不动。
2. **客户端接入**：`admin-web/client` 中新增 `useRpc<AdminData>()` 消费层。Login 成功 / 已登录挂载后调 `loadAdminData(getToken())`；Dashboard.vue 的 `onMounted(getStats)` 改读 `data.value.stats`；捕获 RPC Error，message 前缀 `unauthorized` → 复用 `setUnauthorizedHandler` 路径登出。Backup.vue 的 runBackup/runGcBlobs 改走 RPC（保留按钮 loading 语义）。
3. **REST 退役（管理台侧）**：删除页面内 `getStats/getBackups/runBackup/runGcBlobs` 调用（api.ts 中函数保留一个版本期，便于回滚）；`/api/v1/admin/*` 四条路由**保留**（对外契约/脚本可能在用），在 DECISIONS 记录「管理台已不依赖」。
4. **实时推送**：新增小插件（如 `src/plugins/webui/admin-push.js`，inject `['webui']`）：
   - 事件点：items 增删（items/routes.ts create/delete、events.ts）、sync push 合并处、backup/gc 完成处 → 调 `entry.mutate(...)` 刷新 stats/backups；
   - 兜底：`setInterval` 60s mutate 一次 stats（防遗漏触发点）；
   - 注意 mutate 中**只写纯数据键**，绝不写函数键（风险 4.3）。
5. **（可选加固）敏感推送定向化**：按 3.3-B 为 ws 客户端加 `thingory/login` 会话，stats 推送改为只发给已认证 client（`clients` 遍历 + `client.send`）；先不做，单用户自托管下 stats 泄露面可接受。
6. **回归**：既有 REST smoke（49 项）不动全绿；补 webui 通道 e2e：(a) 未登录连 `/cordis-ws` 能拿到 `entry:init` 但 `stats=null` 且 RPC 带 `unauthorized`；(b) 登录后 loadAdminData/runBackup 正常；(c) 手机 sync 一条物品后仪表盘自动变化；(d) 新增 4 页深链接 SPA 回退 200。

---

## 6. 明确的「不建议迁移项」

1. **任何二进制/大文件**：blobs、export zip、import zip、AI 图片。WS 通道是纯 JSON 文本帧，无分块/流式/Range 语义；RPC 传 Buffer 是伪需求（序列化成 `{type:'Buffer',...}`）。留 REST 是唯一正解。
2. **auth login/refresh**：refresh 轮换黑名单（`refresh_revocations`）、未来 HttpOnly cookie 化、以及「凭据不进 WS 帧」的卫生原则。管理台继续走 REST 登录，token 只作为 RPC 首参做**校验**用途。
3. **items/sync 全套**：LWW、tombstone、change_log 游标是手机端与管理台共享的契约（`shared/contract`、sync 插件），管理台单方面改通道会造成两套写路径。管理台对 items 的诉求（只读浏览）可二期用「entry:data 只读快照推送」满足，但写操作永远走 REST。
4. **把敏感常量放进 entry data**：即使有鉴权 RPC，data 快照本身对任意连接可见（3.1）——任何密钥、内部路径、用户清单都不允许出现在 `addEntry` 的 data 初始值里。
5. **Koishi 式 authority/intercept 的自行复刻**（大规模包装 `rpc:request` + 自建 permission 表）：0.8.x 仍在 0.x，扩展面未冻结；单用户自托管不值得背这个兼容负债。方案 B 只做「已登录/未登录」一比特的会话位即可。

## 7. 证据索引（速查）

- 服务端 entry/rpc/broadcast：`@cordisjs/plugin-webui@0.8.2` `lib/base/index.js:11-20, 46-49, 83-101, 136-161, 162-170, 171-183, 200-217, 225-236, 253-258`；HTTP 集成与静态改写：`lib/index.js:72, 119-122, 141, 152-235, 231, 242-262, 440-455`。
- 客户端：`@cordisjs/client@0.8.2` `client/data.ts:13-44`；`client/plugins/loader.ts:25-27, 68-83, 151-161, 163-247`；`client/plugins/rpc.ts:20-48`；`client/context.ts:34-36`；`client/index.ts:145-150`；`client/plugins/router.ts:226, 251`（authority 未实现）。
- muon：`@cordisjs/muon@0.2.2` `lib/index.js:11-13, 83-91, 192-210, 310-314, 374-436, 718-759, 770-775`。
- Koishi 对照：`@koishijs/console@5.30.11` `lib/index.mjs`（Client.receive 的 `console/intercept`→`unauthorized`、`refresh()` 逐服务拦截、`addListener(event, callback, options)`、`broadcast` 逐客户端拦截、`Console.get` 的 `data?.(client)`）；auth 插件 https://github.com/koishijs/webui/blob/main/plugins/auth/src/index.ts（`client.auth`、`login/password`、`createToken/setAuth`）。
- cordis 参照：https://github.com/cordiverse/webui/tree/main/plugins/notifier（addEntry+button RPC、refresh/mutate）、plugins/logger-webui/client/index.ts（`apply(ctx, data: Ref<Data>)`）、plugins/loader-webui/client/index.ts（`this.data.value.createConfig(...)` RPC 用法）。
- plugin-server：`@cordisjs/plugin-server@1.7.0` `lib/index.js:379`（noServer WSS，无 maxPayload）、upgrade waterfall 无中间件（382-426）。
- Thingory 现状：`server/cordis.yml`（uiPath ''/apiPath /cordis-ws）、`server/src/plugins/webui/admin.js`（modulePath 已显式）、`server/admin-web/client/{api,auth,index}.ts`、`server/src/plugins/core-auth/routes.ts:31-48`（authGate 只扫 /api/v1）、`server/src/plugins/backup/routes.ts:35-75`、`server/src/plugins/export/routes.ts:21-60`、`server/src/plugins/ai/{routes.ts:26-33, intake.ts:175-200}`、`server/src/plugins/sync/index.ts:121-238`（change_log 触发点）。

# Thingory 服务端 W1 Spike 报告（cordis 4 + minato）

> 状态注记（2026-09-04）：本 spike 已演进为 W1 真实服务端，见 [README-W1.md](./README-W1.md)；下文为 spike 期记录，`yarn db:test` 仍保留并可用。

日期：2026-09-04 ｜ 环境：macOS arm64 ｜ Node v24.18.0 ｜ yarn 4.18.0（Berry，nodeLinker=node-modules）

## 结论（TL;DR）

**GO：采用 cordis 4 + @cordisjs/plugin-server + minato 4 + @minatojs/driver-sqlite。**
四步验收全部 PASS，**无需 drizzle 备选，无需 yarn patch**。存在 3 个集成坑（均可一行代码解决，见「坑与解法」），不构成阻断。

| # | 验收项 | 结果 |
|---|--------|------|
| 1 | cordis 4 + plugin-server 当普通 HTTP 服务（4 项能力） | **PASS** |
| 2 | minato 建表/CRUD/自增 rev/事务 | **PASS** |
| 3 | patch 脆弱度评估 | **PASS（无需 patch）** |
| 4 | fallback 触发条件 | **未触发** |

版本清单（均为任务指定版本，实际锁定见 package.json / yarn.lock）：
`cordis@4.0.0-rc.9`、`@cordisjs/plugin-server@1.7.0`、`minato@4.0.1`、`@minatojs/driver-sqlite@5.0.3`、`tsx@4.23.13`、`typescript@7.0.2`、dev 辅助 `@cordisjs/plugin-loader@1.0.0-rc.6`、`@cordisjs/plugin-include@1.0.5`（cordis CLI 必需）。

---

## 验收 1：cordis 4 + @cordisjs/plugin-server 作为普通 HTTP 服务 —— PASS

代码：`src/index.ts`（`yarn dev` = `tsx src/index.ts`，监听 127.0.0.1:8787，`SPIKE_TOKEN=spike-secret-42`）。

plugin-server 是**无 koa 依赖**的自实现 HTTP 层（依赖仅 `path-to-regexp@8` / `ws` / `accepts` / `schemastery`），API 为 fetch 风格：中间件签名 `(req, res, next)`，`req.json()/req.headers.get()/req.params`，`res.status/res.json()/res.bytes()`；全局中间件 `ctx.server.use()`（先于路由分发执行），路由 `ctx.server.get/post/...`。脱离 Koishi 语境作为普通 HTTP 框架成立。

### (a) GET /healthz → 200 {"ok":true}

```
$ curl -i http://127.0.0.1:8787/healthz
HTTP/1.1 200 OK
Content-Type: application/json
{"ok":true}
```

### (b) POST /api/v1/echo → 解析 JSON body 并原样返回

```
$ curl -s -X POST .../api/v1/echo -H 'Content-Type: application/json' \
    -H 'Authorization: Bearer spike-secret-42' \
    -d '{"hello":"物志","n":1,"nested":{"ok":true},"arr":[1,2,3]}'
{"hello":"物志","n":1,"nested":{"ok":true},"arr":[1,2,3]}
```
服务端日志：`[echo] received: { hello: '物志', n: 1, nested: { ok: true }, arr: [ 1, 2, 3 ] }`

### (c) 静态文件服务 public/test.html

```
$ curl -i http://127.0.0.1:8787/test.html        # 200, Content-Type: text/html; charset=utf-8, 正文完整返回
$ curl -o /dev/null -w "%{http_code} %{content_type}" http://127.0.0.1:8787/static/test.html
200 text/html; charset=utf-8
```
实现：`/test.html` 直达路由 + `/static/*path` 通配路由（path-to-regexp v8 命名通配符），读 `public/`，带 MIME 映射与路径穿越防护。

### (d) 鉴权中间件：/api/v1/* 校验 Bearer TOKEN，无/错 token → 401

```
$ curl -s -o /dev/null -w "%{http_code}" -X POST .../api/v1/echo -d '{"x":1}'                          # 无 token
401
$ curl -s -o /dev/null -w "%{http_code}" -X POST .../api/v1/echo -H 'Authorization: Bearer wrong-token' -d '{"x":1}'
401
$ curl -s -X POST .../api/v1/echo -d '{"secret":"should-not-parse"}'   # 401 且不进入 handler
{"error":"unauthorized"}
$ curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1:8787/api/v1/anything   # 未注册的 /api/v1/* 路由也先过中间件
401
$ curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1:8787/healthz           # 非 /api/v1/ 路径不受影响
200
```
服务端日志：
```
[auth] rejected POST /api/v1/echo authorization = null
[auth] rejected POST /api/v1/echo authorization = Bearer wrong-token
[auth] rejected GET /api/v1/anything authorization = null
```
实现：`ctx.server.use()` 全局中间件按 `req.path.startsWith('/api/v1/')` 门禁（亦可改为每路由组合中间件）。

---

## 验收 2：minato 4.0.1 + @minatojs/driver-sqlite 5.0.3 —— PASS

代码：`src/db-test.ts`（`yarn db:test`）。以 cordis Context 装载：`ctx.plugin(Minato)` + `ctx.plugin(SQLiteDriver, { path: './data/spike.db' })`（需引导，见「坑与解法」#1/#2）。

建表：`items(uuid string(36) PK, name, price float, updated_at timestamp)`、`change_log(rev integer autoInc PK, entity, uuid, op)`。

```
[1] drivers registered: 1
[2] tables defined: items(uuid PK), change_log(rev autoInc PK)
[3] insert #1: uuid=cd532dc9-… name=item-1 price=10.5 -> change_log rev=1
[3] insert #2: uuid=706db57f-… name=item-2 price=21   -> change_log rev=2
[3] insert #3: uuid=e9a3be02-… name=item-3 price=31.5 -> change_log rev=3
[4] query all: 3 rows
[5] update items[…].price -> 199.5 (updated_at type = [object Date]), change_log rev=4
[6] remove items[…] -> remaining 2 rows, change_log rev=5
[7] change_log revs: 1, 2, 3, 4, 5
[8] transaction COMMIT: row visible after transact = true
[9] transaction ROLLBACK triggered: boom: force rollback
[9] after rollback, row exists = false（期望 false）
[10] final items count = 3（期望 3：原 3 条 - 删 1 + 事务提交 1）
```

**自增 rev 表现：每次写入（insert/update/delete 各写一条 change_log）rev 严格 +1（1→5），无需业务侧维护。**

**事务表现：minato 原生 `db.transact(cb)`（别名 `withTransaction`）直接可用，底层是驱动级事务**——driver-sqlite 5.0.3 有真实 `BEGIN TRANSACTION` / `COMMIT` / `ROLLBACK` 实现（基于 Node 24 内置 `node:sqlite`，**零原生编译**）。回调内抛错 → 整体回滚（第 9 步验证：回滚后行不存在）；正常返回 → 提交可见（第 8 步）。注意 transact 不支持嵌套（源码显式抛 "nested transactions are not supported"）。

其他观察：`timestamp` 字段写入 `Date`、读回也是 `Date` 对象；`db.get/set/remove/create` API 与 Koishi 习惯一致。

---

## 验收 3：patch 脆弱度评估 —— 无需 patch

1. **peerDependencies 覆盖验证**（semver 实测）：
   - `minato@4.0.1` peer `cordis: ^4.0.0-rc.3` → `satisfies('4.0.0-rc.9', '^4.0.0-rc.3') === true`
   - `@cordisjs/plugin-server@1.7.0` peer `cordis: ^4.0.0-rc.6` → `satisfies('4.0.0-rc.9', '^4.0.0-rc.6') === true`
   - `@minatojs/driver-sqlite@5.0.3` peer `cordis: ^4.0.0-rc.3, minato: ^4.0.1` → 均满足
   - `yarn add` 全程 **0 条 peer 依赖警告**（无 YN0059/YN0062）。
2. **未执行任何 yarn patch，diff = 0 行。**
3. **升级风险**：
   - 这些包全部锁定在 `4.0.0` 语义版本 tuple 内，cordis 后续升到 `4.0.0` 正式版或更高 rc，现有 peer 范围继续满足（`satisfies('4.0.0', '^4.0.0-rc.3') === true`），不会因 peer 失配而碎裂。
   - 真正的风险不在 peer，而在**生态仍在 RC 期**：cordis/bin 依赖的 `@cordisjs/plugin-loader` 未声明为 cordis 的 dependency（需自装，1.0.0-rc.6）；`@cordisjs/logger` 最新稳定 0.3.3 还是 v3 时代产物（运行时 import `@cordisjs/core`，与 cordis@4 不兼容，alpha.5 才对齐 4.0.0-alpha）——说明周边包版本错位是主要脆弱点，且全部可通过显式 pin 版本规避，不需要 patch 本体。
   - 风险缓解：lockfile 固定 + 升级时跑 `yarn db:test` + curl 冒烟（本仓库已内置）。

---

## 验收 4：fallback —— 未触发

两步主方案均硬性通过，未启用 drizzle-orm + better-sqlite3 备选。（附带发现：driver-sqlite 5.x 改用 Node 内置 `node:sqlite`，比 better-sqlite3 少一个原生编译依赖，备选方案相对收益进一步降低。）

---

## 坑与解法（重要）

1. **裸 cordis Context 不注册 `logger` 服务，而 driver-sqlite 声明 `Inject('logger', false)`**
   症状：`ctx.plugin(SQLiteDriver)` 后 fiber 永远停在 PENDING（无报错、无输出，`ctx.database` 为 undefined）。
   原因：cordis 4 的注入解析走 reflect registry，而根 Context 的 `ctx.logger` 是构造时直接赋值、不走 `provide`；`inject = { model: null, logger: false }` 中任何键在 registry 解析不到都会使 fiber epoch 停在 INACTIVE。
   解法（一行，加载驱动前执行）：`ctx.reflect.provide('logger', ctx.logger as never)`。
2. **driver-sqlite 用 `new URL(path, ctx.baseUrl)` 解析数据库路径**
   症状：`TypeError: Invalid URL`。裸 Context 的 `ctx.baseUrl` 为 undefined。
   解法（对齐 cordis CLI bin.js 的做法）：`ctx.baseUrl = pathToFileURL(process.cwd()).href + '/'`；此后配置相对路径 `./data/spike.db` 即可。
3. **`cordis` CLI（bin.js）忽略命令行参数，且依赖未声明**
   `cordis src/index.ts` 中的路径参数无效——bin.js 固定加载 `cordis.yml`（数组 wire 格式，如 `- name: ./src/index.ts\n  config: {}`）；且 bin.js `import '@cordisjs/plugin-loader'` 未列在 cordis 的 dependencies 里，需手动 `yarn add -D @cordisjs/plugin-loader @cordisjs/plugin-include`。配置好后 `yarn start`（= `cordis`）实测可启动并通过 healthz。
   所以 package.json scripts 为 `"start": "cordis"`（非 `"cordis src/index.ts"`），**spike 以 `yarn dev`（tsx）为准**。
4. **cordis 4 的 `ctx.plugin()` 返回 thenable**：必须 `await ctx.plugin(...)`，否则服务未就绪（`ctx.model`/`ctx.server` 为 undefined）。
5. **中间件类型签名是 fetch 风格**：`next` 返回 `globalThis.Response | void`，handler 应在 `res` 上直接赋值并返回 `void`（返回插件自己的 Response 对象会 TS 报错）。
6. **空数据 `create` 的边角**：`db.create('user', {})`（全字段默认）在 driver-sqlite 生成含 `*` 的非法 SQL 报 `near "*": syntax error`；带字段写入正常。业务上总是显式写字段即可绕开（已记录，不值得因此 patch）。
7. `@cordisjs/plugin-server` 无 koa 依赖，处理函数签名与 koishi 文档中 koa 风格 `(ctx, next)` 的记忆不同，编写前以 `lib/index.d.ts` / `lib/body.d.ts` 为准。

## 复现

```bash
cd server
yarn install
yarn typecheck            # tsc --noEmit，0 error
yarn db:test              # 验收 2 全部输出（可重复，自动重建库）
SPIKE_TOKEN=spike-secret-42 yarn dev &   # 验收 1：curl /healthz /api/v1/echo /test.html /static/*
SPIKE_TOKEN=spike-secret-42 yarn start   # 验收 1 的 cordis CLI 启动方式（需 cordis.yml）
```

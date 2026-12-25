# Thingory Server — W1

cordis 4 + @cordisjs/plugin-server + minato 4 (@minatojs/driver-sqlite) 实现的真实服务端。
spike 报告见 [SPIKE.md](./SPIKE.md)，根 README 不在本目录。

## 运行

```bash
cd server
yarn install        # yarn 4.18, nodeLinker=node-modules
yarn dev            # tsx 启动，默认 127.0.0.1:8787（开发期以本命令为准）
yarn typecheck      # tsc --noEmit
yarn test           # node:test 单测（token / LWW）
yarn db:test        # spike 数据库验证脚本（可重复，自动重建 data/spike.db）
yarn smoke          # bash+curl 端到端冒烟（起独立实例 :8799，干净库 data/smoke.db）
```

> 注：`yarn start`（cordis CLI + cordis.yml）在本机出现 bin.js 静默退出（exit 0，不加载条目）的
> 现象，与业务代码无关（`tsx src/index.ts` 与直接 import 均正常服务）；开发/部署以 `yarn dev` 为准。

环境变量（均有默认值）：`PORT`(8787)、`HOST`(127.0.0.1)、`THINGORY_SECRET`(dev-secret)、
`THINGS_DB`(./data/app.db)、`THINGS_DATA`(./data，blobs 落 `{THINGS_DATA}/blobs/`)。

## 结构

```
src/
  index.ts          cordis 引导（provide logger + baseUrl，spike 实测必需）+ 鉴权中间件 + 挂路由
  config.ts         env 配置
  schema.ts         minato 建表 + 默认分类 seed
  types.ts          表行类型 + minato Tables 扩充
  lww.ts            LWW 合并决策（纯函数，可单测）
  serialize.ts      Date/bigint <-> JSON 边界转换
  validation.ts     zod 请求体校验
  auth/tokens.ts    HMAC-SHA256 自签 token（纯函数，可单测）
  auth/passwords.ts scrypt 密码哈希（node:crypto）
  routes/           auth / items / sync / blobs / misc + helpers(事务写 change_log)
tests/              node:test 单测
scripts/smoke.sh    端到端冒烟
data/               gitignore，运行时数据库与 blobs
```

## API（/api/v1 前缀；除 auth/* 与 /api/v1/categories 外均需 `Authorization: Bearer <token>`）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | /auth/register `{email,password}` | 201 `{user:{id,email},token,refreshToken}`；重复 409 |
| POST | /auth/login | 200 同上；密码错 401 |
| POST | /auth/refresh `{refreshToken}` | 换新 token 对 |
| GET | /items?since=\<rev\> | `{items,cursor}`（不含软删；cursor=change_log max(rev)） |
| POST | /items | 201；uuid 缺省服务端生成 uuid v4 |
| GET | /items/:uuid | 200 / 404（软删视同不存在） |
| PUT | /items/:uuid | LWW：`updatedAt` 严格更新才接受，否则 409 `{error:'stale_update',server}` |
| DELETE | /items/:uuid | 软删（deletedAt+墓碑），幂等 200 |
| POST | /sync/push `{changes:[{entity,op,data}]}` | 逐条 LWW → `{results:[{uuid,accepted,reason?,serverRev}]}` |
| GET | /sync/pull?since=\<rev\>&limit=500 | `{changes:[{rev,entity,uuid,op,data}],cursor}`（按 rev 升序） |
| POST | /blobs/check `{hashes:[sha256]}` | `{missing:[...]}`（秒传探测） |
| PUT | /blobs/:hash | raw body；sha256 不符 400；→ `{hash,size}` |
| GET | /blobs/:hash | 原始字节（Content-Type 取自 blobs_meta） |
| GET | /categories | 公开；启动时空则 seed 数码/服饰/家居/户外/其他 |
| GET | /healthz | `{"ok":true}` |
| GET | /readyz | DB ping → `{ok,db}` |

### curl 示例

```bash
BASE=http://127.0.0.1:8787
# 注册拿 token
TOKEN=$(curl -s -X POST $BASE/api/v1/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"a@b.dev","password":"secret-123"}' | node -pe 'JSON.parse(require("fs").readFileSync(0,"utf8")).token')

# 建条目
curl -s -X POST $BASE/api/v1/items -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"name":"机械键盘","categoryId":1,"purchasePrice":39900,"currency":"CNY","purchaseAt":1790000000000}'

# 增量拉取
curl -s "$BASE/api/v1/sync/pull?since=0&limit=500" -H "Authorization: Bearer $TOKEN"

# blobs 秒传三步
HASH=$(printf 'hello' | shasum -a 256 | awk '{print $1}')
curl -s -X POST $BASE/api/v1/blobs/check -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d "{\"hashes\":[\"$HASH\"]}"
curl -s -X PUT $BASE/api/v1/blobs/$HASH -H "Authorization: Bearer $TOKEN" --data-binary 'hello'
curl -s $BASE/api/v1/blobs/$HASH -H "Authorization: Bearer $TOKEN"
```

## 设计要点 / 取舍

- **token**：`base64url(payload).hmacHex`，payload `{sub,email,typ,iat,exp}`；HMAC-SHA256 + timingSafeEqual；access 2h / refresh 30d。未引入 jose/jwt 库。
- **密码**：scrypt（keylen 64）+ 16B 随机盐，`timingSafeEqual` 校验。
- **LWW**：`src/lww.ts` 纯函数。upsert 严格更新才接受（平级=stale）；delete 平级获胜（防僵尸复活）；软删后更新更新者复活（resurrect）。
- **change_log**：所有 items 写路径与 change_log 同事务提交（`db.transact`），rev 由 minato 自增保证严格递增。
- **users/items 不做租户隔离**：W1 items 无 userId 字段，鉴权只作门禁；多用户数据隔离留给 W2。（已被下方 W1.1 变更取代）
- **item_events 只建表**：W1 无写入路径，留给 W2。（已被下方 W1.1 变更取代）

## 变更记录

### W1.1 服务端正确性升级（2026-09）

> **schema 不兼容**：items / item_events / change_log 新增 `userId` 列。
> 升级后需**删除 `data/app.db`（含 -wal/-shm）重启重建**，旧库数据不迁移（开发库）。

#### 1. 租户隔离

- `items`、`item_events`、`change_log` 增加 `userId`（integer，必填，= users.id）。
- token payload **沿用 `sub` 作为 uid**（签发时即 user id，未新增字段，避免同一身份两个来源）；
  路由层统一经 `helpers.uidOf/requireUid` 取用。
- 所有 items / item_events 读写与 change_log 均按 `auth.uid` 过滤；
  sync pull 只返回本用户变更，push 只写本人数据。
- `GET|PUT|DELETE /items/:uuid`、events 全部做归属校验：**非本用户的 uuid 一律 404**
  （不暴露存在性；比原计划「GET 不隔离」更严，以验收口径为准）。
- blobs 读取仍为公共内容寻址（任意已登录用户可读任意 hash），按设计不隔离。
- push 遇「uuid 属于其他用户」：条目按本用户视角不存在 → 走 insert，但 uuid 已被占用时
  拒绝并返回 `reason:'uuid_conflict'`（items 主键是 uuid，不能重复建；全程不回读他人数据）。
- pull cursor 语义微调：按 rev 升序**全局扫描、内存过滤**本用户行，cursor=最后扫描到的 rev
  （水印推过他人行，避免多用户下每次 pull 重扫同一段）；并保证 cursor 不回退（`max(cursor, since)`）。

#### 2. item_events API（「记一件东西的一生」）

- `POST /api/v1/items/:uuid/events` `{type:'buy'|'maintenance'|'repair'|'accessory'|'sell',
  amount, occurredAt?, note?}` → 201（uuid 服务端生成；item 须归属本人且未软删，否则 404）。
- `GET /api/v1/items/:uuid/events` → `{events:[...]}`，按 occurredAt 升序；occurredAt 输出 epoch ms。
- `DELETE /api/v1/events/:uuid` → 200 / 404。**取舍：物理删**（remove 行 + change_log 墓碑
  `op:'delete'` 同步到其他端）。不做软删列：事件是流水、无编辑/复活语义，删除史可由 change_log 追溯；
  行已删时其未消费的 upsert 日志在 pull 中跳过（与 items「缺行跳过」一致，净状态收敛）。
- 事件写路径同事务记 `change_log(entity:'item_event', userId)`；push 支持
  `entity:'item_event'` 的 upsert/delete，**以 occurredAt 兼作 LWW 时钟**（事件无 updatedAt）。
- amount 口径不变：恒为非负整数（最小货币单位），支出为正、**sell 收入也存正数**，方向由 type 表达。
- pull 对 `item_event` 的 delete 下发 `{uuid, itemUuid, deletedAt}`；upsert 下发事件全文（不含 userId）。

#### 3. refresh token 一次性轮换

- `POST /auth/refresh` 升级为一次性：用后旧 refreshToken 立即作废，返回新 `(token, refreshToken)`；
  重放旧 refresh → 401 `invalid_refresh_token`；新 refreshToken 可继续链式轮换。
- **取舍：内存黑名单**（`Set<sha256(token)>`，routes/auth.ts）。最小实现、无新表；
  代价是进程重启后黑名单清空（重启前已轮换的旧 refresh 在 exp 内理论上可重放一次）。
  控制范围，不做设备表/全量吊销列表；W2 如需跨重启可升级为 refresh_revocations 表。
- 已签发的 access token 不受轮换影响（TTL 内仍有效）。

#### 验证

`yarn typecheck` 0 错；`yarn test` 32/32（新增 token-uid / 事件校验与序列化 / 事件 LWW 用例）；
`yarn smoke` 97/97（新增：B 对 A 的 item GET/PUT/DELETE 404、双方 pull 互不可见、push 不可占用
他人 uuid/item、事件增查删+进 pull+push、refresh 一次性重放 401）；`yarn db:test` 通过。

## 数据导出/导入（W3 提前，src/plugins/export/）

路由在 `src/plugins/export/`，注册由 index.ts 完成（对齐 `register*Routes(ctx)` 模式）：

```ts
import { registerExportRoutes } from './plugins/export'
registerExportRoutes(ctx)
```

### API

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | /export | 当前用户全量数据的整包 zip（`application/zip`，attachment） |
| POST | /import | body=zip 字节 → `{added,skipped,updated,imagesImported,conflicts}`；坏包/manifest 不符 → 400 |
| POST | /import/xiaoxiaojiwu | body=CSV/JSON 文本 → `{mapped,unmappedRows(前20),warnings}`；转换预览，不写库 |

### 导出包格式（manifest schema=1）

```
manifest.json   { app:"thingory", schema:1, exportedAt, counts:{items,events,blobs} }
items.json      当前用户全量 items（serializeItem 形状，含软删墓碑）
items.csv       扁平表：uuid,name,categoryId,roomId,tagIds(分号拼接),purchasePrice,currency,
                purchaseAt(ISO),channel,coverImageHash,notes,createdAt,updatedAt,deletedAt
                （UTF-8 BOM + CRLF，Excel 直接打开不乱码）
images/{hash}   仅打包被 coverImageHash 引用且文件存在的 blob（未引用/缺文件不进包）
```

counts.blobs = 实际打进 zip 的图片数；counts.events 取 item_events（当前用户）。items/item_events 均按
userId 过滤（W1.1 租户语义）；blobs 为公共内容寻址、不隔离。

### 导入语义

- manifest.app 必须 === `"thingory"`，否则 400 `invalid_manifest`；非 zip → 400 `invalid_zip`。
- `images/{hash}`：文件名即 sha256，先校验内容哈希再落 `{THINGS_DATA}/blobs/{前2位}/{hash}` + blobs_meta
  （已有 meta 即跳过，秒传语义）；哈希不符 → 400 `image_hash_mismatch`。
- items 按 uuid 幂等 LWW 合并：缺失→insert（added）；导入版 updatedAt 严格更新→覆盖（updated）；
  否则 skip（skipped）。uuid 已被**其他用户**占用 → 计入 conflicts（不覆盖、不报错）。
- 写入与 change_log 同事务并盖当前用户 userId 章（增量同步客户端可见）。

### 小小记物列名模糊映射（官方 schema 无公开资料，尽力而为）

| 目标字段 | 命中别名（归一化后「精确→包含」两轮匹配：小写+去空白/常见标点） |
|---|---|
| name | 商品名称/商品名/名称/品名/物品名/标题/name/title/product/item… |
| purchasePrice | 实付价格/实付金额/实付/价格/金额/花费/总价/price/paid/amount… |
| purchaseAt | 购买时间/下单时间/购买日期/日期/时间/date/purchase_time/time… |
| channel | 店铺/商家/渠道/平台/shop/store/channel/merchant… |
| category | 分类/类别/类目/类型/category/type… → 关键词尽力映射 DEFAULT_CATEGORIES（数码/服饰/家居/户外/其他），映射不上置 null（不硬塞「其他」）；返回的是分类名，categoryId 由客户端按分类表解析 |

金额三种口径：`¥1,899.00`/`1899`（带小数点或纯整数<10000 按元×100）；`189900`（纯整数≥10000 视为分，
记 warning）；`$129.99` → USD（`$`/`usd` 前缀识别，缺省 CNY）。时间支持 epoch ms/s、ISO、`YYYY-M-D`、
`YYYY/M/D`、`YYYY年M月D日`（可带 `HH:mm(:ss)`），不带时区按 UTC 组装（跨机器确定性取舍）。
name 缺失的行进 unmappedRows（`{row,reason:'missing_name'}`，前 20 条）；金额/时间解析失败仅记 warning 不丢行。
CSV 解析为自写状态机（引号/""转义/逗号/CRLF/LF，引号仅字段起始处生效），零 csv 依赖。

### 取舍与遗留

- 导出侧整包缓冲后 `res.bytes()`：@cordisjs/plugin-server 的 Response 只暴露 bytes/json/text 等整块接口，
  且 yauzl 导入侧本就需要完整 Buffer；个人物品库体量小，暂不做 Node↔web 流转换（流式化留给后续）。
- 依赖约束只放行 yazl/yauzl 两个纯 JS 包（两包均不自带 .d.ts，也不引入 @types），
  最小类型面在 `src/plugins/export/vendors.d.ts` 内声明。
- service 层 `userId` 为可选：routes 恒传 `uidOf(req)`；缺省（直连工具/测试）不过滤、不盖章。
- xiaoxiaojiwu 端点是纯转换预览（不写库）；确认写入走既有 items API。

## W1.2 硬化增强（2026-09）

> schema 变更：新增 `refresh_revocations` 表、`blobs_meta` 增加 `created_at` 列。
> **无需重建库**：minato 驱动对「新表」自动 CREATE，对「已有表新增列」自动
> ALTER TABLE ADD（"auto updating table"，实证 `@minatojs/driver-sqlite/lib/index.js` prepare()）。
> 旧行 `created_at` 为 NULL，GC 侧回退用文件 mtime 判龄（见下文 blob GC）。

### 1. refresh 轮换持久化（src/routes/auth.ts）

- W1.1 的内存黑名单 `Set<sha256>` 升级为 **`refresh_revocations` 表**（tokenHash PK / revokedAt），
  消除「重启后旧 refresh 在 exp 内可重放一次」的窗口；token 仍只存 sha256，不落原始凭据。
- 轮换流程：查表命中 → 401；未命中 → 先落黑名单再签发新对（崩溃窗口不放行重放；
  tokenHash 主键兜底并发双请求，后到者 PK 冲突被拒，方向安全）。
- 启动清理：registerAuthRoutes 时 fire-and-forget 删除 `revokedAt < now-30d` 的行。
  **expires 口径**：被吊销 refresh 的 exp 最迟 = 被使用时刻 + REFRESH_TTL(30d)（signToken 签发时固化），
  过期后即使不查黑名单也会被 verifyToken 拒绝，故 revokedAt+30d 之外的行纯占位，可安全删。
- 导出 `pruneRefreshRevocations(ctx)` 便于运维/测试手动调用。

### 2. 备份插件（src/plugins/backup/）

- 导出 `registerBackupJobs(ctx)`：注册管理端点 + **启动即备份一次** + **每 24h 定时备份**
  （`setInterval` + `unref()`；cordis 4.0.0-rc.9 无 `ctx.setInterval`，grep 实证，取舍见源码注释）。
- 备份实现：`VACUUM INTO '{dataDir}/backups/thingory-YYYYMMDD-HHmmss.db'`——在线一致性快照，
  不锁业务；文件名含本地时间戳，字典序=时间序。**保留最近 14 份**，超额从旧到新清理。
- **raw SQL 执行入口（零新依赖，实证）**：
  `minato/lib/database.d.ts` 的 `Database.drivers: Driver[]` →
  `@minatojs/driver-sqlite/lib/index.d.ts` 的 `SQLiteDriver._run(sql)` / `_all(sql)`（公开成员，
  实现为 `db.prepare(sql).run()`）；tests/backup.test.ts 对 `VACUUM INTO` 落盘有真实断言
  （SQLite 文件头 + 保留清理）。
- **挂载（无侵入结论）**：cordis rc.9 的 Events 只有 `internal/*`（无 `ctx.on('server')` 一类
  服务生命周期事件，`events.d.ts` 实证），且 ESM 中无人 import 的模块不会加载，钩子无法让
  未加载代码「自注册」。故需主线在 `src/index.ts` 加两行（与其它 register*Routes 同模式）：

  ```ts
  import { registerBackupJobs } from './plugins/backup'   // import 区，与 registerExportRoutes 并列
  registerBackupJobs(ctx)                                 // bootstrap() 内，registerExportRoutes(ctx) 之后
  ```

  未加之前：路由 401 门禁正常但备份端点不存在；插件本身可独立测试（tests/backup.test.ts 自建 Context）。

### 3. 管理端点（Bearer 同全局门禁）

自托管单用户语义：admin 端点与普通接口共用 `/api/v1/*` 的 Bearer access-token 门禁，
不另设角色/口令（能登录者即管理员）。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | /admin/backups | `{backups:[{file,size,at}]}`（时间倒序；file 仅文件名，不泄漏绝对路径） |
| POST | /admin/backup | 立即备份 → 201 `{file,size,at,pruned[]}` |
| POST | /admin/gc-blobs?dryRun=true | blob GC **预演**（只算候选+落审计）；不带 dryRun 正式执行 |
| GET | /admin/stats | `{items,events,blobs,backups}`（管理台统计卡汇总） |
| POST | /auth/refresh（变更） | 黑名单改查 `refresh_revocations` 表；对外行为不变（重放 401） |

### 4. blob GC（src/plugins/backup/gc.ts）

- 候选口径（同时满足）：未被任何 `items.cover_image_hash` 引用（**含软删行**：LWW 有复活语义，
  墓碑引用照常保护）且 判龄 > 7 天 且 判得出龄。判龄：`blobs_meta.created_at` 优先，
  NULL 回退 blob 文件 mtime，两者皆缺 → 保守保留。
- 响应 `{scanned, removed, freedBytes, dryRun, auditFile, candidates}`；freedBytes 只按实际
  unlink 成功的文件计（文件已缺失的行只清记录）。
- **风险控制**：删除前把候选清单写入 `data/gc-last-run.json`（执行后补写终态 stats）。
- schema 重建口径：见本节顶部——只加列，ALTER 自动迁移，无需删库。

### 5. 管理台 v2（public/admin/index.html，单文件内联）

v1 全部功能与中文文案保留；新增：顶部统计卡（物品/事件/blob/备份份数）、
备份管理区（列表 + 立即备份 + 清理提示）、blob GC 区（预演 → confirm 确认 → 执行，
展示 freedBytes 与判龄来源）。静态页由 index.ts 的 public/ 直读逻辑提供（未改动）。

### W1.2 验证

`yarn typecheck` 0 错；`yarn test` 71/71（新增 backup/gc 13 例：文件名/保留策略/转义纯函数、
VACUUM INTO 落盘实证、GC 判龄回退与边界、dryRun 与正式执行全流程）；`yarn smoke` 97/97。
（备份端点在 index.ts 挂载前不参与 smoke，smoke 数字与 W1.1 持平。）

### W1.2 取舍与遗留

- 定时器用裸 `setInterval`+`unref`：rc.9 无 ctx 定时器 API；常驻进程内随进程生灭，
  不做 cordis 生命周期回收。
- blobs_meta.created_at 由 routes/blobs.ts（冻结不改）写入需 W2 顺手补一行；当前 NULL 行
  靠 mtime 回退，行为等价。
- 备份不含 data/blobs/（只快照 SQLite）；图片_blob 的备份/恢复策略留 W2（如备份包内联
  引用 blobs 或打包 blobs 目录）。
- VACUUM INTO 的目标文件已存在时会报错，插件以「同秒重触发复用现有快照」规避。


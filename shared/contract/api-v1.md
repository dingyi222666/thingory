# Thingory REST API v1（契约）

> 状态：以 **server 运行代码为唯一事实源** 全量对账（2026-09-05，覆盖 src/routes/*、
> src/plugins/{ai,export,backup}/*、src/serialize.ts、src/validation.ts、src/lww.ts）。
> 字段名 **camelCase**；除 blob / export 原始字节外全部 JSON。
>
> 时间戳双口径：Item 的 `createdAt/updatedAt/deletedAt` 在**响应**中为 ISO-8601 字符串；
> **请求**（POST/PUT /items、sync.push 的 data）中的 `updatedAt` 与 `purchaseAt`、`occurredAt`
> 一律为 epoch ms 数字（server `epochMs` 同时接受 ISO 字符串/纯数字字符串，但客户端约定只发数字）。
>
> 鉴权：除 `POST /api/v1/auth/*`、`GET /api/v1/categories`、`GET /healthz`、`GET /readyz` 外
> 均需 `Authorization: Bearer <access token>`。token 为服务端 HMAC-SHA256 自签，payload
> `{sub(user id), email, typ:'access'|'refresh', iat, exp}`；access TTL 2h，refresh TTL 30d。
>
> 错误体统一 `{error:<code>, ...extra}`；无/坏 token → 401 `{"error":"unauthorized"}`；
> JSON 解析失败 → 400 `invalid_json`；schema 校验失败 → 400 `invalid_body`（附
> `issues:[{path,message}]`）。字段只能「省略」或传合法值——`z.enum`/`epochMs` 裸字段
> （currency、tagIds、occurredAt、updatedAt）**不接受显式 null**。
>
> LWW（lww.ts，时钟均为 epoch ms，**无 uuid 决胜**）：upsert 仅在 `updatedAt` **严格大于**
> 服务端时接受（同毫秒即拒绝）；delete 在 `updatedAt >= 服务端` 时接受（平级删除胜，
> 防僵尸复活）；对已软删条目 delete 幂等（不重复写日志）。

## Auth
| 方法/路径 | 请求 | 响应 |
|---|---|---|
| POST `/api/v1/auth/register` | `{email(≤255), password(6..128)}` | 201 `{user:{id:number,email}, token, refreshToken}`；邮箱已存在 → 409 `email_exists` |
| POST `/api/v1/auth/login` | `{email, password(1..128)}` | 200 同上；凭据错误 → 401 `invalid_credentials` |
| POST `/api/v1/auth/refresh` | `{refreshToken}` | 200 新 `{user, token, refreshToken}`；**一次性轮换**（旧 refresh 用后即废，重放/无效/typ≠refresh → 401 `invalid_refresh_token`）；body 缺字段 → 400 `invalid_body` |

## Items（LWW：客户端 updatedAt 更旧 → 409 并返回服务端版本；按租户 userId 隔离，他人 uuid 一律 404）
| 方法/路径 | 说明 | 响应 |
|---|---|---|
| GET `/api/v1/items?since=<rev>` | 自 rev 以来的条目（不含软删） | `{items:[Item], cursor}`（cursor = change_log 当前 **max(rev)**，全局值） |
| POST `/api/v1/items` | Item 字段（uuid 服务端生成 v4；`updatedAt` 可省 = 服务端 now） | 201 Item |
| GET `/api/v1/items/:uuid` | 单个 | 200 Item / 404 `not_found`（含已软删） |
| PUT `/api/v1/items/:uuid` | **必带 `updatedAt`**（缺 → 400 `updatedAt_required`） | 200 Item / 409 `{error:"stale_update", server:Item}` |
| DELETE `/api/v1/items/:uuid` | 软删+墓碑，幂等（重复删返回原 deletedAt） | 200 `{uuid, deletedAt(ISO)}` |

Item 响应形状（serializeItem）：`{uuid, name, categoryId:number|null, roomId:string|null,
tagIds:number[], purchasePrice:int|null, currency:"CNY"|"USD", purchaseAt:epoch ms|null,
channel:string|null, coverImageHash:sha256|null, notes:string|null, createdAt:ISO|null,
updatedAt:ISO|null, deletedAt:ISO|null}`。

## ItemEvents（W1.1，「记一件东西的一生」；Event 形状见下）
Event（serializeItemEvent）：`{uuid, itemUuid, type, amount:int≥0, occurredAt:epoch ms, note:string|null}`；
`type ∈ "buy"|"maintenance"|"repair"|"accessory"|"sell"`；amount 恒为非负整数（最小货币单位），
方向由 type 表达（sell 收入也存正数）。
| 方法/路径 | 请求 | 响应 |
|---|---|---|
| POST `/api/v1/items/:uuid/events` | `{type, amount≥0, occurredAt?(省=服务端 now), note?(≤1000)}` | 201 Event（uuid 服务端生成；item 非本人/不存在/已软删 → 404） |
| GET `/api/v1/items/:uuid/events` | — | `{events:[Event]}`（occurredAt 升序；404 同上） |
| DELETE `/api/v1/events/:uuid` | — | 200 `{uuid, itemUuid, deleted:true}`（物理删 + change_log 墓碑）/ 404 |

事件随 sync push/pull 同步：`entity="item_event"`，LWW 时钟 = `occurredAt`。

## Sync（离线优先增量同步）
**push** `POST /api/v1/sync/push`：`{changes:[Change], ≤1000 条}`；
`Change = {entity:"item"|"item_event", op:"upsert"|"delete", data}`（discriminatedUnion）。
- `entity="item"`：data 必含 `uuid` + `updatedAt`（**delete 也必带 updatedAt**，缺失 → 整批
  400 `invalid_body`）；upsert 缺 `name` → 该条 `reason:"invalid"`；uuid 已被其他用户占用 →
  `reason:"uuid_conflict"`。
- `entity="item_event"`：data 必含 `uuid` + `occurredAt`（兼作 LWW 时钟）；upsert 需
  `itemUuid`+`type`+`amount`（item 须为本人名下，已软删也放行，否则 `reason:"invalid"`）。

响应 `{results:[{uuid, accepted, reason?, serverRev}]}`；`reason ∈ "stale"|"unknown_entity"|"invalid"|"uuid_conflict"`；
拒绝条目**不产生 change_log**；`serverRev` 为该条目服务端当前 rev（恒返回）。

**pull** `GET /api/v1/sync/pull?since=<rev>&limit=500`（limit clamp 1..1000）：
`{changes:[{rev, entity, uuid, op:"upsert"|"delete", data}], cursor}`。
- 仅返回本人变更；`cursor` = 「已扫描水印」＝本批最后扫描的**全局** rev（空批 = 当前 max rev），
  直接作为下次 `since`（他人行也被水印推过，不重扫）。
- data 形状：item upsert = Item（ISO 时间戳）；item delete = `{uuid, deletedAt(ISO)}`；
  item_event upsert = Event；item_event delete = `{uuid, itemUuid, deletedAt(ISO)}`。

## Blobs（内容寻址，秒传）
| 方法/路径 | 请求 | 响应 |
|---|---|---|
| POST `/api/v1/blobs/check` | `{hashes:[sha256], ≤1000}` | `{missing:[hash]}`（missing 为空 = 全部秒传） |
| PUT `/api/v1/blobs/:hash` | raw 字节 | 200（已存在）/201 `{hash,size}`；400 `invalid_hash` / `hash_mismatch{expected,actual}` |
| GET `/api/v1/blobs/:hash` | — | 原始字节（Content-Type 取自 blobs_meta） |

PUT 的请求 Content-Type（`;` 前部分）会记入 blobs_meta.mime 并在 GET 时回放——**客户端应传
`image/*`**，传 `application/octet-stream` 会污染回放 mime。

## AI（server/src/plugins/ai）
**POST `/api/v1/ai/parse-receipt`**：body = raw 图片字节（空 → 400 `empty_image`）；
可选头 `x-thingory-ai-key`（BYOK，仅转发不落盘）、`x-thingory-ai-model`、`x-thingory-ai-label`（默认「商品」）。
- 200 `{result:{mode:"order"|"photo", channel, orderTime:YYYY-MM-DD|null, currency:"CNY"|"USD"|null, orderPaid:int|null,
  items:[{name, paidPrice:int|null, quantity:int|null, shop:string|null, purchasedAt:YYYY-MM-DD|null, confidence:0-1,
  brand:string|null, model:string|null, category:string|null(seed五类), color:string|null, description:string|null,
  estimatedPrice:int|null(最小货币单位，AI参考估价), estimateNote:string|null}]},
  cutout:{mode:"mask"|"crop"|"none", pngBase64:string|null, box_2d:[ymin,xmin,ymax,xmax]|null},
  usage:{model, promptTokens, totalTokens, totalMs}}`（解析失败重试 1 次后仍败 → 502
  `{error:"ai_upstream_failed", reason}`；缺 GEMINI_API_KEY 且无 BYOK → 400 `ai_not_configured{reason}`；
  segment 失败自动降级，`cutout.mode="none"` 不阻塞主结果）。
  2026-09-08 起 parse 区分 mode：order=订单截图（字段=图上真实可见信息）；photo=商品照片
  （商品主体画像：品牌/型号/品类(seed五类)/颜色/数量/描述/AI参考估价+依据）。服务端 sanitize
  二道闸：日期字段只放行 YYYY-MM-DD 前缀（防模型思考泄漏）、nullish 字符串（"null"/"无"）拦
  null、photo 模式订单字段（channel/orderTime/orderPaid/paidPrice/shop）强制清空。

**POST `/api/v1/ai/intake`**（入库闭环）：body = raw 图片字节（空 → 400 `empty_image`）；
头 `x-thingory-ai-key` / `x-thingory-ai-model` / `x-thingory-ai-segment: "first"|"all"|"none"`
（默认 first；all 上限 5 个商品）。
- 201 `{items:[Item], created:[CreatedEntry], usage:{parse:AiUsage, segment:[AiUsage], totalMs}}`；
  `AiUsage = {model, promptTokens, totalTokens, ms}`。
- `CreatedEntry` 两形态：`status:"created"` → `{uuid, name, cutout:{mode:"mask"|"crop"|"none",
  hash?}, status:"created"}`（mode=none 时无 hash；hash = 抠图 PNG sha256，已入 blobs 并写入
  items.coverImageHash）；`status:"failed"` → `{name, status:"failed", reason}`（**无 uuid/cutout 字段**）。
- 502 `ai_upstream_failed`（整单失败，不入库）；400 `ai_not_configured`。
- photo 模式落库口径（2026-09-08）：主体画像 → items.notes（`AI 拍照识别 · 品牌… · 型号… ·
  颜色… · 描述 · AI 参考估价 ¥x.xx，依据 · 置信度 n%`）；category → seed 五类映射为
  categoryId（不新增分类）；purchasePrice = paidPrice ?? estimatedPrice（估价即 AI 参考价，
  notes 已标注）；channel 恒 null（"photo" 不再作为渠道值写入）。
- 成本校准（2026-09-04 实测，server/AI-TEST.md）：识图 ~1.9k tokens/3s；掩膜 2.6k–27k tokens/5–74s。

## 导出/导入（server/src/plugins/export）
| 方法/路径 | 请求 | 响应 |
|---|---|---|
| GET `/api/v1/export` | — | `application/zip`（`Content-Disposition: attachment; filename="thingory-export-YYYY-MM-DD.zip"`）；按用户过滤 |
| POST `/api/v1/import` | zip 字节（空 → 400 `empty_body`） | `{added, skipped, updated, imagesImported, conflicts}`（uuid 幂等 + LWW：已存在且导入版不比本地新 → skipped；uuid 被其他用户占用 → conflicts） |
| POST `/api/v1/import/xiaoxiaojiwu` | CSV/JSON 文本（空 → 400 `empty_body`） | `{mapped:[{name, purchasePrice:int|null, currency, purchaseAt:epoch ms|null, channel:string|null, category:string|null}], unmappedRows:[{row:1-based, reason}]≤20, warnings:[]}`（列名模糊映射 + 金额/时间多口径解析；纯预览不写库） |

zip 成员清单：`manifest.json` + `items.json` + `items.csv`（UTF-8 BOM，列 = Item 字段）+ `images/{hash}`
（仅被 coverImageHash 引用且文件存在的 blob）。
`manifest.json = {app:"thingory", schema:1, exportedAt:ISO, counts:{items, events, blobs}}`；
`items.json = Item[]`（serializeItem 形状，含软删墓碑，导入侧 LWW 合并）。
导入错误（400）：`invalid_zip` / `missing_manifest` / `invalid_manifest` / `missing_items` /
`invalid_items` / `image_hash_mismatch`；非预期失败 500 `import_failed` / `convert_failed`。

## Admin（client 未用；与普通接口共用 Bearer 门禁，单用户部署下持 token 即管理员）
| 方法/路径 | 请求 | 响应 |
|---|---|---|
| GET `/api/v1/admin/backups` | — | `{backups:[{file, size, at:ISO}]}`（时间倒序） |
| POST `/api/v1/admin/backup` | — | 201 `{file, size, at:ISO, pruned:[file…], reason:"startup"|"schedule"|"manual"}`；500 `backup_failed` |
| POST `/api/v1/admin/gc-blobs?dryRun=true\|1` | — | `{scanned, removed, freedBytes, dryRun, auditFile, candidates:[{hash, size, at:epoch ms, atSource:"meta"|"file"}]}`；500 `gc_failed` |
| GET `/api/v1/admin/stats` | — | `{items, events, blobs, backups}` |

## Misc
- `GET /healthz` → `{"ok":true}`（免鉴权）；`GET /readyz` → `{ok:true, db:"up"}` / 503 `{ok:false, db:"down"}`。
- `GET /api/v1/categories` → `{categories:[{id:number, name}]}`（5 个默认分类：数码/服饰/家居/户外/其他；免鉴权）。
- 静态管理页：`GET /admin/index.html`（public/ 目录，不经鉴权中间件）。

## Item 实体
见同目录 `item.schema.json`。要点：货币枚举 `CNY|USD`（Q11 决策；请求中只能省略不能传 null，
缺省落 `"CNY"`）；价格统一最小货币单位非负整数；校验边界——`name` 1..200、`roomId` ≤36、
`channel` ≤100、`coverImageHash` 64 位 sha256、`notes` ≤10000、事件 `note` ≤1000、
push `changes` ≤1000、blobs `check.hashes` ≤1000；响应 `createdAt/updatedAt/deletedAt` 为
ISO-8601 字符串，`purchaseAt`/`occurredAt` 为 epoch ms。

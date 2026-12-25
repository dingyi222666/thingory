# 实施现状速览（2026-09-05）

> 面向「刚拿到仓库的工程师」的一页纸现状。完整决策见 [`DECISIONS.md`](../DECISIONS.md)（唯一决策事实源），技术调研见 [`tech-research.md`](../tech-research.md)（附录 D 为进展快照），AGP 9 迁移细节见 [`agp9-migration.md`](agp9-migration.md)。
>
> **证据三档口径**：**实跑**＝命令在真实环境执行并复核；**静态审计**＝逐文件读码核对，未执行构建；**未验证**＝尚无任何执行证据。

## 一句话现状

服务端功能与回归全部落地并实跑（typecheck 0 错 / test 71/71 / smoke 97/97）；客户端代码全部就位但**未编译**（生成环境无 Gradle / Android SDK），首编译由需求方执行；iOS 为手写 Xcode 工程待验证；Docker build 未实测。

## 目录导览

| 路径 | 内容 | 口径 |
|---|---|---|
| `server/` | TypeScript + cordis 4 + minato 服务端（Q0 决策）；文档见 `server/README-W1.md`、`server/SPIKE.md`、`server/AI-TEST.md` | 实跑 |
| `client/` | KMP + Compose Multiplatform 客户端：`androidApp`（Android 壳）+ `composeApp`（共享 UI）+ `core/{database,network,sync,designsystem}` + `shared` + `feature/{wall,capture,detail,settings,wishlist,subscription}` + `iosApp`；文档见 `client/README.md` | 静态审计 |
| `shared/contract/` | 双端共享 API 契约（`api-v1.md` / `item.schema.json`，MIT，Q8/Q10） | 与 server 实码逐字段对齐 |
| `docs/` | 工程文档：本文件、`agp9-migration.md`（AGP 9.4.0 迁移记录与首编译排错） | — |
| `docker/` | Dockerfile + compose（推荐自托管方式） | 文件就位，**build 未实测** |
| 根目录 | `README.md`（Quick Start）、`DECISIONS.md`、`tech-research.md`、LICENSE（AGPL-3.0）、CLA.md | — |

## 各模块完成度

| 模块 | 范围 | 完成度 | 口径 |
|---|---|---|---|
| server 核心 | auth（register / login / refresh 一次性轮换，黑名单落库）、items CRUD（LWW 409）、sync pull/push（游标 + 秒传）、blobs（租户隔离）、items 事件 events、categories + seed | 完成 | **实跑**（smoke 覆盖含跨用户 404 / uuid 冲突） |
| server AI | parse 识图 + mask 掩膜 + intake 闭环（透明 PNG 入 blobs → 建物品 → 进列表；`segment=first\|all\|none` 成本策略），provider 可插拔（Q5 默认 Gemini，README 有「30 秒切 qwen-vl」指引） | 完成 | **实跑**（真实 Gemini 实测，成本数据见 `server/AI-TEST.md`） |
| server 导出/导入 | `.thingory.zip` 导出（manifest+json+csv+images，按用户过滤）、uuid+LWW 幂等导入、小小记物容错导入器（Q4 的零成本替代） | 完成 | **实跑**（test 覆盖） |
| server 运维 | 备份插件（`VACUUM INTO` 快照，滚动保留 14 份）、blob GC（支持 `dryRun`）、`admin/stats`、管理台 v2（统计卡 + ¥/$ 下拉，Q11） | 完成 | **实跑**（test/smoke 覆盖） |
| client 数据层 | Room 三表（Item / ItemEvent / Category）+ Repository 实现；DataStore 会话（双端 SessionStore）；SyncEngine（pull → push → LWW）；Coil Bearer ImageLoader | 代码完成，未编译 | 静态审计 |
| client UI | M3 风格六屏：物品墙（合计/筛选/搜索/下拉同步）、AI 录入三态、详情（事件时间线）、设置（服务器连接与同步）、心愿单/订阅原型 | 代码完成，未编译 | 静态审计 |
| client 装配与构建链 | AGP 9.4.0 迁移（androidKmpLibrary + `androidApp` 壳 + 内置 Kotlin 桥，Gradle 9.6.0）+ Koin 全装配（`ThingoryApplication` 启动）；依赖全刷最新稳定 | 代码完成，未编译（迁移中两处报错已实测修复，见 `docs/agp9-migration.md`） | 静态审计 |
| iOS | `client/iosApp/iosApp.xcodeproj`（手写 `project.pbxproj`） | 工程文件就位 | **未验证** |
| Docker | `docker/Dockerfile` + compose + `.env` 接线 | 文件就位 | **未验证** |

## 已验证能力（实跑，2026-09-05 复核）

- server 全量回归：`yarn typecheck` 0 错、`yarn test` **71/71**、`yarn smoke` **97/97**、`yarn db:test` 通过
- AI 真实链路（识图 / 掩膜 / intake）用真实 Gemini key 实测通过，成本与延迟数据见 `server/AI-TEST.md`
- cordis CLI 启动链路（`yarn build:cli` → `cli-main.mjs`）healthz / admin 200
- 服务端全端点：auth / items / sync / blobs / events / ai/intake / export / import / admin 备份与 GC

## 待验证能力

1. **client 首编译**（最高优先）：入口 `client/README.md`——「构建前提（AGP 9.4.0 链）」+「AGP 9 首编译排错清单（按命中率排序）」
2. **iOS**：用 Xcode 打开 `client/iosApp/iosApp.xcodeproj` 验证工程与签名
3. **Docker build**：`docker compose -f docker/docker-compose.yml up -d --build`
4. **双端端到端**：注册 → 建物品 → 下拉同步 → AI intake（对应 tech-research 4.8 的 W1/W2 验收）
5. BYOK 配置开关（Q3，W3 项）

## 建议的下一步顺序

1. client 首编译排错（解锁一切客户端验证；按 `client/README.md` 排错清单处理）
2. Android 真机：注册 → 建物品 → 物品墙/详情/设置跑通 → 真机截图实测 AI intake
3. Xcode 打开 iosApp 验证 iOS 壳
4. Docker build 实测 + 一键部署验收
5. 双端同步联调（SyncEngine 对服务端游标/LWW）
6. W3 剩余（BYOK 开关）→ W4 发布（Docker 部署文档 + Tag v0.1）

## License 速记

主体代码 **AGPL-3.0**；`shared/contract` 等契约 **MIT**（见 `COPYING-EXCEPTIONS.md`）；提交 PR 即同意 CLA（Q8，为商业双授权收齐授权）。

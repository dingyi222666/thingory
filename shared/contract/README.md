# shared/contract —— Thingory API 契约（MIT）

> 本目录是 client（Kotlin Multiplatform）与 server（TypeScript/cordis 4）之间的**唯一契约事实源**。
> License：本目录以 **MIT** 提供（依据仓库根 LICENSE（AGPL-3.0）第 7 条的附加许可，见 `COPYING-EXCEPTIONS.md`），
> 目的是允许第三方工具/集成不受 AGPL 传染。修改本目录后必须**同一提交内**同步 `client/`（DTO）与 `server/src`（zod schema）。

## 文件

- `item.schema.json`：Item 实体的 JSON Schema（v1，与 server `src/serialize.ts` 输出一字不差）。
- `api-v1.md`：REST 端点清单与请求/响应形状（2026-09-04 从运行中的 server 代码逐行核实）。

## 变更流程

1. 改 `api-v1.md` / `*.schema.json` → 2. 同 PR 改 server zod 校验与序列化 → 3. 同 PR 改 client DTO → 4. `cd server && yarn smoke`（49 断言含 LWW/同步/秒传用例）。

# 贡献指南

感谢关注 Thingory / 物志！提交 PR 前请过一遍下面几点（详细流程见 [CLA.md](CLA.md) 与 [DECISIONS.md](DECISIONS.md)）。

## 开发环境

- Node.js **24** + Yarn Berry（`corepack enable`）
- 客户端：Android Studio / Xcode（KMP + Compose Multiplatform），JDK 17

## 冒烟验证（改完必跑）

```bash
cd server
yarn install
yarn typecheck     # tsc --noEmit
yarn db:test       # minato + SQLite 冒烟
SPIKE_TOKEN=x yarn dev
curl http://127.0.0.1:8787/healthz   # 期望 {"ok":true}
```

## 契约变更

`shared/contract` 是 client / server 双端共享契约。**任何契约改动必须同一 PR 内同步两侧消费方**，否则 CI 语义上不等价（类型坏了另一端才发现）。

## Commit 规范

一句话：使用 Conventional Commits（`feat(server): …` / `fix(client): …` / `docs: …`），范围写明 server/client/contract。

## License / CLA

提交 PR 即视为同意 [CLA.md](CLA.md)。主体代码 AGPL-3.0，契约/共享库 MIT（见 [COPYING-EXCEPTIONS.md](COPYING-EXCEPTIONS.md)）。

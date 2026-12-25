<!-- 标题建议: feat(server): xxx / fix(client): xxx / docs: xxx -->

## 变更说明

<!-- 这个 PR 做了什么？为什么？ -->

## 变更范围

- [ ] server/（TypeScript + cordis 4）
- [ ] client/（KMP + Compose Multiplatform）
- [ ] shared/contract（**契约变更必须同时同步 client/server 两侧消费方**）
- [ ] 文档 / 基建

## 自查清单

- [ ] `cd server && yarn typecheck` 通过
- [ ] `yarn db:test`（或相关测试）通过
- [ ] 契约改动已同步 client/server 两侧
- [ ] 未提交 `.env`、密钥或 `server/data/` 下的任何文件

## CLA（贡献者许可协议）

- [ ] 我已阅读 [CLA.md](../CLA.md)：本次贡献以 AGPL-3.0 许可，并授予维护者商业双授权许可。

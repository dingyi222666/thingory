# COPYING-EXCEPTIONS.md — 许可例外说明

Thingory / 物志 的**主体代码**以 [GNU AGPL-3.0](LICENSE) 许可发布。

依 AGPL-3.0 第 7 条之精神，本项目声明以下**附加许可例外**：

## MIT 例外范围

以下部分不适用 AGPL-3.0，而以 **MIT License** 许可（允许第三方在专有软件中自由使用、修改与再分发，仅需保留版权声明）：

- `shared/contract`（API 契约：REST 端点定义、请求/响应 Schema、错误码等）
- 其他明确标注 `SPDX-License-Identifier: MIT` 的共享库文件与代码片段

## 例外动机

API 契约是客户端与服务端之间的公共接口。对其施加 MIT 允许：

- 第三方独立实现 Thingory 兼容客户端 / 服务端 / 工具链；
- 自托管生态与集成（Home Assistant、脚本等）不受 AGPL 传染性约束。

## 第三方素材

- 文档、README、设计稿：以 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 意图发布（仓库内未另行标注时，默认按此理解）；
- 各依赖库遵循其自身开源许可（详见 `server/package.json`、`client/` 下各构建脚本）。

## 贡献者

向上述 MIT 例外范围提交贡献，即视为同时以 MIT 与 AGPL-3.0 双重许可该贡献；其余贡献遵循 [CLA.md](CLA.md)（AGPL-3.0 + 商业双授权许可）。

*SPDX-License-Identifier 建议写法：AGPL-3.0-only（主体）/ MIT（契约与共享库）。*

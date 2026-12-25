# AI 管线端到端实测报告（AI-TEST）

- 实测时间：2026-09-03T23:46:43.674Z
- key 来源：opencode 配置（已脱敏，形如 sk-****，只经进程 env 注入，不落盘）
- 网关：`GEMINI_BASE_URL=https://newapi.mikumiku.love`（Gemini 原生协议 /v1beta）
- 模型：`gemini-3-flash-preview`（候选链首位实测可用后锁定；候选链见 src/plugins/ai/gemini.ts）
- 实现：@google/genai@2.x（responseSchema 结构化输出），sharp@0.35.4 掩膜合成

## a) 订单截图识别（合成 SVG 订单图）

| 指标 | 值 |
|---|---|
| channel | 淘宝 |
| orderTime | 2026-08-15 |
| currency | CNY |
| orderPaid | 189900 |
| items[0] | {"name":"Sony WH-1000XM5 头戴式无线降噪耳机","paidPrice":189900,"quantity":1,"shop":"索尼官方旗舰店","purchasedAt":"2026-08-15","confidence":0.99} |

断言：name 含 WH-1000XM5 / paidPrice≈189900（最小货币单位口径）/ 日期 2026-08-15 / shop 含「索尼」 → 通过

- parseReceipt 用量：promptTokens=1326, totalTokens=1838, 耗时=3188ms

## b) 掩膜抠图（Wikimedia Commons 公版 Sony 耳机照片）

- 源图：https://upload.wikimedia.org/wikipedia/commons/thumb/4/4b/Sony-WH-1000XM3-kabellose-Bluetooth-Noise-Cancelling-Kopfhoerer.jpg/960px-Sony-WH-1000XM3-kabellose-Bluetooth-Noise-Cancelling-Kopfhoerer.jpg（960x1280，存 server/data/ai-test/source.jpg）
- segment 返回 1 个对象，含 mask
- cutout.png（trim 前，与原图同尺寸）: server/data/ai-test/cutout.png（hasAlpha=true, 960x1280）
- cutout-trimmed.png（紧贴前景）: server/data/ai-test/cutout-trimmed.png
- segment 用量：promptTokens=1207, totalTokens=26923, 耗时=73673ms
- cutoutMode：mask

## 成本校准小结

| 调用类型 | promptTokens | totalTokens | 耗时 |
|---|---|---|---|
| parseReceipt（订单识别） | 1326 | 1838 | 3188ms |
| segment（掩膜抠图） | 1207 | 26923 | 73673ms |

> 备注：totalTokens 含思考 token（gemini-3 系默认开思考，usageMetadata.thoughtsTokenCount 计入）。


## intake 闭环（POST /api/v1/ai/intake 实测）

- 实测时间：2026-09-04T15:47:32.609Z；脚本：tests/e2e-intake.ts（child_process 起 tsx src/index.ts，干净库 data/e2e-intake.db，端口 8873）
- key 经 .env → 进程 env 注入（不打印、不落盘）；全程 wall ≈ 18.0s（含 segment 掩膜调用）
- 输入：sharp 合成订单图（商品「Sony WH-1000XM5 耳机，¥1,899.00，2026-08-15，索尼官方旗舰店」），存 server/data/ai-test/intake-receipt.png

| 断言 | 结果 |
|---|---|
| 第一次 intake（segment=first）→ 201 | PASS |
| created=1 且 status=created | PASS |
| item.name 含 WH-1000XM5 | PASS（name=Sony WH-1000XM5 耳机） |
| purchasePrice=189900（最小货币单位） | PASS |
| coverImageHash 非空（sha256） | PASS（`59dfe19b7d4aa203217114d395a0faef7b79efdbc94d3b8a55adf6fa3423bf67`） |
| GET /api/v1/blobs/{hash} → 200 | PASS |
| 抠图 PNG hasAlpha | PASS（sips -g hasAlpha → yes） |
| GET /api/v1/items?since=0 可见 | PASS（channel=索尼官方旗舰店, purchaseAt=1786752000000） |
| 二次 intake（segment=none）→ 201、cutout=none、hash=null、usage.segment 空 | PASS |

- 抠图产物：server/data/ai-test/intake-cutout.png（cutoutMode=mask，33996 bytes）
- 入库物品 uuid：`29def8c9-5512-411a-9386-bba3595e18a8`（items 表经 insertItem 写入，change_log 带 userId，GET /items?since=0 可见）

### token 用量（usageMetadata 口径）

| 调用 | model | promptTokens | totalTokens | ms |
|---|---|---|---|---|
| 第1次 parseReceipt | gemini-3-flash-preview | 1326 | 1891 | 10335 |
| 第1次 segment（first：仅 1 个商品） | gemini-3-flash-preview | 1281 | 2621 | 4891 |
| 第2次 parseReceipt（segment=none，无 segment 调用） | gemini-3-flash-preview | 1326 | 2031 | 2709 |

> 第 1 次请求合计 totalTokens ≈ 4512（parse + segment）；segment=none 时每次请求可省 ~2621 tokens 与 ~5s 延迟，验证了默认 first / 显式 none 的成本取舍。
> 本节由 tests/e2e-intake.ts 自动追加；上方「AI 管线端到端实测报告」由 tests/e2e-ai.ts 维护。

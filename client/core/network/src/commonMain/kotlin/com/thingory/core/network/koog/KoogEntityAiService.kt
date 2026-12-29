package com.thingory.core.network.koog

import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTools
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResults
import ai.koog.agents.core.dsl.extension.onToolCalls
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.features.eventHandler.feature.handleEvents
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.message.AttachmentContent
import ai.koog.prompt.message.AttachmentSource
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.params.LLMParams
import ai.koog.serialization.typeToken
import com.thingory.core.network.detectImageMimeType
import com.thingory.core.network.extractJsonPayload
import com.thingory.core.network.search.PageImageExtractor
import com.thingory.core.network.search.WebSearchClient
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.RecognizedStockDraft
import com.thingory.shared.domain.RecognizedSubscriptionDraft
import com.thingory.shared.domain.RecognizedWishDraft
import com.thingory.shared.domain.RecognizedWishQuoteDraft
import com.thingory.shared.domain.WebPageResult
import com.thingory.shared.domain.WebSearchMode
import com.thingory.shared.domain.Wish
import com.thingory.shared.domain.WishPriceCompareReport
import com.thingory.shared.domain.buildWishSearchQuery
import com.thingory.shared.domain.roundStockQuantity
import com.thingory.shared.repository.EntityAiService
import com.thingory.shared.repository.LlmConfigRepository
import com.thingory.shared.repository.LocalImageStorage
import com.thingory.shared.repository.WebSearchConfigRepository
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.roundToLong

class KoogEntityAiService(
    private val httpClient: HttpClient,
    private val llmConfigRepository: LlmConfigRepository,
    private val webSearchConfigRepository: WebSearchConfigRepository,
    private val webSearchClient: WebSearchClient,
    private val pageImageExtractor: PageImageExtractor,
    private val localImageStorage: LocalImageStorage,
) : EntityAiService {

    override suspend fun searchCoverCandidates(
        query: String,
        limit: Int,
    ): Result<List<ProductImageCandidate>> = runSuspendCatching {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotEmpty()) { "请输入搜索关键词" }
        val config = webSearchConfigRepository.current()
        require(config.isReady) { "联网搜图未启用或未配置，请在设置 → 联网搜图中开启" }

        val first = webSearchClient.search(
            query = cleanQuery,
            mode = WebSearchMode.IMAGES,
            limit = limit.coerceIn(1, 12),
            overrideConfig = config,
        ).getOrThrow()

        if (first.images.isNotEmpty()) {
            return@runSuspendCatching first.images
        }

        val fallback = webSearchClient.search(
            query = cleanQuery,
            mode = WebSearchMode.HYBRID,
            limit = limit.coerceIn(1, 12),
            overrideConfig = config,
        ).getOrNull()
        fallback?.images.orEmpty()
    }

    override suspend fun downloadCoverToLocal(imageUrl: String): Result<String> = runSuspendCatching {
        val cleanUrl = imageUrl.trim()
        require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
            "图片链接格式无效"
        }
        val bytes = webSearchClient.downloadImageBytes(
            ProductImageCandidate(
                id = "cover_${cleanUrl.hashCode()}",
                imageUrl = cleanUrl,
            ),
        ).getOrThrow()
        localImageStorage.saveImage(bytes).getOrThrow()
    }

    override suspend fun recognizeStockFromImage(
        imageBytes: ByteArray,
        mimeType: String,
        hint: String?,
    ): Result<List<RecognizedStockDraft>> {
        val systemPrompt = """
            你是家居囤货与临期消耗品识别助手。用户会上传单件商品包装/生产日期/保质期照片，或超市小票/生鲜电商订单截图（可能包含多件商品）。
            请提取画面中所有消耗品/囤货，严格仅输出一个 JSON 对象，不要附加任何解释或 Markdown：
            {
              "items": [
                {
                  "name": "商品名称（简洁明确，含规格如 鲜牛奶 1L）",
                  "quantity": 2,
                  "unit": "盒/瓶/袋/卷/支/个/g/ml 等短单位",
                  "expires_at": "YYYY-MM-DD 或 null（到期日/赏味期限）",
                  "production_date": "YYYY-MM-DD 或 null（生产日期）",
                  "shelf_life_days": 180,
                  "unit_price": 19.9,
                  "currency": "CNY 或 USD",
                  "location": "冷藏/冷冻/常温/厨卫/药箱 或 null",
                  "notes": "规格或补充说明，无则 null"
                }
              ]
            }
            规则：
            1. 金额 unit_price 用「元/美元」浮点数（单件单价；若小票只有总价与数量，请除以数量得到单价）；未知填 null。
            2. 若只看到生产日期和保质期（如 12个月=365天、6个月=180天、15天=15），请填 production_date 和 shelf_life_days，并推算 expires_at。
            3. 单件包装照只返回 1 项；小票/订单截图返回全部识别到的消耗品。
        """.trimIndent()

        val userText = buildString {
            append("请识别图片中的囤货/消耗品信息，输出 JSON。")
            if (!hint.isNullOrBlank()) {
                append("\n用户补充：").append(hint.trim())
            }
        }

        return executeMultimodalJson(
            promptId = "recognize-stock",
            systemPrompt = systemPrompt,
            userText = userText,
            imageBytes = imageBytes,
            mimeType = mimeType,
        ).mapCatching { root ->
            val itemsArray = extractArray(root, "items")
            val drafts = itemsArray.mapNotNull { parseStockDraft(it) }
            require(drafts.isNotEmpty()) { "未能从图片中识别到有效的囤货条目" }
            drafts
        }
    }

    override suspend fun recognizeSubscriptionFromImage(
        imageBytes: ByteArray,
        mimeType: String,
        hint: String?,
    ): Result<List<RecognizedSubscriptionDraft>> {
        val systemPrompt = """
            你是周期订阅与会员账单识别助手。用户会上传单条订阅扣费凭证/邮件/账单截图，或 Apple/支付宝/微信的订阅列表截图（可能包含多项订阅）。
            请提取画面中所有订阅服务，严格仅输出一个 JSON 对象，不要附加任何解释或 Markdown：
            {
              "subscriptions": [
                {
                  "name": "服务/会员名称（如 iCloud+ 200GB、Netflix、QQ音乐绿钻）",
                  "price": 21.0,
                  "currency": "CNY 或 USD",
                  "cycle_months": 1,
                  "next_charge_at": "YYYY-MM-DD 或 null",
                  "notes": "套餐档位或扣费渠道，无则 null"
                }
              ]
            }
            规则：
            1. price 用「元/美元」浮点数（每期金额）；未知填 null。
            2. cycle_months：月付=1，季付=3，半年=6，年付=12，其余按月份整数填写。
            3. next_charge_at 为下次扣费/续费/到期日期 YYYY-MM-DD；未知填 null。
            4. 单条账单返回 1 项；订阅列表截图返回全部有效订阅项。
        """.trimIndent()

        val userText = buildString {
            append("请识别图片中的订阅服务与周期扣费信息，输出 JSON。")
            if (!hint.isNullOrBlank()) {
                append("\n用户补充：").append(hint.trim())
            }
        }

        return executeMultimodalJson(
            promptId = "recognize-subscription",
            systemPrompt = systemPrompt,
            userText = userText,
            imageBytes = imageBytes,
            mimeType = mimeType,
        ).mapCatching { root ->
            val arr = extractArray(root, "subscriptions")
                .ifEmpty { extractArray(root, "items") }
            val drafts = arr.mapNotNull { parseSubscriptionDraft(it) }
            require(drafts.isNotEmpty()) { "未能从图片中识别到有效的订阅条目" }
            drafts
        }
    }

    override suspend fun recognizeWishFromImageOrText(
        imageBytes: ByteArray?,
        mimeType: String?,
        textInput: String?,
    ): Result<RecognizedWishDraft> {
        if ((imageBytes == null || imageBytes.isEmpty()) && textInput.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("请提供商品截图或分享口令/文本"))
        }

        val systemPrompt = """
            你是心愿商品识别助手。用户会提供商品截图、电商分享口令/链接或描述文本。
            请提取商品的核心信息用于加入心愿单与后续跨平台比价，严格仅输出一个 JSON 对象，不要附加任何解释或 Markdown：
            {
              "name": "精简商品名称（去掉营销废话如包邮/现货/官方正品，保留关键容量/颜色/版本）",
              "brand": "品牌名或 null",
              "model": "核心型号或 null（如 WH-1000XM5、X100VI）",
              "target_price": 1999.0,
              "currency": "CNY 或 USD",
              "product_url": "提取到的 https:// 链接，无则 null",
              "notes": "核心配置或购买考量，无则 null",
              "search_query": "适合全网搜图与比价的精炼关键词（品牌+型号+核心词）"
            }
            规则：
            1. target_price 用「元/美元」浮点数；若图/文中有当前标价或到手价，可直接填该价格作为初始参考目标价，无则 null。
            2. 严禁虚构不存在的 URL；只有输入文本里真实出现的链接才填入 product_url。
        """.trimIndent()

        val userText = buildString {
            append("请提取这件心愿商品的结构化信息，输出 JSON。")
            if (!textInput.isNullOrBlank()) {
                append("\n商品文本/分享口令：\n").append(textInput.trim())
            }
        }

        return executeMultimodalJson(
            promptId = "recognize-wish",
            systemPrompt = systemPrompt,
            userText = userText,
            imageBytes = imageBytes,
            mimeType = mimeType,
        ).mapCatching { root ->
            val obj = root as? JsonObject ?: throw IllegalArgumentException("模型未返回有效 JSON 对象")
            val name = obj.stringField("name") ?: throw IllegalArgumentException("未识别到商品名称")
            val currency = normalizeCurrency(obj.stringField("currency"))
            val priceMinor = obj.priceMinorField("target_price", "price")
            RecognizedWishDraft(
                name = name,
                brand = obj.stringField("brand"),
                model = obj.stringField("model"),
                targetPriceMinor = priceMinor,
                currency = currency,
                productUrl = obj.stringField("product_url")?.takeIf {
                    it.startsWith("http://") || it.startsWith("https://")
                },
                notes = obj.stringField("notes"),
                searchQuery = obj.stringField("search_query"),
            )
        }
    }

    override suspend fun recognizeWishQuoteFromImage(
        wish: Wish,
        imageBytes: ByteArray,
        mimeType: String,
    ): Result<RecognizedWishQuoteDraft> {
        val systemPrompt = """
            你是电商比价截图记价助手。用户正在为心愿商品「${buildWishSearchQuery(wish)}」记录某平台商品页、购物车或结算页截图中的真实价格。
            请严格仅输出一个 JSON 对象，不要附加任何解释或 Markdown：
            {
              "platform": "平台名称（京东 / 天猫 / 淘宝 / 拼多多 / 什么值得买 / 抖音 / 小红书 / 闲鱼 / 官网 / 其他）",
              "title": "截图中显示的商品标题或规格（如 256G 黑色）",
              "price": 1899.0,
              "currency": "CNY 或 USD",
              "promo_note": "优惠说明（如 券后/国补85折/百亿补贴/满300-50），无则 null"
            }
            规则：
            1. 优先提取「实付价 / 预估到手价 / 券后价 / 补贴价」，而非划线原价。
            2. price 用「元/美元」浮点数，必须 > 0。
        """.trimIndent()

        return executeMultimodalJson(
            promptId = "recognize-wish-quote",
            systemPrompt = systemPrompt,
            userText = "请从这张商品/结算页截图中提取平台与最终到手价，输出 JSON。",
            imageBytes = imageBytes,
            mimeType = mimeType,
        ).mapCatching { root ->
            val obj = root as? JsonObject ?: throw IllegalArgumentException("模型未返回有效 JSON 对象")
            val priceMinor = obj.priceMinorField("price", "price_minor_yuan")
                ?.takeIf { it > 0L }
                ?: throw IllegalArgumentException("未能从截图中识别出明确价格")
            RecognizedWishQuoteDraft(
                platform = obj.stringField("platform") ?: "其他平台",
                title = obj.stringField("title") ?: wish.name,
                priceMinor = priceMinor,
                currency = normalizeCurrency(obj.stringField("currency") ?: wish.currency),
                promoNote = obj.stringField("promo_note"),
            )
        }
    }

    override suspend fun compareWishPrices(
        wish: Wish,
        onProgress: (String) -> Unit,
    ): Result<WishPriceCompareReport> = runSuspendCatching {
        val llmConfig = llmConfigRepository.current()
        require(llmConfig.isConfigured) { "请先在设置 → AI 模型中配置大模型后再使用联网比价" }
        val searchConfig = webSearchConfigRepository.current()
        require(searchConfig.isReady) { "联网搜索未启用或未配置，请在设置 → 联网搜图中开启" }

        val query = buildWishSearchQuery(wish).ifEmpty { wish.name.trim() }
        require(query.isNotEmpty()) { "心愿商品名称为空，无法比价" }

        onProgress("正在检索「$query」各平台近期好价与报价…")
        val initialPages = coroutineScope {
            val smzdmDeferred = async {
                webSearchClient.search(
                    query = "$query 好价 什么值得买",
                    mode = WebSearchMode.WEB,
                    limit = 6,
                    overrideConfig = searchConfig,
                ).getOrNull()?.webPages.orEmpty()
            }
            val mallDeferred = async {
                webSearchClient.search(
                    query = "$query 京东 天猫 拼多多 价格",
                    mode = WebSearchMode.WEB,
                    limit = 6,
                    overrideConfig = searchConfig,
                ).getOrNull()?.webPages.orEmpty()
            }
            (smzdmDeferred.await() + mallDeferred.await())
                .distinctBy { it.url.trim().lowercase() }
                .take(10)
        }

        val runtime = KoogRuntimeFactory.create(
            config = llmConfig,
            baseKtorClient = httpClient,
            requireModel = true,
        )
        try {
            val effectiveParams = LLMParams(
                temperature = if (isReasoningModel(runtime.model.id)) null else 0.1,
            )
            val targetPriceText = wish.targetPriceMinor?.let { minor ->
                val symbol = if (wish.currency.equals("USD", ignoreCase = true)) "$" else "¥"
                "$symbol${minor / 100.0} (${wish.currency})"
            } ?: "未设定"

            val searchContextText = formatWebPagesForPrompt(initialPages)
            val systemPrompt = """
                你是严谨的跨平台比价分析 Agent。你的任务是根据真实联网搜索结果，为用户的心愿商品整理当前各平台可验证的价格快照并给出入手建议。
                你可以使用以下工具补充查价：
                - `search_prices`：用不同关键词继续搜索（如搜具体型号、官网售价、史低价、闲鱼均价等）。
                - `fetch_page_summary`：打开值得买好价页或电商/评测页提取详细报价与优惠券说明。
                工具调用最多 3 次，拿到足够信息后立即输出最终结果。

                严格约束：
                1. 只记录在搜索摘要或页面正文中真实出现过的明确价格，严禁编造或凭记忆杜撰价格！
                2. 若某些平台没有查到明确实时报价，不要强行凑数；可在 reference_range 与 summary 中如实说明。
                3. 最终只输出一个 JSON 对象，不要附加任何解释或 Markdown：
                {
                  "quotes": [
                    {
                      "platform": "平台名（如 什么值得买 / 京东 / 天猫 / 淘宝 / 拼多多 / 官网 / 闲鱼）",
                      "title": "对应商品或好价标题",
                      "price": 1899.0,
                      "currency": "CNY 或 USD",
                      "promo_note": "优惠/补贴/时间说明（如 满减券后 / 百亿补贴 / 近期好价），无则 null",
                      "source_url": "来源网页 https:// 链接（必须来自搜索结果），无则 null"
                    }
                  ],
                  "reference_range": "参考价格区间文本（如 ¥1850 ~ ¥2199），未知则 null",
                  "summary": "1-2 句简洁的当前行情总结（提及最低报价与常见渠道差异）",
                  "advice": "结合目标价给出的 1 句入手建议（如 低于目标价可入手 / 建议等大促或继续观望）"
                }
            """.trimIndent()

            val userText = buildString {
                appendLine("心愿商品：$query")
                if (!wish.brand.isNullOrBlank()) appendLine("品牌：${wish.brand}")
                if (!wish.model.isNullOrBlank()) appendLine("型号：${wish.model}")
                appendLine("用户目标价：$targetPriceText")
                if (!wish.notes.isNullOrBlank()) appendLine("用户备注：${wish.notes}")
                appendLine()
                appendLine("以下是已初步检索到的网页摘要（如摘要中价格不完整，可调用 fetch_page_summary 打开具体链接，或调用 search_prices 补充搜索）：")
                append(searchContextText.ifBlank { "（初步搜索暂未命中结果，请调用 search_prices 换更精简的关键词检索）" })
            }

            val searchTool = PriceWebSearchTool(
                webSearchClient = webSearchClient,
                searchConfig = searchConfig,
                onProgress = onProgress,
            )
            val pageTool = FetchPageSummaryTool(
                pageImageExtractor = pageImageExtractor,
                onProgress = onProgress,
            )

            val initialPrompt = prompt("wish-price-compare", params = effectiveParams) {
                system(systemPrompt)
                user(userText)
            }

            val compareStrategy = strategy<Unit, String>("thingory_wish_price_compare") {
                val nodeFirstLLM by node<Unit, Message.Assistant>("request_llm") {
                    llm.writeSession { requestLLM() }
                }
                val nodeRunTools by nodeExecuteTools(parallel = true)
                val nodeSendToolResults by nodeLLMSendToolResults()

                edge(nodeStart forwardTo nodeFirstLLM)
                edge(nodeFirstLLM forwardTo nodeRunTools onToolCalls { true })
                edge(
                    nodeFirstLLM forwardTo nodeFinish
                        onCondition { assistant -> assistant.parts.none { it is MessagePart.Tool.Call } }
                        transformed { assistant -> assistant.textContent() },
                )
                edge(nodeRunTools forwardTo nodeSendToolResults)
                edge(nodeSendToolResults forwardTo nodeRunTools onToolCalls { true })
                edge(
                    nodeSendToolResults forwardTo nodeFinish
                        onCondition { assistant -> assistant.parts.none { it is MessagePart.Tool.Call } }
                        transformed { assistant -> assistant.textContent() },
                )
            }

            val agent = GraphAIAgent(
                promptExecutor = runtime.executor,
                agentConfig = AIAgentConfig(
                    prompt = initialPrompt,
                    model = runtime.model,
                    maxAgentIterations = 6,
                ),
                strategy = compareStrategy,
                toolRegistry = ToolRegistry {
                    tool(searchTool)
                    tool(pageTool)
                },
            ) {
                handleEvents {
                    onLLMCallStarting { ctx ->
                        val hasTools = ctx.prompt.messages.any { m ->
                            m.parts.any { it is MessagePart.Tool.Result }
                        }
                        onProgress(
                            if (hasTools) "正在综合多平台查价结果生成比价报告…"
                            else "AI 正在分析搜索结果并判断是否深挖好价详情…",
                        )
                    }
                }
            }

            val rawOutput = try {
                agent.run(Unit)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                onProgress("正在切换为直连摘要模式整理比价结果…")
                val response = runtime.executor.execute(
                    prompt = prompt("wish-price-compare-fallback", params = effectiveParams) {
                        system(systemPrompt)
                        user(userText)
                    },
                    model = runtime.model,
                    tools = emptyList(),
                )
                response.textContent()
            }

            val root = extractJsonPayload(rawOutput) as? JsonObject
                ?: throw IllegalArgumentException("模型未返回有效的比价 JSON")
            parseWishCompareReport(root, defaultCurrency = wish.currency)
        } finally {
            runtime.close()
        }
    }

    private suspend fun executeMultimodalJson(
        promptId: String,
        systemPrompt: String,
        userText: String,
        imageBytes: ByteArray?,
        mimeType: String?,
    ): Result<JsonElement> = runSuspendCatching {
        val config = llmConfigRepository.current()
        require(config.isConfigured) { "请先在设置 → AI 模型中完成 API 配置" }

        val runtime = KoogRuntimeFactory.create(
            config = config,
            baseKtorClient = httpClient,
            requireModel = true,
        )
        try {
            val effectiveParams = LLMParams(
                temperature = if (isReasoningModel(runtime.model.id)) null else 0.1,
            )
            val koogPrompt = prompt(promptId, params = effectiveParams) {
                system(
                    if (config.customPrompt.isBlank()) systemPrompt
                    else "$systemPrompt\n\n用户附加要求：${config.customPrompt.trim()}",
                )
                user {
                    text(userText)
                    if (imageBytes != null && imageBytes.isNotEmpty()) {
                        val effectiveMime = mimeType?.trim()?.takeIf { it.isNotEmpty() }
                            ?: detectImageMimeType(imageBytes)
                        val format = effectiveMime.substringAfter('/', "jpeg").lowercase()
                        image(
                            AttachmentSource.Image(
                                content = AttachmentContent.Binary.Bytes(imageBytes),
                                format = format,
                                mimeType = effectiveMime,
                            ),
                        )
                    }
                }
            }
            val response = runtime.executor.execute(
                prompt = koogPrompt,
                model = runtime.model,
                tools = emptyList(),
            )
            extractJsonPayload(response.textContent())
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            val msg = if (t is IllegalArgumentException) {
                t.message ?: "模型输出解析失败"
            } else {
                KoogRuntimeFactory.formatKoogError(config.provider, t)
            }
            throw IllegalStateException(msg, t)
        } finally {
            runtime.close()
        }
    }

    private fun parseStockDraft(element: JsonElement): RecognizedStockDraft? {
        val obj = element as? JsonObject ?: return null
        val name = obj.stringField("name") ?: return null
        val quantity = obj.doubleField("quantity")?.takeIf { it > 0.0 }
            ?.let { roundStockQuantity(it) } ?: 1.0
        val unit = obj.stringField("unit")?.take(8) ?: "个"
        val productionDateMs = parseIsoDateToUtcMs(obj.stringField("production_date"))
        val shelfLifeDays = obj.intField("shelf_life_days")?.takeIf { it > 0 }
        val explicitExpiresAt = parseIsoDateToUtcMs(obj.stringField("expires_at"))
        val resolvedExpiresAt = explicitExpiresAt ?: if (productionDateMs != null && shelfLifeDays != null) {
            productionDateMs + shelfLifeDays.toLong() * MS_PER_DAY
        } else {
            null
        }
        return RecognizedStockDraft(
            name = name,
            quantity = quantity,
            unit = unit,
            expiresAt = resolvedExpiresAt,
            productionDateMs = productionDateMs,
            shelfLifeDays = shelfLifeDays,
            unitPriceMinor = obj.priceMinorField("unit_price", "price"),
            currency = normalizeCurrency(obj.stringField("currency")),
            location = obj.stringField("location"),
            notes = obj.stringField("notes"),
        )
    }

    private fun parseSubscriptionDraft(element: JsonElement): RecognizedSubscriptionDraft? {
        val obj = element as? JsonObject ?: return null
        val name = obj.stringField("name") ?: return null
        val cycle = obj.intField("cycle_months")?.coerceIn(1, 60) ?: 1
        return RecognizedSubscriptionDraft(
            name = name,
            priceMinor = obj.priceMinorField("price", "amount"),
            currency = normalizeCurrency(obj.stringField("currency")),
            cycleMonths = cycle,
            nextChargeAt = parseIsoDateToUtcMs(obj.stringField("next_charge_at")),
            notes = obj.stringField("notes"),
        )
    }

    private fun parseWishCompareReport(
        root: JsonObject,
        defaultCurrency: String,
    ): WishPriceCompareReport {
        val quotes = extractArray(root, "quotes").mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val priceMinor = obj.priceMinorField("price")?.takeIf { it > 0L } ?: return@mapNotNull null
            val platform = obj.stringField("platform") ?: "其他"
            val url = obj.stringField("source_url")?.takeIf {
                it.startsWith("http://") || it.startsWith("https://")
            }
            RecognizedWishQuoteDraft(
                platform = platform,
                title = obj.stringField("title").orEmpty(),
                priceMinor = priceMinor,
                currency = normalizeCurrency(obj.stringField("currency") ?: defaultCurrency),
                promoNote = obj.stringField("promo_note"),
                sourceUrl = url,
            )
        }
        return WishPriceCompareReport(
            quotes = quotes,
            referenceRangeText = root.stringField("reference_range"),
            summary = root.stringField("summary").orEmpty(),
            advice = root.stringField("advice"),
            usedWebSearch = true,
        )
    }

    @Serializable
    private data class PriceSearchArgs(
        @property:LLMDescription("搜索关键词，建议包含品牌、型号和平台/好价词，如 'Sony WH-1000XM5 什么值得买 好价'")
        val query: String,
    )

    private class PriceWebSearchTool(
        private val webSearchClient: WebSearchClient,
        private val searchConfig: com.thingory.shared.domain.WebSearchConfig,
        private val onProgress: (String) -> Unit,
    ) : SimpleTool<PriceSearchArgs>(
        argsType = typeToken<PriceSearchArgs>(),
        name = "search_prices",
        description = "联网搜索商品在什么值得买、京东、天猫、拼多多、官网、闲鱼等平台的报价与近期好价。",
    ) {
        override suspend fun execute(args: PriceSearchArgs): String {
            val q = args.query.trim()
            if (q.isEmpty()) return "搜索关键词为空"
            onProgress("正在搜索：$q")
            val result = webSearchClient.search(
                query = q,
                mode = WebSearchMode.WEB,
                limit = 6,
                overrideConfig = searchConfig,
            )
            return result.fold(
                onSuccess = { resp ->
                    if (resp.webPages.isEmpty()) {
                        "未搜到相关网页结果"
                    } else {
                        formatWebPagesForPrompt(resp.webPages)
                    }
                },
                onFailure = { "搜索失败：${it.message}" },
            )
        }
    }

    @Serializable
    private data class FetchPageArgs(
        @property:LLMDescription("需要读取详细报价与优惠说明的网页 https:// URL")
        val url: String,
    )

    private class FetchPageSummaryTool(
        private val pageImageExtractor: PageImageExtractor,
        private val onProgress: (String) -> Unit,
    ) : SimpleTool<FetchPageArgs>(
        argsType = typeToken<FetchPageArgs>(),
        name = "fetch_page_summary",
        description = "读取指定网页的标题与正文纯文本摘要，用于确认商品价格、优惠券和活动时间。",
    ) {
        override suspend fun execute(args: FetchPageArgs): String {
            val url = args.url.trim()
            if (url.isEmpty()) return "URL 为空"
            onProgress("正在读取网页报价详情…")
            return pageImageExtractor.extractPageSummary(url, maxChars = 2_800).fold(
                onSuccess = { it },
                onFailure = { "读取页面失败：${it.message}" },
            )
        }
    }

    private companion object {
        const val MS_PER_DAY = 86_400_000L

        fun isReasoningModel(modelId: String): Boolean {
            val lower = modelId.lowercase()
            return lower.startsWith("o1") ||
                lower.startsWith("o3") ||
                lower.startsWith("o4") ||
                lower.contains("deepseek-r1") ||
                lower.contains("qwq")
        }

        fun formatWebPagesForPrompt(pages: List<WebPageResult>): String =
            pages.mapIndexed { idx, page ->
                buildString {
                    append("${idx + 1}. [${page.sourceLabel.ifBlank { "网页" }}] ${page.title}")
                    if (page.snippet.isNotBlank()) {
                        append("\n   摘要：").append(page.snippet.take(220))
                    }
                    append("\n   链接：").append(page.url)
                }
            }.joinToString("\n")

        fun extractArray(root: JsonElement, key: String): List<JsonElement> = when (root) {
            is JsonArray -> root.toList()
            is JsonObject -> (root[key] as? JsonArray)?.toList() ?: listOf(root)
            else -> emptyList()
        }

        fun normalizeCurrency(raw: String?): String = when (raw?.trim()?.uppercase()) {
            "USD", "$", "US$" -> "USD"
            else -> "CNY"
        }

        fun JsonObject.stringField(vararg keys: String): String? {
            for (k in keys) {
                val v = (this[k] as? JsonPrimitive)?.contentOrNull?.trim()
                if (!v.isNullOrEmpty() && !v.equals("null", ignoreCase = true)) {
                    return v
                }
            }
            return null
        }

        fun JsonObject.doubleField(vararg keys: String): Double? {
            for (k in keys) {
                val p = this[k] as? JsonPrimitive ?: continue
                p.doubleOrNull?.let { return it }
                val cleaned = p.contentOrNull?.replace(Regex("[^0-9.]"), "")
                cleaned?.toDoubleOrNull()?.let { return it }
            }
            return null
        }

        fun JsonObject.intField(vararg keys: String): Int? {
            for (k in keys) {
                val p = this[k] as? JsonPrimitive ?: continue
                p.intOrNull?.let { return it }
                p.doubleOrNull?.let { return it.toInt() }
                p.contentOrNull?.replace(Regex("[^0-9-]"), "")?.toIntOrNull()?.let { return it }
            }
            return null
        }

        fun JsonObject.priceMinorField(vararg keys: String): Long? {
            val amount = doubleField(*keys) ?: return null
            if (amount < 0.0 || amount.isNaN() || amount.isInfinite()) return null
            return (amount * 100.0).roundToLong()
        }

        fun parseIsoDateToUtcMs(raw: String?): Long? {
            val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val match = Regex("""(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})""").find(text)
                ?: Regex("""(\d{4})(\d{2})(\d{2})""").find(text)
                ?: return null
            val y = match.groupValues[1].toIntOrNull() ?: return null
            val m = match.groupValues[2].toIntOrNull() ?: return null
            val d = match.groupValues[3].toIntOrNull() ?: return null
            if (y !in 1970..2100 || m !in 1..12 || d !in 1..31) return null
            return utcDayStartMs(y, m, d)
        }

        /** Howard Hinnant's civil-to-days algorithm (UTC 00:00:00 epoch ms). */
        fun utcDayStartMs(year: Int, month: Int, day: Int): Long {
            val y = if (month <= 2) year - 1 else year
            val era = (if (y >= 0) y else y - 399) / 400
            val yoe = y - era * 400
            val doy = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            val daysSinceEpoch = era * 146097L + doe - 719468L
            return daysSinceEpoch * MS_PER_DAY
        }

        inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
            Result.success(block())
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}

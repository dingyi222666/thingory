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
import ai.koog.serialization.JSONObject
import ai.koog.serialization.JSONPrimitive
import ai.koog.serialization.typeToken
import com.thingory.core.network.ParsedReceipt
import com.thingory.core.network.ParsedReceiptItem
import com.thingory.core.network.buildCoverAiRecognitionSystemPrompt
import com.thingory.core.network.buildCoverAiRecognitionUserMessage
import com.thingory.core.network.buildCoverSearchQueryPrompt
import com.thingory.core.network.buildIntakeUserMessage
import com.thingory.core.network.buildParsePrompt
import com.thingory.core.network.detectImageMimeType
import com.thingory.core.network.extractJsonPayload
import com.thingory.core.network.normalizeRawParseResult
import com.thingory.core.network.stripThinkingTags
import com.thingory.core.network.search.PageImageExtractor
import com.thingory.core.network.search.WebSearchClient
import com.thingory.core.network.search.canonicalImageKey
import com.thingory.shared.domain.LlmConfig
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.WebPageResult
import com.thingory.shared.domain.WebSearchConfig
import com.thingory.shared.domain.WebSearchMode
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/**
 * Koog 多模态入库 Agent 向外实时广播的活动事件流（供顶部灵动胶囊与实时日志面板消费）。
 */
sealed interface KoogIntakeEvent {
    data class Started(val modelId: String) : KoogIntakeEvent
    data class AnalyzingImage(val message: String) : KoogIntakeEvent
    data class ToolStarted(val toolName: String, val queryOrUrl: String) : KoogIntakeEvent
    data class ToolFinished(
        val toolName: String,
        val summary: String,
        val previewThumbnails: List<String> = emptyList(),
    ) : KoogIntakeEvent
    data class ToolFailed(val toolName: String, val reason: String) : KoogIntakeEvent
    data class Synthesizing(val message: String) : KoogIntakeEvent
    data class Warning(val message: String) : KoogIntakeEvent
    data class LlmNote(val text: String) : KoogIntakeEvent
}

/**
 * Koog 多模态入库 Agent 执行产物：
 * - [parsed]：严格清洗归一化后的订单/实物解析结果（保留 `box_2d` 本地裁切坐标）；
 * - [candidatesByItemIndex]：按商品下标归集的防幻觉 Side-Channel 候选商品图；
 * - [searchQueriesByItemIndex]：每件商品使用的精炼搜索词（供封面挑选面板预填改词重搜）。
 */
data class KoogIntakeResult(
    val parsed: ParsedReceipt,
    val candidatesByItemIndex: Map<Int, List<ProductImageCandidate>>,
    val searchQueriesByItemIndex: Map<Int, String>,
)

/**
 * Koog 多模态「看图识品 + 联网搜图」执行产物：
 * - [searchQuery]：最终用于检索该商品的精准搜索词（供封面挑选面板预填改词重搜）；
 * - [candidates]：防幻觉旁路收集并去重后的高清候选商品图列表。
 */
data class KoogCoverSearchResult(
    val searchQuery: String,
    val candidates: List<ProductImageCandidate>,
)

/**
 * Thingory 多模态入库与搜图词提炼 Agent（100% 基于 JetBrains Koog 1.5.0）。
 *
 * - 当联网搜索就绪（`searchConfig.isReady`）时：运行 `GraphAIAgent` + KMP 安全的 `SimpleTool`
 *   （`web_search` 与 `fetch_page_images`）+ `CandidateCollector` 防幻觉旁路 + `handleEvents` 实时事件流；
 * - 当所选视觉模型不支持 Function Calling 或漏搜部分商品时：优雅降级至 Koog `executor.execute(..., tools = emptyList())`
 *   并由客户端自动补齐候选商品图与网页主图；
 * - 当用户关闭联网搜索时：仍由 Koog `executor.execute` 单轮解析图片，全链零手写 LLM HTTP 代码。
 */
class ThingoryIntakeAgent(
    private val httpClient: HttpClient,
    private val webSearchClient: WebSearchClient,
    private val pageImageExtractor: PageImageExtractor,
) {

    suspend fun runImageIntake(
        config: LlmConfig,
        searchConfig: WebSearchConfig,
        imageBytes: ByteArray,
        mimeType: String,
        mode: String,
        userPrompt: String?,
        categoryNames: List<String>,
        onEvent: (KoogIntakeEvent) -> Unit,
    ): Result<KoogIntakeResult> {
        if (imageBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("图片数据为空，请重新选择图片"))
        }

        val runtime = try {
            KoogRuntimeFactory.create(
                config = config,
                baseKtorClient = httpClient,
                requireModel = true,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return Result.failure(t)
        }

        val effectiveMime = mimeType.trim().ifEmpty { detectImageMimeType(imageBytes) }
        val format = effectiveMime.substringAfter('/', "jpeg").lowercase()
        val effectiveParams = LLMParams(
            temperature = if (isReasoningModel(runtime.model.id)) null else 0.1,
        )

        return try {
            if (!searchConfig.isReady) {
                onEvent(KoogIntakeEvent.Started(runtime.model.id))
                onEvent(KoogIntakeEvent.AnalyzingImage("正在识别画面中的商品与价格信息…"))
                val rawText = executeDirectVisionParse(
                    runtime = runtime,
                    imageBytes = imageBytes,
                    mimeType = effectiveMime,
                    format = format,
                    modeHint = mode,
                    userPrompt = userPrompt,
                    customPrompt = config.customPrompt,
                    categoryNames = categoryNames,
                    params = effectiveParams,
                )
                val parsed = normalizeRawParseResult(extractJsonPayload(rawText))
                return Result.success(
                    KoogIntakeResult(
                        parsed = parsed,
                        candidatesByItemIndex = emptyMap(),
                        searchQueriesByItemIndex = emptyMap(),
                    ),
                )
            }

            // 联网搜索就绪：启动 Koog 1.5.0 GraphAIAgent
            val collector = CandidateCollector()
            val webSearchTool = WebSearchTool(
                webSearchClient = webSearchClient,
                searchConfig = searchConfig,
                collector = collector,
            )
            val fetchPageImagesTool = FetchPageImagesTool(
                pageImageExtractor = pageImageExtractor,
                collector = collector,
            )

            val systemPrompt = buildParsePrompt(
                categories = categoryNames,
                customPrompt = config.customPrompt,
                enableWebSearchTools = true,
            )
            val userText = buildIntakeUserMessage(
                modeHint = mode,
                userPrompt = userPrompt,
                enableWebSearchTools = true,
            )

            val initialPrompt = prompt("thingory-intake", params = effectiveParams) {
                system(systemPrompt)
                user {
                    text(userText)
                    image(
                        AttachmentSource.Image(
                            content = AttachmentContent.Binary.Bytes(imageBytes),
                            format = format,
                            mimeType = effectiveMime,
                        ),
                    )
                }
            }

            val intakeStrategy = strategy<Unit, String>("thingory_multimodal_intake") {
                val nodeFirstLLM by node<Unit, Message.Assistant>("request_vlm") {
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

            val agentConfig = AIAgentConfig(
                prompt = initialPrompt,
                model = runtime.model,
                maxAgentIterations = MAX_AGENT_ITERATIONS,
            )

            val agent = GraphAIAgent(
                promptExecutor = runtime.executor,
                agentConfig = agentConfig,
                strategy = intakeStrategy,
                toolRegistry = ToolRegistry {
                    tool(webSearchTool)
                    tool(fetchPageImagesTool)
                },
            ) {
                handleEvents {
                    onAgentStarting {
                        onEvent(KoogIntakeEvent.Started(modelId = runtime.model.id))
                    }
                    onLLMCallStarting { ctx ->
                        val hasToolResults = ctx.prompt.messages.any { msg ->
                            msg.parts.any { it is MessagePart.Tool.Result }
                        }
                        onEvent(
                            if (!hasToolResults) {
                                KoogIntakeEvent.AnalyzingImage("正在识别画面中的商品、价格与主体位置…")
                            } else {
                                KoogIntakeEvent.Synthesizing("正在结合搜索结果整理入库数据…")
                            },
                        )
                    }
                    onLLMCallCompleted { ctx ->
                        val text = stripThinkingTags(ctx.response?.textContent().orEmpty()).trim()
                        if (text.isNotEmpty() && !text.startsWith("{") && !text.startsWith("```")) {
                            onEvent(KoogIntakeEvent.LlmNote(text.take(120)))
                        }
                    }
                    onToolCallStarting { ctx ->
                        val target = ctx.toolArgs.extractQueryOrUrl()
                        onEvent(
                            KoogIntakeEvent.ToolStarted(
                                toolName = ctx.toolName,
                                queryOrUrl = target,
                            ),
                        )
                    }
                    onToolCallCompleted { ctx ->
                        val target = ctx.toolArgs.extractQueryOrUrl()
                        val rawResult = (ctx.toolResult as? JSONPrimitive)?.content
                            ?: ctx.toolResult?.toString().orEmpty()
                        val summary = rawResult.lineSequence().firstOrNull()?.trim().orEmpty()
                            .ifEmpty { "工具调用已完成" }
                        val previews = collector.consumePreviewThumbnails(ctx.toolName, target)
                        onEvent(
                            KoogIntakeEvent.ToolFinished(
                                toolName = ctx.toolName,
                                summary = summary,
                                previewThumbnails = previews,
                            ),
                        )
                    }
                    onToolCallFailed { ctx ->
                        onEvent(
                            KoogIntakeEvent.ToolFailed(
                                toolName = ctx.toolName,
                                reason = ctx.message.ifBlank { ctx.error?.message ?: "工具调用失败" },
                            ),
                        )
                    }
                }
            }

            val parsed = try {
                val rawOutput = agent.run(Unit)
                normalizeRawParseResult(extractJsonPayload(rawOutput))
            } catch (c: CancellationException) {
                throw c
            } catch (agentError: Throwable) {
                // 所选视觉模型不支持 Function Calling 或未返回有效 JSON 时优雅回退为单轮视觉解析 + 客户端补搜
                onEvent(
                    KoogIntakeEvent.Warning(
                        "当前模型工具调用未完成，已自动切换为「视觉识别 + 联网补搜」模式",
                    ),
                )
                onEvent(KoogIntakeEvent.AnalyzingImage("正在识别画面中的商品与价格信息…"))
                val fallbackRaw = executeDirectVisionParse(
                    runtime = runtime,
                    imageBytes = imageBytes,
                    mimeType = effectiveMime,
                    format = format,
                    modeHint = mode,
                    userPrompt = userPrompt,
                    customPrompt = config.customPrompt,
                    categoryNames = categoryNames,
                    params = effectiveParams,
                )
                normalizeRawParseResult(extractJsonPayload(fallbackRaw))
            }

            // 客户端自动补搜兜底：若任意商品尚未收集到候选图，使用 brand+model+name 补搜并按需嗅探网页主图
            backfillMissingCandidates(
                items = parsed.items,
                searchConfig = searchConfig,
                collector = collector,
                onEvent = onEvent,
            )

            Result.success(
                KoogIntakeResult(
                    parsed = parsed,
                    candidatesByItemIndex = collector.snapshotCandidates(),
                    searchQueriesByItemIndex = collector.snapshotQueries(parsed.items),
                ),
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            val message = if (t is IllegalArgumentException) {
                t.message ?: "模型输出解析失败"
            } else {
                KoogRuntimeFactory.formatKoogError(config.provider, t)
            }
            Result.failure(IllegalStateException(message, t))
        } finally {
            runtime.close()
        }
    }

    /**
     * Koog 多模态「看图识品 + 联网搜图」（100% 走 Koog 1.5.0）：
     * - 当提供 [existingImageBytes] 时，启动 `GraphAIAgent` 携带图片 + 名称/备注上下文，自主调用
     *   `web_search` 与 `fetch_page_images` 收集高清官方/电商候选商品图，并输出最精准的搜索词；
     * - 当模型不支持 Tool Calling 或未直接调用工具时，优雅降级为 Koog 单轮看图识别搜索词 + 客户端联网补搜；
     * - 当无现图（[existingImageBytes] 为空）时，结合 [itemName] 与 [notes] 执行 AI 增强搜图。
     */
    suspend fun runCoverAiSearch(
        config: LlmConfig,
        searchConfig: WebSearchConfig,
        itemName: String,
        notes: String?,
        existingImageBytes: ByteArray?,
        mimeType: String?,
        onEvent: (KoogIntakeEvent) -> Unit,
    ): Result<KoogCoverSearchResult> {
        if (!searchConfig.isReady) {
            return Result.failure(IllegalStateException("请先在「设置 → 联网与搜图」中开启联网搜索"))
        }

        val runtime = try {
            KoogRuntimeFactory.create(
                config = config,
                baseKtorClient = httpClient,
                requireModel = true,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return Result.failure(t)
        }

        val nonEmptyImageBytes = existingImageBytes?.takeIf { it.isNotEmpty() }
        val hasImage = nonEmptyImageBytes != null
        val cleanName = itemName.trim()
        val cleanNotes = notes?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveMime = nonEmptyImageBytes?.let { bytes ->
            mimeType?.trim()?.takeIf { it.isNotEmpty() } ?: detectImageMimeType(bytes)
        }
        val format = effectiveMime?.substringAfter('/', "jpeg")?.lowercase()
        val effectiveParams = LLMParams(
            temperature = if (isReasoningModel(runtime.model.id)) null else 0.1,
        )

        return try {
            val collector = CandidateCollector()
            val webSearchTool = WebSearchTool(
                webSearchClient = webSearchClient,
                searchConfig = searchConfig,
                collector = collector,
                finalOutputHint = "最终精准搜索词",
            )
            val fetchPageImagesTool = FetchPageImagesTool(
                pageImageExtractor = pageImageExtractor,
                collector = collector,
                finalOutputHint = "最终精准搜索词",
            )

            val systemPrompt = buildCoverAiRecognitionSystemPrompt(enableWebSearchTools = true)
            val userText = buildCoverAiRecognitionUserMessage(
                itemName = cleanName,
                notes = cleanNotes,
                hasExistingImage = hasImage,
                enableWebSearchTools = true,
            )

            val initialPrompt = prompt("thingory-cover-ai-search", params = effectiveParams) {
                system(systemPrompt)
                user {
                    text(userText)
                    if (hasImage && existingImageBytes != null && effectiveMime != null && format != null) {
                        image(
                            AttachmentSource.Image(
                                content = AttachmentContent.Binary.Bytes(existingImageBytes),
                                format = format,
                                mimeType = effectiveMime,
                            ),
                        )
                    }
                }
            }

            val coverSearchStrategy = strategy<Unit, String>("thingory_cover_ai_search") {
                val nodeFirstLLM by node<Unit, Message.Assistant>("request_cover_llm") {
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

            val agentConfig = AIAgentConfig(
                prompt = initialPrompt,
                model = runtime.model,
                maxAgentIterations = MAX_COVER_SEARCH_ITERATIONS,
            )

            val agent = GraphAIAgent(
                promptExecutor = runtime.executor,
                agentConfig = agentConfig,
                strategy = coverSearchStrategy,
                toolRegistry = ToolRegistry {
                    tool(webSearchTool)
                    tool(fetchPageImagesTool)
                },
            ) {
                handleEvents {
                    onAgentStarting {
                        onEvent(KoogIntakeEvent.Started(modelId = runtime.model.id))
                    }
                    onLLMCallStarting { ctx ->
                        val hasToolResults = ctx.prompt.messages.any { msg ->
                            msg.parts.any { it is MessagePart.Tool.Result }
                        }
                        onEvent(
                            if (!hasToolResults) {
                                KoogIntakeEvent.AnalyzingImage(
                                    if (hasImage) {
                                        "正在观察图片中的品牌、型号与外观款式…"
                                    } else {
                                        "正在结合名称与备注分析商品型号…"
                                    },
                                )
                            } else {
                                KoogIntakeEvent.Synthesizing("正在汇总识别结果与候选商品图…")
                            },
                        )
                    }
                    onLLMCallCompleted { ctx ->
                        val text = stripThinkingTags(ctx.response?.textContent().orEmpty()).trim()
                        if (text.isNotEmpty() && !text.startsWith("{") && !text.startsWith("```")) {
                            onEvent(KoogIntakeEvent.LlmNote(text.take(120)))
                        }
                    }
                    onToolCallStarting { ctx ->
                        val target = ctx.toolArgs.extractQueryOrUrl()
                        onEvent(
                            KoogIntakeEvent.ToolStarted(
                                toolName = ctx.toolName,
                                queryOrUrl = target,
                            ),
                        )
                    }
                    onToolCallCompleted { ctx ->
                        val target = ctx.toolArgs.extractQueryOrUrl()
                        val rawResult = (ctx.toolResult as? JSONPrimitive)?.content
                            ?: ctx.toolResult?.toString().orEmpty()
                        val summary = rawResult.lineSequence().firstOrNull()?.trim().orEmpty()
                            .ifEmpty { "工具调用已完成" }
                        val previews = collector.consumePreviewThumbnails(ctx.toolName, target)
                        onEvent(
                            KoogIntakeEvent.ToolFinished(
                                toolName = ctx.toolName,
                                summary = summary,
                                previewThumbnails = previews,
                            ),
                        )
                    }
                    onToolCallFailed { ctx ->
                        onEvent(
                            KoogIntakeEvent.ToolFailed(
                                toolName = ctx.toolName,
                                reason = ctx.message.ifBlank { ctx.error?.message ?: "工具调用失败" },
                            ),
                        )
                    }
                }
            }

            val identifiedQuery: String? = try {
                val rawOutput = agent.run(Unit)
                if (hasImage) {
                    sanitizeVisionSearchQuery(rawOutput)
                } else {
                    sanitizeRefinedSearchQuery(rawOutput, cleanName, cleanNotes)
                        ?: sanitizeVisionSearchQuery(rawOutput)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                onEvent(
                    KoogIntakeEvent.Warning(
                        if (hasImage) {
                            "当前模型未启用工具调用，已自动切换为「看图识别 + 联网搜图」模式"
                        } else {
                            "当前模型未启用工具调用，已自动切换为「AI 提炼搜索词 + 联网搜图」模式"
                        },
                    ),
                )
                onEvent(
                    KoogIntakeEvent.AnalyzingImage(
                        if (hasImage) {
                            "正在识别图片中的品牌、型号与外观款式…"
                        } else {
                            "正在提炼精准商品搜索词…"
                        },
                    ),
                )
                if (hasImage && existingImageBytes != null && effectiveMime != null && format != null) {
                    val fallbackRaw = executeDirectVisionCoverQuery(
                        runtime = runtime,
                        itemName = cleanName,
                        notes = cleanNotes,
                        imageBytes = existingImageBytes,
                        mimeType = effectiveMime,
                        format = format,
                        params = effectiveParams,
                    )
                    sanitizeVisionSearchQuery(fallbackRaw)
                } else {
                    val fallbackRaw = executeDirectTextCoverQuery(
                        runtime = runtime,
                        itemName = cleanName,
                        notes = cleanNotes,
                        params = effectiveParams,
                    )
                    sanitizeRefinedSearchQuery(fallbackRaw, cleanName, cleanNotes)
                }
            }

            val effectiveQuery = identifiedQuery
                ?: collector.snapshotQuery(0)
                ?: cleanName.ifEmpty { "商品" }

            var lastSearchError: Throwable? = null
            if (!collector.hasCandidates(0)) {
                val existingPages = collector.snapshotWebPages(0)
                if (existingPages.isNotEmpty()) {
                    backfillFromWebPages(
                        itemIndex = 0,
                        webPages = existingPages,
                        collector = collector,
                        onEvent = onEvent,
                    )
                }
            }
            if (!collector.hasCandidates(0) && effectiveQuery.isNotBlank()) {
                lastSearchError = backfillSingleCoverSearch(
                    query = effectiveQuery,
                    searchConfig = searchConfig,
                    collector = collector,
                    onEvent = onEvent,
                )
            }

            val finalCandidates = collector.snapshotCandidatesFor(0)
            if (finalCandidates.isEmpty() && lastSearchError != null) {
                return Result.failure(lastSearchError)
            }

            Result.success(
                KoogCoverSearchResult(
                    searchQuery = effectiveQuery,
                    candidates = finalCandidates,
                ),
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            val message = if (t is IllegalArgumentException) {
                t.message ?: "AI 识别商品图失败"
            } else {
                KoogRuntimeFactory.formatKoogError(config.provider, t)
            }
            Result.failure(IllegalStateException(message, t))
        } finally {
            runtime.close()
        }
    }

    /**
     * 若已配置 LLM，通过 Koog 快速将冗长含噪的电商商品名提炼为一句精准的搜图词；
     * - 若商品名本身已经简短干净（如「小米手环8」「Sony WH-1000XM5」），直接跳过 LLM 返回 `null`（使用原词直搜）；
     * - 彻底剥离推理模型的 `<think>...</think>` 思考块、Markdown 围栏与寒暄前缀，并校验核心型号与关键词重叠；
     * - 未配置、调用失败或提炼结果偏离原物品时优雅返回 `null`（调用方回退原商品名直搜）。
     */
    suspend fun refineCoverSearchQuery(
        config: LlmConfig,
        itemName: String,
        hint: String? = null,
    ): String? {
        val cleanName = itemName.trim()
        if (!config.isConfigured || cleanName.isEmpty()) return null
        if (shouldSkipCoverQueryRefinement(cleanName, hint)) return null

        val runtime = try {
            KoogRuntimeFactory.create(
                config = config,
                baseKtorClient = httpClient,
                requireModel = true,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            return null
        }

        val effectiveParams = LLMParams(
            temperature = if (isReasoningModel(runtime.model.id)) null else 0.1,
        )

        return try {
            val response = runtime.executor.execute(
                prompt = prompt("refine-cover-query", params = effectiveParams) {
                    user(buildCoverSearchQueryPrompt(itemName = cleanName, hint = hint))
                },
                model = runtime.model,
                tools = emptyList(),
            )
            sanitizeRefinedSearchQuery(
                rawOutput = response.textContent(),
                originalItemName = cleanName,
                hint = hint,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            null
        } finally {
            runtime.close()
        }
    }

    private suspend fun executeDirectVisionParse(
        runtime: KoogRuntimeBundle,
        imageBytes: ByteArray,
        mimeType: String,
        format: String,
        modeHint: String,
        userPrompt: String?,
        customPrompt: String,
        categoryNames: List<String>,
        params: LLMParams,
    ): String {
        val systemPrompt = buildParsePrompt(
            categories = categoryNames,
            customPrompt = customPrompt,
            enableWebSearchTools = false,
        )
        val userText = buildIntakeUserMessage(
            modeHint = modeHint,
            userPrompt = userPrompt,
            enableWebSearchTools = false,
        )
        val directPrompt = prompt("thingory-direct-parse", params = params) {
            system(systemPrompt)
            user {
                text(userText)
                image(
                    AttachmentSource.Image(
                        content = AttachmentContent.Binary.Bytes(imageBytes),
                        format = format,
                        mimeType = mimeType,
                    ),
                )
            }
        }
        val response = runtime.executor.execute(
            prompt = directPrompt,
            model = runtime.model,
            tools = emptyList(),
        )
        return response.textContent()
    }

    private suspend fun executeDirectVisionCoverQuery(
        runtime: KoogRuntimeBundle,
        itemName: String,
        notes: String?,
        imageBytes: ByteArray,
        mimeType: String,
        format: String,
        params: LLMParams,
    ): String {
        val systemPrompt = buildCoverAiRecognitionSystemPrompt(enableWebSearchTools = false)
        val userText = buildCoverAiRecognitionUserMessage(
            itemName = itemName,
            notes = notes,
            hasExistingImage = true,
            enableWebSearchTools = false,
        )
        val directPrompt = prompt("thingory-direct-cover-vision", params = params) {
            system(systemPrompt)
            user {
                text(userText)
                image(
                    AttachmentSource.Image(
                        content = AttachmentContent.Binary.Bytes(imageBytes),
                        format = format,
                        mimeType = mimeType,
                    ),
                )
            }
        }
        val response = runtime.executor.execute(
            prompt = directPrompt,
            model = runtime.model,
            tools = emptyList(),
        )
        return response.textContent()
    }

    private suspend fun executeDirectTextCoverQuery(
        runtime: KoogRuntimeBundle,
        itemName: String,
        notes: String?,
        params: LLMParams,
    ): String {
        val response = runtime.executor.execute(
            prompt = prompt("thingory-direct-cover-text", params = params) {
                user(buildCoverSearchQueryPrompt(itemName = itemName, hint = notes))
            },
            model = runtime.model,
            tools = emptyList(),
        )
        return response.textContent()
    }

    private suspend fun backfillSingleCoverSearch(
        query: String,
        searchConfig: WebSearchConfig,
        collector: CandidateCollector,
        onEvent: (KoogIntakeEvent) -> Unit,
    ): Throwable? {
        onEvent(KoogIntakeEvent.ToolStarted(toolName = TOOL_WEB_SEARCH, queryOrUrl = query))
        val searchResult = webSearchClient.search(
            query = query,
            mode = WebSearchMode.HYBRID,
            limit = 8,
            overrideConfig = searchConfig,
        )
        var failure: Throwable? = null
        searchResult.onSuccess { response ->
            collector.recordQuery(0, query)
            collector.recordWebPages(0, response.webPages)
            if (response.images.isNotEmpty()) {
                collector.recordImages(0, TOOL_WEB_SEARCH, query, response.images)
                onEvent(
                    KoogIntakeEvent.ToolFinished(
                        toolName = TOOL_WEB_SEARCH,
                        summary = "找到 ${response.images.size} 张候选商品图（${response.providerLabel}）",
                        previewThumbnails = response.images.take(4).map { it.thumbnailUrl },
                    ),
                )
            } else {
                onEvent(
                    KoogIntakeEvent.ToolFinished(
                        toolName = TOOL_WEB_SEARCH,
                        summary = "返回 ${response.webPages.size} 条网页结果，正在提取页面主图…",
                    ),
                )
                backfillFromWebPages(
                    itemIndex = 0,
                    webPages = response.webPages,
                    collector = collector,
                    onEvent = onEvent,
                )
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            failure = err
            onEvent(
                KoogIntakeEvent.ToolFailed(
                    toolName = TOOL_WEB_SEARCH,
                    reason = err.message ?: "联网搜图失败",
                ),
            )
        }
        return failure
    }

    private suspend fun backfillMissingCandidates(
        items: List<ParsedReceiptItem>,
        searchConfig: WebSearchConfig,
        collector: CandidateCollector,
        onEvent: (KoogIntakeEvent) -> Unit,
    ) {
        if (!searchConfig.isReady || items.isEmpty()) return

        items.forEachIndexed { index, item ->
            if (collector.hasCandidates(index)) return@forEachIndexed

            val query = buildFallbackSearchQuery(item)
            if (query.isBlank()) return@forEachIndexed

            onEvent(KoogIntakeEvent.ToolStarted(toolName = TOOL_WEB_SEARCH, queryOrUrl = query))
            val searchResult = webSearchClient.search(
                query = query,
                mode = WebSearchMode.HYBRID,
                limit = 6,
                overrideConfig = searchConfig,
            )

            searchResult.onSuccess { response ->
                collector.recordQuery(index, query)
                if (response.images.isNotEmpty()) {
                    collector.recordImages(index, TOOL_WEB_SEARCH, query, response.images)
                    onEvent(
                        KoogIntakeEvent.ToolFinished(
                            toolName = TOOL_WEB_SEARCH,
                            summary = "找到 ${response.images.size} 张候选商品图（${response.providerLabel}）",
                            previewThumbnails = response.images.take(4).map { it.thumbnailUrl },
                        ),
                    )
                } else {
                    onEvent(
                        KoogIntakeEvent.ToolFinished(
                            toolName = TOOL_WEB_SEARCH,
                            summary = "返回 ${response.webPages.size} 条网页结果，正在提取页面主图…",
                        ),
                    )
                    backfillFromWebPages(
                        itemIndex = index,
                        webPages = response.webPages,
                        collector = collector,
                        onEvent = onEvent,
                    )
                }
            }.onFailure { err ->
                onEvent(
                    KoogIntakeEvent.ToolFailed(
                        toolName = TOOL_WEB_SEARCH,
                        reason = err.message ?: "补搜候选商品图失败",
                    ),
                )
            }
        }
    }

    private suspend fun backfillFromWebPages(
        itemIndex: Int,
        webPages: List<WebPageResult>,
        collector: CandidateCollector,
        onEvent: (KoogIntakeEvent) -> Unit,
    ) {
        for (page in webPages.take(2)) {
            onEvent(KoogIntakeEvent.ToolStarted(toolName = TOOL_FETCH_PAGE_IMAGES, queryOrUrl = page.url))
            pageImageExtractor.extractImages(page.url, limit = 6)
                .onSuccess { extracted ->
                    if (extracted.isNotEmpty()) {
                        collector.recordImages(itemIndex, TOOL_FETCH_PAGE_IMAGES, page.url, extracted)
                    }
                    onEvent(
                        KoogIntakeEvent.ToolFinished(
                            toolName = TOOL_FETCH_PAGE_IMAGES,
                            summary = if (extracted.isNotEmpty()) {
                                "从页面提取 ${extracted.size} 张候选主图"
                            } else {
                                "该页面未提取到商品主图"
                            },
                            previewThumbnails = extracted.take(4).map { it.thumbnailUrl },
                        ),
                    )
                }
                .onFailure { err ->
                    onEvent(
                        KoogIntakeEvent.ToolFailed(
                            toolName = TOOL_FETCH_PAGE_IMAGES,
                            reason = err.message ?: "提取页面主图失败",
                        ),
                    )
                }
            if (collector.hasCandidates(itemIndex)) break
        }
    }

    private fun buildFallbackSearchQuery(item: ParsedReceiptItem): String {
        val parts = mutableListOf<String>()
        val nameLower = item.name.lowercase()
        item.brand?.trim()?.takeIf { it.isNotEmpty() && !nameLower.contains(it.lowercase()) }?.let { parts += it }
        item.model?.trim()?.takeIf { it.isNotEmpty() && !nameLower.contains(it.lowercase()) }?.let { parts += it }
        parts += item.name.trim()
        item.color?.trim()?.takeIf { it.isNotEmpty() && !nameLower.contains(it.lowercase()) }?.let { parts += it }
        return parts.joinToString(" ").trim().take(60)
    }

    private fun isReasoningModel(modelId: String): Boolean {
        val lower = modelId.lowercase()
        return REASONING_MODEL_REGEX.containsMatchIn(lower)
    }

    private fun JSONObject.extractQueryOrUrl(): String {
        val query = (entries["query"] as? JSONPrimitive)?.content?.trim()
        if (!query.isNullOrEmpty() && query != "null") return query
        val url = (entries["url"] as? JSONPrimitive)?.content?.trim()
        if (!url.isNullOrEmpty() && url != "null") return url
        return toString().take(80)
    }

    private companion object {
        const val TOOL_WEB_SEARCH = "web_search"
        const val TOOL_FETCH_PAGE_IMAGES = "fetch_page_images"
        const val MAX_AGENT_ITERATIONS = 10
        const val MAX_COVER_SEARCH_ITERATIONS = 8
        val REASONING_MODEL_REGEX = Regex("""(?:^|[/-])(o[134](?:$|[.-])|deepseek-r1|deepseek-reasoner|qwq|thinking|reasoner)""")
    }
}

// ----------------------------------------------------------------------
// 搜图词提炼防污染保护（跳过干净短词 + 剥离 <think> + 核心型号/相关性校验）
// ----------------------------------------------------------------------

private val PROMO_DELIMITER_TOKENS = listOf("【", "】", "『", "』", "[", "]", "|", "/", "\\", "!", "！", "￥", "¥", "★", "☆", "🔥", "✨")

private val PROMO_NOISE_KEYWORDS = listOf(
    "官方",
    "正品",
    "旗舰",
    "现货",
    "包邮",
    "满减",
    "立减",
    "限时",
    "特价",
    "促销",
    "赠品",
    "领券",
    "券后",
    "同款",
    "爆款",
    "热卖",
    "新款",
    "秒杀",
    "百亿补贴",
    "补贴",
    "自营",
    "直降",
    "到手",
    "顺丰",
    "拍一发",
    "预售",
    "定金",
    "尾款",
    "好评",
    "热销",
    "送表带",
    "送壳",
    "送膜",
    "送礼",
    "店铺",
)

private val REFINED_LINE_PREFIX_REGEX = Regex(
    """^(?:(?:最终|精准|商品|推荐|提炼后?的?)?(?:搜索词|关键词|查询词|结果)|search\s*query|query|keywords?|result)\s*[:：]\s*""",
    RegexOption.IGNORE_CASE,
)

private val LIST_BULLET_PREFIX_REGEX = Regex("""^(?:[-*•·]|\d+[.)、])\s*""")
private val COLLAPSE_SPACE_REGEX = Regex("""\s+""")
private val PROMO_NUMBER_UNIT_REGEX = Regex("""\d+(?:\.\d+)?\s*(?:元|块|折|期|件|份|条|支|天|小时|万|人|%)""")
private val MODEL_NUMBER_TOKEN_REGEX = Regex("""[a-z]*\d+[a-z\d-]*""", RegexOption.IGNORE_CASE)
private val LATIN_WORD_REGEX = Regex("""[a-z]{2,}""", RegexOption.IGNORE_CASE)

private val META_CHITCHAT_KEYWORDS = listOf(
    "好的",
    "当然",
    "以下是",
    "为您提炼",
    "为你提炼",
    "提炼为",
    "提炼如下",
    "搜索词如下",
    "精准搜索词",
    "最终搜索词",
    "商品主图",
    "白底商品",
    "抱歉",
    "无法",
    "请问",
    "注意：",
    "说明：",
    "here is",
    "sure,",
    "search query",
)

/**
 * 判断物品名是否已经足够简短干净、无需调用 LLM 改词。
 * 例如「小米手环8」「Sony WH-1000XM5」「AirPods Pro 2」等短干净词直接用原词搜图，
 * 避免多余延迟以及推理模型 `<think>` / 寒暄话术污染查询词。
 */
internal fun shouldSkipCoverQueryRefinement(itemName: String, hint: String?): Boolean {
    if (!hint.isNullOrBlank()) return false
    val trimmed = itemName.trim()
    if (trimmed.isEmpty() || trimmed.length > 16) return false
    if (PROMO_DELIMITER_TOKENS.any { trimmed.contains(it) }) return false
    val lower = trimmed.lowercase()
    if (PROMO_NOISE_KEYWORDS.any { lower.contains(it) }) return false
    return true
}

private val VISION_REFUSAL_KEYWORDS = listOf(
    "无法识别",
    "看不清",
    "无法判断",
    "无法确定",
    "无法辨认",
    "图片模糊",
    "cannot identify",
    "unable to identify",
)

/**
 * 清洗并校验视觉模型（看图识品）输出的精准搜图词：
 * 与纯文本改词不同，视觉识别允许得出比原商品名更精确的新品牌/型号，因此不强制要求与原商品名词面重叠，
 * 仅严格剥离 `<think>` 思考块、寒暄前缀、JSON/URL、拒答话术与过长句子。
 */
internal fun sanitizeVisionSearchQuery(rawOutput: String): String? {
    val stripped = stripThinkingTags(rawOutput)
    if (stripped.isBlank()) return null

    val candidates = mutableListOf<String>()
    for (rawLine in stripped.lineSequence()) {
        var line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("```")) continue
        if (line.startsWith("{") || line.startsWith("[") || line.startsWith("http", ignoreCase = true)) continue
        line = LIST_BULLET_PREFIX_REGEX.replace(line, "").trim()
        if (line.endsWith(":") || line.endsWith("：")) continue
        line = REFINED_LINE_PREFIX_REGEX.replace(line, "").trim()
        line = line.trim('"', '\'', '「', '」', '《', '》', '`', '*', ' ')
        line = COLLAPSE_SPACE_REGEX.replace(line, " ").trim()
        if (line.length !in 2..48) continue
        if (line.contains('<') || line.contains('>')) continue
        if (line.endsWith("。") || line.endsWith("？") || line.endsWith("?")) continue
        val lower = line.lowercase()
        if (META_CHITCHAT_KEYWORDS.any { lower.contains(it) }) continue
        if (VISION_REFUSAL_KEYWORDS.any { lower.contains(it) }) continue
        candidates += line
    }
    return candidates.firstOrNull()
}

/**
 * 清洗并严格校验 LLM 提炼出的搜图词：
 * 1. 剥离 `<think>...</think>` 等思考标签与 Markdown 围栏；
 * 2. 跳过寒暄/引导行，剥离“搜索词：”前缀与外层引号；
 * 3. 校验不能丢失原物品中的核心型号数字/字母标识，且与原物品具备足够核心词重叠；
 * 若任意校验未通过则返回 `null`，由调用方回退原物品名直搜。
 */
internal fun sanitizeRefinedSearchQuery(
    rawOutput: String,
    originalItemName: String,
    hint: String? = null,
): String? {
    val stripped = stripThinkingTags(rawOutput)
    if (stripped.isBlank()) return null

    val sourceText = listOfNotNull(
        originalItemName.trim().takeIf { it.isNotEmpty() },
        hint?.trim()?.takeIf { it.isNotEmpty() },
    ).joinToString(" ")
    if (sourceText.isBlank()) return null

    val sourceNormalized = normalizeQueryText(sourceText)
    val sourceWithoutPromoNums = PROMO_NUMBER_UNIT_REGEX.replace(sourceNormalized, " ")
    val requiredModelTokens = extractModelNumberTokens(sourceWithoutPromoNums)
    val sourceCoreUnits = extractCoreLexicalUnits(sourceNormalized)

    val candidates = mutableListOf<String>()
    for (rawLine in stripped.lineSequence()) {
        var line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("```")) continue
        line = LIST_BULLET_PREFIX_REGEX.replace(line, "").trim()
        if (line.endsWith(":") || line.endsWith("：")) continue
        line = REFINED_LINE_PREFIX_REGEX.replace(line, "").trim()
        line = line.trim('"', '\'', '「', '」', '《', '》', '`', '*', ' ')
        line = COLLAPSE_SPACE_REGEX.replace(line, " ").trim()
        if (line.length !in 2..48) continue
        if (line.contains('<') || line.contains('>')) continue
        val lower = line.lowercase()
        if (META_CHITCHAT_KEYWORDS.any { lower.contains(it) }) continue
        candidates += line
    }

    if (candidates.isEmpty()) return null

    return candidates
        .mapNotNull { candidate ->
            val score = scoreRefinedCandidate(
                candidate = candidate,
                sourceNormalized = sourceNormalized,
                requiredModelTokens = requiredModelTokens,
                sourceCoreUnits = sourceCoreUnits,
            )
            if (score != null) candidate to score else null
        }
        .maxByOrNull { it.second }
        ?.first
}

private fun scoreRefinedCandidate(
    candidate: String,
    sourceNormalized: String,
    requiredModelTokens: Set<String>,
    sourceCoreUnits: Set<String>,
): Double? {
    val candNormalized = normalizeQueryText(candidate)
    if (candNormalized.length < 2) return null

    val candModelTokens = extractModelNumberTokens(candNormalized)
    if (requiredModelTokens.isNotEmpty()) {
        val matchedModel = requiredModelTokens.any { req ->
            candModelTokens.any { cand ->
                cand == req ||
                    (req.length >= 2 && cand.contains(req)) ||
                    (cand.length >= 2 && req.contains(cand))
            }
        }
        if (!matchedModel) return null
    }

    val candUnits = extractCoreLexicalUnits(candNormalized)
    if (candUnits.isEmpty() || sourceCoreUnits.isEmpty()) return null

    val matchedCount = candUnits.count { it in sourceCoreUnits }
    val minRequiredOverlap = minOf(2, sourceCoreUnits.size)
    if (matchedCount < minRequiredOverlap) return null

    val precision = matchedCount.toDouble() / candUnits.size.toDouble()
    if (precision < 0.45) return null

    val recall = matchedCount.toDouble() / sourceCoreUnits.size.toDouble()
    return precision * 60.0 + recall * 40.0
}

private fun normalizeQueryText(raw: String): String = buildString(raw.length) {
    for (ch in raw.lowercase()) {
        when (ch) {
            in '０'..'９' -> append(('0'.code + (ch.code - '０'.code)).toChar())
            in 'ａ'..'ｚ' -> append(('a'.code + (ch.code - 'ａ'.code)).toChar())
            else -> append(ch)
        }
    }
}

private fun extractModelNumberTokens(normalized: String): Set<String> =
    MODEL_NUMBER_TOKEN_REGEX.findAll(normalized)
        .map { it.value.trim('-') }
        .filter { it.isNotEmpty() }
        .toSet()

private fun extractCoreLexicalUnits(normalized: String): Set<String> {
    val units = mutableSetOf<String>()
    for (match in LATIN_WORD_REGEX.findAll(normalized)) {
        units += match.value
    }
    for (match in MODEL_NUMBER_TOKEN_REGEX.findAll(normalized)) {
        units += match.value
    }
    for (ch in normalized) {
        if (ch in '\u4E00'..'\u9FFF') {
            units += ch.toString()
        }
    }
    return units
}

// ----------------------------------------------------------------------
// KMP-safe Koog SimpleTool definitions + Side-Channel CandidateCollector
// ----------------------------------------------------------------------

@Serializable
internal data class WebSearchToolArgs(
    @property:LLMDescription("与最终输出 items 数组对应的商品序号（从 0 开始）")
    val itemIndex: Int = 0,
    @property:LLMDescription("精炼商品搜索词，建议格式：'品牌 型号 颜色/品类'，去掉满减促销词")
    val query: String,
    @property:LLMDescription("检索模式：HYBRID（网页+图片，推荐）| IMAGES（仅商品图）| WEB（仅网页）")
    val mode: String = "HYBRID",
)

internal class WebSearchTool(
    private val webSearchClient: WebSearchClient,
    private val searchConfig: WebSearchConfig,
    private val collector: CandidateCollector,
    private val finalOutputHint: String = "最终 JSON",
) : SimpleTool<WebSearchToolArgs>(
    argsType = typeToken<WebSearchToolArgs>(),
    name = "web_search",
    description = "联网搜索商品网页信息与高清候选商品图。可用于获取官方/电商白底主图，或核实实物照片的准确型号与市场参考价。每件商品最多调用 2 次。",
) {
    override suspend fun execute(args: WebSearchToolArgs): String {
        val index = args.itemIndex.coerceAtLeast(0)
        val query = args.query.trim()
        if (query.isEmpty()) return "搜索词为空，请提供有效的商品关键词。"

        if (!collector.allowNextSearch(index, maxCallsPerItem = 2)) {
            return "该商品已达搜索次数上限，请基于已有信息输出${finalOutputHint}。"
        }

        val searchMode = when (args.mode.trim().uppercase()) {
            "IMAGES" -> WebSearchMode.IMAGES
            "WEB" -> WebSearchMode.WEB
            else -> WebSearchMode.HYBRID
        }

        collector.recordQuery(index, query)
        val response = webSearchClient.search(
            query = query,
            mode = searchMode,
            limit = 6,
            overrideConfig = searchConfig,
        ).getOrElse { err ->
            return "联网搜索失败（${err.message ?: "网络异常"}），请直接基于视觉识别结果输出${finalOutputHint}。"
        }

        collector.recordImages(index, name, query, response.images)
        collector.recordWebPages(index, response.webPages)

        return buildString {
            appendLine("找到 ${response.images.size} 张候选图、${response.webPages.size} 条网页（${response.providerLabel}）")
            if (response.webPages.isNotEmpty()) {
                appendLine("【网页摘要】")
                response.webPages.take(4).forEachIndexed { idx, page ->
                    appendLine("${idx + 1}. ${page.title} | URL: ${page.url}")
                    if (page.snippet.isNotBlank()) {
                        appendLine("   摘要：${page.snippet.take(140)}")
                    }
                }
            }
            if (response.images.isNotEmpty()) {
                appendLine("【已自动收集候选商品图 ${response.images.size} 张，无需写入 JSON】")
                response.images.forEachIndexed { idx, img ->
                    val dim = if (img.width != null && img.height != null) "${img.width}x${img.height}" else "未知尺寸"
                    appendLine("- [img#$idx] ${img.title.ifBlank { query }} ($dim, ${img.sourceLabel})")
                }
            } else {
                appendLine("【提示】未直接返回商品图；若上方网页结果中有官网/电商/评测详情页 URL，可调用 fetch_page_images(itemIndex=$index, url=...) 提取页面主图。")
            }
        }
    }
}

@Serializable
internal data class FetchPageImagesToolArgs(
    @property:LLMDescription("与商品对应的序号（从 0 开始）")
    val itemIndex: Int = 0,
    @property:LLMDescription("从 web_search 结果中挑选的官网/京东/值得买/评测详情页 URL")
    val url: String,
)

internal class FetchPageImagesTool(
    private val pageImageExtractor: PageImageExtractor,
    private val collector: CandidateCollector,
    private val finalOutputHint: String = "最终 JSON",
) : SimpleTool<FetchPageImagesToolArgs>(
    argsType = typeToken<FetchPageImagesToolArgs>(),
    name = "fetch_page_images",
    description = "当纯网页搜索未直接返回足够商品图时，抓取目标网页内的 JSON-LD Product.image、og:image、twitter:image 及高清商品主图作为候选封面。",
) {
    override suspend fun execute(args: FetchPageImagesToolArgs): String {
        val index = args.itemIndex.coerceAtLeast(0)
        val targetUrl = args.url.trim()
        if (targetUrl.isEmpty()) return "网页地址为空，跳过抓图。"

        if (!collector.allowNextPageFetch(index, maxCallsPerItem = 2)) {
            return "该商品网页抓图次数已达上限，请直接输出${finalOutputHint}。"
        }

        val extracted = pageImageExtractor.extractImages(targetUrl, limit = 6).getOrElse { err ->
            return "抓取页面主图失败（${err.message ?: "页面不可访问"}）。"
        }
        collector.recordImages(index, name, targetUrl, extracted)

        return if (extracted.isEmpty()) {
            "未能从该页面提取到有效商品主图。"
        } else {
            "成功从页面提取 ${extracted.size} 张候选主图（已自动收集，无需写入 JSON）：${extracted.joinToString { it.title.ifBlank { it.sourceLabel } }}"
        }
    }
}

/**
 * 防幻觉旁路收集器（协程 [Mutex] 并发安全，兼容 `nodeExecuteTools(parallel = true)`）：
 * - 按商品下标归集并按 URL 去重候选商品图；
 * - 缓存最近一次工具调用的缩略图预览列表，供 `handleEvents.onToolCallCompleted` 实时展示。
 */
internal class CandidateCollector {
    private val mutex = Mutex()
    private val searchCallsByItem = mutableMapOf<Int, Int>()
    private val pageFetchCallsByItem = mutableMapOf<Int, Int>()
    private val queriesByItem = mutableMapOf<Int, String>()
    private val candidatesByItem = mutableMapOf<Int, MutableList<ProductImageCandidate>>()
    private val webPagesByItem = mutableMapOf<Int, MutableList<WebPageResult>>()
    private val seenKeysByItem = mutableMapOf<Int, MutableSet<String>>()
    private val previewsByCallKey = mutableMapOf<String, List<String>>()

    suspend fun allowNextSearch(itemIndex: Int, maxCallsPerItem: Int): Boolean = mutex.withLock {
        val current = searchCallsByItem[itemIndex] ?: 0
        if (current >= maxCallsPerItem) return false
        searchCallsByItem[itemIndex] = current + 1
        true
    }

    suspend fun allowNextPageFetch(itemIndex: Int, maxCallsPerItem: Int): Boolean = mutex.withLock {
        val current = pageFetchCallsByItem[itemIndex] ?: 0
        if (current >= maxCallsPerItem) return false
        pageFetchCallsByItem[itemIndex] = current + 1
        true
    }

    suspend fun recordQuery(itemIndex: Int, query: String) = mutex.withLock {
        if (query.isNotBlank()) {
            queriesByItem[itemIndex] = query.trim()
        }
    }

    suspend fun recordImages(
        itemIndex: Int,
        toolName: String,
        queryOrUrl: String,
        images: List<ProductImageCandidate>,
    ) = mutex.withLock {
        val bucket = candidatesByItem.getOrPut(itemIndex) { mutableListOf() }
        val seen = seenKeysByItem.getOrPut(itemIndex) { mutableSetOf() }
        val newlyAdded = mutableListOf<ProductImageCandidate>()
        for (img in images) {
            val key = canonicalImageKey(img.imageUrl)
            if (seen.add(key)) {
                bucket += img
                newlyAdded += img
            }
        }
        val previewSource = newlyAdded.ifEmpty { images }
        if (previewSource.isNotEmpty()) {
            previewsByCallKey["$toolName::$queryOrUrl"] = previewSource.take(4).map { it.thumbnailUrl }
        }
    }

    suspend fun consumePreviewThumbnails(toolName: String, queryOrUrl: String): List<String> = mutex.withLock {
        previewsByCallKey.remove("$toolName::$queryOrUrl").orEmpty()
    }

    suspend fun hasCandidates(itemIndex: Int): Boolean = mutex.withLock {
        !candidatesByItem[itemIndex].isNullOrEmpty()
    }

    suspend fun recordWebPages(itemIndex: Int, pages: List<WebPageResult>) = mutex.withLock {
        if (pages.isEmpty()) return@withLock
        val bucket = webPagesByItem.getOrPut(itemIndex) { mutableListOf() }
        val existingUrls = bucket.mapTo(HashSet()) { it.url.trim() }
        for (page in pages) {
            val url = page.url.trim()
            if (url.isNotEmpty() && existingUrls.add(url)) {
                bucket += page
            }
        }
    }

    suspend fun snapshotWebPages(itemIndex: Int): List<WebPageResult> = mutex.withLock {
        webPagesByItem[itemIndex]?.toList().orEmpty()
    }

    suspend fun snapshotQuery(itemIndex: Int): String? = mutex.withLock {
        queriesByItem[itemIndex]?.takeIf { it.isNotBlank() }
    }

    suspend fun snapshotCandidatesFor(itemIndex: Int): List<ProductImageCandidate> = mutex.withLock {
        candidatesByItem[itemIndex]?.toList().orEmpty()
    }

    suspend fun snapshotCandidates(): Map<Int, List<ProductImageCandidate>> = mutex.withLock {
        candidatesByItem.mapValues { (_, list) -> list.toList() }
    }

    suspend fun snapshotQueries(items: List<ParsedReceiptItem>): Map<Int, String> = mutex.withLock {
        val result = mutableMapOf<Int, String>()
        items.forEachIndexed { idx, item ->
            result[idx] = queriesByItem[idx]?.takeIf { it.isNotBlank() } ?: item.name
        }
        queriesByItem.forEach { (idx, q) ->
            if (idx !in result) {
                result[idx] = q
            }
        }
        result
    }
}

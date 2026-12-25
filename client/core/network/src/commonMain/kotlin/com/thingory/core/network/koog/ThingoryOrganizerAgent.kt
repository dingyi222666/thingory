package com.thingory.core.network.koog

import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.ReceivedToolResults
import ai.koog.agents.core.dsl.extension.nodeExecuteTools
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResults
import ai.koog.agents.core.dsl.extension.onToolCalls
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.features.eventHandler.feature.handleEvents
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.params.LLMParams
import ai.koog.serialization.JSONArray
import ai.koog.serialization.JSONObject
import ai.koog.serialization.JSONPrimitive
import ai.koog.serialization.typeToken
import com.thingory.core.network.extractJsonPayload
import com.thingory.core.network.search.WebSearchClient
import com.thingory.core.network.stripThinkingTags
import com.thingory.shared.domain.Category
import com.thingory.shared.domain.CategoryNormalizer
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.LlmConfig
import com.thingory.shared.domain.OrganizeItemChange
import com.thingory.shared.domain.OrganizeMode
import com.thingory.shared.domain.OrganizeOptions
import com.thingory.shared.domain.WebSearchConfig
import com.thingory.shared.domain.WebSearchMode
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

data class OrganizerBatchItemPatch(
    val itemUuid: String,
    val categoryId: Int? = null,
    val brand: String? = null,
    val model: String? = null,
    val cleanedName: String? = null,
    val reason: String = "",
)

data class OrganizerRunResult(
    val summary: String,
    val createdCategoryIds: List<Int>,
    val createdCategoryNames: List<String>,
    val changes: List<OrganizeItemChange>,
)

interface OrganizerInventoryPort {
    suspend fun listCategories(): List<Category>
    suspend fun listActiveItems(): List<Item>
    suspend fun createOrResolveCategory(rawName: String, allowCreate: Boolean): Pair<Category?, Boolean> // Pair(category, newlyCreated)
    suspend fun mergeCustomCategory(fromCategoryId: Int, toCategoryId: Int): Int
    suspend fun applyBatchPatches(
        patches: List<OrganizerBatchItemPatch>,
        options: OrganizeOptions,
    ): List<OrganizeItemChange>
}

/**
 * Thingory 家当自动整理 Agent（100% 基于 JetBrains Koog 1.5.0）。
 *
 * 核心工程特性：
 * 1. **短整数会话引用 `#1..#N`**（[OrganizerSessionState]）：彻底消除 36 位 UUID 抄写幻觉；
 * 2. **7 大 KMP 安全 `SimpleTool`**：`get_inventory_overview`、`list_items`、`get_item_detail`、
 *    `web_search`（按需注册，限额 12 次）、`create_category`、`merge_categories`、`batch_update_items`；
 * 3. **零额外请求开销的滑动窗口工具历史压缩**：通过 `llm.writeSession { rewritePrompt { ... } }`
 *    保留最近 2 轮工具结果完整内容，将更早轮次超长 `list_items` 列表原地折叠为单行回执；
 * 4. **不支持 Function Calling 模型自动降级**：若 `GraphAIAgent` 工具调用失败且尚未产生任何变更，
 *    无缝切换为 Koog `executor.execute(..., tools = emptyList())` 的 25 件分块 JSON 批整理管线。
 */
class ThingoryOrganizerAgent(
    private val httpClient: HttpClient,
    private val webSearchClient: WebSearchClient,
) {

    suspend fun runOrganize(
        config: LlmConfig,
        searchConfig: WebSearchConfig,
        options: OrganizeOptions,
        port: OrganizerInventoryPort,
        onEvent: (KoogIntakeEvent) -> Unit,
    ): Result<OrganizerRunResult> {
        val initialItems = try {
            port.listActiveItems()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return Result.failure(t)
        }

        if (initialItems.isEmpty()) {
            return Result.success(
                OrganizerRunResult(
                    summary = "家当库暂无在役物品，无需整理。",
                    createdCategoryIds = emptyList(),
                    createdCategoryNames = emptyList(),
                    changes = emptyList(),
                ),
            )
        }

        if (options.mode == OrganizeMode.FILL_MISSING_ONLY && initialItems.none { needsOrganize(it, options) }) {
            return Result.success(
                OrganizerRunResult(
                    summary = "全部 ${initialItems.size} 件物品均已完成细分分类与品牌型号补全，无需重复整理。",
                    createdCategoryIds = emptyList(),
                    createdCategoryNames = emptyList(),
                    changes = emptyList(),
                ),
            )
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

        val session = OrganizerSessionState(initialItems)
        val enableWebSearch = options.allowWebSearch && searchConfig.isReady
        val effectiveParams = LLMParams(
            temperature = if (isReasoningModel(runtime.model.id)) null else 0.1,
        )
        val maxIterations = ((initialItems.size / 20 + 1) * 4 + 10).coerceIn(16, 56)

        return try {
            val overviewTool = GetInventoryOverviewTool(
                port = port,
                session = session,
                options = options,
            )
            val listItemsTool = ListItemsTool(
                port = port,
                session = session,
                options = options,
            )
            val itemDetailTool = GetItemDetailTool(
                port = port,
                session = session,
            )
            val createCategoryTool = CreateCategoryTool(
                port = port,
                session = session,
                options = options,
            )
            val mergeCategoriesTool = MergeCategoriesTool(
                port = port,
            )
            val batchUpdateTool = BatchUpdateItemsTool(
                port = port,
                session = session,
                options = options,
            )
            val webSearchTool = if (enableWebSearch) {
                OrganizerWebSearchTool(
                    webSearchClient = webSearchClient,
                    searchConfig = searchConfig,
                    session = session,
                )
            } else {
                null
            }

            val systemPrompt = buildOrganizerSystemPrompt(
                options = options,
                enableWebSearch = enableWebSearch,
            )
            val userInstruction = buildOrganizerUserMessage(
                totalItems = initialItems.size,
                options = options,
            )

            val initialPrompt = prompt("thingory-inventory-organizer", params = effectiveParams) {
                system(systemPrompt)
                user(userInstruction)
            }

            val organizerStrategy = strategy<Unit, String>("thingory_inventory_organizer") {
                val nodeFirstLLM by node<Unit, Message.Assistant>("request_organizer_llm") {
                    llm.writeSession { requestLLM() }
                }
                val nodeRunTools by nodeExecuteTools(parallel = false)
                val nodeCompactHistory by node<ReceivedToolResults, ReceivedToolResults>("compact_stale_tool_outputs") { results ->
                    llm.writeSession {
                        rewritePrompt { currentPrompt ->
                            compactStaleToolOutputs(currentPrompt)
                        }
                    }
                    results
                }
                val nodeSendToolResults by nodeLLMSendToolResults()

                edge(nodeStart forwardTo nodeFirstLLM)
                edge(nodeFirstLLM forwardTo nodeRunTools onToolCalls { true })
                edge(
                    nodeFirstLLM forwardTo nodeFinish
                        onCondition { assistant -> assistant.parts.none { it is MessagePart.Tool.Call } }
                        transformed { assistant -> assistant.textContent() },
                )
                edge(nodeRunTools forwardTo nodeCompactHistory)
                edge(nodeCompactHistory forwardTo nodeSendToolResults)
                edge(nodeSendToolResults forwardTo nodeRunTools onToolCalls { true })
                edge(
                    nodeSendToolResults forwardTo nodeFinish
                        onCondition { assistant -> assistant.parts.none { it is MessagePart.Tool.Call } }
                        transformed { assistant -> assistant.textContent() },
                )
            }

            val toolRegistry = ToolRegistry {
                tool(overviewTool)
                tool(listItemsTool)
                tool(itemDetailTool)
                if (webSearchTool != null) {
                    tool(webSearchTool)
                }
                tool(createCategoryTool)
                tool(mergeCategoriesTool)
                tool(batchUpdateTool)
            }

            val agentConfig = AIAgentConfig(
                prompt = initialPrompt,
                model = runtime.model,
                maxAgentIterations = maxIterations,
            )

            val agent = GraphAIAgent(
                promptExecutor = runtime.executor,
                agentConfig = agentConfig,
                strategy = organizerStrategy,
                toolRegistry = toolRegistry,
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
                                KoogIntakeEvent.AnalyzingImage("正在分析家当结构与待整理清单…")
                            } else {
                                KoogIntakeEvent.Synthesizing("正在规划下一批分类与品牌型号整理…")
                            },
                        )
                    }
                    onLLMCallCompleted { ctx ->
                        val text = stripThinkingTags(ctx.response?.textContent().orEmpty()).trim()
                        if (text.isNotEmpty() && !text.startsWith("{") && !text.startsWith("```")) {
                            onEvent(KoogIntakeEvent.LlmNote(text.take(140)))
                        }
                    }
                    onToolCallStarting { ctx ->
                        onEvent(
                            KoogIntakeEvent.ToolStarted(
                                toolName = ctx.toolName,
                                queryOrUrl = formatToolStartLabel(ctx.toolName, ctx.toolArgs),
                            ),
                        )
                    }
                    onToolCallCompleted { ctx ->
                        val rawResult = (ctx.toolResult as? JSONPrimitive)?.content
                            ?: ctx.toolResult?.toString().orEmpty()
                        val summary = rawResult.lineSequence()
                            .map { it.trim() }
                            .firstOrNull { it.isNotEmpty() }
                            ?: "工具调用已完成"
                        onEvent(
                            KoogIntakeEvent.ToolFinished(
                                toolName = ctx.toolName,
                                summary = summary.take(160),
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

            val finalSummary = try {
                val rawOutput = agent.run(Unit)
                val cleanSummary = stripThinkingTags(rawOutput).trim()
                if (cleanSummary.isNotEmpty()) {
                    cleanSummary
                } else {
                    buildFallbackSummary(session)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (agentError: Throwable) {
                if (session.hasAnyChanges()) {
                    // 已有实质变更落库时保留成果，避免重复改写与丢失撤销记录
                    onEvent(
                        KoogIntakeEvent.Warning(
                            "整理会话提前结束（${KoogRuntimeFactory.formatKoogError(config.provider, agentError)}），已保留已完成批次的变更",
                        ),
                    )
                    buildFallbackSummary(session)
                } else {
                    // 模型不支持 Function Calling 或首轮工具调用失败：自动降级为 25 件分块 JSON 批整理管线
                    onEvent(
                        KoogIntakeEvent.Warning(
                            "当前模型工具调用未完成，已自动切换为「分块 JSON 自动整理」模式",
                        ),
                    )
                    runChunkedJsonFallback(
                        runtime = runtime,
                        params = effectiveParams,
                        options = options,
                        port = port,
                        session = session,
                        onEvent = onEvent,
                    )
                }
            }

            Result.success(session.snapshotResult(finalSummary))
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            val message = if (t is IllegalArgumentException) {
                t.message ?: "家当整理失败"
            } else {
                KoogRuntimeFactory.formatKoogError(config.provider, t)
            }
            Result.failure(IllegalStateException(message, t))
        } finally {
            runtime.close()
        }
    }

    /**
     * 非 Function Calling 模型降级管线：
     * 使用 Koog `executor.execute(..., tools = emptyList())` 以 25 件为一批发起结构化 JSON 整理，
     * 复用与主 Agent 完全一致的 `port.createOrResolveCategory` 与 `port.applyBatchPatches`。
     */
    private suspend fun runChunkedJsonFallback(
        runtime: KoogRuntimeBundle,
        params: LLMParams,
        options: OrganizeOptions,
        port: OrganizerInventoryPort,
        session: OrganizerSessionState,
        onEvent: (KoogIntakeEvent) -> Unit,
    ): String {
        val activeItems = port.listActiveItems()
        val targetItems = if (options.mode == OrganizeMode.FULL_NORMALIZE) {
            activeItems
        } else {
            activeItems.filter { needsOrganize(it, options) }
        }
        if (targetItems.isEmpty()) {
            return "当前家当库没有待整理的物品。"
        }

        val chunks = targetItems.chunked(FALLBACK_CHUNK_SIZE)
        var successfulChunks = 0
        var lastChunkError: Throwable? = null

        for ((chunkIdx, chunk) in chunks.withIndex()) {
            val batchNo = chunkIdx + 1
            onEvent(
                KoogIntakeEvent.AnalyzingImage(
                    "正在整理第 $batchNo/${chunks.size} 批（共 ${chunk.size} 件）…",
                ),
            )
            val categories = port.listCategories()
            val categoryById = categories.mapNotNull { cat ->
                cat.uuid.toIntOrNull()?.let { it to cat.name }
            }.toMap()

            val chunkPromptText = buildFallbackChunkUserPrompt(
                categories = categories,
                chunkItems = chunk,
                categoryById = categoryById,
                session = session,
                options = options,
            )

            try {
                val response = runtime.executor.execute(
                    prompt = prompt("thingory-organizer-fallback-$batchNo", params = params) {
                        system(buildFallbackChunkSystemPrompt(options))
                        user(chunkPromptText)
                    },
                    model = runtime.model,
                    tools = emptyList(),
                )
                val payload = extractJsonPayload(response.textContent())
                val root = payload as? JsonObject
                    ?: throw IllegalArgumentException("模型返回的不是 JSON 对象")

                val createdNameToId = mutableMapOf<String, Int>()
                val rawNewCats = root["newCategories"] as? JsonArray
                if (rawNewCats != null) {
                    for (catElem in rawNewCats) {
                        val rawName = when (catElem) {
                            is JsonPrimitive -> catElem.contentOrNull
                            is JsonObject -> catElem.cleanStr("name")
                            else -> null
                        }?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        val (resolved, newlyCreated) = port.createOrResolveCategory(
                            rawName = rawName,
                            allowCreate = options.allowCreateCategories,
                        )
                        val resolvedId = resolved?.uuid?.toIntOrNull()
                        if (resolved != null && resolvedId != null) {
                            createdNameToId[rawName.lowercase()] = resolvedId
                            createdNameToId[resolved.name.lowercase()] = resolvedId
                            if (newlyCreated) {
                                session.recordCreatedCategory(resolvedId, resolved.name)
                                onEvent(
                                    KoogIntakeEvent.ToolFinished(
                                        toolName = TOOL_CREATE_CATEGORY,
                                        summary = "✨ 新建分类「${resolved.name}」(#$resolvedId)",
                                    ),
                                )
                            }
                        }
                    }
                }

                val rawUpdates = (root["updates"] as? JsonArray)
                    ?: (root["items"] as? JsonArray)
                    ?: JsonArray(emptyList())

                val patchesByUuid = LinkedHashMap<String, OrganizerBatchItemPatch>()
                val resolvedShortIds = mutableListOf<Int>()

                for (elem in rawUpdates) {
                    val obj = elem as? JsonObject ?: continue
                    val ref = obj.cleanStr("itemRef") ?: obj.cleanStr("ref") ?: obj.cleanStr("id") ?: continue
                    val (shortId, uuid) = session.resolveItemUuid(ref) ?: continue

                    var targetCategoryId = obj.intValue("categoryId")
                    val rawNewCatName = obj.cleanStr("newCategoryName") ?: obj.cleanStr("categoryName")
                    if (targetCategoryId == null && rawNewCatName != null) {
                        val cachedId = createdNameToId[rawNewCatName.lowercase()]
                        if (cachedId != null) {
                            targetCategoryId = cachedId
                        } else {
                            val (resolved, newlyCreated) = port.createOrResolveCategory(
                                rawName = rawNewCatName,
                                allowCreate = options.allowCreateCategories,
                            )
                            val resolvedId = resolved?.uuid?.toIntOrNull()
                            if (resolved != null && resolvedId != null) {
                                targetCategoryId = resolvedId
                                createdNameToId[rawNewCatName.lowercase()] = resolvedId
                                createdNameToId[resolved.name.lowercase()] = resolvedId
                                if (newlyCreated) {
                                    session.recordCreatedCategory(resolvedId, resolved.name)
                                }
                            }
                        }
                    }

                    val brand = obj.cleanStr("brand")
                    val model = obj.cleanStr("model")
                    val cleanedName = if (options.mode == OrganizeMode.FULL_NORMALIZE && options.cleanVerboseNames) {
                        obj.cleanStr("cleanedName")
                    } else {
                        null
                    }
                    val reason = obj.cleanStr("reason").orEmpty()

                    if (targetCategoryId == null && brand == null && model == null && cleanedName == null) {
                        continue
                    }

                    resolvedShortIds += shortId
                    patchesByUuid[uuid] = OrganizerBatchItemPatch(
                        itemUuid = uuid,
                        categoryId = targetCategoryId,
                        brand = brand,
                        model = model,
                        cleanedName = cleanedName,
                        reason = reason,
                    )
                }

                val patches = patchesByUuid.values.toList()
                val applied = if (patches.isNotEmpty()) {
                    port.applyBatchPatches(patches, options)
                } else {
                    emptyList()
                }
                session.markProcessed(resolvedShortIds)
                session.recordChanges(applied)
                successfulChunks++

                onEvent(
                    KoogIntakeEvent.ToolFinished(
                        toolName = TOOL_BATCH_UPDATE_ITEMS,
                        summary = "第 $batchNo/${chunks.size} 批整理完成（更新 ${applied.size} 件）",
                    ),
                )
            } catch (c: CancellationException) {
                throw c
            } catch (err: Throwable) {
                lastChunkError = err
                onEvent(
                    KoogIntakeEvent.Warning(
                        "第 $batchNo/${chunks.size} 批解析未成功，已跳过继续处理下一批",
                    ),
                )
            }
        }

        if (successfulChunks == 0 && lastChunkError != null) {
            throw lastChunkError
        }
        return buildFallbackSummary(session)
    }

    private suspend fun buildFallbackSummary(session: OrganizerSessionState): String {
        val snapshot = session.snapshotResult("")
        val changedCount = snapshot.changes.size
        val createdPart = if (snapshot.createdCategoryNames.isNotEmpty()) {
            "，新建分类：${snapshot.createdCategoryNames.joinToString("、")}"
        } else {
            ""
        }
        return if (changedCount == 0 && snapshot.createdCategoryNames.isEmpty()) {
            "已完成全库巡检，暂无需调整的分类或品牌型号。"
        } else {
            "自动整理完成：共更新 $changedCount 件物品$createdPart。"
        }
    }

    private fun isReasoningModel(modelId: String): Boolean {
        val lower = modelId.lowercase()
        return REASONING_MODEL_REGEX.containsMatchIn(lower)
    }

    private fun formatToolStartLabel(toolName: String, args: JSONObject): String = when (toolName) {
        TOOL_OVERVIEW -> "扫描家当分类与品牌总览"
        TOOL_LIST_ITEMS -> {
            val scope = args.stringArg("scope") ?: "NEEDS_ORGANIZE"
            val catId = args.stringArg("categoryId")
            if (catId != null) "拉取分类 #$catId 物品列表" else "拉取物品列表（$scope）"
        }
        TOOL_ITEM_DETAIL -> "读取 ${args.stringArg("itemRef") ?: "物品"} 完整信息"
        TOOL_WEB_SEARCH -> args.stringArg("query") ?: "联网核实型号"
        TOOL_CREATE_CATEGORY -> "创建或对齐分类「${args.stringArg("name") ?: ""}」"
        TOOL_MERGE_CATEGORIES -> {
            val from = args.stringArg("fromCategoryId") ?: "?"
            val to = args.stringArg("toCategoryId") ?: "?"
            "合并自定义分类 #$from → #$to"
        }
        TOOL_BATCH_UPDATE_ITEMS -> {
            val count = (args.entries["updates"] as? JSONArray)?.elements?.size
            if (count != null) "批量更新 $count 件物品" else "批量更新物品属性"
        }
        else -> args.toString().take(80)
    }

    private fun JSONObject.stringArg(key: String): String? {
        val value = (entries[key] as? JSONPrimitive)?.content?.trim()
        return value?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    internal companion object {
        const val GENERAL_DIGITAL_CATEGORY_ID = 1
        const val MAX_LIST_LIMIT = 30
        const val MAX_BATCH_UPDATE_SIZE = 30
        const val MAX_WEB_SEARCH_CALLS = 12
        const val FALLBACK_CHUNK_SIZE = 25
        const val KEEP_RECENT_TOOL_ROUNDS = 2
        const val LIST_COMPACT_CHAR_THRESHOLD = 600
        const val OTHER_TOOL_COMPACT_CHAR_THRESHOLD = 1600

        const val TOOL_OVERVIEW = "get_inventory_overview"
        const val TOOL_LIST_ITEMS = "list_items"
        const val TOOL_ITEM_DETAIL = "get_item_detail"
        const val TOOL_WEB_SEARCH = "web_search"
        const val TOOL_CREATE_CATEGORY = "create_category"
        const val TOOL_MERGE_CATEGORIES = "merge_categories"
        const val TOOL_BATCH_UPDATE_ITEMS = "batch_update_items"

        private val REASONING_MODEL_REGEX = Regex(
            """(?:^|[/-])(o[134](?:$|[.-])|deepseek-r1|deepseek-reasoner|qwq|thinking|reasoner)""",
        )
    }
}

// ----------------------------------------------------------------------
// 零额外请求开销的滑动窗口工具历史压缩（基于 Koog 1.5.0 Prompt.withMessages）
// ----------------------------------------------------------------------

internal fun compactStaleToolOutputs(prompt: Prompt): Prompt {
    val messages = prompt.messages
    val toolResultMessageIndices = messages.mapIndexedNotNull { idx, msg ->
        if (msg is Message.User && msg.parts.any { it is MessagePart.Tool.Result }) idx else null
    }
    if (toolResultMessageIndices.size <= ThingoryOrganizerAgent.KEEP_RECENT_TOOL_ROUNDS) {
        return prompt
    }

    val staleIndices = toolResultMessageIndices
        .dropLast(ThingoryOrganizerAgent.KEEP_RECENT_TOOL_ROUNDS)
        .toSet()

    return prompt.withMessages { currentMessages ->
        currentMessages.mapIndexed { idx, msg ->
            if (idx !in staleIndices || msg !is Message.User) {
                msg
            } else {
                var modified = false
                val compactedParts = msg.parts.map { part ->
                    if (part is MessagePart.Tool.Result && part.tool != ThingoryOrganizerAgent.TOOL_OVERVIEW) {
                        val rawOutput = part.output
                        val threshold = if (part.tool == ThingoryOrganizerAgent.TOOL_LIST_ITEMS) {
                            ThingoryOrganizerAgent.LIST_COMPACT_CHAR_THRESHOLD
                        } else {
                            ThingoryOrganizerAgent.OTHER_TOOL_COMPACT_CHAR_THRESHOLD
                        }
                        if (rawOutput.length > threshold) {
                            modified = true
                            val headline = rawOutput.lineSequence()
                                .map { it.trim() }
                                .firstOrNull { it.isNotEmpty() }
                                ?.take(120)
                                ?: "工具结果已读取"
                            part.copy(
                                parts = listOf(
                                    MessagePart.Text("[已归档旧轮次 ${part.tool} 输出：$headline]"),
                                ),
                            )
                        } else {
                            part
                        }
                    } else {
                        part
                    }
                }
                if (modified) msg.copy(parts = compactedParts) else msg
            }
        }
    }
}

// ----------------------------------------------------------------------
// 会话状态（短整数引用 #1..#N 双射表 + Mutex 并发保护）
// ----------------------------------------------------------------------

internal class OrganizerSessionState(
    initialItems: List<Item>,
) {
    private val mutex = Mutex()
    private val shortIdToUuid: Map<Int, String>
    private val uuidToShortId: Map<String, Int>
    private val processedIds = mutableSetOf<Int>()
    private val listedIds = mutableSetOf<Int>()
    private val createdCategoryIds = mutableListOf<Int>()
    private val createdCategoryNames = mutableListOf<String>()
    private val createdCategoryIdSet = mutableSetOf<Int>()
    private val allChanges = mutableListOf<OrganizeItemChange>()
    private var webSearchCalls: Int = 0

    init {
        val s2u = LinkedHashMap<Int, String>(initialItems.size)
        val u2s = LinkedHashMap<String, Int>(initialItems.size)
        initialItems.forEachIndexed { index, item ->
            val shortId = index + 1
            s2u[shortId] = item.uuid
            u2s[item.uuid] = shortId
        }
        shortIdToUuid = s2u
        uuidToShortId = u2s
    }

    val totalMappedCount: Int
        get() = shortIdToUuid.size

    fun shortIdForUuid(uuid: String): Int? = uuidToShortId[uuid]

    fun resolveItemUuid(rawRef: String): Pair<Int, String>? {
        val trimmed = rawRef.trim()
        if (trimmed.isEmpty()) return null
        val shortId = parseShortId(trimmed)
        if (shortId != null) {
            val uuid = shortIdToUuid[shortId] ?: return null
            return shortId to uuid
        }
        // 防御兼容：若模型意外传入完整 UUID，也能精确还原
        val mappedShortId = uuidToShortId[trimmed] ?: return null
        return mappedShortId to trimmed
    }

    suspend fun snapshotUnprocessedExclusionIds(): Set<Int> = mutex.withLock {
        val combined = HashSet<Int>(processedIds.size + listedIds.size)
        combined.addAll(processedIds)
        combined.addAll(listedIds)
        combined
    }

    suspend fun markListed(shortIds: Collection<Int>) = mutex.withLock {
        listedIds.addAll(shortIds)
    }

    suspend fun markProcessed(shortIds: Collection<Int>) = mutex.withLock {
        processedIds.addAll(shortIds)
        listedIds.addAll(shortIds)
    }

    suspend fun processedCount(): Int = mutex.withLock { processedIds.size }

    suspend fun inspectedCount(): Int = mutex.withLock {
        val combined = HashSet<Int>(processedIds.size + listedIds.size)
        combined.addAll(processedIds)
        combined.addAll(listedIds)
        combined.size
    }

    suspend fun hasAnyChanges(): Boolean = mutex.withLock {
        allChanges.isNotEmpty() || createdCategoryIds.isNotEmpty()
    }

    suspend fun recordCreatedCategory(categoryId: Int, name: String) = mutex.withLock {
        if (createdCategoryIdSet.add(categoryId)) {
            createdCategoryIds += categoryId
            createdCategoryNames += name
        }
    }

    suspend fun recordChanges(changes: List<OrganizeItemChange>): Int = mutex.withLock {
        if (changes.isNotEmpty()) {
            allChanges.addAll(changes)
        }
        allChanges.size
    }

    suspend fun allowNextWebSearch(maxCalls: Int): Boolean = mutex.withLock {
        if (webSearchCalls >= maxCalls) return false
        webSearchCalls++
        true
    }

    suspend fun remainingWebSearchQuota(maxCalls: Int): Int = mutex.withLock {
        (maxCalls - webSearchCalls).coerceAtLeast(0)
    }

    suspend fun snapshotResult(summary: String): OrganizerRunResult = mutex.withLock {
        OrganizerRunResult(
            summary = summary,
            createdCategoryIds = createdCategoryIds.toList(),
            createdCategoryNames = createdCategoryNames.toList(),
            changes = allChanges.toList(),
        )
    }

    private fun parseShortId(raw: String): Int? {
        val cleaned = raw.trim().removePrefix("#").removePrefix("＃").trim()
        return cleaned.toIntOrNull()?.takeIf { it > 0 }
    }
}

// ----------------------------------------------------------------------
// 7 大 KMP 安全 Koog SimpleTool 定义
// ----------------------------------------------------------------------

@Serializable
internal class EmptyOrganizerArgs {
    override fun toString(): String = "{}"
}

internal class GetInventoryOverviewTool(
    private val port: OrganizerInventoryPort,
    private val session: OrganizerSessionState,
    private val options: OrganizeOptions,
) : SimpleTool<EmptyOrganizerArgs>(
    argsType = typeToken<EmptyOrganizerArgs>(),
    name = ThingoryOrganizerAgent.TOOL_OVERVIEW,
    description = "获取全库家当概览：总件数、未分类件数、笼统在数码(#1)待细分数、缺品牌/型号数、完整分类列表(#id 名称 件数)以及已有品牌分布。",
) {
    override suspend fun execute(args: EmptyOrganizerArgs): String {
        val categories = port.listCategories()
        val items = port.listActiveItems()

        val uncategorizedCount = items.count { it.categoryId == null }
        val broadDigitalCount = items.count { it.categoryId == ThingoryOrganizerAgent.GENERAL_DIGITAL_CATEGORY_ID }
        val missingBrandCount = items.count { it.brand.isNullOrBlank() }
        val missingModelCount = items.count { it.model.isNullOrBlank() }
        val needsOrganizeCount = items.count { needsOrganize(it, options) }
        val processedCount = session.processedCount()

        val countByCategoryId = items.groupingBy { it.categoryId }.eachCount()
        val sortedCategories = categories.sortedWith(
            compareBy<Category> { it.sortOrder }.thenBy { it.uuid.toIntOrNull() ?: Int.MAX_VALUE },
        )

        val brandCounts = items
            .mapNotNull { it.brand?.trim()?.takeIf { b -> b.isNotEmpty() } }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })

        return buildString {
            appendLine("全库共 ${items.size} 件（待整理 $needsOrganizeCount 件：未分类 $uncategorizedCount、笼统数码(#1) $broadDigitalCount、缺品牌 $missingBrandCount、缺型号 $missingModelCount；本轮已更新 $processedCount 件）")
            appendLine("【现有分类表】")
            for (cat in sortedCategories) {
                val id = cat.uuid.toIntOrNull()
                val count = if (id != null) (countByCategoryId[id] ?: 0) else 0
                val tag = if (id != null && id <= CategoryNormalizer.BUILT_IN_MAX_ID) "内置" else "自定义"
                appendLine("- #${cat.uuid} ${cat.name} [$tag] (${count}件)")
            }
            if (brandCounts.isNotEmpty()) {
                appendLine("【库内已有品牌分布（Top ${minOf(40, brandCounts.size)}）】")
                appendLine(brandCounts.take(40).joinToString("、") { "${it.key}(${it.value})" })
            } else {
                appendLine("【库内已有品牌分布】暂无已录入品牌")
            }
        }
    }
}

@Serializable
internal data class ListItemsToolArgs(
    @property:LLMDescription("每页返回件数，1~30，默认 25")
    val limit: Int = 25,
    @property:LLMDescription("筛选范围：NEEDS_ORGANIZE（待整理，默认）| ALL（全部活跃物品）| CATEGORY（指定分类）")
    val scope: String = "NEEDS_ORGANIZE",
    @property:LLMDescription("可选分类整数 ID，用于只查看特定分类下的物品")
    val categoryId: Int? = null,
    @property:LLMDescription("是否仅返回本轮会话尚未巡检/处理的物品（默认 true，自动顺滑翻页不漏项）")
    val onlyUnprocessed: Boolean = true,
)

internal class ListItemsTool(
    private val port: OrganizerInventoryPort,
    private val session: OrganizerSessionState,
    private val options: OrganizeOptions,
) : SimpleTool<ListItemsToolArgs>(
    argsType = typeToken<ListItemsToolArgs>(),
    name = ThingoryOrganizerAgent.TOOL_LIST_ITEMS,
    description = "分页读取紧凑单行物品清单（使用短编号 #1..#N）。默认 onlyUnprocessed=true 自动向后翻页避免跳页漏项。",
) {
    override suspend fun execute(args: ListItemsToolArgs): String {
        val clampedLimit = args.limit.coerceIn(1, ThingoryOrganizerAgent.MAX_LIST_LIMIT)
        val normalizedScope = args.scope.trim().uppercase().ifEmpty { "NEEDS_ORGANIZE" }

        val categories = port.listCategories()
        val categoryNameById = categories.mapNotNull { cat ->
            cat.uuid.toIntOrNull()?.let { it to cat.name }
        }.toMap()
        val items = port.listActiveItems()
        val excludedIds = if (args.onlyUnprocessed) {
            session.snapshotUnprocessedExclusionIds()
        } else {
            emptySet()
        }

        val matching = items.mapNotNull { item ->
            val shortId = session.shortIdForUuid(item.uuid) ?: return@mapNotNull null
            if (args.onlyUnprocessed && shortId in excludedIds) return@mapNotNull null

            val matchesScope = when (normalizedScope) {
                "ALL" -> args.categoryId == null || item.categoryId == args.categoryId
                "CATEGORY" -> if (args.categoryId != null) {
                    item.categoryId == args.categoryId
                } else {
                    item.categoryId == null
                }
                else -> needsOrganize(item, options) && (args.categoryId == null || item.categoryId == args.categoryId)
            }
            if (!matchesScope) return@mapNotNull null
            shortId to item
        }

        if (matching.isEmpty()) {
            val inspected = session.inspectedCount()
            return "返回 0 件（scope=$normalizedScope 无更多待处理物品；本轮已巡检 $inspected/${session.totalMappedCount} 件）。若所有范围均已处理完毕，可直接输出整理总结。"
        }

        val page = matching.take(clampedLimit)
        val remaining = (matching.size - page.size).coerceAtLeast(0)
        if (args.onlyUnprocessed) {
            session.markListed(page.map { it.first })
        }

        return buildString {
            appendLine("返回 ${page.size} 件（当前范围剩余未展示 $remaining 件，scope=$normalizedScope）")
            for ((shortId, item) in page) {
                appendLine(formatCompactItemRow(shortId, item, categoryNameById))
            }
        }
    }
}

@Serializable
internal data class GetItemDetailToolArgs(
    @property:LLMDescription("物品短编号，例如 #12")
    val itemRef: String,
)

internal class GetItemDetailTool(
    private val port: OrganizerInventoryPort,
    private val session: OrganizerSessionState,
) : SimpleTool<GetItemDetailToolArgs>(
    argsType = typeToken<GetItemDetailToolArgs>(),
    name = ThingoryOrganizerAgent.TOOL_ITEM_DETAIL,
    description = "当列表中某件物品名称或备注被截断、难以判断型号或品类时，读取该物品完整未截断的名称、渠道、价格区间与长备注。",
) {
    override suspend fun execute(args: GetItemDetailToolArgs): String {
        val (shortId, uuid) = session.resolveItemUuid(args.itemRef)
            ?: return "未找到物品引用「${args.itemRef}」，请确认短编号（如 #12）是否正确。"
        val item = port.listActiveItems().firstOrNull { it.uuid == uuid }
            ?: return "物品 #$shortId 已不在活跃列表中。"
        val categoryName = item.categoryId?.let { cid ->
            port.listCategories().firstOrNull { it.uuid.toIntOrNull() == cid }?.name
        }

        return buildString {
            appendLine("已读取 #$shortId 完整详情")
            appendLine("name: ${item.name}")
            appendLine("category: ${item.categoryId?.let { "#$it(${categoryName ?: "未知"})" } ?: "null(未分类)"}")
            appendLine("brand: ${item.brand ?: "null"}")
            appendLine("model: ${item.model ?: "null"}")
            appendLine("channel: ${item.channel ?: "null"}")
            item.purchasePrice?.let { price ->
                val major = price / 100.0
                appendLine("price(只读参考): ${item.currency ?: "CNY"} $major")
            }
            appendLine("notes: ${item.notes?.trim()?.take(1200)?.ifEmpty { "null" } ?: "null"}")
        }
    }
}

@Serializable
internal data class OrganizerWebSearchToolArgs(
    @property:LLMDescription("精炼的型号或商品核实词，例如 'U2723QE 品牌 品类' 或 '27GP95R 显示器'")
    val query: String,
)

internal class OrganizerWebSearchTool(
    private val webSearchClient: WebSearchClient,
    private val searchConfig: WebSearchConfig,
    private val session: OrganizerSessionState,
) : SimpleTool<OrganizerWebSearchToolArgs>(
    argsType = typeToken<OrganizerWebSearchToolArgs>(),
    name = ThingoryOrganizerAgent.TOOL_WEB_SEARCH,
    description = "联网核实冷门型号代号（如 U2723QE、27GP95R、HX9996）对应的准确品牌、型号与品类。仅返回网页标题与摘要，单次整理限额 12 次。",
) {
    override suspend fun execute(args: OrganizerWebSearchToolArgs): String {
        val query = args.query.trim()
        if (query.isEmpty()) return "搜索词为空，请提供具体型号或商品名。"
        if (!session.allowNextWebSearch(ThingoryOrganizerAgent.MAX_WEB_SEARCH_CALLS)) {
            return "本轮联网核实次数已达上限（${ThingoryOrganizerAgent.MAX_WEB_SEARCH_CALLS} 次），请直接基于已有信息完成整理。"
        }

        val response = webSearchClient.search(
            query = query,
            mode = WebSearchMode.WEB,
            limit = 4,
            overrideConfig = searchConfig,
        ).getOrElse { err ->
            return "联网核实失败（${err.message ?: "网络异常"}），请结合物品名称与备注自行判断。"
        }

        val remaining = session.remainingWebSearchQuota(ThingoryOrganizerAgent.MAX_WEB_SEARCH_CALLS)
        if (response.webPages.isEmpty()) {
            return "未查到「$query」相关网页结果（剩余联网额度 $remaining 次）。"
        }

        return buildString {
            appendLine("核实「$query」返回 ${response.webPages.size} 条网页摘要（${response.providerLabel}，剩余额度 $remaining 次）")
            response.webPages.take(4).forEachIndexed { idx, page ->
                appendLine("${idx + 1}. ${page.title.trim()}")
                if (page.snippet.isNotBlank()) {
                    appendLine("   摘要：${sanitizeInline(page.snippet, maxLen = 160)}")
                }
            }
        }
    }
}

@Serializable
internal data class CreateCategoryToolArgs(
    @property:LLMDescription("简洁的新分类中文名（2~4 个中文字，如 宠物、车载、乐器、潮玩、工具、母婴）；禁止含品牌名或过长描述")
    val name: String,
    @property:LLMDescription("说明为何现有分类均无法覆盖该类物品")
    val reason: String = "",
)

internal class CreateCategoryTool(
    private val port: OrganizerInventoryPort,
    private val session: OrganizerSessionState,
    private val options: OrganizeOptions,
) : SimpleTool<CreateCategoryToolArgs>(
    argsType = typeToken<CreateCategoryToolArgs>(),
    name = ThingoryOrganizerAgent.TOOL_CREATE_CATEGORY,
    description = "当现有分类完全未覆盖某一生活领域（如宠物/车载/乐器/潮玩/工具/母婴）时申请新建分类。系统会自动做同义词对齐与防爆炸校验；若命中已有分类会直接返回现有 categoryId。",
) {
    override suspend fun execute(args: CreateCategoryToolArgs): String {
        val rawName = args.name.trim()
        if (rawName.isEmpty()) return "分类名称为空，无法创建。"

        val (category, newlyCreated) = port.createOrResolveCategory(
            rawName = rawName,
            allowCreate = options.allowCreateCategories,
        )
        val resolvedId = category?.uuid?.toIntOrNull()

        return when {
            category == null -> {
                if (!options.allowCreateCategories) {
                    "当前配置不允许新建分类，且「$rawName」未命中已有分类；请改选现有分类或归入 #5(其他)。"
                } else {
                    "分类名「$rawName」未通过规范校验（需为 2~4 个中文字的通用生活品类，不能含品牌名或无效词），请改用现有分类。"
                }
            }
            newlyCreated && resolvedId != null -> {
                session.recordCreatedCategory(resolvedId, category.name)
                "✨ 已新建分类「${category.name}」(#$resolvedId)，后续请直接使用 categoryId=$resolvedId。"
            }
            resolvedId != null -> {
                "已自动对齐到现有分类 #${resolvedId}(${category.name})（未重复新建），请直接使用 categoryId=$resolvedId。"
            }
            else -> {
                "分类「$rawName」解析异常，请改用现有分类列表中的整数 ID。"
            }
        }
    }
}

@Serializable
internal data class MergeCategoriesToolArgs(
    @property:LLMDescription("待合并删除的重复自定义分类整数 ID（必须 > 18，内置分类不可合并删除）")
    val fromCategoryId: Int,
    @property:LLMDescription("保留的目标分类整数 ID")
    val toCategoryId: Int,
    @property:LLMDescription("合并原因说明")
    val reason: String = "",
)

internal class MergeCategoriesTool(
    private val port: OrganizerInventoryPort,
) : SimpleTool<MergeCategoriesToolArgs>(
    argsType = typeToken<MergeCategoriesToolArgs>(),
    name = ThingoryOrganizerAgent.TOOL_MERGE_CATEGORIES,
    description = "将历史重复的自定义分类（仅允许 fromCategoryId > 18）合并至标准/目标分类，并清理空自定义分类。内置分类受硬保护不可删除。",
) {
    override suspend fun execute(args: MergeCategoriesToolArgs): String {
        if (args.fromCategoryId == args.toCategoryId) {
            return "源分类与目标分类相同（#${args.fromCategoryId}），无需合并。"
        }
        if (args.fromCategoryId <= CategoryNormalizer.BUILT_IN_MAX_ID) {
            return "拒绝合并：分类 #${args.fromCategoryId} 属于内置保护分类（id <= ${CategoryNormalizer.BUILT_IN_MAX_ID}），不可合并删除；请使用 batch_update_items 调整其下物品的分类。"
        }

        val categories = port.listCategories()
        val fromCat = categories.firstOrNull { it.uuid.toIntOrNull() == args.fromCategoryId }
            ?: return "源分类 #${args.fromCategoryId} 不存在，无法合并。"
        val toCat = categories.firstOrNull { it.uuid.toIntOrNull() == args.toCategoryId }
            ?: return "目标分类 #${args.toCategoryId} 不存在，请先检查分类表。"

        val movedCount = port.mergeCustomCategory(args.fromCategoryId, args.toCategoryId)
        return "已将自定义分类 #${args.fromCategoryId}(${fromCat.name}) 合并至 #${args.toCategoryId}(${toCat.name})，共迁移 $movedCount 件物品。"
    }
}

@Serializable
internal data class BatchUpdateItemArgs(
    @property:LLMDescription("物品短编号，例如 #12")
    val itemRef: String,
    @property:LLMDescription("目标分类整数 ID；不修改传 null")
    val categoryId: Int? = null,
    @property:LLMDescription("规范品牌名（国际英文如 Apple/Sony/Dell，国产中文如 小米/华为/大疆）；不修改或无法确定传 null")
    val brand: String? = null,
    @property:LLMDescription("去掉品牌前缀的精确型号或产品系列名；不修改或无法确定传 null")
    val model: String? = null,
    @property:LLMDescription("仅在全面规范模式且开启精简冗长标题时传入干净商品名；否则一律传 null")
    val cleanedName: String? = null,
    @property:LLMDescription("简短变更原因")
    val reason: String = "",
)

@Serializable
internal data class BatchUpdateItemsToolArgs(
    @property:LLMDescription("待更新物品补丁数组，单批最多 30 条")
    val updates: List<BatchUpdateItemArgs>,
)

internal class BatchUpdateItemsTool(
    private val port: OrganizerInventoryPort,
    private val session: OrganizerSessionState,
    private val options: OrganizeOptions,
) : SimpleTool<BatchUpdateItemsToolArgs>(
    argsType = typeToken<BatchUpdateItemsToolArgs>(),
    name = ThingoryOrganizerAgent.TOOL_BATCH_UPDATE_ITEMS,
    description = "批量写入整理后的分类、品牌、型号（以及允许时的精简商品名），单批最多 30 条。严禁也无法修改价格、日期、渠道、图片和备注。",
) {
    override suspend fun execute(args: BatchUpdateItemsToolArgs): String {
        if (args.updates.isEmpty()) {
            return "updates 列表为空，未执行任何更新。"
        }

        val allowNameCleaning = options.mode == OrganizeMode.FULL_NORMALIZE && options.cleanVerboseNames
        val capped = args.updates.take(ThingoryOrganizerAgent.MAX_BATCH_UPDATE_SIZE)
        val overflowCount = (args.updates.size - capped.size).coerceAtLeast(0)

        val patchesByUuid = LinkedHashMap<String, OrganizerBatchItemPatch>()
        val resolvedShortIds = mutableListOf<Int>()
        val unresolvedRefs = mutableListOf<String>()

        for (entry in capped) {
            val resolved = session.resolveItemUuid(entry.itemRef)
            if (resolved == null) {
                unresolvedRefs += entry.itemRef
                continue
            }
            val (shortId, uuid) = resolved
            val brand = cleanNullishString(entry.brand)
            val model = cleanNullishString(entry.model)
            val cleanedName = if (allowNameCleaning) cleanNullishString(entry.cleanedName) else null
            val categoryId = entry.categoryId?.takeIf { it > 0 }
            val reason = entry.reason.trim()

            resolvedShortIds += shortId
            if (categoryId == null && brand == null && model == null && cleanedName == null) {
                continue
            }
            patchesByUuid[uuid] = OrganizerBatchItemPatch(
                itemUuid = uuid,
                categoryId = categoryId,
                brand = brand,
                model = model,
                cleanedName = cleanedName,
                reason = reason,
            )
        }

        val patches = patchesByUuid.values.toList()
        val appliedChanges = if (patches.isNotEmpty()) {
            port.applyBatchPatches(patches, options)
        } else {
            emptyList()
        }

        session.markProcessed(resolvedShortIds)
        val totalChanges = session.recordChanges(appliedChanges)

        return buildString {
            appendLine("本批提交 ${patches.size} 件，实际更新 ${appliedChanges.size} 件（累计已更新 $totalChanges 件）")
            if (overflowCount > 0) {
                appendLine("提示：单批上限 ${ThingoryOrganizerAgent.MAX_BATCH_UPDATE_SIZE} 条，超出部分的 $overflowCount 条请分下一批提交。")
            }
            if (unresolvedRefs.isNotEmpty()) {
                appendLine("警告：以下物品引用未匹配到有效短编号：${unresolvedRefs.take(8).joinToString("、")}")
            }
        }
    }
}

// ----------------------------------------------------------------------
// Prompt 构造与通用辅助工具
// ----------------------------------------------------------------------

private val ORGANIZER_NULLISH_REGEX = Regex(
    """^(null|none|n/a|nil|无|没有|未知|不确定|-)?$""",
    RegexOption.IGNORE_CASE,
)

private val VERBOSE_ECOMMERCE_NOISE_REGEX = Regex(
    """(【[^】]+】|\[[^\]]+]|包邮|满减|立减|百亿补贴|京东自营|官方旗舰|券后|到手价|拍一发|限时特价|送膜|送壳)""",
)

private fun cleanNullishString(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return trimmed.takeUnless { ORGANIZER_NULLISH_REGEX.matches(it) }
}

private fun looksLikeVerboseEcommerceTitle(name: String): Boolean {
    val trimmed = name.trim()
    if (trimmed.length >= 28) return true
    return VERBOSE_ECOMMERCE_NOISE_REGEX.containsMatchIn(trimmed)
}

internal fun needsOrganize(item: Item, options: OrganizeOptions): Boolean {
    if (item.categoryId == null) return true
    if (item.categoryId == ThingoryOrganizerAgent.GENERAL_DIGITAL_CATEGORY_ID) return true
    if (item.brand.isNullOrBlank()) return true
    if (item.model.isNullOrBlank()) return true
    if (options.mode == OrganizeMode.FULL_NORMALIZE &&
        options.cleanVerboseNames &&
        looksLikeVerboseEcommerceTitle(item.name)
    ) {
        return true
    }
    return false
}

private fun sanitizeInline(raw: String, maxLen: Int): String {
    val collapsed = raw.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim()
    val compact = collapsed.replace(Regex("""\s+"""), " ")
    return if (compact.length > maxLen) {
        compact.take(maxLen - 1) + "…"
    } else {
        compact
    }
}

private fun formatCompactItemRow(
    shortId: Int,
    item: Item,
    categoryNameById: Map<Int, String>,
): String {
    val catLabel = item.categoryId?.let { cid ->
        val name = categoryNameById[cid] ?: "未知"
        "#$cid($name)"
    } ?: "null"
    val nameClean = sanitizeInline(item.name, maxLen = 72).replace("\"", "'")
    val brandClean = item.brand?.trim()?.takeIf { it.isNotEmpty() } ?: "null"
    val modelClean = item.model?.trim()?.takeIf { it.isNotEmpty() } ?: "null"
    val channelClean = item.channel?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { "\"${sanitizeInline(it, maxLen = 24).replace("\"", "'")}\"" }
        ?: "null"
    val noteClean = item.notes?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { "\"${sanitizeInline(it, maxLen = 48).replace("\"", "'")}\"" }
        ?: "null"
    return "#$shortId | name=\"$nameClean\" | cat=$catLabel | brand=$brandClean | model=$modelClean | channel=$channelClean | note=$noteClean"
}

private fun buildOrganizerSystemPrompt(
    options: OrganizeOptions,
    enableWebSearch: Boolean,
): String {
    val modeSection = when (options.mode) {
        OrganizeMode.FILL_MISSING_ONLY -> """【当前整理模式：仅补全缺失与细分数码（FILL_MISSING_ONLY）】
1. 分类规则：仅修改目前为「未分类（cat=null）」或「笼统数码（cat=#1）」的物品分类；用户已归入其他明确分类（如服饰、家居、显示器等）的物品，**严禁改动其 categoryId（传 null）**。
2. 品牌与型号规则：仅补全当前为 null/空白的 brand 与 model；已有值的字段保持不覆盖（传 null）。
3. 物品名称规则：**严禁修改任何物品名称，`cleanedName` 一律传 null**。"""

        OrganizeMode.FULL_NORMALIZE -> {
            val nameRule = if (options.cleanVerboseNames) {
                "3. 物品名称规则：允许将带有明显电商促销废话（如【百亿补贴】【京东自营】包邮满减赠品等）的冗长标题清洗为简洁准确的商品名填入 `cleanedName`；原本已简洁干净的商品名请保持 `cleanedName=null`。"
            } else {
                "3. 物品名称规则：**本次未开启标题精简，`cleanedName` 一律传 null，严禁修改任何物品名称**。"
            }
            """【当前整理模式：全面规范整理（FULL_NORMALIZE）】
1. 分类规则：全局纠偏错分品类，并将笼统在「数码(#1)」下的电子产品细分到最具体的品类；若库中存在重复自定义分类（id > ${CategoryNormalizer.BUILT_IN_MAX_ID}），可调用 `merge_categories` 合并清理。
2. 品牌与型号规则：统一全库同义/双语品牌（例如将「苹果」统一为 `Apple`、「索尼」统一为 `Sony`、「戴尔」统一为 `Dell`），补全并规范型号（剥离型号中多余的品牌前缀）。
$nameRule"""
        }
    }

    val categoryCreateRule = if (options.allowCreateCategories) {
        "- 新分类权限（已开启）：仅当现有全部分类都完全无法覆盖该独立生活领域（如 宠物、车载、乐器、潮玩、工具、母婴）时，先调用 `create_category(name, reason)`（严格 2~4 个中文字，严禁含品牌名或规格词），再把返回的真实 `categoryId` 写入物品。"
    } else {
        "- 新分类权限（已关闭）：**禁止新建分类**，请始终从 `get_inventory_overview` 返回的现有分类列表中挑选最贴合的整数 `categoryId`（实在无法归类时使用 #5 其他）。"
    }

    val webSearchRule = if (enableWebSearch) {
        "- 联网核实（已开启，限额 ${ThingoryOrganizerAgent.MAX_WEB_SEARCH_CALLS} 次）：仅在遇到纯字母/数字代号或冷门专业型号（如 `U2723QE`、`27GP95R`、`HX9996`）无法靠常识判断品牌与品类时调用 `web_search`；常见知名商品请直接判断，勿浪费额度。"
    } else {
        "- 联网核实（未开启）：请基于物品名称、渠道和备注进行准确判断，无法确定的品牌或型号留 null，严禁臆造。"
    }

    return """你是 Thingory（物志）的自主家当资产整理 Agent。你的任务是通过工具分批巡检并整理用户的全部在役物品，使分类细分精准、品牌命名统一、型号清晰可读。

$modeSection

【分类细分原则】
- 优先使用最具体的细分品类：手机→手机、平板/电纸书→平板、笔记本/主机/NAS→电脑、显示器/便携屏→显示器、耳机/音箱/麦克风→音频、键盘/鼠标/充电宝/拓展坞/硬盘/充电器→外设、手表/手环→穿戴、相机/镜头/无人机→影像、游戏机/手柄→游戏、大家电/小家电→家电；
- **绝不把细分电子产品继续留在「数码(#1)」**，「数码(#1)」仅留给路由器、智能家居中枢、随身 WiFi 等无法归入上述硬件品类的杂项电子设备。
$categoryCreateRule

【品牌与型号规范】
- `brand`：国际品牌用标准英文大小写（如 `Apple`、`Sony`、`Dell`、`LG`、`Logitech`、`ASUS`、`Nintendo`、`Dyson`、`Samsung`、`Bose`、`Keychron`）；国产品牌用标准中文（如 `小米`、`米家`、`华为`、`大疆`、`联想`、`绿联`、`安克`、`优衣库`、`追觅`、`石头`、`倍思`、`酷态科`）；无品牌/日用杂物/无法确定填 null。
- `model`：去掉品牌前缀的精确型号或产品系列名（如 `iPhone 16 Pro`、`MacBook Pro 14`、`U2723QE`、`WH-1000XM5`、`手环8`、`MX Master 3S`）；无法确定填 null，严禁瞎编。
$webSearchRule

【标准自主执行流程】
1. 首先调用 `get_inventory_overview` 获取全库统计、完整分类表（含准确整数 ID）与现有品牌分布。
2. 循环调用 `list_items(limit=25, scope=${if (options.mode == OrganizeMode.FULL_NORMALIZE) "\"ALL\"" else "\"NEEDS_ORGANIZE\""}, onlyUnprocessed=true)` 逐批读取物品。
3. 如单件物品备注被截断且信息不足，可按需调用 `get_item_detail`；如需建新类，先调用 `create_category` 拿到整数 ID。
4. 每读取完一批，立即调用 `batch_update_items` 批量落库（使用短编号 `#1`、`#2`…，仅提交需要修改的物品与字段，无需修改的物品直接跳过）。
5. 重复步骤 2~4，直到 `list_items` 返回 0 件剩余物品。
6. 全部处理完成后，停止调用工具，输出一段 60~180 字的简洁中文总结报告（概括本次更新件数、主要细分品类与品牌补全成果）。"""
}

private fun buildOrganizerUserMessage(
    totalItems: Int,
    options: OrganizeOptions,
): String = buildString {
    append("请开始自动整理我的家当库（当前共 $totalItems 件在役物品，模式：")
    append(
        when (options.mode) {
            OrganizeMode.FILL_MISSING_ONLY -> "仅补全缺失与细分数码"
            OrganizeMode.FULL_NORMALIZE -> if (options.cleanVerboseNames) "全面规范整理 + 精简冗长标题" else "全面规范整理"
        },
    )
    append("）。请先调用 get_inventory_overview 了解全库分类与品牌概况，再分批 list_items 并通过 batch_update_items 完成全部整理。")
}

private fun buildFallbackChunkSystemPrompt(options: OrganizeOptions): String {
    val modeDesc = when (options.mode) {
        OrganizeMode.FILL_MISSING_ONLY ->
            "当前为「仅补全缺失与细分数码」模式：仅修改 cat=null 或 cat=#1(数码) 的分类；仅补全空白 brand/model；严禁修改商品名（cleanedName 一律 null）。"
        OrganizeMode.FULL_NORMALIZE -> if (options.cleanVerboseNames) {
            "当前为「全面规范整理 + 精简标题」模式：可纠偏错分分类、统一品牌（国际英文如 Apple/Sony/Dell，国产中文如 小米/华为/大疆）、规范型号，并清洗冗长电商促销标题为 cleanedName（原本干净则传 null）。"
        } else {
            "当前为「全面规范整理」模式：可纠偏错分分类、统一品牌（国际英文如 Apple/Sony/Dell，国产中文如 小米/华为/大疆）、规范型号；严禁修改商品名（cleanedName 一律 null）。"
        }
    }
    val createRule = if (options.allowCreateCategories) {
        "若某物品属于现有分类完全未覆盖的生活领域（如 宠物、车载、乐器、潮玩、工具、母婴），可在 updates 对应项填 newCategoryName（2~4 字中文）并将 categoryId 置 null。"
    } else {
        "禁止新建分类，只能使用给定分类列表中的整数 categoryId，newCategoryName 一律填 null。"
    }
    return """你是 Thingory 家当资产整理助手。请严格输出单个 JSON 对象，禁止输出 Markdown 代码块或任何解释文字。
$modeDesc
分类原则：手机→手机、平板→平板、笔记本/主机→电脑、显示器→显示器、耳机/音箱→音频、键盘/鼠标/充电宝/硬盘→外设、手表/手环→穿戴、相机/镜头/无人机→影像、游戏机/手柄→游戏、电器→家电；绝不把细分电子产品留在 #1(数码)。
$createRule
品牌规范：国际品牌用标准英文（Apple/Sony/Dell/LG/Logitech/Nintendo/Dyson），国产品牌用标准中文（小米/华为/大疆/联想/绿联/安克）；型号去掉品牌前缀；不确定一律填 null。

必须严格返回以下 JSON 结构（仅列出需要修改的物品）：
{
  "newCategories": [],
  "updates": [
    {
      "itemRef": "#1",
      "categoryId": 9,
      "newCategoryName": null,
      "brand": "Dell",
      "model": "U2723QE",
      "cleanedName": null,
      "reason": "细分数码→显示器并补全品牌型号"
    }
  ]
}"""
}

private fun buildFallbackChunkUserPrompt(
    categories: List<Category>,
    chunkItems: List<Item>,
    categoryById: Map<Int, String>,
    session: OrganizerSessionState,
    options: OrganizeOptions,
): String = buildString {
    appendLine("【可用分类表】")
    categories
        .sortedWith(compareBy<Category> { it.sortOrder }.thenBy { it.uuid.toIntOrNull() ?: Int.MAX_VALUE })
        .forEach { cat ->
            appendLine("#${cat.uuid} ${cat.name}")
        }
    appendLine()
    appendLine("【待整理物品（${chunkItems.size} 件，模式=${options.mode.name}）】")
    for (item in chunkItems) {
        val shortId = session.shortIdForUuid(item.uuid) ?: continue
        appendLine(formatCompactItemRow(shortId, item, categoryById))
    }
    appendLine()
    append("请仅输出需要变更的物品 JSON：")
}

private fun JsonObject.cleanStr(key: String): String? {
    val prim = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull } ?: return null
    return cleanNullishString(prim.contentOrNull)
}

private fun JsonObject.intValue(key: String): Int? {
    val prim = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull } ?: return null
    return prim.intOrNull ?: prim.contentOrNull?.trim()?.removePrefix("#")?.toIntOrNull()
}

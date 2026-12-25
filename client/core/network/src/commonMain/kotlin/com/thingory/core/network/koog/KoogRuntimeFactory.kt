package com.thingory.core.network.koog

import ai.koog.http.client.KoogHttpClientException
import ai.koog.http.client.ktor.KtorKoogHttpClient
import ai.koog.prompt.executor.clients.ConnectionTimeoutConfig
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.executor.clients.LLMClientException
import ai.koog.prompt.executor.clients.anthropic.AnthropicClientSettings
import ai.koog.prompt.executor.clients.anthropic.AnthropicLLMClient
import ai.koog.prompt.executor.clients.google.GoogleClientSettings
import ai.koog.prompt.executor.clients.google.GoogleLLMClient
import ai.koog.prompt.executor.clients.openai.OpenAIClientSettings
import ai.koog.prompt.executor.clients.openai.OpenAILLMClient
import ai.koog.prompt.executor.llms.MultiLLMPromptExecutor
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import com.thingory.shared.domain.LlmConfig
import com.thingory.shared.domain.LlmProvider
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 封装一次 Koog 1.5.0 运行时实例（底层 [LLMClient]、[PromptExecutor] 与目标 [LLModel]）。
 * 使用完成后务必在 `finally` 中调用 [close] 释放派生 HTTP 客户端资源。
 */
data class KoogRuntimeBundle(
    val client: LLMClient,
    val executor: PromptExecutor,
    val model: LLModel,
) : AutoCloseable {
    override fun close() {
        executor.close()
    }
}

/**
 * JetBrains Koog 1.5.0 统一运行时工厂。
 *
 * 精确适配三大协议并规避 Koog 1.5.0 实证坑点：
 * 1. OpenAI 兼容渠道自动检测 `/v\d+(beta\d*)?` 路径后缀，避免 `/v1/v1/chat/completions` 404；
 * 2. Google Gemini 剥离末尾 `/v1beta/models` / `/v1beta` / `/v1`；
 * 3. Anthropic 剥离末尾 `/v1/messages` / `/v1`，并通过 `AnthropicClientSettings().modelVersionsMap + (llmModel to modelId)`
 *    动态注册任意自定义/中转模型，避免 `Unsupported model` 异常；
 * 4. 统一通过 [MultiLLMPromptExecutor] 包装，并为自定义 [LLModel] 赋予完整多模态与工具调用能力集；
 * 5. 复用宿主 Ktor [HttpClient]（OkHttp / Darwin）构建 [KtorKoogHttpClient.Factory]。
 */
object KoogRuntimeFactory {

    private val VERSIONED_PATH_SUFFIX = Regex(".*/v\\d+(?:beta\\d*)?$", RegexOption.IGNORE_CASE)
    private val ERROR_JSON = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val MULTIMODAL_AGENT_CAPABILITIES: List<LLMCapability> = listOf(
        LLMCapability.Completion,
        LLMCapability.Temperature,
        LLMCapability.Tools,
        LLMCapability.ToolChoice,
        LLMCapability.Vision.Image,
        LLMCapability.Schema.JSON.Basic,
        LLMCapability.OpenAIEndpoint.Completions,
    )

    private val DEFAULT_TIMEOUTS = ConnectionTimeoutConfig(
        requestTimeoutMillis = 180_000L,
        connectTimeoutMillis = 15_000L,
        socketTimeoutMillis = 180_000L,
    )

    fun create(
        config: LlmConfig,
        baseKtorClient: HttpClient,
        requireModel: Boolean = true,
        timeoutConfig: ConnectionTimeoutConfig = DEFAULT_TIMEOUTS,
    ): KoogRuntimeBundle {
        val rawUrl = config.baseUrl.trim().trimEnd('/')
        val apiKey = config.apiKey.trim()
        require(rawUrl.isNotEmpty()) { "请先填写接口地址（Base URL）" }
        require(apiKey.isNotEmpty()) { "请先填写 API Key" }

        val rawModel = config.model.trim()
        if (requireModel) {
            require(rawModel.isNotEmpty()) { "请先填写模型名称" }
        }
        val modelId = rawModel.ifEmpty { config.provider.defaultModel }.removePrefix("models/")

        val httpClientFactory = KtorKoogHttpClient.Factory(
            baseClient = baseKtorClient,
            withSse = true,
        )

        val (client: LLMClient, model: LLModel) = when (config.provider) {
            LlmProvider.OPENAI_COMPATIBLE -> {
                val normalizedBase = rawUrl
                    .removeSuffix("/chat/completions")
                    .removeSuffix("/models")
                    .trimEnd('/')
                val hasVersionSuffix = VERSIONED_PATH_SUFFIX.matches(normalizedBase)
                val settings = OpenAIClientSettings(
                    baseUrl = normalizedBase,
                    timeoutConfig = timeoutConfig,
                    chatCompletionsPath = if (hasVersionSuffix) "chat/completions" else "v1/chat/completions",
                    modelsPath = if (hasVersionSuffix) "models" else "v1/models",
                )
                val llmModel = LLModel(
                    provider = LLMProvider.OpenAI,
                    id = modelId,
                    capabilities = MULTIMODAL_AGENT_CAPABILITIES,
                    contextLength = 128_000L,
                    maxOutputTokens = 4_096L,
                )
                OpenAILLMClient(
                    apiKey = apiKey,
                    settings = settings,
                    httpClientFactory = httpClientFactory,
                ) to llmModel
            }

            LlmProvider.GEMINI -> {
                val normalizedBase = rawUrl
                    .removeSuffix("/v1beta/models")
                    .removeSuffix("/v1/models")
                    .removeSuffix("/v1beta")
                    .removeSuffix("/v1")
                    .trimEnd('/')
                val settings = GoogleClientSettings(
                    baseUrl = normalizedBase,
                    timeoutConfig = timeoutConfig,
                    defaultPath = "v1beta/models",
                )
                val llmModel = LLModel(
                    provider = LLMProvider.Google,
                    id = modelId,
                    capabilities = MULTIMODAL_AGENT_CAPABILITIES,
                    contextLength = 1_000_000L,
                    maxOutputTokens = 8_192L,
                )
                GoogleLLMClient(
                    apiKey = apiKey,
                    settings = settings,
                    httpClientFactory = httpClientFactory,
                ) to llmModel
            }

            LlmProvider.ANTHROPIC -> {
                val normalizedBase = rawUrl
                    .removeSuffix("/v1/messages")
                    .removeSuffix("/v1/models")
                    .removeSuffix("/messages")
                    .removeSuffix("/models")
                    .removeSuffix("/v1")
                    .trimEnd('/')
                val llmModel = LLModel(
                    provider = LLMProvider.Anthropic,
                    id = modelId,
                    capabilities = MULTIMODAL_AGENT_CAPABILITIES,
                    contextLength = 200_000L,
                    maxOutputTokens = 4_096L,
                )
                // Koog 1.5.0 的 DEFAULT_ANTHROPIC_MODEL_VERSIONS_MAP 为 internal，通过默认 Settings 公开属性获取并扩展
                val baseVersionsMap = AnthropicClientSettings().modelVersionsMap
                val settings = AnthropicClientSettings(
                    modelVersionsMap = baseVersionsMap + (llmModel to modelId),
                    baseUrl = normalizedBase,
                    messagesPath = "v1/messages",
                    modelsPath = "v1/models",
                    timeoutConfig = timeoutConfig,
                )
                AnthropicLLMClient(
                    apiKey = apiKey,
                    settings = settings,
                    httpClientFactory = httpClientFactory,
                ) to llmModel
            }
        }

        return KoogRuntimeBundle(
            client = client,
            executor = MultiLLMPromptExecutor(client),
            model = model,
        )
    }

    /** 将 Koog 客户端/HTTP 异常格式化为面向用户的可读中文说明。 */
    internal fun formatKoogError(provider: LlmProvider, error: Throwable): String {
        val httpEx = findCause<KoogHttpClientException>(error)
        if (httpEx != null) {
            val code = httpEx.statusCode
            val hint = when (code) {
                400 -> "请求参数错误"
                401 -> "鉴权失败，请检查 API Key"
                403 -> "无权限访问该模型或接口"
                404 -> "接口路径或模型不存在"
                429 -> "请求过于频繁或额度不足"
                in 500..599 -> "服务端暂时不可用"
                else -> "请求失败"
            }
            val upstream = extractUpstreamErrorMessage(httpEx.errorBody.orEmpty())
            val statusLabel = code?.let { "（HTTP $it）" }.orEmpty()
            return if (upstream.isNotEmpty()) {
                "${provider.displayName} $hint$statusLabel：$upstream"
            } else {
                "${provider.displayName} $hint$statusLabel"
            }
        }

        val llmEx = findCause<LLMClientException>(error)
        val rawMsg = (llmEx?.cause?.message ?: llmEx?.message ?: error.message)
            ?.replace('\n', ' ')
            ?.trim()
            .orEmpty()
        return if (rawMsg.isNotEmpty()) {
            "${provider.displayName} 调用失败：${rawMsg.take(240)}"
        } else {
            "${provider.displayName} 调用失败，请检查网络或模型配置"
        }
    }

    private inline fun <reified T : Throwable> findCause(throwable: Throwable): T? {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 8) {
            if (current is T) return current
            current = current.cause
            depth++
        }
        return null
    }

    private fun extractUpstreamErrorMessage(rawBody: String): String {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return ""
        val parsed = runCatching { ERROR_JSON.parseToJsonElement(trimmed) }.getOrNull()
        val extracted = extractMessageFromJson(parsed)
        return (extracted ?: trimmed).replace('\n', ' ').trim().take(240)
    }

    private fun extractMessageFromJson(element: JsonElement?): String? {
        if (element == null || element is JsonNull) return null
        return when (element) {
            is JsonObject -> {
                val errNode = element["error"]
                when (errNode) {
                    is JsonObject -> (errNode["message"] as? JsonPrimitive)?.contentOrNull
                        ?: (errNode["status"] as? JsonPrimitive)?.contentOrNull

                    is JsonPrimitive -> errNode.contentOrNull
                    else -> null
                } ?: (element["message"] as? JsonPrimitive)?.contentOrNull
                    ?: (element["detail"] as? JsonPrimitive)?.contentOrNull
            }

            is JsonArray -> element.firstOrNull()?.let { extractMessageFromJson(it) }
            is JsonPrimitive -> element.contentOrNull
        }
    }
}

fun createKoogRuntime(
    config: LlmConfig,
    baseKtorClient: HttpClient,
    requireModel: Boolean = true,
): KoogRuntimeBundle = KoogRuntimeFactory.create(
    config = config,
    baseKtorClient = baseKtorClient,
    requireModel = requireModel,
)

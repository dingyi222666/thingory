package com.thingory.core.network.koog

import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.ConnectionTimeoutConfig
import com.thingory.shared.domain.LlmConfig
import com.thingory.shared.repository.LlmConnectionTester
import com.thingory.shared.repository.LlmModelFetcher
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlin.time.TimeSource

/**
 * 100% 基于 JetBrains Koog 1.5.0 的 LLM 连通性测试与模型列表拉取网关。
 * 彻底移除一切手写 OpenAI / Gemini / Anthropic HTTP 协议代码。
 */
class KoogLlmGateway(
    private val httpClient: HttpClient,
) : LlmConnectionTester, LlmModelFetcher {

    override suspend fun testConnection(config: LlmConfig): Result<String> {
        val runtime = try {
            KoogRuntimeFactory.create(
                config = config,
                baseKtorClient = httpClient,
                requireModel = true,
                timeoutConfig = QUICK_CHECK_TIMEOUTS,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return Result.failure(t)
        }

        val mark = TimeSource.Monotonic.markNow()
        return try {
            runtime.executor.execute(
                prompt = prompt("ping") {
                    user("Reply OK")
                },
                model = runtime.model,
                tools = emptyList(),
            )
            val elapsedMs = mark.elapsedNow().inWholeMilliseconds
            Result.success("已连接 · ${runtime.model.id} (${elapsedMs}ms)")
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(
                IllegalStateException(
                    KoogRuntimeFactory.formatKoogError(config.provider, t),
                    t,
                ),
            )
        } finally {
            runtime.close()
        }
    }

    override suspend fun fetchModels(config: LlmConfig): Result<List<String>> {
        val runtime = try {
            KoogRuntimeFactory.create(
                config = config,
                baseKtorClient = httpClient,
                requireModel = false,
                timeoutConfig = QUICK_CHECK_TIMEOUTS,
            )
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            return Result.failure(t)
        }

        return try {
            val models = runtime.client.models()
                .map { it.id.trim().removePrefix("models/") }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
            if (models.isEmpty()) {
                Result.failure(IllegalStateException("该接口未返回可用模型列表，请手动填写模型名称"))
            } else {
                Result.success(models)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(
                IllegalStateException(
                    "${KoogRuntimeFactory.formatKoogError(config.provider, t)}（如中转站未开放模型列表接口，可直接手动填写模型名称）",
                    t,
                ),
            )
        } finally {
            runtime.close()
        }
    }

    private companion object {
        val QUICK_CHECK_TIMEOUTS = ConnectionTimeoutConfig(
            requestTimeoutMillis = 30_000L,
            connectTimeoutMillis = 12_000L,
            socketTimeoutMillis = 30_000L,
        )
    }
}

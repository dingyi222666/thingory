package com.thingory.shared.domain

import kotlinx.serialization.Serializable

/**
 * 纯本地直连 LLM 服务商协议类型。
 *
 * 客户端直接向所配置的模型端点发起多模态请求，不再经由任何后端服务器中转。
 */
@Serializable
enum class LlmProvider(
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
) {
    OPENAI_COMPATIBLE(
        displayName = "OpenAI 兼容",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
    ),
    GEMINI(
        displayName = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        defaultModel = "gemini-2.5-flash",
    ),
    ANTHROPIC(
        displayName = "Anthropic Claude",
        defaultBaseUrl = "https://api.anthropic.com",
        defaultModel = "claude-sonnet-4-20250514",
    ),
}

/** 常用视觉大模型快捷预设（均支持图片多模态识别）。 */
data class LlmPreset(
    val id: String,
    val name: String,
    val provider: LlmProvider,
    val baseUrl: String,
    val defaultModel: String,
    val suggestedModels: List<String>,
    val note: String,
)

object LlmPresets {
    val all: List<LlmPreset> = listOf(
        LlmPreset(
            id = "openai",
            name = "OpenAI",
            provider = LlmProvider.OPENAI_COMPATIBLE,
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-4o-mini",
            suggestedModels = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini"),
            note = "官方接口或任意 OpenAI 协议中转",
        ),
        LlmPreset(
            id = "gemini",
            name = "Gemini",
            provider = LlmProvider.GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com",
            defaultModel = "gemini-2.5-flash",
            suggestedModels = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash"),
            note = "原生多模态识别速度快，性价比高",
        ),
        LlmPreset(
            id = "qwen",
            name = "通义千问 VL",
            provider = LlmProvider.OPENAI_COMPATIBLE,
            baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            defaultModel = "qwen-vl-max",
            suggestedModels = listOf("qwen-vl-max", "qwen-vl-plus", "qwen2.5-vl-72b-instruct"),
            note = "国内直连稳定，中文订单截图识别佳",
        ),
        LlmPreset(
            id = "claude",
            name = "Claude",
            provider = LlmProvider.ANTHROPIC,
            baseUrl = "https://api.anthropic.com",
            defaultModel = "claude-sonnet-4-20250514",
            suggestedModels = listOf("claude-sonnet-4-20250514", "claude-3-5-haiku-20241022"),
            note = "Anthropic Messages API",
        ),
        LlmPreset(
            id = "openrouter",
            name = "OpenRouter",
            provider = LlmProvider.OPENAI_COMPATIBLE,
            baseUrl = "https://openrouter.ai/api/v1",
            defaultModel = "google/gemini-2.5-flash",
            suggestedModels = listOf(
                "google/gemini-2.5-flash",
                "openai/gpt-4o-mini",
                "anthropic/claude-sonnet-4",
            ),
            note = "聚合多家视觉模型，按量计费",
        ),
        LlmPreset(
            id = "siliconflow",
            name = "硅基流动",
            provider = LlmProvider.OPENAI_COMPATIBLE,
            baseUrl = "https://api.siliconflow.cn/v1",
            defaultModel = "Qwen/Qwen2.5-VL-72B-Instruct",
            suggestedModels = listOf(
                "Qwen/Qwen2.5-VL-72B-Instruct",
                "Qwen/Qwen2.5-VL-32B-Instruct",
            ),
            note = "国内直连开源视觉模型服务",
        ),
    )
}

/**
 * 本地持久化的大模型配置（仅保存在设备本地 DataStore）。
 */
@Serializable
data class LlmConfig(
    val provider: LlmProvider = LlmProvider.OPENAI_COMPATIBLE,
    val baseUrl: String = LlmProvider.OPENAI_COMPATIBLE.defaultBaseUrl,
    val apiKey: String = "",
    val model: String = LlmProvider.OPENAI_COMPATIBLE.defaultModel,
    val customPrompt: String = "",
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank()

    val displaySummary: String
        get() = if (isConfigured) "${provider.displayName} · $model" else "未配置"
}

/**
 * 持久化外观偏好（对应 Prism UI 外观状态）。
 */
@Serializable
data class AppearanceConfig(
    val seedColorArgb: Long = SYSTEM_SEED_COLOR_ARGB,
    val colorStyleName: String = "Vivid",
    val pureBlack: Boolean = false,
    val liquidGlass: Boolean = true,
    /** null = 跟随系统，false = 浅色，true = 深色。 */
    val darkModeOverride: Boolean? = null,
) {
    val isFollowSystemColor: Boolean
        get() = seedColorArgb == SYSTEM_SEED_COLOR_ARGB

    companion object {
        /** 哨兵值：跟随系统 MD3 动态壁纸取色（取不到时回退 [DEFAULT_FALLBACK_SEED_COLOR_ARGB]）。 */
        const val SYSTEM_SEED_COLOR_ARGB: Long = 0L

        /** 系统不支持壁纸动态取色时的默认回退种子色（森林绿）。 */
        const val DEFAULT_FALLBACK_SEED_COLOR_ARGB: Long = 0xFF315C4AL
    }
}

/** 本地数据库备份统计摘要。 */
data class BackupSummary(
    val itemCount: Int = 0,
    val eventCount: Int = 0,
    val stockCount: Int = 0,
    val subscriptionCount: Int = 0,
    val wishCount: Int = 0,
    val categoryCount: Int = 0,
)

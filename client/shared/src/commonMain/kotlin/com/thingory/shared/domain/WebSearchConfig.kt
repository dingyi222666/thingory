package com.thingory.shared.domain

import kotlinx.serialization.Serializable

@Serializable
enum class WebSearchProvider(
    val displayName: String,
    val requiresApiKey: Boolean,
    val requiresEndpointUrl: Boolean,
    val defaultEndpointUrl: String = "",
    val isFreeZeroConfig: Boolean = false,
    val subtitle: String,
) {
    FREE_AUTO(
        displayName = "智能免配",
        requiresApiKey = false,
        requiresEndpointUrl = false,
        isFreeZeroConfig = true,
        subtitle = "Bing 国内版优先，自动降级 360 / 百度，开箱即用",
    ),
    BING_CN(
        displayName = "Bing 国内版",
        requiresApiKey = false,
        requiresEndpointUrl = false,
        isFreeZeroConfig = true,
        subtitle = "免配置 · 同时支持网页摘要与商品图",
    ),
    SO_360(
        displayName = "360 图片",
        requiresApiKey = false,
        requiresEndpointUrl = false,
        isFreeZeroConfig = true,
        subtitle = "免配置 · 电商白底大图命中高",
    ),
    BAIDU(
        displayName = "百度图片",
        requiresApiKey = false,
        requiresEndpointUrl = false,
        isFreeZeroConfig = true,
        subtitle = "免配置 · 日用与国货词条全",
    ),
    DUCKDUCKGO(
        displayName = "DuckDuckGo",
        requiresApiKey = false,
        requiresEndpointUrl = false,
        isFreeZeroConfig = true,
        subtitle = "免配置 · 需海外网络环境",
    ),
    BOCHA(
        displayName = "博查 Bocha",
        requiresApiKey = true,
        requiresEndpointUrl = false,
        defaultEndpointUrl = "https://api.bochaai.com/v1/web-search",
        subtitle = "国内原生直连 · 单次返回网页摘要与图片",
    ),
    TAVILY(
        displayName = "Tavily",
        requiresApiKey = true,
        requiresEndpointUrl = false,
        defaultEndpointUrl = "https://api.tavily.com/search",
        subtitle = "每月 1,000 次免费 · 原生 include_images",
    ),
    SERPER(
        displayName = "Serper (Google)",
        requiresApiKey = true,
        requiresEndpointUrl = false,
        defaultEndpointUrl = "https://google.serper.dev",
        subtitle = "Google 网页与图片索引 · 注册赠 2,500 次",
    ),
    SEARXNG(
        displayName = "SearXNG",
        requiresApiKey = false,
        requiresEndpointUrl = true,
        subtitle = "自建或公共聚合实例（需开启 format=json）",
    ),
    EXA(
        displayName = "Exa AI",
        requiresApiKey = true,
        requiresEndpointUrl = false,
        defaultEndpointUrl = "https://api.exa.ai/search",
        subtitle = "语义网页检索 · 配合主图提取抓官网渲染图",
    ),
    JINA(
        displayName = "Jina Search",
        requiresApiKey = true,
        requiresEndpointUrl = false,
        defaultEndpointUrl = "https://s.jina.ai",
        subtitle = "网页搜索与动态详情页解析",
    ),
    BRAVE(
        displayName = "Brave Search",
        requiresApiKey = true,
        requiresEndpointUrl = false,
        defaultEndpointUrl = "https://api.search.brave.com/res/v1",
        subtitle = "独立索引 · 支持网页与图片搜索",
    ),
    CUSTOM_HTTP(
        displayName = "自定义 HTTP",
        requiresApiKey = false,
        requiresEndpointUrl = true,
        subtitle = "支持含 {query} 的 GET 模板或 POST JSON",
    ),
}

@Serializable
data class WebSearchConfig(
    val enabled: Boolean = true,
    val provider: WebSearchProvider = WebSearchProvider.FREE_AUTO,
    val endpointUrl: String = "",
    val apiKey: String = "",
    val preferSquareProductShot: Boolean = true,
) {
    val isReady: Boolean
        get() = when {
            !enabled -> false
            provider.requiresEndpointUrl && endpointUrl.isBlank() -> false
            provider.requiresApiKey && apiKey.isBlank() -> false
            else -> true
        }

    val effectiveEndpointUrl: String
        get() = endpointUrl.trim().ifBlank { provider.defaultEndpointUrl }

    val displaySummary: String
        get() = if (!enabled) "已关闭" else provider.displayName
}

@Serializable
enum class WebSearchMode {
    HYBRID,
    IMAGES,
    WEB,
}

@Serializable
data class WebPageResult(
    val title: String,
    val url: String,
    val snippet: String = "",
    val sourceLabel: String = "",
)

@Serializable
data class ProductImageCandidate(
    val id: String,
    val imageUrl: String,
    val thumbnailUrl: String = imageUrl,
    val title: String = "",
    val sourceLabel: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val isLocalCrop: Boolean = false,
    val localUri: String? = null,
)

@Serializable
data class WebSearchResponse(
    val providerLabel: String,
    val webPages: List<WebPageResult> = emptyList(),
    val images: List<ProductImageCandidate> = emptyList(),
)

data class WebSearchTestResult(
    val providerLabel: String,
    val elapsedMs: Long,
    val webPageCount: Int,
    val images: List<ProductImageCandidate>,
)

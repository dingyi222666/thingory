package com.thingory.core.network.search

import com.thingory.core.network.hasValidImageMagic
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.WebPageResult
import com.thingory.shared.domain.WebSearchConfig
import com.thingory.shared.domain.WebSearchMode
import com.thingory.shared.domain.WebSearchProvider
import com.thingory.shared.domain.WebSearchResponse
import com.thingory.shared.domain.WebSearchTestResult
import com.thingory.shared.repository.WebSearchConfigRepository
import com.thingory.shared.repository.WebSearchTester
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.appendPathSegments
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs
import kotlin.time.TimeSource

/**
 * 通用联网搜索引擎层，完整支持 13 个免配直连与可配置 API 搜索源 + 双级容错商品图下载。
 */
class WebSearchClient(
    private val httpClient: HttpClient,
    private val configRepository: WebSearchConfigRepository,
) : WebSearchTester {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * 使用当前持久化配置（或 [overrideConfig]）执行联网搜索。
     */
    suspend fun search(
        query: String,
        mode: WebSearchMode = WebSearchMode.HYBRID,
        limit: Int = 6,
        overrideConfig: WebSearchConfig? = null,
    ): Result<WebSearchResponse> = runSuspendCatching {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotEmpty()) { "搜索关键词不能为空" }

        val config = overrideConfig ?: configRepository.current()
        require(config.enabled) { "联网搜索已在设置中关闭" }
        if (config.provider.requiresEndpointUrl) {
            require(config.effectiveEndpointUrl.isNotBlank()) { "请先填写 ${config.provider.displayName} 的接口地址" }
        }
        if (config.provider.requiresApiKey) {
            require(config.apiKey.isNotBlank()) { "请先填写 ${config.provider.displayName} 的 API Key" }
        }

        val clampedLimit = limit.coerceIn(1, 16)
        val rawResponse = when (config.provider) {
            WebSearchProvider.FREE_AUTO -> searchFreeAuto(cleanQuery, mode, clampedLimit, config)
            WebSearchProvider.BING_CN -> searchBingCn(cleanQuery, mode, clampedLimit)
            WebSearchProvider.SO_360 -> search360(cleanQuery, clampedLimit)
            WebSearchProvider.BAIDU -> searchBaidu(cleanQuery, clampedLimit)
            WebSearchProvider.DUCKDUCKGO -> searchDuckDuckGo(cleanQuery, clampedLimit)
            WebSearchProvider.BOCHA -> searchBocha(cleanQuery, clampedLimit, config)
            WebSearchProvider.TAVILY -> searchTavily(cleanQuery, clampedLimit, config)
            WebSearchProvider.SERPER -> searchSerper(cleanQuery, mode, clampedLimit, config)
            WebSearchProvider.SEARXNG -> searchSearxng(cleanQuery, mode, clampedLimit, config)
            WebSearchProvider.EXA -> searchExa(cleanQuery, clampedLimit, config)
            WebSearchProvider.JINA -> searchJina(cleanQuery, clampedLimit, config)
            WebSearchProvider.BRAVE -> searchBrave(cleanQuery, mode, clampedLimit, config)
            WebSearchProvider.CUSTOM_HTTP -> searchCustomHttp(cleanQuery, mode, clampedLimit, config)
        }

        val rankedImages = rankAndFilterImages(
            raw = rawResponse.images,
            query = cleanQuery,
            preferSquare = config.preferSquareProductShot,
            limit = clampedLimit,
        )
        val dedupedPages = deduplicatePages(rawResponse.webPages, maxPages = 8)

        WebSearchResponse(
            providerLabel = rawResponse.providerLabel,
            webPages = dedupedPages,
            images = rankedImages,
        )
    }

    override suspend fun testSearch(
        config: WebSearchConfig,
        query: String,
    ): Result<WebSearchTestResult> = runSuspendCatching {
        val mark = TimeSource.Monotonic.markNow()
        val testConfig = config.copy(enabled = true)
        val response = search(
            query = query.trim().ifEmpty { "Sony WH-1000XM5" },
            mode = WebSearchMode.HYBRID,
            limit = 6,
            overrideConfig = testConfig,
        ).getOrThrow()

        if (response.images.isEmpty() && response.webPages.isEmpty()) {
            throw IllegalStateException("${response.providerLabel} 未返回任何网页或图片结果")
        }

        WebSearchTestResult(
            providerLabel = response.providerLabel,
            elapsedMs = mark.elapsedNow().inWholeMilliseconds,
            webPageCount = response.webPages.size,
            images = response.images,
        )
    }

    /**
     * 双级容错图片下载：
     * 1. 先尝试下载高清原图 [ProductImageCandidate.imageUrl]，校验非空与有效图片魔数（拦截防盗链 HTML）；
     * 2. 若失败，自动回退下载 [ProductImageCandidate.thumbnailUrl] 并同样校验图片魔数。
     */
    suspend fun downloadImageBytes(candidate: ProductImageCandidate): Result<ByteArray> = runSuspendCatching {
        val urls = buildList<String> {
            fun addWithHttpsUpgrade(raw: String?) {
                val normalized = raw?.let { normalizeHttpUrl(it) } ?: return
                if (normalized.startsWith("http://", ignoreCase = true)) {
                    val upgraded = "https://" + normalized.substring(7)
                    if (none { it.equals(upgraded, ignoreCase = true) }) add(upgraded)
                }
                if (none { it.equals(normalized, ignoreCase = true) }) add(normalized)
            }
            addWithHttpsUpgrade(candidate.imageUrl)
            addWithHttpsUpgrade(candidate.thumbnailUrl)
        }
        require(urls.isNotEmpty()) { "候选图片缺少有效下载地址" }

        var lastError: Throwable? = null
        for (targetUrl in urls) {
            try {
                val bytes = fetchValidatedImageBytes(targetUrl)
                if (bytes != null) return@runSuspendCatching bytes
                lastError = IllegalStateException("返回内容不是有效图片（可能触发防盗链）")
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IllegalStateException(
            "下载候选商品图失败：${lastError?.message ?: "图片源不可达"}",
            lastError,
        )
    }

    private suspend fun fetchValidatedImageBytes(url: String): ByteArray? {
        val origin = extractOrigin(url)
        val response = httpClient.get(url) {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }
            header(HttpHeaders.UserAgent, BROWSER_USER_AGENT)
            header(HttpHeaders.Accept, "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            if (origin != null) {
                header(HttpHeaders.Referrer, "$origin/")
            }
        }
        if (!response.status.isSuccess()) return null
        val bytes = response.bodyAsBytes()
        if (bytes.size < MIN_IMAGE_BYTES || bytes.size > MAX_IMAGE_BYTES) return null
        return if (hasValidImageMagic(bytes)) bytes else null
    }

    // ------------------------------------------------------------------
    // 1. FREE_AUTO: Bing CN -> 360 -> Baidu 自动串联降级
    // ------------------------------------------------------------------

    private suspend fun searchFreeAuto(
        query: String,
        mode: WebSearchMode,
        limit: Int,
        config: WebSearchConfig,
    ): WebSearchResponse {
        val usedProviders = mutableListOf<String>()
        val pages = mutableListOf<WebPageResult>()
        val images = mutableListOf<ProductImageCandidate>()
        var lastError: Throwable? = null

        val bingResult = runCatchingIgnoreCancel { searchBingCn(query, mode, limit) }
        bingResult.onSuccess { res ->
            if (res.images.isNotEmpty() || res.webPages.isNotEmpty()) {
                usedProviders += "Bing 国内版"
                pages += res.webPages
                images += res.images
            }
        }.onFailure { lastError = it }

        val bingRelevant = if (mode != WebSearchMode.WEB) {
            rankAndFilterImages(
                raw = images,
                query = query,
                preferSquare = config.preferSquareProductShot,
                limit = limit,
                requireRelevantOnly = true,
            )
        } else {
            emptyList()
        }

        val needMoreImages = mode != WebSearchMode.WEB && bingRelevant.size < minOf(limit, 4)

        if (needMoreImages) {
            // 仅保留 Bing 的相关有效图，避免后追加的 360 候选被前排无关条目挤占顺位
            images.clear()
            images += bingRelevant
            val so360Result = runCatchingIgnoreCancel { search360(query, limit) }
            so360Result.onSuccess { res ->
                if (res.images.isNotEmpty()) {
                    usedProviders += "360 图片"
                    images += res.images
                }
            }.onFailure { lastError = it }
        }

        val stillNeedImages = mode != WebSearchMode.WEB &&
            rankAndFilterImages(
                raw = images,
                query = query,
                preferSquare = config.preferSquareProductShot,
                limit = limit,
                requireRelevantOnly = true,
            ).size < 2

        if (stillNeedImages) {
            val baiduResult = runCatchingIgnoreCancel { searchBaidu(query, limit) }
            baiduResult.onSuccess { res ->
                if (res.images.isNotEmpty()) {
                    usedProviders += "百度图片"
                    images += res.images
                }
            }.onFailure { lastError = it }
        }

        if (images.isEmpty() && pages.isEmpty() && lastError != null) {
            throw IllegalStateException("免配搜索源暂不可用：${lastError?.message}", lastError)
        }

        val label = if (usedProviders.isEmpty()) {
            WebSearchProvider.FREE_AUTO.displayName
        } else {
            "智能免配 · ${usedProviders.joinToString(" + ")}"
        }
        return WebSearchResponse(
            providerLabel = label,
            webPages = pages,
            images = images,
        )
    }

    // ------------------------------------------------------------------
    // 2. BING_CN: cn.bing.com/images/async + cn.bing.com/search
    // ------------------------------------------------------------------

    private suspend fun searchBingCn(
        query: String,
        mode: WebSearchMode,
        limit: Int,
    ): WebSearchResponse = coroutineScope {
        val count = maxOf(limit * 2, 16)

        val imagesDeferred = if (mode != WebSearchMode.WEB) {
            async {
                runCatchingIgnoreCancel {
                    val html = getText(
                        url = "https://cn.bing.com/images/async",
                        queryParams = mapOf(
                            "q" to query,
                            "first" to "1",
                            "count" to count.toString(),
                            "mmasync" to "1",
                            "mkt" to "zh-CN",
                            "setlang" to "zh-CN",
                            "ensearch" to "0",
                        ),
                        headers = mapOf(
                            HttpHeaders.Referrer to "https://cn.bing.com/images/search",
                        ),
                    )
                    parseBingImagesHtml(html)
                }.getOrDefault(emptyList())
            }
        } else {
            null
        }

        val pagesDeferred = if (mode != WebSearchMode.IMAGES) {
            async {
                runCatchingIgnoreCancel {
                    val html = getText(
                        url = "https://cn.bing.com/search",
                        queryParams = mapOf(
                            "q" to query,
                            "mkt" to "zh-CN",
                            "setlang" to "zh-CN",
                            "ensearch" to "0",
                        ),
                        headers = mapOf(
                            HttpHeaders.Referrer to "https://cn.bing.com/",
                        ),
                    )
                    parseBingWebHtml(html)
                }.getOrDefault(emptyList())
            }
        } else {
            null
        }

        WebSearchResponse(
            providerLabel = WebSearchProvider.BING_CN.displayName,
            webPages = pagesDeferred?.await().orEmpty(),
            images = imagesDeferred?.await().orEmpty(),
        )
    }

    internal fun parseBingImagesHtml(html: String): List<ProductImageCandidate> {
        val out = mutableListOf<ProductImageCandidate>()
        val anchorMatches = BING_ANCHOR_META_REGEX.findAll(html)
            .filter { it.value.contains("iusc", ignoreCase = true) }
            .toList()
        val matches = anchorMatches.ifEmpty { BING_META_ATTR_REGEX.findAll(html).toList() }

        for (match in matches) {
            val rawJson = unescapeHtml(match.groupValues[1].ifEmpty { match.groupValues[2] })
            val obj = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: continue
            val murl = obj.str("murl")?.let { normalizeHttpUrl(it) }
            val turl = obj.str("turl")?.let { normalizeHttpUrl(it) }
            val primary = murl ?: turl ?: continue
            val thumb = turl ?: primary
            val title = obj.str("t")?.let { stripHtmlTags(it) }.orEmpty()
            val pageUrl = obj.str("purl").orEmpty()

            var width = obj.intVal("w") ?: obj.intVal("mw")
            var height = obj.intVal("h") ?: obj.intVal("mh")
            if (width == null || height == null) {
                val (parsedW, parsedH) = extractBingTrailingDimensions(html, match.range.last + 1)
                if (width == null) width = parsedW
                if (height == null) height = parsedH
            }

            out += ProductImageCandidate(
                id = "",
                imageUrl = primary,
                thumbnailUrl = thumb,
                title = title,
                sourceLabel = if (pageUrl.isNotBlank()) extractHostLabel(pageUrl) else extractHostLabel(primary),
                width = width,
                height = height,
            )
        }
        return out
    }

    private fun extractBingTrailingDimensions(html: String, startIndex: Int): Pair<Int?, Int?> {
        if (startIndex >= html.length) return null to null
        val maxEnd = minOf(html.length, startIndex + 1_600)
        val rawSlice = html.substring(startIndex, maxEnd)
        val nextCardIdx = rawSlice.indexOf("class=\"iusc\"")
        val slice = if (nextCardIdx > 0) rawSlice.substring(0, nextCardIdx) else rawSlice
        val dimMatch = BING_HTML_DIM_REGEX.find(slice) ?: return null to null
        return dimMatch.groupValues[1].toIntOrNull() to dimMatch.groupValues[2].toIntOrNull()
    }

    private fun parseBingWebHtml(html: String): List<WebPageResult> {
        val out = mutableListOf<WebPageResult>()
        for (match in BING_ALGO_LI_REGEX.findAll(html)) {
            val block = match.groupValues[1]
            val linkMatch = BING_ALGO_LINK_REGEX.find(block) ?: continue
            val href = normalizeHttpUrl(unescapeHtml(linkMatch.groupValues[1])) ?: continue
            val title = stripHtmlTags(unescapeHtml(linkMatch.groupValues[2])).trim()
            if (title.isEmpty()) continue
            val snippet = BING_ALGO_SNIPPET_REGEX.find(block)?.groupValues?.getOrNull(1)
                ?.let { stripHtmlTags(unescapeHtml(it)).trim() }
                .orEmpty()
            out += WebPageResult(
                title = title,
                url = href,
                snippet = snippet,
                sourceLabel = extractHostLabel(href),
            )
            if (out.size >= 8) break
        }
        return out
    }

    // ------------------------------------------------------------------
    // 3. SO_360: https://image.so.com/j?q=...&pn=12&sn=0
    // ------------------------------------------------------------------

    private suspend fun search360(
        query: String,
        limit: Int,
    ): WebSearchResponse {
        val count = maxOf(limit * 2, 16)
        val text = getText(
            url = "https://image.so.com/j",
            queryParams = mapOf(
                "q" to query,
                "pn" to count.toString(),
                "sn" to "0",
            ),
            headers = mapOf(
                HttpHeaders.Referrer to "https://image.so.com/",
                HttpHeaders.Accept to "application/json,text/plain,*/*",
            ),
        )
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw IllegalStateException("360 图片返回格式异常")
        val list = root["list"] as? JsonArray ?: JsonArray(emptyList())
        val images = list.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val img = obj.str("img")?.let { normalizeHttpUrl(it) }
            val thumb = (obj.str("thumb") ?: obj.str("thumb_bak"))?.let { normalizeHttpUrl(it) }
            val primary = img ?: thumb ?: return@mapNotNull null
            val title = stripHtmlTags(obj.str("title").orEmpty())
            val sourceUrl = obj.str("link") ?: primary
            ProductImageCandidate(
                id = "",
                imageUrl = primary,
                thumbnailUrl = thumb ?: primary,
                title = title,
                sourceLabel = extractHostLabel(sourceUrl),
                width = obj.intVal("width"),
                height = obj.intVal("height"),
            )
        }
        return WebSearchResponse(
            providerLabel = WebSearchProvider.SO_360.displayName,
            images = images,
        )
    }

    // ------------------------------------------------------------------
    // 4. BAIDU: https://image.baidu.com/search/acjson
    // ------------------------------------------------------------------

    private suspend fun searchBaidu(
        query: String,
        limit: Int,
    ): WebSearchResponse {
        val count = maxOf(limit * 2, 16)
        val rawText = getText(
            url = "https://image.baidu.com/search/acjson",
            queryParams = mapOf(
                "tn" to "resultjson_com",
                "ipn" to "rj",
                "ct" to "201326592",
                "fp" to "result",
                "ie" to "utf-8",
                "oe" to "utf-8",
                "queryWord" to query,
                "word" to query,
                "pn" to "0",
                "rn" to count.toString(),
            ),
            headers = mapOf(
                HttpHeaders.Referrer to "https://image.baidu.com/",
                HttpHeaders.Accept to "application/json,text/plain,*/*",
            ),
        )
        // 百度 acjson 偶发非法转义反斜杠或控制字符，先清理以防解析崩溃
        val cleanedText = rawText
            .replace(CONTROL_CHAR_REGEX, " ")
            .replace("\\'", "'")
        val root = json.parseToJsonElement(cleanedText) as? JsonObject
            ?: throw IllegalStateException("百度图片返回格式异常")
        val data = root["data"] as? JsonArray ?: JsonArray(emptyList())

        val images = data.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val replaceUrl = (obj["replaceUrl"] as? JsonArray)
                ?.firstOrNull()
                ?.let { it as? JsonObject }
                ?.str("ObjURL")
            val hover = obj.str("hoverURL")
            val middle = obj.str("middleURL")
            val thumb = obj.str("thumbURL")

            val primary = listOfNotNull(hover, middle, replaceUrl, thumb)
                .firstNotNullOfOrNull { normalizeHttpUrl(it) }
                ?: return@mapNotNull null
            val thumbUrl = listOfNotNull(thumb, middle, hover)
                .firstNotNullOfOrNull { normalizeHttpUrl(it) }
                ?: primary
            val title = stripHtmlTags(
                obj.str("fromPageTitleEnc") ?: obj.str("fromPageTitle").orEmpty(),
            )
            val fromHost = obj.str("fromURLHost")?.takeIf { it.isNotBlank() }
                ?: extractHostLabel(primary)

            ProductImageCandidate(
                id = "",
                imageUrl = primary,
                thumbnailUrl = thumbUrl,
                title = title,
                sourceLabel = fromHost,
                width = obj.intVal("width"),
                height = obj.intVal("height"),
            )
        }
        return WebSearchResponse(
            providerLabel = WebSearchProvider.BAIDU.displayName,
            images = images,
        )
    }

    // ------------------------------------------------------------------
    // 5. DUCKDUCKGO: duckduckgo.com/?q=... -> vqd -> duckduckgo.com/i.js
    // ------------------------------------------------------------------

    private suspend fun searchDuckDuckGo(
        query: String,
        limit: Int,
    ): WebSearchResponse {
        val landingHtml = getText(
            url = "https://duckduckgo.com/",
            queryParams = mapOf(
                "q" to query,
                "iax" to "images",
                "ia" to "images",
            ),
            headers = mapOf(HttpHeaders.Accept to "text/html,*/*"),
        )
        val vqd = DDG_VQD_REGEX.find(landingHtml)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
            ?: throw IllegalStateException("DuckDuckGo 未获取到 vqd 令牌（国内网络可能无法直连）")

        val jsonText = getText(
            url = "https://duckduckgo.com/i.js",
            queryParams = mapOf(
                "l" to "wt-wt",
                "o" to "json",
                "q" to query,
                "vqd" to vqd,
                "f" to ",,,",
                "p" to "1",
            ),
            headers = mapOf(
                HttpHeaders.Referrer to "https://duckduckgo.com/",
                HttpHeaders.Accept to "application/json,text/javascript,*/*",
            ),
        )
        val root = json.parseToJsonElement(jsonText) as? JsonObject
            ?: throw IllegalStateException("DuckDuckGo 返回格式异常")
        val results = root["results"] as? JsonArray ?: JsonArray(emptyList())

        val images = results.take(maxOf(limit * 2, 16)).mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val imageUrl = obj.str("image")?.let { normalizeHttpUrl(it) } ?: return@mapNotNull null
            val thumbUrl = obj.str("thumbnail")?.let { normalizeHttpUrl(it) } ?: imageUrl
            val pageUrl = obj.str("url") ?: imageUrl
            ProductImageCandidate(
                id = "",
                imageUrl = imageUrl,
                thumbnailUrl = thumbUrl,
                title = obj.str("title").orEmpty(),
                sourceLabel = obj.str("source")?.takeIf { it.isNotBlank() } ?: extractHostLabel(pageUrl),
                width = obj.intVal("width"),
                height = obj.intVal("height"),
            )
        }
        return WebSearchResponse(
            providerLabel = WebSearchProvider.DUCKDUCKGO.displayName,
            images = images,
        )
    }

    // ------------------------------------------------------------------
    // 6. BOCHA: POST https://api.bochaai.com/v1/web-search
    // ------------------------------------------------------------------

    private suspend fun searchBocha(
        query: String,
        limit: Int,
        config: WebSearchConfig,
    ): WebSearchResponse {
        val endpoint = config.effectiveEndpointUrl.ifBlank { WebSearchProvider.BOCHA.defaultEndpointUrl }
        val body = buildJsonObject {
            put("query", query)
            put("count", maxOf(limit, 8))
            put("summary", true)
        }
        val text = postJsonText(
            url = endpoint,
            body = body.toString(),
            headers = mapOf(HttpHeaders.Authorization to "Bearer ${config.apiKey.trim()}"),
        )
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw IllegalStateException("博查搜索返回格式异常")
        val data = (root["data"] as? JsonObject) ?: root

        val webPages = ((data["webPages"] as? JsonObject)?.get("value") as? JsonArray)
            .orEmpty()
            .mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val url = obj.str("url")?.let { normalizeHttpUrl(it) } ?: return@mapNotNull null
                val title = obj.str("name") ?: obj.str("title") ?: return@mapNotNull null
                WebPageResult(
                    title = title,
                    url = url,
                    snippet = obj.str("summary") ?: obj.str("snippet").orEmpty(),
                    sourceLabel = obj.str("siteName")?.takeIf { it.isNotBlank() } ?: extractHostLabel(url),
                )
            }

        val images = ((data["images"] as? JsonObject)?.get("value") as? JsonArray)
            .orEmpty()
            .mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val contentUrl = obj.str("contentUrl")?.let { normalizeHttpUrl(it) }
                val thumbUrl = obj.str("thumbnailUrl")?.let { normalizeHttpUrl(it) }
                val primary = contentUrl ?: thumbUrl ?: return@mapNotNull null
                val hostUrl = obj.str("hostPageUrl") ?: obj.str("hostPageDisplayUrl") ?: primary
                ProductImageCandidate(
                    id = "",
                    imageUrl = primary,
                    thumbnailUrl = thumbUrl ?: primary,
                    title = obj.str("name").orEmpty(),
                    sourceLabel = extractHostLabel(hostUrl),
                    width = obj.intVal("width"),
                    height = obj.intVal("height"),
                )
            }

        return WebSearchResponse(
            providerLabel = WebSearchProvider.BOCHA.displayName,
            webPages = webPages,
            images = images,
        )
    }

    // ------------------------------------------------------------------
    // 7. TAVILY: POST https://api.tavily.com/search
    // ------------------------------------------------------------------

    private suspend fun searchTavily(
        query: String,
        limit: Int,
        config: WebSearchConfig,
    ): WebSearchResponse {
        val endpoint = config.effectiveEndpointUrl.ifBlank { WebSearchProvider.TAVILY.defaultEndpointUrl }
        val body = buildJsonObject {
            put("api_key", config.apiKey.trim())
            put("query", query)
            put("include_images", true)
            put("include_image_descriptions", true)
            put("max_results", maxOf(limit, 6))
        }
        val text = postJsonText(
            url = endpoint,
            body = body.toString(),
            headers = mapOf(HttpHeaders.Authorization to "Bearer ${config.apiKey.trim()}"),
        )
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw IllegalStateException("Tavily 返回格式异常")

        val pages = (root["results"] as? JsonArray).orEmpty().mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val url = obj.str("url")?.let { normalizeHttpUrl(it) } ?: return@mapNotNull null
            val title = obj.str("title") ?: return@mapNotNull null
            WebPageResult(
                title = title,
                url = url,
                snippet = obj.str("content").orEmpty(),
                sourceLabel = extractHostLabel(url),
            )
        }

        val images = (root["images"] as? JsonArray).orEmpty().mapNotNull { elem ->
            when (elem) {
                is JsonPrimitive -> {
                    val imgUrl = elem.contentOrNull?.let { normalizeHttpUrl(it) } ?: return@mapNotNull null
                    ProductImageCandidate(
                        id = "",
                        imageUrl = imgUrl,
                        thumbnailUrl = imgUrl,
                        title = query,
                        sourceLabel = extractHostLabel(imgUrl),
                    )
                }

                is JsonObject -> {
                    val imgUrl = (elem.str("url") ?: elem.str("image_url"))
                        ?.let { normalizeHttpUrl(it) } ?: return@mapNotNull null
                    ProductImageCandidate(
                        id = "",
                        imageUrl = imgUrl,
                        thumbnailUrl = imgUrl,
                        title = elem.str("description").orEmpty(),
                        sourceLabel = extractHostLabel(imgUrl),
                    )
                }

                else -> null
            }
        }

        return WebSearchResponse(
            providerLabel = WebSearchProvider.TAVILY.displayName,
            webPages = pages,
            images = images,
        )
    }

    // ------------------------------------------------------------------
    // 8. SERPER: POST {base}/images + {base}/search
    // ------------------------------------------------------------------

    private suspend fun searchSerper(
        query: String,
        mode: WebSearchMode,
        limit: Int,
        config: WebSearchConfig,
    ): WebSearchResponse = coroutineScope {
        val base = config.effectiveEndpointUrl
            .ifBlank { WebSearchProvider.SERPER.defaultEndpointUrl }
            .trimEnd('/')
            .removeSuffix("/images")
            .removeSuffix("/search")
        val headers = mapOf("X-API-KEY" to config.apiKey.trim())

        val imagesDeferred = if (mode != WebSearchMode.WEB) {
            async {
                val payload = buildJsonObject {
                    put("q", query)
                    put("gl", "cn")
                    put("hl", "zh-cn")
                    put("num", maxOf(limit * 2, 10))
                }
                val text = postJsonText("$base/images", payload.toString(), headers)
                val root = json.parseToJsonElement(text) as? JsonObject ?: return@async emptyList()
                (root["images"] as? JsonArray).orEmpty().mapNotNull { elem ->
                    val obj = elem as? JsonObject ?: return@mapNotNull null
                    val imgUrl = obj.str("imageUrl")?.let { normalizeHttpUrl(it) } ?: return@mapNotNull null
                    val thumbUrl = obj.str("thumbnailUrl")?.let { normalizeHttpUrl(it) } ?: imgUrl
                    ProductImageCandidate(
                        id = "",
                        imageUrl = imgUrl,
                        thumbnailUrl = thumbUrl,
                        title = obj.str("title").orEmpty(),
                        sourceLabel = obj.str("domain") ?: obj.str("source") ?: extractHostLabel(imgUrl),
                        width = obj.intVal("imageWidth"),
                        height = obj.intVal("imageHeight"),
                    )
                }
            }
        } else {
            null
        }

        val pagesDeferred = if (mode != WebSearchMode.IMAGES) {
            async {
                runCatchingIgnoreCancel {
                    val payload = buildJsonObject {
                        put("q", query)
                        put("gl", "cn")
                        put("hl", "zh-cn")
                        put("num", 6)
                    }
                    val text = postJsonText("$base/search", payload.toString(), headers)
                    val root = json.parseToJsonElement(text) as? JsonObject ?: return@runCatchingIgnoreCancel emptyList()
                    (root["organic"] as? JsonArray).orEmpty().mapNotNull { elem ->
                        val obj = elem as? JsonObject ?: return@mapNotNull null
                        val link = obj.str("link")?.let { normalizeHttpUrl(it) } ?: return@mapNotNull null
                        val title = obj.str("title") ?: return@mapNotNull null
                        WebPageResult(
                            title = title,
                            url = link,
                            snippet = obj.str("snippet").orEmpty(),
                            sourceLabel = extractHostLabel(link),
                        )
                    }
                }.getOrDefault(emptyList())
            }
        } else {
            null
        }

        WebSearchResponse(
            providerLabel = WebSearchProvider.SERPER.displayName,
            webPages = pagesDeferred?.await().orEmpty(),
            images = imagesDeferred?.await().orEmpty(),
        )
    }

    // ------------------------------------------------------------------
    // 9. SEARXNG: GET {base}/search?q=...&categories=general,images&format=json
    // ------------------------------------------------------------------

    private suspend fun searchSearxng(
        query: String,
        mode: WebSearchMode,
        limit: Int,
        config: WebSearchConfig,
    ): WebSearchResponse {
        val base = config.effectiveEndpointUrl.trimEnd('/').removeSuffix("/search")
        val categories = when (mode) {
            WebSearchMode.IMAGES -> "images"
            WebSearchMode.WEB -> "general"
            WebSearchMode.HYBRID -> "general,images"
        }
        val headers = buildMap {
            put(HttpHeaders.Accept, "application/json")
            if (config.apiKey.isNotBlank()) {
                put(HttpHeaders.Authorization, "Bearer ${config.apiKey.trim()}")
            }
        }
        val text = getText(
            url = "$base/search",
            queryParams = mapOf(
                "q" to query,
                "categories" to categories,
                "format" to "json",
            ),
            headers = headers,
        )
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw IllegalStateException("SearXNG 返回了非 JSON 响应（请确认实例已开启 format=json）")
        val results = root["results"] as? JsonArray ?: JsonArray(emptyList())

        val pages = mutableListOf<WebPageResult>()
        val images = mutableListOf<ProductImageCandidate>()

        results.forEach { elem ->
            val obj = elem as? JsonObject ?: return@forEach
            val imgSrc = obj.str("img_src")?.let { normalizeHttpUrl(it) }
            val pageUrl = obj.str("url")?.let { normalizeHttpUrl(it) }
            val title = obj.str("title").orEmpty()

            if (imgSrc != null) {
                val thumb = (obj.str("thumbnail_src") ?: obj.str("thumbnail"))
                    ?.let { normalizeHttpUrl(it) } ?: imgSrc
                val (w, h) = parseResolutionPair(obj.str("resolution"))
                images += ProductImageCandidate(
                    id = "",
                    imageUrl = imgSrc,
                    thumbnailUrl = thumb,
                    title = title,
                    sourceLabel = extractHostLabel(pageUrl ?: imgSrc),
                    width = w,
                    height = h,
                )
            } else if (pageUrl != null && title.isNotBlank()) {
                pages += WebPageResult(
                    title = title,
                    url = pageUrl,
                    snippet = obj.str("content").orEmpty(),
                    sourceLabel = extractHostLabel(pageUrl),
                )
            }
        }

        return WebSearchResponse(
            providerLabel = WebSearchProvider.SEARXNG.displayName,
            webPages = pages.take(8),
            images = images.take(maxOf(limit * 2, 16)),
        )
    }

    // ------------------------------------------------------------------
    // 10. EXA: POST https://api.exa.ai/search
    // ------------------------------------------------------------------

    private suspend fun searchExa(
        query: String,
        limit: Int,
        config: WebSearchConfig,
    ): WebSearchResponse {
        val endpoint = config.effectiveEndpointUrl.ifBlank { WebSearchProvider.EXA.defaultEndpointUrl }
        val body = buildJsonObject {
            put("query", query)
            put("numResults", maxOf(limit, 6))
            putJsonObject("contents") {
                putJsonObject("text") {
                    put("maxCharacters", 300)
                }
            }
        }
        val text = postJsonText(
            url = endpoint,
            body = body.toString(),
            headers = mapOf("x-api-key" to config.apiKey.trim()),
        )
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw IllegalStateException("Exa 返回格式异常")
        val results = root["results"] as? JsonArray ?: JsonArray(emptyList())

        val pages = mutableListOf<WebPageResult>()
        val images = mutableListOf<ProductImageCandidate>()

        results.forEach { elem ->
            val obj = elem as? JsonObject ?: return@forEach
            val url = obj.str("url")?.let { normalizeHttpUrl(it) } ?: return@forEach
            val title = obj.str("title").orEmpty().ifBlank { extractHostLabel(url) }
            pages += WebPageResult(
                title = title,
                url = url,
                snippet = obj.str("text").orEmpty().take(240),
                sourceLabel = extractHostLabel(url),
            )
            val img = obj.str("image")?.let { normalizeHttpUrl(it) }
            if (img != null && isAcceptableProductImageUrl(img)) {
                images += ProductImageCandidate(
                    id = "",
                    imageUrl = img,
                    thumbnailUrl = img,
                    title = title,
                    sourceLabel = extractHostLabel(url),
                )
            }
        }

        return WebSearchResponse(
            providerLabel = WebSearchProvider.EXA.displayName,
            webPages = pages,
            images = images,
        )
    }

    // ------------------------------------------------------------------
    // 11. JINA: GET https://s.jina.ai/{encodedQuery}
    // ------------------------------------------------------------------

    private suspend fun searchJina(
        query: String,
        limit: Int,
        config: WebSearchConfig,
    ): WebSearchResponse {
        val base = config.effectiveEndpointUrl
            .ifBlank { WebSearchProvider.JINA.defaultEndpointUrl }
            .trimEnd('/')
        val headers = buildMap {
            put(HttpHeaders.Accept, "application/json")
            if (config.apiKey.isNotBlank()) {
                put(HttpHeaders.Authorization, "Bearer ${config.apiKey.trim()}")
            }
        }
        val text = getText(
            url = base,
            headers = headers,
            pathSegments = listOf(query),
        )
        val pages = mutableListOf<WebPageResult>()
        val images = mutableListOf<ProductImageCandidate>()

        val parsed = runCatching { json.parseToJsonElement(text) }.getOrNull()
        if (parsed is JsonObject) {
            val data = parsed["data"] as? JsonArray ?: JsonArray(emptyList())
            data.forEach { elem ->
                val obj = elem as? JsonObject ?: return@forEach
                val pageUrl = obj.str("url")?.let { normalizeHttpUrl(it) }
                val title = obj.str("title").orEmpty()
                val content = obj.str("content").orEmpty()
                val desc = obj.str("description") ?: content.take(220)
                if (pageUrl != null && title.isNotBlank()) {
                    pages += WebPageResult(
                        title = title,
                        url = pageUrl,
                        snippet = desc,
                        sourceLabel = extractHostLabel(pageUrl),
                    )
                }
                // 提取 Jina 返回结构里的 images 字段或 Markdown 内嵌图片
                (obj["images"] as? JsonObject)?.values?.forEach { imgElem ->
                    val imgUrl = (imgElem as? JsonPrimitive)?.contentOrNull?.let { normalizeHttpUrl(it) }
                    if (imgUrl != null && isAcceptableProductImageUrl(imgUrl)) {
                        images += ProductImageCandidate(
                            id = "",
                            imageUrl = imgUrl,
                            thumbnailUrl = imgUrl,
                            title = title,
                            sourceLabel = extractHostLabel(pageUrl ?: imgUrl),
                        )
                    }
                }
                for (m in MARKDOWN_IMAGE_REGEX.findAll(content)) {
                    val imgUrl = normalizeHttpUrl(m.groupValues[2]) ?: continue
                    if (!isAcceptableProductImageUrl(imgUrl)) continue
                    images += ProductImageCandidate(
                        id = "",
                        imageUrl = imgUrl,
                        thumbnailUrl = imgUrl,
                        title = m.groupValues[1].ifBlank { title },
                        sourceLabel = extractHostLabel(pageUrl ?: imgUrl),
                    )
                }
            }
        } else {
            for (m in MARKDOWN_IMAGE_REGEX.findAll(text)) {
                val imgUrl = normalizeHttpUrl(m.groupValues[2]) ?: continue
                if (!isAcceptableProductImageUrl(imgUrl)) continue
                images += ProductImageCandidate(
                    id = "",
                    imageUrl = imgUrl,
                    thumbnailUrl = imgUrl,
                    title = m.groupValues[1].ifBlank { query },
                    sourceLabel = extractHostLabel(imgUrl),
                )
            }
        }

        return WebSearchResponse(
            providerLabel = WebSearchProvider.JINA.displayName,
            webPages = pages.take(8),
            images = images.take(maxOf(limit * 2, 16)),
        )
    }

    // ------------------------------------------------------------------
    // 12. BRAVE: GET {base}/images/search + {base}/web/search
    // ------------------------------------------------------------------

    private suspend fun searchBrave(
        query: String,
        mode: WebSearchMode,
        limit: Int,
        config: WebSearchConfig,
    ): WebSearchResponse = coroutineScope {
        val base = config.effectiveEndpointUrl
            .ifBlank { WebSearchProvider.BRAVE.defaultEndpointUrl }
            .trimEnd('/')
            .removeSuffix("/images/search")
            .removeSuffix("/web/search")
        val headers = mapOf(
            "X-Subscription-Token" to config.apiKey.trim(),
            HttpHeaders.Accept to "application/json",
        )

        val imagesDeferred = if (mode != WebSearchMode.WEB) {
            async {
                val text = getText(
                    url = "$base/images/search",
                    queryParams = mapOf(
                        "q" to query,
                        "count" to maxOf(limit * 2, 10).toString(),
                    ),
                    headers = headers,
                )
                val root = json.parseToJsonElement(text) as? JsonObject ?: return@async emptyList()
                (root["results"] as? JsonArray).orEmpty().mapNotNull { elem ->
                    val obj = elem as? JsonObject ?: return@mapNotNull null
                    val props = obj["properties"] as? JsonObject
                    val thumbObj = obj["thumbnail"] as? JsonObject
                    val imgUrl = (props?.str("url") ?: obj.str("url"))?.let { normalizeHttpUrl(it) }
                    val thumbUrl = thumbObj?.str("src")?.let { normalizeHttpUrl(it) }
                    val primary = imgUrl ?: thumbUrl ?: return@mapNotNull null
                    ProductImageCandidate(
                        id = "",
                        imageUrl = primary,
                        thumbnailUrl = thumbUrl ?: primary,
                        title = obj.str("title").orEmpty(),
                        sourceLabel = obj.str("source")?.takeIf { it.isNotBlank() } ?: extractHostLabel(primary),
                        width = props?.intVal("width"),
                        height = props?.intVal("height"),
                    )
                }
            }
        } else {
            null
        }

        val pagesDeferred = if (mode != WebSearchMode.IMAGES) {
            async {
                runCatchingIgnoreCancel {
                    val text = getText(
                        url = "$base/web/search",
                        queryParams = mapOf(
                            "q" to query,
                            "count" to "6",
                        ),
                        headers = headers,
                    )
                    val root = json.parseToJsonElement(text) as? JsonObject ?: return@runCatchingIgnoreCancel emptyList()
                    val webObj = root["web"] as? JsonObject ?: return@runCatchingIgnoreCancel emptyList()
                    (webObj["results"] as? JsonArray).orEmpty().mapNotNull { elem ->
                        val obj = elem as? JsonObject ?: return@mapNotNull null
                        val url = obj.str("url")?.let { normalizeHttpUrl(it) } ?: return@mapNotNull null
                        val title = obj.str("title") ?: return@mapNotNull null
                        WebPageResult(
                            title = title,
                            url = url,
                            snippet = obj.str("description").orEmpty(),
                            sourceLabel = extractHostLabel(url),
                        )
                    }
                }.getOrDefault(emptyList())
            }
        } else {
            null
        }

        WebSearchResponse(
            providerLabel = WebSearchProvider.BRAVE.displayName,
            webPages = pagesDeferred?.await().orEmpty(),
            images = imagesDeferred?.await().orEmpty(),
        )
    }

    // ------------------------------------------------------------------
    // 13. CUSTOM_HTTP: GET ({query} 模板) 或 POST JSON + 递归嗅探网页与图片
    // ------------------------------------------------------------------

    private suspend fun searchCustomHttp(
        query: String,
        mode: WebSearchMode,
        limit: Int,
        config: WebSearchConfig,
    ): WebSearchResponse {
        val endpoint = config.effectiveEndpointUrl.trim()
        val headers = buildMap {
            put(HttpHeaders.Accept, "application/json,text/plain,*/*")
            if (config.apiKey.isNotBlank()) {
                put(HttpHeaders.Authorization, "Bearer ${config.apiKey.trim()}")
            }
        }
        val responseText = if (endpoint.contains("{query}", ignoreCase = true)) {
            val resolvedUrl = CUSTOM_QUERY_PLACEHOLDER_REGEX.replace(endpoint, query.encodeURLParameter())
            getText(resolvedUrl, headers)
        } else {
            val body = buildJsonObject {
                put("query", query)
                put("mode", mode.name.lowercase())
                put("limit", limit)
            }
            postJsonText(endpoint, body.toString(), headers)
        }

        val root = json.parseToJsonElement(responseText)
        val pages = mutableListOf<WebPageResult>()
        val images = mutableListOf<ProductImageCandidate>()
        sniffCustomJson(root, pages, images, depth = 0)

        return WebSearchResponse(
            providerLabel = WebSearchProvider.CUSTOM_HTTP.displayName,
            webPages = pages,
            images = images,
        )
    }

    private fun sniffCustomJson(
        element: JsonElement,
        pages: MutableList<WebPageResult>,
        images: MutableList<ProductImageCandidate>,
        depth: Int,
    ) {
        if (depth > 6 || (pages.size >= 20 && images.size >= 24)) return
        when (element) {
            is JsonArray -> element.forEach { sniffCustomJson(it, pages, images, depth + 1) }
            is JsonObject -> {
                val directImg = IMAGE_URL_KEYS.firstNotNullOfOrNull { key ->
                    element.str(key)?.let { normalizeHttpUrl(it) }
                }
                val thumbImg = THUMB_URL_KEYS.firstNotNullOfOrNull { key ->
                    element.str(key)?.let { normalizeHttpUrl(it) }
                }
                val title = element.str("title") ?: element.str("name").orEmpty()
                val pageUrl = (element.str("url") ?: element.str("link"))?.let { normalizeHttpUrl(it) }
                val snippet = element.str("snippet")
                    ?: element.str("summary")
                    ?: element.str("description")
                    ?: element.str("content").orEmpty()

                if (directImg != null || thumbImg != null) {
                    val primary = directImg ?: thumbImg!!
                    if (isAcceptableProductImageUrl(primary)) {
                        images += ProductImageCandidate(
                            id = "",
                            imageUrl = primary,
                            thumbnailUrl = thumbImg ?: primary,
                            title = title,
                            sourceLabel = extractHostLabel(pageUrl ?: primary),
                            width = element.intVal("width") ?: element.intVal("imageWidth"),
                            height = element.intVal("height") ?: element.intVal("imageHeight"),
                        )
                    }
                } else if (pageUrl != null && title.isNotBlank()) {
                    if (looksLikeImageUrl(pageUrl) && isAcceptableProductImageUrl(pageUrl)) {
                        images += ProductImageCandidate(
                            id = "",
                            imageUrl = pageUrl,
                            thumbnailUrl = pageUrl,
                            title = title,
                            sourceLabel = extractHostLabel(pageUrl),
                        )
                    } else {
                        pages += WebPageResult(
                            title = title,
                            url = pageUrl,
                            snippet = snippet.take(240),
                            sourceLabel = extractHostLabel(pageUrl),
                        )
                    }
                }

                element.entries.forEach { (k, v) ->
                    when (v) {
                        is JsonObject, is JsonArray -> sniffCustomJson(v, pages, images, depth + 1)
                        is JsonPrimitive -> {
                            val str = v.contentOrNull ?: return@forEach
                            if (k.lowercase().contains("img") || k.lowercase().contains("image") || looksLikeImageUrl(str)) {
                                val normalized = normalizeHttpUrl(str)
                                if (normalized != null && isAcceptableProductImageUrl(normalized)) {
                                    images += ProductImageCandidate(
                                        id = "",
                                        imageUrl = normalized,
                                        thumbnailUrl = normalized,
                                        title = title,
                                        sourceLabel = extractHostLabel(normalized),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            is JsonPrimitive -> {
                val str = element.contentOrNull ?: return
                if (looksLikeImageUrl(str)) {
                    val normalized = normalizeHttpUrl(str)
                    if (normalized != null && isAcceptableProductImageUrl(normalized)) {
                        images += ProductImageCandidate(
                            id = "",
                            imageUrl = normalized,
                            thumbnailUrl = normalized,
                            title = "",
                            sourceLabel = extractHostLabel(normalized),
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Ranking, Filtering & HTTP Helpers
    // ------------------------------------------------------------------

    internal fun rankAndFilterImages(
        raw: List<ProductImageCandidate>,
        query: String = "",
        preferSquare: Boolean,
        limit: Int,
        requireRelevantOnly: Boolean = false,
    ): List<ProductImageCandidate> {
        val valid = raw.filter { candidate ->
            val primaryOk = isAcceptableProductImageUrl(candidate.imageUrl)
            val w = candidate.width
            val h = candidate.height
            val sizeOk = (w == null || w >= 150) && (h == null || h >= 150)
            primaryOk && sizeOk
        }

        val seen = LinkedHashSet<String>()
        val deduped = valid.filter { candidate ->
            seen.add(canonicalImageKey(candidate.imageUrl))
        }

        val filtered = if (preferSquare) {
            val nonBanner = deduped.filter { candidate ->
                val w = candidate.width
                val h = candidate.height
                if (w != null && h != null && w > 0 && h > 0) {
                    val ratio = w.toDouble() / h.toDouble()
                    ratio in 0.45..2.2
                } else {
                    true
                }
            }
            nonBanner.ifEmpty { deduped }
        } else {
            deduped
        }

        val queryProfile = buildQueryProfile(query)
        val evaluated = filtered.mapIndexed { originalIdx, candidate ->
            val relevance = evaluateCandidateRelevance(candidate, queryProfile)
            val score = scoreCandidate(
                candidate = candidate,
                preferSquare = preferSquare,
                originalIndex = originalIdx,
                relevance = relevance,
            )
            ScoredCandidate(
                candidate = candidate,
                score = score,
                isIrrelevant = relevance.isIrrelevant,
            )
        }

        val relevantPool = evaluated.filterNot { it.isIrrelevant }
        val finalPool = when {
            relevantPool.isNotEmpty() -> relevantPool
            requireRelevantOnly -> emptyList()
            else -> evaluated
        }

        return finalPool
            .sortedByDescending { it.score }
            .take(limit)
            .mapIndexed { idx, entry ->
                entry.candidate.copy(
                    id = "web_${idx}_${entry.candidate.imageUrl.hashCode()}",
                    title = entry.candidate.title.replace(WHITESPACE_REGEX, " ").trim().take(80),
                )
            }
    }

    private fun scoreCandidate(
        candidate: ProductImageCandidate,
        preferSquare: Boolean,
        originalIndex: Int,
        relevance: RelevanceResult,
    ): Double {
        // 严格保留搜索引擎原始相关性顺位权重（每顺位递减 4.5 分），
        // 分辨率与方图加分严格封顶在 <= 16 分，绝不让低相关性方图反超前排商品图！
        var score = 120.0 - originalIndex * 4.5 + relevance.scoreDelta

        val w = candidate.width
        val h = candidate.height
        if (w != null && h != null && w > 0 && h > 0) {
            val ratio = w.toDouble() / h.toDouble()
            val minDim = minOf(w, h)
            if (preferSquare) {
                when {
                    ratio in 0.85..1.18 -> score += 10.0
                    ratio in 0.72..1.38 -> score += 6.0
                    ratio in 0.55..1.80 -> score += 2.0
                    else -> score -= 16.0
                }
                score -= abs(ratio - 1.0) * 2.0
            }
            when {
                minDim >= 800 -> score += 6.0
                minDim >= 500 -> score += 4.0
                minDim >= 300 -> score += 2.0
                minDim < 220 -> score -= 8.0
            }
        }

        // 优先保证无防盗链 HTTPS 缩略图可直接预览
        if (candidate.thumbnailUrl.startsWith("https://", ignoreCase = true)) {
            score += 4.0
        }
        val thumbHost = extractHostLabel(candidate.thumbnailUrl)
        if (DIRECT_PREVIEW_THUMB_HOSTS.any { thumbHost == it || thumbHost.endsWith(".$it") }) {
            score += 2.0
        }

        // 官方/电商商品图优先加权（排除第三方配件干扰）
        val sourceHost = candidate.sourceLabel.lowercase()
        val imgHost = extractHostLabel(candidate.imageUrl)
        if (!relevance.isAccessoryMismatch) {
            if (OFFICIAL_ECOMMERCE_HOSTS.any { hostMatches(sourceHost, it) || hostMatches(imgHost, it) }) {
                score += 12.0
            } else if (MARKETPLACE_CDN_HOSTS.any { hostMatches(sourceHost, it) || hostMatches(imgHost, it) }) {
                score += 8.0
            } else if (CATALOG_TECH_HOSTS.any { hostMatches(sourceHost, it) || hostMatches(imgHost, it) }) {
                score += 4.0
            }
        }

        return score
    }

    private fun buildQueryProfile(query: String): QueryProfile {
        val normalized = normalizeSearchText(query)
        val compact = normalized.replace(WHITESPACE_REGEX, "")
        val modelNumbers = QUERY_MODEL_NUM_REGEX.findAll(normalized)
            .map { it.value.trim('-') }
            .filter { it.isNotEmpty() }
            .toSet()
        val latinWords = QUERY_LATIN_WORD_REGEX.findAll(normalized)
            .map { it.value }
            .filter { it !in VARIANT_MODIFIERS }
            .toSet()
        val cjkChunks = QUERY_CJK_CHUNK_REGEX.findAll(normalized)
            .map { it.value }
            .toList()
        val cjkTokens = buildSet {
            for (chunk in cjkChunks) {
                if (chunk.length <= 2) {
                    add(chunk)
                } else {
                    for (i in 0 until chunk.length - 1) {
                        add(chunk.substring(i, i + 2))
                    }
                }
            }
        }
        val queryVariants = VARIANT_MODIFIERS.filter { hasWordOrToken(normalized, it) }.toSet()
        val asksForAccessory = ACCESSORY_KEYWORDS.any { normalized.contains(it) }
        val asksForNoise = NON_PRODUCT_NOISE_KEYWORDS.any { normalized.contains(it) }
        val cjkPrefixBeforeNumber = CJK_BEFORE_MODEL_NUM_REGEX.find(compact)?.groupValues?.getOrNull(1)
            ?.takeIf { it.length >= 2 }

        return QueryProfile(
            normalized = normalized,
            compact = compact,
            modelNumbers = modelNumbers,
            latinWords = latinWords,
            cjkTokens = cjkTokens,
            queryVariants = queryVariants,
            asksForAccessory = asksForAccessory,
            asksForNoise = asksForNoise,
            cjkPrefixBeforeNumber = cjkPrefixBeforeNumber,
        )
    }

    private fun evaluateCandidateRelevance(
        candidate: ProductImageCandidate,
        profile: QueryProfile,
    ): RelevanceResult {
        if (profile.compact.isEmpty()) {
            return RelevanceResult(scoreDelta = 0.0, isIrrelevant = false, isAccessoryMismatch = false)
        }
        val titleNorm = normalizeSearchText(candidate.title)
        val sourceNorm = normalizeSearchText(candidate.sourceLabel)
        if (titleNorm.isBlank()) {
            return RelevanceResult(scoreDelta = 0.0, isIrrelevant = false, isAccessoryMismatch = false)
        }
        val haystack = "$titleNorm $sourceNorm"
        val haystackCompact = haystack.replace(WHITESPACE_REGEX, "")

        var delta = 0.0
        var matchedTextUnits = 0
        val totalTextUnits = profile.latinWords.size + profile.cjkTokens.size

        for (w in profile.latinWords) {
            if (haystack.contains(w)) matchedTextUnits++
        }
        for (cjk in profile.cjkTokens) {
            if (haystackCompact.contains(cjk)) matchedTextUnits++
        }

        val matchedModels = profile.modelNumbers.count { num ->
            containsStandaloneModelToken(titleNorm, num)
        }

        if (profile.compact.length >= 2 && haystackCompact.contains(profile.compact)) {
            delta += 14.0
        }

        val textCoverage = if (totalTextUnits > 0) {
            matchedTextUnits.toDouble() / totalTextUnits.toDouble()
        } else {
            1.0
        }

        when {
            totalTextUnits > 0 && textCoverage >= 0.75 -> delta += 12.0
            totalTextUnits > 0 && textCoverage >= 0.45 -> delta += 6.0
            totalTextUnits > 0 && matchedTextUnits == 0 && matchedModels == 0 -> delta -= 60.0
        }

        // 型号数字/代际强校验（例如搜「小米手环8」时，强降权「小米手环3」或「小米手环9」）
        if (profile.modelNumbers.isNotEmpty()) {
            if (matchedModels == profile.modelNumbers.size) {
                delta += 10.0
            } else if (matchedModels > 0) {
                delta += 2.0
            } else {
                delta -= 32.0
            }
        }

        // 跨代际对比文章降权（例如搜「小米手环8」，标题主语是「小米手环9上手体验：相比小米手环8…」）
        val prefix = profile.cjkPrefixBeforeNumber
        if (prefix != null && profile.modelNumbers.isNotEmpty()) {
            val firstNum = findFirstNumberAfterPrefix(titleNorm, prefix)
            if (firstNum != null && firstNum !in profile.modelNumbers) {
                delta -= 18.0
            }
        }

        // 衍生版本轻微降权（搜标准版「小米手环8」时，让标准版排在「8 Pro」之前）
        if (profile.queryVariants.isEmpty()) {
            val extraVariant = VARIANT_MODIFIERS.any { mod ->
                hasWordOrToken(titleNorm, mod)
            }
            if (extraVariant) {
                delta -= 6.0
            }
        }

        // 配件/表带/贴膜降权（仅当搜索词本身不含配件词时）
        val isAccessoryMismatch = !profile.asksForAccessory &&
            ACCESSORY_KEYWORDS.any { titleNorm.contains(it) }
        if (isAccessoryMismatch) {
            delta -= 24.0
        }

        // 打卡/故障/二手/新闻攻略噪声图降权
        if (!profile.asksForNoise && NON_PRODUCT_NOISE_KEYWORDS.any { titleNorm.contains(it) }) {
            delta -= 18.0
        }

        val isIrrelevant = (totalTextUnits > 0 && matchedTextUnits == 0 && matchedModels == 0) ||
            (profile.modelNumbers.isNotEmpty() && matchedModels == 0 && textCoverage < 0.5)

        return RelevanceResult(
            scoreDelta = delta,
            isIrrelevant = isIrrelevant,
            isAccessoryMismatch = isAccessoryMismatch,
        )
    }

    private fun normalizeSearchText(raw: String): String = buildString(raw.length) {
        for (ch in raw.lowercase()) {
            when (ch) {
                in '０'..'９' -> append(('0'.code + (ch.code - '０'.code)).toChar())
                in 'ａ'..'ｚ' -> append(('a'.code + (ch.code - 'ａ'.code)).toChar())
                else -> append(ch)
            }
        }
    }

    private fun containsStandaloneModelToken(text: String, token: String): Boolean {
        if (token.isEmpty()) return false
        val digitsOnly = token.all { it.isDigit() }
        var idx = text.indexOf(token)
        while (idx >= 0) {
            val beforeOk = idx == 0 || !isTokenBoundaryConflict(text[idx - 1], digitsOnly)
            val end = idx + token.length
            val afterOk = end >= text.length || !isTokenBoundaryConflict(text[end], digitsOnly)
            if (beforeOk && afterOk) return true
            idx = text.indexOf(token, idx + 1)
        }
        return false
    }

    private fun isTokenBoundaryConflict(ch: Char, digitsOnly: Boolean): Boolean =
        if (digitsOnly) ch.isDigit() else (ch in 'a'..'z' || ch.isDigit())

    private fun hasWordOrToken(text: String, word: String): Boolean {
        if (word.isEmpty()) return false
        var idx = text.indexOf(word)
        while (idx >= 0) {
            val beforeOk = idx == 0 || text[idx - 1] !in 'a'..'z'
            val end = idx + word.length
            val afterOk = end >= text.length || text[end] !in 'a'..'z'
            if (beforeOk && afterOk) return true
            idx = text.indexOf(word, idx + 1)
        }
        return false
    }

    private fun findFirstNumberAfterPrefix(text: String, prefix: String): String? {
        var idx = text.indexOf(prefix)
        while (idx >= 0) {
            var pos = idx + prefix.length
            while (pos < text.length && text[pos].isWhitespace()) pos++
            val start = pos
            while (pos < text.length && text[pos].isDigit()) pos++
            val digits = text.substring(start, pos)
            if (digits.length in 1..2) return digits
            idx = text.indexOf(prefix, idx + 1)
        }
        return null
    }

    private fun hostMatches(host: String, domain: String): Boolean =
        host == domain || host.endsWith(".$domain")

    private data class QueryProfile(
        val normalized: String,
        val compact: String,
        val modelNumbers: Set<String>,
        val latinWords: Set<String>,
        val cjkTokens: Set<String>,
        val queryVariants: Set<String>,
        val asksForAccessory: Boolean,
        val asksForNoise: Boolean,
        val cjkPrefixBeforeNumber: String?,
    )

    private data class RelevanceResult(
        val scoreDelta: Double,
        val isIrrelevant: Boolean,
        val isAccessoryMismatch: Boolean,
    )

    private data class ScoredCandidate(
        val candidate: ProductImageCandidate,
        val score: Double,
        val isIrrelevant: Boolean,
    )

    private fun deduplicatePages(pages: List<WebPageResult>, maxPages: Int): List<WebPageResult> {
        val seen = LinkedHashSet<String>()
        return pages
            .filter { page ->
                val key = page.url.trim().substringBefore('#').lowercase()
                seen.add(key)
            }
            .take(maxPages)
    }

    private suspend fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        queryParams: Map<String, String> = emptyMap(),
        pathSegments: List<String> = emptyList(),
    ): String {
        val response = httpClient.get(url) {
            if (queryParams.isNotEmpty() || pathSegments.isNotEmpty()) {
                url {
                    if (pathSegments.isNotEmpty()) {
                        appendPathSegments(pathSegments)
                    }
                    queryParams.forEach { (k, v) ->
                        parameters.append(k, v)
                    }
                }
            }
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 12_000
                socketTimeoutMillis = 12_000
            }
            header(HttpHeaders.UserAgent, BROWSER_USER_AGENT)
            header(HttpHeaders.AcceptLanguage, "zh-CN,zh;q=0.9,en;q=0.8")
            headers.forEach { (k, v) -> header(k, v) }
        }
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw IllegalStateException("HTTP ${response.status.value}：${body.replace('\n', ' ').trim().take(160)}")
        }
        return body
    }

    private suspend fun postJsonText(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ): String {
        val response = httpClient.post(url) {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }
            contentType(ContentType.Application.Json)
            header(HttpHeaders.UserAgent, BROWSER_USER_AGENT)
            headers.forEach { (k, v) -> header(k, v) }
            setBody(body)
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw IllegalStateException("HTTP ${response.status.value}：${text.replace('\n', ' ').trim().take(160)}")
        }
        return text
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.intVal(key: String): Int? {
        val primitive = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull } ?: return null
        return primitive.intOrNull ?: primitive.contentOrNull?.trim()?.toIntOrNull()
    }

    private fun parseResolutionPair(raw: String?): Pair<Int?, Int?> {
        if (raw.isNullOrBlank()) return null to null
        val match = RESOLUTION_REGEX.find(raw) ?: return null to null
        return match.groupValues[1].toIntOrNull() to match.groupValues[2].toIntOrNull()
    }

    private fun looksLikeImageUrl(url: String): Boolean {
        val lower = url.lowercase().substringBefore('?').substringBefore('#')
        return lower.endsWith(".jpg") ||
            lower.endsWith(".jpeg") ||
            lower.endsWith(".png") ||
            lower.endsWith(".webp") ||
            lower.endsWith(".avif")
    }

    private fun stripHtmlTags(raw: String): String =
        raw.replace(HTML_TAG_REGEX, " ").replace(WHITESPACE_REGEX, " ").trim()

    private inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private inline fun <T> runCatchingIgnoreCancel(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private companion object {
        const val MIN_IMAGE_BYTES = 512
        const val MAX_IMAGE_BYTES = 25 * 1024 * 1024
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        val BING_ANCHOR_META_REGEX = Regex("""<a\b[^>]*\bm=(?:"(\{[^"]*\})"|'(\{[^']*\})')[^>]*>""", RegexOption.IGNORE_CASE)
        val BING_META_ATTR_REGEX = Regex("""\bm=(?:"(\{[^"]*\})"|'(\{[^']*\})')""")
        val BING_HTML_DIM_REGEX = Regex("""<span\b[^>]*class="[^"]*nowrap[^"]*"[^>]*>\s*(\d{2,5})\s*(?:&#215;|&times;|×|[xX])\s*(\d{2,5})\s*</span>""", RegexOption.IGNORE_CASE)
        val BING_ALGO_LI_REGEX = Regex("""<li\b[^>]*class="[^"]*\bb_algo\b[^"]*"[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
        val BING_ALGO_LINK_REGEX = Regex("""<h2[^>]*>\s*<a\b[^>]*href="([^"]+)"[^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
        val BING_ALGO_SNIPPET_REGEX = Regex("""<p[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
        val DDG_VQD_REGEX = Regex("""vqd\s*=\s*(?:['"]([0-9-]+)['"]|([0-9-]+))""", RegexOption.IGNORE_CASE)
        val MARKDOWN_IMAGE_REGEX = Regex("""!\[([^\]]*)\]\((https?://[^)\s]+)\)""")
        val CUSTOM_QUERY_PLACEHOLDER_REGEX = Regex("""\{query\}""", RegexOption.IGNORE_CASE)
        val RESOLUTION_REGEX = Regex("""(\d{2,5})\s*[xX×]\s*(\d{2,5})""")
        val HTML_TAG_REGEX = Regex("""<[^>]+>""")
        val WHITESPACE_REGEX = Regex("""\s+""")
        val CONTROL_CHAR_REGEX = Regex("""[\x00-\x1F]""")
        val QUERY_MODEL_NUM_REGEX = Regex("""[a-z]*\d+[a-z\d-]*""", RegexOption.IGNORE_CASE)
        val QUERY_LATIN_WORD_REGEX = Regex("""[a-z]{2,}""", RegexOption.IGNORE_CASE)
        val QUERY_CJK_CHUNK_REGEX = Regex("""[\u4E00-\u9FFF]+""")
        val CJK_BEFORE_MODEL_NUM_REGEX = Regex("""([\u4E00-\u9FFF]{2,})\d""")

        val VARIANT_MODIFIERS = setOf(
            "pro",
            "max",
            "ultra",
            "plus",
            "mini",
            "lite",
            "air",
            "se",
        )

        val ACCESSORY_KEYWORDS = listOf(
            "适用",
            "兼容",
            "替换带",
            "替换表带",
            "金属表带",
            "米兰表带",
            "米兰尼斯",
            "硅胶表带",
            "编织表带",
            "真皮表带",
            "回环表带",
            "磁吸表带",
            "保护壳",
            "手机壳",
            "保护套",
            "保护膜",
            "钢化膜",
            "水凝膜",
            "贴膜",
            "充电线",
            "充电器",
            "充电底座",
            "数据线",
            "收纳盒",
            "收纳包",
            "配件",
            "贴纸",
            "挂绳",
            "表壳",
            "壳膜",
        )

        val NON_PRODUCT_NOISE_KEYWORDS = listOf(
            "打卡",
            "爬楼梯",
            "跑步记录",
            "进水",
            "不开机",
            "黑屏",
            "维修",
            "拆机",
            "低价转让",
            "转让",
            "闲鱼",
            "二手",
            "抽奖",
            "拼单",
            "配对失败",
            "怎么连",
            "故障",
            "广告",
        )

        val OFFICIAL_ECOMMERCE_HOSTS = listOf(
            "mi.com",
            "xiaomi.com",
            "mi-img.com",
            "jd.com",
            "360buyimg.com",
            "tmall.com",
            "taobao.com",
            "suning.com",
            "suning.cn",
            "apple.com",
            "sony.com",
            "sony.com.cn",
            "huawei.com",
            "vmall.com",
            "pinduoduo.com",
            "yangkeduo.com",
            "gome.com.cn",
            "amazon.com",
            "amazon.cn",
            "bestbuy.com",
        )

        val MARKETPLACE_CDN_HOSTS = listOf(
            "alicdn.com",
            "1688.com",
            "vip.com",
            "kaola.com",
        )

        val CATALOG_TECH_HOSTS = listOf(
            "baike.baidu.com",
            "smzdm.com",
            "zdmimg.com",
            "zol.com.cn",
            "zol-img.com.cn",
            "pconline.com.cn",
            "ithome.com",
        )

        val DIRECT_PREVIEW_THUMB_HOSTS = listOf(
            "mm.bing.net",
            "qhimgs1.com",
            "qhimg.com",
            "baidu.com",
            "360buyimg.com",
            "mi-img.com",
        )

        val IMAGE_URL_KEYS = listOf(
            "imageUrl",
            "image_url",
            "contentUrl",
            "img_src",
            "murl",
            "img",
            "image",
            "original",
        )
        val THUMB_URL_KEYS = listOf(
            "thumbnailUrl",
            "thumbnail_url",
            "thumbnail_src",
            "turl",
            "thumbnail",
            "thumb",
        )
    }
}

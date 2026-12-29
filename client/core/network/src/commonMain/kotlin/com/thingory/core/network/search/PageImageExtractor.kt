package com.thingory.core.network.search

import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.WebSearchProvider
import com.thingory.shared.repository.WebSearchConfigRepository
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 网页高清商品主图嗅探器（4 层提取管线）：
 * 1. Schema.org JSON-LD (`<script type="application/ld+json">`) 中的 `Product.image`；
 * 2. OpenGraph / Twitter Meta (`og:image`, `og:image:secure_url`, `twitter:image`, `link[rel=image_src]`)；
 * 3. 正文 `<img>` 高清大图（排除 logo / icon / avatar / sprite / .svg / 小尺寸装饰图）；
 * 4. 空壳 SPA / 动态渲染页回退至 `https://r.jina.ai/{url}` 提取 Markdown 中的 `![](https://...)`。
 */
class PageImageExtractor(
    private val httpClient: HttpClient,
    private val configRepository: WebSearchConfigRepository,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun extractImages(
        url: String,
        limit: Int = 6,
    ): Result<List<ProductImageCandidate>> = runSuspendCatching {
        val targetUrl = normalizeHttpUrl(url)
            ?: throw IllegalArgumentException("无效的网页地址：$url")
        val maxResults = limit.coerceIn(1, 16)
        val hostLabel = extractHostLabel(targetUrl)

        val collected = mutableListOf<RawPageImage>()
        var htmlFetched = false

        val html = runCatching { fetchHtml(targetUrl) }.getOrNull()
        if (!html.isNullOrBlank()) {
            htmlFetched = true
            val pageTitle = extractHtmlTitle(html)

            // Layer 1: Schema.org JSON-LD Product.image
            extractJsonLdProductImages(html, targetUrl).forEach { imgUrl ->
                collected += RawPageImage(
                    url = imgUrl,
                    title = pageTitle,
                    sourceLabel = hostLabel,
                    priority = 100,
                )
            }

            // Layer 2: OpenGraph / Twitter meta & link rel="image_src"
            extractMetaImages(html, targetUrl).forEach { imgUrl ->
                collected += RawPageImage(
                    url = imgUrl,
                    title = pageTitle,
                    sourceLabel = hostLabel,
                    priority = 80,
                )
            }

            // Layer 3: 正文高清 <img> 嗅探
            extractBodyImages(html, targetUrl, pageTitle, hostLabel).forEach {
                collected += it
            }
        }

        val directCandidates = deduplicateAndBuild(collected, maxResults)
        if (directCandidates.size >= 2 || (directCandidates.isNotEmpty() && htmlFetched)) {
            return@runSuspendCatching directCandidates
        }

        // Layer 4: 空壳 SPA 或直连受限时回退 Jina Reader 提取 Markdown 图片
        val jinaMarkdown = runCatching { fetchViaJinaReader(targetUrl) }.getOrNull()
        if (!jinaMarkdown.isNullOrBlank()) {
            extractMarkdownImages(jinaMarkdown, targetUrl, hostLabel).forEach {
                collected += it
            }
        }

        deduplicateAndBuild(collected, maxResults)
    }

    /**
     * 提取网页可读纯文本摘要（标题 + 正文片段，空壳页自动回退 Jina Reader），供心愿比价 Agent 读取价格与优惠信息。
     */
    suspend fun extractPageSummary(
        url: String,
        maxChars: Int = 3_200,
    ): Result<String> = runSuspendCatching {
        val targetUrl = normalizeHttpUrl(url)
            ?: throw IllegalArgumentException("无效的网页地址：$url")
        val limit = maxChars.coerceIn(400, 12_000)

        val html = runCatching { fetchHtml(targetUrl) }.getOrNull().orEmpty()
        if (html.isNotBlank()) {
            val title = extractHtmlTitle(html)
            val cleaned = html
                .replace(SCRIPT_STYLE_BLOCK_REGEX, " ")
                .replace(HTML_TAG_REGEX, " ")
                .let { unescapeHtml(it) }
                .replace(WHITESPACE_REGEX, " ")
                .trim()
            if (cleaned.length >= 160) {
                val combined = buildString {
                    if (title.isNotEmpty()) append("标题：").append(title).append('\n')
                    append(cleaned)
                }
                return@runSuspendCatching combined.take(limit)
            }
        }

        val jina = runCatching { fetchViaJinaReader(targetUrl) }.getOrNull().orEmpty().trim()
        if (jina.isNotEmpty()) {
            return@runSuspendCatching jina.take(limit)
        }
        throw IllegalStateException("未能从该页面读取到有效正文")
    }

    private suspend fun fetchHtml(url: String): String {
        val response = httpClient.get(url) {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 12_000
                socketTimeoutMillis = 12_000
            }
            header(HttpHeaders.UserAgent, BROWSER_USER_AGENT)
            header(HttpHeaders.Accept, "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            header(HttpHeaders.AcceptLanguage, "zh-CN,zh;q=0.9,en;q=0.8")
        }
        if (!response.status.isSuccess()) return ""
        return response.bodyAsText().take(MAX_HTML_CHARS)
    }

    private suspend fun fetchViaJinaReader(url: String): String {
        val config = runCatching { configRepository.current() }.getOrNull()
        val jinaKey = config?.takeIf { it.provider == WebSearchProvider.JINA }?.apiKey?.trim().orEmpty()
        val readerUrl = "https://r.jina.ai/$url"
        val response = httpClient.get(readerUrl) {
            timeout {
                connectTimeoutMillis = 8_000
                requestTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }
            header(HttpHeaders.UserAgent, BROWSER_USER_AGENT)
            header(HttpHeaders.Accept, "text/plain,text/markdown,*/*")
            if (jinaKey.isNotEmpty()) {
                header(HttpHeaders.Authorization, "Bearer $jinaKey")
            }
        }
        if (!response.status.isSuccess()) return ""
        return response.bodyAsText().take(MAX_HTML_CHARS)
    }

    // ------------------------------------------------------------------
    // Layer 1: JSON-LD Product.image
    // ------------------------------------------------------------------

    private fun extractJsonLdProductImages(html: String, baseUrl: String): List<String> {
        val urls = mutableListOf<String>()
        for (match in JSON_LD_SCRIPT_REGEX.findAll(html)) {
            val rawJson = match.groupValues[1].trim()
            if (rawJson.isEmpty()) continue
            val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: continue
            collectProductImagesFromJsonLd(root, baseUrl, urls, depth = 0)
        }
        return urls
    }

    private fun collectProductImagesFromJsonLd(
        element: JsonElement,
        baseUrl: String,
        out: MutableList<String>,
        depth: Int,
    ) {
        if (depth > 6) return
        when (element) {
            is JsonArray -> element.forEach { collectProductImagesFromJsonLd(it, baseUrl, out, depth + 1) }
            is JsonObject -> {
                if (isProductOrOfferNode(element)) {
                    element["image"]?.let { extractImageFieldUrls(it, baseUrl, out) }
                    element["thumbnailUrl"]?.let { extractImageFieldUrls(it, baseUrl, out) }
                }
                element["@graph"]?.let { collectProductImagesFromJsonLd(it, baseUrl, out, depth + 1) }
                element["mainEntity"]?.let { collectProductImagesFromJsonLd(it, baseUrl, out, depth + 1) }
                element["mainEntityOfPage"]?.let { collectProductImagesFromJsonLd(it, baseUrl, out, depth + 1) }
                element["item"]?.let { collectProductImagesFromJsonLd(it, baseUrl, out, depth + 1) }
            }

            else -> Unit
        }
    }

    private fun isProductOrOfferNode(obj: JsonObject): Boolean {
        val typeElem = obj["@type"] ?: return false
        val types = when (typeElem) {
            is JsonPrimitive -> listOfNotNull(typeElem.contentOrNull)
            is JsonArray -> typeElem.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            else -> emptyList()
        }
        return types.any { t ->
            t.equals("Product", ignoreCase = true) ||
                t.equals("ProductGroup", ignoreCase = true) ||
                t.equals("IndividualProduct", ignoreCase = true)
        }
    }

    private fun extractImageFieldUrls(
        element: JsonElement,
        baseUrl: String,
        out: MutableList<String>,
    ) {
        when (element) {
            is JsonPrimitive -> {
                val resolved = resolveUrl(element.contentOrNull.orEmpty(), baseUrl)
                if (resolved != null && isAcceptableProductImageUrl(resolved)) {
                    out += resolved
                }
            }

            is JsonArray -> element.forEach { extractImageFieldUrls(it, baseUrl, out) }
            is JsonObject -> {
                val candidate = (element["url"] as? JsonPrimitive)?.contentOrNull
                    ?: (element["contentUrl"] as? JsonPrimitive)?.contentOrNull
                    ?: (element["src"] as? JsonPrimitive)?.contentOrNull
                val resolved = candidate?.let { resolveUrl(it, baseUrl) }
                if (resolved != null && isAcceptableProductImageUrl(resolved)) {
                    out += resolved
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Layer 2: OpenGraph / Twitter Meta & link rel="image_src"
    // ------------------------------------------------------------------

    private fun extractMetaImages(html: String, baseUrl: String): List<String> {
        val out = mutableListOf<String>()
        for (match in META_TAG_REGEX.findAll(html)) {
            val tag = match.value
            val key = extractHtmlAttr(tag, "property")
                ?: extractHtmlAttr(tag, "name")
                ?: continue
            if (key.lowercase() !in META_IMAGE_KEYS) continue
            val content = extractHtmlAttr(tag, "content") ?: continue
            val resolved = resolveUrl(unescapeHtml(content), baseUrl) ?: continue
            if (isAcceptableProductImageUrl(resolved)) {
                out += resolved
            }
        }
        for (match in LINK_IMAGE_SRC_REGEX.findAll(html)) {
            val href = extractHtmlAttr(match.value, "href") ?: continue
            val resolved = resolveUrl(unescapeHtml(href), baseUrl) ?: continue
            if (isAcceptableProductImageUrl(resolved)) {
                out += resolved
            }
        }
        return out
    }

    // ------------------------------------------------------------------
    // Layer 3: Main Body <img> Sniffing
    // ------------------------------------------------------------------

    private fun extractBodyImages(
        html: String,
        baseUrl: String,
        pageTitle: String,
        hostLabel: String,
    ): List<RawPageImage> {
        val results = mutableListOf<RawPageImage>()
        for (match in IMG_TAG_REGEX.findAll(html)) {
            val tag = match.value
            val rawUrl = extractHtmlAttr(tag, "data-origin")
                ?: extractHtmlAttr(tag, "data-original")
                ?: extractHtmlAttr(tag, "data-lazy-src")
                ?: extractHtmlAttr(tag, "data-src")
                ?: extractHtmlAttr(tag, "src")
                ?: extractLargestFromSrcSet(extractHtmlAttr(tag, "srcset"))
                ?: continue

            val resolved = resolveUrl(unescapeHtml(rawUrl), baseUrl) ?: continue
            if (!isAcceptableProductImageUrl(resolved)) continue

            val width = extractHtmlAttr(tag, "width")?.filter { it.isDigit() }?.toIntOrNull()
            val height = extractHtmlAttr(tag, "height")?.filter { it.isDigit() }?.toIntOrNull()
            if ((width != null && width in 1 until 160) || (height != null && height in 1 until 160)) {
                continue
            }

            val alt = extractHtmlAttr(tag, "alt")?.let { unescapeHtml(it).trim() }.orEmpty()
            val lowerClass = extractHtmlAttr(tag, "class")?.lowercase().orEmpty()
            if (EXCLUDED_CLASS_TOKENS.any { lowerClass.contains(it) }) continue

            var priority = 40
            if (width != null && width >= 400) priority += 15
            if (height != null && height >= 400) priority += 15
            if (resolved.contains("product", ignoreCase = true) ||
                resolved.contains("goods", ignoreCase = true) ||
                resolved.contains("item", ignoreCase = true) ||
                resolved.contains("main", ignoreCase = true)
            ) {
                priority += 10
            }

            results += RawPageImage(
                url = resolved,
                title = alt.ifBlank { pageTitle },
                sourceLabel = hostLabel,
                width = width,
                height = height,
                priority = priority,
            )
            if (results.size >= 24) break
        }
        return results
    }

    // ------------------------------------------------------------------
    // Layer 4: Markdown Images from Jina Reader
    // ------------------------------------------------------------------

    private fun extractMarkdownImages(
        markdown: String,
        baseUrl: String,
        hostLabel: String,
    ): List<RawPageImage> {
        val results = mutableListOf<RawPageImage>()
        for (match in MARKDOWN_IMAGE_REGEX.findAll(markdown)) {
            val alt = match.groupValues[1].trim()
            val rawUrl = match.groupValues[2].trim().substringBefore(' ')
            val resolved = resolveUrl(rawUrl, baseUrl) ?: continue
            if (!isAcceptableProductImageUrl(resolved)) continue
            results += RawPageImage(
                url = resolved,
                title = alt.ifBlank { hostLabel },
                sourceLabel = hostLabel,
                priority = 30,
            )
            if (results.size >= 20) break
        }
        return results
    }

    private fun deduplicateAndBuild(
        items: List<RawPageImage>,
        limit: Int,
    ): List<ProductImageCandidate> {
        val seen = LinkedHashSet<String>()
        return items
            .sortedByDescending { it.priority }
            .filter { item ->
                val key = canonicalImageKey(item.url)
                seen.add(key)
            }
            .take(limit)
            .mapIndexed { idx, item ->
                ProductImageCandidate(
                    id = "page_${idx}_${item.url.hashCode()}",
                    imageUrl = item.url,
                    thumbnailUrl = item.url,
                    title = item.title.take(80),
                    sourceLabel = item.sourceLabel,
                    width = item.width,
                    height = item.height,
                )
            }
    }

    private fun extractHtmlTitle(html: String): String =
        TITLE_TAG_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.let { unescapeHtml(it).replace(WHITESPACE_REGEX, " ").trim() }
            ?.take(80)
            .orEmpty()

    private fun extractHtmlAttr(tag: String, attrName: String): String? {
        val regex = Regex("""\b$attrName\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)
        val match = regex.find(tag) ?: return null
        return match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim()
    }

    private fun extractLargestFromSrcSet(srcSet: String?): String? {
        if (srcSet.isNullOrBlank()) return null
        return srcSet.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .maxByOrNull { entry ->
                val descriptor = entry.substringAfter(' ', "").trim().lowercase()
                when {
                    descriptor.endsWith("w") -> descriptor.removeSuffix("w").toIntOrNull() ?: 0
                    descriptor.endsWith("x") -> ((descriptor.removeSuffix("x").toDoubleOrNull() ?: 1.0) * 1000).toInt()
                    else -> 0
                }
            }
            ?.substringBefore(' ')
            ?.trim()
    }

    private inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private data class RawPageImage(
        val url: String,
        val title: String,
        val sourceLabel: String,
        val width: Int? = null,
        val height: Int? = null,
        val priority: Int = 0,
    )

    private companion object {
        const val MAX_HTML_CHARS = 350_000
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        val JSON_LD_SCRIPT_REGEX = Regex(
            """<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>([\s\S]*?)</script>""",
            RegexOption.IGNORE_CASE,
        )
        val SCRIPT_STYLE_BLOCK_REGEX = Regex(
            """<(script|style|noscript|svg)\b[^>]*>[\s\S]*?</\1>""",
            RegexOption.IGNORE_CASE,
        )
        val HTML_TAG_REGEX = Regex("""<[^>]+>""")
        val META_TAG_REGEX = Regex("""<meta\b[^>]+>""", RegexOption.IGNORE_CASE)
        val LINK_IMAGE_SRC_REGEX = Regex(
            """<link\b[^>]*rel\s*=\s*["']image_src["'][^>]*>""",
            RegexOption.IGNORE_CASE,
        )
        val IMG_TAG_REGEX = Regex("""<img\b[^>]+>""", RegexOption.IGNORE_CASE)
        val TITLE_TAG_REGEX = Regex("""<title\b[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
        val MARKDOWN_IMAGE_REGEX = Regex("""!\[([^\]]*)\]\((https?://[^)\s]+)\)""")
        val WHITESPACE_REGEX = Regex("""\s+""")

        val META_IMAGE_KEYS = setOf(
            "og:image",
            "og:image:secure_url",
            "og:image:url",
            "twitter:image",
            "twitter:image:src",
        )

        val EXCLUDED_CLASS_TOKENS = listOf(
            "logo",
            "icon",
            "avatar",
            "sprite",
            "badge",
            "qrcode",
            "qr-code",
            "emoji",
            "spinner",
            "loading",
            "banner",
            "promo",
            "advert",
            "wechat",
            "weixin",
            "watermark",
            "comment-img",
            "author",
        )
    }
}

internal fun normalizeHttpUrl(raw: String): String? {
    val trimmed = raw.trim().removeSurrounding("\"").removeSurrounding("'")
    if (trimmed.isEmpty()) return null
    val normalized = when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed

        else -> return null
    }
    return normalized.takeIf { it.length > 10 && !it.contains(' ') }
}

internal fun resolveUrl(raw: String, baseUrl: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.startsWith("data:", ignoreCase = true) || trimmed.startsWith("javascript:", ignoreCase = true)) {
        return null
    }
    normalizeHttpUrl(trimmed)?.let { return it }
    val origin = extractOrigin(baseUrl) ?: return null
    return when {
        trimmed.startsWith("/") -> "$origin$trimmed"
        else -> {
            val baseDir = baseUrl.substringBefore('?').substringBefore('#').substringBeforeLast('/')
            "$baseDir/$trimmed"
        }
    }
}

internal fun extractOrigin(url: String): String? {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd <= 0) return null
    val hostEnd = url.indexOf('/', schemeEnd + 3)
    return if (hostEnd > 0) url.substring(0, hostEnd) else url
}

internal fun extractHostLabel(url: String): String {
    val withoutScheme = url.substringAfter("://", url)
    val host = withoutScheme.substringBefore('/').substringBefore('?').substringBefore(':')
    return host.removePrefix("www.").removePrefix("m.").lowercase().ifBlank { "网页" }
}

internal fun canonicalImageKey(url: String): String =
    url.trim()
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('#')
        .lowercase()

internal fun isAcceptableProductImageUrl(url: String): Boolean {
    val lower = url.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
    val path = lower.substringBefore('?').substringBefore('#')
    if (path.endsWith(".svg") || path.endsWith(".ico") || path.endsWith(".cur") || path.endsWith(".gif")) return false
    val badTokens = listOf(
        "favicon",
        "/logo",
        "_logo",
        "-logo",
        "logo.",
        "header_logo",
        "footer_logo",
        "/icons/",
        "/icon/",
        "icon_",
        "sprite",
        "avatar",
        "qrcode",
        "qr_code",
        "erweima",
        "wx_qr",
        "placeholder",
        "spacer",
        "1x1.",
        "pixel.gif",
        "blank.gif",
        "loading.gif",
        "watermark",
        "/ads/",
        "/ad/",
        "doubleclick.net",
        "googlesyndication",
        "google-analytics",
    )
    return badTokens.none { lower.contains(it) }
}

internal fun unescapeHtml(raw: String): String = raw
    .replace("&quot;", "\"")
    .replace("&#34;", "\"")
    .replace("&apos;", "'")
    .replace("&#39;", "'")
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&nbsp;", " ")
    .replace("&#x2F;", "/")

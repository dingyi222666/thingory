package com.thingory.core.network.search

import com.thingory.core.network.extractJsonPayload
import com.thingory.core.network.koog.sanitizeRefinedSearchQuery
import com.thingory.core.network.koog.shouldSkipCoverQueryRefinement
import com.thingory.core.network.stripThinkingTags
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.WebSearchConfig
import com.thingory.shared.repository.WebSearchConfigRepository
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageSearchPrecisionTest {

    private val dummyRepo = object : WebSearchConfigRepository {
        private val state = MutableStateFlow(WebSearchConfig())
        override val config: Flow<WebSearchConfig> = state
        override suspend fun current(): WebSearchConfig = state.value
        override suspend fun save(config: WebSearchConfig) {
            state.value = config
        }
        override suspend fun clear() {
            state.value = WebSearchConfig()
        }
    }

    private val searchClient = WebSearchClient(
        httpClient = HttpClient(),
        configRepository = dummyRepo,
    )

    // ------------------------------------------------------------------
    // 1. 思考标签剥离 & 搜图词提炼防污染测试
    // ------------------------------------------------------------------

    @Test
    fun stripThinkingTagsRemovesClosedAndUnclosedBlocks() {
        val closed = "<think>\n分析商品名：小米手环8\n</think>\n小米手环8"
        assertEquals("小米手环8", stripThinkingTags(closed))

        val unclosed = "<think>\n我来思考一下这个商品的型号..."
        assertEquals("", stripThinkingTags(unclosed))

        val thoughtJson = "<thought>示例 {\"wrong\": true}</thought>\n{\"mode\":\"photo\",\"items\":[]}"
        val parsed = extractJsonPayload(thoughtJson) as JsonObject
        assertEquals("photo", parsed["mode"]?.toString()?.trim('"'))
    }

    @Test
    fun shortCleanItemNameSkipsLlmRefinement() {
        assertTrue(shouldSkipCoverQueryRefinement("小米手环8", null))
        assertTrue(shouldSkipCoverQueryRefinement("Sony WH-1000XM5", null))
        assertTrue(shouldSkipCoverQueryRefinement("AirPods Pro 2", null))

        // 含电商促销词或装饰括号或有额外 hint 时不跳过
        assertFalse(shouldSkipCoverQueryRefinement("【官方正品】小米手环8 NFC版 限时立减50元", null))
        assertFalse(shouldSkipCoverQueryRefinement("小米手环8 顺丰包邮 送表带", null))
        assertFalse(shouldSkipCoverQueryRefinement("小米手环8", "淡金 NFC版"))
    }

    @Test
    fun sanitizeRefinedSearchQueryBlocksThinkingAndChitchatAndWrongModel() {
        // 推理模型只输出 <think> 开头
        assertNull(
            sanitizeRefinedSearchQuery(
                rawOutput = "<think>\n用户想搜索小米手环8的商品图",
                originalItemName = "小米手环8",
            ),
        )

        // 推理模型输出完整 <think>...</think> + 正确提炼词
        assertEquals(
            "小米手环8 NFC版 淡金",
            sanitizeRefinedSearchQuery(
                rawOutput = "<think>\n去掉促销词和括号，保留品牌型号颜色\n</think>\n小米手环8 NFC版 淡金",
                originalItemName = "【京东自营】小米手环8 NFC版 淡金 限时立减50元",
            ),
        )

        // 模型输出寒暄语 + 换行真正搜索词
        assertEquals(
            "小米手环8 NFC版",
            sanitizeRefinedSearchQuery(
                rawOutput = "好的，以下是为您提炼的精准搜索词：\n小米手环8 NFC版",
                originalItemName = "【官方旗舰店】小米手环8 NFC版 顺丰包邮",
            ),
        )

        // 模型只输出寒暄语（无实际商品名）必须回退 null
        assertNull(
            sanitizeRefinedSearchQuery(
                rawOutput = "好的，以下是为您提炼的精准搜索词：",
                originalItemName = "小米手环8",
            ),
        )

        // 模型擅自改错代际型号（8 -> 9）必须拦截回退 null
        assertNull(
            sanitizeRefinedSearchQuery(
                rawOutput = "小米手环9",
                originalItemName = "小米手环8",
            ),
        )

        // 模型输出带前缀标签
        assertEquals(
            "小米手环8 标准版",
            sanitizeRefinedSearchQuery(
                rawOutput = "搜索词：「小米手环8 标准版」",
                originalItemName = "【现货】小米手环8 标准版 官方正品",
            ),
        )
    }

    // ------------------------------------------------------------------
    // 2. Bing HTML 解析（m="{...}" + 紧邻 nowrap 尺寸提取）
    // ------------------------------------------------------------------

    @Test
    fun parseBingImagesHtmlExtractsDimensionsAndIgnoresNonIuscBlocks() {
        val sampleHtml = """
            <div m="{&quot;other&quot;:&quot;not-image&quot;}"></div>
            <li>
              <a class="iusc" m="{&quot;purl&quot;:&quot;https://www.mi.com/xiaomi-band-8&quot;,&quot;murl&quot;:&quot;https://cdn.cnbj1.fds.api.mi-img.com/band8.jpg&quot;,&quot;turl&quot;:&quot;https://ts2.mm.bing.net/th?id=OIP.test1&quot;,&quot;t&quot;:&quot;小米手环8 官方产品图&quot;}"></a>
              <div class="img_info hon"><span class="nowrap">1080&#215;1080</span></div>
            </li>
            <li>
              <a class="iusc" m="{&quot;purl&quot;:&quot;https://post.smzdm.com/p/123/&quot;,&quot;murl&quot;:&quot;https://am.zdmimg.com/band8_nfc.jpg&quot;,&quot;turl&quot;:&quot;https://ts1.mm.bing.net/th?id=OIP.test2&quot;,&quot;t&quot;:&quot;小米手环8 NFC版体验&quot;}"></a>
              <div class="img_info hon"><span class="nowrap">1080×1366</span></div>
            </li>
        """.trimIndent()

        val parsed = searchClient.parseBingImagesHtml(sampleHtml)
        assertEquals(2, parsed.size)
        assertEquals("mi.com", parsed[0].sourceLabel)
        assertEquals(1080, parsed[0].width)
        assertEquals(1080, parsed[0].height)
        assertEquals("https://ts2.mm.bing.net/th?id=OIP.test1", parsed[0].thumbnailUrl)
        assertEquals(1080, parsed[1].width)
        assertEquals(1366, parsed[1].height)
    }

    // ------------------------------------------------------------------
    // 3. 排序与相关性过滤测试（模拟真实「小米手环8」混杂结果）
    // ------------------------------------------------------------------

    @Test
    fun rankAndFilterImagesPreservesRelevanceAndDemotesAccessoriesAndWrongGen() {
        val raw = listOf(
            // #0 Bing 真实正主（无尺寸也要稳住前排）
            ProductImageCandidate(
                id = "",
                imageUrl = "https://cdn.example.com/mi_band_8_hero.jpg",
                thumbnailUrl = "https://ts1.mm.bing.net/th?id=OIP.hero",
                title = "小米手环8 正式发布 外观升级",
                sourceLabel = "ithome.com",
                width = 1080,
                height = 1440,
            ),
            // #1 小米官方商品图
            ProductImageCandidate(
                id = "",
                imageUrl = "https://cdn.cnbj1.fds.api.mi-img.com/band8_official.jpg",
                thumbnailUrl = "https://ts2.mm.bing.net/th?id=OIP.official",
                title = "小米手环8 标准版",
                sourceLabel = "mi.com",
                width = 800,
                height = 800,
            ),
            // #2 打卡噪声图
            ProductImageCandidate(
                id = "",
                imageUrl = "https://b0.bdstatic.com/stairs.jpg",
                thumbnailUrl = "https://p1.ssl.qhimgs1.com/stairs.jpg",
                title = "小米手环8 爬楼梯打卡记录第三天",
                sourceLabel = "baidu.com",
                width = 1000,
                height = 1000,
            ),
            // #3 跨代际对比图（主体是小米手环9）
            ProductImageCandidate(
                id = "",
                imageUrl = "https://pic.rmb.bdstatic.com/band9.jpg",
                thumbnailUrl = "https://p5.ssl.qhimgs1.com/band9.jpg",
                title = "小米手环9上手体验评测:相比小米手环8有哪些提升?",
                sourceLabel = "baidu.com",
                width = 1000,
                height = 1000,
            ),
            // #4 错误代际（小米手环3）
            ProductImageCandidate(
                id = "",
                imageUrl = "https://cdn.sohucs.com/band3.jpg",
                thumbnailUrl = "https://p0.ssl.qhimgs1.com/band3.jpg",
                title = "小米手环 3 体验:细节全面升级",
                sourceLabel = "sohu.com",
                width = 800,
                height = 800,
            ),
            // #5 第三方高分辨率正方配件表带（旧逻辑会靠 1600x1600 加 71 分冲到第一！）
            ProductImageCandidate(
                id = "",
                imageUrl = "https://cbu01.alicdn.com/strap_1600.jpg",
                thumbnailUrl = "https://p0.ssl.qhimgs1.com/strap.jpg",
                title = "适用小米手环8米兰不锈钢金属表带 M8米兰表带 小米手环8回环表带",
                sourceLabel = "1688.com",
                width = 1600,
                height = 1600,
            ),
            // #6 完全无关的垃圾方图（如双编码/广告残渣）
            ProductImageCandidate(
                id = "",
                imageUrl = "https://img.example.com/unrelated_seo.jpg",
                thumbnailUrl = "https://ts3.mm.bing.net/th?id=OIP.unrelated",
                title = "SEO后续搜索词下拉推荐词教程",
                sourceLabel = "zhihu.com",
                width = 1200,
                height = 1200,
            ),
        )

        val ranked = searchClient.rankAndFilterImages(
            raw = raw,
            query = "小米手环8",
            preferSquare = true,
            limit = 6,
        )

        // 完全无关的 SEO 垃圾图必须被过滤掉
        assertTrue(ranked.none { it.title.contains("SEO") }, "无关垃圾图应被过滤: ${ranked.map { it.title }}")
        // 前两名必须是小米官方图与正主商品图，绝不能被配件表带/打卡/9代/3代反超
        val top2Titles = ranked.take(2).map { it.title }
        assertTrue(top2Titles.any { it.contains("小米手环8 标准版") }, "官方商品图应在前二: $top2Titles")
        assertTrue(top2Titles.any { it.contains("小米手环8 正式发布") }, "前排正主图应在前二: $top2Titles")

        val strapIndex = ranked.indexOfFirst { it.title.contains("金属表带") }
        val heroIndex = ranked.indexOfFirst { it.title.contains("正式发布") }
        assertTrue(heroIndex >= 0 && (strapIndex == -1 || heroIndex < strapIndex), "配件表带不能排在正主之前")

        val band3Index = ranked.indexOfFirst { it.title.contains("手环 3") }
        assertTrue(band3Index == -1 || heroIndex < band3Index, "错误代际手环3不能排在正主之前")
    }

    @Test
    fun lowRankSquareImageCannotOvertakeTopRelevantResult() {
        val raw = (0..16).map { idx ->
            ProductImageCandidate(
                id = "",
                imageUrl = "https://img.example.com/item_$idx.jpg",
                thumbnailUrl = "https://ts1.mm.bing.net/th?id=OIP.$idx",
                title = "小米手环8 实拍图 $idx",
                sourceLabel = "smzdm.com",
                width = if (idx == 15) 1600 else 1080,
                height = if (idx == 15) 1600 else 1440,
            )
        }

        val ranked = searchClient.rankAndFilterImages(
            raw = raw,
            query = "小米手环8",
            preferSquare = true,
            limit = 6,
        )

        assertNotNull(ranked.firstOrNull())
        assertEquals("小米手环8 实拍图 0", ranked.first().title)
        assertTrue(ranked.none { it.title == "小米手环8 实拍图 15" }, "排在第 15 位的方图不应反超进前 6")
    }
}

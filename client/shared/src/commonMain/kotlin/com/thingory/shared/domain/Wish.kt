package com.thingory.shared.domain

import kotlinx.serialization.Serializable

/**
 * 心愿（计划购入的商品，本地持久化并支持多平台比价与价格追踪）。
 */
@Serializable
data class Wish(
    val uuid: String,
    val name: String,
    val brand: String? = null,
    val model: String? = null,
    /** 目标入手价（分）；null 表示暂未设定目标价 */
    val targetPriceMinor: Long? = null,
    /** "CNY" | "USD" */
    val currency: String = "CNY",
    val coverImageUri: String? = null,
    val productUrl: String? = null,
    val notes: String? = null,
    val lastComparedAt: Long? = null,
    val bestPriceMinor: Long? = null,
    val bestPlatform: String? = null,
    val bestSummary: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

/**
 * 心愿单条比价快照（支持 AI 联网比价 / 结算页截图记价 / 手动记价）。
 */
@Serializable
data class WishPriceQuote(
    val uuid: String,
    val wishUuid: String,
    val platform: String,
    val title: String = "",
    val priceMinor: Long,
    val currency: String = "CNY",
    val promoNote: String? = null,
    val sourceUrl: String? = null,
    /** "ai_search" | "screenshot" | "manual" */
    val sourceKind: String = "manual",
    val fetchedAt: Long = 0L,
)

data class WishEntry(
    val wish: Wish,
    val quotes: List<WishPriceQuote>,
) {
    /** 同币种优先；若无同币种报价则回退全部报价。 */
    private val comparableQuotes: List<WishPriceQuote>
        get() = quotes.filter { it.currency.equals(wish.currency, ignoreCase = true) }
            .ifEmpty { quotes }

    /** 每个平台最近一条报价（按价格升序）。 */
    val latestQuotesByPlatform: List<WishPriceQuote>
        get() = quotes
            .groupBy { it.platform.trim().lowercase() }
            .values
            .map { group -> group.maxBy { it.fetchedAt } }
            .sortedBy { it.priceMinor }

    /** 当前最新比价中的最低报价。 */
    val currentLowestQuote: WishPriceQuote?
        get() = latestQuotesByPlatform
            .filter { it.currency.equals(wish.currency, ignoreCase = true) }
            .ifEmpty { latestQuotesByPlatform }
            .minByOrNull { it.priceMinor }

    /** 历史最低价（跨全部历史快照）。 */
    val historicalLowQuote: WishPriceQuote?
        get() = comparableQuotes.minByOrNull { it.priceMinor }

    val effectiveBestPriceMinor: Long?
        get() = currentLowestQuote?.priceMinor ?: wish.bestPriceMinor

    val effectiveBestPlatform: String?
        get() = currentLowestQuote?.platform ?: wish.bestPlatform

    val effectiveBestCurrency: String
        get() = currentLowestQuote?.currency ?: wish.currency

    /** 最优价 - 目标价；<= 0 表示已达到或低于目标价。 */
    val targetDeltaMinor: Long?
        get() {
            val target = wish.targetPriceMinor ?: return null
            val best = effectiveBestPriceMinor ?: return null
            if (!effectiveBestCurrency.equals(wish.currency, ignoreCase = true)) return null
            return best - target
        }

    val isTargetReached: Boolean
        get() = (targetDeltaMinor ?: Long.MAX_VALUE) <= 0L
}

data class WishPlatformLink(
    val platform: String,
    val url: String,
)

fun buildWishSearchQuery(wish: Wish): String {
    val parts = mutableListOf<String>()
    val brand = wish.brand?.trim().orEmpty()
    val model = wish.model?.trim().orEmpty()
    val name = wish.name.trim()
    if (brand.isNotEmpty() && !name.contains(brand, ignoreCase = true)) {
        parts += brand
    }
    if (name.isNotEmpty()) {
        parts += name
    }
    if (model.isNotEmpty() && !name.contains(model, ignoreCase = true)) {
        parts += model
    }
    return parts.joinToString(" ").trim()
}

fun buildWishPlatformLinks(query: String): List<WishPlatformLink> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val encoded = encodeQueryParam(q)
    return listOf(
        WishPlatformLink("值得买", "https://search.smzdm.com/?c=home&s=$encoded"),
        WishPlatformLink("京东", "https://so.m.jd.com/ware/search.action?keyword=$encoded"),
        WishPlatformLink("淘宝", "https://s.taobao.com/search?q=$encoded"),
        WishPlatformLink("拼多多", "https://mobile.yangkeduo.com/search_result.html?search_key=$encoded"),
        WishPlatformLink("闲鱼", "https://www.goofish.com/search?q=$encoded"),
    )
}

private fun encodeQueryParam(raw: String): String {
    val sb = StringBuilder()
    val bytes = raw.encodeToByteArray()
    for (b in bytes) {
        val c = b.toInt() and 0xFF
        val isUnreserved = (c in 'A'.code..'Z'.code) ||
            (c in 'a'.code..'z'.code) ||
            (c in '0'.code..'9'.code) ||
            c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
        if (isUnreserved) {
            sb.append(c.toChar())
        } else {
            sb.append('%')
            sb.append("0123456789ABCDEF"[c shr 4])
            sb.append("0123456789ABCDEF"[c and 0x0F])
        }
    }
    return sb.toString()
}

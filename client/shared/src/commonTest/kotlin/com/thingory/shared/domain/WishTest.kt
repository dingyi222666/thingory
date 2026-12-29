package com.thingory.shared.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WishTest {

    private fun sampleWish(
        targetPriceMinor: Long? = 100_000L,
        currency: String = "CNY",
    ) = Wish(
        uuid = "wish-1",
        name = "X100VI 相机",
        brand = "富士",
        model = "X100VI",
        targetPriceMinor = targetPriceMinor,
        currency = currency,
    )

    @Test
    fun buildWishSearchQueryDeduplicatesBrandAndModel() {
        val q = buildWishSearchQuery(sampleWish())
        assertEquals("富士 X100VI 相机", q)

        val q2 = buildWishSearchQuery(
            Wish(uuid = "w2", name = "降噪耳机", brand = "Sony", model = "WH-1000XM5"),
        )
        assertEquals("Sony 降噪耳机 WH-1000XM5", q2)
    }

    @Test
    fun wishEntryComputesLatestPerPlatformBestAndHistoricalLow() {
        val quotes = listOf(
            WishPriceQuote(uuid = "q1", wishUuid = "wish-1", platform = "京东", priceMinor = 112_000L, fetchedAt = 100L),
            WishPriceQuote(uuid = "q2", wishUuid = "wish-1", platform = "京东", priceMinor = 105_000L, fetchedAt = 200L),
            WishPriceQuote(uuid = "q3", wishUuid = "wish-1", platform = "拼多多", priceMinor = 98_900L, fetchedAt = 150L),
            WishPriceQuote(uuid = "q4", wishUuid = "wish-1", platform = "什么值得买", priceMinor = 96_000L, fetchedAt = 100L),
            WishPriceQuote(uuid = "q5", wishUuid = "wish-1", platform = "什么值得买", priceMinor = 102_000L, fetchedAt = 300L),
        )
        val entry = WishEntry(sampleWish(targetPriceMinor = 100_000L), quotes)

        assertEquals(3, entry.latestQuotesByPlatform.size)
        assertEquals("拼多多", entry.currentLowestQuote?.platform)
        assertEquals(98_900L, entry.effectiveBestPriceMinor)
        assertEquals(-1_100L, entry.targetDeltaMinor)
        assertTrue(entry.isTargetReached)
        assertEquals(96_000L, entry.historicalLowQuote?.priceMinor)
    }

    @Test
    fun targetNotReachedWhenBestPriceAboveTarget() {
        val quotes = listOf(
            WishPriceQuote(uuid = "q1", wishUuid = "wish-1", platform = "天猫", priceMinor = 108_000L, fetchedAt = 100L),
        )
        val entry = WishEntry(sampleWish(targetPriceMinor = 100_000L), quotes)
        assertEquals(8_000L, entry.targetDeltaMinor)
        assertFalse(entry.isTargetReached)
    }

    @Test
    fun buildWishPlatformLinksReturnsFivePlatforms() {
        val links = buildWishPlatformLinks("Sony WH-1000XM5")
        assertEquals(5, links.size)
        assertTrue(links.any { it.platform == "值得买" && it.url.contains("smzdm.com") })
        assertTrue(links.any { it.platform == "京东" && it.url.contains("jd.com") })
        assertTrue(links.all { it.url.contains("Sony%20WH-1000XM5") })
    }
}

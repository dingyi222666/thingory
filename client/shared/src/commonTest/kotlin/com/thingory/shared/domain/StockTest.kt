package com.thingory.shared.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StockTest {

    private val day0: Long = 20_000L * STOCK_MS_PER_DAY

    private fun sampleItem(
        alertDays: Int = 7,
        minQuantity: Double? = null,
        lastUnitPriceMinor: Long? = null,
    ) = StockItem(
        uuid = "item-1",
        name = "鲜牛奶",
        unit = "盒",
        alertDays = alertDays,
        minQuantity = minQuantity,
        lastUnitPriceMinor = lastUnitPriceMinor,
    )

    @Test
    fun sortBatchesFefoOrdersEarliestExpiryFirstAndNoExpiryLast() {
        val noExpiry = StockBatch(uuid = "b3", stockItemUuid = "item-1", quantity = 1.0, expiresAt = null, createdAt = 1)
        val later = StockBatch(uuid = "b2", stockItemUuid = "item-1", quantity = 1.0, expiresAt = day0 + 10 * STOCK_MS_PER_DAY, createdAt = 2)
        val earlier = StockBatch(uuid = "b1", stockItemUuid = "item-1", quantity = 1.0, expiresAt = day0 + 2 * STOCK_MS_PER_DAY, purchasedAt = day0, createdAt = day0)
        val sameDayOlder = StockBatch(uuid = "b0", stockItemUuid = "item-1", quantity = 1.0, expiresAt = day0 + 2 * STOCK_MS_PER_DAY, purchasedAt = day0 - STOCK_MS_PER_DAY, createdAt = day0 + 1)

        val sorted = sortBatchesFefo(listOf(noExpiry, later, earlier, sameDayOlder))
        assertEquals(listOf("b0", "b1", "b2", "b3"), sorted.map { it.uuid })
    }

    @Test
    fun computeFefoDecrementSpansMultipleBatchesAndDepletesEmpty() {
        val b1 = StockBatch(uuid = "b1", stockItemUuid = "item-1", quantity = 1.0, expiresAt = day0 + STOCK_MS_PER_DAY)
        val b2 = StockBatch(uuid = "b2", stockItemUuid = "item-1", quantity = 2.5, expiresAt = day0 + 5 * STOCK_MS_PER_DAY)
        val b3 = StockBatch(uuid = "b3", stockItemUuid = "item-1", quantity = 1.0, expiresAt = null)

        val plan = computeFefoDecrement(listOf(b3, b2, b1), delta = 1.5)
        assertEquals(listOf("b1"), plan.depletedBatchUuids)
        assertEquals(1, plan.updatedBatches.size)
        assertEquals("b2", plan.updatedBatches.first().uuid)
        assertEquals(2.0, plan.updatedBatches.first().quantity)
        assertEquals(1.5, plan.consumedAmount)
    }

    @Test
    fun expiryStatusReflectsExpiredExpiringNormalAndEmpty() {
        val now = day0 + 12 * 3_600_000L

        val empty = StockEntry(sampleItem(), emptyList())
        assertEquals(StockExpiryStatus.EMPTY, empty.expiryStatus(now))

        val expired = StockEntry(
            sampleItem(alertDays = 7),
            listOf(StockBatch(uuid = "b1", stockItemUuid = "item-1", quantity = 1.0, expiresAt = day0 - STOCK_MS_PER_DAY)),
        )
        assertEquals(StockExpiryStatus.EXPIRED, expired.expiryStatus(now))
        assertEquals(-1, expired.daysUntilEarliestExpiry(now))

        val expiringToday = StockEntry(
            sampleItem(alertDays = 7),
            listOf(StockBatch(uuid = "b1", stockItemUuid = "item-1", quantity = 1.0, expiresAt = day0)),
        )
        assertEquals(StockExpiryStatus.EXPIRING_SOON, expiringToday.expiryStatus(now))
        assertEquals(0, expiringToday.daysUntilEarliestExpiry(now))

        val normal = StockEntry(
            sampleItem(alertDays = 7),
            listOf(StockBatch(uuid = "b1", stockItemUuid = "item-1", quantity = 2.0, expiresAt = day0 + 10 * STOCK_MS_PER_DAY)),
        )
        assertEquals(StockExpiryStatus.NORMAL, normal.expiryStatus(now))
        assertFalse(normal.isLowStock)
    }

    @Test
    fun lowStockAndValueCalculation() {
        val item = sampleItem(minQuantity = 2.0, lastUnitPriceMinor = 1500L)
        val entry = StockEntry(
            item = item,
            batches = listOf(
                StockBatch(uuid = "b1", stockItemUuid = "item-1", quantity = 1.5, unitPriceMinor = 1200L),
                StockBatch(uuid = "b2", stockItemUuid = "item-1", quantity = 0.5, unitPriceMinor = null),
            ),
        )
        assertEquals(2.0, entry.totalQuantity)
        assertTrue(entry.isLowStock)
        assertEquals(1800L + 750L, entry.totalValueMinor)
    }

    @Test
    fun quantityFormattingAndParsing() {
        assertEquals("0", formatStockQuantity(0.0))
        assertEquals("2", formatStockQuantity(2.0))
        assertEquals("1.5", formatStockQuantity(1.50000001))
        assertEquals("0.25", formatStockQuantity(0.25))
        assertEquals(1.5, parseStockQuantity("1.5"))
        assertEquals(0.0, parseStockQuantity("0"))
        assertNull(parseStockQuantity("-1"))
        assertNull(parseStockQuantity("abc"))
    }

    @Test
    fun calendarMonthsClampsMonthEnd() {
        // 2026-01-31 -> +1 month = 2026-02-28 (28 days later)
        val jan31 = 20_484L * STOCK_MS_PER_DAY
        val feb28 = addStockCalendarMonths(jan31, 1)
        assertEquals(28, stockDaysUntil(feb28, jan31))
    }
}

package com.thingory.shared.domain

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.round

const val STOCK_MS_PER_DAY: Long = 86_400_000L
const val STOCK_QTY_EPS: Double = 1e-6

@Serializable
enum class StockExpiryStatus {
    EXPIRED,
    EXPIRING_SOON,
    NORMAL,
    EMPTY,
}

@Serializable
data class StockItem(
    val uuid: String,
    val name: String,
    val unit: String = "个",
    val categoryId: Int? = null,
    val location: String? = null,
    val alertDays: Int = 7,
    val minQuantity: Double? = null,
    val lastUnitPriceMinor: Long? = null,
    val currency: String = "CNY",
    val coverImageUri: String? = null,
    val notes: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
data class StockBatch(
    val uuid: String,
    val stockItemUuid: String,
    val quantity: Double,
    val expiresAt: Long? = null,
    val openedAt: Long? = null,
    val purchasedAt: Long? = null,
    val unitPriceMinor: Long? = null,
    val location: String? = null,
    val note: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

data class StockEntry(
    val item: StockItem,
    val batches: List<StockBatch>,
) {
    val activeBatches: List<StockBatch>
        get() = sortBatchesFefo(batches.filter { it.quantity > STOCK_QTY_EPS })

    val totalQuantity: Double
        get() = roundStockQuantity(activeBatches.sumOf { it.quantity })

    val isOutOfStock: Boolean
        get() = totalQuantity <= STOCK_QTY_EPS

    val isLowStock: Boolean
        get() {
            val min = item.minQuantity ?: return false
            return totalQuantity <= min + STOCK_QTY_EPS
        }

    val earliestExpiryAt: Long?
        get() = activeBatches.mapNotNull { it.expiresAt }.minOrNull()

    val totalValueMinor: Long?
        get() {
            var sum = 0.0
            var hasAny = false
            for (batch in activeBatches) {
                val unitPrice = batch.unitPriceMinor ?: item.lastUnitPriceMinor ?: continue
                if (unitPrice > 0L) {
                    sum += batch.quantity * unitPrice.toDouble()
                    hasAny = true
                }
            }
            return if (hasAny) round(sum).toLong() else null
        }

    fun daysUntilEarliestExpiry(nowMs: Long): Int? =
        earliestExpiryAt?.let { stockDaysUntil(it, nowMs) }

    fun expiryStatus(nowMs: Long): StockExpiryStatus {
        if (isOutOfStock) return StockExpiryStatus.EMPTY
        val days = daysUntilEarliestExpiry(nowMs) ?: return StockExpiryStatus.NORMAL
        return when {
            days < 0 -> StockExpiryStatus.EXPIRED
            days <= item.alertDays.coerceAtLeast(0) -> StockExpiryStatus.EXPIRING_SOON
            else -> StockExpiryStatus.NORMAL
        }
    }

    fun batchStatus(batch: StockBatch, nowMs: Long): StockExpiryStatus {
        if (batch.quantity <= STOCK_QTY_EPS) return StockExpiryStatus.EMPTY
        val expiresAt = batch.expiresAt ?: return StockExpiryStatus.NORMAL
        val days = stockDaysUntil(expiresAt, nowMs)
        return when {
            days < 0 -> StockExpiryStatus.EXPIRED
            days <= item.alertDays.coerceAtLeast(0) -> StockExpiryStatus.EXPIRING_SOON
            else -> StockExpiryStatus.NORMAL
        }
    }
}

data class FefoDecrementPlan(
    val updatedBatches: List<StockBatch>,
    val depletedBatchUuids: List<String>,
    val consumedAmount: Double,
)

fun roundStockQuantity(value: Double): Double {
    if (!value.isFinite() || value <= STOCK_QTY_EPS) return 0.0
    val rounded = round(value * 100.0) / 100.0
    return if (rounded <= STOCK_QTY_EPS) 0.0 else rounded
}

fun stockDayIndex(epochMs: Long): Long = epochMs.floorDiv(STOCK_MS_PER_DAY)

fun stockDayStartMs(epochMs: Long): Long = stockDayIndex(epochMs) * STOCK_MS_PER_DAY

fun stockDaysUntil(targetEpochMs: Long, nowMs: Long): Int =
    (stockDayIndex(targetEpochMs) - stockDayIndex(nowMs)).toInt()

/** FEFO 排序：最早到期优先，同日按购入/创建时间升序，无保质期排最后。 */
fun sortBatchesFefo(batches: List<StockBatch>): List<StockBatch> =
    batches.sortedWith(
        compareBy<StockBatch> { it.expiresAt == null }
            .thenBy { it.expiresAt ?: Long.MAX_VALUE }
            .thenBy { it.purchasedAt ?: it.createdAt }
            .thenBy { it.createdAt }
            .thenBy { it.uuid },
    )

/** 按 FEFO 规则从最早到期批次依次扣减数量，扣空的批次列入删除列表。 */
fun computeFefoDecrement(batches: List<StockBatch>, delta: Double): FefoDecrementPlan {
    val target = roundStockQuantity(delta)
    if (target <= STOCK_QTY_EPS) {
        return FefoDecrementPlan(emptyList(), emptyList(), 0.0)
    }
    var remaining = target
    var consumed = 0.0
    val updated = mutableListOf<StockBatch>()
    val depleted = mutableListOf<String>()

    for (batch in sortBatchesFefo(batches)) {
        if (remaining <= STOCK_QTY_EPS) break
        val available = roundStockQuantity(batch.quantity)
        if (available <= STOCK_QTY_EPS) {
            depleted.add(batch.uuid)
            continue
        }
        if (available <= remaining + STOCK_QTY_EPS) {
            depleted.add(batch.uuid)
            consumed = roundStockQuantity(consumed + available)
            remaining = roundStockQuantity(remaining - available)
        } else {
            val left = roundStockQuantity(available - remaining)
            updated.add(batch.copy(quantity = left))
            consumed = roundStockQuantity(consumed + remaining)
            remaining = 0.0
        }
    }

    return FefoDecrementPlan(
        updatedBatches = updated,
        depletedBatchUuids = depleted,
        consumedAmount = consumed,
    )
}

fun formatStockQuantity(quantity: Double): String {
    val safe = roundStockQuantity(quantity)
    val scaled = round(safe * 100.0).toLong()
    val intPart = scaled / 100L
    val frac = (scaled % 100L).toInt()
    return when {
        frac == 0 -> intPart.toString()
        frac % 10 == 0 -> "$intPart.${frac / 10}"
        else -> "$intPart.${frac.toString().padStart(2, '0')}"
    }
}

fun parseStockQuantity(input: String): Double? {
    val cleaned = input.trim().replace(",", "")
    if (cleaned.isEmpty()) return null
    val parsed = cleaned.toDoubleOrNull() ?: return null
    if (!parsed.isFinite() || parsed < 0.0) return null
    val rounded = round(parsed * 100.0) / 100.0
    if (abs(rounded) <= STOCK_QTY_EPS) return 0.0
    return rounded
}

fun addStockDays(baseEpochMs: Long, days: Int): Long =
    stockDayStartMs(baseEpochMs) + days.toLong() * STOCK_MS_PER_DAY

fun addStockCalendarMonths(baseEpochMs: Long, monthsToAdd: Int): Long {
    val days = stockDayIndex(baseEpochMs)
    var z = days + 719_468L
    val era = z.floorDiv(146_097L)
    z -= era * 146_097L
    val yoe = (z - z.floorDiv(1_460L) + z.floorDiv(36_524L) - z.floorDiv(146_096L)).floorDiv(365L)
    val y = yoe + era * 400L
    val doy = z - (365L * yoe + yoe.floorDiv(4L) - yoe.floorDiv(100L))
    val mp = (5L * doy + 2L).floorDiv(153L)
    val day = (doy - (153L * mp + 2L).floorDiv(5L) + 1L).toInt()
    val month = (if (mp < 10L) mp + 3L else mp - 9L).toInt()
    val year = if (month <= 2) y + 1L else y

    val totalMonths = year * 12L + (month - 1) + monthsToAdd
    val targetYear = totalMonths.floorDiv(12L)
    val targetMonth = (totalMonths - targetYear * 12L).toInt() + 1
    val targetDay = day.coerceAtMost(stockDaysInMonth(targetYear, targetMonth))

    val targetDays = stockDaysFromCivil(targetYear, targetMonth, targetDay)
    return targetDays * STOCK_MS_PER_DAY
}

private fun stockDaysInMonth(year: Long, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if ((year % 4L == 0L && year % 100L != 0L) || year % 400L == 0L) 29 else 28
    else -> 30
}

private fun stockDaysFromCivil(year: Long, month: Int, day: Int): Long {
    val adjY = if (month <= 2) year - 1L else year
    val era = adjY.floorDiv(400L)
    val yoe = adjY - era * 400L
    val mp = if (month > 2) month - 3 else month + 9
    val doy = (153L * mp + 2L) / 5L + day - 1L
    val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
    return era * 146_097L + doe - 719_468L
}

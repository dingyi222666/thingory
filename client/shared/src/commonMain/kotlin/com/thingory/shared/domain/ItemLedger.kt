package com.thingory.shared.domain

import kotlin.time.Instant

private const val MS_PER_DAY: Long = 86_400_000L

/**
 * 单件物品的账本聚合摘要（Wall 与 Detail 共用的单一事实来源）。
 */
data class ItemLedgerSummary(
    val currency: String = "CNY",
    val hasPurchasePrice: Boolean = false,
    val purchaseMinor: Long = 0L,
    /** 附加支出合计（配件 / 保养 / 维修 / 历史增购）。 */
    val extraExpenseMinor: Long = 0L,
    /** 出二手回血合计（SELL）。 */
    val recoveredMinor: Long = 0L,
    /** 净投入 = purchaseMinor + extraExpenseMinor - recoveredMinor（可为负，表示净赚）。 */
    val netCostMinor: Long = 0L,
    /** 持有天数（已卖出则锁定到卖出日；最少 1 天；无可用起点时为 null）。 */
    val holdingDays: Int? = null,
    /** 持有起点是否来自 createdAt 兜底（未填 purchaseAt）。 */
    val isStartEstimated: Boolean = false,
    /** 日均成本（分/天）；未定价且无支出或无持有天数时为 null。 */
    val dailyCostMinor: Long? = null,
    val isSold: Boolean = false,
    val soldAt: Long? = null,
) {
    /** 是否有任何金额记录（购入价或附加支出或回血）。 */
    val hasAnyAmount: Boolean
        get() = hasPurchasePrice || extraExpenseMinor > 0L || recoveredMinor > 0L
}

/**
 * 聚合单件物品与其生命周期事件的账本指标。
 */
fun computeItemLedger(
    item: Item,
    events: List<ItemEvent>,
    nowEpochMs: Long,
): ItemLedgerSummary {
    val purchaseMinor = item.purchasePrice?.takeIf { it > 0L } ?: 0L
    val hasPurchasePrice = purchaseMinor > 0L

    var extraExpense = 0L
    var recovered = 0L
    var isSold = false
    var latestSellAt: Long? = null

    for (event in events) {
        when (event.type) {
            ItemEventType.SELL -> {
                isSold = true
                recovered += event.amount.coerceAtLeast(0L)
                val at = event.occurredAt
                if (at != null && (latestSellAt == null || at > latestSellAt)) {
                    latestSellAt = at
                }
            }
            ItemEventType.BUY,
            ItemEventType.MAINTENANCE,
            ItemEventType.REPAIR,
            ItemEventType.ACCESSORY,
            -> {
                extraExpense += event.amount.coerceAtLeast(0L)
            }
        }
    }

    val netCost = purchaseMinor + extraExpense - recovered
    val createdEpochMs = parseIsoToEpochMsOrNull(item.createdAt)
    val startMs = item.purchaseAt ?: createdEpochMs
    val isStartEstimated = item.purchaseAt == null && createdEpochMs != null

    val holdingDays = if (startMs != null) {
        val endMs = if (isSold && latestSellAt != null) latestSellAt else nowEpochMs
        val rawDays = ((endMs - startMs) / MS_PER_DAY).toInt() + 1
        rawDays.coerceAtLeast(1)
    } else {
        null
    }

    val dailyCostMinor = if (holdingDays != null && (hasPurchasePrice || extraExpense > 0L)) {
        netCost.coerceAtLeast(0L) / holdingDays
    } else {
        null
    }

    return ItemLedgerSummary(
        currency = item.currency ?: "CNY",
        hasPurchasePrice = hasPurchasePrice,
        purchaseMinor = purchaseMinor,
        extraExpenseMinor = extraExpense,
        recoveredMinor = recovered,
        netCostMinor = netCost,
        holdingDays = holdingDays,
        isStartEstimated = isStartEstimated,
        dailyCostMinor = dailyCostMinor,
        isSold = isSold,
        soldAt = latestSellAt,
    )
}

private fun parseIsoToEpochMsOrNull(iso: String?): Long? {
    val s = iso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching { Instant.parse(s).toEpochMilliseconds() }.getOrNull()
}

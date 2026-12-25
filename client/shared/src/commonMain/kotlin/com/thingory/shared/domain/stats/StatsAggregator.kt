package com.thingory.shared.domain.stats

import com.thingory.shared.domain.Category
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ItemEvent
import com.thingory.shared.domain.ItemEventType
import com.thingory.shared.domain.ItemLedgerSummary
import com.thingory.shared.domain.Subscription
import com.thingory.shared.domain.computeItemLedger
import kotlin.math.roundToInt

private const val MS_PER_DAY: Long = 86_400_000L
private const val UTC_PLUS_8_OFFSET_MS: Long = 8L * 3_600_000L
private const val RANKING_LIMIT: Int = 10
private const val CATEGORY_TOP_ITEMS_LIMIT: Int = 3
private const val CHANNEL_TOP_LIMIT: Int = 5
private const val SUBSCRIPTION_TOP_LIMIT: Int = 3
private const val LABEL_UNCATEGORIZED: String = "未分类"
private const val LABEL_UNKNOWN_CATEGORY: String = "未知分类"
private const val LABEL_OTHER_CHANNEL: String = "其他"

object StatsAggregator {

    fun aggregate(
        items: List<Item>,
        events: List<ItemEvent>,
        subscriptions: List<Subscription>,
        categories: List<Category>,
        selectedCurrency: String?,
        timeRange: StatsTimeRange,
        trendWindow: TrendWindowMonths,
        nowEpochMs: Long,
    ): StatsDashboard {
        val validItems = items.filter { it.deletedAt == null }
        val validSubscriptions = subscriptions.filter { it.priceMinor > 0L }
        val eventsByItem = events.groupBy { it.itemUuid }

        val categoryNameMap = buildCategoryNameMap(categories)

        val allEntries = validItems.map { item ->
            val itemEvents = eventsByItem[item.uuid].orEmpty()
            ItemEntry(
                item = item,
                currency = normalizeCurrency(item.currency),
                events = itemEvents,
                ledger = computeItemLedger(
                    item = item,
                    events = itemEvents,
                    nowEpochMs = nowEpochMs,
                ),
            )
        }

        // 1. 提取有金额数据的币种集合（严格隔离，零汇率折算）
        val currencySet = LinkedHashSet<String>()
        for (entry in allEntries) {
            if (entry.ledger.hasAnyAmount) {
                currencySet.add(entry.currency)
            }
        }
        for (sub in validSubscriptions) {
            currencySet.add(normalizeCurrency(sub.currency))
        }
        val availableCurrencies = currencySet.sortedWith(
            compareBy<String> { it != "CNY" }.thenBy { it },
        )

        val normalizedSelected = selectedCurrency?.let(::normalizeCurrency)
        val activeCurrency = when {
            normalizedSelected != null && normalizedSelected in availableCurrencies -> normalizedSelected
            "CNY" in availableCurrencies -> "CNY"
            availableCurrencies.isNotEmpty() -> availableCurrencies.first()
            else -> "CNY"
        }

        val isCompletelyEmpty = validItems.isEmpty() && validSubscriptions.isEmpty()
        val hasAnyPricedData = availableCurrencies.isNotEmpty()

        val currencyEntries = allEntries.filter { it.currency == activeCurrency }
        val activeEntries = currencyEntries.filter { !it.ledger.isSold }
        val soldEntries = currencyEntries.filter { it.ledger.isSold }

        val nowYearMonth = epochMsToUtcPlus8YearMonth(nowEpochMs)
        val windowBounds = computeWindowBounds(timeRange, nowYearMonth)

        // 2. 订阅年度压力（当前币种）
        val subscriptionPressure = buildSubscriptionPressure(
            subscriptions = validSubscriptions,
            activeCurrency = activeCurrency,
        )

        // 3. 总览指标
        val overview = buildOverview(
            activeCurrency = activeCurrency,
            currencyEntries = currencyEntries,
            activeEntries = activeEntries,
            soldEntries = soldEntries,
            subscriptionPressure = subscriptionPressure,
            timeRange = timeRange,
            windowBounds = windowBounds,
        )

        // 4. 分类占比（含 Top 3 明细）
        val categoryBreakdown = buildCategoryBreakdown(
            currencyEntries = currencyEntries,
            activeEntries = activeEntries,
            categoryNameMap = categoryNameMap,
            timeRange = timeRange,
            windowBounds = windowBounds,
        )

        // 5. 月度支出趋势（绝不使用 createdAt 冒充 purchaseAt）
        val (monthlyTrend, undatedPurchaseMinor) = buildMonthlyTrend(
            currencyEntries = currencyEntries,
            subscriptionMonthlyMinor = subscriptionPressure?.monthlyMinor ?: 0L,
            nowYearMonth = nowYearMonth,
            trendWindow = trendWindow,
        )

        // 6. 五维排行榜
        val rankings = buildRankings(
            currencyEntries = currencyEntries,
            activeEntries = activeEntries,
        )
        val availableRankingDimensions = RankingDimension.entries.filter { dim ->
            rankings[dim].orEmpty().isNotEmpty()
        }

        // 7. 购入渠道分布
        val channelBreakdown = buildChannelBreakdown(
            currencyEntries = currencyEntries,
            activeEntries = activeEntries,
            timeRange = timeRange,
            windowBounds = windowBounds,
        )

        return StatsDashboard(
            isCompletelyEmpty = isCompletelyEmpty,
            hasAnyPricedData = hasAnyPricedData,
            availableCurrencies = availableCurrencies,
            activeCurrency = activeCurrency,
            overview = overview,
            categoryBreakdown = categoryBreakdown,
            monthlyTrend = monthlyTrend,
            undatedPurchaseMinor = undatedPurchaseMinor,
            availableRankingDimensions = availableRankingDimensions,
            rankings = rankings,
            channelBreakdown = channelBreakdown,
            subscriptionPressure = subscriptionPressure,
        )
    }

    private fun buildOverview(
        activeCurrency: String,
        currencyEntries: List<ItemEntry>,
        activeEntries: List<ItemEntry>,
        soldEntries: List<ItemEntry>,
        subscriptionPressure: SubscriptionPressureSummary?,
        timeRange: StatsTimeRange,
        windowBounds: TimeWindowBounds?,
    ): StatsOverview {
        val activeItemsDailyMinor = activeEntries.sumOf { it.ledger.dailyCostMinor ?: 0L }
        val subscriptionDailyMinor = subscriptionPressure?.dailyMinor ?: 0L
        val combinedDailyMinor = activeItemsDailyMinor + subscriptionDailyMinor
        val activeExtraExpenseMinor = activeEntries.sumOf { it.ledger.extraExpenseMinor }

        val primaryNetMinor: Long
        val recoveredMinor: Long
        val targetSoldEntries: List<ItemEntry>

        if (timeRange == StatsTimeRange.ALL || windowBounds == null) {
            primaryNetMinor = activeEntries.sumOf { it.ledger.netCostMinor.coerceAtLeast(0L) }
            recoveredMinor = currencyEntries.sumOf { it.ledger.recoveredMinor }
            targetSoldEntries = soldEntries
        } else {
            var windowPurchase = 0L
            var windowExpenseEvents = 0L
            var windowSellEvents = 0L

            for (entry in currencyEntries) {
                val purchaseAt = entry.item.purchaseAt
                if (purchaseAt != null && windowBounds.contains(purchaseAt)) {
                    windowPurchase += entry.ledger.purchaseMinor
                }
                for (event in entry.events) {
                    val occurredAt = event.occurredAt ?: continue
                    if (!windowBounds.contains(occurredAt)) continue
                    val amount = event.amount.coerceAtLeast(0L)
                    when (event.type) {
                        ItemEventType.SELL -> windowSellEvents += amount
                        ItemEventType.BUY,
                        ItemEventType.MAINTENANCE,
                        ItemEventType.REPAIR,
                        ItemEventType.ACCESSORY,
                        -> windowExpenseEvents += amount
                    }
                }
            }

            primaryNetMinor = windowPurchase + windowExpenseEvents - windowSellEvents
            recoveredMinor = windowSellEvents
            targetSoldEntries = soldEntries.filter { entry ->
                entry.events.any { event ->
                    event.type == ItemEventType.SELL &&
                        event.occurredAt != null &&
                        windowBounds.contains(event.occurredAt)
                }
            }
        }

        val eligibleSold = targetSoldEntries.filter {
            (it.ledger.purchaseMinor + it.ledger.extraExpenseMinor) > 0L
        }
        val soldRecoveryRatePercent = if (eligibleSold.isNotEmpty()) {
            val totalCost = eligibleSold.sumOf { it.ledger.purchaseMinor + it.ledger.extraExpenseMinor }
            val totalRecovered = eligibleSold.sumOf { it.ledger.recoveredMinor }
            if (totalCost > 0L) {
                ((totalRecovered.toDouble() * 100.0) / totalCost.toDouble()).roundToInt()
            } else {
                null
            }
        } else {
            null
        }

        return StatsOverview(
            currency = activeCurrency,
            primaryNetMinor = primaryNetMinor,
            activeItemsDailyMinor = activeItemsDailyMinor,
            subscriptionDailyMinor = subscriptionDailyMinor,
            combinedDailyMinor = combinedDailyMinor,
            recoveredMinor = recoveredMinor,
            soldRecoveryRatePercent = soldRecoveryRatePercent,
            activeExtraExpenseMinor = activeExtraExpenseMinor,
        )
    }

    private fun buildCategoryBreakdown(
        currencyEntries: List<ItemEntry>,
        activeEntries: List<ItemEntry>,
        categoryNameMap: Map<Int, String>,
        timeRange: StatsTimeRange,
        windowBounds: TimeWindowBounds?,
    ): List<CategoryStatRow> {
        val weightedItems: List<Pair<ItemEntry, Long>> =
            if (timeRange == StatsTimeRange.ALL || windowBounds == null) {
                activeEntries.mapNotNull { entry ->
                    val amount = entry.ledger.netCostMinor
                    if (amount > 0L) entry to amount else null
                }
            } else {
                currencyEntries.mapNotNull { entry ->
                    var amount = 0L
                    val purchaseAt = entry.item.purchaseAt
                    if (purchaseAt != null && windowBounds.contains(purchaseAt)) {
                        amount += entry.ledger.purchaseMinor
                    }
                    for (event in entry.events) {
                        if (event.type == ItemEventType.SELL) continue
                        val occurredAt = event.occurredAt ?: continue
                        if (windowBounds.contains(occurredAt)) {
                            amount += event.amount.coerceAtLeast(0L)
                        }
                    }
                    if (amount > 0L) entry to amount else null
                }
            }

        if (weightedItems.isEmpty()) return emptyList()

        val grouped = weightedItems.groupBy { it.first.item.categoryId }
        val totalAmount = weightedItems.sumOf { it.second }
        if (totalAmount <= 0L) return emptyList()

        return grouped.entries
            .map { (categoryId, group) ->
                val amountMinor = group.sumOf { it.second }
                val categoryName = when {
                    categoryId == null -> LABEL_UNCATEGORIZED
                    else -> categoryNameMap[categoryId] ?: LABEL_UNKNOWN_CATEGORY
                }
                val topItems = group
                    .sortedWith(
                        compareByDescending<Pair<ItemEntry, Long>> { it.second }
                            .thenByDescending { it.first.ledger.netCostMinor }
                            .thenBy { it.first.item.name },
                    )
                    .take(CATEGORY_TOP_ITEMS_LIMIT)
                    .map { it.first.toRankedRow() }

                CategoryStatRow(
                    categoryId = categoryId,
                    categoryName = categoryName,
                    amountMinor = amountMinor,
                    shareFraction = (amountMinor.toDouble() / totalAmount.toDouble())
                        .toFloat()
                        .coerceIn(0f, 1f),
                    topItems = topItems,
                )
            }
            .sortedWith(
                compareByDescending<CategoryStatRow> { it.amountMinor }
                    .thenBy { it.categoryId == null }
                    .thenBy { it.categoryName },
            )
    }

    private fun buildMonthlyTrend(
        currencyEntries: List<ItemEntry>,
        subscriptionMonthlyMinor: Long,
        nowYearMonth: YearMonth,
        trendWindow: TrendWindowMonths,
    ): Pair<List<MonthlyCashflowBucket>, Long> {
        val monthCount = trendWindow.count
        val startYearMonth = nowYearMonth.plusMonths(-(monthCount - 1))
        val buckets = ArrayList<MutableBucket>(monthCount)
        val bucketIndex = HashMap<YearMonth, Int>(monthCount * 2)

        for (i in 0 until monthCount) {
            val ym = startYearMonth.plusMonths(i)
            bucketIndex[ym] = i
            buckets.add(MutableBucket(year = ym.year, month = ym.month))
        }

        var undatedPurchaseMinor = 0L

        for (entry in currencyEntries) {
            val purchaseMinor = entry.ledger.purchaseMinor
            val purchaseAt = entry.item.purchaseAt
            if (purchaseAt == null) {
                if (purchaseMinor > 0L) {
                    undatedPurchaseMinor += purchaseMinor
                }
            } else if (purchaseMinor > 0L) {
                val ym = epochMsToUtcPlus8YearMonth(purchaseAt)
                bucketIndex[ym]?.let { idx ->
                    buckets[idx].purchaseMinor += purchaseMinor
                }
            }

            for (event in entry.events) {
                val occurredAt = event.occurredAt ?: continue
                val amount = event.amount.coerceAtLeast(0L)
                if (amount <= 0L) continue
                val ym = epochMsToUtcPlus8YearMonth(occurredAt)
                val idx = bucketIndex[ym] ?: continue
                when (event.type) {
                    ItemEventType.BUY -> buckets[idx].purchaseMinor += amount
                    ItemEventType.ACCESSORY,
                    ItemEventType.MAINTENANCE,
                    ItemEventType.REPAIR,
                    -> buckets[idx].maintenanceMinor += amount
                    ItemEventType.SELL -> Unit
                }
            }
        }

        val result = buckets.map { b ->
            MonthlyCashflowBucket(
                year = b.year,
                month = b.month,
                purchaseMinor = b.purchaseMinor,
                maintenanceMinor = b.maintenanceMinor,
                subscriptionMonthlyMinor = subscriptionMonthlyMinor,
            )
        }
        return result to undatedPurchaseMinor
    }

    private fun buildRankings(
        currencyEntries: List<ItemEntry>,
        activeEntries: List<ItemEntry>,
    ): Map<RankingDimension, List<RankedItemRow>> {
        val dailyEligible = activeEntries.filter { entry ->
            entry.ledger.dailyCostMinor != null &&
                (entry.ledger.purchaseMinor + entry.ledger.extraExpenseMinor) > 0L
        }

        val dailyAsc = dailyEligible
            .sortedWith(
                compareBy<ItemEntry> { it.ledger.dailyCostMinor!! }
                    .thenByDescending { it.ledger.holdingDays ?: 0 }
                    .thenBy { it.item.name },
            )
            .take(RANKING_LIMIT)
            .map { it.toRankedRow() }

        val dailyDesc = dailyEligible
            .sortedWith(
                compareByDescending<ItemEntry> { it.ledger.dailyCostMinor!! }
                    .thenByDescending { it.ledger.netCostMinor }
                    .thenBy { it.item.name },
            )
            .take(RANKING_LIMIT)
            .map { it.toRankedRow() }

        val netDesc = activeEntries
            .filter { it.ledger.netCostMinor > 0L }
            .sortedWith(
                compareByDescending<ItemEntry> { it.ledger.netCostMinor }
                    .thenBy { it.item.name },
            )
            .take(RANKING_LIMIT)
            .map { it.toRankedRow() }

        val holdingDesc = activeEntries
            .filter { it.ledger.holdingDays != null }
            .sortedWith(
                compareByDescending<ItemEntry> { it.ledger.holdingDays!! }
                    .thenBy { it.ledger.isStartEstimated }
                    .thenBy { it.item.name },
            )
            .take(RANKING_LIMIT)
            .map { it.toRankedRow() }

        val maintenanceDesc = currencyEntries
            .filter { it.ledger.extraExpenseMinor > 0L }
            .sortedWith(
                compareByDescending<ItemEntry> { it.ledger.extraExpenseMinor }
                    .thenByDescending { it.ledger.netCostMinor }
                    .thenBy { it.item.name },
            )
            .take(RANKING_LIMIT)
            .map { it.toRankedRow() }

        return mapOf(
            RankingDimension.DAILY_COST_ASC to dailyAsc,
            RankingDimension.DAILY_COST_DESC to dailyDesc,
            RankingDimension.NET_COST_DESC to netDesc,
            RankingDimension.HOLDING_DAYS_DESC to holdingDesc,
            RankingDimension.MAINTENANCE_DESC to maintenanceDesc,
        )
    }

    private fun buildChannelBreakdown(
        currencyEntries: List<ItemEntry>,
        activeEntries: List<ItemEntry>,
        timeRange: StatsTimeRange,
        windowBounds: TimeWindowBounds?,
    ): List<ChannelStatRow> {
        val candidates: List<Pair<String, Long>> =
            if (timeRange == StatsTimeRange.ALL || windowBounds == null) {
                activeEntries.mapNotNull { entry ->
                    val channel = entry.item.channel?.trim().orEmpty()
                    val amount = entry.ledger.netCostMinor
                    if (channel.isNotEmpty() && amount > 0L) channel to amount else null
                }
            } else {
                currencyEntries.mapNotNull { entry ->
                    val channel = entry.item.channel?.trim().orEmpty()
                    val purchaseAt = entry.item.purchaseAt
                    val amount = entry.ledger.purchaseMinor
                    if (channel.isNotEmpty() &&
                        purchaseAt != null &&
                        windowBounds.contains(purchaseAt) &&
                        amount > 0L
                    ) {
                        channel to amount
                    } else {
                        null
                    }
                }
            }

        if (candidates.isEmpty()) return emptyList()

        val accumulators = LinkedHashMap<String, ChannelAccumulator>()
        for ((rawName, amount) in candidates) {
            val key = rawName.lowercase()
            val acc = accumulators.getOrPut(key) { ChannelAccumulator() }
            acc.amountMinor += amount
            acc.nameCounts[rawName] = (acc.nameCounts[rawName] ?: 0) + 1
        }

        val merged = accumulators.values
            .map { acc ->
                val displayName = acc.nameCounts.entries
                    .maxByOrNull { it.value }
                    ?.key
                    .orEmpty()
                displayName to acc.amountMinor
            }
            .sortedWith(
                compareByDescending<Pair<String, Long>> { it.second }
                    .thenBy { it.first },
            )

        val finalPairs: List<Pair<String, Long>> = if (merged.size <= CHANNEL_TOP_LIMIT) {
            merged
        } else {
            val top = merged.take(CHANNEL_TOP_LIMIT).toMutableList()
            val restAmount = merged.drop(CHANNEL_TOP_LIMIT).sumOf { it.second }
            val existingOtherIndex = top.indexOfFirst { it.first == LABEL_OTHER_CHANNEL }
            if (existingOtherIndex >= 0) {
                val existing = top[existingOtherIndex]
                top[existingOtherIndex] = existing.first to (existing.second + restAmount)
                top
            } else {
                top.add(LABEL_OTHER_CHANNEL to restAmount)
                top
            }
        }

        val totalAmount = finalPairs.sumOf { it.second }
        val maxAmount = finalPairs.maxOfOrNull { it.second } ?: 0L
        if (totalAmount <= 0L || maxAmount <= 0L) return emptyList()

        return finalPairs.map { (name, amount) ->
            ChannelStatRow(
                channelName = name,
                amountMinor = amount,
                shareFraction = (amount.toDouble() / totalAmount.toDouble())
                    .toFloat()
                    .coerceIn(0f, 1f),
                barProgress = (amount.toDouble() / maxAmount.toDouble())
                    .toFloat()
                    .coerceIn(0f, 1f),
            )
        }
    }

    private fun buildSubscriptionPressure(
        subscriptions: List<Subscription>,
        activeCurrency: String,
    ): SubscriptionPressureSummary? {
        val currencySubs = subscriptions.filter {
            it.priceMinor > 0L && normalizeCurrency(it.currency) == activeCurrency
        }
        if (currencySubs.isEmpty()) return null

        val ranked = currencySubs
            .map { sub ->
                val annualMinor = sub.priceMinor * 12L / sub.cycleMonths.coerceAtLeast(1)
                sub to annualMinor
            }
            .sortedWith(
                compareByDescending<Pair<Subscription, Long>> { it.second }
                    .thenBy { it.first.name },
            )

        val totalAnnualMinor = ranked.sumOf { it.second }
        val monthlyMinor = totalAnnualMinor / 12L
        val dailyMinor = totalAnnualMinor / 365L

        val top = ranked.take(SUBSCRIPTION_TOP_LIMIT)
        val maxAnnual = top.firstOrNull()?.second?.coerceAtLeast(1L) ?: 1L
        val topRows = top.map { (sub, annual) ->
            SubscriptionRankRow(
                uuid = sub.uuid,
                name = sub.name,
                annualMinor = annual,
                barProgress = (annual.toDouble() / maxAnnual.toDouble())
                    .toFloat()
                    .coerceIn(0f, 1f),
            )
        }

        return SubscriptionPressureSummary(
            monthlyMinor = monthlyMinor,
            annualMinor = totalAnnualMinor,
            dailyMinor = dailyMinor,
            topSubscriptions = topRows,
        )
    }

    private fun buildCategoryNameMap(categories: List<Category>): Map<Int, String> {
        val result = HashMap<Int, String>()
        // 先放入软删的作为兜底，再用活跃分类覆盖
        for (c in categories) {
            if (c.deletedAt != null) {
                c.uuid.toIntOrNull()?.let { id -> result[id] = c.name }
            }
        }
        for (c in categories) {
            if (c.deletedAt == null) {
                c.uuid.toIntOrNull()?.let { id -> result[id] = c.name }
            }
        }
        return result
    }

    private fun normalizeCurrency(raw: String?): String =
        if (raw?.trim()?.equals("USD", ignoreCase = true) == true) "USD" else "CNY"

    private fun computeWindowBounds(
        timeRange: StatsTimeRange,
        nowYearMonth: YearMonth,
    ): TimeWindowBounds? = when (timeRange) {
        StatsTimeRange.ALL -> null
        StatsTimeRange.THIS_YEAR -> {
            val startMs = utcPlus8StartOfMonthEpochMs(nowYearMonth.year, 1)
            val endExclusiveMs = utcPlus8StartOfMonthEpochMs(
                nowYearMonth.plusMonths(1).year,
                nowYearMonth.plusMonths(1).month,
            )
            TimeWindowBounds(startInclusiveMs = startMs, endExclusiveMs = endExclusiveMs)
        }
        StatsTimeRange.LAST_12_MONTHS -> {
            val startYm = nowYearMonth.plusMonths(-11)
            val endYm = nowYearMonth.plusMonths(1)
            TimeWindowBounds(
                startInclusiveMs = utcPlus8StartOfMonthEpochMs(startYm.year, startYm.month),
                endExclusiveMs = utcPlus8StartOfMonthEpochMs(endYm.year, endYm.month),
            )
        }
    }

    private data class ItemEntry(
        val item: Item,
        val currency: String,
        val events: List<ItemEvent>,
        val ledger: ItemLedgerSummary,
    ) {
        fun toRankedRow(): RankedItemRow = RankedItemRow(
            itemUuid = item.uuid,
            name = item.name,
            categoryId = item.categoryId,
            coverImageHash = item.coverImageHash,
            netCostMinor = ledger.netCostMinor,
            dailyCostMinor = ledger.dailyCostMinor,
            holdingDays = ledger.holdingDays,
            isHoldingEstimated = ledger.isStartEstimated,
            extraExpenseMinor = ledger.extraExpenseMinor,
        )
    }

    private data class TimeWindowBounds(
        val startInclusiveMs: Long,
        val endExclusiveMs: Long,
    ) {
        fun contains(epochMs: Long): Boolean =
            epochMs >= startInclusiveMs && epochMs < endExclusiveMs
    }

    private class MutableBucket(
        val year: Int,
        val month: Int,
        var purchaseMinor: Long = 0L,
        var maintenanceMinor: Long = 0L,
    )

    private class ChannelAccumulator(
        var amountMinor: Long = 0L,
        val nameCounts: LinkedHashMap<String, Int> = LinkedHashMap(),
    )

    private data class YearMonth(val year: Int, val month: Int) {
        fun plusMonths(delta: Int): YearMonth {
            val zeroBased = year * 12 + (month - 1) + delta
            val targetYear = zeroBased.floorDiv(12)
            val targetMonth = zeroBased.mod(12) + 1
            return YearMonth(targetYear, targetMonth)
        }
    }

    /**
     * 按东八区（UTC+8）将 epochMs 转换为日历 (year, month)。
     * 使用 Howard Hinnant 的公历算法，纯整数运算，无平台时区依赖。
     */
    private fun epochMsToUtcPlus8YearMonth(epochMs: Long): YearMonth {
        val epochDays = (epochMs + UTC_PLUS_8_OFFSET_MS).floorDiv(MS_PER_DAY)
        val z = epochDays + 719_468L
        val era = if (z >= 0L) z / 146_097L else (z - 146_096L) / 146_097L
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
        val y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val m = mp + if (mp < 10L) 3L else -9L
        val year = (y + if (m <= 2L) 1L else 0L).toInt()
        return YearMonth(year = year, month = m.toInt())
    }

    /**
     * 东八区（UTC+8）指定年月 1 日 00:00:00.000 对应的 epochMs。
     */
    private fun utcPlus8StartOfMonthEpochMs(year: Int, month: Int): Long {
        val y = year.toLong() - if (month <= 2) 1L else 0L
        val era = if (y >= 0L) y / 400L else (y - 399L) / 400L
        val yoe = y - era * 400L
        val m = month.toLong()
        val doy = (153L * (m + if (m > 2L) -3L else 9L) + 2L) / 5L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        val epochDays = era * 146_097L + doe - 719_468L
        return epochDays * MS_PER_DAY - UTC_PLUS_8_OFFSET_MS
    }
}

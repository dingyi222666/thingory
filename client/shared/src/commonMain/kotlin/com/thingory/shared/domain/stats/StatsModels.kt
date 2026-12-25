package com.thingory.shared.domain.stats

enum class StatsTimeRange { ALL, THIS_YEAR, LAST_12_MONTHS }

enum class TrendWindowMonths(val count: Int) { SIX(6), TWELVE(12) }

enum class RankingDimension {
    DAILY_COST_ASC,     // 真香榜（在役日均最低）
    DAILY_COST_DESC,    // 刺客榜（在役日均最高）
    NET_COST_DESC,      // 投入最高（在役净投入最高）
    HOLDING_DAYS_DESC,  // 持有最久（在役天数最长）
    MAINTENANCE_DESC,   // 养护最多（附加支出 > 0）
}

data class StatsOverview(
    val currency: String,
    /** ALL 为「在役总净投入」；THIS_YEAR / LAST_12_MONTHS 为「期间净支出」 */
    val primaryNetMinor: Long,
    /** 在役物品日均总成本（分/天） */
    val activeItemsDailyMinor: Long,
    /** 有效订阅折算日均成本（分/天，annualMinor / 365） */
    val subscriptionDailyMinor: Long,
    /** 综合日均成本 = activeItemsDailyMinor + subscriptionDailyMinor */
    val combinedDailyMinor: Long,
    /** 期间（或累计）出二手回血总额 */
    val recoveredMinor: Long,
    /** 已出手且有购入成本物品的综合回血率（百分比整数，无有效分母时为 null） */
    val soldRecoveryRatePercent: Int?,
    /** 在役附加养护总支出（当无订阅时作为替补指标） */
    val activeExtraExpenseMinor: Long,
)

data class CategoryStatRow(
    val categoryId: Int?,           // null = 未分类
    val categoryName: String,
    val amountMinor: Long,
    val shareFraction: Float,       // 0f..1f
    val topItems: List<RankedItemRow>, // Top 3 明细供点击就地展开
)

data class MonthlyCashflowBucket(
    val year: Int,
    val month: Int,                 // 1..12
    val purchaseMinor: Long,        // 明确有 purchaseAt 的物品购入 + BUY 事件
    val maintenanceMinor: Long,     // ACCESSORY + MAINTENANCE + REPAIR（有 occurredAt）
    val subscriptionMonthlyMinor: Long, // 订阅月均底噪
) {
    fun totalMinor(includeSubscription: Boolean): Long =
        purchaseMinor + maintenanceMinor + if (includeSubscription) subscriptionMonthlyMinor else 0L
}

data class RankedItemRow(
    val itemUuid: String,
    val name: String,
    val categoryId: Int?,
    val coverImageHash: String?,
    val netCostMinor: Long,
    val dailyCostMinor: Long?,
    val holdingDays: Int?,
    val isHoldingEstimated: Boolean,
    val extraExpenseMinor: Long,
)

data class ChannelStatRow(
    val channelName: String,
    val amountMinor: Long,
    val shareFraction: Float,
    val barProgress: Float,
)

data class SubscriptionPressureSummary(
    val monthlyMinor: Long,
    val annualMinor: Long,
    val dailyMinor: Long,
    val topSubscriptions: List<SubscriptionRankRow>,
)

data class SubscriptionRankRow(
    val uuid: String,
    val name: String,
    val annualMinor: Long,
    val barProgress: Float,
)

data class StatsDashboard(
    val isCompletelyEmpty: Boolean,
    val hasAnyPricedData: Boolean,
    val availableCurrencies: List<String>,
    val activeCurrency: String,
    val overview: StatsOverview,
    val categoryBreakdown: List<CategoryStatRow>,
    val monthlyTrend: List<MonthlyCashflowBucket>,
    val undatedPurchaseMinor: Long,
    val availableRankingDimensions: List<RankingDimension>,
    val rankings: Map<RankingDimension, List<RankedItemRow>>,
    val channelBreakdown: List<ChannelStatRow>,
    val subscriptionPressure: SubscriptionPressureSummary?,
)

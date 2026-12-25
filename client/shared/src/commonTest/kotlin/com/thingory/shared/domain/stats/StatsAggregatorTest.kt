package com.thingory.shared.domain.stats

import com.thingory.shared.domain.Category
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ItemEvent
import com.thingory.shared.domain.ItemEventType
import com.thingory.shared.domain.Subscription
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class StatsAggregatorTest {

    // 2026-06-15 12:00:00 +08:00 (2026-06-15T04:00:00Z)
    private val nowMs: Long = Instant.parse("2026-06-15T04:00:00Z").toEpochMilliseconds()

    private fun ms(isoUtc: String): Long = Instant.parse(isoUtc).toEpochMilliseconds()

    @Test
    fun emptyAndUnpricedThreeLevelEmptyStates() {
        val empty = StatsAggregator.aggregate(
            items = emptyList(),
            events = emptyList(),
            subscriptions = emptyList(),
            categories = emptyList(),
            selectedCurrency = null,
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )
        assertTrue(empty.isCompletelyEmpty)
        assertFalse(empty.hasAnyPricedData)
        assertEquals(emptyList(), empty.availableCurrencies)
        assertEquals("CNY", empty.activeCurrency)
        assertEquals(0L, empty.overview.primaryNetMinor)
        assertNull(empty.overview.soldRecoveryRatePercent)
        assertNull(empty.subscriptionPressure)
        assertEquals(emptyList(), empty.availableRankingDimensions)
        assertEquals(6, empty.monthlyTrend.size)

        // 有物品但全部未定价：隐藏金额维度，仅保留持有最久榜，且真实日期同天数优先于估算
        val unpricedItems = listOf(
            Item(
                uuid = "u-est",
                name = "估算物品",
                purchasePrice = null,
                currency = null,
                purchaseAt = null,
                createdAt = "2026-06-05T04:00:00Z", // 11 天（估算）
            ),
            Item(
                uuid = "u-real",
                name = "真实日期物品",
                purchasePrice = null,
                currency = null,
                purchaseAt = ms("2026-06-05T04:00:00Z"), // 11 天（真实）
                createdAt = "2026-06-10T04:00:00Z",
            ),
        )
        val unpriced = StatsAggregator.aggregate(
            items = unpricedItems,
            events = emptyList(),
            subscriptions = emptyList(),
            categories = emptyList(),
            selectedCurrency = null,
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )
        assertFalse(unpriced.isCompletelyEmpty)
        assertFalse(unpriced.hasAnyPricedData)
        assertEquals(emptyList(), unpriced.categoryBreakdown)
        assertEquals(listOf(RankingDimension.HOLDING_DAYS_DESC), unpriced.availableRankingDimensions)
        val holdingRows = unpriced.rankings[RankingDimension.HOLDING_DAYS_DESC].orEmpty()
        assertEquals(listOf("u-real", "u-est"), holdingRows.map { it.itemUuid })
        assertFalse(holdingRows[0].isHoldingEstimated)
        assertTrue(holdingRows[1].isHoldingEstimated)
    }

    @Test
    fun multiCurrencyStrictIsolation() {
        val items = listOf(
            Item(
                uuid = "cny-1",
                name = "耳机",
                purchasePrice = 100_00L,
                currency = null, // null 归 CNY
                purchaseAt = ms("2026-06-06T04:00:00Z"), // 10 天 -> 日均 1000
                channel = "京东",
            ),
            Item(
                uuid = "usd-1",
                name = "Mac Mini",
                purchasePrice = 599_00L,
                currency = "USD",
                purchaseAt = ms("2026-06-06T04:00:00Z"), // 10 天 -> 日均 5990
                channel = "Apple US",
            ),
        )
        val subs = listOf(
            Subscription(
                uuid = "sub-usd",
                name = "ChatGPT Plus",
                priceMinor = 20_00L,
                currency = "USD",
                cycleMonths = 1,
                nextChargeAt = null,
            ),
        )

        // 默认选 CNY
        val cnyDash = StatsAggregator.aggregate(
            items = items,
            events = emptyList(),
            subscriptions = subs,
            categories = emptyList(),
            selectedCurrency = null,
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )
        assertEquals(listOf("CNY", "USD"), cnyDash.availableCurrencies)
        assertEquals("CNY", cnyDash.activeCurrency)
        assertEquals(100_00L, cnyDash.overview.primaryNetMinor)
        assertEquals(10_00L, cnyDash.overview.activeItemsDailyMinor)
        assertEquals(0L, cnyDash.overview.subscriptionDailyMinor)
        assertNull(cnyDash.subscriptionPressure)
        assertEquals(listOf("京东"), cnyDash.channelBreakdown.map { it.channelName })

        // 切到 USD
        val usdDash = StatsAggregator.aggregate(
            items = items,
            events = emptyList(),
            subscriptions = subs,
            categories = emptyList(),
            selectedCurrency = "USD",
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )
        assertEquals("USD", usdDash.activeCurrency)
        assertEquals(599_00L, usdDash.overview.primaryNetMinor)
        assertEquals(59_90L, usdDash.overview.activeItemsDailyMinor)
        val usdSub = assertNotNull(usdDash.subscriptionPressure)
        assertEquals(240_00L, usdSub.annualMinor)
        assertEquals(20_00L, usdSub.monthlyMinor)
        assertEquals(240_00L / 365L, usdSub.dailyMinor)
        assertEquals(59_90L + 240_00L / 365L, usdDash.overview.combinedDailyMinor)
        assertEquals(listOf("Apple US"), usdDash.channelBreakdown.map { it.channelName })

        // 仅 USD 数据时，即使 selectedCurrency = "CNY" 也回退到唯一可用币种 USD
        val usdOnly = StatsAggregator.aggregate(
            items = listOf(items[1]),
            events = emptyList(),
            subscriptions = emptyList(),
            categories = emptyList(),
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )
        assertEquals(listOf("USD"), usdOnly.availableCurrencies)
        assertEquals("USD", usdOnly.activeCurrency)
    }

    @Test
    fun activeVsSoldIsolationAndRecoveryRate() {
        val activeItem = Item(
            uuid = "active-1",
            name = "相机",
            categoryId = 1,
            purchasePrice = 10_000_00L,
            currency = "CNY",
            purchaseAt = ms("2026-06-06T04:00:00Z"), // 10 天
        )
        val soldItem = Item(
            uuid = "sold-1",
            name = "旧手机",
            categoryId = 2,
            purchasePrice = 5_000_00L,
            currency = "CNY",
            purchaseAt = ms("2025-01-01T04:00:00Z"),
        )
        val zeroCostSold = Item(
            uuid = "sold-zero",
            name = "赠品转卖",
            categoryId = 2,
            purchasePrice = null,
            currency = "CNY",
            purchaseAt = ms("2025-02-01T04:00:00Z"),
        )
        val events = listOf(
            // 旧手机换电池 200，卖出回血 3328 -> 3328 / 5200 = 64%
            ItemEvent("e1", "sold-1", ItemEventType.REPAIR, 200_00L, ms("2025-08-01T04:00:00Z")),
            ItemEvent("e2", "sold-1", ItemEventType.SELL, 3_328_00L, ms("2026-03-01T04:00:00Z")),
            // 赠品卖出 100（分母为 0，不纳入回血率分母但计入回血总额）
            ItemEvent("e3", "sold-zero", ItemEventType.SELL, 100_00L, ms("2026-04-01T04:00:00Z")),
            // 相机买镜头滤镜 500
            ItemEvent("e4", "active-1", ItemEventType.ACCESSORY, 500_00L, ms("2026-06-10T04:00:00Z")),
        )

        val dash = StatsAggregator.aggregate(
            items = listOf(activeItem, soldItem, zeroCostSold),
            events = events,
            subscriptions = emptyList(),
            categories = listOf(Category("1", "数码"), Category("2", "手机")),
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )

        // 在役净投入仅含相机：10000 + 500 = 10500
        assertEquals(10_500_00L, dash.overview.primaryNetMinor)
        assertEquals(1_050_00L, dash.overview.activeItemsDailyMinor)
        assertEquals(500_00L, dash.overview.activeExtraExpenseMinor)
        // 回血总额 = 3328 + 100 = 3428
        assertEquals(3_428_00L, dash.overview.recoveredMinor)
        // 回血率仅针对 (purchase + extra) > 0 的已出手物品：3328 / 5200 = 64%
        assertEquals(64, dash.overview.soldRecoveryRatePercent)

        // 分类占比仅含在役物品
        assertEquals(listOf(1), dash.categoryBreakdown.map { it.categoryId })
        // 真香/刺客/投入/持有榜剔除已出手
        assertEquals(listOf("active-1"), dash.rankings[RankingDimension.DAILY_COST_ASC]?.map { it.itemUuid })
        assertEquals(listOf("active-1"), dash.rankings[RankingDimension.NET_COST_DESC]?.map { it.itemUuid })
        assertEquals(listOf("active-1"), dash.rankings[RankingDimension.HOLDING_DAYS_DESC]?.map { it.itemUuid })
        // 养护榜保留当前币种所有 extraExpenseMinor > 0 的物品（含已出手）
        assertEquals(listOf("active-1", "sold-1"), dash.rankings[RankingDimension.MAINTENANCE_DESC]?.map { it.itemUuid })
    }

    @Test
    fun timeWindowSlicingRespectsUtcPlus8CalendarBoundaries() {
        val items = listOf(
            // UTC+8: 2025-12-31 23:59:59 -> 不属于 2026 今年，但属于近 12 个月（2025-07..2026-06）
            Item(
                uuid = "last-year-end",
                name = "跨年前一秒",
                categoryId = 1,
                purchasePrice = 1_000_00L,
                currency = "CNY",
                purchaseAt = ms("2025-12-31T15:59:59Z"),
            ),
            // UTC+8: 2026-01-01 00:00:00 -> 属于 2026 今年
            Item(
                uuid = "this-year-start",
                name = "元旦零点",
                categoryId = 2,
                purchasePrice = 2_000_00L,
                currency = "CNY",
                purchaseAt = ms("2025-12-31T16:00:00Z"),
            ),
            // UTC+8: 2025-06-30 23:59:59 -> 不属于近 12 个月（窗口起点 2025-07-01 00:00:00+08:00）
            Item(
                uuid = "older-than-12m",
                name = "超过一年",
                categoryId = 1,
                purchasePrice = 4_000_00L,
                currency = "CNY",
                purchaseAt = ms("2025-06-30T15:59:59Z"),
            ),
        )
        val events = listOf(
            // 今年发生的保养支出 300
            ItemEvent("e-maint", "older-than-12m", ItemEventType.MAINTENANCE, 300_00L, ms("2026-02-10T04:00:00Z")),
            // 今年发生的卖出回血 500
            ItemEvent("e-sell", "older-than-12m", ItemEventType.SELL, 500_00L, ms("2026-03-10T04:00:00Z")),
            // 去年的卖出回血 200（今年窗口不计入，近12个月窗口计入）
            ItemEvent("e-sell-old", "last-year-end", ItemEventType.SELL, 200_00L, ms("2025-12-31T15:59:59Z")),
        )
        val categories = listOf(Category("1", "数码"), Category("2", "家居"))

        val thisYear = StatsAggregator.aggregate(
            items = items,
            events = events,
            subscriptions = emptyList(),
            categories = categories,
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.THIS_YEAR,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )
        // 今年净支出 = 2000 (元旦购入) + 300 (保养) - 500 (今年回血) = 1800
        assertEquals(1_800_00L, thisYear.overview.primaryNetMinor)
        assertEquals(500_00L, thisYear.overview.recoveredMinor)
        // 今年分类占比 = 分类2(2000) + 分类1(300)
        assertEquals(listOf(2, 1), thisYear.categoryBreakdown.map { it.categoryId })
        assertEquals(2_000_00L, thisYear.categoryBreakdown[0].amountMinor)
        assertEquals(300_00L, thisYear.categoryBreakdown[1].amountMinor)

        val last12 = StatsAggregator.aggregate(
            items = items,
            events = events,
            subscriptions = emptyList(),
            categories = categories,
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.LAST_12_MONTHS,
            trendWindow = TrendWindowMonths.TWELVE,
            nowEpochMs = nowMs,
        )
        // 近12月净支出 = 1000 + 2000 + 300 - 500 - 200 = 2600
        assertEquals(2_600_00L, last12.overview.primaryNetMinor)
        assertEquals(700_00L, last12.overview.recoveredMinor)
    }

    @Test
    fun monthlyTrendNeverUsesCreatedAtAndTracksUndatedPurchases() {
        val items = listOf(
            // 无 purchaseAt 但有 createdAt：严禁落入月桶，必须累加进 undatedPurchaseMinor
            Item(
                uuid = "undated",
                name = "未填日期大件",
                purchasePrice = 9_999_00L,
                currency = "CNY",
                purchaseAt = null,
                createdAt = "2026-06-10T04:00:00Z",
            ),
            // 明确有 purchaseAt 在 2026-05
            Item(
                uuid = "dated",
                name = "键盘",
                purchasePrice = 800_00L,
                currency = "CNY",
                purchaseAt = ms("2026-05-15T04:00:00Z"),
            ),
        )
        val events = listOf(
            ItemEvent("e-buy", "dated", ItemEventType.BUY, 100_00L, ms("2026-05-20T04:00:00Z")),
            ItemEvent("e-acc", "dated", ItemEventType.ACCESSORY, 150_00L, ms("2026-06-01T04:00:00Z")),
            ItemEvent("e-rep", "dated", ItemEventType.REPAIR, 50_00L, ms("2026-06-02T04:00:00Z")),
            // occurredAt == null 的事件不进入任何月桶
            ItemEvent("e-null", "dated", ItemEventType.MAINTENANCE, 500_00L, null),
        )
        val subs = listOf(
            Subscription("s1", "iCloud", 68_00L, "CNY", 1, null),
        )

        val dash = StatsAggregator.aggregate(
            items = items,
            events = events,
            subscriptions = subs,
            categories = emptyList(),
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )

        assertEquals(9_999_00L, dash.undatedPurchaseMinor)
        assertEquals(
            listOf(2026 to 1, 2026 to 2, 2026 to 3, 2026 to 4, 2026 to 5, 2026 to 6),
            dash.monthlyTrend.map { it.year to it.month },
        )

        val mayBucket = dash.monthlyTrend[4]
        assertEquals(900_00L, mayBucket.purchaseMinor) // 800 + 100 BUY
        assertEquals(0L, mayBucket.maintenanceMinor)
        assertEquals(68_00L, mayBucket.subscriptionMonthlyMinor)
        assertEquals(900_00L, mayBucket.totalMinor(includeSubscription = false))
        assertEquals(968_00L, mayBucket.totalMinor(includeSubscription = true))

        val junBucket = dash.monthlyTrend[5]
        assertEquals(0L, junBucket.purchaseMinor) // undated 绝未进入 6 月
        assertEquals(200_00L, junBucket.maintenanceMinor) // 150 + 50, 不含 e-null
        assertEquals(268_00L, junBucket.totalMinor(includeSubscription = true))

        // 验证跨年 12 个月窗口序列（2025-07 .. 2026-06）
        val dash12 = StatsAggregator.aggregate(
            items = items,
            events = events,
            subscriptions = emptyList(),
            categories = emptyList(),
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.TWELVE,
            nowEpochMs = nowMs,
        )
        assertEquals(12, dash12.monthlyTrend.size)
        assertEquals(2025 to 7, dash12.monthlyTrend.first().year to dash12.monthlyTrend.first().month)
        assertEquals(2026 to 6, dash12.monthlyTrend.last().year to dash12.monthlyTrend.last().month)
    }

    @Test
    fun rankingsOrderingTop10CapAndDynamicMaintenanceVisibility() {
        // 12 件在役物品，验证每榜最多 10 名 & 排序口径 & 无养护事件时隐藏 MAINTENANCE_DESC
        val items = (1..12).map { i ->
            Item(
                uuid = "item-$i",
                name = "物品-$i",
                purchasePrice = (i * 100_00L),
                currency = "CNY",
                // 第 i 件持有 (13 - i) 天，日均差异清晰
                purchaseAt = nowMs - (12 - i).toLong() * 86_400_000L,
            )
        }

        val dash = StatsAggregator.aggregate(
            items = items,
            events = emptyList(),
            subscriptions = emptyList(),
            categories = emptyList(),
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )

        assertFalse(RankingDimension.MAINTENANCE_DESC in dash.availableRankingDimensions)
        assertEquals(
            listOf(
                RankingDimension.DAILY_COST_ASC,
                RankingDimension.DAILY_COST_DESC,
                RankingDimension.NET_COST_DESC,
                RankingDimension.HOLDING_DAYS_DESC,
            ),
            dash.availableRankingDimensions,
        )
        assertEquals(10, dash.rankings[RankingDimension.DAILY_COST_ASC]?.size)
        assertEquals(10, dash.rankings[RankingDimension.DAILY_COST_DESC]?.size)
        assertEquals(10, dash.rankings[RankingDimension.NET_COST_DESC]?.size)
        assertEquals(10, dash.rankings[RankingDimension.HOLDING_DAYS_DESC]?.size)

        // item-1: 100元 / 12天 -> 日均最低（真香榜第 1）& 持有最久第 1
        assertEquals("item-1", dash.rankings[RankingDimension.DAILY_COST_ASC]?.first()?.itemUuid)
        assertEquals("item-1", dash.rankings[RankingDimension.HOLDING_DAYS_DESC]?.first()?.itemUuid)
        // item-12: 1200元 / 1天 -> 日均最高（刺客榜第 1）& 投入最高第 1
        assertEquals("item-12", dash.rankings[RankingDimension.DAILY_COST_DESC]?.first()?.itemUuid)
        assertEquals("item-12", dash.rankings[RankingDimension.NET_COST_DESC]?.first()?.itemUuid)
    }

    @Test
    fun categoryBreakdownTop3DrilldownAndUncategorizedFallback() {
        val items = listOf(
            Item("a1", "笔记本", categoryId = 1, purchasePrice = 10_000_00L, currency = "CNY"),
            Item("a2", "显示器", categoryId = 1, purchasePrice = 4_000_00L, currency = "CNY"),
            Item("a3", "鼠标", categoryId = 1, purchasePrice = 600_00L, currency = "CNY"),
            Item("a4", "数据线", categoryId = 1, purchasePrice = 100_00L, currency = "CNY"),
            Item("b1", "杂物", categoryId = null, purchasePrice = 300_00L, currency = "CNY"),
        )
        val dash = StatsAggregator.aggregate(
            items = items,
            events = emptyList(),
            subscriptions = emptyList(),
            categories = listOf(Category("1", "数码")),
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )

        assertEquals(2, dash.categoryBreakdown.size)
        val digital = dash.categoryBreakdown[0]
        assertEquals(1, digital.categoryId)
        assertEquals("数码", digital.categoryName)
        assertEquals(14_700_00L, digital.amountMinor)
        assertEquals(listOf("a1", "a2", "a3"), digital.topItems.map { it.itemUuid }) // Top 3

        val uncategorized = dash.categoryBreakdown[1]
        assertNull(uncategorized.categoryId)
        assertEquals("未分类", uncategorized.categoryName)
        assertEquals(300_00L, uncategorized.amountMinor)

        val shareSum = dash.categoryBreakdown.sumOf { it.shareFraction.toDouble() }
        assertTrue(abs(shareSum - 1.0) < 0.001)
    }

    @Test
    fun channelNormalizationTop5MergeAndSubscriptionAnnualPressure() {
        val items = listOf(
            Item("c1", "1", purchasePrice = 500_00L, currency = "CNY", channel = "  JD "),
            Item("c2", "2", purchasePrice = 600_00L, currency = "CNY", channel = "JD"),
            Item("c3", "3", purchasePrice = 100_00L, currency = "CNY", channel = "jd"),
            Item("c4", "4", purchasePrice = 900_00L, currency = "CNY", channel = "淘宝"),
            Item("c5", "5", purchasePrice = 800_00L, currency = "CNY", channel = "Apple 官网"),
            Item("c6", "6", purchasePrice = 700_00L, currency = "CNY", channel = "拼多多"),
            Item("c7", "7", purchasePrice = 600_00L, currency = "CNY", channel = "天猫"),
            Item("c8", "8", purchasePrice = 200_00L, currency = "CNY", channel = "闲鱼"),
            Item("c9", "9", purchasePrice = 100_00L, currency = "CNY", channel = "线下店"),
            Item("c10", "10", purchasePrice = 300_00L, currency = "CNY", channel = "   "),
        )
        val subs = listOf(
            Subscription("s1", "iCloud 2TB", 68_00L, "CNY", 1, null),     // 816/年
            Subscription("s2", "AppleCare+", 1_200_00L, "CNY", 12, null), // 1200/年
            Subscription("s3", "季度会员", 90_00L, "CNY", 3, null),        // 360/年
            Subscription("s4", "低价会员", 10_00L, "CNY", 1, null),        // 120/年 (第 4 名不进 Top 3)
        )

        val dash = StatsAggregator.aggregate(
            items = items,
            events = emptyList(),
            subscriptions = subs,
            categories = emptyList(),
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )

        // Top 5 + "其他" = 6 行；"JD" 合并为 1200 元排第 1；闲鱼(200) + 线下店(100) 合并为 "其他"(300)
        assertEquals(6, dash.channelBreakdown.size)
        assertEquals("JD", dash.channelBreakdown[0].channelName)
        assertEquals(1_200_00L, dash.channelBreakdown[0].amountMinor)
        assertEquals(1f, dash.channelBreakdown[0].barProgress)
        assertEquals("其他", dash.channelBreakdown.last().channelName)
        assertEquals(300_00L, dash.channelBreakdown.last().amountMinor)

        val pressure = assertNotNull(dash.subscriptionPressure)
        assertEquals(2_496_00L, pressure.annualMinor) // 816 + 1200 + 360 + 120
        assertEquals(208_00L, pressure.monthlyMinor)  // 2496 / 12
        assertEquals(2_496_00L / 365L, pressure.dailyMinor)
        assertEquals(listOf("s2", "s1", "s3"), pressure.topSubscriptions.map { it.uuid })
        assertEquals(1f, pressure.topSubscriptions[0].barProgress)
    }

    @Test
    fun defensiveGuardsIgnoreDeletedItemsZeroSubsAndZeroCostRecoveryDenominator() {
        val items = listOf(
            Item(
                uuid = "deleted-1",
                name = "已软删物品",
                purchasePrice = 8_888_00L,
                currency = "CNY",
                purchaseAt = ms("2026-05-01T04:00:00Z"),
                channel = "京东",
                deletedAt = "2026-06-01T04:00:00Z",
            ),
            Item(
                uuid = "zero-cost-sold",
                name = "零成本卖出",
                purchasePrice = null,
                currency = "CNY",
                purchaseAt = ms("2026-04-01T04:00:00Z"),
            ),
        )
        val events = listOf(
            ItemEvent("e-del", "deleted-1", ItemEventType.MAINTENANCE, 500_00L, ms("2026-05-10T04:00:00Z")),
            ItemEvent("e-sell", "zero-cost-sold", ItemEventType.SELL, 250_00L, ms("2026-05-20T04:00:00Z")),
        )
        val subs = listOf(
            Subscription("s-zero", "免费试用", 0L, "CNY", 1, null),
            Subscription("s-bad-cycle", "异常周期兜底", 100_00L, "CNY", 0, null), // coerceAtLeast(1) -> 1200/年
        )

        val dash = StatsAggregator.aggregate(
            items = items,
            events = events,
            subscriptions = subs,
            categories = emptyList(),
            selectedCurrency = "CNY",
            timeRange = StatsTimeRange.ALL,
            trendWindow = TrendWindowMonths.SIX,
            nowEpochMs = nowMs,
        )

        assertFalse(dash.isCompletelyEmpty)
        assertTrue(dash.hasAnyPricedData)
        assertEquals(0L, dash.overview.primaryNetMinor)
        assertEquals(250_00L, dash.overview.recoveredMinor)
        assertNull(dash.overview.soldRecoveryRatePercent) // 无有效分母
        assertEquals(emptyList(), dash.channelBreakdown)
        assertEquals(0L, dash.monthlyTrend[4].purchaseMinor) // 软删物品不进月桶
        assertEquals(0L, dash.monthlyTrend[4].maintenanceMinor)

        val pressure = assertNotNull(dash.subscriptionPressure)
        assertEquals(1_200_00L, pressure.annualMinor)
        assertEquals(100_00L, pressure.monthlyMinor)
        assertEquals(listOf("s-bad-cycle"), pressure.topSubscriptions.map { it.uuid })
    }
}

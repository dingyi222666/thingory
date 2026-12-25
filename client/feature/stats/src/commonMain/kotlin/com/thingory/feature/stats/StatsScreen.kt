package com.thingory.feature.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismDivider
import com.prismui.components.PrismListHeader
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSection
import com.prismui.components.PrismSegmentedControl
import com.prismui.components.PrismText
import com.prismui.components.PrismTextButton
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.EmptyState
import com.thingory.core.designsystem.LoadingBlock
import com.thingory.core.designsystem.LocalDockBottomPadding
import com.thingory.core.designsystem.ThingoryColors
import com.thingory.core.designsystem.ThingoryLargeTopBar
import com.thingory.core.designsystem.categoryColorFor
import com.thingory.core.designsystem.currencySymbol
import com.thingory.core.designsystem.formatCompactAmount
import com.thingory.core.designsystem.formatCompactPrice
import com.thingory.core.designsystem.formatDailyCost
import com.thingory.core.designsystem.formatHoldingDuration
import com.thingory.core.designsystem.semanticCategoryGlyph
import com.thingory.feature.stats.charts.DonutSlice
import com.thingory.feature.stats.charts.PrismDonutChart
import com.thingory.feature.stats.charts.PrismInlineBarRow
import com.thingory.feature.stats.charts.PrismSegmentedBar
import com.thingory.feature.stats.charts.PrismStackedBarChart
import com.thingory.feature.stats.charts.SegmentedBarSlice
import com.thingory.shared.domain.stats.CategoryStatRow
import com.thingory.shared.domain.stats.ChannelStatRow
import com.thingory.shared.domain.stats.MonthlyCashflowBucket
import com.thingory.shared.domain.stats.RankedItemRow
import com.thingory.shared.domain.stats.RankingDimension
import com.thingory.shared.domain.stats.StatsOverview
import com.thingory.shared.domain.stats.StatsTimeRange
import com.thingory.shared.domain.stats.SubscriptionPressureSummary
import com.thingory.shared.domain.stats.TrendWindowMonths
import kotlin.math.roundToInt
import org.koin.compose.viewmodel.koinViewModel
import org.koin.mp.KoinPlatform

@Composable
fun StatsScreen(
    onItemClicked: (String) -> Unit,
    onAddFirstItem: () -> Unit,
    onOpenSubscriptions: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: StatsViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val dashboard = state.dashboard
    val dockBottomPadding = LocalDockBottomPadding.current
    val imageLoader = remember { KoinPlatform.getKoin().getOrNull<ImageLoader>() }

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryLargeTopBar(
                title = "统计",
                actions = {
                    if (!state.loading && dashboard.availableCurrencies.size > 1) {
                        val currencies = dashboard.availableCurrencies
                        PrismSegmentedControl(
                            options = currencies,
                            selected = dashboard.activeCurrency,
                            onSelect = viewModel::selectCurrency,
                            label = { currency -> "${currencySymbol(currency)} $currency" },
                            height = 34.dp,
                            modifier = Modifier.width((currencies.size * 72).dp.coerceAtMost(172.dp)),
                        )
                    }
                },
            )
        },
    ) { scaffoldPadding ->
        when {
            state.loading -> {
                LoadingBlock(
                    modifier = Modifier.padding(top = scaffoldPadding.calculateTopPadding() + 24.dp),
                )
            }

            dashboard.isCompletelyEmpty -> {
                EmptyState(
                    glyph = Glyphs.DataUsage,
                    title = "暂无统计",
                    ctaLabel = "记一件",
                    onCta = onAddFirstItem,
                    modifier = Modifier.padding(
                        top = scaffoldPadding.calculateTopPadding() + 24.dp,
                        bottom = dockBottomPadding + 28.dp,
                    ),
                )
            }

            else -> {
                val showMonthlyTrend = dashboard.hasAnyPricedData && (
                    dashboard.monthlyTrend.any { bucket ->
                        bucket.purchaseMinor > 0L ||
                            bucket.maintenanceMinor > 0L ||
                            bucket.subscriptionMonthlyMinor > 0L
                    } || dashboard.undatedPurchaseMinor > 0L
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = scaffoldPadding.calculateTopPadding() + 6.dp,
                            bottom = dockBottomPadding + 28.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PrismSegmentedControl(
                        options = TimeRangeOptions,
                        selected = state.timeRange,
                        onSelect = viewModel::selectTimeRange,
                        label = ::timeRangeLabel,
                        height = 42.dp,
                    )

                    OverviewCard(
                        overview = dashboard.overview,
                        timeRange = state.timeRange,
                        hasAnyPricedData = dashboard.hasAnyPricedData,
                    )

                    if (dashboard.categoryBreakdown.isNotEmpty()) {
                        CategoryBreakdownCard(
                            categories = dashboard.categoryBreakdown,
                            currency = dashboard.activeCurrency,
                            resetKey = dashboard.activeCurrency to state.timeRange,
                            onItemClicked = onItemClicked,
                        )
                    }

                    if (showMonthlyTrend) {
                        MonthlyTrendCard(
                            buckets = dashboard.monthlyTrend,
                            currency = dashboard.activeCurrency,
                            trendWindow = state.trendWindow,
                            includeSubscription = state.includeSubscriptionInTrend,
                            undatedPurchaseMinor = dashboard.undatedPurchaseMinor,
                            onSelectWindow = viewModel::selectTrendWindow,
                            onToggleIncludeSubscription = viewModel::toggleIncludeSubscription,
                        )
                    }

                    if (dashboard.availableRankingDimensions.isNotEmpty()) {
                        RankingCard(
                            dimensions = dashboard.availableRankingDimensions,
                            selectedDimension = state.selectedDimension,
                            rows = dashboard.rankings[state.selectedDimension].orEmpty(),
                            currency = dashboard.activeCurrency,
                            categoryNames = state.categoryNames,
                            imageLoader = imageLoader,
                            onSelectDimension = viewModel::selectRankingDimension,
                            onItemClicked = onItemClicked,
                        )
                    }

                    if (dashboard.channelBreakdown.isNotEmpty()) {
                        ChannelBreakdownCard(
                            channels = dashboard.channelBreakdown,
                            currency = dashboard.activeCurrency,
                            resetKey = dashboard.activeCurrency to state.timeRange,
                        )
                    }

                    dashboard.subscriptionPressure?.let { pressure ->
                        SubscriptionPressureCard(
                            pressure = pressure,
                            currency = dashboard.activeCurrency,
                            onOpenSubscriptions = onOpenSubscriptions,
                        )
                    }
                }
            }
        }
    }
}

private val TimeRangeOptions = listOf(
    StatsTimeRange.ALL,
    StatsTimeRange.THIS_YEAR,
    StatsTimeRange.LAST_12_MONTHS,
)

private val TrendWindowOptions = listOf(
    TrendWindowMonths.SIX,
    TrendWindowMonths.TWELVE,
)

private enum class CategoryChartMode { DONUT, BAR }

private val CategoryChartModeOptions = listOf(
    CategoryChartMode.DONUT,
    CategoryChartMode.BAR,
)

private fun categoryChartModeLabel(mode: CategoryChartMode): String = when (mode) {
    CategoryChartMode.DONUT -> "环形图"
    CategoryChartMode.BAR -> "条形图"
}

private fun timeRangeLabel(range: StatsTimeRange): String = when (range) {
    StatsTimeRange.ALL -> "全部"
    StatsTimeRange.THIS_YEAR -> "今年"
    StatsTimeRange.LAST_12_MONTHS -> "近一年"
}

private fun trendWindowLabel(window: TrendWindowMonths): String = when (window) {
    TrendWindowMonths.SIX -> "近6月"
    TrendWindowMonths.TWELVE -> "近12月"
}

private fun rankingDimensionLabel(dimension: RankingDimension): String = when (dimension) {
    RankingDimension.DAILY_COST_ASC -> "真香榜"
    RankingDimension.DAILY_COST_DESC -> "刺客榜"
    RankingDimension.NET_COST_DESC -> "投入最高"
    RankingDimension.HOLDING_DAYS_DESC -> "持有最久"
    RankingDimension.MAINTENANCE_DESC -> "养护最多"
}

@Composable
private fun OverviewCard(
    overview: StatsOverview,
    timeRange: StatsTimeRange,
    hasAnyPricedData: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val currency = overview.currency

    val primaryLabel = when (timeRange) {
        StatsTimeRange.ALL -> "在役净投入"
        StatsTimeRange.THIS_YEAR -> "今年净支出"
        StatsTimeRange.LAST_12_MONTHS -> "近一年净支出"
    }

    PrismCard(
        shape = AppShape.ListGroup,
        level = SurfaceLevel.Card,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PrismText(
                    text = primaryLabel,
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurfaceVariant,
                )
                val primaryText = if (hasAnyPricedData) {
                    formatZeroableCompactPrice(overview.primaryNetMinor, currency)
                } else {
                    "—"
                }
                val primaryColor = when {
                    !hasAnyPricedData -> colorScheme.onSurfaceVariant
                    overview.primaryNetMinor < 0L -> colorScheme.success
                    else -> colorScheme.primary
                }
                PrismText(
                    text = primaryText,
                    style = typography.largeTitleEmphasized,
                    color = primaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val activeDailyValue = if (hasAnyPricedData && overview.activeItemsDailyMinor > 0L) {
                    formatDailyCost(overview.activeItemsDailyMinor, currency)
                } else {
                    "—"
                }
                OverviewMetricTile(
                    label = "物品日均",
                    value = activeDailyValue,
                    valueColor = if (activeDailyValue == "—") colorScheme.onSurfaceVariant else colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )

                val hasSubscriptions = overview.subscriptionDailyMinor > 0L
                if (hasSubscriptions) {
                    OverviewMetricTile(
                        label = "综合日均",
                        value = formatDailyCost(overview.combinedDailyMinor, currency),
                        valueColor = colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                } else {
                    val hasExtra = overview.activeExtraExpenseMinor > 0L
                    OverviewMetricTile(
                        label = "养护支出",
                        value = if (hasExtra) {
                            formatCompactPrice(overview.activeExtraExpenseMinor, currency)
                        } else {
                            "—"
                        },
                        valueColor = if (hasExtra) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }

                val hasRecovered = overview.recoveredMinor > 0L
                OverviewMetricTile(
                    label = "已回血",
                    value = if (hasRecovered) {
                        formatCompactPrice(overview.recoveredMinor, currency)
                    } else {
                        "—"
                    },
                    valueColor = if (hasRecovered) colorScheme.success else colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun OverviewMetricTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    Column(
        modifier = modifier
            .clip(AppShape.Md)
            .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Md)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        PrismText(
            text = label,
            style = typography.caption1,
            color = colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        PrismText(
            text = value,
            style = typography.subheadlineEmphasized,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private const val MAX_CHART_SLICES = 8
private const val TOP_CHART_SLICES = 7
private const val DEFAULT_VISIBLE_CATEGORIES = 6
private const val AGGREGATED_OTHER_SLICE_KEY = "__other_categories__"

@Composable
private fun CategoryBreakdownCard(
    categories: List<CategoryStatRow>,
    currency: String,
    resetKey: Any,
    onItemClicked: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val isDark = colorScheme.isDark
    var selectedKey by remember(resetKey) { mutableStateOf<String?>(null) }
    var chartMode by remember { mutableStateOf(CategoryChartMode.DONUT) }
    var listExpanded by remember(resetKey) { mutableStateOf(false) }

    val totalAmountText = remember(categories, currency) {
        formatCompactPrice(categories.sumOf { it.amountMinor }, currency)
    }

    val pricedCategories = remember(categories) {
        categories.filter { it.amountMinor > 0L && it.shareFraction > 0f }
    }
    val shouldAggregateTail = pricedCategories.size > MAX_CHART_SLICES
    val aggregatedRestKeys = remember(pricedCategories, shouldAggregateTail) {
        if (shouldAggregateTail) {
            pricedCategories.drop(TOP_CHART_SLICES).map(::categorySliceKey).toSet()
        } else {
            emptySet()
        }
    }
    val otherSliceColor = if (isDark) {
        ThingoryColors.CategoryNeutralDark
    } else {
        ThingoryColors.CategoryNeutralLight
    }

    val barSlices = remember(pricedCategories, shouldAggregateTail, isDark, otherSliceColor) {
        if (shouldAggregateTail) {
            val top = pricedCategories.take(TOP_CHART_SLICES)
            val rest = pricedCategories.drop(TOP_CHART_SLICES)
            val restShare = rest.sumOf { it.shareFraction.toDouble() }.toFloat()
            top.map { row ->
                SegmentedBarSlice(
                    key = categorySliceKey(row),
                    fraction = row.shareFraction,
                    color = categoryColorFor(row.categoryId, isDark),
                )
            } + SegmentedBarSlice(
                key = AGGREGATED_OTHER_SLICE_KEY,
                fraction = restShare,
                color = otherSliceColor,
            )
        } else {
            pricedCategories.map { row ->
                SegmentedBarSlice(
                    key = categorySliceKey(row),
                    fraction = row.shareFraction,
                    color = categoryColorFor(row.categoryId, isDark),
                )
            }
        }
    }

    val donutSlices = remember(pricedCategories, shouldAggregateTail, currency, isDark, otherSliceColor) {
        if (shouldAggregateTail) {
            val top = pricedCategories.take(TOP_CHART_SLICES)
            val rest = pricedCategories.drop(TOP_CHART_SLICES)
            val restAmount = rest.sumOf { it.amountMinor }
            val restShare = rest.sumOf { it.shareFraction.toDouble() }.toFloat()
            top.map { row ->
                DonutSlice(
                    key = categorySliceKey(row),
                    label = row.categoryName,
                    amountText = formatCompactPrice(row.amountMinor, currency),
                    shareFraction = row.shareFraction,
                    color = categoryColorFor(row.categoryId, isDark),
                )
            } + DonutSlice(
                key = AGGREGATED_OTHER_SLICE_KEY,
                label = "其他分类 (${rest.size}类)",
                amountText = formatCompactPrice(restAmount, currency),
                shareFraction = restShare,
                color = otherSliceColor,
            )
        } else {
            pricedCategories.map { row ->
                DonutSlice(
                    key = categorySliceKey(row),
                    label = row.categoryName,
                    amountText = formatCompactPrice(row.amountMinor, currency),
                    shareFraction = row.shareFraction,
                    color = categoryColorFor(row.categoryId, isDark),
                )
            }
        }
    }

    val chartSelectedKey = when {
        selectedKey == null -> null
        selectedKey in aggregatedRestKeys -> AGGREGATED_OTHER_SLICE_KEY
        else -> selectedKey
    }

    fun onChartSelect(key: Any?) {
        val stringKey = key as? String
        if (stringKey == AGGREGATED_OTHER_SLICE_KEY) {
            if (selectedKey == AGGREGATED_OTHER_SLICE_KEY || selectedKey in aggregatedRestKeys) {
                selectedKey = null
            } else {
                selectedKey = AGGREGATED_OTHER_SLICE_KEY
                listExpanded = true
            }
        } else {
            selectedKey = stringKey
        }
    }

    val headCategories = remember(categories) { categories.take(DEFAULT_VISIBLE_CATEGORIES) }
    val overflowCategories = remember(categories) { categories.drop(DEFAULT_VISIBLE_CATEGORIES) }
    val canExpandList = overflowCategories.isNotEmpty()

    PrismSection(
        title = "分类占比",
        headerTrailing = {
            PrismSegmentedControl(
                options = CategoryChartModeOptions,
                selected = chartMode,
                onSelect = { chartMode = it },
                label = ::categoryChartModeLabel,
                height = 32.dp,
                modifier = Modifier.width(132.dp),
            )
        },
        level = SurfaceLevel.Card,
        modifier = modifier,
    ) {
        AnimatedContent(
            targetState = chartMode,
            transitionSpec = {
                (fadeIn(tween(220, easing = PrismMotion.EaseOut)) +
                    scaleIn(initialScale = 0.96f, animationSpec = PrismMotion.responsiveSpring())) togetherWith
                    fadeOut(tween(140, easing = PrismMotion.EaseIn)) using
                    SizeTransform(clip = false)
            },
            label = "categoryChartMode",
        ) { mode ->
            when (mode) {
                CategoryChartMode.DONUT -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PrismDonutChart(
                            slices = donutSlices,
                            totalAmountText = totalAmountText,
                            selectedKey = chartSelectedKey,
                            onSelect = ::onChartSelect,
                            animationKey = resetKey,
                        )
                    }
                }

                CategoryChartMode.BAR -> {
                    PrismSegmentedBar(
                        segments = barSlices,
                        selectedKey = chartSelectedKey,
                        onSelect = ::onChartSelect,
                        animationKey = resetKey,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    )
                }
            }
        }

        PrismDivider()

        headCategories.forEachIndexed { index, row ->
            CategoryBreakdownRow(
                row = row,
                currency = currency,
                selectedKey = selectedKey,
                aggregatedRestKeys = aggregatedRestKeys,
                onToggleSelect = { key -> selectedKey = if (selectedKey == key) null else key },
                onItemClicked = onItemClicked,
            )
            if (index < headCategories.lastIndex) {
                PrismDivider(startIndent = 16.dp)
            }
        }

        if (canExpandList) {
            AnimatedVisibility(
                visible = listExpanded,
                enter = expandVertically(PrismMotion.responsiveSpring()) + fadeIn(),
                exit = shrinkVertically(PrismMotion.responsiveSpring()) + fadeOut(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    PrismDivider(startIndent = 16.dp)
                    overflowCategories.forEachIndexed { index, row ->
                        CategoryBreakdownRow(
                            row = row,
                            currency = currency,
                            selectedKey = selectedKey,
                            aggregatedRestKeys = aggregatedRestKeys,
                            onToggleSelect = { key -> selectedKey = if (selectedKey == key) null else key },
                            onItemClicked = onItemClicked,
                        )
                        if (index < overflowCategories.lastIndex) {
                            PrismDivider(startIndent = 16.dp)
                        }
                    }
                }
            }

            PrismDivider()
            val expandChevronRotation by animateFloatAsState(
                targetValue = if (listExpanded) 180f else 0f,
                animationSpec = PrismMotion.responsiveSpring(),
                label = "categoryListExpandChevron",
            )
            PressSurface(
                onClick = { listExpanded = !listExpanded },
                look = PressLook.Ink,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismText(
                        text = if (listExpanded) "收起" else "展开全部 ${categories.size} 个分类",
                        style = typography.footnoteEmphasized,
                        color = colorScheme.primary,
                    )
                    Spacer(Modifier.width(4.dp))
                    GlyphIcon(
                        glyph = Glyphs.ChevronDown,
                        size = 14.dp,
                        color = colorScheme.primary,
                        modifier = Modifier.graphicsLayer { rotationZ = expandChevronRotation },
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryBreakdownRow(
    row: CategoryStatRow,
    currency: String,
    selectedKey: String?,
    aggregatedRestKeys: Set<String>,
    onToggleSelect: (String) -> Unit,
    onItemClicked: (String) -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val key = categorySliceKey(row)
    val color = categoryColorFor(row.categoryId, colorScheme.isDark)
    val isSelected = selectedKey == key
    val isHighlightedByOther = selectedKey == AGGREGATED_OTHER_SLICE_KEY && key in aggregatedRestKeys
    val isDimmed = selectedKey != null && !isSelected && !isHighlightedByOther
    val sharePercent = (row.shareFraction * 100f).roundToInt()
    val rowAlpha by animateFloatAsState(
        targetValue = if (isDimmed) 0.42f else 1f,
        animationSpec = PrismMotion.responsiveSpring(),
        label = "catAlpha_$key",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (isSelected) 90f else 0f,
        animationSpec = PrismMotion.responsiveSpring(),
        label = "catChevron_$key",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        PressSurface(
            onClick = { onToggleSelect(key) },
            look = PressLook.Ink,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .graphicsLayer { alpha = rowAlpha },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(AppShape.Sm)
                        .background(
                            color.copy(alpha = if (colorScheme.isDark) 0.22f else 0.13f),
                            AppShape.Sm,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(
                        glyph = semanticCategoryGlyph(row.categoryName),
                        size = 14.dp,
                        color = color,
                        fill = 0.2f,
                    )
                }
                Spacer(Modifier.width(10.dp))
                PrismText(
                    text = row.categoryName,
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                PrismText(
                    text = formatCompactPrice(row.amountMinor, currency),
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                PrismText(
                    text = "${sharePercent}%",
                    style = typography.footnote,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (row.topItems.isNotEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    GlyphIcon(
                        glyph = Glyphs.ChevronForward,
                        size = 14.dp,
                        color = colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = isSelected && row.topItems.isNotEmpty(),
            enter = expandVertically(PrismMotion.responsiveSpring()) + fadeIn(),
            exit = shrinkVertically(PrismMotion.responsiveSpring()) + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    .clip(AppShape.Md)
                    .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Md),
            ) {
                val topItems = row.topItems.take(3)
                topItems.forEachIndexed { itemIdx, item ->
                    PressSurface(
                        onClick = { onItemClicked(item.itemUuid) },
                        look = PressLook.Ink,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrismText(
                                text = item.name,
                                style = typography.footnoteEmphasized,
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            val dailyMinor: Long? = item.dailyCostMinor
                            val metaParts = buildList {
                                add(formatCompactPrice(item.netCostMinor, currency))
                                if (dailyMinor != null && dailyMinor > 0L) {
                                    add(formatDailyCost(dailyMinor, currency))
                                }
                            }.joinToString(" · ")
                            PrismText(
                                text = metaParts,
                                style = typography.caption1,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Spacer(Modifier.width(4.dp))
                            GlyphIcon(
                                glyph = Glyphs.ChevronForward,
                                size = 14.dp,
                                color = colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        }
                    }
                    if (itemIdx < topItems.lastIndex) {
                        PrismDivider(startIndent = 12.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyTrendCard(
    buckets: List<MonthlyCashflowBucket>,
    currency: String,
    trendWindow: TrendWindowMonths,
    includeSubscription: Boolean,
    undatedPurchaseMinor: Long,
    onSelectWindow: (TrendWindowMonths) -> Unit,
    onToggleIncludeSubscription: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    var selectedIndex by remember(trendWindow, currency, buckets.size) {
        mutableStateOf<Int?>(null)
    }
    val validIndex = selectedIndex?.takeIf { it in buckets.indices }
    val selectedBucket = validIndex?.let { buckets[it] }
    val hasSubscriptionNoise = remember(buckets) {
        buckets.any { it.subscriptionMonthlyMinor > 0L }
    }
    val avgMonthlyMinor = remember(buckets, includeSubscription) {
        if (buckets.isEmpty()) {
            0L
        } else {
            buckets.sumOf { it.totalMinor(includeSubscription) } / buckets.size
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        PrismListHeader(
            title = "月度支出趋势",
            trailing = {
                PrismSegmentedControl(
                    options = TrendWindowOptions,
                    selected = trendWindow,
                    onSelect = onSelectWindow,
                    label = ::trendWindowLabel,
                    height = 34.dp,
                    modifier = Modifier.width(132.dp),
                )
            },
        )

        PrismSection(level = SurfaceLevel.Card) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (selectedBucket == null) {
                            PrismText(
                                text = "月均支出 ${formatZeroableCompactPrice(avgMonthlyMinor, currency)}",
                                style = typography.headline,
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TrendLegendDot(label = "购入", color = colorScheme.primary)
                                TrendLegendDot(label = "养护", color = ThingoryColors.Amber)
                                if (hasSubscriptionNoise && includeSubscription) {
                                    TrendLegendDot(
                                        label = "订阅",
                                        color = colorScheme.primary.copy(alpha = 0.28f),
                                    )
                                }
                            }
                        } else {
                            val monthTotal = selectedBucket.totalMinor(includeSubscription)
                            PrismText(
                                text = "${selectedBucket.year}年${selectedBucket.month}月 · ${formatZeroableCompactPrice(monthTotal, currency)}",
                                style = typography.headline,
                                color = colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val detailText = buildList {
                                if (selectedBucket.purchaseMinor > 0L) {
                                    add("购入 ${formatCompactPrice(selectedBucket.purchaseMinor, currency)}")
                                }
                                if (selectedBucket.maintenanceMinor > 0L) {
                                    add("养护 ${formatCompactPrice(selectedBucket.maintenanceMinor, currency)}")
                                }
                                if (includeSubscription && selectedBucket.subscriptionMonthlyMinor > 0L) {
                                    add("订阅 ${formatCompactPrice(selectedBucket.subscriptionMonthlyMinor, currency)}")
                                }
                            }.ifEmpty { listOf("无支出") }.joinToString(" · ")
                            PrismText(
                                text = detailText,
                                style = typography.caption1,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (hasSubscriptionNoise) {
                        Spacer(Modifier.width(8.dp))
                        SubscriptionTogglePill(
                            checked = includeSubscription,
                            onClick = onToggleIncludeSubscription,
                        )
                    }
                }

                PrismStackedBarChart(
                    buckets = buckets,
                    includeSubscription = includeSubscription,
                    selectedIndex = validIndex,
                    onSelectIndex = { selectedIndex = it },
                    animationKey = currency to trendWindow,
                )

                if (undatedPurchaseMinor > 0L) {
                    PrismText(
                        text = "未设日期 ${formatCompactPrice(undatedPurchaseMinor, currency)}",
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrendLegendDot(
    label: String,
    color: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape),
        )
        PrismText(
            text = label,
            style = PrismTheme.typography.caption1,
            color = PrismTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SubscriptionTogglePill(
    checked: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val bg = if (checked) {
        colorScheme.primaryContainer
    } else {
        SurfaceLevel.Block.colorOf(colorScheme)
    }
    val fg = if (checked) {
        colorScheme.onPrimaryContainer
    } else {
        colorScheme.onSurfaceVariant
    }

    PressSurface(
        onClick = onClick,
        shape = AppShape.Full,
        look = PressLook.Tint,
        modifier = Modifier
            .clip(AppShape.Full)
            .background(bg, AppShape.Full),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (checked) {
                GlyphIcon(glyph = Glyphs.Check, size = 12.dp, color = fg)
            }
            PrismText(
                text = "含订阅",
                style = PrismTheme.typography.caption1Emphasized,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun RankingCard(
    dimensions: List<RankingDimension>,
    selectedDimension: RankingDimension,
    rows: List<RankedItemRow>,
    currency: String,
    categoryNames: Map<Int, String>,
    imageLoader: ImageLoader?,
    onSelectDimension: (RankingDimension) -> Unit,
    onItemClicked: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    var expanded by remember(selectedDimension) { mutableStateOf(false) }

    val cappedRows = remember(rows) { rows.take(10) }
    val visibleRows = if (expanded) cappedRows else cappedRows.take(5)
    val canExpand = cappedRows.size > 5

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PrismListHeader(title = "回本与性价比榜")

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            dimensions.forEach { dimension ->
                PrismChip(
                    label = rankingDimensionLabel(dimension),
                    selected = dimension == selectedDimension,
                    onClick = { onSelectDimension(dimension) },
                )
            }
        }

        if (visibleRows.isNotEmpty()) {
            PrismSection(level = SurfaceLevel.Card) {
                visibleRows.forEachIndexed { index, row ->
                    RankingRow(
                        rank = index + 1,
                        row = row,
                        dimension = selectedDimension,
                        currency = currency,
                        categoryNames = categoryNames,
                        imageLoader = imageLoader,
                        onClick = { onItemClicked(row.itemUuid) },
                    )
                    if (index < visibleRows.lastIndex) {
                        PrismDivider(startIndent = 16.dp)
                    }
                }

                if (canExpand) {
                    PrismDivider()
                    val rotation by animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = PrismMotion.responsiveSpring(),
                        label = "rankingExpandChevron",
                    )
                    PressSurface(
                        onClick = { expanded = !expanded },
                        look = PressLook.Ink,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrismText(
                                text = if (expanded) "收起" else "展开前 ${cappedRows.size} 名",
                                style = typography.footnoteEmphasized,
                                color = colorScheme.primary,
                            )
                            Spacer(Modifier.width(4.dp))
                            GlyphIcon(
                                glyph = Glyphs.ChevronDown,
                                size = 14.dp,
                                color = colorScheme.primary,
                                modifier = Modifier.graphicsLayer { rotationZ = rotation },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RankingRow(
    rank: Int,
    row: RankedItemRow,
    dimension: RankingDimension,
    currency: String,
    categoryNames: Map<Int, String>,
    imageLoader: ImageLoader?,
    onClick: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val catId: Int? = row.categoryId
    val categoryName = catId?.let { categoryNames[it] }
    val accentColor = if (catId != null) {
        categoryColorFor(catId, colorScheme.isDark)
    } else {
        colorScheme.primary
    }
    val imageUrl = row.coverImageHash?.trim()?.takeIf { raw ->
        raw.startsWith("http://") ||
            raw.startsWith("https://") ||
            raw.startsWith("file://") ||
            raw.startsWith("/")
    }

    val holdingDays: Int? = row.holdingDays
    val holdingText = holdingDays?.let { days ->
        if (row.isHoldingEstimated) "约 $days 天" else formatHoldingDuration(days)
    }
    val dailyMinor: Long? = row.dailyCostMinor
    val netText = if (row.netCostMinor != 0L) formatCompactPrice(row.netCostMinor, currency) else null

    val subtitle = when (dimension) {
        RankingDimension.DAILY_COST_ASC,
        RankingDimension.DAILY_COST_DESC,
        -> listOfNotNull(holdingText, netText).joinToString(" · ")

        RankingDimension.NET_COST_DESC -> listOfNotNull(
            holdingText,
            dailyMinor?.takeIf { it > 0L }?.let { formatDailyCost(it, currency) },
        ).joinToString(" · ")

        RankingDimension.HOLDING_DAYS_DESC -> listOfNotNull(
            netText,
            dailyMinor?.takeIf { it > 0L }?.let { formatDailyCost(it, currency) },
        ).joinToString(" · ")

        RankingDimension.MAINTENANCE_DESC -> listOfNotNull(
            netText?.let { "净投入 $it" },
            holdingText,
        ).joinToString(" · ")
    }

    val (metricText, metricColor) = when (dimension) {
        RankingDimension.DAILY_COST_ASC -> if (row.netCostMinor <= 0L) {
            "已回本" to colorScheme.success
        } else {
            formatDailyCost(dailyMinor, currency) to colorScheme.primary
        }

        RankingDimension.DAILY_COST_DESC -> {
            formatDailyCost(dailyMinor, currency) to ThingoryColors.Terracotta
        }

        RankingDimension.NET_COST_DESC -> {
            formatCompactPrice(row.netCostMinor, currency) to colorScheme.primary
        }

        RankingDimension.HOLDING_DAYS_DESC -> {
            (holdingText ?: "—") to colorScheme.primary
        }

        RankingDimension.MAINTENANCE_DESC -> {
            formatCompactPrice(row.extraExpenseMinor, currency) to ThingoryColors.AmberDark
        }
    }

    PressSurface(
        onClick = onClick,
        look = PressLook.Ink,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(
                        if (rank <= 3) {
                            colorScheme.primaryContainer.copy(alpha = 0.85f)
                        } else {
                            Color.Transparent
                        },
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                PrismText(
                    text = rank.toString(),
                    style = typography.caption1Emphasized,
                    color = if (rank <= 3) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.width(10.dp))

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(AppShape.Sm)
                    .background(
                        accentColor.copy(alpha = if (colorScheme.isDark) 0.18f else 0.12f),
                        AppShape.Sm,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (imageUrl != null && imageLoader != null) {
                    AsyncImage(
                        model = imageUrl,
                        imageLoader = imageLoader,
                        contentDescription = row.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    GlyphIcon(
                        glyph = semanticCategoryGlyph(categoryName),
                        size = 19.dp,
                        color = accentColor,
                        fill = 0.2f,
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PrismText(
                    text = row.name,
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    PrismText(
                        text = subtitle,
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            PrismText(
                text = metricText,
                style = typography.subheadlineEmphasized,
                color = metricColor,
                maxLines = 1,
            )

            Spacer(Modifier.width(4.dp))

            GlyphIcon(
                glyph = Glyphs.ChevronForward,
                size = 15.dp,
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
        }
    }
}

@Composable
private fun ChannelBreakdownCard(
    channels: List<ChannelStatRow>,
    currency: String,
    resetKey: Any,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    PrismSection(
        title = "购入渠道",
        level = SurfaceLevel.Card,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            channels.forEachIndexed { index, row ->
                PrismInlineBarRow(
                    title = row.channelName,
                    valueText = formatCompactPrice(row.amountMinor, currency),
                    trailingMeta = "${(row.shareFraction * 100f).roundToInt()}%",
                    progress = row.barProgress,
                    barColor = colorScheme.primary,
                    animationKey = resetKey,
                    staggerIndex = index,
                )
            }
        }
    }
}

@Composable
private fun SubscriptionPressureCard(
    pressure: SubscriptionPressureSummary,
    currency: String,
    onOpenSubscriptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismSection(
        title = "订阅压力",
        headerTrailing = {
            PrismTextButton(
                text = "管理",
                onClick = onOpenSubscriptions,
            )
        },
        level = SurfaceLevel.Card,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                PrismText(
                    text = "年化",
                    style = typography.caption1,
                    color = colorScheme.onSurfaceVariant,
                )
                PrismText(
                    text = "${formatCompactPrice(pressure.annualMinor, currency)} / 年",
                    style = typography.title2Emphasized,
                    color = colorScheme.primary,
                    maxLines = 1,
                )
            }
            PrismText(
                text = "月均 ${formatCompactPrice(pressure.monthlyMinor, currency)}",
                style = typography.footnoteEmphasized,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }

        if (pressure.topSubscriptions.isNotEmpty()) {
            PrismDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                pressure.topSubscriptions.take(3).forEachIndexed { index, sub ->
                    PrismInlineBarRow(
                        title = sub.name,
                        valueText = "${formatCompactPrice(sub.annualMinor, currency)}/年",
                        progress = sub.barProgress,
                        barColor = colorScheme.primary.copy(alpha = 0.80f),
                        animationKey = currency,
                        staggerIndex = index,
                    )
                }
            }
        }
    }
}

private fun categorySliceKey(row: CategoryStatRow): String =
    row.categoryId?.toString() ?: "uncategorized_${row.categoryName}"

private fun formatZeroableCompactPrice(minor: Long, currency: String?): String {
    val prefix = if (minor < 0L) "-" else ""
    return "$prefix${currencySymbol(currency)}${formatCompactAmount(minor)}"
}

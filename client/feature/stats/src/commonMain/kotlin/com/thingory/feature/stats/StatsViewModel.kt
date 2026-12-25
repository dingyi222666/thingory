package com.thingory.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thingory.shared.domain.Category
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ItemEvent
import com.thingory.shared.domain.Subscription
import com.thingory.shared.domain.stats.RankingDimension
import com.thingory.shared.domain.stats.StatsAggregator
import com.thingory.shared.domain.stats.StatsDashboard
import com.thingory.shared.domain.stats.StatsTimeRange
import com.thingory.shared.domain.stats.TrendWindowMonths
import com.thingory.shared.repository.ItemEventRepository
import com.thingory.shared.repository.ItemRepository
import com.thingory.shared.repository.SubscriptionRepository
import com.thingory.shared.repository.TaxonomyRepository
import kotlin.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

private val EmptyStatsDashboard: StatsDashboard by lazy {
    StatsAggregator.aggregate(
        items = emptyList(),
        events = emptyList(),
        subscriptions = emptyList(),
        categories = emptyList(),
        selectedCurrency = null,
        timeRange = StatsTimeRange.ALL,
        trendWindow = TrendWindowMonths.SIX,
        nowEpochMs = 1_735_689_600_000L,
    )
}

data class StatsUiState(
    val loading: Boolean = true,
    val dashboard: StatsDashboard = EmptyStatsDashboard,
    val timeRange: StatsTimeRange = StatsTimeRange.ALL,
    val trendWindow: TrendWindowMonths = TrendWindowMonths.SIX,
    val includeSubscriptionInTrend: Boolean = true,
    val selectedDimension: RankingDimension = RankingDimension.DAILY_COST_ASC,
    /** categoryId → 分类名，供排行榜无图回退匹配语义图标与色板。 */
    val categoryNames: Map<Int, String> = emptyMap(),
)

private data class StatsRawData(
    val items: List<Item>,
    val events: List<ItemEvent>,
    val subscriptions: List<Subscription>,
    val categories: List<Category>,
)

private data class StatsControls(
    val selectedCurrency: String?,
    val timeRange: StatsTimeRange,
    val trendWindow: TrendWindowMonths,
    val includeSubscriptionInTrend: Boolean,
    val rankingDimension: RankingDimension,
)

/**
 * 统计页 ViewModel（纯本地聚合，零网络依赖）。
 *
 * 构造参数全部为 shared.repository 契约接口；Koin 注册由 composeApp/di/KoinModules.kt 完成。
 */
class StatsViewModel(
    itemRepository: ItemRepository,
    eventRepository: ItemEventRepository,
    subscriptionRepository: SubscriptionRepository,
    taxonomyRepository: TaxonomyRepository,
) : ViewModel() {

    private val selectedCurrency = MutableStateFlow<String?>(null)
    private val timeRange = MutableStateFlow(StatsTimeRange.ALL)
    private val trendWindow = MutableStateFlow(TrendWindowMonths.SIX)
    private val includeSubscriptionInTrend = MutableStateFlow(true)
    private val rankingDimension = MutableStateFlow(RankingDimension.DAILY_COST_ASC)

    private val rawDataFlow = combine(
        itemRepository.observeItems(),
        eventRepository.observeAllEvents(),
        subscriptionRepository.observeSubscriptions(),
        taxonomyRepository.observeCategories(),
        ::StatsRawData,
    )

    private val controlsFlow = combine(
        selectedCurrency,
        timeRange,
        trendWindow,
        includeSubscriptionInTrend,
        rankingDimension,
        ::StatsControls,
    )

    val uiState: StateFlow<StatsUiState> =
        combine(rawDataFlow, controlsFlow) { raw, controls ->
            val nowMs = Clock.System.now().toEpochMilliseconds()
            val dashboard = StatsAggregator.aggregate(
                items = raw.items,
                events = raw.events,
                subscriptions = raw.subscriptions,
                categories = raw.categories,
                selectedCurrency = controls.selectedCurrency,
                timeRange = controls.timeRange,
                trendWindow = controls.trendWindow,
                nowEpochMs = nowMs,
            )

            val effectiveDimension = if (controls.rankingDimension in dashboard.availableRankingDimensions) {
                controls.rankingDimension
            } else {
                dashboard.availableRankingDimensions.firstOrNull() ?: controls.rankingDimension
            }

            val categoryMap = raw.categories
                .mapNotNull { category -> category.uuid.toIntOrNull()?.to(category.name) }
                .toMap()

            StatsUiState(
                loading = false,
                dashboard = dashboard,
                timeRange = controls.timeRange,
                trendWindow = controls.trendWindow,
                includeSubscriptionInTrend = controls.includeSubscriptionInTrend,
                selectedDimension = effectiveDimension,
                categoryNames = categoryMap,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = StatsUiState(),
        )

    fun selectCurrency(currency: String) {
        selectedCurrency.value = currency
    }

    fun selectTimeRange(range: StatsTimeRange) {
        timeRange.value = range
    }

    fun selectTrendWindow(window: TrendWindowMonths) {
        trendWindow.value = window
    }

    fun toggleIncludeSubscription() {
        includeSubscriptionInTrend.update { !it }
    }

    fun selectRankingDimension(dimension: RankingDimension) {
        rankingDimension.value = dimension
    }
}

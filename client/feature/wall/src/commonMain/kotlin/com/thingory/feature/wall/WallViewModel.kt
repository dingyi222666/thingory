package com.thingory.feature.wall

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thingory.shared.domain.AgentTaskKind
import com.thingory.shared.domain.AgentTaskState
import com.thingory.shared.domain.BrandNormalizer
import com.thingory.shared.domain.Category
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ItemLedgerSummary
import com.thingory.shared.domain.computeItemLedger
import com.thingory.shared.repository.AgentTaskManager
import com.thingory.shared.repository.ItemEventRepository
import com.thingory.shared.repository.ItemRepository
import com.thingory.shared.repository.TaxonomyRepository
import kotlin.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 单币种合计（minor = 最小货币单位之和）。 */
data class CurrencyTotal(
    /** "CNY" | "USD"（null 币价按 CNY 归组） */
    val currency: String,
    val minor: Long,
)

/** 家当列表排序方式。 */
enum class WallSortOption(val label: String) {
    LATEST("最新"),
    PURCHASE_DATE("购入时间"),
    NET_COST_DESC("投入最高"),
    DAILY_COST_ASC("日均最低"),
    DAILY_COST_DESC("日均最高"),
}

/** 家当展示视图模式。 */
enum class WallViewMode {
    GRID,
    LIST,
}

/** 物品服役状态筛选。 */
enum class WallStatusFilter(val label: String) {
    ALL("全部"),
    ACTIVE("在役中"),
    SOLD("已出手"),
}

/** 家当多维复合筛选状态（状态 × 分类 × 品牌 × 型号 × 渠道）。 */
data class WallFilterState(
    val status: WallStatusFilter = WallStatusFilter.ALL,
    val categoryId: Int? = null,
    val brand: String? = null,
    val model: String? = null,
    val channel: String? = null,
) {
    val activeAdvancedCount: Int
        get() = (if (status != WallStatusFilter.ALL) 1 else 0) +
            (if (brand != null) 1 else 0) +
            (if (model != null) 1 else 0) +
            (if (channel != null) 1 else 0)

    val hasAnyFilter: Boolean
        get() = status != WallStatusFilter.ALL ||
            categoryId != null ||
            brand != null ||
            model != null ||
            channel != null
}

/** 实时联动筛选面数据。 */
data class WallFilterFacets(
    /** 按 status 过滤后仅保留件数 > 0 的非空分类，保持 sortOrder 排序。 */
    val categoriesWithCount: List<Pair<Category, Int>> = emptyList(),
    /** 按当前 status + categoryId 动态收敛的品牌列表，按件数降序排列。 */
    val brandsWithCount: List<Pair<String, Int>> = emptyList(),
    /** 仅当 brand != null 时，列出该品牌在当前 status + categoryId 下的型号与件数。 */
    val modelsWithCount: List<Pair<String, Int>> = emptyList(),
    /** 未分类、笼统在 id == 1(数码) 或缺品牌的物品数，用于筛选抽屉轻量引导横幅。 */
    val needsOrganizeCount: Int = 0,
)

/** 单件物品与其聚合账本摘要。 */
data class WallItemEntry(
    val item: Item,
    val ledger: ItemLedgerSummary,
)

/**
 * 物品墙 UI 状态（纯本地优先）。
 */
data class WallUiState(
    val loading: Boolean = true,
    /** 已过滤且按 [sortOption] 排序的物品账本列表。 */
    val items: List<WallItemEntry> = emptyList(),
    /** 仅用于判断空墙态，UI 不展示“共 X 件”。 */
    val totalCount: Int = 0,
    /** 是否存在已出手物品（控制筛选抽屉是否展示状态分段）。 */
    val hasSoldItems: Boolean = false,
    /** 在役且有金额物品的净投入按币种汇总（分）。 */
    val totals: List<CurrencyTotal> = emptyList(),
    /** 在役物品日均成本按币种汇总（分/天），反映全墙日均总成本。 */
    val dailyTotals: List<CurrencyTotal> = emptyList(),
    val filter: WallFilterState = WallFilterState(),
    val facets: WallFilterFacets = WallFilterFacets(),
    val sortOption: WallSortOption = WallSortOption.LATEST,
    val viewMode: WallViewMode = WallViewMode.GRID,
    /** 搜索关键字（本地过滤名称/渠道/备注/型号/双语品牌/分类名，忽略大小写）。 */
    val query: String = "",
    /** 物品中实际出现过的 categoryId（按 Category.sortOrder 排序）。 */
    val availableCategoryIds: List<Int> = emptyList(),
    /** categoryId → 分类名（来自本地 taxonomy 表）。 */
    val categoryNames: Map<Int, String> = emptyMap(),
    /** uuid → 封面图地址（仅直接可用的 http/https/file:// 或绝对本地路径）。 */
    val coverImageUrls: Map<String, String> = emptyMap(),
    /** 是否处于多选模式。 */
    val selectionMode: Boolean = false,
    /** 当前可见列表中已选中的物品 uuid 集合。 */
    val selectedIds: Set<String> = emptySet(),
)

private data class WallSelectionState(
    val active: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
)

private data class WallControls(
    val query: String,
    val filter: WallFilterState,
    val sortOption: WallSortOption,
    val viewMode: WallViewMode,
    val selection: WallSelectionState,
)

private data class WallDataSnapshot(
    val entries: List<WallItemEntry> = emptyList(),
    val sortedCategories: List<Category> = emptyList(),
    val categoryMap: Map<Int, String> = emptyMap(),
    val hasSoldItems: Boolean = false,
)

/**
 * 物品墙 ViewModel（纯本地）。
 *
 * 构造参数全部为 shared.repository 契约接口；Koin 注册由 composeApp/di/KoinModules.kt 完成。
 */
class WallViewModel(
    private val itemRepository: ItemRepository,
    private val eventRepository: ItemEventRepository,
    taxonomyRepository: TaxonomyRepository,
    private val agentTaskManager: AgentTaskManager,
) : ViewModel() {

    /** 后台 AI 识图入库与自动整理任务列表（用于顶栏搜索左侧状态环展示）。 */
    val intakeTasks: StateFlow<List<AgentTaskState>> = agentTaskManager.tasks
        .map { list ->
            list.filter { it.kind == AgentTaskKind.INTAKE || it.kind == AgentTaskKind.ORGANIZE }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(WallFilterState())
    private val sortOption = MutableStateFlow(WallSortOption.LATEST)
    private val viewMode = MutableStateFlow(WallViewMode.GRID)
    private val selectionState = MutableStateFlow(WallSelectionState())
    private val snapshotState = MutableStateFlow(WallDataSnapshot())
    private var deletingSelected = false

    private val controlsFlow = combine(
        query,
        filter,
        sortOption,
        viewMode,
        selectionState,
        ::WallControls,
    )

    val uiState: StateFlow<WallUiState> =
        combine(
            itemRepository.observeItems(),
            eventRepository.observeAllEvents(),
            taxonomyRepository.observeCategories(),
            controlsFlow,
        ) { items, allEvents, categories, controls ->
            val nowMs = Clock.System.now().toEpochMilliseconds()
            val eventsByItem = allEvents.groupBy { it.itemUuid }
            val sortedCategories = categories.sortedWith(
                compareBy<Category> { it.sortOrder }
                    .thenBy { it.uuid.toIntOrNull() ?: Int.MAX_VALUE },
            )
            val categoryMap = sortedCategories
                .mapNotNull { c -> c.uuid.toIntOrNull()?.to(c.name) }
                .toMap()

            val entries = items.map { item ->
                WallItemEntry(
                    item = item,
                    ledger = computeItemLedger(
                        item = item,
                        events = eventsByItem[item.uuid].orEmpty(),
                        nowEpochMs = nowMs,
                    ),
                )
            }

            val hasSoldItems = entries.any { it.ledger.isSold }
            val snapshot = WallDataSnapshot(
                entries = entries,
                sortedCategories = sortedCategories,
                categoryMap = categoryMap,
                hasSoldItems = hasSoldItems,
            )
            snapshotState.value = snapshot

            val effectiveFilter = normalizeFilter(controls.filter, snapshot)
            val facets = computeFacetsInternal(effectiveFilter, snapshot)

            val trimmedQuery = controls.query.trim()
            val filtered = entries
                .asSequence()
                .filter { entry -> matchesQuery(entry, trimmedQuery, categoryMap) }
                .filter { entry -> matchesFilter(entry, effectiveFilter) }
                .toList()

            val sorted = sortEntries(filtered, controls.sortOption)

            val totals = entries
                .filter { !it.ledger.isSold && it.ledger.hasAnyAmount }
                .groupBy { it.ledger.currency }
                .map { (currency, list) ->
                    CurrencyTotal(
                        currency = currency,
                        minor = list.sumOf { it.ledger.netCostMinor.coerceAtLeast(0L) },
                    )
                }
                .filter { it.minor > 0L }
                .sortedWith(compareBy<CurrencyTotal> { it.currency != "CNY" }.thenBy { it.currency })

            val dailyTotals = entries
                .filter { !it.ledger.isSold && (it.ledger.dailyCostMinor ?: 0L) > 0L }
                .groupBy { it.ledger.currency }
                .map { (currency, list) ->
                    CurrencyTotal(
                        currency = currency,
                        minor = list.sumOf { it.ledger.dailyCostMinor ?: 0L },
                    )
                }
                .filter { it.minor > 0L }
                .sortedWith(compareBy<CurrencyTotal> { it.currency != "CNY" }.thenBy { it.currency })

            val coverUrls = items.mapNotNull { item ->
                val raw = item.coverImageHash?.trim().orEmpty()
                if (raw.startsWith("http://") ||
                    raw.startsWith("https://") ||
                    raw.startsWith("file://") ||
                    raw.startsWith("/")
                ) {
                    item.uuid to raw
                } else {
                    null
                }
            }.toMap()

            val availableCategoryIds = facets.categoriesWithCount
                .mapNotNull { (cat, _) -> cat.uuid.toIntOrNull() }

            val visibleIds = sorted.mapTo(HashSet(sorted.size)) { it.item.uuid }
            val effectiveSelectionMode = controls.selection.active && items.isNotEmpty()
            val effectiveSelectedIds = if (effectiveSelectionMode) {
                controls.selection.selectedIds.filterTo(LinkedHashSet()) { it in visibleIds }
            } else {
                emptySet()
            }

            WallUiState(
                loading = false,
                items = sorted,
                totalCount = items.size,
                hasSoldItems = hasSoldItems,
                totals = totals,
                dailyTotals = dailyTotals,
                filter = effectiveFilter,
                facets = facets,
                sortOption = controls.sortOption,
                viewMode = controls.viewMode,
                query = controls.query,
                availableCategoryIds = availableCategoryIds,
                categoryNames = categoryMap,
                coverImageUrls = coverUrls,
                selectionMode = effectiveSelectionMode,
                selectedIds = effectiveSelectedIds,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = WallUiState(),
        )

    /** 实时预览草稿筛选条件命中的物品件数（供 [WallFilterSheet] 底部按钮展示）。 */
    fun previewMatchCount(draft: WallFilterState): Int {
        val snapshot = snapshotState.value
        val trimmedQuery = query.value.trim()
        return snapshot.entries.count { entry ->
            matchesQuery(entry, trimmedQuery, snapshot.categoryMap) &&
                matchesFilter(entry, draft)
        }
    }

    /** 根据草稿筛选条件实时派生分类/品牌/型号联动面数据。 */
    fun computeFacets(draft: WallFilterState): WallFilterFacets =
        computeFacetsInternal(draft, snapshotState.value)

    fun updateFilter(newState: WallFilterState) {
        val snapshot = snapshotState.value
        filter.value = if (snapshot.entries.isEmpty()) {
            newState
        } else {
            normalizeFilter(newState, snapshot)
        }
    }

    fun selectCategory(categoryId: Int?) {
        filter.update { current ->
            normalizeFilter(current.copy(categoryId = categoryId), snapshotState.value)
        }
    }

    fun clearBrand() {
        filter.update { it.copy(brand = null, model = null) }
    }

    fun clearModel() {
        filter.update { it.copy(model = null) }
    }

    fun clearChannel() {
        filter.update { it.copy(channel = null) }
    }

    fun clearStatus() {
        filter.update { current ->
            normalizeFilter(current.copy(status = WallStatusFilter.ALL), snapshotState.value)
        }
    }

    fun resetFilters() {
        filter.value = WallFilterState()
    }

    fun openIntakeActivity() {
        agentTaskManager.openActivitySheet(null)
    }

    fun openIntakeCoverPicker() {
        agentTaskManager.openCoverPicker()
    }

    fun dismissIntakeTask() {
        agentTaskManager.dismissActiveTask()
    }

    fun retryIntakeTask() {
        agentTaskManager.retryActiveTask()
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun onSortSelect(option: WallSortOption) {
        sortOption.value = option
    }

    fun toggleViewMode() {
        viewMode.value = when (viewMode.value) {
            WallViewMode.GRID -> WallViewMode.LIST
            WallViewMode.LIST -> WallViewMode.GRID
        }
    }

    fun enterSelection(initialUuid: String) {
        selectionState.value = WallSelectionState(
            active = true,
            selectedIds = setOf(initialUuid),
        )
    }

    fun toggleSelection(uuid: String) {
        selectionState.update { current ->
            if (!current.active) {
                WallSelectionState(active = true, selectedIds = setOf(uuid))
            } else {
                val next = if (uuid in current.selectedIds) {
                    current.selectedIds - uuid
                } else {
                    current.selectedIds + uuid
                }
                current.copy(selectedIds = next)
            }
        }
    }

    fun toggleSelectAll() {
        val visibleIds = uiState.value.items.mapTo(LinkedHashSet()) { it.item.uuid }
        if (visibleIds.isEmpty()) return
        selectionState.update { current ->
            if (!current.active) return@update current
            val allVisibleSelected = visibleIds.all { it in current.selectedIds }
            current.copy(
                selectedIds = if (allVisibleSelected) emptySet() else visibleIds,
            )
        }
    }

    fun exitSelection() {
        selectionState.value = WallSelectionState()
    }

    fun deleteSelected() {
        if (deletingSelected) return
        val idsToDelete = uiState.value.selectedIds.toList()
        if (idsToDelete.isEmpty()) {
            exitSelection()
            return
        }
        deletingSelected = true
        viewModelScope.launch {
            try {
                val nowMs = Clock.System.now().toEpochMilliseconds()
                idsToDelete.forEach { uuid ->
                    itemRepository.softDelete(uuid, nowMs)
                }
                exitSelection()
            } finally {
                deletingSelected = false
            }
        }
    }

    private fun matchesStatus(entry: WallItemEntry, status: WallStatusFilter): Boolean = when (status) {
        WallStatusFilter.ALL -> true
        WallStatusFilter.ACTIVE -> !entry.ledger.isSold
        WallStatusFilter.SOLD -> entry.ledger.isSold
    }

    private fun matchesQuery(
        entry: WallItemEntry,
        trimmedQuery: String,
        categoryMap: Map<Int, String>,
    ): Boolean {
        if (trimmedQuery.isEmpty()) return true
        val item = entry.item
        return item.name.contains(trimmedQuery, ignoreCase = true) ||
            item.channel?.contains(trimmedQuery, ignoreCase = true) == true ||
            item.notes?.contains(trimmedQuery, ignoreCase = true) == true ||
            item.model?.contains(trimmedQuery, ignoreCase = true) == true ||
            item.brand?.let { BrandNormalizer.brandMatchesQuery(it, trimmedQuery) } == true ||
            item.categoryId?.let { categoryMap[it] }
                ?.contains(trimmedQuery, ignoreCase = true) == true
    }

    private fun matchesFilter(
        entry: WallItemEntry,
        state: WallFilterState,
    ): Boolean {
        if (!matchesStatus(entry, state.status)) return false
        if (state.categoryId != null && entry.item.categoryId != state.categoryId) return false
        if (state.brand != null) {
            val itemBrand = entry.item.brand?.trim()
            if (itemBrand == null || !itemBrand.equals(state.brand, ignoreCase = true)) return false
        }
        if (state.model != null) {
            val itemModel = entry.item.model?.trim()
            if (itemModel == null || !itemModel.equals(state.model, ignoreCase = true)) return false
        }
        if (state.channel != null) {
            val itemChannel = entry.item.channel?.trim()
            if (itemChannel == null || !itemChannel.equals(state.channel, ignoreCase = true)) return false
        }
        return true
    }

    private fun normalizeFilter(
        raw: WallFilterState,
        snapshot: WallDataSnapshot,
    ): WallFilterState {
        if (snapshot.entries.isEmpty()) return WallFilterState()

        val effStatus = if (raw.status == WallStatusFilter.SOLD && !snapshot.hasSoldItems) {
            WallStatusFilter.ALL
        } else {
            raw.status
        }

        val statusEntries = snapshot.entries.filter { matchesStatus(it, effStatus) }
        val effCategoryId = raw.categoryId?.takeIf { catId ->
            statusEntries.any { it.item.categoryId == catId }
        }

        val catEntries = if (effCategoryId == null) {
            statusEntries
        } else {
            statusEntries.filter { it.item.categoryId == effCategoryId }
        }
        val effBrand = raw.brand?.trim()?.takeIf { it.isNotEmpty() }?.let { targetBrand ->
            catEntries.firstOrNull {
                it.item.brand?.trim().equals(targetBrand, ignoreCase = true)
            }?.item?.brand?.trim()
        }

        val effModel = raw.model?.trim()?.takeIf { it.isNotEmpty() }?.let { targetModel ->
            catEntries.firstOrNull {
                (effBrand == null || it.item.brand?.trim().equals(effBrand, ignoreCase = true)) &&
                    it.item.model?.trim().equals(targetModel, ignoreCase = true)
            }?.item?.model?.trim()
        }

        val effChannel = raw.channel?.trim()?.takeIf { it.isNotEmpty() }?.let { targetChannel ->
            catEntries.firstOrNull {
                it.item.channel?.trim().equals(targetChannel, ignoreCase = true)
            }?.item?.channel?.trim()
        }

        return WallFilterState(
            status = effStatus,
            categoryId = effCategoryId,
            brand = effBrand,
            model = effModel,
            channel = effChannel,
        )
    }

    private fun computeFacetsInternal(
        state: WallFilterState,
        snapshot: WallDataSnapshot,
    ): WallFilterFacets {
        val statusEntries = snapshot.entries.filter { matchesStatus(it, state.status) }
        val categoryCounts = statusEntries
            .mapNotNull { it.item.categoryId }
            .groupingBy { it }
            .eachCount()

        val categoriesWithCount = snapshot.sortedCategories.mapNotNull { category ->
            val id = category.uuid.toIntOrNull() ?: return@mapNotNull null
            val count = categoryCounts[id] ?: 0
            if (count > 0) category to count else null
        }

        val categoryEntries = if (state.categoryId == null) {
            statusEntries
        } else {
            statusEntries.filter { it.item.categoryId == state.categoryId }
        }

        val brandsWithCount = categoryEntries
            .mapNotNull { it.item.brand?.trim()?.takeIf { b -> b.isNotEmpty() } }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenBy { it.key.lowercase() },
            )
            .map { it.key to it.value }

        val activeBrand = state.brand?.trim()?.takeIf { it.isNotEmpty() }
        val modelsWithCount = if (activeBrand == null) {
            emptyList()
        } else {
            categoryEntries
                .filter { it.item.brand?.trim().equals(activeBrand, ignoreCase = true) }
                .mapNotNull { it.item.model?.trim()?.takeIf { m -> m.isNotEmpty() } }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Int>> { it.value }
                        .thenBy { it.key.lowercase() },
                )
                .map { it.key to it.value }
        }

        val needsOrganizeCount = snapshot.entries.count { entry ->
            val item = entry.item
            item.categoryId == null || item.categoryId == 1 || item.brand.isNullOrBlank()
        }

        return WallFilterFacets(
            categoriesWithCount = categoriesWithCount,
            brandsWithCount = brandsWithCount,
            modelsWithCount = modelsWithCount,
            needsOrganizeCount = needsOrganizeCount,
        )
    }

    private fun sortEntries(
        entries: List<WallItemEntry>,
        option: WallSortOption,
    ): List<WallItemEntry> = when (option) {
        WallSortOption.LATEST -> entries
        WallSortOption.PURCHASE_DATE -> entries.sortedWith(
            compareByDescending<WallItemEntry> { it.item.purchaseAt != null }
                .thenByDescending { it.item.purchaseAt ?: Long.MIN_VALUE },
        )
        WallSortOption.NET_COST_DESC -> entries.sortedWith(
            compareByDescending<WallItemEntry> { it.ledger.hasAnyAmount }
                .thenByDescending { it.ledger.netCostMinor },
        )
        WallSortOption.DAILY_COST_ASC -> entries.sortedWith(
            compareByDescending<WallItemEntry> { it.ledger.dailyCostMinor != null }
                .thenBy { it.ledger.dailyCostMinor ?: Long.MAX_VALUE },
        )
        WallSortOption.DAILY_COST_DESC -> entries.sortedWith(
            compareByDescending<WallItemEntry> { it.ledger.dailyCostMinor != null }
                .thenByDescending { it.ledger.dailyCostMinor ?: Long.MIN_VALUE },
        )
    }
}

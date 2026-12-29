package com.thingory.feature.wall

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismActivityIndicator
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismDivider
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismIconButton
import com.prismui.components.PrismListRow
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSearchTopBar
import com.prismui.components.PrismSection
import com.prismui.components.PrismSegmentedControl
import com.prismui.components.PrismText
import com.prismui.components.PrismTextButton
import com.prismui.components.PrismTonalButtonGroup
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMetrics
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.CategoryFilterChip
import com.thingory.core.designsystem.ConfirmDialog
import com.thingory.core.designsystem.EmptyState
import com.thingory.core.designsystem.ItemCard
import com.thingory.core.designsystem.ItemLedgerListRow
import com.thingory.core.designsystem.LoadingBlock
import com.thingory.core.designsystem.LocalDockBottomPadding
import com.thingory.core.designsystem.ThingoryTopBar
import com.thingory.core.designsystem.categoryColor
import com.thingory.core.designsystem.formatCompactPrice
import com.thingory.core.designsystem.formatDailyCost
import com.thingory.feature.stock.StockAiScanSheet
import com.thingory.feature.stock.StockBatchEditSheet
import com.thingory.feature.stock.StockContent
import com.thingory.feature.stock.StockDetailSheet
import com.thingory.feature.stock.StockFilter
import com.thingory.feature.stock.StockFormSheet
import com.thingory.feature.stock.StockQuickQuantityDialog
import com.thingory.feature.stock.StockRestockSheet
import com.thingory.feature.stock.StockUiState
import com.thingory.feature.stock.StockViewModel
import com.thingory.feature.subscription.SubscriptionAiScanSheet
import com.thingory.feature.subscription.SubscriptionContent
import com.thingory.feature.subscription.SubscriptionFormSheet
import com.thingory.feature.subscription.SubscriptionUiState
import com.thingory.feature.subscription.SubscriptionViewModel
import com.thingory.shared.domain.AgentTaskKind
import com.thingory.shared.domain.AgentTaskPhase
import com.thingory.shared.domain.AgentTaskState
import com.thingory.shared.domain.StockBatch
import com.thingory.shared.domain.StockEntry
import com.thingory.shared.domain.StockItem
import com.thingory.shared.domain.Subscription
import org.koin.compose.viewmodel.koinViewModel
import org.koin.mp.KoinPlatform

@Composable
fun WallScreen(
    onItemClicked: (String) -> Unit,
    onCaptureClicked: () -> Unit,
    onSettingsClicked: () -> Unit,
    modifier: Modifier = Modifier,
    onStatsClicked: () -> Unit = {},
    onRequestOrganize: () -> Unit = {},
    externalSubTabRequest: Int? = null,
    onExternalSubTabConsumed: () -> Unit = {},
    initialFilter: WallFilterState? = null,
    titleOverride: String? = null,
    onBack: (() -> Unit)? = null,
    viewModel: WallViewModel = koinViewModel(),
    stockViewModel: StockViewModel = koinViewModel(),
    subscriptionViewModel: SubscriptionViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val intakeTasks by viewModel.intakeTasks.collectAsState()
    val stockState by stockViewModel.uiState.collectAsState()
    val subState by subscriptionViewModel.uiState.collectAsState()
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var initialFilterApplied by rememberSaveable { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAddSubscription by remember { mutableStateOf(false) }
    var editingSubscription by remember { mutableStateOf<Subscription?>(null) }
    var showSubscriptionAiScan by remember { mutableStateOf(false) }

    var showAddStock by remember { mutableStateOf(false) }
    var showStockAiScan by remember { mutableStateOf(false) }
    var editingStockItem by remember { mutableStateOf<StockItem?>(null) }
    var detailStockUuid by remember { mutableStateOf<String?>(null) }
    var restockingStockItem by remember { mutableStateOf<StockItem?>(null) }
    var editingStockBatch by remember { mutableStateOf<Pair<StockItem, StockBatch>?>(null) }
    var quickQtyStockUuid by remember { mutableStateOf<String?>(null) }

    val imageLoader = remember { KoinPlatform.getKoin().getOrNull<ImageLoader>() }
    val dockBottomPadding = if (onBack != null) 0.dp else LocalDockBottomPadding.current

    val allVisibleSelected = state.items.isNotEmpty() &&
        state.items.all { it.item.uuid in state.selectedIds }

    LaunchedEffect(initialFilter) {
        if (initialFilter != null && !initialFilterApplied) {
            selectedTab = 0
            viewModel.updateFilter(initialFilter)
            initialFilterApplied = true
        }
    }

    LaunchedEffect(externalSubTabRequest) {
        val targetTab = externalSubTabRequest ?: return@LaunchedEffect
        val clampedTab = targetTab.coerceIn(0, 2)
        selectedTab = clampedTab
        if (clampedTab != 0 && state.selectionMode) {
            showDeleteConfirm = false
            viewModel.exitSelection()
        }
        if (searchActive) {
            viewModel.onQueryChange("")
            stockViewModel.onQueryChange("")
            searchActive = false
        }
        onExternalSubTabConsumed()
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != 0 && state.selectionMode) {
            showDeleteConfirm = false
            viewModel.exitSelection()
        }
    }

    LaunchedEffect(state.selectionMode) {
        if (!state.selectionMode) {
            showDeleteConfirm = false
        }
    }

    val topBarMode = when {
        state.selectionMode -> 2
        searchActive -> 1
        else -> 0
    }

    PrismScaffold(
        modifier = modifier,
        topBar = {
            AnimatedContent(
                targetState = topBarMode,
                transitionSpec = { PrismMotion.fadeTabEnter() togetherWith PrismMotion.fadeTabExit() },
                label = "WallTopBar",
            ) { mode ->
                when (mode) {
                    2 -> WallSelectionTopBar(
                        selectedCount = state.selectedIds.size,
                        allSelected = allVisibleSelected,
                        hasSelectableItems = state.items.isNotEmpty(),
                        onClose = {
                            showDeleteConfirm = false
                            viewModel.exitSelection()
                        },
                        onToggleSelectAll = viewModel::toggleSelectAll,
                    )
                    1 -> PrismSearchTopBar(
                        query = if (selectedTab == 1) stockState.query else state.query,
                        onQueryChange = { q ->
                            if (selectedTab == 1) {
                                stockViewModel.onQueryChange(q)
                            } else {
                                viewModel.onQueryChange(q)
                            }
                        },
                        placeholder = if (selectedTab == 1) "搜索名称、位置或备注" else "搜索名称、品牌或型号",
                        onClose = {
                            if (selectedTab == 1) {
                                stockViewModel.onQueryChange("")
                            } else {
                                viewModel.onQueryChange("")
                                viewModel.exitSelection()
                            }
                            searchActive = false
                        },
                    )
                    else -> if (onBack != null) {
                        ThingoryTopBar(
                            title = titleOverride?.takeIf { it.isNotBlank() } ?: "物品",
                            onBack = onBack,
                            actions = {
                                PrismTonalButtonGroup {
                                    PrismIconButton(
                                        glyph = Glyphs.Search,
                                        onClick = { searchActive = true },
                                        contentDescription = "搜索",
                                        size = 40.dp,
                                        glyphSize = 20.dp,
                                    )
                                    PrismIconButton(
                                        glyph = if (state.viewMode == WallViewMode.GRID) Glyphs.Sort else Glyphs.Grid,
                                        onClick = viewModel::toggleViewMode,
                                        contentDescription = if (state.viewMode == WallViewMode.GRID) "切换为列表视图" else "切换为网格视图",
                                        size = 40.dp,
                                        glyphSize = 20.dp,
                                    )
                                }
                            },
                        )
                    } else {
                        WallCompactTopBar(
                            selectedTab = selectedTab,
                            viewMode = state.viewMode,
                            intakeTasks = intakeTasks,
                            onSelectTab = { tab ->
                                selectedTab = tab
                                if (tab != 0 && state.selectionMode) {
                                    showDeleteConfirm = false
                                    viewModel.exitSelection()
                                }
                                if (searchActive) {
                                    viewModel.onQueryChange("")
                                    stockViewModel.onQueryChange("")
                                    searchActive = false
                                }
                            },
                            onIntakeStatusClick = viewModel::openIntakeActivity,
                            onSearchClick = {
                                if (selectedTab == 2) selectedTab = 0
                                searchActive = true
                            },
                            onToggleViewMode = viewModel::toggleViewMode,
                        )
                    }
                }
            }
        },
        floatingAction = {
            AnimatedContent(
                targetState = state.selectionMode,
                transitionSpec = { PrismMotion.fadeTabEnter() togetherWith PrismMotion.fadeTabExit() },
                label = "WallFloatingAction",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = dockBottomPadding + 14.dp),
            ) { inSelectionMode ->
                if (inSelectionMode) {
                    val selectedCount = state.selectedIds.size
                    PrismFilledButton(
                        text = "删除 ($selectedCount)",
                        glyph = Glyphs.Trash,
                        onClick = { showDeleteConfirm = true },
                        enabled = selectedCount > 0,
                        destructive = true,
                        height = 46.dp,
                    )
                } else {
                    PrismFilledButton(
                        text = when (selectedTab) {
                            0 -> "记一件"
                            1 -> "加囤货"
                            else -> "加订阅"
                        },
                        glyph = Glyphs.Add,
                        onClick = {
                            when (selectedTab) {
                                0 -> onCaptureClicked()
                                1 -> {
                                    editingStockItem = null
                                    showAddStock = true
                                }
                                else -> {
                                    editingSubscription = null
                                    showAddSubscription = true
                                }
                            }
                        },
                        height = 46.dp,
                    )
                }
            }
        },
    ) { scaffoldPadding ->
        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = { PrismMotion.fadeTabEnter() togetherWith PrismMotion.fadeTabExit() },
                label = "WallSubTab",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { tab ->
                when (tab) {
                    0 -> ItemsTab(
                        state = state,
                        imageLoader = imageLoader,
                        onItemClicked = onItemClicked,
                        onEnterSelection = viewModel::enterSelection,
                        onToggleSelection = viewModel::toggleSelection,
                        onCaptureClicked = onCaptureClicked,
                        onSettingsClicked = onSettingsClicked,
                        onStatsClicked = onStatsClicked,
                        onSelectCategory = viewModel::selectCategory,
                        onClearBrand = viewModel::clearBrand,
                        onClearModel = viewModel::clearModel,
                        onClearChannel = viewModel::clearChannel,
                        onClearStatus = viewModel::clearStatus,
                        onResetFilters = viewModel::resetFilters,
                        onFilterClick = { showFilterSheet = true },
                        onSortClick = { showSortSheet = true },
                        bottomClearance = dockBottomPadding + 78.dp,
                        topClearance = scaffoldPadding.calculateTopPadding(),
                        modifier = Modifier.fillMaxSize(),
                    )
                    1 -> StockTab(
                        stockState = stockState,
                        onAddStock = {
                            editingStockItem = null
                            showAddStock = true
                        },
                        onAiScanClicked = { showStockAiScan = true },
                        onEntryClicked = { detailStockUuid = it.item.uuid },
                        onIncrement = { stockViewModel.increment(it) },
                        onDecrement = { stockViewModel.decrement(it) },
                        onQuantityClicked = { quickQtyStockUuid = it.item.uuid },
                        onRestockClicked = { restockingStockItem = it.item },
                        onFilterSelect = stockViewModel::onFilterSelect,
                        onToggleFilter = stockViewModel::toggleFilter,
                        onResetFilter = stockViewModel::resetFilter,
                        bottomClearance = dockBottomPadding + 78.dp,
                        topClearance = scaffoldPadding.calculateTopPadding(),
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> SubscriptionTab(
                        subState = subState,
                        onAddSubscription = {
                            editingSubscription = null
                            showAddSubscription = true
                        },
                        onAiScanClicked = { showSubscriptionAiScan = true },
                        onEditSubscription = { editingSubscription = it },
                        onStatsClicked = onStatsClicked,
                        bottomClearance = dockBottomPadding + 78.dp,
                        topClearance = scaffoldPadding.calculateTopPadding(),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (showDeleteConfirm && state.selectionMode && state.selectedIds.isNotEmpty()) {
        val count = state.selectedIds.size
        ConfirmDialog(
            title = "删除 $count 件物品？",
            text = "将从本机列表中移除。",
            onConfirm = {
                showDeleteConfirm = false
                viewModel.deleteSelected()
            },
            onDismissRequest = { showDeleteConfirm = false },
        )
    }

    if (showSortSheet) {
        WallSortSheet(
            selected = state.sortOption,
            onSelect = { option ->
                viewModel.onSortSelect(option)
                showSortSheet = false
            },
            onDismissRequest = { showSortSheet = false },
        )
    }

    if (showFilterSheet) {
        WallFilterSheet(
            currentFilter = state.filter,
            hasSoldItems = state.hasSoldItems,
            computeFacets = viewModel::computeFacets,
            previewMatchCount = viewModel::previewMatchCount,
            onApply = { nextFilter ->
                viewModel.updateFilter(nextFilter)
                showFilterSheet = false
            },
            onRequestOrganize = {
                showFilterSheet = false
                onRequestOrganize()
            },
            onDismissRequest = { showFilterSheet = false },
        )
    }

    if (showAddSubscription || editingSubscription != null) {
        SubscriptionFormSheet(
            initial = editingSubscription,
            onSave = { sub ->
                subscriptionViewModel.save(sub)
                showAddSubscription = false
                editingSubscription = null
            },
            onSaveLocalImage = subscriptionViewModel::saveLocalImage,
            onSearchWebImages = subscriptionViewModel::searchCoverCandidates,
            onDownloadWebImage = subscriptionViewModel::downloadCoverToLocal,
            onRecognizeImage = subscriptionViewModel::recognizeFromImage,
            onBatchImportDrafts = { drafts ->
                subscriptionViewModel.importRecognizedDrafts(drafts)
                showAddSubscription = false
                editingSubscription = null
            },
            onMarkRenewed = { sub ->
                subscriptionViewModel.save(SubscriptionViewModel.advanceCycle(sub))
                showAddSubscription = false
                editingSubscription = null
            },
            onDelete = { uuid ->
                subscriptionViewModel.delete(uuid)
                showAddSubscription = false
                editingSubscription = null
            },
            onDismissRequest = {
                showAddSubscription = false
                editingSubscription = null
            },
        )
    }

    if (showSubscriptionAiScan) {
        SubscriptionAiScanSheet(
            onRecognizeImage = subscriptionViewModel::recognizeFromImage,
            onImportDrafts = { drafts ->
                subscriptionViewModel.importRecognizedDrafts(drafts)
                showSubscriptionAiScan = false
            },
            onDismissRequest = { showSubscriptionAiScan = false },
        )
    }

    val activeDetailEntry = detailStockUuid?.let { id ->
        stockState.allEntries.firstOrNull { it.item.uuid == id }
    }
    if (activeDetailEntry != null) {
        StockDetailSheet(
            entry = activeDetailEntry,
            onEditItem = {
                detailStockUuid = null
                editingStockItem = activeDetailEntry.item
            },
            onRestock = {
                detailStockUuid = null
                restockingStockItem = activeDetailEntry.item
            },
            onAdjustBatch = { batch, delta ->
                stockViewModel.adjustBatchQuantity(batch, delta)
            },
            onToggleBatchOpened = { batch ->
                stockViewModel.toggleBatchOpened(batch)
            },
            onEditBatch = { batch ->
                detailStockUuid = null
                editingStockBatch = activeDetailEntry.item to batch
            },
            onDeleteBatch = { batchUuid ->
                stockViewModel.deleteBatch(batchUuid)
            },
            onDeleteItem = { itemUuid ->
                detailStockUuid = null
                stockViewModel.deleteItem(itemUuid)
            },
            onDismissRequest = { detailStockUuid = null },
        )
    }

    if (showAddStock || editingStockItem != null) {
        StockFormSheet(
            initial = editingStockItem,
            recentLocations = stockState.recentLocations,
            onSaveNew = { item, batch ->
                stockViewModel.saveNewItem(item, batch)
                showAddStock = false
                editingStockItem = null
            },
            onSaveEdit = { item ->
                stockViewModel.saveItem(item)
                showAddStock = false
                editingStockItem = null
            },
            onSaveLocalImage = stockViewModel::saveLocalImage,
            onSearchWebImages = stockViewModel::searchCoverCandidates,
            onDownloadWebImage = stockViewModel::downloadCoverToLocal,
            onRecognizeImage = stockViewModel::recognizeFromImage,
            onBatchImportDrafts = { drafts ->
                stockViewModel.importRecognizedDrafts(drafts)
                showAddStock = false
                editingStockItem = null
            },
            onDelete = editingStockItem?.let {
                { uuid ->
                    stockViewModel.deleteItem(uuid)
                    showAddStock = false
                    editingStockItem = null
                }
            },
            onDismissRequest = {
                showAddStock = false
                editingStockItem = null
            },
        )
    }

    if (showStockAiScan) {
        StockAiScanSheet(
            onRecognizeImage = stockViewModel::recognizeFromImage,
            onSaveLocalImage = stockViewModel::saveLocalImage,
            onImportDrafts = { drafts, sharedCoverUri ->
                stockViewModel.importRecognizedDrafts(drafts, sharedCoverUri)
                showStockAiScan = false
            },
            onDismissRequest = { showStockAiScan = false },
        )
    }

    val restockItem = restockingStockItem
    if (restockItem != null) {
        StockRestockSheet(
            item = restockItem,
            recentLocations = stockState.recentLocations,
            onConfirm = { amount, expiresAt, unitPriceMinor, location, note ->
                stockViewModel.restock(
                    stockItemUuid = restockItem.uuid,
                    amount = amount,
                    expiresAt = expiresAt,
                    unitPriceMinor = unitPriceMinor,
                    location = location,
                    note = note,
                )
                restockingStockItem = null
            },
            onDismissRequest = { restockingStockItem = null },
        )
    }

    val batchTarget = editingStockBatch
    if (batchTarget != null) {
        StockBatchEditSheet(
            item = batchTarget.first,
            batch = batchTarget.second,
            recentLocations = stockState.recentLocations,
            onSave = { updated ->
                stockViewModel.saveBatch(updated)
                editingStockBatch = null
                detailStockUuid = batchTarget.first.uuid
            },
            onDelete = { batchUuid ->
                stockViewModel.deleteBatch(batchUuid)
                editingStockBatch = null
                detailStockUuid = batchTarget.first.uuid
            },
            onDismissRequest = {
                editingStockBatch = null
                detailStockUuid = batchTarget.first.uuid
            },
        )
    }

    val quickQtyEntry = quickQtyStockUuid?.let { id ->
        stockState.allEntries.firstOrNull { it.item.uuid == id }
    }
    if (quickQtyEntry != null) {
        StockQuickQuantityDialog(
            entry = quickQtyEntry,
            onConfirm = { targetQty ->
                stockViewModel.setQuantity(quickQtyEntry.item.uuid, targetQty)
                quickQtyStockUuid = null
            },
            onDismissRequest = { quickQtyStockUuid = null },
        )
    }
}

@Composable
private fun WallSelectionTopBar(
    selectedCount: Int,
    allSelected: Boolean,
    hasSelectableItems: Boolean,
    onClose: () -> Unit,
    onToggleSelectAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(PrismMetrics.PageToolbarHeight)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PrismIconButton(
                glyph = Glyphs.Close,
                onClick = onClose,
                contentDescription = "退出多选",
                size = 40.dp,
                glyphSize = 20.dp,
            )
            PrismText(
                text = "已选 $selectedCount 项",
                style = PrismTheme.typography.headline,
                color = PrismTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        PrismTextButton(
            text = if (allSelected) "取消全选" else "全选",
            onClick = onToggleSelectAll,
            enabled = hasSelectableItems,
        )
    }
}

@Composable
private fun WallCompactTopBar(
    selectedTab: Int,
    viewMode: WallViewMode,
    intakeTasks: List<AgentTaskState>,
    onSelectTab: (Int) -> Unit,
    onIntakeStatusClick: () -> Unit,
    onSearchClick: () -> Unit,
    onToggleViewMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var lastNonEmptyTasks by remember { mutableStateOf<List<AgentTaskState>>(emptyList()) }
    if (intakeTasks.isNotEmpty()) {
        lastNonEmptyTasks = intakeTasks
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(PrismMetrics.PageToolbarHeight)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        PrismSegmentedControl(
            options = listOf(0, 1, 2),
            selected = selectedTab,
            onSelect = onSelectTab,
            label = {
                when (it) {
                    0 -> "物品"
                    1 -> "囤货"
                    else -> "订阅"
                }
            },
            height = 36.dp,
            modifier = Modifier.width(204.dp),
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnimatedVisibility(
                visible = intakeTasks.isNotEmpty(),
                enter = fadeIn(tween(durationMillis = 180, easing = PrismMotion.EaseOut)) +
                    scaleIn(
                        initialScale = 0.82f,
                        animationSpec = tween(durationMillis = 200, easing = PrismMotion.EaseOut),
                    ),
                exit = fadeOut(tween(durationMillis = 150, easing = PrismMotion.EaseIn)) +
                    scaleOut(
                        targetScale = 0.82f,
                        animationSpec = tween(durationMillis = 150, easing = PrismMotion.EaseIn),
                    ),
            ) {
                val displayTasks = intakeTasks.ifEmpty { lastNonEmptyTasks }
                if (displayTasks.isNotEmpty()) {
                    WallIntakeStatusButton(
                        tasks = displayTasks,
                        onClick = onIntakeStatusClick,
                    )
                }
            }

            PrismTonalButtonGroup {
                PrismIconButton(
                    glyph = Glyphs.Search,
                    onClick = onSearchClick,
                    contentDescription = "搜索",
                    size = 40.dp,
                    glyphSize = 20.dp,
                )
                if (selectedTab == 0) {
                    PrismIconButton(
                        glyph = if (viewMode == WallViewMode.GRID) Glyphs.Sort else Glyphs.Grid,
                        onClick = onToggleViewMode,
                        contentDescription = if (viewMode == WallViewMode.GRID) "切换为列表视图" else "切换为网格视图",
                        size = 40.dp,
                        glyphSize = 20.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun WallIntakeStatusButton(
    tasks: List<AgentTaskState>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val totalCount = tasks.size
    val runningCount = tasks.count { it.isRunning }
    val hasReadyForCoverPick = tasks.any { it.phase == AgentTaskPhase.READY_FOR_COVER_PICK }
    val hasFailed = tasks.any { it.phase == AgentTaskPhase.FAILED }
    val hasCompleted = tasks.any { it.phase == AgentTaskPhase.COMPLETED }

    val containerColor = when {
        runningCount > 0 -> colorScheme.primary.copy(alpha = if (colorScheme.isDark) 0.18f else 0.12f)
        hasReadyForCoverPick ->
            colorScheme.primary.copy(alpha = if (colorScheme.isDark) 0.22f else 0.14f)
        hasFailed ->
            colorScheme.statusFills.error.copy(alpha = if (colorScheme.isDark) 0.18f else 0.12f)
        hasCompleted ->
            colorScheme.statusFills.success.copy(alpha = if (colorScheme.isDark) 0.18f else 0.12f)
        else ->
            colorScheme.statusFills.warning.copy(alpha = if (colorScheme.isDark) 0.18f else 0.12f)
    }

    val badgeContainerColor = when {
        runningCount > 0 || hasReadyForCoverPick -> colorScheme.primary
        hasFailed -> colorScheme.statusFills.error
        hasCompleted -> colorScheme.statusFills.success
        else -> colorScheme.statusFills.warning
    }
    val badgeContentColor = when {
        runningCount > 0 || hasReadyForCoverPick -> colorScheme.onPrimary
        else -> Color.White
    }

    val hasOrganizeTask = tasks.any { it.kind == AgentTaskKind.ORGANIZE }
    val taskLabel = if (hasOrganizeTask && tasks.all { it.kind == AgentTaskKind.ORGANIZE }) {
        "整理任务"
    } else if (hasOrganizeTask) {
        "AI 任务"
    } else {
        "入库任务"
    }
    val contentDescription = when {
        runningCount > 0 && totalCount > 1 -> "$runningCount 个${taskLabel}进行中，共 $totalCount 个任务，点击查看"
        runningCount > 0 -> "${taskLabel}进行中，点击查看状态"
        hasReadyForCoverPick && totalCount > 1 -> "有入库任务可挑选封面，共 $totalCount 个任务，点击查看"
        hasReadyForCoverPick -> "识别完成，点击查看入库状态与挑选封面"
        hasFailed && totalCount > 1 -> "有${taskLabel}失败，共 $totalCount 个任务，点击查看"
        hasFailed -> "${taskLabel}失败，点击查看原因"
        hasCompleted && totalCount > 1 -> "$totalCount 个${taskLabel}已完成，点击查看"
        hasCompleted -> "${taskLabel}已完成，点击查看状态"
        totalCount > 1 -> "查看 $totalCount 个${taskLabel}状态"
        else -> "${taskLabel}已取消，点击查看详情"
    }

    Box(modifier = modifier.size(40.dp)) {
        PressSurface(
            onClick = onClick,
            shape = AppShape.Circle,
            look = PressLook.Tint,
            role = Role.Button,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(containerColor, CircleShape)
                .semantics { this.contentDescription = contentDescription },
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    runningCount > 0 -> {
                        PrismActivityIndicator(
                            size = 16.dp,
                            color = colorScheme.primary,
                        )
                    }
                    hasReadyForCoverPick -> {
                        GlyphIcon(
                            glyph = Glyphs.Sparkles,
                            size = 19.dp,
                            color = colorScheme.primary,
                        )
                        if (totalCount == 1) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 7.dp, end = 7.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.primary, CircleShape),
                            )
                        }
                    }
                    hasFailed -> {
                        GlyphIcon(
                            glyph = Glyphs.Warning,
                            size = 19.dp,
                            color = colorScheme.statusFills.error,
                        )
                    }
                    hasCompleted -> {
                        GlyphIcon(
                            glyph = Glyphs.CheckCircle,
                            size = 19.dp,
                            color = colorScheme.statusFills.success,
                            fill = 1f,
                        )
                    }
                    else -> {
                        GlyphIcon(
                            glyph = Glyphs.Warning,
                            size = 19.dp,
                            color = colorScheme.statusFills.warning,
                        )
                    }
                }
            }
        }

        if (totalCount > 1) {
            val badgeText = if (totalCount > 99) "99+" else totalCount.toString()
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-2).dp)
                    .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                    .clip(CircleShape)
                    .background(badgeContainerColor, CircleShape)
                    .border(
                        width = 1.5.dp,
                        color = SurfaceLevel.Page.colorOf(colorScheme),
                        shape = CircleShape,
                    )
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                PrismText(
                    text = badgeText,
                    style = typography.caption2.copy(
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = badgeContentColor,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ItemsTab(
    state: WallUiState,
    imageLoader: ImageLoader?,
    onItemClicked: (String) -> Unit,
    onEnterSelection: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onCaptureClicked: () -> Unit,
    onSettingsClicked: () -> Unit,
    onStatsClicked: () -> Unit,
    onSelectCategory: (Int?) -> Unit,
    onClearBrand: () -> Unit,
    onClearModel: () -> Unit,
    onClearChannel: () -> Unit,
    onClearStatus: () -> Unit,
    onResetFilters: () -> Unit,
    onFilterClick: () -> Unit,
    onSortClick: () -> Unit,
    bottomClearance: Dp,
    topClearance: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current

    when {
        state.loading -> LoadingBlock(
            modifier = modifier.padding(top = topClearance),
        )

        state.totalCount == 0 -> EmptyWallContent(
            onCaptureClicked = onCaptureClicked,
            onSettingsClicked = onSettingsClicked,
            bottomClearance = bottomClearance,
            modifier = modifier.padding(top = topClearance),
        )

        state.viewMode == WallViewMode.GRID -> LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topClearance + 6.dp,
                bottom = bottomClearance,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "wall_header") {
                WallHeaderSection(
                    state = state,
                    onStatsClicked = onStatsClicked,
                    onSelectCategory = onSelectCategory,
                    onClearBrand = onClearBrand,
                    onClearModel = onClearModel,
                    onClearChannel = onClearChannel,
                    onClearStatus = onClearStatus,
                    onFilterClick = onFilterClick,
                    onSortClick = onSortClick,
                )
            }

            if (state.items.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "wall_empty_match") {
                    EmptyState(
                        glyph = Glyphs.Search,
                        title = "无匹配物品",
                        ctaLabel = if (state.filter.hasAnyFilter) "重置筛选" else null,
                        onCta = if (state.filter.hasAnyFilter) onResetFilters else null,
                    )
                }
            } else {
                items(state.items, key = { it.item.uuid }) { entry ->
                    val item = entry.item
                    val ledger = entry.ledger
                    val isSelected = state.selectionMode && item.uuid in state.selectedIds
                    ItemCard(
                        name = item.name,
                        priceMinor = ledger.netCostMinor.takeIf { ledger.hasAnyAmount },
                        currency = ledger.currency,
                        imageUrl = state.coverImageUrls[item.uuid],
                        imageLoader = imageLoader,
                        categoryColor = item.categoryId?.let(::categoryColor),
                        categoryName = item.categoryId?.let { state.categoryNames[it] },
                        isSold = ledger.isSold,
                        selectionMode = state.selectionMode,
                        selected = isSelected,
                        onClick = {
                            if (state.selectionMode) {
                                onToggleSelection(item.uuid)
                            } else {
                                onItemClicked(item.uuid)
                            }
                        },
                        onLongClick = if (state.selectionMode) {
                            null
                        } else {
                            {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onEnterSelection(item.uuid)
                            }
                        },
                    )
                }
            }
        }

        else -> LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = topClearance + 6.dp,
                bottom = bottomClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = modifier.fillMaxSize(),
        ) {
            item(key = "wall_header") {
                WallHeaderSection(
                    state = state,
                    onStatsClicked = onStatsClicked,
                    onSelectCategory = onSelectCategory,
                    onClearBrand = onClearBrand,
                    onClearModel = onClearModel,
                    onClearChannel = onClearChannel,
                    onClearStatus = onClearStatus,
                    onFilterClick = onFilterClick,
                    onSortClick = onSortClick,
                )
            }

            if (state.items.isEmpty()) {
                item(key = "wall_empty_match") {
                    EmptyState(
                        glyph = Glyphs.Search,
                        title = "无匹配物品",
                        ctaLabel = if (state.filter.hasAnyFilter) "重置筛选" else null,
                        onCta = if (state.filter.hasAnyFilter) onResetFilters else null,
                    )
                }
            } else {
                items(state.items, key = { it.item.uuid }) { entry ->
                    val item = entry.item
                    val ledger = entry.ledger
                    val categoryName = item.categoryId?.let { state.categoryNames[it] }
                    val brandModelText = listOfNotNull(
                        item.brand?.trim()?.takeIf { it.isNotEmpty() },
                        item.model?.trim()?.takeIf { it.isNotEmpty() },
                    ).joinToString(" ").takeIf { it.isNotEmpty() }
                    val subtitle = listOfNotNull(
                        categoryName,
                        brandModelText ?: item.channel?.trim()?.takeIf { it.isNotEmpty() },
                    ).joinToString(" · ")
                    val priceText = if (ledger.hasAnyAmount) {
                        formatCompactPrice(ledger.netCostMinor, ledger.currency)
                    } else {
                        "—"
                    }

                    val isSelected = state.selectionMode && item.uuid in state.selectedIds
                    ItemLedgerListRow(
                        name = item.name,
                        priceText = priceText,
                        subtitle = subtitle,
                        imageUrl = state.coverImageUrls[item.uuid],
                        imageLoader = imageLoader,
                        categoryColor = item.categoryId?.let(::categoryColor),
                        isSold = ledger.isSold,
                        selectionMode = state.selectionMode,
                        selected = isSelected,
                        onClick = {
                            if (state.selectionMode) {
                                onToggleSelection(item.uuid)
                            } else {
                                onItemClicked(item.uuid)
                            }
                        },
                        onLongClick = if (state.selectionMode) {
                            null
                        } else {
                            {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onEnterSelection(item.uuid)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WallHeaderSection(
    state: WallUiState,
    onStatsClicked: () -> Unit,
    onSelectCategory: (Int?) -> Unit,
    onClearBrand: () -> Unit,
    onClearModel: () -> Unit,
    onClearChannel: () -> Unit,
    onClearStatus: () -> Unit,
    onFilterClick: () -> Unit,
    onSortClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        WallLedgerHeaderCard(
            state = state,
            onStatsClicked = if (state.selectionMode) null else onStatsClicked,
        )

        WallFilterSortBar(
            state = state,
            onSelectCategory = onSelectCategory,
            onClearBrand = onClearBrand,
            onClearModel = onClearModel,
            onClearChannel = onClearChannel,
            onClearStatus = onClearStatus,
            onFilterClick = onFilterClick,
            onSortClick = onSortClick,
        )
    }
}

@Composable
private fun WallLedgerHeaderCard(
    state: WallUiState,
    onStatsClicked: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val primaryTotal = state.totals.firstOrNull()
    val secondaryTotals = state.totals.drop(1)
    val primaryDaily = state.dailyTotals.firstOrNull()
    val secondaryDaily = state.dailyTotals.drop(1)

    PrismCard(
        shape = AppShape.ListGroup,
        level = SurfaceLevel.Card,
        onClick = onStatsClicked,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PrismText(
                    text = "总投入",
                    style = typography.caption1Emphasized,
                    color = colorScheme.onSurfaceVariant,
                )
                if (primaryTotal == null) {
                    PrismText(
                        text = "—",
                        style = typography.title2Emphasized,
                        color = colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PrismText(
                            text = formatCompactPrice(primaryTotal.minor, primaryTotal.currency),
                            style = typography.title2Emphasized,
                            color = colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (secondaryTotals.isNotEmpty()) {
                            PrismText(
                                text = secondaryTotals.joinToString(" ") { total ->
                                    "+${formatCompactPrice(total.minor, total.currency)}"
                                },
                                style = typography.caption1,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PrismText(
                    text = "日均",
                    style = typography.caption1Emphasized,
                    color = colorScheme.onSurfaceVariant,
                )
                if (primaryDaily == null) {
                    PrismText(
                        text = "—",
                        style = typography.title3Emphasized,
                        color = colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PrismText(
                            text = formatDailyCost(primaryDaily.minor, primaryDaily.currency),
                            style = typography.title3Emphasized,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (secondaryDaily.isNotEmpty()) {
                            PrismText(
                                text = secondaryDaily.joinToString(" ") { total ->
                                    "+${formatDailyCost(total.minor, total.currency)}"
                                },
                                style = typography.caption2,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WallFilterSortBar(
    state: WallUiState,
    onSelectCategory: (Int?) -> Unit,
    onClearBrand: () -> Unit,
    onClearModel: () -> Unit,
    onClearChannel: () -> Unit,
    onClearStatus: () -> Unit,
    onFilterClick: () -> Unit,
    onSortClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.filter.status != WallStatusFilter.ALL) {
                item(key = "active_status") {
                    PrismChip(
                        label = state.filter.status.label,
                        selected = true,
                        onClick = onClearStatus,
                        onDismiss = onClearStatus,
                    )
                }
            }
            state.filter.brand?.let { activeBrand ->
                item(key = "active_brand") {
                    PrismChip(
                        label = activeBrand,
                        selected = true,
                        onClick = onClearBrand,
                        onDismiss = onClearBrand,
                    )
                }
            }
            state.filter.model?.let { activeModel ->
                item(key = "active_model") {
                    PrismChip(
                        label = activeModel,
                        selected = true,
                        onClick = onClearModel,
                        onDismiss = onClearModel,
                    )
                }
            }
            state.filter.channel?.let { activeChannel ->
                item(key = "active_channel") {
                    PrismChip(
                        label = activeChannel,
                        selected = true,
                        onClick = onClearChannel,
                        onDismiss = onClearChannel,
                    )
                }
            }
            item(key = "filter_all") {
                CategoryFilterChip(
                    label = "全部",
                    selected = state.filter.categoryId == null,
                    onClick = { onSelectCategory(null) },
                )
            }
            items(state.facets.categoriesWithCount, key = { (cat, _) -> "cat_${cat.uuid}" }) { (category, _) ->
                val categoryId = category.uuid.toIntOrNull() ?: return@items
                val isSelected = state.filter.categoryId == categoryId
                CategoryFilterChip(
                    label = category.name,
                    selected = isSelected,
                    onClick = {
                        onSelectCategory(if (isSelected) null else categoryId)
                    },
                    dotColor = categoryColor(categoryId),
                )
            }
        }

        FilterPillButton(
            activeCount = state.filter.activeAdvancedCount,
            onClick = onFilterClick,
        )

        SortPillButton(
            option = state.sortOption,
            onClick = onSortClick,
        )
    }
}

@Composable
private fun FilterPillButton(
    activeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val hasActive = activeCount > 0
    val bgColor = if (hasActive) {
        colorScheme.primaryContainer
    } else {
        PrismTheme.raisedSurfaceLevel.colorOf(colorScheme)
    }
    val fgColor = if (hasActive) {
        colorScheme.onPrimaryContainer
    } else {
        colorScheme.onSurface
    }

    PressSurface(
        onClick = onClick,
        shape = AppShape.Full,
        look = PressLook.Ink,
        modifier = modifier
            .height(36.dp)
            .background(bgColor, AppShape.Full),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            GlyphIcon(
                glyph = Glyphs.Filter,
                size = 14.dp,
                color = fgColor,
            )
            PrismText(
                text = if (hasActive) "筛选 · $activeCount" else "筛选",
                style = typography.footnoteEmphasized,
                color = fgColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SortPillButton(
    option: WallSortOption,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val isCustomSort = option != WallSortOption.LATEST
    val bgColor = if (isCustomSort) {
        colorScheme.primaryContainer
    } else {
        PrismTheme.raisedSurfaceLevel.colorOf(colorScheme)
    }
    val fgColor = if (isCustomSort) {
        colorScheme.onPrimaryContainer
    } else {
        colorScheme.onSurface
    }

    PressSurface(
        onClick = onClick,
        shape = AppShape.Full,
        look = PressLook.Ink,
        modifier = modifier
            .height(36.dp)
            .background(bgColor, AppShape.Full),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            GlyphIcon(
                glyph = Glyphs.Sort,
                size = 14.dp,
                color = fgColor,
            )
            PrismText(
                text = option.label,
                style = typography.footnoteEmphasized,
                color = fgColor,
                maxLines = 1,
            )
            GlyphIcon(
                glyph = Glyphs.ChevronDown,
                size = 12.dp,
                color = fgColor.copy(alpha = 0.75f),
            )
        }
    }
}

@Composable
private fun WallSortSheet(
    selected: WallSortOption,
    onSelect: (WallSortOption) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val options = WallSortOption.entries

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "排序方式",
    ) {
        PrismSection {
            options.forEachIndexed { index, option ->
                val isSelected = option == selected
                PrismListRow(
                    title = option.label,
                    onClick = { onSelect(option) },
                    trailing = if (isSelected) {
                        {
                            GlyphIcon(
                                glyph = Glyphs.Check,
                                size = 18.dp,
                                color = colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                )
                if (index < options.lastIndex) {
                    PrismDivider(startIndent = 16.dp)
                }
            }
        }
    }
}

@Composable
private fun StockTab(
    stockState: StockUiState,
    onAddStock: () -> Unit,
    onAiScanClicked: () -> Unit,
    onEntryClicked: (StockEntry) -> Unit,
    onIncrement: (StockEntry) -> Unit,
    onDecrement: (StockEntry) -> Unit,
    onQuantityClicked: (StockEntry) -> Unit,
    onRestockClicked: (StockEntry) -> Unit,
    onFilterSelect: (StockFilter) -> Unit,
    onToggleFilter: (StockFilter) -> Unit,
    onResetFilter: () -> Unit,
    bottomClearance: Dp,
    topClearance: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    StockContent(
        state = stockState,
        onAddClicked = onAddStock,
        onEntryClicked = onEntryClicked,
        onIncrement = onIncrement,
        onDecrement = onDecrement,
        onQuantityClicked = onQuantityClicked,
        onRestockClicked = onRestockClicked,
        onFilterSelect = onFilterSelect,
        onToggleFilter = onToggleFilter,
        onResetFilter = onResetFilter,
        onAiScanClicked = onAiScanClicked,
        bottomClearance = bottomClearance,
        topClearance = topClearance,
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    )
}

@Composable
private fun SubscriptionTab(
    subState: SubscriptionUiState,
    onAddSubscription: () -> Unit,
    onAiScanClicked: () -> Unit,
    onEditSubscription: (Subscription) -> Unit,
    onStatsClicked: () -> Unit,
    bottomClearance: Dp,
    topClearance: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    SubscriptionContent(
        state = subState,
        onAddClicked = onAddSubscription,
        onItemClicked = onEditSubscription,
        onStatsClicked = onStatsClicked,
        onAiScanClicked = onAiScanClicked,
        bottomClearance = bottomClearance,
        topClearance = topClearance,
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    )
}

@Composable
private fun EmptyWallContent(
    onCaptureClicked: () -> Unit,
    onSettingsClicked: () -> Unit,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomClearance),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        EmptyState(
            glyph = Glyphs.Archive,
            title = "还没有物品",
            ctaLabel = "记一件",
            onCta = onCaptureClicked,
        )
        Spacer(Modifier.height(8.dp))
        PrismTextButton(
            text = "配置 AI",
            onClick = onSettingsClicked,
        )
    }
}

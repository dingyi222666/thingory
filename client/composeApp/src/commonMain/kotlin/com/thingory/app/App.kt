package com.thingory.app

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.savedstate.read
import com.prismui.components.BannerLevel
import com.prismui.components.NavigationDockItem
import com.prismui.components.PrismBannerHost
import com.prismui.components.PrismNavigationDock
import com.prismui.components.rememberPrismBannerHostState
import com.prismui.icons.Glyphs
import com.prismui.theme.ColorStyle
import com.prismui.theme.PrismMetrics
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.app.di.appModules
import com.thingory.core.database.CategoryDao
import com.thingory.core.database.ItemDao
import com.thingory.core.database.backfillLegacyBrandModelIfNeeded
import com.thingory.core.database.seedDefaultCategoriesIfEmpty
import com.thingory.core.designsystem.LocalDockBottomPadding
import com.thingory.core.designsystem.ThingoryAppearanceState
import com.thingory.core.designsystem.ThingoryTheme
import com.thingory.feature.capture.AgentActivitySheet
import com.thingory.feature.capture.CoverCandidatePickerSheet
import com.thingory.feature.capture.OrganizeLaunchSheet
import com.thingory.feature.capture.OrganizeReportSheet
import com.thingory.feature.capture.QuickCaptureSheet
import com.thingory.feature.detail.DetailScreen
import com.thingory.feature.detail.DetailTagFilter
import com.thingory.feature.settings.AboutScreen
import com.thingory.feature.settings.AppearanceScreen
import com.thingory.feature.settings.BackupScreen
import com.thingory.feature.settings.LicensesScreen
import com.thingory.feature.settings.LlmConfigScreen
import com.thingory.feature.settings.SettingsScreen
import com.thingory.feature.settings.WebSearchConfigScreen
import com.thingory.feature.stats.StatsScreen
import com.thingory.feature.wall.WallFilterState
import com.thingory.feature.wall.WallScreen
import com.thingory.feature.wall.WallStatusFilter
import com.thingory.feature.wishlist.WishlistScreen
import com.thingory.shared.domain.AgentSheetMode
import com.thingory.shared.domain.AgentTaskKind
import com.thingory.shared.domain.AppearanceConfig
import com.thingory.shared.domain.Item
import com.thingory.shared.repository.AgentTaskManager
import com.thingory.shared.repository.AppearanceRepository
import com.thingory.shared.repository.ItemRepository
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch
import org.koin.compose.KoinApplication
import org.koin.compose.koinInject
import org.koin.core.module.Module
import org.koin.dsl.koinConfiguration

object Routes {
    const val WALL = "wall"
    const val WALL_FILTERED =
        "wall/filtered?categoryId={categoryId}&brand={brand}&model={model}&channel={channel}&sold={sold}&title={title}"
    const val STATS = "stats"
    const val WISHLIST = "wishlist"
    const val SETTINGS = "settings"
    const val DETAIL = "detail/{id}"
    const val SETTINGS_LLM = "settings/llm"
    const val SETTINGS_WEB_SEARCH = "settings/web-search"
    const val SETTINGS_APPEARANCE = "settings/appearance"
    const val SETTINGS_BACKUP = "settings/backup"
    const val SETTINGS_ABOUT = "settings/about"
    const val SETTINGS_LICENSES = "settings/licenses"

    fun detail(id: String): String = "detail/$id"

    fun wallFiltered(tag: DetailTagFilter): String {
        val categoryId = (tag as? DetailTagFilter.Category)?.categoryId ?: -1
        val brand = when (tag) {
            is DetailTagFilter.Brand -> tag.brand
            is DetailTagFilter.Model -> tag.brand.orEmpty()
            else -> ""
        }
        val model = (tag as? DetailTagFilter.Model)?.model.orEmpty()
        val channel = (tag as? DetailTagFilter.Channel)?.channel.orEmpty()
        val sold = tag is DetailTagFilter.Sold
        val title = when (tag) {
            is DetailTagFilter.Category -> tag.label
            is DetailTagFilter.Brand -> tag.brand
            is DetailTagFilter.Model -> tag.model
            is DetailTagFilter.Channel -> tag.channel
            DetailTagFilter.Sold -> "已出手"
        }
        return "wall/filtered" +
            "?categoryId=$categoryId" +
            "&brand=${encodeRouteQueryValue(brand)}" +
            "&model=${encodeRouteQueryValue(model)}" +
            "&channel=${encodeRouteQueryValue(channel)}" +
            "&sold=$sold" +
            "&title=${encodeRouteQueryValue(title)}"
    }
}

private val dockItems = listOf(
    NavigationDockItem(id = Routes.WALL, label = "家当", glyph = Glyphs.Grid),
    NavigationDockItem(id = Routes.WISHLIST, label = "心愿", glyph = Glyphs.Heart),
    NavigationDockItem(id = Routes.STATS, label = "统计", glyph = Glyphs.DataUsage),
    NavigationDockItem(id = Routes.SETTINGS, label = "设置", glyph = Glyphs.Settings),
)

private val dockRoutes = setOf(Routes.WALL, Routes.WISHLIST, Routes.STATS, Routes.SETTINGS)

@Composable
fun App(extraModules: List<Module> = emptyList()) {
    KoinApplication(configuration = koinConfiguration(declaration = { modules(appModules + extraModules) }), content = {
        val categoryDao = koinInject<CategoryDao>()
        val itemDao = koinInject<ItemDao>()
        val itemRepository = koinInject<ItemRepository>()
        val appearanceRepository = koinInject<AppearanceRepository>()
        val agentTaskManager = koinInject<AgentTaskManager>()
        val appearanceConfig by appearanceRepository.appearance.collectAsState(initial = AppearanceConfig())
        val agentTasks by agentTaskManager.tasks.collectAsState()
        val organizeSnapshots by agentTaskManager.organizeSnapshots.collectAsState()
        val selectedAgentTaskId by agentTaskManager.selectedTaskId.collectAsState()
        val activeAgentTask by agentTaskManager.activeTask.collectAsState()
        val agentSheetMode by agentTaskManager.sheetMode.collectAsState()
        val appearanceState = remember { ThingoryAppearanceState() }

        LaunchedEffect(Unit) {
            seedDefaultCategoriesIfEmpty(categoryDao)
            backfillLegacyBrandModelIfNeeded(itemDao)
        }

        LaunchedEffect(appearanceConfig) {
            appearanceState.seedColor = Color(appearanceConfig.seedColorArgb)
            appearanceState.colorStyle = ColorStyle.entries.firstOrNull {
                it.name == appearanceConfig.colorStyleName
            } ?: ColorStyle.Vivid
            appearanceState.pureBlack = appearanceConfig.pureBlack
            appearanceState.liquidGlass = appearanceConfig.liquidGlass
            appearanceState.darkModeOverride = appearanceConfig.darkModeOverride
        }

        ThingoryTheme(appearance = appearanceState) {
            val navController = rememberNavController()
            val backStackEntry by navController.currentBackStackEntryAsState()
            val visibleEntries by navController.visibleEntries.collectAsState()
            val currentRoute = backStackEntry?.destination?.route
            val previousEntryId = navController.previousBackStackEntry?.id
            val hasSecondaryVisible = visibleEntries.any { entry ->
                val route = entry.destination.route
                route != null && route !in dockRoutes
            }
            val scope = rememberCoroutineScope()
            val bannerHostState = rememberPrismBannerHostState()

            var openCaptureOnWall by remember { mutableStateOf(false) }
            var requestedWallSubTab by remember { mutableStateOf<Int?>(null) }
            var showOrganizeLaunchSheet by remember { mutableStateOf(false) }

            val selectedDockIndex = dockItems.indexOfFirst { it.id == currentRoute }
            val showBottomDock = selectedDockIndex >= 0
            var lastDockIndex by remember { mutableIntStateOf(0) }
            if (selectedDockIndex >= 0 && selectedDockIndex != lastDockIndex) {
                lastDockIndex = selectedDockIndex
            }

            fun switchDockTab(target: String) {
                if (navController.currentBackStackEntry?.destination?.route == target) {
                    return
                }
                navController.navigate(target) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }

            fun safeBack(fromEntry: NavBackStackEntry? = null) {
                val current = navController.currentBackStackEntry
                if (fromEntry != null && current?.id != fromEntry.id) {
                    return
                }
                if (navController.previousBackStackEntry != null) {
                    navController.popBackStack()
                }
            }

            val pageBackground = SurfaceLevel.Page.colorOf(PrismTheme.colorScheme)
            val dockBottomClearance = PrismMetrics.FloatingBarHeight + 28.dp

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(pageBackground),
            ) {
                CompositionLocalProvider(LocalDockBottomPadding provides dockBottomClearance) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.WALL,
                        modifier = Modifier.fillMaxSize(),
                        enterTransition = {
                            val fromDock = initialState.destination.route in dockRoutes
                            val toDock = targetState.destination.route in dockRoutes
                            if (fromDock && toDock) PrismMotion.fadeTabEnter() else PrismMotion.cardPushEnter()
                        },
                        exitTransition = {
                            val fromDock = initialState.destination.route in dockRoutes
                            val toDock = targetState.destination.route in dockRoutes
                            if (fromDock && toDock) PrismMotion.fadeTabExit() else PrismMotion.cardPushExit()
                        },
                        popEnterTransition = {
                            val fromDock = initialState.destination.route in dockRoutes
                            val toDock = targetState.destination.route in dockRoutes
                            if (fromDock && toDock) PrismMotion.fadeTabEnter() else PrismMotion.cardPopEnter()
                        },
                        popExitTransition = {
                            val fromDock = initialState.destination.route in dockRoutes
                            val toDock = targetState.destination.route in dockRoutes
                            if (fromDock && toDock) PrismMotion.fadeTabExit() else PrismMotion.cardPopExit()
                        },
                        predictivePopEnterTransition = { _ ->
                            val fromDock = initialState.destination.route in dockRoutes
                            val toDock = targetState.destination.route in dockRoutes
                            if (fromDock && toDock) PrismMotion.fadeTabEnter() else PrismMotion.cardPopEnter()
                        },
                        predictivePopExitTransition = { _ ->
                            val fromDock = initialState.destination.route in dockRoutes
                            val toDock = targetState.destination.route in dockRoutes
                            if (fromDock && toDock) PrismMotion.fadeTabExit() else PrismMotion.cardPopExit()
                        },
                    ) {
                        composable(Routes.WALL) {
                            PrimaryPageScrimContainer(hasSecondaryVisible = hasSecondaryVisible) {
                                var showQuickCapture by rememberSaveable { mutableStateOf(false) }

                                LaunchedEffect(openCaptureOnWall) {
                                    if (openCaptureOnWall) {
                                        showQuickCapture = true
                                        openCaptureOnWall = false
                                    }
                                }

                                WallScreen(
                                    onItemClicked = { id -> navController.navigate(Routes.detail(id)) },
                                    onCaptureClicked = { showQuickCapture = true },
                                    onSettingsClicked = { navController.navigate(Routes.SETTINGS_LLM) },
                                    onStatsClicked = { switchDockTab(Routes.STATS) },
                                    onRequestOrganize = { showOrganizeLaunchSheet = true },
                                    externalSubTabRequest = requestedWallSubTab,
                                    onExternalSubTabConsumed = { requestedWallSubTab = null },
                                )

                                if (showQuickCapture) {
                                    QuickCaptureSheet(
                                        onDismissRequest = { showQuickCapture = false },
                                        onConfigureAi = { navController.navigate(Routes.SETTINGS_LLM) },
                                        onRequestOrganize = { showOrganizeLaunchSheet = true },
                                    )
                                }
                            }
                        }
                        composable(Routes.STATS) {
                            PrimaryPageScrimContainer(hasSecondaryVisible = hasSecondaryVisible) {
                                StatsScreen(
                                    onItemClicked = { id -> navController.navigate(Routes.detail(id)) },
                                    onAddFirstItem = {
                                        openCaptureOnWall = true
                                        switchDockTab(Routes.WALL)
                                    },
                                    onOpenSubscriptions = {
                                        requestedWallSubTab = 2
                                        switchDockTab(Routes.WALL)
                                    },
                                )
                            }
                        }
                        composable(
                            route = Routes.WALL_FILTERED,
                            arguments = listOf(
                                navArgument("categoryId") {
                                    type = NavType.IntType
                                    defaultValue = -1
                                },
                                navArgument("brand") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                                navArgument("model") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                                navArgument("channel") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                                navArgument("sold") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                },
                                navArgument("title") {
                                    type = NavType.StringType
                                    defaultValue = ""
                                },
                            ),
                        ) { entry ->
                            val initialFilter = remember(entry.id) {
                                val catId = entry.arguments?.read { getInt("categoryId") }?.takeIf { it >= 0 }
                                val brand = entry.arguments?.read { getStringOrNull("brand") }
                                    ?.trim()?.takeIf { it.isNotEmpty() }
                                val model = entry.arguments?.read { getStringOrNull("model") }
                                    ?.trim()?.takeIf { it.isNotEmpty() }
                                val channel = entry.arguments?.read { getStringOrNull("channel") }
                                    ?.trim()?.takeIf { it.isNotEmpty() }
                                val sold = entry.arguments?.read { getBoolean("sold") } == true
                                WallFilterState(
                                    status = if (sold) WallStatusFilter.SOLD else WallStatusFilter.ALL,
                                    categoryId = catId,
                                    brand = brand,
                                    model = model,
                                    channel = channel,
                                )
                            }
                            val titleOverride = remember(entry.id) {
                                entry.arguments?.read { getStringOrNull("title") }
                                    ?.trim()?.takeIf { it.isNotEmpty() }
                            }
                            SecondaryPage(
                                entry = entry,
                                previousEntryId = previousEntryId,
                            ) {
                                var showQuickCapture by rememberSaveable { mutableStateOf(false) }

                                WallScreen(
                                    onItemClicked = { id -> navController.navigate(Routes.detail(id)) },
                                    onCaptureClicked = { showQuickCapture = true },
                                    onSettingsClicked = { navController.navigate(Routes.SETTINGS_LLM) },
                                    onStatsClicked = { switchDockTab(Routes.STATS) },
                                    onRequestOrganize = { showOrganizeLaunchSheet = true },
                                    initialFilter = initialFilter,
                                    titleOverride = titleOverride,
                                    onBack = { safeBack(entry) },
                                )

                                if (showQuickCapture) {
                                    QuickCaptureSheet(
                                        onDismissRequest = { showQuickCapture = false },
                                        onConfigureAi = { navController.navigate(Routes.SETTINGS_LLM) },
                                        onRequestOrganize = { showOrganizeLaunchSheet = true },
                                    )
                                }
                            }
                        }
                        composable(Routes.DETAIL) { entry ->
                            SecondaryPage(
                                entry = entry,
                                previousEntryId = previousEntryId,
                            ) {
                                DetailScreen(
                                    id = entry.arguments?.read { getStringOrNull("id") }.orEmpty(),
                                    onBack = { safeBack(entry) },
                                    onTagClick = { tag ->
                                        navController.navigate(Routes.wallFiltered(tag))
                                    },
                                )
                            }
                        }
                        composable(Routes.WISHLIST) {
                            PrimaryPageScrimContainer(hasSecondaryVisible = hasSecondaryVisible) {
                                WishlistScreen(
                                    onConvertToItem = { entry ->
                                        val wish = entry.wish
                                        val purchasePrice = entry.effectiveBestPriceMinor
                                            ?: wish.targetPriceMinor?.takeIf { it > 0L }
                                        scope.launch {
                                            itemRepository.upsert(
                                                Item(
                                                    uuid = newItemUuid(),
                                                    name = wish.name,
                                                    brand = wish.brand,
                                                    model = wish.model,
                                                    purchasePrice = purchasePrice,
                                                    currency = if (purchasePrice != null) wish.currency else null,
                                                    purchaseAt = nowMs(),
                                                    channel = entry.effectiveBestPlatform,
                                                    coverImageHash = wish.coverImageUri,
                                                    notes = wish.notes,
                                                ),
                                            )
                                            bannerHostState.show(
                                                title = "已转入家当",
                                                message = wish.name,
                                                level = BannerLevel.Success,
                                            )
                                        }
                                    },
                                )
                            }
                        }
                        composable(Routes.SETTINGS) {
                            PrimaryPageScrimContainer(hasSecondaryVisible = hasSecondaryVisible) {
                                SettingsScreen(
                                    onLlmConfigClicked = { navController.navigate(Routes.SETTINGS_LLM) },
                                    onOpenWebSearchConfig = { navController.navigate(Routes.SETTINGS_WEB_SEARCH) },
                                    onOpenAiOrganize = { showOrganizeLaunchSheet = true },
                                    onAppearanceClicked = { navController.navigate(Routes.SETTINGS_APPEARANCE) },
                                    onBackupClicked = { navController.navigate(Routes.SETTINGS_BACKUP) },
                                    onAboutClicked = { navController.navigate(Routes.SETTINGS_ABOUT) },
                                    onLicensesClicked = { navController.navigate(Routes.SETTINGS_LICENSES) },
                                )
                            }
                        }
                        composable(Routes.SETTINGS_LLM) { entry ->
                            SecondaryPage(
                                entry = entry,
                                previousEntryId = previousEntryId,
                            ) {
                                LlmConfigScreen(onBack = { safeBack(entry) })
                            }
                        }
                        composable(Routes.SETTINGS_WEB_SEARCH) { entry ->
                            SecondaryPage(
                                entry = entry,
                                previousEntryId = previousEntryId,
                            ) {
                                WebSearchConfigScreen(onBack = { safeBack(entry) })
                            }
                        }
                        composable(Routes.SETTINGS_APPEARANCE) { entry ->
                            SecondaryPage(
                                entry = entry,
                                previousEntryId = previousEntryId,
                            ) {
                                AppearanceScreen(onBack = { safeBack(entry) })
                            }
                        }
                        composable(Routes.SETTINGS_BACKUP) { entry ->
                            SecondaryPage(
                                entry = entry,
                                previousEntryId = previousEntryId,
                            ) {
                                BackupScreen(onBack = { safeBack(entry) })
                            }
                        }
                        composable(Routes.SETTINGS_ABOUT) { entry ->
                            SecondaryPage(
                                entry = entry,
                                previousEntryId = previousEntryId,
                            ) {
                                AboutScreen(
                                    onBack = { safeBack(entry) },
                                    onLicensesClicked = { navController.navigate(Routes.SETTINGS_LICENSES) },
                                )
                            }
                        }
                        composable(Routes.SETTINGS_LICENSES) { entry ->
                            SecondaryPage(
                                entry = entry,
                                previousEntryId = previousEntryId,
                            ) {
                                LicensesScreen(onBack = { safeBack(entry) })
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showBottomDock,
                    enter = fadeIn(tween(durationMillis = 200, easing = PrismMotion.EaseOut)) +
                        slideInVertically(tween(durationMillis = 240, easing = PrismMotion.FastOutSlowIn)) { it / 2 },
                    exit = fadeOut(tween(durationMillis = 180, easing = PrismMotion.EaseIn)) +
                        slideOutVertically(tween(durationMillis = 200, easing = PrismMotion.FastOutSlowIn)) { it / 2 },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (PrismTheme.liquidGlassEnabled) {
                            val bottomScrimBrush = remember(pageBackground) {
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        pageBackground.copy(alpha = 0.72f),
                                    ),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(PrismMetrics.FloatingBarHeight + 36.dp)
                                    .background(bottomScrimBrush),
                            )
                        }
                        PrismNavigationDock(
                            items = dockItems,
                            selectedIndex = lastDockIndex,
                            onSelect = { index -> switchDockTab(dockItems[index].id) },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }

                PrismBannerHost(
                    state = bannerHostState,
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                if (showOrganizeLaunchSheet) {
                    val isOrganizeRunning = agentTasks.any {
                        it.kind == AgentTaskKind.ORGANIZE && it.isRunning
                    }
                    OrganizeLaunchSheet(
                        latestSnapshot = organizeSnapshots.firstOrNull(),
                        isOrganizeRunning = isOrganizeRunning,
                        onStartOrganize = { options ->
                            showOrganizeLaunchSheet = false
                            val id = agentTaskManager.submitOrganizeAllItems(options)
                            agentTaskManager.openActivitySheet(id)
                        },
                        onOpenLatestReport = { snapshotId ->
                            showOrganizeLaunchSheet = false
                            agentTaskManager.openOrganizeReport(snapshotId)
                        },
                        onUndoLatestSnapshot = { snapshotId ->
                            agentTaskManager.undoOrganizeSnapshot(snapshotId)
                            scope.launch {
                                bannerHostState.show(
                                    title = "已撤销整理变更",
                                    message = "物品分类与品牌型号已恢复",
                                    level = BannerLevel.Success,
                                )
                            }
                        },
                        onDismissRequest = { showOrganizeLaunchSheet = false },
                    )
                }

                when (agentSheetMode) {
                    AgentSheetMode.ACTIVITY -> {
                        if (agentTasks.isNotEmpty()) {
                            AgentActivitySheet(
                                tasks = agentTasks,
                                selectedTaskId = selectedAgentTaskId,
                                onSelectTask = agentTaskManager::selectTask,
                                onDismissRequest = agentTaskManager::closeSheet,
                                onCancelTask = agentTaskManager::cancelTask,
                                onRetryTask = agentTaskManager::retryTask,
                                onDismissTask = agentTaskManager::dismissTask,
                                onClearFinishedTasks = agentTaskManager::clearFinishedTasks,
                                onOpenCoverPicker = { taskId ->
                                    agentTaskManager.openCoverPicker(itemId = null, taskId = taskId)
                                },
                                onOpenOrganizeReport = { snapshotId ->
                                    agentTaskManager.openOrganizeReport(snapshotId)
                                },
                                onUndoOrganizeSnapshot = { snapshotId ->
                                    agentTaskManager.undoOrganizeSnapshot(snapshotId)
                                    scope.launch {
                                        bannerHostState.show(
                                            title = "已撤销整理变更",
                                            message = "物品分类与品牌型号已恢复",
                                            level = BannerLevel.Success,
                                        )
                                    }
                                },
                                onConfigureAi = { navController.navigate(Routes.SETTINGS_LLM) },
                            )
                        }
                    }
                    AgentSheetMode.COVER_PICKER -> {
                        val pickerTask = selectedAgentTaskId?.let { id ->
                            agentTasks.firstOrNull { it.taskId == id }
                        } ?: activeAgentTask
                        if (pickerTask != null) {
                            CoverCandidatePickerSheet(
                                task = pickerTask,
                                onSelectItem = agentTaskManager::selectCoverPickerItem,
                                onSearchSlot = agentTaskManager::searchSlotCandidates,
                                onApplyCandidate = agentTaskManager::applyCandidateCover,
                                onPickLocalBytes = agentTaskManager::applyLocalCoverBytes,
                                onViewActivity = { agentTaskManager.openActivitySheet(pickerTask.taskId) },
                                onDismissRequest = agentTaskManager::closeSheet,
                            )
                        }
                    }
                    AgentSheetMode.ORGANIZE_REPORT -> {
                        val reportSnapshot = organizeSnapshots.firstOrNull { snap ->
                            snap.snapshotId == selectedAgentTaskId ||
                                snap.snapshotId == activeAgentTask?.organizeSnapshotId
                        } ?: organizeSnapshots.firstOrNull()
                        if (reportSnapshot != null) {
                            OrganizeReportSheet(
                                snapshot = reportSnapshot,
                                onUndoSingle = { itemUuid ->
                                    agentTaskManager.undoSingleOrganizeChange(
                                        snapshotId = reportSnapshot.snapshotId,
                                        itemUuid = itemUuid,
                                    )
                                },
                                onUndoAll = {
                                    agentTaskManager.undoOrganizeSnapshot(reportSnapshot.snapshotId)
                                    scope.launch {
                                        bannerHostState.show(
                                            title = "已撤销全部变更",
                                            message = "已恢复原分类与品牌型号",
                                            level = BannerLevel.Success,
                                        )
                                    }
                                },
                                onDismissRequest = agentTaskManager::closeSheet,
                            )
                        }
                    }
                    AgentSheetMode.NONE -> Unit
                }
            }
        }
    })
}

@Composable
private fun AnimatedContentScope.SecondaryPage(
    entry: NavBackStackEntry,
    previousEntryId: String?,
    content: @Composable () -> Unit,
) {
    EdgeBackPageContainer(
        isCoveredByPush = previousEntryId == entry.id,
        content = content,
    )
}

private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

@OptIn(ExperimentalUuidApi::class)
private fun newItemUuid(): String = Uuid.random().toString()

private fun encodeRouteQueryValue(raw: String): String {
    if (raw.isEmpty()) return ""
    val sb = StringBuilder()
    val hex = "0123456789ABCDEF"
    for (b in raw.encodeToByteArray()) {
        val c = b.toInt() and 0xFF
        val unreserved = (c in 'A'.code..'Z'.code) ||
            (c in 'a'.code..'z'.code) ||
            (c in '0'.code..'9'.code) ||
            c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
        if (unreserved) {
            sb.append(c.toChar())
        } else {
            sb.append('%')
            sb.append(hex[c shr 4])
            sb.append(hex[c and 0x0F])
        }
    }
    return sb.toString()
}

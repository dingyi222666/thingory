package com.thingory.feature.detail

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismActivityIndicator
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismDivider
import com.prismui.components.PrismIconButton
import com.prismui.components.PrismListRow
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSection
import com.prismui.components.PrismText
import com.prismui.components.PrismTextButton
import com.prismui.components.PrismTonalButton
import com.prismui.components.TonalButtonSize
import com.prismui.hct.Hct
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMetrics
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.ConfirmDialog
import com.thingory.core.designsystem.LoadingBlock
import com.thingory.core.designsystem.ThingoryColors
import com.thingory.core.designsystem.ThingoryTopBar
import com.thingory.core.designsystem.categoryColor
import com.thingory.core.designsystem.currencySymbol
import com.thingory.core.designsystem.formatCompactAmount
import com.thingory.core.designsystem.formatCompactPrice
import com.thingory.core.designsystem.formatDailyCost
import com.thingory.core.designsystem.formatDate
import com.thingory.core.designsystem.formatHoldingDuration
import com.thingory.core.designsystem.semanticCategoryGlyph
import com.thingory.shared.domain.AgentTaskPhase
import com.thingory.shared.domain.AgentTaskState
import com.thingory.shared.domain.ItemEvent
import com.thingory.shared.domain.ItemEventType
import com.thingory.shared.domain.ItemLedgerSummary
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.TaskItemCoverSlot
import com.thingory.shared.repository.ImageAmbientPalette
import kotlin.math.abs
import org.koin.compose.viewmodel.koinViewModel
import org.koin.mp.KoinPlatform

sealed interface DetailTagFilter {
    data class Category(val categoryId: Int, val label: String) : DetailTagFilter
    data class Brand(val brand: String) : DetailTagFilter
    data class Model(val brand: String?, val model: String) : DetailTagFilter
    data class Channel(val channel: String) : DetailTagFilter
    data object Sold : DetailTagFilter
}

private data class EventSheetState(
    val existingEvent: ItemEvent? = null,
    val initialType: ItemEventType = ItemEventType.ACCESSORY,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    id: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onTagClick: (DetailTagFilter) -> Unit = {},
    viewModel: DetailViewModel = koinViewModel(),
) {
    LaunchedEffect(id) { viewModel.load(id) }

    val item by viewModel.item.collectAsState()
    val events by viewModel.events.collectAsState()
    val ledger by viewModel.ledger.collectAsState()
    val itemDeleted by viewModel.itemDeleted.collectAsState()
    val categories by viewModel.categories.collectAsState()
    val existingBrands by viewModel.existingBrands.collectAsState()
    val imageUrl by viewModel.imageUrl.collectAsState()
    val ambientPalette by viewModel.ambientPalette.collectAsState()
    val eventFormError by viewModel.eventFormError.collectAsState()
    val coverSearchTask by viewModel.coverSearchTask.collectAsState()

    val imageLoader = remember { KoinPlatform.getKoin().getOrNull<ImageLoader>() }
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    var editSheetOpen by remember { mutableStateOf(false) }
    var eventSheetState by remember { mutableStateOf<EventSheetState?>(null) }
    var moreSheetOpen by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val hasCoverImage = item != null && imageUrl != null

    val collapseDistancePx = remember(density) { with(density) { 180.dp.toPx() } }
    val collapseFraction by remember(collapseDistancePx) {
        derivedStateOf {
            if (collapseDistancePx <= 0f) {
                0f
            } else {
                (scrollState.value / collapseDistancePx).coerceIn(0f, 1f)
            }
        }
    }

    LaunchedEffect(itemDeleted) {
        if (itemDeleted) onBack()
    }

    PrismScaffold(
        modifier = modifier,
        topBar = if (!hasCoverImage) {
            {
                ThingoryTopBar(
                    title = "",
                    onBack = onBack,
                    actions = {
                        if (item != null) {
                            PrismIconButton(
                                glyph = Glyphs.Edit,
                                onClick = { editSheetOpen = true },
                                contentDescription = "编辑物品",
                                useGlass = PrismTheme.liquidGlassEnabled,
                                size = 44.dp,
                                glyphSize = 21.dp,
                            )
                            PrismIconButton(
                                glyph = Glyphs.More,
                                onClick = { moreSheetOpen = true },
                                contentDescription = "更多操作",
                                useGlass = PrismTheme.liquidGlassEnabled,
                                size = 44.dp,
                                glyphSize = 22.dp,
                            )
                        }
                    },
                )
            }
        } else {
            null
        },
        overlay = {
            val current = item
            if (hasCoverImage && current != null) {
                ImmersiveDetailTopBar(
                    title = current.name,
                    collapseFraction = collapseFraction,
                    statusBarTop = statusBarTop,
                    onBack = onBack,
                    onEdit = { editSheetOpen = true },
                    onMore = { moreSheetOpen = true },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        },
    ) { scaffoldPadding ->
        val current = item
        if (current == null) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                LoadingBlock()
                PrismTextButton(text = "返回", onClick = onBack)
            }
            return@PrismScaffold
        }

        val currentCategoryId = current.categoryId
        val categoryName = remember(currentCategoryId, categories) {
            currentCategoryId?.let { cid -> categories.find { it.uuid == cid.toString() }?.name }
        }
        val sortedEvents = remember(events) {
            events.sortedByDescending { it.occurredAt ?: 0L }
        }
        val currentCoverUrl = imageUrl
        val currentCoverSlot = remember(coverSearchTask, current.uuid) {
            coverSearchTask?.itemSlots?.firstOrNull { it.itemId == current.uuid }
        }
        val isCoverSearching = coverSearchTask != null && (
            coverSearchTask?.isRunning == true || currentCoverSlot?.isSearching == true
            )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .then(
                    if (currentCoverUrl == null) {
                        Modifier.padding(top = scaffoldPadding.calculateTopPadding())
                    } else {
                        Modifier
                    },
                )
                .navigationBarsPadding(),
        ) {
            // 1. 网易云氛围式沉浸头图（有图时穿透状态栏全宽铺开；无图时紧凑隐藏）
            if (currentCoverUrl != null) {
                ImmersiveCoverHero(
                    imageUrl = currentCoverUrl,
                    contentDescription = current.name,
                    imageLoader = imageLoader,
                    ambientPalette = ambientPalette,
                    statusBarTop = statusBarTop,
                    scrollOffsetProvider = { scrollState.value },
                    collapseFractionProvider = { collapseFraction },
                    isSearchingCover = isCoverSearching,
                    onSearchCover = viewModel::searchCurrentItemCover,
                    onPickCover = viewModel::pickAndUpdateCover,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (currentCoverUrl != null) 4.dp else 12.dp,
                        bottom = 12.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // 内嵌搜图进度与候选封面条（紧贴头图下方，随内容滚动）
                val activeCoverTask = coverSearchTask
                if (activeCoverTask != null) {
                    DetailCoverSearchCard(
                        task = activeCoverTask,
                        slot = currentCoverSlot,
                        imageLoader = imageLoader,
                        onOpenActivity = viewModel::openTaskActivity,
                        onOpenCoverPicker = viewModel::openTaskCoverPicker,
                        onApplyCandidate = viewModel::applyTaskCandidate,
                        onCancel = viewModel::cancelCoverTask,
                        onRetry = viewModel::retryCoverTask,
                        onDismiss = viewModel::dismissCoverTask,
                    )
                }

                // 标题 + 元信息胶囊流
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrismText(
                        text = current.name,
                        style = typography.title2.copy(fontWeight = FontWeight.Bold),
                        color = colorScheme.onSurface,
                    )

                    val brandText = current.brand?.trim()?.takeIf { it.isNotEmpty() }
                    val modelText = current.model?.trim()?.takeIf { it.isNotEmpty() }
                    val hasMeta = categoryName != null ||
                        brandText != null ||
                        modelText != null ||
                        !current.channel.isNullOrBlank() ||
                        current.purchaseAt != null ||
                        ledger.isSold
                    if (hasMeta || currentCoverUrl == null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (categoryName != null && currentCategoryId != null) {
                                val catColor = categoryColor(currentCategoryId)
                                MetaCapsule(
                                    label = categoryName,
                                    glyph = semanticCategoryGlyph(categoryName),
                                    glyphTint = catColor,
                                    onClick = {
                                        onTagClick(DetailTagFilter.Category(currentCategoryId, categoryName))
                                    },
                                )
                            }
                            if (brandText != null) {
                                MetaCapsule(
                                    label = brandText,
                                    containerColor = colorScheme.primaryContainer.copy(
                                        alpha = if (colorScheme.isDark) 0.45f else 0.55f,
                                    ),
                                    contentColor = colorScheme.onPrimaryContainer,
                                    onClick = { onTagClick(DetailTagFilter.Brand(brandText)) },
                                )
                            }
                            if (modelText != null) {
                                MetaCapsule(
                                    label = modelText,
                                    onClick = {
                                        onTagClick(DetailTagFilter.Model(brand = brandText, model = modelText))
                                    },
                                )
                            }
                            current.channel?.trim()?.takeIf { it.isNotEmpty() }?.let { channel ->
                                MetaCapsule(
                                    label = channel,
                                    onClick = { onTagClick(DetailTagFilter.Channel(channel)) },
                                )
                            }
                            val purchaseAt = current.purchaseAt
                            if (purchaseAt != null) {
                                MetaCapsule(
                                    label = "${formatDate(purchaseAt)} 购入",
                                    glyph = Glyphs.Calendar,
                                )
                            }
                            if (ledger.isSold) {
                                MetaCapsule(
                                    label = ledger.soldAt?.let { "${formatDate(it)} 已出手" } ?: "已出手",
                                    containerColor = colorScheme.successContainer,
                                    contentColor = colorScheme.onSuccessContainer,
                                    onClick = { onTagClick(DetailTagFilter.Sold) },
                                )
                            }
                            if (currentCoverUrl == null) {
                                MetaCapsule(
                                    label = if (isCoverSearching) "搜图中…" else "+ 搜商品图",
                                    glyph = Glyphs.Search,
                                    containerColor = colorScheme.primary.copy(
                                        alpha = if (colorScheme.isDark) 0.18f else 0.10f,
                                    ),
                                    contentColor = colorScheme.primary,
                                    onClick = viewModel::searchCurrentItemCover,
                                )
                                MetaCapsule(
                                    label = "+ 配图",
                                    glyph = Glyphs.Image,
                                    containerColor = colorScheme.primary.copy(
                                        alpha = if (colorScheme.isDark) 0.18f else 0.10f,
                                    ),
                                    contentColor = colorScheme.primary,
                                    onClick = viewModel::pickAndUpdateCover,
                                )
                            }
                        }
                    }
                }

                // 2. 3 列 Bento 账本 KPI 卡
                LedgerBentoRow(ledger = ledger)

                // 3. 备注卡（仅非空展示，轻点直接编辑）
                val notes = current.notes
                if (!notes.isNullOrBlank()) {
                    PrismCard(
                        onClick = { editSheetOpen = true },
                        shape = AppShape.Lg,
                        level = SurfaceLevel.Card,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PrismText(
                                    text = "备注",
                                    style = typography.caption1Emphasized,
                                    color = colorScheme.onSurfaceVariant,
                                )
                                GlyphIcon(
                                    glyph = Glyphs.Edit,
                                    size = 14.dp,
                                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                )
                            }
                            PrismText(
                                text = notes,
                                style = typography.subheadline,
                                color = colorScheme.onSurface,
                            )
                        }
                    }
                }

                // 4. 就地「记一笔」区
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PrismText(
                            text = "账本记录",
                            style = typography.headline,
                            color = colorScheme.onSurface,
                        )
                        PrismTonalButton(
                            text = "记一笔",
                            glyph = Glyphs.Add,
                            size = TonalButtonSize.Compact,
                            useGlass = false,
                            tint = colorScheme.primaryContainer,
                            contentColor = colorScheme.onPrimaryContainer,
                            onClick = {
                                viewModel.clearEventFormError()
                                eventSheetState = EventSheetState(
                                    existingEvent = null,
                                    initialType = ItemEventType.ACCESSORY,
                                )
                            },
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val quickTypes = listOf(
                            ItemEventType.ACCESSORY to "+ 配件",
                            ItemEventType.MAINTENANCE to "+ 保养",
                            ItemEventType.REPAIR to "+ 维修",
                            ItemEventType.SELL to "+ 出二手",
                        )
                        quickTypes.forEach { (type, label) ->
                            PrismChip(
                                label = label,
                                onClick = {
                                    viewModel.clearEventFormError()
                                    eventSheetState = EventSheetState(
                                        existingEvent = null,
                                        initialType = type,
                                    )
                                },
                            )
                        }
                    }
                }

                // 5. 卡片化时间线 + 底部「购入入库」锚点行
                PrismSection {
                    sortedEvents.forEach { event ->
                        LedgerTimelineEventRow(
                            event = event,
                            currency = current.currency,
                            onClick = {
                                viewModel.clearEventFormError()
                                eventSheetState = EventSheetState(
                                    existingEvent = event,
                                    initialType = event.type,
                                )
                            },
                        )
                        PrismDivider(startIndent = 62.dp)
                    }

                    PurchaseAnchorRow(
                        priceMinor = current.purchasePrice,
                        currency = current.currency,
                        channel = current.channel,
                        purchaseAt = current.purchaseAt,
                        onClick = { editSheetOpen = true },
                    )
                }

                Spacer(Modifier.height(16.dp))
            }
        }

        // 编辑物品 Sheet
        if (editSheetOpen) {
            EditItemSheet(
                item = current,
                categories = categories,
                existingBrands = existingBrands,
                imageUrl = imageUrl,
                imageLoader = imageLoader,
                onSavePickedCover = viewModel::savePickedCover,
                onSearchCovers = viewModel::searchDraftCovers,
                onDownloadCover = viewModel::downloadDraftCover,
                onDiscardCover = viewModel::discardDraftCover,
                onSave = { name, brand, model, priceText, currency, catId, purchaseAt, channel, notesText, coverHash ->
                    viewModel.updateItem(
                        name = name,
                        priceText = priceText,
                        currency = currency,
                        categoryId = catId,
                        purchaseAt = purchaseAt,
                        channel = channel,
                        notes = notesText,
                        coverImageHash = coverHash,
                        brand = brand,
                        model = model,
                    )
                },
                onDismiss = { editSheetOpen = false },
            )
        }

        // 记一笔 / 编辑事件 Sheet
        eventSheetState?.let { sheet ->
            EventFormSheet(
                currency = current.currency,
                existingEvent = sheet.existingEvent,
                initialType = sheet.initialType,
                errorMessage = eventFormError,
                onClearError = viewModel::clearEventFormError,
                onSave = { type, amountText, occurredAt, note ->
                    viewModel.saveEvent(
                        existingUuid = sheet.existingEvent?.uuid,
                        type = type,
                        amountText = amountText,
                        occurredAt = occurredAt,
                        note = note,
                    )
                },
                onDelete = { eventUuid -> viewModel.deleteEvent(eventUuid) },
                onDismiss = { eventSheetState = null },
            )
        }
    }

    // 更多操作
    if (moreSheetOpen) {
        PrismModalSheet(
            onDismissRequest = { moreSheetOpen = false },
            title = "更多操作",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PrismSection {
                    PrismListRow(
                        title = if (hasCoverImage) "AI 识别当前封面" else "AI 按名称搜图",
                        leading = {
                            GlyphIcon(
                                glyph = Glyphs.Sparkles,
                                size = 20.dp,
                                color = colorScheme.primary,
                            )
                        },
                        onClick = {
                            moreSheetOpen = false
                            viewModel.reRecognizeCurrentItemCover()
                        },
                    )
                    PrismDivider(startIndent = 52.dp)
                    PrismListRow(
                        title = "上传图片 AI 识别",
                        leading = {
                            GlyphIcon(
                                glyph = Glyphs.Image,
                                size = 20.dp,
                                color = colorScheme.primary,
                            )
                        },
                        onClick = {
                            moreSheetOpen = false
                            viewModel.pickImageAndReRecognizeCover()
                        },
                    )
                }

                PrismSection {
                    PrismListRow(
                        title = "删除物品",
                        destructive = true,
                        leading = {
                            GlyphIcon(
                                glyph = Glyphs.Trash,
                                size = 20.dp,
                                color = colorScheme.destructive,
                            )
                        },
                        onClick = {
                            moreSheetOpen = false
                            showDeleteDialog = true
                        },
                    )
                }
            }
        }
    }

    if (showDeleteDialog) {
        ConfirmDialog(
            title = "删除物品？",
            text = "「${item?.name ?: "该物品"}」将被移出本机列表。",
            onConfirm = {
                showDeleteDialog = false
                viewModel.deleteItem()
            },
            onDismissRequest = { showDeleteDialog = false },
        )
    }
}

private data class AmbientColors(
    val primary: Color,
    val secondary: Color,
    val glow: Color,
)

private fun deriveAmbientColors(
    palette: ImageAmbientPalette?,
    fallbackColor: Color,
    isDark: Boolean,
): AmbientColors {
    val primaryArgb = palette?.primaryArgb?.toInt() ?: fallbackColor.toArgb()
    val secondaryArgb = palette?.secondaryArgb?.toInt() ?: primaryArgb

    val primaryHct = Hct.fromInt(primaryArgb)
    val secondaryHct = Hct.fromInt(secondaryArgb)
    val secondaryHue = if (abs(secondaryHct.hue - primaryHct.hue) < 10.0) {
        (primaryHct.hue + 20.0) % 360.0
    } else {
        secondaryHct.hue
    }

    return if (isDark) {
        AmbientColors(
            primary = Color(
                Hct.from(
                    hue = primaryHct.hue,
                    chroma = primaryHct.chroma.coerceIn(10.0, 26.0),
                    tone = 23.0,
                ).toInt(),
            ),
            secondary = Color(
                Hct.from(
                    hue = secondaryHue,
                    chroma = secondaryHct.chroma.coerceIn(10.0, 24.0),
                    tone = 18.0,
                ).toInt(),
            ),
            glow = Color(
                Hct.from(
                    hue = primaryHct.hue,
                    chroma = primaryHct.chroma.coerceIn(12.0, 26.0),
                    tone = 28.0,
                ).toInt(),
            ),
        )
    } else {
        AmbientColors(
            primary = Color(
                Hct.from(
                    hue = primaryHct.hue,
                    chroma = primaryHct.chroma.coerceIn(8.0, 22.0),
                    tone = 87.0,
                ).toInt(),
            ),
            secondary = Color(
                Hct.from(
                    hue = secondaryHue,
                    chroma = secondaryHct.chroma.coerceIn(8.0, 20.0),
                    tone = 92.0,
                ).toInt(),
            ),
            glow = Color(
                Hct.from(
                    hue = primaryHct.hue,
                    chroma = primaryHct.chroma.coerceIn(10.0, 22.0),
                    tone = 84.0,
                ).toInt(),
            ),
        )
    }
}

@Composable
private fun ImmersiveDetailTopBar(
    title: String,
    collapseFraction: Float,
    statusBarTop: Dp,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val pageBackground = SurfaceLevel.Page.colorOf(colorScheme)
    val barAlpha = ((collapseFraction - 0.10f) / 0.90f).coerceIn(0f, 1f)
    val titleAlpha = ((collapseFraction - 0.38f) / 0.62f).coerceIn(0f, 1f)

    Box(modifier = modifier.fillMaxWidth()) {
        if (barAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(statusBarTop + PrismMetrics.PageToolbarHeight + 14.dp)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to pageBackground.copy(alpha = 0.94f * barAlpha),
                                0.76f to pageBackground.copy(alpha = 0.90f * barAlpha),
                                1.00f to pageBackground.copy(alpha = 0.00f),
                            ),
                        ),
                    ),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(PrismMetrics.PageToolbarHeight)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ImmersiveBarIconButton(
                glyph = Glyphs.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
                glyphSize = 22.dp,
            )
            Spacer(Modifier.width(12.dp))
            PrismText(
                text = title,
                style = typography.headline,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        alpha = titleAlpha
                        translationY = (1f - titleAlpha) * 6.dp.toPx()
                    },
            )
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ImmersiveBarIconButton(
                    glyph = Glyphs.Edit,
                    contentDescription = "编辑物品",
                    onClick = onEdit,
                    glyphSize = 20.dp,
                )
                ImmersiveBarIconButton(
                    glyph = Glyphs.More,
                    contentDescription = "更多操作",
                    onClick = onMore,
                    glyphSize = 21.dp,
                )
            }
        }
    }
}

@Composable
private fun ImmersiveBarIconButton(
    glyph: Glyph,
    contentDescription: String,
    onClick: () -> Unit,
    glyphSize: Dp = 20.dp,
) {
    val colorScheme = PrismTheme.colorScheme
    if (PrismTheme.liquidGlassEnabled) {
        PrismIconButton(
            glyph = glyph,
            onClick = onClick,
            contentDescription = contentDescription,
            useGlass = true,
            size = 42.dp,
            glyphSize = glyphSize,
        )
    } else {
        PressSurface(
            onClick = onClick,
            shape = CircleShape,
            look = PressLook.Tint,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    colorScheme.surface.copy(alpha = if (colorScheme.isDark) 0.56f else 0.78f),
                    CircleShape,
                )
                .border(
                    width = 0.5.dp,
                    color = colorScheme.outlineVariant.copy(alpha = 0.42f),
                    shape = CircleShape,
                ),
        ) {
            GlyphIcon(
                glyph = glyph,
                size = glyphSize,
                color = colorScheme.onSurface,
                contentDescription = contentDescription,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun ImmersiveCoverHero(
    imageUrl: String,
    contentDescription: String,
    imageLoader: ImageLoader?,
    ambientPalette: ImageAmbientPalette?,
    statusBarTop: Dp,
    scrollOffsetProvider: () -> Int,
    collapseFractionProvider: () -> Float,
    isSearchingCover: Boolean,
    onSearchCover: () -> Unit,
    onPickCover: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val isDark = colorScheme.isDark
    val pageBackground = SurfaceLevel.Page.colorOf(colorScheme)
    val heroHeight = statusBarTop + 300.dp
    val hasTransparency = ambientPalette?.hasTransparency == true

    val targetAmbient = remember(ambientPalette, colorScheme.primary, isDark) {
        deriveAmbientColors(
            palette = ambientPalette,
            fallbackColor = colorScheme.primary,
            isDark = isDark,
        )
    }
    val ambientPrimary by animateColorAsState(
        targetValue = targetAmbient.primary,
        animationSpec = tween(durationMillis = 520, easing = PrismMotion.EaseOut),
        label = "ambientPrimary",
    )
    val ambientSecondary by animateColorAsState(
        targetValue = targetAmbient.secondary,
        animationSpec = tween(durationMillis = 520, easing = PrismMotion.EaseOut),
        label = "ambientSecondary",
    )
    val ambientGlow by animateColorAsState(
        targetValue = targetAmbient.glow,
        animationSpec = tween(durationMillis = 520, easing = PrismMotion.EaseOut),
        label = "ambientGlow",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heroHeight)
            .clipToBounds(),
    ) {
        // Layer 1: HCT 氛围弥散双色底 + 偏心径向光晕（带柔和视差）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = scrollOffsetProvider() * 0.35f
                    scaleX = 1.08f
                    scaleY = 1.08f
                }
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to ambientPrimary,
                                0.58f to ambientSecondary,
                                1.00f to pageBackground,
                            ),
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ambientGlow.copy(alpha = if (isDark) 0.56f else 0.64f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.28f, size.height * 0.32f),
                            radius = (size.width * 0.88f).coerceAtLeast(1f),
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ambientPrimary.copy(alpha = if (isDark) 0.42f else 0.46f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.78f, size.height * 0.56f),
                            radius = (size.width * 0.72f).coerceAtLeast(1f),
                        ),
                    )
                },
        )

        // Layer 2: 大半径高斯模糊封面纹理（真实色彩流动）
        CoverAsyncImage(
            model = imageUrl,
            imageLoader = imageLoader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = scrollOffsetProvider() * 0.35f
                    scaleX = 1.24f
                    scaleY = 1.24f
                    alpha = if (isDark) 0.28f else 0.20f
                }
                .blur(radius = 48.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded),
        )

        // Layer 3: 底部 96dp 多段无缝羽化过渡，彻底融入页面底色
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(96.dp)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to pageBackground.copy(alpha = 0.00f),
                            0.25f to pageBackground.copy(alpha = 0.14f),
                            0.52f to pageBackground.copy(alpha = 0.48f),
                            0.78f to pageBackground.copy(alpha = 0.84f),
                            1.00f to pageBackground.copy(alpha = 1.00f),
                        ),
                    ),
                ),
        )

        // Layer 4: 居中商品头图主视觉（透明抠图悬浮去框 vs 实底圆角氛围相框）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = statusBarTop + 52.dp,
                    bottom = 36.dp,
                    start = 24.dp,
                    end = 24.dp,
                )
                .graphicsLayer {
                    val cf = collapseFractionProvider()
                    translationY = scrollOffsetProvider() * 0.14f
                    val scaleFactor = 1f - cf * 0.06f
                    scaleX = scaleFactor
                    scaleY = scaleFactor
                    alpha = (1f - cf * 0.55f).coerceIn(0.45f, 1f)
                },
            contentAlignment = Alignment.Center,
        ) {
            if (hasTransparency) {
                Box(
                    modifier = Modifier.size(width = 224.dp, height = 208.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // 柔雾背光光晕
                    Box(
                        modifier = Modifier
                            .size(216.dp)
                            .drawBehind {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            ambientGlow.copy(alpha = if (isDark) 0.34f else 0.40f),
                                            Color.Transparent,
                                        ),
                                        center = center,
                                        radius = (size.minDimension / 2f).coerceAtLeast(1f),
                                    ),
                                )
                            },
                    )
                    // 底部极淡椭圆地面接触投影
                    Canvas(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .size(width = 140.dp, height = 22.dp),
                    ) {
                        val shadowAlpha = if (isDark) 0.42f else 0.16f
                        val aspectY = (size.height / size.width).coerceAtLeast(0.05f)
                        scale(scaleX = 1f, scaleY = aspectY, pivot = center) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = shadowAlpha),
                                        Color.Black.copy(alpha = shadowAlpha * 0.35f),
                                        Color.Transparent,
                                    ),
                                    center = center,
                                    radius = (size.width / 2f).coerceAtLeast(1f),
                                ),
                                radius = size.width / 2f,
                                center = center,
                            )
                        }
                    }
                    // 透明底商品直接无框悬浮
                    CoverAsyncImage(
                        model = imageUrl,
                        imageLoader = imageLoader,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(196.dp)
                            .padding(bottom = 6.dp),
                    )
                }
            } else {
                // 满幅铺满圆角相框，无白边/留白内边距
                val frameShape = RoundedCornerShape(22.dp)
                Box(
                    modifier = Modifier
                        .size(196.dp)
                        .shadow(
                            elevation = 20.dp,
                            shape = frameShape,
                            ambientColor = ambientPrimary,
                            spotColor = if (isDark) Color.Black else ambientPrimary,
                        )
                        .clip(frameShape)
                        .border(
                            width = 0.75.dp,
                            color = Color.White.copy(alpha = if (isDark) 0.18f else 0.74f),
                            shape = frameShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    CoverAsyncImage(
                        model = imageUrl,
                        imageLoader = imageLoader,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // Layer 5: 右下角精巧悬浮操作胶囊（搜商品图 + 换图）
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroActionCapsule(
                label = if (isSearchingCover) "搜图中" else "搜商品图",
                glyph = Glyphs.Search,
                loading = isSearchingCover,
                onClick = onSearchCover,
            )
            HeroActionCapsule(
                label = "换图",
                glyph = Glyphs.Camera,
                onClick = onPickCover,
            )
        }
    }
}

@Composable
private fun HeroActionCapsule(
    label: String,
    glyph: Glyph,
    onClick: () -> Unit,
    loading: Boolean = false,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    PressSurface(
        onClick = onClick,
        shape = AppShape.Full,
        look = PressLook.Tint,
        modifier = Modifier
            .clip(AppShape.Full)
            .background(
                colorScheme.surface.copy(alpha = if (colorScheme.isDark) 0.64f else 0.86f),
                AppShape.Full,
            )
            .border(
                width = 0.5.dp,
                color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = AppShape.Full,
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (loading) {
                PrismActivityIndicator(
                    size = 13.dp,
                    color = colorScheme.primary,
                )
            } else {
                GlyphIcon(
                    glyph = glyph,
                    size = 14.dp,
                    color = colorScheme.onSurface,
                )
            }
            PrismText(
                text = label,
                style = typography.caption1Emphasized,
                color = colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun DetailCoverSearchCard(
    task: AgentTaskState,
    slot: TaskItemCoverSlot?,
    imageLoader: ImageLoader?,
    onOpenActivity: () -> Unit,
    onOpenCoverPicker: () -> Unit,
    onApplyCandidate: (ProductImageCandidate) -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val isSearching = task.isRunning || slot?.isSearching == true
    val hasCandidates = !isSearching && slot != null && slot.candidates.isNotEmpty()

    var pendingCandidateId by remember(slot?.itemId) { mutableStateOf<String?>(null) }
    LaunchedEffect(slot?.isApplying) {
        if (slot?.isApplying != true) {
            pendingCandidateId = null
        }
    }

    val cardBorder = when {
        hasCandidates -> BorderStroke(
            width = 1.dp,
            color = colorScheme.primary.copy(alpha = if (colorScheme.isDark) 0.32f else 0.22f),
        )
        task.phase == AgentTaskPhase.FAILED -> BorderStroke(
            width = 1.dp,
            color = colorScheme.error.copy(alpha = if (colorScheme.isDark) 0.40f else 0.28f),
        )
        else -> null
    }

    PrismCard(
        shape = AppShape.Lg,
        level = SurfaceLevel.Card,
        border = cardBorder,
        modifier = Modifier.fillMaxWidth(),
    ) {
        when {
            isSearching -> {
                val statusText = if (task.isRunning) {
                    task.statusSummary.ifBlank { "正在搜索商品图…" }
                } else {
                    val q = slot?.searchQuery?.trim().orEmpty()
                    if (q.isNotEmpty()) "正在搜索「${q.take(16)}」…" else "正在搜索商品图…"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrismActivityIndicator(
                        size = 16.dp,
                        color = colorScheme.primary,
                    )
                    PrismText(
                        text = statusText,
                        style = typography.footnoteEmphasized,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    PressSurface(
                        onClick = onOpenActivity,
                        shape = AppShape.Full,
                        look = PressLook.Tint,
                        modifier = Modifier
                            .clip(AppShape.Full)
                            .background(
                                colorScheme.primary.copy(alpha = if (colorScheme.isDark) 0.20f else 0.11f),
                                AppShape.Full,
                            ),
                    ) {
                        PrismText(
                            text = "进度",
                            style = typography.caption1Emphasized,
                            color = colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                    CompactDismissButton(
                        contentDescription = "取消",
                        onClick = onCancel,
                    )
                }
            }

            task.phase == AgentTaskPhase.FAILED -> {
                val errorText = task.errorMessage?.takeIf { it.isNotBlank() }
                    ?: slot?.errorMessage?.takeIf { it.isNotBlank() }
                    ?: task.statusSummary.ifBlank { "搜图失败" }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GlyphIcon(
                        glyph = Glyphs.Error,
                        size = 16.dp,
                        color = colorScheme.error,
                    )
                    PrismText(
                        text = errorText,
                        style = typography.footnote,
                        color = colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (task.canRetry) {
                        PressSurface(
                            onClick = onRetry,
                            shape = AppShape.Full,
                            look = PressLook.Tint,
                        ) {
                            PrismText(
                                text = "重试",
                                style = typography.footnoteEmphasized,
                                color = colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            )
                        }
                    }
                    CompactDismissButton(
                        contentDescription = "关闭",
                        onClick = onDismiss,
                    )
                }
            }

            task.phase == AgentTaskPhase.CANCELLED -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GlyphIcon(
                        glyph = Glyphs.Info,
                        size = 16.dp,
                        color = colorScheme.onSurfaceVariant,
                    )
                    PrismText(
                        text = "已取消",
                        style = typography.footnote,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (task.canRetry) {
                        PressSurface(
                            onClick = onRetry,
                            shape = AppShape.Full,
                            look = PressLook.Tint,
                        ) {
                            PrismText(
                                text = "重试",
                                style = typography.footnoteEmphasized,
                                color = colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            )
                        }
                    }
                    CompactDismissButton(
                        contentDescription = "关闭",
                        onClick = onDismiss,
                    )
                }
            }

            hasCandidates -> {
                val activeSlot = slot!!
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        PrismText(
                            text = "候选商品图",
                            style = typography.footnoteEmphasized,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            PressSurface(
                                onClick = onOpenCoverPicker,
                                shape = AppShape.Full,
                                look = PressLook.Tint,
                            ) {
                                PrismText(
                                    text = "更多",
                                    style = typography.caption1Emphasized,
                                    color = colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            CompactDismissButton(
                                contentDescription = "关闭",
                                onClick = onDismiss,
                            )
                        }
                    }

                    if (!activeSlot.errorMessage.isNullOrBlank()) {
                        PrismText(
                            text = activeSlot.errorMessage.orEmpty(),
                            style = typography.caption1,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(activeSlot.candidates, key = { it.id }) { candidate ->
                            val isSelected = candidate.id == activeSlot.pickedCandidateId ||
                                (activeSlot.pickedCandidateId == null &&
                                    candidate.isLocalCrop &&
                                    candidate.localUri != null &&
                                    candidate.localUri == activeSlot.currentCoverUri)
                            val isApplyingThis = activeSlot.isApplying && pendingCandidateId == candidate.id
                            DetailCandidateThumb(
                                candidate = candidate,
                                imageLoader = imageLoader,
                                selected = isSelected,
                                applying = isApplyingThis,
                                enabled = !activeSlot.isApplying,
                                onClick = {
                                    pendingCandidateId = candidate.id
                                    onApplyCandidate(candidate)
                                },
                            )
                        }
                    }
                }
            }

            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GlyphIcon(
                        glyph = Glyphs.Search,
                        size = 15.dp,
                        color = colorScheme.onSurfaceVariant,
                    )
                    PrismText(
                        text = slot?.errorMessage?.takeIf { it.isNotBlank() } ?: "暂无图片",
                        style = typography.footnote,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    PressSurface(
                        onClick = onOpenCoverPicker,
                        shape = AppShape.Full,
                        look = PressLook.Tint,
                    ) {
                        PrismText(
                            text = "更多",
                            style = typography.caption1Emphasized,
                            color = colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    CompactDismissButton(
                        contentDescription = "关闭",
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailCandidateThumb(
    candidate: ProductImageCandidate,
    imageLoader: ImageLoader?,
    selected: Boolean,
    applying: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val imageModel = candidate.localUri?.takeIf { it.isNotBlank() }
        ?: candidate.thumbnailUrl.ifBlank { candidate.imageUrl }
    val borderStroke = if (selected) {
        BorderStroke(2.dp, colorScheme.primary)
    } else {
        BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f))
    }

    PressSurface(
        onClick = onClick,
        enabled = enabled,
        shape = AppShape.Md,
        look = PressLook.Ink,
        modifier = Modifier
            .size(68.dp)
            .clip(AppShape.Md)
            .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Md)
            .border(borderStroke, AppShape.Md),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            CoverAsyncImage(
                model = imageModel,
                imageLoader = imageLoader,
                contentDescription = candidate.title.ifBlank { "候选商品图" },
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp),
            )

            if (applying) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colorScheme.surface.copy(alpha = 0.68f)),
                    contentAlignment = Alignment.Center,
                ) {
                    PrismActivityIndicator(size = 16.dp, color = colorScheme.primary)
                }
            } else if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(
                        glyph = Glyphs.Check,
                        size = 11.dp,
                        color = colorScheme.onPrimary,
                    )
                }
            }

            if (candidate.isLocalCrop) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .clip(AppShape.Full)
                        .background(colorScheme.primaryContainer.copy(alpha = 0.92f), AppShape.Full)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    PrismText(
                        text = if (candidate.sourceLabel == "新上传原图") "新图" else "原图",
                        style = typography.caption2.copy(fontWeight = FontWeight.Medium),
                        color = colorScheme.onPrimaryContainer,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactDismissButton(
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    PressSurface(
        onClick = onClick,
        shape = CircleShape,
        look = PressLook.Tint,
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape),
    ) {
        GlyphIcon(
            glyph = Glyphs.Close,
            size = 14.dp,
            color = colorScheme.onSurfaceVariant,
            contentDescription = contentDescription,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

@Composable
private fun CoverAsyncImage(
    model: String,
    imageLoader: ImageLoader?,
    contentDescription: String?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    if (imageLoader != null) {
        AsyncImage(
            model = model,
            imageLoader = imageLoader,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
    }
}

@Composable
private fun MetaCapsule(
    label: String,
    dotColor: Color? = null,
    glyph: Glyph? = null,
    glyphTint: Color? = null,
    containerColor: Color = SurfaceLevel.Card.colorOf(PrismTheme.colorScheme),
    contentColor: Color = PrismTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
) {
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(dotColor, CircleShape),
                )
            }
            if (glyph != null) {
                GlyphIcon(glyph = glyph, size = 13.dp, color = glyphTint ?: contentColor)
            }
            PrismText(
                text = label,
                style = PrismTheme.typography.caption1Emphasized,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        PressSurface(
            onClick = onClick,
            shape = AppShape.Full,
            look = PressLook.Tint,
            modifier = Modifier
                .clip(AppShape.Full)
                .background(containerColor, AppShape.Full),
        ) {
            content()
        }
    } else {
        Box(
            modifier = Modifier
                .clip(AppShape.Full)
                .background(containerColor, AppShape.Full),
        ) {
            content()
        }
    }
}

@Composable
private fun LedgerBentoRow(ledger: ItemLedgerSummary) {
    val colorScheme = PrismTheme.colorScheme

    val netValueText: String
    val netValueColor: Color
    when {
        !ledger.hasAnyAmount -> {
            netValueText = "—"
            netValueColor = colorScheme.onSurfaceVariant
        }
        ledger.netCostMinor < 0L -> {
            netValueText = "净赚 ${currencySymbol(ledger.currency)}${formatCompactAmount(ledger.netCostMinor)}"
            netValueColor = colorScheme.success
        }
        ledger.netCostMinor == 0L -> {
            netValueText = "${currencySymbol(ledger.currency)}0"
            netValueColor = colorScheme.success
        }
        else -> {
            netValueText = formatCompactPrice(ledger.netCostMinor, ledger.currency)
            netValueColor = colorScheme.primary
        }
    }

    val dailyValueText = formatDailyCost(ledger.dailyCostMinor, ledger.currency)
    val dailyValueColor = if (ledger.dailyCostMinor != null) colorScheme.primary else colorScheme.onSurfaceVariant

    val holdingValueText = formatHoldingDuration(ledger.holdingDays)
    val holdingValueColor = if (ledger.holdingDays != null) colorScheme.onSurface else colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LedgerKpiCard(
            label = "净投入",
            value = netValueText,
            valueColor = netValueColor,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        LedgerKpiCard(
            label = "日均",
            value = dailyValueText,
            valueColor = dailyValueColor,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        LedgerKpiCard(
            label = "持有",
            value = holdingValueText,
            valueColor = holdingValueColor,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun LedgerKpiCard(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismCard(
        shape = AppShape.Lg,
        level = SurfaceLevel.Card,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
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
                style = typography.headline,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LedgerTimelineEventRow(
    event: ItemEvent,
    currency: String?,
    onClick: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val accent = eventAccentColor(event.type, colorScheme.success)
    val typeLabel = eventTypeShortLabel(event.type)
    val noteText = event.note?.trim().orEmpty()
    val primaryTitle = noteText.ifEmpty { typeLabel }
    val dateText = event.occurredAt?.let(::formatDate)
    val subtitleText = listOfNotNull(
        typeLabel.takeIf { noteText.isNotEmpty() },
        dateText,
    ).joinToString(" · ")

    val amountText: String?
    val amountColor: Color
    when {
        event.amount <= 0L -> {
            amountText = null
            amountColor = colorScheme.onSurfaceVariant
        }
        event.type == ItemEventType.SELL -> {
            amountText = "-${currencySymbol(currency)}${formatCompactAmount(event.amount)}"
            amountColor = colorScheme.success
        }
        else -> {
            amountText = "+${currencySymbol(currency)}${formatCompactAmount(event.amount)}"
            amountColor = colorScheme.onSurface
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
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(AppShape.Md)
                    .background(
                        accent.copy(alpha = if (colorScheme.isDark) 0.22f else 0.13f),
                        AppShape.Md,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(
                    glyph = eventGlyph(event.type),
                    size = 18.dp,
                    color = accent,
                    fill = 0.2f,
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PrismText(
                    text = primaryTitle,
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitleText.isNotBlank()) {
                    PrismText(
                        text = subtitleText,
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (amountText != null) {
                Spacer(Modifier.width(10.dp))

                PrismText(
                    text = amountText,
                    style = typography.subheadlineEmphasized,
                    color = amountColor,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PurchaseAnchorRow(
    priceMinor: Long?,
    currency: String?,
    channel: String?,
    purchaseAt: Long?,
    onClick: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val title = if (!channel.isNullOrBlank()) "购入 · $channel" else "购入"
    val subtitle = purchaseAt?.let(::formatDate)
    val priceText = formatCompactPrice(priceMinor, currency)
    val hasPrice = priceMinor != null && priceMinor > 0L

    PressSurface(
        onClick = onClick,
        look = PressLook.Ink,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(AppShape.Md)
                    .background(
                        colorScheme.primary.copy(alpha = if (colorScheme.isDark) 0.22f else 0.13f),
                        AppShape.Md,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(
                    glyph = Glyphs.Archive,
                    size = 18.dp,
                    color = colorScheme.primary,
                    fill = 0.2f,
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PrismText(
                    text = title,
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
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
                text = priceText,
                style = typography.subheadlineEmphasized,
                color = if (hasPrice) colorScheme.onSurface else colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

private fun eventGlyph(type: ItemEventType): Glyph = when (type) {
    ItemEventType.ACCESSORY -> Glyphs.Cube
    ItemEventType.MAINTENANCE -> Glyphs.Sparkles
    ItemEventType.REPAIR -> Glyphs.Settings
    ItemEventType.SELL -> Glyphs.Tag
    ItemEventType.BUY -> Glyphs.Archive
}

private fun eventAccentColor(type: ItemEventType, successColor: Color): Color = when (type) {
    ItemEventType.BUY -> ThingoryColors.ForestGreen
    ItemEventType.MAINTENANCE -> ThingoryColors.Sage
    ItemEventType.REPAIR -> ThingoryColors.Terracotta
    ItemEventType.ACCESSORY -> ThingoryColors.Amber
    ItemEventType.SELL -> successColor
}

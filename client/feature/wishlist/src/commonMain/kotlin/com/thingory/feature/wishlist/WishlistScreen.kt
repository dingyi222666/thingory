package com.thingory.feature.wishlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismCard
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismText
import com.prismui.icons.GlyphBadge
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.GlyphTone
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.EmptyState
import com.thingory.core.designsystem.EntityThumbnail
import com.thingory.core.designsystem.LoadingBlock
import com.thingory.core.designsystem.LocalDockBottomPadding
import com.thingory.core.designsystem.ThingoryLargeTopBar
import com.thingory.core.designsystem.formatCompactPrice
import com.thingory.shared.domain.Wish
import com.thingory.shared.domain.WishEntry
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun WishlistScreen(
    onConvertToItem: (WishEntry) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WishlistViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val dockBottomPadding = LocalDockBottomPadding.current
    var showAddSheet by remember { mutableStateOf(false) }
    var editingWish by remember { mutableStateOf<Wish?>(null) }
    var detailWishUuid by remember { mutableStateOf<String?>(null) }

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryLargeTopBar(title = "心愿")
        },
        floatingAction = {
            PrismFilledButton(
                text = "加心愿",
                glyph = Glyphs.Add,
                onClick = { showAddSheet = true },
                height = 46.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = dockBottomPadding + 14.dp),
            )
        },
    ) { scaffoldPadding ->
        when {
            state.loading -> LoadingBlock(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = scaffoldPadding.calculateTopPadding()),
                label = "正在载入心愿单…",
            )

            state.entries.isEmpty() -> EmptyState(
                glyph = Glyphs.Heart,
                title = "还没有心愿",
                ctaLabel = "加心愿",
                onCta = { showAddSheet = true },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = scaffoldPadding.calculateTopPadding(),
                        bottom = dockBottomPadding + 78.dp,
                    ),
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = scaffoldPadding.calculateTopPadding() + 4.dp,
                    bottom = dockBottomPadding + 78.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.entries, key = { it.wish.uuid }) { entry ->
                    WishRow(
                        entry = entry,
                        isComparing = state.comparingWishUuid == entry.wish.uuid,
                        onClick = {
                            viewModel.clearCompareError()
                            detailWishUuid = entry.wish.uuid
                        },
                    )
                }
            }
        }
    }

    val activeDetailEntry = detailWishUuid?.let { id ->
        state.entries.firstOrNull { it.wish.uuid == id }
    }
    if (activeDetailEntry != null) {
        WishDetailSheet(
            entry = activeDetailEntry,
            isComparing = state.comparingWishUuid == activeDetailEntry.wish.uuid,
            compareStatus = if (state.comparingWishUuid == activeDetailEntry.wish.uuid) state.compareStatus else null,
            compareError = state.compareError,
            onStartAiCompare = { viewModel.comparePricesWithAi(activeDetailEntry.wish) },
            onCaptureScreenshotQuote = { bytes ->
                viewModel.captureQuoteFromScreenshot(activeDetailEntry.wish, bytes)
            },
            onAddManualQuote = { platform, priceMinor, title, promoNote ->
                viewModel.addManualQuote(
                    wishUuid = activeDetailEntry.wish.uuid,
                    platform = platform,
                    priceMinor = priceMinor,
                    currency = activeDetailEntry.wish.currency,
                    title = title,
                    promoNote = promoNote,
                )
            },
            onDeleteQuote = { quoteUuid -> viewModel.deleteQuote(quoteUuid) },
            onEditWish = {
                detailWishUuid = null
                editingWish = activeDetailEntry.wish
            },
            onConvertToItem = {
                detailWishUuid = null
                onConvertToItem(activeDetailEntry)
                viewModel.deleteWish(activeDetailEntry.wish.uuid)
            },
            onDeleteWish = {
                detailWishUuid = null
                viewModel.deleteWish(activeDetailEntry.wish.uuid)
            },
            onDismissRequest = { detailWishUuid = null },
        )
    }

    if (showAddSheet) {
        WishFormSheet(
            initial = null,
            onSave = viewModel::saveWish,
            onSaveLocalImage = viewModel::saveLocalImage,
            onSearchWebImages = viewModel::searchCoverCandidates,
            onDownloadWebImage = viewModel::downloadCoverToLocal,
            onRecognizeImage = viewModel::recognizeWishFromImage,
            onRecognizeText = viewModel::recognizeWishFromText,
            onDismissRequest = { showAddSheet = false },
        )
    }

    val target = editingWish
    if (target != null) {
        WishFormSheet(
            initial = target,
            onSave = { updated ->
                viewModel.saveWish(updated)
                editingWish = null
                detailWishUuid = updated.uuid
            },
            onSaveLocalImage = viewModel::saveLocalImage,
            onSearchWebImages = viewModel::searchCoverCandidates,
            onDownloadWebImage = viewModel::downloadCoverToLocal,
            onRecognizeImage = viewModel::recognizeWishFromImage,
            onRecognizeText = viewModel::recognizeWishFromText,
            onDelete = { uuid ->
                viewModel.deleteWish(uuid)
                editingWish = null
            },
            onDismissRequest = {
                editingWish = null
                detailWishUuid = target.uuid
            },
        )
    }
}

@Composable
private fun WishRow(
    entry: WishEntry,
    isComparing: Boolean,
    onClick: () -> Unit,
) {
    val wish = entry.wish
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val brandModel = listOfNotNull(
        wish.brand?.trim()?.takeIf { it.isNotEmpty() },
        wish.model?.trim()?.takeIf { it.isNotEmpty() },
    ).joinToString(" ")
    val bestMinor = entry.effectiveBestPriceMinor
    val bestPlatform = entry.effectiveBestPlatform
    val subtitle: String? = when {
        isComparing -> "比价中…"
        bestMinor != null && !bestPlatform.isNullOrBlank() ->
            listOfNotNull(brandModel.ifEmpty { null }, "$bestPlatform ${formatCompactPrice(bestMinor, wish.currency)}")
                .joinToString(" · ")
        bestMinor != null ->
            listOfNotNull(brandModel.ifEmpty { null }, "最低 ${formatCompactPrice(bestMinor, wish.currency)}")
                .joinToString(" · ")
        brandModel.isNotEmpty() -> brandModel
        else -> null
    }

    PrismCard(
        onClick = onClick,
        shape = AppShape.ListGroup,
        level = SurfaceLevel.Card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!wish.coverImageUri.isNullOrBlank()) {
                EntityThumbnail(
                    imageUri = wish.coverImageUri,
                    fallbackLabel = wish.name,
                    size = 46.dp,
                    cornerRadius = 11.dp,
                )
            } else {
                GlyphBadge(
                    glyph = Glyphs.Heart,
                    tone = GlyphTone.Data,
                    size = 42.dp,
                    glyphSize = 20.dp,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PrismText(
                        text = wish.name,
                        style = typography.subheadlineEmphasized,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (entry.isTargetReached) {
                        Box(
                            modifier = Modifier
                                .clip(AppShape.Full)
                                .background(colorScheme.statusFills.success.copy(alpha = 0.16f), AppShape.Full)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            PrismText(
                                text = "已达标",
                                style = typography.caption2,
                                color = colorScheme.statusFills.success,
                            )
                        }
                    }
                }
                if (!subtitle.isNullOrBlank()) {
                    PrismText(
                        text = subtitle,
                        style = typography.caption1,
                        color = if (isComparing) colorScheme.primary else colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val primaryPrice = bestMinor ?: wish.targetPriceMinor?.takeIf { it > 0L }
                PrismText(
                    text = primaryPrice?.let { formatCompactPrice(it, wish.currency) } ?: "—",
                    style = typography.subheadlineEmphasized,
                    color = when {
                        entry.isTargetReached -> colorScheme.statusFills.success
                        primaryPrice != null -> colorScheme.primary
                        else -> colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
                val secondaryHint = when {
                    bestMinor != null && wish.targetPriceMinor != null && wish.targetPriceMinor!! > 0L ->
                        "目标 ${formatCompactPrice(wish.targetPriceMinor!!, wish.currency)}"
                    bestMinor != null -> "最低"
                    wish.targetPriceMinor != null && wish.targetPriceMinor!! > 0L -> "目标价"
                    entry.quotes.isNotEmpty() -> "${entry.quotes.size} 条报价"
                    else -> null
                }
                if (secondaryHint != null) {
                    PrismText(
                        text = secondaryHint,
                        style = typography.caption2,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

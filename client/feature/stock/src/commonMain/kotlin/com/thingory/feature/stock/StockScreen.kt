package com.thingory.feature.stock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismAlertDialog
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismDialogAction
import com.prismui.components.PrismDivider
import com.prismui.components.PrismListHeader
import com.prismui.components.PrismText
import com.prismui.components.PrismTextField
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppCorner
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.EmptyState
import com.thingory.core.designsystem.EntityThumbnail
import com.thingory.core.designsystem.LoadingBlock
import com.thingory.core.designsystem.formatCompactPrice
import com.thingory.core.designsystem.formatDate
import com.thingory.shared.domain.StockEntry
import com.thingory.shared.domain.StockExpiryStatus
import com.thingory.shared.domain.formatStockQuantity
import com.thingory.shared.domain.parseStockQuantity
import com.thingory.shared.domain.roundStockQuantity

@Composable
fun StockContent(
    state: StockUiState,
    onAddClicked: () -> Unit,
    onEntryClicked: (StockEntry) -> Unit,
    onIncrement: (StockEntry) -> Unit,
    onDecrement: (StockEntry) -> Unit,
    onQuantityClicked: (StockEntry) -> Unit,
    onRestockClicked: (StockEntry) -> Unit,
    onFilterSelect: (StockFilter) -> Unit,
    onToggleFilter: (StockFilter) -> Unit,
    onResetFilter: () -> Unit,
    onAiScanClicked: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    bottomClearance: Dp = 24.dp,
    topClearance: Dp = 0.dp,
) {
    when {
        state.loading -> LoadingBlock(
            modifier = modifier.padding(top = topClearance),
            label = "正在载入囤货…",
        )

        state.allEntries.isEmpty() -> EmptyState(
            glyph = Glyphs.Cube,
            title = "还没有囤货",
            description = "记录食材、日用品数量与保质期，临期优先消耗",
            ctaLabel = "添加囤货",
            onCta = onAddClicked,
            modifier = modifier.padding(top = topClearance),
        )

        else -> {
            val cardBg = SurfaceLevel.Card.colorOf(PrismTheme.colorScheme)
            val nowMs = StockViewModel.nowMs()
            val showSplitSections = state.filter == StockFilter.ALL
            val inStockList = if (showSplitSections) {
                state.filteredEntries.filter { !it.isOutOfStock }
            } else {
                state.filteredEntries
            }
            val depletedList = if (showSplitSections) {
                state.filteredEntries.filter { it.isOutOfStock }
            } else {
                emptyList()
            }

            LazyColumn(
                modifier = modifier,
                contentPadding = PaddingValues(top = topClearance + 4.dp, bottom = bottomClearance),
            ) {
                item(key = "stock_summary") {
                    StockSummaryHeaderCard(
                        state = state,
                        onToggleFilter = onToggleFilter,
                    )
                    Spacer(Modifier.height(10.dp))
                }

                item(key = "stock_filters") {
                    StockFilterRow(
                        state = state,
                        onFilterSelect = onFilterSelect,
                        onAiScanClicked = onAiScanClicked,
                    )
                    Spacer(Modifier.height(12.dp))
                }

                if (state.filteredEntries.isEmpty()) {
                    item(key = "stock_empty_match") {
                        EmptyState(
                            glyph = Glyphs.Search,
                            title = "无匹配囤货",
                            ctaLabel = if (state.filter != StockFilter.ALL || state.query.isNotBlank()) "显示全部" else null,
                            onCta = if (state.filter != StockFilter.ALL || state.query.isNotBlank()) onResetFilter else null,
                        )
                    }
                } else {
                    if (inStockList.isNotEmpty()) {
                        itemsIndexed(
                            items = inStockList,
                            key = { _, entry -> entry.item.uuid },
                        ) { index, entry ->
                            val rowShape = groupedRowShape(index, inStockList.size)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(rowShape)
                                    .background(cardBg, rowShape),
                            ) {
                                StockLedgerRow(
                                    entry = entry,
                                    nowMs = nowMs,
                                    onClick = { onEntryClicked(entry) },
                                    onIncrement = { onIncrement(entry) },
                                    onDecrement = { onDecrement(entry) },
                                    onQuantityClick = { onQuantityClicked(entry) },
                                    onRestockClick = { onRestockClicked(entry) },
                                )
                                if (index < inStockList.lastIndex) {
                                    PrismDivider(startIndent = 16.dp)
                                }
                            }
                        }
                    }

                    if (depletedList.isNotEmpty()) {
                        item(key = "stock_depleted_header") {
                            PrismListHeader(
                                title = "已用完 (${depletedList.size})",
                                modifier = Modifier.padding(top = if (inStockList.isNotEmpty()) 16.dp else 0.dp),
                            )
                        }
                        itemsIndexed(
                            items = depletedList,
                            key = { _, entry -> "depleted_${entry.item.uuid}" },
                        ) { index, entry ->
                            val rowShape = groupedRowShape(index, depletedList.size)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(rowShape)
                                    .background(cardBg, rowShape),
                            ) {
                                StockLedgerRow(
                                    entry = entry,
                                    nowMs = nowMs,
                                    onClick = { onEntryClicked(entry) },
                                    onIncrement = { onIncrement(entry) },
                                    onDecrement = { onDecrement(entry) },
                                    onQuantityClick = { onQuantityClicked(entry) },
                                    onRestockClick = { onRestockClicked(entry) },
                                )
                                if (index < depletedList.lastIndex) {
                                    PrismDivider(startIndent = 16.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun groupedRowShape(index: Int, totalCount: Int) = when {
    totalCount == 1 -> AppShape.ListGroup
    index == 0 -> AppShape.vertical(top = AppCorner.ListGroup, bottom = AppCorner.None)
    index == totalCount - 1 -> AppShape.vertical(top = AppCorner.None, bottom = AppCorner.ListGroup)
    else -> AppShape.None
}

@Composable
private fun StockSummaryHeaderCard(
    state: StockUiState,
    onToggleFilter: (StockFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val primaryValue = state.totalValues.firstOrNull()
    val secondaryValues = state.totalValues.drop(1)

    PrismCard(
        shape = AppShape.ListGroup,
        level = SurfaceLevel.Card,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    PrismText(
                        text = "在库囤货",
                        style = typography.caption1Emphasized,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PrismText(
                            text = "${state.inStockCount}",
                            style = typography.title2Emphasized,
                            color = colorScheme.primary,
                            maxLines = 1,
                        )
                        PrismText(
                            text = "种",
                            style = typography.footnote,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                        if (state.outOfStockCount > 0) {
                            PrismText(
                                text = "· ${state.outOfStockCount} 种已用完",
                                style = typography.caption1,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 2.dp, bottom = 3.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    PrismText(
                        text = "在库估值",
                        style = typography.caption1Emphasized,
                        color = colorScheme.onSurfaceVariant,
                    )
                    if (primaryValue == null) {
                        PrismText(
                            text = "—",
                            style = typography.title3Emphasized,
                            color = colorScheme.onSurfaceVariant,
                        )
                    } else {
                        PrismText(
                            text = formatCompactPrice(primaryValue.second, primaryValue.first),
                            style = typography.title3Emphasized,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (secondaryValues.isNotEmpty()) {
                            PrismText(
                                text = secondaryValues.joinToString(" ") { (cur, minor) ->
                                    "+${formatCompactPrice(minor, cur)}"
                                },
                                style = typography.caption2,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StockSummaryMetricTile(
                    label = "已过期",
                    count = state.expiredCount,
                    active = state.filter == StockFilter.ATTENTION && state.expiredCount > 0,
                    accentColor = colorScheme.destructive,
                    accentContainer = colorScheme.errorContainer,
                    accentOnContainer = colorScheme.onErrorContainer,
                    onClick = { onToggleFilter(StockFilter.ATTENTION) },
                    modifier = Modifier.weight(1f),
                )
                StockSummaryMetricTile(
                    label = "临期",
                    count = state.expiringSoonCount,
                    active = state.filter == StockFilter.ATTENTION && state.expiringSoonCount > 0,
                    accentColor = colorScheme.warning,
                    accentContainer = colorScheme.warningContainer,
                    accentOnContainer = colorScheme.onWarningContainer,
                    onClick = { onToggleFilter(StockFilter.ATTENTION) },
                    modifier = Modifier.weight(1f),
                )
                StockSummaryMetricTile(
                    label = "待补货",
                    count = state.lowStockCount,
                    active = state.filter == StockFilter.LOW_STOCK,
                    accentColor = colorScheme.primary,
                    accentContainer = colorScheme.primaryContainer,
                    accentOnContainer = colorScheme.onPrimaryContainer,
                    onClick = { onToggleFilter(StockFilter.LOW_STOCK) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StockSummaryMetricTile(
    label: String,
    count: Int,
    active: Boolean,
    accentColor: Color,
    accentContainer: Color,
    accentOnContainer: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val hasAlert = count > 0
    val bgColor = when {
        active -> accentContainer
        hasAlert -> accentContainer.copy(alpha = if (colorScheme.isDark) 0.52f else 0.72f)
        else -> SurfaceLevel.Block.colorOf(colorScheme)
    }
    val valueColor = when {
        active -> accentOnContainer
        hasAlert -> accentColor
        else -> colorScheme.onSurfaceVariant
    }
    val labelColor = when {
        active -> accentOnContainer.copy(alpha = 0.88f)
        hasAlert -> accentOnContainer.copy(alpha = 0.82f)
        else -> colorScheme.onSurfaceVariant
    }

    PressSurface(
        onClick = onClick,
        shape = AppShape.Md,
        look = PressLook.Ink,
        modifier = modifier
            .clip(AppShape.Md)
            .background(bgColor, AppShape.Md)
            .let { mod ->
                if (active) mod.border(1.dp, accentColor.copy(alpha = 0.5f), AppShape.Md) else mod
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrismText(
                text = label,
                style = typography.caption1,
                color = labelColor,
                maxLines = 1,
            )
            PrismText(
                text = count.toString(),
                style = typography.subheadlineEmphasized,
                color = valueColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun StockFilterRow(
    state: StockUiState,
    onFilterSelect: (StockFilter) -> Unit,
    onAiScanClicked: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onAiScanClicked != null) {
            item(key = "stock_ai_scan") {
                PrismChip(
                    label = "AI 识图",
                    selected = true,
                    onClick = onAiScanClicked,
                )
            }
        }
        item(key = "filter_all") {
            PrismChip(
                label = "全部",
                selected = state.filter == StockFilter.ALL,
                onClick = { onFilterSelect(StockFilter.ALL) },
            )
        }
        item(key = "filter_attention") {
            val label = if (state.attentionCount > 0) "临期/过期 ${state.attentionCount}" else "临期/过期"
            PrismChip(
                label = label,
                selected = state.filter == StockFilter.ATTENTION,
                onClick = { onFilterSelect(StockFilter.ATTENTION) },
            )
        }
        item(key = "filter_low") {
            val label = if (state.lowStockCount > 0) "待补货 ${state.lowStockCount}" else "待补货"
            PrismChip(
                label = label,
                selected = state.filter == StockFilter.LOW_STOCK,
                onClick = { onFilterSelect(StockFilter.LOW_STOCK) },
            )
        }
        item(key = "filter_out") {
            val label = if (state.outOfStockCount > 0) "已用完 ${state.outOfStockCount}" else "已用完"
            PrismChip(
                label = label,
                selected = state.filter == StockFilter.OUT_OF_STOCK,
                onClick = { onFilterSelect(StockFilter.OUT_OF_STOCK) },
            )
        }
    }
}

@Composable
private fun StockLedgerRow(
    entry: StockEntry,
    nowMs: Long,
    onClick: () -> Unit,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
    onQuantityClick: () -> Unit,
    onRestockClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val status = entry.expiryStatus(nowMs)
    val daysLeft = entry.daysUntilEarliestExpiry(nowMs)
    val activeBatches = entry.activeBatches
    val primaryLocation = entry.item.location?.trim()?.takeIf { it.isNotEmpty() }
        ?: activeBatches.firstOrNull()?.location?.trim()?.takeIf { it.isNotEmpty() }
    val hasOpened = activeBatches.any { it.openedAt != null }

    val expiryText = entry.earliestExpiryAt?.let { expiry ->
        when {
            daysLeft == null -> null
            daysLeft < 0 -> "过期 ${-daysLeft}天 (${formatDate(expiry)})"
            daysLeft == 0 -> "今天到期"
            daysLeft <= entry.item.alertDays -> "剩 ${daysLeft}天 (${formatDate(expiry)})"
            else -> "至 ${formatDate(expiry)}"
        }
    }

    val batchCountText = if (activeBatches.size > 1) "${activeBatches.size}批" else null
    val openedText = if (hasOpened) "已开封" else null
    val valueText = entry.totalValueMinor?.let { formatCompactPrice(it, entry.item.currency) }

    val subtitle = if (entry.isOutOfStock) {
        listOfNotNull(
            primaryLocation,
            entry.item.lastUnitPriceMinor?.let {
                "上次 ${formatCompactPrice(it, entry.item.currency)}/${entry.item.unit}"
            },
            entry.item.notes?.trim()?.takeIf { it.isNotEmpty() },
        ).joinToString(" · ").ifEmpty { "点击补货入库" }
    } else {
        listOfNotNull(
            expiryText,
            primaryLocation,
            batchCountText,
            openedText,
            valueText,
        ).joinToString(" · ").ifEmpty { "未设保质期" }
    }

    PressSurface(
        onClick = onClick,
        look = PressLook.Ink,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!entry.item.coverImageUri.isNullOrBlank()) {
                EntityThumbnail(
                    imageUri = entry.item.coverImageUri,
                    fallbackLabel = entry.item.name,
                    size = 42.dp,
                    cornerRadius = 11.dp,
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PrismText(
                        text = entry.item.name,
                        style = typography.subheadlineEmphasized,
                        color = if (entry.isOutOfStock) colorScheme.onSurfaceVariant else colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    when (status) {
                        StockExpiryStatus.EXPIRED -> StockStatusPill(
                            text = if (daysLeft != null && daysLeft < 0) "过期${-daysLeft}天" else "已过期",
                            containerColor = colorScheme.errorContainer,
                            contentColor = colorScheme.destructive,
                        )
                        StockExpiryStatus.EXPIRING_SOON -> StockStatusPill(
                            text = if (daysLeft == 0) "今日到期" else "剩${daysLeft}天",
                            containerColor = colorScheme.warningContainer,
                            contentColor = colorScheme.onWarningContainer,
                        )
                        else -> if (entry.isLowStock && !entry.isOutOfStock) {
                            StockStatusPill(
                                text = "待补货",
                                containerColor = colorScheme.primaryContainer,
                                contentColor = colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                PrismText(
                    text = subtitle,
                    style = typography.caption1,
                    color = when (status) {
                        StockExpiryStatus.EXPIRED -> colorScheme.destructive.copy(alpha = 0.88f)
                        StockExpiryStatus.EXPIRING_SOON -> colorScheme.warning
                        else -> colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(10.dp))

            if (entry.isOutOfStock) {
                PressSurface(
                    onClick = onRestockClick,
                    shape = AppShape.Full,
                    look = PressLook.Tint,
                    role = Role.Button,
                    modifier = Modifier
                        .height(34.dp)
                        .clip(AppShape.Full)
                        .background(colorScheme.primaryContainer, AppShape.Full),
                ) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        GlyphIcon(
                            glyph = Glyphs.Add,
                            size = 14.dp,
                            color = colorScheme.onPrimaryContainer,
                        )
                        PrismText(
                            text = "补货",
                            style = typography.footnoteEmphasized,
                            color = colorScheme.onPrimaryContainer,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                StockInlineStepper(
                    quantityText = "${formatStockQuantity(entry.totalQuantity)}${entry.item.unit}",
                    canDecrement = !entry.isOutOfStock,
                    onDecrement = onDecrement,
                    onQuantityClick = onQuantityClick,
                    onIncrement = onIncrement,
                )
            }
        }
    }
}

@Composable
internal fun StockStatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(AppShape.Full)
            .background(containerColor, AppShape.Full)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        PrismText(
            text = text,
            style = PrismTheme.typography.caption2.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
            maxLines = 1,
        )
    }
}

@Composable
internal fun StockInlineStepper(
    quantityText: String,
    canDecrement: Boolean,
    onDecrement: () -> Unit,
    onQuantityClick: (() -> Unit)?,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val haptic = LocalHapticFeedback.current
    val pillBg = SurfaceLevel.Block.colorOf(colorScheme)

    Row(
        modifier = modifier
            .height(34.dp)
            .clip(AppShape.Full)
            .background(pillBg, AppShape.Full)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PressSurface(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onDecrement()
            },
            enabled = canDecrement,
            shape = AppShape.Circle,
            look = PressLook.Ink,
            role = Role.Button,
            modifier = Modifier.size(30.dp),
        ) {
            GlyphIcon(
                glyph = Glyphs.Minus,
                size = 15.dp,
                color = if (canDecrement) colorScheme.onSurface else colorScheme.onSurface.copy(alpha = 0.3f),
                modifier = Modifier.align(Alignment.Center),
            )
        }

        if (onQuantityClick != null) {
            PressSurface(
                onClick = onQuantityClick,
                shape = AppShape.Sm,
                look = PressLook.Ink,
                role = Role.Button,
                modifier = Modifier
                    .defaultMinSize(minWidth = 38.dp)
                    .height(30.dp),
            ) {
                PrismText(
                    text = quantityText,
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 4.dp),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 38.dp)
                    .height(30.dp),
                contentAlignment = Alignment.Center,
            ) {
                PrismText(
                    text = quantityText,
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        PressSurface(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onIncrement()
            },
            shape = AppShape.Circle,
            look = PressLook.Ink,
            role = Role.Button,
            modifier = Modifier.size(30.dp),
        ) {
            GlyphIcon(
                glyph = Glyphs.Add,
                size = 15.dp,
                color = colorScheme.primary,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
fun StockQuickQuantityDialog(
    entry: StockEntry,
    onConfirm: (Double) -> Unit,
    onDismissRequest: () -> Unit,
) {
    var input by remember(entry.item.uuid, entry.totalQuantity) {
        mutableStateOf(formatStockQuantity(entry.totalQuantity))
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val parsed = parseStockQuantity(input)
        if (parsed == null) {
            errorText = "请输入有效数量（支持小数，例如 1.5）"
            return
        }
        onConfirm(parsed)
    }

    fun adjustBy(delta: Double) {
        val current = parseStockQuantity(input) ?: entry.totalQuantity
        input = formatStockQuantity(roundStockQuantity(current + delta))
        errorText = null
    }

    PrismAlertDialog(
        onDismissRequest = onDismissRequest,
        title = "修改数量",
        message = "${entry.item.name}（单位：${entry.item.unit}）",
        actions = listOf(
            PrismDialogAction(label = "取消", onClick = onDismissRequest),
            PrismDialogAction(label = "确定", onClick = { submit() }, primary = true),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PrismTextField(
                value = input,
                onValueChange = {
                    input = it
                    errorText = null
                },
                placeholder = "输入数量，如 2 或 1.5",
                errorText = errorText,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PrismChip(label = "-0.5", selected = false, onClick = { adjustBy(-0.5) })
                PrismChip(label = "+0.5", selected = false, onClick = { adjustBy(0.5) })
                PrismChip(label = "+1", selected = false, onClick = { adjustBy(1.0) })
                PrismChip(label = "+5", selected = false, onClick = { adjustBy(5.0) })
                PrismChip(
                    label = "清零",
                    selected = false,
                    onClick = {
                        input = "0"
                        errorText = null
                    },
                )
            }
        }
    }
}

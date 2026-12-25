package com.thingory.feature.capture

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismCard
import com.prismui.components.PrismDivider
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismOutlinedButton
import com.prismui.components.PrismSwitch
import com.prismui.components.PrismText
import com.prismui.components.PrismTonalButton
import com.prismui.components.TonalButtonSize
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.SurfaceScope
import com.thingory.core.designsystem.AmberButton
import com.thingory.shared.domain.OrganizeItemChange
import com.thingory.shared.domain.OrganizeMode
import com.thingory.shared.domain.OrganizeOptions
import com.thingory.shared.domain.OrganizeUndoSnapshot

/**
 * AI 批量整理启动面板：
 * - 选择整理模式（默认保守「仅补全与细分数码」，可选「全面规范整理」+ 标题精简开关）；
 * - 若存在历史整理快照，提供轻量查看报告与一键撤销入口。
 */
@Composable
fun OrganizeLaunchSheet(
    latestSnapshot: OrganizeUndoSnapshot?,
    isOrganizeRunning: Boolean = false,
    onStartOrganize: (OrganizeOptions) -> Unit,
    onOpenLatestReport: (snapshotId: String) -> Unit,
    onUndoLatestSnapshot: (snapshotId: String) -> Unit = {},
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    var mode by remember { mutableStateOf(OrganizeMode.FILL_MISSING_ONLY) }
    var cleanVerboseNames by remember { mutableStateOf(false) }
    var allowCreateCategories by remember { mutableStateOf(true) }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "AI 整理家当",
    ) {
        SurfaceScope(SurfaceLevel.Card) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 模式选择卡
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OrganizeModeOptionCard(
                        title = OrganizeMode.FILL_MISSING_ONLY.displayName,
                        badge = "推荐",
                        description = "补全空白品牌型号，细分数码",
                        selected = mode == OrganizeMode.FILL_MISSING_ONLY,
                        onClick = { mode = OrganizeMode.FILL_MISSING_ONLY },
                    )
                    OrganizeModeOptionCard(
                        title = OrganizeMode.FULL_NORMALIZE.displayName,
                        badge = null,
                        description = "统一分类、品牌名与型号",
                        selected = mode == OrganizeMode.FULL_NORMALIZE,
                        onClick = { mode = OrganizeMode.FULL_NORMALIZE },
                    )
                }

                // 轻量开关组
                PrismCard(
                    shape = AppShape.Lg,
                    level = SurfaceLevel.Block,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OrganizeOptionToggleRow(
                            title = "自动新建分类",
                            checked = allowCreateCategories,
                            onCheckedChange = { allowCreateCategories = it },
                        )
                        AnimatedVisibility(
                            visible = mode == OrganizeMode.FULL_NORMALIZE,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                PrismDivider(startIndent = 14.dp)
                                OrganizeOptionToggleRow(
                                    title = "精简冗长标题",
                                    checked = cleanVerboseNames,
                                    onCheckedChange = { cleanVerboseNames = it },
                                )
                            }
                        }
                    }
                }

                // 最近一次整理快照入口
                if (latestSnapshot != null) {
                    val canUndo = !latestSnapshot.fullyReverted && latestSnapshot.activeChangeCount > 0
                    PrismCard(
                        onClick = { onOpenLatestReport(latestSnapshot.snapshotId) },
                        shape = AppShape.Lg,
                        level = SurfaceLevel.Block,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            GlyphIcon(
                                glyph = Glyphs.CheckCircle,
                                size = 18.dp,
                                color = if (canUndo) colorScheme.primary else colorScheme.onSurfaceVariant,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                PrismText(
                                    text = "上次整理报告",
                                    style = typography.footnoteEmphasized,
                                    color = colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                PrismText(
                                    text = latestSnapshot.summary.ifBlank {
                                        "更新 ${latestSnapshot.changes.size} 件物品"
                                    },
                                    style = typography.caption1,
                                    color = colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (canUndo) {
                                PrismTonalButton(
                                    text = "撤销",
                                    size = TonalButtonSize.Compact,
                                    useGlass = false,
                                    tint = colorScheme.destructive.copy(
                                        alpha = if (colorScheme.isDark) 0.18f else 0.10f,
                                    ),
                                    contentColor = colorScheme.destructive,
                                    onClick = { onUndoLatestSnapshot(latestSnapshot.snapshotId) },
                                )
                            }
                            PrismTonalButton(
                                text = "查看",
                                size = TonalButtonSize.Compact,
                                useGlass = false,
                                tint = colorScheme.primaryContainer,
                                contentColor = colorScheme.onPrimaryContainer,
                                onClick = { onOpenLatestReport(latestSnapshot.snapshotId) },
                            )
                        }
                    }
                }

                // 开始按钮
                AmberButton(
                    onClick = {
                        onStartOrganize(
                            OrganizeOptions(
                                mode = mode,
                                cleanVerboseNames = mode == OrganizeMode.FULL_NORMALIZE && cleanVerboseNames,
                                allowCreateCategories = allowCreateCategories,
                                allowWebSearch = true,
                            ),
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                ) {
                    PrismText(
                        text = if (isOrganizeRunning) "查看整理进度" else "开始后台整理",
                        style = typography.subheadlineEmphasized,
                    )
                }
            }
        }
    }
}

@Composable
private fun OrganizeModeOptionCard(
    title: String,
    badge: String?,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val borderStroke = if (selected) {
        BorderStroke(1.5.dp, colorScheme.primary)
    } else {
        BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.45f))
    }
    val containerColor = if (selected) {
        colorScheme.primaryContainer.copy(alpha = if (colorScheme.isDark) 0.24f else 0.36f)
    } else {
        SurfaceLevel.Block.colorOf(colorScheme)
    }

    PressSurface(
        onClick = onClick,
        shape = AppShape.Lg,
        look = PressLook.Ink,
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShape.Lg)
            .background(containerColor, AppShape.Lg)
            .border(borderStroke, AppShape.Lg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PrismText(
                        text = title,
                        style = typography.subheadlineEmphasized,
                        color = colorScheme.onSurface,
                    )
                    if (badge != null) {
                        Box(
                            modifier = Modifier
                                .clip(AppShape.Full)
                                .background(colorScheme.primaryContainer, AppShape.Full)
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        ) {
                            PrismText(
                                text = badge,
                                style = typography.caption2.copy(fontWeight = FontWeight.Medium),
                                color = colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                PrismText(
                    text = description,
                    style = typography.footnote,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) colorScheme.primary else colorScheme.surfaceContainerHighest,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    GlyphIcon(
                        glyph = Glyphs.Check,
                        size = 12.dp,
                        color = colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun OrganizeOptionToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PrismText(
            text = title,
            style = typography.subheadlineEmphasized,
            color = colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        PrismSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

/**
 * AI 整理变更报告与安全撤销面板：
 * - 顶部汇总本次更新件数与新建分类；
 * - 中间 `LazyColumn` 逐条呈现 `Before ➔ After` 变更卡，支持单条安全撤回；
 * - 底部提供「一键全部撤销」与「完成」。
 */
@Composable
fun OrganizeReportSheet(
    snapshot: OrganizeUndoSnapshot,
    onUndoSingle: (itemUuid: String) -> Unit,
    onUndoAll: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val totalCount = snapshot.changes.size
    val activeCount = snapshot.activeChangeCount
    val revertedCount = totalCount - activeCount
    val canUndoAll = !snapshot.fullyReverted && activeCount > 0

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "整理变更报告",
    ) {
        SurfaceScope(SurfaceLevel.Card) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 顶部总结卡
                PrismCard(
                    shape = AppShape.Lg,
                    level = SurfaceLevel.Block,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            GlyphIcon(
                                glyph = Glyphs.CheckCircle,
                                size = 18.dp,
                                color = if (canUndoAll) colorScheme.statusFills.success else colorScheme.onSurfaceVariant,
                                fill = 1f,
                            )
                            PrismText(
                                text = snapshot.summary.ifBlank { "本次共更新 $totalCount 件物品" },
                                style = typography.subheadlineEmphasized,
                                color = colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        val statusDetail = buildString {
                            append("共 $totalCount 件变更")
                            if (snapshot.fullyReverted || (totalCount > 0 && activeCount == 0)) {
                                append(" · 已全部撤销")
                            } else if (revertedCount > 0) {
                                append(" · 已撤回 $revertedCount 件")
                            }
                        }
                        PrismText(
                            text = statusDetail,
                            style = typography.caption1,
                            color = colorScheme.onSurfaceVariant,
                        )

                        if (snapshot.createdCategoryNames.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                PrismText(
                                    text = "新建分类",
                                    style = typography.caption2,
                                    color = colorScheme.onSurfaceVariant,
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    items(snapshot.createdCategoryNames) { catName ->
                                        Box(
                                            modifier = Modifier
                                                .clip(AppShape.Full)
                                                .background(colorScheme.primaryContainer, AppShape.Full)
                                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                        ) {
                                            PrismText(
                                                text = catName,
                                                style = typography.caption2.copy(fontWeight = FontWeight.Medium),
                                                color = colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 变更明细列表
                if (snapshot.changes.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PrismText(
                            text = "暂无变更",
                            style = typography.footnote,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp, max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(snapshot.changes, key = { it.itemUuid }) { change ->
                            OrganizeChangeCard(
                                change = change,
                                onUndo = { onUndoSingle(change.itemUuid) },
                            )
                        }
                    }
                }

                // 底部操作栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canUndoAll) {
                        PrismOutlinedButton(
                            text = "一键全部撤销",
                            onClick = onUndoAll,
                            height = 48.dp,
                            modifier = Modifier.weight(1.15f),
                        )
                    }
                    AmberButton(
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f),
                    ) {
                        PrismText(
                            text = "完成",
                            style = typography.subheadlineEmphasized,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrganizeChangeCard(
    change: OrganizeItemChange,
    onUndo: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val displayTitle = change.itemDisplayName
        .ifBlank { change.afterName }
        .ifBlank { change.beforeName }
        .ifBlank { "未命名物品" }

    PrismCard(
        shape = AppShape.Lg,
        level = SurfaceLevel.Block,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (change.reverted) 0.62f else 1f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrismText(
                    text = displayTitle,
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (change.reverted) {
                    Box(
                        modifier = Modifier
                            .clip(AppShape.Full)
                            .background(colorScheme.surfaceContainerHighest, AppShape.Full)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        PrismText(
                            text = "已撤回",
                            style = typography.caption2,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    PrismTonalButton(
                        text = "撤回",
                        size = TonalButtonSize.Compact,
                        useGlass = false,
                        tint = colorScheme.surfaceContainerHigh,
                        contentColor = colorScheme.onSurface,
                        onClick = onUndo,
                    )
                }
            }

            if (change.beforeName != change.afterName) {
                ChangeDiffRow(
                    label = "名称",
                    before = change.beforeName.ifBlank { "空" },
                    after = change.afterName.ifBlank { "空" },
                    reverted = change.reverted,
                )
            }
            if (change.beforeCategoryId != change.afterCategoryId ||
                change.beforeCategoryName != change.afterCategoryName
            ) {
                ChangeDiffRow(
                    label = "分类",
                    before = change.beforeCategoryName?.takeIf { it.isNotBlank() } ?: "未分类",
                    after = change.afterCategoryName?.takeIf { it.isNotBlank() } ?: "未分类",
                    reverted = change.reverted,
                )
            }
            if (change.beforeBrand != change.afterBrand) {
                ChangeDiffRow(
                    label = "品牌",
                    before = change.beforeBrand?.takeIf { it.isNotBlank() } ?: "未填",
                    after = change.afterBrand?.takeIf { it.isNotBlank() } ?: "未填",
                    reverted = change.reverted,
                )
            }
            if (change.beforeModel != change.afterModel) {
                ChangeDiffRow(
                    label = "型号",
                    before = change.beforeModel?.takeIf { it.isNotBlank() } ?: "未填",
                    after = change.afterModel?.takeIf { it.isNotBlank() } ?: "未填",
                    reverted = change.reverted,
                )
            }

            if (change.reason.isNotBlank()) {
                PrismText(
                    text = change.reason,
                    style = typography.caption2,
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ChangeDiffRow(
    label: String,
    before: String,
    after: String,
    reverted: Boolean,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(AppShape.Sm)
                .background(colorScheme.surfaceContainerHigh, AppShape.Sm)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            PrismText(
                text = label,
                style = typography.caption2,
                color = colorScheme.onSurfaceVariant,
            )
        }
        PrismText(
            text = before,
            style = typography.footnote.copy(
                textDecoration = if (reverted) TextDecoration.None else TextDecoration.LineThrough,
            ),
            color = colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        PrismText(
            text = "➔",
            style = typography.caption1,
            color = colorScheme.primary,
        )
        PrismText(
            text = after,
            style = typography.footnoteEmphasized,
            color = if (reverted) colorScheme.onSurfaceVariant else colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(2.dp))
    }
}

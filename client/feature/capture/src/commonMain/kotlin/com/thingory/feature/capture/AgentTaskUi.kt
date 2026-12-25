package com.thingory.feature.capture

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismActivityIndicator
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismIconButton
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismOutlinedButton
import com.prismui.components.PrismSearchField
import com.prismui.components.PrismText
import com.prismui.components.PrismTextButton
import com.prismui.components.PrismTonalButton
import com.prismui.components.TonalButtonSize
import com.prismui.icons.GlyphBadge
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.GlyphTone
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.SurfaceScope
import com.thingory.core.designsystem.AmberButton
import com.thingory.core.designsystem.LoadingBlock
import com.thingory.shared.domain.AgentLogEntry
import com.thingory.shared.domain.AgentLogKind
import com.thingory.shared.domain.AgentTaskKind
import com.thingory.shared.domain.AgentTaskPhase
import com.thingory.shared.domain.AgentTaskState
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.TaskItemCoverSlot
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.readBytes
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

// ------------------------------------------------------------------
// 1. 多任务活动中心 & 实时 Agent 活动流面板（AgentActivitySheet）
// ------------------------------------------------------------------

@Composable
fun AgentActivitySheet(
    tasks: List<AgentTaskState>,
    selectedTaskId: String?,
    onSelectTask: (String?) -> Unit,
    onDismissRequest: () -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (String) -> Unit,
    onDismissTask: (String) -> Unit,
    onClearFinishedTasks: () -> Unit,
    onOpenCoverPicker: (taskId: String) -> Unit,
    onOpenOrganizeReport: (snapshotId: String) -> Unit = {},
    onUndoOrganizeSnapshot: (snapshotId: String) -> Unit = {},
    onConfigureAi: () -> Unit = {},
) {
    if (tasks.isEmpty()) return

    val taskCache = remember { mutableMapOf<String, AgentTaskState>() }
    tasks.forEach { taskCache[it.taskId] = it }

    val selectedTask: AgentTaskState? = remember(tasks, selectedTaskId) {
        when {
            tasks.size == 1 -> tasks.first()
            selectedTaskId != null -> tasks.firstOrNull { it.taskId == selectedTaskId }
            else -> null
        }
    }
    val effectiveTaskId = selectedTask?.taskId
    val sheetTitle = if (selectedTask != null) {
        selectedTask.title.ifBlank { "后台任务" }
    } else {
        "后台任务 (${tasks.size})"
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = sheetTitle,
    ) {
        SurfaceScope(SurfaceLevel.Card) {
            AnimatedContent(
                targetState = effectiveTaskId,
                transitionSpec = { PrismMotion.fadeTabEnter() togetherWith PrismMotion.fadeTabExit() },
                label = "AgentActivitySheetView",
            ) { targetTaskId ->
                val targetTask = targetTaskId?.let { id ->
                    tasks.firstOrNull { it.taskId == id } ?: taskCache[id]
                }
                if (targetTask == null) {
                    AgentTaskOverviewContent(
                        tasks = tasks,
                        onSelectTask = { taskId -> onSelectTask(taskId) },
                        onCancelTask = onCancelTask,
                        onRetryTask = onRetryTask,
                        onDismissTask = onDismissTask,
                        onClearFinishedTasks = onClearFinishedTasks,
                        onOpenCoverPicker = onOpenCoverPicker,
                        onOpenOrganizeReport = onOpenOrganizeReport,
                        onDismissRequest = onDismissRequest,
                    )
                } else {
                    AgentSingleTaskDetailContent(
                        task = targetTask,
                        totalTaskCount = tasks.size,
                        onBackToOverview = { onSelectTask(null) },
                        onDismissRequest = onDismissRequest,
                        onCancel = { onCancelTask(targetTask.taskId) },
                        onRetry = { onRetryTask(targetTask.taskId) },
                        onOpenCoverPicker = { onOpenCoverPicker(targetTask.taskId) },
                        onOpenOrganizeReport = {
                            targetTask.organizeSnapshotId?.let(onOpenOrganizeReport)
                        },
                        onUndoOrganizeSnapshot = {
                            targetTask.organizeSnapshotId?.let(onUndoOrganizeSnapshot)
                        },
                        onClearTask = { onDismissTask(targetTask.taskId) },
                        onConfigureAi = onConfigureAi,
                    )
                }
            }
        }
    }
}

@Composable
private fun AgentTaskOverviewContent(
    tasks: List<AgentTaskState>,
    onSelectTask: (String) -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (String) -> Unit,
    onDismissTask: (String) -> Unit,
    onClearFinishedTasks: () -> Unit,
    onOpenCoverPicker: (String) -> Unit,
    onOpenOrganizeReport: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val hasRunning = tasks.any { it.isRunning }
    val runningCount = tasks.count { it.isRunning }
    val finishedCount = tasks.size - runningCount

    var nowMs by remember { mutableLongStateOf(currentEpochMs()) }
    LaunchedEffect(hasRunning) {
        while (hasRunning) {
            nowMs = currentEpochMs()
            delay(500)
        }
        nowMs = currentEpochMs()
    }

    val summaryText = when {
        runningCount > 0 && finishedCount > 0 -> "$runningCount 个进行中 · $finishedCount 个已结束"
        runningCount > 0 -> "$runningCount 个任务进行中"
        else -> "$finishedCount 个任务已结束"
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (hasRunning) {
                    PrismActivityIndicator(size = 12.dp, color = colorScheme.primary)
                }
                PrismText(
                    text = summaryText,
                    style = typography.footnote,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            if (finishedCount > 0) {
                PrismTextButton(
                    text = "清除已完成",
                    onClick = onClearFinishedTasks,
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(tasks, key = { it.taskId }) { task ->
                AgentTaskOverviewCard(
                    task = task,
                    nowMs = nowMs,
                    onClick = { onSelectTask(task.taskId) },
                    onCancel = { onCancelTask(task.taskId) },
                    onRetry = { onRetryTask(task.taskId) },
                    onDismiss = { onDismissTask(task.taskId) },
                    onOpenCoverPicker = { onOpenCoverPicker(task.taskId) },
                    onOpenOrganizeReport = {
                        task.organizeSnapshotId?.let(onOpenOrganizeReport)
                    },
                )
            }
        }

        PrismOutlinedButton(
            text = if (hasRunning) "后台运行" else "收起",
            onClick = onDismissRequest,
            height = 46.dp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AgentTaskOverviewCard(
    task: AgentTaskState,
    nowMs: Long,
    onClick: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onOpenCoverPicker: () -> Unit,
    onOpenOrganizeReport: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val elapsedMs = ((task.finishedAtMs ?: nowMs) - task.startedAtMs).coerceAtLeast(0L)
    val metaLine = remember(task.modelBadge, task.searchBadge) {
        buildList {
            task.modelBadge.trim().takeIf { it.isNotEmpty() }?.let(::add)
            task.searchBadge.trim().takeIf { it.isNotEmpty() }?.let(::add)
        }.joinToString(" · ")
    }
    val latestThumbnails = remember(task.logs) {
        task.logs.lastOrNull { it.previewThumbnails.isNotEmpty() }?.previewThumbnails.orEmpty()
    }

    val statusColor = when {
        task.isRunning -> colorScheme.primary
        task.phase == AgentTaskPhase.READY_FOR_COVER_PICK -> colorScheme.primary
        task.phase == AgentTaskPhase.COMPLETED -> colorScheme.statusFills.success
        task.phase == AgentTaskPhase.FAILED -> colorScheme.statusFills.error
        task.phase == AgentTaskPhase.CANCELLED -> colorScheme.statusFills.warning
        else -> colorScheme.onSurfaceVariant
    }

    PrismCard(
        onClick = onClick,
        shape = AppShape.Lg,
        level = SurfaceLevel.Block,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (task.sourcePreviewBytes != null) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(AppShape.Md)
                            .background(SurfaceLevel.Card.colorOf(colorScheme), AppShape.Md),
                        contentAlignment = Alignment.Center,
                    ) {
                        CaptureAsyncImage(
                            model = task.sourcePreviewBytes,
                            contentDescription = "原图",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    val (badgeGlyph, badgeTone) = when (task.kind) {
                        AgentTaskKind.INTAKE -> Glyphs.Sparkles to GlyphTone.Data
                        AgentTaskKind.COVER_SEARCH -> Glyphs.Search to GlyphTone.Data
                        AgentTaskKind.ORGANIZE -> Glyphs.Sort to GlyphTone.Connection
                    }
                    GlyphBadge(
                        glyph = badgeGlyph,
                        tone = badgeTone,
                        size = 44.dp,
                        glyphSize = 19.dp,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        PrismText(
                            text = task.title.ifBlank { "后台任务" },
                            style = typography.subheadlineEmphasized,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        PrismText(
                            text = formatElapsedShort(elapsedMs),
                            style = typography.caption2,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        when {
                            task.isRunning -> {
                                PrismActivityIndicator(size = 12.dp, color = colorScheme.primary)
                            }
                            task.phase == AgentTaskPhase.READY_FOR_COVER_PICK -> {
                                GlyphIcon(
                                    glyph = Glyphs.Sparkles,
                                    size = 12.dp,
                                    color = colorScheme.primary,
                                )
                            }
                            task.phase == AgentTaskPhase.COMPLETED -> {
                                GlyphIcon(
                                    glyph = Glyphs.CheckCircle,
                                    size = 12.dp,
                                    color = colorScheme.statusFills.success,
                                    fill = 1f,
                                )
                            }
                            task.phase == AgentTaskPhase.FAILED -> {
                                GlyphIcon(
                                    glyph = Glyphs.Error,
                                    size = 12.dp,
                                    color = colorScheme.statusFills.error,
                                )
                            }
                            else -> {
                                GlyphIcon(
                                    glyph = Glyphs.Warning,
                                    size = 12.dp,
                                    color = colorScheme.statusFills.warning,
                                )
                            }
                        }
                        PrismText(
                            text = task.statusSummary.ifBlank { phaseLabel(task.phase) },
                            style = typography.footnote,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (metaLine.isNotEmpty()) {
                        PrismText(
                            text = metaLine,
                            style = typography.caption2,
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                GlyphIcon(
                    glyph = Glyphs.ChevronForward,
                    size = 16.dp,
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                )
            }

            if (latestThumbnails.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(start = 56.dp),
                ) {
                    items(latestThumbnails.take(4)) { url ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(AppShape.Sm)
                                .background(SurfaceLevel.Card.colorOf(colorScheme), AppShape.Sm)
                                .border(
                                    BorderStroke(0.5.dp, colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                    AppShape.Sm,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            CaptureAsyncImage(
                                model = url,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val hintText = when {
                    task.itemSlots.isNotEmpty() -> "${task.itemSlots.size} 件"
                    task.logs.isNotEmpty() -> "${task.logs.size} 条日志"
                    else -> ""
                }
                PrismText(
                    text = hintText,
                    style = typography.caption2,
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when {
                        task.isRunning -> {
                            PrismTonalButton(
                                text = "取消",
                                size = TonalButtonSize.Compact,
                                useGlass = false,
                                tint = colorScheme.destructive.copy(
                                    alpha = if (colorScheme.isDark) 0.18f else 0.10f,
                                ),
                                contentColor = colorScheme.destructive,
                                onClick = onCancel,
                            )
                        }
                        task.phase == AgentTaskPhase.READY_FOR_COVER_PICK -> {
                            PrismTonalButton(
                                text = "选封面",
                                size = TonalButtonSize.Compact,
                                useGlass = false,
                                tint = colorScheme.primaryContainer,
                                contentColor = colorScheme.onPrimaryContainer,
                                onClick = onOpenCoverPicker,
                            )
                            PrismIconButton(
                                glyph = Glyphs.Close,
                                contentDescription = "清除任务",
                                size = 32.dp,
                                glyphSize = 15.dp,
                                tint = colorScheme.onSurfaceVariant,
                                onClick = onDismiss,
                            )
                        }
                        task.phase == AgentTaskPhase.COMPLETED &&
                            task.kind == AgentTaskKind.ORGANIZE &&
                            !task.organizeSnapshotId.isNullOrBlank() -> {
                            PrismTonalButton(
                                text = "查看明细",
                                size = TonalButtonSize.Compact,
                                useGlass = false,
                                tint = colorScheme.primaryContainer,
                                contentColor = colorScheme.onPrimaryContainer,
                                onClick = onOpenOrganizeReport,
                            )
                            PrismIconButton(
                                glyph = Glyphs.Close,
                                contentDescription = "清除任务",
                                size = 32.dp,
                                glyphSize = 15.dp,
                                tint = colorScheme.onSurfaceVariant,
                                onClick = onDismiss,
                            )
                        }
                        task.phase == AgentTaskPhase.FAILED || task.phase == AgentTaskPhase.CANCELLED -> {
                            if (task.canRetry) {
                                PrismTonalButton(
                                    text = "重试",
                                    size = TonalButtonSize.Compact,
                                    useGlass = false,
                                    tint = colorScheme.primaryContainer,
                                    contentColor = colorScheme.onPrimaryContainer,
                                    onClick = onRetry,
                                )
                            }
                            PrismIconButton(
                                glyph = Glyphs.Close,
                                contentDescription = "清除任务",
                                size = 32.dp,
                                glyphSize = 15.dp,
                                tint = colorScheme.onSurfaceVariant,
                                onClick = onDismiss,
                            )
                        }
                        else -> {
                            PrismIconButton(
                                glyph = Glyphs.Close,
                                contentDescription = "清除任务",
                                size = 32.dp,
                                glyphSize = 15.dp,
                                tint = colorScheme.onSurfaceVariant,
                                onClick = onDismiss,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentSingleTaskDetailContent(
    task: AgentTaskState,
    totalTaskCount: Int,
    onBackToOverview: () -> Unit,
    onDismissRequest: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onOpenCoverPicker: () -> Unit,
    onOpenOrganizeReport: () -> Unit,
    onUndoOrganizeSnapshot: () -> Unit,
    onClearTask: () -> Unit,
    onConfigureAi: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val listState = rememberLazyListState()

    var nowMs by remember(task.taskId) { mutableLongStateOf(currentEpochMs()) }
    LaunchedEffect(task.taskId, task.isRunning) {
        while (task.isRunning) {
            nowMs = currentEpochMs()
            delay(500)
        }
        nowMs = task.finishedAtMs ?: currentEpochMs()
    }

    LaunchedEffect(task.taskId, task.logs.size) {
        if (task.logs.isNotEmpty()) {
            listState.animateScrollToItem(task.logs.lastIndex)
        }
    }

    val elapsedMs = ((task.finishedAtMs ?: nowMs) - task.startedAtMs).coerceAtLeast(0L)
    val needsAiConfig = task.phase == AgentTaskPhase.FAILED &&
        (task.errorMessage?.contains("配置") == true || task.errorMessage?.contains("API Key", ignoreCase = true) == true)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (totalTaskCount > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PressSurface(
                    onClick = onBackToOverview,
                    shape = AppShape.Md,
                    look = PressLook.Tint,
                    modifier = Modifier.clip(AppShape.Md),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        GlyphIcon(
                            glyph = Glyphs.ArrowBack,
                            size = 15.dp,
                            color = colorScheme.primary,
                        )
                        PrismText(
                            text = "全部任务 ($totalTaskCount)",
                            style = typography.footnoteEmphasized,
                            color = colorScheme.primary,
                        )
                    }
                }
            }
        }

        // 顶部任务摘要卡
        PrismCard(
            shape = AppShape.Lg,
            level = SurfaceLevel.Block,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (task.sourcePreviewBytes != null) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(AppShape.Md)
                            .background(SurfaceLevel.Card.colorOf(colorScheme), AppShape.Md),
                        contentAlignment = Alignment.Center,
                    ) {
                        CaptureAsyncImage(
                            model = task.sourcePreviewBytes,
                            contentDescription = "原图",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    val (badgeGlyph, badgeTone) = when (task.kind) {
                        AgentTaskKind.INTAKE -> Glyphs.Sparkles to GlyphTone.Data
                        AgentTaskKind.COVER_SEARCH -> Glyphs.Search to GlyphTone.Data
                        AgentTaskKind.ORGANIZE -> Glyphs.Sort to GlyphTone.Connection
                    }
                    GlyphBadge(
                        glyph = badgeGlyph,
                        tone = badgeTone,
                        size = 44.dp,
                        glyphSize = 20.dp,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (task.isRunning) {
                            PrismActivityIndicator(size = 13.dp, color = colorScheme.primary)
                        }
                        PrismText(
                            text = task.statusSummary.ifBlank { phaseLabel(task.phase) },
                            style = typography.subheadlineEmphasized,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    val metaLine = buildList {
                        add(formatElapsedShort(elapsedMs))
                        task.modelBadge.trim().takeIf { it.isNotEmpty() }?.let(::add)
                        task.searchBadge.trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }.joinToString(" · ")
                    PrismText(
                        text = metaLine,
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (task.isRunning) {
                    PrismTonalButton(
                        text = "取消",
                        size = TonalButtonSize.Compact,
                        useGlass = false,
                        tint = colorScheme.destructive.copy(
                            alpha = if (colorScheme.isDark) 0.18f else 0.10f,
                        ),
                        contentColor = colorScheme.destructive,
                        onClick = onCancel,
                    )
                }
            }
        }

        // 失败原因提示卡
        if (task.phase == AgentTaskPhase.FAILED && !task.errorMessage.isNullOrBlank()) {
            PrismCard(
                shape = AppShape.Md,
                backgroundColor = colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlyphIcon(
                        glyph = Glyphs.Error,
                        size = 18.dp,
                        color = colorScheme.error,
                    )
                    PrismText(
                        text = task.errorMessage.orEmpty(),
                        style = typography.footnote,
                        color = colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 实时活动时间线
        if (task.logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp),
                contentAlignment = Alignment.Center,
            ) {
                PrismText(
                    text = if (task.isRunning) "准备中…" else "暂无执行记录",
                    style = typography.footnote,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(task.logs, key = { _, item -> item.id }) { index, entry ->
                    ActivityTimelineRow(
                        entry = entry,
                        startedAtMs = task.startedAtMs,
                        isLast = index == task.logs.lastIndex,
                    )
                }
            }
        }

        // 底部操作栏
        when {
            task.isRunning -> {
                PrismOutlinedButton(
                    text = "后台运行",
                    onClick = onDismissRequest,
                    height = 46.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            task.kind == AgentTaskKind.ORGANIZE &&
                task.phase == AgentTaskPhase.COMPLETED &&
                !task.organizeSnapshotId.isNullOrBlank() -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismOutlinedButton(
                        text = "一键撤销",
                        onClick = onUndoOrganizeSnapshot,
                        height = 48.dp,
                        modifier = Modifier.weight(1f),
                    )
                    AmberButton(
                        onClick = onOpenOrganizeReport,
                        modifier = Modifier.weight(1.4f),
                    ) {
                        PrismText(
                            text = "查看变更明细",
                            style = typography.subheadlineEmphasized,
                        )
                    }
                }
            }
            task.phase == AgentTaskPhase.READY_FOR_COVER_PICK ||
                (task.phase == AgentTaskPhase.COMPLETED && task.itemSlots.isNotEmpty()) -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismOutlinedButton(
                        text = "清除记录",
                        onClick = onClearTask,
                        height = 48.dp,
                        modifier = Modifier.weight(1f),
                    )
                    AmberButton(
                        onClick = onOpenCoverPicker,
                        modifier = Modifier.weight(1.4f),
                    ) {
                        PrismText(
                            text = "挑选商品封面",
                            style = typography.subheadlineEmphasized,
                        )
                    }
                }
            }
            task.phase == AgentTaskPhase.FAILED && needsAiConfig -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrismFilledButton(
                        text = "去配置模型",
                        onClick = {
                            onDismissRequest()
                            onConfigureAi()
                        },
                        height = 46.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PrismOutlinedButton(
                            text = "清除记录",
                            onClick = onClearTask,
                            height = 44.dp,
                            modifier = Modifier.weight(1f),
                        )
                        if (task.canRetry) {
                            PrismOutlinedButton(
                                text = "重试",
                                onClick = onRetry,
                                height = 44.dp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            (task.phase == AgentTaskPhase.FAILED || task.phase == AgentTaskPhase.CANCELLED) && task.canRetry -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismOutlinedButton(
                        text = "清除记录",
                        onClick = onClearTask,
                        height = 48.dp,
                        modifier = Modifier.weight(1f),
                    )
                    AmberButton(
                        onClick = onRetry,
                        modifier = Modifier.weight(1f),
                    ) {
                        PrismText(
                            text = "重试",
                            style = typography.subheadlineEmphasized,
                        )
                    }
                }
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismOutlinedButton(
                        text = "收起",
                        onClick = onDismissRequest,
                        height = 48.dp,
                        modifier = Modifier.weight(1f),
                    )
                    AmberButton(
                        onClick = onClearTask,
                        modifier = Modifier.weight(1.2f),
                    ) {
                        PrismText(
                            text = "关闭并清除",
                            style = typography.subheadlineEmphasized,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityTimelineRow(
    entry: AgentLogEntry,
    startedAtMs: Long,
    isLast: Boolean,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val (glyph, tint) = when (entry.kind) {
        AgentLogKind.LLM -> Glyphs.Sparkles to colorScheme.primary
        AgentLogKind.SEARCH -> Glyphs.Search to colorScheme.primary
        AgentLogKind.PAGE_FETCH -> Glyphs.Link to colorScheme.secondary
        AgentLogKind.SUCCESS -> Glyphs.CheckCircle to colorScheme.statusFills.success
        AgentLogKind.WARNING -> Glyphs.Warning to colorScheme.statusFills.warning
        AgentLogKind.ERROR -> Glyphs.Error to colorScheme.statusFills.error
        AgentLogKind.INFO -> Glyphs.Info to colorScheme.onSurfaceVariant
    }

    val deltaMs = (entry.timestampMs - startedAtMs).coerceAtLeast(0L)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(22.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = if (colorScheme.isDark) 0.20f else 0.13f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(
                    glyph = glyph,
                    size = 12.dp,
                    color = tint,
                )
            }
            if (!isLast) {
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .height(if (entry.previewThumbnails.isNotEmpty()) 54.dp else 20.dp)
                        .background(colorScheme.outlineVariant.copy(alpha = 0.45f)),
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 1.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                PrismText(
                    text = entry.title,
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                PrismText(
                    text = "+${formatElapsedShort(deltaMs)}",
                    style = typography.caption2,
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }

            if (!entry.detail.isNullOrBlank()) {
                PrismText(
                    text = entry.detail.orEmpty(),
                    style = typography.caption1,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (entry.previewThumbnails.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(top = 2.dp),
                ) {
                    items(entry.previewThumbnails.take(6)) { url ->
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(AppShape.Sm)
                                .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Sm)
                                .border(
                                    BorderStroke(0.5.dp, colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                    AppShape.Sm,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            CaptureAsyncImage(
                                model = url,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------
// 3. 商品封面候选图挑选面板（CoverCandidatePickerSheet）
// ------------------------------------------------------------------

@Composable
fun CoverCandidatePickerSheet(
    task: AgentTaskState,
    onSelectItem: (String) -> Unit,
    onSearchSlot: (itemId: String, query: String) -> Unit,
    onApplyCandidate: (itemId: String, candidate: ProductImageCandidate) -> Unit,
    onPickLocalBytes: (itemId: String, bytes: ByteArray) -> Unit,
    onViewActivity: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val scope = rememberCoroutineScope()

    val activeSlot: TaskItemCoverSlot? = remember(task.itemSlots, task.selectedItemId) {
        task.itemSlots.firstOrNull { it.itemId == task.selectedItemId } ?: task.itemSlots.firstOrNull()
    }

    var queryInput by remember(activeSlot?.itemId, activeSlot?.searchQuery) {
        mutableStateOf(activeSlot?.searchQuery.orEmpty())
    }
    var pendingCandidateId by remember(activeSlot?.itemId) { mutableStateOf<String?>(null) }

    LaunchedEffect(activeSlot?.isApplying) {
        if (activeSlot?.isApplying != true) {
            pendingCandidateId = null
        }
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "挑选封面",
    ) {
        SurfaceScope(SurfaceLevel.Card) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 多件物品切换条 + 日志入口
                if (task.itemSlots.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(task.itemSlots, key = { it.itemId }) { slot ->
                            PrismChip(
                                label = slot.itemName,
                                selected = slot.itemId == activeSlot?.itemId,
                                glyph = if (slot.pickedCandidateId != null) Glyphs.Check else null,
                                onClick = { onSelectItem(slot.itemId) },
                            )
                        }
                    }
                } else if (activeSlot != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        PrismText(
                            text = activeSlot.itemName,
                            style = typography.subheadlineEmphasized,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        PrismTextButton(
                            text = "执行日志",
                            onClick = onViewActivity,
                        )
                    }
                }

                if (activeSlot == null) {
                    LoadingBlock(
                        label = if (task.isRunning) {
                            task.statusSummary.ifBlank { "正在搜索商品图…" }
                        } else {
                            "暂无可挑选的物品"
                        },
                    )
                } else {
                    // 紧凑搜图栏 + 本地相册按钮
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrismSearchField(
                            value = queryInput,
                            onValueChange = { queryInput = it },
                            placeholder = "搜索商品图",
                            useGlass = false,
                            onSearch = {
                                val trimmed = queryInput.trim()
                                if (trimmed.isNotEmpty()) {
                                    onSearchSlot(activeSlot.itemId, trimmed)
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        PrismTonalButton(
                            text = "搜",
                            size = TonalButtonSize.Bar,
                            useGlass = false,
                            enabled = !activeSlot.isSearching && queryInput.isNotBlank(),
                            tint = colorScheme.primaryContainer,
                            contentColor = colorScheme.onPrimaryContainer,
                            onClick = {
                                val trimmed = queryInput.trim()
                                if (trimmed.isNotEmpty()) {
                                    onSearchSlot(activeSlot.itemId, trimmed)
                                }
                            },
                        )
                        PrismIconButton(
                            glyph = Glyphs.Image,
                            contentDescription = "从相册选择",
                            size = 44.dp,
                            glyphSize = 20.dp,
                            tint = colorScheme.onSurface,
                            onClick = {
                                scope.launch {
                                    val file = FileKit.openFilePicker(type = FileKitType.Image) ?: return@launch
                                    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@launch
                                    if (bytes.isNotEmpty()) {
                                        onPickLocalBytes(activeSlot.itemId, bytes)
                                    }
                                }
                            },
                        )
                    }

                    if (!activeSlot.errorMessage.isNullOrBlank()) {
                        PrismText(
                            text = activeSlot.errorMessage.orEmpty(),
                            style = typography.caption1,
                            color = colorScheme.error,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }

                    // 候选图网格
                    when {
                        activeSlot.isSearching && activeSlot.candidates.isEmpty() -> {
                            LoadingBlock(label = "搜索商品图中…")
                        }
                        activeSlot.candidates.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                PrismText(
                                    text = "暂无结果",
                                    style = typography.footnote,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        else -> {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(2),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 180.dp, max = 380.dp),
                                ) {
                                    items(activeSlot.candidates, key = { it.id }) { candidate ->
                                        val isSelected = candidate.id == activeSlot.pickedCandidateId ||
                                            (activeSlot.pickedCandidateId == null &&
                                                candidate.isLocalCrop &&
                                                candidate.localUri != null &&
                                                candidate.localUri == activeSlot.currentCoverUri)
                                        val isApplyingThis = activeSlot.isApplying && pendingCandidateId == candidate.id
                                        CandidateImageTile(
                                            candidate = candidate,
                                            selected = isSelected,
                                            applying = isApplyingThis,
                                            enabled = !activeSlot.isApplying,
                                            onClick = {
                                                pendingCandidateId = candidate.id
                                                onApplyCandidate(activeSlot.itemId, candidate)
                                            },
                                        )
                                    }
                                }

                                if (activeSlot.isSearching) {
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = 8.dp)
                                            .clip(AppShape.Full)
                                            .background(colorScheme.surface.copy(alpha = 0.92f), AppShape.Full)
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        PrismActivityIndicator(size = 13.dp, color = colorScheme.primary)
                                        PrismText(
                                            text = "更新候选图中…",
                                            style = typography.caption1,
                                            color = colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 底部按钮区
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (task.itemSlots.size > 1) {
                        PrismOutlinedButton(
                            text = "日志",
                            onClick = onViewActivity,
                            height = 48.dp,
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

// ------------------------------------------------------------------
// 4. 手动录入草稿轻量搜图小窗（DraftCoverSearchSheet）
// ------------------------------------------------------------------

@Composable
fun DraftCoverSearchSheet(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    candidates: List<ProductImageCandidate>,
    isSearching: Boolean,
    applyingCandidateId: String?,
    errorMessage: String?,
    onSelectCandidate: (ProductImageCandidate) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "搜商品图",
    ) {
        SurfaceScope(SurfaceLevel.Card) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrismSearchField(
                        value = query,
                        onValueChange = onQueryChange,
                        placeholder = "搜索商品图",
                        useGlass = false,
                        onSearch = onSearch,
                        modifier = Modifier.weight(1f),
                    )
                    PrismTonalButton(
                        text = "搜索",
                        size = TonalButtonSize.Bar,
                        useGlass = false,
                        enabled = !isSearching && query.isNotBlank(),
                        tint = colorScheme.primaryContainer,
                        contentColor = colorScheme.onPrimaryContainer,
                        onClick = onSearch,
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    PrismText(
                        text = errorMessage,
                        style = typography.caption1,
                        color = colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                when {
                    isSearching && candidates.isEmpty() -> {
                        LoadingBlock(label = "搜索商品图中…")
                    }
                    candidates.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            PrismText(
                                text = "输入关键词搜索",
                                style = typography.footnote,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 180.dp, max = 360.dp),
                        ) {
                            items(candidates, key = { it.id }) { candidate ->
                                CandidateImageTile(
                                    candidate = candidate,
                                    selected = false,
                                    applying = applyingCandidateId == candidate.id,
                                    enabled = applyingCandidateId == null,
                                    onClick = { onSelectCandidate(candidate) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------
// 共享子组件
// ------------------------------------------------------------------

@Composable
private fun CandidateImageTile(
    candidate: ProductImageCandidate,
    selected: Boolean,
    applying: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val borderStroke = when {
        selected -> BorderStroke(2.dp, colorScheme.primary)
        else -> BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.4f))
    }

    val badgeLabel = remember(candidate) {
        if (candidate.isLocalCrop) {
            "原图裁切"
        } else {
            val res = if (candidate.width != null && candidate.height != null &&
                candidate.width!! > 0 && candidate.height!! > 0
            ) {
                "${candidate.width}×${candidate.height}"
            } else {
                null
            }
            listOfNotNull(
                candidate.sourceLabel.trim().takeIf { it.isNotEmpty() },
                res,
            ).joinToString(" · ")
        }
    }

    val imageModel: Any = candidate.localUri?.takeIf { it.isNotBlank() }
        ?: candidate.thumbnailUrl.ifBlank { candidate.imageUrl }

    PressSurface(
        onClick = onClick,
        enabled = enabled,
        shape = AppShape.Lg,
        look = PressLook.Ink,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(AppShape.Lg)
            .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Lg)
            .border(borderStroke, AppShape.Lg),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            CaptureAsyncImage(
                model = imageModel,
                contentDescription = candidate.title.ifBlank { "候选商品图" },
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
            )

            // 右上角：选中态或应用中转圈
            if (applying) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(colorScheme.surface.copy(alpha = 0.88f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    PrismActivityIndicator(size = 14.dp, color = colorScheme.primary)
                }
            } else if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(
                        glyph = Glyphs.Check,
                        size = 13.dp,
                        color = colorScheme.onPrimary,
                    )
                }
            }

            // 左下角精简来源/分辨率标注
            if (badgeLabel.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(AppShape.Full)
                        .background(
                            if (candidate.isLocalCrop) {
                                colorScheme.primaryContainer.copy(alpha = 0.92f)
                            } else {
                                Color.Black.copy(alpha = 0.56f)
                            },
                            AppShape.Full,
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    PrismText(
                        text = badgeLabel,
                        style = typography.caption2.copy(fontWeight = FontWeight.Medium),
                        color = if (candidate.isLocalCrop) {
                            colorScheme.onPrimaryContainer
                        } else {
                            Color.White
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun CaptureAsyncImage(
    model: Any?,
    contentDescription: String?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    val imageLoader = remember { KoinPlatform.getKoin().getOrNull<ImageLoader>() }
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

private fun phaseLabel(phase: AgentTaskPhase): String = when (phase) {
    AgentTaskPhase.QUEUED -> "排队中…"
    AgentTaskPhase.ANALYZING_IMAGE -> "正在识别图片…"
    AgentTaskPhase.WEB_SEARCHING -> "正在联网搜图…"
    AgentTaskPhase.FETCHING_PAGE_IMAGES -> "正在提取页面主图…"
    AgentTaskPhase.SYNTHESIZING -> "正在整理入库…"
    AgentTaskPhase.READY_FOR_COVER_PICK -> "可挑选商品封面"
    AgentTaskPhase.COMPLETED -> "已完成"
    AgentTaskPhase.FAILED -> "执行失败"
    AgentTaskPhase.CANCELLED -> "已取消"
}

private fun formatElapsedShort(elapsedMs: Long): String {
    val tenths = (elapsedMs / 100L).coerceAtLeast(0L)
    return if (tenths < 100L) {
        "${tenths / 10}.${tenths % 10}s"
    } else {
        "${tenths / 10}s"
    }
}

private fun currentEpochMs(): Long = Clock.System.now().toEpochMilliseconds()

package com.thingory.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.prismui.components.BannerLevel
import com.prismui.components.PrismActivityIndicator
import com.prismui.components.PrismBadgeListRow
import com.prismui.components.PrismBannerHost
import com.prismui.components.PrismCard
import com.prismui.components.PrismDivider
import com.prismui.components.PrismIconButton
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSection
import com.prismui.components.PrismText
import com.prismui.components.rememberPrismBannerHostState
import com.prismui.icons.GlyphBadge
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.GlyphTone
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.ThingoryTopBar
import com.thingory.shared.domain.BackupSummary
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.readBytes
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun BackupScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val summary by viewModel.backupSummary.collectAsState()
    val loadingSummary by viewModel.loadingSummary.collectAsState()
    val exporting by viewModel.exporting.collectAsState()
    val exportFeedback by viewModel.exportFeedback.collectAsState()
    val importing by viewModel.importing.collectAsState()
    val importFeedback by viewModel.importFeedback.collectAsState()

    val coroutineScope = rememberCoroutineScope()
    val bannerState = rememberPrismBannerHostState()

    LaunchedEffect(Unit) {
        viewModel.refreshBackupSummary()
    }

    LaunchedEffect(exportFeedback) {
        val fb = exportFeedback ?: return@LaunchedEffect
        bannerState.show(
            title = if (fb.isError) "导出失败" else "已导出",
            message = fb.message,
            level = if (fb.isError) BannerLevel.Error else BannerLevel.Success,
        )
    }

    LaunchedEffect(importFeedback) {
        val fb = importFeedback ?: return@LaunchedEffect
        bannerState.show(
            title = if (fb.isError) "导入失败" else "已导入",
            message = fb.message,
            level = if (fb.isError) BannerLevel.Error else BannerLevel.Success,
        )
    }

    val busy = exporting || importing

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryTopBar(
                title = "备份与恢复",
                onBack = onBack,
            )
        },
        overlay = {
            PrismBannerHost(
                state = bannerState,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
    ) { scaffoldPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = scaffoldPadding.calculateTopPadding())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            LocalDataOverviewCard(
                summary = summary,
                loading = loadingSummary,
                onRefresh = viewModel::refreshBackupSummary,
            )

            PrismSection(
                title = "备份",
                footer = "不包含 API Key。",
            ) {
                PrismBadgeListRow(
                    title = if (exporting) "导出中…" else "导出 JSON",
                    subtitle = exportFeedback?.message,
                    glyph = Glyphs.Archive,
                    tone = GlyphTone.Data,
                    enabled = !busy,
                    trailing = if (exporting) {
                        { PrismActivityIndicator(size = 18.dp) }
                    } else {
                        null
                    },
                    onClick = {
                        viewModel.exportBackup { bytes ->
                            val file = FileKit.openFileSaver(
                                suggestedName = "thingory-backup",
                                defaultExtension = "json",
                            )
                            if (file != null) {
                                file.write(bytes)
                                true
                            } else {
                                false
                            }
                        }
                    },
                )
                PrismDivider(startIndent = 58.dp)
                PrismBadgeListRow(
                    title = if (importing) "导入中…" else "导入 JSON",
                    subtitle = importFeedback?.message,
                    glyph = Glyphs.Copy,
                    tone = GlyphTone.Connection,
                    enabled = !busy,
                    trailing = if (importing) {
                        { PrismActivityIndicator(size = 18.dp) }
                    } else {
                        null
                    },
                    onClick = {
                        coroutineScope.launch {
                            val file = FileKit.openFilePicker(
                                type = FileKitType.File(extensions = setOf("json")),
                            )
                            val bytes = file?.readBytes()
                            if (bytes != null) {
                                viewModel.importBackup(bytes)
                            }
                        }
                    },
                )
            }

            exportFeedback?.takeIf { it.isError }?.let { feedback ->
                BackupFeedbackCard(title = "导出失败", feedback = feedback)
            }

            importFeedback?.takeIf { it.isError }?.let { feedback ->
                BackupFeedbackCard(title = "导入失败", feedback = feedback)
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun LocalDataOverviewCard(
    summary: BackupSummary,
    loading: Boolean,
    onRefresh: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismCard(
        shape = AppShape.ListGroup,
        level = SurfaceLevel.Card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlyphBadge(
                    glyph = Glyphs.Archive,
                    tone = GlyphTone.Data,
                )
                PrismText(
                    text = "数据",
                    style = typography.headline.copy(fontWeight = FontWeight.SemiBold),
                    color = colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (loading) {
                    PrismActivityIndicator(size = 18.dp, color = colorScheme.primary)
                } else {
                    PrismIconButton(
                        glyph = Glyphs.Refresh,
                        onClick = onRefresh,
                        contentDescription = "刷新",
                        size = 36.dp,
                        glyphSize = 18.dp,
                        tint = colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BackupStatTile(label = "物品", count = summary.itemCount, modifier = Modifier.weight(1f))
                BackupStatTile(label = "囤货", count = summary.stockCount, modifier = Modifier.weight(1f))
                BackupStatTile(label = "订阅", count = summary.subscriptionCount, modifier = Modifier.weight(1f))
                BackupStatTile(label = "心愿", count = summary.wishCount, modifier = Modifier.weight(1f))
                BackupStatTile(label = "事件", count = summary.eventCount, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BackupStatTile(
    label: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    Box(
        modifier = modifier
            .clip(AppShape.Md)
            .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Md)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            PrismText(
                text = count.toString(),
                style = typography.title3Emphasized,
                color = colorScheme.onSurface,
            )
            PrismText(
                text = label,
                style = typography.caption1,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BackupFeedbackCard(
    title: String,
    feedback: BackupActionFeedback,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val bg = if (feedback.isError) colorScheme.errorContainer else colorScheme.successContainer
    val fg = if (feedback.isError) colorScheme.onErrorContainer else colorScheme.onSuccessContainer
    val iconColor = if (feedback.isError) colorScheme.error else colorScheme.success

    PrismCard(
        shape = AppShape.Md,
        backgroundColor = bg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlyphIcon(
                glyph = if (feedback.isError) Glyphs.Error else Glyphs.CheckCircle,
                size = 20.dp,
                color = iconColor,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PrismText(
                    text = title,
                    style = typography.subheadlineEmphasized,
                    color = fg,
                )
                PrismText(
                    text = feedback.message,
                    style = typography.footnote,
                    color = fg.copy(alpha = 0.88f),
                )
            }
        }
    }
}

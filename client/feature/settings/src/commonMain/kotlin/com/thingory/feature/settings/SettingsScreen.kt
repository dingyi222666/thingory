package com.thingory.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismBadgeListRow
import com.prismui.components.PrismDivider
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSection
import com.prismui.icons.Glyphs
import com.prismui.theme.ColorStyle
import com.prismui.theme.GlyphTone
import com.thingory.core.designsystem.LocalDockBottomPadding
import com.thingory.core.designsystem.LocalThingoryAppearance
import com.thingory.core.designsystem.ThingoryAppearanceState
import com.thingory.core.designsystem.ThingoryLargeTopBar
import com.thingory.shared.domain.BackupSummary
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun SettingsScreen(
    onLlmConfigClicked: () -> Unit = {},
    onOpenWebSearchConfig: () -> Unit = {},
    onOpenAiOrganize: () -> Unit = {},
    onAppearanceClicked: () -> Unit = {},
    onBackupClicked: () -> Unit = {},
    onAboutClicked: () -> Unit = {},
    onLicensesClicked: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val llmConfig by viewModel.llmConfig.collectAsState()
    val webSearchConfig by viewModel.webSearchConfig.collectAsState()
    val backupSummary by viewModel.backupSummary.collectAsState()
    val appearance = LocalThingoryAppearance.current
    val dockBottomPadding = LocalDockBottomPadding.current
    val appVersion = rememberAppVersionName()

    LaunchedEffect(Unit) {
        viewModel.refreshBackupSummary()
    }

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryLargeTopBar(title = "设置")
        },
    ) { scaffoldPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = scaffoldPadding.calculateTopPadding())
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = dockBottomPadding + 28.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            PrismSection(title = "AI") {
                PrismBadgeListRow(
                    title = "模型配置",
                    subtitle = if (llmConfig.isConfigured) llmConfig.displaySummary else "未配置",
                    glyph = Glyphs.Sparkles,
                    tone = GlyphTone.Connection,
                    onClick = onLlmConfigClicked,
                )
                PrismDivider(startIndent = 58.dp)
                PrismBadgeListRow(
                    title = "联网与搜图",
                    subtitle = webSearchConfig.displaySummary,
                    glyph = Glyphs.Search,
                    tone = GlyphTone.Connection,
                    onClick = onOpenWebSearchConfig,
                )
                PrismDivider(startIndent = 58.dp)
                PrismBadgeListRow(
                    title = "AI 家当整理",
                    glyph = Glyphs.Sparkles,
                    tone = GlyphTone.Connection,
                    onClick = onOpenAiOrganize,
                )
            }

            PrismSection(title = "通用") {
                PrismBadgeListRow(
                    title = "外观",
                    subtitle = formatAppearanceSummary(appearance),
                    glyph = Glyphs.Palette,
                    tone = GlyphTone.Settings,
                    onClick = onAppearanceClicked,
                )
            }

            PrismSection(title = "数据") {
                PrismBadgeListRow(
                    title = "备份与恢复",
                    subtitle = formatBackupSummary(backupSummary),
                    glyph = Glyphs.Archive,
                    tone = GlyphTone.Data,
                    onClick = onBackupClicked,
                )
            }

            PrismSection(title = "其他") {
                PrismBadgeListRow(
                    title = "关于",
                    valueText = appVersion,
                    glyph = Glyphs.Info,
                    tone = GlyphTone.System,
                    onClick = onAboutClicked,
                )
                PrismDivider(startIndent = 58.dp)
                PrismBadgeListRow(
                    title = "开源协议",
                    valueText = "AGPL-3.0",
                    glyph = Glyphs.Tag,
                    tone = GlyphTone.System,
                    onClick = onLicensesClicked,
                )
            }
        }
    }
}

private fun formatAppearanceSummary(appearance: ThingoryAppearanceState): String {
    val styleLabel = colorStyleLabel(appearance.colorStyle)
    val modeLabel = when (appearance.darkModeOverride) {
        null -> "跟随系统"
        false -> "浅色"
        true -> if (appearance.pureBlack) "纯黑" else "深色"
    }
    return "$styleLabel · $modeLabel"
}

private fun formatBackupSummary(summary: BackupSummary): String? {
    val parts = buildList {
        if (summary.itemCount > 0) add("${summary.itemCount} 物品")
        if (summary.stockCount > 0) add("${summary.stockCount} 囤货")
        if (summary.subscriptionCount > 0) add("${summary.subscriptionCount} 订阅")
        if (summary.wishCount > 0) add("${summary.wishCount} 心愿")
    }
    return parts.joinToString(" · ").ifEmpty { null }
}

internal fun colorStyleLabel(style: ColorStyle): String = when (style) {
    ColorStyle.Vivid -> "鲜明"
    ColorStyle.Tinted -> "染色"
    ColorStyle.Soft -> "柔和"
    ColorStyle.Monochrome -> "单色"
}

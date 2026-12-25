package com.thingory.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.prismui.components.BannerLevel
import com.prismui.components.PrismActivityIndicator
import com.prismui.components.PrismBadgeListRow
import com.prismui.components.PrismBannerHost
import com.prismui.components.PrismCard
import com.prismui.components.PrismDivider
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismOutlinedButton
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSection
import com.prismui.components.PrismText
import com.prismui.components.PrismTonalChip
import com.prismui.components.rememberPrismBannerHostState
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.GlyphTone
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.ThingoryTopBar
import com.thingory.shared.repository.AppUpdateInfo
import org.koin.compose.viewmodel.koinViewModel

private const val THINGORY_REPO_URL = "https://github.com/dingyi222666/thingory"
private const val THINGORY_ISSUES_URL = "https://github.com/dingyi222666/thingory/issues"
private const val PRISM_UI_REPO_URL = "https://github.com/chen08209/prism_ui"

private val IconBadgeBackground = Color(0xFFF5F7F6)
private val IconFacetTop = Color(0xFFA6C7B7)
private val IconFacetRight = Color(0xFF578C76)
private val IconFacetLeft = Color(0xFF284D3E)
private val IconShadowColor = Color(0xFF1F3C30)

@Suppress("DEPRECATION")
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onLicensesClicked: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val uriHandler = LocalUriHandler.current
    val clipboardManager = LocalClipboardManager.current
    val bannerState = rememberPrismBannerHostState()
    val appVersion = rememberAppVersionName()
    val updateState by viewModel.appUpdateState.collectAsState()

    var showLicenseSummary by rememberSaveable { mutableStateOf(false) }
    var showUpdateSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(updateState) {
        if (updateState is AppUpdateUiState.UpdateAvailable) {
            showUpdateSheet = true
        }
    }

    DisposableEffect(viewModel) {
        onDispose {
            viewModel.resetUpdateCheckState()
        }
    }

    fun openLink(url: String) {
        runCatching {
            uriHandler.openUri(url)
        }.onFailure {
            clipboardManager.setText(AnnotatedString(url))
            bannerState.show(
                title = "已复制链接",
                level = BannerLevel.Success,
            )
        }
    }

    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    if (showLicenseSummary) {
        PrismModalSheet(
            onDismissRequest = { showLicenseSummary = false },
            title = "AGPL-3.0",
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PrismTonalChip(
                    label = "GNU Affero General Public License v3.0",
                    containerColor = colorScheme.primaryContainer,
                    contentColor = colorScheme.onPrimaryContainer,
                )
                PrismText(
                    text = "Thingory 使用 GNU AGPL-3.0 协议发布。修改并分发或通过网络提供衍生版本时，须以相同协议公开对应源代码。",
                    style = typography.subheadline,
                    color = colorScheme.onSurface,
                )
                PrismText(
                    text = "内置 Prism UI 移植组件遵循 GNU GPL-3.0，其余第三方依赖遵循各自协议。",
                    style = typography.footnote,
                    color = colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                PrismFilledButton(
                    text = "查看开源协议",
                    onClick = {
                        showLicenseSummary = false
                        onLicensesClicked()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    val availableUpdate = updateState as? AppUpdateUiState.UpdateAvailable
    if (showUpdateSheet && availableUpdate != null) {
        AppUpdateSheet(
            currentVersion = availableUpdate.currentVersion,
            info = availableUpdate.info,
            onDownload = { url ->
                showUpdateSheet = false
                openLink(url)
            },
            onOpenReleasePage = { url ->
                showUpdateSheet = false
                openLink(url)
            },
            onDismissRequest = { showUpdateSheet = false },
        )
    }

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryTopBar(
                title = "关于",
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
            AboutHeroCard(appVersion = appVersion)

            PrismSection(title = "项目") {
                CheckUpdateRow(
                    appVersion = appVersion,
                    updateState = updateState,
                    onCheck = { viewModel.checkForUpdates(appVersion) },
                    onOpenUpdate = { showUpdateSheet = true },
                )
                PrismDivider(startIndent = 58.dp)
                PrismBadgeListRow(
                    title = "源代码",
                    subtitle = "github.com/dingyi222666/thingory",
                    glyph = Glyphs.Link,
                    tone = GlyphTone.Connection,
                    onClick = { openLink(THINGORY_REPO_URL) },
                    showChevron = true,
                )
                PrismDivider(startIndent = 58.dp)
                PrismBadgeListRow(
                    title = "问题反馈",
                    subtitle = "GitHub Issues",
                    glyph = Glyphs.Info,
                    tone = GlyphTone.Settings,
                    onClick = { openLink(THINGORY_ISSUES_URL) },
                    showChevron = true,
                )
            }

            PrismSection(title = "致谢") {
                PrismBadgeListRow(
                    title = "Prism UI",
                    subtitle = "chen08209/prism_ui",
                    glyph = Glyphs.Palette,
                    tone = GlyphTone.Connection,
                    onClick = { openLink(PRISM_UI_REPO_URL) },
                    showChevron = true,
                )
            }

            PrismSection(title = "许可") {
                PrismBadgeListRow(
                    title = "许可协议",
                    valueText = "AGPL-3.0",
                    glyph = Glyphs.Tag,
                    tone = GlyphTone.System,
                    onClick = { showLicenseSummary = true },
                    showChevron = true,
                )
                PrismDivider(startIndent = 58.dp)
                PrismBadgeListRow(
                    title = "开源协议",
                    glyph = Glyphs.Archive,
                    tone = GlyphTone.System,
                    onClick = onLicensesClicked,
                    showChevron = true,
                )
            }

            PrismText(
                text = "© 2026 Thingory",
                style = typography.footnote.copy(textAlign = TextAlign.Center),
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 14.dp),
            )
        }
    }
}

@Composable
private fun CheckUpdateRow(
    appVersion: String,
    updateState: AppUpdateUiState,
    onCheck: () -> Unit,
    onOpenUpdate: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    when (updateState) {
        AppUpdateUiState.Idle -> {
            PrismBadgeListRow(
                title = "检查更新",
                valueText = "v$appVersion",
                glyph = Glyphs.Refresh,
                tone = GlyphTone.Connection,
                onClick = onCheck,
                showChevron = true,
            )
        }

        AppUpdateUiState.Checking -> {
            PrismBadgeListRow(
                title = "检查更新",
                glyph = Glyphs.Refresh,
                tone = GlyphTone.Connection,
                onClick = null,
                enabled = false,
                showChevron = false,
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrismActivityIndicator(
                            size = 14.dp,
                            color = colorScheme.primary,
                        )
                        PrismText(
                            text = "检查中…",
                            style = typography.subheadline,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        }

        is AppUpdateUiState.UpToDate -> {
            PrismBadgeListRow(
                title = "检查更新",
                glyph = Glyphs.Refresh,
                tone = GlyphTone.Connection,
                onClick = onCheck,
                showChevron = false,
                trailing = {
                    PrismText(
                        text = "已是最新",
                        style = typography.subheadline,
                        color = colorScheme.success,
                    )
                },
            )
        }

        is AppUpdateUiState.UpdateAvailable -> {
            PrismBadgeListRow(
                title = "检查更新",
                glyph = Glyphs.Refresh,
                tone = GlyphTone.Connection,
                onClick = onOpenUpdate,
                showChevron = true,
                trailing = {
                    PrismTonalChip(
                        label = updateState.info.tagName,
                        containerColor = colorScheme.primaryContainer,
                        contentColor = colorScheme.onPrimaryContainer,
                    )
                },
            )
        }

        is AppUpdateUiState.Failed -> {
            PrismBadgeListRow(
                title = "检查更新",
                subtitle = updateState.message,
                glyph = Glyphs.Refresh,
                tone = GlyphTone.Connection,
                onClick = onCheck,
                showChevron = false,
                trailing = {
                    PrismText(
                        text = "重试",
                        style = typography.subheadlineEmphasized,
                        color = colorScheme.primary,
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppUpdateSheet(
    currentVersion: String,
    info: AppUpdateInfo,
    onDownload: (String) -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val platform = currentAppPlatform()
    val preferredDownloadUrl = when (platform) {
        AppPlatform.ANDROID -> info.androidApkUrl ?: info.releasePageUrl
        AppPlatform.IOS -> info.iosIpaUrl ?: info.releasePageUrl
    }
    val preferredAssetSize = when (platform) {
        AppPlatform.ANDROID -> info.androidApkSizeBytes
        AppPlatform.IOS -> info.iosIpaSizeBytes
    }
    val publishedDate = formatPublishedDate(info.publishedAt)

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "发现新版本 ${info.tagName}",
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrismTonalChip(
                    label = "v$currentVersion → v${info.versionName}",
                    containerColor = colorScheme.primaryContainer,
                    contentColor = colorScheme.onPrimaryContainer,
                )
                if (publishedDate != null) {
                    PrismTonalChip(
                        label = publishedDate,
                        containerColor = colorScheme.surfaceContainerHigh,
                        contentColor = colorScheme.onSurfaceVariant,
                    )
                }
                if (preferredAssetSize != null) {
                    val assetLabel = if (platform == AppPlatform.ANDROID) "APK" else "IPA"
                    PrismTonalChip(
                        label = "$assetLabel · ${formatAssetSize(preferredAssetSize)}",
                        containerColor = colorScheme.surfaceContainerHigh,
                        contentColor = colorScheme.onSurfaceVariant,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp, max = 260.dp)
                    .clip(AppShape.Md)
                    .background(colorScheme.surfaceContainerLow, AppShape.Md)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
            ) {
                PrismText(
                    text = info.releaseNotes.ifBlank { "暂无更新说明" },
                    style = typography.subheadline,
                    color = if (info.releaseNotes.isBlank()) {
                        colorScheme.onSurfaceVariant
                    } else {
                        colorScheme.onSurface
                    },
                )
            }

            Spacer(Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismOutlinedButton(
                    text = "查看 Release",
                    onClick = { onOpenReleasePage(info.releasePageUrl) },
                    modifier = Modifier.weight(1f),
                )
                PrismFilledButton(
                    text = "下载安装包",
                    onClick = { onDownload(preferredDownloadUrl) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AboutHeroCard(appVersion: String) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismCard(
        shape = AppShape.ListGroup,
        level = SurfaceLevel.Card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ThingoryBrandBadge(
                modifier = Modifier.size(76.dp),
            )

            PrismText(
                text = "Thingory",
                style = typography.title2Emphasized.copy(
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                color = colorScheme.onSurface,
            )

            PrismText(
                text = "v$appVersion",
                style = typography.footnote.copy(textAlign = TextAlign.Center),
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 纯 Compose Canvas 精准还原 `ic_launcher_foreground.xml` 的三阶森林绿圆角折面物盒。
 * 采用 Android Adaptive Icon 108×108 居中 72×72（18..90）安全可视区坐标映射，
 * 与 Android 桌面自适应图标及 iOS AppIcon-1024.png 视觉比例完全一致。
 */
@Composable
private fun ThingoryBrandBadge(modifier: Modifier = Modifier) {
    val colorScheme = PrismTheme.colorScheme
    val borderColor = if (colorScheme.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        IconFacetLeft.copy(alpha = 0.12f)
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = 6.dp,
                shape = AppShape.Xl,
                ambientColor = IconShadowColor.copy(alpha = 0.16f),
                spotColor = IconShadowColor.copy(alpha = 0.22f),
            )
            .clip(AppShape.Xl)
            .background(IconBadgeBackground, AppShape.Xl)
            .border(BorderStroke(0.75.dp, borderColor), AppShape.Xl),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val viewportOrigin = 18f
            val viewportSpan = 72f
            fun sx(x: Float): Float = (x - viewportOrigin) / viewportSpan * size.width
            fun sy(y: Float): Float = (y - viewportOrigin) / viewportSpan * size.height

            // Top facet (#A6C7B7)
            val topFacet = Path().apply {
                moveTo(sx(32.475f), sy(41.572f))
                cubicTo(
                    sx(33.124f), sy(40.447f),
                    sx(34.058f), sy(39.513f),
                    sx(35.183f), sy(38.864f),
                )
                lineTo(sx(50.3f), sy(30.136f))
                cubicTo(
                    sx(52.59f), sy(28.814f),
                    sx(55.41f), sy(28.814f),
                    sx(57.7f), sy(30.136f),
                )
                lineTo(sx(72.817f), sy(38.864f))
                cubicTo(
                    sx(73.942f), sy(39.513f),
                    sx(74.876f), sy(40.447f),
                    sx(75.525f), sy(41.572f),
                )
                lineTo(sx(54f), sy(54.55f))
                close()
            }

            // Right facet (#578C76)
            val rightFacet = Path().apply {
                moveTo(sx(54f), sy(54f))
                lineTo(sx(75.525f), sy(41.572f))
                cubicTo(
                    sx(76.175f), sy(42.697f),
                    sx(76.517f), sy(43.973f),
                    sx(76.517f), sy(45.272f),
                )
                lineTo(sx(76.517f), sy(62.728f))
                cubicTo(
                    sx(76.517f), sy(65.371f),
                    sx(75.106f), sy(67.814f),
                    sx(72.817f), sy(69.136f),
                )
                lineTo(sx(57.7f), sy(77.864f))
                cubicTo(
                    sx(56.575f), sy(78.513f),
                    sx(55.299f), sy(78.855f),
                    sx(54f), sy(78.855f),
                )
                lineTo(sx(53.45f), sy(54.358f))
                close()
            }

            // Left facet (#284D3E)
            val leftFacet = Path().apply {
                moveTo(sx(54f), sy(54f))
                lineTo(sx(54f), sy(78.855f))
                cubicTo(
                    sx(52.701f), sy(78.855f),
                    sx(51.425f), sy(78.513f),
                    sx(50.3f), sy(77.864f),
                )
                lineTo(sx(35.183f), sy(69.136f))
                cubicTo(
                    sx(32.894f), sy(67.814f),
                    sx(31.483f), sy(65.371f),
                    sx(31.483f), sy(62.728f),
                )
                lineTo(sx(31.483f), sy(45.272f))
                cubicTo(
                    sx(31.483f), sy(43.973f),
                    sx(31.825f), sy(42.697f),
                    sx(32.475f), sy(41.572f),
                )
                close()
            }

            drawPath(path = topFacet, color = IconFacetTop)
            drawPath(path = rightFacet, color = IconFacetRight)
            drawPath(path = leftFacet, color = IconFacetLeft)
        }
    }
}

private fun formatPublishedDate(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val datePart = trimmed.substringBefore('T').trim()
    return datePart.takeIf { it.length == 10 && it[4] == '-' && it[7] == '-' } ?: trimmed
}

private fun formatAssetSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L}.${((bytes % 1024L) * 10L) / 1024L} KB"
    else -> "${bytes / (1024L * 1024L)}.${((bytes % (1024L * 1024L)) * 10L) / (1024L * 1024L)} MB"
}

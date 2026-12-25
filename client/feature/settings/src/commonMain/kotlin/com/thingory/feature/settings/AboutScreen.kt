package com.thingory.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.prismui.components.BannerLevel
import com.prismui.components.PrismBadgeListRow
import com.prismui.components.PrismBannerHost
import com.prismui.components.PrismCard
import com.prismui.components.PrismDivider
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSection
import com.prismui.components.PrismText
import com.prismui.components.PrismTonalChip
import com.prismui.components.rememberPrismBannerHostState
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.GlyphTone
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.ThingoryTopBar

private const val THINGORY_REPO_URL = "https://github.com/thingory/thingory"
private const val THINGORY_ISSUES_URL = "https://github.com/thingory/thingory/issues"
private const val PRISM_UI_REPO_URL = "https://github.com/chen08209/prism_ui"

@Suppress("DEPRECATION")
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    onLicensesClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboardManager = LocalClipboardManager.current
    val bannerState = rememberPrismBannerHostState()
    var showLicenseSummary by rememberSaveable { mutableStateOf(false) }

    fun copyLink(url: String) {
        clipboardManager.setText(AnnotatedString(url))
        bannerState.show(
            title = "已复制链接",
            level = BannerLevel.Success,
        )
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
            AboutHeroCard()

            PrismSection(title = "项目") {
                PrismBadgeListRow(
                    title = "源代码",
                    subtitle = "github.com/thingory/thingory",
                    glyph = Glyphs.Link,
                    tone = GlyphTone.Connection,
                    onClick = { copyLink(THINGORY_REPO_URL) },
                    trailing = {
                        GlyphIcon(
                            glyph = Glyphs.Copy,
                            size = 16.dp,
                            color = colorScheme.onSurfaceVariant,
                        )
                    },
                    showChevron = false,
                )
                PrismDivider(startIndent = 58.dp)
                PrismBadgeListRow(
                    title = "问题反馈",
                    subtitle = "GitHub Issues",
                    glyph = Glyphs.Info,
                    tone = GlyphTone.Settings,
                    onClick = { copyLink(THINGORY_ISSUES_URL) },
                    trailing = {
                        GlyphIcon(
                            glyph = Glyphs.Copy,
                            size = 16.dp,
                            color = colorScheme.onSurfaceVariant,
                        )
                    },
                    showChevron = false,
                )
            }

            PrismSection(title = "致谢") {
                PrismBadgeListRow(
                    title = "Prism UI",
                    subtitle = "chen08209/prism_ui",
                    glyph = Glyphs.Palette,
                    tone = GlyphTone.Connection,
                    onClick = { copyLink(PRISM_UI_REPO_URL) },
                    trailing = {
                        GlyphIcon(
                            glyph = Glyphs.Copy,
                            size = 16.dp,
                            color = colorScheme.onSurfaceVariant,
                        )
                    },
                    showChevron = false,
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
private fun AboutHeroCard() {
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
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(AppShape.Xl)
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                colorScheme.primary,
                                colorScheme.primary.copy(alpha = 0.82f),
                                colorScheme.tertiary,
                            ),
                        ),
                        shape = AppShape.Xl,
                    )
                    .border(
                        BorderStroke(1.dp, colorScheme.onPrimary.copy(alpha = 0.22f)),
                        AppShape.Xl,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(
                    glyph = Glyphs.Cube,
                    size = 36.dp,
                    color = colorScheme.onPrimary,
                    fill = 1f,
                    animateFill = false,
                )
            }

            PrismText(
                text = "Thingory",
                style = typography.title2Emphasized.copy(
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                color = colorScheme.onSurface,
            )

            PrismText(
                text = "v$THINGORY_APP_VERSION",
                style = typography.footnote,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

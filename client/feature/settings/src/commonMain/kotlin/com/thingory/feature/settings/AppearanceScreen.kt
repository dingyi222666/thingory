package com.thingory.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismCard
import com.prismui.components.PrismDivider
import com.prismui.components.PrismListRow
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismSection
import com.prismui.components.PrismSegmentedControl
import com.prismui.components.PrismSwitch
import com.prismui.components.PrismText
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.ColorStyle
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.toHex
import com.thingory.core.designsystem.LocalThingoryAppearance
import com.thingory.core.designsystem.ThingoryAppearanceState
import com.thingory.core.designsystem.ThingoryColors
import com.thingory.core.designsystem.ThingoryTopBar
import com.thingory.core.designsystem.rememberSystemWallpaperSeedColorArgb
import com.thingory.shared.domain.AppearanceConfig
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun AppearanceScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val appearance = LocalThingoryAppearance.current
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val systemSeedArgb = rememberSystemWallpaperSeedColorArgb()
    val systemPreviewColor = systemSeedArgb?.let(::Color) ?: ThingoryColors.ForestGreen
    val effectiveSeedColor = if (appearance.isFollowSystemColor) {
        systemPreviewColor
    } else {
        appearance.seedColor
    }

    fun persistCurrentAppearance() {
        viewModel.saveAppearance(appearance.toConfig())
    }

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryTopBar(
                title = "外观",
                onBack = onBack,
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
            AppearancePreviewStrip()

            PrismSection(title = "主题色") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PrismText(
                            text = "预设",
                            style = typography.footnoteEmphasized,
                            color = colorScheme.onSurfaceVariant,
                        )
                        PrismText(
                            text = if (appearance.isFollowSystemColor) {
                                if (systemSeedArgb != null) {
                                    "壁纸 · ${effectiveSeedColor.toHex()}"
                                } else {
                                    "系统 · ${effectiveSeedColor.toHex()}"
                                }
                            } else {
                                effectiveSeedColor.toHex()
                            },
                            style = typography.caption1,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val systemSelected = appearance.isFollowSystemColor
                        val systemGlyphTint = if (systemPreviewColor.luminance() > 0.55f) {
                            Color.Black
                        } else {
                            Color.White
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(AppShape.Sm)
                                .clickable {
                                    appearance.seedColor = ThingoryColors.SystemSeed
                                    persistCurrentAppearance()
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(systemPreviewColor, CircleShape)
                                    .border(
                                        BorderStroke(
                                            width = if (systemSelected) 2.5.dp else 1.dp,
                                            color = if (systemSelected) {
                                                colorScheme.onSurface
                                            } else {
                                                colorScheme.outlineVariant
                                            },
                                        ),
                                        CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                GlyphIcon(
                                    glyph = if (systemSelected) Glyphs.Check else Glyphs.Sparkles,
                                    size = 15.dp,
                                    color = systemGlyphTint,
                                )
                            }
                            PrismText(
                                text = "系统",
                                style = if (systemSelected) typography.caption2Emphasized else typography.caption2,
                                color = if (systemSelected) {
                                    colorScheme.onSurface
                                } else {
                                    colorScheme.onSurfaceVariant
                                },
                            )
                        }

                        ThingoryColors.SeedPresets.forEach { (label, seed) ->
                            val selected = !appearance.isFollowSystemColor && appearance.seedColor == seed
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .clip(AppShape.Sm)
                                    .clickable {
                                        appearance.seedColor = seed
                                        persistCurrentAppearance()
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(seed, CircleShape)
                                        .then(
                                            if (selected) {
                                                Modifier.border(
                                                    BorderStroke(2.5.dp, colorScheme.onSurface),
                                                    CircleShape,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        GlyphIcon(
                                            glyph = Glyphs.Check,
                                            size = 15.dp,
                                            color = Color.White,
                                        )
                                    }
                                }
                                PrismText(
                                    text = label,
                                    style = if (selected) typography.caption2Emphasized else typography.caption2,
                                    color = if (selected) {
                                        colorScheme.onSurface
                                    } else {
                                        colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }

                    PrismDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismText(
                            text = "色彩风格",
                            style = typography.footnoteEmphasized,
                            color = colorScheme.onSurfaceVariant,
                        )
                        PrismSegmentedControl(
                            options = ColorStyle.entries,
                            selected = appearance.colorStyle,
                            onSelect = { style ->
                                appearance.colorStyle = style
                                persistCurrentAppearance()
                            },
                            label = ::colorStyleLabel,
                        )
                    }
                }
            }

            PrismSection(title = "显示模式") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val modeOptions = listOf<Boolean?>(null, false, true)
                    PrismSegmentedControl(
                        options = modeOptions,
                        selected = appearance.darkModeOverride,
                        onSelect = { mode ->
                            appearance.darkModeOverride = mode
                            persistCurrentAppearance()
                        },
                        label = { mode ->
                            when (mode) {
                                null -> "跟随系统"
                                false -> "浅色"
                                true -> "深色"
                            }
                        },
                    )
                }
                PrismDivider(startIndent = 16.dp)
                PrismListRow(
                    title = "OLED 纯黑",
                    onClick = {
                        appearance.pureBlack = !appearance.pureBlack
                        persistCurrentAppearance()
                    },
                    trailing = {
                        PrismSwitch(
                            checked = appearance.pureBlack,
                            onCheckedChange = { enabled ->
                                appearance.pureBlack = enabled
                                persistCurrentAppearance()
                            },
                        )
                    },
                )
            }

            PrismSection(title = "材质") {
                PrismListRow(
                    title = "液态玻璃",
                    onClick = {
                        appearance.liquidGlass = !appearance.liquidGlass
                        persistCurrentAppearance()
                    },
                    trailing = {
                        PrismSwitch(
                            checked = appearance.liquidGlass,
                            onCheckedChange = { enabled ->
                                appearance.liquidGlass = enabled
                                persistCurrentAppearance()
                            },
                        )
                    },
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AppearancePreviewStrip() {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismCard(
        shape = AppShape.ListGroup,
        level = SurfaceLevel.Card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShape.Md)
                    .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Md)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    PrismText(
                        text = "MacBook Pro 14\"",
                        style = typography.footnoteEmphasized,
                        color = colorScheme.onSurface,
                    )
                    PrismText(
                        text = "数码 · ¥14,999",
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(AppShape.Full)
                        .background(colorScheme.primary, AppShape.Full)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    PrismText(
                        text = "主色",
                        style = typography.caption1Emphasized,
                        color = colorScheme.onPrimary,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ColorSwatchPill("主色", colorScheme.primary, colorScheme.onPrimary, Modifier.weight(1f))
                ColorSwatchPill("容器", colorScheme.primaryContainer, colorScheme.onPrimaryContainer, Modifier.weight(1f))
                ColorSwatchPill("次级", colorScheme.secondaryContainer, colorScheme.onSecondaryContainer, Modifier.weight(1f))
                ColorSwatchPill("强调", colorScheme.tertiaryContainer, colorScheme.onTertiaryContainer, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ColorSwatchPill(
    label: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(AppShape.Sm)
            .background(bg, AppShape.Sm)
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        PrismText(
            text = label,
            style = PrismTheme.typography.caption2Emphasized,
            color = fg,
        )
    }
}

private fun ThingoryAppearanceState.toConfig(): AppearanceConfig = AppearanceConfig(
    seedColorArgb = if (isFollowSystemColor) {
        AppearanceConfig.SYSTEM_SEED_COLOR_ARGB
    } else {
        seedColor.toArgb().toLong() and 0xFFFFFFFFL
    },
    colorStyleName = colorStyle.name,
    pureBlack = pureBlack,
    liquidGlass = liquidGlass,
    darkModeOverride = darkModeOverride,
)

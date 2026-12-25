package com.thingory.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.hct.Hct
import com.prismui.theme.ColorStyle
import com.prismui.theme.PrismColorScheme
import com.prismui.theme.PrismTheme

object ThingoryColors {
    /** 哨兵色值（对应 `AppearanceConfig.SYSTEM_SEED_COLOR_ARGB = 0L`）：跟随系统 MD3 动态壁纸取色。 */
    val SystemSeed = Color.Transparent
    val ForestGreen = Color(0xFF315C4A)
    val Amber = Color(0xFFD28A3D)
    val AmberDark = Color(0xFFB8722E)
    val AmberContainer = Color(0xFFFFF0DC)
    val Terracotta = Color(0xFFB96A4A)
    val Sage = Color(0xFFA9B9A5)

    val SeedPresets: List<Pair<String, Color>> = listOf(
        "森林绿" to Color(0xFF315C4A),
        "晴空蓝" to Color(0xFF007AFF),
        "琥珀金" to Color(0xFFD28A3D),
        "靛青" to Color(0xFF5856D6),
        "陶土红" to Color(0xFFB96A4A),
        "极简灰" to Color(0xFF636366),
    )

    val CategoryPalette = listOf(
        Color(0xFF5B7B6A), // 1. 鼠尾草绿
        Color(0xFFB8722E), // 2. 琥珀褐
        Color(0xFF7A6A9C), // 3. 暮紫罗兰
        Color(0xFF4A7B8C), // 4. 青瓷蓝
        Color(0xFFB96A4A), // 5. 陶土赤
        Color(0xFF6D8750), // 6. 苔藓绿
        Color(0xFFA6687A), // 7. 干枯玫瑰
        Color(0xFF56729E), // 8. 群青灰蓝
        Color(0xFFA88946), // 9. 麦穗金
        Color(0xFF4E8A7E), // 10. 孔雀青
        Color(0xFF9A6058), // 11. 赭石棕
        Color(0xFF6B828E), // 12. 雾岚蓝灰
        Color(0xFF8F7096), // 13. 薰衣草灰
        Color(0xFF8A8D4C), // 14. 榄香黄绿
        Color(0xFFB07A62), // 15. 肉桂陶
        Color(0xFF5B889A), // 16. 冰川青
        Color(0xFF9E6E8A), // 17. 梅子灰
        Color(0xFF7C847B), // 18. 矿石灰绿
    )

    val CategoryContainerPalette = listOf(
        Color(0xFFE0EAE2),
        Color(0xFFF5E8D4),
        Color(0xFFEAE0F0),
        Color(0xFFDCEAF0),
        Color(0xFFFBE8DF),
        Color(0xFFE6EEDB),
        Color(0xFFF3E2E7),
        Color(0xFFDDE5F0),
        Color(0xFFF3ECDA),
        Color(0xFFDCECE8),
        Color(0xFFF2E2DF),
        Color(0xFFE0E8EC),
        Color(0xFFEDE4F0),
        Color(0xFFECEEDB),
        Color(0xFFF4E7E0),
        Color(0xFFDDEAF0),
        Color(0xFFF1E3EC),
        Color(0xFFE5E8E4),
    )

    val CategoryNeutralLight = Color(0xFF8C8C86)
    val CategoryNeutralDark = Color(0xFF9E9E98)
}

fun categoryColorFor(categoryId: Int?, isDark: Boolean = false): Color {
    if (categoryId == null || categoryId <= 0) {
        return if (isDark) ThingoryColors.CategoryNeutralDark else ThingoryColors.CategoryNeutralLight
    }
    if (categoryId in 1..ThingoryColors.CategoryPalette.size) {
        return ThingoryColors.CategoryPalette[categoryId - 1]
    }
    val argb = Hct.from(
        hue = (categoryId * 137.508) % 360.0,
        chroma = if (isDark) 32.0 else 28.0,
        tone = if (isDark) 66.0 else 50.0,
    ).toInt()
    return Color(argb)
}

@Stable
class ThingoryAppearanceState(
    seedColor: Color = ThingoryColors.SystemSeed,
    colorStyle: ColorStyle = ColorStyle.Vivid,
    pureBlack: Boolean = false,
    liquidGlass: Boolean = true,
    darkModeOverride: Boolean? = null,
) {
    var seedColor by mutableStateOf(seedColor)
    var colorStyle by mutableStateOf(colorStyle)
    var pureBlack by mutableStateOf(pureBlack)
    var liquidGlass by mutableStateOf(liquidGlass)
    var darkModeOverride by mutableStateOf(darkModeOverride)

    /** `seedColor == Color(0L)`（即 `Color.Transparent`）表示跟随系统 MD3 动态壁纸取色。 */
    val isFollowSystemColor: Boolean
        get() = seedColor.alpha == 0f
}

val LocalThingoryAppearance = compositionLocalOf { ThingoryAppearanceState() }
val LocalDockBottomPadding = compositionLocalOf<Dp> { 0.dp }

val ThingoryShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun PrismColorScheme.toMaterial3Bridge(): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = inversePrimary,
        secondary = secondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
        background = surface,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceContainerHigh,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline,
        outlineVariant = outlineVariant,
        inverseSurface = inverseSurface,
        inverseOnSurface = onInverseSurface,
        scrim = scrim,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = inversePrimary,
        secondary = secondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
        background = surface,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceContainerHigh,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline,
        outlineVariant = outlineVariant,
        inverseSurface = inverseSurface,
        inverseOnSurface = onInverseSurface,
        scrim = scrim,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
    )
}

@Composable
fun ThingoryTheme(
    appearance: ThingoryAppearanceState = remember { ThingoryAppearanceState() },
    content: @Composable () -> Unit,
) {
    val isDark = appearance.darkModeOverride ?: isSystemInDarkTheme()
    val systemSeedArgb = rememberSystemWallpaperSeedColorArgb()
    val effectiveSeedColor = if (appearance.isFollowSystemColor) {
        systemSeedArgb?.let(::Color) ?: ThingoryColors.ForestGreen
    } else {
        appearance.seedColor
    }
    val prismScheme = remember(effectiveSeedColor, isDark, appearance.colorStyle, appearance.pureBlack) {
        PrismColorScheme.fromSeed(
            seedColor = effectiveSeedColor,
            isDark = isDark,
            style = appearance.colorStyle,
        ).toPureBlack(appearance.pureBlack)
    }

    CompositionLocalProvider(LocalThingoryAppearance provides appearance) {
        PrismTheme(
            colorScheme = prismScheme,
            liquidGlass = appearance.liquidGlass,
        ) {
            MaterialTheme(
                colorScheme = prismScheme.toMaterial3Bridge(),
                shapes = ThingoryShapes,
                content = content,
            )
        }
    }
}

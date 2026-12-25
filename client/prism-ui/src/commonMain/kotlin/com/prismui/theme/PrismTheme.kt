package com.prismui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import com.prismui.glass.LiquidGlassQuality
import com.prismui.glass.LocalLiquidGlassEnabled
import com.prismui.glass.LocalLiquidGlassQuality

private val DefaultPrismLightScheme = PrismColorScheme.fromSeed(
    seedColor = Color(0xFF007AFF),
    isDark = false,
    style = ColorStyle.Vivid,
)

val LocalPrismColorScheme = compositionLocalOf { DefaultPrismLightScheme }
val LocalPrismTypography = compositionLocalOf { PrismTypography() }
val LocalContentColor = compositionLocalOf { Color.Black }
val LocalTextStyle = compositionLocalOf { AppTextStyle.Subheadline.toTextStyle() }

object PrismTheme {
    val colorScheme: PrismColorScheme
        @Composable
        @ReadOnlyComposable
        get() = LocalPrismColorScheme.current

    val typography: PrismTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalPrismTypography.current

    val surfaceLevel: SurfaceLevel
        @Composable
        @ReadOnlyComposable
        get() = LocalSurfaceLevel.current

    val raisedSurfaceLevel: SurfaceLevel
        @Composable
        @ReadOnlyComposable
        get() = LocalSurfaceLevel.current.next

    val liquidGlassEnabled: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalLiquidGlassEnabled.current
}

@Composable
fun PrismTheme(
    colorScheme: PrismColorScheme,
    typography: PrismTypography = PrismTypography(),
    liquidGlass: Boolean = true,
    liquidGlassQuality: LiquidGlassQuality = LiquidGlassQuality.Ultra,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalPrismColorScheme provides colorScheme,
        LocalPrismTypography provides typography,
        LocalSurfaceLevel provides SurfaceLevel.Page,
        LocalContentColor provides colorScheme.onSurface,
        LocalTextStyle provides typography.subheadline.copy(color = colorScheme.onSurface),
        LocalLiquidGlassEnabled provides liquidGlass,
        LocalLiquidGlassQuality provides liquidGlassQuality,
        content = content,
    )
}

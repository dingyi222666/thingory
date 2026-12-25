package com.prismui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class SurfaceLevel {
    Page,
    Card,
    Block,
    Inset;

    val next: SurfaceLevel
        get() = when (this) {
            Page -> Card
            Card -> Block
            Block, Inset -> Inset
        }

    fun colorOf(colorScheme: PrismColorScheme): Color {
        val dark = colorScheme.isDark
        return when (this) {
            Page -> if (dark) colorScheme.surface else colorScheme.surfaceContainer
            Card -> if (dark) colorScheme.surfaceContainer else colorScheme.surfaceBright
            Block -> if (dark) colorScheme.surfaceContainerHigh else colorScheme.surfaceContainer
            Inset -> colorScheme.surfaceContainerHighest
        }
    }

    companion object {
        fun floatingOf(colorScheme: PrismColorScheme): SurfaceLevel =
            if (colorScheme.isDark) Block else Card
    }
}

val LocalSurfaceLevel = compositionLocalOf { SurfaceLevel.Page }
val LocalElevatedSurface = compositionLocalOf { false }

@Composable
fun SurfaceScope(
    level: SurfaceLevel,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalSurfaceLevel provides level, content = content)
}

@Composable
fun ElevatedSurfaceTheme(
    content: @Composable () -> Unit,
) {
    val elevatedScheme = PrismTheme.colorScheme.elevated
    CompositionLocalProvider(
        LocalPrismColorScheme provides elevatedScheme,
        LocalElevatedSurface provides true,
        content = content,
    )
}

fun focusRingBorder(
    colorScheme: PrismColorScheme,
    fill: Color? = null,
): BorderStroke = BorderStroke(
    width = 2.dp,
    color = if (fill == colorScheme.primary) colorScheme.onSurface else colorScheme.primary,
)

@Composable
fun PrismSurface(
    modifier: Modifier = Modifier,
    color: Color = Color.Transparent,
    contentColor: Color = LocalContentColor.current,
    shape: Shape = RectangleShape,
    border: BorderStroke? = null,
    shadowElevation: Dp = 0.dp,
    textStyle: TextStyle = PrismTheme.typography.subheadline,
    content: @Composable () -> Unit,
) {
    val decorated = modifier
        .let { if (shadowElevation > 0.dp) it.shadow(shadowElevation, shape, clip = false) else it }
        .clip(shape)
        .background(color, shape)
        .let { if (border != null) it.border(border, shape) else it }

    CompositionLocalProvider(
        LocalContentColor provides contentColor,
        LocalTextStyle provides textStyle.copy(color = contentColor),
    ) {
        Box(modifier = decorated) {
            content()
        }
    }
}

package com.prismui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.glass.LiquidGlass
import com.prismui.glass.LiquidGlassStyle
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.theme.AppShape
import com.prismui.theme.LocalContentColor
import com.prismui.theme.LocalTextStyle
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme

enum class TonalButtonSize(
    val height: Dp,
    val glyphSize: Dp,
    val horizontalPadding: Dp,
) {
    Bar(height = 44.dp, glyphSize = 22.dp, horizontalPadding = 16.dp),
    Docked(height = 48.dp, glyphSize = 22.dp, horizontalPadding = 18.dp),
    Section(height = 36.dp, glyphSize = 18.dp, horizontalPadding = 14.dp),
    Compact(height = 32.dp, glyphSize = 16.dp, horizontalPadding = 12.dp),
}

@Composable
fun PrismFilledButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    containerColor: Color? = null,
    contentColor: Color? = null,
    shape: Shape = AppShape.Full,
    height: Dp = 44.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val bg = containerColor ?: if (destructive) colorScheme.destructive else colorScheme.primary
    val fg = contentColor ?: if (destructive) Color.White else colorScheme.onPrimary

    val displayBg by animateColorAsState(
        targetValue = if (enabled) bg else colorScheme.onSurface.copy(alpha = 0.12f),
        animationSpec = tween(PrismMotion.MidDurationMs, easing = PrismMotion.FastOutSlowIn),
        label = "filledBg",
    )
    val displayFg by animateColorAsState(
        targetValue = if (enabled) fg else colorScheme.onSurface.copy(alpha = 0.38f),
        animationSpec = tween(PrismMotion.MidDurationMs, easing = PrismMotion.FastOutSlowIn),
        label = "filledFg",
    )

    CompositionLocalProvider(
        LocalContentColor provides displayFg,
        LocalTextStyle provides PrismTheme.typography.headline.copy(color = displayFg),
    ) {
        PressSurface(
            onClick = onClick,
            enabled = enabled,
            shape = shape,
            look = PressLook.Tint,
            role = Role.Button,
            modifier = modifier
                .defaultMinSize(minWidth = 64.dp, minHeight = height)
                .background(displayBg, shape),
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

@Composable
fun PrismFilledButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: Glyph? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    height: Dp = 44.dp,
) {
    PrismFilledButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        destructive = destructive,
        height = height,
    ) {
        if (glyph != null) {
            GlyphIcon(glyph = glyph, size = 18.dp, color = LocalContentColor.current)
            Spacer(Modifier.width(8.dp))
        }
        PrismText(text = text, style = PrismTheme.typography.subheadlineEmphasized)
    }
}

@Composable
fun PrismOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppShape.Full,
    height: Dp = 44.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val fg by animateColorAsState(
        targetValue = if (enabled) colorScheme.primary else colorScheme.onSurface.copy(alpha = 0.38f),
        animationSpec = tween(PrismMotion.MidDurationMs, easing = PrismMotion.FastOutSlowIn),
        label = "outlinedFg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (enabled) colorScheme.outlineVariant else colorScheme.onSurface.copy(alpha = 0.12f),
        animationSpec = tween(PrismMotion.MidDurationMs, easing = PrismMotion.FastOutSlowIn),
        label = "outlinedBorder",
    )

    CompositionLocalProvider(
        LocalContentColor provides fg,
        LocalTextStyle provides PrismTheme.typography.subheadlineEmphasized.copy(color = fg),
    ) {
        PressSurface(
            onClick = onClick,
            enabled = enabled,
            shape = shape,
            look = PressLook.Tint,
            role = Role.Button,
            modifier = modifier
                .defaultMinSize(minWidth = 64.dp, minHeight = height)
                .border(BorderStroke(1.dp, borderColor), shape),
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

@Composable
fun PrismOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: Glyph? = null,
    enabled: Boolean = true,
    height: Dp = 44.dp,
) {
    PrismOutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled, height = height) {
        if (glyph != null) {
            GlyphIcon(glyph = glyph, size = 18.dp, color = LocalContentColor.current)
            Spacer(Modifier.width(8.dp))
        }
        PrismText(text = text, style = PrismTheme.typography.subheadlineEmphasized)
    }
}

@Composable
fun PrismTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    color: Color? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    val fg = when {
        !enabled -> colorScheme.onSurface.copy(alpha = 0.38f)
        color != null -> color
        destructive -> colorScheme.destructive
        else -> colorScheme.primary
    }
    PressSurface(
        onClick = onClick,
        enabled = enabled,
        shape = AppShape.Full,
        look = PressLook.Tint,
        role = Role.Button,
        modifier = modifier.defaultMinSize(minWidth = 44.dp, minHeight = 36.dp),
    ) {
        PrismText(
            text = text,
            style = PrismTheme.typography.subheadlineEmphasized,
            color = fg,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun PrismTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: TonalButtonSize = TonalButtonSize.Bar,
    useGlass: Boolean = PrismTheme.liquidGlassEnabled && (size == TonalButtonSize.Bar || size == TonalButtonSize.Docked),
    tint: Color? = null,
    contentColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = size.horizontalPadding),
    content: @Composable RowScope.() -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var pressOrigin by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) {
                pressOrigin = interaction.pressPosition
            }
        }
    }

    val resolvedFg = when {
        !enabled -> colorScheme.onSurface.copy(alpha = 0.38f)
        contentColor != null -> contentColor
        tint != null -> colorScheme.onPrimary
        else -> colorScheme.onSurface
    }
    val solidBg by animateColorAsState(
        targetValue = tint ?: PrismTheme.raisedSurfaceLevel.colorOf(colorScheme),
        animationSpec = tween(PrismMotion.MidDurationMs, easing = PrismMotion.FastOutSlowIn),
        label = "tonalSolidBg",
    )

    val effectiveGlass = useGlass && PrismTheme.liquidGlassEnabled

    CompositionLocalProvider(
        LocalContentColor provides resolvedFg,
        LocalTextStyle provides PrismTheme.typography.subheadlineEmphasized.copy(color = resolvedFg),
    ) {
        if (effectiveGlass) {
            ElasticPress(
                enabled = enabled,
                maxGrowth = 8.dp,
                maxPull = 4.dp,
                modifier = modifier,
            ) {
                LiquidGlass(
                    style = if (tint != null) {
                        LiquidGlassStyle.tinted(colorScheme, tint)
                    } else {
                        LiquidGlassStyle.regular(colorScheme)
                    },
                    shape = AppShape.Full,
                    pressed = isPressed,
                    pressOrigin = pressOrigin,
                    shadowElevation = if (size == TonalButtonSize.Bar) 4.dp else 0.dp,
                    modifier = Modifier
                        .defaultMinSize(minWidth = size.height, minHeight = size.height)
                        .height(size.height)
                        .alpha(if (enabled) 1f else 0.5f)
                        .clip(AppShape.Full)
                        .clickable(
                            enabled = enabled,
                            role = Role.Button,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClick,
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(contentPadding),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                        content = content,
                    )
                }
            }
        } else {
            PressSurface(
                onClick = onClick,
                enabled = enabled,
                shape = AppShape.Full,
                look = PressLook.Tint,
                role = Role.Button,
                interactionSource = interactionSource,
                modifier = modifier
                    .defaultMinSize(minWidth = size.height, minHeight = size.height)
                    .height(size.height)
                    .alpha(if (enabled) 1f else 0.5f)
                    .background(solidBg, AppShape.Full),
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(contentPadding),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }
    }
}

@Composable
fun PrismTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: Glyph? = null,
    enabled: Boolean = true,
    size: TonalButtonSize = TonalButtonSize.Section,
    useGlass: Boolean = PrismTheme.liquidGlassEnabled && size == TonalButtonSize.Bar,
    tint: Color? = null,
    contentColor: Color? = null,
) {
    PrismTonalButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = size,
        useGlass = useGlass,
        tint = tint,
        contentColor = contentColor,
    ) {
        if (glyph != null) {
            GlyphIcon(glyph = glyph, size = size.glyphSize, color = LocalContentColor.current)
            Spacer(Modifier.width(6.dp))
        }
        PrismText(
            text = text,
            style = if (size == TonalButtonSize.Compact) {
                PrismTheme.typography.footnoteEmphasized
            } else {
                PrismTheme.typography.subheadlineEmphasized
            },
        )
    }
}

@Composable
fun PrismIconButton(
    glyph: Glyph,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    enabled: Boolean = true,
    size: Dp = 44.dp,
    glyphSize: Dp = 22.dp,
    tint: Color = PrismTheme.colorScheme.onSurface,
    useGlass: Boolean = false,
    fill: Float = 0f,
) {
    val colorScheme = PrismTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var pressOrigin by remember { mutableStateOf<Offset?>(null) }
    val fg = if (enabled) tint else colorScheme.onSurface.copy(alpha = 0.38f)

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) {
                pressOrigin = interaction.pressPosition
            }
        }
    }

    if (useGlass && PrismTheme.liquidGlassEnabled) {
        ElasticPress(
            enabled = enabled,
            maxGrowth = 6.dp,
            maxPull = 3.dp,
            modifier = modifier,
        ) {
            LiquidGlass(
                style = LiquidGlassStyle.regular(colorScheme),
                shape = AppShape.Circle,
                pressed = isPressed,
                pressOrigin = pressOrigin,
                shadowElevation = 3.dp,
                modifier = Modifier
                    .size(size)
                    .clip(AppShape.Circle)
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick,
                    ),
            ) {
                GlyphIcon(
                    glyph = glyph,
                    size = glyphSize,
                    color = fg,
                    fill = fill,
                    contentDescription = contentDescription,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    } else {
        PressSurface(
            onClick = onClick,
            enabled = enabled,
            shape = AppShape.Circle,
            look = PressLook.Tint,
            role = Role.Button,
            interactionSource = interactionSource,
            modifier = modifier.size(size),
        ) {
            GlyphIcon(
                glyph = glyph,
                size = glyphSize,
                color = fg,
                fill = fill,
                contentDescription = contentDescription,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
fun PrismTonalButtonGroup(
    modifier: Modifier = Modifier,
    useGlass: Boolean = PrismTheme.liquidGlassEnabled,
    content: @Composable RowScope.() -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    if (useGlass && PrismTheme.liquidGlassEnabled) {
        ElasticPress(
            maxGrowth = 6.dp,
            maxPull = 3.dp,
            modifier = modifier,
        ) {
            LiquidGlass(
                style = LiquidGlassStyle.regular(colorScheme),
                shape = AppShape.Full,
                shadowElevation = 4.dp,
                modifier = Modifier.height(TonalButtonSize.Bar.height),
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    content = content,
                )
            }
        }
    } else {
        Row(
            modifier = modifier
                .height(TonalButtonSize.Bar.height)
                .clip(AppShape.Full)
                .background(PrismTheme.raisedSurfaceLevel.colorOf(colorScheme), AppShape.Full)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

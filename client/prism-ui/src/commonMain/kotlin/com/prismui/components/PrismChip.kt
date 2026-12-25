package com.prismui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme

@Composable
fun PrismChip(
    label: String,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    glyph: Glyph? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    val bgTarget = when {
        !enabled -> colorScheme.onSurface.copy(alpha = 0.08f)
        selected -> colorScheme.primary
        else -> PrismTheme.raisedSurfaceLevel.colorOf(colorScheme)
    }
    val fgTarget = when {
        !enabled -> colorScheme.onSurface.copy(alpha = 0.38f)
        selected -> colorScheme.onPrimary
        else -> colorScheme.onSurface
    }
    val bg by animateColorAsState(
        targetValue = bgTarget,
        animationSpec = tween(PrismMotion.MidDurationMs, easing = PrismMotion.FastOutSlowIn),
        label = "chipBg",
    )
    val fg by animateColorAsState(
        targetValue = fgTarget,
        animationSpec = tween(PrismMotion.MidDurationMs, easing = PrismMotion.FastOutSlowIn),
        label = "chipFg",
    )

    PressSurface(
        onClick = onClick,
        enabled = enabled,
        shape = AppShape.Full,
        look = if (onClick != null) PressLook.Ink else PressLook.None,
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .height(36.dp)
            .background(bg, AppShape.Full),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(
                    start = if (glyph != null) 12.dp else 14.dp,
                    end = if (onDismiss != null) 8.dp else 14.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (glyph != null) {
                GlyphIcon(glyph = glyph, size = 16.dp, color = fg)
                Spacer(Modifier.width(6.dp))
            }
            PrismText(
                text = label,
                style = if (selected) {
                    PrismTheme.typography.footnoteEmphasized
                } else {
                    PrismTheme.typography.footnote
                },
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onDismiss != null) {
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .clip(AppShape.Circle)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss,
                        )
                        .padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(glyph = Glyphs.Close, size = 14.dp, color = fg.copy(alpha = 0.8f))
                }
            }
        }
    }
}

@Composable
fun PrismTonalChip(
    label: String,
    modifier: Modifier = Modifier,
    containerColor: Color = PrismTheme.colorScheme.secondaryContainer,
    contentColor: Color = PrismTheme.colorScheme.onSecondaryContainer,
    glyph: Glyph? = null,
) {
    Row(
        modifier = modifier
            .clip(AppShape.Full)
            .background(containerColor, AppShape.Full)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            GlyphIcon(glyph = glyph, size = 13.dp, color = contentColor)
            Spacer(Modifier.width(4.dp))
        }
        PrismText(
            text = label,
            style = PrismTheme.typography.caption1Emphasized,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

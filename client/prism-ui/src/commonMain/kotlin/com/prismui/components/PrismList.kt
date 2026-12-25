package com.prismui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphBadge
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.GlyphTone
import com.prismui.theme.LocalContentColor
import com.prismui.theme.PrismMetrics
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.SurfaceScope

@Composable
fun PrismDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = 0.dp,
    color: Color = PrismTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
    thickness: Dp = 0.5.dp,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .height(thickness)
            .background(color),
    )
}

@Composable
fun PrismListHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = PrismMetrics.ListHeaderGap,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        PrismText(
            text = title,
            style = PrismTheme.typography.footnoteEmphasized,
            color = colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailing != null) {
            trailing()
        }
    }
}

/**
 * iOS inset-grouped section card (`AppCorner.ListGroup = 26dp`).
 */
@Composable
fun PrismSection(
    modifier: Modifier = Modifier,
    title: String? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    footer: String? = null,
    shape: Shape = AppShape.ListGroup,
    level: SurfaceLevel = PrismTheme.raisedSurfaceLevel,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        if (title != null) {
            PrismListHeader(title = title, trailing = headerTrailing)
        }
        SurfaceScope(level) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(level.colorOf(colorScheme), shape),
                content = content,
            )
        }
        if (footer != null) {
            PrismText(
                text = footer,
                style = PrismTheme.typography.footnote,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
            )
        }
    }
}

@Composable
fun PrismListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    showChevron: Boolean = false,
    destructive: Boolean = false,
    horizontalPadding: Dp = 16.dp,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val verticalPadding = if (subtitle == null) {
        PrismMetrics.ListRowVerticalPadding
    } else {
        PrismMetrics.ListTwoLineRowVerticalPadding
    }
    val titleColor = when {
        !enabled -> colorScheme.onSurface.copy(alpha = 0.38f)
        destructive -> colorScheme.destructive
        else -> colorScheme.onSurface
    }

    PressSurface(
        onClick = onClick,
        enabled = enabled,
        look = if (onClick != null) PressLook.Ink else PressLook.None,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PrismMetrics.ListRowMinHeight),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                CompositionLocalProvider(LocalContentColor provides colorScheme.onSurfaceVariant) {
                    leading()
                }
                Spacer(Modifier.width(PrismMetrics.ListBadgeTitleGap))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PrismText(
                    text = title,
                    style = typography.body,
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    PrismText(
                        text = subtitle,
                        style = typography.footnote,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                CompositionLocalProvider(LocalContentColor provides colorScheme.onSurfaceVariant) {
                    trailing()
                }
            }
            if (showChevron) {
                Spacer(Modifier.width(6.dp))
                GlyphIcon(
                    glyph = Glyphs.ChevronForward,
                    size = 16.dp,
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
            }
        }
    }
}

@Composable
fun PrismBadgeListRow(
    title: String,
    glyph: Glyph,
    tone: GlyphTone = GlyphTone.Settings,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    valueText: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    showChevron: Boolean = onClick != null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    PrismListRow(
        title = title,
        subtitle = subtitle,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        leading = { GlyphBadge(glyph = glyph, tone = tone) },
        trailing = when {
            trailing != null -> trailing
            valueText != null -> {
                {
                    PrismText(
                        text = valueText,
                        style = PrismTheme.typography.subheadline,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else -> null
        },
        showChevron = showChevron,
    )
}

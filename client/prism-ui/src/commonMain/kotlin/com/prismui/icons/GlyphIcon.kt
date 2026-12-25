package com.prismui.icons

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prismui.theme.AppShape
import com.prismui.theme.GlyphTone
import com.prismui.theme.LocalContentColor
import com.prismui.theme.PrismMetrics
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import kotlin.math.min

private const val FillStart = Glyph.StrokeWidth / 2f
private const val DetailSwap = 0.5f
private const val FilledLineWidth = 2.2f

@Composable
fun GlyphIcon(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
    fill: Float = 0f,
    animateFill: Boolean = true,
    contentDescription: String? = null,
) {
    val clampedTarget = fill.coerceIn(0f, 1f)
    val animatedFill by animateFloatAsState(
        targetValue = clampedTarget,
        animationSpec = tween(
            durationMillis = if (animateFill) PrismMotion.MidDurationMs else 0,
            easing = PrismMotion.Standard,
        ),
        label = "glyphFill",
    )
    val activeFill = if (animateFill) animatedFill else clampedTarget

    val semanticsModifier = if (contentDescription != null) {
        modifier.semantics {
            this.contentDescription = contentDescription
            this.role = Role.Image
        }
    } else {
        modifier
    }

    Canvas(
        modifier = semanticsModifier
            .size(size)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = color.alpha
            },
    ) {
        val opaque = color.copy(alpha = 1f)
        val factor = min(this.size.width, this.size.height) / Glyph.Size
        val mirror = glyph.matchTextDirection && layoutDirection == LayoutDirection.Rtl

        withTransform({
            if (mirror) {
                scale(scaleX = -1f, scaleY = 1f, pivot = Offset(this@Canvas.size.width / 2f, this@Canvas.size.height / 2f))
            }
            scale(scaleX = factor, scaleY = factor, pivot = Offset.Zero)
        }) {
            drawGlyph(glyph, activeFill, opaque)
        }
    }
}

private fun DrawScope.drawGlyph(glyph: Glyph, fill: Float, opaque: Color) {
    val lineWidth = Glyph.StrokeWidth + (FilledLineWidth - Glyph.StrokeWidth) * fill.coerceIn(0f, 1f)
    val baseStroke = Stroke(width = Glyph.StrokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val lineStroke = Stroke(width = lineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)

    val cut = fill > DetailSwap
    val detailScale = if (cut) {
        (fill - DetailSwap) / (1f - DetailSwap)
    } else {
        1f - fill / DetailSwap
    }

    // 1. Body fills
    for (shape in glyph.shapes) {
        if (shape.role == GlyphRole.Body && fill > 0f) {
            drawBodyFill(shape.path, opaque, fill)
        }
    }

    // 2. Detail strokes or cutouts
    if (detailScale > 0f) {
        val blend = if (cut) BlendMode.Clear else BlendMode.SrcOver
        for (shape in glyph.shapes) {
            if (shape.role == GlyphRole.Detail) {
                if (!shape.solid) {
                    drawPath(
                        path = shape.path,
                        color = opaque,
                        style = Stroke(
                            width = Glyph.StrokeWidth * detailScale,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                        blendMode = blend,
                    )
                } else {
                    drawScaledPath(shape.path, opaque, detailScale, blend)
                }
            }
        }
    }

    // 3. Body outlines and Line shapes
    for (shape in glyph.shapes) {
        when {
            shape.role == GlyphRole.Detail -> Unit
            shape.role == GlyphRole.Line && shape.solid -> {
                drawScaledPath(shape.path, opaque, lineWidth / Glyph.StrokeWidth, BlendMode.SrcOver)
            }
            shape.solid -> {
                drawPath(path = shape.path, color = opaque)
            }
            shape.role == GlyphRole.Line -> {
                drawPath(path = shape.path, color = opaque, style = lineStroke)
            }
            else -> {
                drawPath(path = shape.path, color = opaque, style = baseStroke)
            }
        }
    }
}

private fun DrawScope.drawBodyFill(body: Path, color: Color, fill: Float) {
    if (fill >= 1f) {
        drawPath(path = body, color = color)
        return
    }
    val bounds: Rect = body.getBounds()
    val depth = min(bounds.width, bounds.height) / 2f
    val reach = FillStart + (depth - FillStart) * fill
    clipPath(body) {
        drawPath(
            path = body,
            color = color,
            style = Stroke(width = reach * 2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

private fun DrawScope.drawScaledPath(path: Path, color: Color, scaleFactor: Float, blendMode: BlendMode) {
    val center = path.getBounds().center
    scale(scaleX = scaleFactor, scaleY = scaleFactor, pivot = center) {
        drawPath(path = path, color = color, blendMode = blendMode)
    }
}

/**
 * iOS Settings-style 30dp squircle badge plate carrying a 20dp glyph.
 */
@Composable
fun GlyphBadge(
    glyph: Glyph,
    tone: GlyphTone = GlyphTone.Settings,
    modifier: Modifier = Modifier,
    size: Dp = PrismMetrics.ListBadgeSize,
    glyphSize: Dp = PrismMetrics.ListBadgeGlyphSize,
    plateColor: Color? = null,
    inkColor: Color? = null,
    fill: Float = 1f,
) {
    val defaultFill = PrismTheme.colorScheme.glyphFills.of(tone)
    val bg = plateColor ?: defaultFill.plate
    val fg = inkColor ?: defaultFill.ink
    Box(
        modifier = modifier
            .size(size)
            .clip(AppShape.Sm)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph = glyph, size = glyphSize, color = fg, fill = fill, animateFill = false)
    }
}

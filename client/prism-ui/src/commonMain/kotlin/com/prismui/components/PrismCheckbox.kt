package com.prismui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.prismui.theme.AppShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import kotlin.math.hypot

private val CheckboxTapSize = 48.dp
private val CheckboxBoxSize = 18.dp
private val CheckboxCornerRadius = 2.dp
private val CheckboxBorderWidth = 2.dp

@Composable
fun PrismCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    circular: Boolean = false,
) {
    val colorScheme = PrismTheme.colorScheme
    val interactive = enabled && onCheckedChange != null
    val interactionSource = remember { MutableInteractionSource() }

    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = PrismMotion.EaseOut),
        label = "checkboxProgress",
    )

    val activeFill = if (enabled) colorScheme.primary else colorScheme.onSurface.copy(alpha = 0.38f)
    val idleBorder = if (enabled) colorScheme.onSurfaceVariant else colorScheme.onSurface.copy(alpha = 0.38f)
    val checkColor = if (enabled) colorScheme.onPrimary else colorScheme.surface

    Box(modifier = modifier.size(CheckboxTapSize), contentAlignment = Alignment.Center) {
        PressSurface(
            onClick = if (interactive) ({ onCheckedChange?.invoke(!checked) }) else null,
            enabled = enabled,
            shape = AppShape.Circle,
            role = Role.Checkbox,
            interactionSource = interactionSource,
            modifier = Modifier.size(40.dp).semantics { toggleableState = ToggleableState(checked) },
        ) {
        Canvas(modifier = Modifier.align(Alignment.Center).size(CheckboxBoxSize)) {
            val corner = if (circular) size.minDimension / 2f else CheckboxCornerRadius.toPx()
            val strokePx = CheckboxBorderWidth.toPx()
            val p = progress.coerceIn(0f, 1f)

            if (p > 0.001f) {
                drawRoundRect(
                    color = activeFill.copy(alpha = activeFill.alpha * p),
                    cornerRadius = CornerRadius(corner, corner),
                )
            }
            if (p < 0.999f) {
                val inset = strokePx / 2f
                drawRoundRect(
                    color = idleBorder.copy(alpha = idleBorder.alpha * (1f - p)),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius((corner - inset).coerceAtLeast(0f), (corner - inset).coerceAtLeast(0f)),
                    style = Stroke(width = strokePx),
                )
            }
            if (p > 0.01f) {
                val p1 = Offset(size.width * 0.22f, size.height * 0.52f)
                val p2 = Offset(size.width * 0.42f, size.height * 0.72f)
                val p3 = Offset(size.width * 0.78f, size.height * 0.30f)
                val len1 = hypot(p2.x - p1.x, p2.y - p1.y)
                val len2 = hypot(p3.x - p2.x, p3.y - p2.y)
                val total = len1 + len2
                val drawLen = total * p

                val path = Path().apply {
                    moveTo(p1.x, p1.y)
                    if (drawLen <= len1) {
                        val t = drawLen / len1
                        lineTo(p1.x + (p2.x - p1.x) * t, p1.y + (p2.y - p1.y) * t)
                    } else {
                        lineTo(p2.x, p2.y)
                        val t = ((drawLen - len1) / len2).coerceIn(0f, 1f)
                        lineTo(p2.x + (p3.x - p2.x) * t, p2.y + (p3.y - p2.y) * t)
                    }
                }
                drawPath(
                    path = path,
                    color = checkColor,
                    style = Stroke(
                        width = strokePx,
                        cap = StrokeCap.Square,
                        join = StrokeJoin.Miter,
                    ),
                )
            }
        }
        }
    }
}

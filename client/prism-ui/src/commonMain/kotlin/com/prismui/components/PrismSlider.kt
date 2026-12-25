package com.prismui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import kotlin.math.roundToInt

private val SliderTrackHeight = 16.dp
private val SliderThumbHeight = 44.dp
private val SliderRestThumbWidth = 4.dp
private val SliderActiveThumbWidth = 2.dp
private val SliderGap = 6.dp
private val SliderInnerRadius = 2.dp
private val SliderTickRadius = 2.dp
private val SliderLabelHeight = 32.dp
private val SliderLabelGap = 10.dp
private const val SliderActivationDurationMs = 100

@Composable
fun PrismSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    valueLabel: ((Float) -> String)? = null,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var widthPx by remember { mutableFloatStateOf(1f) }
    var active by remember { mutableStateOf(false) }

    val activation = remember { Animatable(0f) }
    LaunchedEffect(active) {
        activation.animateTo(
            targetValue = if (active) 1f else 0f,
            animationSpec = tween(SliderActivationDurationMs, easing = LinearEasing),
        )
    }

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val insetPx = with(density) { (SliderRestThumbWidth / 2f).toPx() }

    fun normalizedAt(localX: Float): Float {
        val extent = widthPx - insetPx * 2f
        if (extent <= 0f) return 0f
        val t = (localX - insetPx) / extent
        return if (rtl) 1f - t else t
    }

    fun quantize(rawFraction: Float): Float {
        val clamped = rawFraction.coerceIn(0f, 1f)
        val stepped = if (steps > 0) {
            val count = steps + 1
            (clamped * count).roundToInt().toFloat() / count
        } else {
            clamped
        }
        return valueRange.start + stepped * span
    }

    val totalHeight = if (valueLabel != null) {
        SliderThumbHeight + SliderLabelHeight + SliderLabelGap
    } else {
        SliderThumbHeight
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(totalHeight)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val act = activation.value
        if (valueLabel != null && act > 0.001f) {
            val visualT = if (rtl) 1f - fraction else fraction
            val thumbCenterPx = (insetPx + (widthPx - insetPx * 2f) * visualT).roundToInt()
            var pillWidthPx by remember { mutableFloatStateOf(0f) }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .onSizeChanged { pillWidthPx = it.width.toFloat() }
                    .offset {
                        val half = (pillWidthPx / 2f).roundToInt()
                        IntOffset(
                            x = (thumbCenterPx - half).coerceIn(0, (widthPx.roundToInt() - pillWidthPx.roundToInt()).coerceAtLeast(0)),
                            y = 0,
                        )
                    }
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        scaleX = act
                        scaleY = act
                        alpha = act.coerceIn(0f, 1f)
                    }
                    .height(SliderLabelHeight)
                    .clip(AppShape.Md)
                    .background(colorScheme.inverseSurface)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                PrismText(
                    text = valueLabel(value),
                    style = PrismTheme.typography.subheadlineEmphasized,
                    color = colorScheme.onInverseSurface,
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(SliderThumbHeight)
                .pointerInput(enabled, valueRange, steps, rtl) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        active = true
                        onValueChange(quantize(normalizedAt(down.position.x)))
                        val completed = horizontalDrag(down.id) { change ->
                            onValueChange(quantize(normalizedAt(change.position.x)))
                            change.consume()
                        }
                        active = false
                        if (completed) {
                            onValueChangeFinished?.invoke()
                        }
                    }
                },
        ) {
            val ltr = !rtl
            val trackH = SliderTrackHeight.toPx()
            val top = (size.height - trackH) / 2f
            val bottom = top + trackH
            val outerR = CornerRadius(trackH / 2f, trackH / 2f)
            val innerR = CornerRadius(SliderInnerRadius.toPx(), SliderInnerRadius.toPx())
            val gapPx = SliderGap.toPx()
            val restW = SliderRestThumbWidth.toPx()
            val activeW = SliderActiveThumbWidth.toPx()
            val thumbW = restW + (activeW - restW) * act
            val travel = (size.width - insetPx * 2f).coerceAtLeast(0f)
            val x = insetPx + travel * (if (ltr) fraction else 1f - fraction)

            val activeColor = if (enabled) colorScheme.primary else colorScheme.onSurface.copy(alpha = 0.38f)
            val inactiveColor = if (enabled) colorScheme.secondaryContainer else colorScheme.onSurface.copy(alpha = 0.12f)
            val leftColor = if (ltr) activeColor else inactiveColor
            val rightColor = if (ltr) inactiveColor else activeColor

            val leftEnd = x - thumbW / 2f - gapPx
            if (leftEnd > 0f) {
                val leftPath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(0f, top, leftEnd, bottom),
                            topLeft = outerR,
                            bottomLeft = outerR,
                            topRight = innerR,
                            bottomRight = innerR,
                        ),
                    )
                }
                drawPath(leftPath, color = leftColor)
            }

            val rightStart = x + thumbW / 2f + gapPx
            if (size.width - rightStart > 0f) {
                val rightPath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(rightStart, top, size.width, bottom),
                            topLeft = innerR,
                            bottomLeft = innerR,
                            topRight = outerR,
                            bottomRight = outerR,
                        ),
                    )
                }
                drawPath(rightPath, color = rightColor)
            }

            if (steps > 0) {
                val divisions = steps + 1
                val dotR = SliderTickRadius.toPx()
                val activeTick = if (enabled) colorScheme.onPrimary else colorScheme.onInverseSurface
                val inactiveTick = if (enabled) colorScheme.onSecondaryContainer else colorScheme.onSurface
                for (i in 0..divisions) {
                    val tickX = insetPx + travel * (i.toFloat() / divisions)
                    if (tickX > leftEnd - dotR && tickX < rightStart + dotR) continue
                    val isLeft = tickX < x
                    drawCircle(
                        color = if (isLeft == ltr) activeTick else inactiveTick,
                        radius = dotR,
                        center = Offset(tickX, size.height / 2f),
                    )
                }
            }

            drawRoundRect(
                color = activeColor,
                topLeft = Offset(x - thumbW / 2f, 0f),
                size = Size(thumbW, size.height),
                cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f),
            )
        }
    }
}

package com.thingory.feature.stats.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme

@Immutable
data class SegmentedBarSlice(
    val key: Any,
    val fraction: Float,
    val color: Color,
)

private data class SliceSpan(
    val key: Any,
    val startX: Float,
    val endX: Float,
    val color: Color,
)

/**
 * 超椭圆胶囊分段占比条（纯 Compose Canvas，Android + iOS 通用）。
 *
 * - 切入或数据变化时按 `PrismMotion.responsiveSpring()` 平滑展开与过渡；
 * - 相邻段间保留 `2.dp` 空白切口；
 * - 有选中态时未选中段降透明至 `0.32f`；
 * - 支持 `pointerInput` 点击命中任意色段（再点一次取消选中）。
 */
@Composable
fun PrismSegmentedBar(
    segments: List<SegmentedBarSlice>,
    selectedKey: Any?,
    onSelect: (Any?) -> Unit,
    modifier: Modifier = Modifier,
    animationKey: Any = Unit,
    height: Dp = 14.dp,
    gap: Dp = 2.dp,
) {
    val activeSlices = remember(segments) {
        segments.filter { it.fraction > 0f }
    }
    val colorScheme = PrismTheme.colorScheme
    val trackColor = colorScheme.surfaceContainerHighest
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    val revealProgress = remember { Animatable(0f) }
    LaunchedEffect(animationKey) {
        revealProgress.snapTo(0f)
        revealProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 520,
                easing = PrismMotion.EmphasizedDecelerate,
            ),
        )
    }

    val animatedSlices = activeSlices.map { slice ->
        key(slice.key) {
            val animFraction by animateFloatAsState(
                targetValue = slice.fraction.coerceAtLeast(0f),
                animationSpec = PrismMotion.responsiveSpring(),
                label = "segmentFraction_${slice.key}",
            )
            val animAlpha by animateFloatAsState(
                targetValue = if (selectedKey == null || slice.key == selectedKey) 1f else 0.32f,
                animationSpec = PrismMotion.responsiveSpring(),
                label = "segmentAlpha_${slice.key}",
            )
            slice.copy(
                fraction = animFraction,
                color = slice.color.copy(alpha = slice.color.alpha * animAlpha),
            )
        }
    }

    val currentSlices by rememberUpdatedState(activeSlices)
    val currentSelectedKey by rememberUpdatedState(selectedKey)
    val currentOnSelect by rememberUpdatedState(onSelect)

    val gapPx = with(density) { gap.toPx() }
    val minSlicePx = with(density) { 4.dp.toPx() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(AppShape.Full)
            .pointerInput(activeSlices.size, gapPx, minSlicePx) {
                detectTapGestures { tapOffset ->
                    val slices = currentSlices
                    if (slices.isEmpty()) return@detectTapGestures
                    val spans = computeSliceSpans(
                        slices = slices,
                        totalWidth = size.width.toFloat(),
                        gapPx = gapPx,
                        minSlicePx = minSlicePx,
                    )
                    val hit = spans.firstOrNull { span ->
                        tapOffset.x >= span.startX - gapPx * 0.5f &&
                            tapOffset.x <= span.endX + gapPx * 0.5f
                    } ?: return@detectTapGestures
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val next = if (hit.key == currentSelectedKey) null else hit.key
                    currentOnSelect(next)
                }
            },
    ) {
        drawRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = size,
        )

        if (animatedSlices.isEmpty() || size.width <= 0f || size.height <= 0f) return@Canvas

        val progress = revealProgress.value.coerceIn(0f, 1f)
        val spans = computeSliceSpans(
            slices = animatedSlices,
            totalWidth = size.width * progress,
            gapPx = gapPx * progress,
            minSlicePx = minSlicePx * progress,
        )

        spans.forEach { span ->
            val width = (span.endX - span.startX).coerceAtLeast(0f)
            if (width > 0f) {
                drawRect(
                    color = span.color,
                    topLeft = Offset(span.startX, 0f),
                    size = Size(width, size.height),
                )
            }
        }
    }
}

private fun computeSliceSpans(
    slices: List<SegmentedBarSlice>,
    totalWidth: Float,
    gapPx: Float,
    minSlicePx: Float,
): List<SliceSpan> {
    if (slices.isEmpty() || totalWidth <= 0f) return emptyList()
    val totalGap = gapPx * (slices.size - 1).coerceAtLeast(0)
    val availableWidth = (totalWidth - totalGap).coerceAtLeast(0f)
    if (availableWidth <= 0f) return emptyList()

    val sumFraction = slices.sumOf { it.fraction.coerceAtLeast(0f).toDouble() }.toFloat()
    if (sumFraction <= 0f) return emptyList()

    val effectiveMin = minSlicePx.coerceAtMost(availableWidth / slices.size)
    val rawWidths = FloatArray(slices.size) { index ->
        (slices[index].fraction.coerceAtLeast(0f) / sumFraction) * availableWidth
    }

    var lockedWidth = 0f
    var flexibleWidth = 0f
    val isClamped = BooleanArray(slices.size)
    for (i in rawWidths.indices) {
        if (rawWidths[i] < effectiveMin) {
            isClamped[i] = true
            lockedWidth += effectiveMin
        } else {
            flexibleWidth += rawWidths[i]
        }
    }

    val remainingWidth = (availableWidth - lockedWidth).coerceAtLeast(0f)
    val scale = if (flexibleWidth > 0f) remainingWidth / flexibleWidth else 0f

    val result = ArrayList<SliceSpan>(slices.size)
    var cursor = 0f
    for (i in slices.indices) {
        val segWidth = if (isClamped[i]) effectiveMin else rawWidths[i] * scale
        val endX = if (i == slices.lastIndex) totalWidth else (cursor + segWidth).coerceAtMost(totalWidth)
        result.add(
            SliceSpan(
                key = slices[i].key,
                startX = cursor,
                endX = endX,
                color = slices[i].color,
            ),
        )
        cursor = endX + gapPx
    }
    return result
}

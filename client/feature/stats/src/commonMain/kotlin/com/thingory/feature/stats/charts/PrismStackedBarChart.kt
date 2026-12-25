package com.thingory.feature.stats.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.thingory.core.designsystem.ThingoryColors
import com.thingory.shared.domain.stats.MonthlyCashflowBucket
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 三层堆叠月度现金流柱状图（纯 Compose Canvas，参考 FlClash UsageBars）。
 *
 * - 底层 `primary`（购入）、中层 `ThingoryColors.Amber`（养护）、顶层 `primary.copy(alpha = 0.28f)`（订阅，可开关）；
 * - 柱顶 `6.dp` 圆角，零值月保留 `3.dp` 高 `surfaceContainerHighest` 底轨胶囊；
 * - 顶部绘极淡水平虚线标示峰值参考；
 * - 支持点按与横向滑选（drag scrubbing），跨月触发触觉反馈，再点已选月恢复总览态；
 * - 底部月份标签经 `rememberTextMeasurer()` 预缓存绘制，避免重组开销。
 */
@Composable
fun PrismStackedBarChart(
    buckets: List<MonthlyCashflowBucket>,
    includeSubscription: Boolean,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    animationKey: Any = Unit,
    chartHeight: Dp = 164.dp,
) {
    if (buckets.isEmpty()) return

    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val textMeasurer = rememberTextMeasurer()

    val currentBuckets by rememberUpdatedState(buckets)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelectIndex by rememberUpdatedState(onSelectIndex)

    val purchaseColor = colorScheme.primary
    val maintenanceColor = ThingoryColors.Amber
    val subscriptionColor = colorScheme.primary.copy(alpha = 0.28f)
    val zeroTrackColor = colorScheme.surfaceContainerHighest
    val peakLineColor = colorScheme.outlineVariant.copy(alpha = 0.55f)
    val highlightPillColor = colorScheme.primary.copy(alpha = if (colorScheme.isDark) 0.14f else 0.08f)

    val subscriptionWeight by animateFloatAsState(
        targetValue = if (includeSubscription) 1f else 0f,
        animationSpec = PrismMotion.responsiveSpring(),
        label = "stackedSubWeight",
    )

    val targetMaxMinor = remember(buckets, includeSubscription) {
        buckets.maxOfOrNull { it.totalMinor(includeSubscription) }?.coerceAtLeast(0L) ?: 0L
    }
    val animatedMaxMinor by animateFloatAsState(
        targetValue = targetMaxMinor.toFloat().coerceAtLeast(1f),
        animationSpec = PrismMotion.responsiveSpring(),
        label = "stackedMaxMinor",
    )

    val barReveals = remember(buckets.size) {
        List(buckets.size) { Animatable(0f) }
    }
    val windowKey = remember(buckets, animationKey) {
        Triple(
            animationKey,
            buckets.size,
            buckets.firstOrNull()?.let { it.year * 100 + it.month } ?: 0,
        )
    }
    LaunchedEffect(windowKey) {
        val staggerMs = if (buckets.size > 6) 22L else 36L
        val riseSpec = PrismMotion.springWithDurationAndBounce<Float>(
            durationSeconds = 0.42f,
            bounce = 0.14f,
        )
        coroutineScope {
            barReveals.forEachIndexed { index, anim ->
                launch {
                    anim.snapTo(0f)
                    if (index > 0) delay(index * staggerMs)
                    anim.animateTo(
                        targetValue = 1f,
                        animationSpec = riseSpec,
                    )
                }
            }
        }
    }

    val barAlphas = buckets.indices.map { index ->
        key(index) {
            val isSelected = selectedIndex == index
            val hasSelection = selectedIndex != null
            val animAlpha by animateFloatAsState(
                targetValue = if (!hasSelection || isSelected) 1f else 0.36f,
                animationSpec = PrismMotion.responsiveSpring(),
                label = "stackedBarAlpha_$index",
            )
            animAlpha
        }
    }

    val isTwelveMode = buckets.size > 6
    val regularLabelStyle = remember(typography, colorScheme, isTwelveMode) {
        (if (isTwelveMode) typography.caption2 else typography.caption1).copy(
            color = colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Normal,
        )
    }
    val selectedLabelStyle = remember(typography, colorScheme, isTwelveMode) {
        (if (isTwelveMode) typography.caption2 else typography.caption1).copy(
            color = colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
    }

    val measuredRegularLabels: List<TextLayoutResult> = remember(buckets, regularLabelStyle, isTwelveMode) {
        buckets.map { bucket ->
            val text = if (isTwelveMode) "${bucket.month}" else "${bucket.month}月"
            textMeasurer.measure(text = text, style = regularLabelStyle, maxLines = 1)
        }
    }
    val measuredSelectedLabels: List<TextLayoutResult> = remember(buckets, selectedLabelStyle) {
        buckets.map { bucket ->
            textMeasurer.measure(text = "${bucket.month}月", style = selectedLabelStyle, maxLines = 1)
        }
    }

    val barClipPath = remember { Path() }
    val dashEffect = remember(density) {
        val dash = with(density) { 4.dp.toPx() }
        val gap = with(density) { 4.dp.toPx() }
        PathEffect.dashPathEffect(floatArrayOf(dash, gap), 0f)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(chartHeight)
            .pointerInput(buckets.size, touchSlop) {
                fun slotForX(x: Float): Int {
                    val count = currentBuckets.size
                    if (count <= 0 || size.width <= 0) return -1
                    val slotW = size.width.toFloat() / count
                    return (x / slotW).toInt().coerceIn(0, count - 1)
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startPos = down.position
                    val downSlot = slotForX(startPos.x)
                    if (downSlot < 0) return@awaitEachGesture

                    var isScrubbing = false
                    var cancelledByVerticalScroll = false
                    var lastScrubSlot = currentSelectedIndex ?: -1

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) {
                            if (change != null && change.isConsumed && !isScrubbing) {
                                cancelledByVerticalScroll = true
                            }
                            break
                        }

                        val dx = change.position.x - startPos.x
                        val dy = change.position.y - startPos.y

                        if (!isScrubbing && !cancelledByVerticalScroll) {
                            if (abs(dx) > touchSlop && abs(dx) >= abs(dy)) {
                                isScrubbing = true
                                if (downSlot != lastScrubSlot) {
                                    lastScrubSlot = downSlot
                                    currentOnSelectIndex(downSlot)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            } else if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                                // 让位给外层 verticalScroll
                                cancelledByVerticalScroll = true
                            }
                        }

                        if (isScrubbing) {
                            change.consume()
                            val hoveredSlot = slotForX(change.position.x)
                            if (hoveredSlot >= 0 && hoveredSlot != lastScrubSlot) {
                                lastScrubSlot = hoveredSlot
                                currentOnSelectIndex(hoveredSlot)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }

                    if (!isScrubbing && !cancelledByVerticalScroll) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val next = if (downSlot == currentSelectedIndex) null else downSlot
                        currentOnSelectIndex(next)
                    }
                }
            },
    ) {
        val count = buckets.size
        if (count == 0 || size.width <= 0f || size.height <= 0f) return@Canvas

        val labelAreaHeight = 24.dp.toPx()
        val topPadding = 8.dp.toPx()
        val labelTopGap = 6.dp.toPx()
        val plotBottom = (size.height - labelAreaHeight).coerceAtLeast(topPadding + 8f)
        val plotHeight = (plotBottom - topPadding).coerceAtLeast(1f)

        val slotWidth = size.width / count
        val maxBarWidthPx = (if (isTwelveMode) 16.dp else 28.dp).toPx()
        val barWidth = (slotWidth * 0.66f).coerceAtMost(maxBarWidthPx).coerceAtLeast(4.dp.toPx())
        val topCornerPx = 6.dp.toPx().coerceAtMost(barWidth / 2f)
        val zeroTrackHeight = 3.dp.toPx()
        val minPositiveBarHeight = 4.dp.toPx()

        // 顶部峰值水平虚线
        drawLine(
            color = peakLineColor,
            start = Offset(0f, topPadding),
            end = Offset(size.width, topPadding),
            strokeWidth = 1.dp.toPx(),
            pathEffect = dashEffect,
        )

        val scaleDenom = animatedMaxMinor.coerceAtLeast(1f)

        buckets.forEachIndexed { index, bucket ->
            val slotLeft = index * slotWidth
            val slotCenterX = slotLeft + slotWidth / 2f
            val barLeft = slotCenterX - barWidth / 2f
            val isSelected = selectedIndex == index
            val alphaFactor = barAlphas.getOrElse(index) { 1f }
            val grow = barReveals.getOrNull(index)?.value?.coerceAtLeast(0f) ?: 1f

            if (isSelected) {
                val pillWidth = (barWidth + 10.dp.toPx()).coerceAtMost(slotWidth - 2.dp.toPx())
                drawRoundRect(
                    color = highlightPillColor,
                    topLeft = Offset(slotCenterX - pillWidth / 2f, topPadding - 4.dp.toPx()),
                    size = Size(pillWidth, plotHeight + 8.dp.toPx()),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                )
            }

            val purchaseVal = bucket.purchaseMinor.coerceAtLeast(0L).toFloat()
            val maintenanceVal = bucket.maintenanceMinor.coerceAtLeast(0L).toFloat()
            val subVal = bucket.subscriptionMonthlyMinor.coerceAtLeast(0L).toFloat() * subscriptionWeight
            val totalVal = purchaseVal + maintenanceVal + subVal

            if (totalVal <= 0.001f) {
                val radius = zeroTrackHeight / 2f
                drawRoundRect(
                    color = zeroTrackColor.copy(alpha = zeroTrackColor.alpha * alphaFactor),
                    topLeft = Offset(barLeft, plotBottom - zeroTrackHeight),
                    size = Size(barWidth, zeroTrackHeight),
                    cornerRadius = CornerRadius(radius, radius),
                )
            } else {
                val totalHeight = ((totalVal / scaleDenom) * plotHeight * grow)
                    .coerceIn(minPositiveBarHeight * grow.coerceAtMost(1f), plotHeight)
                val barTop = plotBottom - totalHeight
                val effectiveCorner = topCornerPx.coerceAtMost(totalHeight)

                barClipPath.reset()
                barClipPath.addRoundRect(
                    RoundRect(
                        rect = Rect(barLeft, barTop, barLeft + barWidth, plotBottom),
                        topLeft = CornerRadius(effectiveCorner, effectiveCorner),
                        topRight = CornerRadius(effectiveCorner, effectiveCorner),
                        bottomLeft = CornerRadius.Zero,
                        bottomRight = CornerRadius.Zero,
                    ),
                )

                val purchaseH = totalHeight * (purchaseVal / totalVal)
                val maintenanceH = totalHeight * (maintenanceVal / totalVal)
                val subH = (totalHeight - purchaseH - maintenanceH).coerceAtLeast(0f)

                clipPath(barClipPath) {
                    var cursorBottom = plotBottom
                    if (purchaseH > 0f) {
                        val topY = cursorBottom - purchaseH
                        drawRect(
                            color = purchaseColor.copy(alpha = purchaseColor.alpha * alphaFactor),
                            topLeft = Offset(barLeft, topY),
                            size = Size(barWidth, purchaseH + 0.5f),
                        )
                        cursorBottom = topY
                    }
                    if (maintenanceH > 0f) {
                        val topY = cursorBottom - maintenanceH
                        drawRect(
                            color = maintenanceColor.copy(alpha = maintenanceColor.alpha * alphaFactor),
                            topLeft = Offset(barLeft, topY),
                            size = Size(barWidth, maintenanceH + 0.5f),
                        )
                        cursorBottom = topY
                    }
                    if (subH > 0f) {
                        val topY = (cursorBottom - subH).coerceAtLeast(barTop)
                        drawRect(
                            color = subscriptionColor.copy(alpha = subscriptionColor.alpha * alphaFactor),
                            topLeft = Offset(barLeft, topY),
                            size = Size(barWidth, (cursorBottom - topY).coerceAtLeast(0f) + 0.5f),
                        )
                    }
                }
            }

            // 月份标签（预缓存测量，零重组）
            val labelLayout = if (isSelected) measuredSelectedLabels[index] else measuredRegularLabels[index]
            val textX = (slotCenterX - labelLayout.size.width / 2f)
                .coerceIn(0f, (size.width - labelLayout.size.width).coerceAtLeast(0f))
            val textY = plotBottom + labelTopGap
            drawText(
                textLayoutResult = labelLayout,
                topLeft = Offset(textX, textY),
            )
        }
    }
}

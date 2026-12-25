package com.thingory.feature.stats.charts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismText
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

@Immutable
data class DonutSlice(
    val key: Any,
    val label: String,
    val amountText: String,
    val shareFraction: Float,
    val color: Color,
)

private data class DonutArcGeometry(
    val key: Any,
    /** 相对 12 点钟方向顺时针起始角（0f..360f）。 */
    val relStartDeg: Float,
    /** 扇区扫角（度）。 */
    val sweepDeg: Float,
    val color: Color,
    val selectionProgress: Float,
    val alpha: Float,
)

private data class AnimatedDonutSlice(
    val slice: DonutSlice,
    val fraction: Float,
    val selectionProgress: Float,
    val alpha: Float,
)

/**
 * 带丝滑扫角展开与选中弹出动效的环形饼图（纯 Compose Canvas，Android + iOS 通用）。
 *
 * - 入场、切换时间范围或币种（[animationKey] 变化）时，弧度自 12 点钟方向顺时针平滑展开至 360°；
 * - 多扇区之间留精致 3° 间隙，单扇区 100% 时绘制完整闭环圆环；
 * - 极小长尾（如 < 3%）保留最小可读弧度，避免视觉消失；
 * - 支持 `atan2` 精准圆环命中（仅响应环带半径范围点击 + 触觉反馈），选中扇区沿中分角向外平滑弹出并微微加粗，
 *   其余未选中扇区透明度降至 `0.28f`；
 * - 环心信息区经 `AnimatedContent` 在总计与选中分类详情之间丝滑切换。
 */
@Composable
fun PrismDonutChart(
    slices: List<DonutSlice>,
    totalAmountText: String,
    selectedKey: Any?,
    onSelect: (Any?) -> Unit,
    modifier: Modifier = Modifier,
    animationKey: Any = Unit,
    chartSize: Dp = 216.dp,
    strokeWidth: Dp = 26.dp,
    selectedStrokeWidth: Dp = 31.dp,
    explodeOffset: Dp = 6.dp,
    gapDegrees: Float = 3f,
    minSliceDegrees: Float = 10f,
) {
    val activeSlices = remember(slices) {
        slices.filter { it.shareFraction > 0f }
    }
    val selectedSlice = remember(activeSlices, selectedKey) {
        selectedKey?.let { key -> activeSlices.firstOrNull { it.key == key } }
    }
    val effectiveSelectedKey = selectedSlice?.key

    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    val sweepProgress = remember { Animatable(0f) }
    LaunchedEffect(animationKey) {
        sweepProgress.snapTo(0f)
        sweepProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 650,
                easing = PrismMotion.EmphasizedDecelerate,
            ),
        )
    }

    val animatedSlices = activeSlices.map { slice ->
        key(slice.key) {
            val isSelected = effectiveSelectedKey == slice.key
            val animFraction by animateFloatAsState(
                targetValue = slice.shareFraction.coerceAtLeast(0f),
                animationSpec = PrismMotion.responsiveSpring(),
                label = "donutFraction_${slice.key}",
            )
            val selectionProgress by animateFloatAsState(
                targetValue = if (isSelected) 1f else 0f,
                animationSpec = PrismMotion.responsiveSpring(),
                label = "donutSelect_${slice.key}",
            )
            val animAlpha by animateFloatAsState(
                targetValue = if (effectiveSelectedKey == null || isSelected) 1f else 0.28f,
                animationSpec = PrismMotion.responsiveSpring(),
                label = "donutAlpha_${slice.key}",
            )
            AnimatedDonutSlice(
                slice = slice,
                fraction = animFraction,
                selectionProgress = selectionProgress,
                alpha = animAlpha,
            )
        }
    }

    val targetHitArcs = remember(activeSlices, gapDegrees, minSliceDegrees) {
        computeDonutArcs(
            slices = activeSlices.map { slice ->
                AnimatedDonutSlice(
                    slice = slice,
                    fraction = slice.shareFraction,
                    selectionProgress = 0f,
                    alpha = 1f,
                )
            },
            gapDegrees = gapDegrees,
            minSliceDegrees = minSliceDegrees,
        )
    }

    val currentHitArcs by rememberUpdatedState(targetHitArcs)
    val currentSelectedKey by rememberUpdatedState(effectiveSelectedKey)
    val currentOnSelect by rememberUpdatedState(onSelect)

    val baseStrokePx = with(density) { strokeWidth.toPx() }
    val selectedStrokePx = with(density) { selectedStrokeWidth.toPx() }
    val explodeOffsetPx = with(density) { explodeOffset.toPx() }
    val outerSafetyPx = with(density) { 2.dp.toPx() }
    val innerSlopPx = with(density) { 4.dp.toPx() }
    val outerSlopPx = with(density) { 6.dp.toPx() }

    val trackColor = colorScheme.surfaceContainerHighest.copy(
        alpha = if (colorScheme.isDark) 0.45f else 0.65f,
    )
    val centerMaxWidth = (chartSize - selectedStrokeWidth - explodeOffset * 2 - 22.dp)
        .coerceAtLeast(96.dp)

    Box(
        modifier = modifier.size(chartSize),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(activeSlices.size, gapDegrees, baseStrokePx, selectedStrokePx, explodeOffsetPx) {
                    detectTapGestures { tapOffset ->
                        val arcs = currentHitArcs
                        if (arcs.isEmpty()) return@detectTapGestures

                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val minDim = minOf(size.width, size.height).toFloat()
                        val ringRadius = (minDim / 2f - selectedStrokePx / 2f - explodeOffsetPx - outerSafetyPx)
                            .coerceAtLeast(1f)

                        val dx = tapOffset.x - cx
                        val dy = tapOffset.y - cy
                        val dist = hypot(dx, dy)

                        val innerHitRadius = (ringRadius - selectedStrokePx / 2f - innerSlopPx).coerceAtLeast(0f)
                        val outerHitRadius = ringRadius + selectedStrokePx / 2f + explodeOffsetPx + outerSlopPx
                        if (dist < innerHitRadius || dist > outerHitRadius) return@detectTapGestures

                        val rawDeg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                        val clockwiseFromTop = ((rawDeg + 90f) % 360f + 360f) % 360f

                        val hit = findHitArc(
                            arcs = arcs,
                            angleDeg = clockwiseFromTop,
                            gapDegrees = if (arcs.size > 1) gapDegrees else 0f,
                        ) ?: return@detectTapGestures

                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val next = if (hit.key == currentSelectedKey) null else hit.key
                        currentOnSelect(next)
                    }
                },
        ) {
            val minDim = size.minDimension
            if (minDim <= 0f) return@Canvas

            val cx = size.width / 2f
            val cy = size.height / 2f
            val ringRadius = (minDim / 2f - selectedStrokePx / 2f - explodeOffsetPx - outerSafetyPx)
                .coerceAtLeast(1f)
            val arcDiameter = ringRadius * 2f

            val reveal = sweepProgress.value.coerceIn(0f, 1f)
            val arcs = computeDonutArcs(
                slices = animatedSlices,
                gapDegrees = gapDegrees,
                minSliceDegrees = minSliceDegrees,
            )

            // 展开过程中绘制淡雅底轨，扫满后淡出避免选中扇区弹出时露出重影
            val trackAlpha = if (arcs.isEmpty()) 1f else (1f - reveal).coerceIn(0f, 1f)
            if (trackAlpha > 0.01f) {
                drawArc(
                    color = trackColor.copy(alpha = trackColor.alpha * trackAlpha),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(cx - ringRadius, cy - ringRadius),
                    size = Size(arcDiameter, arcDiameter),
                    style = Stroke(width = baseStrokePx, cap = StrokeCap.Butt),
                )
            }

            if (arcs.isEmpty() || reveal <= 0.001f) return@Canvas

            val maxVisibleAngle = 360f * reveal
            val allowExplode = arcs.size > 1

            arcs.forEach { arc ->
                if (maxVisibleAngle <= arc.relStartDeg) return@forEach
                val visibleSweep = (maxVisibleAngle - arc.relStartDeg).coerceAtMost(arc.sweepDeg)
                if (visibleSweep <= 0.05f) return@forEach

                val canvasStartAngle = -90f + arc.relStartDeg
                val strokePx = baseStrokePx + (selectedStrokePx - baseStrokePx) * arc.selectionProgress
                val shiftPx = if (allowExplode) explodeOffsetPx * arc.selectionProgress else 0f

                val midAngleRad = (canvasStartAngle + arc.sweepDeg / 2f) * (PI / 180.0)
                val offsetX = if (shiftPx > 0.01f) (cos(midAngleRad) * shiftPx).toFloat() else 0f
                val offsetY = if (shiftPx > 0.01f) (sin(midAngleRad) * shiftPx).toFloat() else 0f

                drawArc(
                    color = arc.color.copy(alpha = arc.color.alpha * arc.alpha),
                    startAngle = canvasStartAngle,
                    sweepAngle = visibleSweep,
                    useCenter = false,
                    topLeft = Offset(cx + offsetX - ringRadius, cy + offsetY - ringRadius),
                    size = Size(arcDiameter, arcDiameter),
                    style = Stroke(width = strokePx, cap = StrokeCap.Butt),
                )
            }
        }

        // 环心动态信息区
        AnimatedContent(
            targetState = selectedSlice,
            transitionSpec = {
                (fadeIn(tween(200, easing = PrismMotion.EaseOut)) +
                    scaleIn(initialScale = 0.92f, animationSpec = PrismMotion.responsiveSpring())) togetherWith
                    (fadeOut(tween(130, easing = PrismMotion.EaseIn)) +
                        scaleOut(targetScale = 0.95f, animationSpec = tween(130))) using
                    SizeTransform(clip = false)
            },
            label = "donutCenterReadout",
            modifier = Modifier.widthIn(max = centerMaxWidth),
        ) { focused ->
            if (focused == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    PrismText(
                        text = "总计",
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    PrismText(
                        text = totalAmountText,
                        style = typography.title2Emphasized.copy(textAlign = TextAlign.Center),
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(focused.color, CircleShape),
                        )
                        Spacer(Modifier.width(5.dp))
                        PrismText(
                            text = focused.label,
                            style = typography.footnoteEmphasized,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PrismText(
                        text = focused.amountText,
                        style = typography.title3Emphasized.copy(textAlign = TextAlign.Center),
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .clip(AppShape.Full)
                            .background(
                                focused.color.copy(alpha = if (colorScheme.isDark) 0.22f else 0.13f),
                                AppShape.Full,
                            )
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PrismText(
                            text = formatSharePercent(focused.shareFraction),
                            style = typography.caption1Emphasized,
                            color = focused.color,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private fun computeDonutArcs(
    slices: List<AnimatedDonutSlice>,
    gapDegrees: Float,
    minSliceDegrees: Float,
): List<DonutArcGeometry> {
    if (slices.isEmpty()) return emptyList()

    val sumFraction = slices.sumOf { it.fraction.coerceAtLeast(0f).toDouble() }.toFloat()
    if (sumFraction <= 0f) return emptyList()

    if (slices.size == 1) {
        val single = slices[0]
        return listOf(
            DonutArcGeometry(
                key = single.slice.key,
                relStartDeg = 0f,
                sweepDeg = 360f,
                color = single.slice.color,
                selectionProgress = single.selectionProgress,
                alpha = single.alpha,
            ),
        )
    }

    val effectiveGap = gapDegrees.coerceIn(0f, 360f / (slices.size * 2f))
    val totalGap = effectiveGap * slices.size
    val availableDeg = (360f - totalGap).coerceAtLeast(0f)
    if (availableDeg <= 0f) return emptyList()

    val effectiveMin = minSliceDegrees.coerceAtMost(availableDeg / slices.size)
    val rawSweeps = FloatArray(slices.size) { index ->
        (slices[index].fraction.coerceAtLeast(0f) / sumFraction) * availableDeg
    }

    var lockedDeg = 0f
    var flexibleDeg = 0f
    val isClamped = BooleanArray(slices.size)
    for (i in rawSweeps.indices) {
        if (rawSweeps[i] < effectiveMin) {
            isClamped[i] = true
            lockedDeg += effectiveMin
        } else {
            flexibleDeg += rawSweeps[i]
        }
    }

    val remainingDeg = (availableDeg - lockedDeg).coerceAtLeast(0f)
    val scale = if (flexibleDeg > 0f) remainingDeg / flexibleDeg else 0f

    val result = ArrayList<DonutArcGeometry>(slices.size)
    var cursor = effectiveGap / 2f
    for (i in slices.indices) {
        val sweep = if (isClamped[i]) effectiveMin else rawSweeps[i] * scale
        val item = slices[i]
        result.add(
            DonutArcGeometry(
                key = item.slice.key,
                relStartDeg = cursor,
                sweepDeg = sweep,
                color = item.slice.color,
                selectionProgress = item.selectionProgress,
                alpha = item.alpha,
            ),
        )
        cursor += sweep + effectiveGap
    }
    return result
}

private fun findHitArc(
    arcs: List<DonutArcGeometry>,
    angleDeg: Float,
    gapDegrees: Float,
): DonutArcGeometry? {
    if (arcs.isEmpty()) return null
    if (arcs.size == 1) return arcs[0]

    val halfGap = gapDegrees * 0.5f + 0.5f
    arcs.firstOrNull { arc ->
        angleDeg >= arc.relStartDeg - halfGap && angleDeg <= arc.relStartDeg + arc.sweepDeg + halfGap
    }?.let { return it }

    // 处理 12 点钟 0°/360° 交界处间隙命中
    if (angleDeg >= 360f - halfGap) return arcs.last()
    if (angleDeg <= halfGap) return arcs.first()
    return null
}

private fun formatSharePercent(fraction: Float): String {
    val tenths = (fraction.coerceIn(0f, 1f) * 1000f).roundToInt()
    val whole = tenths / 10
    val decimal = tenths % 10
    return if (decimal == 0) "$whole%" else "$whole.$decimal%"
}

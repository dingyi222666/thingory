package com.prismui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.unit.DpOffset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.prismui.glass.LensGlass
import com.prismui.glass.lensGlassSeen
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt

private const val SegmentedInsetDp = 4f
private const val SegmentedReachDp = 12f
private const val PressedLabelOpacity = 0.2f

private const val LiftK = 600f
private const val LiftC = 48f
private const val FollowK = 500f
private const val FollowC = 39f
private const val SlideK = 240.25f
private const val SlideC = 26.35f
private const val StretchK = 162f
private const val StretchC = 7.6f
private const val StretchGain = 1.2e-4f
private const val StretchArea = 1.07f

/**
 * Pure Kotlin 3-DOF spring-damper matching upstream `segmented_control.dart` (`4ms` substeps).
 * All linear coordinates are in dp and velocities in dp/s so physics match across display densities.
 */
internal class SegmentedSpringState(initialX: Float = 0f) {
    var x: Float = initialX
    var vx: Float = 0f
    var lift: Float = 0f
    var vlift: Float = 0f
    var stretch: Float = 1f
    var vstretch: Float = 0f

    // High-frequency gesture fields kept off Compose Snapshot state to avoid per-drag recompositions.
    var targetIndex: Int = 0
    var dragging: Boolean = false
    var fingerDp: Float = initialX

    fun rest(goal: Float, liftGoal: Float) {
        x = goal
        lift = liftGoal
        stretch = 1f
        vx = 0f
        vlift = 0f
        vstretch = 0f
    }

    fun liftGoalFor(goal: Float, dragging: Boolean, liftDistanceDp: Float): Float =
        if (dragging || abs(goal - x) > liftDistanceDp) 1f else 0f

    fun advance(
        dtSeconds: Float,
        goal: Float,
        dragging: Boolean,
        ratio: Float,
        liftDistanceDp: Float,
    ) {
        if (dtSeconds <= 0f) return
        val steps = ceil(dtSeconds / 0.004f).toInt().coerceAtLeast(1)
        val h = dtSeconds / steps
        val k = if (dragging) FollowK else SlideK
        val c = if (dragging) FollowC else SlideC
        for (i in 0 until steps) {
            val liftGoal = liftGoalFor(goal, dragging, liftDistanceDp)
            vx += (k * (goal - x) - c * vx) * h
            x += vx * h
            vlift += (LiftK * (liftGoal - lift) - LiftC * vlift) * h
            lift += vlift * h
            val targetStretch = 1f + StretchGain * abs(vx) / ratio
            vstretch += (StretchK * (targetStretch - stretch) - StretchC * vstretch) * h
            stretch += vstretch * h
        }
    }

    fun isSettled(goal: Float, dragging: Boolean, liftDistanceDp: Float): Boolean {
        val liftGoal = liftGoalFor(goal, dragging, liftDistanceDp)
        return abs(goal - x) < 0.01f &&
            abs(vx) < 0.05f &&
            abs(liftGoal - lift) < 0.002f &&
            abs(vlift) < 0.01f &&
            abs(stretch - 1f) < 0.003f &&
            abs(vstretch) < 0.03f
    }

    fun lensRectDp(
        segmentWidthDp: Float,
        controlHeightDp: Float,
        thumbHeightDp: Float,
        ratio: Float,
    ): Rect {
        val clampedStretch = stretch.coerceIn(0.7f, 1.6f)
        val clampedLift = lift.coerceIn(0f, 1f)
        val liftX = 12f * ratio
        val liftY = 8f * ratio
        val width = (segmentWidthDp + 2f * liftX * clampedLift) * clampedStretch
        val height = (thumbHeightDp + 2f * liftY * clampedLift) / clampedStretch.toDouble().pow(StretchArea.toDouble()).toFloat()
        val halfW = width / 2f
        val halfH = height / 2f
        val cy = controlHeightDp / 2f
        return Rect(x - halfW, cy - halfH, x + halfW, cy + halfH)
    }
}

@Composable
fun <T> PrismSegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
) {
    if (options.isEmpty()) return

    val colorScheme = PrismTheme.colorScheme
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val rtl = layoutDirection == LayoutDirection.Rtl
    val glassEnabled = PrismTheme.liquidGlassEnabled

    val count = options.size
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    val heightDp = height.value
    val thumbHeightDp = (heightDp - 2f * SegmentedInsetDp).coerceAtLeast(16f)
    val ratio = (thumbHeightDp / 28f).coerceAtLeast(0.5f)
    val liftDistanceDp = 25f * ratio

    var widthDp by remember { mutableFloatStateOf(0f) }

    fun segmentWidthOf(wDp: Float): Float =
        ((wDp - 2f * SegmentedInsetDp).coerceAtLeast(1f)) / count

    fun centerOf(index: Int, wDp: Float = widthDp): Float {
        val segW = segmentWidthOf(wDp)
        val c = SegmentedInsetDp + (index + 0.5f) * segW
        return if (rtl) wDp - c else c
    }

    fun indexAt(xDp: Float, wDp: Float = widthDp): Int {
        val segW = segmentWidthOf(wDp)
        val from = if (rtl) wDp - xDp else xDp
        return ((from - SegmentedInsetDp) / segW).toInt().coerceIn(0, count - 1)
    }

    val segmentWidthDp = segmentWidthOf(widthDp)
    val leftmostDp = centerOf(if (rtl) count - 1 else 0)
    val rightmostDp = centerOf(if (rtl) 0 else count - 1)

    val currentOptions by rememberUpdatedState(options)
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)

    val springState = remember { SegmentedSpringState().also { it.targetIndex = selectedIndex } }
    var initializedWidth by remember { mutableStateOf(false) }
    var pressedSegmentIndex by remember { mutableIntStateOf(-1) }
    val frameTick = remember { mutableIntStateOf(0) }
    val liftState = remember { mutableFloatStateOf(0f) }
    val wakeChannel = remember { Channel<Unit>(Channel.CONFLATED) }

    fun wake() {
        if (initializedWidth) {
            wakeChannel.trySend(Unit)
        }
    }

    LaunchedEffect(selectedIndex) {
        if (!springState.dragging && selectedIndex != springState.targetIndex) {
            springState.targetIndex = selectedIndex
            if (initializedWidth) {
                wake()
            }
        }
    }

    LaunchedEffect(count, rtl) {
        val w = widthDp
        if (initializedWidth && w > 0f && !springState.dragging) {
            val goal = centerOf(springState.targetIndex.coerceIn(0, count - 1), w)
            springState.rest(goal = goal, liftGoal = 0f)
            if (liftState.floatValue != 0f) {
                liftState.floatValue = 0f
            }
            frameTick.intValue++
        }
    }

    LaunchedEffect(glassEnabled, count, rtl, height) {
        while (true) {
            wakeChannel.receive()
            if (!initializedWidth || widthDp <= 0f) continue
            var lastNanos = 0L
            while (true) {
                val settled = withFrameNanos { frameNanos ->
                    val dt = if (lastNanos == 0L) {
                        0.016f
                    } else {
                        ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    }
                    lastNanos = frameNanos
                    val goal = if (springState.dragging) {
                        springState.fingerDp
                    } else {
                        centerOf(springState.targetIndex.coerceIn(0, count - 1))
                    }
                    springState.advance(
                        dtSeconds = dt,
                        goal = goal,
                        dragging = springState.dragging,
                        ratio = ratio,
                        liftDistanceDp = liftDistanceDp,
                    )
                    val done = !springState.dragging &&
                        springState.isSettled(goal, dragging = false, liftDistanceDp = liftDistanceDp)
                    if (done) {
                        springState.rest(goal = goal, liftGoal = 0f)
                    }
                    val seenLift = if (glassEnabled && !done) lensGlassSeen(springState.lift) else 0f
                    val quantizedLift = when {
                        seenLift <= 0.005f -> 0f
                        seenLift >= 0.985f -> 1f
                        else -> (seenLift * 32f).roundToInt() / 32f
                    }
                    if (quantizedLift != liftState.floatValue) {
                        liftState.floatValue = quantizedLift
                    }
                    frameTick.intValue++
                    done
                }
                if (settled) {
                    if (liftState.floatValue != 0f) {
                        liftState.floatValue = 0f
                    }
                    break
                }
            }
        }
    }

    val lensReady = initializedWidth && widthDp > 0f
    fun currentLens(): Rect {
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick.intValue
        return springState.lensRectDp(segmentWidthDp, heightDp, thumbHeightDp, ratio)
    }

    val trackBg = PrismTheme.raisedSurfaceLevel.colorOf(colorScheme)
    val regularStyle = PrismTheme.typography.subheadline.copy(color = colorScheme.onSurfaceVariant)
    val chosenStyle = regularStyle.copy(fontWeight = FontWeight.Medium)
    val lensInk = ColorProducer {
        val glassLift = if (glassEnabled) liftState.floatValue else 0f
        lerp(colorScheme.onPrimary, colorScheme.onSurface, glassLift)
    }
    val outsidePath = remember { Path() }
    val insidePath = remember { Path() }
    val lensLayer: GraphicsLayerScope.() -> Unit = remember(widthDp, count, height, ratio) {
        {
            val rect = currentLens()
            translationX = (rect.center.x - SegmentedInsetDp - segmentWidthDp / 2f) * density.density
            translationY = (rect.center.y - heightDp / 2f) * density.density
            scaleX = rect.width / segmentWidthDp
            scaleY = rect.height / thumbHeightDp
        }
    }
    val trackBackdrop = rememberLayerBackdrop()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .onSizeChanged { size ->
                val newWidthDp = with(density) { size.width.toDp().value }
                if (newWidthDp > 0f && (!initializedWidth || newWidthDp != widthDp)) {
                    val restingX = centerOf(springState.targetIndex.coerceIn(0, count - 1), newWidthDp)
                    widthDp = newWidthDp
                    if (!initializedWidth || !springState.dragging) {
                        springState.rest(goal = restingX, liftGoal = 0f)
                        initializedWidth = true
                    }
                    frameTick.intValue++
                }
            }
            .pointerInput(count, widthDp, rtl) {
                if (widthDp <= 0f) return@pointerInput
                val pxPerDp = density.density
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downXDp = down.position.x / pxPerDp
                    val currentLens = springState.lensRectDp(segmentWidthDp, heightDp, thumbHeightDp, ratio)
                    val grabbedThumb = abs(downXDp - springState.x) <= currentLens.width / 2f

                    if (grabbedThumb) {
                        down.consume()
                        val grabOffset = downXDp - springState.x
                        springState.dragging = true
                        springState.fingerDp = springState.x
                        wake()

                        var moved = false
                        val completed = horizontalDrag(down.id) { change ->
                            val delta = change.positionChange()
                            if (abs(delta.x) > 0.5f) moved = true
                            val posDp = change.position.x / pxPerDp
                            springState.fingerDp = (posDp - grabOffset).coerceIn(
                                leftmostDp - SegmentedReachDp,
                                rightmostDp + SegmentedReachDp,
                            )
                            change.consume()
                            wake()
                        }

                        springState.dragging = false
                        val chosenIdx = if (completed && moved) indexAt(springState.fingerDp) else springState.targetIndex
                        springState.targetIndex = chosenIdx
                        wake()
                        val option = currentOptions[chosenIdx]
                        if (option != currentSelected) {
                            currentOnSelect(option)
                        }
                    } else {
                        val tappedIdx = indexAt(downXDp)
                        if (tappedIdx != springState.targetIndex) {
                            pressedSegmentIndex = tappedIdx
                        }
                        var canceled = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                break
                            }
                            val currDp = change.position.x / pxPerDp
                            if (abs(currDp - downXDp) > 24f || abs(change.position.y - down.position.y) > 24f * pxPerDp) {
                                canceled = true
                                pressedSegmentIndex = -1
                            }
                        }
                        pressedSegmentIndex = -1
                        if (!canceled) {
                            springState.targetIndex = tappedIdx
                            wake()
                            val option = currentOptions[tappedIdx]
                            if (option != currentSelected) {
                                currentOnSelect(option)
                            }
                        }
                    }
                }
            },
    ) {
        // 1. Static track pill recorded ONCE into trackBackdrop (zero per-frame re-records).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (glassEnabled) Modifier.layerBackdrop(trackBackdrop) else Modifier)
                .background(trackBg, AppShape.Full)
                .then(
                    if (colorScheme.isDark) {
                        Modifier.border(0.5.dp, colorScheme.outlineVariant.copy(alpha = 0.45f), AppShape.Full)
                    } else {
                        Modifier
                    },
                ),
        )

        // 2. Unselected labels clipped outside the lens (kept outside trackBackdrop).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    if (lensReady) {
                        val lensDp = currentLens()
                        val lensPx = Rect(
                            left = lensDp.left.dp.toPx(),
                            top = lensDp.top.dp.toPx(),
                            right = lensDp.right.dp.toPx(),
                            bottom = lensDp.bottom.dp.toPx(),
                        )
                        val r = lensPx.height / 2f
                        outsidePath.reset()
                        outsidePath.addRoundRect(RoundRect(lensPx, CornerRadius(r, r)))
                        clipPath(outsidePath, clipOp = ClipOp.Difference) {
                            this@drawWithContent.drawContent()
                        }
                    } else {
                        drawContent()
                    }
                }
                .padding(SegmentedInsetDp.dp),
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                options.forEachIndexed { index, item ->
                    SegmentLabel(
                        text = label(item),
                        style = regularStyle,
                        dimmed = pressedSegmentIndex == index && index != selectedIndex,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }

        // 3. Moving & lifting LensGlass thumb (permanently mounted; dispersion=0 matches upstream).
        if (lensReady) {
            LensGlass(
                liftProvider = { liftState.floatValue },
                glassActive = true,
                fill = colorScheme.primary,
                shape = AppShape.Full,
                shadowElevation = (3f * ratio).dp,
                shadowAlpha = if (colorScheme.isDark) 0.18f else 0.08f,
                shadowOffset = DpOffset(0.dp, (7f * ratio).dp),
                backdrop = trackBackdrop,
                layerBlock = lensLayer,
                chromaticAberration = false,
                modifier = Modifier
                    .absoluteOffset(x = SegmentedInsetDp.dp, y = SegmentedInsetDp.dp)
                    .size(width = segmentWidthDp.dp, height = thumbHeightDp.dp),
            )
        }

        // 4. Selected/inside-lens labels clipped INSIDE the moving lens (_LensLabels)
        if (lensReady) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        val lensDp = currentLens()
                        val lensPx = Rect(
                            left = lensDp.left.dp.toPx(),
                            top = lensDp.top.dp.toPx(),
                            right = lensDp.right.dp.toPx(),
                            bottom = lensDp.bottom.dp.toPx(),
                        )
                        val r = lensPx.height / 2f
                        insidePath.reset()
                        insidePath.addRoundRect(RoundRect(lensPx, CornerRadius(r, r)))
                        clipPath(insidePath, clipOp = ClipOp.Intersect) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    .padding(SegmentedInsetDp.dp),
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    options.forEach { item ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                text = label(item),
                                style = chosenStyle,
                                color = lensInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentLabel(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    dimmed: Boolean,
    modifier: Modifier = Modifier,
) {
    val opacity = remember { Animatable(1f) }
    val dimSpec = remember { PrismMotion.springFromStiffnessAndDamping<Float>(stiffness = 169f, damping = 26f) }

    LaunchedEffect(dimmed) {
        opacity.animateTo(
            targetValue = if (dimmed) PressedLabelOpacity else 1f,
            animationSpec = dimSpec,
        )
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        PrismText(
            text = text,
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer { alpha = opacity.value.coerceIn(0f, 1f) },
        )
    }
}

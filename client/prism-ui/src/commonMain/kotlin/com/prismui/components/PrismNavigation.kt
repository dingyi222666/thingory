package com.prismui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.prismui.glass.LensGlass
import com.prismui.glass.LiquidGlass
import com.prismui.glass.LiquidGlassStyle
import com.prismui.glass.LocalLiquidGlassBackdrop
import com.prismui.glass.lensGlassSeen
import com.prismui.hct.Hct
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMetrics
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.SurfaceScope
import kotlinx.coroutines.channels.Channel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tanh

data class NavigationDockItem(
    val id: String,
    val label: String,
    val glyph: Glyph,
)

private const val DockInnerPadDp = 4f
private const val DockHeightDp = 62f
private const val DockLiftGrowPerSideDp = 8f
private const val DockOverdragFraction = 0.35f
private const val DockPullLimitDp = DockHeightDp * 7f / 32f
private const val DockLensMagnify = 0.16f
private const val DockMaxGrowthDp = 16f

private val TravelOmega = (2.0 * PI / 0.40).toFloat()
private val TravelK = TravelOmega * TravelOmega
private val TravelC = 2f * (1f - 0.15f) * TravelOmega

private const val FollowK = 1024f
private val FollowC = 2f * 0.9f * sqrt(FollowK)

private val LiftOmega = (2.0 * PI / 0.25).toFloat()
private val LiftK = LiftOmega * LiftOmega
private val LiftC = 2f * LiftOmega

private const val JellyK = 100f
private val JellyC = 2f * 0.4f * sqrt(JellyK)

private const val PressK = 311f
private val PressC = 2f * 0.593f * sqrt(PressK)

private val TrackOmega = (2.0 * PI / 0.12).toFloat()
private val TrackK = TrackOmega * TrackOmega
private val TrackC = 2f * TrackOmega

/**
 * Coupled spring simulator matching upstream `navigation_dock.dart`:
 * `_lens` (travel/follow), `_lift`, `_jelly`, `_swell`, and rubber-band `_stretch`.
 */
internal class DockSpringState(initialIndex: Float = 0f) {
    var lens: Float = initialIndex
    var vlens: Float = 0f
    var lift: Float = 0f
    var vlift: Float = 0f
    var jelly: Float = 0f
    var vjelly: Float = 0f
    var swell: Float = 0f
    var vswell: Float = 0f
    var stretch: Float = 0f
    var vstretch: Float = 0f
    var pendingLiftRelease: Boolean = false
    var pendingSwellRelease: Boolean = false

    // High-frequency gesture & touch-glow fields kept off Compose Snapshot state
    // so dragging across tabs causes zero recompositions.
    var targetIndex: Int = initialIndex.roundToInt()
    var dragging: Boolean = false
    var pressed: Boolean = false
    var fingerSlot: Float = initialIndex
    var stretchGoal: Float = 0f
    var touchOrigin: Offset? = null
    var glow: Float = 0f
    var glowSpread: Float = 1f

    fun advanceGlow(dtSeconds: Float) {
        if (dtSeconds <= 0f) return
        if (pressed) {
            glow = (glow + dtSeconds / 0.10f).coerceAtMost(1f)
            glowSpread = (glowSpread - dtSeconds / 0.10f).coerceAtLeast(0f)
        } else {
            glow = (glow - dtSeconds / 0.45f).coerceAtLeast(0f)
            glowSpread = (glowSpread + dtSeconds / 0.45f).coerceAtMost(1f)
        }
    }

    fun isGlowSettled(): Boolean = !pressed && glow <= 0.002f

    fun rest(targetIndex: Float) {
        lens = targetIndex
        vlens = 0f
        lift = 0f
        vlift = 0f
        jelly = 0f
        vjelly = 0f
        swell = 0f
        vswell = 0f
        stretch = 0f
        vstretch = 0f
        pendingLiftRelease = false
        pendingSwellRelease = false
    }

    fun advance(
        dtSeconds: Float,
        lensGoal: Float,
        dragging: Boolean,
        pressed: Boolean,
        stretchGoal: Float,
    ) {
        if (dtSeconds <= 0f) return
        val steps = ceil(dtSeconds / 0.004f).toInt().coerceAtLeast(1)
        val h = dtSeconds / steps
        val lensK = if (dragging) FollowK else TravelK
        val lensC = if (dragging) FollowC else TravelC
        val stretchK = if (dragging) TrackK else PressK
        val stretchC = if (dragging) TrackC else PressC

        for (i in 0 until steps) {
            val prevV = vlens
            val accel = lensK * (lensGoal - lens) - lensC * vlens
            vlens += accel * h
            lens += vlens * h

            if (pendingLiftRelease && !dragging && !pressed && lift >= 0.975f && abs(lensGoal - lens) <= 0.04f) {
                pendingLiftRelease = false
            }
            val liftGoal = if (pressed || dragging || pendingLiftRelease) 1f else 0f
            vlift += (LiftK * (liftGoal - lift) - LiftC * vlift) * h
            lift += vlift * h

            val speed = abs(vlens)
            val braking = if (prevV != 0f) (-accel * sign(prevV)).coerceAtLeast(0f) else 0f
            val jellyGoal = (0.20f * tanh((speed / 3f).toDouble()) - 0.15f * tanh((braking / 25f).toDouble())).toFloat()
            vjelly += (JellyK * (jellyGoal - jelly) - JellyC * vjelly) * h
            jelly += vjelly * h

            if (pendingSwellRelease && !pressed && swell >= 0.975f) {
                pendingSwellRelease = false
            }
            val swellGoal = if (pressed || pendingSwellRelease) 1f else 0f
            vswell += (PressK * (swellGoal - swell) - PressC * vswell) * h
            swell += vswell * h

            vstretch += (stretchK * (stretchGoal - stretch) - stretchC * vstretch) * h
            stretch += vstretch * h
        }
    }

    fun isSettled(lensGoal: Float, dragging: Boolean, pressed: Boolean): Boolean {
        if (dragging || pressed || pendingLiftRelease || pendingSwellRelease) return false
        return abs(lensGoal - lens) < 0.002f &&
            abs(vlens) < 0.01f &&
            abs(lift) < 0.002f &&
            abs(vlift) < 0.01f &&
            abs(jelly) < 0.002f &&
            abs(vjelly) < 0.01f &&
            abs(swell) < 0.002f &&
            abs(vswell) < 0.01f &&
            abs(stretch) < 0.002f &&
            abs(vstretch) < 0.01f
    }

    fun lensRectDp(barWidthDp: Float, count: Int, rtl: Boolean): Rect {
        val innerW = (barWidthDp - DockInnerPadDp * 2f).coerceAtLeast(1f)
        val slotW = innerW / count.coerceAtLeast(1)
        val slotH = DockHeightDp - DockInnerPadDp * 2f
        val clampedLift = lift.coerceIn(0f, 1.15f)
        val clampedJelly = jelly.coerceIn(-0.22f, 0.30f)

        val width = (slotW + DockLiftGrowPerSideDp * 2f * clampedLift) * (1f + clampedJelly)
        val height = (slotH + DockLiftGrowPerSideDp * 2f * clampedLift) * (1f - clampedJelly * 1.4f).coerceAtLeast(0.60f)

        val logicalCenter = DockInnerPadDp + (lens + 0.5f) * slotW
        val centerX = if (rtl) barWidthDp - logicalCenter else logicalCenter
        val centerY = DockHeightDp / 2f
        return Rect(
            left = centerX - width / 2f,
            top = centerY - height / 2f,
            right = centerX + width / 2f,
            bottom = centerY + height / 2f,
        )
    }

    companion object {
        fun projectFlingIndex(
            currentLens: Float,
            velocitySlotsPerSec: Float,
            count: Int,
        ): Int {
            val base = currentLens.roundToInt().coerceIn(0, count - 1)
            val projected = (currentLens + velocitySlotsPerSec * 0.10f).roundToInt()
            return projected.coerceIn(max(0, base - 1), min(count - 1, base + 1))
        }
    }
}

private val FloatingHeaderOverhang = 16.dp
private const val FloatingHeaderFadeSteps = 8
private const val FloatingHeaderAlpha = 0.90f

/**
 * Matches upstream `FloatingHeader._scrimOf` (`sheet_header.dart` + `scaffold.dart`):
 * stays at `0.90` alpha over the status bar (`0..fadeStartFraction`), then smoothly
 * eases out over 8 `EaseInOut` steps across the toolbar and `16.dp` overhang.
 */
private fun floatingHeaderBrush(
    color: Color,
    fadeStartFraction: Float,
): Brush {
    val start = fadeStartFraction.coerceIn(0f, 0.75f)
    val stops = buildList(FloatingHeaderFadeSteps + 2) {
        if (start > 0f) {
            add(0f to color.copy(alpha = FloatingHeaderAlpha))
        }
        for (i in 0..FloatingHeaderFadeSteps) {
            val t = i.toFloat() / FloatingHeaderFadeSteps
            val position = start + (1f - start) * t
            val alpha = FloatingHeaderAlpha * (1f - PrismMotion.EaseInOut.transform(t))
            add(position to color.copy(alpha = alpha))
        }
    }.toTypedArray()
    return Brush.verticalGradient(colorStops = stops)
}

@Composable
fun PrismTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    largeTitle: Boolean = false,
    useGlassControls: Boolean = PrismTheme.liquidGlassEnabled,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val titleStyle = if (largeTitle || onBack == null) {
        typography.pageTitle
    } else {
        typography.headline
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(PrismMetrics.PageToolbarHeight)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            PrismTonalButton(
                onClick = onBack,
                useGlass = useGlassControls,
                size = TonalButtonSize.Bar,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(TonalButtonSize.Bar.height),
            ) {
                GlyphIcon(glyph = Glyphs.ArrowBack, size = 24.dp, contentDescription = "返回")
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            PrismText(
                text = title,
                style = titleStyle,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                PrismText(
                    text = subtitle,
                    style = typography.caption1,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = actions,
        )
    }
}

@Composable
fun PrismSearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索",
    onSearch: (() -> Unit)? = null,
    useGlassControls: Boolean = PrismTheme.liquidGlassEnabled,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(PrismMetrics.PageToolbarHeight)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PrismSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = placeholder,
            onSearch = onSearch,
            useGlass = useGlassControls,
            modifier = Modifier.weight(1f),
        )
        PrismTonalButton(
            onClick = onClose,
            useGlass = useGlassControls,
            size = TonalButtonSize.Bar,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(TonalButtonSize.Bar.height),
        ) {
            GlyphIcon(glyph = Glyphs.Close, size = 22.dp, contentDescription = "关闭搜索")
        }
    }
}

@Composable
fun PrismNavigationDock(
    items: List<NavigationDockItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    if (items.isEmpty()) return

    val colorScheme = PrismTheme.colorScheme
    val glassEnabled = PrismTheme.liquidGlassEnabled
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val count = items.size
    val safeIndex = selectedIndex.coerceIn(0, count - 1)
    val currentSafeIndex by rememberUpdatedState(safeIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)

    val springState = remember { DockSpringState(safeIndex.toFloat()) }
    var barWidthDp by remember { mutableFloatStateOf(0f) }
    val frameTick = remember { mutableIntStateOf(0) }
    val liftState = remember { mutableFloatStateOf(0f) }
    val wakeChannel = remember { Channel<Unit>(Channel.CONFLATED) }

    fun wake() {
        wakeChannel.trySend(Unit)
    }

    LaunchedEffect(safeIndex) {
        if (!springState.dragging && !springState.pressed && safeIndex != springState.targetIndex) {
            springState.targetIndex = safeIndex
            springState.pendingLiftRelease = true
            wake()
        }
    }

    LaunchedEffect(glassEnabled) {
        while (true) {
            wakeChannel.receive()
            var lastNanos = 0L
            while (true) {
                val done = withFrameNanos { frameNanos ->
                    val dt = if (lastNanos == 0L) {
                        0.016f
                    } else {
                        ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    }
                    lastNanos = frameNanos
                    val goal = if (springState.dragging) springState.fingerSlot else springState.targetIndex.toFloat()
                    springState.advance(
                        dtSeconds = dt,
                        lensGoal = goal,
                        dragging = springState.dragging,
                        pressed = springState.pressed,
                        stretchGoal = if (springState.dragging) springState.stretchGoal else 0f,
                    )
                    val physicsSettled = springState.isSettled(
                        lensGoal = goal,
                        dragging = springState.dragging,
                        pressed = springState.pressed,
                    )
                    if (physicsSettled) {
                        springState.rest(springState.targetIndex.toFloat())
                    }
                    springState.advanceGlow(dt)
                    val seenLift = if (glassEnabled && !physicsSettled) lensGlassSeen(springState.lift) else 0f
                    val quantizedLift = when {
                        seenLift <= 0.005f -> 0f
                        seenLift >= 0.985f -> 1f
                        else -> (seenLift * 32f).roundToInt() / 32f
                    }
                    if (quantizedLift != liftState.floatValue) {
                        liftState.floatValue = quantizedLift
                    }
                    frameTick.intValue++
                    physicsSettled && springState.isGlowSettled()
                }
                if (done) {
                    if (liftState.floatValue != 0f) {
                        liftState.floatValue = 0f
                    }
                    break
                }
            }
        }
    }

    val growth = min(0.25f, DockMaxGrowthDp / max(barWidthDp, DockHeightDp))
    val pillStyle = remember(colorScheme) { LiquidGlassStyle.pill(colorScheme) }
    val restingLensFill = remember(colorScheme, glassEnabled) {
        if (!glassEnabled) {
            SurfaceLevel.floatingOf(colorScheme).next.colorOf(colorScheme)
        } else {
            val tone = if (colorScheme.isDark) 4.0 else 90.0
            val secondary = Hct.fromInt(colorScheme.secondary.toArgb())
            Color(Hct.from(secondary.hue, secondary.chroma, tone).toInt()).copy(alpha = 0.85f)
        }
    }
    val barMaxWidth = if (count >= 5) 398.dp else (count * 86 + 16).dp
    val dockBackdrop = rememberLayerBackdrop()
    val outsideLensPath = remember { Path() }
    val insideLensPath = remember { Path() }

    val slotWidthDp = ((barWidthDp - DockInnerPadDp * 2f).coerceAtLeast(1f)) / count
    val slotHeightDp = DockHeightDp - DockInnerPadDp * 2f
    val lensLayerBlock: GraphicsLayerScope.() -> Unit = remember(barWidthDp, count, rtl, density) {
        {
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick.intValue
            val rect = springState.lensRectDp(barWidthDp = barWidthDp, count = count, rtl = rtl)
            val restCenterX = DockInnerPadDp + slotWidthDp / 2f
            val restCenterY = DockHeightDp / 2f
            translationX = (rect.center.x - restCenterX) * density.density
            translationY = (rect.center.y - restCenterY) * density.density
            scaleX = (rect.width / slotWidthDp).coerceAtLeast(0.1f)
            scaleY = (rect.height / slotHeightDp).coerceAtLeast(0.1f)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 21.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = barMaxWidth)
                    .fillMaxWidth()
                    .height(PrismMetrics.FloatingBarHeight)
                    .onSizeChanged { size ->
                        val wDp = with(density) { size.width.toDp().value }
                        if (wDp > 0f && wDp != barWidthDp) {
                            barWidthDp = wDp
                            frameTick.intValue++
                        }
                    }
                    .pointerInput(count, barWidthDp, rtl) {
                        if (barWidthDp <= 0f) return@pointerInput
                        val pxPerDp = density.density
                        val innerWPx = ((barWidthDp - DockInnerPadDp * 2f) * pxPerDp).coerceAtLeast(1f)
                        val slotWPx = innerWPx / count
                        val padPx = DockInnerPadDp * pxPerDp

                        fun slotFromX(xPx: Float): Float {
                            val localX = if (rtl) (barWidthDp * pxPerDp) - xPx else xPx
                            return (localX - padPx) / slotWPx - 0.5f
                        }

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            springState.touchOrigin = down.position
                            val downSlot = slotFromX(down.position.x)
                            val downIndex = downSlot.roundToInt().coerceIn(0, count - 1)
                            springState.pressed = true
                            springState.pendingSwellRelease = false
                            springState.pendingLiftRelease = false
                            springState.targetIndex = downIndex
                            wake()

                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            var hasDragged = false
                            var lastHapticSlot = downIndex
                            val startX = down.position.x
                            var canceled = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    canceled = true
                                    break
                                }
                                if (!change.pressed) {
                                    break
                                }
                                springState.touchOrigin = change.position
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val movedPx = abs(change.position.x - startX)
                                if (!hasDragged && movedPx > 6f * pxPerDp) {
                                    hasDragged = true
                                    springState.dragging = true
                                    springState.pendingLiftRelease = false
                                }
                                if (hasDragged) {
                                    val rawSlot = slotFromX(change.position.x)
                                    val maxSlot = (count - 1).toFloat()
                                    val clamped = when {
                                        rawSlot < 0f -> -PrismMotion.rubberBand(-rawSlot, DockOverdragFraction)
                                        rawSlot > maxSlot -> maxSlot + PrismMotion.rubberBand(rawSlot - maxSlot, DockOverdragFraction)
                                        else -> rawSlot
                                    }
                                    springState.fingerSlot = clamped
                                    val overshot = when {
                                        rawSlot < 0f -> -PrismMotion.rubberBand(-rawSlot, 1f)
                                        rawSlot > maxSlot -> PrismMotion.rubberBand(rawSlot - maxSlot, 1f)
                                        else -> 0f
                                    }
                                    springState.stretchGoal = overshot * (if (rtl) -1f else 1f)
                                    val hoveredSlot = rawSlot.roundToInt().coerceIn(0, count - 1)
                                    if (hoveredSlot != lastHapticSlot) {
                                        lastHapticSlot = hoveredSlot
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    change.consume()
                                    wake()
                                }
                            }

                            springState.pressed = false
                            if (springState.swell < 0.975f) {
                                springState.pendingSwellRelease = true
                            }

                            if (hasDragged) {
                                springState.dragging = false
                                springState.stretchGoal = 0f
                                val rawVelPx = velocityTracker.calculateVelocity().x
                                val velSlotsPerSec = (if (rtl) -rawVelPx else rawVelPx) / slotWPx
                                val chosen = DockSpringState.projectFlingIndex(
                                    currentLens = springState.fingerSlot.coerceIn(0f, (count - 1).toFloat()),
                                    velocitySlotsPerSec = velSlotsPerSec,
                                    count = count,
                                )
                                springState.targetIndex = chosen
                                springState.pendingLiftRelease = true
                                wake()
                                if (chosen != currentSafeIndex) {
                                    currentOnSelect(chosen)
                                }
                            } else if (canceled) {
                                springState.targetIndex = currentSafeIndex
                                springState.pendingLiftRelease = true
                                wake()
                            } else {
                                springState.targetIndex = downIndex
                                springState.pendingLiftRelease = true
                                if (downIndex != currentSafeIndex) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnSelect(downIndex)
                                }
                                wake()
                            }
                        }
                    }
                    .graphicsLayer {
                        @Suppress("UNUSED_VARIABLE")
                        val tick = frameTick.intValue
                        val barScale = 1f + growth * springState.swell
                        val pullDp = springState.stretch * DockPullLimitDp
                        val overdragScaleX = if (barWidthDp > 0f) {
                            1f + (abs(pullDp) / barWidthDp) * 0.5f
                        } else {
                            1f
                        }
                        scaleX = barScale * overdragScaleX
                        scaleY = barScale
                        translationX = pullDp * density.density
                    },
            ) {
                // 1. Static pill surface recorded ONCE into dockBackdrop (zero per-frame re-records).
                // Matches upstream navigation_dock.dart: LensGlass bends only the bar surface.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (glassEnabled) Modifier.layerBackdrop(dockBackdrop) else Modifier),
                ) {
                    LiquidGlass(
                        style = pillStyle,
                        shape = AppShape.Full,
                        shadowElevation = 10.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // 2. Lightweight press glow drawn outside dockBackdrop so it never invalidates backdrop cache.
                if (glassEnabled) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(AppShape.Full)
                            .drawBehind {
                                @Suppress("UNUSED_VARIABLE")
                                val tick = frameTick.intValue
                                val g = springState.glow
                                if (g > 0.005f) {
                                    val origin = springState.touchOrigin ?: Offset(size.width / 2f, size.height / 2f)
                                    val reach = (28.dp.toPx()) * (1f + 3f * springState.glowSpread)
                                    drawRect(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                Color.White.copy(alpha = (g * g * 0.18f).coerceIn(0f, 1f)),
                                                Color.Transparent,
                                            ),
                                            center = origin,
                                            radius = reach.coerceAtLeast(1f),
                                        ),
                                    )
                                }
                            },
                    )
                }

                // 3. Moving & lifting LensGlass (permanently mounted, liftState quantized for 0 RenderEffect rebuilds mid-drag).
                if (barWidthDp > 0f) {
                    LensGlass(
                        liftProvider = { liftState.floatValue },
                        glassActive = true,
                        fill = restingLensFill,
                        shape = AppShape.Full,
                        shadowElevation = 6.dp,
                        shadowAlpha = if (colorScheme.isDark) 0.18f else 0.08f,
                        backdrop = dockBackdrop,
                        layerBlock = lensLayerBlock,
                        modifier = Modifier
                            .absoluteOffset(x = DockInnerPadDp.dp, y = DockInnerPadDp.dp)
                            .size(width = slotWidthDp.dp, height = slotHeightDp.dp),
                    )
                }

                // 4. Unselected destinations clipped outside the lens (kept outside dockBackdrop).
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithContent {
                            @Suppress("UNUSED_VARIABLE")
                            val tick = frameTick.intValue
                            if (barWidthDp > 0f) {
                                val rectDp = springState.lensRectDp(barWidthDp = barWidthDp, count = count, rtl = rtl)
                                val lensPx = Rect(
                                    left = rectDp.left.dp.toPx(),
                                    top = rectDp.top.dp.toPx(),
                                    right = rectDp.right.dp.toPx(),
                                    bottom = rectDp.bottom.dp.toPx(),
                                )
                                val r = lensPx.height / 2f
                                outsideLensPath.reset()
                                outsideLensPath.addRoundRect(RoundRect(lensPx, CornerRadius(r, r)))
                                clipPath(outsideLensPath, clipOp = ClipOp.Difference) {
                                    this@drawWithContent.drawContent()
                                }
                            } else {
                                drawContent()
                            }
                        }
                        .padding(DockInnerPadDp.dp),
                ) {
                    DockItemsRow(
                        items = items,
                        tint = colorScheme.onSurfaceVariant,
                        filled = false,
                    )
                }

                // 5. Magnified active destination clipped inside the lens.
                if (barWidthDp > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithContent {
                                @Suppress("UNUSED_VARIABLE")
                                val tick = frameTick.intValue
                                val rectDp = springState.lensRectDp(barWidthDp = barWidthDp, count = count, rtl = rtl)
                                val lensPx = Rect(
                                    left = rectDp.left.dp.toPx(),
                                    top = rectDp.top.dp.toPx(),
                                    right = rectDp.right.dp.toPx(),
                                    bottom = rectDp.bottom.dp.toPx(),
                                )
                                val r = lensPx.height / 2f
                                insideLensPath.reset()
                                insideLensPath.addRoundRect(RoundRect(lensPx, CornerRadius(r, r)))
                                clipPath(insideLensPath, clipOp = ClipOp.Intersect) {
                                    this@drawWithContent.drawContent()
                                }
                            }
                            .graphicsLayer {
                                @Suppress("UNUSED_VARIABLE")
                                val tick = frameTick.intValue
                                val rectDp = springState.lensRectDp(barWidthDp = barWidthDp, count = count, rtl = rtl)
                                val magnify = 1f + DockLensMagnify * springState.lift.coerceIn(0f, 1f)
                                val pivotX = (rectDp.center.x / barWidthDp).coerceIn(0f, 1f)
                                transformOrigin = TransformOrigin(pivotX, 0.5f)
                                scaleX = magnify
                                scaleY = magnify
                            }
                            .padding(DockInnerPadDp.dp),
                    ) {
                        DockItemsRow(
                            items = items,
                            tint = colorScheme.primary,
                            filled = true,
                        )
                    }
                }
            }

            if (trailingAction != null) {
                trailingAction()
            }
        }
    }
}

@Composable
private fun DockItemsRow(
    items: List<NavigationDockItem>,
    tint: Color,
    filled: Boolean,
) {
    Row(modifier = Modifier.fillMaxSize()) {
        items.forEach { item ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                GlyphIcon(
                    glyph = item.glyph,
                    size = 24.dp,
                    color = tint,
                    fill = if (filled) 1f else 0f,
                )
                Spacer(Modifier.height(2.dp))
                PrismText(
                    text = item.label,
                    style = PrismTheme.typography.caption2.copy(
                        fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun PrismScaffold(
    modifier: Modifier = Modifier,
    backgroundColor: Color = SurfaceLevel.Page.colorOf(PrismTheme.colorScheme),
    topBar: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    floatingAction: (@Composable BoxScope.() -> Unit)? = null,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val glassEnabled = PrismTheme.liquidGlassEnabled
    val density = LocalDensity.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val hasGlassConsumer = glassEnabled && (topBar != null || bottomBar != null || floatingAction != null || overlay != null)

    var measuredTopBarHeight by remember { mutableStateOf<Dp?>(null) }
    val defaultTopHeight = statusBarTop + PrismMetrics.PageToolbarHeight
    val effectiveTopPadding = if (topBar != null) {
        measuredTopBarHeight ?: defaultTopHeight
    } else {
        0.dp
    }
    val bottomPadding = if (bottomBar != null) PrismMetrics.FloatingBarHeight + 28.dp else 0.dp

    val currentBackgroundColor = rememberUpdatedState(backgroundColor)
    val screenBackdrop = rememberLayerBackdrop {
        drawRect(currentBackgroundColor.value)
        drawContent()
    }
    val headerFadeStartFraction = if (effectiveTopPadding > 0.dp) {
        (statusBarTop.value / (effectiveTopPadding.value + FloatingHeaderOverhang.value)).coerceIn(0f, 0.75f)
    } else {
        0f
    }
    val headerScrimBrush = remember(backgroundColor, headerFadeStartFraction) {
        floatingHeaderBrush(backgroundColor, headerFadeStartFraction)
    }
    val bottomScrimBrush = remember(backgroundColor) {
        Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                backgroundColor.copy(alpha = 0.72f),
            ),
        )
    }

    SurfaceScope(SurfaceLevel.Page) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(backgroundColor),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (hasGlassConsumer) Modifier.layerBackdrop(screenBackdrop) else Modifier),
            ) {
                content(
                    PaddingValues(
                        top = effectiveTopPadding,
                        bottom = bottomPadding,
                    ),
                )
            }

            if (topBar != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(effectiveTopPadding + FloatingHeaderOverhang)
                        .background(headerScrimBrush),
                )
                CompositionLocalProvider(
                    LocalLiquidGlassBackdrop provides if (hasGlassConsumer) screenBackdrop else null,
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .onSizeChanged { size ->
                                val h = with(density) { size.height.toDp() }
                                if (h > 0.dp && h != measuredTopBarHeight) {
                                    measuredTopBarHeight = h
                                }
                            },
                    ) {
                        topBar()
                    }
                }
            }

            if (bottomBar != null) {
                if (glassEnabled) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(PrismMetrics.FloatingBarHeight + 36.dp)
                            .background(bottomScrimBrush),
                    )
                }
                CompositionLocalProvider(
                    LocalLiquidGlassBackdrop provides if (hasGlassConsumer) screenBackdrop else null,
                ) {
                    Box(modifier = Modifier.align(Alignment.BottomCenter)) {
                        bottomBar()
                    }
                }
            }

            if (floatingAction != null) {
                CompositionLocalProvider(
                    LocalLiquidGlassBackdrop provides if (hasGlassConsumer) screenBackdrop else null,
                ) {
                    floatingAction()
                }
            }

            if (overlay != null) {
                CompositionLocalProvider(
                    LocalLiquidGlassBackdrop provides if (hasGlassConsumer) screenBackdrop else null,
                ) {
                    overlay()
                }
            }
        }
    }
}

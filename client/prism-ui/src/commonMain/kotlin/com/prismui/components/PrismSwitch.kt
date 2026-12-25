package com.prismui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.prismui.glass.LensGlass
import com.prismui.glass.lensGlassSeen
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private const val SwitchTrackWidthDp = 52f
private const val SwitchTrackHeightDp = 32f
private const val SwitchEdgeInsetDp = 4f
private const val SwitchThumbRestDp = 24f
private const val SwitchMidThumbWidthDp = 34f
private const val SwitchMidThumbHeightDp = 22f
private const val SwitchHeldThumbDp = 40f
private const val SwitchHeldStretchXDp = 10f
private const val SwitchHeldStretchYDp = -2f
private const val SwitchToggleDurationMs = 300
private const val SwitchPressDurationMs = 150
private const val SwitchTapLiftMs = 200L

internal fun switchThumbSizeDp(on: Float, press: Float): Pair<Float, Float> {
    val clampedOn = on.coerceIn(0f, 1f)
    val clampedPress = press.coerceIn(0f, 1f)
    val stretch = sin(PI * clampedOn.toDouble()).toFloat()
    val restW = SwitchThumbRestDp + (SwitchMidThumbWidthDp - SwitchThumbRestDp) * stretch
    val restH = SwitchThumbRestDp + (SwitchMidThumbHeightDp - SwitchThumbRestDp) * stretch
    val heldW = SwitchHeldThumbDp + SwitchHeldStretchXDp * stretch
    val heldH = SwitchHeldThumbDp + SwitchHeldStretchYDp * stretch
    return restW + (heldW - restW) * clampedPress to restH + (heldH - restH) * clampedPress
}

@Composable
fun PrismSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colorScheme = PrismTheme.colorScheme
    val glassEnabled = PrismTheme.liquidGlassEnabled
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val interactive = enabled && onCheckedChange != null
    val scope = rememberCoroutineScope()
    val currentChecked = rememberUpdatedState(checked)
    val currentOnChange = rememberUpdatedState(onCheckedChange)
    val toggle = remember { Animatable(if (checked) 1f else 0f) }
    val position = remember { Animatable(if (checked) 1f else 0f) }
    val press = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    var releaseJob by remember { mutableStateOf<Job?>(null) }
    val reverseEasing = remember { Easing { 1f - PrismMotion.EaseOutBack.transform(1f - it) } }
    val glassActive by remember { derivedStateOf { lensGlassSeen(press.value) > 0f } }

    fun triggerPress() {
        releaseJob?.cancel()
        scope.launch {
            press.animateTo(1f, tween(SwitchPressDurationMs, easing = PrismMotion.EaseOutCubic))
        }
    }

    fun releasePress(hold: Boolean = false) {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            if (hold) delay(SwitchTapLiftMs)
            press.animateTo(0f, tween(SwitchPressDurationMs, easing = PrismMotion.EaseOutCubic))
        }
    }

    fun settleTo(targetChecked: Boolean) {
        val target = if (targetChecked) 1f else 0f
        scope.launch {
            toggle.animateTo(target, tween(SwitchToggleDurationMs, easing = LinearEasing))
        }
        scope.launch {
            position.animateTo(
                target,
                tween(SwitchToggleDurationMs, easing = if (targetChecked) PrismMotion.EaseOutBack else reverseEasing),
            )
        }
    }

    LaunchedEffect(checked) {
        if (!dragging) {
            if (abs(toggle.value - (if (checked) 1f else 0f)) > 0.5f && interactive && press.targetValue == 0f) {
                triggerPress()
                releasePress(hold = true)
            }
            settleTo(checked)
        }
    }

    fun thumbColor(): Color {
        val on = toggle.value.coerceIn(0f, 1f)
        return if (enabled) {
            lerp(colorScheme.outline, colorScheme.onPrimary, on)
        } else {
            lerp(colorScheme.onSurface.copy(alpha = 0.38f), colorScheme.surface, on)
        }
    }

    val thumbLayer: GraphicsLayerScope.() -> Unit = remember(rtl, density) {
        {
            val along = SwitchTrackHeightDp / 2f + (SwitchTrackWidthDp - SwitchTrackHeightDp) * position.value
            val centerX = SwitchEdgeInsetDp + if (rtl) SwitchTrackWidthDp - along else along
            val (w, h) = switchThumbSizeDp(toggle.value, press.value)
            translationX = (centerX - 20f) * density.density
            scaleX = w / SwitchThumbRestDp
            scaleY = h / SwitchThumbRestDp
        }
    }
    val trackBackdrop = rememberLayerBackdrop()

    Box(
        modifier = modifier
            .size(width = 60.dp, height = 48.dp)
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
                if (interactive) {
                    onClick {
                        currentOnChange.value?.invoke(!currentChecked.value)
                        true
                    }
                } else if (!enabled) {
                    disabled()
                }
            }
            .pointerInput(interactive, rtl) {
                if (!interactive) return@pointerInput
                val travelPx = (SwitchTrackWidthDp - SwitchTrackHeightDp) * density.density
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    triggerPress()
                    var dragValue = toggle.value
                    var totalX = 0f
                    var totalY = 0f
                    var canceled = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed) {
                            canceled = true
                            break
                        }
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        val delta = change.positionChange()
                        totalX += delta.x
                        totalY += delta.y
                        if (!dragging && abs(totalY) > viewConfiguration.touchSlop && abs(totalY) > abs(totalX)) {
                            canceled = true
                            break
                        }
                        if (!dragging && abs(totalX) > viewConfiguration.touchSlop) {
                            dragging = true
                            dragValue = toggle.value
                        }
                        if (dragging) {
                            dragValue = (dragValue + (if (rtl) -delta.x else delta.x) / travelPx).coerceIn(0f, 1f)
                            val next = dragValue
                            scope.launch {
                                toggle.snapTo(next)
                                position.snapTo(next)
                            }
                            change.consume()
                        }
                    }
                    val wasDragging = dragging
                    dragging = false
                    releasePress(hold = !canceled && !wasDragging)
                    if (!canceled) {
                        val next = if (wasDragging) dragValue >= 0.5f else !currentChecked.value
                        if (next != currentChecked.value) currentOnChange.value?.invoke(next)
                    }
                    scope.launch {
                        withFrameNanos { }
                        settleTo(currentChecked.value)
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .size(width = 60.dp, height = 48.dp)
                .then(if (glassEnabled) Modifier.layerBackdrop(trackBackdrop) else Modifier),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(width = SwitchTrackWidthDp.dp, height = SwitchTrackHeightDp.dp)
                    .drawBehind {
                        val on = toggle.value.coerceIn(0f, 1f)
                        val color = if (enabled) {
                            lerp(colorScheme.surfaceContainerHighest, colorScheme.primary, on)
                        } else {
                            lerp(colorScheme.surfaceContainerHighest.copy(alpha = 0.12f), colorScheme.onSurface.copy(alpha = 0.12f), on)
                        }
                        drawOutline(AppShape.Full.createOutline(size, layoutDirection, this), color)
                    },
            )
        }
        LensGlass(
            liftProvider = { press.value },
            glassActive = glassActive,
            fillProvider = {
                val color = thumbColor()
                if (glassEnabled) color else lerp(color, Color.White, press.value.coerceIn(0f, 1f))
            },
            shape = AppShape.Full,
            shadowElevation = 3.dp,
            shadowAlpha = 0.20f,
            shadowOffset = DpOffset(0.dp, 2.dp),
            backdrop = trackBackdrop,
            layerBlock = thumbLayer,
            modifier = Modifier.absoluteOffset(x = 8.dp, y = 12.dp).size(SwitchThumbRestDp.dp),
        )
    }
}

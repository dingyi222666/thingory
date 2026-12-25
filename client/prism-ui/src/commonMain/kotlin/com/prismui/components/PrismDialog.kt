package com.prismui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.prismui.glass.LiquidGlass
import com.prismui.glass.LiquidGlassStyle
import com.prismui.glass.LocalLiquidGlassBackdrop
import com.prismui.theme.AppCorner
import com.prismui.theme.AppShape
import com.prismui.theme.ElevatedSurfaceTheme
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import kotlinx.coroutines.launch

data class PrismDialogAction(
    val label: String,
    val onClick: () -> Unit,
    val primary: Boolean = false,
    val destructive: Boolean = false,
)

/**
 * 1:1 Compose port of upstream `AlertDialog` (`dialog.dart`):
 * - Critically damped spring (`275ms, bounce=0`) scaling in `1.2 -> 1.0` + fading `0 -> 1`
 * - Dismiss holds scale at `1.0` and fades out only
 * - Wrapped in `ElasticPress(maxGrowth = 4dp, maxPull = 3dp, pullPastEdges = true)`
 */
@Composable
fun PrismAlertDialog(
    onDismissRequest: () -> Unit,
    title: String,
    message: String? = null,
    actions: List<PrismDialogAction> = emptyList(),
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val scope = rememberCoroutineScope()

    val enterProgress = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    var dismissing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        enterProgress.animateTo(1f, animationSpec = PrismMotion.alertSpring())
    }

    fun dismissAnimated(then: () -> Unit) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            exitAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 170, easing = PrismMotion.EaseIn),
            )
            then()
        }
    }

    val p = enterProgress.value.coerceIn(0f, 1.05f)
    val visibleAlpha = (enterProgress.value.coerceIn(0f, 1f) * exitAlpha.value).coerceIn(0f, 1f)
    val scale = if (dismissing) 1f else 1.2f - 0.2f * p

    Dialog(
        onDismissRequest = { dismissAnimated(onDismissRequest) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides null) {
            ElevatedSurfaceTheme {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colorScheme.modalScrim.copy(alpha = colorScheme.modalScrim.alpha * visibleAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { dismissAnimated(onDismissRequest) },
                    )
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                ElasticPress(
                    maxGrowth = 4.dp,
                    maxPull = 3.dp,
                    pullPastEdges = true,
                    modifier = Modifier
                        .widthIn(max = 348.dp)
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = visibleAlpha
                            scaleX = scale
                            scaleY = scale
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    LiquidGlass(
                        style = LiquidGlassStyle.alert(colorScheme),
                        shape = AppShape.Alert,
                        shadowElevation = 18.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                        ) {
                            PrismText(
                                text = title,
                                style = typography.headline,
                                color = colorScheme.onSurface,
                            )
                            if (message != null) {
                                Spacer(Modifier.height(8.dp))
                                PrismText(
                                    text = message,
                                    style = typography.subheadline,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                            if (content != null) {
                                Spacer(Modifier.height(12.dp))
                                content()
                            }
                            if (actions.isNotEmpty()) {
                                Spacer(Modifier.height(18.dp))
                                if (actions.size == 2) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        actions.forEach { action ->
                                            DialogActionButton(
                                                action = action.copy(
                                                    onClick = { dismissAnimated(action.onClick) },
                                                ),
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                } else {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        actions.forEach { action ->
                                            DialogActionButton(
                                                action = action.copy(
                                                    onClick = { dismissAnimated(action.onClick) },
                                                ),
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun DialogActionButton(
    action: PrismDialogAction,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    when {
        action.primary || action.destructive -> {
            PrismFilledButton(
                text = action.label,
                onClick = action.onClick,
                destructive = action.destructive,
                height = 48.dp,
                modifier = modifier,
            )
        }
        else -> {
            PrismTonalButton(
                text = action.label,
                onClick = action.onClick,
                size = TonalButtonSize.Docked,
                useGlass = false,
                tint = colorScheme.surfaceContainerHigh,
                contentColor = colorScheme.onSurface,
                modifier = modifier,
            )
        }
    }
}

/**
 * Spring-driven modal bottom sheet matching upstream `SnapSheetRoute` (`snap_sheet.dart`):
 * - Critically damped `300ms` spring entrance & dismiss
 * - Vertical drag-to-dismiss with upward rubber-band resistance & velocity threshold
 */
@Composable
fun PrismModalSheet(
    onDismissRequest: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val sheetShape = RoundedCornerShape(topStart = AppCorner.Xxl, topEnd = AppCorner.Xxl)

    val reveal = remember { Animatable(0f) }
    val dragOffsetPx = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var rawPullPx by remember { mutableFloatStateOf(0f) }
    var dismissing by remember { mutableStateOf(false) }

    val sheetSpring = remember { PrismMotion.springWithDurationAndBounce<Float>(0.30f, 0f) }

    LaunchedEffect(Unit) {
        reveal.animateTo(1f, animationSpec = sheetSpring)
    }

    fun dismissAnimated() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            reveal.animateTo(0f, animationSpec = tween(durationMillis = 220, easing = PrismMotion.EaseIn))
            onDismissRequest()
        }
    }

    val effectiveHeight = if (sheetHeightPx > 0f) sheetHeightPx else with(density) { 360.dp.toPx() }
    val dragDismissFraction = (dragOffsetPx.value / effectiveHeight).coerceIn(0f, 1f)
    val scrimProgress = (reveal.value * (1f - dragDismissFraction * 0.85f)).coerceIn(0f, 1f)

    Dialog(
        onDismissRequest = { dismissAnimated() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(colorScheme.modalScrim.copy(alpha = colorScheme.modalScrim.alpha * scrimProgress))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { dismissAnimated() },
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val sheetMaxHeight = maxHeight * 0.88f
            ElevatedSurfaceTheme {
                val elevatedScheme = PrismTheme.colorScheme
                val rubberLimitPx = with(density) { 32.dp.toPx() }
                val dismissVelPx = with(density) { 700.dp.toPx() }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = sheetMaxHeight)
                        .onSizeChanged { sheetHeightPx = it.height.toFloat() }
                        .graphicsLayer {
                            translationY = effectiveHeight * (1f - reveal.value) + dragOffsetPx.value
                        }
                        .clip(sheetShape)
                        .background(elevatedScheme.surface, sheetShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .pointerInput(effectiveHeight) {
                            val tracker = VelocityTracker()
                            detectVerticalDragGestures(
                                onDragStart = {
                                    tracker.resetTracking()
                                    rawPullPx = dragOffsetPx.value
                                },
                                onDragEnd = {
                                    val velY = tracker.calculateVelocity().y
                                    if (velY >= dismissVelPx || dragOffsetPx.value >= effectiveHeight * 0.30f) {
                                        dismissAnimated()
                                    } else {
                                        scope.launch {
                                            dragOffsetPx.animateTo(0f, animationSpec = sheetSpring)
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch {
                                        dragOffsetPx.animateTo(0f, animationSpec = sheetSpring)
                                    }
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    rawPullPx += dragAmount
                                    tracker.addPosition(change.uptimeMillis, Offset(0f, rawPullPx))
                                    val next = if (rawPullPx >= 0f) {
                                        rawPullPx
                                    } else {
                                        -PrismMotion.rubberBand(-rawPullPx, rubberLimitPx)
                                    }
                                    scope.launch { dragOffsetPx.snapTo(next) }
                                },
                            )
                        }
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(5.dp)
                            .clip(AppShape.Full)
                            .background(colorScheme.onSurfaceVariant.copy(alpha = 0.28f), AppShape.Full),
                    )
                    if (title != null) {
                        Spacer(Modifier.height(14.dp))
                        PrismText(
                            text = title,
                            style = PrismTheme.typography.title3Emphasized,
                            color = elevatedScheme.onSurface,
                        )
                        Spacer(Modifier.height(12.dp))
                    } else {
                        Spacer(Modifier.height(10.dp))
                    }
                    content()
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

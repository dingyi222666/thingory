package com.prismui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.theme.AppShape
import com.prismui.theme.LocalContentColor
import com.prismui.theme.LocalTextStyle
import com.prismui.theme.PrismMetrics
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.SurfaceScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class PressLook { Ink, Tint, None }

@Composable
fun PrismText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val resolvedColor = when {
        color != Color.Unspecified -> color
        style.color != Color.Unspecified -> style.color
        else -> LocalContentColor.current
    }
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = resolvedColor),
        maxLines = maxLines,
        overflow = overflow,
    )
}

/**
 * Upstream `ElasticPress` (`navigation_dock.dart`):
 * Swells a Liquid Glass control on press with `_pressSpring(stiffness=311, dampingRatio=0.593)`,
 * holds quick taps until lift reaches `0.975` before springing back, and rubber-band pulls
 * along pointer movement. Uses [PointerEventPass.Initial] so child clickables/gestures stay intact.
 */
@Composable
fun ElasticPress(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxGrowth: Dp = 16.dp,
    maxPull: Dp = 8.dp,
    pullPastEdges: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val lift = remember { Animatable(0f) }
    val pullX = remember { Animatable(0f) }
    val pullY = remember { Animatable(0f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var pendingRelease by remember { mutableStateOf(false) }

    val maxGrowthPx = with(density) { maxGrowth.toPx() }
    val maxPullPx = with(density) { maxPull.toPx() }
    val pressSpec = remember { PrismMotion.pressSpring<Float>() }
    val trackSpec = remember { PrismMotion.springWithDurationAndBounce<Float>(0.12f, 0f) }

    val longestSide = max(boxSize.width, boxSize.height).toFloat().coerceAtLeast(1f)
    val growth = min(0.25f, maxGrowthPx / longestSide)

    Box(
        modifier = modifier
            .onSizeChanged { boxSize = it }
            .pointerInput(enabled, maxPullPx, pullPastEdges) {
                if (!enabled) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val downEvent = awaitPointerEvent(PointerEventPass.Initial)
                        val downChange = downEvent.changes.firstOrNull { it.pressed && !it.previousPressed }
                            ?: continue
                        val startPos = downChange.position
                        val pointerId = downChange.id
                        pendingRelease = false
                        scope.launch {
                            lift.animateTo(1f, animationSpec = pressSpec) {
                                if (pendingRelease && value >= 0.975f) {
                                    pendingRelease = false
                                    scope.launch {
                                        lift.animateTo(0f, animationSpec = pressSpec)
                                    }
                                }
                            }
                            if (pendingRelease) {
                                pendingRelease = false
                                lift.animateTo(0f, animationSpec = pressSpec)
                            }
                        }

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || !change.pressed) {
                                if (lift.value >= 0.975f) {
                                    scope.launch { lift.animateTo(0f, animationSpec = pressSpec) }
                                } else {
                                    pendingRelease = true
                                }
                                scope.launch { pullX.animateTo(0f, animationSpec = pressSpec) }
                                scope.launch { pullY.animateTo(0f, animationSpec = pressSpec) }
                                break
                            }
                            if (maxPullPx > 0f) {
                                val rawDx = change.position.x - startPos.x
                                val rawDy = change.position.y - startPos.y
                                val targetPx = PrismMotion.rubberBand(rawDx, maxPullPx)
                                val targetPy = PrismMotion.rubberBand(rawDy, maxPullPx)
                                scope.launch { pullX.animateTo(targetPx, animationSpec = trackSpec) }
                                scope.launch { pullY.animateTo(targetPy, animationSpec = trackSpec) }
                            }
                        }
                    }
                }
            }
            .graphicsLayer {
                val baseScale = 1f + growth * lift.value
                val stretchX = if (pullPastEdges && size.width > 0f) {
                    1f + (abs(pullX.value) / size.width) * 0.5f
                } else {
                    1f
                }
                val stretchY = if (pullPastEdges && size.height > 0f) {
                    1f + (abs(pullY.value) / size.height) * 0.5f
                } else {
                    1f
                }
                scaleX = baseScale * stretchX
                scaleY = baseScale * stretchY
                translationX = pullX.value
                translationY = pullY.value
            },
        content = content,
    )
}

/**
 * 1:1 Compose port of upstream `PressSurface` (`press_surface.dart` + `press_sparkle.dart`):
 * - `PressLook.Tint`: instant press (`0ms`), `250ms EaseInOut` release; light theme fades opacity
 *   to `1 - 0.25 * press`, dark theme lifts toward white by `0.20 * press`.
 * - `PressLook.Ink`: `200ms` ink wash (`0.10` alpha) + `617ms` Android sparkle ripple expanding
 *   from the exact tap point.
 */
@Composable
fun PressSurface(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppShape.None,
    look: PressLook = PressLook.Tint,
    role: Role? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val interactive = onClick != null || onLongClick != null
    val isPressed by interactionSource.collectIsPressedAsState()
    val isHovered by interactionSource.collectIsHoveredAsState()

    val tintProgress = remember { Animatable(0f) }
    val inkProgress = remember { Animatable(0f) }
    val sparkleProgress = remember { Animatable(1f) }
    var rippleOrigin by remember { mutableStateOf<Offset?>(null) }
    var rippleSeed by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPressed, look, enabled, interactive) {
        if (!enabled || !interactive || look == PressLook.None) {
            tintProgress.snapTo(0f)
            inkProgress.snapTo(0f)
            return@LaunchedEffect
        }
        when (look) {
            PressLook.Tint -> {
                if (isPressed) {
                    tintProgress.snapTo(1f)
                } else {
                    tintProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 250, easing = PrismMotion.EaseInOut),
                    )
                }
            }
            PressLook.Ink -> {
                inkProgress.animateTo(
                    targetValue = if (isPressed) 1f else 0f,
                    animationSpec = tween(durationMillis = 200, easing = PrismMotion.FastOutSlowIn),
                )
            }
            PressLook.None -> Unit
        }
    }

    LaunchedEffect(interactionSource, look, enabled) {
        if (!enabled || look != PressLook.Ink) return@LaunchedEffect
        var rippleJob: kotlinx.coroutines.Job? = null
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) {
                rippleOrigin = interaction.pressPosition
                rippleSeed = (rippleSeed + 1.37f) % 100f
                rippleJob?.cancel()
                rippleJob = launch {
                    sparkleProgress.snapTo(0f)
                    sparkleProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 617, easing = LinearEasing),
                    )
                }
            }
        }
    }

    val hoverAlpha = if (enabled && interactive && isHovered && look != PressLook.None) 0.04f else 0f
    val lightTintAlpha = if (look == PressLook.Tint && !colorScheme.isDark) {
        1f - 0.25f * tintProgress.value
    } else {
        1f
    }

    val clickableModifier = when {
        onLongClick != null -> modifier
            .graphicsLayer { alpha = lightTintAlpha }
            .clip(shape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = role,
                onLongClick = onLongClick,
                hapticFeedbackEnabled = false,
                onClick = onClick ?: {},
            )
        onClick != null -> modifier
            .graphicsLayer { alpha = lightTintAlpha }
            .clip(shape)
            .clickable(
                enabled = enabled,
                role = role,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
        else -> modifier.clip(shape)
    }

    Box(
        modifier = clickableModifier.drawWithContent {
            drawContent()
            if (hoverAlpha > 0f) {
                drawRect(colorScheme.onSurface.copy(alpha = hoverAlpha))
            }
            if (look == PressLook.Tint && colorScheme.isDark && tintProgress.value > 0.001f) {
                drawRect(Color.White.copy(alpha = 0.20f * tintProgress.value))
            }
            if (look == PressLook.Ink) {
                val inkAlpha = 0.10f * inkProgress.value
                if (inkAlpha > 0.001f) {
                    drawRect(colorScheme.onSurface.copy(alpha = inkAlpha))
                }
                val t = sparkleProgress.value
                val origin = rippleOrigin
                if (origin != null && t > 0f && t < 1f) {
                    val radiusFraction = PrismMotion.FastOutSlowIn.transform((t / 0.75f).coerceIn(0f, 1f))
                    val alphaFactor = when {
                        t < 0.13f -> t / 0.13f
                        t < 0.40f -> 1f
                        else -> (1f - (t - 0.40f) / 0.60f).coerceIn(0f, 1f)
                    }
                    val maxRadius = max(
                        max(hypot(origin.x, origin.y), hypot(size.width - origin.x, origin.y)),
                        max(hypot(origin.x, size.height - origin.y), hypot(size.width - origin.x, size.height - origin.y)),
                    ).coerceAtLeast(1f)
                    val radius = (maxRadius * radiusFraction).coerceAtLeast(1f)
                    val rippleAlpha = 0.12f * alphaFactor
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colorScheme.onSurface.copy(alpha = rippleAlpha),
                                colorScheme.onSurface.copy(alpha = rippleAlpha * 0.55f),
                                Color.Transparent,
                            ),
                            center = origin,
                            radius = radius,
                        ),
                        radius = radius,
                        center = origin,
                    )
                    // Subtle Android sparkle points inside the expanding ripple ring.
                    val sparkleAlpha = 0.14f * alphaFactor * (1f - t * 0.5f)
                    if (sparkleAlpha > 0.005f && radius > 12f) {
                        val dotRadius = 1.25.dp.toPx()
                        val sparkleColor = if (colorScheme.isDark) {
                            Color.White.copy(alpha = sparkleAlpha)
                        } else {
                            colorScheme.onSurface.copy(alpha = sparkleAlpha)
                        }
                        for (i in 0 until 12) {
                            val angle = ((i * 2.39996f) + rippleSeed + t * 1.4f).toDouble()
                            val dist = radius * (0.28f + 0.62f * (((i * 37) % 100) / 100f))
                            val px = origin.x + (cos(angle) * dist).toFloat()
                            val py = origin.y + (sin(angle) * dist).toFloat()
                            val twinkle = 0.5f + 0.5f * sin(t * PI * 4.0 + i).toFloat()
                            drawCircle(
                                color = sparkleColor.copy(alpha = sparkleAlpha * twinkle),
                                radius = dotRadius,
                                center = Offset(px, py),
                            )
                        }
                    }
                }
            }
        },
        content = content,
    )
}

@Composable
fun PrismCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    fillsSelection: Boolean = false,
    isError: Boolean = false,
    shape: Shape = AppShape.Md,
    backgroundColor: Color? = null,
    border: BorderStroke? = null,
    minWidth: Dp = 64.dp,
    minHeight: Dp = 40.dp,
    level: SurfaceLevel = PrismTheme.raisedSurfaceLevel,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val resolvedFill = when {
        backgroundColor != null -> backgroundColor
        selected && fillsSelection -> colorScheme.primary
        selected -> colorScheme.primaryContainer
        else -> level.colorOf(colorScheme)
    }
    val animatedFill by animateColorAsState(
        targetValue = resolvedFill,
        animationSpec = tween(PrismMotion.MidDurationMs, easing = PrismMotion.FastOutSlowIn),
        label = "cardFill",
    )

    val resolvedContentColor = when {
        selected && fillsSelection -> colorScheme.onPrimary
        selected -> colorScheme.onPrimaryContainer
        else -> colorScheme.onSurface
    }
    val animatedContentColor by animateColorAsState(
        targetValue = resolvedContentColor,
        animationSpec = tween(PrismMotion.MidDurationMs, easing = PrismMotion.FastOutSlowIn),
        label = "cardContent",
    )

    val resolvedBorder = when {
        border != null -> border
        isError -> BorderStroke(1.dp, colorScheme.error)
        selected && !fillsSelection -> BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.5f))
        else -> null
    }

    SurfaceScope(level) {
        CompositionLocalProvider(
            LocalContentColor provides animatedContentColor,
            LocalTextStyle provides PrismTheme.typography.subheadline.copy(color = animatedContentColor),
        ) {
            PressSurface(
                onClick = onClick,
                onLongClick = onLongClick,
                enabled = enabled,
                shape = shape,
                look = if (onClick != null || onLongClick != null) PressLook.Ink else PressLook.None,
                modifier = modifier
                    .defaultMinSize(minWidth = minWidth, minHeight = minHeight)
                    .background(animatedFill, shape)
                    .let { if (resolvedBorder != null) it.border(resolvedBorder, shape) else it },
                content = content,
            )
        }
    }
}

@Composable
fun InfoHeader(
    title: String,
    modifier: Modifier = Modifier,
    glyph: Glyph? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = PrismMetrics.InfoSectionContentGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            if (glyph != null) {
                GlyphIcon(
                    glyph = glyph,
                    size = 18.dp,
                    color = colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(PrismMetrics.InfoHeaderGlyphGap))
            }
            PrismText(
                text = title,
                style = typography.footnoteEmphasized,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            trailing()
        }
    }
}

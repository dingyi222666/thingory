package com.prismui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.glass.LiquidGlass
import com.prismui.glass.LiquidGlassStyle
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

enum class BannerLevel { Info, Success, Warning, Error }

data class BannerMessage(
    val id: Long,
    val title: String,
    val message: String? = null,
    val level: BannerLevel = BannerLevel.Info,
    val durationMs: Long = when (level) {
        BannerLevel.Info, BannerLevel.Success -> 3000L
        BannerLevel.Warning -> 5000L
        BannerLevel.Error -> 6000L
    },
)

class PrismBannerHostState {
    var current by mutableStateOf<BannerMessage?>(null)
        private set
    private var nextId = 1L

    fun show(title: String, message: String? = null, level: BannerLevel = BannerLevel.Info) {
        current = BannerMessage(id = nextId++, title = title, message = message, level = level)
    }

    fun dismiss() {
        current = null
    }
}

@Composable
fun rememberPrismBannerHostState(): PrismBannerHostState = remember { PrismBannerHostState() }

/**
 * 1:1 Compose port of upstream `BannerHost` (`banner.dart`):
 * - Drops in from above the screen with `_dropSpring(stiffness=256, damping=27.2)`
 * - Rises out in `170ms EaseIn`
 * - Vertical swipe-up to dismiss (`velocity <= -700dp/s` or `-50%` offset) with downward
 *   rubber-band resistance (`pullExtent=40dp, coefficient=0.55`)
 */
@Composable
fun PrismBannerHost(
    state: PrismBannerHostState,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val item = state.current

    var displayed by remember { mutableStateOf<BannerMessage?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var rawPullPx by remember { mutableFloatStateOf(0f) }
    var bannerHeightPx by remember { mutableFloatStateOf(0f) }

    val drop = remember { Animatable(0f) }
    val dragOffset = remember { Animatable(0f) }
    val dropSpring = remember { PrismMotion.bannerDropSpring<Float>() }

    LaunchedEffect(item?.id) {
        if (item != null) {
            displayed = item
            dragOffset.snapTo(0f)
            drop.snapTo(0f)
            drop.animateTo(1f, animationSpec = dropSpring)
        } else if (displayed != null) {
            drop.animateTo(0f, animationSpec = tween(durationMillis = 170, easing = PrismMotion.EaseIn))
            displayed = null
            dragOffset.snapTo(0f)
        }
    }

    LaunchedEffect(item?.id, dragging) {
        if (item != null && !dragging) {
            delay(item.durationMs)
            if (state.current?.id == item.id && !dragging) {
                state.dismiss()
            }
        }
    }

    val active = displayed ?: return
    val pullExtentPx = with(density) { 40.dp.toPx() }
    val dismissVelPx = with(density) { 700.dp.toPx() }
    val effectiveH = if (bannerHeightPx > 0f) bannerHeightPx else with(density) { 64.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        val (badgeColor, glyph) = when (active.level) {
            BannerLevel.Info -> colorScheme.primary to Glyphs.Info
            BannerLevel.Success -> colorScheme.statusFills.success to Glyphs.Check
            BannerLevel.Warning -> colorScheme.statusFills.warning to Glyphs.Warning
            BannerLevel.Error -> colorScheme.statusFills.error to Glyphs.Error
        }
        LiquidGlass(
            style = LiquidGlassStyle.banner(colorScheme),
            shape = AppShape.Xl,
            shadowElevation = 10.dp,
            modifier = Modifier
                .widthIn(max = 556.dp)
                .fillMaxWidth()
                .onSizeChanged { bannerHeightPx = it.height.toFloat() }
                .graphicsLayer {
                    val d = drop.value
                    translationY = (d - 1f) * (effectiveH + with(density) { 36.dp.toPx() }) + dragOffset.value
                    alpha = d.coerceIn(0f, 1f)
                }
                .pointerInput(active.id, effectiveH) {
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragging = true
                            rawPullPx = dragOffset.value
                            tracker.resetTracking()
                        },
                        onDragEnd = {
                            dragging = false
                            val velY = tracker.calculateVelocity().y
                            if (velY <= -dismissVelPx || dragOffset.value <= -effectiveH * 0.5f) {
                                state.dismiss()
                            } else {
                                scope.launch {
                                    dragOffset.animateTo(0f, animationSpec = dropSpring)
                                }
                            }
                        },
                        onDragCancel = {
                            dragging = false
                            scope.launch {
                                dragOffset.animateTo(0f, animationSpec = dropSpring)
                            }
                        },
                        onVerticalDrag = { change, amount ->
                            rawPullPx += amount
                            tracker.addPosition(change.uptimeMillis, Offset(0f, rawPullPx))
                            val next = if (rawPullPx <= 0f) {
                                rawPullPx
                            } else {
                                PrismMotion.rubberBand(rawPullPx, pullExtentPx, 0.55f)
                            }
                            scope.launch { dragOffset.snapTo(next) }
                        },
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { state.dismiss() },
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(AppShape.Circle)
                        .background(badgeColor.copy(alpha = 0.16f), AppShape.Circle),
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(glyph = glyph, size = 16.dp, color = badgeColor)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    PrismText(
                        text = active.title,
                        style = PrismTheme.typography.subheadlineEmphasized,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (active.message != null) {
                        PrismText(
                            text = active.message,
                            style = PrismTheme.typography.footnote,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 1:1 Compose port of upstream inline `ActivityIndicator` (`loading.dart`):
 * `3200ms` loop, `3` rotations, `2` sine stretches (`sweep = 0.10..0.62` turns, `headLead = 0.14`)
 * over a `0.20` alpha track.
 */
@Composable
fun PrismActivityIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = PrismTheme.colorScheme.primary,
) {
    val transition = rememberInfiniteTransition(label = "prismSpinner")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "prismSpinnerPhase",
    )

    Canvas(modifier = modifier.size(size)) {
        val strokeW = (this.size.minDimension * 0.125f).coerceAtLeast(2.dp.toPx())
        val inset = strokeW / 2f
        val arcSize = Size(this.size.width - strokeW, this.size.height - strokeW)
        val topLeft = Offset(inset, inset)

        drawArc(
            color = color.copy(alpha = 0.20f * color.alpha),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeW, cap = StrokeCap.Round),
        )

        val phase = 2.0 * PI * 2.0 * t
        val sweepTurns = 0.10 + (0.62 - 0.10) * (0.5 - 0.5 * cos(phase))
        val startTurns = 3.0 * t - 0.14 * sin(phase)
        drawArc(
            color = color,
            startAngle = (-90.0 + startTurns * 360.0).toFloat(),
            sweepAngle = (sweepTurns * 360.0).toFloat(),
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeW, cap = StrokeCap.Round),
        )
    }
}

private val HopEasing = CubicBezierEasing(0.3f, 0.0f, 0.3f, 1.0f)

/**
 * 1:1 Compose port of upstream `ActivityIndicator.page` (`loading.dart`):
 * 3 shapes (circle, 12-petal scallop, `p=4.5` squircle) hopping in relay above ground pills
 * over a `1200ms` cycle with `240ms EaseOutCubic` rise-in.
 */
@Composable
fun PrismPageActivityIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 80.dp,
    color: Color = PrismTheme.colorScheme.primary,
) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        rise.animateTo(1f, animationSpec = tween(240, easing = PrismMotion.EaseOutCubic))
    }

    val transition = rememberInfiniteTransition(label = "pageIndicator")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pageIndicatorPhase",
    )

    Canvas(
        modifier = modifier
            .size(width = size * 1.4f, height = size)
            .graphicsLayer {
                alpha = rise.value
                translationY = (1f - rise.value) * 10.dp.toPx()
            },
    ) {
        val count = 3
        val shapeR = this.size.height * 0.16f
        val hopHeight = this.size.height * (30f / 160f) * 1.8f
        val baseY = this.size.height * 0.62f
        val shadowY = baseY + shapeR + this.size.height * 0.09f
        val spacing = this.size.width / (count + 1)

        for (i in 0 until count) {
            val localT = ((phase - i / 6f) % 1f + 1f) % 1f
            val hop = when {
                localT < 0.25f -> HopEasing.transform(localT / 0.25f)
                localT < 0.50f -> 1f - HopEasing.transform((localT - 0.25f) / 0.25f)
                else -> 0f
            }
            val cx = spacing * (i + 1)
            val cy = baseY - hop * hopHeight

            // Ground pill shadow shrinks slightly as shape hops upward.
            val pillW = shapeR * 1.35f * (1f - 0.28f * hop)
            val pillH = shapeR * 0.26f
            drawRoundRect(
                color = color.copy(alpha = 0.20f * (1f - 0.4f * hop)),
                topLeft = Offset(cx - pillW / 2f, shadowY - pillH / 2f),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
            )

            when (i) {
                0 -> drawCircle(color = color, radius = shapeR, center = Offset(cx, cy))
                1 -> drawPath(path = scallopPath(cx, cy, shapeR, petals = 12), color = color)
                else -> drawPath(path = squirclePath(cx, cy, shapeR, exponent = 4.5), color = color)
            }
        }
    }
}

private fun scallopPath(cx: Float, cy: Float, radius: Float, petals: Int): Path {
    val path = Path()
    val samples = petals * 8
    for (s in 0..samples) {
        val theta = 2.0 * PI * s / samples
        val r = radius * (0.91 + 0.11 * cos(petals * theta))
        val x = cx + (r * cos(theta)).toFloat()
        val y = cy + (r * sin(theta)).toFloat()
        if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

private fun squirclePath(cx: Float, cy: Float, radius: Float, exponent: Double): Path {
    val path = Path()
    val samples = 64
    val inv = 2.0 / exponent
    for (s in 0..samples) {
        val theta = 2.0 * PI * s / samples
        val c = cos(theta)
        val sn = sin(theta)
        val x = cx + (radius * sign(c) * abs(c).pow(inv)).toFloat()
        val y = cy + (radius * sign(sn) * abs(sn).pow(inv)).toFloat()
        if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

private val LoadingLeadCurve = CubicBezierEasing(0.65f, 0.8f, 0.35f, 0.95f)
private val LoadingTrailCurve = CubicBezierEasing(0.15f, 0.55f, 0.5f, 1.0f)

/**
 * 1:1 Compose port of upstream `LoadingBar` (`loading.dart`):
 * `3dp` height, `1800ms` 2-segment indeterminate wave with upstream lead/trail curves.
 */
@Composable
fun PrismLoadingBar(
    progress: Float? = null,
    modifier: Modifier = Modifier,
    height: Dp = 3.dp,
    color: Color = PrismTheme.colorScheme.primary,
    trackColor: Color = PrismTheme.colorScheme.surfaceContainerHighest,
) {
    val transition = rememberInfiniteTransition(label = "prismLoadingBar")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "prismLoadingBarPhase",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val r = size.height / 2f
        drawRoundRect(
            color = trackColor,
            cornerRadius = CornerRadius(r, r),
        )
        if (progress != null) {
            val clamped = progress.coerceIn(0f, 1f)
            if (clamped > 0f) {
                drawRoundRect(
                    color = color,
                    size = Size(size.width * clamped, size.height),
                    cornerRadius = CornerRadius(r, r),
                )
            }
        } else {
            fun drawSegment(headStart: Float, headEnd: Float, tailStart: Float, tailEnd: Float) {
                val headT = ((phase - headStart) / (headEnd - headStart)).coerceIn(0f, 1f)
                val tailT = ((phase - tailStart) / (tailEnd - tailStart)).coerceIn(0f, 1f)
                val left = LoadingTrailCurve.transform(tailT) * size.width
                val right = LoadingLeadCurve.transform(headT) * size.width
                if (right - left > 1f) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, 0f),
                        size = Size(right - left, size.height),
                        cornerRadius = CornerRadius(r, r),
                    )
                }
            }
            drawSegment(headStart = 0.00f, headEnd = 0.50f, tailStart = 0.18f, tailEnd = 0.72f)
            drawSegment(headStart = 0.52f, headEnd = 0.92f, tailStart = 0.68f, tailEnd = 1.00f)
        }
    }
}

data class ProportionSegment(
    val weight: Float,
    val color: Color,
)

@Composable
fun PrismProportionBar(
    segments: List<ProportionSegment>,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
) {
    val total = segments.sumOf { it.weight.coerceAtLeast(0f).toDouble() }.toFloat()
    val trackColor = PrismTheme.colorScheme.surfaceContainerHighest
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(AppShape.Full)
            .background(trackColor, AppShape.Full),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (total > 0f) {
            segments.filter { it.weight > 0f }.forEach { seg ->
                Box(
                    modifier = Modifier
                        .weight(seg.weight / total)
                        .fillMaxHeight()
                        .background(seg.color),
                )
            }
        }
    }
}

/**
 * 1:1 Compose port of upstream `SkeletonPill` (`skeleton.dart`):
 * `1600ms` cosine pulse `0.75 + 0.25 * cos(2π * t)`.
 */
@Composable
fun PrismSkeletonPill(
    modifier: Modifier = Modifier,
    height: Dp = 16.dp,
) {
    val transition = rememberInfiniteTransition(label = "prismSkeleton")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "prismSkeletonPhase",
    )
    val opacity = (0.75 + 0.25 * cos(2.0 * PI * phase)).toFloat()
    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer { alpha = opacity }
            .clip(AppShape.Full)
            .background(PrismTheme.colorScheme.surfaceContainerHighest, AppShape.Full),
    )
}

@Composable
fun PrismNullStatus(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    glyph: Glyph = Glyphs.Archive,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(AppShape.Lg)
                .background(PrismTheme.raisedSurfaceLevel.colorOf(colorScheme), AppShape.Lg),
            contentAlignment = Alignment.Center,
        ) {
            GlyphIcon(
                glyph = glyph,
                size = 30.dp,
                color = colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
        PrismText(
            text = title,
            style = PrismTheme.typography.title3Emphasized,
            color = colorScheme.onSurface,
        )
        if (subtitle != null) {
            Spacer(Modifier.height(6.dp))
            PrismText(
                text = subtitle,
                style = PrismTheme.typography.subheadline,
                color = colorScheme.onSurfaceVariant,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            PrismFilledButton(
                text = actionLabel,
                onClick = onAction,
            )
        }
    }
}

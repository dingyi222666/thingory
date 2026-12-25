package com.prismui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.prismui.theme.AppShape
import com.prismui.theme.PrismColorScheme
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SuperellipseShape
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.shiftTone
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

enum class LiquidGlassQuality { Standard, Ultra }

val LocalLiquidGlassEnabled = compositionLocalOf { true }
val LocalLiquidGlassQuality = compositionLocalOf { LiquidGlassQuality.Ultra }

@Composable
fun LiquidGlassScope(
    enabled: Boolean,
    quality: LiquidGlassQuality = LiquidGlassQuality.Ultra,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalLiquidGlassEnabled provides enabled,
        LocalLiquidGlassQuality provides quality,
        content = content,
    )
}

@Immutable
data class LiquidGlassStyle(
    val tint: Color,
    val contrast: Float = 0f,
    val blur: Float = 2.5f,
    val haze: Float = 0f,
    val hazeBlur: Float = 0f,
    val refraction: Float = 60f,
    val bevel: Float = 20f,
    val saturation: Float = 1.5f,
    val brightness: Float = 1f,
    val rim: Float = 0.6f,
    val rimWidth: Float = 1.3f,
    val rimTail: Float = 0f,
    val rimFocus: Float = 0f,
    val rimAdded: Float = 0f,
    val endShade: Float = 0f,
    val dispersion: Float = 0f,
    val hairline: Float = 0f,
    val hairlineSide: Float? = null,
) {
    val effectiveHairlineSide: Float get() = hairlineSide ?: hairline

    fun scale(t: Float): LiquidGlassStyle {
        val amount = t.coerceIn(0f, 1f)
        return copy(
            tint = tint.copy(alpha = tint.alpha * amount),
            contrast = contrast * amount,
            blur = blur * amount,
            haze = haze * amount,
            refraction = refraction * amount,
            saturation = 1f + (saturation - 1f) * amount,
            brightness = 1f + (brightness - 1f) * amount,
            rim = rim * amount,
            endShade = endShade * amount,
            dispersion = dispersion * amount,
            hairline = hairline * amount,
            hairlineSide = hairlineSide?.let { it * amount },
        )
    }

    companion object {
        private const val DarkGlassTintOverCard = 7.0
        private const val DarkBannerTintOverCard = 18.0
        private const val BannerFillAlpha = 0.80f

        private fun darkGlassTint(colorScheme: PrismColorScheme): Color =
            colorScheme.surfaceContainer.shiftTone(DarkGlassTintOverCard)

        fun regular(colorScheme: PrismColorScheme): LiquidGlassStyle =
            if (colorScheme.isDark) {
                LiquidGlassStyle(
                    tint = darkGlassTint(colorScheme).copy(alpha = 0.62f),
                    contrast = -0.4f,
                    saturation = 2.84f,
                    rim = 0.28f,
                    rimWidth = 1.2f,
                    rimTail = 0.17f,
                    rimFocus = 1f,
                    rimAdded = 0.38f,
                    hairlineSide = 0.75f,
                )
            } else {
                LiquidGlassStyle(
                    tint = Color(0x8AFDFDFD),
                    contrast = 0.4f,
                    saturation = 2.08f,
                    rim = 0.28f,
                    rimWidth = 1.2f,
                    rimTail = 0.17f,
                    rimFocus = 1f,
                    rimAdded = 0.38f,
                    hairline = 0.25f,
                    hairlineSide = 0.75f,
                )
            }

        fun pill(colorScheme: PrismColorScheme): LiquidGlassStyle =
            if (colorScheme.isDark) {
                LiquidGlassStyle(
                    tint = darkGlassTint(colorScheme).copy(alpha = 0.48f),
                    contrast = -0.4f,
                    blur = 0f,
                    haze = 0.72f,
                    hazeBlur = 15.6f,
                    saturation = 1.925f,
                    rim = 0.35f,
                )
            } else {
                LiquidGlassStyle(
                    tint = Color(0x93F4F4F4),
                    contrast = 0.4f,
                    blur = 0f,
                    haze = 0.72f,
                    hazeBlur = 15.6f,
                    saturation = 2.1f,
                    hairline = 0.35f,
                )
            }

        fun banner(colorScheme: PrismColorScheme, fill: Color? = null): LiquidGlassStyle {
            val regular = regular(colorScheme)
            val tint = fill?.copy(alpha = BannerFillAlpha) ?: if (colorScheme.isDark) {
                colorScheme.surfaceContainer.shiftTone(DarkBannerTintOverCard).copy(alpha = 0.42f)
            } else {
                Color(0x86F9F9F9)
            }
            return LiquidGlassStyle(
                tint = tint,
                blur = 0f,
                haze = 0.72f,
                hazeBlur = 15.6f,
                saturation = if (colorScheme.isDark) 1.925f else 2.1f,
                rim = regular.rim,
                rimWidth = regular.rimWidth,
                rimTail = regular.rimTail,
                rimFocus = regular.rimFocus,
                rimAdded = regular.rimAdded,
                hairline = regular.hairline,
                hairlineSide = regular.hairlineSide,
            )
        }

        fun menu(colorScheme: PrismColorScheme): LiquidGlassStyle =
            if (colorScheme.isDark) {
                LiquidGlassStyle(
                    tint = darkGlassTint(colorScheme).copy(alpha = 0.63f),
                    contrast = -0.53f,
                    blur = 12f,
                    saturation = 1.75f,
                    brightness = 1.8f,
                    rim = 0.22f,
                )
            } else {
                LiquidGlassStyle(
                    tint = colorScheme.surfaceBright.copy(alpha = 0.55f),
                    blur = 12f,
                    saturation = 2f,
                    brightness = 1.1f,
                    rim = 0.16f,
                )
            }

        fun alert(colorScheme: PrismColorScheme): LiquidGlassStyle =
            menu(colorScheme).copy(blur = 16f)

        fun tinted(colorScheme: PrismColorScheme, color: Color): LiquidGlassStyle =
            LiquidGlassStyle(
                tint = color.copy(alpha = 0.82f),
                saturation = 1.2f,
                rim = if (colorScheme.isDark) 0.14f else 0.20f,
                rimWidth = 1.2f,
                rimTail = 0.17f,
                rimFocus = 1f,
                rimAdded = 0.38f,
                hairline = if (colorScheme.isDark) 0f else 0.34f,
                hairlineSide = if (colorScheme.isDark) 0.73f else 0.50f,
            )

        fun lens(colorScheme: PrismColorScheme): LiquidGlassStyle =
            LiquidGlassStyle(
                tint = Color.Transparent,
                blur = 0f,
                refraction = -4.3f,
                bevel = 5.5f,
                saturation = 1f,
                brightness = if (colorScheme.isDark) 1.33f else 1f,
                rim = if (colorScheme.isDark) 0.42f else 0.72f,
                rimWidth = 1.15f,
                endShade = 0.045f,
                dispersion = 6.5f,
                hairline = 0.42f,
            )

        fun lerp(a: LiquidGlassStyle, b: LiquidGlassStyle, t: Float): LiquidGlassStyle {
            fun l(x: Float, y: Float) = x + (y - x) * t
            return LiquidGlassStyle(
                tint = lerp(a.tint, b.tint, t),
                contrast = l(a.contrast, b.contrast),
                blur = l(a.blur, b.blur),
                haze = l(a.haze, b.haze),
                hazeBlur = l(a.hazeBlur, b.hazeBlur),
                refraction = l(a.refraction, b.refraction),
                bevel = l(a.bevel, b.bevel),
                saturation = l(a.saturation, b.saturation),
                brightness = l(a.brightness, b.brightness),
                rim = l(a.rim, b.rim),
                rimWidth = l(a.rimWidth, b.rimWidth),
                rimTail = l(a.rimTail, b.rimTail),
                rimFocus = l(a.rimFocus, b.rimFocus),
                rimAdded = l(a.rimAdded, b.rimAdded),
                endShade = l(a.endShade, b.endShade),
                dispersion = l(a.dispersion, b.dispersion),
                hairline = l(a.hairline, b.hairline),
                hairlineSide = l(a.effectiveHairlineSide, b.effectiveHairlineSide),
            )
        }
    }
}

fun glassFillOf(colorScheme: PrismColorScheme): Color =
    (if (colorScheme.isDark) Color.White else Color.Black).copy(alpha = 0.13f)

private const val HairlineWidthDp = 0.67f
private const val UnseenLiftThreshold = 1f / 255f

fun lensGlassSeen(lift: Float): Float = if (lift > UnseenLiftThreshold) min(lift, 1f) else 0f

internal fun toBackdropCornerShape(shape: Shape): CornerBasedShape = when (shape) {
    is CornerBasedShape -> shape
    is SuperellipseShape -> {
        if (shape.topStart >= 500.dp && shape.topEnd >= 500.dp &&
            shape.bottomEnd >= 500.dp && shape.bottomStart >= 500.dp
        ) {
            CircleShape
        } else {
            RoundedCornerShape(
                topStart = shape.topStart,
                topEnd = shape.topEnd,
                bottomEnd = shape.bottomEnd,
                bottomStart = shape.bottomStart,
            )
        }
    }
    else -> CircleShape
}

private fun DrawScope.drawTouchGlow(
    glowProgress: Float,
    glowSpread: Float,
    glowOrigin: Offset?,
) {
    if (glowProgress <= 0.001f) return
    val origin = glowOrigin ?: Offset(size.width / 2f, size.height / 2f)
    val baseReach = (size.height / sqrt(2f)).coerceAtLeast(28.dp.toPx())
    val reach = baseReach * (1f + 3f * glowSpread)
    val glowBrush = Brush.radialGradient(
        colors = listOf(
            Color.White.copy(alpha = (glowProgress * glowProgress * 0.24f).coerceIn(0f, 1f)),
            Color.Transparent,
        ),
        center = origin,
        radius = reach.coerceAtLeast(1f),
    )
    drawRect(brush = glowBrush)
}

internal fun DrawScope.drawLiquidGlassSurface(
    style: LiquidGlassStyle,
    shape: Shape,
    frostBoost: Float = 0.22f,
    glowProgress: Float = 0f,
    glowSpread: Float = 0f,
    glowOrigin: Offset? = null,
) {
    val outline = shape.createOutline(size, layoutDirection, this)
    val fillAlpha = min(1f, style.tint.alpha + frostBoost * (if (style.tint.alpha > 0f) 1f else 0f))
    if (fillAlpha > 0.001f) {
        drawOutline(outline = outline, color = style.tint.copy(alpha = fillAlpha))
    }

    if (style.rim > 0f) {
        val sheen = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = style.rim * 0.28f),
                Color.Transparent,
            ),
            startY = 0f,
            endY = size.height * 0.55f,
        )
        drawOutline(outline = outline, brush = sheen)
    }

    if (style.endShade > 0f) {
        val endBrush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                Color.Black.copy(alpha = style.endShade),
            ),
            startY = size.height * 0.55f,
            endY = size.height,
        )
        drawOutline(outline = outline, brush = endBrush)
    }

    if (glowProgress > 0.001f) {
        val origin = glowOrigin ?: Offset(size.width / 2f, size.height / 2f)
        val baseReach = (size.height / sqrt(2f)).coerceAtLeast(28.dp.toPx())
        val reach = baseReach * (1f + 3f * glowSpread)
        val glowBrush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = (glowProgress * glowProgress * 0.22f).coerceIn(0f, 1f)),
                Color.Transparent,
            ),
            center = origin,
            radius = reach.coerceAtLeast(1f),
        )
        drawOutline(outline = outline, brush = glowBrush)
    }

    if (style.rim > 0f && style.rimWidth > 0f) {
        val rimBrush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = style.rim),
                Color.White.copy(alpha = style.rim * 0.14f),
                Color.White.copy(alpha = style.rim * 0.56f),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        drawOutline(
            outline = outline,
            brush = rimBrush,
            style = Stroke(width = style.rimWidth.dp.toPx()),
        )
    }

    val hairlineAlpha = (style.hairline + style.effectiveHairlineSide) / 2f * 0.30f
    if (hairlineAlpha > 0.001f) {
        drawOutline(
            outline = outline,
            color = Color.Black.copy(alpha = hairlineAlpha),
            style = Stroke(width = HairlineWidthDp.dp.toPx()),
        )
    }
}

@Composable
fun LiquidGlass(
    style: LiquidGlassStyle,
    modifier: Modifier = Modifier,
    shape: Shape = AppShape.Full,
    shadowElevation: Dp = 0.dp,
    pressed: Boolean = false,
    pressOrigin: Offset? = null,
    backdrop: Backdrop? = LocalLiquidGlassBackdrop.current,
    exportedBackdrop: LayerBackdrop? = null,
    solidFallbackColor: Color? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val colorScheme = PrismTheme.colorScheme
    val glassEnabled = PrismTheme.liquidGlassEnabled

    if (!glassEnabled) {
        val opaqueFill = solidFallbackColor ?: if (style.tint.alpha >= 0.78f && style.tint != Color.Transparent) {
            style.tint.copy(alpha = 1f)
        } else {
            SurfaceLevel.floatingOf(colorScheme).colorOf(colorScheme)
        }
        val shadowColor = colorScheme.shadow.copy(alpha = if (colorScheme.isDark) 0.34f else 0.12f)
        Box(
            modifier = modifier
                .let {
                    if (shadowElevation > 0.dp) {
                        it.shadow(
                            elevation = shadowElevation,
                            shape = shape,
                            clip = false,
                            ambientColor = shadowColor,
                            spotColor = shadowColor,
                        )
                    } else {
                        it
                    }
                }
                .clip(shape)
                .background(opaqueFill, shape)
                .border(0.5.dp, colorScheme.outlineVariant.copy(alpha = 0.55f), shape),
            content = content,
        )
        return
    }

    val glowAnim = remember { Animatable(if (pressed) 1f else 0f) }
    val spreadAnim = remember { Animatable(if (pressed) 0f else 1f) }
    LaunchedEffect(pressed) {
        val duration = if (pressed) 100 else 500
        val spec = tween<Float>(durationMillis = duration, easing = PrismMotion.EaseOut)
        launch { glowAnim.animateTo(if (pressed) 1f else 0f, animationSpec = spec) }
        launch { spreadAnim.animateTo(if (pressed) 0f else 1f, animationSpec = spec) }
    }
    val currentPressOrigin = rememberUpdatedState(pressOrigin)

    val apiTier = liquidGlassApiTier()
    if (backdrop != null) {
        val cornerShape = remember(shape) { toBackdropCornerShape(shape) }
        val effectiveBlurDp = if (style.haze > 0f) {
            style.hazeBlur * style.haze + style.blur * (1f - style.haze)
        } else {
            style.blur
        }
        val surfaceAlpha = when (apiTier) {
            LiquidGlassApiTier.FullAgsl -> min(style.tint.alpha, 0.48f)
            LiquidGlassApiTier.BlurOnly -> min(style.tint.alpha, 0.56f)
            LiquidGlassApiTier.Fallback -> min(0.90f, style.tint.alpha + 0.28f)
        }
        val shapeProvider: () -> Shape = remember(cornerShape) { { cornerShape } }
        val effectsBlock: BackdropEffectScope.() -> Unit = remember(style, effectiveBlurDp) {
            {
                if (size.width > 1f && size.height > 1f) {
                    if (style.saturation != 1f || style.brightness != 1f) {
                        colorControls(
                            brightness = ((style.brightness - 1f) * 0.25f).coerceIn(-0.25f, 0.25f),
                            saturation = style.saturation.coerceIn(0.6f, 2.2f),
                        )
                    }
                    if (effectiveBlurDp > 0.1f) {
                        val blurPx = (effectiveBlurDp * 0.55f).dp.toPx().coerceAtMost(10.dp.toPx())
                        blur(blurPx)
                    }
                    val maxH = size.minDimension * 0.42f
                    val maxAmt = size.minDimension * 0.45f
                    val lensH = min(style.bevel.dp.toPx(), maxH)
                    val lensAmt = min((abs(style.refraction) * 0.45f).dp.toPx(), maxAmt)
                    if (lensH > 0.5f && lensAmt > 0.5f) {
                        lens(
                            refractionHeight = lensH,
                            refractionAmount = lensAmt,
                            depthEffect = true,
                            chromaticAberration = style.dispersion > 0f,
                        )
                    }
                }
            }
        }
        val highlightProvider: () -> Highlight? = remember(style.rim, style.rimWidth) {
            {
                if (style.rim > 0.01f) {
                    Highlight.Default.copy(
                        width = style.rimWidth.coerceIn(0.5f, 1.5f).dp,
                        alpha = (style.rim * 1.8f).coerceIn(0.25f, 1f),
                    )
                } else {
                    null
                }
            }
        }
        val shadowColor = colorScheme.shadow.copy(alpha = if (colorScheme.isDark) 0.34f else 0.14f)
        val shadowProvider: () -> Shadow? = remember(shadowElevation, shadowColor) {
            {
                if (shadowElevation > 0.dp) {
                    Shadow(
                        radius = (shadowElevation.value * 1.8f).dp,
                        color = shadowColor,
                    )
                } else {
                    null
                }
            }
        }
        val surfaceBlock: DrawScope.() -> Unit = remember(style.tint, surfaceAlpha) {
            {
                if (surfaceAlpha > 0.001f && style.tint != Color.Transparent) {
                    drawRect(style.tint.copy(alpha = surfaceAlpha))
                }
                drawTouchGlow(
                    glowProgress = glowAnim.value,
                    glowSpread = spreadAnim.value,
                    glowOrigin = currentPressOrigin.value,
                )
            }
        }
        Box(
            modifier = modifier.drawBackdrop(
                backdrop = backdrop,
                shape = shapeProvider,
                exportedBackdrop = exportedBackdrop,
                effects = effectsBlock,
                highlight = highlightProvider,
                shadow = shadowProvider,
                onDrawSurface = surfaceBlock,
            ),
            content = content,
        )
    } else {
        Box(
            modifier = modifier
                .let { if (shadowElevation > 0.dp) it.shadow(shadowElevation, shape, clip = false) else it }
                .clip(shape)
                .drawBehind {
                    drawLiquidGlassSurface(
                        style = style,
                        shape = shape,
                        frostBoost = if (apiTier == LiquidGlassApiTier.Fallback) 0.30f else 0.22f,
                        glowProgress = glowAnim.value,
                        glowSpread = spreadAnim.value,
                        glowOrigin = currentPressOrigin.value,
                    )
                },
            content = content,
        )
    }
}

private fun DrawScope.drawLensSpecularRim(
    amount: Float,
    isDark: Boolean,
    shape: Shape,
) {
    if (amount <= 0.005f) return
    val outline = shape.createOutline(size, layoutDirection, this)
    val rimAlpha = (if (isDark) 0.42f else 0.72f) * amount
    val topSheen = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = rimAlpha * 0.28f),
            Color.Transparent,
        ),
        startY = 0f,
        endY = size.height * 0.50f,
    )
    drawOutline(outline = outline, brush = topSheen)

    val endShade = Brush.verticalGradient(
        colors = listOf(
            Color.Transparent,
            Color.Black.copy(alpha = 0.045f * amount),
        ),
        startY = size.height * 0.55f,
        endY = size.height,
    )
    drawOutline(outline = outline, brush = endShade)

    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = rimAlpha),
            Color.White.copy(alpha = rimAlpha * 0.16f),
            Color.White.copy(alpha = rimAlpha * 0.60f),
        ),
        start = Offset.Zero,
        end = Offset(size.width, size.height),
    )
    // Drawn inside DrawBackdropNode's shape clip; 2x width leaves the crisp inner 1.15dp rim.
    drawOutline(
        outline = outline,
        brush = rimBrush,
        style = Stroke(width = (1.15f * 2f).dp.toPx()),
    )

    val hairlineAlpha = 0.42f * 0.28f * amount
    drawOutline(
        outline = outline,
        color = Color.Black.copy(alpha = hairlineAlpha),
        style = Stroke(width = (HairlineWidthDp * 2f).dp.toPx()),
    )
}

@Composable
fun LensGlass(
    lift: Float,
    modifier: Modifier = Modifier,
    fill: Color? = null,
    shape: Shape = AppShape.Full,
    shadowElevation: Dp = 6.dp,
    shadowAlpha: Float = 0.16f,
    shadowOffset: DpOffset = DpOffset.Zero,
    backdrop: Backdrop? = LocalLiquidGlassBackdrop.current,
    chromaticAberration: Boolean = true,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val currentLift = rememberUpdatedState(lift)
    LensGlass(
        liftProvider = { currentLift.value },
        glassActive = lensGlassSeen(lift) > 0f,
        modifier = modifier,
        fill = fill,
        shape = shape,
        shadowElevation = shadowElevation,
        shadowAlpha = shadowAlpha,
        shadowOffset = shadowOffset,
        backdrop = backdrop,
        chromaticAberration = chromaticAberration,
        content = content,
    )
}

@Composable
fun LensGlass(
    liftProvider: () -> Float,
    glassActive: Boolean,
    modifier: Modifier = Modifier,
    fill: Color? = null,
    fillProvider: (() -> Color?)? = null,
    shape: Shape = AppShape.Full,
    shadowElevation: Dp = 6.dp,
    shadowAlpha: Float = 0.16f,
    shadowOffset: DpOffset = DpOffset.Zero,
    backdrop: Backdrop? = LocalLiquidGlassBackdrop.current,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null,
    chromaticAberration: Boolean = true,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val colorScheme = PrismTheme.colorScheme
    val glassEnabled = PrismTheme.liquidGlassEnabled
    val currentLiftProvider = rememberUpdatedState(liftProvider)
    val currentFill = rememberUpdatedState(fill)
    val currentFillProvider = rememberUpdatedState(fillProvider)
    val currentLayerBlock = rememberUpdatedState(layerBlock)

    if (!glassEnabled) {
        val fallbackFill = colorScheme.primaryContainer
        val layerMod = if (layerBlock != null) modifier.graphicsLayer(layerBlock) else modifier
        val shadowColor = colorScheme.shadow.copy(alpha = shadowAlpha)
        Box(
            modifier = layerMod.graphicsLayer {
                this.shape = shape
                this.shadowElevation = shadowElevation.toPx() * currentLiftProvider.value().coerceIn(0f, 1f)
                ambientShadowColor = shadowColor
                spotShadowColor = shadowColor
            }.drawBehind {
                val resolved = currentFillProvider.value?.invoke() ?: currentFill.value ?: fallbackFill
                val outline = shape.createOutline(size, layoutDirection, this)
                drawOutline(outline = outline, color = resolved.copy(alpha = 1f))
            },
            content = content,
        )
        return
    }

    val apiTier = liquidGlassApiTier()

    if (backdrop != null) {
        // Keep drawPlainBackdrop permanently mounted so GraphicsLayer and AGSL RuntimeShaderCache
        // stay warm across press/drag/settle cycles (zero shader recompilation hitch on touch-down).
        // Avoid ShadowElement / InnerShadowElement / HighlightElement which re-record 3 blurred
        // offscreen GraphicsLayers on every single horizontal movement frame.
        val cornerShape = remember(shape) { toBackdropCornerShape(shape) }
        val shapeProvider: () -> Shape = remember(cornerShape) { { cornerShape } }
        val effectsBlock: BackdropEffectScope.() -> Unit = remember(chromaticAberration) {
            {
                // Always read liftProvider unconditionally before the size guard so
                // DrawBackdropNode.onAttach()'s observeReads subscribes even while size is Unspecified.
                val amount = lensGlassSeen(currentLiftProvider.value())
                if (amount > 0.005f && size.width > 1f && size.height > 1f) {
                    val h = min((10f * amount).dp.toPx(), size.minDimension * 0.45f)
                    val amt = min((18f * amount).dp.toPx(), size.minDimension * 0.48f)
                    if (h > 0.5f && amt > 0.5f) {
                        lens(
                            refractionHeight = h,
                            refractionAmount = amt,
                            depthEffect = true,
                            chromaticAberration = chromaticAberration,
                        )
                    }
                }
            }
        }
        val backdropGate: DrawScope.(DrawScope.() -> Unit) -> Unit = remember {
            { drawBackdrop ->
                if (lensGlassSeen(currentLiftProvider.value()) > 0.005f) {
                    drawBackdrop()
                }
            }
        }
        val shadowColor = colorScheme.shadow.copy(alpha = shadowAlpha)
        val combinedLayerBlock: GraphicsLayerScope.() -> Unit = remember(cornerShape, shadowElevation, shadowColor) {
            {
                currentLayerBlock.value?.invoke(this)
                val amount = lensGlassSeen(currentLiftProvider.value())
                this.shape = cornerShape
                this.clip = false
                this.shadowElevation = if (amount > 0.005f && shadowElevation > 0.dp) {
                    shadowElevation.toPx() * amount
                } else {
                    0f
                }
                this.ambientShadowColor = shadowColor
                this.spotShadowColor = shadowColor
            }
        }
        val isDark = colorScheme.isDark
        val surfaceBlock: DrawScope.() -> Unit = remember(apiTier, isDark) {
            {
                val amount = lensGlassSeen(currentLiftProvider.value())
                val resolved = currentFillProvider.value?.invoke() ?: currentFill.value
                if (resolved != null) {
                    val solidAlpha = resolved.alpha * (1f - amount)
                    if (solidAlpha > 0.001f) {
                        drawRect(resolved.copy(alpha = solidAlpha))
                    }
                }
                if (amount > 0.005f) {
                    val crystalAlpha = when (apiTier) {
                        LiquidGlassApiTier.FullAgsl -> if (isDark) 0.06f else 0.10f
                        LiquidGlassApiTier.BlurOnly -> if (isDark) 0.12f else 0.20f
                        LiquidGlassApiTier.Fallback -> if (isDark) 0.18f else 0.36f
                    } * amount
                    drawRect(Color.White.copy(alpha = crystalAlpha))
                }
            }
        }
        val frontBlock: DrawScope.() -> Unit = remember(isDark, cornerShape) {
            {
                val amount = lensGlassSeen(currentLiftProvider.value())
                if (amount > 0.005f) {
                    drawLensSpecularRim(
                        amount = amount,
                        isDark = isDark,
                        shape = cornerShape,
                    )
                }
            }
        }
        Box(
            modifier = modifier.drawPlainBackdrop(
                backdrop = backdrop,
                shape = shapeProvider,
                effects = effectsBlock,
                layerBlock = combinedLayerBlock,
                onDrawBackdrop = backdropGate,
                onDrawSurface = surfaceBlock,
                onDrawFront = frontBlock,
            ),
            content = content,
        )
    } else {
        if (!glassActive) {
            val layerMod = if (layerBlock != null) modifier.graphicsLayer(layerBlock) else modifier
            Box(
                modifier = layerMod.drawBehind {
                    val resolved = currentFillProvider.value?.invoke() ?: currentFill.value
                    if (resolved != null && resolved.alpha > 0.001f) {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(outline = outline, color = resolved)
                    }
                },
                content = content,
            )
            return
        }
        val layerMod = if (layerBlock != null) modifier.graphicsLayer(layerBlock) else modifier
        Box(
            modifier = layerMod.drawBehind {
                val amount = lensGlassSeen(currentLiftProvider.value())
                val resolved = currentFillProvider.value?.invoke() ?: currentFill.value
                val outline = shape.createOutline(size, layoutDirection, this)
                if (resolved != null) {
                    val solidAlpha = resolved.alpha * (1f - amount)
                    if (solidAlpha > 0.001f) {
                        drawOutline(outline = outline, color = resolved.copy(alpha = solidAlpha))
                    }
                }
                if (amount > 0f) {
                    val lensStyle = LiquidGlassStyle.lens(colorScheme).scale(amount)
                    drawLiquidGlassSurface(
                        style = lensStyle.copy(
                            tint = Color.White.copy(alpha = (if (colorScheme.isDark) 0.14f else 0.34f) * amount),
                        ),
                        shape = shape,
                        frostBoost = 0f,
                    )
                }
            },
            content = content,
        )
    }
}

package com.thingory.app

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel

private val MaxPopCornerRadius = 32.dp
private val MaxPopShadowElevation = 24.dp
private val MaxPushShadowElevation = 18.dp
private val CardHighlightStrokeWidth = 0.75.dp
private const val MaxPopScaleReduction = 0.025f
private const val LightUnderlyingScrimAlpha = 0.22f
private const val DarkUnderlyingScrimAlpha = 0.36f
private val LinearCardTransitionSpec = tween<Float>(
    durationMillis = PrismMotion.CardRouteDurationMs,
    easing = LinearEasing,
)

/**
 * 二级页面的预测性侧边返回视觉容器（由 `NavHost` 原生 `SeekableTransitionState` 驱动）：
 *
 * - **绝不注册拦截型 `PredictiveBackHandler`**：把边缘手势完全交给 `NavHost` 内置的
 *   `NavHostEventHandler` + `SeekableTransitionState`，确保手指一碰边缘滑动，`NavHost`
 *   立即将真实的前一页组合渲染在底层、当前页渲染在顶层。
 * - **1:1 跟随 `AnimatedContentScope.transition`**：
 *   - 侧滑返回 / 点返回键退场（`Visible -> PostExit` 且未被更深层页面压盖）：
 *     平滑长出 `0.dp -> 32.dp` 大圆角、`24.dp` 外投影与 `0.75.dp` 精致高光描边，
 *     配合固定在右侧边（`TransformOrigin(1f, 0.5f)`）的极克制微缩（`1.0 -> 0.975`），
 *     随 `PrismMotion.cardPopExit()` 顺着右侧滑出，绝不缩向屏幕中央；
 *   - 作为底页被新页面压盖（`Visible -> PostExit` 且 `isCoveredByPush == true`）或被上层
 *     页面滑开露出（`PreEnter -> Visible` 且曾展示过）：绘制柔和暗幕渐进/褪去，立体层次清晰；
 *   - 全部几何与绘制计算均在 `graphicsLayer` / `drawWithContent` 阶段读取动画 `State`，
 *     拖动全程零 Recomposition。
 */
@Composable
fun AnimatedContentScope.EdgeBackPageContainer(
    isCoveredByPush: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val isDark = colorScheme.isDark
    val pageBackground = SurfaceLevel.Page.colorOf(colorScheme)
    val maxScrimAlpha = if (isDark) DarkUnderlyingScrimAlpha else LightUnderlyingScrimAlpha

    var wasEverShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(transition.currentState) {
        if (transition.currentState == EnterExitState.Visible) {
            wasEverShown = true
        }
    }

    val isPoppingCard = !isCoveredByPush
    val showEnterScrim = wasEverShown
    val showExitScrim = isCoveredByPush
    val showPushEnterShadow = !wasEverShown

    val popExitProgress = transition.animateFloat(
        transitionSpec = { LinearCardTransitionSpec },
        label = "EdgeBackPopExitProgress",
    ) { state ->
        if (state == EnterExitState.PostExit && isPoppingCard) 1f else 0f
    }

    val pushEnterShadowProgress = transition.animateFloat(
        transitionSpec = { LinearCardTransitionSpec },
        label = "EdgeBackPushEnterShadow",
    ) { state ->
        if (state == EnterExitState.PreEnter && showPushEnterShadow) 1f else 0f
    }

    val scrimProgress = transition.animateFloat(
        transitionSpec = { LinearCardTransitionSpec },
        label = "EdgeBackSecondaryScrim",
    ) { state ->
        when (state) {
            EnterExitState.PreEnter -> if (showEnterScrim) 1f else 0f
            EnterExitState.Visible -> 0f
            EnterExitState.PostExit -> if (showExitScrim) 1f else 0f
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val popP = popExitProgress.value.coerceIn(0f, 1f)
                val pushP = pushEnterShadowProgress.value.coerceIn(0f, 1f)
                if (popP > 0.001f) {
                    val lift = PrismMotion.EaseOutCubic.transform((popP * 3.2f).coerceIn(0f, 1f))
                    val cornerRadius = MaxPopCornerRadius * lift
                    val scale = 1f - MaxPopScaleReduction * PrismMotion.EaseOut.transform(popP)

                    transformOrigin = TransformOrigin(1f, 0.5f)
                    scaleX = scale
                    scaleY = scale
                    shape = RoundedCornerShape(cornerRadius)
                    clip = cornerRadius > 0.5.dp
                    shadowElevation = MaxPopShadowElevation.toPx() * lift
                    ambientShadowColor = Color.Black.copy(alpha = if (isDark) 0.54f else 0.28f)
                    spotShadowColor = Color.Black.copy(alpha = if (isDark) 0.72f else 0.38f)
                } else if (pushP > 0.001f) {
                    transformOrigin = TransformOrigin.Center
                    scaleX = 1f
                    scaleY = 1f
                    clip = false
                    shadowElevation = MaxPushShadowElevation.toPx() * pushP
                    ambientShadowColor = Color.Black.copy(alpha = if (isDark) 0.46f else 0.22f)
                    spotShadowColor = Color.Black.copy(alpha = if (isDark) 0.62f else 0.30f)
                } else {
                    transformOrigin = TransformOrigin.Center
                    scaleX = 1f
                    scaleY = 1f
                    clip = false
                    shadowElevation = 0f
                }
            }
            .background(pageBackground)
            .drawWithContent {
                drawContent()

                val scrimP = scrimProgress.value.coerceIn(0f, 1f)
                if (scrimP > 0.001f) {
                    drawRect(color = Color.Black.copy(alpha = maxScrimAlpha * scrimP))
                }

                val popP = popExitProgress.value.coerceIn(0f, 1f)
                if (popP > 0.001f) {
                    val lift = PrismMotion.EaseOutCubic.transform((popP * 3.2f).coerceIn(0f, 1f))
                    val cornerRadius = MaxPopCornerRadius * lift
                    if (cornerRadius > 0.5.dp) {
                        val strokePx = CardHighlightStrokeWidth.toPx()
                        val halfStroke = strokePx * 0.5f
                        val cornerPx = cornerRadius.toPx()
                        val borderColor = if (isDark) {
                            Color.White.copy(alpha = 0.16f * lift)
                        } else {
                            Color.Black.copy(alpha = 0.08f * lift)
                        }
                        drawRoundRect(
                            color = borderColor,
                            topLeft = Offset(halfStroke, halfStroke),
                            size = Size(
                                width = (size.width - strokePx).coerceAtLeast(0f),
                                height = (size.height - strokePx).coerceAtLeast(0f),
                            ),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(width = strokePx),
                        )
                    }
                }
            },
    ) {
        content()
    }
}

/**
 * 一级 Dock 页面在与二级页面进行 push / predictive-pop 转场时的底层暗幕容器。
 *
 * - 仅当 `hasSecondaryVisible == true`（存在二级页参与转场）时启用暗幕，
 *   一级 Tab 间交叉淡入淡出保持纯净零暗幕。
 * - `PreEnter -> Visible` 随手指侧滑进度 `1:1` 褪去暗幕，真实前页清晰浮现。
 */
@Composable
fun AnimatedContentScope.PrimaryPageScrimContainer(
    hasSecondaryVisible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val isDark = colorScheme.isDark
    val pageBackground = SurfaceLevel.Page.colorOf(colorScheme)
    val maxScrimAlpha = if (isDark) DarkUnderlyingScrimAlpha else LightUnderlyingScrimAlpha

    val scrimProgress = transition.animateFloat(
        transitionSpec = { LinearCardTransitionSpec },
        label = "PrimaryPageUnderlyingScrim",
    ) { state ->
        when (state) {
            EnterExitState.Visible -> 0f
            EnterExitState.PreEnter, EnterExitState.PostExit -> if (hasSecondaryVisible) 1f else 0f
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(pageBackground)
            .drawWithContent {
                drawContent()
                val p = scrimProgress.value.coerceIn(0f, 1f)
                if (p > 0.001f) {
                    drawRect(color = Color.Black.copy(alpha = maxScrimAlpha * p))
                }
            },
    ) {
        content()
    }
}

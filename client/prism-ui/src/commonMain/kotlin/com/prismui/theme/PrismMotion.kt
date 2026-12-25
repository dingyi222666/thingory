package com.prismui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sqrt

object PrismMotion {
    const val MidDurationMs: Int = 200
    const val FadeTabDurationMs: Int = 220
    const val CardRouteDurationMs: Int = 300
    const val FadeThroughDurationMs: Int = 300
    const val CommonDurationMs: Int = 300
    const val AlertDurationMs: Int = 404

    val Standard: Easing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
    val StandardAccelerate: Easing = CubicBezierEasing(0.3f, 0.0f, 1.0f, 1.0f)
    val StandardDecelerate: Easing = CubicBezierEasing(0.0f, 0.0f, 0.0f, 1.0f)
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)
    val FastOutSlowIn: Easing = CubicBezierEasing(0.4f, 0.0f, 0.2f, 1.0f)
    val EaseOut: Easing = CubicBezierEasing(0.0f, 0.0f, 0.58f, 1.0f)
    val EaseIn: Easing = CubicBezierEasing(0.42f, 0.0f, 1.0f, 1.0f)
    val EaseInOut: Easing = CubicBezierEasing(0.42f, 0.0f, 0.58f, 1.0f)
    val EaseOutCubic: Easing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1.0f)
    val EaseOutBack: Easing = CubicBezierEasing(0.175f, 0.885f, 0.32f, 1.275f)
    val FadeThroughOut: Easing = CubicBezierEasing(0.4f, 0.0f, 1.0f, 1.0f)
    val FadeThroughIn: Easing = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f)

    /**
     * Predictive back curve with unit initial slope (`0.22 / 0.22 = 1.0`) for crisp 1:1
     * finger tracking inside `SeekableTransitionState`, paired with a smooth ease-out
     * landing on release or button-triggered pop.
     */
    val PredictiveBackEasing: Easing = CubicBezierEasing(0.22f, 0.22f, 0.42f, 1.0f)

    /**
     * Exact SwiftUI / Flutter `SpringDescription.withDurationAndBounce(duration, bounce)`.
     */
    fun <T> springWithDurationAndBounce(
        durationSeconds: Float,
        bounce: Float = 0f,
        visibilityThreshold: T? = null,
    ): SpringSpec<T> {
        val omega = (2.0 * PI / durationSeconds.toDouble()).toFloat()
        val stiffness = omega * omega
        val dampingRatio = (1f - bounce).coerceAtLeast(0.05f)
        return spring(
            dampingRatio = dampingRatio,
            stiffness = stiffness,
            visibilityThreshold = visibilityThreshold,
        )
    }

    /**
     * Converts raw `(stiffness, damping)` with `mass = 1` into a Compose [SpringSpec].
     */
    fun <T> springFromStiffnessAndDamping(
        stiffness: Float,
        damping: Float,
        visibilityThreshold: T? = null,
    ): SpringSpec<T> {
        val dampingRatio = (damping / (2f * sqrt(stiffness))).coerceAtLeast(0.05f)
        return spring(
            dampingRatio = dampingRatio,
            stiffness = stiffness,
            visibilityThreshold = visibilityThreshold,
        )
    }

    fun <T> dropletSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.8f,
        stiffness = 165f,
    )

    fun <T> responsiveSpring(): SpringSpec<T> = springWithDurationAndBounce(
        durationSeconds = 0.30f,
        bounce = 0f,
    )

    fun <T> pressSpring(): SpringSpec<T> = spring(
        dampingRatio = 0.593f,
        stiffness = 311f,
    )

    fun <T> alertSpring(): SpringSpec<T> = springWithDurationAndBounce(
        durationSeconds = 0.275f,
        bounce = 0f,
    )

    fun <T> bannerDropSpring(): SpringSpec<T> = springFromStiffnessAndDamping(
        stiffness = 256f,
        damping = 27.2f,
    )

    fun <T> cardRouteSpring(): SpringSpec<T> = springWithDurationAndBounce(
        durationSeconds = 0.30f,
        bounce = 0f,
    )

    fun riseAndFall(time: Double, peak: Double, sharpness: Double): Double {
        if (time <= 0.0) return 0.0
        val x = time / peak
        return x.pow(sharpness) * exp(sharpness * (1.0 - x))
    }

    /**
     * iOS UIScrollView / Liquid Glass rubber-band formula used by ElasticPress,
     * NavigationDock overdrag, and Banner pull.
     */
    fun rubberBand(offset: Float, limit: Float, coefficient: Float = 0.55f): Float {
        if (offset == 0f || limit <= 0f) return 0f
        val d = abs(offset)
        return limit * (1f - 1f / (d * coefficient / limit + 1f)) * sign(offset)
    }

    /**
     * Semi-implicit Euler spring substep matching `segmented_control.dart` (`4ms` max step).
     */
    fun stepSpring(
        value: Float,
        velocity: Float,
        target: Float,
        stiffness: Float,
        damping: Float,
        dtSeconds: Float,
        maxSubstepSeconds: Float = 0.004f,
    ): Pair<Float, Float> {
        if (dtSeconds <= 0f) return value to velocity
        val steps = ((dtSeconds / maxSubstepSeconds).toInt() + 1).coerceAtLeast(1)
        val h = dtSeconds / steps
        var x = value
        var v = velocity
        for (i in 0 until steps) {
            v += (stiffness * (target - x) - damping * v) * h
            x += v * h
        }
        return x to v
    }

    fun fadeTabEnter(): EnterTransition = fadeIn(
        animationSpec = tween(FadeTabDurationMs, easing = EaseInOut),
    )

    fun fadeTabExit(): ExitTransition = fadeOut(
        animationSpec = tween(FadeTabDurationMs, easing = EaseInOut),
    )

    fun fadeThroughEnter(): EnterTransition =
        fadeIn(
            animationSpec = tween(
                durationMillis = 210,
                delayMillis = 90,
                easing = FadeThroughIn,
            ),
        ) + scaleIn(
            initialScale = 0.92f,
            animationSpec = tween(
                durationMillis = 210,
                delayMillis = 90,
                easing = FadeThroughIn,
            ),
        )

    fun fadeThroughExit(): ExitTransition = fadeOut(
        animationSpec = tween(
            durationMillis = 90,
            easing = FadeThroughOut,
        ),
    )

    /**
     * Damped easing curve for predictive edge-back gestures (`0f..1f -> 0f..1f`).
     * Responsive at touch-down with gentle resistance near full pull.
     */
    fun edgeBackProgress(rawProgress: Float): Float {
        val p = rawProgress.coerceIn(0f, 1f)
        return EaseOutCubic.transform(p)
    }

    /**
     * Deterministic slide transitions (`300ms`) compatible with Android Predictive Back
     * (`SeekableTransitionState` in `navigation-compose 2.10`):
     * - Push: incoming top card slides `100% -> 0%`, underlying page shifts `0% -> -26%`.
     * - Pop & Predictive Pop: top card ALWAYS glides off to the right (`0% -> +100%`)
     *   with `PredictiveBackEasing` (unit initial slope for 1:1 edge-swipe tracking,
     *   smooth ease-out on release/button-pop); underlying real page slides `-26% -> 0%`
     *   while its darkening scrim clears in `EdgeBackPageContainer` / `PrimaryPageScrimContainer`.
     */
    fun cardPushEnter(): EnterTransition = slideInHorizontally(
        animationSpec = tween(durationMillis = CardRouteDurationMs, easing = FastOutSlowIn),
        initialOffsetX = { fullWidth -> fullWidth },
    )

    fun cardPushExit(): ExitTransition = slideOutHorizontally(
        animationSpec = tween(durationMillis = CardRouteDurationMs, easing = FastOutSlowIn),
        targetOffsetX = { fullWidth -> -(fullWidth * 0.26f).toInt() },
    )

    fun cardPopEnter(): EnterTransition = slideInHorizontally(
        animationSpec = tween(durationMillis = CardRouteDurationMs, easing = PredictiveBackEasing),
        initialOffsetX = { fullWidth -> -(fullWidth * 0.26f).toInt() },
    )

    fun cardPopExit(): ExitTransition = slideOutHorizontally(
        animationSpec = tween(durationMillis = CardRouteDurationMs, easing = PredictiveBackEasing),
        targetOffsetX = { fullWidth -> fullWidth },
    )
}

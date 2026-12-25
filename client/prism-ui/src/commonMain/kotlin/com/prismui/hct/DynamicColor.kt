package com.prismui.hct

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class TonePolarity { Lighter, Nearer }

internal class ToneDeltaPair(
    val roleA: DynamicColor,
    val roleB: DynamicColor,
    val delta: Double,
    val polarity: TonePolarity,
    val stayTogether: Boolean,
)

internal class DynamicColor(
    val palette: (DynamicScheme) -> TonalPalette,
    val tone: (DynamicScheme) -> Double,
    val isBackground: Boolean = false,
    val background: ((DynamicScheme) -> DynamicColor)? = null,
    val secondBackground: ((DynamicScheme) -> DynamicColor)? = null,
    val contrast: Double? = null,
    val toneDeltaPair: ((DynamicScheme) -> ToneDeltaPair)? = null,
) {
    private val hctCache = HashMap<DynamicScheme, Hct>()

    fun getArgb(scheme: DynamicScheme): Int = getHct(scheme).toInt()

    fun getHct(scheme: DynamicScheme): Hct {
        hctCache[scheme]?.let { return it }
        val answer = palette(scheme).getHct(getTone(scheme))
        if (hctCache.size > 4) hctCache.clear()
        hctCache[scheme] = answer
        return answer
    }

    fun getTone(scheme: DynamicScheme): Double {
        val pairFn = toneDeltaPair
        if (pairFn != null) {
            val pair = pairFn(scheme)
            val roleA = pair.roleA
            val roleB = pair.roleB
            val delta = pair.delta
            val polarity = pair.polarity
            val stayTogether = pair.stayTogether

            val bgTone = background!!(scheme).getTone(scheme)

            val aIsNearer = polarity == TonePolarity.Nearer ||
                (polarity == TonePolarity.Lighter && !scheme.isDark)
            val nearer = if (aIsNearer) roleA else roleB
            val farther = if (aIsNearer) roleB else roleA
            val amNearer = this === nearer
            val expansionDir = if (scheme.isDark) 1.0 else -1.0

            val nContrast = nearer.contrast!!
            val fContrast = farther.contrast!!

            val nInitialTone = nearer.tone(scheme)
            var nTone = if (Contrast.ratioOfTones(bgTone, nInitialTone) >= nContrast) {
                nInitialTone
            } else {
                foregroundTone(bgTone, nContrast)
            }
            val fInitialTone = farther.tone(scheme)
            var fTone = if (Contrast.ratioOfTones(bgTone, fInitialTone) >= fContrast) {
                fInitialTone
            } else {
                foregroundTone(bgTone, fContrast)
            }

            if ((fTone - nTone) * expansionDir < delta) {
                fTone = MathUtils.clampDouble(0.0, 100.0, nTone + delta * expansionDir)
                if ((fTone - nTone) * expansionDir < delta) {
                    nTone = MathUtils.clampDouble(0.0, 100.0, fTone - delta * expansionDir)
                }
            }

            if (nTone in 50.0..<60.0) {
                if (expansionDir > 0.0) {
                    nTone = 60.0
                    fTone = max(fTone, nTone + delta * expansionDir)
                } else {
                    nTone = 49.0
                    fTone = min(fTone, nTone + delta * expansionDir)
                }
            } else if (fTone in 50.0..<60.0) {
                if (stayTogether) {
                    if (expansionDir > 0.0) {
                        nTone = 60.0
                        fTone = max(fTone, nTone + delta * expansionDir)
                    } else {
                        nTone = 49.0
                        fTone = min(fTone, nTone + delta * expansionDir)
                    }
                } else {
                    fTone = if (expansionDir > 0.0) 60.0 else 49.0
                }
            }

            return if (amNearer) nTone else fTone
        } else {
            var answer = tone(scheme)
            val bgFn = background ?: return answer
            val bgTone = bgFn(scheme).getTone(scheme)
            val desiredRatio = contrast!!

            if (Contrast.ratioOfTones(bgTone, answer) < desiredRatio) {
                answer = foregroundTone(bgTone, desiredRatio)
            }

            if (isBackground && answer in 50.0..<60.0) {
                answer = if (Contrast.ratioOfTones(49.0, bgTone) >= desiredRatio) 49.0 else 60.0
            }

            val secondBgFn = secondBackground
            if (secondBgFn != null) {
                val bgTone1 = bgFn(scheme).getTone(scheme)
                val bgTone2 = secondBgFn(scheme).getTone(scheme)
                val upper = max(bgTone1, bgTone2)
                val lower = min(bgTone1, bgTone2)

                if (Contrast.ratioOfTones(upper, answer) >= desiredRatio &&
                    Contrast.ratioOfTones(lower, answer) >= desiredRatio
                ) {
                    return answer
                }

                val lightOption = Contrast.lighter(upper, desiredRatio)
                val darkOption = Contrast.darker(lower, desiredRatio)

                val availables = buildList {
                    if (lightOption != -1.0) add(lightOption)
                    if (darkOption != -1.0) add(darkOption)
                }

                val prefersLight = tonePrefersLightForeground(bgTone1) ||
                    tonePrefersLightForeground(bgTone2)
                if (prefersLight) {
                    return if (lightOption < 0.0) 100.0 else lightOption
                }
                if (availables.size == 1) {
                    return availables[0]
                }
                return if (darkOption < 0.0) 0.0 else darkOption
            }

            return answer
        }
    }

    companion object {
        fun foregroundTone(bgTone: Double, ratio: Double): Double {
            val lighterTone = Contrast.lighterUnsafe(bgTone, ratio)
            val darkerTone = Contrast.darkerUnsafe(bgTone, ratio)
            val lighterRatio = Contrast.ratioOfTones(lighterTone, bgTone)
            val darkerRatio = Contrast.ratioOfTones(darkerTone, bgTone)
            val preferLighter = tonePrefersLightForeground(bgTone)

            return if (preferLighter) {
                val negligibleDifference = abs(lighterRatio - darkerRatio) < 0.1 &&
                    lighterRatio < ratio && darkerRatio < ratio
                if (lighterRatio >= ratio || lighterRatio >= darkerRatio || negligibleDifference) {
                    lighterTone
                } else {
                    darkerTone
                }
            } else {
                if (darkerRatio >= ratio || darkerRatio >= lighterRatio) darkerTone else lighterTone
            }
        }

        fun tonePrefersLightForeground(tone: Double): Boolean = tone.roundToInt() < 60
    }
}

internal object Contrast {
    fun ratioOfTones(toneA: Double, toneB: Double): Double {
        val a = MathUtils.clampDouble(0.0, 100.0, toneA)
        val b = MathUtils.clampDouble(0.0, 100.0, toneB)
        return ratioOfYs(ColorUtils.yFromLstar(a), ColorUtils.yFromLstar(b))
    }

    private fun ratioOfYs(y1: Double, y2: Double): Double {
        val lighter = if (y1 > y2) y1 else y2
        val darker = if (lighter == y2) y1 else y2
        return (lighter + 5.0) / (darker + 5.0)
    }

    fun lighter(tone: Double, ratio: Double): Double {
        if (tone < 0.0 || tone > 100.0) return -1.0
        val darkY = ColorUtils.yFromLstar(tone)
        val lightY = ratio * (darkY + 5.0) - 5.0
        val realContrast = ratioOfYs(lightY, darkY)
        if (realContrast < ratio && abs(realContrast - ratio) > 0.04) return -1.0
        val returnValue = ColorUtils.lstarFromY(lightY) + 0.4
        return if (returnValue !in 0.0..100.0) -1.0 else returnValue
    }

    fun darker(tone: Double, ratio: Double): Double {
        if (tone < 0.0 || tone > 100.0) return -1.0
        val lightY = ColorUtils.yFromLstar(tone)
        val darkY = ((lightY + 5.0) / ratio) - 5.0
        val realContrast = ratioOfYs(lightY, darkY)
        if (realContrast < ratio && abs(realContrast - ratio) > 0.04) return -1.0
        val returnValue = ColorUtils.lstarFromY(darkY) - 0.4
        return if (returnValue !in 0.0..100.0) -1.0 else returnValue
    }

    fun lighterUnsafe(tone: Double, ratio: Double): Double {
        val safe = lighter(tone, ratio)
        return if (safe < 0.0) 100.0 else safe
    }

    fun darkerUnsafe(tone: Double, ratio: Double): Double {
        val safe = darker(tone, ratio)
        return if (safe < 0.0) 0.0 else safe
    }
}

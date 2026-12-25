package com.prismui.hct

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sqrt

class Hct private constructor(
    private val argb: Int,
    val hue: Double,
    val chroma: Double,
    val tone: Double,
) {
    fun toInt(): Int = argb

    override fun equals(other: Any?): Boolean = other is Hct && other.argb == argb

    override fun hashCode(): Int = argb

    override fun toString(): String = "Hct(hue=$hue, chroma=$chroma, tone=$tone)"

    companion object {
        fun fromInt(argb: Int): Hct {
            val (h, c) = hueAndChroma(argb)
            return Hct(argb, h, c, ColorUtils.lstarFromArgb(argb))
        }

        fun from(hue: Double, chroma: Double, tone: Double): Hct =
            fromInt(HctSolver.solveToInt(hue, chroma, tone))

        private fun hueAndChroma(argb: Int): Pair<Double, Double> {
            val vc = ViewingConditions.sRgb
            val xyz = ColorUtils.xyzFromArgb(argb)
            val x = xyz[0]
            val y = xyz[1]
            val z = xyz[2]

            val rC = 0.401288 * x + 0.650173 * y - 0.051461 * z
            val gC = -0.250268 * x + 1.204414 * y + 0.045854 * z
            val bC = -0.002079 * x + 0.048952 * y + 0.953127 * z

            val rD = vc.rgbD[0] * rC
            val gD = vc.rgbD[1] * gC
            val bD = vc.rgbD[2] * bC

            val rAF = (vc.fl * abs(rD) / 100.0).pow(0.42)
            val gAF = (vc.fl * abs(gD) / 100.0).pow(0.42)
            val bAF = (vc.fl * abs(bD) / 100.0).pow(0.42)
            val rA = MathUtils.signum(rD) * 400.0 * rAF / (rAF + 27.13)
            val gA = MathUtils.signum(gD) * 400.0 * gAF / (gAF + 27.13)
            val bA = MathUtils.signum(bD) * 400.0 * bAF / (bAF + 27.13)

            val a = (11.0 * rA + -12.0 * gA + bA) / 11.0
            val b = (rA + gA - 2.0 * bA) / 9.0
            val u = (20.0 * rA + 20.0 * gA + 21.0 * bA) / 20.0
            val p2 = (40.0 * rA + 20.0 * gA + bA) / 20.0

            val atanDegrees = atan2(b, a) * 180.0 / PI
            val hue = when {
                atanDegrees < 0.0 -> atanDegrees + 360.0
                atanDegrees >= 360.0 -> atanDegrees - 360.0
                else -> atanDegrees
            }

            val ac = p2 * vc.nbb
            val j = 100.0 * (ac / vc.aw).pow(vc.c * vc.z)

            val huePrime = if (hue < 20.14) hue + 360.0 else hue
            val eHue = 0.25 * (cos(huePrime * PI / 180.0 + 2.0) + 3.8)
            val p1 = 50000.0 / 13.0 * eHue * vc.nC * vc.ncb
            val t = p1 * sqrt(a * a + b * b) / (u + 0.305)
            val alpha = t.pow(0.9) * (1.64 - 0.29.pow(vc.backgroundYTowhitePointY)).pow(0.73)
            return hue to (alpha * sqrt(j / 100.0))
        }
    }
}

class TonalPalette private constructor(
    val hue: Double,
    val chroma: Double,
) {
    private val cache = HashMap<Int, Int>()

    fun get(tone: Int): Int =
        cache.getOrPut(tone) { Hct.from(hue, chroma, tone.toDouble()).toInt() }

    fun getHct(tone: Double): Hct = Hct.from(hue, chroma, tone)

    companion object {
        fun of(hue: Double, chroma: Double): TonalPalette = TonalPalette(hue, chroma)
        fun fromHct(hct: Hct): TonalPalette = TonalPalette(hct.hue, hct.chroma)
    }
}

package com.prismui.hct

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal enum class Variant { Monochrome, TonalSpot, Content }

internal class DynamicScheme(
    val sourceColorHct: Hct,
    val variant: Variant,
    val isDark: Boolean,
    val primaryPalette: TonalPalette,
    val secondaryPalette: TonalPalette,
    val tertiaryPalette: TonalPalette,
    val neutralPalette: TonalPalette,
    val neutralVariantPalette: TonalPalette,
) {
    val sourceColorArgb: Int = sourceColorHct.toInt()
    val errorPalette: TonalPalette = TonalPalette.of(25.0, 84.0)

    companion object {
        fun content(sourceColorHct: Hct, isDark: Boolean): DynamicScheme = DynamicScheme(
            sourceColorHct = sourceColorHct,
            variant = Variant.Content,
            isDark = isDark,
            primaryPalette = TonalPalette.of(sourceColorHct.hue, sourceColorHct.chroma),
            secondaryPalette = TonalPalette.of(
                sourceColorHct.hue,
                max(sourceColorHct.chroma - 32.0, sourceColorHct.chroma * 0.5),
            ),
            tertiaryPalette = TonalPalette.fromHct(fixIfDisliked(analogue(sourceColorHct))),
            neutralPalette = TonalPalette.of(sourceColorHct.hue, sourceColorHct.chroma / 8.0),
            neutralVariantPalette = TonalPalette.of(
                sourceColorHct.hue,
                (sourceColorHct.chroma / 8.0) + 4.0,
            ),
        )

        fun tonalSpot(sourceColorHct: Hct, isDark: Boolean): DynamicScheme = DynamicScheme(
            sourceColorHct = sourceColorHct,
            variant = Variant.TonalSpot,
            isDark = isDark,
            primaryPalette = TonalPalette.of(sourceColorHct.hue, 36.0),
            secondaryPalette = TonalPalette.of(sourceColorHct.hue, 16.0),
            tertiaryPalette = TonalPalette.of(
                MathUtils.sanitizeDegreesDouble(sourceColorHct.hue + 60.0),
                24.0,
            ),
            neutralPalette = TonalPalette.of(sourceColorHct.hue, 6.0),
            neutralVariantPalette = TonalPalette.of(sourceColorHct.hue, 8.0),
        )

        fun monochrome(sourceColorHct: Hct, isDark: Boolean): DynamicScheme = DynamicScheme(
            sourceColorHct = sourceColorHct,
            variant = Variant.Monochrome,
            isDark = isDark,
            primaryPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
            secondaryPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
            tertiaryPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
            neutralPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
            neutralVariantPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
        )
    }
}

internal fun fixIfDisliked(hct: Hct): Hct {
    val disliked = hct.hue.roundToInt() in 90..111 &&
        hct.chroma.roundToInt() > 16 &&
        hct.tone.roundToInt() < 65
    return if (disliked) Hct.from(hct.hue, hct.chroma, 70.0) else hct
}

private const val AnalogueDivisions = 6

private fun analogue(input: Hct): Hct {
    val hcts = Array(361) { hue -> Hct.from(hue.toDouble(), input.chroma, input.tone) }
    val temperatures = DoubleArray(361) { rawTemperature(hcts[it]) }
    val inputTemperature = rawTemperature(input)
    var coldest = inputTemperature
    var warmest = inputTemperature
    for (temp in temperatures) {
        if (temp < coldest) coldest = temp
        if (temp > warmest) warmest = temp
    }
    val range = warmest - coldest
    fun relative(hue: Int): Double = if (range == 0.0) 0.5 else (temperatures[hue] - coldest) / range

    val startHue = input.hue.roundToInt()
    var lastTemperature = relative(MathUtils.sanitizeDegreesInt(startHue))
    var total = 0.0
    for (i in 0 until 360) {
        val temperature = relative(MathUtils.sanitizeDegreesInt(startHue + i))
        total += abs(temperature - lastTemperature)
        lastTemperature = temperature
    }
    val step = total / AnalogueDivisions

    lastTemperature = relative(MathUtils.sanitizeDegreesInt(startHue))
    var travelled = 0.0
    for (addend in 1..360) {
        val hue = MathUtils.sanitizeDegreesInt(startHue + addend)
        val temperature = relative(hue)
        travelled += abs(temperature - lastTemperature)
        if (travelled >= step) return hcts[hue]
        lastTemperature = temperature
    }
    return hcts[MathUtils.sanitizeDegreesInt(startHue)]
}

private fun rawTemperature(color: Hct): Double {
    val lab = ColorUtils.labFromArgb(color.toInt())
    val hue = MathUtils.sanitizeDegreesDouble(atan2(lab[2], lab[1]) * 180.0 / PI)
    val chroma = sqrt(lab[1] * lab[1] + lab[2] * lab[2])
    return -0.5 + 0.02 * chroma.pow(1.07) *
        cos(MathUtils.sanitizeDegreesDouble(hue - 50.0) * PI / 180.0)
}

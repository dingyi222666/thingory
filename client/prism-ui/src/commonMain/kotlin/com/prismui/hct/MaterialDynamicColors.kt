package com.prismui.hct

import kotlin.math.abs
import kotlin.math.max

private fun isContent(scheme: DynamicScheme): Boolean = scheme.variant == Variant.Content
private fun isMonochrome(scheme: DynamicScheme): Boolean = scheme.variant == Variant.Monochrome

internal object MaterialDynamicColors {
    fun highestSurface(s: DynamicScheme): DynamicColor = if (s.isDark) surfaceBright else surfaceDim

    val surface = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 6.0 else 98.0 },
        isBackground = true,
    )

    val surfaceDim = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 6.0 else 87.0 },
        isBackground = true,
    )

    val surfaceBright = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 24.0 else 98.0 },
        isBackground = true,
    )

    val surfaceContainerLowest = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 4.0 else 100.0 },
        isBackground = true,
    )

    val surfaceContainerLow = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 10.0 else 96.0 },
        isBackground = true,
    )

    val surfaceContainer = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 12.0 else 94.0 },
        isBackground = true,
    )

    val surfaceContainerHigh = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 17.0 else 92.0 },
        isBackground = true,
    )

    val surfaceContainerHighest = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 22.0 else 90.0 },
        isBackground = true,
    )

    val onSurface = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 90.0 else 10.0 },
        background = ::highestSurface,
        contrast = 7.0,
    )

    val onSurfaceVariant = DynamicColor(
        palette = { it.neutralVariantPalette },
        tone = { if (it.isDark) 80.0 else 30.0 },
        background = ::highestSurface,
        contrast = 4.5,
    )

    val inverseSurface = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 90.0 else 20.0 },
    )

    val inverseOnSurface = DynamicColor(
        palette = { it.neutralPalette },
        tone = { if (it.isDark) 20.0 else 95.0 },
        background = { inverseSurface },
        contrast = 7.0,
    )

    val outline = DynamicColor(
        palette = { it.neutralVariantPalette },
        tone = { if (it.isDark) 60.0 else 50.0 },
        background = ::highestSurface,
        contrast = 3.0,
    )

    val outlineVariant = DynamicColor(
        palette = { it.neutralVariantPalette },
        tone = { if (it.isDark) 30.0 else 80.0 },
        background = ::highestSurface,
        contrast = 1.0,
    )

    val shadow = DynamicColor(palette = { it.neutralPalette }, tone = { 0.0 })
    val scrim = DynamicColor(palette = { it.neutralPalette }, tone = { 0.0 })

    val primary: DynamicColor = DynamicColor(
        palette = { it.primaryPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 100.0 else 0.0
                else -> if (s.isDark) 80.0 else 40.0
            }
        },
        isBackground = true,
        background = ::highestSurface,
        contrast = 4.5,
        toneDeltaPair = { ToneDeltaPair(primaryContainer, primary, 10.0, TonePolarity.Nearer, false) },
    )

    val onPrimary = DynamicColor(
        palette = { it.primaryPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 10.0 else 90.0
                else -> if (s.isDark) 20.0 else 100.0
            }
        },
        background = { primary },
        contrast = 7.0,
    )

    val primaryContainer: DynamicColor = DynamicColor(
        palette = { it.primaryPalette },
        tone = { s ->
            when {
                isContent(s) -> s.sourceColorHct.tone
                isMonochrome(s) -> if (s.isDark) 85.0 else 25.0
                else -> if (s.isDark) 30.0 else 90.0
            }
        },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = { ToneDeltaPair(primaryContainer, primary, 10.0, TonePolarity.Nearer, false) },
    )

    val onPrimaryContainer = DynamicColor(
        palette = { it.primaryPalette },
        tone = { s ->
            when {
                isContent(s) -> DynamicColor.foregroundTone(primaryContainer.tone(s), 4.5)
                isMonochrome(s) -> if (s.isDark) 0.0 else 100.0
                else -> if (s.isDark) 90.0 else 30.0
            }
        },
        background = { primaryContainer },
        contrast = 4.5,
    )

    val inversePrimary = DynamicColor(
        palette = { it.primaryPalette },
        tone = { if (it.isDark) 40.0 else 80.0 },
        background = { inverseSurface },
        contrast = 4.5,
    )

    val secondary: DynamicColor = DynamicColor(
        palette = { it.secondaryPalette },
        tone = { if (it.isDark) 80.0 else 40.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 4.5,
        toneDeltaPair = { ToneDeltaPair(secondaryContainer, secondary, 10.0, TonePolarity.Nearer, false) },
    )

    val secondaryContainer: DynamicColor = DynamicColor(
        palette = { it.secondaryPalette },
        tone = { s ->
            val initialTone = if (s.isDark) 30.0 else 90.0
            when {
                isMonochrome(s) -> if (s.isDark) 30.0 else 85.0
                !isContent(s) -> initialTone
                else -> findDesiredChromaByTone(
                    s.secondaryPalette.hue,
                    s.secondaryPalette.chroma,
                    initialTone,
                    !s.isDark,
                )
            }
        },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = { ToneDeltaPair(secondaryContainer, secondary, 10.0, TonePolarity.Nearer, false) },
    )

    val onSecondaryContainer = DynamicColor(
        palette = { it.secondaryPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 90.0 else 10.0
                !isContent(s) -> if (s.isDark) 90.0 else 30.0
                else -> DynamicColor.foregroundTone(secondaryContainer.tone(s), 4.5)
            }
        },
        background = { secondaryContainer },
        contrast = 4.5,
    )

    val tertiary: DynamicColor = DynamicColor(
        palette = { it.tertiaryPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 90.0 else 25.0
                else -> if (s.isDark) 80.0 else 40.0
            }
        },
        isBackground = true,
        background = ::highestSurface,
        contrast = 4.5,
        toneDeltaPair = { ToneDeltaPair(tertiaryContainer, tertiary, 10.0, TonePolarity.Nearer, false) },
    )

    val tertiaryContainer: DynamicColor = DynamicColor(
        palette = { it.tertiaryPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 60.0 else 49.0
                !isContent(s) -> if (s.isDark) 30.0 else 90.0
                else -> fixIfDisliked(s.tertiaryPalette.getHct(s.sourceColorHct.tone)).tone
            }
        },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = { ToneDeltaPair(tertiaryContainer, tertiary, 10.0, TonePolarity.Nearer, false) },
    )

    val onTertiaryContainer = DynamicColor(
        palette = { it.tertiaryPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 0.0 else 100.0
                !isContent(s) -> if (s.isDark) 90.0 else 30.0
                else -> DynamicColor.foregroundTone(tertiaryContainer.tone(s), 4.5)
            }
        },
        background = { tertiaryContainer },
        contrast = 4.5,
    )

    val error: DynamicColor = DynamicColor(
        palette = { it.errorPalette },
        tone = { if (it.isDark) 80.0 else 40.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 4.5,
        toneDeltaPair = { ToneDeltaPair(errorContainer, error, 10.0, TonePolarity.Nearer, false) },
    )

    val onError = DynamicColor(
        palette = { it.errorPalette },
        tone = { if (it.isDark) 20.0 else 100.0 },
        background = { error },
        contrast = 7.0,
    )

    val errorContainer: DynamicColor = DynamicColor(
        palette = { it.errorPalette },
        tone = { if (it.isDark) 30.0 else 90.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = { ToneDeltaPair(errorContainer, error, 10.0, TonePolarity.Nearer, false) },
    )

    val onErrorContainer = DynamicColor(
        palette = { it.errorPalette },
        tone = { s ->
            when {
                isMonochrome(s) -> if (s.isDark) 90.0 else 10.0
                else -> if (s.isDark) 90.0 else 30.0
            }
        },
        background = { errorContainer },
        contrast = 4.5,
    )

    val primaryFixed: DynamicColor = DynamicColor(
        palette = { it.primaryPalette },
        tone = { if (isMonochrome(it)) 40.0 else 90.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = { ToneDeltaPair(primaryFixed, primaryFixedDim, 10.0, TonePolarity.Lighter, true) },
    )

    val primaryFixedDim: DynamicColor = DynamicColor(
        palette = { it.primaryPalette },
        tone = { if (isMonochrome(it)) 30.0 else 80.0 },
        isBackground = true,
        background = ::highestSurface,
        contrast = 1.0,
        toneDeltaPair = { ToneDeltaPair(primaryFixed, primaryFixedDim, 10.0, TonePolarity.Lighter, true) },
    )

    private fun findDesiredChromaByTone(
        hue: Double,
        chroma: Double,
        tone: Double,
        byDecreasingTone: Boolean,
    ): Double {
        var answer = tone
        var closestToChroma = Hct.from(hue, chroma, tone)
        if (closestToChroma.chroma < chroma) {
            var chromaPeak = closestToChroma.chroma
            while (closestToChroma.chroma < chroma) {
                answer += if (byDecreasingTone) -1.0 else 1.0
                val potentialSolution = Hct.from(hue, chroma, answer)
                if (chromaPeak > potentialSolution.chroma) break
                if (abs(potentialSolution.chroma - chroma) < 0.4) break
                if (abs(potentialSolution.chroma - chroma) < abs(closestToChroma.chroma - chroma)) {
                    closestToChroma = potentialSolution
                }
                chromaPeak = max(chromaPeak, potentialSolution.chroma)
            }
        }
        return answer
    }
}

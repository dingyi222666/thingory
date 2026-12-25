package com.prismui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.prismui.hct.DynamicColor
import com.prismui.hct.DynamicScheme
import com.prismui.hct.Hct
import com.prismui.hct.MaterialDynamicColors
import com.prismui.hct.MathUtils
import com.prismui.hct.TonalPalette
import com.prismui.hct.Variant
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

enum class ColorStyle {
    Vivid,
    Tinted,
    Soft,
    Monochrome;

    internal val variant: Variant
        get() = when (this) {
            Vivid, Tinted -> Variant.Content
            Soft -> Variant.TonalSpot
            Monochrome -> Variant.Monochrome
        }
}

enum class GlyphTone { Connection, Data, Settings, System }

@Immutable
data class GlyphFill(val plate: Color, val ink: Color)

@Immutable
class GlyphFills private constructor(private val fills: List<GlyphFill>) {
    constructor(provider: (GlyphTone) -> GlyphFill) : this(GlyphTone.entries.map(provider))

    fun of(tone: GlyphTone): GlyphFill = fills[tone.ordinal]

    override fun equals(other: Any?): Boolean = other is GlyphFills && other.fills == fills

    override fun hashCode(): Int = fills.hashCode()

    companion object {
        fun lerp(a: GlyphFills, b: GlyphFills, t: Float): GlyphFills {
            if (a === b) return a
            return GlyphFills { tone ->
                val fa = a.of(tone)
                val fb = b.of(tone)
                GlyphFill(lerp(fa.plate, fb.plate, t), lerp(fa.ink, fb.ink, t))
            }
        }
    }
}

@Immutable
data class StatusFills(
    val success: Color,
    val onSuccess: Color,
    val warning: Color,
    val onWarning: Color,
    val error: Color,
    val onError: Color,
) {
    companion object {
        private val vividLight: StatusFills by lazy { buildVividFills(dark = false) }
        private val vividDark: StatusFills by lazy { buildVividFills(dark = true) }

        fun vivid(isDark: Boolean): StatusFills = if (isDark) vividDark else vividLight

        fun lerp(a: StatusFills, b: StatusFills, t: Float): StatusFills =
            if (a === b) a else StatusFills(
                success = lerp(a.success, b.success, t),
                onSuccess = lerp(a.onSuccess, b.onSuccess, t),
                warning = lerp(a.warning, b.warning, t),
                onWarning = lerp(a.onWarning, b.onWarning, t),
                error = lerp(a.error, b.error, t),
                onError = lerp(a.onError, b.onError, t),
            )
    }
}

@Immutable
data class PrismColorScheme(
    val isDark: Boolean,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val primaryFixed: Color,
    val secondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceBright: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    val shadow: Color,
    val scrim: Color,
    val inverseSurface: Color,
    val onInverseSurface: Color,
    val inversePrimary: Color,
    val glyphFills: GlyphFills,
    val statusFills: StatusFills,
) {
    val chromeSurface: Color
        get() = if (isDark) surfaceContainerLow else surfaceContainerHighest

    val alertScrim: Color
        get() = scrim.copy(alpha = if (isDark) 0.48f else 0.20f)

    val modalScrim: Color
        get() = alertScrim

    val destructive: Color
        get() = Color(if (isDark) 0xFFFF4245 else 0xFFFF383C)

    val success: Color
        get() = toneOf(SuccessPalette, 40, 80)

    val successFill: Color
        get() = statusFills.success

    val onSuccessFill: Color
        get() = statusFills.onSuccess

    val successContainer: Color
        get() = toneOf(SuccessContainerPalette, 90, 30)

    val onSuccessContainer: Color
        get() = toneOf(SuccessPalette, 30, 90)

    val warning: Color
        get() = toneOf(WarningPalette, 40, 80)

    val warningFill: Color
        get() = statusFills.warning

    val onWarningFill: Color
        get() = statusFills.onWarning

    val warningContainer: Color
        get() = toneOf(WarningContainerPalette, 90, 30)

    val onWarningContainer: Color
        get() = toneOf(WarningPalette, 30, 90)

    val errorFill: Color
        get() = statusFills.error

    val onErrorFill: Color
        get() = statusFills.onError

    fun toPureBlack(enabled: Boolean): PrismColorScheme {
        if (!enabled || !isDark) return this
        val shift = surface.tone
        fun lower(c: Color) = c.shiftTone(-shift)
        return copy(
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = lower(surfaceContainerLow),
            surfaceContainer = lower(surfaceContainer),
            surfaceContainerHigh = lower(surfaceContainerHigh),
            surfaceContainerHighest = lower(surfaceContainerHighest),
            surfaceBright = lower(surfaceBright),
        )
    }

    val elevated: PrismColorScheme
        get() {
            if (!isDark) return this
            val lift = surfaceContainer.tone - surface.tone
            fun raise(c: Color) = c.shiftTone(lift)
            return copy(
                surface = surfaceContainer,
                surfaceBright = raise(surfaceBright),
                surfaceContainerLowest = raise(surfaceContainerLowest),
                surfaceContainerLow = raise(surfaceContainerLow),
                surfaceContainer = surfaceContainerHigh,
                surfaceContainerHigh = surfaceContainerHighest,
                surfaceContainerHighest = surfaceContainerHighest.shiftTone(
                    surfaceContainerHighest.tone - surfaceContainerHigh.tone,
                ),
            )
        }

    private fun toneOf(palette: TonalPalette, light: Int, dark: Int): Color =
        Color(palette.get(if (isDark) dark else light))

    companion object {
        fun fromSeed(
            seedColor: Color,
            isDark: Boolean = false,
            style: ColorStyle = ColorStyle.Vivid,
        ): PrismColorScheme = seededColorScheme(seedColor, isDark, style)

        fun lerp(a: PrismColorScheme, b: PrismColorScheme, t: Float): PrismColorScheme {
            if (a === b) return a
            return PrismColorScheme(
                isDark = if (t < 0.5f) a.isDark else b.isDark,
                primary = lerp(a.primary, b.primary, t),
                onPrimary = lerp(a.onPrimary, b.onPrimary, t),
                primaryContainer = lerp(a.primaryContainer, b.primaryContainer, t),
                onPrimaryContainer = lerp(a.onPrimaryContainer, b.onPrimaryContainer, t),
                primaryFixed = lerp(a.primaryFixed, b.primaryFixed, t),
                secondary = lerp(a.secondary, b.secondary, t),
                secondaryContainer = lerp(a.secondaryContainer, b.secondaryContainer, t),
                onSecondaryContainer = lerp(a.onSecondaryContainer, b.onSecondaryContainer, t),
                tertiary = lerp(a.tertiary, b.tertiary, t),
                tertiaryContainer = lerp(a.tertiaryContainer, b.tertiaryContainer, t),
                onTertiaryContainer = lerp(a.onTertiaryContainer, b.onTertiaryContainer, t),
                error = lerp(a.error, b.error, t),
                onError = lerp(a.onError, b.onError, t),
                errorContainer = lerp(a.errorContainer, b.errorContainer, t),
                onErrorContainer = lerp(a.onErrorContainer, b.onErrorContainer, t),
                surface = lerp(a.surface, b.surface, t),
                onSurface = lerp(a.onSurface, b.onSurface, t),
                surfaceBright = lerp(a.surfaceBright, b.surfaceBright, t),
                surfaceContainerLowest = lerp(a.surfaceContainerLowest, b.surfaceContainerLowest, t),
                surfaceContainerLow = lerp(a.surfaceContainerLow, b.surfaceContainerLow, t),
                surfaceContainer = lerp(a.surfaceContainer, b.surfaceContainer, t),
                surfaceContainerHigh = lerp(a.surfaceContainerHigh, b.surfaceContainerHigh, t),
                surfaceContainerHighest = lerp(a.surfaceContainerHighest, b.surfaceContainerHighest, t),
                onSurfaceVariant = lerp(a.onSurfaceVariant, b.onSurfaceVariant, t),
                outline = lerp(a.outline, b.outline, t),
                outlineVariant = lerp(a.outlineVariant, b.outlineVariant, t),
                shadow = lerp(a.shadow, b.shadow, t),
                scrim = lerp(a.scrim, b.scrim, t),
                inverseSurface = lerp(a.inverseSurface, b.inverseSurface, t),
                onInverseSurface = lerp(a.onInverseSurface, b.onInverseSurface, t),
                inversePrimary = lerp(a.inversePrimary, b.inversePrimary, t),
                glyphFills = GlyphFills.lerp(a.glyphFills, b.glyphFills, t),
                statusFills = StatusFills.lerp(a.statusFills, b.statusFills, t),
            )
        }
    }
}

private const val SurfaceChroma = 3.0
private const val PaperChroma = 1.5
private const val TintDivisor = 6.0
private const val MaxTintChroma = 10.0
private const val PrimaryContainerChroma = 48.0
private const val StatusContainerChroma = 16.0
private const val DarkOnSurfaceTone = 97
private const val LightCardTone = 100.0
private const val DarkCardTone = 15.0
private const val DarkBlockTone = 21.0
private const val DarkInsetTone = 27.0
private const val MinAccentTone = 35.0
private const val MaxAccentTone = 60.0
private const val DarkAccentLift = 3.0
private const val MinDarkAccentTone = 50.0
private const val MaxDarkAccentTone = 75.0

private val SuccessPalette = TonalPalette.fromHct(Hct.fromInt(0xFF4CAF50.toInt()))
private val WarningPalette = TonalPalette.fromHct(Hct.fromInt(0xFFFF9800.toInt()))
private val SuccessContainerPalette =
    TonalPalette.of(SuccessPalette.hue, min(SuccessPalette.chroma, StatusContainerChroma))
private val WarningContainerPalette =
    TonalPalette.of(WarningPalette.hue, min(WarningPalette.chroma, StatusContainerChroma))

private data class Accent(val primary: Color, val onPrimary: Color)

private fun buildAccent(seedColor: Color, seed: Hct, isDark: Boolean): Accent {
    val tone = if (isDark) {
        (seed.tone + DarkAccentLift).coerceIn(MinDarkAccentTone, MaxDarkAccentTone)
    } else {
        seed.tone.coerceIn(MinAccentTone, MaxAccentTone)
    }
    val primary = if (tone == seed.tone) {
        seedColor
    } else {
        Color(Hct.from(seed.hue, seed.chroma, tone).toInt())
    }
    val onPrimary = if (tone <= MaxAccentTone) {
        Color.White
    } else {
        Color(TonalPalette.of(seed.hue, seed.chroma).get(10))
    }
    return Accent(primary, onPrimary)
}

private fun buildVividFills(dark: Boolean): StatusFills {
    fun of(seed: Long): Accent {
        val argb = seed.toInt()
        return buildAccent(Color(argb), Hct.fromInt(argb), dark)
    }
    val success = of(0xFF34C759)
    val warning = of(0xFFFF8D28)
    val error = of(0xFFFF383C)
    return StatusFills(
        success = success.primary,
        onSuccess = success.onPrimary,
        warning = warning.primary,
        onWarning = warning.onPrimary,
        error = error.primary,
        onError = error.onPrimary,
    )
}

private var lastScheme: DynamicScheme? = null

private fun dynamicSchemeFor(source: Hct, isDark: Boolean, style: ColorStyle): DynamicScheme {
    val last = lastScheme
    val scheme = if (last != null && last.sourceColorArgb == source.toInt() && last.variant == style.variant) {
        DynamicScheme(
            sourceColorHct = source,
            variant = last.variant,
            isDark = isDark,
            primaryPalette = last.primaryPalette,
            secondaryPalette = last.secondaryPalette,
            tertiaryPalette = last.tertiaryPalette,
            neutralPalette = last.neutralPalette,
            neutralVariantPalette = last.neutralVariantPalette,
        )
    } else {
        when (style) {
            ColorStyle.Vivid, ColorStyle.Tinted -> DynamicScheme.content(source, isDark)
            ColorStyle.Soft -> DynamicScheme.tonalSpot(source, isDark)
            ColorStyle.Monochrome -> DynamicScheme.monochrome(source, isDark)
        }
    }
    lastScheme = scheme
    return scheme
}

private fun buildGlyphFills(
    seed: Hct,
    scheme: DynamicScheme,
    primary: Color,
    onPrimary: Color,
): GlyphFills {
    if (scheme.variant == Variant.Monochrome) {
        val shift = ((seed.tone - 50.0) / 10.0).coerceIn(-2.0, 2.0)
        fun shade(light: Double, dark: Double): GlyphFill = GlyphFill(
            plate = Color(Hct.from(seed.hue, 6.0, (if (scheme.isDark) dark else light) + shift).toInt()),
            ink = if (scheme.isDark) Color.Black else Color.White,
        )
        return GlyphFills { tone ->
            when (tone) {
                GlyphTone.Connection -> shade(12.0, 95.0)
                GlyphTone.Data -> shade(29.0, 82.0)
                GlyphTone.Settings -> shade(45.0, 69.0)
                GlyphTone.System -> shade(58.0, 56.0)
            }
        }
    }

    val main = Hct.fromInt(primary.toArgb())
    val chroma = main.chroma.coerceIn(32.0, 100.0)
    val inkTone = if (scheme.variant == Variant.TonalSpot) 20.0 else 10.0
    fun fill(hue: Double, c: Double, tone: Double): GlyphFill = GlyphFill(
        plate = Color(Hct.from(hue, c, tone).toInt()),
        ink = if (onPrimary == Color.White) onPrimary else Color(Hct.from(hue, c, inkTone).toInt()),
    )

    fun rotated(offset: Double): GlyphFill {
        val hue = MathUtils.sanitizeDegreesDouble(seed.hue + offset)
        val errorHue = scheme.errorPalette.hue
        val distance = MathUtils.sanitizeDegreesDouble(hue - errorHue + 180.0) - 180.0
        val safeHue = if (abs(distance) < 35.0) {
            MathUtils.sanitizeDegreesDouble(errorHue + sign(offset) * 45.0)
        } else {
            hue
        }
        return fill(safeHue, chroma, main.tone)
    }

    val neutralTone = if (main.chroma < 24.0) {
        main.tone + (if (onPrimary == Color.White) -14.0 else 14.0)
    } else {
        main.tone
    }
    return GlyphFills { tone ->
        when (tone) {
            GlyphTone.Connection -> GlyphFill(primary, onPrimary)
            GlyphTone.Data -> rotated(108.0)
            GlyphTone.Settings -> rotated(-60.0)
            GlyphTone.System -> fill(seed.hue, min(chroma / 4.0, 12.0), neutralTone)
        }
    }
}

fun seededColorScheme(
    seedColor: Color,
    isDark: Boolean,
    style: ColorStyle = ColorStyle.Vivid,
): PrismColorScheme {
    val source = Hct.fromInt(seedColor.toArgb())
    val scheme = dynamicSchemeFor(source, isDark, style)
    val primaryPalette = scheme.primaryPalette
    val container = TonalPalette.of(
        primaryPalette.hue,
        min(primaryPalette.chroma, PrimaryContainerChroma),
    )
    val tint = if (style == ColorStyle.Tinted) min(source.chroma / TintDivisor, MaxTintChroma) else null

    fun neutral(
        role: DynamicColor,
        maxChroma: Double,
        darkTone: Double? = null,
        lightTone: Double? = null,
    ): Color {
        val palette = role.palette(scheme)
        val overrideTone = if (isDark) darkTone else lightTone
        return Color(
            Hct.from(
                palette.hue,
                tint ?: min(palette.chroma, maxChroma),
                overrideTone ?: role.getTone(scheme),
            ).toInt(),
        )
    }

    fun role(color: DynamicColor): Color = Color(color.getArgb(scheme))

    val paperChroma = if (isDark) SurfaceChroma else PaperChroma
    val accent = when (style) {
        ColorStyle.Vivid, ColorStyle.Tinted -> buildAccent(seedColor, source, isDark)
        ColorStyle.Soft, ColorStyle.Monochrome -> null
    }
    val primaryColor = accent?.primary ?: role(MaterialDynamicColors.primary)
    val onPrimary = accent?.onPrimary ?: role(MaterialDynamicColors.onPrimary)

    return PrismColorScheme(
        isDark = isDark,
        primary = primaryColor,
        onPrimary = onPrimary,
        glyphFills = buildGlyphFills(source, scheme, primaryColor, onPrimary),
        primaryContainer = Color(container.get(if (isDark) 30 else 90)),
        onPrimaryContainer = Color(container.get(if (isDark) 90 else 30)),
        primaryFixed = role(MaterialDynamicColors.primaryFixed),
        secondary = role(MaterialDynamicColors.secondary),
        secondaryContainer = role(MaterialDynamicColors.secondaryContainer),
        onSecondaryContainer = role(MaterialDynamicColors.onSecondaryContainer),
        tertiary = role(MaterialDynamicColors.tertiary),
        tertiaryContainer = role(MaterialDynamicColors.tertiaryContainer),
        onTertiaryContainer = role(MaterialDynamicColors.onTertiaryContainer),
        error = role(MaterialDynamicColors.error),
        onError = role(MaterialDynamicColors.onError),
        errorContainer = role(MaterialDynamicColors.errorContainer),
        onErrorContainer = role(MaterialDynamicColors.onErrorContainer),
        outline = role(MaterialDynamicColors.outline),
        onSurface = if (isDark) {
            Color(MaterialDynamicColors.onSurface.palette(scheme).get(DarkOnSurfaceTone))
        } else {
            role(MaterialDynamicColors.onSurface)
        },
        onSurfaceVariant = role(MaterialDynamicColors.onSurfaceVariant),
        inverseSurface = role(MaterialDynamicColors.inverseSurface),
        onInverseSurface = role(MaterialDynamicColors.inverseOnSurface),
        inversePrimary = role(MaterialDynamicColors.inversePrimary),
        shadow = role(MaterialDynamicColors.shadow),
        scrim = role(MaterialDynamicColors.scrim),
        surface = neutral(MaterialDynamicColors.surface, paperChroma),
        surfaceBright = neutral(MaterialDynamicColors.surfaceBright, paperChroma, lightTone = LightCardTone),
        surfaceContainerLowest = neutral(MaterialDynamicColors.surfaceContainerLowest, SurfaceChroma),
        surfaceContainerLow = neutral(MaterialDynamicColors.surfaceContainerLow, SurfaceChroma),
        surfaceContainer = neutral(MaterialDynamicColors.surfaceContainer, SurfaceChroma, DarkCardTone),
        surfaceContainerHigh = neutral(MaterialDynamicColors.surfaceContainerHigh, SurfaceChroma, DarkBlockTone),
        surfaceContainerHighest = neutral(MaterialDynamicColors.surfaceContainerHighest, SurfaceChroma, DarkInsetTone),
        outlineVariant = neutral(MaterialDynamicColors.outlineVariant, 4.0),
        statusFills = if (accent == null) {
            StatusFills(
                success = Color(SuccessPalette.get(if (isDark) 80 else 40)),
                onSuccess = Color(SuccessPalette.get(if (isDark) 20 else 100)),
                warning = Color(WarningPalette.get(if (isDark) 80 else 40)),
                onWarning = Color(WarningPalette.get(if (isDark) 20 else 100)),
                error = role(MaterialDynamicColors.error),
                onError = role(MaterialDynamicColors.onError),
            )
        } else {
            StatusFills.vivid(isDark)
        },
    )
}

val Color.tone: Double
    get() = Hct.fromInt(toArgb()).tone

fun Color.shiftTone(delta: Double): Color {
    val hct = Hct.fromInt(toArgb())
    return Color(Hct.from(hct.hue, hct.chroma, (hct.tone + delta).coerceIn(0.0, 100.0)).toInt())
}

fun Color.toHex(): String {
    val argb = toArgb()
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    fun hex2(v: Int) = v.toString(16).padStart(2, '0').uppercase()
    return "#${hex2(r)}${hex2(g)}${hex2(b)}"
}

val Color.opacity80: Color get() = copy(alpha = 0.80f)
val Color.opacity60: Color get() = copy(alpha = 0.60f)
val Color.opacity50: Color get() = copy(alpha = 0.50f)
val Color.opacity38: Color get() = copy(alpha = 0.38f)
val Color.opacity30: Color get() = copy(alpha = 0.30f)
val Color.opacity15: Color get() = copy(alpha = 0.15f)
val Color.opacity12: Color get() = copy(alpha = 0.12f)
val Color.opacity10: Color get() = copy(alpha = 0.10f)

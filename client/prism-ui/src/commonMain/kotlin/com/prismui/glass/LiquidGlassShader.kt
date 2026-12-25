package com.prismui.glass

import androidx.compose.runtime.compositionLocalOf
import com.kyant.backdrop.Backdrop

val LocalLiquidGlassBackdrop = compositionLocalOf<Backdrop?> { null }

internal enum class LiquidGlassApiTier {
    /** Android 13+ (API 33+) and iOS/Skiko: full AGSL/SkSL lens refraction + blur + vibrancy. */
    FullAgsl,

    /** Android 12 (API 31–32): GPU RenderEffect blur + vibrancy + highlight without AGSL lens. */
    BlurOnly,

    /** Android 7–11 (API 24–30): frosted Canvas fallback with no RenderEffect dependency. */
    Fallback,
}

internal expect fun liquidGlassApiTier(): LiquidGlassApiTier

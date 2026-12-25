package com.prismui.glass

import android.os.Build

internal actual fun liquidGlassApiTier(): LiquidGlassApiTier = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> LiquidGlassApiTier.FullAgsl
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> LiquidGlassApiTier.BlurOnly
    else -> LiquidGlassApiTier.Fallback
}

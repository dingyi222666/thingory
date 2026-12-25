package com.thingory.core.designsystem

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberSystemWallpaperSeedColorArgb(): Long? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) {
        runCatching {
            val argb = context.getColor(android.R.color.system_accent1_500)
            val masked = argb.toLong() and 0xFFFFFFFFL
            masked.takeIf { (it ushr 24) != 0L }
        }.getOrNull()
    }
}

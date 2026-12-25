package com.thingory.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSBundle

internal actual fun currentAppPlatform(): AppPlatform = AppPlatform.IOS

@Composable
internal actual fun rememberAppVersionName(): String = remember {
    (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String)
        ?.trim()
        ?.removePrefix("v")
        ?.removePrefix("V")
        ?.takeIf { it.isNotEmpty() }
        ?: FALLBACK_APP_VERSION
}

package com.thingory.feature.settings

import androidx.compose.runtime.Composable

internal const val FALLBACK_APP_VERSION = "0.1.1"

internal enum class AppPlatform {
    ANDROID,
    IOS,
}

/** 当前运行平台（用于匹配对应 GitHub Release 安装包资产）。 */
internal expect fun currentAppPlatform(): AppPlatform

/** 读取当前应用的真实版本名（Android: PackageInfo.versionName；iOS: CFBundleShortVersionString）。 */
@Composable
internal expect fun rememberAppVersionName(): String

package com.thingory.core.designsystem

import androidx.compose.runtime.Composable

/**
 * 读取系统 MD3 动态壁纸主种子色（ARGB）。
 * Android 12+ (API 31+) 读取系统 Monet `android.R.color.system_accent1_500`；
 * Android < 12 或 iOS 返回 null，自动回退默认森林绿。
 */
@Composable
expect fun rememberSystemWallpaperSeedColorArgb(): Long?

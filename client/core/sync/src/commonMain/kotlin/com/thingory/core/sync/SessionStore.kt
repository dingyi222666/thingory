package com.thingory.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences

/** 会话库文件名（DataStore 要求 .preferences_pb 扩展）。 */
internal const val SESSION_STORE_FILE_NAME: String = "thingory.session.preferences_pb"

/**
 * 会话 Preferences DataStore 工厂（进程内只允许创建一个实例 —— 由 Koin single 保证）。
 * expect/actual：android 走经典 File 形态 create()（无 okio 依赖）；
 * ios 走 createWithPath（okio 仅进 iosMain）。
 * 文件损坏时清空重来（会话数据可重建，优于抛异常卡启动）。
 */
expect fun createSessionDataStore(): DataStore<Preferences>

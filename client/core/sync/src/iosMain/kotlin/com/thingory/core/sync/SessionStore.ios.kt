package com.thingory.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.cinterop.ExperimentalForeignApi
import okio.toPath
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

/** iOS：沙盒 Documents 目录下的会话库（okio 依赖仅进 iosMain）。 */
@OptIn(ExperimentalForeignApi::class)
actual fun createSessionDataStore(): DataStore<Preferences> {
    val documents = NSFileManager.defaultManager
        .URLsForDirectory(NSDocumentDirectory, NSUserDomainMask)
        .first()
    val path = requireNotNull(documents?.path) { "无法定位 Documents 目录" }
    return PreferenceDataStoreFactory.createWithPath(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { "$path/$SESSION_STORE_FILE_NAME".toPath() },
    )
}

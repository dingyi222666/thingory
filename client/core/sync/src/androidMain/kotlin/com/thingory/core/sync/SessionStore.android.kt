package com.thingory.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.thingory.core.database.applicationContextOrNull
import java.io.File

/** Android：应用私有 filesDir 下的会话库（context 由 initDatabaseContext 注入，Room 共用）。 */
actual fun createSessionDataStore(): DataStore<Preferences> {
    val context = applicationContextOrNull()
        ?: error("必须先调用 initDatabaseContext(context)（ThingoryApplication.onCreate 处）")
    return PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { File(context.filesDir, SESSION_STORE_FILE_NAME) },
    )
}

package com.thingory.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase

/** 进程级 Application Context，供 databaseBuilder 使用。 */
private var appContext: Context? = null

/**
 * 在平台入口调用一次（已迁到 ThingoryApplication.onCreate，见 :androidApp）。
 * 同时供 core:sync 的 DataStore 路径解析复用（见 applicationContextOrNull）。
 */
fun initDatabaseContext(context: Context) {
    appContext = context.applicationContext
}

/** 读取 [initDatabaseContext] 注入的 Application Context；未注入时返回 null。 */
fun applicationContextOrNull(): Context? = appContext

actual fun appDatabaseBuilder(dbFileName: String): RoomDatabase.Builder<AppDatabase> {
    val context = checkNotNull(appContext) {
        "必须先调用 initDatabaseContext(context)（ThingoryApplication.onCreate 处）"
    }
    return Room.databaseBuilder(context, AppDatabase::class.java, dbFileName)
}

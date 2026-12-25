package com.thingory.core.database

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import platform.Foundation.NSHomeDirectory

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
actual fun appDatabaseBuilder(dbFileName: String): RoomDatabase.Builder<AppDatabase> {
    val dbFilePath = NSHomeDirectory() + "/Documents/" + dbFileName
    return Room.databaseBuilder<AppDatabase>(
        name = dbFilePath,
        // AppDatabase::class.instantiateImpl() 为 Room（KSP）生成的扩展函数
        factory = { AppDatabase::class.instantiateImpl() },
    )
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
}

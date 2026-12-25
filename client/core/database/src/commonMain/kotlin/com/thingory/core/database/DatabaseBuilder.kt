package com.thingory.core.database

import androidx.room.RoomDatabase

/**
 * databaseBuilder 的 expect/actual 约定：
 *
 * - android：用系统 SQLite，`Room.databaseBuilder(context, AppDatabase::class.java, name)`；
 *   Context 无法在 common 拿到，由 Android 侧入口先调 [initDatabaseContext] 注入（见 androidMain）。
 * - ios：用 androidx.sqlite:sqlite-bundled 的 [BundledSQLiteDriver]（2.6.2，与 Room 2.8.4
 *   配套，见 toml），数据库文件放沙盒 Documents 目录。
 *
 * 统一签名：传入库文件名，返回 Builder；最终 `.build()` 与 Koin 装配在 composeApp 侧完成（TODO）。
 */
expect fun appDatabaseBuilder(dbFileName: String = AppDatabase.DB_FILE_NAME): RoomDatabase.Builder<AppDatabase>

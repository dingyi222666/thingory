package com.thingory.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 用途型分类表（Room schema v0 → version = 1）。
 * 主键为服务端分类自增 id（shared.domain.Category 的 uuid 以字符串形式承载同一 id，
 * 转换点在 RoomTaxonomyRepository）。房间/标签实体待 W2 再建表（见 AppDatabase 注释）。
 */
@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: Int,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "sort_order", defaultValue = "100") val sortOrder: Int = 100,
)

package com.thingory.core.database

import androidx.room.TypeConverter

/** List<Int>（tagIds，服务端标签自增 id）↔ 逗号分隔字符串 的 Room 类型转换。 */
class TagIdsConverter {

    @TypeConverter
    fun fromList(value: List<Int>): String = value.joinToString(",")

    @TypeConverter
    fun toList(value: String): List<Int> =
        if (value.isEmpty()) emptyList() else value.split(",").map { it.toInt() }
}

package com.thingory.shared.domain

import kotlinx.serialization.Serializable

/**
 * 用途型分类（可改名重排）。
 * 注意：类名 `Room` 与 androidx.room 无导入冲突（本模块不依赖 Room），
 * 但在使用 androidx.room 的模块中同时导入两者时需注意歧义。
 */
@Serializable
data class Room(
    val uuid: String,
    val name: String,
    val sortOrder: Int = 0,
    val deletedAt: Long? = null,
)

@Serializable
data class Category(
    val uuid: String,
    val name: String,
    val sortOrder: Int = 100,
    val deletedAt: Long? = null,
)

@Serializable
data class Tag(
    val uuid: String,
    val name: String,
    val deletedAt: Long? = null,
)

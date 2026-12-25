package com.thingory.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** 分类 DAO（本地用途型分类，支持默认分类初始化与备份导出）。 */
@Dao
interface CategoryDao {

    @Query("SELECT * FROM categories ORDER BY sort_order ASC, id ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sort_order ASC, id ASC")
    suspend fun all(): List<CategoryEntity>

    @Upsert
    suspend fun upsertList(categories: List<CategoryEntity>)

    @Query("SELECT * FROM categories WHERE id = :id LIMIT 1")
    suspend fun byId(id: Int): CategoryEntity?

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteById(id: Int)

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int
}

package com.thingory.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** 物品 DAO（v0：基础 CRUD + 观察未删除列表；筛选/统计待 W3）。 */
@Dao
interface ItemDao {

    @Query("SELECT * FROM items WHERE deleted_at IS NULL ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE uuid = :uuid LIMIT 1")
    suspend fun byUuid(uuid: String): ItemEntity?

    @Upsert
    suspend fun upsert(items: List<ItemEntity>)

    /** 批量写入/更新物品（供自动整理 Agent 与历史回填单事务落库）。 */
    @Upsert
    suspend fun upsertBatch(items: List<ItemEntity>)

    /** 统计指定分类下的在役/未删除物品数。 */
    @Query("SELECT COUNT(*) FROM items WHERE deleted_at IS NULL AND category_id = :categoryId")
    suspend fun countByCategory(categoryId: Int): Int

    /** 将源分类下全部未删除物品批量迁移到目标分类，返回受影响行数。 */
    @Query(
        "UPDATE items SET category_id = :toCategoryId, updated_at = :updatedAt " +
            "WHERE deleted_at IS NULL AND category_id = :fromCategoryId",
    )
    suspend fun reassignCategory(fromCategoryId: Int, toCategoryId: Int, updatedAt: Long): Int

    /** 一次性读取全部未删除物品（按更新时间倒序）。 */
    @Query("SELECT * FROM items WHERE deleted_at IS NULL ORDER BY updated_at DESC")
    suspend fun allActive(): List<ItemEntity>

    /** 软删（墓碑），同步时随 updated_at 走 LWW。 */
    @Query("UPDATE items SET deleted_at = :deletedAt, updated_at = :updatedAt WHERE uuid = :uuid")
    suspend fun softDelete(uuid: String, updatedAt: Long, deletedAt: Long)

    /**
     * 全量物品（含软删墓碑）——同步 push 用（墓碑也要推送，server 端 LWW 裁决）。
     * 规格外新增的最小方法：observeAll 不含墓碑，无法满足 push「全部本地 items」。
     */
    @Query("SELECT * FROM items")
    suspend fun allIncludingDeleted(): List<ItemEntity>
}

package com.thingory.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** 生命周期事件 DAO（v0：按物品观察 + upsert + 删除）。 */
@Dao
interface ItemEventDao {

    /** 某物品的事件时间线，按 occurred_at 升序（NULL 排最前，展示层回落 created_at）。 */
    @Query("SELECT * FROM item_events WHERE item_uuid = :itemUuid ORDER BY occurred_at ASC")
    fun observeByItem(itemUuid: String): Flow<List<ItemEventEntity>>

    /** 观察全量事件（供家当页实时聚合净投入与日均成本）。 */
    @Query("SELECT * FROM item_events ORDER BY occurred_at ASC")
    fun observeAll(): Flow<List<ItemEventEntity>>

    @Upsert
    suspend fun upsertList(events: List<ItemEventEntity>)

    @Query("SELECT * FROM item_events WHERE uuid = :uuid LIMIT 1")
    suspend fun byUuid(uuid: String): ItemEventEntity?

    @Query("DELETE FROM item_events WHERE uuid = :uuid")
    suspend fun deleteByUuid(uuid: String)

    /**
     * 全量事件（同步 push 用：本地事件整体推给 server，按 results 记录拒绝数）。
     * 规格外新增的最小方法：push 需要全量而非按 item 观察。
     */
    @Query("SELECT * FROM item_events")
    suspend fun all(): List<ItemEventEntity>
}

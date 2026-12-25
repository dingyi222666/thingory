package com.thingory.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscriptionDao {

    /**
     * 有效订阅：下次扣费日升序（未记录的排最后），同日按更新时间倒序。
     * 列表页"最近要扣费的排最前"。
     */
    @Query(
        "SELECT * FROM subscriptions WHERE deleted_at IS NULL " +
            "ORDER BY (next_charge_at IS NULL), next_charge_at, updated_at DESC",
    )
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Upsert
    suspend fun upsert(subscription: SubscriptionEntity)

    @Upsert
    suspend fun upsertList(subscriptions: List<SubscriptionEntity>)

    /** 软删（墓碑），保留历史便于日后对账。 */
    @Query("UPDATE subscriptions SET deleted_at = :now, updated_at = :now WHERE uuid = :uuid")
    suspend fun softDelete(uuid: String, now: Long)

    /** 全量订阅（含软删墓碑），供本地统计与备份导出使用。 */
    @Query("SELECT * FROM subscriptions")
    suspend fun allIncludingDeleted(): List<SubscriptionEntity>
}

package com.thingory.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface StockDao {

    @Query("SELECT * FROM stock_items WHERE deleted_at IS NULL ORDER BY updated_at DESC")
    fun observeItems(): Flow<List<StockItemEntity>>

    @Query("SELECT * FROM stock_batches WHERE deleted_at IS NULL AND quantity > 0")
    fun observeActiveBatches(): Flow<List<StockBatchEntity>>

    @Query("SELECT * FROM stock_items WHERE uuid = :uuid LIMIT 1")
    suspend fun itemByUuid(uuid: String): StockItemEntity?

    @Query("SELECT * FROM stock_batches WHERE stock_item_uuid = :stockItemUuid AND deleted_at IS NULL AND quantity > 0")
    suspend fun activeBatchesByItem(stockItemUuid: String): List<StockBatchEntity>

    @Query("SELECT * FROM stock_batches WHERE uuid = :uuid LIMIT 1")
    suspend fun batchByUuid(uuid: String): StockBatchEntity?

    @Upsert
    suspend fun upsertItem(item: StockItemEntity)

    @Upsert
    suspend fun upsertItems(items: List<StockItemEntity>)

    @Upsert
    suspend fun upsertBatch(batch: StockBatchEntity)

    @Upsert
    suspend fun upsertBatches(batches: List<StockBatchEntity>)

    @Query("UPDATE stock_items SET updated_at = :now WHERE uuid = :uuid")
    suspend fun touchItem(uuid: String, now: Long)

    @Query("UPDATE stock_items SET last_unit_price_minor = :priceMinor, updated_at = :now WHERE uuid = :uuid")
    suspend fun updateItemLastPrice(uuid: String, priceMinor: Long, now: Long)

    @Query("UPDATE stock_batches SET deleted_at = :now, updated_at = :now WHERE uuid = :uuid")
    suspend fun softDeleteBatch(uuid: String, now: Long)

    @Query("UPDATE stock_batches SET deleted_at = :now, updated_at = :now WHERE stock_item_uuid = :stockItemUuid AND deleted_at IS NULL")
    suspend fun softDeleteBatchesByItem(stockItemUuid: String, now: Long)

    @Query("UPDATE stock_items SET deleted_at = :now, updated_at = :now WHERE uuid = :uuid")
    suspend fun softDeleteItem(uuid: String, now: Long)

    @Query("SELECT * FROM stock_items")
    suspend fun allItemsIncludingDeleted(): List<StockItemEntity>

    @Query("SELECT * FROM stock_batches")
    suspend fun allBatchesIncludingDeleted(): List<StockBatchEntity>
}

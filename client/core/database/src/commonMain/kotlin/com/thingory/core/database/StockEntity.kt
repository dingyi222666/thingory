package com.thingory.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "stock_items")
data class StockItemEntity(
    @PrimaryKey val uuid: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "unit") val unit: String,
    @ColumnInfo(name = "category_id") val categoryId: Int?,
    @ColumnInfo(name = "location") val location: String?,
    @ColumnInfo(name = "alert_days") val alertDays: Int,
    @ColumnInfo(name = "min_quantity") val minQuantity: Double?,
    @ColumnInfo(name = "last_unit_price_minor") val lastUnitPriceMinor: Long?,
    @ColumnInfo(name = "currency") val currency: String,
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "cover_image_uri") val coverImageUri: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(
    tableName = "stock_batches",
    indices = [
        Index(value = ["stock_item_uuid"]),
        Index(value = ["expires_at"]),
    ],
)
data class StockBatchEntity(
    @PrimaryKey val uuid: String,
    @ColumnInfo(name = "stock_item_uuid") val stockItemUuid: String,
    @ColumnInfo(name = "quantity") val quantity: Double,
    @ColumnInfo(name = "expires_at") val expiresAt: Long?,
    @ColumnInfo(name = "opened_at") val openedAt: Long?,
    @ColumnInfo(name = "purchased_at") val purchasedAt: Long?,
    @ColumnInfo(name = "unit_price_minor") val unitPriceMinor: Long?,
    @ColumnInfo(name = "location") val location: String?,
    @ColumnInfo(name = "note") val note: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

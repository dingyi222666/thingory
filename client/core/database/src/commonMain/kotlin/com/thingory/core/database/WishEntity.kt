package com.thingory.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "wishes")
data class WishEntity(
    @PrimaryKey val uuid: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "brand") val brand: String?,
    @ColumnInfo(name = "model") val model: String?,
    @ColumnInfo(name = "target_price_minor") val targetPriceMinor: Long?,
    @ColumnInfo(name = "currency") val currency: String,
    @ColumnInfo(name = "cover_image_uri") val coverImageUri: String?,
    @ColumnInfo(name = "product_url") val productUrl: String?,
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "last_compared_at") val lastComparedAt: Long?,
    @ColumnInfo(name = "best_price_minor") val bestPriceMinor: Long?,
    @ColumnInfo(name = "best_platform") val bestPlatform: String?,
    @ColumnInfo(name = "best_summary") val bestSummary: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(
    tableName = "wish_price_quotes",
    indices = [
        Index(value = ["wish_uuid"]),
    ],
)
data class WishPriceQuoteEntity(
    @PrimaryKey val uuid: String,
    @ColumnInfo(name = "wish_uuid") val wishUuid: String,
    @ColumnInfo(name = "platform") val platform: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "price_minor") val priceMinor: Long,
    @ColumnInfo(name = "currency") val currency: String,
    @ColumnInfo(name = "promo_note") val promoNote: String?,
    @ColumnInfo(name = "source_url") val sourceUrl: String?,
    @ColumnInfo(name = "source_kind") val sourceKind: String,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
)

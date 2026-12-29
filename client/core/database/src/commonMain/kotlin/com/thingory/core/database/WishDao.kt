package com.thingory.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface WishDao {

    @Query("SELECT * FROM wishes WHERE deleted_at IS NULL ORDER BY updated_at DESC")
    fun observeWishes(): Flow<List<WishEntity>>

    @Query("SELECT * FROM wishes WHERE uuid = :uuid AND deleted_at IS NULL LIMIT 1")
    fun observeWish(uuid: String): Flow<WishEntity?>

    @Query("SELECT * FROM wish_price_quotes ORDER BY fetched_at DESC")
    fun observeAllQuotes(): Flow<List<WishPriceQuoteEntity>>

    @Query("SELECT * FROM wish_price_quotes WHERE wish_uuid = :wishUuid ORDER BY fetched_at DESC")
    fun observeQuotesByWish(wishUuid: String): Flow<List<WishPriceQuoteEntity>>

    @Query("SELECT * FROM wishes WHERE uuid = :uuid LIMIT 1")
    suspend fun wishByUuid(uuid: String): WishEntity?

    @Query("SELECT * FROM wish_price_quotes WHERE wish_uuid = :wishUuid ORDER BY fetched_at DESC")
    suspend fun quotesByWish(wishUuid: String): List<WishPriceQuoteEntity>

    @Query("SELECT * FROM wish_price_quotes WHERE uuid = :uuid LIMIT 1")
    suspend fun quoteByUuid(uuid: String): WishPriceQuoteEntity?

    @Upsert
    suspend fun upsertWish(wish: WishEntity)

    @Upsert
    suspend fun upsertWishes(wishes: List<WishEntity>)

    @Upsert
    suspend fun upsertQuote(quote: WishPriceQuoteEntity)

    @Upsert
    suspend fun upsertQuotes(quotes: List<WishPriceQuoteEntity>)

    @Query("DELETE FROM wish_price_quotes WHERE uuid = :uuid")
    suspend fun deleteQuoteByUuid(uuid: String)

    @Query("DELETE FROM wish_price_quotes WHERE wish_uuid = :wishUuid")
    suspend fun deleteQuotesByWish(wishUuid: String)

    @Query("UPDATE wishes SET deleted_at = :now, updated_at = :now WHERE uuid = :uuid")
    suspend fun softDeleteWish(uuid: String, now: Long)

    @Query("SELECT * FROM wishes")
    suspend fun allWishesIncludingDeleted(): List<WishEntity>

    @Query("SELECT * FROM wish_price_quotes")
    suspend fun allQuotes(): List<WishPriceQuoteEntity>
}

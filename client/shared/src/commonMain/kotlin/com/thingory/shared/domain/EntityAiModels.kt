package com.thingory.shared.domain

import kotlinx.serialization.Serializable

@Serializable
data class RecognizedStockDraft(
    val name: String,
    val quantity: Double = 1.0,
    val unit: String = "个",
    val expiresAt: Long? = null,
    val productionDateMs: Long? = null,
    val shelfLifeDays: Int? = null,
    val unitPriceMinor: Long? = null,
    val currency: String = "CNY",
    val location: String? = null,
    val notes: String? = null,
)

@Serializable
data class RecognizedSubscriptionDraft(
    val name: String,
    val priceMinor: Long? = null,
    val currency: String = "CNY",
    val cycleMonths: Int = 1,
    val nextChargeAt: Long? = null,
    val notes: String? = null,
)

@Serializable
data class RecognizedWishDraft(
    val name: String,
    val brand: String? = null,
    val model: String? = null,
    val targetPriceMinor: Long? = null,
    val currency: String = "CNY",
    val productUrl: String? = null,
    val notes: String? = null,
    val searchQuery: String? = null,
)

@Serializable
data class RecognizedWishQuoteDraft(
    val platform: String,
    val title: String = "",
    val priceMinor: Long,
    val currency: String = "CNY",
    val promoNote: String? = null,
    val sourceUrl: String? = null,
)

@Serializable
data class WishPriceCompareReport(
    val quotes: List<RecognizedWishQuoteDraft> = emptyList(),
    val referenceRangeText: String? = null,
    val summary: String = "",
    val advice: String? = null,
    val usedWebSearch: Boolean = true,
)

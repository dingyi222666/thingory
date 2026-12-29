package com.thingory.shared.repository

import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.RecognizedStockDraft
import com.thingory.shared.domain.RecognizedSubscriptionDraft
import com.thingory.shared.domain.RecognizedWishDraft
import com.thingory.shared.domain.RecognizedWishQuoteDraft
import com.thingory.shared.domain.Wish
import com.thingory.shared.domain.WishPriceCompareReport

/**
 * 囤货 / 订阅 / 心愿共用的本地图片搜图、多模态 AI 识图与心愿联网比价服务契约。
 */
interface EntityAiService {
    suspend fun searchCoverCandidates(
        query: String,
        limit: Int = 8,
    ): Result<List<ProductImageCandidate>>

    suspend fun downloadCoverToLocal(imageUrl: String): Result<String>

    suspend fun recognizeStockFromImage(
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg",
        hint: String? = null,
    ): Result<List<RecognizedStockDraft>>

    suspend fun recognizeSubscriptionFromImage(
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg",
        hint: String? = null,
    ): Result<List<RecognizedSubscriptionDraft>>

    suspend fun recognizeWishFromImageOrText(
        imageBytes: ByteArray?,
        mimeType: String? = "image/jpeg",
        textInput: String? = null,
    ): Result<RecognizedWishDraft>

    suspend fun recognizeWishQuoteFromImage(
        wish: Wish,
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg",
    ): Result<RecognizedWishQuoteDraft>

    suspend fun compareWishPrices(
        wish: Wish,
        onProgress: (String) -> Unit = {},
    ): Result<WishPriceCompareReport>
}

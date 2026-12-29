package com.thingory.feature.wishlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.RecognizedWishDraft
import com.thingory.shared.domain.RecognizedWishQuoteDraft
import com.thingory.shared.domain.Wish
import com.thingory.shared.domain.WishEntry
import com.thingory.shared.domain.WishPriceQuote
import com.thingory.shared.repository.EntityAiService
import com.thingory.shared.repository.LocalImageStorage
import com.thingory.shared.repository.WishRepository
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class WishlistUiState(
    val loading: Boolean = true,
    val entries: List<WishEntry> = emptyList(),
    val comparingWishUuid: String? = null,
    val compareStatus: String? = null,
    val compareError: String? = null,
) {
    val reachedTargetCount: Int
        get() = entries.count { it.isTargetReached }
}

private data class CompareUiPatch(
    val comparingWishUuid: String? = null,
    val status: String? = null,
    val error: String? = null,
)

class WishlistViewModel(
    private val wishRepository: WishRepository,
    private val entityAiService: EntityAiService,
    private val localImageStorage: LocalImageStorage,
) : ViewModel() {

    private val comparePatch = MutableStateFlow(CompareUiPatch())

    val uiState: StateFlow<WishlistUiState> = combine(
        wishRepository.observeWishEntries(),
        comparePatch,
    ) { entries, patch ->
        WishlistUiState(
            loading = false,
            entries = entries,
            comparingWishUuid = patch.comparingWishUuid,
            compareStatus = patch.status,
            compareError = patch.error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = WishlistUiState(loading = true),
    )

    fun saveWish(wish: Wish) {
        viewModelScope.launch {
            wishRepository.upsertWish(wish)
        }
    }

    fun deleteWish(uuid: String) {
        viewModelScope.launch {
            wishRepository.softDeleteWish(uuid, at = nowMs())
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    fun addManualQuote(
        wishUuid: String,
        platform: String,
        priceMinor: Long,
        currency: String,
        title: String? = null,
        sourceUrl: String? = null,
        promoNote: String? = null,
    ) {
        val cleanPlatform = platform.trim().ifEmpty { "其他" }
        if (priceMinor <= 0L) return
        val now = nowMs()
        viewModelScope.launch {
            wishRepository.addQuote(
                WishPriceQuote(
                    uuid = Uuid.random().toString(),
                    wishUuid = wishUuid,
                    platform = cleanPlatform,
                    title = title?.trim().orEmpty(),
                    priceMinor = priceMinor,
                    currency = currency.trim().ifEmpty { "CNY" },
                    promoNote = promoNote?.trim()?.takeIf { it.isNotEmpty() },
                    sourceUrl = sourceUrl?.trim()?.takeIf { it.isNotEmpty() },
                    sourceKind = "manual",
                    fetchedAt = now,
                ),
            )
        }
    }

    fun deleteQuote(quoteUuid: String) {
        viewModelScope.launch {
            wishRepository.deleteQuote(quoteUuid)
        }
    }

    fun clearCompareError() {
        comparePatch.value = comparePatch.value.copy(error = null)
    }

    @OptIn(ExperimentalUuidApi::class)
    fun comparePricesWithAi(wish: Wish) {
        if (comparePatch.value.comparingWishUuid != null) return
        comparePatch.value = CompareUiPatch(
            comparingWishUuid = wish.uuid,
            status = "正在准备联网比价…",
            error = null,
        )
        viewModelScope.launch {
            val result = entityAiService.compareWishPrices(
                wish = wish,
                onProgress = { msg ->
                    comparePatch.value = comparePatch.value.copy(status = msg)
                },
            )
            result.fold(
                onSuccess = { report ->
                    val now = nowMs()
                    val newQuotes = report.quotes.map { draft ->
                        WishPriceQuote(
                            uuid = Uuid.random().toString(),
                            wishUuid = wish.uuid,
                            platform = draft.platform.trim().ifEmpty { "全网" },
                            title = draft.title.trim(),
                            priceMinor = draft.priceMinor,
                            currency = draft.currency.trim().ifEmpty { wish.currency },
                            promoNote = draft.promoNote?.trim()?.takeIf { it.isNotEmpty() },
                            sourceUrl = draft.sourceUrl?.trim()?.takeIf { it.isNotEmpty() },
                            sourceKind = "ai_search",
                            fetchedAt = now,
                        )
                    }
                    val combinedSummary = listOfNotNull(
                        report.referenceRangeText?.trim()?.takeIf { it.isNotEmpty() }?.let { "参考区间：$it" },
                        report.summary.trim().takeIf { it.isNotEmpty() },
                        report.advice?.trim()?.takeIf { it.isNotEmpty() }?.let { "建议：$it" },
                    ).joinToString("\n").takeIf { it.isNotEmpty() }
                    wishRepository.saveCompareResult(
                        wishUuid = wish.uuid,
                        quotes = newQuotes,
                        summary = combinedSummary,
                        comparedAt = now,
                    )
                    comparePatch.value = CompareUiPatch()
                },
                onFailure = { err ->
                    comparePatch.value = CompareUiPatch(
                        comparingWishUuid = null,
                        status = null,
                        error = err.message ?: "联网比价失败，请稍后重试",
                    )
                },
            )
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    suspend fun captureQuoteFromScreenshot(
        wish: Wish,
        imageBytes: ByteArray,
    ): Result<RecognizedWishQuoteDraft> {
        val recognized = entityAiService.recognizeWishQuoteFromImage(
            wish = wish,
            imageBytes = imageBytes,
        ).getOrElse { return Result.failure(it) }

        val now = nowMs()
        wishRepository.addQuote(
            WishPriceQuote(
                uuid = Uuid.random().toString(),
                wishUuid = wish.uuid,
                platform = recognized.platform.trim().ifEmpty { "截图报价" },
                title = recognized.title.trim(),
                priceMinor = recognized.priceMinor,
                currency = recognized.currency.trim().ifEmpty { wish.currency },
                promoNote = recognized.promoNote?.trim()?.takeIf { it.isNotEmpty() },
                sourceUrl = recognized.sourceUrl?.trim()?.takeIf { it.isNotEmpty() },
                sourceKind = "screenshot",
                fetchedAt = now,
            ),
        )
        return Result.success(recognized)
    }

    suspend fun saveLocalImage(bytes: ByteArray): Result<String> =
        localImageStorage.saveImage(bytes)

    suspend fun searchCoverCandidates(query: String): Result<List<ProductImageCandidate>> =
        entityAiService.searchCoverCandidates(query = query, limit = 9)

    suspend fun downloadCoverToLocal(imageUrl: String): Result<String> =
        entityAiService.downloadCoverToLocal(imageUrl)

    suspend fun recognizeWishFromImage(bytes: ByteArray): Result<RecognizedWishDraft> =
        entityAiService.recognizeWishFromImageOrText(
            imageBytes = bytes,
            mimeType = "image/jpeg",
            textInput = null,
        )

    suspend fun recognizeWishFromText(rawText: String): Result<RecognizedWishDraft> =
        entityAiService.recognizeWishFromImageOrText(
            imageBytes = null,
            mimeType = null,
            textInput = rawText,
        )

    companion object {
        internal fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()
    }
}

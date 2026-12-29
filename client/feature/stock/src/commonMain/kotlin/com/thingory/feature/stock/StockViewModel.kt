package com.thingory.feature.stock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.RecognizedStockDraft
import com.thingory.shared.domain.STOCK_QTY_EPS
import com.thingory.shared.domain.StockBatch
import com.thingory.shared.domain.StockEntry
import com.thingory.shared.domain.StockExpiryStatus
import com.thingory.shared.domain.StockItem
import com.thingory.shared.domain.roundStockQuantity
import com.thingory.shared.repository.EntityAiService
import com.thingory.shared.repository.LocalImageStorage
import com.thingory.shared.repository.StockRepository
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class StockFilter(val label: String) {
    ALL("全部"),
    ATTENTION("临期/过期"),
    LOW_STOCK("待补货"),
    OUT_OF_STOCK("已用完"),
}

data class StockUiState(
    val loading: Boolean = true,
    val allEntries: List<StockEntry> = emptyList(),
    val filteredEntries: List<StockEntry> = emptyList(),
    val filter: StockFilter = StockFilter.ALL,
    val query: String = "",
    val expiredCount: Int = 0,
    val expiringSoonCount: Int = 0,
    val lowStockCount: Int = 0,
    val outOfStockCount: Int = 0,
    val inStockCount: Int = 0,
    val totalValues: List<Pair<String, Long>> = emptyList(),
    val recentLocations: List<String> = emptyList(),
) {
    val attentionCount: Int
        get() = expiredCount + expiringSoonCount
}

class StockViewModel(
    private val stockRepository: StockRepository,
    private val entityAiService: EntityAiService,
    private val localImageStorage: LocalImageStorage,
) : ViewModel() {

    private val filterFlow = MutableStateFlow(StockFilter.ALL)
    private val queryFlow = MutableStateFlow("")

    val uiState: StateFlow<StockUiState> = combine(
        stockRepository.observeStockEntries(),
        filterFlow,
        queryFlow,
    ) { entries, filter, query ->
        buildUiState(entries = entries, filter = filter, query = query, nowMs = nowMs())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StockUiState(loading = true),
    )

    fun onFilterSelect(filter: StockFilter) {
        filterFlow.value = filter
    }

    fun toggleFilter(filter: StockFilter) {
        filterFlow.value = if (filterFlow.value == filter) StockFilter.ALL else filter
    }

    fun onQueryChange(query: String) {
        queryFlow.value = query
    }

    fun resetFilter() {
        filterFlow.value = StockFilter.ALL
        queryFlow.value = ""
    }

    fun increment(entry: StockEntry, step: Double = 1.0) {
        val target = roundStockQuantity(entry.totalQuantity + step)
        viewModelScope.launch {
            stockRepository.setTotalQuantity(entry.item.uuid, target, at = nowMs())
        }
    }

    fun decrement(entry: StockEntry, step: Double = 1.0) {
        if (entry.isOutOfStock) return
        viewModelScope.launch {
            stockRepository.consumeFefo(entry.item.uuid, step, at = nowMs())
        }
    }

    fun setQuantity(stockItemUuid: String, targetQuantity: Double) {
        viewModelScope.launch {
            stockRepository.setTotalQuantity(stockItemUuid, targetQuantity, at = nowMs())
        }
    }

    fun saveNewItem(item: StockItem, initialBatch: StockBatch?) {
        viewModelScope.launch {
            stockRepository.upsertItemWithBatch(item, initialBatch)
        }
    }

    fun saveItem(item: StockItem) {
        viewModelScope.launch {
            stockRepository.upsertItem(item)
        }
    }

    fun restock(
        stockItemUuid: String,
        amount: Double,
        expiresAt: Long?,
        unitPriceMinor: Long?,
        location: String?,
        note: String?,
    ) {
        viewModelScope.launch {
            stockRepository.restock(
                stockItemUuid = stockItemUuid,
                amount = amount,
                expiresAt = expiresAt,
                unitPriceMinor = unitPriceMinor,
                location = location,
                note = note,
                at = nowMs(),
            )
        }
    }

    fun saveBatch(batch: StockBatch) {
        viewModelScope.launch {
            stockRepository.upsertBatch(batch)
        }
    }

    fun adjustBatchQuantity(batch: StockBatch, delta: Double) {
        val next = roundStockQuantity(batch.quantity + delta)
        viewModelScope.launch {
            stockRepository.upsertBatch(batch.copy(quantity = next))
        }
    }

    fun toggleBatchOpened(batch: StockBatch) {
        val nextOpenedAt = if (batch.openedAt == null) nowMs() else null
        viewModelScope.launch {
            stockRepository.upsertBatch(batch.copy(openedAt = nextOpenedAt))
        }
    }

    fun deleteBatch(batchUuid: String) {
        viewModelScope.launch {
            stockRepository.deleteBatch(batchUuid, at = nowMs())
        }
    }

    fun deleteItem(uuid: String) {
        viewModelScope.launch {
            stockRepository.softDeleteItem(uuid, at = nowMs())
        }
    }

    suspend fun saveLocalImage(bytes: ByteArray): Result<String> =
        localImageStorage.saveImage(bytes)

    suspend fun searchCoverCandidates(query: String): Result<List<ProductImageCandidate>> =
        entityAiService.searchCoverCandidates(query = query, limit = 9)

    suspend fun downloadCoverToLocal(imageUrl: String): Result<String> =
        entityAiService.downloadCoverToLocal(imageUrl)

    suspend fun recognizeFromImage(bytes: ByteArray): Result<List<RecognizedStockDraft>> =
        entityAiService.recognizeStockFromImage(imageBytes = bytes)

    @OptIn(ExperimentalUuidApi::class)
    fun importRecognizedDrafts(
        drafts: List<RecognizedStockDraft>,
        sharedCoverUri: String? = null,
    ) {
        if (drafts.isEmpty()) return
        val existingByName = uiState.value.allEntries.associateBy { it.item.name.trim().lowercase() }
        val now = nowMs()
        viewModelScope.launch {
            for (draft in drafts) {
                val cleanName = draft.name.trim()
                if (cleanName.isEmpty()) continue
                val qty = roundStockQuantity(draft.quantity).takeIf { it > STOCK_QTY_EPS } ?: 1.0
                val existing = existingByName[cleanName.lowercase()]
                if (existing != null) {
                    stockRepository.restock(
                        stockItemUuid = existing.item.uuid,
                        amount = qty,
                        expiresAt = draft.expiresAt,
                        unitPriceMinor = draft.unitPriceMinor,
                        location = draft.location,
                        note = draft.notes,
                        at = now,
                    )
                } else {
                    val itemUuid = Uuid.random().toString()
                    val item = StockItem(
                        uuid = itemUuid,
                        name = cleanName,
                        unit = draft.unit.trim().ifEmpty { "个" },
                        location = draft.location?.trim()?.takeIf { it.isNotEmpty() },
                        alertDays = 7,
                        lastUnitPriceMinor = draft.unitPriceMinor,
                        currency = draft.currency.trim().ifEmpty { "CNY" },
                        notes = draft.notes?.trim()?.takeIf { it.isNotEmpty() },
                        coverImageUri = sharedCoverUri,
                        createdAt = now,
                        updatedAt = now,
                    )
                    val batch = StockBatch(
                        uuid = Uuid.random().toString(),
                        stockItemUuid = itemUuid,
                        quantity = qty,
                        expiresAt = draft.expiresAt,
                        purchasedAt = now,
                        unitPriceMinor = draft.unitPriceMinor,
                        location = item.location,
                        createdAt = now,
                        updatedAt = now,
                    )
                    stockRepository.upsertItemWithBatch(item, batch)
                }
            }
        }
    }

    companion object {
        internal fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

        private fun buildUiState(
            entries: List<StockEntry>,
            filter: StockFilter,
            query: String,
            nowMs: Long,
        ): StockUiState {
            var expired = 0
            var expiringSoon = 0
            var lowStock = 0
            var outOfStock = 0
            var inStock = 0

            val valueByCurrency = mutableMapOf<String, Long>()
            val locations = linkedSetOf<String>()

            for (entry in entries) {
                entry.item.location?.trim()?.takeIf { it.isNotEmpty() }?.let(locations::add)
                for (batch in entry.activeBatches) {
                    batch.location?.trim()?.takeIf { it.isNotEmpty() }?.let(locations::add)
                }

                if (entry.isOutOfStock) {
                    outOfStock++
                } else {
                    inStock++
                    when (entry.expiryStatus(nowMs)) {
                        StockExpiryStatus.EXPIRED -> expired++
                        StockExpiryStatus.EXPIRING_SOON -> expiringSoon++
                        else -> Unit
                    }
                    val value = entry.totalValueMinor
                    if (value != null && value > 0L) {
                        val currency = entry.item.currency
                        valueByCurrency[currency] = (valueByCurrency[currency] ?: 0L) + value
                    }
                }
                if (entry.isLowStock) {
                    lowStock++
                }
            }

            val q = query.trim().lowercase()
            val filtered = entries
                .filter { entry ->
                    val status = entry.expiryStatus(nowMs)
                    val matchesFilter = when (filter) {
                        StockFilter.ALL -> true
                        StockFilter.ATTENTION ->
                            status == StockExpiryStatus.EXPIRED || status == StockExpiryStatus.EXPIRING_SOON
                        StockFilter.LOW_STOCK -> entry.isLowStock
                        StockFilter.OUT_OF_STOCK -> entry.isOutOfStock
                    }
                    if (!matchesFilter) return@filter false
                    if (q.isEmpty()) return@filter true

                    entry.item.name.lowercase().contains(q) ||
                        entry.item.location?.lowercase()?.contains(q) == true ||
                        entry.item.notes?.lowercase()?.contains(q) == true ||
                        entry.activeBatches.any { batch ->
                            batch.location?.lowercase()?.contains(q) == true ||
                                batch.note?.lowercase()?.contains(q) == true
                        }
                }
                .sortedWith(urgencyComparator(nowMs))

            val sortedValues = valueByCurrency.entries
                .map { it.key to it.value }
                .sortedWith(compareBy<Pair<String, Long>> { it.first != "CNY" }.thenBy { it.first })

            return StockUiState(
                loading = false,
                allEntries = entries,
                filteredEntries = filtered,
                filter = filter,
                query = query,
                expiredCount = expired,
                expiringSoonCount = expiringSoon,
                lowStockCount = lowStock,
                outOfStockCount = outOfStock,
                inStockCount = inStock,
                totalValues = sortedValues,
                recentLocations = locations.toList(),
            )
        }

        private fun urgencyComparator(nowMs: Long): Comparator<StockEntry> =
            compareBy<StockEntry> { entry ->
                when (entry.expiryStatus(nowMs)) {
                    StockExpiryStatus.EXPIRED -> 0
                    StockExpiryStatus.EXPIRING_SOON -> 1
                    StockExpiryStatus.NORMAL -> if (entry.isLowStock) 2 else 3
                    StockExpiryStatus.EMPTY -> 4
                }
            }
                .thenBy { it.earliestExpiryAt == null }
                .thenBy { it.earliestExpiryAt ?: Long.MAX_VALUE }
                .thenByDescending { it.item.updatedAt }
    }
}

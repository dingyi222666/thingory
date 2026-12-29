package com.thingory.core.database

import com.thingory.shared.domain.Category
import com.thingory.shared.domain.CategoryNormalizer
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ItemEvent
import com.thingory.shared.domain.ItemEventType
import com.thingory.shared.domain.Room
import com.thingory.shared.domain.STOCK_QTY_EPS
import com.thingory.shared.domain.StockBatch
import com.thingory.shared.domain.StockEntry
import com.thingory.shared.domain.StockItem
import com.thingory.shared.domain.Subscription
import com.thingory.shared.domain.Tag
import com.thingory.shared.domain.Wish
import com.thingory.shared.domain.WishEntry
import com.thingory.shared.domain.WishPriceQuote
import com.thingory.shared.domain.computeFefoDecrement
import com.thingory.shared.domain.roundStockQuantity
import com.thingory.shared.domain.sortBatchesFefo
import com.thingory.shared.domain.stockDayStartMs
import com.thingory.shared.repository.ItemEventRepository
import com.thingory.shared.repository.ItemRepository
import com.thingory.shared.repository.StockRepository
import com.thingory.shared.repository.SubscriptionRepository
import com.thingory.shared.repository.TaxonomyRepository
import com.thingory.shared.repository.WishRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * shared.repository 接口的本地 Room 实现（纯本地离线主存储）。
 *
 * 映射口径：
 * - 领域 Item 的 createdAt/updatedAt/deletedAt 为 ISO-8601 字符串，本表存 epoch ms，
 *   转换统一走 [isoToEpochMsOrNull] / [epochMsToIso]（见 Timestamps.kt）；
 * - upsert 时 updatedAt 缺省（或解析失败）回填本地 now()；
 * - 软删沿用 ItemDao.softDelete（墓碑 + updatedAt 推进）。
 */
class RoomItemRepository(private val itemDao: ItemDao) : ItemRepository {

    override fun observeItems(): Flow<List<Item>> =
        itemDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun getItem(uuid: String): Item? = itemDao.byUuid(uuid)?.toDomain()

    override suspend fun upsert(item: Item) {
        val now = nowEpochMs()
        val updatedAtMs = isoToEpochMsOrNull(item.updatedAt) ?: now
        val createdAtMs = isoToEpochMsOrNull(item.createdAt) ?: now
        val deletedAtMs = isoToEpochMsOrNull(item.deletedAt)
        itemDao.upsert(listOf(item.toEntity(createdAtMs, updatedAtMs, deletedAtMs)))
    }

    override suspend fun upsertBatch(items: List<Item>) {
        if (items.isEmpty()) return
        val now = nowEpochMs()
        val entities = items.map { item ->
            val updatedAtMs = isoToEpochMsOrNull(item.updatedAt) ?: now
            val createdAtMs = isoToEpochMsOrNull(item.createdAt) ?: now
            val deletedAtMs = isoToEpochMsOrNull(item.deletedAt)
            item.toEntity(createdAtMs, updatedAtMs, deletedAtMs)
        }
        itemDao.upsertBatch(entities)
    }

    override suspend fun softDelete(uuid: String, at: Long) {
        // 不存在时 UPDATE 影响 0 行，等价 no-op（与软删语义一致，不凭空造墓碑）
        itemDao.softDelete(uuid, updatedAt = at, deletedAt = at)
    }
}

/** 生命周期事件仓库。type 存传输字面量（小写），与 ItemEventType 的映射在此收口。 */
class RoomEventRepository(private val eventDao: ItemEventDao) : ItemEventRepository {

    override fun observeEvents(itemUuid: String): Flow<List<ItemEvent>> =
        eventDao.observeByItem(itemUuid).map { rows -> rows.map { it.toDomain() } }

    override fun observeAllEvents(): Flow<List<ItemEvent>> =
        eventDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun add(event: ItemEvent) {
        upsert(event)
    }

    override suspend fun upsert(event: ItemEvent) {
        val now = nowEpochMs()
        val existingCreatedAt = eventDao.byUuid(event.uuid)?.createdAt ?: now
        eventDao.upsertList(listOf(event.toEntity(createdAt = existingCreatedAt, updatedAt = now)))
    }

    override suspend fun deleteEvent(uuid: String) {
        eventDao.deleteByUuid(uuid)
    }
}

/**
 * taxonomy 仓库。分类存储于 categories 表（经 uuid 字符串承载整型 id）；
 * 房间 / 标签实体暂未建表，按接口约定返回 emptyFlow / 空实现。
 */
class RoomTaxonomyRepository(
    private val categoryDao: CategoryDao,
    private val itemDao: ItemDao? = null,
) : TaxonomyRepository {

    private val categoryMutex = Mutex()

    override fun observeCategories(): Flow<List<Category>> =
        categoryDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeRooms(): Flow<List<Room>> = emptyFlow()

    override fun observeTags(): Flow<List<Tag>> = emptyFlow()

    override suspend fun upsertCategory(category: Category) {
        val id = category.uuid.toIntOrNull() ?: return
        categoryDao.upsertList(
            listOf(
                CategoryEntity(
                    id = id,
                    name = category.name,
                    sortOrder = category.sortOrder,
                ),
            ),
        )
    }

    override suspend fun resolveOrCreateCategory(rawName: String, allowCreate: Boolean): Category? =
        categoryMutex.withLock {
            val existing = categoryDao.all().map { it.toDomain() }
            when (val resolution = CategoryNormalizer.resolve(rawName, existing, allowCreate)) {
                is CategoryNormalizer.CategoryResolution.MatchExisting -> resolution.category
                is CategoryNormalizer.CategoryResolution.CreateNew -> {
                    val maxExistingId = existing.mapNotNull { it.uuid.toIntOrNull() }.maxOrNull()
                        ?: CategoryNormalizer.BUILT_IN_MAX_ID
                    val nextId = maxOf(CategoryNormalizer.BUILT_IN_MAX_ID + 1, maxExistingId + 1)
                    val entity = CategoryEntity(
                        id = nextId,
                        name = resolution.normalizedName,
                        sortOrder = CategoryNormalizer.DYNAMIC_CATEGORY_SORT_ORDER,
                    )
                    categoryDao.upsertList(listOf(entity))
                    entity.toDomain()
                }
                CategoryNormalizer.CategoryResolution.Invalid -> null
            }
        }

    override suspend fun mergeCategory(fromCategoryId: Int, toCategoryId: Int): Int =
        categoryMutex.withLock {
            // 内置 18 类受硬编码保护，仅允许合并自定义分类（fromCategoryId > BUILT_IN_MAX_ID）
            if (fromCategoryId <= CategoryNormalizer.BUILT_IN_MAX_ID) return@withLock 0
            if (fromCategoryId == toCategoryId) return@withLock 0
            if (categoryDao.byId(toCategoryId) == null) return@withLock 0
            val dao = itemDao ?: return@withLock 0

            val movedCount = dao.reassignCategory(
                fromCategoryId = fromCategoryId,
                toCategoryId = toCategoryId,
                updatedAt = nowEpochMs(),
            )
            if (dao.countByCategory(fromCategoryId) == 0) {
                categoryDao.deleteById(fromCategoryId)
            }
            movedCount
        }

    override suspend fun deleteCategoryIfEmpty(categoryId: Int) {
        categoryMutex.withLock {
            if (categoryId <= CategoryNormalizer.BUILT_IN_MAX_ID) return@withLock
            val dao = itemDao ?: return@withLock
            if (dao.countByCategory(categoryId) == 0) {
                categoryDao.deleteById(categoryId)
            }
        }
    }

    override suspend fun upsertRoom(room: Room) {
        // TODO(W2): RoomEntity 建表后实现（当前骨架期空实现）
    }

    override suspend fun upsertTag(tag: Tag) {
        // TODO(W2): TagEntity 建表后实现（当前骨架期空实现）
    }
}

// ---------------------------------------------------------------------------
// Entity ↔ Domain 映射
// ---------------------------------------------------------------------------

/** CategoryEntity → 领域 Category。 */
fun CategoryEntity.toDomain(): Category = Category(
    uuid = id.toString(),
    name = name,
    sortOrder = sortOrder,
)

/** Entity → 领域（public：供本地备份导出等跨模块复用）。 */
fun ItemEntity.toDomain(): Item = Item(
    uuid = uuid,
    name = name,
    categoryId = categoryId,
    roomId = roomId,
    tagIds = tagIds,
    purchasePrice = purchasePrice,
    currency = currency,
    purchaseAt = purchaseAt,
    channel = channel,
    coverImageHash = coverImageHash,
    notes = notes,
    createdAt = epochMsToIso(createdAt),
    updatedAt = epochMsToIso(updatedAt),
    deletedAt = deletedAt?.let { epochMsToIso(it) },
    brand = brand,
    model = model,
)

private fun Item.toEntity(
    createdAtMs: Long,
    updatedAtMs: Long,
    deletedAtMs: Long?,
): ItemEntity = ItemEntity(
    uuid = uuid,
    name = name,
    categoryId = categoryId,
    roomId = roomId,
    tagIds = tagIds,
    purchasePrice = purchasePrice,
    currency = currency,
    purchaseAt = purchaseAt,
    channel = channel,
    coverImageHash = coverImageHash,
    notes = notes,
    createdAt = createdAtMs,
    updatedAt = updatedAtMs,
    deletedAt = deletedAtMs,
    brand = brand,
    model = model,
)

/** Entity → 领域（public：供本地备份导出等跨模块复用）。 */
fun ItemEventEntity.toDomain(): ItemEvent = ItemEvent(
    uuid = uuid,
    itemUuid = itemUuid,
    type = parseEventType(type),
    amount = amount,
    occurredAt = occurredAt,
    note = note,
)

private fun ItemEvent.toEntity(createdAt: Long, updatedAt: Long): ItemEventEntity = ItemEventEntity(
    uuid = uuid,
    itemUuid = itemUuid,
    type = type.wireName(),
    amount = amount,
    occurredAt = occurredAt,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

/** 存储字面量（全小写）↔ 枚举。 */
fun ItemEventType.wireName(): String = name.lowercase()

internal fun parseEventType(wire: String): ItemEventType =
    ItemEventType.valueOf(wire.trim().uppercase())

// ---------------------------------------------------------------------------
// 订阅（本地周期扣费管理）
// ---------------------------------------------------------------------------

/** 订阅仓库 Room 实现。领域模型时间直接用 epoch ms。 */
class RoomSubscriptionRepository(private val subscriptionDao: SubscriptionDao) : SubscriptionRepository {

    override fun observeSubscriptions(): Flow<List<Subscription>> =
        subscriptionDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun upsert(subscription: Subscription) {
        val now = nowEpochMs()
        subscriptionDao.upsert(subscription.toEntity(now = now))
    }

    override suspend fun softDelete(uuid: String, at: Long) {
        subscriptionDao.softDelete(uuid, now = at)
    }
}

/** Entity → 领域（public：供本地备份导出等跨模块复用）。 */
fun SubscriptionEntity.toDomain(): Subscription = Subscription(
    uuid = uuid,
    name = name,
    priceMinor = priceMinor,
    currency = currency,
    cycleMonths = cycleMonths,
    nextChargeAt = nextChargeAt,
    notes = notes,
    iconImageUri = iconImageUri,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun Subscription.toEntity(now: Long): SubscriptionEntity = SubscriptionEntity(
    uuid = uuid,
    name = name,
    priceMinor = priceMinor,
    currency = currency,
    cycleMonths = cycleMonths,
    nextChargeAt = nextChargeAt,
    notes = notes,
    iconImageUri = iconImageUri?.trim()?.takeIf { it.isNotEmpty() },
    createdAt = if (createdAt > 0) createdAt else now,
    updatedAt = now,
    deletedAt = null,
)

@OptIn(ExperimentalUuidApi::class)
class RoomStockRepository(private val stockDao: StockDao) : StockRepository {

    private val mutex = Mutex()

    override fun observeStockEntries(): Flow<List<StockEntry>> =
        combine(stockDao.observeItems(), stockDao.observeActiveBatches()) { items, batches ->
            val byItem = batches.groupBy { it.stockItemUuid }
            items.map { itemEntity ->
                val itemBatches = byItem[itemEntity.uuid].orEmpty().map { it.toDomain() }
                StockEntry(
                    item = itemEntity.toDomain(),
                    batches = sortBatchesFefo(itemBatches),
                )
            }
        }

    override suspend fun upsertItem(item: StockItem) {
        val now = nowEpochMs()
        stockDao.upsertItem(item.toEntity(now = now))
    }

    override suspend fun upsertItemWithBatch(item: StockItem, initialBatch: StockBatch?) = mutex.withLock {
        val now = nowEpochMs()
        stockDao.upsertItem(item.toEntity(now = now))
        if (initialBatch != null) {
            val cleanQty = roundStockQuantity(initialBatch.quantity)
            if (cleanQty > STOCK_QTY_EPS) {
                stockDao.upsertBatch(
                    initialBatch.copy(
                        stockItemUuid = item.uuid,
                        quantity = cleanQty,
                        expiresAt = initialBatch.expiresAt?.let { stockDayStartMs(it) },
                    ).toEntity(now = now),
                )
            }
        }
    }

    override suspend fun upsertBatch(batch: StockBatch) = mutex.withLock {
        val now = nowEpochMs()
        val cleanQty = roundStockQuantity(batch.quantity)
        if (cleanQty <= STOCK_QTY_EPS) {
            stockDao.softDeleteBatch(batch.uuid, now = now)
        } else {
            stockDao.upsertBatch(
                batch.copy(
                    quantity = cleanQty,
                    expiresAt = batch.expiresAt?.let { stockDayStartMs(it) },
                ).toEntity(now = now),
            )
        }
        val price = batch.unitPriceMinor
        if (price != null && price > 0L) {
            stockDao.updateItemLastPrice(batch.stockItemUuid, priceMinor = price, now = now)
        } else {
            stockDao.touchItem(batch.stockItemUuid, now = now)
        }
    }

    override suspend fun deleteBatch(batchUuid: String, at: Long) = mutex.withLock {
        val existing = stockDao.batchByUuid(batchUuid)
        stockDao.softDeleteBatch(batchUuid, now = at)
        if (existing != null) {
            stockDao.touchItem(existing.stockItemUuid, now = at)
        }
    }

    override suspend fun consumeFefo(stockItemUuid: String, amount: Double, at: Long) = mutex.withLock {
        val active = stockDao.activeBatchesByItem(stockItemUuid).map { it.toDomain() }
        if (active.isEmpty()) return@withLock
        val plan = computeFefoDecrement(active, amount)
        if (plan.updatedBatches.isNotEmpty()) {
            stockDao.upsertBatches(plan.updatedBatches.map { it.toEntity(now = at) })
        }
        for (depletedUuid in plan.depletedBatchUuids) {
            stockDao.softDeleteBatch(depletedUuid, now = at)
        }
        if (plan.consumedAmount > STOCK_QTY_EPS || plan.depletedBatchUuids.isNotEmpty()) {
            stockDao.touchItem(stockItemUuid, now = at)
        }
    }

    override suspend fun restock(
        stockItemUuid: String,
        amount: Double,
        expiresAt: Long?,
        unitPriceMinor: Long?,
        location: String?,
        note: String?,
        at: Long,
    ) = mutex.withLock {
        val cleanAmount = roundStockQuantity(amount)
        if (cleanAmount <= STOCK_QTY_EPS) return@withLock

        val item = stockDao.itemByUuid(stockItemUuid)
        val normalizedExpiry = expiresAt?.let { stockDayStartMs(it) }
        val normalizedLocation = location?.trim()?.takeIf { it.isNotEmpty() }
            ?: item?.location?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedNote = note?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedPrice = unitPriceMinor ?: item?.lastUnitPriceMinor

        val active = stockDao.activeBatchesByItem(stockItemUuid)
        val mergeTarget = active.firstOrNull { batch ->
            batch.openedAt == null &&
                batch.expiresAt?.let { stockDayStartMs(it) } == normalizedExpiry &&
                batch.location?.trim()?.takeIf { it.isNotEmpty() } == normalizedLocation &&
                batch.unitPriceMinor == resolvedPrice &&
                (normalizedNote == null || batch.note?.trim()?.takeIf { it.isNotEmpty() } == normalizedNote)
        }

        if (mergeTarget != null) {
            stockDao.upsertBatch(
                mergeTarget.copy(
                    quantity = roundStockQuantity(mergeTarget.quantity + cleanAmount),
                    updatedAt = at,
                ),
            )
        } else {
            stockDao.upsertBatch(
                StockBatchEntity(
                    uuid = Uuid.random().toString(),
                    stockItemUuid = stockItemUuid,
                    quantity = cleanAmount,
                    expiresAt = normalizedExpiry,
                    openedAt = null,
                    purchasedAt = at,
                    unitPriceMinor = resolvedPrice,
                    location = normalizedLocation,
                    note = normalizedNote,
                    createdAt = at,
                    updatedAt = at,
                    deletedAt = null,
                ),
            )
        }

        if (unitPriceMinor != null && unitPriceMinor > 0L) {
            stockDao.updateItemLastPrice(stockItemUuid, priceMinor = unitPriceMinor, now = at)
        } else {
            stockDao.touchItem(stockItemUuid, now = at)
        }
    }

    override suspend fun setTotalQuantity(stockItemUuid: String, targetQuantity: Double, at: Long) = mutex.withLock {
        val cleanTarget = roundStockQuantity(targetQuantity)
        val activeEntities = stockDao.activeBatchesByItem(stockItemUuid)
        val active = sortBatchesFefo(activeEntities.map { it.toDomain() })
        val currentTotal = roundStockQuantity(active.sumOf { it.quantity })

        when {
            cleanTarget < currentTotal - STOCK_QTY_EPS -> {
                val plan = computeFefoDecrement(active, currentTotal - cleanTarget)
                if (plan.updatedBatches.isNotEmpty()) {
                    stockDao.upsertBatches(plan.updatedBatches.map { it.toEntity(now = at) })
                }
                for (depletedUuid in plan.depletedBatchUuids) {
                    stockDao.softDeleteBatch(depletedUuid, now = at)
                }
                stockDao.touchItem(stockItemUuid, now = at)
            }
            cleanTarget > currentTotal + STOCK_QTY_EPS -> {
                val delta = roundStockQuantity(cleanTarget - currentTotal)
                val targetBatch = active.lastOrNull()
                if (targetBatch != null) {
                    stockDao.upsertBatch(
                        targetBatch.copy(
                            quantity = roundStockQuantity(targetBatch.quantity + delta),
                        ).toEntity(now = at),
                    )
                } else {
                    val item = stockDao.itemByUuid(stockItemUuid)
                    stockDao.upsertBatch(
                        StockBatchEntity(
                            uuid = Uuid.random().toString(),
                            stockItemUuid = stockItemUuid,
                            quantity = delta,
                            expiresAt = null,
                            openedAt = null,
                            purchasedAt = at,
                            unitPriceMinor = item?.lastUnitPriceMinor,
                            location = item?.location,
                            note = null,
                            createdAt = at,
                            updatedAt = at,
                            deletedAt = null,
                        ),
                    )
                }
                stockDao.touchItem(stockItemUuid, now = at)
            }
        }
    }

    override suspend fun softDeleteItem(uuid: String, at: Long) = mutex.withLock {
        stockDao.softDeleteBatchesByItem(uuid, now = at)
        stockDao.softDeleteItem(uuid, now = at)
    }
}

fun StockItemEntity.toDomain(): StockItem = StockItem(
    uuid = uuid,
    name = name,
    unit = unit,
    categoryId = categoryId,
    location = location,
    alertDays = alertDays,
    minQuantity = minQuantity,
    lastUnitPriceMinor = lastUnitPriceMinor,
    currency = currency,
    notes = notes,
    coverImageUri = coverImageUri,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun StockItem.toEntity(now: Long): StockItemEntity = StockItemEntity(
    uuid = uuid,
    name = name,
    unit = unit.trim().ifEmpty { "个" },
    categoryId = categoryId,
    location = location?.trim()?.takeIf { it.isNotEmpty() },
    alertDays = alertDays.coerceAtLeast(0),
    minQuantity = minQuantity?.let { roundStockQuantity(it) },
    lastUnitPriceMinor = lastUnitPriceMinor?.takeIf { it >= 0L },
    currency = currency.trim().ifEmpty { "CNY" },
    notes = notes?.trim()?.takeIf { it.isNotEmpty() },
    coverImageUri = coverImageUri?.trim()?.takeIf { it.isNotEmpty() },
    createdAt = if (createdAt > 0L) createdAt else now,
    updatedAt = now,
    deletedAt = null,
)

fun StockBatchEntity.toDomain(): StockBatch = StockBatch(
    uuid = uuid,
    stockItemUuid = stockItemUuid,
    quantity = quantity,
    expiresAt = expiresAt,
    openedAt = openedAt,
    purchasedAt = purchasedAt,
    unitPriceMinor = unitPriceMinor,
    location = location,
    note = note,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun StockBatch.toEntity(now: Long): StockBatchEntity = StockBatchEntity(
    uuid = uuid,
    stockItemUuid = stockItemUuid,
    quantity = roundStockQuantity(quantity),
    expiresAt = expiresAt,
    openedAt = openedAt,
    purchasedAt = purchasedAt,
    unitPriceMinor = unitPriceMinor?.takeIf { it >= 0L },
    location = location?.trim()?.takeIf { it.isNotEmpty() },
    note = note?.trim()?.takeIf { it.isNotEmpty() },
    createdAt = if (createdAt > 0L) createdAt else now,
    updatedAt = now,
    deletedAt = null,
)

class RoomWishRepository(private val wishDao: WishDao) : WishRepository {

    private val mutex = Mutex()

    override fun observeWishEntries(): Flow<List<WishEntry>> =
        combine(wishDao.observeWishes(), wishDao.observeAllQuotes()) { wishes, quotes ->
            val byWish = quotes.groupBy { it.wishUuid }
            wishes.map { wishEntity ->
                WishEntry(
                    wish = wishEntity.toDomain(),
                    quotes = byWish[wishEntity.uuid].orEmpty().map { it.toDomain() },
                )
            }
        }

    override fun observeWishEntry(uuid: String): Flow<WishEntry?> =
        combine(wishDao.observeWish(uuid), wishDao.observeQuotesByWish(uuid)) { wishEntity, quotes ->
            wishEntity?.let {
                WishEntry(
                    wish = it.toDomain(),
                    quotes = quotes.map { q -> q.toDomain() },
                )
            }
        }

    override suspend fun getWish(uuid: String): Wish? = wishDao.wishByUuid(uuid)?.toDomain()

    override suspend fun upsertWish(wish: Wish) = mutex.withLock {
        val now = nowEpochMs()
        wishDao.upsertWish(wish.toEntity(now = now))
    }

    override suspend fun softDeleteWish(uuid: String, at: Long) = mutex.withLock {
        wishDao.softDeleteWish(uuid, now = at)
    }

    override suspend fun addQuote(quote: WishPriceQuote) = mutex.withLock {
        val now = nowEpochMs()
        val fetched = if (quote.fetchedAt > 0L) quote.fetchedAt else now
        wishDao.upsertQuote(quote.copy(fetchedAt = fetched).toEntity())
        recomputeWishBestLocked(quote.wishUuid, summaryOverride = null, comparedAt = fetched, now = now)
    }

    override suspend fun saveCompareResult(
        wishUuid: String,
        quotes: List<WishPriceQuote>,
        summary: String?,
        comparedAt: Long,
    ) = mutex.withLock {
        val now = nowEpochMs()
        if (quotes.isNotEmpty()) {
            wishDao.upsertQuotes(
                quotes.map { q ->
                    q.copy(
                        wishUuid = wishUuid,
                        fetchedAt = if (q.fetchedAt > 0L) q.fetchedAt else comparedAt,
                    ).toEntity()
                },
            )
        }
        recomputeWishBestLocked(wishUuid, summaryOverride = summary, comparedAt = comparedAt, now = now)
    }

    override suspend fun deleteQuote(quoteUuid: String) = mutex.withLock {
        val existing = wishDao.quoteByUuid(quoteUuid) ?: return@withLock
        wishDao.deleteQuoteByUuid(quoteUuid)
        recomputeWishBestLocked(existing.wishUuid, summaryOverride = null, comparedAt = null, now = nowEpochMs())
    }

    private suspend fun recomputeWishBestLocked(
        wishUuid: String,
        summaryOverride: String?,
        comparedAt: Long?,
        now: Long,
    ) {
        val existing = wishDao.wishByUuid(wishUuid) ?: return
        val allQuotes = wishDao.quotesByWish(wishUuid).map { it.toDomain() }
        val entry = WishEntry(existing.toDomain(), allQuotes)
        val best = entry.currentLowestQuote
        wishDao.upsertWish(
            existing.copy(
                lastComparedAt = comparedAt ?: existing.lastComparedAt,
                bestPriceMinor = best?.priceMinor,
                bestPlatform = best?.platform,
                bestSummary = summaryOverride?.trim()?.takeIf { it.isNotEmpty() } ?: existing.bestSummary,
                updatedAt = now,
            ),
        )
    }
}

fun WishEntity.toDomain(): Wish = Wish(
    uuid = uuid,
    name = name,
    brand = brand,
    model = model,
    targetPriceMinor = targetPriceMinor,
    currency = currency,
    coverImageUri = coverImageUri,
    productUrl = productUrl,
    notes = notes,
    lastComparedAt = lastComparedAt,
    bestPriceMinor = bestPriceMinor,
    bestPlatform = bestPlatform,
    bestSummary = bestSummary,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
)

private fun Wish.toEntity(now: Long): WishEntity = WishEntity(
    uuid = uuid,
    name = name.trim(),
    brand = brand?.trim()?.takeIf { it.isNotEmpty() },
    model = model?.trim()?.takeIf { it.isNotEmpty() },
    targetPriceMinor = targetPriceMinor?.takeIf { it >= 0L },
    currency = currency.trim().ifEmpty { "CNY" },
    coverImageUri = coverImageUri?.trim()?.takeIf { it.isNotEmpty() },
    productUrl = productUrl?.trim()?.takeIf { it.isNotEmpty() },
    notes = notes?.trim()?.takeIf { it.isNotEmpty() },
    lastComparedAt = lastComparedAt,
    bestPriceMinor = bestPriceMinor,
    bestPlatform = bestPlatform?.trim()?.takeIf { it.isNotEmpty() },
    bestSummary = bestSummary?.trim()?.takeIf { it.isNotEmpty() },
    createdAt = if (createdAt > 0L) createdAt else now,
    updatedAt = now,
    deletedAt = deletedAt,
)

fun WishPriceQuoteEntity.toDomain(): WishPriceQuote = WishPriceQuote(
    uuid = uuid,
    wishUuid = wishUuid,
    platform = platform,
    title = title,
    priceMinor = priceMinor,
    currency = currency,
    promoNote = promoNote,
    sourceUrl = sourceUrl,
    sourceKind = sourceKind,
    fetchedAt = fetchedAt,
)

private fun WishPriceQuote.toEntity(): WishPriceQuoteEntity = WishPriceQuoteEntity(
    uuid = uuid,
    wishUuid = wishUuid,
    platform = platform.trim().ifEmpty { "其他" },
    title = title.trim(),
    priceMinor = priceMinor.coerceAtLeast(0L),
    currency = currency.trim().ifEmpty { "CNY" },
    promoNote = promoNote?.trim()?.takeIf { it.isNotEmpty() },
    sourceUrl = sourceUrl?.trim()?.takeIf { it.isNotEmpty() },
    sourceKind = sourceKind.trim().ifEmpty { "manual" },
    fetchedAt = fetchedAt,
)


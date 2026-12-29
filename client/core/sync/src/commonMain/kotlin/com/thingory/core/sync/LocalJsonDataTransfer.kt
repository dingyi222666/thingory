package com.thingory.core.sync

import com.thingory.core.database.CategoryDao
import com.thingory.core.database.CategoryEntity
import com.thingory.core.database.ItemDao
import com.thingory.core.database.ItemEntity
import com.thingory.core.database.ItemEventDao
import com.thingory.core.database.ItemEventEntity
import com.thingory.core.database.StockBatchEntity
import com.thingory.core.database.StockDao
import com.thingory.core.database.StockItemEntity
import com.thingory.core.database.SubscriptionDao
import com.thingory.core.database.SubscriptionEntity
import com.thingory.core.database.WishDao
import com.thingory.core.database.WishEntity
import com.thingory.core.database.WishPriceQuoteEntity
import com.thingory.core.database.epochMsToIso
import com.thingory.core.database.nowEpochMs
import com.thingory.shared.domain.BUILT_IN_CATEGORIES
import com.thingory.shared.domain.BackupSummary
import com.thingory.shared.domain.ItemEventType
import com.thingory.shared.domain.roundStockQuantity
import com.thingory.shared.repository.LocalDataTransfer
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 纯本地 JSON 备份与恢复实现（[LocalDataTransfer]）。
 * 直接读写本地 Room 数据库，导出为易读的结构化 UTF-8 JSON（schemaVersion = 3，向下兼容 v1/v2 备份），不依赖任何后端。
 */
class LocalJsonDataTransfer(
    private val itemDao: ItemDao,
    private val itemEventDao: ItemEventDao,
    private val categoryDao: CategoryDao,
    private val subscriptionDao: SubscriptionDao,
    private val stockDao: StockDao,
    private val wishDao: WishDao,
) : LocalDataTransfer {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun summary(): BackupSummary {
        val itemCount = itemDao.allIncludingDeleted().count { it.deletedAt == null }
        val eventCount = itemEventDao.all().size
        val stockCount = stockDao.allItemsIncludingDeleted().count { it.deletedAt == null }
        val subscriptionCount = subscriptionDao.allIncludingDeleted().count { it.deletedAt == null }
        val wishCount = wishDao.allWishesIncludingDeleted().count { it.deletedAt == null }
        val categoryCount = categoryDao.all().size
        return BackupSummary(
            itemCount = itemCount,
            eventCount = eventCount,
            stockCount = stockCount,
            subscriptionCount = subscriptionCount,
            wishCount = wishCount,
            categoryCount = categoryCount,
        )
    }

    override suspend fun exportJson(): Result<ByteArray> = runSuspendCatching {
        val categories = categoryDao.all().map { entity ->
            BackupCategory(
                id = entity.id,
                name = entity.name,
                sortOrder = entity.sortOrder,
            )
        }
        val items = itemDao.allIncludingDeleted()
            .filter { it.deletedAt == null }
            .map { entity ->
                BackupItem(
                    uuid = entity.uuid,
                    name = entity.name,
                    categoryId = entity.categoryId,
                    roomId = entity.roomId,
                    tagIds = entity.tagIds,
                    purchasePrice = entity.purchasePrice,
                    currency = entity.currency,
                    purchaseAt = entity.purchaseAt,
                    channel = entity.channel,
                    coverImageHash = entity.coverImageHash,
                    notes = entity.notes,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    deletedAt = entity.deletedAt,
                    brand = entity.brand,
                    model = entity.model,
                )
            }
        val events = itemEventDao.all().map { entity ->
            BackupItemEvent(
                uuid = entity.uuid,
                itemUuid = entity.itemUuid,
                type = entity.type,
                amount = entity.amount,
                occurredAt = entity.occurredAt,
                note = entity.note,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt,
            )
        }
        val subscriptions = subscriptionDao.allIncludingDeleted()
            .filter { it.deletedAt == null }
            .map { entity ->
                BackupSubscription(
                    uuid = entity.uuid,
                    name = entity.name,
                    priceMinor = entity.priceMinor,
                    currency = entity.currency,
                    cycleMonths = entity.cycleMonths,
                    nextChargeAt = entity.nextChargeAt,
                    notes = entity.notes,
                    iconImageUri = entity.iconImageUri,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    deletedAt = entity.deletedAt,
                )
            }

        val stockItems = stockDao.allItemsIncludingDeleted()
            .filter { it.deletedAt == null }
            .map { entity ->
                BackupStockItem(
                    uuid = entity.uuid,
                    name = entity.name,
                    unit = entity.unit,
                    categoryId = entity.categoryId,
                    location = entity.location,
                    alertDays = entity.alertDays,
                    minQuantity = entity.minQuantity,
                    lastUnitPriceMinor = entity.lastUnitPriceMinor,
                    currency = entity.currency,
                    notes = entity.notes,
                    coverImageUri = entity.coverImageUri,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    deletedAt = entity.deletedAt,
                )
            }
        val activeStockUuids = stockItems.map { it.uuid }.toSet()
        val stockBatches = stockDao.allBatchesIncludingDeleted()
            .filter { it.deletedAt == null && it.stockItemUuid in activeStockUuids && it.quantity > 0.0 }
            .map { entity ->
                BackupStockBatch(
                    uuid = entity.uuid,
                    stockItemUuid = entity.stockItemUuid,
                    quantity = entity.quantity,
                    expiresAt = entity.expiresAt,
                    openedAt = entity.openedAt,
                    purchasedAt = entity.purchasedAt,
                    unitPriceMinor = entity.unitPriceMinor,
                    location = entity.location,
                    note = entity.note,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    deletedAt = entity.deletedAt,
                )
            }
        val wishes = wishDao.allWishesIncludingDeleted()
            .filter { it.deletedAt == null }
            .map { entity ->
                BackupWish(
                    uuid = entity.uuid,
                    name = entity.name,
                    brand = entity.brand,
                    model = entity.model,
                    targetPriceMinor = entity.targetPriceMinor,
                    currency = entity.currency,
                    coverImageUri = entity.coverImageUri,
                    productUrl = entity.productUrl,
                    notes = entity.notes,
                    lastComparedAt = entity.lastComparedAt,
                    bestPriceMinor = entity.bestPriceMinor,
                    bestPlatform = entity.bestPlatform,
                    bestSummary = entity.bestSummary,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    deletedAt = entity.deletedAt,
                )
            }
        val activeWishUuids = wishes.map { it.uuid }.toSet()
        val wishQuotes = wishDao.allQuotes()
            .filter { it.wishUuid in activeWishUuids }
            .map { entity ->
                BackupWishPriceQuote(
                    uuid = entity.uuid,
                    wishUuid = entity.wishUuid,
                    platform = entity.platform,
                    title = entity.title,
                    priceMinor = entity.priceMinor,
                    currency = entity.currency,
                    promoNote = entity.promoNote,
                    sourceUrl = entity.sourceUrl,
                    sourceKind = entity.sourceKind,
                    fetchedAt = entity.fetchedAt,
                )
            }

        val snapshot = LocalBackupSnapshot(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            exportedAt = epochMsToIso(nowEpochMs()),
            categories = categories,
            items = items,
            events = events,
            subscriptions = subscriptions,
            stockItems = stockItems,
            stockBatches = stockBatches,
            wishes = wishes,
            wishQuotes = wishQuotes,
        )
        json.encodeToString(LocalBackupSnapshot.serializer(), snapshot).encodeToByteArray()
    }

    override suspend fun importJson(bytes: ByteArray): Result<String> = runSuspendCatching {
        val text = bytes.decodeToString().trim()
        require(text.isNotEmpty()) { "备份文件内容为空" }

        val snapshot = json.decodeFromString(LocalBackupSnapshot.serializer(), text)
        require(snapshot.schemaVersion in 1..CURRENT_SCHEMA_VERSION) {
            "不支持的备份文件版本：v${snapshot.schemaVersion}"
        }

        val now = nowEpochMs()

        val builtInSortOrderById = BUILT_IN_CATEGORIES.associate { it.id to it.sortOrder }
        val categoryEntities = snapshot.categories
            .filter { it.name.isNotBlank() }
            .map { cat ->
                val resolvedSortOrder = if (snapshot.schemaVersion < 2) {
                    builtInSortOrderById[cat.id] ?: cat.sortOrder
                } else {
                    cat.sortOrder
                }
                CategoryEntity(
                    id = cat.id,
                    name = cat.name.trim(),
                    sortOrder = resolvedSortOrder,
                )
            }
        if (categoryEntities.isNotEmpty()) {
            categoryDao.upsertList(categoryEntities)
        }

        val itemEntities = snapshot.items
            .filter { it.uuid.isNotBlank() && it.name.isNotBlank() }
            .map { item ->
                val created = item.createdAt.takeIf { it > 0L } ?: now
                val updated = item.updatedAt.takeIf { it > 0L } ?: created
                ItemEntity(
                    uuid = item.uuid.trim(),
                    name = item.name.trim(),
                    categoryId = item.categoryId,
                    roomId = item.roomId,
                    tagIds = item.tagIds,
                    purchasePrice = item.purchasePrice,
                    currency = item.currency,
                    purchaseAt = item.purchaseAt,
                    channel = item.channel,
                    coverImageHash = item.coverImageHash,
                    notes = item.notes,
                    createdAt = created,
                    updatedAt = updated,
                    deletedAt = item.deletedAt,
                    brand = item.brand?.trim()?.takeIf { it.isNotEmpty() },
                    model = item.model?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
        if (itemEntities.isNotEmpty()) {
            itemDao.upsert(itemEntities)
        }

        val eventEntities = snapshot.events
            .filter { it.uuid.isNotBlank() && it.itemUuid.isNotBlank() }
            .map { event ->
                val normalizedType = event.type.trim().lowercase()
                require(normalizedType in VALID_EVENT_TYPES) {
                    "备份包含无法识别的事件类型：${event.type}"
                }
                val created = event.createdAt.takeIf { it > 0L } ?: now
                val updated = event.updatedAt.takeIf { it > 0L } ?: created
                ItemEventEntity(
                    uuid = event.uuid.trim(),
                    itemUuid = event.itemUuid.trim(),
                    type = normalizedType,
                    amount = event.amount.coerceAtLeast(0L),
                    occurredAt = event.occurredAt,
                    note = event.note,
                    createdAt = created,
                    updatedAt = updated,
                )
            }
        if (eventEntities.isNotEmpty()) {
            itemEventDao.upsertList(eventEntities)
        }

        val subscriptionEntities = snapshot.subscriptions
            .filter { it.uuid.isNotBlank() && it.name.isNotBlank() }
            .map { sub ->
                val created = sub.createdAt.takeIf { it > 0L } ?: now
                val updated = sub.updatedAt.takeIf { it > 0L } ?: created
                SubscriptionEntity(
                    uuid = sub.uuid.trim(),
                    name = sub.name.trim(),
                    priceMinor = sub.priceMinor.coerceAtLeast(0L),
                    currency = sub.currency.trim().ifEmpty { "CNY" },
                    cycleMonths = sub.cycleMonths.coerceAtLeast(1),
                    nextChargeAt = sub.nextChargeAt,
                    notes = sub.notes,
                    iconImageUri = sub.iconImageUri?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = created,
                    updatedAt = updated,
                    deletedAt = sub.deletedAt,
                )
            }
        if (subscriptionEntities.isNotEmpty()) {
            subscriptionDao.upsertList(subscriptionEntities)
        }

        val stockItemEntities = snapshot.stockItems
            .filter { it.uuid.isNotBlank() && it.name.isNotBlank() }
            .map { stock ->
                val created = stock.createdAt.takeIf { it > 0L } ?: now
                val updated = stock.updatedAt.takeIf { it > 0L } ?: created
                StockItemEntity(
                    uuid = stock.uuid.trim(),
                    name = stock.name.trim(),
                    unit = stock.unit.trim().ifEmpty { "个" },
                    categoryId = stock.categoryId,
                    location = stock.location?.trim()?.takeIf { it.isNotEmpty() },
                    alertDays = stock.alertDays.coerceAtLeast(0),
                    minQuantity = stock.minQuantity?.let { roundStockQuantity(it) },
                    lastUnitPriceMinor = stock.lastUnitPriceMinor?.takeIf { it >= 0L },
                    currency = stock.currency.trim().ifEmpty { "CNY" },
                    notes = stock.notes?.trim()?.takeIf { it.isNotEmpty() },
                    coverImageUri = stock.coverImageUri?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = created,
                    updatedAt = updated,
                    deletedAt = stock.deletedAt,
                )
            }
        if (stockItemEntities.isNotEmpty()) {
            stockDao.upsertItems(stockItemEntities)
        }

        val stockBatchEntities = snapshot.stockBatches
            .filter { it.uuid.isNotBlank() && it.stockItemUuid.isNotBlank() }
            .map { batch ->
                val created = batch.createdAt.takeIf { it > 0L } ?: now
                val updated = batch.updatedAt.takeIf { it > 0L } ?: created
                StockBatchEntity(
                    uuid = batch.uuid.trim(),
                    stockItemUuid = batch.stockItemUuid.trim(),
                    quantity = roundStockQuantity(batch.quantity),
                    expiresAt = batch.expiresAt,
                    openedAt = batch.openedAt,
                    purchasedAt = batch.purchasedAt,
                    unitPriceMinor = batch.unitPriceMinor?.takeIf { it >= 0L },
                    location = batch.location?.trim()?.takeIf { it.isNotEmpty() },
                    note = batch.note?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = created,
                    updatedAt = updated,
                    deletedAt = batch.deletedAt,
                )
            }
        if (stockBatchEntities.isNotEmpty()) {
            stockDao.upsertBatches(stockBatchEntities)
        }

        val wishEntities = snapshot.wishes
            .filter { it.uuid.isNotBlank() && it.name.isNotBlank() }
            .map { wish ->
                val created = wish.createdAt.takeIf { it > 0L } ?: now
                val updated = wish.updatedAt.takeIf { it > 0L } ?: created
                WishEntity(
                    uuid = wish.uuid.trim(),
                    name = wish.name.trim(),
                    brand = wish.brand?.trim()?.takeIf { it.isNotEmpty() },
                    model = wish.model?.trim()?.takeIf { it.isNotEmpty() },
                    targetPriceMinor = wish.targetPriceMinor?.takeIf { it >= 0L },
                    currency = wish.currency.trim().ifEmpty { "CNY" },
                    coverImageUri = wish.coverImageUri?.trim()?.takeIf { it.isNotEmpty() },
                    productUrl = wish.productUrl?.trim()?.takeIf { it.isNotEmpty() },
                    notes = wish.notes?.trim()?.takeIf { it.isNotEmpty() },
                    lastComparedAt = wish.lastComparedAt,
                    bestPriceMinor = wish.bestPriceMinor?.takeIf { it >= 0L },
                    bestPlatform = wish.bestPlatform?.trim()?.takeIf { it.isNotEmpty() },
                    bestSummary = wish.bestSummary?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = created,
                    updatedAt = updated,
                    deletedAt = wish.deletedAt,
                )
            }
        if (wishEntities.isNotEmpty()) {
            wishDao.upsertWishes(wishEntities)
        }

        val wishQuoteEntities = snapshot.wishQuotes
            .filter { it.uuid.isNotBlank() && it.wishUuid.isNotBlank() }
            .map { quote ->
                WishPriceQuoteEntity(
                    uuid = quote.uuid.trim(),
                    wishUuid = quote.wishUuid.trim(),
                    platform = quote.platform.trim().ifEmpty { "其他" },
                    title = quote.title.trim(),
                    priceMinor = quote.priceMinor.coerceAtLeast(0L),
                    currency = quote.currency.trim().ifEmpty { "CNY" },
                    promoNote = quote.promoNote?.trim()?.takeIf { it.isNotEmpty() },
                    sourceUrl = quote.sourceUrl?.trim()?.takeIf { it.isNotEmpty() },
                    sourceKind = quote.sourceKind.trim().ifEmpty { "manual" },
                    fetchedAt = quote.fetchedAt.takeIf { it > 0L } ?: now,
                )
            }
        if (wishQuoteEntities.isNotEmpty()) {
            wishDao.upsertQuotes(wishQuoteEntities)
        }

        val activeItems = itemEntities.count { it.deletedAt == null }
        val activeStocks = stockItemEntities.count { it.deletedAt == null }
        val activeSubscriptions = subscriptionEntities.count { it.deletedAt == null }
        val activeWishes = wishEntities.count { it.deletedAt == null }
        val summaryParts = buildList {
            add("$activeItems 件物品")
            if (activeStocks > 0) add("$activeStocks 项囤货")
            add("${eventEntities.size} 条事件")
            add("$activeSubscriptions 项订阅")
            if (activeWishes > 0) add("$activeWishes 个心愿")
        }
        "已导入 ${summaryParts.joinToString("、")}"
    }

    private inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        Result.failure(t)
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 4
        private val VALID_EVENT_TYPES: Set<String> =
            ItemEventType.entries.map { it.name.lowercase() }.toSet()
    }
}

@Serializable
internal data class LocalBackupSnapshot(
    val schemaVersion: Int = LocalJsonDataTransfer.CURRENT_SCHEMA_VERSION,
    val exportedAt: String = "",
    val categories: List<BackupCategory> = emptyList(),
    val items: List<BackupItem> = emptyList(),
    val events: List<BackupItemEvent> = emptyList(),
    val subscriptions: List<BackupSubscription> = emptyList(),
    val stockItems: List<BackupStockItem> = emptyList(),
    val stockBatches: List<BackupStockBatch> = emptyList(),
    val wishes: List<BackupWish> = emptyList(),
    val wishQuotes: List<BackupWishPriceQuote> = emptyList(),
)

@Serializable
internal data class BackupCategory(
    val id: Int,
    val name: String,
    val sortOrder: Int = 100,
)

@Serializable
internal data class BackupItem(
    val uuid: String,
    val name: String,
    val categoryId: Int? = null,
    val roomId: String? = null,
    val tagIds: List<Int> = emptyList(),
    val purchasePrice: Long? = null,
    val currency: String? = null,
    val purchaseAt: Long? = null,
    val channel: String? = null,
    val coverImageHash: String? = null,
    val notes: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
    val brand: String? = null,
    val model: String? = null,
)

@Serializable
internal data class BackupItemEvent(
    val uuid: String,
    val itemUuid: String,
    val type: String,
    val amount: Long,
    val occurredAt: Long? = null,
    val note: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

@Serializable
internal data class BackupSubscription(
    val uuid: String,
    val name: String,
    val priceMinor: Long,
    val currency: String = "CNY",
    val cycleMonths: Int = 1,
    val nextChargeAt: Long? = null,
    val notes: String? = null,
    val iconImageUri: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

@Serializable
internal data class BackupStockItem(
    val uuid: String,
    val name: String,
    val unit: String = "个",
    val categoryId: Int? = null,
    val location: String? = null,
    val alertDays: Int = 7,
    val minQuantity: Double? = null,
    val lastUnitPriceMinor: Long? = null,
    val currency: String = "CNY",
    val notes: String? = null,
    val coverImageUri: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

@Serializable
internal data class BackupStockBatch(
    val uuid: String,
    val stockItemUuid: String,
    val quantity: Double,
    val expiresAt: Long? = null,
    val openedAt: Long? = null,
    val purchasedAt: Long? = null,
    val unitPriceMinor: Long? = null,
    val location: String? = null,
    val note: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

@Serializable
internal data class BackupWish(
    val uuid: String,
    val name: String,
    val brand: String? = null,
    val model: String? = null,
    val targetPriceMinor: Long? = null,
    val currency: String = "CNY",
    val coverImageUri: String? = null,
    val productUrl: String? = null,
    val notes: String? = null,
    val lastComparedAt: Long? = null,
    val bestPriceMinor: Long? = null,
    val bestPlatform: String? = null,
    val bestSummary: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

@Serializable
internal data class BackupWishPriceQuote(
    val uuid: String,
    val wishUuid: String,
    val platform: String,
    val title: String = "",
    val priceMinor: Long,
    val currency: String = "CNY",
    val promoNote: String? = null,
    val sourceUrl: String? = null,
    val sourceKind: String = "manual",
    val fetchedAt: Long = 0L,
)

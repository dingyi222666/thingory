package com.thingory.core.sync

import com.thingory.core.database.CategoryDao
import com.thingory.core.database.CategoryEntity
import com.thingory.core.database.ItemDao
import com.thingory.core.database.ItemEntity
import com.thingory.core.database.ItemEventDao
import com.thingory.core.database.ItemEventEntity
import com.thingory.core.database.SubscriptionDao
import com.thingory.core.database.SubscriptionEntity
import com.thingory.core.database.epochMsToIso
import com.thingory.core.database.nowEpochMs
import com.thingory.shared.domain.BUILT_IN_CATEGORIES
import com.thingory.shared.domain.BackupSummary
import com.thingory.shared.domain.ItemEventType
import com.thingory.shared.repository.LocalDataTransfer
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 纯本地 JSON 备份与恢复实现（[LocalDataTransfer]）。
 * 直接读写本地 Room 数据库，导出为易读的结构化 UTF-8 JSON（schemaVersion = 2，向下兼容 v1 备份），不依赖任何后端。
 */
class LocalJsonDataTransfer(
    private val itemDao: ItemDao,
    private val itemEventDao: ItemEventDao,
    private val categoryDao: CategoryDao,
    private val subscriptionDao: SubscriptionDao,
) : LocalDataTransfer {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun summary(): BackupSummary {
        val itemCount = itemDao.allIncludingDeleted().count { it.deletedAt == null }
        val eventCount = itemEventDao.all().size
        val subscriptionCount = subscriptionDao.allIncludingDeleted().count { it.deletedAt == null }
        val categoryCount = categoryDao.all().size
        return BackupSummary(
            itemCount = itemCount,
            eventCount = eventCount,
            subscriptionCount = subscriptionCount,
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
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                    deletedAt = entity.deletedAt,
                )
            }

        val snapshot = LocalBackupSnapshot(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            exportedAt = epochMsToIso(nowEpochMs()),
            categories = categories,
            items = items,
            events = events,
            subscriptions = subscriptions,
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
                    createdAt = created,
                    updatedAt = updated,
                    deletedAt = sub.deletedAt,
                )
            }
        if (subscriptionEntities.isNotEmpty()) {
            subscriptionDao.upsertList(subscriptionEntities)
        }

        val activeItems = itemEntities.count { it.deletedAt == null }
        val activeSubscriptions = subscriptionEntities.count { it.deletedAt == null }
        "已导入 $activeItems 件物品、${eventEntities.size} 条事件、$activeSubscriptions 项订阅"
    }

    private inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        Result.failure(t)
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 2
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
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

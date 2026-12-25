package com.thingory.core.database

import com.thingory.shared.domain.Category
import com.thingory.shared.domain.CategoryNormalizer
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ItemEvent
import com.thingory.shared.domain.ItemEventType
import com.thingory.shared.domain.Room
import com.thingory.shared.domain.Subscription
import com.thingory.shared.domain.Tag
import com.thingory.shared.repository.ItemEventRepository
import com.thingory.shared.repository.ItemRepository
import com.thingory.shared.repository.SubscriptionRepository
import com.thingory.shared.repository.TaxonomyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    createdAt = if (createdAt > 0) createdAt else now,
    updatedAt = now,
    deletedAt = null,
)

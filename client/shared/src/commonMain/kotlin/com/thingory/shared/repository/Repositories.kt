package com.thingory.shared.repository

import com.thingory.shared.domain.Category
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ItemEvent
import com.thingory.shared.domain.Room
import com.thingory.shared.domain.Subscription
import com.thingory.shared.domain.Tag
import kotlinx.coroutines.flow.Flow

/**
 * Repository 接口 —— local-first：MVP 全部由本地 Room 实现，
 * 同步由 core:sync 在后台对齐（接口设计不感知服务器是否存在）。
 * 实现与 Koin 装配 TODO(W1)。
 */
interface ItemRepository {

    /** 未删除物品，按 updatedAt 倒序。 */
    fun observeItems(): Flow<List<Item>>

    suspend fun getItem(uuid: String): Item?

    suspend fun upsert(item: Item)

    suspend fun upsertBatch(items: List<Item>)

    /** 软删（墓碑）。[at] 为 epoch ms。 */
    suspend fun softDelete(uuid: String, at: Long)
}

interface ItemEventRepository {

    fun observeEvents(itemUuid: String): Flow<List<ItemEvent>>

    /** 观察全部事件（供家当页实时聚合全墙净投入与日均成本）。 */
    fun observeAllEvents(): Flow<List<ItemEvent>>

    suspend fun add(event: ItemEvent)

    /** 新增或更新单条生命周期事件（同 uuid 覆盖更新）。 */
    suspend fun upsert(event: ItemEvent)

    suspend fun deleteEvent(uuid: String)
}

/** 分类 / 房间 / 标签的统一 taxonomy 仓库（v0 足够）。 */
interface TaxonomyRepository {

    fun observeCategories(): Flow<List<Category>>

    fun observeRooms(): Flow<List<Room>>

    fun observeTags(): Flow<List<Tag>>

    suspend fun upsertCategory(category: Category)

    suspend fun resolveOrCreateCategory(rawName: String, allowCreate: Boolean = true): Category?

    suspend fun mergeCategory(fromCategoryId: Int, toCategoryId: Int): Int

    suspend fun deleteCategoryIfEmpty(categoryId: Int)

    suspend fun upsertRoom(room: Room)

    suspend fun upsertTag(tag: Tag)
}

/**
 * 订阅仓库（本地数据，参考小小记物订阅管理；server 契约暂无订阅实体，不参与同步）。
 */
interface SubscriptionRepository {

    /** 有效订阅，下次扣费日升序（未记录排最后）。 */
    fun observeSubscriptions(): Flow<List<Subscription>>

    suspend fun upsert(subscription: Subscription)

    /** 软删（墓碑）。[at] 为 epoch ms。 */
    suspend fun softDelete(uuid: String, at: Long)
}

package com.thingory.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 物品生命周期事件表（「物品的一生」，Room schema v0 → version = 1）。
 * 字段与 shared.domain.ItemEvent 同型；type 存传输字面量（buy/maintenance/repair/accessory/sell，
 * 全小写，与 server 契约及 core:network ItemTypeDto @SerialName 一致），映射点在 repository 层。
 * 金额口径：最小货币单位（分）、非负；收支方向由 type 决定，不存负数。
 * created_at/updated_at：epoch ms。注意 server ItemEventDto 当前不携带时间戳（2026-09-04 契约），
 * 故由写入方（repository / 同步引擎）以本地 now() 填充。
 */
@Entity(tableName = "item_events")
data class ItemEventEntity(
    @PrimaryKey val uuid: String,
    @ColumnInfo(name = "item_uuid") val itemUuid: String,
    /** 传输字面量全小写：buy / maintenance / repair / accessory / sell */
    @ColumnInfo(name = "type") val type: String,
    /** 最小货币单位（分），非负 */
    @ColumnInfo(name = "amount") val amount: Long,
    /** epoch ms，NULL = 未记录具体发生时间（展示回落到 created_at） */
    @ColumnInfo(name = "occurred_at") val occurredAt: Long?,
    @ColumnInfo(name = "note") val note: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

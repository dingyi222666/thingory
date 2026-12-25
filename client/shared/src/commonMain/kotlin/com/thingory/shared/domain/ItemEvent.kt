package com.thingory.shared.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 生命周期事件类型（买入/保养/维修/配件/卖出）。
 * 传输字面量为全小写（与 server 契约一致，经 [SerialName] 映射）。
 */
@Serializable
enum class ItemEventType {
    @SerialName("buy") BUY,
    @SerialName("maintenance") MAINTENANCE,
    @SerialName("repair") REPAIR,
    @SerialName("accessory") ACCESSORY,
    @SerialName("sell") SELL,
}

/**
 * 物品生命周期事件（「物品的一生」）——与 server 契约对齐。
 * 金额约定：一律为非负数（最小货币单位）；收支方向由 type 决定
 * （BUY/MAINTENANCE/REPAIR/ACCESSORY = 支出，SELL = 收入），不使用负数传输。
 */
@Serializable
data class ItemEvent(
    val uuid: String,
    val itemUuid: String,
    val type: ItemEventType,
    /** 金额（最小货币单位，非负）；收支方向由 [type] 决定 */
    val amount: Long,
    /** epoch ms，null = 未记录具体发生时间（回落到 createdAt） */
    val occurredAt: Long? = null,
    val note: String? = null,
)

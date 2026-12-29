package com.thingory.shared.domain

import kotlinx.serialization.Serializable

/**
 * 订阅（会员/云服务等周期扣费，参考小小记物的订阅管理）。
 * 本地数据：server 契约暂无订阅实体，不参与多端同步。
 */
@Serializable
data class Subscription(
    val uuid: String,
    val name: String,
    /** 每期费用（最小货币单位「分」） */
    val priceMinor: Long,
    /** "CNY" | "USD" */
    val currency: String,
    /** 计费周期（月）：1 = 月付，12 = 年付；月均成本 = priceMinor / cycleMonths */
    val cycleMonths: Int,
    /** 下次扣费日（epoch ms）；null = 未记录 */
    val nextChargeAt: Long?,
    val iconImageUri: String? = null,
    val notes: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

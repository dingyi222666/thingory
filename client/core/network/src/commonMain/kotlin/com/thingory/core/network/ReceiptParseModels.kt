package com.thingory.core.network

import com.thingory.shared.repository.NormalizedBox2D

/**
 * Koog 多模态 Agent 识别订单截图或实物照片后的结构化结果。
 */
data class ReceiptParseResult(
    /** "order" | "photo" */
    val mode: String,
    val channel: String?,
    val orderTime: String?,
    val currency: String?,
    val orderPaidMinor: Long?,
    val items: List<ParsedReceiptItem>,
)

/** 与 [ReceiptParseResult] 等价的语义别名，供 Agent 结果契约直接引用。 */
typealias ParsedReceipt = ReceiptParseResult

data class ParsedReceiptItem(
    val name: String,
    val paidPriceMinor: Long?,
    val quantity: Int,
    val shop: String?,
    val purchasedAt: String?,
    val confidence: Double,
    val brand: String?,
    val model: String?,
    val category: String?,
    val color: String?,
    val description: String?,
    val estimatedPriceMinor: Long?,
    val estimateNote: String?,
    val box2d: NormalizedBox2D? = null,
)

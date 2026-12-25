package com.thingory.shared.domain

import kotlinx.serialization.Serializable

/**
 * 物品 —— 与 server 契约对齐的领域模型（2026-09-04 按 server 运行代码对账版）。
 * 金额一律用最小货币单位（分），避免浮点误差；未定价物品 purchasePrice/currency 为 null。
 * 字段口径（与 core:network ItemDto 同型，JSON 传输为 camelCase）：
 * - categoryId：服务端分类自增 id（Int?），tagIds：服务端标签自增 id 列表（List<Int>）；
 * - createdAt/updatedAt/deletedAt：传输形态为 ISO-8601 字符串（如 "2026-09-04T07:00:00.000Z"）
 *   或 null；本地存储口径为 epoch ms（core:database ItemEntity），转换在 network/repository 映射层；
 * - purchaseAt：始终为 epoch ms 数字或 null；
 * - currency：服务端枚举约束 CNY|USD，缺省服务端按 "CNY" 处理。
 * 同步约定：uuid 主键（客户端生成），updatedAt 为 LWW 依据（本地保证非空，可空仅镜像传输形态），
 * deletedAt 为软删墓碑。
 */
@Serializable
data class Item(
    val uuid: String,
    val name: String,
    /** 服务端分类自增 id；null = 未分类（分类为可选维度） */
    val categoryId: Int? = null,
    /** null = 未归位（房间为可选维度） */
    val roomId: String? = null,
    /** 服务端标签自增 id 列表 */
    val tagIds: List<Int> = emptyList(),
    /** 最小货币单位（如「分」），null = 未记录价格 */
    val purchasePrice: Long? = null,
    /** 服务端枚举 CNY|USD；缺省服务端按 "CNY" 处理；与 purchasePrice 成对为 null */
    val currency: String? = null,
    /** epoch ms，null = 未记录购买时间 */
    val purchaseAt: Long? = null,
    /** 购买渠道（店铺/平台） */
    val channel: String? = null,
    /** 透明底封面图内容寻址 hash（sha256），null = 无图 */
    val coverImageHash: String? = null,
    /** 备注 */
    val notes: String? = null,
    /** ISO-8601 字符串（传输口径）；null 仅出现在传输防御场景 */
    val createdAt: String? = null,
    /** ISO-8601 字符串（传输口径）；本地 LWW 时钟由 repository 层保证有值 */
    val updatedAt: String? = null,
    /** 软删墓碑，ISO-8601 字符串（传输口径）；null = 未删除 */
    val deletedAt: String? = null,
    /** 规范化品牌展示名（如 "Apple"、"Sony"、"Dell"、"小米"）；null = 未记录 */
    val brand: String? = null,
    /** 去除了品牌前缀的核心型号/系列名（如 "iPhone 16 Pro"、"U2723QE"、"WH-1000XM5"）；null = 未记录 */
    val model: String? = null,
)

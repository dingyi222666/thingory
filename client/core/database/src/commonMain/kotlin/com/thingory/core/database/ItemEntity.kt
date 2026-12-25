package com.thingory.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 物品表（Room schema v0 → version = 1）。字段与 shared.domain.Item 一致
 * （2026-09-04 按 server 运行代码对账版）。
 * 命名口径：列名为本地存储用的 snake_case，仅存在于本机数据库；
 * JSON 传输字段一律 camelCase（见 core:network Dtos.kt），两者互不映射。
 * 存储口径：createdAt/updatedAt（及 deletedAt）本地存 epoch ms Long；传输形态为
 * ISO-8601 字符串（server 响应）——epoch ms ↔ ISO 的转换点在 core:network / repository
 * 映射层，本表不感知。categoryId/tagIds 为服务端自增 id（与 server items 表一致）。
 * 同步元数据约定：
 * - uuid：主键，客户端生成；
 * - updated_at：毫秒时间戳，同步 LWW（last-write-wins）依据；
 * - deleted_at：软删墓碑，NULL = 未删除。
 */
@Entity(
    tableName = "items",
    indices = [
        Index(value = ["category_id"]),
        Index(value = ["brand"]),
    ],
)
data class ItemEntity(
    @PrimaryKey val uuid: String,
    @ColumnInfo(name = "name") val name: String,
    /** 服务端分类自增 id；NULL = 未分类 */
    @ColumnInfo(name = "category_id") val categoryId: Int?,
    /** NULL = 未归位 */
    @ColumnInfo(name = "room_id") val roomId: String?,
    // 服务端标签自增 id；经 [TagIdsConverter] 以逗号分隔存储；标签多/需按标签查询时再拆表
    @ColumnInfo(name = "tag_ids") val tagIds: List<Int>,
    /** 最小货币单位（如「分」），避免浮点误差；NULL = 未记录价格 */
    @ColumnInfo(name = "purchase_price") val purchasePrice: Long?,
    /** 服务端枚举 CNY|USD（缺省服务端按 "CNY"）；与 purchase_price 成对为 NULL */
    @ColumnInfo(name = "currency") val currency: String?,
    /** epoch ms，NULL = 未记录购买时间 */
    @ColumnInfo(name = "purchase_at") val purchaseAt: Long?,
    /** 购买渠道（店铺/平台） */
    @ColumnInfo(name = "channel") val channel: String?,
    /** 透明底封面图内容寻址 hash（sha256），NULL = 无图 */
    @ColumnInfo(name = "cover_image_hash") val coverImageHash: String?,
    /** 备注 */
    @ColumnInfo(name = "notes") val notes: String?,
    /** 本地存 epoch ms；传输为 ISO-8601 字符串（转换点在 network/repository 层） */
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** 本地存 epoch ms，LWW 依据；传输为 ISO-8601 字符串（转换点在 network/repository 层） */
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** 软删墓碑（epoch ms），NULL = 未删除 */
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
    /** 规范化品牌展示名（如 "Apple"、"Sony"、"小米"）；NULL = 未记录 */
    @ColumnInfo(name = "brand") val brand: String? = null,
    /** 去除了品牌前缀的核心型号/系列名（如 "iPhone 16 Pro"、"U2723QE"）；NULL = 未记录 */
    @ColumnInfo(name = "model") val model: String? = null,
)

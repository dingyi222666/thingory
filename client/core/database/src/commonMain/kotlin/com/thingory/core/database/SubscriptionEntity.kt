package com.thingory.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 订阅表（Room schema v1 → version = 2，见 [AppDatabase.MIGRATION_1_2]）。
 * 参考「小小记物」的订阅管理：会员/云服务这类周期扣费，记每期费用与下次扣费日。
 *
 * 存储口径与 items 表一致：epoch ms Long、snake_case 列名、软删墓碑；
 * 订阅是本地数据（不参与服务端同步，server 契约暂无订阅实体）。
 */
@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val uuid: String,
    /** 服务/会员名（如 iCloud、Netflix） */
    @ColumnInfo(name = "name") val name: String,
    /** 每期费用（最小货币单位「分」） */
    @ColumnInfo(name = "price_minor") val priceMinor: Long,
    /** "CNY" | "USD" */
    @ColumnInfo(name = "currency") val currency: String,
    /** 计费周期（月）：1 = 月付，12 = 年付；其余值按月折算月均成本 */
    @ColumnInfo(name = "cycle_months") val cycleMonths: Int,
    /** 下次扣费日（epoch ms，UTC 零点口径）；NULL = 未记录 */
    @ColumnInfo(name = "next_charge_at") val nextChargeAt: Long?,
    /** 备注 */
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "icon_image_uri") val iconImageUri: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** LWW 依据（本地编辑时间） */
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** 软删墓碑，NULL = 有效 */
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

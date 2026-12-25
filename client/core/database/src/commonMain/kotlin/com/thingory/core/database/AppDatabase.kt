package com.thingory.core.database

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.thingory.shared.domain.BUILT_IN_CATEGORIES

/**
 * Room KMP 数据库。
 *
 * 版本演进：
 * - v1 → v2（[MIGRATION_1_2]）：新增 subscriptions 表（订阅管理，本地数据不参与同步）。
 * - v2 → v3（[MIGRATION_2_3]）：items 表新增 brand / model 列与索引；categories 表新增 sort_order 列、
 *   更新 id=1..5 排序并幂等补齐 id=6..18 细分内置分类（绝不篡改老用户 id=1..5 语义归属）。
 *
 * 所有迁移均采用纯 KMP [SQLiteConnection] API，Android / iOS 双平台通用。
 * schema 导出目录由根 `room { schemaDirectory(...) }` 配置到本模块 schemas/。
 */
@Database(
    entities = [
        ItemEntity::class,
        ItemEventEntity::class,
        CategoryEntity::class,
        SubscriptionEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@ConstructedBy(AppDatabaseConstructor::class)
@TypeConverters(TagIdsConverter::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun itemDao(): ItemDao

    abstract fun itemEventDao(): ItemEventDao

    abstract fun categoryDao(): CategoryDao

    abstract fun subscriptionDao(): SubscriptionDao

    companion object {
        const val DB_FILE_NAME: String = "thingory.db"

        /** v1 → v2：新建订阅表（列定义与 [SubscriptionEntity] 严格一致，Room 启动校验依赖它）。 */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `subscriptions` (" +
                        "`uuid` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`price_minor` INTEGER NOT NULL, " +
                        "`currency` TEXT NOT NULL, " +
                        "`cycle_months` INTEGER NOT NULL, " +
                        "`next_charge_at` INTEGER, " +
                        "`notes` TEXT, " +
                        "`created_at` INTEGER NOT NULL, " +
                        "`updated_at` INTEGER NOT NULL, " +
                        "`deleted_at` INTEGER, " +
                        "PRIMARY KEY(`uuid`))",
                )
            }
        }

        /**
         * v2 → v3：
         * 1. `items` 新增 `brand`、`model` 列及 `category_id`、`brand` 索引；
         * 2. `categories` 新增 `sort_order` 列，校准 `id=1..5` 顺序并幂等补齐 `id=6..18` 内置细分分类。
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE `items` ADD COLUMN `brand` TEXT DEFAULT NULL")
                connection.execSQL("ALTER TABLE `items` ADD COLUMN `model` TEXT DEFAULT NULL")
                connection.execSQL("CREATE INDEX IF NOT EXISTS `index_items_category_id` ON `items` (`category_id`)")
                connection.execSQL("CREATE INDEX IF NOT EXISTS `index_items_brand` ON `items` (`brand`)")
                connection.execSQL("ALTER TABLE `categories` ADD COLUMN `sort_order` INTEGER NOT NULL DEFAULT 100")

                for (spec in BUILT_IN_CATEGORIES) {
                    val escapedName = spec.name.replace("'", "''")
                    if (spec.id <= 5) {
                        connection.execSQL(
                            "UPDATE `categories` SET `sort_order` = ${spec.sortOrder} WHERE `id` = ${spec.id}",
                        )
                    } else {
                        connection.execSQL(
                            "INSERT OR IGNORE INTO `categories` (`id`, `name`, `sort_order`) " +
                                "SELECT ${spec.id}, '$escapedName', ${spec.sortOrder} " +
                                "WHERE NOT EXISTS (SELECT 1 FROM `categories` WHERE `name` = '$escapedName')",
                        )
                    }
                }
            }
        }
    }
}

/** Room KMP 构造器：由 KSP 在 Android / iOS 各目标自动生成 actual 实现。 */
@Suppress("KotlinNoActualForExpect", "NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}

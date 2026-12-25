package com.thingory.core.database

import com.thingory.shared.domain.BUILT_IN_CATEGORIES
import com.thingory.shared.domain.BrandNormalizer

/** 内置默认 18 个细分用途型分类（由 [BUILT_IN_CATEGORIES] 统一派生，避免双处定义漂移）。 */
val DEFAULT_CATEGORIES: List<CategoryEntity> = BUILT_IN_CATEGORIES.map { spec ->
    CategoryEntity(
        id = spec.id,
        name = spec.name,
        sortOrder = spec.sortOrder,
    )
}

/**
 * 幂等增量初始化与补齐内置 18 分类：
 * - 首次启动（空表）：直接写入全部 18 个默认分类；
 * - 老库升级（仅有 `id=1..5` 或缺失部分内置类）：补齐缺失的 `id=6..18`（若已有同名分类则跳过防重名），
 *   并校准未改名的内置分类 `sort_order`；绝不篡改用户已有分类语义。
 */
suspend fun seedDefaultCategoriesIfEmpty(categoryDao: CategoryDao) {
    val existing = categoryDao.all()
    if (existing.isEmpty()) {
        categoryDao.upsertList(DEFAULT_CATEGORIES)
        return
    }

    val existingById = existing.associateBy { it.id }
    val existingNames = existing.map { it.name.trim().lowercase() }.toSet()
    val toUpsert = mutableListOf<CategoryEntity>()

    for (spec in BUILT_IN_CATEGORIES) {
        val current = existingById[spec.id]
        if (current == null) {
            if (spec.name.lowercase() !in existingNames) {
                toUpsert += CategoryEntity(
                    id = spec.id,
                    name = spec.name,
                    sortOrder = spec.sortOrder,
                )
            }
        } else if (current.name.trim() == spec.name && current.sortOrder != spec.sortOrder) {
            toUpsert += current.copy(sortOrder = spec.sortOrder)
        }
    }

    if (toUpsert.isNotEmpty()) {
        categoryDao.upsertList(toUpsert)
    }
}

/**
 * 无损回填历史实物识图记录中埋在 `notes` 里的 `"品牌：… · 型号：…"` 到结构化 `brand` / `model` 列。
 * - 仅填补当前为空的列，绝不覆盖用户或 Agent 已写入的品牌/型号；
 * - 保留原始 `notes` 与 `updatedAt`，避免老物品升级后跳动排序。
 */
suspend fun backfillLegacyBrandModelIfNeeded(itemDao: ItemDao) {
    val active = itemDao.allActive()
    if (active.isEmpty()) return

    val updated = mutableListOf<ItemEntity>()
    for (entity in active) {
        val missingBrand = entity.brand.isNullOrBlank()
        val missingModel = entity.model.isNullOrBlank()
        if (!missingBrand && !missingModel) continue

        val notes = entity.notes
        if (notes.isNullOrBlank() || (!notes.contains("品牌") && !notes.contains("型号"))) {
            continue
        }

        val (extractedBrand, extractedModel) = BrandNormalizer.extractBrandModelFromLegacyNotes(notes)
        val nextBrand = if (missingBrand) extractedBrand else entity.brand
        val nextModel = if (missingModel) {
            BrandNormalizer.normalizeModel(extractedModel, nextBrand)
        } else {
            entity.model
        }

        if (nextBrand != entity.brand || nextModel != entity.model) {
            updated += entity.copy(
                brand = nextBrand,
                model = nextModel,
            )
        }
    }

    if (updated.isNotEmpty()) {
        itemDao.upsertBatch(updated)
    }
}

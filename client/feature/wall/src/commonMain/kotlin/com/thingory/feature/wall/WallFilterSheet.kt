package com.thingory.feature.wall

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismChip
import com.prismui.components.PrismDivider
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismText
import com.prismui.components.PrismTextField
import com.prismui.components.PrismTonalButton
import com.prismui.components.TonalButtonSize
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.AmberButton
import com.thingory.shared.domain.BrandNormalizer

/**
 * 家当页多维联动筛选半屏面板（状态 → 分类 → 品牌 → 型号渐进披露）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WallFilterSheet(
    currentFilter: WallFilterState,
    hasSoldItems: Boolean,
    computeFacets: (WallFilterState) -> WallFilterFacets,
    previewMatchCount: (WallFilterState) -> Int,
    onApply: (WallFilterState) -> Unit,
    onRequestOrganize: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    var draft by remember { mutableStateOf(currentFilter) }
    var brandSearchQuery by remember { mutableStateOf("") }

    val facets = computeFacets(draft)
    val matchCount = previewMatchCount(draft)

    fun cascadeDraft(next: WallFilterState): WallFilterState {
        val nextFacets = computeFacets(next)
        val validCategoryId = next.categoryId?.takeIf { id ->
            nextFacets.categoriesWithCount.any { (cat, _) -> cat.uuid.toIntOrNull() == id }
        }
        val afterCategory = next.copy(categoryId = validCategoryId)
        val afterCategoryFacets = if (validCategoryId == next.categoryId) {
            nextFacets
        } else {
            computeFacets(afterCategory)
        }
        val validBrand = afterCategory.brand?.takeIf { b ->
            afterCategoryFacets.brandsWithCount.any { (brand, _) -> brand.equals(b, ignoreCase = true) }
        }
        val afterBrand = afterCategory.copy(
            brand = validBrand,
            model = if (validBrand == null) null else afterCategory.model,
        )
        val afterBrandFacets = if (validBrand == afterCategory.brand) {
            afterCategoryFacets
        } else {
            computeFacets(afterBrand)
        }
        val validModel = afterBrand.model?.takeIf { m ->
            afterBrandFacets.modelsWithCount.any { (model, _) -> model.equals(m, ignoreCase = true) }
        }
        return afterBrand.copy(model = validModel)
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "筛选",
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // 轻量 AI 整理引导横幅
                if (facets.needsOrganizeCount > 0) {
                    OrganizeHintBanner(
                        needsOrganizeCount = facets.needsOrganizeCount,
                        onRequestOrganize = onRequestOrganize,
                    )
                }

                // 区块 1：状态（仅当存在已出手物品时展示）
                if (hasSoldItems) {
                    FilterSectionBlock(title = "状态") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WallStatusFilter.entries.forEach { status ->
                                PrismChip(
                                    label = status.label,
                                    selected = draft.status == status,
                                    onClick = {
                                        draft = cascadeDraft(draft.copy(status = status))
                                    },
                                )
                            }
                        }
                    }
                }

                // 区块 2：分类（带实时件数）
                if (facets.categoriesWithCount.isNotEmpty()) {
                    FilterSectionBlock(title = "分类") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PrismChip(
                                label = "全部",
                                selected = draft.categoryId == null,
                                onClick = {
                                    draft = cascadeDraft(draft.copy(categoryId = null))
                                },
                            )
                            facets.categoriesWithCount.forEach { (category, count) ->
                                val catId = category.uuid.toIntOrNull() ?: return@forEach
                                val isSelected = draft.categoryId == catId
                                PrismChip(
                                    label = "${category.name} ($count)",
                                    selected = isSelected,
                                    onClick = {
                                        val nextCat = if (isSelected) null else catId
                                        draft = cascadeDraft(draft.copy(categoryId = nextCat))
                                    },
                                )
                            }
                        }
                    }
                }

                // 区块 3：品牌（按状态+分类动态收敛带件数，>10 个时自动显示迷你搜索框）
                if (facets.brandsWithCount.isNotEmpty()) {
                    FilterSectionBlock(title = "品牌") {
                        val showBrandSearch = facets.brandsWithCount.size > 10
                        if (showBrandSearch) {
                            PrismTextField(
                                value = brandSearchQuery,
                                onValueChange = { brandSearchQuery = it },
                                placeholder = "搜索品牌",
                                singleLine = true,
                                leading = {
                                    GlyphIcon(
                                        glyph = Glyphs.Search,
                                        size = 16.dp,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                },
                                trailing = if (brandSearchQuery.isNotEmpty()) {
                                    {
                                        PressSurface(
                                            onClick = { brandSearchQuery = "" },
                                            shape = AppShape.Circle,
                                            look = PressLook.Tint,
                                            modifier = Modifier.size(24.dp),
                                        ) {
                                            GlyphIcon(
                                                glyph = Glyphs.Close,
                                                size = 14.dp,
                                                color = colorScheme.onSurfaceVariant,
                                                modifier = Modifier.align(Alignment.Center),
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                        }

                        val trimmedBrandQuery = if (showBrandSearch) brandSearchQuery.trim() else ""
                        val visibleBrands = remember(facets.brandsWithCount, trimmedBrandQuery) {
                            if (trimmedBrandQuery.isEmpty()) {
                                facets.brandsWithCount
                            } else {
                                facets.brandsWithCount.filter { (brand, _) ->
                                    brand.contains(trimmedBrandQuery, ignoreCase = true) ||
                                        BrandNormalizer.brandMatchesQuery(brand, trimmedBrandQuery)
                                }
                            }
                        }

                        if (visibleBrands.isEmpty()) {
                            PrismText(
                                text = "无匹配品牌",
                                style = typography.footnote,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (trimmedBrandQuery.isEmpty()) {
                                    PrismChip(
                                        label = "全部品牌",
                                        selected = draft.brand == null,
                                        onClick = {
                                            draft = draft.copy(brand = null, model = null)
                                        },
                                    )
                                }
                                visibleBrands.forEach { (brand, count) ->
                                    val isSelected = draft.brand.equals(brand, ignoreCase = true)
                                    PrismChip(
                                        label = "$brand ($count)",
                                        selected = isSelected,
                                        onClick = {
                                            draft = if (isSelected) {
                                                draft.copy(brand = null, model = null)
                                            } else {
                                                draft.copy(brand = brand, model = null)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // 区块 4：型号（仅选中品牌后通过 AnimatedVisibility 平滑展开）
                AnimatedVisibility(
                    visible = draft.brand != null && facets.modelsWithCount.isNotEmpty(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    FilterSectionBlock(title = "型号") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PrismChip(
                                label = "全部型号",
                                selected = draft.model == null,
                                onClick = { draft = draft.copy(model = null) },
                            )
                            facets.modelsWithCount.forEach { (model, count) ->
                                val isSelected = draft.model.equals(model, ignoreCase = true)
                                PrismChip(
                                    label = "$model ($count)",
                                    selected = isSelected,
                                    onClick = {
                                        draft = draft.copy(model = if (isSelected) null else model)
                                    },
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
            }

            Spacer(Modifier.height(10.dp))
            PrismDivider()
            Spacer(Modifier.height(12.dp))

            // 底部粘性栏：重置 + 实时预览命中件数
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrismTonalButton(
                    text = "重置",
                    size = TonalButtonSize.Docked,
                    useGlass = false,
                    enabled = draft.hasAnyFilter,
                    tint = colorScheme.surfaceContainerHigh,
                    contentColor = colorScheme.onSurface,
                    onClick = {
                        draft = WallFilterState()
                        brandSearchQuery = ""
                    },
                    modifier = Modifier.width(96.dp),
                )
                AmberButton(
                    onClick = { onApply(draft) },
                    modifier = Modifier.weight(1f),
                ) {
                    PrismText(
                        text = "查看 $matchCount 件",
                        style = typography.subheadlineEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterSectionBlock(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PrismText(
            text = title,
            style = PrismTheme.typography.footnoteEmphasized,
            color = PrismTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp),
        )
        content()
    }
}

@Composable
private fun OrganizeHintBanner(
    needsOrganizeCount: Int,
    onRequestOrganize: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShape.Lg)
            .background(
                colorScheme.primaryContainer.copy(alpha = if (colorScheme.isDark) 0.30f else 0.48f),
                AppShape.Lg,
            )
            .border(
                width = 0.75.dp,
                color = colorScheme.primary.copy(alpha = if (colorScheme.isDark) 0.32f else 0.22f),
                shape = AppShape.Lg,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(AppShape.Full)
                .background(SurfaceLevel.Card.colorOf(colorScheme), AppShape.Full),
            contentAlignment = Alignment.Center,
        ) {
            GlyphIcon(
                glyph = Glyphs.Sparkles,
                size = 15.dp,
                color = colorScheme.primary,
            )
        }
        PrismText(
            text = "$needsOrganizeCount 件待整理",
            style = typography.footnote,
            color = colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        PrismTonalButton(
            text = "AI 整理",
            size = TonalButtonSize.Compact,
            useGlass = false,
            tint = colorScheme.primary,
            contentColor = colorScheme.onPrimary,
            onClick = onRequestOrganize,
        )
    }
}

package com.thingory.feature.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismActivityIndicator
import com.prismui.components.PrismChip
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismSegmentedControl
import com.prismui.components.PrismText
import com.prismui.components.PrismTextButton
import com.prismui.components.PrismTextField
import com.prismui.components.PrismTonalButton
import com.prismui.components.TonalButtonSize
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.AmberButton
import com.thingory.core.designsystem.DateQuickPickerRow
import com.thingory.core.designsystem.formatCompactAmount
import com.thingory.core.designsystem.parseYuanToMinor
import com.thingory.core.designsystem.semanticCategoryGlyph
import com.thingory.shared.domain.Category
import com.thingory.shared.domain.CategoryNormalizer
import com.thingory.shared.domain.CategoryVisualGroup
import com.thingory.shared.domain.Item
import com.thingory.shared.domain.ProductImageCandidate
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.readBytes
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditItemSheet(
    item: Item,
    categories: List<Category>,
    existingBrands: List<String> = emptyList(),
    imageUrl: String?,
    imageLoader: ImageLoader?,
    onSavePickedCover: suspend (ByteArray) -> String?,
    onSearchCovers: suspend (String) -> Result<List<ProductImageCandidate>>,
    onDownloadCover: suspend (ProductImageCandidate) -> Result<String>,
    onDiscardCover: (String) -> Unit,
    onSave: (
        name: String,
        brand: String?,
        model: String?,
        priceText: String,
        currency: String,
        categoryId: Int?,
        purchaseAt: Long?,
        channel: String,
        notes: String,
        coverImageHash: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    var editName by remember(item.uuid) { mutableStateOf(item.name) }
    var editBrand by remember(item.uuid) { mutableStateOf(item.brand ?: "") }
    var editModel by remember(item.uuid) { mutableStateOf(item.model ?: "") }
    var editPriceText by remember(item.uuid) {
        mutableStateOf(
            item.purchasePrice?.takeIf { it > 0L }
                ?.let { formatCompactAmount(it).replace(",", "") }
                ?: "",
        )
    }
    var editCurrency by remember(item.uuid) { mutableStateOf(item.currency ?: "CNY") }
    var editCategoryId by remember(item.uuid) { mutableStateOf(item.categoryId) }
    var editPurchaseAt by remember(item.uuid) { mutableStateOf(item.purchaseAt) }
    var editChannel by remember(item.uuid) { mutableStateOf(item.channel ?: "") }
    var editNotes by remember(item.uuid) { mutableStateOf(item.notes ?: "") }
    var editCoverHash by remember(item.uuid) { mutableStateOf(item.coverImageHash) }
    val stagedDraftUris = remember(item.uuid) { mutableListOf<String>() }
    var pickingCover by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // 轻量内嵌搜商品图面板状态
    var coverSearchExpanded by remember(item.uuid) { mutableStateOf(false) }
    var coverSearchQuery by remember(item.uuid) { mutableStateOf(item.name) }
    var searchingCovers by remember { mutableStateOf(false) }
    var coverSearchError by remember { mutableStateOf<String?>(null) }
    var coverCandidates by remember(item.uuid) { mutableStateOf<List<ProductImageCandidate>>(emptyList()) }
    var hasSearchedCovers by remember(item.uuid) { mutableStateOf(false) }
    var downloadingCandidateId by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val isCoverBusy = pickingCover || downloadingCandidateId != null

    val groupedCategories: List<Pair<CategoryVisualGroup, List<Pair<Int, Category>>>> = remember(categories) {
        val sorted = categories.sortedWith(
            compareBy<Category> { it.sortOrder }
                .thenBy { it.uuid.toIntOrNull() ?: Int.MAX_VALUE },
        )
        sorted
            .mapNotNull { cat -> cat.uuid.toIntOrNull()?.let { id -> id to cat } }
            .groupBy { (_, cat) -> CategoryNormalizer.visualGroupOf(cat) }
            .entries
            .sortedBy { it.key.order }
            .map { it.key to it.value }
    }

    val previewImageUrl = remember(editCoverHash, imageUrl) {
        val raw = editCoverHash?.trim().orEmpty()
        when {
            raw.startsWith("http") || raw.startsWith("file:") || raw.startsWith("/") -> raw
            editCoverHash == item.coverImageHash -> imageUrl
            else -> null
        }
    }

    val handlePickCover: () -> Unit = {
        if (!isCoverBusy) {
            scope.launch {
                pickingCover = true
                error = null
                try {
                    val file = FileKit.openFilePicker(type = FileKitType.Image) ?: return@launch
                    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@launch
                    val savedUri = onSavePickedCover(bytes) ?: return@launch
                    stagedDraftUris.add(savedUri)
                    editCoverHash = savedUri
                } finally {
                    pickingCover = false
                }
            }
        }
    }

    val executeCoverSearch: (String) -> Unit = { rawQuery ->
        val trimmedQuery = rawQuery.trim()
        if (trimmedQuery.isEmpty()) {
            coverSearchError = "请输入搜索关键词"
        } else if (!searchingCovers) {
            scope.launch {
                searchingCovers = true
                coverSearchError = null
                hasSearchedCovers = true
                try {
                    onSearchCovers(trimmedQuery)
                        .onSuccess { list ->
                            coverCandidates = list
                        }
                        .onFailure { reason ->
                            coverSearchError = reason.message?.takeIf { it.isNotBlank() } ?: "搜图失败，请稍后重试"
                        }
                } finally {
                    searchingCovers = false
                }
            }
        }
    }

    val handleToggleCoverSearch: () -> Unit = {
        if (coverSearchExpanded) {
            coverSearchExpanded = false
        } else {
            coverSearchExpanded = true
            val defaultQuery = editName.trim()
            if (coverSearchQuery.isBlank() || (!hasSearchedCovers && defaultQuery.isNotEmpty())) {
                coverSearchQuery = defaultQuery
            }
            if (coverCandidates.isEmpty() && coverSearchQuery.isNotBlank()) {
                executeCoverSearch(coverSearchQuery)
            }
        }
    }

    val handleSelectCandidate: (ProductImageCandidate) -> Unit = { candidate ->
        if (!isCoverBusy) {
            scope.launch {
                downloadingCandidateId = candidate.id
                coverSearchError = null
                error = null
                try {
                    onDownloadCover(candidate)
                        .onSuccess { savedUri ->
                            stagedDraftUris.add(savedUri)
                            editCoverHash = savedUri
                            coverSearchExpanded = false
                        }
                        .onFailure { reason ->
                            coverSearchError = reason.message?.takeIf { it.isNotBlank() } ?: "下载图片失败"
                        }
                } finally {
                    downloadingCandidateId = null
                }
            }
        }
    }

    val handleDismiss: () -> Unit = {
        stagedDraftUris.forEach(onDiscardCover)
        stagedDraftUris.clear()
        onDismiss()
    }

    PrismModalSheet(
        onDismissRequest = handleDismiss,
        title = "编辑物品",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 封面图片区
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (previewImageUrl != null) {
                    PressSurface(
                        onClick = handlePickCover,
                        enabled = !isCoverBusy,
                        shape = AppShape.Lg,
                        look = PressLook.Ink,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(136.dp)
                            .clip(AppShape.Lg)
                            .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Lg),
                    ) {
                        EditCoverAsyncImage(
                            model = previewImageUrl,
                            imageLoader = imageLoader,
                            contentDescription = editName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PrismTonalButton(
                            text = "更换图片",
                            glyph = Glyphs.Camera,
                            size = TonalButtonSize.Compact,
                            useGlass = false,
                            enabled = !isCoverBusy,
                            onClick = handlePickCover,
                        )
                        PrismTonalButton(
                            text = "搜商品图",
                            glyph = Glyphs.Search,
                            size = TonalButtonSize.Compact,
                            useGlass = false,
                            enabled = !isCoverBusy,
                            tint = colorScheme.primaryContainer.copy(
                                alpha = if (colorScheme.isDark) 0.55f else 0.72f,
                            ),
                            contentColor = colorScheme.onPrimaryContainer,
                            onClick = handleToggleCoverSearch,
                        )
                        PrismTonalButton(
                            text = "移除",
                            glyph = Glyphs.Trash,
                            size = TonalButtonSize.Compact,
                            useGlass = false,
                            enabled = !isCoverBusy,
                            tint = colorScheme.destructive.copy(
                                alpha = if (colorScheme.isDark) 0.18f else 0.10f,
                            ),
                            contentColor = colorScheme.destructive,
                            onClick = { editCoverHash = null },
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PressSurface(
                            onClick = handlePickCover,
                            enabled = !isCoverBusy,
                            shape = AppShape.Lg,
                            look = PressLook.Tint,
                            modifier = Modifier
                                .weight(1f)
                                .clip(AppShape.Lg)
                                .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Lg)
                                .border(
                                    width = 1.dp,
                                    color = colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    shape = AppShape.Lg,
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                GlyphIcon(
                                    glyph = Glyphs.Image,
                                    size = 18.dp,
                                    color = colorScheme.primary,
                                )
                                PrismText(
                                    text = "本地选图",
                                    style = typography.subheadlineEmphasized,
                                    color = colorScheme.primary,
                                    maxLines = 1,
                                )
                            }
                        }

                        PressSurface(
                            onClick = handleToggleCoverSearch,
                            enabled = !isCoverBusy,
                            shape = AppShape.Lg,
                            look = PressLook.Tint,
                            modifier = Modifier
                                .weight(1f)
                                .clip(AppShape.Lg)
                                .background(
                                    colorScheme.primaryContainer.copy(
                                        alpha = if (colorScheme.isDark) 0.35f else 0.55f,
                                    ),
                                    AppShape.Lg,
                                )
                                .border(
                                    width = 1.dp,
                                    color = colorScheme.primary.copy(alpha = 0.30f),
                                    shape = AppShape.Lg,
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                GlyphIcon(
                                    glyph = Glyphs.Search,
                                    size = 18.dp,
                                    color = colorScheme.onPrimaryContainer,
                                )
                                PrismText(
                                    text = "搜商品图",
                                    style = typography.subheadlineEmphasized,
                                    color = colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // 轻量内嵌候选图选框
                AnimatedVisibility(visible = coverSearchExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShape.Lg)
                            .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Lg)
                            .border(
                                width = 0.75.dp,
                                color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                                shape = AppShape.Lg,
                            )
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrismText(
                                text = "联网搜商品图",
                                style = typography.footnoteEmphasized,
                                color = colorScheme.onSurfaceVariant,
                            )
                            PrismTextButton(
                                text = "收起",
                                onClick = { coverSearchExpanded = false },
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrismTextField(
                                value = coverSearchQuery,
                                onValueChange = {
                                    coverSearchQuery = it
                                    coverSearchError = null
                                },
                                placeholder = "输入品牌或型号",
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            PrismTonalButton(
                                text = "搜索",
                                size = TonalButtonSize.Compact,
                                useGlass = false,
                                enabled = !searchingCovers && downloadingCandidateId == null,
                                onClick = { executeCoverSearch(coverSearchQuery) },
                            )
                        }

                        when {
                            searchingCovers -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 18.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PrismActivityIndicator(size = 16.dp, color = colorScheme.primary)
                                    PrismText(
                                        text = "搜索中…",
                                        style = typography.footnote,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            coverSearchError != null -> {
                                PrismText(
                                    text = coverSearchError.orEmpty(),
                                    style = typography.footnote,
                                    color = colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                                )
                            }
                            coverCandidates.isNotEmpty() -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    coverCandidates.forEach { candidate ->
                                        val isDownloading = downloadingCandidateId == candidate.id
                                        val thumbModel = candidate.localUri
                                            ?: candidate.thumbnailUrl.ifBlank { candidate.imageUrl }
                                        val cardShape = RoundedCornerShape(12.dp)
                                        PressSurface(
                                            onClick = { handleSelectCandidate(candidate) },
                                            enabled = !isCoverBusy,
                                            shape = cardShape,
                                            look = PressLook.Ink,
                                            modifier = Modifier
                                                .width(92.dp)
                                                .clip(cardShape)
                                                .background(SurfaceLevel.Card.colorOf(colorScheme), cardShape)
                                                .border(
                                                    width = 0.75.dp,
                                                    color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                                                    shape = cardShape,
                                                ),
                                        ) {
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .aspectRatio(1f)
                                                        .background(Color(0xFFFBFBFB)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    EditCoverAsyncImage(
                                                        model = thumbModel,
                                                        imageLoader = imageLoader,
                                                        contentDescription = candidate.title,
                                                        contentScale = ContentScale.Fit,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(6.dp),
                                                    )
                                                    if (isDownloading) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .background(Color.Black.copy(alpha = 0.35f)),
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            PrismActivityIndicator(
                                                                size = 18.dp,
                                                                color = Color.White,
                                                            )
                                                        }
                                                    }
                                                }
                                                if (candidate.sourceLabel.isNotBlank()) {
                                                    PrismText(
                                                        text = candidate.sourceLabel,
                                                        style = typography.caption2,
                                                        color = colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            hasSearchedCovers -> {
                                PrismText(
                                    text = "暂无结果",
                                    style = typography.footnote,
                                    color = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            PrismTextField(
                value = editName,
                onValueChange = {
                    editName = it
                    error = null
                },
                label = "名称",
                singleLine = true,
            )

            // 紧凑并排：品牌 + 型号
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrismTextField(
                        value = editBrand,
                        onValueChange = { editBrand = it },
                        label = "品牌",
                        placeholder = "如 Apple、Dell",
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    PrismTextField(
                        value = editModel,
                        onValueChange = { editModel = it },
                        label = "型号",
                        placeholder = "如 U2723QE",
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (existingBrands.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        existingBrands.forEach { brand ->
                            val isSelected = editBrand.trim().equals(brand, ignoreCase = true)
                            PrismChip(
                                label = brand,
                                selected = isSelected,
                                onClick = {
                                    editBrand = if (isSelected) "" else brand
                                },
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                PrismTextField(
                    value = editPriceText,
                    onValueChange = {
                        editPriceText = it
                        error = null
                    },
                    label = "购入价",
                    placeholder = "",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1.35f),
                )
                PrismSegmentedControl(
                    options = listOf("CNY", "USD"),
                    selected = editCurrency,
                    onSelect = { editCurrency = it },
                    label = { if (it == "CNY") "¥" else "$" },
                    height = 48.dp,
                    modifier = Modifier.weight(0.9f),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PrismText(
                    text = "购入日期",
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
                DateQuickPickerRow(
                    selectedEpochMs = editPurchaseAt,
                    onSelect = { editPurchaseAt = it },
                    allowClear = true,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismText(
                        text = "分类",
                        style = typography.footnoteEmphasized,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    PrismChip(
                        label = "未分类",
                        selected = editCategoryId == null,
                        onClick = { editCategoryId = null },
                    )
                }

                groupedCategories.forEach { (group, groupCats) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PrismText(
                            text = group.displayName,
                            style = typography.caption1,
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            modifier = Modifier.padding(start = 4.dp),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            groupCats.forEach { (catId, cat) ->
                                PrismChip(
                                    label = cat.name,
                                    glyph = semanticCategoryGlyph(cat.name),
                                    selected = editCategoryId == catId,
                                    onClick = { editCategoryId = catId },
                                )
                            }
                        }
                    }
                }
            }

            PrismTextField(
                value = editChannel,
                onValueChange = { editChannel = it },
                label = "购入渠道",
                placeholder = "Apple 官网、京东",
                singleLine = true,
            )

            PrismTextField(
                value = editNotes,
                onValueChange = { editNotes = it },
                label = "备注",
                placeholder = "",
                singleLine = false,
                minLines = 2,
            )

            val errorMessage = error
            if (errorMessage != null) {
                PrismText(
                    text = errorMessage,
                    color = colorScheme.error,
                    style = typography.footnote,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            Spacer(Modifier.height(2.dp))

            AmberButton(
                enabled = !isCoverBusy,
                onClick = {
                    val trimmed = editName.trim()
                    if (trimmed.isEmpty()) {
                        error = "请填写物品名称"
                        return@AmberButton
                    }
                    if (editPriceText.isNotBlank() && parseYuanToMinor(editPriceText) == null) {
                        error = "价格格式无效"
                        return@AmberButton
                    }
                    stagedDraftUris.filter { it != editCoverHash }.forEach(onDiscardCover)
                    stagedDraftUris.clear()
                    onSave(
                        trimmed,
                        editBrand.trim().ifEmpty { null },
                        editModel.trim().ifEmpty { null },
                        editPriceText,
                        editCurrency,
                        editCategoryId,
                        editPurchaseAt,
                        editChannel,
                        editNotes,
                        editCoverHash,
                    )
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrismText(
                    text = "保存",
                    style = typography.subheadlineEmphasized,
                )
            }
        }
    }
}

@Composable
private fun EditCoverAsyncImage(
    model: String,
    imageLoader: ImageLoader?,
    contentDescription: String?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    if (imageLoader != null) {
        AsyncImage(
            model = model,
            imageLoader = imageLoader,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
    }
}

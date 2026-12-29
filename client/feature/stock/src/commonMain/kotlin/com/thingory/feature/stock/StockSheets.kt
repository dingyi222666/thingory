package com.thingory.feature.stock

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismChip
import com.prismui.components.PrismDivider
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismIconButton
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismOutlinedButton
import com.prismui.components.PrismSection
import com.prismui.components.PrismSegmentedControl
import com.prismui.components.PrismText
import com.prismui.components.PrismTextField
import com.prismui.components.PrismTonalButton
import com.prismui.components.TonalButtonSize
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.AmberButton
import com.thingory.core.designsystem.ConfirmDialog
import com.thingory.core.designsystem.EntityCoverPickerSection
import com.thingory.core.designsystem.EntityThumbnail
import com.thingory.core.designsystem.formatCompactPrice
import com.thingory.core.designsystem.formatDate
import com.thingory.core.designsystem.parseDateToEpochMs
import com.thingory.core.designsystem.parseYuanToMinor
import com.thingory.core.designsystem.pickImageBytesFromGallery
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.RecognizedStockDraft
import com.thingory.shared.domain.STOCK_MS_PER_DAY
import kotlinx.coroutines.launch
import com.thingory.shared.domain.STOCK_QTY_EPS
import com.thingory.shared.domain.StockBatch
import com.thingory.shared.domain.StockEntry
import com.thingory.shared.domain.StockExpiryStatus
import com.thingory.shared.domain.StockItem
import com.thingory.shared.domain.addStockCalendarMonths
import com.thingory.shared.domain.addStockDays
import com.thingory.shared.domain.formatStockQuantity
import com.thingory.shared.domain.parseStockQuantity
import com.thingory.shared.domain.stockDayStartMs
import com.thingory.shared.domain.stockDaysUntil
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private val UNIT_PRESETS = listOf("个", "盒", "瓶", "袋", "罐", "包", "支", "kg", "g", "L")
private val DEFAULT_LOCATIONS = listOf("冷藏", "冷冻", "常温", "厨房", "浴室", "药箱")
private val ALERT_DAYS_PRESETS = listOf(3, 7, 14, 30)

private sealed interface ShelfLifePreset {
    val label: String
    fun computeExpiry(prodMs: Long): Long

    data class Days(override val label: String, val days: Int) : ShelfLifePreset {
        override fun computeExpiry(prodMs: Long): Long = addStockDays(prodMs, days)
    }

    data class Months(override val label: String, val months: Int) : ShelfLifePreset {
        override fun computeExpiry(prodMs: Long): Long = addStockCalendarMonths(prodMs, months)
    }
}

private val DIRECT_EXPIRY_PRESETS: List<ShelfLifePreset> = listOf(
    ShelfLifePreset.Days("+3天", 3),
    ShelfLifePreset.Days("+7天", 7),
    ShelfLifePreset.Days("+30天", 30),
    ShelfLifePreset.Months("+3个月", 3),
    ShelfLifePreset.Months("+6个月", 6),
    ShelfLifePreset.Months("+1年", 12),
)

private val SHELF_LIFE_PRESETS: List<ShelfLifePreset> = listOf(
    ShelfLifePreset.Days("7天", 7),
    ShelfLifePreset.Days("15天", 15),
    ShelfLifePreset.Days("30天", 30),
    ShelfLifePreset.Months("3个月", 3),
    ShelfLifePreset.Months("6个月", 6),
    ShelfLifePreset.Months("12个月", 12),
    ShelfLifePreset.Months("18个月", 18),
    ShelfLifePreset.Months("24个月", 24),
)

@Composable
fun StockFormSheet(
    initial: StockItem?,
    recentLocations: List<String>,
    onSaveNew: (StockItem, StockBatch?) -> Unit,
    onSaveEdit: (StockItem) -> Unit,
    onSaveLocalImage: suspend (ByteArray) -> Result<String>,
    onSearchWebImages: suspend (String) -> Result<List<ProductImageCandidate>>,
    onDownloadWebImage: suspend (String) -> Result<String>,
    onRecognizeImage: suspend (ByteArray) -> Result<List<RecognizedStockDraft>>,
    onBatchImportDrafts: ((List<RecognizedStockDraft>) -> Unit)? = null,
    onDelete: ((String) -> Unit)? = null,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val scope = rememberCoroutineScope()
    val isCreating = initial == null

    var name by remember(initial?.uuid) { mutableStateOf(initial?.name ?: "") }
    var unit by remember(initial?.uuid) { mutableStateOf(initial?.unit ?: "个") }
    var quantityText by remember(initial?.uuid) { mutableStateOf("1") }
    var expiresAt by remember(initial?.uuid) { mutableStateOf<Long?>(null) }
    var location by remember(initial?.uuid) { mutableStateOf(initial?.location ?: "") }
    var alertDays by remember(initial?.uuid) { mutableIntStateOf(initial?.alertDays ?: 7) }
    var minQtyText by remember(initial?.uuid) {
        mutableStateOf(initial?.minQuantity?.let(::formatStockQuantity) ?: "")
    }
    var unitPriceText by remember(initial?.uuid) {
        mutableStateOf(initial?.lastUnitPriceMinor?.let(::formatEditableYuan) ?: "")
    }
    var notes by remember(initial?.uuid) { mutableStateOf(initial?.notes ?: "") }
    var coverImageUri by remember(initial?.uuid) { mutableStateOf(initial?.coverImageUri) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    var aiBusy by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var multiDrafts by remember { mutableStateOf<List<RecognizedStockDraft>?>(null) }

    val parsedQty = if (isCreating) parseStockQuantity(quantityText) else null
    val parsedMinQty = if (minQtyText.isBlank()) null else parseStockQuantity(minQtyText)
    val parsedPrice = if (unitPriceText.isBlank()) null else parseYuanToMinor(unitPriceText)
    val minQtyInvalid = minQtyText.isNotBlank() && parsedMinQty == null
    val priceInvalid = unitPriceText.isNotBlank() && parsedPrice == null
    val canSave = name.isNotBlank() &&
        (!isCreating || (parsedQty != null && parsedQty >= 0.0)) &&
        !minQtyInvalid &&
        !priceInvalid

    val locationSuggestions = remember(recentLocations) {
        (recentLocations + DEFAULT_LOCATIONS).distinct()
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = if (isCreating) "添加囤货" else "编辑囤货",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PrismTonalButton(
                text = if (aiBusy) "AI 正在识别包装/小票…" else "AI 识图自动填表（支持包装/小票）",
                glyph = Glyphs.Sparkles,
                enabled = !aiBusy,
                onClick = {
                    scope.launch {
                        aiError = null
                        val bytes = pickImageBytesFromGallery() ?: return@launch
                        aiBusy = true
                        onRecognizeImage(bytes).fold(
                            onSuccess = { drafts ->
                                if (drafts.size > 1 && onBatchImportDrafts != null) {
                                    multiDrafts = drafts
                                } else {
                                    val first = drafts.first()
                                    name = first.name
                                    unit = first.unit.ifBlank { unit }
                                    if (isCreating) {
                                        quantityText = formatStockQuantity(first.quantity)
                                        if (first.expiresAt != null) expiresAt = first.expiresAt
                                    }
                                    if (!first.location.isNullOrBlank()) location = first.location!!
                                    if (first.unitPriceMinor != null) {
                                        unitPriceText = formatEditableYuan(first.unitPriceMinor!!)
                                    }
                                    if (!first.notes.isNullOrBlank()) notes = first.notes!!
                                    if (coverImageUri.isNullOrBlank()) {
                                        onSaveLocalImage(bytes).onSuccess { uri -> coverImageUri = uri }
                                    }
                                }
                            },
                            onFailure = { err -> aiError = err.message ?: "AI 识别失败" },
                        )
                        aiBusy = false
                    }
                },
                size = TonalButtonSize.Bar,
                useGlass = false,
                modifier = Modifier.fillMaxWidth(),
            )

            aiError?.let { msg ->
                PrismText(
                    text = msg,
                    style = typography.caption1,
                    color = colorScheme.destructive,
                )
            }

            EntityCoverPickerSection(
                label = "囤货图片",
                imageUri = coverImageUri,
                defaultSearchQuery = name.trim(),
                onSaveLocalImage = onSaveLocalImage,
                onSearchWebImages = onSearchWebImages,
                onDownloadWebImage = onDownloadWebImage,
                onImageUriChange = { coverImageUri = it },
            )

            PrismTextField(
                value = name,
                onValueChange = { name = it },
                label = "名称",
                placeholder = "例如：鲜牛奶、抽纸、维生素D",
                singleLine = true,
            )

            if (isCreating) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    PrismTextField(
                        value = quantityText,
                        onValueChange = { quantityText = it },
                        label = "初始数量",
                        placeholder = "1",
                        errorText = if (quantityText.isNotBlank() && parsedQty == null) "格式无效" else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1.2f),
                    )
                    PrismTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = "单位",
                        placeholder = "个",
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                PrismTextField(
                    value = unit,
                    onValueChange = { unit = it },
                    label = "单位",
                    placeholder = "个",
                    singleLine = true,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                UNIT_PRESETS.forEach { preset ->
                    PrismChip(
                        label = preset,
                        selected = unit.trim() == preset,
                        onClick = { unit = preset },
                    )
                }
            }

            if (isCreating) {
                ExpiryDatePickerSection(
                    expiresAt = expiresAt,
                    onSelect = { expiresAt = it },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = "存放位置",
                    placeholder = "例如：冷藏、常温、厨房（可选）",
                    singleLine = true,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    locationSuggestions.forEach { preset ->
                        PrismChip(
                            label = preset,
                            selected = location.trim() == preset,
                            onClick = {
                                location = if (location.trim() == preset) "" else preset
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                PrismTextField(
                    value = unitPriceText,
                    onValueChange = { unitPriceText = it },
                    label = "单价（元，可选）",
                    placeholder = "0.00",
                    errorText = if (priceInvalid) "格式无效" else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                PrismTextField(
                    value = minQtyText,
                    onValueChange = { minQtyText = it },
                    label = "补货线（可选）",
                    placeholder = "如 1",
                    errorText = if (minQtyInvalid) "格式无效" else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PrismText(
                    text = "临期提醒（提前天数）",
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ALERT_DAYS_PRESETS.forEach { days ->
                        PrismChip(
                            label = "${days}天",
                            selected = alertDays == days,
                            onClick = { alertDays = days },
                        )
                    }
                }
            }

            PrismTextField(
                value = notes,
                onValueChange = { notes = it },
                label = "备注",
                placeholder = "品牌、口味、开封后说明等（可选）",
                singleLine = false,
                minLines = 2,
            )

            if (!isCreating && onDelete != null) {
                PrismTonalButton(
                    text = "删除此囤货",
                    glyph = Glyphs.Trash,
                    onClick = { showDeleteConfirm = true },
                    size = TonalButtonSize.Bar,
                    useGlass = false,
                    tint = colorScheme.destructive.copy(alpha = 0.14f),
                    contentColor = colorScheme.destructive,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(2.dp))

            AmberButton(
                onClick = {
                    val trimmedName = name.trim()
                    if (trimmedName.isEmpty()) return@AmberButton
                    val cleanUnit = unit.trim().ifEmpty { "个" }
                    val cleanLocation = location.trim().ifEmpty { null }
                    val cleanNotes = notes.trim().ifEmpty { null }

                    if (isCreating) {
                        val now = StockViewModel.nowMs()
                        val itemUuid = newStockUuid()
                        val item = StockItem(
                            uuid = itemUuid,
                            name = trimmedName,
                            unit = cleanUnit,
                            location = cleanLocation,
                            alertDays = alertDays,
                            minQuantity = parsedMinQty,
                            lastUnitPriceMinor = parsedPrice,
                            currency = "CNY",
                            notes = cleanNotes,
                            coverImageUri = coverImageUri,
                            createdAt = now,
                            updatedAt = now,
                        )
                        val qty = parsedQty ?: 0.0
                        val batch = if (qty > STOCK_QTY_EPS) {
                            StockBatch(
                                uuid = newStockUuid(),
                                stockItemUuid = itemUuid,
                                quantity = qty,
                                expiresAt = expiresAt,
                                purchasedAt = now,
                                unitPriceMinor = parsedPrice,
                                location = cleanLocation,
                                createdAt = now,
                                updatedAt = now,
                            )
                        } else {
                            null
                        }
                        onSaveNew(item, batch)
                    } else {
                        val updated = initial.copy(
                            name = trimmedName,
                            unit = cleanUnit,
                            location = cleanLocation,
                            alertDays = alertDays,
                            minQuantity = parsedMinQty,
                            lastUnitPriceMinor = parsedPrice,
                            notes = cleanNotes,
                            coverImageUri = coverImageUri,
                        )
                        onSaveEdit(updated)
                    }
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrismText(
                    text = "保存",
                    style = typography.subheadlineEmphasized,
                )
            }
        }
    }

    multiDrafts?.let { drafts ->
        StockAiBatchImportSheet(
            drafts = drafts,
            onConfirm = { selected ->
                multiDrafts = null
                onBatchImportDrafts?.invoke(selected)
                onDismissRequest()
            },
            onDismissRequest = { multiDrafts = null },
        )
    }

    if (showDeleteConfirm && initial != null && onDelete != null) {
        ConfirmDialog(
            title = "删除囤货",
            text = "确定删除「${initial.name}」及全部批次记录吗？",
            onConfirm = {
                showDeleteConfirm = false
                onDelete(initial.uuid)
            },
            onDismissRequest = { showDeleteConfirm = false },
        )
    }
}

@Composable
fun StockDetailSheet(
    entry: StockEntry,
    onEditItem: () -> Unit,
    onRestock: () -> Unit,
    onAdjustBatch: (StockBatch, Double) -> Unit,
    onToggleBatchOpened: (StockBatch) -> Unit,
    onEditBatch: (StockBatch) -> Unit,
    onDeleteBatch: (String) -> Unit,
    onDeleteItem: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val nowMs = StockViewModel.nowMs()
    val batches = entry.activeBatches

    var showDeleteItemConfirm by remember { mutableStateOf(false) }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = entry.item.name,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShape.Lg)
                    .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Lg)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!entry.item.coverImageUri.isNullOrBlank()) {
                        EntityThumbnail(
                            imageUri = entry.item.coverImageUri,
                            fallbackLabel = entry.item.name,
                            size = 52.dp,
                            cornerRadius = 12.dp,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        PrismText(
                            text = "当前总库存",
                            style = typography.caption1,
                            color = colorScheme.onSurfaceVariant,
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PrismText(
                                text = formatStockQuantity(entry.totalQuantity),
                                style = typography.title2Emphasized,
                                color = if (entry.isOutOfStock) colorScheme.onSurfaceVariant else colorScheme.primary,
                            )
                            PrismText(
                                text = entry.item.unit,
                                style = typography.footnote,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val meta = listOfNotNull(
                        entry.item.location?.trim()?.takeIf { it.isNotEmpty() },
                        "提前 ${entry.item.alertDays}天提醒",
                        entry.item.minQuantity?.let { "补货线 ≤${formatStockQuantity(it)}${entry.item.unit}" },
                    ).joinToString(" · ")
                    PrismText(
                        text = entry.totalValueMinor?.let {
                            "估值 ${formatCompactPrice(it, entry.item.currency)}"
                        } ?: "未记单价",
                        style = typography.subheadlineEmphasized,
                        color = colorScheme.onSurface,
                    )
                    PrismText(
                        text = meta,
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismFilledButton(
                    text = "补货入库",
                    glyph = Glyphs.Add,
                    onClick = onRestock,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                )
                PrismOutlinedButton(
                    text = "编辑信息",
                    glyph = Glyphs.Edit,
                    onClick = onEditItem,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                )
            }

            if (!entry.item.notes.isNullOrBlank()) {
                PrismText(
                    text = entry.item.notes!!,
                    style = typography.footnote,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            if (batches.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShape.Lg)
                        .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Lg)
                        .padding(vertical = 22.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PrismText(
                        text = "当前已用完",
                        style = typography.subheadlineEmphasized,
                        color = colorScheme.onSurface,
                    )
                    PrismText(
                        text = "点上方「补货入库」添加新批次与保质期",
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                PrismSection(
                    title = "库存批次（${batches.size}）",
                    footer = "列表点「-」默认从最早到期批次优先扣减。",
                ) {
                    batches.forEachIndexed { index, batch ->
                        StockBatchRow(
                            entry = entry,
                            batch = batch,
                            nowMs = nowMs,
                            onDecrement = { onAdjustBatch(batch, -1.0) },
                            onIncrement = { onAdjustBatch(batch, 1.0) },
                            onToggleOpened = { onToggleBatchOpened(batch) },
                            onEdit = { onEditBatch(batch) },
                            onDelete = { onDeleteBatch(batch.uuid) },
                        )
                        if (index < batches.lastIndex) {
                            PrismDivider(startIndent = 16.dp)
                        }
                    }
                }
            }

            PrismTonalButton(
                text = "删除此囤货",
                glyph = Glyphs.Trash,
                onClick = { showDeleteItemConfirm = true },
                size = TonalButtonSize.Bar,
                useGlass = false,
                tint = colorScheme.destructive.copy(alpha = 0.14f),
                contentColor = colorScheme.destructive,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showDeleteItemConfirm) {
        ConfirmDialog(
            title = "删除囤货",
            text = "确定删除「${entry.item.name}」及全部批次记录吗？",
            onConfirm = {
                showDeleteItemConfirm = false
                onDeleteItem(entry.item.uuid)
            },
            onDismissRequest = { showDeleteItemConfirm = false },
        )
    }
}

@Composable
private fun StockBatchRow(
    entry: StockEntry,
    batch: StockBatch,
    nowMs: Long,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onToggleOpened: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val batchStatus = entry.batchStatus(batch, nowMs)
    val days = batch.expiresAt?.let { stockDaysUntil(it, nowMs) }
    val titleText = batch.expiresAt?.let { formatDate(it) } ?: "无保质期"
    val metaText = listOfNotNull(
        batch.location?.trim()?.takeIf { it.isNotEmpty() },
        batch.unitPriceMinor?.let { "${formatCompactPrice(it, entry.item.currency)}/${entry.item.unit}" },
        batch.note?.trim()?.takeIf { it.isNotEmpty() },
    ).joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PrismText(
                        text = titleText,
                        style = typography.subheadlineEmphasized,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                    )
                    when (batchStatus) {
                        StockExpiryStatus.EXPIRED -> StockStatusPill(
                            text = if (days != null && days < 0) "过期${-days}天" else "已过期",
                            containerColor = colorScheme.errorContainer,
                            contentColor = colorScheme.destructive,
                        )
                        StockExpiryStatus.EXPIRING_SOON -> StockStatusPill(
                            text = if (days == 0) "今日到期" else "剩${days}天",
                            containerColor = colorScheme.warningContainer,
                            contentColor = colorScheme.onWarningContainer,
                        )
                        else -> if (days != null) {
                            StockStatusPill(
                                text = "剩${days}天",
                                containerColor = SurfaceLevel.Block.colorOf(colorScheme),
                                contentColor = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (metaText.isNotEmpty()) {
                    PrismText(
                        text = metaText,
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            StockInlineStepper(
                quantityText = "${formatStockQuantity(batch.quantity)}${entry.item.unit}",
                canDecrement = batch.quantity > STOCK_QTY_EPS,
                onDecrement = onDecrement,
                onQuantityClick = onEdit,
                onIncrement = onIncrement,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            PrismChip(
                label = if (batch.openedAt != null) "已开封" else "标记已开封",
                selected = batch.openedAt != null,
                onClick = onToggleOpened,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PrismIconButton(
                    glyph = Glyphs.Edit,
                    onClick = onEdit,
                    contentDescription = "编辑批次",
                    size = 34.dp,
                    glyphSize = 16.dp,
                    tint = colorScheme.onSurfaceVariant,
                )
                PrismIconButton(
                    glyph = Glyphs.Trash,
                    onClick = onDelete,
                    contentDescription = "删除批次",
                    size = 34.dp,
                    glyphSize = 16.dp,
                    tint = colorScheme.destructive,
                )
            }
        }
    }
}

@Composable
fun StockRestockSheet(
    item: StockItem,
    recentLocations: List<String>,
    onConfirm: (
        amount: Double,
        expiresAt: Long?,
        unitPriceMinor: Long?,
        location: String?,
        note: String?,
    ) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val typography = PrismTheme.typography

    var amountText by remember(item.uuid) { mutableStateOf("1") }
    var expiresAt by remember(item.uuid) { mutableStateOf<Long?>(null) }
    var priceText by remember(item.uuid) {
        mutableStateOf(item.lastUnitPriceMinor?.let(::formatEditableYuan) ?: "")
    }
    var location by remember(item.uuid) { mutableStateOf(item.location ?: "") }
    var note by remember(item.uuid) { mutableStateOf("") }

    val parsedAmount = parseStockQuantity(amountText)
    val parsedPrice = if (priceText.isBlank()) null else parseYuanToMinor(priceText)
    val priceInvalid = priceText.isNotBlank() && parsedPrice == null
    val canConfirm = parsedAmount != null && parsedAmount > STOCK_QTY_EPS && !priceInvalid

    val locationSuggestions = remember(recentLocations) {
        (recentLocations + DEFAULT_LOCATIONS).distinct()
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "补货 · ${item.name}",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PrismTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = "补货数量（${item.unit}）",
                placeholder = "1",
                errorText = if (amountText.isNotBlank() && (parsedAmount == null || parsedAmount <= STOCK_QTY_EPS)) {
                    "请输入大于 0 的数量"
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("1", "2", "3", "6", "12").forEach { preset ->
                    PrismChip(
                        label = "+$preset${item.unit}",
                        selected = amountText.trim() == preset,
                        onClick = { amountText = preset },
                    )
                }
            }

            ExpiryDatePickerSection(
                expiresAt = expiresAt,
                onSelect = { expiresAt = it },
            )

            PrismTextField(
                value = priceText,
                onValueChange = { priceText = it },
                label = "单价（元，可选）",
                placeholder = "0.00",
                errorText = if (priceInvalid) "格式无效" else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = "存放位置",
                    placeholder = "可选",
                    singleLine = true,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    locationSuggestions.forEach { preset ->
                        PrismChip(
                            label = preset,
                            selected = location.trim() == preset,
                            onClick = { location = if (location.trim() == preset) "" else preset },
                        )
                    }
                }
            }

            PrismTextField(
                value = note,
                onValueChange = { note = it },
                label = "批次备注",
                placeholder = "如 渠道/促销/口味（可选）",
                singleLine = true,
            )

            Spacer(Modifier.height(2.dp))

            AmberButton(
                onClick = {
                    val amt = parsedAmount ?: return@AmberButton
                    if (amt <= STOCK_QTY_EPS) return@AmberButton
                    onConfirm(
                        amt,
                        expiresAt,
                        parsedPrice,
                        location.trim().ifEmpty { null },
                        note.trim().ifEmpty { null },
                    )
                },
                enabled = canConfirm,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrismText(
                    text = "确认入库",
                    style = typography.subheadlineEmphasized,
                )
            }
        }
    }
}

@Composable
fun StockBatchEditSheet(
    item: StockItem,
    batch: StockBatch,
    recentLocations: List<String>,
    onSave: (StockBatch) -> Unit,
    onDelete: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    var qtyText by remember(batch.uuid) { mutableStateOf(formatStockQuantity(batch.quantity)) }
    var expiresAt by remember(batch.uuid) { mutableStateOf(batch.expiresAt) }
    var opened by remember(batch.uuid) { mutableStateOf(batch.openedAt != null) }
    var priceText by remember(batch.uuid) {
        mutableStateOf(batch.unitPriceMinor?.let(::formatEditableYuan) ?: "")
    }
    var location by remember(batch.uuid) { mutableStateOf(batch.location ?: "") }
    var note by remember(batch.uuid) { mutableStateOf(batch.note ?: "") }

    val parsedQty = parseStockQuantity(qtyText)
    val parsedPrice = if (priceText.isBlank()) null else parseYuanToMinor(priceText)
    val priceInvalid = priceText.isNotBlank() && parsedPrice == null
    val canSave = parsedQty != null && !priceInvalid

    val locationSuggestions = remember(recentLocations) {
        (recentLocations + DEFAULT_LOCATIONS).distinct()
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "编辑批次 · ${item.name}",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PrismTextField(
                value = qtyText,
                onValueChange = { qtyText = it },
                label = "批次数量（${item.unit}）",
                placeholder = "0",
                errorText = if (qtyText.isNotBlank() && parsedQty == null) "请输入有效数字" else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )

            ExpiryDatePickerSection(
                expiresAt = expiresAt,
                onSelect = { expiresAt = it },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                PrismText(
                    text = "开封状态",
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurfaceVariant,
                )
                PrismChip(
                    label = if (opened) "已开封" else "未开封",
                    selected = opened,
                    onClick = { opened = !opened },
                )
            }

            PrismTextField(
                value = priceText,
                onValueChange = { priceText = it },
                label = "单价（元，可选）",
                placeholder = "0.00",
                errorText = if (priceInvalid) "格式无效" else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = "存放位置",
                    placeholder = "可选",
                    singleLine = true,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    locationSuggestions.forEach { preset ->
                        PrismChip(
                            label = preset,
                            selected = location.trim() == preset,
                            onClick = { location = if (location.trim() == preset) "" else preset },
                        )
                    }
                }
            }

            PrismTextField(
                value = note,
                onValueChange = { note = it },
                label = "批次备注",
                placeholder = "可选",
                singleLine = true,
            )

            PrismTonalButton(
                text = "删除此批次",
                glyph = Glyphs.Trash,
                onClick = { onDelete(batch.uuid) },
                size = TonalButtonSize.Bar,
                useGlass = false,
                tint = colorScheme.destructive.copy(alpha = 0.14f),
                contentColor = colorScheme.destructive,
                modifier = Modifier.fillMaxWidth(),
            )

            AmberButton(
                onClick = {
                    val qty = parsedQty ?: return@AmberButton
                    val nextOpenedAt = when {
                        opened && batch.openedAt != null -> batch.openedAt
                        opened -> StockViewModel.nowMs()
                        else -> null
                    }
                    onSave(
                        batch.copy(
                            quantity = qty,
                            expiresAt = expiresAt,
                            openedAt = nextOpenedAt,
                            unitPriceMinor = parsedPrice,
                            location = location.trim().ifEmpty { null },
                            note = note.trim().ifEmpty { null },
                        ),
                    )
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrismText(
                    text = "保存批次",
                    style = typography.subheadlineEmphasized,
                )
            }
        }
    }
}

@Composable
internal fun ExpiryDatePickerSection(
    expiresAt: Long?,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val todayMs = remember { stockDayStartMs(StockViewModel.nowMs()) }
    val yesterdayMs = todayMs - STOCK_MS_PER_DAY
    val todayText = remember(todayMs) { formatDate(todayMs) }

    // 0 = 直接选到期日, 1 = 生产日期 + 保质期
    var mode by remember { mutableIntStateOf(0) }
    var customExpiryExpanded by remember { mutableStateOf(false) }
    var customExpiryInput by remember(expiresAt) {
        mutableStateOf(expiresAt?.let(::formatDate) ?: "")
    }
    var customExpiryError by remember { mutableStateOf<String?>(null) }

    var productionDateMs by remember { mutableStateOf(todayMs) }
    var customProdExpanded by remember { mutableStateOf(false) }
    var customProdInput by remember { mutableStateOf(todayText) }
    var customProdError by remember { mutableStateOf<String?>(null) }
    var selectedShelfLife by remember { mutableStateOf<ShelfLifePreset?>(null) }
    var customShelfDays by remember { mutableStateOf("") }

    fun applyCustomExpiry() {
        val parsed = parseDateToEpochMs(customExpiryInput)
        if (parsed != null) {
            onSelect(parsed)
            customExpiryExpanded = false
            customExpiryError = null
        } else {
            customExpiryError = "格式应为 YYYY-MM-DD"
        }
    }

    fun applyProductionDate(nextProdMs: Long) {
        productionDateMs = nextProdMs
        val customDays = customShelfDays.trim().toIntOrNull()
        when {
            customDays != null && customDays > 0 -> onSelect(addStockDays(nextProdMs, customDays))
            selectedShelfLife != null -> onSelect(selectedShelfLife!!.computeExpiry(nextProdMs))
        }
    }

    val selectedDateText = expiresAt?.let(::formatDate)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrismText(
                text = "保质期 / 到期日",
                style = typography.footnoteEmphasized,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
            if (selectedDateText != null) {
                PrismText(
                    text = "到期：$selectedDateText",
                    style = typography.caption1Emphasized,
                    color = colorScheme.primary,
                )
            }
        }

        PrismSegmentedControl(
            options = listOf(0, 1),
            selected = mode,
            onSelect = { mode = it },
            label = { if (it == 0) "到期日" else "生产日 + 保质期" },
            height = 36.dp,
        )

        if (mode == 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrismChip(
                    label = selectedDateText ?: "不设期限",
                    glyph = Glyphs.Calendar,
                    selected = expiresAt != null && !customExpiryExpanded,
                    onClick = {
                        customExpiryExpanded = !customExpiryExpanded
                        if (customExpiryExpanded && customExpiryInput.isBlank()) {
                            customExpiryInput = selectedDateText ?: todayText
                        }
                        customExpiryError = null
                    },
                    onDismiss = if (expiresAt != null) {
                        {
                            onSelect(null)
                            customExpiryExpanded = false
                            customExpiryError = null
                        }
                    } else {
                        null
                    },
                )
                DIRECT_EXPIRY_PRESETS.forEach { preset ->
                    val presetMs = remember(todayMs, preset) { preset.computeExpiry(todayMs) }
                    PrismChip(
                        label = preset.label,
                        selected = expiresAt == presetMs,
                        onClick = {
                            onSelect(presetMs)
                            customExpiryExpanded = false
                            customExpiryError = null
                        },
                    )
                }
                PrismChip(
                    label = "自定义",
                    selected = customExpiryExpanded,
                    onClick = {
                        customExpiryExpanded = !customExpiryExpanded
                        if (customExpiryExpanded && customExpiryInput.isBlank()) {
                            customExpiryInput = selectedDateText ?: todayText
                        }
                        customExpiryError = null
                    },
                )
            }

            if (customExpiryExpanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    PrismTextField(
                        value = customExpiryInput,
                        onValueChange = {
                            customExpiryInput = it
                            customExpiryError = null
                        },
                        placeholder = "YYYY-MM-DD",
                        errorText = customExpiryError,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { applyCustomExpiry() }),
                        modifier = Modifier.weight(1f),
                    )
                    PrismFilledButton(
                        text = "应用",
                        height = 48.dp,
                        onClick = { applyCustomExpiry() },
                    )
                }
            }
        } else {
            val prodText = formatDate(productionDateMs)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrismChip(
                    label = "生产：$prodText",
                    glyph = Glyphs.Calendar,
                    selected = customProdExpanded,
                    onClick = {
                        customProdExpanded = !customProdExpanded
                        customProdInput = prodText
                        customProdError = null
                    },
                )
                PrismChip(
                    label = "今天",
                    selected = productionDateMs == todayMs && !customProdExpanded,
                    onClick = {
                        customProdExpanded = false
                        applyProductionDate(todayMs)
                    },
                )
                PrismChip(
                    label = "昨天",
                    selected = productionDateMs == yesterdayMs && !customProdExpanded,
                    onClick = {
                        customProdExpanded = false
                        applyProductionDate(yesterdayMs)
                    },
                )
                PrismChip(
                    label = "改生产日",
                    selected = customProdExpanded,
                    onClick = {
                        customProdExpanded = !customProdExpanded
                        customProdInput = prodText
                        customProdError = null
                    },
                )
            }

            if (customProdExpanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    PrismTextField(
                        value = customProdInput,
                        onValueChange = {
                            customProdInput = it
                            customProdError = null
                        },
                        placeholder = "生产日期 YYYY-MM-DD",
                        errorText = customProdError,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                val parsed = parseDateToEpochMs(customProdInput)
                                if (parsed != null) {
                                    applyProductionDate(parsed)
                                    customProdExpanded = false
                                    customProdError = null
                                } else {
                                    customProdError = "格式应为 YYYY-MM-DD"
                                }
                            },
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    PrismFilledButton(
                        text = "确定",
                        height = 48.dp,
                        onClick = {
                            val parsed = parseDateToEpochMs(customProdInput)
                            if (parsed != null) {
                                applyProductionDate(parsed)
                                customProdExpanded = false
                                customProdError = null
                            } else {
                                customProdError = "格式应为 YYYY-MM-DD"
                            }
                        },
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SHELF_LIFE_PRESETS.forEach { preset ->
                    PrismChip(
                        label = preset.label,
                        selected = selectedShelfLife == preset && customShelfDays.isBlank(),
                        onClick = {
                            selectedShelfLife = preset
                            customShelfDays = ""
                            onSelect(preset.computeExpiry(productionDateMs))
                        },
                    )
                }
            }

            PrismTextField(
                value = customShelfDays,
                onValueChange = { text ->
                    customShelfDays = text
                    val days = text.trim().toIntOrNull()
                    if (days != null && days > 0) {
                        selectedShelfLife = null
                        onSelect(addStockDays(productionDateMs, days))
                    }
                },
                placeholder = "或直接输入保质期天数（如 45）",
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
    }
}

@Composable
fun StockAiScanSheet(
    onRecognizeImage: suspend (ByteArray) -> Result<List<RecognizedStockDraft>>,
    onSaveLocalImage: suspend (ByteArray) -> Result<String>,
    onImportDrafts: (List<RecognizedStockDraft>, String?) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var drafts by remember { mutableStateOf<List<RecognizedStockDraft>>(emptyList()) }
    var pickedCoverUri by remember { mutableStateOf<String?>(null) }
    val selected = remember { mutableStateListOf<Boolean>() }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "AI 识图入囤货",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PrismText(
                text = "选择商品包装、保质期照片或超市小票/买菜订单截图，AI 自动识别名称、数量、单价与到期日（同名囤货自动合并补货）。",
                style = typography.footnote,
                color = colorScheme.onSurfaceVariant,
            )

            PrismTonalButton(
                text = if (busy) "正在识别中…" else if (drafts.isEmpty()) "从相册选图识别" else "重新选图识别",
                glyph = Glyphs.Sparkles,
                enabled = !busy,
                onClick = {
                    scope.launch {
                        error = null
                        val bytes = pickImageBytesFromGallery() ?: return@launch
                        busy = true
                        onRecognizeImage(bytes).fold(
                            onSuccess = { list ->
                                drafts = list
                                selected.clear()
                                repeat(list.size) { selected += true }
                                pickedCoverUri = if (list.size == 1) {
                                    onSaveLocalImage(bytes).getOrNull()
                                } else {
                                    null
                                }
                            },
                            onFailure = { err -> error = err.message ?: "识别失败" },
                        )
                        busy = false
                    }
                },
                size = TonalButtonSize.Bar,
                useGlass = false,
                modifier = Modifier.fillMaxWidth(),
            )

            if (busy) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    PrismText("正在调用视觉模型解析…", style = typography.footnote, color = colorScheme.onSurfaceVariant)
                }
            }

            error?.let { msg ->
                PrismText(text = msg, style = typography.caption1, color = colorScheme.destructive)
            }

            if (drafts.isNotEmpty()) {
                drafts.forEachIndexed { idx, draft ->
                    val checked = selected.getOrNull(idx) == true
                    StockRecognizedDraftRow(
                        draft = draft,
                        checked = checked,
                        onToggle = {
                            if (idx in selected.indices) selected[idx] = !checked
                        },
                    )
                }

                val chosenCount = selected.count { it }
                AmberButton(
                    onClick = {
                        val chosen = drafts.filterIndexed { idx, _ -> selected.getOrNull(idx) == true }
                        if (chosen.isNotEmpty()) {
                            onImportDrafts(chosen, if (chosen.size == 1) pickedCoverUri else null)
                            onDismissRequest()
                        }
                    },
                    enabled = chosenCount > 0 && !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    PrismText("导入已选 ($chosenCount 项)", style = typography.subheadlineEmphasized)
                }
            }
        }
    }
}

@Composable
private fun StockAiBatchImportSheet(
    drafts: List<RecognizedStockDraft>,
    onConfirm: (List<RecognizedStockDraft>) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val typography = PrismTheme.typography
    val selected = remember(drafts) {
        mutableStateListOf<Boolean>().apply { repeat(drafts.size) { add(true) } }
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "识别到 ${drafts.size} 项囤货",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            drafts.forEachIndexed { idx, draft ->
                val checked = selected.getOrNull(idx) == true
                StockRecognizedDraftRow(
                    draft = draft,
                    checked = checked,
                    onToggle = { if (idx in selected.indices) selected[idx] = !checked },
                )
            }
            val chosenCount = selected.count { it }
            AmberButton(
                onClick = {
                    val chosen = drafts.filterIndexed { idx, _ -> selected.getOrNull(idx) == true }
                    if (chosen.isNotEmpty()) onConfirm(chosen)
                },
                enabled = chosenCount > 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PrismText("批量导入 ($chosenCount 项)", style = typography.subheadlineEmphasized)
            }
        }
    }
}

@Composable
private fun StockRecognizedDraftRow(
    draft: RecognizedStockDraft,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val subtitle = listOfNotNull(
        "${formatStockQuantity(draft.quantity)} ${draft.unit}",
        draft.expiresAt?.let { "到期 ${formatDate(it)}" },
        draft.unitPriceMinor?.let { formatCompactPrice(it, draft.currency) },
        draft.location,
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShape.Md)
            .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Md)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PrismText(
                text = draft.name,
                style = typography.subheadlineEmphasized,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            PrismText(
                text = subtitle,
                style = typography.caption1,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun formatEditableYuan(minor: Long): String {
    val safe = minor.coerceAtLeast(0L)
    val yuan = safe / 100L
    val cents = safe % 100L
    return if (cents == 0L) {
        yuan.toString()
    } else {
        "$yuan.${cents.toString().padStart(2, '0')}"
    }
}

@OptIn(ExperimentalUuidApi::class)
private fun newStockUuid(): String = Uuid.random().toString()

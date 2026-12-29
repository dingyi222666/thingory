package com.thingory.feature.wishlist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismOutlinedButton
import com.prismui.components.PrismSegmentedControl
import com.prismui.components.PrismText
import com.prismui.components.PrismTextField
import com.prismui.components.PrismTonalButton
import com.prismui.components.TonalButtonSize
import com.prismui.icons.Glyphs
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.SurfaceScope
import com.thingory.core.designsystem.AmberButton
import com.thingory.core.designsystem.ConfirmDialog
import com.thingory.core.designsystem.EntityCoverPickerSection
import com.thingory.core.designsystem.parseYuanToMinor
import com.thingory.core.designsystem.pickImageBytesFromGallery
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.RecognizedWishDraft
import com.thingory.shared.domain.Wish
import com.thingory.shared.domain.buildWishSearchQuery
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch

@Composable
fun WishFormSheet(
    initial: Wish?,
    onSave: (Wish) -> Unit,
    onSaveLocalImage: suspend (ByteArray) -> Result<String>,
    onSearchWebImages: suspend (String) -> Result<List<ProductImageCandidate>>,
    onDownloadWebImage: suspend (String) -> Result<String>,
    onRecognizeImage: suspend (ByteArray) -> Result<RecognizedWishDraft>,
    onRecognizeText: suspend (String) -> Result<RecognizedWishDraft>,
    onDelete: ((String) -> Unit)? = null,
    onDismissRequest: () -> Unit,
) {
    val isEditing = initial != null
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val scope = rememberCoroutineScope()

    var name by remember(initial?.uuid) { mutableStateOf(initial?.name.orEmpty()) }
    var brand by remember(initial?.uuid) { mutableStateOf(initial?.brand.orEmpty()) }
    var model by remember(initial?.uuid) { mutableStateOf(initial?.model.orEmpty()) }
    var priceText by remember(initial?.uuid) { mutableStateOf(formatMinorForInput(initial?.targetPriceMinor)) }
    var currency by remember(initial?.uuid) { mutableStateOf(initial?.currency ?: "CNY") }
    var productUrl by remember(initial?.uuid) { mutableStateOf(initial?.productUrl.orEmpty()) }
    var notes by remember(initial?.uuid) { mutableStateOf(initial?.notes.orEmpty()) }
    var coverImageUri by remember(initial?.uuid) { mutableStateOf(initial?.coverImageUri) }
    var errorText by remember(initial?.uuid) { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    var aiBusy by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var showPasteInput by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }

    fun applyDraft(draft: RecognizedWishDraft) {
        if (draft.name.isNotBlank()) name = draft.name
        if (!draft.brand.isNullOrBlank()) brand = draft.brand!!
        if (!draft.model.isNullOrBlank()) model = draft.model!!
        draft.targetPriceMinor?.let { priceText = formatMinorForInput(it) }
        currency = draft.currency.ifBlank { currency }
        if (!draft.productUrl.isNullOrBlank()) productUrl = draft.productUrl!!
        if (!draft.notes.isNullOrBlank()) notes = draft.notes!!
    }

    fun buildWishOrNull(): Wish? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            errorText = "请填写名称"
            return null
        }
        val price = if (priceText.isBlank()) {
            null
        } else {
            parseYuanToMinor(priceText).also {
                if (it == null) errorText = "价格格式无效"
            } ?: return null
        }
        val now = WishlistViewModel.nowMs()
        return if (initial != null) {
            initial.copy(
                name = trimmed,
                brand = brand.trim().ifEmpty { null },
                model = model.trim().ifEmpty { null },
                targetPriceMinor = price,
                currency = currency,
                coverImageUri = coverImageUri,
                productUrl = productUrl.trim().ifEmpty { null },
                notes = notes.trim().ifEmpty { null },
                updatedAt = now,
            )
        } else {
            Wish(
                uuid = newWishId(),
                name = trimmed,
                brand = brand.trim().ifEmpty { null },
                model = model.trim().ifEmpty { null },
                targetPriceMinor = price,
                currency = currency,
                coverImageUri = coverImageUri,
                productUrl = productUrl.trim().ifEmpty { null },
                notes = notes.trim().ifEmpty { null },
                createdAt = now,
                updatedAt = now,
            )
        }
    }

    val defaultSearchQuery = remember(name, brand, model) {
        buildWishSearchQuery(
            Wish(
                uuid = "",
                name = name.trim(),
                brand = brand.trim().ifEmpty { null },
                model = model.trim().ifEmpty { null },
            ),
        )
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = if (isEditing) "编辑心愿" else "加心愿",
    ) {
        SurfaceScope(SurfaceLevel.Card) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrismTonalButton(
                        text = if (aiBusy) "AI 识别中…" else "AI 识图填表",
                        glyph = Glyphs.Sparkles,
                        enabled = !aiBusy,
                        onClick = {
                            scope.launch {
                                aiError = null
                                val bytes = pickImageBytesFromGallery() ?: return@launch
                                aiBusy = true
                                onRecognizeImage(bytes).fold(
                                    onSuccess = { draft ->
                                        applyDraft(draft)
                                        if (coverImageUri.isNullOrBlank()) {
                                            onSaveLocalImage(bytes).onSuccess { uri ->
                                                coverImageUri = uri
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
                        modifier = Modifier.weight(1f),
                    )
                    PrismOutlinedButton(
                        text = if (showPasteInput) "收起口令" else "粘贴口令/链接",
                        enabled = !aiBusy,
                        onClick = { showPasteInput = !showPasteInput },
                        height = 42.dp,
                        modifier = Modifier.weight(1f),
                    )
                }

                AnimatedVisibility(visible = showPasteInput) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismTextField(
                            value = pasteText,
                            onValueChange = { pasteText = it },
                            label = "粘贴商品分享文案、标题或链接",
                            placeholder = "如：【京东】索尼 WH-1000XM5 降噪耳机 1699元 https://...",
                            singleLine = false,
                            maxLines = 4,
                        )
                        PrismTonalButton(
                            text = if (aiBusy) "正在解析…" else "AI 提取商品信息",
                            glyph = Glyphs.Sparkles,
                            enabled = !aiBusy && pasteText.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    aiError = null
                                    aiBusy = true
                                    onRecognizeText(pasteText).fold(
                                        onSuccess = { draft ->
                                            applyDraft(draft)
                                            showPasteInput = false
                                        },
                                        onFailure = { err -> aiError = err.message ?: "文本解析失败" },
                                    )
                                    aiBusy = false
                                }
                            },
                            size = TonalButtonSize.Bar,
                            useGlass = false,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                aiError?.let { msg ->
                    PrismText(
                        text = msg,
                        style = typography.caption1,
                        color = colorScheme.destructive,
                    )
                }

                EntityCoverPickerSection(
                    label = "商品封面图",
                    imageUri = coverImageUri,
                    defaultSearchQuery = defaultSearchQuery,
                    onSaveLocalImage = onSaveLocalImage,
                    onSearchWebImages = onSearchWebImages,
                    onDownloadWebImage = onDownloadWebImage,
                    onImageUriChange = { coverImageUri = it },
                )

                PrismTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        if (errorText != null) errorText = null
                    },
                    label = "名称",
                    placeholder = "富士 X100VI",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrismTextField(
                        value = brand,
                        onValueChange = { brand = it },
                        label = "品牌（选填）",
                        placeholder = "如 Fujifilm / Sony",
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    PrismTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = "型号/规格（选填）",
                        placeholder = "如 X100VI 银色",
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    PrismTextField(
                        value = priceText,
                        onValueChange = {
                            priceText = it
                            if (errorText != null) errorText = null
                        },
                        label = "心理目标价",
                        placeholder = "低于此价提醒入手",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.weight(1.3f),
                    )
                    PrismSegmentedControl(
                        options = listOf("CNY", "USD"),
                        selected = currency,
                        onSelect = { currency = it },
                        label = { if (it == "CNY") "¥" else "$" },
                        height = 48.dp,
                        modifier = Modifier.weight(1f),
                    )
                }

                PrismTextField(
                    value = productUrl,
                    onValueChange = { productUrl = it },
                    label = "商品链接（选填）",
                    placeholder = "https://...",
                    singleLine = true,
                )

                PrismTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = "备注（选填）",
                    placeholder = "关注颜色、配置、国补/大促节点等",
                    singleLine = false,
                    maxLines = 3,
                )

                if (errorText != null) {
                    PrismText(
                        text = errorText!!,
                        style = typography.footnote,
                        color = colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                if (initial != null && onDelete != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PrismFilledButton(
                            text = "删除",
                            onClick = { showDeleteConfirm = true },
                            destructive = true,
                            height = 48.dp,
                            modifier = Modifier.weight(0.8f),
                        )
                        AmberButton(
                            onClick = {
                                val updated = buildWishOrNull() ?: return@AmberButton
                                onSave(updated)
                                onDismissRequest()
                            },
                            enabled = name.isNotBlank(),
                            modifier = Modifier.weight(1.2f),
                        ) {
                            PrismText(
                                text = "保存",
                                style = typography.subheadlineEmphasized,
                            )
                        }
                    }
                } else {
                    AmberButton(
                        onClick = {
                            val created = buildWishOrNull() ?: return@AmberButton
                            onSave(created)
                            onDismissRequest()
                        },
                        enabled = name.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                    ) {
                        PrismText(
                            text = "保存",
                            style = typography.subheadlineEmphasized,
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
            }
        }
    }

    if (showDeleteConfirm && initial != null && onDelete != null) {
        ConfirmDialog(
            title = "删除心愿",
            text = "确定删除「${initial.name}」及其比价记录吗？",
            onConfirm = {
                showDeleteConfirm = false
                onDelete(initial.uuid)
                onDismissRequest()
            },
            onDismissRequest = { showDeleteConfirm = false },
        )
    }
}

internal fun formatMinorForInput(minor: Long?): String {
    if (minor == null || minor <= 0L) return ""
    val yuan = minor / 100
    val cents = minor % 100
    return if (cents == 0L) {
        yuan.toString()
    } else {
        "$yuan.${cents.toString().padStart(2, '0')}"
    }
}

@OptIn(ExperimentalUuidApi::class)
internal fun newWishId(): String = Uuid.random().toString()

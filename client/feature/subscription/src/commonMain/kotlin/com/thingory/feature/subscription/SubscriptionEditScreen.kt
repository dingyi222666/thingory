package com.thingory.feature.subscription

import androidx.compose.foundation.background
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismOutlinedButton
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
import com.thingory.core.designsystem.DateQuickPickerRow
import com.thingory.core.designsystem.EntityCoverPickerSection
import com.thingory.core.designsystem.formatCompactPrice
import com.thingory.core.designsystem.formatDate
import com.thingory.core.designsystem.parseYuanToMinor
import com.thingory.core.designsystem.pickImageBytesFromGallery
import com.thingory.shared.domain.ProductImageCandidate
import com.thingory.shared.domain.RecognizedSubscriptionDraft
import com.thingory.shared.domain.Subscription
import kotlinx.coroutines.launch

internal val SUBSCRIPTION_CYCLES: List<Pair<String, Int>> = listOf(
    "月付" to 1,
    "季付" to 3,
    "半年" to 6,
    "年付" to 12,
)

internal fun subscriptionCycleLabel(months: Int): String =
    SUBSCRIPTION_CYCLES.firstOrNull { it.second == months }?.first ?: "${months}个月"

/**
 * 就地新增 / 编辑订阅弹窗表单（基于 [PrismModalSheet]）。
 *
 * - 新增：填写名称、金额/币种、扣费周期、下次扣费日、备注并保存；
 * - 编辑：额外提供「标记已续费」（推进一个自然周期并关闭）与红色「删除」操作。
 */
@Composable
fun SubscriptionFormSheet(
    initial: Subscription?,
    onSave: (Subscription) -> Unit,
    onSaveLocalImage: suspend (ByteArray) -> Result<String>,
    onSearchWebImages: suspend (String) -> Result<List<ProductImageCandidate>>,
    onDownloadWebImage: suspend (String) -> Result<String>,
    onRecognizeImage: suspend (ByteArray) -> Result<List<RecognizedSubscriptionDraft>>,
    onBatchImportDrafts: ((List<RecognizedSubscriptionDraft>) -> Unit)? = null,
    onMarkRenewed: ((Subscription) -> Unit)? = null,
    onDelete: ((String) -> Unit)? = null,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val scope = rememberCoroutineScope()

    var name by remember(initial?.uuid) { mutableStateOf(initial?.name ?: "") }
    var priceText by remember(initial?.uuid) {
        mutableStateOf(initial?.priceMinor?.let(::formatEditableYuan) ?: "")
    }
    var currency by remember(initial?.uuid) { mutableStateOf(initial?.currency ?: "CNY") }
    var cycleMonths by remember(initial?.uuid) { mutableIntStateOf(initial?.cycleMonths ?: 1) }
    var nextChargeAt by remember(initial?.uuid) { mutableStateOf(initial?.nextChargeAt) }
    var notes by remember(initial?.uuid) { mutableStateOf(initial?.notes ?: "") }
    var iconImageUri by remember(initial?.uuid) { mutableStateOf(initial?.iconImageUri) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    var aiBusy by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var multiDrafts by remember { mutableStateOf<List<RecognizedSubscriptionDraft>?>(null) }

    val parsedPrice = parseYuanToMinor(priceText)
    val canSave = name.isNotBlank() && parsedPrice != null && parsedPrice > 0L

    fun buildDraftOrNull(): Subscription? {
        val trimmed = name.trim()
        val price = parsedPrice ?: return null
        if (trimmed.isEmpty() || price <= 0L) return null
        return Subscription(
            uuid = initial?.uuid ?: newSubscriptionUuid(),
            name = trimmed,
            priceMinor = price,
            currency = currency,
            cycleMonths = cycleMonths,
            nextChargeAt = nextChargeAt,
            notes = notes.trim().ifEmpty { null },
            iconImageUri = iconImageUri,
            createdAt = initial?.createdAt ?: 0L,
            updatedAt = initial?.updatedAt ?: 0L,
        )
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = if (initial == null) "添加订阅" else "编辑订阅",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PrismTonalButton(
                text = if (aiBusy) "AI 正在识别账单/订阅…" else "AI 识图自动填表（账单/订阅列表）",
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
                                    first.priceMinor?.let { priceText = formatEditableYuan(it) }
                                    currency = first.currency
                                    cycleMonths = first.cycleMonths
                                    if (first.nextChargeAt != null) nextChargeAt = first.nextChargeAt
                                    if (!first.notes.isNullOrBlank()) notes = first.notes!!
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
                PrismText(text = msg, style = typography.caption1, color = colorScheme.destructive)
            }

            EntityCoverPickerSection(
                label = "服务图标 / 封面",
                imageUri = iconImageUri,
                defaultSearchQuery = name.trim().takeIf { it.isNotEmpty() }?.let { "$it logo icon" }.orEmpty(),
                onSaveLocalImage = onSaveLocalImage,
                onSearchWebImages = onSearchWebImages,
                onDownloadWebImage = onDownloadWebImage,
                onImageUriChange = { iconImageUri = it },
            )

            PrismTextField(
                value = name,
                onValueChange = { name = it },
                label = "名称",
                placeholder = "例如：iCloud+ 200GB",
                singleLine = true,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                PrismTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = "每期费用（元）",
                    placeholder = "0.00",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1.3f),
                )
                PrismSegmentedControl(
                    options = listOf("CNY", "USD"),
                    selected = currency,
                    onSelect = { currency = it },
                    label = { it },
                    height = 48.dp,
                    modifier = Modifier.weight(1f),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PrismText(
                    text = "扣费周期",
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
                PrismSegmentedControl(
                    options = SUBSCRIPTION_CYCLES.map { it.second },
                    selected = if (SUBSCRIPTION_CYCLES.any { it.second == cycleMonths }) cycleMonths else 1,
                    onSelect = { cycleMonths = it },
                    label = { months -> subscriptionCycleLabel(months) },
                    height = 40.dp,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PrismText(
                    text = "下次扣费日",
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
                DateQuickPickerRow(
                    selectedEpochMs = nextChargeAt,
                    onSelect = { nextChargeAt = it },
                    allowClear = true,
                )
            }

            PrismTextField(
                value = notes,
                onValueChange = { notes = it },
                label = "备注",
                placeholder = "可选说明",
                singleLine = false,
                minLines = 2,
            )

            if (initial != null && (onMarkRenewed != null || onDelete != null)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onMarkRenewed != null) {
                        PrismOutlinedButton(
                            text = "标记已续费",
                            glyph = Glyphs.Refresh,
                            onClick = {
                                val target = buildDraftOrNull() ?: initial
                                onMarkRenewed(target)
                            },
                            height = 44.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (onDelete != null) {
                        PrismTonalButton(
                            text = "删除",
                            glyph = Glyphs.Trash,
                            onClick = { showDeleteConfirm = true },
                            size = TonalButtonSize.Bar,
                            useGlass = false,
                            tint = colorScheme.destructive.copy(alpha = 0.14f),
                            contentColor = colorScheme.destructive,
                            modifier = if (onMarkRenewed == null) Modifier.fillMaxWidth() else Modifier,
                        )
                    }
                }
            }

            Spacer(Modifier.height(2.dp))

            AmberButton(
                onClick = {
                    val draft = buildDraftOrNull() ?: return@AmberButton
                    onSave(draft)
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
        SubscriptionAiBatchImportSheet(
            drafts = drafts,
            onConfirm = { chosen ->
                multiDrafts = null
                onBatchImportDrafts?.invoke(chosen)
                onDismissRequest()
            },
            onDismissRequest = { multiDrafts = null },
        )
    }

    if (showDeleteConfirm && initial != null && onDelete != null) {
        ConfirmDialog(
            title = "删除订阅",
            text = "确定删除「${initial.name}」吗？",
            onConfirm = {
                showDeleteConfirm = false
                onDelete(initial.uuid)
            },
            onDismissRequest = { showDeleteConfirm = false },
        )
    }
}

@Composable
fun SubscriptionAiScanSheet(
    onRecognizeImage: suspend (ByteArray) -> Result<List<RecognizedSubscriptionDraft>>,
    onImportDrafts: (List<RecognizedSubscriptionDraft>) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var drafts by remember { mutableStateOf<List<RecognizedSubscriptionDraft>>(emptyList()) }
    val selected = remember { mutableStateListOf<Boolean>() }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "AI 识图导入订阅",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PrismText(
                text = "支持单条扣费账单、Apple/支付宝/微信订阅列表截图，自动提取服务名、周期、费用与下次扣费日。",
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
                    PrismText("正在解析订阅信息…", style = typography.footnote, color = colorScheme.onSurfaceVariant)
                }
            }

            error?.let { msg ->
                PrismText(text = msg, style = typography.caption1, color = colorScheme.destructive)
            }

            if (drafts.isNotEmpty()) {
                drafts.forEachIndexed { idx, draft ->
                    val checked = selected.getOrNull(idx) == true
                    SubscriptionRecognizedDraftRow(
                        draft = draft,
                        checked = checked,
                        onToggle = { if (idx in selected.indices) selected[idx] = !checked },
                    )
                }
                val chosenCount = selected.count { it }
                AmberButton(
                    onClick = {
                        val chosen = drafts.filterIndexed { idx, _ -> selected.getOrNull(idx) == true }
                        if (chosen.isNotEmpty()) {
                            onImportDrafts(chosen)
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
private fun SubscriptionAiBatchImportSheet(
    drafts: List<RecognizedSubscriptionDraft>,
    onConfirm: (List<RecognizedSubscriptionDraft>) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val typography = PrismTheme.typography
    val selected = remember(drafts) {
        mutableStateListOf<Boolean>().apply { repeat(drafts.size) { add(true) } }
    }

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = "识别到 ${drafts.size} 项订阅",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            drafts.forEachIndexed { idx, draft ->
                val checked = selected.getOrNull(idx) == true
                SubscriptionRecognizedDraftRow(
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
private fun SubscriptionRecognizedDraftRow(
    draft: RecognizedSubscriptionDraft,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val subtitle = listOfNotNull(
        draft.priceMinor?.let { formatCompactPrice(it, draft.currency) },
        subscriptionCycleLabel(draft.cycleMonths),
        draft.nextChargeAt?.let { "下次 ${formatDate(it)}" },
        draft.notes,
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
                text = subtitle.ifBlank { "待补充金额" },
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

@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
private fun newSubscriptionUuid(): String =
    kotlin.uuid.Uuid.random().toString()

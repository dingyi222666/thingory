package com.thingory.feature.subscription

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismOutlinedButton
import com.prismui.components.PrismSegmentedControl
import com.prismui.components.PrismText
import com.prismui.components.PrismTextField
import com.prismui.components.PrismTonalButton
import com.prismui.components.TonalButtonSize
import com.prismui.icons.Glyphs
import com.prismui.theme.PrismTheme
import com.thingory.core.designsystem.AmberButton
import com.thingory.core.designsystem.ConfirmDialog
import com.thingory.core.designsystem.DateQuickPickerRow
import com.thingory.core.designsystem.parseYuanToMinor
import com.thingory.shared.domain.Subscription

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
    onMarkRenewed: ((Subscription) -> Unit)? = null,
    onDelete: ((String) -> Unit)? = null,
    onDismissRequest: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    var name by remember(initial?.uuid) { mutableStateOf(initial?.name ?: "") }
    var priceText by remember(initial?.uuid) {
        mutableStateOf(initial?.priceMinor?.let(::formatEditableYuan) ?: "")
    }
    var currency by remember(initial?.uuid) { mutableStateOf(initial?.currency ?: "CNY") }
    var cycleMonths by remember(initial?.uuid) { mutableIntStateOf(initial?.cycleMonths ?: 1) }
    var nextChargeAt by remember(initial?.uuid) { mutableStateOf(initial?.nextChargeAt) }
    var notes by remember(initial?.uuid) { mutableStateOf(initial?.notes ?: "") }
    var showDeleteConfirm by remember { mutableStateOf(false) }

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

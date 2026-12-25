package com.thingory.feature.detail

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismChip
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismText
import com.prismui.components.PrismTextField
import com.prismui.theme.PrismTheme
import com.thingory.core.designsystem.AmberButton
import com.thingory.core.designsystem.ConfirmDialog
import com.thingory.core.designsystem.DateQuickPickerRow
import com.thingory.core.designsystem.currencySymbol
import com.thingory.core.designsystem.formatCompactAmount
import com.thingory.shared.domain.ItemEvent
import com.thingory.shared.domain.ItemEventType
import kotlin.time.Clock

private const val EVENT_DAY_MS: Long = 86_400_000L

@Composable
internal fun EventFormSheet(
    currency: String?,
    existingEvent: ItemEvent? = null,
    initialType: ItemEventType = ItemEventType.ACCESSORY,
    errorMessage: String? = null,
    onClearError: () -> Unit = {},
    onSave: (type: ItemEventType, amountText: String, occurredAt: Long?, note: String) -> Boolean,
    onDelete: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val isEditing = existingEvent != null
    val todayStartMs = remember {
        Clock.System.now().toEpochMilliseconds().floorDiv(EVENT_DAY_MS) * EVENT_DAY_MS
    }

    var selectedType by remember(existingEvent?.uuid, initialType) {
        mutableStateOf(existingEvent?.type ?: initialType)
    }
    var amountText by remember(existingEvent?.uuid) {
        mutableStateOf(
            existingEvent?.amount?.takeIf { it > 0L }
                ?.let { formatCompactAmount(it).replace(",", "") }
                ?: "",
        )
    }
    var occurredAt by remember(existingEvent?.uuid) {
        mutableStateOf(existingEvent?.occurredAt ?: todayStartMs)
    }
    var note by remember(existingEvent?.uuid) {
        mutableStateOf(existingEvent?.note ?: "")
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val selectableTypes = remember(existingEvent?.type) {
        buildList {
            if (existingEvent?.type == ItemEventType.BUY) {
                add(ItemEventType.BUY)
            }
            add(ItemEventType.ACCESSORY)
            add(ItemEventType.MAINTENANCE)
            add(ItemEventType.REPAIR)
            add(ItemEventType.SELL)
        }
    }

    PrismModalSheet(
        onDismissRequest = {
            onClearError()
            onDismiss()
        },
        title = if (isEditing) "编辑记录" else "记一笔",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PrismText(
                    text = "类型",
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
                    selectableTypes.forEach { type ->
                        PrismChip(
                            label = eventTypeShortLabel(type),
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                        )
                    }
                }
            }

            val symbol = currencySymbol(currency)
            PrismTextField(
                value = amountText,
                onValueChange = {
                    amountText = it
                    onClearError()
                },
                label = if (selectedType == ItemEventType.SELL) {
                    "回血 ($symbol)"
                } else {
                    "金额 ($symbol)"
                },
                placeholder = "0",
                errorText = errorMessage,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PrismText(
                    text = "发生日期",
                    style = typography.footnoteEmphasized,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
                DateQuickPickerRow(
                    selectedEpochMs = occurredAt,
                    onSelect = { if (it != null) occurredAt = it },
                    allowClear = false,
                )
            }

            PrismTextField(
                value = note,
                onValueChange = { note = it },
                label = "备注",
                placeholder = "",
                singleLine = false,
                minLines = 2,
            )

            Spacer(Modifier.height(2.dp))

            if (isEditing && onDelete != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrismFilledButton(
                        text = "删除",
                        destructive = true,
                        height = 48.dp,
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.weight(0.38f),
                    )
                    AmberButton(
                        onClick = {
                            if (onSave(selectedType, amountText, occurredAt, note)) {
                                onDismiss()
                            }
                        },
                        modifier = Modifier.weight(0.62f),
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
                        if (onSave(selectedType, amountText, occurredAt, note)) {
                            onDismiss()
                        }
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

    if (showDeleteConfirm && existingEvent != null && onDelete != null) {
        ConfirmDialog(
            title = "删除这条记录？",
            text = "删除后无法恢复。",
            onConfirm = {
                showDeleteConfirm = false
                onDelete(existingEvent.uuid)
                onDismiss()
            },
            onDismissRequest = { showDeleteConfirm = false },
        )
    }
}

internal fun eventTypeShortLabel(type: ItemEventType): String = when (type) {
    ItemEventType.BUY -> "买入"
    ItemEventType.MAINTENANCE -> "保养"
    ItemEventType.REPAIR -> "维修"
    ItemEventType.ACCESSORY -> "配件"
    ItemEventType.SELL -> "出二手"
}

package com.thingory.feature.wishlist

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismModalSheet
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
import com.thingory.core.designsystem.parseYuanToMinor

@Composable
fun WishFormSheet(
    initial: WishItem?,
    onDismissRequest: () -> Unit,
    onSave: (WishItem) -> Unit,
    onDelete: ((WishItem) -> Unit)? = null,
    onConvertToItem: ((WishItem) -> Unit)? = null,
) {
    val isEditing = initial != null
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var priceText by remember(initial?.id) { mutableStateOf(formatMinorForInput(initial?.targetPrice)) }
    var currency by remember(initial?.id) { mutableStateOf(initial?.currency ?: "CNY") }
    var errorText by remember(initial?.id) { mutableStateOf<String?>(null) }

    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    fun buildWishOrNull(): WishItem? {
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
        return if (initial != null) {
            initial.copy(
                name = trimmed,
                targetPrice = price,
                currency = currency,
            )
        } else {
            WishItem(
                name = trimmed,
                targetPrice = price,
                currency = currency,
            )
        }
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
                        label = "目标价",
                        placeholder = "",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done,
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

                if (errorText != null) {
                    PrismText(
                        text = errorText!!,
                        style = typography.footnote,
                        color = colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                if (initial != null && onConvertToItem != null) {
                    Spacer(Modifier.height(2.dp))
                    PrismTonalButton(
                        text = "转入家当",
                        glyph = Glyphs.CheckCircle,
                        onClick = {
                            val updated = buildWishOrNull() ?: return@PrismTonalButton
                            onConvertToItem(updated)
                            onDismissRequest()
                        },
                        size = TonalButtonSize.Docked,
                        useGlass = false,
                        tint = colorScheme.statusFills.success.copy(alpha = 0.16f),
                        contentColor = colorScheme.statusFills.success,
                        modifier = Modifier.fillMaxWidth(),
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
                            onClick = {
                                onDelete(initial)
                                onDismissRequest()
                            },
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
            }
        }
    }
}

private fun formatMinorForInput(minor: Long?): String {
    if (minor == null || minor <= 0L) return ""
    val yuan = minor / 100
    val cents = minor % 100
    return if (cents == 0L) {
        yuan.toString()
    } else {
        "$yuan.${cents.toString().padStart(2, '0')}"
    }
}

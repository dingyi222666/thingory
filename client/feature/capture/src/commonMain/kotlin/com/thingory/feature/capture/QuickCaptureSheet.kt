package com.thingory.feature.capture

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismSegmentedControl
import com.prismui.components.PrismText
import com.prismui.components.PrismTextField
import com.prismui.components.PrismTonalButton
import com.prismui.components.TonalButtonSize
import com.prismui.icons.GlyphBadge
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.GlyphTone
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.prismui.theme.SurfaceScope
import com.thingory.core.designsystem.AmberButton
import com.thingory.core.designsystem.DateQuickPickerRow
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun QuickCaptureSheet(
    onDismissRequest: () -> Unit,
    onConfigureAi: () -> Unit = {},
    onRequestOrganize: () -> Unit = {},
    viewModel: CaptureViewModel = koinViewModel(),
) {
    val coverSearch by viewModel.coverSearch.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.reset()
    }

    val handleDismiss = {
        viewModel.reset()
        onDismissRequest()
    }

    PrismModalSheet(
        onDismissRequest = handleDismiss,
        title = "记一件",
    ) {
        SurfaceScope(SurfaceLevel.Card) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                PickSheetContent(
                    viewModel = viewModel,
                    onAiSubmitted = handleDismiss,
                    onRequestOrganize = {
                        handleDismiss()
                        onRequestOrganize()
                    },
                    onSaved = handleDismiss,
                )
            }
        }
    }

    if (coverSearch.open) {
        DraftCoverSearchSheet(
            query = coverSearch.query,
            onQueryChange = viewModel::updateCoverSearchQuery,
            onSearch = { viewModel.searchDraftCovers() },
            candidates = coverSearch.candidates,
            isSearching = coverSearch.isSearching,
            applyingCandidateId = coverSearch.applyingCandidateId,
            errorMessage = coverSearch.errorMessage,
            onSelectCandidate = viewModel::selectDraftCoverCandidate,
            onDismissRequest = viewModel::closeCoverSearch,
        )
    }
}

@Composable
private fun PickSheetContent(
    viewModel: CaptureViewModel,
    onAiSubmitted: () -> Unit,
    onRequestOrganize: () -> Unit,
    onSaved: () -> Unit,
) {
    val form by viewModel.form.collectAsState()
    val formError by viewModel.formError.collectAsState()
    val saving by viewModel.saving.collectAsState()
    val categories by viewModel.categories.collectAsState()
    var showMoreFields by remember { mutableStateOf(false) }

    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 顶部 AI 工具区
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PrismCard(
                onClick = { viewModel.pickAndSubmitAiIntake(onSubmitted = onAiSubmitted) },
                shape = AppShape.Lg,
                level = SurfaceLevel.Block,
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlyphBadge(
                        glyph = Glyphs.Sparkles,
                        tone = GlyphTone.Data,
                        size = 34.dp,
                        glyphSize = 17.dp,
                    )
                    PrismText(
                        text = "AI 识图",
                        style = typography.subheadlineEmphasized,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            PrismCard(
                onClick = onRequestOrganize,
                shape = AppShape.Lg,
                level = SurfaceLevel.Block,
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlyphBadge(
                        glyph = Glyphs.Sort,
                        tone = GlyphTone.Connection,
                        size = 34.dp,
                        glyphSize = 17.dp,
                    )
                    PrismText(
                        text = "AI 整理",
                        style = typography.subheadlineEmphasized,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 手动封面图行（选填）
        val coverUri = form.coverImageUri
        if (coverUri == null) {
            PrismCard(
                onClick = viewModel::pickManualCover,
                shape = AppShape.Lg,
                level = SurfaceLevel.Block,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlyphIcon(
                        glyph = Glyphs.Image,
                        size = 18.dp,
                        color = colorScheme.primary,
                    )
                    PrismText(
                        text = "添加封面",
                        style = typography.subheadline,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (form.name.isNotBlank() || form.brand.isNotBlank() || form.model.isNotBlank()) {
                        PrismTonalButton(
                            onClick = viewModel::openCoverSearch,
                            size = TonalButtonSize.Compact,
                            useGlass = false,
                            enabled = !saving,
                            tint = colorScheme.primaryContainer.copy(
                                alpha = if (colorScheme.isDark) 0.55f else 0.72f,
                            ),
                            contentColor = colorScheme.onPrimaryContainer,
                        ) {
                            GlyphIcon(
                                glyph = Glyphs.Search,
                                size = 14.dp,
                                color = colorScheme.onPrimaryContainer,
                            )
                            Spacer(Modifier.width(4.dp))
                            PrismText(
                                text = "搜商品图",
                                style = typography.footnoteEmphasized,
                                color = colorScheme.onPrimaryContainer,
                            )
                        }
                    } else {
                        GlyphIcon(
                            glyph = Glyphs.ChevronForward,
                            size = 15.dp,
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        )
                    }
                }
            }
        } else {
            PrismCard(
                shape = AppShape.Lg,
                level = SurfaceLevel.Block,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(AppShape.Md)
                            .background(SurfaceLevel.Card.colorOf(colorScheme), AppShape.Md),
                        contentAlignment = Alignment.Center,
                    ) {
                        CaptureAsyncImage(
                            model = coverUri,
                            contentDescription = "封面图",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(4.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PrismText(
                            text = "封面图",
                            style = typography.footnoteEmphasized,
                            color = colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrismTonalButton(
                                onClick = viewModel::openCoverSearch,
                                size = TonalButtonSize.Compact,
                                useGlass = false,
                                enabled = !saving,
                                tint = colorScheme.primaryContainer.copy(
                                    alpha = if (colorScheme.isDark) 0.55f else 0.72f,
                                ),
                                contentColor = colorScheme.onPrimaryContainer,
                            ) {
                                GlyphIcon(
                                    glyph = Glyphs.Search,
                                    size = 14.dp,
                                    color = colorScheme.onPrimaryContainer,
                                )
                                Spacer(Modifier.width(4.dp))
                                PrismText(
                                    text = "搜图",
                                    style = typography.footnoteEmphasized,
                                    color = colorScheme.onPrimaryContainer,
                                )
                            }
                            PrismTonalButton(
                                text = "更换",
                                size = TonalButtonSize.Compact,
                                useGlass = false,
                                enabled = !saving,
                                onClick = viewModel::pickManualCover,
                            )
                            PrismTonalButton(
                                text = "移除",
                                size = TonalButtonSize.Compact,
                                useGlass = false,
                                enabled = !saving,
                                tint = colorScheme.destructive.copy(
                                    alpha = if (colorScheme.isDark) 0.18f else 0.10f,
                                ),
                                contentColor = colorScheme.destructive,
                                onClick = viewModel::clearManualCover,
                            )
                        }
                    }
                }
            }
        }

        // 名称
        PrismTextField(
            value = form.name,
            onValueChange = viewModel::updateName,
            label = "名称",
            placeholder = "Sony WH-1000XM5",
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )

        // 紧凑并排：品牌 + 型号
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            PrismTextField(
                value = form.brand,
                onValueChange = viewModel::updateBrand,
                label = "品牌",
                placeholder = "Sony",
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
            )
            PrismTextField(
                value = form.model,
                onValueChange = viewModel::updateModel,
                label = "型号",
                placeholder = "WH-1000XM5",
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
            )
        }

        // 同行：价格 + 币种分段（¥ | $）
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            PrismTextField(
                value = form.priceText,
                onValueChange = viewModel::updatePriceText,
                label = "价格",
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
                selected = form.currency,
                onSelect = viewModel::updateCurrency,
                label = { if (it == "CNY") "¥" else "$" },
                height = 48.dp,
                modifier = Modifier.weight(1f),
            )
        }

        // 分类：横向可滚 PrismChip 直选
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PrismText(
                text = "分类",
                style = typography.footnoteEmphasized,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                item(key = "uncategorized") {
                    PrismChip(
                        label = "未分类",
                        selected = form.category == null,
                        onClick = { viewModel.updateCategory(null) },
                    )
                }
                items(categories, key = { it.uuid }) { category ->
                    PrismChip(
                        label = category.name,
                        selected = form.category?.uuid == category.uuid,
                        onClick = { viewModel.updateCategory(category) },
                    )
                }
            }
        }

        // 购入日期
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PrismText(
                text = "购入日期",
                style = typography.footnoteEmphasized,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
            DateQuickPickerRow(
                selectedEpochMs = form.purchaseAt,
                onSelect = viewModel::updatePurchaseAt,
                allowClear = true,
            )
        }

        // 可选折叠行：[+ 渠道与备注]
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PressSurface(
                onClick = { showMoreFields = !showMoreFields },
                shape = AppShape.Md,
                look = PressLook.Ink,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GlyphIcon(
                        glyph = if (showMoreFields) Glyphs.ChevronDown else Glyphs.Add,
                        size = 15.dp,
                        color = colorScheme.primary,
                    )
                    PrismText(
                        text = if (showMoreFields) "收起渠道与备注" else "渠道与备注",
                        style = typography.footnoteEmphasized,
                        color = colorScheme.primary,
                    )
                }
            }

            AnimatedVisibility(
                visible = showMoreFields,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PrismTextField(
                        value = form.channel,
                        onValueChange = viewModel::updateChannel,
                        label = "渠道",
                        placeholder = "Apple 官网 / 京东",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )
                    PrismTextField(
                        value = form.notes,
                        onValueChange = viewModel::updateNotes,
                        label = "备注",
                        placeholder = "",
                        singleLine = false,
                        minLines = 2,
                    )
                }
            }
        }

        if (formError != null) {
            PrismText(
                text = formError!!,
                style = typography.footnote,
                color = colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        AmberButton(
            onClick = { viewModel.saveManual(onSaved) },
            enabled = !saving,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
        ) {
            PrismText(
                text = if (saving) "保存中…" else "保存",
                style = typography.subheadlineEmphasized,
            )
        }
    }
}

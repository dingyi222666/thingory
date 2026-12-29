package com.thingory.feature.wishlist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismChip
import com.prismui.components.PrismDivider
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismIconButton
import com.prismui.components.PrismModalSheet
import com.prismui.components.PrismOutlinedButton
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
import com.thingory.core.designsystem.EntityThumbnail
import com.thingory.core.designsystem.formatCompactPrice
import com.thingory.core.designsystem.formatDate
import com.thingory.core.designsystem.parseYuanToMinor
import com.thingory.core.designsystem.pickImageBytesFromGallery
import com.thingory.shared.domain.RecognizedWishQuoteDraft
import com.thingory.shared.domain.Wish
import com.thingory.shared.domain.WishEntry
import com.thingory.shared.domain.WishPriceQuote
import com.thingory.shared.domain.buildWishPlatformLinks
import com.thingory.shared.domain.buildWishSearchQuery
import kotlinx.coroutines.launch

private val QUICK_PLATFORMS = listOf("京东", "淘宝", "天猫", "拼多多", "值得买", "闲鱼", "官网")

@Composable
fun WishDetailSheet(
    entry: WishEntry,
    isComparing: Boolean,
    compareStatus: String?,
    compareError: String?,
    onStartAiCompare: () -> Unit,
    onCaptureScreenshotQuote: suspend (ByteArray) -> Result<RecognizedWishQuoteDraft>,
    onAddManualQuote: (platform: String, priceMinor: Long, shopName: String?, note: String?) -> Unit,
    onDeleteQuote: (String) -> Unit,
    onEditWish: () -> Unit,
    onConvertToItem: () -> Unit,
    onDeleteWish: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val wish = entry.wish
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    var screenshotBusy by remember { mutableStateOf(false) }
    var screenshotFeedback by remember { mutableStateOf<String?>(null) }
    var screenshotError by remember { mutableStateOf<String?>(null) }
    var showManualQuoteForm by remember { mutableStateOf(false) }
    var manualPlatform by remember { mutableStateOf("京东") }
    var manualPriceText by remember { mutableStateOf("") }
    var manualShop by remember { mutableStateOf("") }
    var manualNote by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val platformLinks = remember(wish.name, wish.brand, wish.model) {
        buildWishPlatformLinks(buildWishSearchQuery(wish))
    }
    val lowestQuoteUuid = entry.historicalLowQuote?.uuid

    PrismModalSheet(
        onDismissRequest = onDismissRequest,
        title = wish.name,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 顶部摘要卡：封面 + 品牌型号 + 目标价 vs 当前最低价
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShape.ListGroup)
                    .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.ListGroup)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EntityThumbnail(
                    imageUri = wish.coverImageUri,
                    fallbackLabel = wish.name,
                    size = 64.dp,
                    cornerRadius = 14.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val brandModel = listOfNotNull(
                        wish.brand?.trim()?.takeIf { it.isNotEmpty() },
                        wish.model?.trim()?.takeIf { it.isNotEmpty() },
                    ).joinToString(" ")
                    if (brandModel.isNotEmpty()) {
                        PrismText(
                            text = brandModel,
                            style = typography.footnote,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            PrismText("目标价", style = typography.caption2, color = colorScheme.onSurfaceVariant)
                            PrismText(
                                text = wish.targetPriceMinor?.takeIf { it > 0L }
                                    ?.let { formatCompactPrice(it, wish.currency) } ?: "未设定",
                                style = typography.subheadlineEmphasized,
                                color = colorScheme.onSurface,
                            )
                        }
                        Column {
                            PrismText("当前最低", style = typography.caption2, color = colorScheme.onSurfaceVariant)
                            PrismText(
                                text = entry.effectiveBestPriceMinor
                                    ?.let { formatCompactPrice(it, wish.currency) } ?: "暂无报价",
                                style = typography.subheadlineEmphasized,
                                color = if (entry.isTargetReached) {
                                    colorScheme.statusFills.success
                                } else {
                                    colorScheme.primary
                                },
                            )
                        }
                    }
                    val deltaBadge = buildTargetDeltaBadge(entry)
                    if (deltaBadge != null) {
                        val badgeColor = if (entry.isTargetReached) {
                            colorScheme.statusFills.success
                        } else {
                            colorScheme.onSurfaceVariant
                        }
                        PrismText(
                            text = deltaBadge,
                            style = typography.caption1Emphasized,
                            color = badgeColor,
                        )
                    }
                }
            }

            if (!wish.notes.isNullOrBlank()) {
                PrismText(
                    text = wish.notes!!,
                    style = typography.footnote,
                    color = colorScheme.onSurfaceVariant,
                )
            }

            // 第一层：AI 联网比价
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTonalButton(
                    text = if (isComparing) (compareStatus ?: "AI 正在全网比价…") else "AI 联网比价（值得买 / 京东 / 淘宝 / 拼多多）",
                    glyph = Glyphs.Sparkles,
                    enabled = !isComparing && !screenshotBusy,
                    onClick = onStartAiCompare,
                    size = TonalButtonSize.Bar,
                    useGlass = false,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (isComparing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        PrismText(
                            text = compareStatus ?: "正在搜索多平台近期好价…",
                            style = typography.caption1,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }

                compareError?.let { msg ->
                    PrismText(
                        text = msg,
                        style = typography.caption1,
                        color = colorScheme.destructive,
                    )
                }

                wish.bestSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShape.Md)
                            .background(colorScheme.primary.copy(alpha = 0.08f), AppShape.Md)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrismText(
                                text = "AI 比价结论",
                                style = typography.caption1Emphasized,
                                color = colorScheme.primary,
                            )
                            wish.lastComparedAt?.let { ts ->
                                PrismText(
                                    text = formatDate(ts),
                                    style = typography.caption2,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        PrismText(
                            text = summary,
                            style = typography.footnote,
                            color = colorScheme.onSurface,
                        )
                    }
                }
            }

            // 第二层：截图 AI 记价 + 手动记报价
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrismOutlinedButton(
                    text = if (screenshotBusy) "识图中…" else "截图 AI 记价",
                    enabled = !screenshotBusy && !isComparing,
                    onClick = {
                        scope.launch {
                            screenshotError = null
                            screenshotFeedback = null
                            val bytes = pickImageBytesFromGallery() ?: return@launch
                            screenshotBusy = true
                            onCaptureScreenshotQuote(bytes).fold(
                                onSuccess = { draft ->
                                    screenshotFeedback = "已记录：${draft.platform} ${formatCompactPrice(draft.priceMinor, draft.currency)}"
                                },
                                onFailure = { err ->
                                    screenshotError = err.message ?: "截图报价识别失败"
                                },
                            )
                            screenshotBusy = false
                        }
                    },
                    height = 40.dp,
                    modifier = Modifier.weight(1f),
                )
                PrismOutlinedButton(
                    text = if (showManualQuoteForm) "收起手动记价" else "手动记报价",
                    onClick = { showManualQuoteForm = !showManualQuoteForm },
                    height = 40.dp,
                    modifier = Modifier.weight(1f),
                )
            }

            screenshotFeedback?.let { msg ->
                PrismText(text = msg, style = typography.caption1, color = colorScheme.statusFills.success)
            }
            screenshotError?.let { msg ->
                PrismText(text = msg, style = typography.caption1, color = colorScheme.destructive)
            }

            AnimatedVisibility(visible = showManualQuoteForm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShape.Md)
                        .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Md)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(QUICK_PLATFORMS, key = { it }) { plat ->
                            PrismChip(
                                label = plat,
                                selected = manualPlatform == plat,
                                onClick = { manualPlatform = plat },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismTextField(
                            value = manualPlatform,
                            onValueChange = { manualPlatform = it },
                            label = "平台",
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        PrismTextField(
                            value = manualPriceText,
                            onValueChange = { manualPriceText = it },
                            label = "实付/到手价",
                            placeholder = "如 1599",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismTextField(
                            value = manualShop,
                            onValueChange = { manualShop = it },
                            label = "标题/店铺（选填）",
                            placeholder = "自营/旗舰店",
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        PrismTextField(
                            value = manualNote,
                            onValueChange = { manualNote = it },
                            label = "优惠说明（选填）",
                            placeholder = "国补/百亿补贴",
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    val parsedManual = parseYuanToMinor(manualPriceText)
                    AmberButton(
                        onClick = {
                            val price = parsedManual ?: return@AmberButton
                            if (price <= 0L) return@AmberButton
                            onAddManualQuote(
                                manualPlatform,
                                price,
                                manualShop.trim().ifEmpty { null },
                                manualNote.trim().ifEmpty { null },
                            )
                            manualPriceText = ""
                            manualShop = ""
                            manualNote = ""
                            showManualQuoteForm = false
                        },
                        enabled = parsedManual != null && parsedManual > 0L,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        PrismText("保存该条报价", style = typography.subheadlineEmphasized)
                    }
                }
            }

            // 第三层：一键外部平台比价直达
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PrismText(
                    text = "一键外部平台比价",
                    style = typography.caption1Emphasized,
                    color = colorScheme.onSurfaceVariant,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    wish.productUrl?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { rawUrl ->
                        item(key = "direct_url") {
                            PrismChip(
                                label = "原链接",
                                selected = true,
                                onClick = { runCatching { uriHandler.openUri(rawUrl) } },
                            )
                        }
                    }
                    items(platformLinks, key = { it.platform }) { link ->
                        PrismChip(
                            label = link.platform,
                            selected = false,
                            onClick = { runCatching { uriHandler.openUri(link.url) } },
                        )
                    }
                }
            }

            // 报价列表（按价格升序，标出历史最低）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PrismText(
                    text = "比价记录 (${entry.quotes.size})",
                    style = typography.caption1Emphasized,
                    color = colorScheme.onSurfaceVariant,
                )
                if (entry.quotes.isEmpty()) {
                    PrismText(
                        text = "暂无报价。点上方「AI 联网比价」、传一张结算页截图，或手动记一笔吧。",
                        style = typography.footnote,
                        color = colorScheme.onSurfaceVariant,
                    )
                } else {
                    val sortedQuotes = remember(entry.quotes) {
                        entry.quotes.sortedWith(
                            compareBy<WishPriceQuote> { it.priceMinor }.thenByDescending { it.fetchedAt },
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShape.Md)
                            .background(SurfaceLevel.Block.colorOf(colorScheme), AppShape.Md),
                    ) {
                        sortedQuotes.forEachIndexed { idx, quote ->
                            WishQuoteRow(
                                quote = quote,
                                isLowest = quote.uuid == lowestQuoteUuid,
                                onOpenUrl = quote.sourceUrl?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { url ->
                                    { runCatching { uriHandler.openUri(url) } }
                                },
                                onDelete = { onDeleteQuote(quote.uuid) },
                            )
                            if (idx < sortedQuotes.lastIndex) {
                                PrismDivider(startIndent = 12.dp)
                            }
                        }
                    }
                }
            }

            // 底部主操作区
            PrismTonalButton(
                text = "已拔草 · 转入家当",
                glyph = Glyphs.CheckCircle,
                onClick = {
                    onConvertToItem()
                    onDismissRequest()
                },
                size = TonalButtonSize.Docked,
                useGlass = false,
                tint = colorScheme.statusFills.success.copy(alpha = 0.16f),
                contentColor = colorScheme.statusFills.success,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismOutlinedButton(
                    text = "编辑心愿",
                    onClick = onEditWish,
                    height = 44.dp,
                    modifier = Modifier.weight(1f),
                )
                PrismFilledButton(
                    text = "删除",
                    onClick = { showDeleteConfirm = true },
                    destructive = true,
                    height = 44.dp,
                    modifier = Modifier.weight(0.75f),
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            title = "删除心愿",
            text = "确定删除「${wish.name}」及其比价记录吗？",
            onConfirm = {
                showDeleteConfirm = false
                onDeleteWish()
                onDismissRequest()
            },
            onDismissRequest = { showDeleteConfirm = false },
        )
    }
}

@Composable
private fun WishQuoteRow(
    quote: WishPriceQuote,
    isLowest: Boolean,
    onOpenUrl: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val sourceLabel = when (quote.sourceKind) {
        "ai_search" -> "AI 联网"
        "screenshot" -> "截图识别"
        else -> "手动"
    }
    val metaLine = listOfNotNull(
        quote.title.trim().takeIf { it.isNotEmpty() },
        quote.promoNote,
        sourceLabel,
        formatDate(quote.fetchedAt),
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PrismText(
                    text = quote.platform,
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isLowest) {
                    Box(
                        modifier = Modifier
                            .clip(AppShape.Full)
                            .background(colorScheme.statusFills.success.copy(alpha = 0.16f), AppShape.Full)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        PrismText(
                            text = "历史最低",
                            style = typography.caption2,
                            color = colorScheme.statusFills.success,
                        )
                    }
                }
            }
            PrismText(
                text = metaLine,
                style = typography.caption1,
                color = colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PrismText(
            text = formatCompactPrice(quote.priceMinor, quote.currency),
            style = typography.subheadlineEmphasized,
            color = if (isLowest) colorScheme.statusFills.success else colorScheme.primary,
            maxLines = 1,
        )
        if (onOpenUrl != null) {
            PrismIconButton(
                glyph = Glyphs.Link,
                onClick = onOpenUrl,
                contentDescription = "打开来源链接",
                size = 30.dp,
                glyphSize = 15.dp,
            )
        }
        PrismIconButton(
            glyph = Glyphs.Trash,
            onClick = onDelete,
            contentDescription = "删除报价",
            size = 30.dp,
            glyphSize = 15.dp,
            tint = colorScheme.onSurfaceVariant,
        )
    }
}

internal fun buildTargetDeltaBadge(entry: WishEntry): String? {
    val target = entry.wish.targetPriceMinor?.takeIf { it > 0L } ?: return null
    val best = entry.effectiveBestPriceMinor ?: return null
    val delta = best - target
    return when {
        delta <= 0L -> {
            val saved = -delta
            if (saved > 0L) {
                "已达目标价 · 低于目标 ${formatCompactPrice(saved, entry.wish.currency)}"
            } else {
                "已达目标价"
            }
        }
        else -> "距目标还差 ${formatCompactPrice(delta, entry.wish.currency)}"
    }
}

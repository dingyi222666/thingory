package com.thingory.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.prismui.components.PrismActivityIndicator
import com.prismui.components.PrismAlertDialog
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismDialogAction
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismListHeader
import com.prismui.components.PrismNullStatus
import com.prismui.components.PrismText
import com.prismui.components.PrismTextField
import com.prismui.components.PrismTopBar
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import kotlin.time.Clock

private const val DAY_MS: Long = 86_400_000L

fun categoryColor(index: Int): Color =
    ThingoryColors.CategoryPalette[
        ((index % ThingoryColors.CategoryPalette.size) + ThingoryColors.CategoryPalette.size) %
            ThingoryColors.CategoryPalette.size,
    ]

fun categoryContainerColor(index: Int): Color =
    ThingoryColors.CategoryContainerPalette[
        ((index % ThingoryColors.CategoryContainerPalette.size) + ThingoryColors.CategoryContainerPalette.size) %
            ThingoryColors.CategoryContainerPalette.size,
    ]

fun semanticCategoryGlyph(categoryName: String?): Glyph {
    val label = categoryName?.trim()?.lowercase().orEmpty()
    return when {
        label.contains("手机") || label.contains("iphone") || label.contains("phone") -> Glyphs.Smartphone
        label.contains("平板") || label.contains("ipad") || label.contains("tablet") -> Glyphs.Tablet
        label.contains("游戏") || label.contains("手柄") || label.contains("掌机") ||
            label.contains("switch") || label.contains("ps5") || label.contains("xbox") -> Glyphs.Gamepad
        label.contains("显示器") || label.contains("屏幕") || label.contains("monitor") -> Glyphs.Monitor
        label.contains("电脑") || label.contains("笔记本") || label.contains("macbook") ||
            label.contains("laptop") || label.contains("台式") -> Glyphs.Laptop
        label.contains("音频") || label.contains("耳机") || label.contains("音箱") ||
            label.contains("音响") || label.contains("耳塞") || label.contains("麦克风") -> Glyphs.Headphones
        label.contains("外设") || label.contains("键盘") || label.contains("鼠标") ||
            label.contains("键鼠") || label.contains("扩展坞") -> Glyphs.Keyboard
        label.contains("穿戴") || label.contains("手表") || label.contains("手环") ||
            label.contains("watch") -> Glyphs.Watch
        label.contains("影像") || label.contains("相机") || label.contains("摄影") ||
            label.contains("镜头") || label.contains("单反") || label.contains("微单") -> Glyphs.Camera
        label.contains("数码") || label.contains("电子") || label.contains("充电") ||
            label.contains("存储") || label.contains("硬盘") || label.contains("路由") -> Glyphs.Cube
        label.contains("家电") || label.contains("电器") || label.contains("厨电") ||
            label.contains("厨房") || label.contains("咖啡机") || label.contains("吹风机") ||
            label.contains("吸尘") || label.contains("扫地") -> Glyphs.Appliance
        label.contains("家居") || label.contains("家具") || label.contains("生活") ||
            label.contains("日用") || label.contains("灯") || label.contains("收纳") -> Glyphs.Sparkles
        label.contains("箱包") || label.contains("背包") || label.contains("行李箱") ||
            label.contains("旅行箱") || label.contains("钱包") || label.contains("卡包") ||
            label.contains("包") -> Glyphs.Bag
        label.contains("服饰") || label.contains("服装") || label.contains("鞋") ||
            label.contains("衣") || label.contains("裤") || label.contains("配饰") ||
            label.contains("穿搭") -> Glyphs.Tag
        label.contains("个护") || label.contains("美妆") || label.contains("护肤") ||
            label.contains("香") || label.contains("洗护") || label.contains("健康") -> Glyphs.Heart
        label.contains("户外") || label.contains("运动") || label.contains("出行") ||
            label.contains("露营") || label.contains("骑行") || label.contains("健身") -> Glyphs.Cloud
        label.contains("文具") || label.contains("书") || label.contains("乐器") ||
            label.contains("艺术") || label.contains("手账") || label.contains("潮玩") ||
            label.contains("模型") -> Glyphs.Palette
        else -> Glyphs.Archive
    }
}

@Composable
fun ThingoryLargeTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    PrismTopBar(
        title = title,
        subtitle = subtitle,
        largeTitle = true,
        actions = actions,
        modifier = modifier,
    )
}

@Composable
fun ThingoryTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    PrismTopBar(
        title = title,
        subtitle = subtitle,
        onBack = onBack,
        largeTitle = false,
        actions = actions,
        modifier = modifier,
    )
}

@Composable
fun PriceText(
    priceMinor: Long?,
    currency: String?,
    modifier: Modifier = Modifier,
    style: TextStyle = PrismTheme.typography.subheadlineEmphasized,
    color: Color = PrismTheme.colorScheme.primary,
) {
    PrismText(
        text = formatPriceText(priceMinor, currency),
        style = style,
        color = color,
        modifier = modifier,
    )
}

@Composable
private fun SelectionCheckIndicator(
    selected: Boolean,
    onCover: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val bgColor by animateColorAsState(
        targetValue = when {
            selected -> colorScheme.primary
            onCover -> Color.Black.copy(alpha = 0.42f)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 150, easing = PrismMotion.EaseOut),
        label = "selectionBadgeBg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            onCover && selected -> Color.White.copy(alpha = 0.92f)
            onCover -> Color.White.copy(alpha = 0.88f)
            selected -> colorScheme.primary
            else -> colorScheme.outline
        },
        animationSpec = tween(durationMillis = 150, easing = PrismMotion.EaseOut),
        label = "selectionBadgeBorder",
    )

    Box(
        modifier = modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .border(width = 1.5.dp, color = borderColor, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            GlyphIcon(
                glyph = Glyphs.Check,
                size = 13.dp,
                color = colorScheme.onPrimary,
            )
        }
    }
}

@Composable
fun ItemCard(
    name: String,
    priceMinor: Long?,
    currency: String?,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    imageLoader: ImageLoader? = null,
    categoryColor: Color? = null,
    categoryName: String? = null,
    dailyCostText: String? = null,
    isSold: Boolean = false,
    onClick: () -> Unit = {},
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val accentColor = categoryColor ?: colorScheme.primary

    PrismCard(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = AppShape.Lg,
        level = SurfaceLevel.Card,
        border = if (selected) BorderStroke(2.dp, colorScheme.primary) else null,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            val hasCoverImage = imageUrl != null && imageLoader != null
            val coverTint = when {
                categoryColor != null -> categoryColor.copy(alpha = if (colorScheme.isDark) 0.16f else 0.10f)
                else -> SurfaceLevel.Block.colorOf(colorScheme)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.33f)
                    .background(coverTint),
                contentAlignment = Alignment.Center,
            ) {
                if (hasCoverImage) {
                    AsyncImage(
                        model = imageUrl,
                        imageLoader = imageLoader,
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (categoryName != null || isSold || selectionMode) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(40.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.28f),
                                            Color.Transparent,
                                        ),
                                    ),
                                ),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(AppShape.Md)
                            .background(
                                accentColor.copy(alpha = if (colorScheme.isDark) 0.22f else 0.14f),
                                AppShape.Md,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        GlyphIcon(
                            glyph = semanticCategoryGlyph(categoryName),
                            size = 24.dp,
                            color = accentColor,
                            fill = 0.2f,
                        )
                    }
                }

                if (categoryName != null) {
                    val badgeBg = if (hasCoverImage) {
                        Color.Black.copy(alpha = 0.54f)
                    } else {
                        colorScheme.surface.copy(alpha = if (colorScheme.isDark) 0.74f else 0.86f)
                    }
                    val badgeTextColor = if (hasCoverImage) Color.White else colorScheme.onSurface
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .widthIn(max = 108.dp)
                            .clip(AppShape.Full)
                            .background(badgeBg, AppShape.Full)
                            .let { mod ->
                                if (hasCoverImage) {
                                    mod.border(0.5.dp, Color.White.copy(alpha = 0.22f), AppShape.Full)
                                } else {
                                    mod
                                }
                            }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(color = accentColor, shape = CircleShape),
                        )
                        PrismText(
                            text = categoryName,
                            style = typography.caption2.copy(fontWeight = FontWeight.Medium),
                            color = badgeTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (isSold) {
                    val soldBg = if (hasCoverImage) {
                        Color.Black.copy(alpha = 0.62f)
                    } else {
                        colorScheme.inverseSurface.copy(alpha = 0.78f)
                    }
                    val soldTextColor = if (hasCoverImage) Color.White else colorScheme.onInverseSurface
                    Box(
                        modifier = Modifier
                            .align(if (selectionMode) Alignment.BottomEnd else Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(AppShape.Full)
                            .background(soldBg, AppShape.Full)
                            .let { mod ->
                                if (hasCoverImage) {
                                    mod.border(0.5.dp, Color.White.copy(alpha = 0.22f), AppShape.Full)
                                } else {
                                    mod
                                }
                            }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PrismText(
                            text = "已出手",
                            style = typography.caption2.copy(fontWeight = FontWeight.Medium),
                            color = soldTextColor,
                            maxLines = 1,
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = selectionMode,
                    enter = fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.8f),
                    exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.8f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                ) {
                    SelectionCheckIndicator(
                        selected = selected,
                        onCover = true,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                PrismText(
                    text = name,
                    style = typography.subheadlineEmphasized,
                    color = if (isSold) colorScheme.onSurfaceVariant else colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val priceColor = when {
                    priceMinor == null || priceMinor == 0L -> colorScheme.onSurfaceVariant
                    priceMinor < 0L -> colorScheme.success
                    isSold -> colorScheme.onSurfaceVariant
                    else -> colorScheme.primary
                }
                PrismText(
                    text = formatCompactPrice(priceMinor, currency),
                    style = typography.footnoteEmphasized,
                    color = priceColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun ItemLedgerListRow(
    name: String,
    priceText: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    dailyCostText: String? = null,
    imageUrl: String? = null,
    imageLoader: ImageLoader? = null,
    categoryColor: Color? = null,
    isSold: Boolean = false,
    onClick: () -> Unit = {},
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    categoryName: String? = null,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val accentColor = categoryColor ?: colorScheme.primary
    val selectedBackground = if (selected) {
        colorScheme.primaryContainer.copy(alpha = 0.35f)
            .compositeOver(SurfaceLevel.Card.colorOf(colorScheme))
    } else {
        null
    }

    PrismCard(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = AppShape.Lg,
        level = SurfaceLevel.Card,
        backgroundColor = selectedBackground,
        border = if (selected) BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.45f)) else null,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 68.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(
                visible = selectionMode,
                enter = fadeIn(tween(150)) + expandHorizontally(tween(180)),
                exit = fadeOut(tween(120)) + shrinkHorizontally(tween(150)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SelectionCheckIndicator(
                        selected = selected,
                        onCover = false,
                    )
                    Spacer(Modifier.width(10.dp))
                }
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(AppShape.Md)
                    .background(
                        if (categoryColor != null) {
                            categoryColor.copy(alpha = if (colorScheme.isDark) 0.18f else 0.12f)
                        } else {
                            SurfaceLevel.Block.colorOf(colorScheme)
                        },
                        AppShape.Md,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (imageUrl != null && imageLoader != null) {
                    AsyncImage(
                        model = imageUrl,
                        imageLoader = imageLoader,
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    GlyphIcon(
                        glyph = semanticCategoryGlyph(categoryName),
                        size = 20.dp,
                        color = accentColor,
                        fill = 0.2f,
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PrismText(
                        text = name,
                        style = typography.subheadlineEmphasized,
                        color = if (isSold) colorScheme.onSurfaceVariant else colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isSold) {
                        Box(
                            modifier = Modifier
                                .clip(AppShape.Full)
                                .background(colorScheme.surfaceContainerHighest, AppShape.Full)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            PrismText(
                                text = "已出手",
                                style = typography.caption2.copy(fontWeight = FontWeight.Medium),
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (subtitle.isNotBlank()) {
                    PrismText(
                        text = subtitle,
                        style = typography.caption1,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            val priceColor = when {
                priceText == "—" -> colorScheme.onSurfaceVariant
                priceText.startsWith("-") -> colorScheme.success
                isSold -> colorScheme.onSurfaceVariant
                else -> colorScheme.primary
            }
            PrismText(
                text = priceText,
                style = typography.subheadlineEmphasized,
                color = priceColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun DateQuickPickerRow(
    selectedEpochMs: Long?,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    allowClear: Boolean = false,
) {
    val todayStartMs = remember {
        Clock.System.now().toEpochMilliseconds().floorDiv(DAY_MS) * DAY_MS
    }
    val yesterdayStartMs = todayStartMs - DAY_MS
    val weekAgoStartMs = todayStartMs - 7L * DAY_MS

    val todayText = remember(todayStartMs) { formatDate(todayStartMs) }
    val yesterdayText = remember(yesterdayStartMs) { formatDate(yesterdayStartMs) }
    val weekAgoText = remember(weekAgoStartMs) { formatDate(weekAgoStartMs) }

    val selectedDateText = selectedEpochMs?.let(::formatDate)
    val isPreset = selectedDateText == todayText ||
        selectedDateText == yesterdayText ||
        selectedDateText == weekAgoText

    var customExpanded by remember { mutableStateOf(false) }
    var customInput by remember(selectedEpochMs) { mutableStateOf(selectedDateText ?: "") }
    var customError by remember { mutableStateOf<String?>(null) }

    fun applyCustomDate() {
        val parsed = parseDateToEpochMs(customInput)
        if (parsed != null) {
            onSelect(parsed)
            customExpanded = false
            customError = null
        } else {
            customError = "日期格式应为 YYYY-MM-DD"
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrismChip(
                label = selectedDateText ?: "未设置",
                glyph = Glyphs.Calendar,
                selected = selectedEpochMs != null && !isPreset && !customExpanded,
                onClick = {
                    customExpanded = !customExpanded
                    if (customExpanded && customInput.isBlank()) {
                        customInput = selectedDateText ?: todayText
                    }
                    customError = null
                },
                onDismiss = if (allowClear && selectedEpochMs != null) {
                    {
                        onSelect(null)
                        customExpanded = false
                        customError = null
                    }
                } else {
                    null
                },
            )
            PrismChip(
                label = "今天",
                selected = selectedDateText == todayText,
                onClick = {
                    onSelect(todayStartMs)
                    customExpanded = false
                    customError = null
                },
            )
            PrismChip(
                label = "昨天",
                selected = selectedDateText == yesterdayText,
                onClick = {
                    onSelect(yesterdayStartMs)
                    customExpanded = false
                    customError = null
                },
            )
            PrismChip(
                label = "7天前",
                selected = selectedDateText == weekAgoText,
                onClick = {
                    onSelect(weekAgoStartMs)
                    customExpanded = false
                    customError = null
                },
            )
            PrismChip(
                label = "自定义",
                selected = customExpanded,
                onClick = {
                    customExpanded = !customExpanded
                    if (customExpanded && customInput.isBlank()) {
                        customInput = selectedDateText ?: todayText
                    }
                    customError = null
                },
            )
        }

        if (customExpanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                PrismTextField(
                    value = customInput,
                    onValueChange = {
                        customInput = it
                        customError = null
                    },
                    placeholder = "YYYY-MM-DD",
                    errorText = customError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { applyCustomDate() }),
                    modifier = Modifier.weight(1f),
                )
                PrismFilledButton(
                    text = "应用",
                    height = 48.dp,
                    onClick = { applyCustomDate() },
                )
            }
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    glyph: Glyph = Glyphs.Archive,
    description: String? = null,
    ctaLabel: String? = null,
    onCta: (() -> Unit)? = null,
) {
    PrismNullStatus(
        title = title,
        subtitle = description,
        glyph = glyph,
        actionLabel = ctaLabel,
        onAction = onCta,
        modifier = modifier,
    )
}

@Composable
fun CategoryFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
) {
    PrismChip(
        label = label,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
fun LoadingBlock(
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PrismActivityIndicator(
            size = 26.dp,
            color = PrismTheme.colorScheme.primary,
        )
        if (label != null) {
            PrismText(
                text = label,
                style = PrismTheme.typography.subheadline,
                color = PrismTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    confirmLabel: String = "删除",
    dismissLabel: String = "取消",
) {
    PrismAlertDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        message = text,
        actions = listOf(
            PrismDialogAction(label = dismissLabel, onClick = onDismissRequest),
            PrismDialogAction(label = confirmLabel, onClick = onConfirm, destructive = true),
        ),
    )
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    PrismListHeader(
        title = title,
        modifier = modifier.padding(top = 12.dp),
    )
}

@Composable
fun AmberButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = AppShape.Full,
    content: @Composable RowScope.() -> Unit,
) {
    PrismFilledButton(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        height = 48.dp,
        modifier = modifier,
        content = content,
    )
}

@Composable
fun PaperCard(
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    PrismCard(
        onClick = onClick,
        shape = AppShape.ListGroup,
        backgroundColor = containerColor,
        modifier = modifier,
    ) {
        content()
    }
}

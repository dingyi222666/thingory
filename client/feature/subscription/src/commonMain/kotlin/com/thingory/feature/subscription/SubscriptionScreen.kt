package com.thingory.feature.subscription

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.components.PressLook
import com.prismui.components.PressSurface
import com.prismui.components.PrismCard
import com.prismui.components.PrismChip
import com.prismui.components.PrismDivider
import com.prismui.components.PrismText
import com.prismui.icons.Glyphs
import com.prismui.theme.AppCorner
import com.prismui.theme.AppShape
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.EmptyState
import com.thingory.core.designsystem.EntityThumbnail
import com.thingory.core.designsystem.LoadingBlock
import com.thingory.core.designsystem.formatCompactPrice
import com.thingory.core.designsystem.formatDate
import com.thingory.shared.domain.Subscription

private const val MS_PER_DAY: Long = 86_400_000L

@Composable
fun SubscriptionContent(
    state: SubscriptionUiState,
    onAddClicked: () -> Unit,
    onItemClicked: (Subscription) -> Unit,
    modifier: Modifier = Modifier,
    bottomClearance: Dp = 24.dp,
    topClearance: Dp = 0.dp,
    onStatsClicked: (() -> Unit)? = null,
    onAiScanClicked: (() -> Unit)? = null,
) {
    when {
        state.loading -> LoadingBlock(
            modifier = modifier.padding(top = topClearance),
            label = "正在载入订阅…",
        )

        state.subscriptions.isEmpty() -> EmptyState(
            glyph = Glyphs.Calendar,
            title = "还没有订阅",
            description = "会员、云存储等周期扣费，记清月均与年化支出",
            ctaLabel = "添加订阅",
            onCta = onAddClicked,
            modifier = modifier.padding(top = topClearance),
        )

        else -> {
            val cardBg = SurfaceLevel.Card.colorOf(PrismTheme.colorScheme)
            val totalCount = state.subscriptions.size

            LazyColumn(
                modifier = modifier,
                contentPadding = PaddingValues(top = topClearance + 4.dp, bottom = bottomClearance),
            ) {
                item(key = "summary") {
                    SubscriptionLedgerHeaderCard(
                        state = state,
                        onStatsClicked = onStatsClicked,
                    )
                    if (onAiScanClicked != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PrismChip(
                                label = "AI 识图导入账单/列表",
                                selected = true,
                                onClick = onAiScanClicked,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                itemsIndexed(
                    items = state.subscriptions,
                    key = { _, sub -> sub.uuid },
                ) { index, sub ->
                    val rowShape = when {
                        totalCount == 1 -> AppShape.ListGroup
                        index == 0 -> AppShape.vertical(top = AppCorner.ListGroup, bottom = AppCorner.None)
                        index == totalCount - 1 -> AppShape.vertical(top = AppCorner.None, bottom = AppCorner.ListGroup)
                        else -> AppShape.None
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(cardBg, rowShape),
                    ) {
                        SubscriptionLedgerRow(
                            sub = sub,
                            onClick = { onItemClicked(sub) },
                        )
                        if (index < totalCount - 1) {
                            PrismDivider(startIndent = 16.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionLedgerHeaderCard(
    state: SubscriptionUiState,
    onStatsClicked: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val primaryMonthly = state.monthlyTotals.firstOrNull()
    val secondaryMonthly = state.monthlyTotals.drop(1)
    val primaryAnnual = state.annualTotals.firstOrNull()
    val secondaryAnnual = state.annualTotals.drop(1)

    PrismCard(
        shape = AppShape.ListGroup,
        level = SurfaceLevel.Card,
        onClick = onStatsClicked,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PrismText(
                    text = "月均支出",
                    style = typography.caption1Emphasized,
                    color = colorScheme.onSurfaceVariant,
                )
                if (primaryMonthly == null) {
                    PrismText(
                        text = "—",
                        style = typography.title2Emphasized,
                        color = colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PrismText(
                            text = formatCompactPrice(primaryMonthly.second, primaryMonthly.first),
                            style = typography.title2Emphasized,
                            color = colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (secondaryMonthly.isNotEmpty()) {
                            PrismText(
                                text = secondaryMonthly.joinToString(" ") { (cur, minor) ->
                                    "+${formatCompactPrice(minor, cur)}"
                                },
                                style = typography.caption1,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PrismText(
                    text = "年化预估",
                    style = typography.caption1Emphasized,
                    color = colorScheme.onSurfaceVariant,
                )
                if (primaryAnnual == null) {
                    PrismText(
                        text = "—",
                        style = typography.title3Emphasized,
                        color = colorScheme.onSurfaceVariant,
                    )
                } else {
                    PrismText(
                        text = formatCompactPrice(primaryAnnual.second, primaryAnnual.first),
                        style = typography.title3Emphasized,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (secondaryAnnual.isNotEmpty()) {
                        PrismText(
                            text = secondaryAnnual.joinToString(" ") { (cur, minor) ->
                                "+${formatCompactPrice(minor, cur)}"
                            },
                            style = typography.caption2,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionLedgerRow(
    sub: Subscription,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    val now = SubscriptionViewModel.nowMs()
    val chargeSummary = sub.nextChargeAt?.let { next ->
        val daysLeft = ((next - now) / MS_PER_DAY).toInt()
        val relative = when {
            daysLeft < 0 -> "已过期"
            daysLeft == 0 -> "今天扣费"
            else -> "${daysLeft}天后"
        }
        "${formatDate(next)} · $relative"
    } ?: "未设扣费日"

    val cycle = subscriptionCycleLabel(sub.cycleMonths)
    val notesPreview = sub.notes?.trim()?.takeIf { it.isNotEmpty() }
    val subtitleText = listOfNotNull(cycle, chargeSummary, notesPreview).joinToString(" · ")

    val monthlyHint = if (sub.cycleMonths > 1) {
        "月均 ${formatCompactPrice(sub.priceMinor / sub.cycleMonths.coerceAtLeast(1), sub.currency)}"
    } else {
        "每月"
    }

    PressSurface(
        onClick = onClick,
        look = PressLook.Ink,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!sub.iconImageUri.isNullOrBlank()) {
                EntityThumbnail(
                    imageUri = sub.iconImageUri,
                    fallbackLabel = sub.name,
                    size = 40.dp,
                    cornerRadius = 11.dp,
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                PrismText(
                    text = sub.name,
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                PrismText(
                    text = subtitleText,
                    style = typography.caption1,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PrismText(
                    text = formatCompactPrice(sub.priceMinor, sub.currency),
                    style = typography.subheadlineEmphasized,
                    color = colorScheme.primary,
                    maxLines = 1,
                )
                PrismText(
                    text = monthlyHint,
                    style = typography.caption2,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

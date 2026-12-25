package com.thingory.feature.wishlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismCard
import com.prismui.components.PrismFilledButton
import com.prismui.components.PrismScaffold
import com.prismui.components.PrismText
import com.prismui.icons.GlyphBadge
import com.prismui.icons.Glyphs
import com.prismui.theme.AppShape
import com.prismui.theme.GlyphTone
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import com.thingory.core.designsystem.EmptyState
import com.thingory.core.designsystem.LocalDockBottomPadding
import com.thingory.core.designsystem.PriceText
import com.thingory.core.designsystem.ThingoryLargeTopBar
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

data class WishItem(
    val id: String = newWishId(),
    val name: String,
    val targetPrice: Long?,
    val currency: String,
)

@Composable
fun WishlistScreen(
    wishes: List<WishItem>,
    onAddWish: (WishItem) -> Unit,
    onUpdateWish: (WishItem) -> Unit,
    onDeleteWish: (WishItem) -> Unit,
    onConvertToItem: (WishItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dockBottomPadding = LocalDockBottomPadding.current
    var showAddSheet by remember { mutableStateOf(false) }
    var editingWish by remember { mutableStateOf<WishItem?>(null) }

    PrismScaffold(
        modifier = modifier,
        topBar = {
            ThingoryLargeTopBar(title = "心愿")
        },
        floatingAction = {
            PrismFilledButton(
                text = "加心愿",
                glyph = Glyphs.Add,
                onClick = { showAddSheet = true },
                height = 46.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = dockBottomPadding + 14.dp),
            )
        },
    ) { scaffoldPadding ->
        if (wishes.isEmpty()) {
            EmptyState(
                glyph = Glyphs.Heart,
                title = "还没有心愿",
                ctaLabel = "加心愿",
                onCta = { showAddSheet = true },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = scaffoldPadding.calculateTopPadding(),
                        bottom = dockBottomPadding + 78.dp,
                    ),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = scaffoldPadding.calculateTopPadding() + 4.dp,
                    bottom = dockBottomPadding + 78.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(wishes, key = { it.id }) { wish ->
                    WishRow(
                        wish = wish,
                        onClick = { editingWish = wish },
                    )
                }
            }
        }
    }

    if (showAddSheet) {
        WishFormSheet(
            initial = null,
            onDismissRequest = { showAddSheet = false },
            onSave = onAddWish,
        )
    }

    val target = editingWish
    if (target != null) {
        WishFormSheet(
            initial = target,
            onDismissRequest = { editingWish = null },
            onSave = onUpdateWish,
            onDelete = onDeleteWish,
            onConvertToItem = onConvertToItem,
        )
    }
}

@Composable
private fun WishRow(
    wish: WishItem,
    onClick: () -> Unit,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography

    PrismCard(
        onClick = onClick,
        shape = AppShape.ListGroup,
        level = SurfaceLevel.Card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            GlyphBadge(
                glyph = Glyphs.Heart,
                tone = GlyphTone.Data,
                size = 38.dp,
                glyphSize = 19.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                PrismText(
                    text = wish.name,
                    style = typography.headline,
                    color = colorScheme.onSurface,
                )
            }
            val hasTargetPrice = wish.targetPrice != null && wish.targetPrice > 0L
            PriceText(
                priceMinor = wish.targetPrice,
                currency = wish.currency,
                style = typography.headline,
                color = if (hasTargetPrice) colorScheme.primary else colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalUuidApi::class)
internal fun newWishId(): String = Uuid.random().toString()

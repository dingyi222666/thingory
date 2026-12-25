package com.prismui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class ListInsets(
    val margin: Dp,
    val leading: Dp,
) {
    val trailing: Dp get() = margin

    fun page(top: Dp = 0.dp, bottom: Dp = 0.dp): PaddingValues =
        PaddingValues(start = margin, top = top, end = margin, bottom = bottom)

    companion object {
        val Compact = ListInsets(margin = 16.dp, leading = 16.dp)
        val Regular = ListInsets(margin = 20.dp, leading = 16.dp)
        val Wide = ListInsets(margin = 20.dp, leading = 20.dp)

        fun forWidth(width: Dp): ListInsets = when {
            width > 402.dp -> Wide
            width >= 400.dp -> Regular
            else -> Compact
        }
    }
}

object PrismMetrics {
    val InfoSectionSpacing: Dp = 16.dp
    val InfoSectionContentGap: Dp = 8.dp
    val FigureCardPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    val ListHeaderGap: Dp = 6.dp
    val ListSectionGap: Dp = 35.dp
    val ListRowMinHeight: Dp = 44.dp
    val ListRowVerticalPadding: Dp = 15.5.dp
    val ListTwoLineRowVerticalPadding: Dp = 10.dp
    val ListLeadingSlotWidth: Dp = 24.dp
    val ListBadgeSize: Dp = 30.dp
    val ListBadgeGlyphSize: Dp = 20.dp
    val ListBadgeTitleGap: Dp = 12.dp
    val InfoHeaderGlyphGap: Dp = 12.dp
    val ListLeadingTitleGap: Dp = 16.dp
    val ViewSwitcherHeight: Dp = 44.dp
    val FootnoteGlyphSize: Dp = 14.dp
    val PageToolbarHeight: Dp = 56.dp
    val FloatingBarHeight: Dp = 62.dp
    val SheetToolbarHeight: Dp = 48.dp
    val SheetAppBarHeight: Dp = 68.dp
    val AppBarContentGap: Dp = 12.dp
    val BannerBarClearance: Dp = 52.dp
}

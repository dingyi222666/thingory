package com.prismui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class AppTextStyle(
    val sizeSp: Float,
    val lineHeightSp: Float,
    val weight: FontWeight = FontWeight.Normal,
    val emphasizedWeight: FontWeight = FontWeight.SemiBold,
) {
    Display(40f, 44f, emphasizedWeight = FontWeight.Bold),
    LargeTitle(34f, 41f, emphasizedWeight = FontWeight.Bold),
    Title1(28f, 34f, emphasizedWeight = FontWeight.Bold),
    PageTitle(24f, 30f, weight = FontWeight.SemiBold, emphasizedWeight = FontWeight.Bold),
    Title2(22f, 28f, emphasizedWeight = FontWeight.Bold),
    Title3(20f, 25f),
    Headline(17f, 22f, weight = FontWeight.SemiBold),
    Body(17f, 22f),
    Callout(16f, 21f),
    Subheadline(15f, 20f),
    Footnote(13f, 18f),
    Caption1(12f, 16f),
    Caption2(11f, 13f);

    fun toTextStyle(
        fontFamily: FontFamily = FontFamily.SansSerif,
        emphasized: Boolean = false,
    ): TextStyle = TextStyle(
        fontFamily = fontFamily,
        fontSize = sizeSp.sp,
        lineHeight = lineHeightSp.sp,
        fontWeight = if (emphasized) emphasizedWeight else weight,
        letterSpacing = 0.sp,
    )
}

@Immutable
data class PrismTypography(
    val displayFontFamily: FontFamily = FontFamily.SansSerif,
    val bodyFontFamily: FontFamily = FontFamily.SansSerif,
    val display: TextStyle = AppTextStyle.Display.toTextStyle(displayFontFamily),
    val displayEmphasized: TextStyle = AppTextStyle.Display.toTextStyle(displayFontFamily, emphasized = true),
    val largeTitle: TextStyle = AppTextStyle.LargeTitle.toTextStyle(displayFontFamily),
    val largeTitleEmphasized: TextStyle = AppTextStyle.LargeTitle.toTextStyle(displayFontFamily, emphasized = true),
    val title1: TextStyle = AppTextStyle.Title1.toTextStyle(displayFontFamily),
    val title1Emphasized: TextStyle = AppTextStyle.Title1.toTextStyle(displayFontFamily, emphasized = true),
    val pageTitle: TextStyle = AppTextStyle.PageTitle.toTextStyle(displayFontFamily),
    val title2: TextStyle = AppTextStyle.Title2.toTextStyle(displayFontFamily),
    val title2Emphasized: TextStyle = AppTextStyle.Title2.toTextStyle(displayFontFamily, emphasized = true),
    val title3: TextStyle = AppTextStyle.Title3.toTextStyle(displayFontFamily),
    val title3Emphasized: TextStyle = AppTextStyle.Title3.toTextStyle(displayFontFamily, emphasized = true),
    val headline: TextStyle = AppTextStyle.Headline.toTextStyle(bodyFontFamily),
    val body: TextStyle = AppTextStyle.Body.toTextStyle(bodyFontFamily),
    val bodyEmphasized: TextStyle = AppTextStyle.Body.toTextStyle(bodyFontFamily, emphasized = true),
    val callout: TextStyle = AppTextStyle.Callout.toTextStyle(bodyFontFamily),
    val calloutEmphasized: TextStyle = AppTextStyle.Callout.toTextStyle(bodyFontFamily, emphasized = true),
    val subheadline: TextStyle = AppTextStyle.Subheadline.toTextStyle(bodyFontFamily),
    val subheadlineEmphasized: TextStyle = AppTextStyle.Subheadline.toTextStyle(bodyFontFamily, emphasized = true),
    val footnote: TextStyle = AppTextStyle.Footnote.toTextStyle(bodyFontFamily),
    val footnoteEmphasized: TextStyle = AppTextStyle.Footnote.toTextStyle(bodyFontFamily, emphasized = true),
    val caption1: TextStyle = AppTextStyle.Caption1.toTextStyle(bodyFontFamily),
    val caption1Emphasized: TextStyle = AppTextStyle.Caption1.toTextStyle(bodyFontFamily, emphasized = true),
    val caption2: TextStyle = AppTextStyle.Caption2.toTextStyle(bodyFontFamily),
    val caption2Emphasized: TextStyle = AppTextStyle.Caption2.toTextStyle(bodyFontFamily, emphasized = true),
) {
    fun of(style: AppTextStyle, emphasized: Boolean = false): TextStyle {
        val family = if (style.sizeSp < AppTextStyle.Title3.sizeSp) bodyFontFamily else displayFontFamily
        return style.toTextStyle(family, emphasized)
    }

    fun custom(sizeSp: Float, lineHeightSp: Float, weight: FontWeight = FontWeight.Normal): TextStyle {
        val family = if (sizeSp < AppTextStyle.Title3.sizeSp) bodyFontFamily else displayFontFamily
        return TextStyle(
            fontFamily = family,
            fontSize = sizeSp.sp,
            lineHeight = lineHeightSp.sp,
            fontWeight = weight,
            letterSpacing = 0.sp,
        )
    }
}

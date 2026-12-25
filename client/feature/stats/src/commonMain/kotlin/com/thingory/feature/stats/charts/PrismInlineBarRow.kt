package com.thingory.feature.stats.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.prismui.components.PrismText
import com.prismui.theme.PrismMotion
import com.prismui.theme.PrismTheme
import com.prismui.theme.SurfaceLevel
import kotlinx.coroutines.delay

/**
 * 紧凑行内微缩比例条（渠道分布 & 订阅压力共用）。
 *
 * 上行：左标题 + 右金额与可选百分比；
 * 下行：`6.dp` 高胶囊圆角条，`SurfaceLevel.Block` 底轨 + 主色填充条（纯 Canvas 渲染）。
 */
@Composable
fun PrismInlineBarRow(
    title: String,
    valueText: String,
    progress: Float,
    modifier: Modifier = Modifier,
    trailingMeta: String? = null,
    barColor: Color = PrismTheme.colorScheme.primary,
    trackColor: Color = SurfaceLevel.Block.colorOf(PrismTheme.colorScheme),
    barHeight: Dp = 6.dp,
    animationKey: Any = Unit,
    staggerIndex: Int = 0,
) {
    val colorScheme = PrismTheme.colorScheme
    val typography = PrismTheme.typography
    val clampedTarget = progress.coerceIn(0f, 1f)
    val animatedProgress = remember { Animatable(0f) }
    var hasAnimatedEntry by remember(animationKey) { mutableStateOf(false) }

    LaunchedEffect(animationKey, clampedTarget) {
        if (!hasAnimatedEntry) {
            hasAnimatedEntry = true
            animatedProgress.snapTo(0f)
            if (staggerIndex > 0) {
                delay(staggerIndex * 40L)
            }
            animatedProgress.animateTo(
                targetValue = clampedTarget,
                animationSpec = tween(
                    durationMillis = 520,
                    easing = PrismMotion.EmphasizedDecelerate,
                ),
            )
        } else {
            animatedProgress.animateTo(
                targetValue = clampedTarget,
                animationSpec = PrismMotion.responsiveSpring(),
            )
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrismText(
                text = title,
                style = typography.subheadlineEmphasized,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            PrismText(
                text = valueText,
                style = typography.subheadlineEmphasized,
                color = colorScheme.onSurface,
                maxLines = 1,
            )
            if (!trailingMeta.isNullOrBlank()) {
                Spacer(Modifier.width(6.dp))
                PrismText(
                    text = trailingMeta,
                    style = typography.footnote,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight),
        ) {
            val radius = size.height / 2f
            drawRoundRect(
                color = trackColor,
                size = size,
                cornerRadius = CornerRadius(radius, radius),
            )
            val fillWidth = (size.width * animatedProgress.value).coerceIn(0f, size.width)
            if (fillWidth > 0f) {
                val effectiveWidth = fillWidth.coerceAtLeast(size.height.coerceAtMost(size.width))
                drawRoundRect(
                    color = barColor,
                    size = Size(effectiveWidth, size.height),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }
        }
    }
}

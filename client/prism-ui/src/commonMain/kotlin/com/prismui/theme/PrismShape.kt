package com.prismui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.min

object AppCorner {
    val None: Dp = 0.dp
    val Xs: Dp = 4.dp
    val Sm: Dp = 8.dp
    val Md: Dp = 16.dp
    val Lg: Dp = 20.dp
    val Xl: Dp = 24.dp
    val Xxl: Dp = 28.dp
    val ListGroup: Dp = 26.dp
    val Alert: Dp = 34.dp
    val Full: Dp = 1000.dp

    fun fit(shortestSide: Dp): Dp {
        val limit = shortestSide / 3f
        return when {
            limit >= Xxl -> Xxl
            limit >= Xl -> Xl
            limit >= Lg -> Lg
            limit >= Md -> Md
            limit >= Sm -> Sm
            limit >= Xs -> Xs
            else -> None
        }
    }
}

/**
 * Continuous iOS-style rounded superellipse (squircle) matching Prism UI's
 * RoundedSuperellipseBorder corner smoothness.
 */
@Immutable
data class SuperellipseShape(
    val topStart: Dp,
    val topEnd: Dp,
    val bottomEnd: Dp,
    val bottomStart: Dp,
    val smoothing: Float = 0.6f,
) : Shape {
    constructor(all: Dp, smoothing: Float = 0.6f) : this(all, all, all, all, smoothing)

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        if (size.width <= 0f || size.height <= 0f) {
            return Outline.Rectangle(Rect.Zero)
        }
        val tl = with(density) { (if (layoutDirection == LayoutDirection.Ltr) topStart else topEnd).toPx() }
        val tr = with(density) { (if (layoutDirection == LayoutDirection.Ltr) topEnd else topStart).toPx() }
        val br = with(density) { (if (layoutDirection == LayoutDirection.Ltr) bottomEnd else bottomStart).toPx() }
        val bl = with(density) { (if (layoutDirection == LayoutDirection.Ltr) bottomStart else bottomEnd).toPx() }

        val w = size.width
        val h = size.height
        val maxR = min(w, h) / 2f
        val cTl = tl.coerceIn(0f, maxR)
        val cTr = tr.coerceIn(0f, maxR)
        val cBr = br.coerceIn(0f, maxR)
        val cBl = bl.coerceIn(0f, maxR)

        if (cTl <= 0f && cTr <= 0f && cBr <= 0f && cBl <= 0f) {
            return Outline.Rectangle(Rect(0f, 0f, w, h))
        }

        val isCapsule = cTl >= maxR - 0.5f && cTr >= maxR - 0.5f && cBr >= maxR - 0.5f && cBl >= maxR - 0.5f
        if (isCapsule || smoothing <= 0.01f) {
            return Outline.Rounded(
                RoundRect(
                    left = 0f,
                    top = 0f,
                    right = w,
                    bottom = h,
                    topLeftCornerRadius = CornerRadius(cTl, cTl),
                    topRightCornerRadius = CornerRadius(cTr, cTr),
                    bottomRightCornerRadius = CornerRadius(cBr, cBr),
                    bottomLeftCornerRadius = CornerRadius(cBl, cBl),
                ),
            )
        }

        return Outline.Generic(buildSuperellipsePath(w, h, cTl, cTr, cBr, cBl, smoothing))
    }
}

internal data class SuperellipseCornerMetrics(
    val px: Float,
    val py: Float,
    val hx: Float,
    val hy: Float,
)

internal fun computeSuperellipseCorner(
    radius: Float,
    halfWidth: Float,
    halfHeight: Float,
    smoothing: Float = 0.6f,
): SuperellipseCornerMetrics {
    val maxR = min(halfWidth, halfHeight)
    val r = radius.coerceIn(0f, maxR)
    if (r <= 0f) return SuperellipseCornerMetrics(0f, 0f, 0f, 0f)
    val s = smoothing.coerceIn(0f, 1f)
    val extra = 0.28f * r
    val sx = s * ((halfWidth - r) / extra.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val sy = s * ((halfHeight - r) / extra.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val px = r * (1f + 0.28f * sx)
    val py = r * (1f + 0.28f * sy)
    // Control point distance from the corner vertex; stays strictly inside (0, lead) for convex corners.
    val hx = px * (0.447715f - 0.36f * sx)
    val hy = py * (0.447715f - 0.36f * sy)
    return SuperellipseCornerMetrics(px, py, hx, hy)
}

internal fun buildSuperellipsePath(
    w: Float,
    h: Float,
    rawTl: Float,
    rawTr: Float,
    rawBr: Float,
    rawBl: Float,
    smoothing: Float = 0.6f,
): Path {
    val hw = w / 2f
    val hh = h / 2f

    val tl = computeSuperellipseCorner(rawTl, hw, hh, smoothing)
    val tr = computeSuperellipseCorner(rawTr, hw, hh, smoothing)
    val br = computeSuperellipseCorner(rawBr, hw, hh, smoothing)
    val bl = computeSuperellipseCorner(rawBl, hw, hh, smoothing)

    return Path().apply {
        moveTo(tl.px, 0f)
        lineTo(w - tr.px, 0f)
        if (tr.px > 0f) {
            cubicTo(w - tr.hx, 0f, w, tr.hy, w, tr.py)
        }
        lineTo(w, h - br.py)
        if (br.px > 0f) {
            cubicTo(w, h - br.hy, w - br.hx, h, w - br.px, h)
        }
        lineTo(bl.px, h)
        if (bl.px > 0f) {
            cubicTo(bl.hx, h, 0f, h - bl.hy, 0f, h - bl.py)
        }
        lineTo(0f, tl.py)
        if (tl.px > 0f) {
            cubicTo(0f, tl.hy, tl.hx, 0f, tl.px, 0f)
        }
        close()
    }
}

object AppShape {
    val None: Shape = SuperellipseShape(AppCorner.None)
    val Xs: Shape = SuperellipseShape(AppCorner.Xs)
    val Sm: Shape = SuperellipseShape(AppCorner.Sm)
    val Md: Shape = SuperellipseShape(AppCorner.Md)
    val Lg: Shape = SuperellipseShape(AppCorner.Lg)
    val Xl: Shape = SuperellipseShape(AppCorner.Xl)
    val Xxl: Shape = SuperellipseShape(AppCorner.Xxl)
    val ListGroup: Shape = SuperellipseShape(AppCorner.ListGroup)
    val Alert: Shape = SuperellipseShape(AppCorner.Alert)
    val Full: Shape = SuperellipseShape(AppCorner.Full)
    val Circle: Shape = CircleShape

    fun all(corner: Dp): SuperellipseShape = SuperellipseShape(corner)

    fun top(corner: Dp): SuperellipseShape =
        SuperellipseShape(topStart = corner, topEnd = corner, bottomEnd = 0.dp, bottomStart = 0.dp)

    fun vertical(top: Dp = AppCorner.None, bottom: Dp = AppCorner.None): SuperellipseShape =
        SuperellipseShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
}

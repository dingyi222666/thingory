package com.prismui.icons

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.PathParser
import com.prismui.theme.buildSuperellipsePath
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sqrt

enum class GlyphRole { Body, Detail, Line }

@Immutable
class Glyph(
    val shapes: List<GlyphShape>,
    val matchTextDirection: Boolean = false,
) {
    companion object {
        const val Size: Float = 24f
        const val StrokeWidth: Float = 1.8f
    }
}

sealed class GlyphShape(
    val role: GlyphRole = GlyphRole.Body,
    val solid: Boolean = false,
) {
    private var cachedPath: Path? = null

    val path: Path
        get() = cachedPath ?: buildPath().also { cachedPath = it }

    abstract fun buildPath(): Path
}

class GlyphBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val radius: Float,
    role: GlyphRole = GlyphRole.Body,
) : GlyphShape(role = role) {
    override fun buildPath(): Path {
        val w = right - left
        val h = bottom - top
        val local = buildSuperellipsePath(w, h, radius, radius, radius, radius, smoothing = 0.6f)
        return Path().apply { addPath(local, Offset(left, top)) }
    }
}

class GlyphCircle(
    val x: Float,
    val y: Float,
    val radius: Float,
    role: GlyphRole = GlyphRole.Body,
    solid: Boolean = false,
) : GlyphShape(role = role, solid = solid) {
    override fun buildPath(): Path = Path().apply {
        addOval(Rect(x - radius, y - radius, x + radius, y + radius))
    }
}

class GlyphOval(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    role: GlyphRole = GlyphRole.Body,
) : GlyphShape(role = role) {
    override fun buildPath(): Path = Path().apply {
        addOval(Rect(left, top, right, bottom))
    }
}

class GlyphArc(
    val x: Float,
    val y: Float,
    val radius: Float,
    val startRadians: Float,
    val sweepRadians: Float,
    role: GlyphRole = GlyphRole.Body,
) : GlyphShape(role = role) {
    override fun buildPath(): Path = Path().apply {
        addArc(
            oval = Rect(x - radius, y - radius, x + radius, y + radius),
            startAngleDegrees = (startRadians * 180.0 / PI).toFloat(),
            sweepAngleDegrees = (sweepRadians * 180.0 / PI).toFloat(),
        )
    }
}

class GlyphLink(
    val from: Offset,
    val to: Offset,
    val radius: Float,
) : GlyphShape(role = GlyphRole.Line) {
    override fun buildPath(): Path {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val dist = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
        val factor = (radius + Glyph.StrokeWidth) / dist
        val start = Offset(from.x + dx * factor, from.y + dy * factor)
        val end = Offset(to.x - dx * factor, to.y - dy * factor)
        return Path().apply {
            moveTo(start.x, start.y)
            lineTo(end.x, end.y)
        }
    }
}

class GlyphPath(
    val data: String,
    role: GlyphRole = GlyphRole.Body,
    solid: Boolean = false,
) : GlyphShape(role = role, solid = solid) {
    override fun buildPath(): Path = PathParser().parsePathString(data).toPath()
}

@Immutable
data class GlyphVertex(
    val x: Float,
    val y: Float,
    val radius: Float = 0f,
) {
    val offset: Offset get() = Offset(x, y)
}

class GlyphPolyline(
    val vertices: List<GlyphVertex>,
    val closed: Boolean = false,
    role: GlyphRole = GlyphRole.Body,
) : GlyphShape(role = role) {
    private fun corner(index: Int): Pair<Offset, Offset> {
        val count = vertices.size
        val vertex = vertices[index].offset
        val previous = vertices[(index - 1 + count) % count].offset
        val next = vertices[(index + 1) % count].offset
        val toPrev = previous - vertex
        val toNext = next - vertex
        val prevDist = toPrev.getDistance().coerceAtLeast(0.001f)
        val nextDist = toNext.getDistance().coerceAtLeast(0.001f)
        val r = vertices[index].radius
        val enter = vertex + (toPrev / prevDist) * min(r, prevDist / 2f)
        val exit = vertex + (toNext / nextDist) * min(r, nextDist / 2f)
        return enter to exit
    }

    override fun buildPath(): Path {
        val path = Path()
        val count = vertices.size
        if (count == 0) return path
        val first = if (closed) corner(0).second else vertices.first().offset
        path.moveTo(first.x, first.y)
        val last = if (closed) count else count - 1
        for (i in 1..last) {
            val idx = i % count
            val vertex = vertices[idx]
            if (!closed && i == count - 1) {
                path.lineTo(vertex.x, vertex.y)
                break
            }
            val (enter, exit) = corner(idx)
            path.lineTo(enter.x, enter.y)
            path.quadraticTo(vertex.x, vertex.y, exit.x, exit.y)
        }
        if (closed) path.close()
        return path
    }
}

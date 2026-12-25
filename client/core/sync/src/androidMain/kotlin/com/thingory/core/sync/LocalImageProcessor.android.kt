package com.thingory.core.sync

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.thingory.shared.repository.ImageAmbientPalette
import com.thingory.shared.repository.LocalImageProcessor
import com.thingory.shared.repository.NormalizedBox2D
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual fun createLocalImageProcessor(): LocalImageProcessor = AndroidLocalImageProcessor()

private class AndroidLocalImageProcessor : LocalImageProcessor {

    override suspend fun cropByBox(
        imageBytes: ByteArray,
        box: NormalizedBox2D,
        padRatio: Float,
        trimUniformBorders: Boolean,
    ): Result<ByteArray> = withContext(Dispatchers.Default) {
        runCatching {
            require(imageBytes.isNotEmpty()) { "图片数据为空" }
            val source = decodeBoundedBitmap(imageBytes, maxEdge = MAX_CROP_DECODE_EDGE)
                ?: error("无法解码图片")

            var cropped: Bitmap? = null
            var finalBitmap: Bitmap? = null
            try {
                val rect = computeCropRect(
                    imgWidth = source.width,
                    imgHeight = source.height,
                    box = box,
                    padRatio = padRatio,
                ) ?: error("裁剪区域无效")

                cropped = Bitmap.createBitmap(source, rect.left, rect.top, rect.width, rect.height)
                finalBitmap = if (trimUniformBorders) {
                    trimUniformColorBorders(cropped)
                } else {
                    cropped
                }

                val ext = detectImageExtension(imageBytes)
                val encodePng = finalBitmap.hasAlpha() && (ext == "png" || ext == "webp")
                encodeBitmap(finalBitmap, asPng = encodePng, jpegQuality = 92)
            } finally {
                if (finalBitmap != null && finalBitmap !== cropped && finalBitmap !== source && !finalBitmap.isRecycled) {
                    finalBitmap.recycle()
                }
                if (cropped != null && cropped !== source && !cropped.isRecycled) {
                    cropped.recycle()
                }
                if (!source.isRecycled) {
                    source.recycle()
                }
            }
        }
    }

    override suspend fun extractAmbientPalette(uri: String): ImageAmbientPalette? =
        withContext(Dispatchers.IO) {
            runCatching {
                val path = resolveLocalFilePath(uri) ?: return@runCatching null
                val file = File(path)
                if (!file.exists() || !file.isFile) return@runCatching null

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

                val sampleSize = computeInSampleSize(
                    width = bounds.outWidth,
                    height = bounds.outHeight,
                    maxEdge = PALETTE_MAX_EDGE,
                )
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = BitmapFactory.decodeFile(path, decodeOpts) ?: return@runCatching null
                var sampled: Bitmap = decoded
                try {
                    val maxSide = max(decoded.width, decoded.height)
                    if (maxSide > PALETTE_MAX_EDGE) {
                        val scale = PALETTE_MAX_EDGE.toFloat() / maxSide.toFloat()
                        val w = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                        val h = (decoded.height * scale).roundToInt().coerceAtLeast(1)
                        sampled = Bitmap.createScaledBitmap(decoded, w, h, true)
                    }
                    val pixels = IntArray(sampled.width * sampled.height)
                    sampled.getPixels(pixels, 0, sampled.width, 0, 0, sampled.width, sampled.height)
                    computeAmbientPalette(
                        argbPixels = pixels,
                        width = sampled.width,
                        height = sampled.height,
                    )
                } finally {
                    if (sampled !== decoded && !sampled.isRecycled) sampled.recycle()
                    if (!decoded.isRecycled) decoded.recycle()
                }
            }.getOrNull()
        }

    private fun decodeBoundedBitmap(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        val maxSide = max(width, height)
        var sample = 1
        while (maxSide / sample > maxEdge) {
            sample *= 2
        }
        return sample
    }

    /**
     * 精修四周纯色留白（如电商白底/浅灰/深色边框）：
     * 采样四条外边缘平均底色，向内扫描色差 < 18 且 96% 以上一致的纯色行/列，
     * 水平/垂直合计裁剪量均不超过原尺寸的 22%，并保留 2px 安全边距。
     */
    private fun trimUniformColorBorders(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 32 || h < 32) return bitmap

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var sumA = 0L
        var edgeCount = 0

        for (x in 0 until w) {
            val topPx = pixels[x]
            val botPx = pixels[(h - 1) * w + x]
            sumA += ((topPx ushr 24) and 0xFF) + ((botPx ushr 24) and 0xFF)
            sumR += ((topPx ushr 16) and 0xFF) + ((botPx ushr 16) and 0xFF)
            sumG += ((topPx ushr 8) and 0xFF) + ((botPx ushr 8) and 0xFF)
            sumB += (topPx and 0xFF) + (botPx and 0xFF)
            edgeCount += 2
        }
        for (y in 1 until h - 1) {
            val leftPx = pixels[y * w]
            val rightPx = pixels[y * w + (w - 1)]
            sumA += ((leftPx ushr 24) and 0xFF) + ((rightPx ushr 24) and 0xFF)
            sumR += ((leftPx ushr 16) and 0xFF) + ((rightPx ushr 16) and 0xFF)
            sumG += ((leftPx ushr 8) and 0xFF) + ((rightPx ushr 8) and 0xFF)
            sumB += (leftPx and 0xFF) + (rightPx and 0xFF)
            edgeCount += 2
        }
        if (edgeCount == 0) return bitmap

        val bgA = (sumA / edgeCount).toInt()
        val bgR = (sumR / edgeCount).toInt()
        val bgG = (sumG / edgeCount).toInt()
        val bgB = (sumB / edgeCount).toInt()
        val transparentBorder = bgA < 16

        fun matchesBorder(px: Int, threshold: Int): Boolean {
            val a = (px ushr 24) and 0xFF
            if (transparentBorder) return a < 16
            if (a < 200) return false
            val dr = abs(((px ushr 16) and 0xFF) - bgR)
            val dg = abs(((px ushr 8) and 0xFF) - bgG)
            val db = abs((px and 0xFF) - bgB)
            return max(dr, max(dg, db)) < threshold
        }

        // 校验四边外框整体是否具备均匀底色特征
        var edgeMatches = 0
        for (x in 0 until w) {
            if (matchesBorder(pixels[x], BORDER_UNIFORM_CHECK_DIFF)) edgeMatches++
            if (matchesBorder(pixels[(h - 1) * w + x], BORDER_UNIFORM_CHECK_DIFF)) edgeMatches++
        }
        for (y in 1 until h - 1) {
            if (matchesBorder(pixels[y * w], BORDER_UNIFORM_CHECK_DIFF)) edgeMatches++
            if (matchesBorder(pixels[y * w + (w - 1)], BORDER_UNIFORM_CHECK_DIFF)) edgeMatches++
        }
        if (edgeMatches.toFloat() / edgeCount.toFloat() < 0.65f) {
            return bitmap
        }

        val maxTrimX = (w * MAX_BORDER_TRIM_RATIO).toInt()
        val maxTrimY = (h * MAX_BORDER_TRIM_RATIO).toInt()

        fun isUniformRow(y: Int): Boolean {
            val rowOffset = y * w
            var matchCount = 0
            for (x in 0 until w) {
                if (matchesBorder(pixels[rowOffset + x], BORDER_SCAN_COLOR_DIFF)) {
                    matchCount++
                }
            }
            return matchCount.toFloat() / w.toFloat() >= BORDER_LINE_MATCH_RATIO
        }

        fun isUniformCol(x: Int): Boolean {
            var matchCount = 0
            for (y in 0 until h) {
                if (matchesBorder(pixels[y * w + x], BORDER_SCAN_COLOR_DIFF)) {
                    matchCount++
                }
            }
            return matchCount.toFloat() / h.toFloat() >= BORDER_LINE_MATCH_RATIO
        }

        var topTrim = 0
        while (topTrim < maxTrimY && isUniformRow(topTrim)) {
            topTrim++
        }
        var bottomTrim = 0
        while (bottomTrim < maxTrimY && isUniformRow(h - 1 - bottomTrim)) {
            bottomTrim++
        }
        var leftTrim = 0
        while (leftTrim < maxTrimX && isUniformCol(leftTrim)) {
            leftTrim++
        }
        var rightTrim = 0
        while (rightTrim < maxTrimX && isUniformCol(w - 1 - rightTrim)) {
            rightTrim++
        }

        // 双侧合计不超过 22%，防止纯色主体被误裁
        if (topTrim + bottomTrim > maxTrimY && topTrim + bottomTrim > 0) {
            val scale = maxTrimY.toFloat() / (topTrim + bottomTrim).toFloat()
            topTrim = (topTrim * scale).toInt()
            bottomTrim = min(bottomTrim, maxTrimY - topTrim)
        }
        if (leftTrim + rightTrim > maxTrimX && leftTrim + rightTrim > 0) {
            val scale = maxTrimX.toFloat() / (leftTrim + rightTrim).toFloat()
            leftTrim = (leftTrim * scale).toInt()
            rightTrim = min(rightTrim, maxTrimX - leftTrim)
        }

        val finalLeft = if (leftTrim > 0) (leftTrim - BORDER_SAFETY_MARGIN_PX).coerceAtLeast(0) else 0
        val finalTop = if (topTrim > 0) (topTrim - BORDER_SAFETY_MARGIN_PX).coerceAtLeast(0) else 0
        val finalRight = if (rightTrim > 0) (w - rightTrim + BORDER_SAFETY_MARGIN_PX).coerceAtMost(w) else w
        val finalBottom = if (bottomTrim > 0) (h - bottomTrim + BORDER_SAFETY_MARGIN_PX).coerceAtMost(h) else h

        val finalW = finalRight - finalLeft
        val finalH = finalBottom - finalTop
        if (finalW < MIN_TRIMMED_DIMENSION_PX || finalH < MIN_TRIMMED_DIMENSION_PX) {
            return bitmap
        }
        if (finalLeft == 0 && finalTop == 0 && finalRight == w && finalBottom == h) {
            return bitmap
        }
        return Bitmap.createBitmap(bitmap, finalLeft, finalTop, finalW, finalH)
    }

    private fun encodeBitmap(bitmap: Bitmap, asPng: Boolean, jpegQuality: Int): ByteArray {
        val stream = ByteArrayOutputStream()
        val format = if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (asPng) 100 else jpegQuality
        check(bitmap.compress(format, quality, stream)) { "图片编码失败" }
        return stream.toByteArray()
    }

    private companion object {
        const val MAX_CROP_DECODE_EDGE = 2400
        const val PALETTE_MAX_EDGE = 48

        const val BORDER_UNIFORM_CHECK_DIFF = 24
        const val BORDER_SCAN_COLOR_DIFF = 18
        const val BORDER_LINE_MATCH_RATIO = 0.96f
        const val MAX_BORDER_TRIM_RATIO = 0.22f
        const val BORDER_SAFETY_MARGIN_PX = 2
        const val MIN_TRIMMED_DIMENSION_PX = 24
    }
}

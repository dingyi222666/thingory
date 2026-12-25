package com.thingory.core.sync

import com.thingory.shared.repository.ImageAmbientPalette
import com.thingory.shared.repository.LocalImageProcessor
import com.thingory.shared.repository.NormalizedBox2D
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 创建纯本地图像处理管线（Android: Bitmap；iOS: CoreGraphics）。
 */
expect fun createLocalImageProcessor(): LocalImageProcessor

internal const val FALLBACK_PRIMARY_ARGB: Long = 0xFF5A6570L
internal const val FALLBACK_SECONDARY_ARGB: Long = 0xFF3E4750L

internal data class PixelRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

internal fun resolveLocalFilePath(uri: String): String? {
    val trimmed = uri.trim()
    return when {
        trimmed.startsWith("file://") -> trimmed.removePrefix("file://").trim().takeIf { it.isNotEmpty() }
        trimmed.startsWith("/") -> trimmed
        else -> null
    }
}

internal fun computeCropRect(
    imgWidth: Int,
    imgHeight: Int,
    box: NormalizedBox2D,
    padRatio: Float,
): PixelRect? {
    if (imgWidth < 2 || imgHeight < 2) return null

    val normXMin = min(box.xmin, box.xmax).coerceIn(0, 1000) / 1000f
    val normXMax = max(box.xmin, box.xmax).coerceIn(0, 1000) / 1000f
    val normYMin = min(box.ymin, box.ymax).coerceIn(0, 1000) / 1000f
    val normYMax = max(box.ymin, box.ymax).coerceIn(0, 1000) / 1000f

    val rawLeft = normXMin * imgWidth
    val rawTop = normYMin * imgHeight
    val rawRight = normXMax * imgWidth
    val rawBottom = normYMax * imgHeight

    val boxW = (rawRight - rawLeft).coerceAtLeast(1f)
    val boxH = (rawBottom - rawTop).coerceAtLeast(1f)
    val safePad = padRatio.coerceIn(0f, 0.25f)
    val padX = boxW * safePad
    val padY = boxH * safePad

    val left = floor(rawLeft - padX).toInt().coerceIn(0, imgWidth - 1)
    val top = floor(rawTop - padY).toInt().coerceIn(0, imgHeight - 1)
    val right = ceil(rawRight + padX).toInt().coerceIn(left + 1, imgWidth)
    val bottom = ceil(rawBottom + padY).toInt().coerceIn(top + 1, imgHeight)

    val cropW = right - left
    val cropH = bottom - top
    if (cropW < 2 || cropH < 2) return null
    return PixelRect(left = left, top = top, width = cropW, height = cropH)
}

/**
 * 从采样像素（ARGB8888）提取主氛围色、次氛围色、透明背景与白底边框标识。
 */
internal fun computeAmbientPalette(
    argbPixels: IntArray,
    width: Int = 0,
    height: Int = 0,
): ImageAmbientPalette {
    val total = argbPixels.size
    if (total == 0) {
        return ImageAmbientPalette(
            primaryArgb = FALLBACK_PRIMARY_ARGB,
            secondaryArgb = FALLBACK_SECONDARY_ARGB,
            hasTransparency = false,
            hasLightUniformBorder = false,
        )
    }

    var transparentCount = 0
    val bucketWeight = DoubleArray(12)
    val bucketR = DoubleArray(12)
    val bucketG = DoubleArray(12)
    val bucketB = DoubleArray(12)
    val hsv = FloatArray(3)

    for (i in 0 until total) {
        val px = argbPixels[i]
        val a = (px ushr 24) and 0xFF
        if (a < 180) {
            transparentCount++
            continue
        }
        val r = (px ushr 16) and 0xFF
        val g = (px ushr 8) and 0xFF
        val b = px and 0xFF

        rgbToHsv(r, g, b, hsv)
        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]

        // 跳过极低饱和度的纯黑白灰，避免色相 0° 误落入红色桶
        if (s < 0.08f) continue

        var weight = (s * 0.75f + 0.25f).toDouble()
        if (v > 0.94f) weight *= 0.20
        if (v < 0.08f) weight *= 0.15

        val bucket = (((h % 360f) + 360f) % 360f / 30f).toInt().coerceIn(0, 11)
        bucketWeight[bucket] += weight
        bucketR[bucket] += r * weight
        bucketG[bucket] += g * weight
        bucketB[bucket] += b * weight
    }

    val hasTransparency = transparentCount.toFloat() / total.toFloat() >= 0.12f
    val hasLightUniformBorder = if (!hasTransparency && width >= 4 && height >= 4 && total >= width * height) {
        detectLightUniformBorder(argbPixels, width, height, hsv)
    } else {
        false
    }

    var bestBucket = -1
    var bestWeight = 0.0
    for (b in 0 until 12) {
        if (bucketWeight[b] > bestWeight) {
            bestWeight = bucketWeight[b]
            bestBucket = b
        }
    }

    if (bestBucket == -1 || bestWeight <= 0.001) {
        return ImageAmbientPalette(
            primaryArgb = FALLBACK_PRIMARY_ARGB,
            secondaryArgb = FALLBACK_SECONDARY_ARGB,
            hasTransparency = hasTransparency,
            hasLightUniformBorder = hasLightUniformBorder,
        )
    }

    val pR = (bucketR[bestBucket] / bestWeight).roundToInt().coerceIn(0, 255)
    val pG = (bucketG[bestBucket] / bestWeight).roundToInt().coerceIn(0, 255)
    val pB = (bucketB[bestBucket] / bestWeight).roundToInt().coerceIn(0, 255)
    val primaryArgb = packOpaqueArgb(pR, pG, pB)

    rgbToHsv(pR, pG, pB, hsv)
    val primaryHue = hsv[0]
    val primarySat = hsv[1]
    val primaryVal = hsv[2]

    var secondBucket = -1
    var secondWeight = 0.0
    val minSecondaryWeight = bestWeight * 0.06
    for (b in 0 until 12) {
        if (b == bestBucket || bucketWeight[b] < minSecondaryWeight) continue
        val cR = (bucketR[b] / bucketWeight[b]).roundToInt().coerceIn(0, 255)
        val cG = (bucketG[b] / bucketWeight[b]).roundToInt().coerceIn(0, 255)
        val cB = (bucketB[b] / bucketWeight[b]).roundToInt().coerceIn(0, 255)
        rgbToHsv(cR, cG, cB, hsv)
        val hueDiff = circularHueDistance(primaryHue, hsv[0])
        if (hueDiff >= 30f && bucketWeight[b] > secondWeight) {
            secondWeight = bucketWeight[b]
            secondBucket = b
        }
    }

    val secondaryArgb = if (secondBucket != -1) {
        val sR = (bucketR[secondBucket] / secondWeight).roundToInt().coerceIn(0, 255)
        val sG = (bucketG[secondBucket] / secondWeight).roundToInt().coerceIn(0, 255)
        val sB = (bucketB[secondBucket] / secondWeight).roundToInt().coerceIn(0, 255)
        packOpaqueArgb(sR, sG, sB)
    } else {
        deriveSecondaryColor(primaryHue, primarySat, primaryVal)
    }

    return ImageAmbientPalette(
        primaryArgb = primaryArgb,
        secondaryArgb = secondaryArgb,
        hasTransparency = hasTransparency,
        hasLightUniformBorder = hasLightUniformBorder,
    )
}

private fun detectLightUniformBorder(
    argbPixels: IntArray,
    width: Int,
    height: Int,
    hsvScratch: FloatArray,
): Boolean {
    var borderCount = 0
    var lightCount = 0

    fun checkPixel(px: Int) {
        borderCount++
        val a = (px ushr 24) and 0xFF
        if (a < 240) return
        val r = (px ushr 16) and 0xFF
        val g = (px ushr 8) and 0xFF
        val b = px and 0xFF
        rgbToHsv(r, g, b, hsvScratch)
        if (hsvScratch[2] >= 0.93f && hsvScratch[1] <= 0.07f) {
            lightCount++
        }
    }

    val bottomRowOffset = (height - 1) * width
    for (x in 0 until width) {
        checkPixel(argbPixels[x])
        checkPixel(argbPixels[bottomRowOffset + x])
    }
    for (y in 1 until height - 1) {
        val rowOffset = y * width
        checkPixel(argbPixels[rowOffset])
        checkPixel(argbPixels[rowOffset + width - 1])
    }

    return borderCount > 0 && lightCount.toFloat() / borderCount.toFloat() >= 0.75f
}

private fun circularHueDistance(h1: Float, h2: Float): Float {
    val diff = abs(h1 - h2) % 360f
    return if (diff > 180f) 360f - diff else diff
}

private fun deriveSecondaryColor(h: Float, s: Float, v: Float): Long {
    val derivedH = (h + 32f) % 360f
    val derivedS = (s * 0.88f).coerceIn(0.18f, 0.90f)
    val derivedV = if (v < 0.72f) {
        (v + 0.14f).coerceAtMost(0.92f)
    } else {
        (v - 0.14f).coerceAtLeast(0.28f)
    }
    return hsvToOpaqueArgb(derivedH, derivedS, derivedV)
}

private fun packOpaqueArgb(r: Int, g: Int, b: Int): Long =
    (0xFFL shl 24) or ((r and 0xFF).toLong() shl 16) or ((g and 0xFF).toLong() shl 8) or (b and 0xFF).toLong()

private fun rgbToHsv(r: Int, g: Int, b: Int, out: FloatArray) {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val maxC = max(rf, max(gf, bf))
    val minC = min(rf, min(gf, bf))
    val delta = maxC - minC

    val h = when {
        delta < 1e-6f -> 0f
        maxC == rf -> 60f * (((gf - bf) / delta) % 6f)
        maxC == gf -> 60f * (((bf - rf) / delta) + 2f)
        else -> 60f * (((rf - gf) / delta) + 4f)
    }
    out[0] = if (h < 0f) h + 360f else h
    out[1] = if (maxC < 1e-6f) 0f else delta / maxC
    out[2] = maxC
}

private fun hsvToOpaqueArgb(h: Float, s: Float, v: Float): Long {
    val normH = ((h % 360f) + 360f) % 360f
    val c = v * s
    val x = c * (1f - abs((normH / 60f) % 2f - 1f))
    val m = v - c
    val (rf, gf, bf) = when {
        normH < 60f -> Triple(c, x, 0f)
        normH < 120f -> Triple(x, c, 0f)
        normH < 180f -> Triple(0f, c, x)
        normH < 240f -> Triple(0f, x, c)
        normH < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((rf + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((gf + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((bf + m) * 255f).roundToInt().coerceIn(0, 255)
    return packOpaqueArgb(r, g, b)
}

package com.thingory.core.sync

import com.thingory.shared.repository.ImageAmbientPalette
import com.thingory.shared.repository.LocalImageProcessor
import com.thingory.shared.repository.NormalizedBox2D
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageCreateWithImageInRect
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.Foundation.NSData
import platform.Foundation.dataWithBytes
import platform.Foundation.dataWithContentsOfFile
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePNGRepresentation
import platform.posix.memcpy

actual fun createLocalImageProcessor(): LocalImageProcessor = IosLocalImageProcessor()

@OptIn(ExperimentalForeignApi::class)
private class IosLocalImageProcessor : LocalImageProcessor {

    override suspend fun cropByBox(
        imageBytes: ByteArray,
        box: NormalizedBox2D,
        padRatio: Float,
        trimUniformBorders: Boolean,
    ): Result<ByteArray> = withContext(Dispatchers.Default) {
        runCatching {
            require(imageBytes.isNotEmpty()) { "图片数据为空" }
            val image = UIImage.imageWithData(imageBytes.toNSData())
                ?: error("无法解码图片")
            val cgImage = image.CGImage ?: error("无法获取 CGImage")

            val width = CGImageGetWidth(cgImage).toInt()
            val height = CGImageGetHeight(cgImage).toInt()
            val rect = computeCropRect(
                imgWidth = width,
                imgHeight = height,
                box = box,
                padRatio = padRatio,
            ) ?: error("裁剪区域无效")

            val cropRect = CGRectMake(
                x = rect.left.toDouble(),
                y = rect.top.toDouble(),
                width = rect.width.toDouble(),
                height = rect.height.toDouble(),
            )
            val croppedCg = CGImageCreateWithImageInRect(cgImage, cropRect)
                ?: error("CGImage 裁剪失败")
            try {
                val croppedImage = UIImage.imageWithCGImage(
                    cgImage = croppedCg,
                    scale = image.scale,
                    orientation = image.imageOrientation,
                )
                val ext = detectImageExtension(imageBytes)
                val encoded = if (ext == "png" || ext == "webp") {
                    UIImagePNGRepresentation(croppedImage)
                } else {
                    UIImageJPEGRepresentation(croppedImage, 0.92)
                } ?: error("图片编码失败")
                encoded.toByteArray()
            } finally {
                CGImageRelease(croppedCg)
            }
        }
    }

    override suspend fun extractAmbientPalette(uri: String): ImageAmbientPalette? =
        withContext(Dispatchers.IO) {
            runCatching {
                val path = resolveLocalFilePath(uri) ?: return@runCatching null
                val data = NSData.dataWithContentsOfFile(path) ?: return@runCatching null
                val image = UIImage.imageWithData(data) ?: return@runCatching null
                val cgImage = image.CGImage ?: return@runCatching null

                val srcW = CGImageGetWidth(cgImage).toInt()
                val srcH = CGImageGetHeight(cgImage).toInt()
                if (srcW <= 0 || srcH <= 0) return@runCatching null

                val maxSide = max(srcW, srcH)
                val scale = if (maxSide > PALETTE_MAX_EDGE) {
                    PALETTE_MAX_EDGE.toFloat() / maxSide.toFloat()
                } else {
                    1f
                }
                val dstW = (srcW * scale).roundToInt().coerceAtLeast(1)
                val dstH = (srcH * scale).roundToInt().coerceAtLeast(1)

                val rgbaBytes = ByteArray(dstW * dstH * 4)
                val colorSpace = CGColorSpaceCreateDeviceRGB() ?: return@runCatching null
                try {
                    val bitmapInfo =
                        CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value or kCGBitmapByteOrder32Big
                    val rendered = rgbaBytes.usePinned { pinned ->
                        val ctx = CGBitmapContextCreate(
                            data = pinned.addressOf(0),
                            width = dstW.toULong(),
                            height = dstH.toULong(),
                            bitsPerComponent = 8uL,
                            bytesPerRow = (dstW * 4).toULong(),
                            space = colorSpace,
                            bitmapInfo = bitmapInfo,
                        ) ?: return@usePinned false
                        try {
                            CGContextDrawImage(
                                ctx,
                                CGRectMake(0.0, 0.0, dstW.toDouble(), dstH.toDouble()),
                                cgImage,
                            )
                            true
                        } finally {
                            CGContextRelease(ctx)
                        }
                    }
                    if (!rendered) return@runCatching null
                } finally {
                    CGColorSpaceRelease(colorSpace)
                }

                val pixelCount = dstW * dstH
                val argbPixels = IntArray(pixelCount)
                for (i in 0 until pixelCount) {
                    val offset = i * 4
                    val a = rgbaBytes[offset + 3].toInt() and 0xFF
                    val rPremul = rgbaBytes[offset].toInt() and 0xFF
                    val gPremul = rgbaBytes[offset + 1].toInt() and 0xFF
                    val bPremul = rgbaBytes[offset + 2].toInt() and 0xFF
                    val r: Int
                    val g: Int
                    val b: Int
                    if (a in 1..254) {
                        r = ((rPremul * 255) / a).coerceIn(0, 255)
                        g = ((gPremul * 255) / a).coerceIn(0, 255)
                        b = ((bPremul * 255) / a).coerceIn(0, 255)
                    } else {
                        r = rPremul
                        g = gPremul
                        b = bPremul
                    }
                    argbPixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
                computeAmbientPalette(
                    argbPixels = argbPixels,
                    width = dstW,
                    height = dstH,
                )
            }.getOrNull()
        }

    private fun ByteArray.toNSData(): NSData {
        if (isEmpty()) return NSData()
        return usePinned { pinned ->
            NSData.dataWithBytes(pinned.addressOf(0), size.toULong())
        }
    }

    private fun NSData.toByteArray(): ByteArray {
        val size = length.toInt()
        if (size <= 0) return ByteArray(0)
        val ptr = bytes ?: return ByteArray(0)
        val result = ByteArray(size)
        result.usePinned { pinned ->
            memcpy(pinned.addressOf(0), ptr, length)
        }
        return result
    }

    private companion object {
        const val PALETTE_MAX_EDGE = 48
    }
}

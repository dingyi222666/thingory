package com.thingory.core.sync

import com.thingory.shared.repository.LocalImageStorage

/**
 * 创建纯本地图片存储实现（应用私有目录 `item_covers/`，持久化不随相册临时 URI 失效）。
 */
expect fun createLocalImageStorage(): LocalImageStorage

internal fun detectImageExtension(bytes: ByteArray): String = when {
    bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() -> "png"
    bytes.size >= 12 &&
        bytes[0] == 0x52.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() &&
        bytes[3] == 0x46.toByte() &&
        bytes[8] == 0x57.toByte() &&
        bytes[9] == 0x45.toByte() &&
        bytes[10] == 0x42.toByte() &&
        bytes[11] == 0x50.toByte() -> "webp"
    bytes.size >= 3 &&
        bytes[0] == 0x47.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() -> "gif"
    else -> "jpg"
}

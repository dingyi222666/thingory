package com.thingory.core.sync

import com.thingory.shared.repository.LocalImageStorage
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithBytes
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.memcpy

actual fun createLocalImageStorage(): LocalImageStorage = IosLocalImageStorage()

@OptIn(ExperimentalForeignApi::class, ExperimentalUuidApi::class)
private class IosLocalImageStorage : LocalImageStorage {

    private fun coversDirPath(): String {
        val documents = NSFileManager.defaultManager.URLForDirectory(
            directory = NSDocumentDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = true,
            error = null,
        )
        val base = requireNotNull(documents?.path) { "无法定位 Documents 目录" }
        val dir = "$base/item_covers"
        NSFileManager.defaultManager.createDirectoryAtPath(
            path = dir,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        return dir
    }

    override suspend fun saveImage(bytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(bytes.isNotEmpty()) { "图片数据为空" }
            val ext = detectImageExtension(bytes)
            val path = "${coversDirPath()}/${Uuid.random()}.$ext"
            val nsData = bytes.usePinned { pinned ->
                NSData.dataWithBytes(pinned.addressOf(0), bytes.size.toULong())
            }
            val ok = nsData.writeToFile(path, atomically = true)
            if (!ok) error("保存图片失败")
            "file://$path"
        }
    }

    override suspend fun readImageBytes(uri: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val path = uri.removePrefix("file://").trim()
            if (path.isEmpty()) return@runCatching null
            val nsData = NSData.dataWithContentsOfFile(path) ?: return@runCatching null
            val length = nsData.length.toInt()
            if (length <= 0) return@runCatching ByteArray(0)
            val src = nsData.bytes ?: return@runCatching null
            val result = ByteArray(length)
            result.usePinned { pinned ->
                memcpy(pinned.addressOf(0), src, nsData.length)
            }
            result
        }.getOrNull()
    }

    override suspend fun deleteImage(uri: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val path = uri.removePrefix("file://")
                val covers = coversDirPath()
                if (path.startsWith(covers)) {
                    NSFileManager.defaultManager.removeItemAtPath(path, error = null)
                }
            }
        }
    }
}

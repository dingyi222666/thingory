package com.thingory.core.sync

import com.thingory.core.database.applicationContextOrNull
import com.thingory.shared.repository.LocalImageStorage
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual fun createLocalImageStorage(): LocalImageStorage = AndroidLocalImageStorage()

private class AndroidLocalImageStorage : LocalImageStorage {

    private fun coversDir(): File {
        val context = applicationContextOrNull()
            ?: error("必须先调用 initDatabaseContext(context)")
        return File(context.filesDir, "item_covers").apply { mkdirs() }
    }

    override suspend fun saveImage(bytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(bytes.isNotEmpty()) { "图片数据为空" }
            val ext = detectImageExtension(bytes)
            val file = File(coversDir(), "${UUID.randomUUID()}.$ext")
            file.writeBytes(bytes)
            "file://${file.absolutePath}"
        }
    }

    override suspend fun readImageBytes(uri: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val path = uri.removePrefix("file://").trim()
            if (path.isEmpty()) return@runCatching null
            val file = File(path)
            if (!file.exists() || !file.isFile) return@runCatching null
            file.readBytes()
        }.getOrNull()
    }

    override suspend fun deleteImage(uri: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val path = uri.removePrefix("file://")
                val target = File(path)
                val covers = coversDir().canonicalPath
                if (target.exists() && target.canonicalPath.startsWith(covers)) {
                    target.delete()
                }
            }
        }
    }
}

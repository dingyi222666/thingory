package com.thingory.shared.domain

import kotlinx.serialization.Serializable

/**
 * 图片种类。当前契约只固定 ORIGINAL/CUTOUT 两种字面量；
 * 收据/保修凭证等类别为后续扩充（见 client/README.md「未决清单」）。
 */
@Serializable
enum class ImageKind {
    ORIGINAL,
    CUTOUT,
}

/**
 * 图片引用（内容寻址）：数据库只存 hash，文件由 blobs 层按 sha256 存取/秒传
 * （POST /api/v1/blobs/check 探重 + PUT /api/v1/blobs/{hash} 上传）。
 */
@Serializable
data class ImageRef(
    /** sha256(file) */
    val hash: String,
    val kind: ImageKind,
    val width: Int,
    val height: Int,
)

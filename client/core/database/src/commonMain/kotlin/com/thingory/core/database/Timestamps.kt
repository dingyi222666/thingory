package com.thingory.core.database

import kotlin.time.Clock
import kotlin.time.Instant

/**
 * 本地存储时间口径的唯一实现（epoch ms Long，见 ItemEntity 头注）与传输口径（ISO-8601 字符串）
 * 之间的转换点。core:network 的 Mappers 也复用本文件（network → database 的依赖在 ItemDto→ItemEntity
 * 映射时已存在，不新增环）。
 *
 * 实现说明：用 Kotlin 2.3+ stdlib 稳定 API（kotlin.time.Instant / Clock，2026-09-05 经本地
 * Gradle 缓存 kotlin-stdlib-2.4.10 javap 实证 @SinceKotlin("2.3") @WasExperimental → 已转正），
 * 不引入 kotlinx-datetime 依赖。
 * - 解析：兼容 server 的 UTC 毫秒形态 "2026-09-04T07:00:00.000Z" 及带时区偏移的 ISO-8601；
 * - 序列化：Instant.toString() 输出 UTC ISO（"…Z"，秒级整值省略小数部分），server zod .datetime() 可解析。
 */

/** 当前墙钟 epoch ms（本地 LWW 时钟的唯一取值点）。 */
fun nowEpochMs(): Long = Clock.System.now().toEpochMilliseconds()

/** epoch ms → ISO-8601 字符串（UTC，如 "2026-09-04T07:00:00.123Z"）。 */
fun epochMsToIso(epochMs: Long): String = Instant.fromEpochMilliseconds(epochMs).toString()

/** ISO-8601 → epoch ms；非法输入返回 null（防御 server 脏数据，不让单条脏记录毁掉整批同步）。 */
fun isoToEpochMsOrNull(iso: String?): Long? =
    iso?.trim()?.takeIf { it.isNotEmpty() }?.let { s ->
        runCatching { Instant.parse(s).toEpochMilliseconds() }.getOrNull()
    }

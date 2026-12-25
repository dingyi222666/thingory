package com.thingory.core.designsystem

import kotlin.math.abs

/**
 * 金额/日期/持有周期的纯格式化工具（无平台依赖，common 可用）。
 *
 * 口径与 shared.domain 一致：金额一律为最小货币单位（分）；currency 约定 "CNY" | "USD"，
 * null 按 "CNY" 处理（与服务端缺省口径一致）。
 */

/** 货币符号：USD → "$"，其余（含 null）→ "¥"。 */
fun currencySymbol(currency: String?): String = if (currency == "USD") "$" else "¥"

/**
 * 分 → 元，两位小数，带千分位（如 194400 → "1,944.00"）。
 */
fun formatMinorAmount(minor: Long): String {
    val absMinor = abs(minor)
    val yuan = absMinor / 100
    val cents = (absMinor % 100).toString().padStart(2, '0')
    val grouped = yuan
        .toString()
        .reversed()
        .chunked(3)
        .joinToString(",")
        .reversed()
    return "$grouped.$cents"
}

/**
 * 分 → 紧凑金额字符串（取绝对值）：整元省略 `.00`，角分末尾 0 省略。
 * 示例：`1499900 -> "14,999"`，`1820 -> "18.2"`，`1825 -> "18.25"`，`0 -> "0"`。
 */
fun formatCompactAmount(minor: Long): String {
    val absMinor = abs(minor)
    val yuan = absMinor / 100
    val cents = (absMinor % 100).toInt()
    val grouped = yuan
        .toString()
        .reversed()
        .chunked(3)
        .joinToString(",")
        .reversed()
    return when {
        cents == 0 -> grouped
        cents % 10 == 0 -> "$grouped.${cents / 10}"
        else -> "$grouped.${cents.toString().padStart(2, '0')}"
    }
}

/**
 * [PriceText] 的标准文本口径：null 或 0 → "—"，否则 "¥1,944.00" / "$12.50"。
 */
fun formatPriceText(minor: Long?, currency: String?): String =
    if (minor == null || minor == 0L) "—" else currencySymbol(currency) + formatMinorAmount(minor)

/**
 * 紧凑价格文案：null 或 0 返回 "—"，正数如 "¥14,999"，负数如 "-¥500"。
 */
fun formatCompactPrice(minor: Long?, currency: String?): String {
    if (minor == null || minor == 0L) return "—"
    val prefix = if (minor < 0L) "-" else ""
    return "$prefix${currencySymbol(currency)}${formatCompactAmount(minor)}"
}

/**
 * 日均成本文案：null 返回 "—"，0 返回 "¥0/天"，正数如 "¥18.2/天"。
 */
fun formatDailyCost(dailyMinor: Long?, currency: String?): String {
    if (dailyMinor == null) return "—"
    val symbol = currencySymbol(currency)
    if (dailyMinor <= 0L) return "${symbol}0/天"
    return "$symbol${formatCompactAmount(dailyMinor)}/天"
}

/**
 * 持有时长主标签：null 返回 "—"，如 "824 天"。
 */
fun formatHoldingDuration(days: Int?): String =
    if (days == null) "—" else "${days.coerceAtLeast(1)} 天"

/**
 * 持有时长副标签：null 返回 ""，<30 返回 "本月入库"，30..364 返回 "X 个月"，>=365 返回 "X 年 Y 个月"。
 */
fun formatHoldingSubLabel(days: Int?): String {
    if (days == null) return ""
    if (days < 30) return "本月入库"
    if (days < 365) return "${days / 30} 个月"
    val years = days / 365
    val months = (days % 365) / 30
    return if (months > 0) "$years 年 $months 个月" else "$years 年"
}

/**
 * "元" 字符串 → 最小货币单位（分）。接受 "1944" / "1944.5" / "1,944.00"（忽略逗号）。
 * 非法（非数字、负数、超过两位小数）返回 null；空串/纯小数点返回 null。
 * UI 录入价格统一走这里，避免浮点误差。
 */
fun parseYuanToMinor(input: String): Long? {
    val cleaned = input.trim().replace(",", "")
    if (cleaned.isEmpty()) return null
    val parts = cleaned.split(".")
    if (parts.size > 2) return null
    val intPart = parts[0]
    val fracPart = parts.getOrElse(1) { "" }
    if (intPart.isEmpty() && fracPart.isEmpty()) return null
    if (!intPart.all(Char::isDigit) || !fracPart.all(Char::isDigit)) return null
    if (fracPart.length > 2) return null
    val yuan = if (intPart.isEmpty()) 0L else intPart.toLongOrNull() ?: return null
    val cents = fracPart.padEnd(2, '0').ifEmpty { "00" }.toLongOrNull() ?: return null
    if (yuan > Long.MAX_VALUE / 100L) return null
    return yuan * 100L + cents
}

/**
 * epoch ms → "yyyy-MM-dd"（按 UTC 日历日，纯 Kotlin 实现，无平台依赖）。
 * 采用 Howard Hinnant civil_from_days 算法。
 */
fun formatDate(epochMs: Long): String {
    val days = epochMs.floorDiv(MS_PER_DAY)
    var z = days + 719_468
    val era = z.floorDiv(146_097)
    z -= era * 146_097
    val yoe = (z - z.floorDiv(1_460) + z.floorDiv(36_524) - z.floorDiv(146_096)).floorDiv(365)
    val y = yoe + era * 400
    val doy = z - (365 * yoe + yoe.floorDiv(4) - yoe.floorDiv(100))
    val mp = (5 * doy + 2).floorDiv(153)
    val d = doy - (153 * mp + 2).floorDiv(5) + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    val year = if (m <= 2) y + 1 else y
    return buildString {
        pad4(year)
        append('-')
        append(m.toString().padStart(2, '0'))
        append('-')
        append(d.toString().padStart(2, '0'))
    }
}

/**
 * 解析 "YYYY-MM-DD" 为 UTC 午夜 epoch ms（纯 Kotlin 实现，Howard Hinnant days_from_civil 算法）。
 * 格式非法或日期不存在（如 2026-02-30）返回 null。
 */
fun parseDateToEpochMs(dateText: String): Long? {
    val parts = dateText.trim().split("-")
    if (parts.size != 3) return null
    if (parts[0].length != 4 || parts[1].length !in 1..2 || parts[2].length !in 1..2) return null
    val year = parts[0].toIntOrNull() ?: return null
    val month = parts[1].toIntOrNull() ?: return null
    val day = parts[2].toIntOrNull() ?: return null
    if (year !in 1900..9999 || month !in 1..12) return null
    if (day !in 1..daysInMonth(year, month)) return null

    val y = (if (month <= 2) year - 1 else year).toLong()
    val era = (if (y >= 0L) y else y - 399L) / 400L
    val yoe = y - era * 400L
    val mAdj = (if (month > 2) month - 3 else month + 9).toLong()
    val doy = (153L * mAdj + 2L) / 5L + day - 1L
    val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
    val days = era * 146_097L + doe - 719_468L
    return days * MS_PER_DAY
}

private const val MS_PER_DAY: Long = 86_400_000L

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    else -> 0
}

private fun StringBuilder.pad4(value: Long) {
    val negative = value < 0
    val s = abs(value).toString().padStart(4, '0')
    if (negative) append('-')
    append(s)
}

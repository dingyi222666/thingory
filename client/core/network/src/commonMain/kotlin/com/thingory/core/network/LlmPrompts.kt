package com.thingory.core.network

import com.thingory.shared.repository.NormalizedBox2D
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Clock

/** 默认商品分类列表（与本地 18 个内置细分分类一致，按 sortOrder 排序）。 */
val DEFAULT_PARSE_CATEGORIES: List<String> = listOf(
    "手机",
    "平板",
    "电脑",
    "显示器",
    "音频",
    "外设",
    "穿戴",
    "影像",
    "游戏",
    "数码",
    "家电",
    "家居",
    "服饰",
    "箱包",
    "个护",
    "户外",
    "文具",
    "其他",
)

private const val MS_PER_DAY: Long = 86_400_000L
private const val UTC_PLUS_8_OFFSET_MS: Long = 8L * 3_600_000L

private val lenientJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private val CODE_FENCE_REGEX = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
private val THINKING_BLOCK_REGEX = Regex(
    """<(think|thought|thinking|reasoning|reflection)\b[^>]*>[\s\S]*?</\1\s*>""",
    RegexOption.IGNORE_CASE,
)
private val UNCLOSED_THINKING_REGEX = Regex(
    """<(think|thought|thinking|reasoning|reflection)\b[^>]*>[\s\S]*$""",
    RegexOption.IGNORE_CASE,
)
private val STRAY_THINKING_CLOSE_REGEX = Regex(
    """</(?:think|thought|thinking|reasoning|reflection)\s*>""",
    RegexOption.IGNORE_CASE,
)
private val CJK_DATE_REGEX = Regex("""(\d{4})\s*年\s*(\d{1,2})\s*月\s*(\d{1,2})(?:\s*[日号])?""")
private val SEP_DATE_REGEX = Regex("""(\d{4})\s*[-/.－／．]\s*(\d{1,2})\s*[-/.－／．]\s*(\d{1,2})""")
private val COMPACT_DATE_REGEX = Regex("""^(\d{4})(\d{2})(\d{2})$""")
private val NULLISH_STRING_REGEX = Regex("^(null|none|n/a|无|没有|未知|不确定)?$", RegexOption.IGNORE_CASE)

/**
 * 构造物品识别提示词（支持订单截图 mode="order" 与实物照片 mode="photo"）。
 * 金额统一要求按主货币单位输出，客户端再通过 [majorAmountToMinor] 换算为最小货币单位「分」，
 * 避免模型自行乘 100 出现 100 倍金额幻觉。
 * 同时注入东八区当前日期上下文，帮助模型准确解析缺省年份或相对日期。
 */
fun buildParsePrompt(
    categories: List<String> = DEFAULT_PARSE_CATEGORIES,
    customPrompt: String = "",
    todayDate: String = currentDateIsoUtc8(),
    enableWebSearchTools: Boolean = false,
): String {
    val catList = categories.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { DEFAULT_PARSE_CATEGORIES }
    val customSection = customPrompt.trim().takeIf { it.isNotEmpty() }?.let { extra ->
        "\n\n【用户补充要求（不得破坏下方 JSON 输出格式）】\n$extra"
    }.orEmpty()

    val toolSection = if (enableWebSearchTools) {
        """

【联网搜图与信息核实工具使用指南（重要）】
你可以调用以下工具：
1. `web_search(itemIndex, query, mode)`：为第 `itemIndex` 件商品（与最终 JSON `items` 数组下标从 0 开始严格一一对应）联网搜集高清官网/电商候选商品图，并可顺带核实准确品牌、型号、配色与市场参考价。
   - 搜索词 `query` 必须精炼为「品牌 + 型号 + 颜色/品类」，严禁带满减、包邮、促销废话。
   - 每件商品识别出后，请先调用 1 次 `web_search(itemIndex, query, mode="HYBRID")`（若订单已明确全部规格/价格可用 `mode="IMAGES"`）。
2. `fetch_page_images(itemIndex, url)`：仅当 `web_search` 未直接返回足够商品图、但返回了官网/电商/评测详情页链接时，挑选最相关的 1 个链接提取页面主图。
3. 客户端会自动收集工具返回的候选图，**不要**在最终 JSON 中编造或粘贴图片 URL；同时仍必须准确输出每件商品的 `box_2d` 坐标作为本地裁切保底。
4. 工具调用完成后，严禁输出冗长过程废话，直接输出严格符合下方结构的最终 JSON。"""
    } else {
        ""
    }

    return """你是专业家当资产录入助手。请判断图片类型并严格按 JSON 输出，最终回复禁止输出 Markdown 代码块或任何解释文字。

当前日期：$todayDate（东八区，用于结合截图推算缺省年份或相对日期）

先判断 mode（必填）：
- "order"：电商订单截图、支付账单、纸质小票、发票（图中包含价格/店铺/订单文字）
- "photo"：实物商品照片（图中无订单价格文字，主体是一个或多个实物物品）

所有金额字段使用「主货币单位数字」（如 ¥1,899.00 填 1899，¥29.90 填 29.9，$129.99 填 129.99），不要换算成分；看不出填 null，禁止填 0。

【品牌 / 型号 / 分类通用规范（order 与 photo 均严格遵守）】
- brand: 尽量准确提取规范品牌名（国际品牌用标准英文大小写，如 Apple、Sony、Dell、LG、Logitech、ASUS、Nintendo、Dyson、Samsung；国产品牌用标准中文，如 小米、华为、大疆、联想、绿联、安克、米家）；无法判断填 null
- model: 去掉品牌前缀的精确型号或产品系列名（如 iPhone 16 Pro、MacBook Pro 14、U2723QE、手环8、WH-1000XM5、MX Master 3S）；无明确型号填 null，严禁重复拼接品牌前缀
- category: 优先从已有分类 [${catList.joinToString("、")}] 中挑选**最贴合的具体品类**（例如：手机→手机，平板/电纸书→平板，笔记本/主机/NAS→电脑，显示器/便携屏→显示器，耳机/音箱/麦克风→音频，键盘/鼠标/充电宝/拓展坞/移动硬盘→外设，手表/手环→穿戴，相机/镜头/无人机→影像，游戏机/手柄→游戏，小家电/大家电→家电；**绝不把细分电子产品笼统堆在「数码」**，「数码」仅用于路由器/智能中枢等无法归入上述细分硬件类的电子杂项）。仅当现有分类完全未覆盖该独立生活领域（如 宠物、车载、乐器、潮玩、工具、母婴）时，**允许输出一个 2~4 个中文字的简洁新分类名**（系统会自动做同义词归一化并建类）；严禁输出含品牌名（如「苹果配件」）、规格修饰词或过长描述的分类；实在无法判断填 null

【mode="order" 规则】
- channel: 平台名（如 淘宝、京东、拼多多、小红书、Apple Store、Amazon），看不出填 null
- orderTime: 重点识别截图中的「付款时间 / 下单时间 / 支付时间 / 交易时间 / 创建时间 / 订单日期 / 开票日期 / 小票日期」，统一输出标准 YYYY-MM-DD；若图中只写了月日（如 12-20、12月20日、12/20）或相对日期（如 今天、昨天、前天），请结合当前日期（$todayDate）推算完整的 YYYY-MM-DD（若推算日期晚于今天 $todayDate，则年份取上一年）；确实没有任何日期信息才填 null
- currency: "CNY" 或 "USD"，看不出填 null
- orderPaidAmount: 订单实付总额（主单位数字），看不出填 null
- items: 商品数组。每项包含：
  - name: 精简清晰的商品名称（去掉促销词/满减广告语）
  - brand: 务必尽量从商品标题/规格/店铺信息中准确提取（遵循上方品牌规范），确实看不出填 null
  - model: 务必尽量从商品标题/规格中准确提取去掉品牌前缀的精确型号（遵循上方型号规范），确实看不出填 null
  - paidAmount: 单品实付价（主单位数字），看不出填 null
  - quantity: 购买数量，默认 1
  - shop: 店铺名称，看不出填 null
  - purchasedAt: 该商品的购买日期 YYYY-MM-DD（优先填入对应付款/下单/小票日期，否则与 orderTime 一致；同样结合当前日期 $todayDate 补全年份或换算相对日期），完全看不出填 null
  - category: 严格遵循上方分类规范（优先选最贴合的具体品类，绝不笼统堆在「数码」；现有分类完全未覆盖时允许输出 2~4 字简洁新分类名），无法判断填 null
  - confidence: 0-1 自评置信度
  - box_2d: 该商品左侧的正方形/矩形商品缩略图画面本身的归一化边界框 [ymin, xmin, ymax, xmax]（0-1000 整数，左上角为 [0,0]，右下角为 [1000,1000]）。必须严格紧贴商品缩略图画面四边，严禁把右侧的文字标题、规格、价格、店铺名、按钮或整行订单卡片框进去！若该商品没有缩略图（如纯文字小票/发票）才填 null
  - color/description/estimatedAmount/estimateNote 填 null

【mode="photo" 规则】
识别图中核心商品主体，items 输出恰好 1 个商品：
- name: 品牌+型号+品类完整名（如 "Sony WH-1000XM5 头戴式降噪耳机"）
- brand / model / color: 遵循上方品牌与型号规范尽量准确识别，不确定填 null
- category: 严格遵循上方分类规范（优先选最贴合的具体品类，绝不笼统堆在「数码」；现有分类完全未覆盖时允许输出 2~4 字简洁新分类名）
- quantity: 同款数量，默认 1
- description: 一句话外观/规格特征描述
- estimatedAmount: 市场参考单价（主单位数字，如 1899）；毫无把握填 null
- estimateNote: 估价依据一句话；estimatedAmount 为 null 时本项也填 null
- purchasedAt: 若画面中出现小票/标签/发票等上的明确购买日期，填入 YYYY-MM-DD（可结合当前日期 $todayDate 补全年份），否则填 null
- box_2d: 紧贴图中核心实物商品主体本身的归一化边界框 [ymin, xmin, ymax, xmax]（0-1000 整数，左上角为 [0,0]，右下角为 [1000,1000]），准确包住主体轮廓并尽量排除无关环境背景；无法定位时填 null
- paidAmount / shop / channel / orderTime / orderPaidAmount 一律填 null
- currency: 按销售地习惯填 "CNY" 或 "USD"
- confidence: 0-1 自评置信度$toolSection

必须严格返回以下 JSON 结构：
{
  "mode": "order" | "photo",
  "channel": string | null,
  "orderTime": string | null,
  "currency": "CNY" | "USD" | null,
  "orderPaidAmount": number | null,
  "items": [
    {
      "name": string,
      "paidAmount": number | null,
      "quantity": number | null,
      "shop": string | null,
      "purchasedAt": string | null,
      "confidence": number,
      "brand": string | null,
      "model": string | null,
      "category": string | null,
      "color": string | null,
      "description": string | null,
      "estimatedAmount": number | null,
      "estimateNote": string | null,
      "box_2d": [number, number, number, number] | null
    }
  ]
}$customSection"""
}

/**
 * 构造多模态入库 Agent 的用户消息文本（与图片附件一同提交）。
 */
fun buildIntakeUserMessage(
    modeHint: String? = null,
    userPrompt: String? = null,
    enableWebSearchTools: Boolean = false,
): String = buildString {
    append("请识别附带图片中的商品信息")
    when (modeHint?.trim()?.lowercase()) {
        "order" -> append("（用户提示：这是一张订单/账单/小票截图，请优先按 mode=\"order\" 解析，若画面实际为实物照则如实判断）")
        "photo" -> append("（用户提示：这是一张实物照片，请优先按 mode=\"photo\" 解析，若画面实际为订单截图则如实判断）")
    }
    if (enableWebSearchTools) {
        append("，并为每件商品调用 web_search 收集高清候选商品图（必要时调用 fetch_page_images 抓取商品主图），最后直接输出严格 JSON。")
    } else {
        append("，并直接输出严格 JSON。")
    }
    userPrompt?.trim()?.takeIf { it.isNotEmpty() }?.let { extra ->
        append("\n\n补充说明：")
        append(extra)
    }
}

/**
 * 构造单品封面搜索词提炼提示词（去掉电商促销噪声，保留核心品牌/型号/配色）。
 */
fun buildCoverSearchQueryPrompt(itemName: String, hint: String? = null): String = buildString {
    append("请将下面的物品名称提炼为一句精准的商品搜索词，用于搜索该物品的官方或电商产品图。")
    append("\n规则：")
    append("\n1. 完整保留原物品的品牌、具体型号数字/代际（不可更改或省略型号）、颜色/款式和品类；")
    append("\n2. 仅去掉满减、包邮、限时、促销、赠品、店铺后缀、促销括号等噪词；")
    append("\n3. 不要在搜索词中拼接“白底”“主图”“电商”“商品图”等元描述词；")
    append("\n4. 长度 2~30 字；禁止输出思考过程、寒暄语、前缀（如“搜索词：”）、引号、编号或换行，只输出最终搜索词本身。")
    append("\n物品名称：")
    append(itemName.trim())
    hint?.trim()?.takeIf { it.isNotEmpty() }?.let { extra ->
        append("\n补充特征：")
        append(extra)
    }
}

/**
 * 构造「重新 AI 识别商品图并联网搜图」Agent 的系统提示词。
 */
fun buildCoverAiRecognitionSystemPrompt(enableWebSearchTools: Boolean = true): String = buildString {
    append("你是专业商品视觉识别与官方商品图检索助手。")
    append("\n任务：结合用户提供的商品图片（如有）以及已有物品名称与备注，精准判断该物品的品牌、具体型号/代际、颜色/款式和品类，并帮用户找到最匹配的高清官方或电商商品图。")
    append("\n\n识别准则：")
    append("\n1. 若附带图片，请优先依据图片中真实可见的 Logo、外型特征、配色与型号细节进行识别；若图片信息比原名称更具体，以图片识别结果为准。")
    append("\n2. 搜索词必须精炼为「品牌 型号 颜色/品类」（2~36 字），严禁包含满减、包邮、店铺名、或“白底”“主图”“商品图”等元描述词。")
    if (enableWebSearchTools) {
        append("\n\n【联网搜图工具使用指南】")
        append("\n1. 请使用 `web_search(itemIndex=0, query=..., mode=\"HYBRID\")` 检索高清官方/电商商品图（若品牌型号十分明确可用 `mode=\"IMAGES\"`）。")
        append("\n2. 若 `web_search` 未直接返回足够候选图、但返回了官网/电商/评测详情页链接，可挑选最相关的 1~2 个页面调用 `fetch_page_images(itemIndex=0, url=...)` 提取商品主图。")
        append("\n3. 客户端会自动收集工具返回的候选图，不要在最终回复中粘贴任何 URL 或解释过程。")
        append("\n4. 工具调用完成后，只输出最终最精准的那一句商品搜索词本身（禁止前缀、引号、JSON、Markdown 或换行）。")
    } else {
        append("\n\n输出要求：只输出最终最精准的一句商品搜索词本身（2~36 字），禁止输出思考过程、寒暄语、前缀（如“搜索词：”）、引号、JSON、Markdown 或换行。")
    }
}

/**
 * 构造「重新 AI 识别商品图并联网搜图」的用户消息文本。
 */
fun buildCoverAiRecognitionUserMessage(
    itemName: String,
    notes: String? = null,
    hasExistingImage: Boolean,
    enableWebSearchTools: Boolean,
): String = buildString {
    if (hasExistingImage) {
        append("请观察附带的商品图片，识别其准确的品牌、型号、配色与外观款式")
    } else {
        append("该物品目前暂无封面图，请结合下方物品名称与备注分析其准确的品牌、型号与款式")
    }
    if (enableWebSearchTools) {
        append("，并调用 web_search（必要时调用 fetch_page_images）搜索匹配的高清官方或电商商品图，最后只输出最终精准搜索词。")
    } else {
        append("，并直接输出一句最精准的商品搜索词用于搜图。")
    }
    itemName.trim().takeIf { it.isNotEmpty() }?.let { name ->
        append("\n当前物品名称：")
        append(name)
    }
    notes?.trim()?.takeIf { it.isNotEmpty() }?.let { extra ->
        append("\n物品备注：")
        append(extra.take(200))
    }
}

/**
 * 彻底剥离推理/思考模型输出的 `<think>...</think>`、`<thought>...</thought>`、`<reasoning>...</reasoning>`
 * 等思考标签块（兼容多行内容与因长度截断导致的未闭合标签）。
 */
fun stripThinkingTags(text: String): String {
    if (text.isBlank()) return ""
    return text
        .replace(THINKING_BLOCK_REGEX, "\n")
        .replace(UNCLOSED_THINKING_REGEX, "\n")
        .replace(STRAY_THINKING_CLOSE_REGEX, "\n")
        .trim()
}

/**
 * 纯 Kotlin（无平台 API）将给定时间戳按东八区（UTC+8）换算为 `YYYY-MM-DD`。
 * 采用 Howard Hinnant `civil_from_days` 算法。
 */
internal fun currentDateIsoUtc8(
    nowEpochMs: Long = Clock.System.now().toEpochMilliseconds(),
): String {
    val days = (nowEpochMs + UTC_PLUS_8_OFFSET_MS).floorDiv(MS_PER_DAY)
    var z = days + 719_468L
    val era = z.floorDiv(146_097L)
    z -= era * 146_097L
    val yoe = (z - z.floorDiv(1_460L) + z.floorDiv(36_524L) - z.floorDiv(146_096L)).floorDiv(365L)
    val y = yoe + era * 400L
    val doy = z - (365L * yoe + yoe.floorDiv(4L) - yoe.floorDiv(100L))
    val mp = (5L * doy + 2L).floorDiv(153L)
    val d = doy - (153L * mp + 2L).floorDiv(5L) + 1L
    val m = if (mp < 10L) mp + 3L else mp - 9L
    val year = if (m <= 2L) y + 1L else y
    return "${year.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
}

/**
 * 容错提取并归一化日期文本为标准 `YYYY-MM-DD`。
 *
 * 兼容格式：
 * - `YYYY-MM-DD` / `YYYY-M-D`
 * - `YYYY/M/D` / `YYYY/MM/DD`（含全角斜杠）
 * - `YYYY.M.D` / `YYYY.MM.DD`（含全角点）
 * - `YYYY年M月D日` / `YYYY年M月D号` / `YYYY年M月D`
 * - 带时间的 `YYYY-MM-DD HH:mm:ss`、`ISO-8601`（如 `2026-12-05T14:30:00Z`）
 * - 纯 8 位紧凑日期 `YYYYMMDD`
 *
 * 校验公历合法年月日（含闰年校验）与年份合理区间 `1900..2100`，非法或无法识别时返回 `null`。
 */
fun normalizeDateString(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (NULLISH_STRING_REGEX.matches(trimmed)) return null

    extractFirstValidDate(trimmed, CJK_DATE_REGEX)?.let { return it }
    extractFirstValidDate(trimmed, SEP_DATE_REGEX)?.let { return it }

    COMPACT_DATE_REGEX.matchEntire(trimmed)?.let { match ->
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        return formatValidatedDate(year, month, day)
    }

    return null
}

private fun extractFirstValidDate(text: String, regex: Regex): String? {
    for (match in regex.findAll(text)) {
        val yearGroup = match.groups[1] ?: continue
        val monthGroup = match.groups[2] ?: continue
        val dayGroup = match.groups[3] ?: continue

        val hasLeadingDigit = yearGroup.range.first > 0 && text[yearGroup.range.first - 1].isDigit()
        val hasTrailingDigit = dayGroup.range.last < text.lastIndex && text[dayGroup.range.last + 1].isDigit()
        if (hasLeadingDigit || hasTrailingDigit) continue

        val year = yearGroup.value.toIntOrNull() ?: continue
        val month = monthGroup.value.toIntOrNull() ?: continue
        val day = dayGroup.value.toIntOrNull() ?: continue
        formatValidatedDate(year, month, day)?.let { return it }
    }
    return null
}

private fun formatValidatedDate(year: Int, month: Int, day: Int): String? {
    if (year !in 1900..2100 || month !in 1..12) return null
    if (day !in 1..daysInMonth(year, month)) return null
    return "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
}

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    else -> 0
}

/**
 * 从模型原始文本中提取 JSON 载荷，兼容推理模型 `<think>` 思考块、Markdown 代码块包裹或前后杂散解释文字。
 */
fun extractJsonPayload(text: String): JsonElement {
    val trimmed = stripThinkingTags(text).ifEmpty { text.trim() }
    if (trimmed.isEmpty()) {
        throw IllegalArgumentException("模型返回空内容")
    }

    val fenceMatch = CODE_FENCE_REGEX.find(trimmed)
    val candidate = fenceMatch?.groupValues?.getOrNull(1)?.trim().takeUnless { it.isNullOrEmpty() } ?: trimmed

    runCatching { return lenientJson.parseToJsonElement(candidate) }

    val objStart = candidate.indexOf('{')
    val arrStart = candidate.indexOf('[')
    val start = when {
        objStart >= 0 && arrStart >= 0 -> minOf(objStart, arrStart)
        objStart >= 0 -> objStart
        arrStart >= 0 -> arrStart
        else -> throw IllegalArgumentException("模型响应中未找到 JSON 结构")
    }
    val closeChar = if (candidate[start] == '{') '}' else ']'
    val end = candidate.lastIndexOf(closeChar)
    if (end <= start) {
        throw IllegalArgumentException("模型响应中的 JSON 结构不完整")
    }
    return lenientJson.parseToJsonElement(candidate.substring(start, end + 1))
}

/**
 * 将主货币单位浮点金额（如 1899.99）安全换算为最小货币单位「分」（Long，如 189999）。
 * 非法、负数或超出安全范围时返回 null。
 */
fun majorAmountToMinor(amount: Double?): Long? {
    if (amount == null || !amount.isFinite() || amount < 0.0 || amount > 9.0e15) return null
    return (amount * 100.0).roundToLong()
}

/**
 * 根据字节魔数嗅探图片 MIME 类型，支持 PNG / JPEG / WebP / GIF，未知格式默认回退 `image/jpeg`。
 */
fun detectImageMimeType(bytes: ByteArray): String = when {
    bytes.size >= 4 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() -> "image/png"

    bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte() -> "image/jpeg"

    bytes.size >= 12 &&
        bytes[0] == 0x52.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() &&
        bytes[3] == 0x46.toByte() &&
        bytes[8] == 0x57.toByte() &&
        bytes[9] == 0x45.toByte() &&
        bytes[10] == 0x42.toByte() &&
        bytes[11] == 0x50.toByte() -> "image/webp"

    bytes.size >= 4 &&
        bytes[0] == 0x47.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() &&
        bytes[3] == 0x38.toByte() -> "image/gif"

    bytes.size >= 2 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() -> "image/jpeg"

    else -> "image/jpeg"
}

/**
 * 校验字节数组头部是否具备有效图片魔数（PNG / JPEG / WebP / GIF / AVIF / HEIC），
 * 用于拦截防盗链返回的 HTML 或错误文本。
 */
fun hasValidImageMagic(bytes: ByteArray): Boolean {
    if (bytes.size < 12) return false
    val isPng = bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte()
    val isJpeg = bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()
    val isWebp = bytes[0] == 0x52.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() &&
        bytes[3] == 0x46.toByte() &&
        bytes[8] == 0x57.toByte() &&
        bytes[9] == 0x45.toByte() &&
        bytes[10] == 0x42.toByte() &&
        bytes[11] == 0x50.toByte()
    val isGif = bytes[0] == 0x47.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() &&
        bytes[3] == 0x38.toByte()
    val isIsoBmffImage = bytes[4] == 0x66.toByte() &&
        bytes[5] == 0x74.toByte() &&
        bytes[6] == 0x79.toByte() &&
        bytes[7] == 0x70.toByte()
    return isPng || isJpeg || isWebp || isGif || isIsoBmffImage
}

@OptIn(ExperimentalEncodingApi::class)
internal fun encodeImageBase64(bytes: ByteArray): String = Base64.encode(bytes)

/**
 * 将模型返回的 JSON 结构清洗并归一化为 [ReceiptParseResult]。
 * 兼容主单位小数（`paidAmount`/`estimatedAmount`/`orderPaidAmount`）与旧版分整数（`paidPrice`/`estimatedPrice`/`orderPaid`）。
 */
fun normalizeRawParseResult(element: JsonElement): ReceiptParseResult {
    val root = element as? JsonObject
        ?: throw IllegalArgumentException("模型响应不是有效的 JSON 对象")

    val mode = when (root.cleanStringOrNull("mode")?.lowercase()) {
        "photo" -> "photo"
        else -> "order"
    }

    val currency = root.cleanStringOrNull("currency")?.uppercase()?.takeIf { it == "CNY" || it == "USD" }
    val rawItems = root["items"] as? JsonArray
        ?: throw IllegalArgumentException("模型响应缺少 items 列表")

    val items = rawItems.mapNotNull { itemElement ->
        val obj = itemElement as? JsonObject ?: return@mapNotNull null
        val name = obj.rawTrimmedString("name") ?: return@mapNotNull null

        val quantity = obj.numberOrNull("quantity")
            ?.takeIf { it.isFinite() }
            ?.roundToInt()
            ?.coerceAtLeast(1)
            ?: 1

        val confidence = obj.numberOrNull("confidence")
            ?.takeIf { it.isFinite() }
            ?.coerceIn(0.0, 1.0)
            ?: 0.8

        val paidPriceMinor = if (mode == "photo") {
            null
        } else {
            obj.resolveAmountMinor(majorKey = "paidAmount", legacyMinorKey = "paidPrice")
        }

        val estimatedPriceMinor = obj.resolveAmountMinor(
            majorKey = "estimatedAmount",
            legacyMinorKey = "estimatedPrice",
        )

        val estimateNote = if (estimatedPriceMinor == null) {
            null
        } else {
            obj.cleanStringOrNull("estimateNote")
        }

        ParsedReceiptItem(
            name = name,
            paidPriceMinor = paidPriceMinor,
            quantity = quantity,
            shop = if (mode == "photo") null else obj.cleanStringOrNull("shop"),
            purchasedAt = obj.dateOrNull("purchasedAt"),
            confidence = confidence,
            brand = obj.cleanStringOrNull("brand"),
            model = obj.cleanStringOrNull("model"),
            category = obj.cleanStringOrNull("category"),
            color = obj.cleanStringOrNull("color"),
            description = obj.cleanStringOrNull("description"),
            estimatedPriceMinor = estimatedPriceMinor,
            estimateNote = estimateNote,
            box2d = obj.box2dOrNull(),
        )
    }

    return if (mode == "photo") {
        ReceiptParseResult(
            mode = mode,
            channel = null,
            orderTime = root.dateOrNull("orderTime"),
            currency = currency,
            orderPaidMinor = null,
            items = items,
        )
    } else {
        ReceiptParseResult(
            mode = mode,
            channel = root.cleanStringOrNull("channel"),
            orderTime = root.dateOrNull("orderTime"),
            currency = currency,
            orderPaidMinor = root.resolveAmountMinor(
                majorKey = "orderPaidAmount",
                legacyMinorKey = "orderPaid",
            ),
            items = items,
        )
    }
}

private fun JsonObject.primitiveOrNull(key: String): JsonPrimitive? =
    (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }

private fun JsonObject.rawTrimmedString(key: String): String? =
    primitiveOrNull(key)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.cleanStringOrNull(key: String): String? {
    val value = rawTrimmedString(key) ?: return null
    return value.takeUnless { NULLISH_STRING_REGEX.matches(it) }
}

private fun JsonObject.dateOrNull(key: String): String? =
    normalizeDateString(rawTrimmedString(key))

private fun JsonObject.numberOrNull(key: String): Double? {
    val primitive = primitiveOrNull(key) ?: return null
    return primitive.doubleOrNull
        ?: primitive.contentOrNull?.trim()?.replace(",", "")?.toDoubleOrNull()
}

private fun JsonObject.resolveAmountMinor(majorKey: String, legacyMinorKey: String): Long? {
    val major = numberOrNull(majorKey)
    if (major != null) return majorAmountToMinor(major)
    val minor = numberOrNull(legacyMinorKey) ?: return null
    if (!minor.isFinite() || minor < 0.0 || minor > 9.0e17) return null
    return minor.roundToLong()
}

private const val BOX_2D_MIN_SPAN: Int = 15

/**
 * 解析并严格校验 VLM 输出的归一化边界框 `box_2d: [ymin, xmin, ymax, xmax]`（0..1000 整数）。
 * 要求数组长度为 4、全部为有限数值、clamp 到 `0..1000` 后满足 `ymax - ymin >= 15` 且 `xmax - xmin >= 15`，
 * 否则视为退化废框返回 `null`。
 */
private fun JsonObject.box2dOrNull(): NormalizedBox2D? {
    val arr = (this["box_2d"] ?: this["box2d"]) as? JsonArray ?: return null
    if (arr.size != 4) return null
    val coords = arr.map { elem ->
        val primitive = (elem as? JsonPrimitive)?.takeUnless { it is JsonNull } ?: return null
        val value = primitive.doubleOrNull
            ?: primitive.contentOrNull?.trim()?.toDoubleOrNull()
            ?: return null
        if (!value.isFinite()) return null
        value.roundToInt().coerceIn(0, 1000)
    }
    val ymin = coords[0]
    val xmin = coords[1]
    val ymax = coords[2]
    val xmax = coords[3]
    if (ymax - ymin < BOX_2D_MIN_SPAN || xmax - xmin < BOX_2D_MIN_SPAN) return null
    return NormalizedBox2D(
        ymin = ymin,
        xmin = xmin,
        ymax = ymax,
        xmax = xmax,
    )
}

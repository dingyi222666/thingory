package com.thingory.shared.domain

/** 分类选择器内的轻量视觉分组（存储层保持扁平单层 `categoryId`）。 */
enum class CategoryVisualGroup(val displayName: String, val order: Int) {
    DIGITAL("数码与影像", 1),
    HOME("家电与居家", 2),
    FASHION("穿搭与个护", 3),
    OUTDOOR("运动与文娱", 4),
    OTHER("其他与自定义", 5),
}

/** 内置标准分类元数据规格。 */
data class BuiltInCategorySpec(
    val id: Int,
    val name: String,
    val sortOrder: Int,
    val group: CategoryVisualGroup,
)

/**
 * 内置 18 个标准分类清单（保留 `id = 1..5` 老用户语义归属，新增 `id = 6..18` 细分品类）。
 * 按 `sortOrder` 升序排列，`其他(id=5)` 固定以 `sortOrder = 999` 排在最末。
 */
val BUILT_IN_CATEGORIES: List<BuiltInCategorySpec> = listOf(
    BuiltInCategorySpec(id = 6, name = "手机", sortOrder = 10, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 7, name = "平板", sortOrder = 15, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 8, name = "电脑", sortOrder = 20, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 9, name = "显示器", sortOrder = 25, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 10, name = "音频", sortOrder = 30, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 11, name = "外设", sortOrder = 35, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 12, name = "穿戴", sortOrder = 40, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 13, name = "影像", sortOrder = 45, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 14, name = "游戏", sortOrder = 50, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 1, name = "数码", sortOrder = 55, group = CategoryVisualGroup.DIGITAL),
    BuiltInCategorySpec(id = 15, name = "家电", sortOrder = 60, group = CategoryVisualGroup.HOME),
    BuiltInCategorySpec(id = 3, name = "家居", sortOrder = 65, group = CategoryVisualGroup.HOME),
    BuiltInCategorySpec(id = 2, name = "服饰", sortOrder = 70, group = CategoryVisualGroup.FASHION),
    BuiltInCategorySpec(id = 16, name = "箱包", sortOrder = 75, group = CategoryVisualGroup.FASHION),
    BuiltInCategorySpec(id = 17, name = "个护", sortOrder = 80, group = CategoryVisualGroup.FASHION),
    BuiltInCategorySpec(id = 4, name = "户外", sortOrder = 85, group = CategoryVisualGroup.OUTDOOR),
    BuiltInCategorySpec(id = 18, name = "文具", sortOrder = 90, group = CategoryVisualGroup.OUTDOOR),
    BuiltInCategorySpec(id = 5, name = "其他", sortOrder = 999, group = CategoryVisualGroup.OTHER),
)

/**
 * 分类防爆炸 4 层归一化闸门：
 * 1. 词形清洗（去空白标点 + 剥离 `用品/设备/器材/产品/装备/类` 冗余后缀）；
 * 2. 高频同义词吸收表映射至 18 内置标准类；
 * 3. 现有库忽略大小写精确匹配 + 2 字词根前后缀去重；
 * 4. 命名合法性硬校验（中文 2..4 字或拉丁 2..12 字符，拦截品牌词与黑名单词）。
 */
object CategoryNormalizer {

    const val BUILT_IN_MAX_ID: Int = 18
    const val DYNAMIC_CATEGORY_SORT_ORDER: Int = 500

    private val BUILT_IN_BY_ID: Map<Int, BuiltInCategorySpec> =
        BUILT_IN_CATEGORIES.associateBy { it.id }

    private val BUILT_IN_BY_NAME: Map<String, BuiltInCategorySpec> =
        BUILT_IN_CATEGORIES.associateBy { it.name }

    private val REDUNDANT_SUFFIXES: List<String> = listOf(
        "用品",
        "设备",
        "器材",
        "产品",
        "装备",
        "分类",
        "品类",
        "类",
    )

    private val BLACKLIST_WORDS: Set<String> = setOf(
        "未分类",
        "未知",
        "默认",
        "无",
        "暂无",
        "空",
        "待分类",
        "不详",
        "null",
        "none",
        "nil",
        "unknown",
        "default",
        "uncategorized",
        "na",
        "n/a",
    )

    /** 高频同义词 -> 18 内置标准分类名吸收表（100+ 词条）。 */
    private val SYNONYM_TO_BUILT_IN_NAME: Map<String, String> = buildMap {
        fun register(target: String, vararg synonyms: String) {
            put(target.lowercase(), target)
            synonyms.forEach { put(it.lowercase(), target) }
        }

        register(
            "手机",
            "智能手机", "移动电话", "折叠屏", "折叠屏手机", "备用机", "老人机",
            "phone", "smartphone", "mobile", "mobilephone", "cellphone",
        )
        register(
            "平板",
            "平板电脑", "电纸书", "电子书", "阅读器", "墨水屏", "电子阅读器",
            "tablet", "ereader", "e-reader", "ipad",
        )
        register(
            "电脑",
            "笔记本", "笔记本电脑", "笔电", "轻薄本", "游戏本", "台式机", "台式电脑",
            "主机", "迷你主机", "小主机", "一体机", "工作站", "服务器", "nas", "网络存储", "私有云",
            "laptop", "desktop", "pc", "computer", "notebook", "server", "workstation", "macbook",
        )
        register(
            "显示器",
            "显示屏", "屏幕", "便携屏", "便携显示器", "电竞屏", "电竞显示器", "带鱼屏",
            "电视", "电视机", "智能电视",
            "monitor", "display", "screen", "tv", "television",
        )
        register(
            "音频",
            "耳机", "蓝牙耳机", "降噪耳机", "头戴耳机", "头戴式耳机", "入耳耳机", "入耳式耳机",
            "真无线耳机", "骨传导耳机", "有线耳机", "耳麦", "耳塞",
            "音箱", "音响", "蓝牙音箱", "桌面音箱", "智能音箱", "回音壁",
            "麦克风", "话筒", "声卡", "解码器", "耳放", "播放器", "随身听",
            "audio", "headphone", "headphones", "earphone", "earphones", "earbuds",
            "speaker", "speakers", "microphone", "mic", "hifi", "dac",
        )
        register(
            "外设",
            "键盘", "机械键盘", "客制化键盘", "无线键盘", "鼠标", "游戏鼠标", "无线鼠标", "触控板",
            "数位板", "手绘板", "充电宝", "移动电源", "充电器", "充电头", "氮化镓",
            "排插", "插线板", "数据线", "线材", "拓展坞", "扩展坞", "分线器", "读卡器",
            "移动硬盘", "固态硬盘", "硬盘", "硬盘盒", "u盘", "闪存盘", "存储卡", "内存卡",
            "内存条", "显卡", "主板", "散热器", "机箱",
            "电脑外设", "数码配件", "电脑配件", "手机配件", "手机壳", "保护壳", "支架",
            "keyboard", "mouse", "peripheral", "peripherals", "charger", "powerbank",
            "hub", "dock", "ssd", "hdd", "storage", "cable", "accessory", "accessories",
        )
        register(
            "穿戴",
            "智能穿戴", "手表", "智能手表", "运动手表", "机械表", "石英表", "腕表",
            "手环", "智能手环", "运动手环", "智能眼镜", "ar眼镜", "vr眼镜", "头显", "智能戒指",
            "watch", "smartwatch", "wearable", "wearables", "band",
        )
        register(
            "影像",
            "摄影", "相机", "数码相机", "微单", "单反", "卡片机", "拍立得", "胶片机",
            "镜头", "定焦镜头", "变焦镜头", "无人机", "航拍机", "运动相机", "全景相机", "口袋相机",
            "云台", "稳定器", "手持云台", "三脚架", "脚架", "补光灯", "闪光灯", "摄影灯", "滤镜",
            "投影仪", "投影机", "录音笔",
            "camera", "lens", "drone", "gimbal", "tripod", "photography", "video", "projector",
        )
        register(
            "游戏",
            "游戏机", "掌机", "游戏掌机", "主机游戏", "手柄", "游戏手柄", "方向盘",
            "卡带", "游戏卡带", "游戏光盘",
            "gaming", "game", "games", "console", "controller",
        )
        register(
            "数码",
            "电子", "3c", "路由器", "无线路由器", "交换机", "光猫", "网关", "中枢",
            "随身wifi", "智能家居",
            "digital", "electronics", "router", "network", "networking", "smarthome",
        )
        register(
            "家电",
            "家用电器", "大家电", "小家电", "厨房电器", "厨电", "厨房小家电", "生活电器", "清洁电器",
            "咖啡机", "磨豆机", "扫地机", "扫地机器人", "洗地机", "吸尘器", "除螨仪",
            "吹风机", "电吹风", "空气净化器", "加湿器", "除湿机", "电风扇", "风扇",
            "空调", "冰箱", "洗衣机", "烘干机", "洗碗机", "微波炉", "烤箱", "空气炸锅",
            "电饭煲", "破壁机", "养生壶", "烧水壶", "净水器", "饮水机", "挂烫机", "熨斗",
            "appliance", "appliances", "kitchen",
        )
        register(
            "家居",
            "家具", "居家", "日用", "生活", "家居日用", "桌椅", "椅子", "人体工学椅", "工学椅",
            "电脑椅", "办公椅", "桌子", "升降桌", "书桌", "床品", "枕头", "被子", "床垫",
            "灯具", "台灯", "屏幕挂灯", "挂灯", "落地灯", "氛围灯",
            "锅具", "水杯", "保温杯", "杯壶", "收纳", "收纳盒", "家纺", "餐具",
            "home", "furniture", "living", "chair", "desk", "lamp", "lighting", "household",
        )
        register(
            "服饰",
            "服装", "衣服", "衣物", "穿搭", "鞋靴", "鞋子", "鞋类", "运动鞋", "跑鞋", "球鞋",
            "皮鞋", "靴子", "凉鞋", "拖鞋", "上衣", "外套", "冲锋衣", "羽绒服", "夹克",
            "卫衣", "毛衣", "衬衫", "t恤", "裤子", "裤装", "牛仔裤", "运动裤", "裙装",
            "内衣", "袜子", "帽子", "围巾", "手套", "腰带", "眼镜", "太阳镜", "墨镜",
            "clothing", "clothes", "apparel", "fashion", "shoes", "footwear", "sneakers",
        )
        register(
            "箱包",
            "包袋", "背包", "双肩包", "单肩包", "斜挎包", "通勤包", "电脑包", "摄影包", "相机包",
            "手提包", "托特包", "腰包", "胸包", "行李箱", "拉杆箱", "登机箱", "旅行箱",
            "钱包", "卡包", "收纳包", "饰品", "首饰", "配饰", "项链", "戒指", "手链", "耳环",
            "bag", "bags", "backpack", "luggage", "suitcase", "wallet", "jewelry",
        )
        register(
            "个护",
            "个人护理", "美妆", "护肤", "护肤品", "化妆品", "彩妆", "香水", "香氛",
            "口腔护理", "电动牙刷", "冲牙器", "剃须刀", "电动剃须刀", "脱毛仪",
            "美容仪", "洁面仪", "理发器", "卷发棒", "直发器", "洗护", "防晒", "面霜", "精华", "口红",
            "beauty", "skincare", "cosmetics", "perfume", "personalcare", "grooming",
        )
        register(
            "户外",
            "运动", "体育", "健身", "露营", "帐篷", "睡袋", "登山", "徒步", "骑行",
            "自行车", "公路车", "山地车", "折叠车", "滑板", "球拍", "羽毛球拍", "网球拍",
            "滑雪", "钓鱼", "渔具", "瑜伽", "哑铃", "跑步机",
            "outdoor", "outdoors", "sports", "sport", "fitness", "camping", "cycling", "bike", "bicycle",
        )
        register(
            "文具",
            "图书", "书籍", "书本", "读物", "漫画", "杂志", "办公", "文具办公",
            "文创", "手账", "钢笔", "墨水", "画材", "桌搭", "摆件",
            "stationery", "book", "books", "office",
        )
        register(
            "其他",
            "其它", "杂项", "杂物", "综合", "other", "others", "misc", "miscellaneous",
        )
    }

    /** 获取分类所属的视觉分组（自定义分类统一归入 [CategoryVisualGroup.OTHER]）。 */
    fun visualGroupOf(category: Category): CategoryVisualGroup {
        category.uuid.toIntOrNull()?.let { id ->
            BUILT_IN_BY_ID[id]?.let { return it.group }
        }
        BUILT_IN_BY_NAME[category.name.trim()]?.let { return it.group }
        return CategoryVisualGroup.OTHER
    }

    /** 分类解析结果：复用现有、受控新建、或判定无效。 */
    sealed interface CategoryResolution {
        data class MatchExisting(val category: Category) : CategoryResolution
        data class CreateNew(val normalizedName: String) : CategoryResolution
        data object Invalid : CategoryResolution
    }

    /**
     * 4 层防爆炸分类解析器。
     * - [rawName]：LLM 或用户输入原始分类名；
     * - [existingCategories]：本地库已有分类全表；
     * - [allowCreate]：是否允许在未命中现有分类且通过合法性校验时新建分类。
     */
    fun resolve(
        rawName: String?,
        existingCategories: List<Category>,
        allowCreate: Boolean = true,
    ): CategoryResolution {
        val cleaned = cleanLexical(rawName) ?: return CategoryResolution.Invalid
        val cleanedLower = cleaned.lowercase()
        if (cleanedLower in BLACKLIST_WORDS) return CategoryResolution.Invalid

        // 0. 优先：现有库对清洗后原文精确匹配（忽略大小写）
        findExactExisting(cleaned, existingCategories)?.let {
            return CategoryResolution.MatchExisting(it)
        }

        // 1. 词形清洗：剥离冗余后缀（如 "宠物用品" -> "宠物"、"摄影器材" -> "摄影"）
        val stripped = stripRedundantSuffix(cleaned)
        val strippedLower = stripped.lowercase()
        if (strippedLower in BLACKLIST_WORDS) return CategoryResolution.Invalid

        // 2. 高频同义词词典对齐（先后尝试原文与去后缀词根）
        val canonicalBuiltIn = SYNONYM_TO_BUILT_IN_NAME[cleanedLower]
            ?: SYNONYM_TO_BUILT_IN_NAME[strippedLower]
        if (canonicalBuiltIn != null) {
            findExistingForBuiltInName(canonicalBuiltIn, existingCategories)?.let {
                return CategoryResolution.MatchExisting(it)
            }
            return if (allowCreate) {
                CategoryResolution.CreateNew(canonicalBuiltIn)
            } else {
                CategoryResolution.Invalid
            }
        }

        // 3. 现有库模糊碰撞检测：去后缀精确匹配 + 2 字词根前后缀去重
        findExactExisting(stripped, existingCategories)?.let {
            return CategoryResolution.MatchExisting(it)
        }
        findRootCollisionExisting(stripped, existingCategories)?.let {
            return CategoryResolution.MatchExisting(it)
        }

        // 3.5 若原始文本含斜杠/顿号（如 "耳机/音箱"、"相机、镜头"），拆段尝试命中同义词或现有分类
        if (rawName != null && rawName.any { it == '/' || it == '、' || it == '|' || it == '／' }) {
            val segments = rawName.split('/', '、', '|', '／')
            for (seg in segments) {
                val segCleaned = cleanLexical(seg) ?: continue
                val segStripped = stripRedundantSuffix(segCleaned)
                findExactExisting(segCleaned, existingCategories)?.let {
                    return CategoryResolution.MatchExisting(it)
                }
                val segBuiltIn = SYNONYM_TO_BUILT_IN_NAME[segCleaned.lowercase()]
                    ?: SYNONYM_TO_BUILT_IN_NAME[segStripped.lowercase()]
                if (segBuiltIn != null) {
                    findExistingForBuiltInName(segBuiltIn, existingCategories)?.let {
                        return CategoryResolution.MatchExisting(it)
                    }
                }
                findExactExisting(segStripped, existingCategories)?.let {
                    return CategoryResolution.MatchExisting(it)
                }
            }
        }

        // 4. 命名合法性硬校验（新建分类防爆炸）
        if (!allowCreate) return CategoryResolution.Invalid
        if (!isValidNewCategoryName(stripped)) return CategoryResolution.Invalid

        return CategoryResolution.CreateNew(stripped)
    }

    private fun cleanLexical(rawName: String?): String? {
        if (rawName.isNullOrBlank()) return null
        val sb = StringBuilder(rawName.length)
        for (ch in rawName.trim()) {
            when {
                ch in '\u4E00'..'\u9FFF' -> sb.append(ch)
                ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' -> sb.append(ch)
                ch == ' ' -> sb.append(' ')
                else -> Unit // 剥离标点、斜杠、括号、中点等噪声字符
            }
        }
        val collapsed = sb.toString().replace(MULTI_SPACE_REGEX, " ").trim()
        if (collapsed.isEmpty()) return null
        // 中文分类去掉多余内部空格（如 "蓝牙 耳机" -> "蓝牙耳机"）
        val hasCjk = collapsed.any { it in '\u4E00'..'\u9FFF' }
        val normalized = if (hasCjk) collapsed.replace(" ", "") else collapsed
        return normalized.ifEmpty { null }
    }

    private fun stripRedundantSuffix(text: String): String {
        var current = text
        for (suffix in REDUNDANT_SUFFIXES) {
            if (current.endsWith(suffix) && current.length - suffix.length >= 2) {
                current = current.removeSuffix(suffix)
                break
            }
        }
        return current
    }

    private fun findExactExisting(candidate: String, existing: List<Category>): Category? =
        existing.firstOrNull { it.name.trim().equals(candidate, ignoreCase = true) }

    private fun findExistingForBuiltInName(builtInName: String, existing: List<Category>): Category? {
        findExactExisting(builtInName, existing)?.let { return it }
        val spec = BUILT_IN_BY_NAME[builtInName] ?: return null
        val idStr = spec.id.toString()
        return existing.firstOrNull { it.uuid == idStr }
    }

    private fun findRootCollisionExisting(candidate: String, existing: List<Category>): Category? {
        if (candidate.length < 2) return null
        val candidateIsCjk = candidate.all { it in '\u4E00'..'\u9FFF' }
        if (!candidateIsCjk) return null

        // 优先匹配更具体的分类（排除笼统的 "其他" 与 "数码"）
        val matchable = existing.filter { cat ->
            val name = cat.name.trim()
            name.length >= 2 &&
                name != "其他" &&
                name != "数码" &&
                name.all { it in '\u4E00'..'\u9FFF' }
        }.sortedByDescending { it.name.trim().length }

        for (cat in matchable) {
            val existingName = cat.name.trim()
            if (candidate.startsWith(existingName) || candidate.endsWith(existingName)) {
                return cat
            }
            if (existingName.startsWith(candidate) && candidate.length >= 2) {
                return cat
            }
        }
        return null
    }

    private fun isValidNewCategoryName(candidate: String): Boolean {
        val lower = candidate.lowercase()
        if (lower in BLACKLIST_WORDS) return false
        if (BrandNormalizer.isKnownBrand(candidate)) return false
        if (BrandNormalizer.startsWithKnownBrand(candidate)) return false

        val allCjk = candidate.all { it in '\u4E00'..'\u9FFF' }
        if (allCjk) {
            return candidate.length in 2..4
        }

        val allLatin = candidate.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == ' ' }
        if (allLatin) {
            val letterCount = candidate.count { it in 'a'..'z' || it in 'A'..'Z' }
            return candidate.length in 2..12 &&
                letterCount >= 2 &&
                (candidate.first() in 'a'..'z' || candidate.first() in 'A'..'Z')
        }

        return false
    }

    private val MULTI_SPACE_REGEX = Regex("\\s+")
}

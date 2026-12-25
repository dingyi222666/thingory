package com.thingory.shared.domain

/**
 * 品牌与型号双层归一化引擎（国际英文 + 国产中文双向品牌词典 + 库内对齐 + 型号去品牌前缀）。
 *
 * - 国际英文心智品牌统一标准英文大小写（如 `苹果 / apple` -> `"Apple"`，`索尼 / sony` -> `"Sony"`）；
 * - 国产原生中文心智品牌统一标准中文（如 `xiaomi / mi` -> `"小米"`，`dji` -> `"大疆"`）；
 * - 双语互搜：[brandMatchesQuery] 同时匹配规范名与全部别名（搜 `"苹果"` 命中 `"Apple"`，搜 `"xiaomi"` 命中 `"小米"`）。
 */
object BrandNormalizer {

    private val PLACEHOLDER_WORDS: Set<String> = setOf(
        "无",
        "暂无",
        "未知",
        "未填写",
        "其他",
        "其它",
        "默认",
        "不详",
        "杂牌",
        "无品牌",
        "自营",
        "none",
        "null",
        "nil",
        "na",
        "n/a",
        "unknown",
        "other",
        "default",
        "-",
        "--",
        "—",
    )

    /**
     * 内置 Top 140+ 国际英文与国产中文双向品牌别名表。
     * key = 规范展示名；value = 该品牌的别名集合（含大小写、中英文、简称）。
     */
    private val CANONICAL_TO_ALIASES: Map<String, List<String>> = linkedMapOf(
        // ---- 国际数码 / 电脑 / 外设 / 影像 / 音频 ----
        "Apple" to listOf("Apple", "苹果", "apple", "apple inc", "apple inc.", "苹果公司"),
        "Sony" to listOf("Sony", "索尼", "sony", "sony corporation"),
        "Dell" to listOf("Dell", "戴尔", "dell", "dell technologies"),
        "Alienware" to listOf("Alienware", "外星人", "alienware"),
        "LG" to listOf("LG", "乐金", "lg", "lg electronics", "lg电子"),
        "Logitech" to listOf("Logitech", "罗技", "logitech", "logi", "logitech g", "罗技g"),
        "Samsung" to listOf("Samsung", "三星", "samsung", "samsung electronics"),
        "Nintendo" to listOf("Nintendo", "任天堂", "nintendo"),
        "Dyson" to listOf("Dyson", "戴森", "dyson"),
        "ASUS" to listOf("ASUS", "华硕", "asus", "asustek"),
        "ROG" to listOf("ROG", "玩家国度", "rog", "败家之眼", "republic of gamers"),
        "MSI" to listOf("MSI", "微星", "msi"),
        "Gigabyte" to listOf("Gigabyte", "技嘉", "gigabyte"),
        "Acer" to listOf("Acer", "宏碁", "宏基", "acer"),
        "HP" to listOf("HP", "惠普", "hp", "hewlett-packard", "hewlett packard"),
        "Microsoft" to listOf("Microsoft", "微软", "microsoft"),
        "Google" to listOf("Google", "谷歌", "google"),
        "Amazon" to listOf("Amazon", "亚马逊", "amazon"),
        "Meta" to listOf("Meta", "meta", "oculus"),
        "Valve" to listOf("Valve", "valve", "v社"),
        "BenQ" to listOf("BenQ", "明基", "benq"),
        "AOC" to listOf("AOC", "冠捷", "aoc"),
        "ViewSonic" to listOf("ViewSonic", "优派", "viewsonic"),
        "Bose" to listOf("Bose", "博士", "bose"),
        "Sennheiser" to listOf("Sennheiser", "森海塞尔", "声海", "sennheiser"),
        "Audio-Technica" to listOf("Audio-Technica", "铁三角", "audio-technica", "audiotechnica"),
        "B&O" to listOf("B&O", "bang & olufsen", "bang&olufsen", "b&o", "铂傲"),
        "Bowers & Wilkins" to listOf("Bowers & Wilkins", "宝华韦健", "bowers & wilkins", "b&w"),
        "JBL" to listOf("JBL", "jbl"),
        "Marshall" to listOf("Marshall", "马歇尔", "marshall"),
        "Sonos" to listOf("Sonos", "搜诺思", "sonos"),
        "Harman Kardon" to listOf("Harman Kardon", "哈曼卡顿", "harman kardon", "harmankardon"),
        "Beats" to listOf("Beats", "beats", "beats by dre"),
        "Shure" to listOf("Shure", "舒尔", "shure"),
        "Yamaha" to listOf("Yamaha", "雅马哈", "yamaha"),
        "Beyerdynamic" to listOf("Beyerdynamic", "拜雅", "拜亚动力", "beyerdynamic"),
        "Focal" to listOf("Focal", "劲浪", "focal"),
        "KEF" to listOf("KEF", "kef"),
        "Canon" to listOf("Canon", "佳能", "canon"),
        "Nikon" to listOf("Nikon", "尼康", "nikon"),
        "Fujifilm" to listOf("Fujifilm", "富士", "富士胶片", "fujifilm", "fuji"),
        "Leica" to listOf("Leica", "徕卡", "莱卡", "leica"),
        "Hasselblad" to listOf("Hasselblad", "哈苏", "hasselblad"),
        "Sigma" to listOf("Sigma", "适马", "sigma"),
        "Tamron" to listOf("Tamron", "腾龙", "tamron"),
        "Ricoh" to listOf("Ricoh", "理光", "ricoh"),
        "GoPro" to listOf("GoPro", "gopro", "狗扑"),
        "OM System" to listOf("OM System", "奥之心", "奥林巴斯", "olympus", "om system", "omsystem"),
        "Keychron" to listOf("Keychron", "渴创", "keychron"),
        "HHKB" to listOf("HHKB", "hhkb", "happy hacking keyboard"),
        "Filco" to listOf("Filco", "斐尔可", "filco"),
        "Leopold" to listOf("Leopold", "利奥博德", "leopold"),
        "Razer" to listOf("Razer", "雷蛇", "razer"),
        "SteelSeries" to listOf("SteelSeries", "赛睿", "steelseries"),
        "Corsair" to listOf("Corsair", "海盗船", "美商海盗船", "corsair"),
        "HyperX" to listOf("HyperX", "极度未知", "hyperx"),
        "Cherry" to listOf("Cherry", "樱桃", "cherry"),
        "Wacom" to listOf("Wacom", "和冠", "wacom"),
        "Elgato" to listOf("Elgato", "elgato"),
        "Belkin" to listOf("Belkin", "贝尔金", "belkin"),
        "CalDigit" to listOf("CalDigit", "caldigit"),
        "Satechi" to listOf("Satechi", "satechi"),
        "SanDisk" to listOf("SanDisk", "闪迪", "sandisk"),
        "Western Digital" to listOf("Western Digital", "西部数据", "西数", "western digital", "wd"),
        "Seagate" to listOf("Seagate", "希捷", "seagate"),
        "Kingston" to listOf("Kingston", "金士顿", "kingston"),
        "Crucial" to listOf("Crucial", "英睿达", "crucial"),
        "Kioxia" to listOf("Kioxia", "铠侠", "东芝存储", "kioxia"),
        "Synology" to listOf("Synology", "群晖", "synology"),
        "QNAP" to listOf("QNAP", "威联通", "qnap"),
        "Intel" to listOf("Intel", "英特尔", "intel"),
        "AMD" to listOf("AMD", "超威", "amd"),
        "NVIDIA" to listOf("NVIDIA", "英伟达", "nvidia"),
        "Garmin" to listOf("Garmin", "佳明", "garmin"),
        "Casio" to listOf("Casio", "卡西欧", "casio"),
        "Seiko" to listOf("Seiko", "精工", "seiko"),
        "Citizen" to listOf("Citizen", "西铁城", "citizen"),
        "Tissot" to listOf("Tissot", "天梭", "tissot"),
        "Rolex" to listOf("Rolex", "劳力士", "rolex"),
        "Omega" to listOf("Omega", "欧米茄", "omega"),

        // ---- 国际家电 / 家居 / 服饰 / 户外 / 箱包 / 个护 / 文具 ----
        "Philips" to listOf("Philips", "飞利浦", "philips"),
        "Braun" to listOf("Braun", "博朗", "braun"),
        "Panasonic" to listOf("Panasonic", "松下", "panasonic"),
        "Sharp" to listOf("Sharp", "夏普", "sharp"),
        "Toshiba" to listOf("Toshiba", "东芝", "toshiba"),
        "Siemens" to listOf("Siemens", "西门子", "siemens"),
        "Bosch" to listOf("Bosch", "博世", "bosch"),
        "DeLonghi" to listOf("DeLonghi", "德龙", "delonghi", "de'longhi"),
        "Nespresso" to listOf("Nespresso", "奈斯派索", "nespresso"),
        "Breville" to listOf("Breville", "铂富", "breville"),
        "BALMUDA" to listOf("BALMUDA", "巴慕达", "balmuda"),
        "Zojirushi" to listOf("Zojirushi", "象印", "zojirushi"),
        "Tiger" to listOf("Tiger", "虎牌", "tiger"),
        "Thermos" to listOf("Thermos", "膳魔师", "thermos"),
        "Stanley" to listOf("Stanley", "史丹利", "stanley"),
        "Herman Miller" to listOf("Herman Miller", "赫曼米勒", "herman miller", "hermanmiller"),
        "Steelcase" to listOf("Steelcase", "世楷", "steelcase"),
        "IKEA" to listOf("IKEA", "宜家", "ikea"),
        "MUJI" to listOf("MUJI", "无印良品", "muji"),
        "Nike" to listOf("Nike", "耐克", "nike"),
        "Adidas" to listOf("Adidas", "阿迪达斯", "阿迪", "adidas"),
        "New Balance" to listOf("New Balance", "新百伦", "new balance", "newbalance"),
        "ASICS" to listOf("ASICS", "亚瑟士", "asics"),
        "Salomon" to listOf("Salomon", "萨洛蒙", "所罗门", "salomon"),
        "HOKA" to listOf("HOKA", "hoka", "hoka one one"),
        "On" to listOf("On", "昂跑", "on running", "onrunning"),
        "PUMA" to listOf("PUMA", "彪马", "puma"),
        "Converse" to listOf("Converse", "匡威", "converse"),
        "Vans" to listOf("Vans", "万斯", "vans"),
        "Arc'teryx" to listOf("Arc'teryx", "始祖鸟", "arcteryx", "arc'teryx"),
        "Patagonia" to listOf("Patagonia", "巴塔哥尼亚", "巴塔", "patagonia"),
        "The North Face" to listOf("The North Face", "北面", "乐斯菲斯", "the north face", "thenorthface", "tnf"),
        "Columbia" to listOf("Columbia", "哥伦比亚", "columbia"),
        "Montbell" to listOf("Montbell", "蒙贝欧", "montbell", "mont-bell"),
        "Snow Peak" to listOf("Snow Peak", "雪峰", "snow peak", "snowpeak"),
        "Peak Design" to listOf("Peak Design", "巅峰设计", "peak design", "peakdesign"),
        "Rimowa" to listOf("Rimowa", "日默瓦", "rimowa"),
        "Samsonite" to listOf("Samsonite", "新秀丽", "samsonite"),
        "TUMI" to listOf("TUMI", "途明", "tumi"),
        "Osprey" to listOf("Osprey", "小鹰", "osprey"),
        "Mystery Ranch" to listOf("Mystery Ranch", "神秘农场", "mystery ranch", "mysteryranch"),
        "Bellroy" to listOf("Bellroy", "bellroy"),
        "Porter" to listOf("Porter", "吉田包", "porter"),
        "Lululemon" to listOf("Lululemon", "露露乐蒙", "lululemon"),
        "Ralph Lauren" to listOf("Ralph Lauren", "拉夫劳伦", "ralph lauren", "ralphlauren"),
        "Zara" to listOf("Zara", "飒拉", "zara"),
        "Lamy" to listOf("Lamy", "凌美", "lamy"),
        "Pilot" to listOf("Pilot", "百乐", "pilot"),
        "Montblanc" to listOf("Montblanc", "万宝龙", "montblanc"),
        "LEGO" to listOf("LEGO", "乐高", "lego"),
        "Brompton" to listOf("Brompton", "小布", "brompton"),
        "Specialized" to listOf("Specialized", "闪电", "specialized"),
        "Trek" to listOf("Trek", "崔克", "trek"),
        "Giant" to listOf("Giant", "捷安特", "giant"),
        "Yonex" to listOf("Yonex", "尤尼克斯", "yonex"),
        "Wilson" to listOf("Wilson", "威尔胜", "wilson"),
        "Oral-B" to listOf("Oral-B", "欧乐b", "欧乐B", "oral-b", "oralb"),
        "L'Oreal" to listOf("L'Oreal", "欧莱雅", "loreal", "l'oreal", "l'oréal"),
        "SK-II" to listOf("SK-II", "sk-ii", "skii", "sk2"),
        "Estee Lauder" to listOf("Estee Lauder", "雅诗兰黛", "estee lauder", "estée lauder", "esteelauder"),
        "La Mer" to listOf("La Mer", "海蓝之谜", "la mer", "lamer"),
        "Aesop" to listOf("Aesop", "伊索", "aesop"),
        "Jo Malone" to listOf("Jo Malone", "祖玛珑", "祖马龙", "jo malone", "jomalone"),
        "Diptyque" to listOf("Diptyque", "蒂普提克", "diptyque"),
        "Byredo" to listOf("Byredo", "柏芮朵", "byredo"),

        // ---- 国产及中文心智主流品牌 ----
        "小米" to listOf("小米", "xiaomi", "mi", "小米科技"),
        "米家" to listOf("米家", "mijia"),
        "Redmi" to listOf("Redmi", "红米", "redmi"),
        "华为" to listOf("华为", "huawei"),
        "荣耀" to listOf("荣耀", "honor"),
        "OPPO" to listOf("OPPO", "oppo", "欧珀"),
        "一加" to listOf("一加", "oneplus", "1+"),
        "realme" to listOf("realme", "真我"),
        "vivo" to listOf("vivo", "维沃"),
        "iQOO" to listOf("iQOO", "iqoo", "爱酷"),
        "魅族" to listOf("魅族", "meizu"),
        "努比亚" to listOf("努比亚", "nubia"),
        "红魔" to listOf("红魔", "redmagic", "red magic"),
        "大疆" to listOf("大疆", "dji", "大疆创新"),
        "联想" to listOf("联想", "lenovo"),
        "绿联" to listOf("绿联", "ugreen"),
        "安克" to listOf("安克", "anker"),
        "影石 Insta360" to listOf("影石 Insta360", "影石", "insta360", "影石insta360"),
        "倍思" to listOf("倍思", "baseus"),
        "酷态科" to listOf("酷态科", "cuktech"),
        "紫米" to listOf("紫米", "zmi"),
        "韶音" to listOf("韶音", "shokz", "aftershokz"),
        "漫步者" to listOf("漫步者", "edifier"),
        "水月雨" to listOf("水月雨", "moondrop"),
        "飞傲" to listOf("飞傲", "fiio"),
        "极米" to listOf("极米", "xgimi"),
        "坚果" to listOf("坚果", "jmgo"),
        "当贝" to listOf("当贝", "dangbei"),
        "追觅" to listOf("追觅", "dreame"),
        "石头" to listOf("石头", "石头科技", "roborock"),
        "科沃斯" to listOf("科沃斯", "ecovacs"),
        "添可" to listOf("添可", "tineco"),
        "云鲸" to listOf("云鲸", "narwal"),
        "美的" to listOf("美的", "midea"),
        "格力" to listOf("格力", "gree"),
        "海尔" to listOf("海尔", "haier"),
        "卡萨帝" to listOf("卡萨帝", "casarte"),
        "海信" to listOf("海信", "hisense"),
        "TCL" to listOf("TCL", "tcl"),
        "创维" to listOf("创维", "skyworth"),
        "九阳" to listOf("九阳", "joyoung"),
        "苏泊尔" to listOf("苏泊尔", "supor"),
        "小熊" to listOf("小熊", "小熊电器"),
        "徕芬" to listOf("徕芬", "laifen"),
        "飞科" to listOf("飞科", "flyco"),
        "usmile" to listOf("usmile", "笑容加"),
        "素士" to listOf("素士", "soocas"),
        "优衣库" to listOf("优衣库", "uniqlo"),
        "迪卡侬" to listOf("迪卡侬", "decathlon"),
        "李宁" to listOf("李宁", "lining", "li-ning"),
        "安踏" to listOf("安踏", "anta"),
        "凯乐石" to listOf("凯乐石", "kailas"),
        "牧高笛" to listOf("牧高笛", "mobigarden", "mobi garden"),
        "挪客" to listOf("挪客", "naturehike"),
        "伯希和" to listOf("伯希和", "pelliot"),
        "波司登" to listOf("波司登", "bosideng"),
        "蕉下" to listOf("蕉下", "beneunder"),
        "泡泡玛特" to listOf("泡泡玛特", "pop mart", "popmart"),
        "致态" to listOf("致态", "zhitai"),
        "雷克沙" to listOf("雷克沙", "lexar"),
        "极空间" to listOf("极空间", "zspace"),
        "中兴" to listOf("中兴", "zte"),
        "普联" to listOf("普联", "tp-link", "tplink"),
        "华米" to listOf("华米", "amazfit", "跃我"),
        "斯莫格" to listOf("斯莫格", "smallrig"),
        "神牛" to listOf("神牛", "godox"),
        "智云" to listOf("智云", "zhiyun"),
        "飞宇" to listOf("飞宇", "feiyu", "feiyutech"),
        "文石" to listOf("文石", "boox", "onyx", "onyx boox"),
        "掌阅" to listOf("掌阅", "ireader"),
        "汉王" to listOf("汉王", "hanvon"),
        "科大讯飞" to listOf("科大讯飞", "讯飞", "iflytek"),
        "迈从" to listOf("迈从", "mchose"),
        "腹灵" to listOf("腹灵", "fl esports", "flesports"),
        "宁芝" to listOf("宁芝", "niz"),
        "雷柏" to listOf("雷柏", "rapoo"),
        "达尔优" to listOf("达尔优", "dareu"),
        "北通" to listOf("北通", "beitong"),
        "飞智" to listOf("飞智", "flydigi"),
        "八位堂" to listOf("八位堂", "8bitdo"),
        "盖世小鸡" to listOf("盖世小鸡", "小鸡", "gamesir"),
        "泰坦军团" to listOf("泰坦军团", "titan army"),
        "HKC" to listOf("HKC", "hkc", "惠科"),
        "KTC" to listOf("KTC", "ktc", "康冠"),
        "SANC" to listOf("SANC", "sanc", "盛色"),
        "西昊" to listOf("西昊", "sihoo"),
        "保友" to listOf("保友", "ergonor"),
        "永艺" to listOf("永艺", "yongyi"),
        "黑白调" to listOf("黑白调", "hbada"),
        "乐歌" to listOf("乐歌", "loctek"),
        "绿米" to listOf("绿米", "aqara"),
        "易来" to listOf("易来", "yeelight"),
        "公牛" to listOf("公牛", "公牛电器"),
        "闪极" to listOf("闪极", "sharge", "shargeek"),
        "摩米士" to listOf("摩米士", "momax"),
        "品胜" to listOf("品胜", "pisen"),
        "罗马仕" to listOf("罗马仕", "romoss"),
        "图拉斯" to listOf("图拉斯", "torras"),
        "网易严选" to listOf("网易严选", "yanxuan"),
        "得力" to listOf("得力", "deli"),
        "晨光" to listOf("晨光", "m&g"),
        "三顿半" to listOf("三顿半", "saturnbird"),
        "泰摩" to listOf("泰摩", "timemore"),
        "柏翠" to listOf("柏翠", "petrus"),
    )

    private val ALIAS_KEY_TO_CANONICAL: Map<String, String> = buildMap {
        CANONICAL_TO_ALIASES.forEach { (canonical, aliases) ->
            put(normalizeKey(canonical), canonical)
            aliases.forEach { alias ->
                val key = normalizeKey(alias)
                if (key.isNotEmpty()) {
                    put(key, canonical)
                }
            }
        }
    }

    private val CANONICAL_ALIAS_SET: Map<String, Set<String>> = CANONICAL_TO_ALIASES.mapValues { (k, list) ->
        (listOf(k) + list).toSet()
    }

    /**
     * 规范化品牌名称：
     * 1. 清洗空白/括号并过滤占位词；
     * 2. 优先命中内置双向别名表（含电商双语串如 `"戴尔（DELL）"`、`"Sony/索尼"`）；
     * 3. 其次按归一化 key 对齐 [existingBrands] 避免长尾品牌大小写分裂；
     * 4. 其余原样返回清洗后文本。
     */
    fun normalizeBrand(raw: String?, existingBrands: Collection<String> = emptyList()): String? {
        val cleaned = cleanRawText(raw) ?: return null
        if (isPlaceholder(cleaned)) return null

        val directKey = normalizeKey(cleaned)
        if (directKey.isEmpty()) return null
        ALIAS_KEY_TO_CANONICAL[directKey]?.let { return it }

        // 兼容电商常见双语品牌写法，如 "戴尔（DELL）"、"Sony/索尼"、"罗技 Logitech"
        val tokens = splitBilingualBrandTokens(cleaned)
        if (tokens.size in 2..3) {
            for (token in tokens) {
                val tokenKey = normalizeKey(token)
                if (tokenKey.isNotEmpty()) {
                    ALIAS_KEY_TO_CANONICAL[tokenKey]?.let { return it }
                }
            }
        }

        if (existingBrands.isNotEmpty()) {
            val existingByKey = LinkedHashMap<String, String>(existingBrands.size)
            for (existing in existingBrands) {
                val trimmed = existing.trim()
                if (trimmed.isEmpty()) continue
                val key = normalizeKey(trimmed)
                if (key.isNotEmpty() && key !in existingByKey) {
                    existingByKey[key] = trimmed
                }
            }
            existingByKey[directKey]?.let { return it }
        }

        return cleaned
    }

    /**
     * 规范化型号文本：清洗首尾空白，自动剥离开头重复的 [normalizedBrand] 或其别名。
     * 例如：`brand = "Sony", rawModel = "Sony WH-1000XM5"` -> `"WH-1000XM5"`。
     */
    fun normalizeModel(rawModel: String?, normalizedBrand: String?): String? {
        var current = cleanRawText(rawModel) ?: return null
        if (isPlaceholder(current)) return null

        val brand = normalizedBrand?.trim()?.takeIf { it.isNotEmpty() }
        if (brand != null) {
            val aliases = aliasesFor(brand)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .sortedByDescending { it.length }

            val currentKey = normalizeKey(current)
            if (currentKey.isEmpty() || aliases.any { normalizeKey(it) == currentKey }) {
                return null
            }

            // 最多剥离两轮（例如 "Sony 索尼 WH-1000XM5"）
            repeat(2) {
                val stripped = stripLeadingBrandPrefix(current, aliases)
                if (stripped == current) return@repeat
                current = stripped
            }
        }

        current = current.trimStart(' ', '-', '_', '/', '·', '•', ':', '：', '|', ',', '，').trim()
        if (current.isEmpty() || isPlaceholder(current)) return null
        return current
    }

    /** 返回品牌规范名 + 全部别名集合，供双语搜索与型号去重使用。 */
    fun aliasesFor(brand: String): Set<String> {
        val trimmed = brand.trim()
        if (trimmed.isEmpty()) return emptySet()
        val key = normalizeKey(trimmed)
        val canonical = ALIAS_KEY_TO_CANONICAL[key]
        return if (canonical != null) {
            CANONICAL_ALIAS_SET[canonical].orEmpty() + trimmed
        } else {
            setOf(trimmed)
        }
    }

    /**
     * 判断 [brand] 是否匹配用户输入搜索词 [query]（支持中英双向互搜，例如搜 `"苹果"` 命中 `"Apple"`，搜 `"xiaomi"` 命中 `"小米"`）。
     */
    fun brandMatchesQuery(brand: String?, query: String): Boolean {
        val b = brand?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val q = query.trim()
        if (q.isEmpty()) return true

        if (b.contains(q, ignoreCase = true)) return true

        val aliases = aliasesFor(b)
        if (aliases.any { it.contains(q, ignoreCase = true) }) return true

        val qKey = normalizeKey(q)
        if (qKey.isEmpty()) return false
        if (aliases.any { alias ->
                val aKey = normalizeKey(alias)
                aKey == qKey || (qKey.length >= 2 && aKey.contains(qKey))
            }
        ) {
            return true
        }

        val canonicalQuery = ALIAS_KEY_TO_CANONICAL[qKey]
        val canonicalBrand = ALIAS_KEY_TO_CANONICAL[normalizeKey(b)]
        return canonicalQuery != null && canonicalQuery == canonicalBrand
    }

    /** 判断给定文本是否为已知品牌名（供 [CategoryNormalizer] 拦截误把品牌当分类）。 */
    fun isKnownBrand(text: String): Boolean {
        val key = normalizeKey(text)
        return key.isNotEmpty() && key in ALIAS_KEY_TO_CANONICAL
    }

    /** 判断文本是否以已知品牌名开头（用于拦截如 `"苹果配件"`、`"索尼设备"` 等带品牌前缀的非法分类）。 */
    internal fun startsWithKnownBrand(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 3) return false
        val lower = trimmed.lowercase()
        for ((aliasKey, _) in ALIAS_KEY_TO_CANONICAL) {
            if (aliasKey.length < 2 || aliasKey.length >= lower.length) continue
            if (lower.startsWith(aliasKey)) {
                val remainder = lower.substring(aliasKey.length)
                // 若后接常见泛词后缀或非 ASCII 字母分隔，视为带品牌前缀的分类词
                val firstAliasChar = aliasKey.first()
                val nextChar = remainder.first()
                val cleanBoundary = !isAsciiLetter(firstAliasChar) || !isAsciiLetter(nextChar)
                if (cleanBoundary && remainder in BRAND_CATEGORY_SUFFIX_BLOCKLIST) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * 从历史实物识图备注文本（如 `"品牌：Sony · 型号：WH-1000XM5 · 颜色：黑色"`）中提取结构化品牌与型号。
     * 返回 `Pair(normalizedBrand, normalizedModel)`。
     */
    fun extractBrandModelFromLegacyNotes(notes: String?): Pair<String?, String?> {
        val text = notes?.trim()?.takeIf { it.isNotEmpty() } ?: return null to null
        val rawBrand = extractLabeledValue(text, "品牌")
        val rawModel = extractLabeledValue(text, "型号")
        val brand = normalizeBrand(rawBrand)
        val model = normalizeModel(rawModel, brand)
        return brand to model
    }

    private fun extractLabeledValue(text: String, label: String): String? {
        val prefixes = listOf("$label：", "$label:")
        for (prefix in prefixes) {
            val startIdx = text.indexOf(prefix)
            if (startIdx < 0) continue
            val valueStart = startIdx + prefix.length
            if (valueStart >= text.length) continue
            var endIdx = text.length
            for (i in valueStart until text.length) {
                val ch = text[i]
                if (ch == '·' || ch == '•' || ch == '|' || ch == '\n' || ch == '\r' || ch == ';' || ch == '；') {
                    endIdx = i
                    break
                }
            }
            val value = text.substring(valueStart, endIdx).trim()
            if (value.isNotEmpty()) return value
        }
        return null
    }

    private fun stripLeadingBrandPrefix(text: String, sortedAliases: List<String>): String {
        val trimmed = text.trim()
        val lower = trimmed.lowercase()
        for (alias in sortedAliases) {
            val aliasLower = alias.lowercase()
            if (lower.length <= aliasLower.length) continue
            if (!lower.startsWith(aliasLower)) continue
            val nextChar = trimmed[aliasLower.length]
            val aliasEndsAscii = isAsciiLetter(aliasLower.last())
            val nextIsAscii = isAsciiLetter(nextChar)
            // 避免英文短品牌把正常单词截断（例如 On 不应截断 OnePlus）
            if (aliasEndsAscii && nextIsAscii) continue
            val rest = trimmed.substring(aliasLower.length)
                .trimStart(' ', '-', '_', '/', '·', '•', ':', '：', '|', '）', ')', '】', ']')
                .trim()
            if (rest.isNotEmpty()) return rest
        }
        return trimmed
    }

    private fun splitBilingualBrandTokens(text: String): List<String> =
        text.split('/', '|', '(', ')', '（', '）', '·', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun cleanRawText(raw: String?): String? {
        val collapsed = raw
            ?.trim()
            ?.trim('【', '】', '[', ']', '「', '」', '"', '\'', '“', '”')
            ?.replace(MULTI_SPACE_REGEX, " ")
            ?.trim()
            ?: return null
        return collapsed.ifEmpty { null }
    }

    private fun isPlaceholder(text: String): Boolean =
        text.lowercase() in PLACEHOLDER_WORDS

    private fun normalizeKey(text: String): String = buildString(text.length) {
        for (ch in text.lowercase()) {
            when {
                ch.isLetterOrDigit() -> append(ch)
                ch == '+' || ch == '&' -> append(ch)
                else -> Unit
            }
        }
    }

    private fun isAsciiLetter(ch: Char): Boolean = ch in 'a'..'z' || ch in 'A'..'Z'

    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val BRAND_CATEGORY_SUFFIX_BLOCKLIST: Set<String> = setOf(
        "配件",
        "生态",
        "周边",
        "系列",
        "全家桶",
        "产品",
        "设备",
        "用品",
        "专用",
        "数码",
        "家电",
        "硬件",
        "外设",
    )
}

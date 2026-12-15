package com.march.medrecord.ocr

/**
 * OCR 文本 → 6 个业务字段的**规则抽取器**（v1.1）。
 *
 * 设计原则（用户原话"条目文字内容直接从照片上获取"；三月任务书第 4 项）：
 * - 纯规则、纯 Kotlin，可单测；不依赖 Android / ML Kit。
 * - 识别不出就返回 null —— **绝不编造**，表单留空让用户手填。
 * - 只从 OCR 行文本里取，不跨行猜。
 *
 * 字段与 [com.march.medrecord.data.Medicine] 一致：
 * name / manufacturer / dosePerUnit / packTotal / usageMethod / usageDosage
 */
object OcrFieldExtractor {

    data class Fields(
        val name: String? = null,
        val manufacturer: String? = null,
        val dosePerUnit: String? = null,
        val packTotal: String? = null,
        val usageMethod: String? = null,
        val usageDosage: String? = null
    )

    private val NAME_PREFIX =
        Regex("""^(药品名称|通用名称|商品名称|药品名|药名|名称)\s*[:：]\s*""")

    private val MANUFACTURER_PREFIX =
        Regex("""^(生产厂家|生产企业|生产企业名称|上市许可持有人|委托生产企业|厂家|制造商)\s*[:：]\s*""")

    private val USAGE_PREFIX = Regex("""^(用法用量|用法与用量|用法|用量)\s*[:：]\s*""")

    private val MANUFACTURER_KEYWORDS = listOf(
        "制药", "药业", "医药", "生物", "集团", "有限公司", "有限责任公司", "股份公司", "厂"
    )

    /** 长词在前，避免"静脉滴注"被"注射"抢先命中 */
    private val USAGE_METHODS = listOf(
        "静脉滴注", "静脉注射", "肌肉注射", "肌内注射", "皮下注射", "雾化吸入",
        "舌下含服", "滴眼", "滴耳", "滴鼻", "鼻用", "喷雾", "涂抹", "嚼服", "冲服",
        "吞服", "含服", "舌下", "口服", "外用", "注射", "吸入"
    )

    private val DOSE_UNIT = "(?:mg|MG|mcg|μg|ug|µg|g|G|ml|mL|ML|IU|iu|万单位|微克|毫克|毫升|单位)"
    private val DOSE_REGEX = Regex("""(\d+(?:\.\d+)?)\s*($DOSE_UNIT)""")

    private val PACK_UNITS = "(?:片|粒|袋|支|瓶|盒|板|包|丸|贴)"
    private val PACK_TIMES_REGEX = Regex("""[×xX*]\s*(\d+)\s*($PACK_UNITS)""")
    private val PACK_PER_BOX_REGEX =
        Regex("""(?:每盒|每包装|一盒|/盒|装)\s*[:：]?\s*(\d+)\s*($PACK_UNITS)""")
    private val PACK_NUMBER_REGEX = Regex("""(\d+)\s*($PACK_UNITS)(?![A-Za-z])""")

    private val DOSAGE_HINT = Regex("""(一次|一日|每日|每次|一天|一日一次|\d+\s*次)""")

    private val CJK = Regex("""[\u4e00-\u9fff]""")

    /** 剂型后缀：药名行通常以这些词结尾（长词在前，保证 endsWith 判定明确） */
    private val DOSAGE_FORM_SUFFIXES = listOf(
        "胶囊", "软胶囊", "肠溶胶囊", "缓释胶囊", "咀嚼片", "含片", "薄膜衣片", "分散片",
        "颗粒", "口服液", "合剂", "胶浆", "糖浆", "混悬液", "喷雾剂", "滴剂", "滴眼液",
        "注射液", "注射剂", "软膏", "乳膏", "凝胶", "贴剂", "栓", "散", "丸", "片"
    )

    /**
     * 说明书/主治/功效句关键词：这些行不是药名（OCR 常把说明书正文当第一行候选）。
     * 注意：带剂型后缀的短行（如「牛黄解毒片」）不按这些词排除，见 [isNameCandidate]。
     */
    private val SENTENCE_KEYWORDS = listOf(
        "见上述", "证候", "功能主治", "主治", "适应症", "用于", "疏风", "清热",
        "解毒", "咽痛", "消肿", "利咽", "开音", "说明书", "请仔细阅读", "不良反应",
        "禁忌", "注意事项", "成份", "成分", "性状", "贮藏", "批准文号", "执行标准"
    )

    /** 汉语拼音行：仅拉丁字母/空格/连字符/撇号，且至少 3 个字母（如 Jinsang Kaiyin Jiaonang） */
    private val PINYIN_LINE = Regex("""^[A-Za-z][A-Za-z'\- ]{2,61}$""")

    // ---------------- 入口 ----------------

    fun extract(lines: List<String>): Fields {
        val clean = normalizeLines(lines)
        if (clean.isEmpty()) return Fields()

        val name = extractName(clean)
        val manufacturer = extractManufacturer(clean)
        val dose = extractDosePerUnit(clean)
        val pack = extractPackTotal(clean)
        val method = extractUsageMethod(clean)
        val dosage = extractUsageDosage(clean)
        return Fields(
            name = name,
            manufacturer = manufacturer,
            dosePerUnit = dose,
            packTotal = pack,
            usageMethod = method,
            usageDosage = dosage
        )
    }

    // ---------------- 各字段 ----------------

    private fun extractName(lines: List<String>): String? {
        // 1) 带"药品名称/通用名称/商品名称："前缀的，前缀后面就是
        for (line in lines) {
            val m = NAME_PREFIX.find(line) ?: continue
            val v = cleanupValue(line.substring(m.range.last + 1))
            if (v.isNotBlank() && CJK.containsMatchIn(v)) return v.take(40)
        }
        // 2) 药名行优先：以剂型后缀结尾的候选（如 金嗓开音胶囊 / 阿莫西林胶囊）
        //    其中优先「紧邻汉语拼音行」的配对（药盒常见：拼音行正下方/上方是中文药名），
        //    例如 Jinsang Kaiyin Jiaonang → 金嗓开音胶囊
        data class NameHit(val index: Int, val value: String)
        val formHits = ArrayList<NameHit>()
        for (i in lines.indices) {
            val v = cleanupValue(lines[i])
            if (hasDosageFormSuffix(v) && isNameCandidate(lines[i])) {
                formHits.add(NameHit(i, v.take(40)))
            }
        }
        val paired = formHits.firstOrNull { h ->
            isPinyinLine(lines.getOrNull(h.index - 1)) || isPinyinLine(lines.getOrNull(h.index + 1))
        }
        if (paired != null) return paired.value
        if (formHits.isNotEmpty()) return formHits.first().value

        // 3) 退回：第一行综合判据通过的"药名行"（含中文、不是厂家/规格/用法/说明书句）
        for (line in lines) {
            if (isNameCandidate(line)) return cleanupValue(line).take(40)
        }
        return null
    }

    private fun hasDosageFormSuffix(line: String): Boolean =
        DOSAGE_FORM_SUFFIXES.any { line.endsWith(it) }

    private fun isPinyinLine(line: String?): Boolean {
        val s = line?.trim() ?: return false
        if (!PINYIN_LINE.matches(s)) return false
        // 排除 "mg"、"ml" 这类单位行：至少 3 个字母且至少含一个元音/空格
        return s.count { it in 'a'..'z' || it in 'A'..'Z' } >= 3
    }

    private fun isNameCandidate(raw: String): Boolean {
        val line = cleanupValue(raw)
        if (line.length !in 2..40) return false
        val cjkCount = line.count { it in '\u4e00'..'\u9fff' }
        if (cjkCount < 2) return false
        if (NAME_PREFIX.containsMatchIn(line)) return false
        // 以「。」「；」结尾的长句不是药名（说明书正文），行内出现句号也一样
        val rawTrim = raw.trim()
        if ((rawTrim.endsWith("。") || rawTrim.endsWith("；") || rawTrim.endsWith(";")) && rawTrim.length >= 8) return false
        if (line.contains("。") || line.contains("；")) return false
        if (line.startsWith("规格") || line.contains("规格")) return false
        if (line.contains("用法") || line.contains("用量")) return false
        if (USAGE_METHODS.any { line.contains(it) }) return false
        if (DOSAGE_HINT.containsMatchIn(line)) return false
        if (DOSE_REGEX.containsMatchIn(line)) return false
        if (PACK_NUMBER_REGEX.containsMatchIn(line)) return false
        if (MANUFACTURER_KEYWORDS.any { line.contains(it) }) return false
        // 说明书/主治/功效句关键词：带剂型后缀且较短的短行（如 牛黄解毒片）例外
        if (!(hasDosageFormSuffix(line) && line.length <= 20) &&
            SENTENCE_KEYWORDS.any { line.contains(it) }
        ) return false
        return true
    }

    private fun extractManufacturer(lines: List<String>): String? {
        // 1) 前缀形式：生产厂家：芬必得
        for (line in lines) {
            val m = MANUFACTURER_PREFIX.find(line) ?: continue
            val v = cleanupValue(line.substring(m.range.last + 1))
            if (v.isNotBlank()) return v.take(40)
        }
        // 2) 含厂家关键词的行：华北制药股份有限公司
        for (line in lines) {
            val v = cleanupValue(line)
            if (v.length > 40) continue
            if (v.startsWith("规格") || v.contains("用法") || v.contains("用量")) continue
            if (USAGE_METHODS.any { v.contains(it) }) continue
            if (DOSAGE_HINT.containsMatchIn(v)) continue
            if (MANUFACTURER_KEYWORDS.any { v.contains(it) }) return v.take(40)
        }
        return null
    }

    private fun extractDosePerUnit(lines: List<String>): String? {
        data class Hit(val line: String, val value: String)
        val hits = ArrayList<Hit>()
        for (line in lines) {
            for (m in DOSE_REGEX.findAll(line)) {
                val num = m.groupValues[1]
                if (!validNumber(num)) continue
                val unit = normalizeUnit(m.groupValues[2])
                hits.add(Hit(line, num + unit))
            }
        }
        if (hits.isEmpty()) return null
        // 优先规格/每片/每粒行
        val preferred = hits.firstOrNull { h ->
            val l = h.line
            l.contains("规格") || l.contains("每片") || l.contains("每粒") ||
                l.contains("单片") || l.contains("计量")
        }
        return (preferred ?: hits.first()).value
    }

    private fun extractPackTotal(lines: List<String>): String? {
        // 用法/用量行不参与整盒计量抽取（避免把"一次1粒"当成盒装规格）
        val candidates = lines.filter { line ->
            !line.contains("用法") && !line.contains("用量") && !DOSAGE_HINT.containsMatchIn(line)
        }
        // 1) 0.25g×24粒 / ×24片
        for (line in candidates) {
            for (m in PACK_TIMES_REGEX.findAll(line)) {
                val n = m.groupValues[1]
                if (validNumber(n)) return "${n}${m.groupValues[2]}"
            }
        }
        // 2) 每盒24片 / 24粒/盒 / 装24片
        for (line in candidates) {
            for (m in PACK_PER_BOX_REGEX.findAll(line)) {
                val n = m.groupValues[1]
                if (validNumber(n)) return "${n}${m.groupValues[2]}"
            }
        }
        // 3) 规格/包装行里的 24粒
        for (line in candidates) {
            if (!line.contains("规格") && !line.contains("包装") && !line.contains("每盒")) continue
            val m = PACK_NUMBER_REGEX.find(line) ?: continue
            val n = m.groupValues[1]
            if (validNumber(n)) return "${n}${m.groupValues[2]}"
        }
        // 4) 退一步：任何非用法行里单独的 "24粒"
        for (line in candidates) {
            val m = PACK_NUMBER_REGEX.find(line) ?: continue
            val n = m.groupValues[1]
            if (validNumber(n)) return "${n}${m.groupValues[2]}"
        }
        return null
    }

    private fun extractUsageMethod(lines: List<String>): String? {
        for (kw in USAGE_METHODS) {
            if (lines.any { it.contains(kw) }) return kw
        }
        return null
    }

    private fun extractUsageDosage(lines: List<String>): String? {
        val line = lines.firstOrNull { l ->
            !isManufacturerLine(l) && !NAME_PREFIX.containsMatchIn(l) &&
                (DOSAGE_HINT.containsMatchIn(l) || (l.contains("用法") && l.contains("口服")))
        } ?: return null
        return extractDosageText(line)
    }

    private fun extractDosageText(line: String): String? {
        var s = line
        USAGE_PREFIX.find(s)?.let { s = s.substring(it.range.last + 1) }
        s = s.trim().trimStart('：', ':', '，', ',', ' ', '。', '.', '；', ';')
        // 去掉开头的服用方式词（最长优先：舌下含服 先于 含服 先于 口服）
        for (kw in USAGE_METHODS.sortedByDescending { it.length }) {
            if (s.startsWith(kw)) {
                s = s.removePrefix(kw).trimStart('，', ',', ' ', '：', ':', '。', '.', '；', ';')
                break
            }
        }
        s = s.trim().trimEnd('。', '.', '；', ';')
        if (s.isBlank()) return null
        return s.take(40)
    }

    // ---------------- 工具 ----------------

    private fun isManufacturerLine(line: String): Boolean {
        if (MANUFACTURER_PREFIX.containsMatchIn(line)) return true
        return MANUFACTURER_KEYWORDS.any { line.contains(it) } &&
            !USAGE_METHODS.any { line.contains(it) }
    }

    private fun normalizeLines(lines: List<String>): List<String> {
        val out = ArrayList<String>()
        for (raw in lines) {
            for (piece in raw.split('\n', '\r')) {
                val s = normalize(piece).trim()
                if (s.isNotEmpty()) out.add(s)
            }
        }
        return out
    }

    /** 全角数字/字母 → 半角，便于正则匹配（中文与标点保持原样） */
    private fun normalize(s: String): String = buildString {
        for (c in s) {
            when (c) {
                in '\uFF10'..'\uFF19' -> append('0' + (c - '\uFF10'))
                in '\uFF21'..'\uFF3A' -> append('A' + (c - '\uFF21'))
                in '\uFF41'..'\uFF5A' -> append('a' + (c - '\uFF41'))
                '\u3000' -> append(' ')
                '\uFF0E' -> append('.')
                else -> append(c)
            }
        }
    }

    /** 去掉 OCR 噪声字符（方块占位符、项目符号）与首尾标点空白 */
    private fun cleanupValue(s: String): String {
        return s.replace('□', ' ')
            .replace('■', ' ')
            .replace('●', ' ')
            .replace('•', ' ')
            .trim()
            .trimStart('-', '*', '·', '：', ':', ' ', ',', '，')
            .trimEnd('。', '.', ';', '；', ',', '，', '：', ':', ' ')
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    private fun validNumber(raw: String): Boolean {
        if (raw.isEmpty() || raw.length > 4) return false
        // 前导 0 只拒绝整数形式（"01"），小数 "0.25" 是合法剂型（多数抗生素都是 0.x g）
        val intPart = raw.substringBefore('.')
        if (intPart.length > 1 && intPart.startsWith("0")) return false
        val n = raw.toDoubleOrNull() ?: return false
        return n > 0.0 && n < 10000.0
    }

    private fun normalizeUnit(raw: String): String = when (raw) {
        "MG" -> "mg"
        "G" -> "g"
        "ML", "mL" -> "ml"
        "IU" -> "IU"
        "iu" -> "IU"
        "ug", "µg" -> "μg"
        "mcg" -> "mcg"
        else -> raw
    }
}

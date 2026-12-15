package com.march.medrecord.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 规则抽取器单测：纯 Kotlin、不依赖 Android/ML Kit。
 *
 * 验收标准第 6 条：「药名、厂家必须认出来，数字字段尽量认出来；认不出就留空手填」。
 * 这里逐条证明：认得出的认得对、认不出的返回 null（绝不编造）。
 */
class OcrFieldExtractorTest {

    // ---------------- 样例 1：阿莫西林胶囊 / 华北制药股份有限公司 ----------------

    @Test
    fun sample1_extractsNameAndManufacturer() {
        val f = OcrFieldExtractor.extract(
            listOf(
                "阿莫西林胶囊",
                "华北制药股份有限公司",
                "规格：□□□□□□粒 □□粒□盒",
                "口服 一次□粒 一日□次"
            )
        )
        assertEquals("阿莫西林胶囊", f.name)
        assertEquals("华北制药股份有限公司", f.manufacturer)
    }

    @Test
    fun sample1_usageMethodExtracted_digitsMissingStayNull() {
        val f = OcrFieldExtractor.extract(
            listOf(
                "阿莫西林胶囊",
                "华北制药股份有限公司",
                "规格：□□□□□□粒 □□粒□盒",
                "口服 一次□粒 一日□次"
            )
        )
        // 服用药名、厂家、方式都是纯文字，能读出
        assertEquals("口服", f.usageMethod)
        // 数字被 OCR 成方块：单片计量 / 整盒计量 不能瞎猜，必须留空
        assertNull("数字认不出时 dosePerUnit 必须为空", f.dosePerUnit)
        assertNull("数字认不出时 packTotal 必须为空", f.packTotal)
    }

    // ---------------- 样例 2：布洛芬缓释胶囊 / 芬必得 ----------------

    @Test
    fun sample2_extractsNameAndPrefixedManufacturer() {
        val f = OcrFieldExtractor.extract(
            listOf(
                "布洛芬缓释胶囊",
                "生产厂家：芬必得",
                "□□□□ □□粒",
                "口服，一次□粒，一日□次"
            )
        )
        assertEquals("布洛芬缓释胶囊", f.name)
        assertEquals("芬必得", f.manufacturer)
        assertEquals("口服", f.usageMethod)
        assertNull(f.dosePerUnit)
        assertNull(f.packTotal)
    }

    // ---------------- 数字字段能认出的情况 ----------------

    @Test
    fun dosePerUnit_prefersSpecLine() {
        val f = OcrFieldExtractor.extract(
            listOf(
                "阿莫西林胶囊",
                "华北制药股份有限公司",
                "规格：0.25g×24粒",
                "口服 一次2粒 一日3次"
            )
        )
        assertEquals("0.25g", f.dosePerUnit)
        assertEquals("24粒", f.packTotal)
    }

    @Test
    fun packTotal_doesNotPickDosageNumbers() {
        // 没有规格行时，不能把「一次1粒」当整盒计量
        val f = OcrFieldExtractor.extract(
            listOf(
                "阿莫西林胶囊",
                "口服 一次1粒 一日3次"
            )
        )
        assertNull("用法行里的 1粒 不能被当成整盒计量", f.packTotal)
        assertEquals("口服", f.usageMethod)
        assertEquals("一次1粒 一日3次", f.usageDosage)
    }

    @Test
    fun dosePerUnit_handlesFullWidthDigitsAndUnitNormalization() {
        val f = OcrFieldExtractor.extract(
            listOf(
                "规格：０．５Ｇ １２片"
            )
        )
        assertEquals("0.5g", f.dosePerUnit)
        assertEquals("12片", f.packTotal)
    }

    @Test
    fun packTotal_handlesTimesNotationAndPerBox() {
        assertEquals(
            "24片",
            OcrFieldExtractor.extract(listOf("每盒24片")).packTotal
        )
        assertEquals(
            "10袋",
            OcrFieldExtractor.extract(listOf("规格 10袋/盒")).packTotal
        )
    }

    @Test
    fun usageDosage_stripsUsageMethodPrefix() {
        val f = OcrFieldExtractor.extract(listOf("用法用量：口服。一次1粒，一日3次。"))
        assertEquals("口服", f.usageMethod)
        assertEquals("一次1粒，一日3次", f.usageDosage)
    }

    @Test
    fun usageMethod_prefersLongerTerm() {
        // "静脉滴注" 不能被 "注射" 抢先命中
        val f = OcrFieldExtractor.extract(listOf("用法用量：静脉滴注 一次100ml"))
        assertEquals("静脉滴注", f.usageMethod)
        assertEquals("一次100ml", f.usageDosage)
    }

    // ---------------- 认不出就不编 ----------------

    @Test
    fun emptyInput_returnsAllNull() {
        val f = OcrFieldExtractor.extract(emptyList())
        assertNull(f.name)
        assertNull(f.manufacturer)
        assertNull(f.dosePerUnit)
        assertNull(f.packTotal)
        assertNull(f.usageMethod)
        assertNull(f.usageDosage)
    }

    @Test
    fun blankAndNoiseOnly_returnsAllNull() {
        val f = OcrFieldExtractor.extract(listOf("", "  ", "……", "12345"))
        assertNull(f.name)
        assertNull(f.manufacturer)
    }

    @Test
    fun namePrefix_takesValueAfterColon() {
        val f = OcrFieldExtractor.extract(listOf("药品名称：对乙酰氨基酚片", "生产企业：某药业有限公司"))
        assertEquals("对乙酰氨基酚片", f.name)
        assertEquals("某药业有限公司", f.manufacturer)
    }
    // ---------------- 回归：金嗓开音胶囊真机 OCR 行（2026-12-15 19:24 用户反馈） ----------------

    @Test
    fun realLines_jinsangKaiyin_extractsNameDespiteSymptomSentenceFirst() {
        // 真机 logcat 原样：说明书/主治句排在药名之前，药名与汉语拼音行紧邻
        val lines = listOf(
            "2×18粒/板/盒",
            "见上述证候者。",
            "咽喉肿痛、声音嘶哑;急性咽炎、急性喉炎",
            "疏风清热",
            "利咽开音。用于风热邪毒所致的",
            "功能主治",
            "Jinsang Kaiyin Jiaonang",
            "金嗓开音胶囊",
            "",
            "牌林"
        )
        val f = OcrFieldExtractor.extract(lines)
        assertEquals("金嗓开音胶囊", f.name)
        // 厂家 OCR 成「牌林」认不出：不编造，留空
        assertNull(f.manufacturer)
        // 2×18粒/板/盒 → 18粒
        assertEquals("18粒", f.packTotal)
    }

    @Test
    fun shuffledLines_withoutPinyin_picksFormSuffixLine() {
        // 乱序 + 含说明书句但无拼音：仍应挑出带剂型的药名行
        val f = OcrFieldExtractor.extract(
            listOf(
                "功能主治：用于风热感冒。",
                "请仔细阅读说明书并在医师指导下使用",
                "本品具有疏风清热、解毒消肿作用。",
                "感冒清热颗粒",
                "华北制药股份有限公司",
                "规格：12g×10袋"
            )
        )
        assertEquals("感冒清热颗粒", f.name)
        assertEquals("华北制药股份有限公司", f.manufacturer)
        assertEquals("12g", f.dosePerUnit)
        assertEquals("10袋", f.packTotal)
    }

    @Test
    fun sentenceOnlyLines_nameIsNull() {
        // 整页只有说明书正文、没有药名行：药名必须为 null，不硬凑第一行
        val f = OcrFieldExtractor.extract(
            listOf(
                "功能主治",
                "用于风热邪毒所致的咽喉肿痛。",
                "疏风清热",
                "见上述证候者。"
            )
        )
        assertNull(f.name)
    }
}

package com.march.medrecord.util

import com.march.medrecord.data.Medicine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v1.1.2 需求 2：分享文本格式单测（纯函数，无 Android 依赖）。
 *
 * 固定格式：6 个业务字段一个都不能省、带标签；空字段写「未填写」；
 * 有拍照时间时追加「拍照时间：yyyy-MM-dd HH:mm」，没有则不加该行。
 */
class ShareTextTest {

    private fun medicine(
        name: String = "阿莫西林胶囊",
        manufacturer: String? = "华北制药股份有限公司",
        dosePerUnit: String? = "0.25g",
        packTotal: String? = "24粒",
        usageMethod: String? = "口服",
        usageDosage: String? = "一次2粒 一日3次",
        photoAt: Long? = 1734100000000L,
        confirmedAt: Long = 1734200000000L
    ) = Medicine(
        id = 7,
        name = name,
        manufacturer = manufacturer,
        dosePerUnit = dosePerUnit,
        packTotal = packTotal,
        usageMethod = usageMethod,
        usageDosage = usageDosage,
        confirmedAt = confirmedAt,
        photoAt = photoAt
    )

    @Test
    fun allFields_andPhotoAt_hasSevenLinesInFixedOrder() {
        val text = ShareText.format(medicine())
        val lines = text.split("\n")
        assertEquals(7, lines.size)
        assertEquals("药品名称：阿莫西林胶囊", lines[0])
        assertEquals("生产厂家：华北制药股份有限公司", lines[1])
        assertEquals("单片计量：0.25g", lines[2])
        assertEquals("整盒计量：24粒", lines[3])
        assertEquals("服用方式：口服", lines[4])
        assertEquals("服用剂量：一次2粒 一日3次", lines[5])
        val expectedTime = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
            .format(Date(1734100000000L))
        assertEquals("拍照时间：$expectedTime", lines[6])
    }

    @Test
    fun noPhotoAt_hasSixLinesWithoutPhotoLine() {
        val text = ShareText.format(medicine(photoAt = null))
        val lines = text.split("\n")
        assertEquals(6, lines.size)
        assertFalse(text.contains("拍照时间"))
        assertTrue(lines[0].startsWith("药品名称："))
    }

    @Test
    fun nullAndBlankFields_areWrittenAsNotFilled_notOmitted() {
        val text = ShareText.format(
            medicine(
                name = "牛黄解毒片",
                manufacturer = null,
                dosePerUnit = "",
                packTotal = "   ",
                usageMethod = "口服",
                usageDosage = null,
                photoAt = null
            )
        )
        val lines = text.split("\n")
        assertEquals(6, lines.size)
        assertEquals("药品名称：牛黄解毒片", lines[0])
        assertEquals("生产厂家：未填写", lines[1])
        assertEquals("单片计量：未填写", lines[2])
        assertEquals("整盒计量：未填写", lines[3])
        assertEquals("服用方式：口服", lines[4])
        assertEquals("服用剂量：未填写", lines[5])
    }

    @Test
    fun everyFieldLabelAppearsExactlyOnce() {
        val text = ShareText.format(medicine())
        for (label in listOf(
            "药品名称", "生产厂家", "单片计量", "整盒计量", "服用方式", "服用剂量"
        )) {
            assertEquals("标签「$label」应恰好出现一次", 1, Regex("(?m)^$label：").findAll(text).count())
        }
    }

    @Test
    fun orEmpty_trimsAndNormalizes() {
        assertEquals("未填写", ShareText.orEmpty(null))
        assertEquals("未填写", ShareText.orEmpty(""))
        assertEquals("未填写", ShareText.orEmpty("  \t "))
        assertEquals("0.25g", ShareText.orEmpty(" 0.25g "))
    }

    @Test
    fun format_doesNotMutateMedicine() {
        val m = medicine(manufacturer = null, photoAt = null)
        val before = m.copy()
        ShareText.format(m)
        assertEquals(before, m)
    }
}

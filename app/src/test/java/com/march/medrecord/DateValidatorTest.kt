package com.march.medrecord

import com.march.medrecord.util.DateValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日期硬校验单测（纯 JVM，不依赖安卓运行时，`./gradlew testDebugUnitTest` 直接跑）。
 * 对应验收标准第 5 条：2027-13-45 必须被拒、有效期早于生产日期必须被拒。
 */
class DateValidatorTest {

    @Test
    fun `空串视为未填，通过`() {
        assertTrue(DateValidator.validateSingle("", "生产日期") is DateValidator.Result.Ok)
        assertTrue(DateValidator.validateSingle("   ", "生产日期") is DateValidator.Result.Ok)
    }

    @Test
    fun `合法日期通过`() {
        assertTrue(DateValidator.validateSingle("2027-03-31", "有效期至") is DateValidator.Result.Ok)
        assertTrue(DateValidator.validateSingle("2024-02-29", "生产日期") is DateValidator.Result.Ok)
    }

    @Test
    fun `月份越界 13 被拒`() {
        val r = DateValidator.validateSingle("2027-13-45", "有效期至")
        assertTrue("2027-13-45 必须被拒，实际=$r", r is DateValidator.Result.Invalid)
    }

    @Test
    fun `日越界 45 被拒`() {
        assertTrue(DateValidator.validateSingle("2027-12-45", "有效期至") is DateValidator.Result.Invalid)
    }

    @Test
    fun `2月30日被拒而不是被悄悄改成28`() {
        // 这是 ResolverStyle.STRICT + uuuu 的关键行为：SMART 会静默修正，STRICT 必须报错
        val r = DateValidator.validateSingle("2027-02-30", "有效期至")
        assertTrue("2027-02-30 必须报错，实际=$r", r is DateValidator.Result.Invalid)
    }

    @Test
    fun `非闰年2月29日被拒`() {
        assertTrue(DateValidator.validateSingle("2027-02-29", "有效期至") is DateValidator.Result.Invalid)
    }

    @Test
    fun `格式错误被拒`() {
        assertTrue(DateValidator.validateSingle("2027/03/31", "有效期至") is DateValidator.Result.Invalid)
        assertTrue(DateValidator.validateSingle("2027-3-31", "有效期至") is DateValidator.Result.Invalid)
        assertTrue(DateValidator.validateSingle("20270331", "有效期至") is DateValidator.Result.Invalid)
    }

    @Test
    fun `有效期早于生产日期被拒`() {
        val r = DateValidator.validatePair("2027-03-31", "2026-01-01")
        assertTrue("有效期早于生产日期必须被拒，实际=$r", r is DateValidator.Result.Invalid)
    }

    @Test
    fun `有效期等于生产日期被拒`() {
        assertTrue(
            DateValidator.validatePair("2027-03-31", "2027-03-31") is DateValidator.Result.Invalid
        )
    }

    @Test
    fun `正常跨度通过`() {
        assertTrue(
            DateValidator.validatePair("2025-01-01", "2027-01-01") is DateValidator.Result.Ok
        )
    }

    @Test
    fun `超过60个月跨度被拒`() {
        // 2025-01-01 → 2032-01-01 是 84 个月
        assertTrue(
            DateValidator.validatePair("2025-01-01", "2032-01-01") is DateValidator.Result.Invalid
        )
    }

    @Test
    fun `两日期有一个为空时不做先后校验`() {
        assertTrue(DateValidator.validatePair(null, "2027-01-01") is DateValidator.Result.Ok)
        assertTrue(DateValidator.validatePair("2025-01-01", "") is DateValidator.Result.Ok)
    }

    @Test
    fun `错误消息里带上标签和原值，用户能定位`() {
        val r = DateValidator.validateSingle("2027-13-45", "有效期至")
        assertTrue(r is DateValidator.Result.Invalid)
        val msg = (r as DateValidator.Result.Invalid).message
        assertTrue("消息应含标签：$msg", msg.contains("有效期至"))
        assertTrue("消息应含原值：$msg", msg.contains("2027-13-45"))
    }

    @Test
    fun `parseOrNull 对脏数据不崩`() {
        assertEquals(null, DateValidator.parseOrNull("2027-13-45"))
        assertEquals(null, DateValidator.parseOrNull(null))
        assertEquals(null, DateValidator.parseOrNull(""))
        assertTrue(DateValidator.parseOrNull("2027-03-31") != null)
    }
}

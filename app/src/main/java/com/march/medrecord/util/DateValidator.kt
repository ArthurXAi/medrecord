package com.march.medrecord.util

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/**
 * 日期硬校验（验收标准第 5 条）。
 *
 * 关键点：用 [ResolverStyle.STRICT] + uuuu 而不是 yyyy。
 * 默认的 SMART 解析会把 `2027-02-30` 自动"修正"成 `2027-02-28` 而不报错，
 * 那等于把用户的输入悄悄改掉——药品数据上这不可接受。
 * 实测：STRICT + uuuu 下 `2027-13-45`、`2027-02-30`、`2027-2-30` 全部抛 DateTimeParseException。
 */
object DateValidator {

    private val STRICT_FMT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT)

    /** 合理上限：有效期距生产日期最长 60 个月（方案文档 2.5 提到的界） */
    private const val MAX_VALID_MONTHS = 60L

    sealed interface Result {
        data object Ok : Result
        data class Invalid(val message: String) : Result
    }

    /**
     * 校验单个日期字段是否为合法且严格的 YYYY-MM-DD。
     * 空串视为"未填"，直接 Ok（字段本来就允许为空）。
     */
    fun validateSingle(raw: String, label: String): Result {
        val s = raw.trim()
        if (s.isEmpty()) return Result.Ok
        return try {
            LocalDate.parse(s, STRICT_FMT)
            Result.Ok
        } catch (e: DateTimeParseException) {
            Result.Invalid("$label 格式非法（要求 YYYY-MM-DD，且必须是真实存在的日期）：$s")
        }
    }

    /**
     * 校验两个日期的先后与跨度。
     * - 有效期早于或等于生产日期 → 拒绝（等于也不行：当天生产当天过期无意义，说明填错了）
     * - 有效期距生产日期超过 60 个月 → 拒绝（多半是把年份打错）
     */
    fun validatePair(prodDate: String?, expireDate: String?): Result {
        val p = prodDate?.trim().orEmpty()
        val e = expireDate?.trim().orEmpty()
        if (p.isEmpty() || e.isEmpty()) return Result.Ok

        val prod = try {
            LocalDate.parse(p, STRICT_FMT)
        } catch (ex: DateTimeParseException) {
            return Result.Invalid("生产日期格式非法：$p")
        }
        val expire = try {
            LocalDate.parse(e, STRICT_FMT)
        } catch (ex: DateTimeParseException) {
            return Result.Invalid("有效期至格式非法：$e")
        }

        if (!expire.isAfter(prod)) {
            return Result.Invalid("有效期至（$e）必须晚于生产日期（$p）")
        }
        val months = java.time.temporal.ChronoUnit.MONTHS.between(
            prod.withDayOfMonth(1), expire.withDayOfMonth(1)
        )
        if (months > MAX_VALID_MONTHS) {
            return Result.Invalid("有效期至距生产日期 ${months} 个月，超过 ${MAX_VALID_MONTHS} 个月上限，请核对是否填错年份")
        }
        return Result.Ok
    }

    /** 今天，按本地时区。用于列表页计算"已过期 N 天"。 */
    fun today(): LocalDate = LocalDate.now()

    /** 解析已入库的日期字符串，解析不了返回 null（旧数据/手工脏数据不崩） */
    fun parseOrNull(raw: String?): LocalDate? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        return try {
            LocalDate.parse(s, STRICT_FMT)
        } catch (e: DateTimeParseException) {
            null
        }
    }
}

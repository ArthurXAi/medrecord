package com.march.medrecord.util

import com.march.medrecord.data.Medicine

/**
 * 「发送到微信」分享文本的格式化纯函数（v1.1.2 需求 2）。
 *
 * 固定格式，6 个业务字段一个都不能省：
 * 药品名称：xxx
 * 生产厂家：xxx
 * 单片计量：xxx
 * 整盒计量：xxx
 * 服用方式：xxx
 * 服用剂量：xxx
 * 拍照时间：yyyy-MM-dd HH:mm   （仅当 photoAt != null 时追加）
 *
 * 空字段（null 或全空白）一律写「未填写」，不省略该行。
 * 纯函数、无 Android 依赖，可直接 JUnit 单测；不改动数据库。
 */
object ShareText {
    const val EMPTY = "未填写"

    const val LABEL_NAME = "药品名称"
    const val LABEL_MANUFACTURER = "生产厂家"
    const val LABEL_DOSE_PER_UNIT = "单片计量"
    const val LABEL_PACK_TOTAL = "整盒计量"
    const val LABEL_USAGE_METHOD = "服用方式"
    const val LABEL_USAGE_DOSAGE = "服用剂量"
    const val LABEL_PHOTO_AT = "拍照时间"

    /** 空值/空白归一成「未填写」，非空保留原文（仅在两端去空白） */
    fun orEmpty(value: String?): String =
        value?.trim()?.takeIf { it.isNotEmpty() } ?: EMPTY

    /** 生成固定格式的分享文本：6 个字段固定 6 行，有拍照时间时追加第 7 行 */
    fun format(medicine: Medicine): String {
        val lines = mutableListOf(
            "$LABEL_NAME：${orEmpty(medicine.name)}",
            "$LABEL_MANUFACTURER：${orEmpty(medicine.manufacturer)}",
            "$LABEL_DOSE_PER_UNIT：${orEmpty(medicine.dosePerUnit)}",
            "$LABEL_PACK_TOTAL：${orEmpty(medicine.packTotal)}",
            "$LABEL_USAGE_METHOD：${orEmpty(medicine.usageMethod)}",
            "$LABEL_USAGE_DOSAGE：${orEmpty(medicine.usageDosage)}"
        )
        medicine.photoAt?.let { millis ->
            lines.add("$LABEL_PHOTO_AT：${TimeFormat.dateTime(millis)}")
        }
        return lines.joinToString("\n")
    }
}

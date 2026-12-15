package com.march.medrecord.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 时间格式化（拍照时间展示用）。
 *
 * 用 java.text.SimpleDateFormat 而不是 java.time：本 App minSdk 24，
 * java.time 在 API 24/25 上需要 core library desugaring 才能用；SimpleDateFormat 全版本可用。
 * 每次新建实例，避免多线程共享 SimpleDateFormat 的线程安全问题。
 */
object TimeFormat {
    fun dateTime(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(millis))

    fun date(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(millis))
}

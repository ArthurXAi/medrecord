package com.march.medrecord.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 配色。要点：过期状态**不只靠颜色**表达（文档 3.6 补充条，色盲可用性），
 * 颜色只是辅助，文字始终写明"已过期 N 天"。
 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF1B7F5A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8F3E6),
    onPrimaryContainer = Color(0xFF05301F),
    secondary = Color(0xFF4F6357),
    background = Color(0xFFF7FAF8),
    surface = Color.White,
    onSurface = Color(0xFF1A1C1B),
    error = Color(0xFFB3261E)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7CD6AE),
    onPrimary = Color(0xFF00382A),
    background = Color(0xFF101412),
    surface = Color(0xFF191F1C),
    onSurface = Color(0xFFE1E3E1),
    error = Color(0xFFF2B8B5)
)

/** 语义色：不参与主题、明确表达警告与危险，且都配文字 */
object MedColors {
    /** 已过期：暗红 */
    val Expired = Color(0xFFB3261E)
    /** 30 天内到期：橙 */
    val NearExpiry = Color(0xFFB26A00)
    /** 正常：正文色 */
    val Normal = Color.Unspecified
}

@Composable
fun MedRecordTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}

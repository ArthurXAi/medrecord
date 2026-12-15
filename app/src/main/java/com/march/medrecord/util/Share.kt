package com.march.medrecord.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.widget.Toast

/**
 * 系统分享（v1.1.2 需求 2）：Intent.ACTION_SEND + type "text/plain" + EXTRA_TEXT，
 * 再套 Intent.createChooser 弹系统分享面板，用户选微信即发送。
 *
 * 不引入微信 SDK、不加 INTERNET 权限，App 保持纯离线。
 * 发送失败 / 无分享目标（chooser 或 startActivity 抛异常）不崩溃，Toast 提示并返回 false。
 * 发送不修改任何数据。
 */
object Share {
    const val MIME_TYPE = "text/plain"
    const val CHOOSER_TITLE = "分享药品信息"
    const val NO_SHARE_TARGET = "没有可用的分享应用"

    /** 构造 ACTION_SEND 意图（纯构造，便于单测断言） */
    fun buildSendIntent(text: String): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = MIME_TYPE
            putExtra(Intent.EXTRA_TEXT, text)
        }

    /** 构造系统分享面板意图 */
    fun buildChooserIntent(text: String): Intent =
        Intent.createChooser(buildSendIntent(text), CHOOSER_TITLE)

    /**
     * 弹出系统分享面板。返回 true 表示 startActivity 未抛异常；false 表示无可用目标（已 Toast）。
     * 非 Activity 的 Context 需要补 NEW_TASK 标志，否则会抛 AndroidRuntimeException。
     */
    fun send(context: Context, text: String): Boolean {
        val chooser = buildChooserIntent(text)
        if (context.findActivity() == null) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(chooser)
            true
        } catch (e: ActivityNotFoundException) {
            toastNoTarget(context)
            false
        } catch (e: SecurityException) {
            toastNoTarget(context)
            false
        }
    }

    private fun toastNoTarget(context: Context) {
        Toast.makeText(context, NO_SHARE_TARGET, Toast.LENGTH_SHORT).show()
    }

    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }
}

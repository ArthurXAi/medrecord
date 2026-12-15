package com.march.medrecord.util

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.1.2 需求 2：系统分享意图单测（Robolectric，验证 Intent 结构而非真机 UI）。
 *
 * 断言：ACTION_SEND / type=text/plain / EXTRA_TEXT=全部字段文本；
 * createChooser 包住发出意图并带标题。不引入微信 SDK、不要求任何权限。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ShareTest {

    @Test
    fun buildSendIntent_hasActionSend_plainText_andExtrasText() {
        val text = "药品名称：测试\n生产厂家：未填写"
        val intent = Share.buildSendIntent(text)
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("text/plain", intent.type)
        assertEquals(text, intent.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun buildChooserIntent_wrapsSendIntentWithTitle() {
        val chooser = Share.buildChooserIntent("abc")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertEquals(Share.CHOOSER_TITLE, chooser.getStringExtra(Intent.EXTRA_TITLE))
        val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull("chooser 应包住 ACTION_SEND 意图", inner)
        assertEquals(Intent.ACTION_SEND, inner!!.action)
        assertEquals("text/plain", inner.type)
        assertEquals("abc", inner.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun buildSendIntent_doesNotRequestAnyPermission() {
        // 分享是纯 intent 跳转，不应自带任何网络/存储权限或 Component
        val intent = Share.buildSendIntent("x")
        assertTrue(intent.component == null)
        assertTrue(intent.categories == null)
        assertEquals("text/plain", intent.type)
    }
}

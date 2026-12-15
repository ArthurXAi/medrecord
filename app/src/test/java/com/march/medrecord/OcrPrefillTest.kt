package com.march.medrecord

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.march.medrecord.data.AppDatabase
import com.march.medrecord.ocr.OcrEngine
import com.march.medrecord.ui.MedViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * v1.1 离线 OCR 回填表单的行为验证（用假引擎，不加载 ML Kit 原生库）。
 *
 * 产品底线（验收标准第 6 条）：
 * - 识别出的字段只填空位，**不覆盖用户已经填/已经改的内容**；
 * - 识别不出就留空，不编造；
 * - OCR 永不自动保存，也不改数据库。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OcrPrefillTest {

    private lateinit var app: Application

    /** 可控假引擎：测试里决定何时、以什么文本回调 */
    private class FakeOcr : OcrEngine {
        val pending = LinkedHashMap<String, (List<String>) -> Unit>()
        val requested = ArrayList<String>()
        override fun recognize(path: String, onResult: (List<String>) -> Unit) {
            requested.add(path)
            pending[path] = onResult
        }
        fun complete(path: String, lines: List<String>) {
            val cb = pending.remove(path)
            requireNotNull(cb) { "没有等待中的 OCR 请求: $path" }
            cb(lines)
        }
        fun completeAll(lines: List<String>) {
            val keys = pending.keys.toList()
            keys.forEach { complete(it, lines) }
        }
    }

    private lateinit var ocr: FakeOcr
    private lateinit var vm: MedViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        resetDbSingleton()
        app = ApplicationProvider.getApplicationContext()
        ocr = FakeOcr()
        vm = MedViewModel(app, ocr)
    }

    @After
    fun tearDown() {
        resetDbSingleton()
        Dispatchers.resetMain()
    }

    private fun resetDbSingleton() {
        val f = AppDatabase::class.java.getDeclaredField("INSTANCE")
        f.isAccessible = true
        (f.get(null) as? AppDatabase)?.close()
        f.set(null, null)
    }

    private fun idleMain() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    // ---------------- 1. 自动填表（只填空位） ----------------

    @Test
    fun ocrResult_fillsEmptyFieldsFromPhoto() {
        vm.beginForm(null)
        vm.addDraftPhoto("/tmp/a.jpg")
        assertEquals("添加照片后应进入识别中", true, vm.form.value.ocrBusy)

        ocr.complete(
            "/tmp/a.jpg",
            listOf(
                "阿莫西林胶囊",
                "华北制药股份有限公司",
                "规格：0.25g×24粒",
                "口服 一次2粒 一日3次"
            )
        )
        idleMain()

        val f = vm.form.value
        assertEquals("阿莫西林胶囊", f.form.name)
        assertEquals("华北制药股份有限公司", f.form.manufacturer)
        assertEquals("0.25g", f.form.dosePerUnit)
        assertEquals("24粒", f.form.packTotal)
        assertEquals("口服", f.form.usageMethod)
        assertEquals("一次2粒 一日3次", f.form.usageDosage)
        assertFalse("识别完成后不应再标记忙", f.ocrBusy)
        assertEquals("已从照片识别，请核对后保存", f.ocrNotice)
    }

    // ---------------- 2. 用户已填的字段绝不被覆盖 ----------------

    @Test
    fun ocrResult_doesNotOverwriteUserTypedFields() {
        vm.beginForm(null)
        vm.updateForm { it.copy(name = "我手输的药名") }
        vm.addDraftPhoto("/tmp/b.jpg")

        ocr.complete(
            "/tmp/b.jpg",
            listOf(
                "阿莫西林胶囊",
                "华北制药股份有限公司",
                "规格：0.25g",
                "口服 一次2粒 一日3次"
            )
        )
        idleMain()

        val f = vm.form.value.form
        assertEquals("用户手输的药名不能被 OCR 覆盖", "我手输的药名", f.name)
        // 空位仍然被填上
        assertEquals("华北制药股份有限公司", f.manufacturer)
        assertEquals("0.25g", f.dosePerUnit)
    }

    // ---------------- 3. OCR 识别不出：留空 + 提示，不编造 ----------------

    @Test
    fun ocrResult_noText_leavesFormEmptyWithNotice() {
        vm.beginForm(null)
        vm.addDraftPhoto("/tmp/c.jpg")
        ocr.complete("/tmp/c.jpg", emptyList())
        idleMain()

        val f = vm.form.value
        assertEquals("", f.form.name)
        assertEquals("", f.form.manufacturer)
        assertEquals("", f.form.dosePerUnit)
        assertEquals("", f.form.packTotal)
        assertEquals("", f.form.usageMethod)
        assertEquals("", f.form.usageDosage)
        assertEquals("没识别到文字，请手动填写", f.ocrNotice)
        assertFalse(f.ocrBusy)
    }

    @Test
    fun ocrResult_gibberishText_leavesFormEmptyWithNotice() {
        vm.beginForm(null)
        vm.addDraftPhoto("/tmp/d.jpg")
        ocr.complete("/tmp/d.jpg", listOf("……", "□□□", "12345"))
        idleMain()

        val f = vm.form.value
        assertEquals("", f.form.name)
        assertEquals("照片里没找到可填的字段，请手动填写", f.ocrNotice)
    }

    // ---------------- 4. 数字被认成方块：留空，不能瞎猜 ----------------

    @Test
    fun ocrResult_blockedDigitsOnSpecLine_stayEmpty() {
        vm.beginForm(null)
        vm.addDraftPhoto("/tmp/e.jpg")
        ocr.complete(
            "/tmp/e.jpg",
            listOf(
                "阿莫西林胶囊",
                "华北制药股份有限公司",
                "规格：□□□□□□粒 □□粒□盒",
                "口服 一次□粒 一日□次"
            )
        )
        idleMain()

        val f = vm.form.value.form
        assertEquals("阿莫西林胶囊", f.name)
        assertEquals("华北制药股份有限公司", f.manufacturer)
        assertEquals("口服", f.usageMethod)
        assertEquals("数字认不出时单片计量留空", "", f.dosePerUnit)
        assertEquals("数字认不出时整盒计量留空", "", f.packTotal)
    }

    // ---------------- 5. 放弃表单后到达的 OCR 结果必须被丢弃 ----------------

    @Test
    fun ocrResult_afterDiscard_isIgnored() {
        vm.beginForm(null)
        vm.addDraftPhoto("/tmp/f.jpg")
        vm.discardForm()

        // 模拟 OCR 回调迟到
        ocr.complete("/tmp/f.jpg", listOf("阿莫西林胶囊", "华北制药股份有限公司"))
        idleMain()

        val f = vm.form.value
        assertEquals("放弃后迟到结果不能填进表单", "", f.form.name)
        assertEquals("", f.form.manufacturer)
        assertNull(f.ocrNotice)
        assertFalse(f.ocrBusy)
    }

    // ---------------- 6. 多张照片：两张都识别完才结束忙状态 ----------------

    @Test
    fun twoPhotos_busyUntilBothFinish() {
        vm.beginForm(null)
        vm.addDraftPhoto("/tmp/g1.jpg")
        vm.addDraftPhoto("/tmp/g2.jpg")
        assertTrue(vm.form.value.ocrBusy)

        ocr.complete("/tmp/g1.jpg", listOf("阿莫西林胶囊"))
        idleMain()
        assertTrue("还有一张在识别，仍应为忙", vm.form.value.ocrBusy)

        ocr.complete("/tmp/g2.jpg", listOf("华北制药股份有限公司"))
        idleMain()
        assertFalse("两张都完成应结束忙", vm.form.value.ocrBusy)
        assertEquals("阿莫西林胶囊", vm.form.value.form.name)
        assertEquals("华北制药股份有限公司", vm.form.value.form.manufacturer)
    }

    // ---------------- 7. OCR 不保存、不改库 ----------------

    @Test
    fun ocrResult_neverWritesDatabase() {
        vm.beginForm(null)
        vm.addDraftPhoto("/tmp/h.jpg")
        ocr.complete("/tmp/h.jpg", listOf("阿莫西林胶囊", "华北制药股份有限公司"))
        idleMain()

        assertEquals("OCR 后表单有值", "阿莫西林胶囊", vm.form.value.form.name)
        // 库里仍应是 0 条记录（只有用户点保存才会入库）
        val count = runBlocking {
            AppDatabase.get(app).medicineDao().observeList("").first().size
        }
        assertEquals("OCR 不能自动保存", 0, count)
    }

    // ---------------- 8. 引擎抛异常也不能崩，按"没识别到"处理 ----------------

    @Test
    fun engineThrows_isSwallowedAsEmptyResult() {
        val throwing = object : OcrEngine {
            override fun recognize(path: String, onResult: (List<String>) -> Unit) {
                throw RuntimeException("boom")
            }
        }
        val vm2 = MedViewModel(app, throwing)
        vm2.beginForm(null)
        vm2.addDraftPhoto("/tmp/i.jpg")
        idleMain()

        val f = vm2.form.value
        assertEquals("", f.form.name)
        assertEquals("没识别到文字，请手动填写", f.ocrNotice)
        assertFalse(f.ocrBusy)
    }
}

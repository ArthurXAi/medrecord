package com.march.medrecord

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.march.medrecord.data.AppDatabase
import com.march.medrecord.ui.MedViewModel
import com.march.medrecord.ui.SaveResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * 回归测试：2026-12-14 真机 bug —— 首页「拍照记录」拍完照回新建表单，照片被静默丢弃，
 * 保存后 photo 表为空、文件却在磁盘上。
 *
 * 根因：MedRecordApp 的 onCaptured 先 [MedViewModel.addDraftPhoto] 再进表单，
 * 表单 LaunchedEffect 调 [MedViewModel.beginForm]；旧守卫只看 `cur.loaded`，
 * 新建场景下 loaded 还是 false、targetId 都是 null，守卫不生效，
 * 整体 FormState(...) 把 draftPhotos 覆盖清空。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BeginFormDraftTest {

    private lateinit var app: Application
    private lateinit var vm: MedViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // 单例在每个测试方法重开：Robolectric 每个方法换一个新的临时目录
        resetDbSingleton()
        app = ApplicationProvider.getApplicationContext()
        vm = MedViewModel(app)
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

    // ---------------- 修复前的失败路径 ----------------

    @Test
    fun beginForm_newMedicine_keepsDraftPhotoFromCamera() {
        val path = "/tmp/fake_camera_photo.jpg"
        vm.addDraftPhoto(path)          // onCaptured 先做这一步
        vm.beginForm(null)              // 表单 LaunchedEffect 随后调这个
        assertEquals(
            "新建表单不能清掉刚拍的照片",
            listOf(path),
            vm.form.value.draftPhotos.map { it.path }
        )
    }

    @Test
    fun beginForm_newMedicine_keepsDraftPhoto_andTypedFields() {
        val path = "/tmp/camera2.jpg"
        vm.addDraftPhoto(path)
        vm.beginForm(null)              // 第一次进表单
        vm.updateForm { it.copy(name = "阿莫西林胶囊", dosePerUnit = "0.25g") }
        vm.beginForm(null)              // 再次进入（例如返回后重新组合）
        assertEquals(listOf(path), vm.form.value.draftPhotos.map { it.path })
        assertEquals("阿莫西林胶囊", vm.form.value.form.name)
        assertEquals("0.25g", vm.form.value.form.dosePerUnit)
    }

    // ---------------- 守卫不能过头：主动放弃后应能干净重开 ----------------

    @Test
    fun discardForm_thenBeginForm_isCleanNewForm() {
        vm.addDraftPhoto("/tmp/camera3.jpg")
        vm.beginForm(null)
        vm.updateForm { it.copy(name = "草稿药") }

        vm.discardForm()                // 用户点返回 → 放弃草稿
        assertTrue(vm.form.value.draftPhotos.isEmpty())

        vm.beginForm(null)              // 再次从首页点「手工录入」
        assertTrue("放弃后重开必须是干净表单", vm.form.value.draftPhotos.isEmpty())
        assertEquals("", vm.form.value.form.name)
        // 新建表单一进来就是就绪状态（medicineId == null 时 beginForm 直接置 loaded=true）
        assertTrue(vm.form.value.loaded)
        assertEquals(null, vm.form.value.targetId)
    }

    // ---------------- 编辑已有记录的道路不能被改坏 ----------------

    @Test
    fun beginForm_editExisting_stillLoadsAndDoesNotWipeDraftPhoto() {
        val app2 = app
        val id = runBlockingDb {
            val db = AppDatabase.get(app2)
            db.medicineDao().insertMedicine(
                com.march.medrecord.data.Medicine(
                    name = "已有药", manufacturer = "某厂", confirmedAt = 1L
                )
            )
        }
        vm.beginForm(id)
        idleMainUntil { vm.form.value.loaded }
        assertEquals("已有药", vm.form.value.form.name)

        // 编辑时再拍一张：先挂草稿，再回表单，照片也不能丢
        vm.addDraftPhoto("/tmp/edit_extra.jpg")
        vm.beginForm(id)
        assertEquals(listOf("/tmp/edit_extra.jpg"), vm.form.value.draftPhotos.map { it.path })
        assertEquals("已有药", vm.form.value.form.name)
    }

    // ---------------- 端到端：addDraftPhoto → beginForm(null) → save → photo 表有行 ----------------

    @Test
    fun save_newMedicineWithCameraDraft_persistsPhotoRow() {
        val path = "/tmp/e2e_camera.jpg"
        vm.addDraftPhoto(path)
        vm.beginForm(null)
        vm.updateForm { it.copy(name = "WithPhoto", usageMethod = "口服") }

        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        var okId: Long? = null
        vm.save { r ->
            if (r is SaveResult.Ok) okId = r.id
            done.set(true)
        }
        // 不能用 latch.await 干等：save 的 withContext(Dispatchers.IO) 完成后要回主线程
        // 继续跑 finishForm()/回调，测试线程一旦阻塞在 await 上，Robolectric 的主 looper
        // 就没人抽，IO 再快也回不来（高负载下必现 5 秒超时）。边 idle 主线程边等。
        val shadowMain = Shadows.shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + 15000
        while (!done.get() && System.currentTimeMillis() < deadline) {
            shadowMain.idle()
            Thread.sleep(20)
        }
        assertTrue("save 回调应在 15 秒内到达", done.get())
        shadowMain.idle()
        idleMainUntil { vm.form.value.loaded.not() && vm.form.value.draftPhotos.isEmpty() }
        val id = okId
        assertNotNull("保存应返回新 id", id)

        val photos = runBlockingDb {
            AppDatabase.get(app).medicineDao().findPhotos(id!!)
        }
        assertEquals("photo 表必须有一行（修复前是 0 行）", 1, photos.size)
        assertEquals(id, photos[0].medicineId)
        assertEquals(path, photos[0].filePath)
    }

    // ---------------- 小工具 ----------------

    private fun <T> runBlockingDb(block: suspend () -> T): T = kotlinx.coroutines.runBlocking { block() }

    /** 把主线程 looper 抽干，直到条件成立（最多等 5 秒） */
    private fun idleMainUntil(cond: () -> Boolean) {
        val shadow = Shadows.shadowOf(Looper.getMainLooper())
        val deadline = System.currentTimeMillis() + 5000
        while (!cond() && System.currentTimeMillis() < deadline) {
            shadow.idle()
            Thread.sleep(20)
        }
        shadow.idle()
    }
}

package com.march.medrecord.util

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/**
 * 照片文件层验证（验收标准第 3 条的另一半：删药品要连文件一起删）。
 *
 * 这里跑真实文件系统（Robolectric 把 filesDir 映射到临时目录），
 * 断言的是 `files/photos/` 下**真的**有文件、**真的**被删掉，
 * 不是只看数据库里那行记录。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PhotoStoreTest {

    private lateinit var ctx: Context
    private lateinit var store: PhotoStore

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        store = PhotoStore(ctx)
    }

    /** 手写一个假"照片"文件，模拟拍照/导入落盘的结果 */
    private fun seedPhoto(name: String, bytes: ByteArray = byteArrayOf(1, 2, 3)): String {
        val dir = File(ctx.filesDir, "photos").also { it.mkdirs() }
        val f = File(dir, name)
        FileOutputStream(f).use { it.write(bytes) }
        return f.absolutePath
    }

    private fun photosDir(): File = File(ctx.filesDir, "photos")

    /** 照片落在 files/photos/ 下（验收要求能被 run-as ls files/photos/ 看到） */
    @Test
    fun captureFile_landsUnderFilesPhotos() {
        val f = store.newCaptureFile()
        assertTrue(
            "拍照目标文件必须位于 files/photos/ 下，实际=${f.absolutePath}",
            f.absolutePath.startsWith(photosDir().absolutePath + File.separator)
        )
        assertTrue("文件名要以 .jpg 结尾", f.name.endsWith(".jpg"))
    }

    @Test
    fun delete_removesRealFile() {
        val p = seedPhoto("a.jpg")
        assertTrue(File(p).exists())
        assertTrue(store.delete(p))
        assertFalse("文件应真的被删掉", File(p).exists())
    }

    /** 幂等：删两次不报错（级联删除重放/清扫重复触发时会走到） */
    @Test
    fun delete_isIdempotent() {
        val p = seedPhoto("b.jpg")
        assertTrue(store.delete(p))
        assertTrue("第二次删不存在的文件也要返回 true", store.delete(p))
    }

    /** 防路径穿越：photos 目录外的文件不许被这套 API 删掉 */
    @Test
    fun delete_refusesPathOutsidePhotosDir() {
        val outside = File(ctx.filesDir, "keepme.txt")
        FileOutputStream(outside).use { it.write("important".toByteArray()) }
        assertTrue(outside.exists())

        val ok = store.delete(outside.absolutePath)

        assertFalse("越界路径应拒绝删除", ok)
        assertTrue("目录外文件必须还在", outside.exists())
    }

    /** 孤儿清扫：库里没记录的删掉，库里有记录的留着 */
    @Test
    fun deleteOrphans_keepsKnownAndRemovesUnknown() {
        val keep = seedPhoto("keep.jpg")
        val orphan1 = seedPhoto("orphan1.jpg")
        val orphan2 = seedPhoto("orphan2.jpg")

        val removed = store.deleteOrphans(listOf(keep))

        assertEquals(2, removed)
        assertTrue("库里有记录的要留下", File(keep).exists())
        assertFalse(File(orphan1).exists())
        assertFalse(File(orphan2).exists())
        assertEquals(1, store.listAll().size)
    }

    /** canonicalPath 相同但写法不同的路径（如带 ./）也算"已知"，不会被误删 */
    @Test
    fun deleteOrphans_matchesByCanonicalPath() {
        val keep = seedPhoto("canon.jpg")
        val weird = File(photosDir(), "./canon.jpg").path
        val removed = store.deleteOrphans(listOf(weird))
        assertEquals("带 ./ 的等价路径不该被当成孤儿", 0, removed)
        assertTrue(File(keep).exists())
    }

    /** 从非法的 Uri 复制失败返回 null，不抛异常（相册权限被撤销时会走到） */
    @Test
    fun copyFromUri_returnsNullOnFailure() {
        val bad = Uri.parse("content://does.not.exist/123")
        assertNull(store.copyFromUri(bad))
    }

    /** 复制成功后文件非空、且在 photos 目录里 */
    @Test
    fun copyFromUri_copiesRealBytes() {
        // 造一个可读的 content:// 太麻烦，这里直接验证 file:// 场景
        val src = File(ctx.cacheDir, "src.jpg")
        FileOutputStream(src).use { it.write(ByteArray(64) { 7 }) }
        val path = store.copyFromUri(Uri.fromFile(src))
        assertNotNull("从可读 Uri 复制应成功", path)
        assertTrue(File(path!!).exists())
        assertEquals(64L, File(path).length())
        assertTrue(path.startsWith(photosDir().absolutePath))
    }
}

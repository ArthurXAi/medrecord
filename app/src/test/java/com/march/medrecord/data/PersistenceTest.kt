package com.march.medrecord.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 持久化验证 —— 对应验收标准第 2 条"杀进程重开数据还在"。
 *
 * 上一个是内存库（inMemoryDatabaseBuilder），只能证明 SQL 逻辑对。
 * 这里用**真实文件库**：写入 → 关闭数据库（等价于进程退出）→ 用同一个文件重开 → 读回。
 * 数据还在，才说明真的落到磁盘上了。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PersistenceTest {

    private fun openAt(file: File): AppDatabase =
        Room.databaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java,
            file.absolutePath
        ).allowMainThreadQueries().build()

    @Test
    fun dataSurvivesCloseAndReopen() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dbf = File(ctx.filesDir, "persist_test.db")
        dbf.delete()

        // ---- 第一次打开：写 1 条药品 + 1 张照片记录 ----
        val db1 = openAt(dbf)
        val id = db1.medicineDao().insertMedicine(
            Medicine(
                name = "苯磺酸氨氯地平片",
                manufacturer = "辉瑞制药",
                dosePerUnit = "5mg",
                packTotal = "7片",
                usageMethod = "口服",
                usageDosage = "每次1片，一日1次",
                batchNo = "BJ2024A",
                prodDate = "2024-06-01",
                expireDate = "2027-05-31",
                confirmedAt = 1_700_000_000_000L
            )
        )
        db1.medicineDao().insertPhoto(
            Photo(medicineId = id, filePath = "/data/photos/x.jpg", createdAt = 1L)
        )
        db1.close() // 相当于进程被杀

        // 库文件真的在磁盘上，且非空
        assertTrue("数据库文件应已落盘", dbf.exists())
        assertTrue("数据库文件不应为空", dbf.length() > 0L)
        println("DBFILE=${dbf.absolutePath} LEN=${dbf.length()}")

        // ---- 第二次打开（模拟重开 App）----
        val db2 = openAt(dbf)
        val back = db2.medicineDao().findById(id)
        assertNotNull("重开后药品记录必须还在", back)
        assertEquals("苯磺酸氨氯地平片", back!!.name)
        assertEquals("辉瑞制药", back.manufacturer)
        assertEquals("5mg", back.dosePerUnit)
        assertEquals("7片", back.packTotal)
        assertEquals("口服", back.usageMethod)
        assertEquals("每次1片，一日1次", back.usageDosage)
        assertEquals("BJ2024A", back.batchNo)
        assertEquals("2024-06-01", back.prodDate)
        assertEquals("2027-05-31", back.expireDate)
        assertEquals(1, db2.medicineDao().findPhotos(id).size)
        db2.close()
    }
}

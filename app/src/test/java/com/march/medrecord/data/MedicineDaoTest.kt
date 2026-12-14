package com.march.medrecord.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.march.medrecord.ui.MedViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 数据层真机级验证：跑的是真实的 Room + SQLite（Robolectric 里是内存库），
 * 不是 mock。验收标准第 3 条（级联删除）与第 7 条（搜索）靠这个证明。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MedicineDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: MedicineDao

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.medicineDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun med(
        name: String,
        manufacturer: String? = null,
        dose: String? = null,
        pack: String? = null,
        expire: String? = null,
        at: Long = 1L
    ) = Medicine(
        name = name,
        manufacturer = manufacturer,
        dosePerUnit = dose,
        packTotal = pack,
        expireDate = expire,
        confirmedAt = at
    )

    /** 验收第 3 条：删药品，photo 行必须跟着没了（外键 CASCADE） */
    @Test
    fun deleteMedicine_cascadesPhotoRows() = runBlocking {
        val id = dao.insertMedicine(med("阿莫西林"))
        dao.insertPhoto(Photo(medicineId = id, filePath = "/x/a.jpg", createdAt = 1))
        dao.insertPhoto(Photo(medicineId = id, filePath = "/x/b.jpg", createdAt = 2))
        assertEquals(2, dao.findPhotos(id).size)

        dao.deleteMedicineById(id)

        assertEquals("照片行应被 CASCADE 删掉", 0, dao.findPhotos(id).size)
        assertEquals("药品行应没了", 0, dao.allPhotoPaths().size)
        assertNull(dao.findById(id))
    }

    /** field_record 也要跟着 CASCADE 走 */
    @Test
    fun deleteMedicine_cascadesFieldRecords() = runBlocking {
        val id = dao.insertMedicine(med("头孢克肟"))
        dao.insertFieldRecords(
            listOf(
                FieldRecord(
                    medicineId = id, fieldName = "name", ocrValue = null,
                    extractedValue = null, finalValue = "头孢克肟", confidence = null,
                    sourceBlockIds = null, editedByUser = true
                )
            )
        )
        assertEquals(1, dao.findFieldRecords(id).size)

        dao.deleteMedicineById(id)

        assertEquals(0, dao.findFieldRecords(id).size)
    }

    /** 验收第 7 条：按药名 / 厂家 / 单片计量 / 整盒计量都能搜到 */
    @Test
    fun search_matchesNameManufacturerDoseAndPack() = runBlocking {
        dao.insertMedicine(med("阿莫西林胶囊", manufacturer = "华北制药", dose = "0.25g", pack = "24粒"))
        dao.insertMedicine(med("布洛芬缓释胶囊", manufacturer = "芬必得", dose = "0.3g", pack = "20粒"))
        dao.insertMedicine(med("复方甘草片", manufacturer = "太极集团", dose = "每片0.1g", pack = "100片"))

        assertEquals("按药名", 1, dao.observeList("阿莫西林").first().size)
        assertEquals("按厂家", 1, dao.observeList("华北").first().size)
        assertEquals("按单片计量", 1, dao.observeList("0.3g").first().size)
        assertEquals("按整盒计量", 1, dao.observeList("100片").first().size)
        assertEquals("空关键词返回全部", 3, dao.observeList("").first().size)
        assertEquals("搜不到", 0, dao.observeList("不存在的东西").first().size)
    }

    /**
     * LIKE 里的 % 和 _ 经 [MedViewModel.escapeLike] 转义后是字面量，
     * 不会变成通配符把全部结果都match进来。
     */
    @Test
    fun search_percentAndUnderscoreAreLiteral() = runBlocking {
        dao.insertMedicine(med("维生素C"))
        dao.insertMedicine(med("100%纯葡萄糖"))

        val r = dao.observeList(MedViewModel.escapeLike("%")).first()
        assertEquals("'%' 应只匹配字面含百分号的记录", 1, r.size)
        assertEquals("100%纯葡萄糖", r[0].name)

        val r2 = dao.observeList(MedViewModel.escapeLike("_")).first()
        assertEquals("'_' 应只匹配字面含下划线的记录", 0, r2.size)

        // 不转义时的对照：证明转义确实在起作用（不转义 "%" 会命中全部）
        assertEquals("不转义时 % 会命中全部，说明转义是必需的", 2, dao.observeList("%").first().size)
    }

    /** 列表投影要带首图路径与照片张数，且只算 original */
    @Test
    fun listProjection_carriesFirstPhotoAndCount() = runBlocking {
        val id = dao.insertMedicine(med("蒙脱石散", expire = "2027-05-01"))
        dao.insertPhoto(Photo(medicineId = id, filePath = "/x/one.jpg", createdAt = 1))
        dao.insertPhoto(Photo(medicineId = id, filePath = "/x/two.jpg", createdAt = 2))
        // rectified 不计入张数
        dao.insertPhoto(
            Photo(medicineId = id, filePath = "/x/rect.jpg", kind = Photo.KIND_RECTIFIED, createdAt = 3)
        )

        val row = dao.observeList("蒙脱石").first().single()
        assertEquals("/x/one.jpg", row.firstPhotoPath)
        assertEquals(2, row.photoCount)
        assertEquals("2027-05-01", row.expireDate)
        assertNotNull(row.manufacturer ?: "")
    }

    /** 更新时间戳变了，列表排序（confirmed_at DESC）跟着变 */
    @Test
    fun list_ordersByConfirmedAtDesc() = runBlocking {
        val older = dao.insertMedicine(med("早期录入的药", at = 100L))
        val newer = dao.insertMedicine(med("刚录入的药", at = 200L))
        val list = dao.observeList("").first()
        assertEquals(newer, list[0].id)
        assertEquals(older, list[1].id)
    }

    /** 同一药品可挂多张图，顺序按 id 递增（先拍的在前） */
    @Test
    fun photos_orderedByIdAsc() = runBlocking {
        val id = dao.insertMedicine(med("多图测试"))
        dao.insertPhoto(Photo(medicineId = id, filePath = "/x/1.jpg", createdAt = 10))
        dao.insertPhoto(Photo(medicineId = id, filePath = "/x/2.jpg", createdAt = 20))
        val photos = dao.observePhotos(id).first()
        assertEquals(listOf("/x/1.jpg", "/x/2.jpg"), photos.map { it.filePath })
    }

    /** 9 个字段全写全读，一个不丢（含可空字段留空的情况） */
    @Test
    fun allNineFieldsRoundTrip() = runBlocking {
        val m = Medicine(
            name = "厄贝沙坦片",
            manufacturer = "赛诺菲",
            dosePerUnit = "0.15g",
            packTotal = "7片",
            usageMethod = "口服",
            usageDosage = "每次1片，一日1次",
            batchNo = "3A9K2",
            prodDate = "2024-03-01",
            expireDate = "2027-02-28",
            confirmedAt = 999L
        )
        val id = dao.insertMedicine(m)
        val back = dao.findById(id)!!
        assertEquals("厄贝沙坦片", back.name)
        assertEquals("赛诺菲", back.manufacturer)
        assertEquals("0.15g", back.dosePerUnit)
        assertEquals("7片", back.packTotal)
        assertEquals("口服", back.usageMethod)
        assertEquals("每次1片，一日1次", back.usageDosage)
        assertEquals("3A9K2", back.batchNo)
        assertEquals("2024-03-01", back.prodDate)
        assertEquals("2027-02-28", back.expireDate)

        // 只填药名也该能存（其余为 null）
        val id2 = dao.insertMedicine(med("只有名字"))
        val back2 = dao.findById(id2)!!
        assertNull(back2.manufacturer)
        assertNull(back2.expireDate)
        assertTrue(back2.name.isNotEmpty())
    }

    /** 编辑保留 id，不会插成新记录 */
    @Test
    fun updateMedicine_keepsId() = runBlocking {
        val id = dao.insertMedicine(med("原名"))
        val cur = dao.findById(id)!!
        dao.updateMedicine(cur.copy(name = "改后的名字", manufacturer = "新厂家"))
        assertEquals(1, dao.observeList("").first().size)
        assertEquals("改后的名字", dao.findById(id)!!.name)
    }
}

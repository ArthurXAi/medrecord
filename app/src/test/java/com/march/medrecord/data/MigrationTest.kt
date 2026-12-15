package com.march.medrecord.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1 → v2 数据库迁移测试（v1.1 删掉批号/生产日期/有效期，新增 photo_at）。
 *
 * 验证方式：按 app/schemas/.../1.json 的建表语句手工造一个 **真正的 v1 库文件**，
 * 塞进 1 条药品 + 1 张照片 + 1 条 field_record，然后用 Room + MIGRATION_1_2 打开，
 * 断言：旧数据一列不丢、photo_at 由该药最早一张照片的 created_at 回填、三张子表原样保留。
 * 这同时证明 migration 不会触发 Room 的 schema 校验失败（校验通过才算迁移正确）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MigrationTest {

    // 1.json 的 identityHash（v1）
    private val V1_HASH = "1ccde4134cc9330ecae4008b1e25d350"

    private fun createV1Database(file: File) {
        file.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `medicine` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `manufacturer` TEXT, `dose_per_unit` TEXT, `pack_total` TEXT, " +
                "`usage_method` TEXT, `usage_dosage` TEXT, `batch_no` TEXT, `prod_date` TEXT, " +
                "`expire_date` TEXT, `confirmed_at` INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `photo` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`medicine_id` INTEGER NOT NULL, `file_path` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                "`created_at` INTEGER NOT NULL, FOREIGN KEY(`medicine_id`) REFERENCES `medicine`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_medicine_id` ON `photo` (`medicine_id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ocr_raw` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`photo_id` INTEGER NOT NULL, `engine` TEXT NOT NULL, `engine_version` TEXT, " +
                "`raw_json` TEXT NOT NULL, FOREIGN KEY(`photo_id`) REFERENCES `photo`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_ocr_raw_photo_id` ON `ocr_raw` (`photo_id`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `field_record` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`medicine_id` INTEGER NOT NULL, `field_name` TEXT NOT NULL, `ocr_value` TEXT, " +
                "`extracted_value` TEXT, `final_value` TEXT, `confidence` REAL, `source_block_ids` TEXT, " +
                "`edited_by_user` INTEGER NOT NULL, FOREIGN KEY(`medicine_id`) REFERENCES `medicine`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_field_record_medicine_id` ON `field_record` (`medicine_id`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '$V1_HASH')")
        db.version = 1
        db.close()
    }

    @Test
    fun migrate1To2_keepsMedicineRows_andBackfillsPhotoAt() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val file = File(ctx.filesDir, "migration_v1_to_v2.db")
        createV1Database(file)

        // 往 v1 库里塞数据：1 条有照片的药 + 1 条没照片的药
        val raw = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        raw.execSQL(
            "INSERT INTO medicine (id, name, manufacturer, dose_per_unit, pack_total, usage_method, " +
                "usage_dosage, batch_no, prod_date, expire_date, confirmed_at) VALUES " +
                "(1, '阿莫西林胶囊', '华北制药', '0.25g', '24粒', '口服', '一次2粒 一日3次', " +
                "'B2024001', '2024-01-01', '2026-01-01', 1000)"
        )
        raw.execSQL(
            "INSERT INTO medicine (id, name, manufacturer, dose_per_unit, pack_total, usage_method, " +
                "usage_dosage, batch_no, prod_date, expire_date, confirmed_at) VALUES " +
                "(2, '只有名字的药', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 2000)"
        )
        raw.execSQL(
            "INSERT INTO photo (id, medicine_id, file_path, kind, created_at) VALUES " +
                "(1, 1, '/p/1.jpg', 'original', 500)"
        )
        raw.execSQL(
            "INSERT INTO photo (id, medicine_id, file_path, kind, created_at) VALUES " +
                "(2, 1, '/p/2.jpg', 'original', 900)"
        )
        raw.execSQL(
            "INSERT INTO field_record (medicine_id, field_name, final_value, edited_by_user) VALUES (1, 'name', '阿莫西林胶囊', 1)"
        )
        raw.execSQL("INSERT INTO ocr_raw (photo_id, engine, raw_json) VALUES (1, 'mlkit', '{}')")
        raw.close()

        // 用 Room + MIGRATION_1_2 打开（Room 会校验 v2 schema 与 AppDatabase 实体一致）
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, file.absolutePath)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        val dao = db.medicineDao()

        runBlocking {
            val m1 = dao.findById(1)!!
            assertEquals("药名不能丢", "阿莫西林胶囊", m1.name)
            assertEquals("厂家不能丢", "华北制药", m1.manufacturer)
            assertEquals("单片计量不能丢", "0.25g", m1.dosePerUnit)
            assertEquals("整盒计量不能丢", "24粒", m1.packTotal)
            assertEquals("服用方式不能丢", "口服", m1.usageMethod)
            assertEquals("服用剂量不能丢", "一次2粒 一日3次", m1.usageDosage)
            assertEquals("确认时间不能丢", 1000L, m1.confirmedAt)
            assertEquals("photo_at 应回填为该药最早照片 created_at", 500L, m1.photoAt)
            assertEquals("照片行必须保留", 2, dao.findPhotos(1).size)
            assertEquals("field_record 必须保留", 1, dao.findFieldRecords(1).size)

            val m2 = dao.findById(2)!!
            assertEquals("只有名字的药", m2.name)
            assertNull("没照片的药 photo_at 应为 NULL", m2.photoAt)
            assertNull(m2.manufacturer)
            assertEquals("两行药品都应保留", 2, dao.observeList("").first().size)
            assertEquals("两张照片路径都应保留", 2, dao.allPhotoPaths().size)
        }
        db.close()
    }
}

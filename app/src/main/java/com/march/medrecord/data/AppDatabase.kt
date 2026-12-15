package com.march.medrecord.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room 数据库。exportSchema = true，schema json 落盘到 app/schemas/（验收标准第 4 条）。
 * version = 2（v1.1）：medicine 删 batch_no/prod_date/expire_date，加 photo_at。
 * 升级一律走 Migration，不 destructive 重建（药品是长期数据，不能因为升级被清空）。
 */
@Database(
    entities = [Medicine::class, Photo::class, OcrRaw::class, FieldRecord::class],
    version = 2,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun medicineDao(): MedicineDao

    companion object {
        private const val DB_NAME = "medrecord.db"

        /**
         * v1 → v2：medicine 只保留 6 个业务字段 + id + confirmed_at，新增 photo_at。
         *
         * 采用 Room 官方推荐的表重建（新建 → 拷数据 → 删旧表 → 改名），**不是** destructive：
         * 旧数据逐列拷进新表，photo / ocr_raw / field_record 三张子表原样不动。
         *
         * 为什么不用 `ALTER TABLE medicine DROP COLUMN`：SQLite 3.35（Android 13）才支持
         * DROP COLUMN，本 App minSdk 24（Android 7 的 SQLite 3.9）执行会直接崩。
         * 表重建是所有 Android 版本都能跑的写法。
         *
         * photo_at 回填：老记录没有拍照时间，用该药第一张照片的 created_at（旧版的保存时刻，
         * 是最接近的估计）回填；没有照片的留 NULL。
         * 迁移在 Room 的 onUpgrade 里执行，此时连接上 foreign_keys 还是 OFF（Room 在 onOpen
         * 才打开），所以 DROP TABLE medicine 不会触发 CASCADE 删掉子表数据。
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `_new_medicine` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`manufacturer` TEXT, " +
                        "`dose_per_unit` TEXT, " +
                        "`pack_total` TEXT, " +
                        "`usage_method` TEXT, " +
                        "`usage_dosage` TEXT, " +
                        "`confirmed_at` INTEGER NOT NULL, " +
                        "`photo_at` INTEGER)"
                )
                db.execSQL(
                    "INSERT INTO `_new_medicine` (" +
                        "`id`, `name`, `manufacturer`, `dose_per_unit`, `pack_total`, " +
                        "`usage_method`, `usage_dosage`, `confirmed_at`, `photo_at`) " +
                        "SELECT `id`, `name`, `manufacturer`, `dose_per_unit`, `pack_total`, " +
                        "`usage_method`, `usage_dosage`, `confirmed_at`, " +
                        "(SELECT MIN(p.`created_at`) FROM `photo` p WHERE p.`medicine_id` = `medicine`.`id`) " +
                        "FROM `medicine`"
                )
                db.execSQL("DROP TABLE `medicine`")
                db.execSQL("ALTER TABLE `_new_medicine` RENAME TO `medicine`")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    // 外键约束由 Room 在 onOpen 时强制打开（PRAGMA foreign_keys = ON），CASCADE 才能生效
                    .build()
                    .also { INSTANCE = it }
            }
    }
}

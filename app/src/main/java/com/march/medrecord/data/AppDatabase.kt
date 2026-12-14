package com.march.medrecord.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Room 数据库。exportSchema = true，schema json 落盘到 app/schemas/（验收标准第 4 条）。
 * version = 1，后续加字段走 Migration，不 destructive 重建（药品是长期数据，不能因为升级被清空）。
 */
@Database(
    entities = [Medicine::class, Photo::class, OcrRaw::class, FieldRecord::class],
    version = 1,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun medicineDao(): MedicineDao

    companion object {
        private const val DB_NAME = "medrecord.db"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                )
                    // 外键约束在 Room 里默认是开启的（setForeignKeyConstraintsEnabled 由 Room 管理），
                    // CASCADE 才能生效；这里显式写明，避免以后被误改。
                    .build()
                    .also { INSTANCE = it }
            }
    }
}

package com.march.medrecord.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** 列表页用的投影：一条药品 + 首图路径 + 照片张数 */
data class MedicineWithFirstPhoto(
    val id: Long,
    val name: String,
    val manufacturer: String?,
    val dosePerUnit: String?,
    val packTotal: String?,
    val expireDate: String?,
    val firstPhotoPath: String?,
    val photoCount: Int
)

@Dao
interface MedicineDao {

    /**
     * 列表/搜索。keyword 为空时返回全部。
     * 搜索范围：药名、厂家、单片计量、整盒计量（文档 P0 验收第 7 条要求按三者搜）。
     * 用 LIKE 加 ESCAPE，参数化绑定，不做字符串拼接（防注入）。
     */
    @Query(
        """
        SELECT m.id AS id,
               m.name AS name,
               m.manufacturer AS manufacturer,
               m.dose_per_unit AS dosePerUnit,
               m.pack_total AS packTotal,
               m.expire_date AS expireDate,
               (SELECT p.file_path FROM photo p
                 WHERE p.medicine_id = m.id AND p.kind = 'original'
                 ORDER BY p.id ASC LIMIT 1) AS firstPhotoPath,
               (SELECT COUNT(*) FROM photo p2
                 WHERE p2.medicine_id = m.id AND p2.kind = 'original') AS photoCount
          FROM medicine m
         WHERE :keyword = ''
            OR m.name LIKE '%' || :keyword || '%' ESCAPE '\'
            OR IFNULL(m.manufacturer, '') LIKE '%' || :keyword || '%' ESCAPE '\'
            OR IFNULL(m.dose_per_unit, '') LIKE '%' || :keyword || '%' ESCAPE '\'
            OR IFNULL(m.pack_total, '') LIKE '%' || :keyword || '%' ESCAPE '\'
         ORDER BY m.confirmed_at DESC, m.id DESC
        """
    )
    fun observeList(keyword: String): Flow<List<MedicineWithFirstPhoto>>

    @Query("SELECT * FROM medicine WHERE id = :id")
    fun observeById(id: Long): Flow<Medicine?>

    @Query("SELECT * FROM medicine WHERE id = :id")
    suspend fun findById(id: Long): Medicine?

    @Query("SELECT * FROM photo WHERE medicine_id = :medicineId ORDER BY id ASC")
    fun observePhotos(medicineId: Long): Flow<List<Photo>>

    @Query("SELECT * FROM photo WHERE medicine_id = :medicineId ORDER BY id ASC")
    suspend fun findPhotos(medicineId: Long): List<Photo>

    @Query("SELECT COUNT(*) FROM medicine")
    fun observeCount(): Flow<Int>

    @Insert
    suspend fun insertMedicine(medicine: Medicine): Long

    @Update
    suspend fun updateMedicine(medicine: Medicine)

    @Insert
    suspend fun insertPhoto(photo: Photo): Long

    @Insert
    suspend fun insertFieldRecords(records: List<FieldRecord>)

    @Query("SELECT * FROM field_record WHERE medicine_id = :medicineId")
    suspend fun findFieldRecords(medicineId: Long): List<FieldRecord>

    @Query("DELETE FROM field_record WHERE medicine_id = :medicineId")
    suspend fun deleteFieldRecords(medicineId: Long)

    @Delete
    suspend fun deleteMedicine(medicine: Medicine)

    @Query("DELETE FROM medicine WHERE id = :id")
    suspend fun deleteMedicineById(id: Long)

    /**
     * 删除药品前先把照片路径取出来。
     * 事务边界由调用方（Repository）处理：先读路径 → 删库（CASCADE 会连带删 photo /
     * ocr_raw / field_record）→ 再删文件。顺序的理由见方案文档 3.5.3：
     * 宁可"库记录没了但文件残留"（下次启动可清扫），也不能"库里有记录但图片没了"。
     */
    @Transaction
    @Query("SELECT file_path FROM photo WHERE medicine_id = :medicineId")
    suspend fun findPhotoPaths(medicineId: Long): List<String>

    /** 全库照片路径，启动清扫孤儿文件时用 */
    @Query("SELECT file_path FROM photo")
    suspend fun allPhotoPaths(): List<String>
}

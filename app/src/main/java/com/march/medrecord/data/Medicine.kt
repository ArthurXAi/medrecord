package com.march.medrecord.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 药品主表。只存"已确认"的数据（产品底线：未经人工确认不入库）。
 *
 * v1.1 起只保留 6 个业务字段（用户 2026-12-15 按 m06767 拍板删除批号/生产日期/有效期）：
 * name / manufacturer / dose_per_unit / pack_total / usage_method / usage_dosage
 * 另加 photo_at（拍照/导入时间，可空：手工录入没照片就是 null）。
 *
 * NOT NULL 的只有 name，其余允许为空——药盒上很多字段本来就缺，空值必须被允许，不能被逼着编。
 */
@Entity(tableName = "medicine")
data class Medicine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,

    /** 药品名称 */
    @ColumnInfo(name = "name") val name: String,

    /** 生产厂家 */
    @ColumnInfo(name = "manufacturer") val manufacturer: String? = null,

    /** 单片计量，如 "0.25g" */
    @ColumnInfo(name = "dose_per_unit") val dosePerUnit: String? = null,

    /** 整盒计量，如 "24片" */
    @ColumnInfo(name = "pack_total") val packTotal: String? = null,

    /** 服用方式 */
    @ColumnInfo(name = "usage_method") val usageMethod: String? = null,

    /** 服用剂量 */
    @ColumnInfo(name = "usage_dosage") val usageDosage: String? = null,

    /** 确认时间（毫秒）。用户点保存即视为已确认 */
    @ColumnInfo(name = "confirmed_at") val confirmedAt: Long,

    /** 拍照/相册导入时间（毫秒）。v1.1 新增；手工录入无照片时为 null */
    @ColumnInfo(name = "photo_at") val photoAt: Long? = null
)

/**
 * 图片表：一药多图。库里只存路径，文件在 files/photos/ 下。
 * kind 取值：original（原图）/ rectified（校正图，P1 才用）/ thumb（缩略图）
 * createdAt 为照片拍下/导入的时间（v1.1 起不再是保存时间）。
 */
@Entity(
    tableName = "photo",
    foreignKeys = [
        ForeignKey(
            entity = Medicine::class,
            parentColumns = ["id"],
            childColumns = ["medicine_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("medicine_id")]
)
data class Photo(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,

    @ColumnInfo(name = "medicine_id") val medicineId: Long,

    @ColumnInfo(name = "file_path") val filePath: String,

    /** original / rectified / thumb */
    @ColumnInfo(name = "kind") val kind: String = KIND_ORIGINAL,

    @ColumnInfo(name = "created_at") val createdAt: Long
) {
    companion object {
        const val KIND_ORIGINAL = "original"
        const val KIND_RECTIFIED = "rectified"
        const val KIND_THUMB = "thumb"
    }
}

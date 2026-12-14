package com.march.medrecord.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 药品主表。只存"已确认"的数据（产品底线：未经人工确认不入库）。
 *
 * 9 个业务字段严格按方案文档 2.4 / 3.5.2 的 DDL 命名，一个不少：
 * name / manufacturer / dose_per_unit / pack_total / usage_method /
 * usage_dosage / batch_no / prod_date / expire_date
 *
 * prod_date、expire_date 存 ISO-8601 纯日期字符串 'YYYY-MM-DD'（NOT NULL 的只有 name，
 * 其余允许为空——药盒上很多字段本来就缺，空值必须被允许，不能被逼着编）。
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

    /** 产品批号 */
    @ColumnInfo(name = "batch_no") val batchNo: String? = null,

    /** 生产日期 'YYYY-MM-DD' */
    @ColumnInfo(name = "prod_date") val prodDate: String? = null,

    /** 有效期至 'YYYY-MM-DD' */
    @ColumnInfo(name = "expire_date") val expireDate: String? = null,

    /** 确认时间（毫秒）。用户点保存即视为已确认 */
    @ColumnInfo(name = "confirmed_at") val confirmedAt: Long
)

/**
 * 图片表：一药多图。库里只存路径，文件在 files/photos/ 下。
 * kind 取值：original（原图）/ rectified（校正图，P1 才用）/ thumb（缩略图）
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

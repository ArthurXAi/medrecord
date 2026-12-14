package com.march.medrecord.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * OCR 原始文本表：不可变，溯源+可复现。
 *
 * P0 不产生数据（本阶段不做 OCR），表结构先按方案文档 3.5.2 建好，
 * 避免 P1 接 OCR 时只为止加两张空表而做一次 schema 迁移。
 */
@Entity(
    tableName = "ocr_raw",
    foreignKeys = [
        ForeignKey(
            entity = Photo::class,
            parentColumns = ["id"],
            childColumns = ["photo_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("photo_id")]
)
data class OcrRaw(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,

    @ColumnInfo(name = "photo_id") val photoId: Long,

    /** 引擎名，如 mlkit-text-recognition-chinese / paddleocr */
    @ColumnInfo(name = "engine") val engine: String,

    @ColumnInfo(name = "engine_version") val engineVersion: String? = null,

    /** 引擎原始输出 JSON（含文本块与坐标） */
    @ColumnInfo(name = "raw_json") val rawJson: String
)

/**
 * 字段与修正记录表：同时保留「原识别值」和「人工最终值」两份（文档 3.5.4）。
 *
 * P0 只写 final_value（纯手工录入，ocr_value / extracted_value 留空），
 * 这样父库记录里已经带上了"这是人工填的"这一事实，P1 接入 OCR 后能直接对比。
 */
@Entity(
    tableName = "field_record",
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
data class FieldRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,

    @ColumnInfo(name = "medicine_id") val medicineId: Long,

    /** 字段名，与 Medicine 的列名一致：name / manufacturer / ... */
    @ColumnInfo(name = "field_name") val fieldName: String,

    /** OCR 读到但未经抽取的原文 */
    @ColumnInfo(name = "ocr_value") val ocrValue: String? = null,

    /** 抽取器给出的值 */
    @ColumnInfo(name = "extracted_value") val extractedValue: String? = null,

    /** 最终入库值（人确认过） */
    @ColumnInfo(name = "final_value") val finalValue: String? = null,

    @ColumnInfo(name = "confidence") val confidence: Double? = null,

    /** 来源文本块 id 列表，逗号分隔 */
    @ColumnInfo(name = "source_block_ids") val sourceBlockIds: String? = null,

    @ColumnInfo(name = "edited_by_user") val editedByUser: Boolean = true
)

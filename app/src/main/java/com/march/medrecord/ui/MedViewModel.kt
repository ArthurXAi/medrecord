package com.march.medrecord.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.march.medrecord.data.AppDatabase
import com.march.medrecord.data.FieldRecord
import com.march.medrecord.data.Medicine
import com.march.medrecord.data.MedicineDao
import com.march.medrecord.data.MedicineWithFirstPhoto
import com.march.medrecord.data.Photo
import com.march.medrecord.ocr.MlKitOcrEngine
import com.march.medrecord.ocr.OcrEngine
import com.march.medrecord.ocr.OcrFieldExtractor
import com.march.medrecord.util.PhotoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 表单里的 6 个业务字段（v1.1：删除了产品批号 / 生产日期 / 有效期至）。
 * 字段名与数据库列名一一对应。
 */
data class MedicineForm(
    val name: String = "",
    val manufacturer: String = "",
    val dosePerUnit: String = "",
    val packTotal: String = "",
    val usageMethod: String = "",
    val usageDosage: String = ""
)

/**
 * 草稿照片：路径 + 拍下/导入时间（v1.1 新增 takenAt）。
 * takenAt 来自文件 lastModified：相机是拍下时刻，相册导入是复制时刻。
 */
data class DraftPhoto(
    val path: String,
    val takenAt: Long
)

/**
 * 表单草稿状态放在 ViewModel 里，不放在 Composable 的 remember 里。
 *
 * 原因（实测踩到的坑）：从表单点「拍一张」→ 进拍照页 → 拍照返回表单，
 * 表单这个 Composable 已经离开过组合，remember 里的状态会被丢掉，
 * 用户刚输入的字段全清空。把草稿提到 ViewModel 才能跨页面存活。
 *
 * @property photoAt 编辑已有记录时从库里读出的拍照时间（保存时保留，不会被刷新成保存时刻）
 * @property ocrBusy 是否还有照片在识别中
 * @property ocrNotice 最近一次 OCR 给用户的轻提示（"已从照片识别，请核对后保存" 等）
 */
data class FormState(
    val targetId: Long? = null,
    val editing: Boolean = false,
    val form: MedicineForm = MedicineForm(),
    val draftPhotos: List<DraftPhoto> = emptyList(),
    val errors: Map<String, String> = emptyMap(),
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val photoAt: Long? = null,
    val ocrBusy: Boolean = false,
    val ocrNotice: String? = null
)

/** 保存结果：成功带 id，失败带逐字段错误消息 */
sealed interface SaveResult {
    data class Ok(val id: Long) : SaveResult
    data class Invalid(val errors: Map<String, String>) : SaveResult
}

@OptIn(ExperimentalCoroutinesApi::class)
class MedViewModel(
    app: Application,
    private val ocr: OcrEngine = MlKitOcrEngine(app)
) : AndroidViewModel(app) {

    private val dao: MedicineDao = AppDatabase.get(app).medicineDao()
    private val photos = PhotoStore(app)

    /** 正在 OCR 中的草稿照片路径（只记仍在流程里的；放弃表单后完成的结果会被丢弃） */
    private val ocrPending = HashSet<String>()

    val keyword = MutableStateFlow("")

    /**
     * 列表：随搜索词变化重新查询（flatMapLatest 保证旧查询被取消，不会乱序覆盖）。
     *
     * 注意 [escapeLike] 这一步：DAO 里用的是 `LIKE '%'||:keyword||'%' ESCAPE '\'`，
     * ESCAPE 只对**已经写好反斜杠的模式**生效，不会自动转义用户输入。
     * 用户搜 "100%" 时若不处理，`%` 会当通配符把全部记录match出来，看起来像"搜索失效"。
     */
    val list: StateFlow<List<MedicineWithFirstPhoto>> =
        keyword.flatMapLatest { kw -> dao.observeList(escapeLike(kw.trim())) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _form = MutableStateFlow(FormState())
    val form: StateFlow<FormState> = _form.asStateFlow()

    fun observeDetail(id: Long): Flow<Medicine?> = dao.observeById(id)

    fun observePhotos(id: Long): Flow<List<Photo>> = dao.observePhotos(id)

    // ---------------- 表单 ----------------

    /**
     * 进入表单。同一 targetId 重复进入不重置草稿（从拍照页返回时靠这个保命）；
     * 目标变了才重新加载或清空。
     *
     * 注意守卫条件必须同时覆盖「草稿里已有照片」：新增流程（targetId == null）下
     * [addDraftPhoto] 先于本方法执行，此时 loaded 还是 false，只看 loaded 会把
     * 刚拍的照片连同草稿一起覆盖掉 → 保存后 photo 表为空（2026-12-14 真机 bug）。
     * 用户主动放弃表单（[discardForm]）或保存完成（[finishForm]）都会把状态重置为
     * FormState()，此时 draftPhotos 为空，守卫不生效，再进来是干净的新表单。
     */
    fun beginForm(medicineId: Long?) {
        val cur = _form.value
        if (cur.targetId == medicineId && (cur.loaded || cur.draftPhotos.isNotEmpty())) return
        _form.value = FormState(targetId = medicineId, loaded = medicineId == null)
        if (medicineId != null) {
            viewModelScope.launch {
                val m = withContext(Dispatchers.IO) { dao.findById(medicineId) }
                if (m == null) {
                    _form.value = _form.value.copy(loaded = true)
                    return@launch
                }
                _form.value = _form.value.copy(
                    editing = true,
                    form = MedicineForm(
                        name = m.name,
                        manufacturer = m.manufacturer.orEmpty(),
                        dosePerUnit = m.dosePerUnit.orEmpty(),
                        packTotal = m.packTotal.orEmpty(),
                        usageMethod = m.usageMethod.orEmpty(),
                        usageDosage = m.usageDosage.orEmpty()
                    ),
                    photoAt = m.photoAt,
                    loaded = true
                )
            }
        }
    }

    fun updateForm(transform: (MedicineForm) -> MedicineForm) {
        _form.value = _form.value.copy(form = transform(_form.value.form))
    }

    /** 拍照/相册得到的照片先挂到草稿上，保存时才入库 */
    fun addDraftPhoto(path: String, takenAt: Long = PhotoStore.captureTime(path)) {
        val cur = _form.value
        if (path.isBlank() || cur.draftPhotos.any { it.path == path }) return
        _form.value = cur.copy(
            draftPhotos = cur.draftPhotos + DraftPhoto(path, takenAt),
            ocrBusy = true,
            ocrNotice = null
        )
        ocrPending.add(path)
        requestOcr(path)
    }

    /** 对草稿照片跑离线 OCR；回调结果在主线程应用到表单（只填空、不覆盖、不保存） */
    private fun requestOcr(path: String) {
        try {
            ocr.recognize(path) { lines ->
                viewModelScope.launch {
                    applyOcrResult(path, lines)
                }
            }
        } catch (t: Throwable) {
            // 引擎异常不能影响表单：按"没识别到"处理
            viewModelScope.launch {
                applyOcrResult(path, emptyList())
            }
        }
    }

    /**
     * OCR 结果落进表单：
     * - 照片已被放弃（不在草稿里）→ 丢弃结果；
     * - 只填**当前为空**的字段，用户已经手改过的内容绝不覆盖；
     * - 识别不出就留空，不编造；
     * - 不自动保存。
     */
    private fun applyOcrResult(path: String, lines: List<String>) {
        ocrPending.remove(path)
        val cur = _form.value
        if (cur.draftPhotos.none { it.path == path }) {
            _form.value = cur.copy(ocrBusy = ocrPending.isNotEmpty())
            return
        }
        val fields = OcrFieldExtractor.extract(lines)
        // 调试日志：仅照片路径/识别文本/抽取结果，不含凭据；验收第 6 条要用它贴「OCR 原始文本 + 抽取结果」
        android.util.Log.i(
            "MedOcr",
            "path=$path lines=$lines fields=$fields"
        )
        val f = cur.form
        val nf = MedicineForm(
            name = f.name.ifBlank { fields.name.orEmpty() },
            manufacturer = f.manufacturer.ifBlank { fields.manufacturer.orEmpty() },
            dosePerUnit = f.dosePerUnit.ifBlank { fields.dosePerUnit.orEmpty() },
            packTotal = f.packTotal.ifBlank { fields.packTotal.orEmpty() },
            usageMethod = f.usageMethod.ifBlank { fields.usageMethod.orEmpty() },
            usageDosage = f.usageDosage.ifBlank { fields.usageDosage.orEmpty() }
        )
        val filled = nf != f
        val notice = when {
            filled -> "已从照片识别，请核对后保存"
            lines.isEmpty() -> "没识别到文字，请手动填写"
            else -> "照片里没找到可填的字段，请手动填写"
        }
        _form.value = cur.copy(
            form = nf,
            ocrBusy = ocrPending.isNotEmpty(),
            ocrNotice = notice
        )
    }

    /** 放弃表单：把未入库的草稿照片删掉，别留垃圾 */
    fun discardForm() {
        val cur = _form.value
        val toDelete = cur.draftPhotos.map { it.path }
        ocrPending.clear()
        _form.value = FormState()
        if (toDelete.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                toDelete.forEach { photos.delete(it) }
            }
        }
    }

    /** 保存完成后清空草稿状态（照片已入库，不能删文件） */
    fun finishForm() {
        ocrPending.clear()
        _form.value = FormState()
    }

    /**
     * 保存药品。
     *
     * v1.1 起唯一必填项是药品名称（日期校验随字段一起删了）。
     * 拍照时间 photoAt：编辑已有记录时保留原值；新建则取草稿里最早一张照片的拍下时刻；
     * 没照片（纯手工录入）则为 null。照片行的 createdAt 也记拍下时刻而不是保存时刻。
     */
    fun save(onResult: (SaveResult) -> Unit) {
        val cur = _form.value
        if (cur.saving) return
        val form = cur.form
        val medicineId = cur.targetId

        val errors = LinkedHashMap<String, String>()
        if (form.name.isBlank()) errors["name"] = "药品名称不能为空"

        if (errors.isNotEmpty()) {
            _form.value = cur.copy(errors = errors)
            onResult(SaveResult.Invalid(errors))
            return
        }

        _form.value = cur.copy(errors = emptyMap(), saving = true)

        viewModelScope.launch {
            val id = withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val firstDraftAt = cur.draftPhotos.minOfOrNull { it.takenAt }
                val photoAt = cur.photoAt ?: firstDraftAt
                val entity = Medicine(
                    id = medicineId ?: 0,
                    name = form.name.trim(),
                    manufacturer = form.manufacturer.trimOrNull(),
                    dosePerUnit = form.dosePerUnit.trimOrNull(),
                    packTotal = form.packTotal.trimOrNull(),
                    usageMethod = form.usageMethod.trimOrNull(),
                    usageDosage = form.usageDosage.trimOrNull(),
                    confirmedAt = now,
                    photoAt = photoAt
                )
                val savedId = if (medicineId == null) {
                    dao.insertMedicine(entity)
                } else {
                    dao.updateMedicine(entity)
                    medicineId
                }

                for (p in cur.draftPhotos) {
                    dao.insertPhoto(
                        Photo(
                            medicineId = savedId,
                            filePath = p.path,
                            kind = Photo.KIND_ORIGINAL,
                            createdAt = p.takenAt
                        )
                    )
                }

                // 字段记录：只留 6 个业务字段的最终值。P0 只写 final_value；
                // 留痕是为了以后能拿 ocr_value/extracted_value 与之对比。
                dao.deleteFieldRecords(savedId)
                dao.insertFieldRecords(
                    listOf(
                        "name" to entity.name,
                        "manufacturer" to entity.manufacturer,
                        "dose_per_unit" to entity.dosePerUnit,
                        "pack_total" to entity.packTotal,
                        "usage_method" to entity.usageMethod,
                        "usage_dosage" to entity.usageDosage
                    ).map { (f, v) ->
                        FieldRecord(
                            medicineId = savedId,
                            fieldName = f,
                            ocrValue = null,
                            extractedValue = null,
                            finalValue = v,
                            confidence = null,
                            sourceBlockIds = null,
                            editedByUser = true
                        )
                    }
                )
                savedId
            }
            finishForm()
            onResult(SaveResult.Ok(id))
        }
    }

    // ---------------- 照片 / 删除 ----------------

    /** 相册导入：复制进私有目录后回调绝对路径（复制在 IO 线程做） */
    fun importFromUri(uri: Uri, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { photos.copyFromUri(uri) }
            if (path != null) addDraftPhoto(path)
            onDone(path)
        }
    }

    /**
     * 删除药品 + 级联删照片文件（验收标准第 3 条）。
     *
     * 顺序（文档 3.5.3）：先读路径 → 删库（CASCADE 连带 photo/ocr_raw/field_record）
     * → 再删文件。宁可"库没了文件残留"（下次启动清扫），
     * 也不能"库还在但图片没了"（列表出现打不开的卡片）。
     */
    fun deleteMedicine(id: Long, onDone: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val paths = dao.findPhotoPaths(id)
                dao.deleteMedicineById(id)
                for (p in paths) photos.delete(p)
            }
            onDone()
        }
    }

    /**
     * 启动清扫：删掉 photos/ 下库里没记录的文件。
     * 与「先删库记录、再删文件」的顺序配套，收掉残留垃圾。
     * 注意：表单里未保存的草稿照片不能被清扫掉，所以清扫时把当前草稿路径也算"已知"。
     */
    fun startupHousekeeping() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val known = dao.allPhotoPaths() + _form.value.draftPhotos.map { it.path }
                photos.deleteOrphans(known)
            } catch (t: Throwable) {
                // 清扫失败不影响使用，下次启动再试
            }
        }
    }

    private fun String.trimOrNull(): String? = trim().ifEmpty { null }

    companion object {
        /**
         * 转义 LIKE 通配符。DAO 里写了 `ESCAPE '\'`，所以把 `\` `%` `_` 前面加反斜杠即可。
         * 反斜杠必须**第一个**替换，否则先转义 % 生成的反斜杠会被二次转义。
         */
        fun escapeLike(raw: String): String = raw
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
    }
}

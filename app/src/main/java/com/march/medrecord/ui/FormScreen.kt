package com.march.medrecord.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 录入 / 编辑表单。v1.1 只保留 6 个业务字段：药品名称 / 生产厂家 / 单片计量 /
 * 整盒计量 / 服用方式 / 服用剂量（用户 2026-12-15 拍板删除批号、生产日期、有效期）。
 *
 * 文档 3.6 落地点：
 * - 规则 5：不做"只读结果页 + 编辑按钮"，直接给可编辑表单 —— 本页就是表单本身
 * - 规则 2：输入文字 16sp、标签 14sp、药名 20sp
 * - 规则 8：检测到用户输错（药名为空）就地提示，不静默丢弃
 *
 * OCR（v1.1）：照片拍完/导入后自动跑离线 OCR，识别结果只预填进**空白**字段，
 * 用户可以看、可以改；**不会自动保存**。提示条写明"已从照片识别，请核对后保存"。
 *
 * 注意：表单状态全部来自 ViewModel（[MedViewModel.form]），本页不持有任何字段状态。
 * 原因见 [FormState] 注释 —— 进拍照页再返回时本 Composable 会重新组合，
 * 放在 remember 里的草稿会丢，用户刚打的字全清空。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FormScreen(
    vm: MedViewModel,
    medicineId: Long?,
    onBack: () -> Unit,
    onSaved: (Long) -> Unit,
    onTakeMore: () -> Unit,
    onPickMore: () -> Unit
) {
    val state by vm.form.collectAsState()

    // 进入本页时建立草稿；从拍照页返回时 targetId 不变，beginForm 直接返回，
    // 所以已输入的内容与已拍的照片都还在。
    LaunchedEffect(medicineId) { vm.beginForm(medicineId) }

    fun handleBack() {
        vm.discardForm()
        onBack()
    }
    BackHandler { handleBack() }

    // v1.1.2 需求 1：键盘遮挡输入框
    // 外层（MainActivity）已让出 systemBars ∪ ime 的高度，这里负责两件事：
    // 1) 输入框获得焦点时 bringIntoView —— 滚动区把该输入框（含其下方 error 提示）滚到可见位置；
    // 2) 键盘弹出/收起把滚动区视口高度压矮后，对最后获得焦点的输入框再 bringIntoView 一次，
    //    保证正在编辑的输入框仍完整可见。用视口高度变化（onSizeChanged）作为触发，
    //    不直接读 WindowInsets.ime——外层 windowInsetsPadding 已把 ime inset 消费掉。
    var focusedRequester by remember { mutableStateOf<BringIntoViewRequester?>(null) }
    var viewportHeight by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(viewportHeight) {
        if (viewportHeight > 0) {
            val requester = focusedRequester ?: return@LaunchedEffect
            // 等布局收缩稳定后再滚动
            delay(150)
            scope.launch { runCatching { requester.bringIntoView() } }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {

        TopAppBar(
            title = {
                Text(if (medicineId == null) "新增药品" else "编辑药品", fontSize = 20.sp)
            },
            navigationIcon = {
                IconButton(onClick = { handleBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .onSizeChanged { viewportHeight = it.height }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {

            Text(
                "带 * 的是必填；其余药盒上没有就留空。",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 4.dp)
            )

            // OCR 轻提示：识别中 / 识别完提示核对 / 没识别到
            if (state.ocrBusy || state.ocrNotice != null) {
                Text(
                    if (state.ocrBusy) "正在识别照片文字…" else (state.ocrNotice ?: ""),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }

            val f = state.form
            FormField(
                label = "药品名称 *",
                value = f.name,
                onValue = { v -> vm.updateForm { it.copy(name = v) } },
                error = state.errors["name"],
                big = true,
                onBecomeFocused = { r -> focusedRequester = r }
            )
            FormField(
                label = "生产厂家",
                value = f.manufacturer,
                onValue = { v -> vm.updateForm { it.copy(manufacturer = v) } },
                error = state.errors["manufacturer"],
                onBecomeFocused = { r -> focusedRequester = r }
            )
            FormField(
                label = "单片计量（如 0.25g）",
                value = f.dosePerUnit,
                onValue = { v -> vm.updateForm { it.copy(dosePerUnit = v) } },
                error = state.errors["dosePerUnit"],
                onBecomeFocused = { r -> focusedRequester = r }
            )
            FormField(
                label = "整盒计量（如 24片）",
                value = f.packTotal,
                onValue = { v -> vm.updateForm { it.copy(packTotal = v) } },
                error = state.errors["packTotal"],
                onBecomeFocused = { r -> focusedRequester = r }
            )
            FormField(
                label = "服用方式（如 口服）",
                value = f.usageMethod,
                onValue = { v -> vm.updateForm { it.copy(usageMethod = v) } },
                error = state.errors["usageMethod"],
                onBecomeFocused = { r -> focusedRequester = r }
            )
            FormField(
                label = "服用剂量（如 一次1粒 一日3次）",
                value = f.usageDosage,
                onValue = { v -> vm.updateForm { it.copy(usageDosage = v) } },
                error = state.errors["usageDosage"],
                onBecomeFocused = { r -> focusedRequester = r }
            )

            // 照片区
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(onClick = onTakeMore, modifier = Modifier.weight(1f)) {
                    Text("拍一张", fontSize = 16.sp)
                }
                OutlinedButton(onClick = onPickMore, modifier = Modifier.weight(1f)) {
                    Text("从相册", fontSize = 16.sp)
                }
            }
            Text(
                if (state.draftPhotos.isEmpty()) "还没有添加照片"
                else "待保存照片 ${state.draftPhotos.size} 张（保存后一并入库）",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )

            // 拍照时间：取草稿里最早一张照片的拍下时刻；编辑已有记录则沿用库里的原值
            val photoAt = state.photoAt ?: state.draftPhotos.minOfOrNull { it.takenAt }
            if (photoAt != null) {
                Text(
                    "拍照时间：" + com.march.medrecord.util.TimeFormat.dateTime(photoAt),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                )
            }

            Text(
                "提示：录入结果仅供参考，用药请以药品说明书和医嘱为准。",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
            )
        }

        // 保存：全宽大按钮
        Button(
            onClick = {
                if (state.saving) return@Button
                vm.save { result ->
                    when (result) {
                        is SaveResult.Ok -> onSaved(result.id)
                        // 错误已写回 state.errors，界面自动就地标红
                        is SaveResult.Invalid -> Unit
                    }
                }
            },
            enabled = !state.saving,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .height(56.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(if (state.saving) "保存中…" else "保存", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FormField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    error: String? = null,
    big: Boolean = false,
    onBecomeFocused: (BringIntoViewRequester) -> Unit = {}
) {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    Column(
        // requester 绑在「输入框 + 下方 error 提示」整体上：滚动时两者一起进入可视区
        modifier = Modifier.bringIntoViewRequester(requester)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValue,
            label = { Text(label, fontSize = 14.sp) },
            singleLine = true,
            isError = error != null,
            textStyle = TextStyle(fontSize = if (big) 20.sp else 16.sp),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focusState ->
                    if (focusState.isFocused) {
                        onBecomeFocused(requester)
                        // 等键盘弹出/布局稳定后滚动；被打断会以 CancellationException 结束，无害
                        scope.launch {
                            delay(150)
                            runCatching { requester.bringIntoView() }
                        }
                    }
                }
        )
        if (error != null) {
            Text(
                error,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
        }
    }
}

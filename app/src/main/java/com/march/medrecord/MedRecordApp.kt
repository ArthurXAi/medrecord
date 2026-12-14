package com.march.medrecord

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.march.medrecord.ui.CameraScreen
import com.march.medrecord.ui.DetailScreen
import com.march.medrecord.ui.FormScreen
import com.march.medrecord.ui.HomeScreen
import com.march.medrecord.ui.MedViewModel
import com.march.medrecord.ui.theme.MedRecordTheme

/**
 * 导航状态。本 App 只有 4 个页面、无深链、无跨页共享栈，用 sealed 状态自己管，
 * 不引 navigation-compose —— 少一个依赖，返回行为也集中在一处。
 *
 * 注意：Form 不带 draftPhoto 参数。照片一律先进 ViewModel 的草稿列表再进表单，
 * 这样从拍照页返回表单时，已输入字段和已拍照片都不会丢（见 FormState 注释）。
 */
sealed interface Screen {
    data object Home : Screen
    data class Detail(val id: Long) : Screen
    /** medicineId 为空 = 新建 */
    data class Form(val medicineId: Long?) : Screen
    /** returnToMedicineId 为空 = 从首页新建流程进来的拍照 */
    data class Camera(val returnToMedicineId: Long?) : Screen
}

class MedRecordApp : Application()

@Composable
fun MedRecordRoot(appContext: Application) {
    val vm: MedViewModel = viewModel { MedViewModel(appContext) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }

    // 相册导入的唯一入口：先复制进私有目录并挂到草稿，再回到表单。
    // 新建和编辑走同一条路 —— 之前分两个 purpose，新建分支点相册后静默无反应。
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val target = when (val s = screen) {
            is Screen.Form -> s.medicineId
            else -> null
        }
        vm.importFromUri(uri) { path ->
            if (path != null) screen = Screen.Form(target)
        }
    }

    fun launchPicker() {
        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    LaunchedEffect(Unit) { vm.startupHousekeeping() }

    MedRecordTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when (val s = screen) {
                is Screen.Home -> HomeScreen(
                    vm = vm,
                    onOpen = { id -> screen = Screen.Detail(id) },
                    onTakePhoto = { screen = Screen.Camera(null) },
                    onImport = { launchPicker() },
                    onManualAdd = { screen = Screen.Form(null) }
                )

                is Screen.Detail -> DetailScreen(
                    vm = vm,
                    id = s.id,
                    onBack = { screen = Screen.Home },
                    onEdit = { screen = Screen.Form(s.id) },
                    onDeleted = { screen = Screen.Home }
                )

                is Screen.Form -> FormScreen(
                    vm = vm,
                    medicineId = s.medicineId,
                    // 从详情进来编辑的，返回回详情；从首页新建的，返回回首页
                    onBack = {
                        screen = if (s.medicineId != null) Screen.Detail(s.medicineId) else Screen.Home
                    },
                    onSaved = { id -> screen = Screen.Detail(id) },
                    onTakeMore = { screen = Screen.Camera(s.medicineId) },
                    onPickMore = { launchPicker() }
                )

                is Screen.Camera -> CameraScreen(
                    onCaptured = { path ->
                        // 先进草稿再回表单，顺序不能反：表单 beginForm 依赖草稿已就位
                        vm.addDraftPhoto(path)
                        screen = Screen.Form(s.returnToMedicineId)
                    },
                    onCancel = {
                        screen = if (s.returnToMedicineId == null) Screen.Home
                        else Screen.Form(s.returnToMedicineId)
                    }
                )
            }
        }
    }
}

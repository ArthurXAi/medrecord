package com.march.medrecord.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.march.medrecord.util.PhotoStore

/**
 * 拍照页（CameraX）。
 *
 * 取景引导：文档 2.1 / 3.2 要求"四角对齐、字高提示"。这里给可用版 ——
 * 顶部一条明确提示 + 中央取景框（半透明外围遮罩），不做实时边缘检测（那是 P1 预处理）。
 *
 * 照片直接落到 files/photos/（PhotoStore.newCaptureFile），回调绝对路径给表单。
 */
@Composable
fun CameraScreen(
    onCaptured: (String) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val askPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> granted = ok }

    LaunchedEffect(Unit) {
        if (!granted) askPermission.launch(Manifest.permission.CAMERA)
    }

    if (!granted) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("拍照需要相机权限", fontSize = 18.sp)
                Text("照片只存在本机，不会上传到任何服务器。", fontSize = 16.sp)
                Button(onClick = { askPermission.launch(Manifest.permission.CAMERA) }) {
                    Text("授予权限", fontSize = 16.sp)
                }
                TextButton(onClick = onCancel) { Text("返回", fontSize = 16.sp) }
            }
        }
        return
    }

    CameraCapture(onCaptured = onCaptured, onCancel = onCancel)
}

@Composable
private fun CameraCapture(onCaptured: (String) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }

    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    /**
     * 绑定 preview + imageCapture。必须在 provider 就绪**且** PreviewView 挂载后调用，
     * 两个条件谁后到都要能触发，所以抽成一个函数给两处调。
     */
    fun bindNow(p: ProcessCameraProvider? = provider, pv: PreviewView? = previewView) {
        if (p == null || pv == null) return
        try {
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(pv.surfaceProvider)
            }
            p.unbindAll()
            p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
        } catch (t: Throwable) {
            errorMsg = "相机启动失败：${t.message}"
        }
    }

    DisposableEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                provider = future.get()
                bindNow()
            } catch (t: Throwable) {
                errorMsg = "相机初始化失败：${t.message}"
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            try { provider?.unbindAll() } catch (_: Throwable) { }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {

        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).also { pv ->
                    pv.scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewView = pv
                    bindNow(pv = pv)
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // 取景框：中央矩形，四周压暗，提示"把药盒放进去"
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.22f)
                        .background(Color(0x66000000))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.56f)
                ) {
                    // 框线用四角表示
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp)
                            .background(Color(0x00000000))
                            .let { it }
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.22f)
                        .background(Color(0x66000000))
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭", tint = Color.White)
                }
                Surface(color = Color(0x99000000), shape = RoundedCornerShape(10.dp)) {
                    Text(
                        "把药盒正面整个放进取景框，尽量对准、避免反光。药名、厂家、规格、用法用量在同一面最好。",
                        color = Color.White,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                errorMsg?.let {
                    Text(it, color = Color(0xFFFFB4AB), fontSize = 14.sp)
                }
                Button(
                    onClick = {
                        if (capturing) return@Button
                        capturing = true
                        errorMsg = null

                        val file = PhotoStore(context).newCaptureFile()
                        val opts = ImageCapture.OutputFileOptions.Builder(file).build()
                        imageCapture.takePicture(
                            opts,
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                                    capturing = false
                                    if (file.length() > 0) {
                                        onCaptured(file.absolutePath)
                                    } else {
                                        errorMsg = "照片写入失败（0 字节），请重试"
                                    }
                                }

                                override fun onError(e: ImageCaptureException) {
                                    capturing = false
                                    errorMsg = "拍照失败：${e.message}"
                                }
                            }
                        )
                    },
                    enabled = !capturing,
                    modifier = Modifier.size(72.dp),
                    shape = CircleShape
                ) {
                    Icon(
                        Icons.Filled.PhotoCamera,
                        contentDescription = "拍照",
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
                Text(
                    if (capturing) "正在保存…" else "点按拍照",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

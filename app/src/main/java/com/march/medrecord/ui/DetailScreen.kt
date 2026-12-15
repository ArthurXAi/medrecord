package com.march.medrecord.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.march.medrecord.data.Medicine
import com.march.medrecord.util.Share
import com.march.medrecord.util.ShareText
import java.io.File

/**
 * 详情页：**一屏一药品，6 个业务字段不折叠、不分 tab**（v1.1 删除批号/生产日期/有效期）。
 *
 * v1.1 新增：
 * - 拍照时间行（精确到分钟）
 * - 点缩略图 → 全屏看原图（不裁切，ContentScale.Fit，可双指缩放/双击复位，
 *   多张照片可用左右箭头逐张翻看；返回键先关大图再回详情）
 *
 * 规则 8：删除要二次确认，且弹窗里明说"照片也会一并删除"。
 *
 * v1.1.2 新增：顶部 AppBar「分享」按钮 + 底部「发送到微信」按钮，
 * 走系统分享面板（ACTION_SEND text/plain，EXTRA_TEXT 为 [ShareText.format] 生成的全部字段文本）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    vm: MedViewModel,
    id: Long,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDeleted: () -> Unit
) {
    val context = LocalContext.current
    val medicineFlow = remember(id) { vm.observeDetail(id) }
    val medicine by medicineFlow.collectAsState(initial = null)
    val photoFlow = remember(id) { vm.observePhotos(id) }
    val photos by photoFlow.collectAsState(initial = emptyList())

    var showDeleteDialog by remember { mutableStateOf(false) }
    // 大图预览：当前看到的照片下标（null = 没打开）
    var previewIndex by remember { mutableStateOf<Int?>(null) }

    BackHandler { onBack() }

    // 全屏看大图（放在 Column 之前，覆盖整个屏幕）
    val pv = previewIndex
    if (pv != null && photos.isNotEmpty()) {
        PhotoViewerDialog(
            photos = photos.map { it.filePath },
            initialIndex = pv.coerceIn(0, photos.size - 1),
            onDismiss = { previewIndex = null }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("药品详情", fontSize = 20.sp) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            actions = {
                IconButton(onClick = {
                    medicine?.let { Share.send(context, ShareText.format(it)) }
                }, enabled = medicine != null) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = "发送到微信",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = { showDeleteDialog = true }) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "删除",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        )

        val m = medicine
        if (m == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (photos.isEmpty()) "已删除" else "加载中…", fontSize = 16.sp)
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                // 照片横滑：多张时能一一看（复购核对的关键）；点任意一张全屏看原图
                if (photos.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(photos, key = { it.id }) { p ->
                            val f = File(p.filePath)
                            val idx = photos.indexOf(p)
                            Box(
                                modifier = Modifier
                                    .size(200.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .clickable(enabled = f.exists()) { previewIndex = idx }
                            ) {
                                if (f.exists()) {
                                    AsyncImage(
                                        model = f,
                                        contentDescription = "药品照片，点按查看大图",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Text(
                                        "文件丢失",
                                        fontSize = 14.sp,
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "共 ${photos.size} 张照片，可左右滑动；点照片看大图",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Text(
                    m.name,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 12.dp)
                )
                PhotoTimeDetailLine(m.photoAt, modifier = Modifier.padding(top = 4.dp))

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        DetailRow("药品名称", m.name)
                        DetailRow("生产厂家", m.manufacturer)
                        DetailRow("单片计量", m.dosePerUnit)
                        DetailRow("整盒计量", m.packTotal)
                        DetailRow("服用方式", m.usageMethod)
                        DetailRow("服用剂量", m.usageDosage)
                    }
                }

                Text(
                    "本记录仅用于复购核对，不构成用药建议。用药请遵医嘱并阅读说明书。",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                )
            }

            // v1.1.2：发送到微信（系统分享面板）+ 删除 / 编辑
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { Share.send(context, ShareText.format(m)) },
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Text("发送到微信", fontSize = 16.sp, modifier = Modifier.padding(start = 8.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showDeleteDialog = true },
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) {
                        Text("删除", fontSize = 16.sp, color = MaterialTheme.colorScheme.error)
                    }
                    Button(
                        onClick = onEdit,
                        modifier = Modifier.weight(2f).height(52.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("编辑", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    // 规则 8：二次确认 + 明说照片也会删
    if (showDeleteDialog) {
        val photoCount = photos.size
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("删除这条记录？", fontSize = 20.sp) },
            text = {
                Text(
                    "「${medicine?.name ?: ""}」的资料和 $photoCount 张照片会一并删除，删除后无法恢复。",
                    fontSize = 16.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteDialog = false
                    vm.deleteMedicine(id) { onDeleted() }
                }) {
                    Text("删除", fontSize = 16.sp, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("取消", fontSize = 16.sp)
                }
            }
        )
    }
}

/**
 * 全屏看大图（Dialog 铺满屏幕，黑底）。
 * - 原图 ContentScale.Fit，不裁切；
 * - 双指缩放（1x~4x），双击复位；切换照片时复位；
 * - 多张时可点左右箭头翻，或左右滑动翻；
 * - 点左上角关闭或按系统返回键回到详情页。
 */
@Composable
private fun PhotoViewerDialog(
    photos: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit
) {
    var index by remember { mutableStateOf(initialIndex) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            val path = photos.getOrNull(index)
            if (path != null && File(path).exists()) {
                AsyncImage(
                    model = File(path),
                    contentDescription = "药品照片大图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = zoom,
                            scaleY = zoom,
                            translationX = offsetX,
                            translationY = offsetY
                        )
                        .pointerInput(index) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                val nz = (zoom * gestureZoom).coerceIn(1f, 4f)
                                // 复位在 1x 时把位移清零
                                if (nz <= 1f) {
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    offsetX += pan.x
                                    offsetY += pan.y
                                }
                                zoom = nz
                            }
                        }
                        .pointerInput(index) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (zoom > 1f) {
                                        zoom = 1f; offsetX = 0f; offsetY = 0f
                                    } else {
                                        zoom = 2f
                                    }
                                },
                                onTap = {
                                    // 放大状态下单击也复位，避免看不清时卡住
                                    if (zoom > 1f) {
                                        zoom = 1f; offsetX = 0f; offsetY = 0f
                                    }
                                }
                            )
                        }
                )
            } else {
                Text(
                    "照片文件丢失",
                    color = Color.White,
                    fontSize = 16.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            // 顶部：关闭 + 第几张/共几张
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭", tint = Color.White)
                }
                Text(
                    "${index + 1} / ${photos.size}",
                    color = Color.White,
                    fontSize = 16.sp
                )
                if (zoom > 1f) {
                    Text(
                        "  缩放 ${"%.1f".format(zoom)}x",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 14.sp
                    )
                }
            }

            // 底部：左右箭头翻看
            if (photos.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            if (index > 0) {
                                index--; zoom = 1f; offsetX = 0f; offsetY = 0f
                            }
                        },
                        enabled = index > 0
                    ) {
                        Text("上一张", color = if (index > 0) Color.White else Color.Gray, fontSize = 16.sp)
                    }
                    Text("共 ${photos.size} 张", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
                    TextButton(
                        onClick = {
                            if (index < photos.size - 1) {
                                index++; zoom = 1f; offsetX = 0f; offsetY = 0f
                            }
                        },
                        enabled = index < photos.size - 1
                    ) {
                        Text(
                            "下一张",
                            color = if (index < photos.size - 1) Color.White else Color.Gray,
                            fontSize = 16.sp
                        )
                    }
                }
            }
        }
    }
}

/** 字段名 14sp + 值 16sp；值空时显示"未填"而不是空白，避免误以为漏渲染 */
@Composable
private fun DetailRow(label: String, value: String?) {
    if (!value.isNullOrBlank()) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            Text(
                label,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Text(value, fontSize = 16.sp, modifier = Modifier.padding(top = 2.dp))
        }
    } else {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            Text(
                label,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
            )
            Text(
                "未填",
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

package com.march.medrecord.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.march.medrecord.data.MedicineWithFirstPhoto
import com.march.medrecord.util.DateValidator
import com.march.medrecord.ui.theme.MedColors
import java.io.File

/**
 * 首页 / 列表页。
 *
 * 文档 3.6 硬规则落地点：
 * - 规则 1：单列卡片（LazyColumn + 一行一张 Card），不做双列
 * - 规则 2：药名 22sp（关键值 ≥20sp）、厂家 16sp（正文 ≥16sp）、"有效期"标签 14sp
 * - 规则 4：底部只有一个大的「拍照」按钮，56dp 高、全宽；相册与手工录入放上面且弱化为 TextButton
 * - 补充条：过期不用颜色单独表达，卡片上始终有文字"已过期 N 天"/"N 天后到期"
 */
@Composable
fun HomeScreen(
    vm: MedViewModel,
    onOpen: (Long) -> Unit,
    onTakePhoto: () -> Unit,
    onImport: () -> Unit,
    onManualAdd: () -> Unit
) {
    val keyword by vm.keyword.collectAsState()
    val list by vm.list.collectAsState()

    Column(modifier = Modifier.fillMaxSize()) {

        // ---- 顶部：搜索 ----
        OutlinedTextField(
            value = keyword,
            onValueChange = { vm.keyword.value = it },
            label = { Text("搜索药名 / 厂家 / 规格", fontSize = 14.sp) },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        // ---- 次级入口：弱化，不是主操作 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Start
        ) {
            TextButton(onClick = onImport) {
                Text("从相册导入", fontSize = 14.sp)
            }
            TextButton(onClick = onManualAdd) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("手工录入", fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp))
            }
        }

        // ---- 列表：撑满剩余空间 ----
        if (list.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (keyword.isBlank()) "还没有记录。拍一张药盒开始吧。" else "没搜到匹配的药品",
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(list, key = { it.id }) { item ->
                    MedicineCard(item = item, onClick = { onOpen(item.id) })
                }
            }
        }

        // ---- 底部：唯一主操作，大按钮 ----
        androidx.compose.material3.Button(
            onClick = onTakePhoto,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp, top = 4.dp)
                .height(56.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(
                "拍照记录",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

@Composable
private fun MedicineCard(item: MedicineWithFirstPhoto, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {

            // 照片：复购核对的依据，给它足够大的展示面积
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (item.firstPhotoPath != null && File(item.firstPhotoPath).exists()) {
                    AsyncImage(
                        model = File(item.firstPhotoPath),
                        contentDescription = "药品照片",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("无图", fontSize = 12.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }

            Column(modifier = Modifier.padding(start = 12.dp)) {
                // 关键值 ≥ 20sp
                Text(
                    item.name,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!item.manufacturer.isNullOrBlank()) {
                    Text(
                        item.manufacturer,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                val spec = listOfNotNull(item.dosePerUnit, item.packTotal)
                    .filter { it.isNotBlank() }
                    .joinToString(" × ")
                if (spec.isNotBlank()) {
                    Text(
                        spec,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                ExpiryLine(item.expireDate, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/**
 * 过期状态行：**文字先行**，颜色只作辅助。
 * 例：「已过期 12 天」/「还有 20 天到期」/「有效期至 2027-03-31」
 */
@Composable
fun ExpiryLine(expireDate: String?, modifier: Modifier = Modifier) {
    val today = DateValidator.today()
    val exp = DateValidator.parseOrNull(expireDate)

    val (text, color) = when {
        expireDate.isNullOrBlank() -> "有效期未填" to MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
        exp == null -> "有效期格式异常：$expireDate" to MedColors.NearExpiry
        !exp.isAfter(today) -> {
            val days = java.time.temporal.ChronoUnit.DAYS.between(exp, today)
            "已过期 $days 天" to MedColors.Expired
        }
        java.time.temporal.ChronoUnit.DAYS.between(today, exp) <= 30L -> {
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, exp)
            "还有 $days 天到期" to MedColors.NearExpiry
        }
        else -> "有效期至 $expireDate" to MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
    }

    Text(text = text, fontSize = 14.sp, color = color, modifier = modifier)
}

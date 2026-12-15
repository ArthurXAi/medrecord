package com.march.medrecord

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.march.medrecord.ui.theme.MedRecordTheme

/**
 * 唯一 Activity。所有页面在 [MedRecordRoot] 里按状态切换。
 *
 * 注意：enableEdgeToEdge 之后内容会画到状态栏/导航栏底下，
 * 所以整棵树必须加 systemBars 内边距，否则首页搜索框会被状态栏压住。
 *
 * v1.1.2：底边改为 systemBars ∪ ime —— 软键盘弹起时整棵树让出键盘高度，
 * 表单滚动区随之缩短、底部保存按钮抬到键盘上方（键盘收起即恢复）。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MedRecordTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime)),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MedRecordRoot(application as MedRecordApp)
                }
            }
        }
    }
}

package com.march.medrecord.ocr

import android.app.Application
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.File

/**
 * 离线 OCR 引擎抽象。
 *
 * 默认实现 [MlKitOcrEngine] 用 ML Kit bundled 中文模型（模型打在 APK 里，不出手机、不联网）。
 * 抽成接口是为了让 ViewModel 单测能注入假引擎，不在 Robolectric 里加载 ML Kit 原生库。
 */
interface OcrEngine {
    /**
     * 识别一张本地图片里的文字，按行返回（保留版面顺序）。
     * 回调在主线程触发。失败或无文字一律回调空列表，**不抛异常**（OCR 失败不能影响表单录入）。
     */
    fun recognize(path: String, onResult: (List<String>) -> Unit)
}

/** ML Kit Text Recognition v2 bundled（中文）。懒初始化：构造时不做任何重活。 */
class MlKitOcrEngine(private val app: Application) : OcrEngine {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    override fun recognize(path: String, onResult: (List<String>) -> Unit) {
        try {
            val file = File(path)
            if (!file.exists() || file.length() <= 0L) {
                onResult(emptyList())
                return
            }
            val image = InputImage.fromFilePath(app, Uri.fromFile(file))
            recognizer.process(image)
                .addOnSuccessListener { text: Text -> onResult(flattenLines(text)) }
                .addOnFailureListener { onResult(emptyList()) }
        } catch (t: Throwable) {
            // 模型缺失 / 图片解码失败等都不许崩
            onResult(emptyList())
        }
    }

    private fun flattenLines(text: Text): List<String> {
        val lines = ArrayList<String>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val t = line.text.trim()
                if (t.isNotEmpty()) lines.add(t)
            }
        }
        if (lines.isEmpty()) {
            val whole = text.text
            if (whole.isNotBlank()) {
                whole.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { lines.add(it) }
            }
        }
        return lines
    }
}

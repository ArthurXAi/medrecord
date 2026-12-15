package com.march.medrecord.util

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

/**
 * 照片文件管理器。
 *
 * 落盘位置：context.files.filesDir/photos/（即 `files/photos/`，
 * 验收标准第 3 条要求能被 `adb shell run-as <pkg> ls files/photos/` 直接看到）。
 * 数据库只存**绝对路径**，不存 BLOB（方案文档 3.5.3）。
 *
 * 为什么不用 cacheDir：cacheDir 会被系统在低存储时静默清空，
 * 而"照片是一等公民"——照片丢了这 App 就失去意义，必须放 filesDir。
 */
class PhotoStore(private val context: Context) {

    private val root: File
        get() = File(context.filesDir, "photos").also { if (!it.exists()) it.mkdirs() }

    /**
     * 从相册 Uri 复制一份到私有目录。
     * 返回绝对路径；失败返回 null（不抛，让调用方给用户提示）。
     */
    fun copyFromUri(uri: Uri): String? {
        return try {
            val name = "img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
            val dest = File(root, name)
            val input: InputStream = context.contentResolver.openInputStream(uri) ?: return null
            input.use { ins ->
                FileOutputStream(dest).use { out ->
                    ins.copyTo(out, DEFAULT_BUFFER_SIZE)
                }
            }
            if (dest.length() > 0) dest.absolutePath else null
        } catch (t: Throwable) {
            null
        }
    }

    /** 拍照产出直接落在这里（CameraX OutputFileOptions 用这个文件） */
    fun newCaptureFile(): File {
        val name = "img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
        return File(root, name)
    }

    fun exists(path: String): Boolean = File(path).exists()

    /** 删除单个文件。文件不存在也返回 true（幂等，删两次不算错误）。 */
    fun delete(path: String): Boolean {
        return try {
            val f = File(path)
            if (!f.exists()) return true
            // 只允许删 photos 目录下的文件，防手滑路径穿越删到别处
            if (f.canonicalPath.startsWith(root.canonicalPath + File.separator)) {
                f.delete()
            } else {
                false
            }
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * 清扫孤儿文件：photos 下有、但库里没有路径记录的文件一律删掉。
     * 用于「先删库记录、后删文件」万一失败、或表单被放弃/进程被杀留下的残留。
     * 返回删除的文件数。
     */
    fun deleteOrphans(knownPaths: Collection<String>): Int {
        val known = knownPaths.mapNotNull {
            try { File(it).canonicalPath } catch (t: Throwable) { null }
        }.toSet()
        var removed = 0
        val files = root.listFiles() ?: return 0
        for (f in files) {
            if (!f.isFile) continue
            val cp = try { f.canonicalPath } catch (t: Throwable) { continue }
            if (cp !in known) {
                if (f.delete()) removed++
            }
        }
        return removed
    }

    /** photos 目录下现存文件列表（验收/自检用） */
    fun listAll(): List<File> = root.listFiles()?.filter { it.isFile } ?: emptyList()

    companion object {
        /**
         * 照片的"拍下/导入时刻"：
         * - 相机拍完 CameraX 写文件，lastModified 就是拍下那一刻；
         * - 相册导入 copyFromUri 复制出来的文件，lastModified 是复制时间（≈导入时间，可接受）。
         * 文件不存在或时间戳异常（<=0）时退回当前时间，保证不返回非法值。
         */
        fun captureTime(path: String): Long {
            val t = try { File(path).lastModified() } catch (e: Throwable) { 0L }
            return if (t > 0L) t else System.currentTimeMillis()
        }
    }
}

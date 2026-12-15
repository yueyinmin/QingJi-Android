package com.qingji.app.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File

/** 崩溃日志双写：应用私有目录 + 公开 Downloads/QingJi，便于用户直接回传。 */
object CrashLogStore {

    fun save(context: Context, thread: Thread, throwable: Throwable) {
        val time = System.currentTimeMillis()
        val name = "qingji-crash-$time.txt"
        val text = buildString {
            append("package=com.qingji.app\n")
            append("thread=").append(thread.name).append('\n')
            append("time=").append(time).append('\n')
            append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
            append("android=").append(Build.VERSION.SDK_INT).append('\n')
            append("stack:\n")
            append(android.util.Log.getStackTraceString(throwable))
        }
        runCatching {
            val dir = File(context.filesDir, "crash")
            if (!dir.exists()) dir.mkdirs()
            File(dir, name).writeText(text, Charsets.UTF_8)
        }
        saveTextToDownloads(context, name, text)
        Log.e("QingJiCrash", text)
    }

    /** 把文本存到 Download/QingJi（崩溃日志与错误日志导出共用）。 */
    fun saveTextToDownloads(context: Context, name: String, text: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveToMediaStore(context, name, text)
        } else {
            saveToLegacyDownloads(name, text)
        }
        true
    }.getOrDefault(false)

    private fun saveToMediaStore(context: Context, name: String, text: String) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/QingJi")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        context.contentResolver.update(uri, values, null, null)
    }

    private fun saveToLegacyDownloads(name: String, text: String) {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "QingJi")
        if (!dir.exists()) dir.mkdirs()
        File(dir, name).writeText(text, Charsets.UTF_8)
    }
}

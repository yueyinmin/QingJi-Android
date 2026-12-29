package com.qingji.app.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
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

    /** 最新崩溃文件时间（毫秒），没有返回 null。 */
    fun latestCrashAt(context: Context): Long? =
        File(context.filesDir, "crash").listFiles()
            ?.filter { it.name.startsWith("qingji-crash-") }
            ?.maxOfOrNull { it.lastModified() }

    /** 还没提醒过的崩溃时间；提醒过返回 null，避免每次打开都弹。 */
    fun unseenCrashAt(context: Context): Long? {
        val latest = latestCrashAt(context) ?: return null
        val seen = context.getSharedPreferences("crash_rescue", Context.MODE_PRIVATE)
            .getLong("seen_crash_at", 0L)
        return if (latest > seen) latest else null
    }

    fun markCrashSeen(context: Context, crashAt: Long) {
        context.getSharedPreferences("crash_rescue", Context.MODE_PRIVATE)
            .edit().putLong("seen_crash_at", crashAt).apply()
    }

    /**
     * 把文本存到 Download/QingJi（崩溃日志与错误日志导出共用）。
     * 返回值必须说实话：以前 MediaStore 插入失败也返回 true，界面说「已导出到
     * Download/QingJi」，实际只有 Android/data 私有目录那份，文件管理器找不到。
     * 安卓 10 以下没有 Downloads 集合、又不申请存储权限，直接 false，
     * 调用方让用户用「另存到」自己选位置。
     */
    fun saveTextToDownloads(context: Context, name: String, text: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return saveBytesLegacy(context, name, text.toByteArray(Charsets.UTF_8))
        }
        var uri: android.net.Uri? = null
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/QingJi")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return false
            val out = context.contentResolver.openOutputStream(uri!!) ?: return false
            out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri!!, values, null, null)
            true
        }.getOrElse {
            uri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            false
        }
    }

    /**
     * 把任意文件（二进制也行）存到 Download/QingJi，普通文件管理器打开「下载」就能找到。
     * 安卓 10+ 走 MediaStore 不需要存储权限；更老的系统没有 Downloads 集合，
     * 又不申请存储权限，直接返回 false，调用方让用户用「另存到」自己选位置。
     * 写一半失败会删掉占位条目，不留 0 字节坏文件冒充备份。
     */
    fun saveFileToDownloads(context: Context, file: File, mimeType: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // API<29 没有 Downloads 集合：此前直接 false，每周自动备份
            // 在老系统上永远失败、补备永远欠账。改落应用专属外部目录
            // Download/QingJi（免权限、文件管理器可达），写完校验字节数。
            return saveFileLegacy(context, file)
        }
        var uri: android.net.Uri? = null
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/QingJi")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return false
            val out = context.contentResolver.openOutputStream(uri!!) ?: return false
            val copied = out.use { o -> file.inputStream().use { it.copyTo(o) } }
            // 完整性：拷贝字节数对不上源文件就不算存成功，
            // 删占位条目并报 false，调用方不记成功、会重试/补备。
            if (copied != file.length()) {
                runCatching { context.contentResolver.delete(uri!!, null, null) }
                return false
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri!!, values, null, null)
            true
        }.getOrElse {
            uri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            false
        }
    }


    /** API<29 落盘目录：应用专属外部 Download/QingJi，外部存储不可用时退 filesDir。 */
    fun legacyDownloadsDir(context: Context): File {
        val external = runCatching {
            context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
        }.getOrNull()
        val base = external ?: File(context.filesDir, "Download")
        return File(base, "QingJi").apply { mkdirs() }
    }

    private fun saveBytesLegacy(context: Context, name: String, bytes: ByteArray): Boolean =
        runCatching {
            val target = File(legacyDownloadsDir(context), name)
            target.writeBytes(bytes)
            target.length() == bytes.size.toLong()
        }.getOrDefault(false)

    private fun saveFileLegacy(context: Context, file: File): Boolean = runCatching {
        val target = File(legacyDownloadsDir(context), file.name)
        val copied = file.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        val ok = copied == file.length() && target.length() == file.length()
        if (!ok) target.delete()
        ok
    }.getOrDefault(false)
}

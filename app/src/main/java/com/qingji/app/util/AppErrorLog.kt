package com.qingji.app.util

import android.content.Context
import android.os.Build
import android.util.Log
import com.qingji.app.BuildConfig
import com.qingji.app.domain.privacy.SecretRedactor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 通用错误日志：所有报错都落一份本地日志，用户可一键导出回传。
 *
 * 以前只有崩溃有日志（CrashLogStore），普通报错（图片测试失败、识别失败、
 * 连接失败等）只在界面上闪一行字，关掉就没了，排查只能靠截图猜。
 * 现在报错统一走 [record] 追加到 files/logs/app-error.log（封顶滚动），
 * [export] 把错误日志 + 崩溃日志合并、脱敏后导出：
 * 一份进 Download/QingJi（文件管理器能找到），一份进外部私有 backup
 * 目录供系统分享面板发送。日志只在本机，用户主动导出才离开手机。
 */
object AppErrorLog {

    private const val MAX_BYTES = 512 * 1024
    private val lock = Any()

    private fun logFile(context: Context): File =
        File(File(context.filesDir, "logs").apply { mkdirs() }, "app-error.log")

    /** 记录一条报错。source 写清哪条链路（如「AI服务配置/图片测试」）。 */
    fun record(context: Context, source: String, message: String?, throwable: Throwable? = null) {
        val entry = formatEntry(System.currentTimeMillis(), source, message, throwable)
        runCatching {
            synchronized(lock) {
                val file = logFile(context)
                file.appendText(entry, Charsets.UTF_8)
                trimIfNeeded(file)
            }
        }
        Log.e("QingJiError", entry)
    }

    /** 纯格式化（可单测）：时间/来源/信息/堆栈，整体脱敏防 Key 进日志。 */
    fun formatEntry(timeMs: Long, source: String, message: String?, throwable: Throwable?): String {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(timeMs))
        val raw = buildString {
            append('[').append(time).append("] ").append(source).append(": ")
            append(message?.takeIf { it.isNotBlank() } ?: throwable?.message ?: "未知错误")
            append('\n')
            if (throwable != null) {
                append(Log.getStackTraceString(throwable)).append('\n')
            }
        }
        return SecretRedactor.redact(raw, maxLength = 0)
    }

    private fun trimIfNeeded(file: File) {
        if (file.length() <= MAX_BYTES) return
        val text = file.readText(Charsets.UTF_8)
        // 砍掉前半，保留最近的报错；从换行处切，避免半行。
        val keep = text.takeLast(MAX_BYTES / 2)
        val cut = keep.indexOf('\n')
        file.writeText(if (cut >= 0) keep.substring(cut + 1) else keep, Charsets.UTF_8)
    }

    /** 导出文本：头部（版本/机型/系统）+ 错误日志 + 崩溃日志，整体脱敏。 */
    fun buildExportText(context: Context, nowMs: Long = System.currentTimeMillis()): String {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(nowMs))
        val raw = buildString {
            append("轻记错误日志\n")
            append("exported=").append(time).append('\n')
            append("version=").append(BuildConfig.VERSION_NAME)
                .append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
            append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
            append("android=").append(Build.VERSION.SDK_INT).append('\n')
            append("\n== 错误日志 ==\n")
            val errors = runCatching { logFile(context).readText(Charsets.UTF_8) }.getOrNull()
            append(if (errors.isNullOrBlank()) "（暂无错误记录）\n" else errors)
            append("\n== 崩溃日志 ==\n")
            val crashDir = File(context.filesDir, "crash")
            val crashes = crashDir.listFiles()
                ?.filter { it.isFile }
                ?.sortedByDescending { it.lastModified() }
                ?.take(5)
                .orEmpty()
            if (crashes.isEmpty()) {
                append("（暂无崩溃记录）\n")
            } else {
                crashes.forEach { f ->
                    append("--- ").append(f.name).append(" ---\n")
                    append(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault(""))
                    append('\n')
                }
            }
        }
        return SecretRedactor.redact(raw, maxLength = 0)
    }

    data class ExportResult(val file: File, val savedToDownloads: Boolean)

    /**
     * 导出日志文件：写外部私有 backup 目录（FileProvider 已开放，可分享），
     * 同时复制一份到 Download/QingJi。返回文件供分享面板使用。
     */
    fun export(context: Context): Result<ExportResult> = runCatching {
        val name = "qingji-log-${System.currentTimeMillis()}.txt"
        val text = buildExportText(context)
        val dir = File(context.getExternalFilesDir(null), "backup").apply { mkdirs() }
        val file = File(dir, name).apply { writeText(text, Charsets.UTF_8) }
        val saved = CrashLogStore.saveTextToDownloads(context, name, text)
        ExportResult(file, saved)
    }
}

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
 * 一份进 Download/QingJi（文件管理器能找到），暂存源文件只放内部缓存
 * 供系统分享/另存，不再往 Android/data 留残留。日志只在本机，
 * 用户主动导出才离开手机。
 */
object AppErrorLog {

    private const val MAX_BYTES = 512 * 1024
    private val lock = Any()

    // 启动时注入 applicationContext，之后任何层（ViewModel/数据层/工具类）
    // 都能无 Context 记录报错，不用层层传 Context 才接得上日志。
    @Volatile private var appContext: Context? = null
    // 同一条报错短时间内只记一次：同一失败常在数据层和界面层各报一遍，
    // 去重后日志里留一条带堆栈的，不刷屏也不丢。
    @Volatile private var lastKey: String = ""
    @Volatile private var lastAtMs: Long = 0L

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** 无 Context 版：启动注入后全 App 通用。未注入时只打 logcat，不崩。 */
    fun record(source: String, message: String?, throwable: Throwable? = null) {
        val ctx = appContext
        if (ctx == null) {
            runCatching { Log.e("QingJiError", "$source: ${message ?: throwable?.message}") }
            return
        }
        record(ctx, source, message, throwable)
    }

    private fun logFile(context: Context): File =
        File(File(context.filesDir, "logs").apply { mkdirs() }, "app-error.log")

    /** 记录一条报错。source 写清哪条链路（如「AI服务配置/图片测试」）。 */
    fun record(context: Context, source: String, message: String?, throwable: Throwable? = null) {
        // 取消不是报错：用户主动取消识别/请求不该进错误日志冒充故障。
        if (throwable is kotlinx.coroutines.CancellationException) return
        val now = System.currentTimeMillis()
        val key = source + "|" + (message ?: throwable?.message ?: "")
        synchronized(lock) {
            if (key == lastKey && now - lastAtMs < 3_000) return
            lastKey = key; lastAtMs = now
        }
        // 记录日志本身永不抛：它在各报错点的必经之路上，
        // 若它抛了会把原报错的提示/状态一起挡掉（单测已抓到一次）。
        runCatching {
            val entry = formatEntry(now, source, message, throwable)
            synchronized(lock) {
                val file = logFile(context)
                file.appendText(entry, Charsets.UTF_8)
                trimIfNeeded(file)
            }
            Log.e("QingJiError", entry)
        }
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
            // 识别分阶段耗时（RecognitionPerf 内存环形缓冲）：此前只有
            // logcat，真机导出日志里查不到慢在哪一段。整体脱敏在下方统一做。
            append("\n== 识别耗时（RecognitionPerf，最近200行）==\n")
            append(com.qingji.app.data.remote.RecognitionPerf.snapshotText())
            append("\n== 进程退出原因（系统记录，最近5条）==\n")
            append(processExitReasonsText(context))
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

    /**
     * 系统记录的进程退出原因（API 30+）：Native 崩溃/ANR/低内存杀进程
     * 不走 Java 崩溃日志，只有这里能看到。脱敏在 buildExportText 统一做。
     */
    internal fun processExitReasonsText(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "（系统版本不支持）\n"
        return runCatching {
            val am = context.getSystemService(android.app.ActivityManager::class.java)
                ?: return "（无 ActivityManager）\n"
            val reasons = am.getHistoricalProcessExitReasons(context.packageName, 0, 5)
            if (reasons.isEmpty()) return "（暂无）\n"
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            buildString {
                reasons.forEach { r ->
                    append(fmt.format(Date(r.timestamp)))
                        .append(" reason=").append(r.reason)
                        .append(" status=").append(r.status)
                        .append(" importance=").append(r.importance)
                        .append(" description=").append(r.description ?: "")
                        .append('\n')
                }
            }
        }.getOrElse { "（读取失败：${it.message}）\n" }
    }

    data class ExportResult(val file: File, val savedToDownloads: Boolean)

    /**
     * 导出日志文件：暂存源文件写内部缓存（FileProvider 已开放，可分享/另存，
     * 下次导出前清旧暂存，不留双份），同时复制一份到 Download/QingJi。
     * 不再往 Android/data 写——普通文件管理器进不去，残留等于找不到。
     */
    fun export(
        context: Context,
        saveToDownloads: Boolean = true
    ): Result<ExportResult> = runCatching {
        val name = "qingji-log-${System.currentTimeMillis()}.txt"
        val text = buildExportText(context)
        val dir = File(context.cacheDir, "backup_export").apply { mkdirs() }
        dir.listFiles()
            ?.filter { it.name.startsWith("qingji-log-") }
            ?.forEach { runCatching { it.delete() } }
        val file = File(dir, name).apply { writeText(text, Charsets.UTF_8) }
        // 先选位置与方式后，只有选了「保存到下载」才写 Download/QingJi；
        // 自选位置/分享只用缓存暂存文件，不顺带多存一份。
        val saved = saveToDownloads && CrashLogStore.saveTextToDownloads(context, name, text)
        ExportResult(file, saved)
    }
}

/** Result 失败自动进错误日志：报错点接日志的一行写法，成功原样透传。 */
fun <T> Result<T>.logFailure(source: String): Result<T> = onFailure { e ->
    AppErrorLog.record(source, e.message, e)
}

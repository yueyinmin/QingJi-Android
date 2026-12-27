package com.qingji.app.data.sticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.qingji.app.util.AppErrorLog
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * U2Netp 真离线抠图（2026-12-27 mulin 选定：拍立得兜底 + U2Netp 都做）。
 *
 * 为什么需要它：ML Kit 主体分割只有 unbundled 版，模型必须经 GMS 下载，
 * 无 GMS / 国内下不下来的手机只能走洪泛离线抠图（白盘白食物易判不出）
 * 或拍立得兜底。U2Netp 是 Apache-2.0 的轻量显著性分割模型（4.6MB），
 * 经 ONNX Runtime 在本地推理，不依赖 GMS、不联网、不耗 AI 额度。
 *
 * 模型不进 APK（主包保持轻量）：用户在设置 → 主题与外观 → 离线抠图模型
 * 里确认后按需下载到 filesDir/models，SHA-256 校验通过才启用，
 * 设置里可删除释放空间。下载源依次试国内镜像、Hugging Face、rembg
 * 官方 GitHub Release，任一源哈希对上即停；全失败明说并记可导出日志。
 *
 * 推理口径与 rembg / U2Net 官方一致：缩到 320×320，按全图最大像素值
 * 归一后用 ImageNet mean/std 标准化，输出 d1 做 min-max 拉伸成 alpha。
 */
object U2NetpModel {

    const val MODEL_FILE_NAME = "u2netp.onnx"
    const val MODEL_SIZE_BYTES = 4_574_861L

    /** rembg 官方 u2netp.onnx 的 SHA-256（多源核对一致）。 */
    const val MODEL_SHA256 =
        "309c8469258dda742793dce0ebea8e6dd393174f89934733ecc8b14c76f4ddd8"

    /** 下载源：国内镜像优先，官方源兜底；内容靠哈希把关，源只影响速度。 */
    val DOWNLOAD_URLS = listOf(
        "https://hf-mirror.com/nfa04/u2netp-onnx/resolve/main/u2netp.onnx",
        "https://huggingface.co/nfa04/u2netp-onnx/resolve/main/u2netp.onnx",
        "https://github.com/danielgatis/rembg/releases/download/v0.0.0/u2netp.onnx"
    )

    fun modelFile(context: Context): File =
        File(File(context.filesDir, "models"), MODEL_FILE_NAME)

    /** 已下载且大小对（哈希在下载落盘与首次推理前各验一次）。 */
    fun isDownloaded(context: Context): Boolean {
        val file = modelFile(context)
        return file.isFile && file.length() == MODEL_SIZE_BYTES
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verify(file: File): Boolean =
        file.isFile && file.length() == MODEL_SIZE_BYTES && sha256(file) == MODEL_SHA256

    /**
     * 按需下载模型。[onProgress] 回 0..100（未知总量时不回）。
     * 先下到 .tmp，哈希对上才改名落盘；失败删临时文件并记日志。
     */
    suspend fun download(
        context: Context,
        onProgress: (Int) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val target = modelFile(context)
        if (verify(target)) return@withContext Result.success(target)
        target.parentFile?.mkdirs()
        var lastError: Exception? = null
        for (url in DOWNLOAD_URLS) {
            val tmp = File(target.parentFile, "$MODEL_FILE_NAME.tmp")
            try {
                downloadFrom(url, tmp, onProgress)
                if (!verify(tmp)) {
                    throw IllegalStateException("模型文件校验失败（大小或 SHA-256 不对）")
                }
                if (target.exists()) target.delete()
                check(tmp.renameTo(target)) { "模型文件落盘失败" }
                AppErrorLog.record(
                    "离线抠图模型", "U2Netp 模型下载完成并通过校验：$url", null
                )
                return@withContext Result.success(target)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastError = e
                tmp.delete()
                AppErrorLog.record(
                    "离线抠图模型", "U2Netp 模型下载失败，换下一个源：$url ${e.message}", e
                )
            }
        }
        Result.failure(lastError ?: IllegalStateException("模型下载失败"))
    }

    private fun downloadFrom(url: String, tmp: File, onProgress: (Int) -> Unit) {
        var current = url
        repeat(6) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "QingJi-Android")
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("下载重定向无地址 HTTP $code")
                    current = URL(URL(current), location).toString()
                    return@repeat
                }
                check(code == 200) { "下载失败 HTTP $code" }
                val total = conn.contentLengthLong
                var done = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            done += read
                            if (total > 0) {
                                onProgress((done * 100 / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("下载重定向次数过多")
    }

    /** 删除模型释放空间；同时关掉已加载的推理会话。 */
    fun delete(context: Context): Boolean {
        U2NetpSegmenter.closeSession()
        runCatching { File(modelFile(context).parentFile, "u2netp_inferring.marker").delete() }
        val file = modelFile(context)
        val deleted = !file.exists() || file.delete()
        if (deleted) {
            AppErrorLog.record("离线抠图模型", "U2Netp 模型已删除", null)
        }
        return deleted
    }
}

/**
 * U2Netp 推理：输入整图（或 bbox 裁切图），输出与输入同尺寸的 alpha 阵列。
 * 会话进程内缓存复用（加载约几百毫秒，只付一次）；推理串行化，
 * 贴纸本就是后台逐张生成，不并发抢 CPU。任何失败返回 null 并记日志，
 * 调用方继续降级（ML Kit → 洪泛离线 → 拍立得），绝不崩生成链。
 */
object U2NetpSegmenter {

    const val INPUT_SIZE = 320

    private val lock = Any()
    private var session: OrtSession? = null
    private var sessionModelPath: String? = null
    private var verifiedPath: String? = null

    fun closeSession() {
        synchronized(lock) {
            runCatching { session?.close() }
            session = null
            sessionModelPath = null
            verifiedPath = null
        }
    }

    /**
     * 前景 alpha（0..255，与 [source] 同尺寸）；模型没下/校验不过/
     * 前景占比异常/推理失败都返回 null。
     */
    fun foregroundAlpha(context: Context, source: Bitmap): IntArray? {
        if (!U2NetpModel.isDownloaded(context)) return null
        // Native 推理绝不能跑主线程：调用方漏切 IO 时直接降级，
        // 不拿 UI 线程去赌 onnxruntime 的耗时/崩溃。
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            AppErrorLog.record("饮食贴纸", "U2Netp 在主线程被调用，已跳过转下一级降级", null)
            return null
        }
        return synchronized(lock) {
            // Native 崩溃熔断：推理前落标记、正常结束删标记。若进程在
            // 推理中被 Native 崩溃/ANR 带走，标记会残留；下次进来先熔断
            // 24 小时转 ML Kit/离线/拍立得，不反复撞同一崩溃点。
            val marker = File(U2NetpModel.modelFile(context).parentFile, INFER_MARKER)
            if (marker.exists() && crashBreakerActive(marker.lastModified(), System.currentTimeMillis())) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "U2Netp 上次推理未正常结束（疑似 Native 崩溃），熔断中转下一级降级",
                    null
                )
                return@synchronized null
            }
            runCatching { marker.parentFile?.mkdirs(); marker.writeText("inferring") }
            try {
                runCatching { inferLocked(context, source) }
                    .onFailure { e ->
                        AppErrorLog.record(
                            "饮食贴纸", "U2Netp 抠图失败，转下一级降级：${e.message}", e
                        )
                        closeSessionLocked()
                    }
                    .getOrNull()
            } finally {
                runCatching { marker.delete() }
            }
        }
    }

    private const val INFER_MARKER = "u2netp_inferring.marker"
    private const val BREAKER_MS = 24L * 60 * 60 * 1000

    /** 残留标记 24 小时内熔断；过期自动恢复（也防用户杀进程误熔断太久）。 */
    internal fun crashBreakerActive(markerModifiedMs: Long, nowMs: Long): Boolean =
        markerModifiedMs > 0 && nowMs - markerModifiedMs in 0 until BREAKER_MS

    private fun closeSessionLocked() {
        runCatching { session?.close() }
        session = null
        sessionModelPath = null
    }

    private fun inferLocked(context: Context, source: Bitmap): IntArray? {
        val model = U2NetpModel.modelFile(context)
        if (verifiedPath != model.absolutePath) {
            if (!U2NetpModel.verify(model)) {
                AppErrorLog.record(
                    "饮食贴纸", "U2Netp 模型校验不过（文件损坏？），不用它抠图", null
                )
                return null
            }
            verifiedPath = model.absolutePath
        }
        val env = OrtEnvironment.getEnvironment()
        val activeSession = session?.takeIf { sessionModelPath == model.absolutePath }
            ?: run {
                closeSessionLocked()
                val options = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(2)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                env.createSession(model.absolutePath, options).also {
                    session = it
                    sessionModelPath = model.absolutePath
                }
            }

        val scaled = Bitmap.createScaledBitmap(source, INPUT_SIZE, INPUT_SIZE, true)
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        if (scaled !== source) scaled.recycle()

        val input = normalizeInput(pixels)
        val inputName = activeSession.inputNames.first()
        OnnxTensor.createTensor(
            env, FloatBuffer.wrap(input),
            longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
        ).use { tensor ->
            activeSession.run(mapOf(inputName to tensor)).use { result ->
                val output = result[0] as? OnnxTensor ?: return null
                val buffer = output.floatBuffer
                val raw = FloatArray(INPUT_SIZE * INPUT_SIZE)
                if (buffer.remaining() < raw.size) return null
                buffer.get(raw)
                val alpha320 = alphaFromOutput(raw)
                if (!foregroundRatioOk(alpha320)) {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "U2Netp 前景占比异常（${foregroundRatio(alpha320)}），判不出主体",
                        null
                    )
                    return null
                }
                return upscaleAlpha(alpha320, source.width, source.height)
            }
        }
    }

    /** 320×320 alpha 放大回原图尺寸（双线性，边缘保持柔和）。 */
    private fun upscaleAlpha(alpha320: IntArray, width: Int, height: Int): IntArray {
        if (width == INPUT_SIZE && height == INPUT_SIZE) return alpha320
        val small = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(alpha320.size) { i ->
            val a = alpha320[i].coerceIn(0, 255)
            (a shl 24) or 0x00FFFFFF
        }
        small.setPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        val scaled = Bitmap.createScaledBitmap(small, width, height, true)
        small.recycle()
        val outPixels = IntArray(width * height)
        scaled.getPixels(outPixels, 0, width, 0, 0, width, height)
        scaled.recycle()
        return IntArray(outPixels.size) { Color.alpha(outPixels[it]) }
    }

    /**
     * U2Net 官方预处理：像素先除以全图最大值，再 (x-mean)/std，
     * 通道顺序 RGB、NCHW 排布。[pixels] 须为 320×320。
     */
    internal fun normalizeInput(pixels: IntArray): FloatArray {
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        var maxValue = 1f
        for (p in pixels) {
            val r = Color.red(p).toFloat()
            val g = Color.green(p).toFloat()
            val b = Color.blue(p).toFloat()
            if (r > maxValue) maxValue = r
            if (g > maxValue) maxValue = g
            if (b > maxValue) maxValue = b
        }
        val plane = INPUT_SIZE * INPUT_SIZE
        val out = FloatArray(plane * 3)
        for (i in pixels.indices) {
            val p = pixels[i]
            out[i] = (Color.red(p) / maxValue - mean[0]) / std[0]
            out[plane + i] = (Color.green(p) / maxValue - mean[1]) / std[1]
            out[plane * 2 + i] = (Color.blue(p) / maxValue - mean[2]) / std[2]
        }
        return out
    }

    /** 输出 d1（已过 sigmoid）做 min-max 拉伸成 0..255 alpha，与 rembg 一致。 */
    internal fun alphaFromOutput(raw: FloatArray): IntArray {
        var min = Float.MAX_VALUE
        var max = -Float.MAX_VALUE
        for (v in raw) {
            if (v < min) min = v
            if (v > max) max = v
        }
        val range = (max - min).takeIf { it > 1e-6f } ?: return IntArray(raw.size)
        return IntArray(raw.size) { i ->
            (((raw[i] - min) / range) * 255f).toInt().coerceIn(0, 255)
        }
    }

    internal fun foregroundRatio(alpha: IntArray): Float {
        if (alpha.isEmpty()) return 0f
        var fg = 0
        for (a in alpha) if (a > 128) fg++
        return fg.toFloat() / alpha.size
    }

    /** 前景占比合理区间：太小是没找到主体，太大是整图都被当前景。 */
    internal fun foregroundRatioOk(alpha: IntArray): Boolean =
        foregroundRatio(alpha) in 0.01f..0.95f
}

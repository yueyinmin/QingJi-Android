package com.qingji.app.data.sticker

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.Process
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.qingji.app.util.AppErrorLog
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * U2Netp 真离线抠图（2026-12-27 mulin 选定：拍立得兜底 + U2Netp 都做）。
 *
 * 为什么需要它：ML Kit 主体分割只有 unbundled 版，模型必须经 GMS 下载，
 * 无 GMS / 国内下不下来的手机只能走洪泛离线抠图（白盘白食物易判不出）
 * 或拍立得兜底。U2Netp 是 Apache-2.0 的轻量显著性分割模型（4.6MB），
 * W11（2026-12-28 mulin 定先不动 GMS）：推理后端由 ONNX Runtime 换成
 * 纯本地 LiteRT 1.4.1（非 play-services 版），ML Kit 主路原样保留；
 * 本引擎只接离线降级位，不依赖 GMS、不联网、不耗 AI 额度。旧 ORT
 * 在 realme/Android 36 首次推理 Native SIGABRT 且原生库约 19.3MB，
 * LiteRT arm64 库约 4.3MB 且已核 16KB 页对齐（p_align=0x4000）。
 *
 * 模型不进 APK（主包保持轻量）：用户在设置 → 主题与外观 → 离线抠图模型
 * 里确认后按需下载到 filesDir/models，SHA-256 校验通过才启用，
 * 设置里可删除释放空间。下载源依次试国内镜像、Hugging Face，
 * 任一源哈希对上即停；全失败明说并记可导出日志。
 *
 * 推理口径与 rembg / U2Net 官方一致：letterbox 缩进 320×320，按全图
 * 最大像素值归一后用 ImageNet mean/std 标准化，输出 d0 概率做固定
 * 阈值软截断成 alpha（不做 min-max 拉伸）。
 */
object U2NetpModel {

    const val MODEL_FILE_NAME = "u2netp_d0_320_fp16.tflite"
    const val MODEL_SIZE_BYTES = 2_378_688L

    /** 旧 ONNX 模型文件名：换引擎后顺手清掉，不留孤儿占空间。 */
    const val LEGACY_MODEL_FILE_NAME = "u2netp.onnx"

    /**
     * U2Netp d0 FP16 `.tflite` 的 SHA-256。来源：rembg 发布的 plain
     * u2netp 权重（Apache-2.0）经 Clearstate 剪枝 d0 并转 TFLite，
     * 托管于 Hugging Face thetechgeekko/latent-android-models；
     * 2026-12-28 本地下载实测大小/哈希与模型卡一致，LiteRT 宿主
     * 推理实测输入 NHWC [1,320,320,3]、输出 [1,320,320,1] 已过
     * sigmoid，合成图中心/角落掩码正确。内容靠哈希把关，源只影响速度。
     */
    const val MODEL_SHA256 =
        "357bd5214d6725efd88dc1578de5308f8a80c6df63ac3f35c2021e955f4a4bc5"

    /** 下载源：国内镜像优先，Hugging Face 兜底。 */
    val DOWNLOAD_URLS = listOf(
        "https://hf-mirror.com/thetechgeekko/latent-android-models/resolve/main/u2netp_d0_320_fp16.tflite",
        "https://huggingface.co/thetechgeekko/latent-android-models/resolve/main/u2netp_d0_320_fp16.tflite"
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

    /** 删除模型释放空间；同时关掉推理会话并失效诊断/熔断标志（重下后可重试）。 */
    fun delete(context: Context): Boolean {
        U2NetpSegmenter.closeSession()
        runCatching {
            context.stopService(Intent(context, U2NetpService::class.java))
        }
        runCatching { File(modelFile(context).parentFile, "u2netp_inferring.marker").delete() }
        runCatching { File(modelFile(context).parentFile, U2DiagMarker.BREAKER_FILE_NAME).delete() }
        runCatching { File(context.filesDir, U2DiagMarker.DIAG_FILE_NAME).delete() }
        runCatching {
            File(modelFile(context).parentFile, LEGACY_MODEL_FILE_NAME).delete()
        }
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
 *
 * 2026-12-27 realme RMX3841 / Android 36 实机日志：模型下载后每次识别
 * 落卡约 1 秒进程就以 reason=5(CRASH_NATIVE) status=6(SIGABRT) 退出，
 * Java 层无任何堆栈，21:11 / 21:19 / 装 7485c42 后 21:47 三次同型。
 * 上一版的残留标记熔断只能防第二次，首次推理仍会把主进程带走，
 * 用户看到的就是「依然闪退」。
 *
 * 因此推理整体隔离到独立进程 `:u2netp`（[U2NetpService]）：主进程只做
 * 纯 Kotlin 预处理、把 320×320 输入写临时文件，经 Messenger 交给子进程；
 * 子进程跑 LiteRT 并把 alpha 写回文件。Native 再崩也只死子进程，
 * 主进程收到 Binder 断开后记可导出日志、熔断 1 小时并转下一级降级
 * （ML Kit → 洪泛离线 → 拍立得），识别与记录保存不受影响。
 * 子进程会话同时改保守配置（单线程/顺序执行/基础优化/关内存模式与
 * CPU arena），尽量让推理本身也能跑通，而不是只靠隔离兜底。
 */
object U2NetpSegmenter {

    const val INPUT_SIZE = 320

    internal const val MSG_INFER = 1
    internal const val KEY_MODEL_PATH = "modelPath"
    internal const val KEY_INPUT_PATH = "inputPath"
    internal const val KEY_OUTPUT_PATH = "outputPath"
    internal const val KEY_SUCCESS = "success"
    internal const val KEY_ERROR = "error"

    private val lock = Any()
    private var verifiedPath: String? = null

    /** 主进程已不持有推理会话；保留入口兼容模型删除调用。 */
    fun closeSession() {
        synchronized(lock) { verifiedPath = null }
    }

    private data class IsolatedResult(
        val alpha320: IntArray?,
        /** 子进程 Native 崩溃/Binder 断开：写绑定版本熔断标记。 */
        val died: Boolean = false,
        /** IPC/推理超时：不写持久熔断，只走内存短退避。 */
        val timedOut: Boolean = false,
        /** 子进程分段耗时（建会话/推理/后处理），失败时为 0。 */
        val sessionMs: Long = 0,
        val inferMs: Long = 0,
        val postMs: Long = 0
    )

    internal const val KEY_TIMING_SESSION_MS = "timingSessionMs"
    internal const val KEY_TIMING_INFER_MS = "timingInferMs"
    internal const val KEY_TIMING_POST_MS = "timingPostMs"
    internal const val KEY_DIAG_PATH = "diagPath"
    internal const val KEY_VERSION_CODE = "versionCode"
    internal const val KEY_MODEL_SHA = "modelSha"

    enum class Status { NOT_DOWNLOADED, AVAILABLE, INCOMPATIBLE_DISABLED, TIMEOUT_COOLDOWN }

    fun appVersionCode(context: Context): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION") info.versionCode.toLong()
        }
    }.getOrDefault(0L)

    private fun breakerFile(context: Context): File =
        File(U2NetpModel.modelFile(context).parentFile, U2DiagMarker.BREAKER_FILE_NAME)

    private fun diagFile(context: Context): File =
        File(context.filesDir, U2DiagMarker.DIAG_FILE_NAME)

    /** 设置页展示状态：可用 / 不兼容停用（升级或删模型重置）/ 超时冷却。 */
    fun status(context: Context): Status {
        if (!U2NetpModel.isDownloaded(context)) return Status.NOT_DOWNLOADED
        val breaker = U2DiagMarker.parseBreaker(
            runCatching { breakerFile(context).readText() }.getOrNull()
        )
        return when (
            U2DiagMarker.availability(
                breaker, appVersionCode(context),
                U2NetpModel.MODEL_SHA256, System.currentTimeMillis()
            )
        ) {
            U2DiagMarker.Availability.AVAILABLE -> Status.AVAILABLE
            U2DiagMarker.Availability.INCOMPATIBLE_DISABLED -> Status.INCOMPATIBLE_DISABLED
            U2DiagMarker.Availability.TIMEOUT_COOLDOWN -> Status.TIMEOUT_COOLDOWN
        }
    }

    // 连续超时内存短退避：单次超时不冷却（同餐其余菜照常试），
    // 连续 >=2 次才短退避 30 秒；成功一次清零。不落盘，进程重启即重置。
    @Volatile private var consecutiveTimeouts = 0
    @Volatile private var timeoutCooldownUntilMs = 0L

    /** 纯逻辑可单测：连续超时次数 → 退避时长。 */
    internal fun timeoutCooldownMs(consecutiveTimeouts: Int): Long =
        if (consecutiveTimeouts >= 2) 30_000L else 0L

    private fun noteTimeout() {
        consecutiveTimeouts++
        val cooldown = timeoutCooldownMs(consecutiveTimeouts)
        if (cooldown > 0) {
            timeoutCooldownUntilMs = System.currentTimeMillis() + cooldown
        }
    }

    private fun noteSuccess() {
        consecutiveTimeouts = 0
        timeoutCooldownUntilMs = 0L
    }

    /**
     * 前景 alpha（0..255，与 [source] 同尺寸）；模型没下/校验不过/
     * 前景占比异常/推理失败/子进程崩溃都返回 null，调用方继续降级。
     * 熔断绑定 versionCode+modelSha：Native 崩溃判不兼容停用（升级重置）；
     * 超时不写持久熔断，连续超时才内存短退避 30 秒。
     */
    fun foregroundAlpha(context: Context, source: Bitmap): IntArray? {
        if (!U2NetpModel.isDownloaded(context)) return null
        // 绑定子进程并阻塞等结果，绝不能跑主线程（会冻 UI 甚至 ANR）。
        if (Looper.myLooper() == Looper.getMainLooper()) {
            AppErrorLog.record("饮食贴纸", "U2Netp 在主线程被调用，已跳过转下一级降级", null)
            return null
        }
        return synchronized(lock) {
            val modelDir = U2NetpModel.modelFile(context).parentFile
            runCatching { File(modelDir, LEGACY_INFER_MARKER).delete() }
            val versionCode = appVersionCode(context)
            val breaker = U2DiagMarker.parseBreaker(
                runCatching { breakerFile(context).readText() }.getOrNull()
            )
            when (
                U2DiagMarker.availability(
                    breaker, versionCode, U2NetpModel.MODEL_SHA256,
                    System.currentTimeMillis()
                )
            ) {
                U2DiagMarker.Availability.INCOMPATIBLE_DISABLED -> {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "U2Netp 本机不兼容已停用（上次崩在 ${breaker?.stage}，" +
                            "versionCode=$versionCode），转下一级降级",
                        null
                    )
                    return@synchronized null
                }
                U2DiagMarker.Availability.TIMEOUT_COOLDOWN -> {
                    AppErrorLog.record(
                        "饮食贴纸", "U2Netp 上次推理超时熔断中，转下一级降级", null
                    )
                    return@synchronized null
                }
                U2DiagMarker.Availability.AVAILABLE -> {
                    // 旧版/旧模型熔断记录已失效（升级重置），清掉免得误读
                    if (breaker != null) runCatching { breakerFile(context).delete() }
                }
            }
            val model = U2NetpModel.modelFile(context)
            if (verifiedPath != model.absolutePath) {
                if (!U2NetpModel.verify(model)) {
                    AppErrorLog.record(
                        "饮食贴纸", "U2Netp 模型校验不过（文件损坏？），不用它抠图", null
                    )
                    return@synchronized null
                }
                verifiedPath = model.absolutePath
            }
            if (System.currentTimeMillis() < timeoutCooldownUntilMs) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "U2Netp 连续超时短退避中（连续 $consecutiveTimeouts 次），转下一级降级",
                    null
                )
                return@synchronized null
            }
            val totalStartNs = System.nanoTime()
            val (input, letterbox) = prepareInput(source)
            val prepareMs = (System.nanoTime() - totalStartNs) / 1_000_000
            val ipcStartNs = System.nanoTime()
            val result = runIsolated(
                context.applicationContext, model, input, versionCode
            )
            val ipcMs = (System.nanoTime() - ipcStartNs) / 1_000_000
            val alpha320 = result.alpha320 ?: return@synchronized null
            noteSuccess()
            // letterbox 内容区裁回，再放大到原图（保比例，不拉伸主体）
            val cropped = cropLetterboxAlpha(alpha320, INPUT_SIZE, letterbox)
            if (!foregroundRatioOk(cropped)) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "U2Netp 前景占比异常（${foregroundRatio(cropped)}），判不出主体",
                    null
                )
                return@synchronized null
            }
            val upscaleStartNs = System.nanoTime()
            val alpha = upscaleAlpha(
                cropped, letterbox.scaledW, letterbox.scaledH, source.width, source.height
            )
            // 分段耗时进可导出日志（搜「U2耗时」）：ML Kit 是系统常驻
            // 管线，U2 慢在哪一段（冷启动建会话/推理/IPC/后处理）
            // 靠这行实测，不靠猜。session>0 说明本张经历了冷启动。
            AppErrorLog.record(
                "饮食贴纸",
                "U2耗时 prepare=${prepareMs}ms ipc=${ipcMs}ms " +
                    "session=${result.sessionMs}ms infer=${result.inferMs}ms " +
                    "post=${result.postMs}ms " +
                    "upscale=${(System.nanoTime() - upscaleStartNs) / 1_000_000}ms " +
                    "total=${(System.nanoTime() - totalStartNs) / 1_000_000}ms " +
                    "src=${source.width}x${source.height}",
                null
            )
            alpha
        }
    }

    private const val LEGACY_INFER_MARKER = "u2netp_inferring.marker"
    private const val INFER_TIMEOUT_MS = 25_000L

    /** 兼容旧单测/旧标记：超时熔断窗口判定（新熔断见 [U2DiagMarker.availability]）。 */
    internal fun crashBreakerActive(markerModifiedMs: Long, nowMs: Long): Boolean =
        markerModifiedMs > 0 &&
            nowMs - markerModifiedMs in 0 until U2DiagMarker.TIMEOUT_BREAKER_MS

    /**
     * 主进程纯 Kotlin 预处理：letterbox 保比例缩进 320×320（补边填
     * ImageNet 均值色，归一后约 0，不引入假主体），再归一化。
     * 旧版直接拉伸成正方形，长图主体被压扁、掩码边缘变形。
     */
    private fun prepareInput(source: Bitmap): Pair<FloatArray, Letterbox> {
        val box = letterboxGeometry(source.width, source.height, INPUT_SIZE)
        val canvasBitmap = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBitmap)
        canvas.drawColor(Color.rgb(124, 116, 104))
        canvas.drawBitmap(
            source, null,
            Rect(box.padX, box.padY, box.padX + box.scaledW, box.padY + box.scaledH),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        canvasBitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        canvasBitmap.recycle()
        // 直出 NHWC：本模型张量就是 NHWC，旧版产 NCHW 再在子进程
        // 里整幅转置（320×320×3），每张白跑一遍。
        return normalizeInputHwc(pixels) to box
    }

    /** 子进程 Native 崩溃：读诊断标记进可导出日志，并写绑定版本的熔断记录。超时不走这里。 */
    private fun recordBreaker(context: Context, versionCode: Long, reason: String) {
        val diagText = runCatching { diagFile(context).readText() }.getOrNull()
        val diag = U2DiagMarker.parse(diagText)
        AppErrorLog.record(
            "饮食贴纸",
            "U2Netp 子进程${if (reason == "timeout") "推理超时" else "推理中崩溃（Native）"}，" +
                "主进程已隔离保护；诊断标记 stage=${diag?.stage} " +
                "versionCode=${diag?.versionCode} modelSha=${diag?.modelSha} " +
                "soc=${diag?.soc} fingerprint=${diag?.fingerprint} " +
                "runtimeVersion=${diag?.runtimeVersion} pid=${diag?.pid}",
            null
        )
        runCatching {
            breakerFile(context).parentFile?.mkdirs()
            breakerFile(context).writeText(
                U2DiagMarker.Breaker(
                    versionCode = versionCode,
                    modelSha = U2NetpModel.MODEL_SHA256,
                    stage = diag?.stage,
                    reason = reason,
                    atMs = System.currentTimeMillis()
                ).format()
            )
        }
    }

    /**
     * 把推理交给 `:u2netp` 子进程。输入/输出走 cache 临时文件，
     * 避免 1.2MB FloatArray 塞 Binder 事务（上限约 1MB）被拒。
     * 子进程 Native 崩溃时 [ServiceConnection.onServiceDisconnected]
     * 在主线程回调，这里阻塞的 IO 线程被唤醒并返回降级，主进程存活。
     */
    private fun runIsolated(
        context: Context, model: File, input: FloatArray, versionCode: Long
    ): IsolatedResult {
        val ipcDir = File(context.cacheDir, "u2netp_ipc").apply { mkdirs() }
        val token = UUID.randomUUID().toString()
        val inputFile = File(ipcDir, "input-$token.bin")
        val outputFile = File(ipcDir, "output-$token.bin")
        val latch = CountDownLatch(1)
        val reply = AtomicReference<Bundle?>(null)
        val died = AtomicBoolean(false)
        val replyMessenger = Messenger(
            Handler(Looper.getMainLooper()) { msg ->
                reply.set(msg.data)
                latch.countDown()
                true
            }
        )
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                try {
                    val msg = Message.obtain(null, MSG_INFER).apply {
                        data = Bundle().apply {
                            putString(KEY_MODEL_PATH, model.absolutePath)
                            putString(KEY_INPUT_PATH, inputFile.absolutePath)
                            putString(KEY_OUTPUT_PATH, outputFile.absolutePath)
                            putString(KEY_DIAG_PATH, diagFile(context).absolutePath)
                            putLong(KEY_VERSION_CODE, versionCode)
                            putString(KEY_MODEL_SHA, U2NetpModel.MODEL_SHA256)
                        }
                        replyTo = replyMessenger
                    }
                    Messenger(binder).send(msg)
                } catch (e: Exception) {
                    died.set(true)
                    latch.countDown()
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                // 子进程 Native 崩溃/被杀：主进程不受影响，唤醒等待线程降级。
                died.set(true)
                latch.countDown()
            }

            override fun onBindingDied(name: ComponentName?) {
                died.set(true)
                latch.countDown()
            }

            override fun onNullBinding(name: ComponentName?) {
                died.set(true)
                latch.countDown()
            }
        }
        var bound = false
        try {
            val bytes = ByteBuffer.allocate(input.size * 4).order(ByteOrder.nativeOrder())
            bytes.asFloatBuffer().put(input)
            inputFile.writeBytes(bytes.array())
            // 先 start 再 bind：子进程会话空闲 180 秒自停保活，
            // 连续抠图不用反复建会话；后台启动被拒时退回纯 bind。
            runCatching {
                context.startService(Intent(context, U2NetpService::class.java))
            }
            bound = context.bindService(
                Intent(context, U2NetpService::class.java),
                connection,
                Context.BIND_AUTO_CREATE
            )
            if (!bound) {
                AppErrorLog.record("饮食贴纸", "U2Netp 子进程服务绑定失败，转下一级降级", null)
                return IsolatedResult(null)
            }
            val finished = latch.await(INFER_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!finished) {
                // 超时 ≠ 崩溃：机器短暂卡顿不该把离线引擎锁死 1 小时。
                // 不写持久熔断，只记日志并计入内存连续超时短退避，
                // 当前菜转下一级，同餐其余菜照常试。
                noteTimeout()
                AppErrorLog.record(
                    "饮食贴纸",
                    "U2Netp 子进程推理超时（${INFER_TIMEOUT_MS}ms），不写熔断、" +
                        "转下一级降级（连续超时 ${consecutiveTimeouts} 次）",
                    null
                )
                return IsolatedResult(null, timedOut = true)
            }
            if (died.get() && reply.get() == null) {
                recordBreaker(context, versionCode, reason = "crash")
                return IsolatedResult(null, died = true)
            }
            val data = reply.get()
            if (data?.getBoolean(KEY_SUCCESS) != true) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "U2Netp 子进程抠图失败，转下一级降级：${data?.getString(KEY_ERROR)}",
                    null
                )
                return IsolatedResult(null)
            }
            val raw = outputFile.readBytes()
            if (raw.size < INPUT_SIZE * INPUT_SIZE) {
                AppErrorLog.record(
                    "饮食贴纸", "U2Netp 子进程输出不完整（${raw.size} 字节），转下一级降级", null
                )
                return IsolatedResult(null)
            }
            return IsolatedResult(
                IntArray(INPUT_SIZE * INPUT_SIZE) { raw[it].toInt() and 0xFF },
                sessionMs = data.getLong(KEY_TIMING_SESSION_MS),
                inferMs = data.getLong(KEY_TIMING_INFER_MS),
                postMs = data.getLong(KEY_TIMING_POST_MS)
            )
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            AppErrorLog.record(
                "饮食贴纸", "U2Netp 隔离推理失败，转下一级降级：${e.message}", e
            )
            return IsolatedResult(null)
        } finally {
            if (bound) runCatching { context.unbindService(connection) }
            runCatching { inputFile.delete() }
            runCatching { outputFile.delete() }
        }
    }

    /** letterbox 内容区 alpha 放大回原图尺寸（双线性，边缘保持柔和）。 */
    private fun upscaleAlpha(
        alpha: IntArray, srcW: Int, srcH: Int, width: Int, height: Int
    ): IntArray {
        if (width == srcW && height == srcH) return alpha
        val small = Bitmap.createBitmap(srcW, srcH, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(alpha.size) { i ->
            val a = alpha[i].coerceIn(0, 255)
            (a shl 24) or 0x00FFFFFF
        }
        small.setPixels(pixels, 0, srcW, 0, 0, srcW, srcH)
        val scaled = Bitmap.createScaledBitmap(small, width, height, true)
        small.recycle()
        val outPixels = IntArray(width * height)
        scaled.getPixels(outPixels, 0, width, 0, 0, width, height)
        scaled.recycle()
        return IntArray(outPixels.size) { Color.alpha(outPixels[it]) }
    }

    private fun maxPixelValue(pixels: IntArray): Float {
        var maxValue = 1f
        for (p in pixels) {
            val r = Color.red(p).toFloat()
            val g = Color.green(p).toFloat()
            val b = Color.blue(p).toFloat()
            if (r > maxValue) maxValue = r
            if (g > maxValue) maxValue = g
            if (b > maxValue) maxValue = b
        }
        return maxValue
    }

    /**
     * U2Net 官方预处理：像素先除以全图最大值，再 (x-mean)/std，
     * 通道顺序 RGB、NCHW 排布。[pixels] 须为 320×320。
     * 生产路径已改直出 NHWC 的 [normalizeInputHwc]，本函数保留
     * 作等价对照与单测基准。
     */
    internal fun normalizeInput(pixels: IntArray): FloatArray {
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val maxValue = maxPixelValue(pixels)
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

    /**
     * 同 [normalizeInput] 归一口径，直出 NHWC 逐像素 RGB 排布
     * （2026-12-28 提速）：本模型输入张量是 NHWC，预处理直接按
     * NHWC 写，子进程不再做 CHW→HWC 整幅转置。引擎仍按模型
     * 张量排布兜底转置，换 NCHW 模型也不会出错。
     */
    internal fun normalizeInputHwc(pixels: IntArray): FloatArray {
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val maxValue = maxPixelValue(pixels)
        val out = FloatArray(pixels.size * 3)
        for (i in pixels.indices) {
            val p = pixels[i]
            out[i * 3] = (Color.red(p) / maxValue - mean[0]) / std[0]
            out[i * 3 + 1] = (Color.green(p) / maxValue - mean[1]) / std[1]
            out[i * 3 + 2] = (Color.blue(p) / maxValue - mean[2]) / std[2]
        }
        return out
    }

    /**
     * 输出 d1（已过 sigmoid）固定阈值软截断成 0..255 alpha：
     * 低于 0.20 压到 0、0.72 以上拉满，中间线性过渡。
     * 不再 min-max 拉伸——全图无主体时拉伸会把背景雾气硬拉成前景，
     * 固定阈值下无主体就是全透明，门控能正确判不出。
     */
    /** 软截断下限：白碗沿/浅色桌面/反光勺柄的概率常落在 0.18..0.30，
     * 旧下限 0.30 把它们整段压成 0 造成边缘残缺（2026-12-28 工单 A）。 */
    internal const val ALPHA_LOW = 0.20f
    /** 软截断上限：0.72 以上拉满，中间线性过渡（旧 0.85 太钝）。 */
    internal const val ALPHA_HIGH = 0.72f

    internal fun alphaFromOutput(raw: FloatArray): IntArray =
        IntArray(raw.size) { i ->
            val sharpened =
                ((raw[i] - ALPHA_LOW) / (ALPHA_HIGH - ALPHA_LOW)).coerceIn(0f, 1f)
            (sharpened * 255f).toInt().coerceIn(0, 255)
        }

    /** 滞后双阈值强前景种子：与旧下限同值，避免整图背景误触发。 */
    internal const val HYSTERESIS_SEED = 0.30f

    /** 滞后双阈值弱前景候选：只回收与种子连通的低概率碗沿/勺柄。 */
    internal const val HYSTERESIS_LOW = 0.14f

    /**
     * 滞后双阈值（2026-12-28 白碗沿收口）：单段线性截断会把
     * 低概率但与主体相连的白碗沿/反光勺柄在边缘压成 0。以
     * [HYSTERESIS_SEED] 为种子 8 邻域连通扩展，只纳入
     * >= [HYSTERESIS_LOW] 的像素，孤立的浅色桌布块不连通种子
     * 仍置 0，所以不降全局阈值也不会整片渗入。
     * 安全闸：全图无种子直接全 0（保住无主体门控）；连通前景
     * 占比 >0.96，或相比仅用 [ALPHA_LOW] 时扩张像素暴增超过
     * 35%（弱阈值把大面积浅色桌布连进来了），回退单段截断。
     */
    internal fun alphaFromOutputHysteresis(
        raw: FloatArray, width: Int, height: Int
    ): IntArray {
        val total = width * height
        if (width <= 0 || height <= 0 || raw.size < total) {
            return alphaFromOutput(raw)
        }
        val marked = BooleanArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0
        var baseline = 0
        for (i in 0 until total) {
            if (raw[i] >= ALPHA_LOW) baseline++
            if (raw[i] >= HYSTERESIS_SEED) {
                marked[i] = true
                queue[tail++] = i
            }
        }
        if (tail == 0) return IntArray(total)
        var markedCount = tail
        while (head < tail) {
            val index = queue[head++]
            val x = index % width
            val y = index / width
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = x + dx
                val ny = y + dy
                if (nx !in 0 until width || ny !in 0 until height) continue
                val n = ny * width + nx
                if (!marked[n] && raw[n] >= HYSTERESIS_LOW) {
                    marked[n] = true
                    markedCount++
                    queue[tail++] = n
                }
            }
        }
        if (markedCount > total * 0.96f ||
            markedCount > baseline * 1.35f
        ) {
            return alphaFromOutput(raw)
        }
        return IntArray(total) { i ->
            if (!marked[i]) 0 else {
                val sharpened = ((raw[i] - HYSTERESIS_LOW) /
                    (ALPHA_HIGH - HYSTERESIS_LOW)).coerceIn(0f, 1f)
                (sharpened * 255f).toInt().coerceIn(0, 255)
            }
        }
    }

    /**
     * 轻量形态学闭运算（3×3 膨胀→3×3 腐蚀，radius=1）：桥接碗沿小缺口
     * 与勺柄/碗身之间的细断裂，避免连通域清理把勺子当碎片删掉。
     * 在模型输出网格（320×320）上做，纯 Kotlin 可单测。
     * 安全闸：闭运算后前景占比 >0.96（背景被大面积吞掉）则回退原 alpha。
     */
    internal fun morphologicalClose(
        alpha: IntArray, width: Int, height: Int, radius: Int = 1
    ): IntArray {
        if (radius <= 0 || width <= 0 || height <= 0 || alpha.size < width * height) {
            return alpha
        }
        val dilated = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            var m = 0
            for (dy in -radius..radius) for (dx in -radius..radius) {
                val nx = x + dx; val ny = y + dy
                if (nx in 0 until width && ny in 0 until height) {
                    val v = alpha[ny * width + nx]
                    if (v > m) m = v
                }
            }
            dilated[y * width + x] = m
        }
        val closed = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            var m = 255
            for (dy in -radius..radius) for (dx in -radius..radius) {
                val nx = x + dx; val ny = y + dy
                if (nx in 0 until width && ny in 0 until height) {
                    val v = dilated[ny * width + nx]
                    if (v < m) m = v
                }
            }
            closed[y * width + x] = m
        }
        // 背景扩张安全闸：前景几乎铺满整图说明闭运算吞了背景，回退。
        if (foregroundRatio(closed) > 0.96f) return alpha
        return closed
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

/**
 * U2Netp 推理子进程服务（Manifest `android:process=":u2netp"`）。
 * 只做一件事：读主进程写好的输入文件，跑 LiteRT，把 alpha
 * 写回输出文件并回话。Native 崩溃只带走这个进程。
 *
 * 诊断：每阶段往 filesDir/u2netp_diag.txt 写标记
 * （LOAD_LIB→GET_ENV→CREATE_SESSION→RUN_START→RUN_DONE，附
 * versionCode/modelSha/SoC/fingerprint/runtimeVersion/pid），主进程
 * Binder 断开时读入可导出日志，崩在哪一步不用猜。
 *
 * 会话生命周期：sessionLock 串行化建/跑/关；推理运行中 onDestroy
 * 不 close 运行中 session（主进程超时 unbind 曾可能关掉正在 run 的
 * session 触发 Native 崩），改标记待关、跑完再关；空闲 180 秒自停
 * （主进程 start+bind 保活，连续抠图复用会话；旧 60 秒太短，
 * 隔一分钟记下一餐就要冷启动子进程+重建 Interpreter）。
 */
class U2NetpService : Service() {

    private var thread: HandlerThread? = null
    private var messenger: Messenger? = null
    private var idleHandler: Handler? = null
    private val idleStop = Runnable { stopSelf() }

    override fun onCreate() {
        super.onCreate()
        val t = HandlerThread("u2netp-infer").apply { start() }
        thread = t
        idleHandler = Handler(Looper.getMainLooper())
        messenger = Messenger(
            Handler(t.looper) { msg ->
                if (msg.what == U2NetpSegmenter.MSG_INFER) handleInfer(msg)
                true
            }
        )
        scheduleIdleStop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        scheduleIdleStop()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = messenger?.binder

    override fun onDestroy() {
        idleHandler?.removeCallbacks(idleStop)
        synchronized(sessionLock) {
            if (running) {
                // 超时不 close 运行中 session：标记待关，handleInfer 跑完关
                closePending = true
            } else {
                closeSessionLocked()
            }
        }
        thread?.quitSafely()
        thread = null
        super.onDestroy()
    }

    private fun scheduleIdleStop() {
        idleHandler?.removeCallbacks(idleStop)
        idleHandler?.postDelayed(idleStop, IDLE_STOP_MS)
    }

    private fun handleInfer(msg: Message) {
        idleHandler?.removeCallbacks(idleStop)
        val data = msg.data
        val replyTo = msg.replyTo
        val result = Bundle()
        val diagPath = data.getString(U2NetpSegmenter.KEY_DIAG_PATH)
        val versionCode = data.getLong(U2NetpSegmenter.KEY_VERSION_CODE)
        val modelSha = data.getString(U2NetpSegmenter.KEY_MODEL_SHA) ?: ""
        try {
            val modelPath = requireNotNull(data.getString(U2NetpSegmenter.KEY_MODEL_PATH))
            val inputPath = requireNotNull(data.getString(U2NetpSegmenter.KEY_INPUT_PATH))
            val outputPath = requireNotNull(data.getString(U2NetpSegmenter.KEY_OUTPUT_PATH))
            val timed = infer(modelPath, File(inputPath), diagPath, versionCode, modelSha)
            File(outputPath).writeBytes(
                ByteArray(timed.alpha.size) { timed.alpha[it].toByte() }
            )
            result.putBoolean(U2NetpSegmenter.KEY_SUCCESS, true)
            result.putLong(U2NetpSegmenter.KEY_TIMING_SESSION_MS, timed.sessionMs)
            result.putLong(U2NetpSegmenter.KEY_TIMING_INFER_MS, timed.inferMs)
            result.putLong(U2NetpSegmenter.KEY_TIMING_POST_MS, timed.postMs)
        } catch (e: Exception) {
            synchronized(sessionLock) {
                if (!running) closeSessionLocked() else closePending = true
            }
            result.putBoolean(U2NetpSegmenter.KEY_SUCCESS, false)
            result.putString(
                U2NetpSegmenter.KEY_ERROR,
                "${e.javaClass.simpleName}: ${e.message}"
            )
        } finally {
            synchronized(sessionLock) {
                if (closePending && !running) {
                    closeSessionLocked()
                    closePending = false
                }
            }
            scheduleIdleStop()
        }
        runCatching {
            replyTo?.send(Message.obtain(null, U2NetpSegmenter.MSG_INFER).apply {
                this.data = result
            })
        }
    }

    private fun writeDiag(
        diagPath: String?,
        stage: U2Stage,
        versionCode: Long,
        modelSha: String,
        runtimeVersion: String
    ) {
        if (diagPath.isNullOrBlank()) return
        runCatching {
            val file = File(diagPath)
            file.parentFile?.mkdirs()
            file.writeText(
                U2DiagMarker.format(
                    U2Diag(
                        stage = stage,
                        versionCode = versionCode,
                        modelSha = modelSha,
                        soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Build.SOC_MODEL ?: ""
                        } else {
                            Build.HARDWARE ?: ""
                        },
                        fingerprint = Build.FINGERPRINT ?: "",
                        runtimeVersion = runtimeVersion,
                        pid = Process.myPid(),
                        atMs = System.currentTimeMillis()
                    )
                )
            )
        }
    }

    private class TimedAlpha(
        val alpha: IntArray,
        val sessionMs: Long,
        val inferMs: Long,
        val postMs: Long
    )

    private fun infer(
        modelPath: String,
        inputFile: File,
        diagPath: String?,
        versionCode: Long,
        modelSha: String
    ): TimedAlpha = synchronized(sessionLock) {
        running = true
        try {
            val size = U2NetpSegmenter.INPUT_SIZE
            val bytes = inputFile.readBytes()
            require(bytes.size >= size * size * 3 * 4) { "输入文件不完整 ${bytes.size}" }
            val input = FloatArray(size * size * 3)
            ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder()).asFloatBuffer().get(input)

            // W11 LiteRT 后端：阶段标记与旧 ORT 版同名（LOAD_LIB→GET_ENV→
            // CREATE_SESSION→RUN_START→RUN_DONE），熔断/日志口径不变；
            // runtimeVersion 写 litert:1.4.1，旧 ortVersion 标记仍可解析。
            writeDiag(
                diagPath, U2Stage.LOAD_LIB, versionCode, modelSha,
                LiteRtCutoutEngine.RUNTIME_VERSION
            )
            writeDiag(
                diagPath, U2Stage.GET_ENV, versionCode, modelSha,
                LiteRtCutoutEngine.RUNTIME_VERSION
            )
            val sessionStartNs = System.nanoTime()
            val activeEngine = engine?.takeIf { engineModelPath == modelPath }
                ?: run {
                    closeSessionLocked()
                    writeDiag(
                        diagPath, U2Stage.CREATE_SESSION, versionCode, modelSha,
                        LiteRtCutoutEngine.RUNTIME_VERSION
                    )
                    // 保守配置在 LiteRtCutoutEngine 内：CPU 最高 4 线程、不开 GPU。
                    LiteRtCutoutEngine(File(modelPath)).also {
                        require(it.inputSize == size) {
                            "模型输入边长 ${it.inputSize} 与预处理 $size 不一致"
                        }
                        engine = it
                        engineModelPath = modelPath
                    }
                }
            val sessionMs = (System.nanoTime() - sessionStartNs) / 1_000_000
            writeDiag(
                diagPath, U2Stage.RUN_START, versionCode, modelSha,
                activeEngine.runtimeVersion
            )
            // 预处理直出 NHWC 与本模型张量一致，不再整幅转置；
            // 引擎仍按张量排布兜底，换模型排布不同会自动转。
            val inferStartNs = System.nanoTime()
            val raw = activeEngine.inferMask(input, isNchw = false)
            val inferMs = (System.nanoTime() - inferStartNs) / 1_000_000
            require(raw.size >= size * size) { "模型输出不完整" }
            val postStartNs = System.nanoTime()
            val alpha = U2NetpSegmenter.morphologicalClose(
                U2NetpSegmenter.alphaFromOutputHysteresis(raw, size, size),
                size, size, radius = 1
            )
            val postMs = (System.nanoTime() - postStartNs) / 1_000_000
            writeDiag(
                diagPath, U2Stage.RUN_DONE, versionCode, modelSha,
                activeEngine.runtimeVersion
            )
            TimedAlpha(alpha, sessionMs, inferMs, postMs)
        } finally {
            running = false
        }
    }

    companion object {
        // 180 秒：连续记餐/详情重抠间隔常超 60 秒，旧值每张冷启动。
        private const val IDLE_STOP_MS = 180_000L
        private val sessionLock = Any()
        private var engine: LocalCutoutEngine? = null
        private var engineModelPath: String? = null
        private var running = false
        private var closePending = false

        /** 调用方须持有 sessionLock 且确认不在运行中（或就在运行线程内）。 */
        private fun closeSessionLocked() {
            runCatching { engine?.close() }
            engine = null
            engineModelPath = null
        }
    }
}

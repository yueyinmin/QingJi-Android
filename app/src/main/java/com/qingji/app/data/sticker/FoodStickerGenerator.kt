package com.qingji.app.data.sticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.media.ExifInterface
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.qingji.app.data.local.PhotoDirs
import com.qingji.app.domain.ImageSizeCalculator
import com.qingji.app.util.AppErrorLog
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * v1.5.7 饮食贴纸抠图地基。
 *
 * 主路：ML Kit Subject Segmentation（unbundled，模型经 Google Play services
 * 动态下载，APK 只多约 200KB 客户端）。前景 Bitmap 裁掉透明边、缩到长边
 * [OUTPUT_MAX_EDGE]、加一圈白描边，存 filesDir/stickers 透明 PNG。
 *
 * 降级：无 GMS / 模型还没下载完 / 分割失败 / 前景为空时，不报错阻断保存，
 * 改生成圆角方图 + 白描边的模拟贴纸。降级原因进可导出日志，方便真机排查
 * 「为什么这台手机贴纸是方图」。
 *
 * 原图只读不动；贴纸是衍生文件，生命周期由调用方管（删餐连带删、进备份、
 * 设置清缓存）。本类只负责「一张原图 → 一个贴纸文件」。
 */
object FoodStickerGenerator {

    /** 贴纸长边像素（评估定版 512，防一年三餐膨胀）。 */
    const val OUTPUT_MAX_EDGE = 512

    /** 抠图输入长边：再大对分割精度帮助有限，只费内存和时间。 */
    private const val INPUT_MAX_EDGE = 1024

    /** ML Kit 单次分割超时：模型下载中/服务卡住不能让后台任务无限挂着。 */
    private const val SEGMENT_TIMEOUT_MS = 20_000L

    /** 模型首次下载等待上限：等待页并行抠图，识别本身也要几十秒，不无限挂。 */
    private const val MODULE_INSTALL_TIMEOUT_MS = 60_000L

    enum class Kind { ML_KIT, FALLBACK_SQUARE }

    data class Result(val file: File, val kind: Kind)

    /**
     * 从 [imagePath] 生成贴纸文件。成功返回文件与生成方式；
     * 原图打不开/写盘失败返回 failure 并记可导出日志（调用方保持 stickerPath 为空）。
     */
    suspend fun generate(
        context: Context,
        imagePath: String,
        /** 输出目录；null = 正式贴纸目录。等待页传 cacheDir 临时目录，离开即删。 */
        outputDir: File? = null
    ): kotlin.Result<Result> =
        withContext(Dispatchers.IO) {
            runCatching {
                val source = decodeUpright(imagePath, INPUT_MAX_EDGE)
                    ?: throw IllegalStateException("原图打不开，无法生成贴纸")
                try {
                    val foreground = segmentForeground(context, source)
                    val sticker = if (foreground != null) {
                        try {
                            buildCutoutSticker(foreground)
                        } finally {
                            if (foreground !== source) foreground.recycle()
                        }
                    } else {
                        null
                    }
                    if (sticker != null) {
                        Result(savePng(context, sticker, outputDir), Kind.ML_KIT)
                    } else {
                        Result(savePng(context, buildFallbackSquare(source), outputDir), Kind.FALLBACK_SQUARE)
                    }
                } finally {
                    source.recycle()
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                AppErrorLog.record("饮食贴纸", "贴纸生成失败：${e.message}", e)
            }
        }

    /**
     * ML Kit 前景分割。任何失败（无 GMS、模型未下载、服务异常、超时、
     * 前景全透明）都返回 null 走降级，并把原因记进可导出日志。
     */
    private suspend fun segmentForeground(context: Context, source: Bitmap): Bitmap? {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        val segmenter = try {
            SubjectSegmentation.getClient(options)
        } catch (e: Exception) {
            AppErrorLog.record("饮食贴纸", "ML Kit 抠图不可用，降级方图贴纸：${e.message}", e)
            return null
        }
        // 模型不在本机就显式请求 GMS 下载并等装完再分割。官方口径：装包自动
        // 下载只对 Play 商店渠道生效，轻记走 GitHub/酷安侧载，manifest 的
        // DEPENDENCIES 声明不会触发下载；不显式请求，首次 process 只会失败/
        // 无结果，永远降级方图（2026-12-25 mulin 真机方图白边就是这个）。
        if (!ensureModuleInstalled(context, segmenter)) {
            runCatching { segmenter.close() }
            return null
        }
        return try {
            val result = withTimeoutOrNull(SEGMENT_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    segmenter.process(InputImage.fromBitmap(source, 0))
                        .addOnSuccessListener { r ->
                            if (cont.isActive) cont.resume(r)
                        }
                        .addOnFailureListener { e ->
                            if (cont.isActive) cont.resumeWithException(e)
                        }
                        .addOnCanceledListener {
                            if (cont.isActive) cont.cancel()
                        }
                }
            }
            if (result == null) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "ML Kit 抠图超时（模型可能还在下载），降级方图贴纸",
                    null
                )
                return null
            }
            val foreground = result.foregroundBitmap
            if (foreground == null || alphaBounds(foreground) == null) {
                AppErrorLog.record("饮食贴纸", "ML Kit 没分出前景，降级方图贴纸", null)
                foreground?.recycle()
                null
            } else {
                foreground
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val code = (e as? MlKitException)?.errorCode
            AppErrorLog.record(
                "饮食贴纸",
                "ML Kit 抠图失败，降级方图贴纸：code=$code ${e.message}",
                e
            )
            null
        } finally {
            runCatching { segmenter.close() }
        }
    }


    /**
     * 确认分割模型已在本机：不在就经 ModuleInstallClient 显式请求下载，
     * 最多等 [MODULE_INSTALL_TIMEOUT_MS]。无 GMS/下载失败记日志返回 false，
     * 调用方降级方图；下次生成会再试（下载可能已在后台完成）。
     */
    private suspend fun ensureModuleInstalled(
        context: Context,
        segmenter: com.google.mlkit.vision.segmentation.subject.SubjectSegmenter
    ): Boolean {
        val client = try {
            ModuleInstall.getClient(context)
        } catch (e: Exception) {
            AppErrorLog.record("饮食贴纸", "GMS 模块服务不可用，降级方图贴纸：${e.message}", e)
            return false
        }
        return try {
            val available = withTimeoutOrNull(10_000L) {
                client.areModulesAvailable(segmenter).awaitTask()
            }?.areModulesAvailable() == true
            if (available) return true
            AppErrorLog.record(
                "饮食贴纸",
                "ML Kit 分割模型未下载，显式请求 GMS 下载（侧载渠道不自动下）",
                null
            )
            // installModules 的 Task 成功只代表请求被受理，不代表模型装完
            // （2026-12-25 mulin 真机新拍仍方图：旧代码把受理当下载完成，
            // 紧接着 process 因模型不在而失败降级）。必须挂 InstallStatusListener
            // 等 STATE_COMPLETED，失败带 errorCode 进日志。
            val done = withTimeoutOrNull(MODULE_INSTALL_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    val listener = object : InstallStatusListener {
                        override fun onInstallStatusUpdated(
                            update: ModuleInstallStatusUpdate
                        ) {
                            when (update.installState) {
                                InstallState.STATE_COMPLETED -> {
                                    client.unregisterListener(this)
                                    if (cont.isActive) cont.resume(true)
                                }
                                InstallState.STATE_FAILED,
                                InstallState.STATE_CANCELED -> {
                                    client.unregisterListener(this)
                                    AppErrorLog.record(
                                        "饮食贴纸",
                                        "ML Kit 模型下载失败 state=${update.installState}" +
                                            " errorCode=${update.errorCode}，降级方图",
                                        null
                                    )
                                    if (cont.isActive) cont.resume(false)
                                }
                                else -> Unit
                            }
                        }
                    }
                    val request = ModuleInstallRequest.newBuilder()
                        .addApi(segmenter)
                        .setListener(listener)
                        .build()
                    client.installModules(request)
                        .addOnSuccessListener { response ->
                            if (response.areModulesAlreadyInstalled()) {
                                client.unregisterListener(listener)
                                if (cont.isActive) cont.resume(true)
                            }
                        }
                        .addOnFailureListener { e ->
                            client.unregisterListener(listener)
                            AppErrorLog.record(
                                "饮食贴纸",
                                "ML Kit 模型下载请求失败，降级方图：${e.message}",
                                e
                            )
                            if (cont.isActive) cont.resume(false)
                        }
                    cont.invokeOnCancellation { client.unregisterListener(listener) }
                }
            }
            if (done == null) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "ML Kit 模型下载超时未完成，本次降级方图，下次生成再试",
                    null
                )
                false
            } else {
                if (done) {
                    AppErrorLog.record("饮食贴纸", "ML Kit 分割模型下载完成，开始抠图", null)
                }
                done
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppErrorLog.record(
                "饮食贴纸",
                "ML Kit 模型下载失败，降级方图贴纸：${e.message}",
                e
            )
            false
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T =
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
            addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
            addOnCanceledListener { if (cont.isActive) cont.cancel() }
        }

    /** 前景图 → 裁透明边 → 缩长边 512 → 白描边。裁不出内容返回 null 走降级。 */
    internal fun buildCutoutSticker(foreground: Bitmap): Bitmap? {
        val bounds = alphaBounds(foreground) ?: return null
        val cropped = Bitmap.createBitmap(
            foreground, bounds.left, bounds.top, bounds.width(), bounds.height()
        )
        val scaled = scaleToMaxEdge(cropped, OUTPUT_MAX_EDGE)
        if (scaled !== cropped) cropped.recycle()
        val outlined = addWhiteOutline(scaled)
        if (outlined !== scaled) scaled.recycle()
        return outlined
    }

    /** 无 GMS 降级：中心裁方 → 圆角 → 白描边，512×512。 */
    internal fun buildFallbackSquare(source: Bitmap): Bitmap {
        val side = min(source.width, source.height)
        val left = (source.width - side) / 2
        val top = (source.height - side) / 2
        val square = Bitmap.createBitmap(source, left, top, side, side)
        val scaled = if (side == OUTPUT_MAX_EDGE) {
            square
        } else {
            Bitmap.createScaledBitmap(square, OUTPUT_MAX_EDGE, OUTPUT_MAX_EDGE, true)
                .also { if (it !== square) square.recycle() }
        }
        val out = Bitmap.createBitmap(
            OUTPUT_MAX_EDGE, OUTPUT_MAX_EDGE, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(out)
        val radius = OUTPUT_MAX_EDGE * 0.18f
        val border = OUTPUT_MAX_EDGE * 0.03f
        val rect = RectF(border, border, OUTPUT_MAX_EDGE - border, OUTPUT_MAX_EDGE - border)
        val clip = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(scaled, null, rect, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
        if (scaled !== source) scaled.recycle()
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = border * 2f
            color = Color.WHITE
        }
        canvas.drawRoundRect(rect, radius, radius, stroke)
        return out
    }

    /**
     * 白描边：把主体剪影染白后沿一圈方向偏移叠画（膨胀），原图盖在正中。
     * 描边宽约长边的 1.6%，512 图约 8px，和参考贴纸的白边同量级。
     */
    internal fun addWhiteOutline(subject: Bitmap): Bitmap {
        val border = max(4, (max(subject.width, subject.height) * 0.016f).toInt())
        val out = Bitmap.createBitmap(
            subject.width + border * 2,
            subject.height + border * 2,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(out)
        val silhouette = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        }
        val steps = 24
        for (i in 0 until steps) {
            val angle = 2.0 * Math.PI * i / steps
            val dx = border + (cos(angle) * border).toFloat()
            val dy = border + (sin(angle) * border).toFloat()
            canvas.drawBitmap(subject, dx, dy, silhouette)
        }
        canvas.drawBitmap(subject, border.toFloat(), border.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** 不透明像素的包围盒；全透明返回 null。alpha 阈值滤掉分割边缘的半透明噪点。 */
    internal fun alphaBounds(bitmap: Bitmap, alphaThreshold: Int = 16): Rect? {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return null
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return alphaBounds(pixels, width, height, alphaThreshold)
    }

    internal fun alphaBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        alphaThreshold: Int = 16
    ): Rect? {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (Color.alpha(pixels[row + x]) > alphaThreshold) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
        }
        if (right < 0) return null
        return Rect(left, top, right + 1, bottom + 1)
    }

    private fun scaleToMaxEdge(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val size = ImageSizeCalculator.scaled(bitmap.width, bitmap.height, maxEdge)
        if (size.width == bitmap.width && size.height == bitmap.height) return bitmap
        return Bitmap.createScaledBitmap(bitmap, size.width, size.height, true)
    }

    /** 按 EXIF 方向解码原图并缩到输入长边；打不开返回 null。 */
    private fun decodeUpright(path: String, maxEdge: Int): Bitmap? {
        val file = File(path)
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageSizeCalculator.sampleSize(
                bounds.outWidth, bounds.outHeight, maxEdge
            )
        }
        val decoded = BitmapFactory.decodeFile(path, options) ?: return null
        val scaled = scaleToMaxEdge(decoded, maxEdge)
        if (scaled !== decoded) decoded.recycle()
        val rotation = runCatching {
            when (
                ExifInterface(path).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            ) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (rotation == 0f) return scaled
        val matrix = Matrix().apply { postRotate(rotation) }
        val rotated = Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true)
        if (rotated !== scaled) scaled.recycle()
        return rotated
    }

    private fun savePng(context: Context, bitmap: Bitmap, outputDir: File? = null): File {
        val dir = (outputDir ?: File(context.filesDir, PhotoDirs.STICKERS_DIR)).apply { mkdirs() }
        val file = File(dir, "sticker_${UUID.randomUUID()}.png")
        try {
            FileOutputStream(file).use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    "贴纸 PNG 写入失败"
                }
            }
        } finally {
            bitmap.recycle()
        }
        return file
    }
}

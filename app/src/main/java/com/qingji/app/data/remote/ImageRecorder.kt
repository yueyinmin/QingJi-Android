package com.qingji.app.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.qingji.app.domain.ImageSizeCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * ============================================================
 * 拍照 → 压缩 → Base64（M3.2）
 * ------------------------------------------------------------
 * 需求 7.3 明确要求「长边 1024px、JPEG 80」，能省约 60% 的 token。
 * 两件事同时做：
 * 1. 算出缩放后的字节，转 Base64 交给 AI；
 * 2. 在 App 私有目录里留一份压缩后的图，路径写进 food_log.imagePath，
 *    以后翻记录能看回当时拍了什么（照片绝不进公共相册）。
 *
 * 没引 CameraX：用系统相机 Intent + FileProvider 就够了，
 * 依赖少、不用管预览生命周期、包体积也小。
 * ============================================================
 */
object ImageRecorder {

    /** 上传图长边上限与 JPEG 质量：识别、聊天发图、视觉测试共用同一条链路。 */
    const val MAX_EDGE = 1024
    const val JPEG_QUALITY = 80

    /**
     * 本地留档图（餐食详情/缩略图回看）不用识别级清晰度：长边 800、JPEG 72，
     * 一张约几十到一百多 KB。识别上传仍是 1024/80，不牺牲识别质量。
     */
    const val ARCHIVE_MAX_EDGE = 800
    const val ARCHIVE_JPEG_QUALITY = 72

    /** 历史大图重压门槛：超过这个体积才值得重编码（留档图正常远低于它）。 */
    const val RECOMPRESS_THRESHOLD_BYTES = 350_000L

    /**
     * EXIF 方向 → 像素变换（先水平翻转、再顺时针旋转）。
     * 重编码会剥掉全部 EXIF（含 GPS），所以方向必须先烘焙进像素，
     * 否则竖拍照片发给模型/存进聊天会横躺。纯逻辑，可单测。
     */
    data class OrientationTransform(val rotationDegrees: Int, val flipHorizontal: Boolean) {
        val swapsDimensions: Boolean get() = rotationDegrees == 90 || rotationDegrees == 270
    }

    fun orientationTransform(exifOrientation: Int): OrientationTransform = when (exifOrientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> OrientationTransform(0, true)
        ExifInterface.ORIENTATION_ROTATE_180 -> OrientationTransform(180, false)
        // 垂直翻转 = 先水平翻转再转 180°
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> OrientationTransform(180, true)
        ExifInterface.ORIENTATION_TRANSPOSE -> OrientationTransform(270, true)
        ExifInterface.ORIENTATION_ROTATE_90 -> OrientationTransform(90, false)
        ExifInterface.ORIENTATION_TRANSVERSE -> OrientationTransform(90, true)
        ExifInterface.ORIENTATION_ROTATE_270 -> OrientationTransform(270, false)
        else -> OrientationTransform(0, false)
    }

    /**
     * 文件头签名白名单（JPEG/PNG/GIF/WebP/BMP/HEIF·AVIF 的 ftyp 盒）。
     * 解码前先挡掉非图片/损坏文件，避免把任意字节喂给解码器；
     * 只看前 12 字节，有界读取。纯逻辑，可单测。
     */
    fun hasSupportedImageSignature(header: ByteArray): Boolean {
        if (header.size < 4) return false
        fun ascii(from: Int, text: String): Boolean =
            header.size >= from + text.length &&
                text.indices.all { header[from + it] == text[it].code.toByte() }
        return when {
            header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() &&
                header[2] == 0xFF.toByte() -> true // JPEG
            header[0] == 0x89.toByte() && ascii(1, "PNG") -> true
            ascii(0, "GIF8") -> true
            ascii(0, "RIFF") && ascii(8, "WEBP") -> true
            ascii(0, "BM") -> true
            ascii(4, "ftyp") -> true // HEIC/HEIF/AVIF
            else -> false
        }
    }

    /** 压缩后的结果。base64 用于上传，path 用于本地留档。 */
    data class ImageResult(
        val base64: String,
        val path: String,
        val width: Int,
        val height: Int,
        val bytes: Int,
        /** 本地留档文件字节数（archive=false 时为 0）。 */
        val archiveBytes: Int = 0,
        /** v1.5.9 Trace：压缩耗时与是否按 EXIF 摆正过方向（只记数值/布尔）。 */
        val compressMs: Long = -1,
        val exifRotated: Boolean = false
    )

    /** 给系统相机用的临时文件，放在 cache 里，用完系统会自动回收。 */
    fun createTempFile(context: Context): File {
        val dir = File(context.cacheDir, "images").apply { mkdirs() }
        return File(dir, "camera_${System.currentTimeMillis()}.jpg")
    }

    /**
     * 等相机文件写完再读：部分机型 onImageSaved 回调时文件可能还没落盘完整，
     * 立刻读会拿到截断的 JPEG，签名/尺寸解码失败报「打不开这张图片」，
     * 而稍后预览却能显示。长度连续两次不变且非空才算写完，最多等 3 秒。
     */
    suspend fun awaitStableFile(file: File, timeoutMs: Long = 3000): Boolean {
        var last = -1L
        var waited = 0L
        while (waited <= timeoutMs) {
            val len = if (file.exists()) file.length() else 0L
            if (len > 0 && len == last) return true
            last = len
            delay(100)
            waited += 100
        }
        return file.exists() && file.length() > 0
    }

    /** 把私有文件包装成系统相机能写的 Uri，只授权这一个文件。 */
    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /**
     * 日记选的照片：复制一份到 App 私有目录，返回路径。
     * 不复制的话，系统相册给的临时 Uri 重启后就失效了，日记里的图会丢。
     */
    suspend fun copyToPrivate(context: Context, uri: Uri): String? =
        saveCompressed(context, uri, "images", "diary_", MAX_EDGE, 75)

    /**
     * 相册图压缩后留档到指定私有目录（日记/进度/封面/头像共用）。
     * 以前这些入口直接 copyTo 原图，一张手机照片 5~15MB 全量进 App 存储，
     * 用十几次就是一百多 MB。显示尺寸最大不过全屏宽，长边封顶足够。
     */
    suspend fun saveCompressed(
        context: Context,
        uri: Uri,
        dirName: String,
        prefix: String,
        maxEdge: Int,
        quality: Int
    ): String? = withContext(Dispatchers.IO) {
        val source = copyToStable(context, uri).getOrNull() ?: return@withContext null
        try {
            compress(
                context, archive = true, archiveDirName = dirName, archivePrefix = prefix,
                archiveMaxEdge = maxEdge, archiveQuality = quality
            ) { FileInputStream(source) }.getOrNull()?.path?.takeIf { it.isNotBlank() }
        } finally {
            runCatching { source.delete() }
        }
    }

    /**
     * 从「拍好的照片」里读条码（M3.4）。
     * 用 ZXing 纯 Java 解码，不引 ML Kit（那会让 APK 从 18MB 涨到 40MB）。
     * 只解 EAN-13 / EAN-8 / UPC-A / Code128，够覆盖食品包装。
     */
    suspend fun decodeBarcode(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val bitmap = decodeBitmap(context, uri, 2400) ?: return@withContext null
        try {
            // 根因：竖拍照片像素横躺、方向只写在 EXIF 里。旧实现不转正就喂
            // ZXing，一维条码横条变竖条，按行扫不到，拍多少次都解不出。
            val oriented = applyExifOrientation(context, uri, bitmap)
            val candidates = mutableListOf(oriented)
            // EXIF 缺失/被相册剥掉时，再试转 90/270 度兜底。
            rotateBitmap(oriented, 90f)?.let { candidates.add(it) }
            rotateBitmap(oriented, 270f)?.let { candidates.add(it) }
            var result: String? = null
            for (candidate in candidates) {
                result = decodeBarcodeBitmap(candidate)
                if (result != null) break
            }
            candidates.forEach { if (it !== bitmap) it.recycle() }
            result
        } catch (e: Exception) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeBarcodeBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        val hints = mapOf<DecodeHintType, Any>(
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.EAN_13, BarcodeFormat.EAN_8,
                BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
                BarcodeFormat.CODE_128, BarcodeFormat.QR_CODE
            ),
            DecodeHintType.TRY_HARDER to true
        )
        val reader = MultiFormatReader()
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        } catch (e: Exception) {
            try {
                reader.decode(
                    BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(source)), hints
                ).text
            } catch (e2: Exception) {
                null
            }
        } finally {
            reader.reset()
        }
    }

    private fun applyExifOrientation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val transform = orientationTransform(orientation)
        if (transform.rotationDegrees == 0 && !transform.flipHorizontal) return bitmap
        val matrix = Matrix()
        if (transform.flipHorizontal) matrix.postScale(-1f, 1f)
        if (transform.rotationDegrees != 0) matrix.postRotate(transform.rotationDegrees.toFloat())
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (e: Exception) {
            bitmap
        }
    }

    private fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap? = try {
        val matrix = Matrix().apply { postRotate(degrees) }
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    } catch (e: Exception) {
        null
    }

    /** 解码一张不太大的图给 ZXing 用，避免 4000px 大图把内存撑爆。 */
    private fun decodeBitmap(context: Context, uri: Uri, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageSizeCalculator.sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }

    /**
     * 把 uri 指向的图片内容**抢下来**存成本地文件。
     *
     * 为什么要有这一步（v2.3.2 修的核心）：
     * 相册、文件管理器、云盘给的 uri 行为五花八门——有的只能读一次，
     * 有的第一次读要触发下载，有的直接读不了。以前压缩和预览**各自读一遍 uri**，
     * 任何一遍失败就「打不开这张图片」。
     *
     * 现在只读 uri 一次，先落成本地文件；之后压缩、预览全部走文件，
     * 不再碰 uri。失败时把具体原因带出来，方便定位。
     */
    suspend fun copyToStable(context: Context, uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        try {
            // 临时原图只作压缩输入，放 cache 且用完即删；以前放 filesDir
            // 又没人删，相册原图一张几 MB 永久泄漏，是存储涨到 149MB 的主因。
            val dir = File(context.cacheDir, "images").apply { mkdirs() }
            val dest = File(dir, "src_${System.currentTimeMillis()}_${(1000..9999).random()}.jpg")
            val input: java.io.InputStream? = try {
                context.contentResolver.openInputStream(uri)
            } catch (e: Exception) {
                return@withContext Result.failure(
                    IllegalStateException("打不开这张图片（${e.javaClass.simpleName}）")
                )
            }
            input ?: return@withContext Result.failure(
                IllegalStateException("打不开这张图片：系统没有给出可读的内容")
            )
            input.use { stream ->
                FileOutputStream(dest).use { output -> stream.copyTo(output) }
            }
            if (dest.length() == 0L) {
                dest.delete()
                return@withContext Result.failure(IllegalStateException("这张图片是空的，换一张试试"))
            }
            Result.success(dest)
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("打不开这张图片：${e.message?.take(60) ?: "未知错误"}")
            )
        }
    }

    /**
     * 基于本地文件的压缩（不再经过 uri，怎么读都不会被系统卡住）。
     * [archive]=false 时只产出 Base64、不另存一份 food_ 图（聊天/重试用，
     * 图片本体已由聊天目录留档，避免孤儿文件进备份）。
     */
    suspend fun compressFileToBase64(
        context: Context,
        file: File,
        archive: Boolean = true
    ): Result<ImageResult> = withContext(Dispatchers.IO) {
        compress(context, archive) { FileInputStream(file) }
    }

    /**
     * 读取 Uri 指向的图片 → 等比缩到长边 1024 → JPEG 80 → Base64。
     * 全程在后台线程，避免大图解码把界面卡住。
     * 聊天发图与视觉测试也走这里：绝不把原图字节直传——原图含 GPS 等
     * EXIF，且全量 readBytes+Base64 对大图是 OOM 风险（审计 P1-5）。
     */
    suspend fun compressToBase64(
        context: Context,
        uri: Uri,
        archive: Boolean = true
    ): Result<ImageResult> {
        // 根因：压缩核心要多次打开输入流（文件头/尺寸/EXIF/解码），而相册、
        // 文件管理器、云盘给的 Uri 有的只能读一次（拍照识别早已因此先
        // copyToStable 落本地文件）。视觉测试/聊天发图直接对 Uri 多次读，
        // 后面的读拿到空流就压缩失败。统一先单次读落本地文件再走文件压缩，
        // 用完删掉临时源文件，不留孤儿图。
        val source = copyToStable(context, uri).getOrElse {
            com.qingji.app.util.AppErrorLog.record(context, "图片读取", it.message, it)
            return Result.failure(it)
        }
        return try {
            compressFileToBase64(context, source, archive).also { result ->
                result.exceptionOrNull()?.let { e ->
                    com.qingji.app.util.AppErrorLog.record(context, "图片压缩", e.message, e)
                }
            }
        } finally {
            runCatching { source.delete() }
        }
    }

    /**
     * 压缩核心：只读尺寸 → 按采样率有界解码 → 烘焙 EXIF 方向 →
     * 精确缩到长边 [MAX_EDGE] → JPEG [JPEG_QUALITY] 重编码。
     * 重编码产物不带任何 EXIF；解码内存由采样率封顶（长边 < 2×MAX_EDGE）。
     */
    private fun compress(
        context: Context,
        archive: Boolean,
        archiveDirName: String = "images",
        archivePrefix: String = "food_",
        archiveMaxEdge: Int = ARCHIVE_MAX_EDGE,
        archiveQuality: Int = ARCHIVE_JPEG_QUALITY,
        openStream: () -> InputStream?
    ): Result<ImageResult> {
        val compressStartMs = System.currentTimeMillis()
        val bitmaps = mutableListOf<Bitmap>()
        return try {
            // 先验文件头：非图片/损坏文件直接失败，绝不回退原字节直传
            val header = openStream()?.use { stream ->
                val buf = ByteArray(12)
                var read = 0
                while (read < buf.size) {
                    val n = stream.read(buf, read, buf.size - read)
                    if (n <= 0) break
                    read += n
                }
                buf.copyOf(read)
            } ?: return Result.failure(IllegalStateException("打不开这张图片"))
            if (!hasSupportedImageSignature(header)) {
                return Result.failure(IllegalStateException("打不开这张图片"))
            }
            // 第一遍只解尺寸，不把整张图读进内存
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) }

            // BitmapFactory 解不了的格式（部分机型相机/相册的 HEIF、Ultra HDR 等）
            // 预览走 Coil/ImageDecoder 能显示，识别却报「打不开」；这里同口径兜底。
            // ImageDecoder 已按 EXIF 方向摆正像素，兜底时不再二次旋转。
            var orientation = ExifInterface.ORIENTATION_NORMAL
            val raw: Bitmap = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                // 方向只读 EXIF 头，不读像素；读不到就按正常方向处理
                orientation = runCatching {
                    openStream()?.use { stream ->
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                        )
                    }
                }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
                val sample = ImageSizeCalculator.sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE)
                val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sample }
                openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOptions) }
                    ?: decodeViaImageDecoder(openStream)
                    ?: return Result.failure(IllegalStateException("打不开这张图片"))
            } else {
                decodeViaImageDecoder(openStream)
                    ?: return Result.failure(IllegalStateException("打不开这张图片"))
            }
            bitmaps += raw

            val oriented = applyOrientation(raw, orientation).also { bitmaps += it }
            val target = ImageSizeCalculator.scaled(oriented.width, oriented.height, MAX_EDGE)
            if (target.width <= 0 || target.height <= 0) {
                return Result.failure(IllegalStateException("读取图片失败"))
            }
            val scaled = if (target.width == oriented.width && target.height == oriented.height) {
                oriented
            } else {
                Bitmap.createScaledBitmap(oriented, target.width, target.height, true)
                    .also { bitmaps += it }
            }

            val bytes = ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            }
            if (bytes.isEmpty()) {
                return Result.failure(IllegalStateException("处理图片失败"))
            }

            // 留档单独按更小的长边/质量编码（回看不用识别级清晰度），
            // 与上传字节分开；卸载 App 会一起删掉，不污染相册。
            var archiveBytes = 0
            val savedPath = if (archive) {
                val archiveTarget = ImageSizeCalculator.scaled(
                    oriented.width, oriented.height, archiveMaxEdge
                )
                val archiveBitmap = if (
                    archiveTarget.width == oriented.width &&
                    archiveTarget.height == oriented.height
                ) {
                    oriented
                } else {
                    Bitmap.createScaledBitmap(
                        oriented, archiveTarget.width, archiveTarget.height, true
                    ).also { bitmaps += it }
                }
                val encoded = ByteArrayOutputStream().use { out ->
                    archiveBitmap.compress(Bitmap.CompressFormat.JPEG, archiveQuality, out)
                    out.toByteArray()
                }
                archiveBytes = encoded.size
                val dir = File(context.filesDir, archiveDirName).apply { mkdirs() }
                File(dir, "$archivePrefix${System.currentTimeMillis()}_${(1000..9999).random()}.jpg")
                    .also { it.writeBytes(encoded) }.absolutePath
            } else {
                ""
            }

            Result.success(
                ImageResult(
                    base64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
                    path = savedPath,
                    width = target.width,
                    height = target.height,
                    bytes = bytes.size,
                    archiveBytes = archiveBytes,
                    compressMs = System.currentTimeMillis() - compressStartMs,
                    exifRotated = orientation != ExifInterface.ORIENTATION_NORMAL &&
                        orientation != ExifInterface.ORIENTATION_UNDEFINED
                )
            )
        } catch (e: OutOfMemoryError) {
            Result.failure(IllegalStateException("图片太大，内存不够；换一张小图试试"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("处理图片失败：${e.message?.take(80) ?: "未知错误"}"))
        } finally {
            bitmaps.distinct().forEach { runCatching { it.recycle() } }
        }
    }

    /** 泄漏的临时原图文件名（压缩输入/相机原图），不应被任何记录引用。 */
    fun isLeakedTempImage(name: String): Boolean =
        name.startsWith("src_") || name.startsWith("camera_")

    /** 历史图是否值得重压：体积超门槛且不是临时原图（临时图直接删）。 */
    fun shouldRecompressStoredImage(name: String, sizeBytes: Long): Boolean =
        !isLeakedTempImage(name) && sizeBytes > RECOMPRESS_THRESHOLD_BYTES

    data class StorageCleanupResult(
        val deletedTempFiles: Int,
        val recompressedFiles: Int,
        val savedBytes: Long
    )

    /**
     * 启动时后台清理历史图片存储（幂等，可每次启动跑）：
     * 1. 删泄漏的临时原图（旧版 src_ 相册原图、camera_ 相机原图从未清理，
     *    是「用十几次 AI 识别存储涨到 149MB」的主因）；
     * 2. 历史留档大图（旧版日记/进度/封面/头像存的是原图）原地重压到
     *    长边 1024/JPEG 80，路径不变，数据库引用不受影响；只在新文件
     *    明显更小时替换，失败保留原文件。近 1 小时改过的文件跳过，
     *    避免和正在进行的识别/保存抢文件。
     */
    suspend fun cleanupStoredImages(context: Context): StorageCleanupResult =
        withContext(Dispatchers.IO) {
            var deleted = 0
            var recompressed = 0
            var saved = 0L
            val imageDirs = listOf(
                File(context.filesDir, "images"),
                File(context.filesDir, "chat_images"),
                File(context.filesDir, "progress"),
                File(context.filesDir, "food_group_covers")
            )
            val tempDirs = listOf(File(context.filesDir, "images"), File(context.cacheDir, "images"))
            tempDirs.forEach { dir ->
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && isLeakedTempImage(file.name)) {
                        val size = file.length()
                        if (runCatching { file.delete() }.getOrDefault(false)) {
                            deleted++
                            saved += size
                        }
                    }
                }
            }
            val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
            imageDirs.forEach { dir ->
                dir.listFiles()?.forEach { file ->
                    if (!file.isFile || file.lastModified() > cutoff) return@forEach
                    if (!shouldRecompressStoredImage(file.name, file.length())) return@forEach
                    val before = file.length()
                    val result = compress(context, archive = false) {
                        FileInputStream(file)
                    }.getOrNull() ?: return@forEach
                    val encoded = runCatching {
                        Base64.decode(result.base64, Base64.NO_WRAP)
                    }.getOrNull() ?: return@forEach
                    // 只在明显更小时替换，避免反复重压同一张图掉画质
                    if (encoded.isEmpty() || encoded.size >= before * 4 / 5) return@forEach
                    val tmp = File(dir, ".recompress_${file.name}.tmp")
                    val replaced = runCatching {
                        tmp.writeBytes(encoded)
                        // 原文件已被删（用户刚删记录）就不复活它
                        if (!file.exists()) {
                            tmp.delete()
                            false
                        } else if (tmp.renameTo(file)) {
                            true
                        } else {
                            file.writeBytes(encoded)
                            tmp.delete()
                            true
                        }
                    }.getOrDefault(false)
                    if (replaced) {
                        recompressed++
                        saved += before - encoded.size
                    } else {
                        runCatching { tmp.delete() }
                    }
                }
            }
            StorageCleanupResult(deleted, recompressed, saved)
        }

    /**
     * ImageDecoder 兜底解码（API 28+）：覆盖 BitmapFactory 不支持的
     * HEIF/AVIF/Ultra HDR。只在主路径失败时走，字节读取封顶 48MB 防 OOM，
     * 采样到长边约 MAX_EDGE，软件分配保证后续缩放/重编码可用。
     */
    private fun decodeViaImageDecoder(openStream: () -> InputStream?): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return runCatching {
            val bytes = openStream()?.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 48 * 1024 * 1024) return@runCatching null
                }
                out.toByteArray()
            } ?: return@runCatching null
            if (bytes.isEmpty()) return@runCatching null
            val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(
                    ImageSizeCalculator.sampleSize(info.size.width, info.size.height, MAX_EDGE)
                )
            }
        }.getOrNull()
    }

    /** 把 EXIF 方向烘焙进像素；正常方向原样返回（不复制）。 */
    private fun applyOrientation(bitmap: Bitmap, exifOrientation: Int): Bitmap {
        val transform = orientationTransform(exifOrientation)
        if (transform.rotationDegrees == 0 && !transform.flipHorizontal) return bitmap
        val matrix = Matrix().apply {
            if (transform.flipHorizontal) postScale(-1f, 1f)
            if (transform.rotationDegrees != 0) postRotate(transform.rotationDegrees.toFloat())
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}

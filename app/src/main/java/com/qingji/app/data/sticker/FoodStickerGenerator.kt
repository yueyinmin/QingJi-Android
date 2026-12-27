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
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.qingji.app.data.local.PhotoDirs
import com.qingji.app.domain.ImageSizeCalculator
import com.qingji.app.util.AppErrorLog
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * v1.5.7 饮食贴纸抠图。
 *
 * 主路：ML Kit Subject Segmentation（unbundled，模型经 Google Play services
 * 动态下载，APK 只多约 200KB 客户端）。前景 Bitmap 裁掉透明边、缩到长边
 * [OUTPUT_MAX_EDGE]、加一圈白描边，存 filesDir/stickers 透明 PNG。
 *
 * 2026-12-25 mulin 真机新拍苹果仍方图白边的根因链：
 * 1. 主体分割只有 unbundled 版，没有 bundled 依赖可选；模型必须经 GMS
 *    从 Google 服务器下载。轻记走 GitHub/酷安侧载，manifest 的
 *    DEPENDENCIES 声明只对 Play 商店渠道生效；国内网络下 GMS 模块下载
 *    本身也经常失败/超时（Google 服务不可达），显式请求也下不下来。
 * 2. 旧降级把圆角方图直接落库成正式贴纸，之后同图复用、记录已有
 *    stickerPath 就永不重试——模型后来就算下好了，方图也永久留着。
 *
 * 现在的降级链：ML Kit 模型已就绪时优先（真机效果最好，2026-12-27
 * mulin 实测 U2Netp 不如 ML Kit）；ML Kit 未就绪时先用 U2Netp 真离线
 * 抠图（已按需下载时，不等 GMS 下载），U2 也判不出再等 ML Kit 下载
 * → 离线抠图（边框背景色建模 + 洪泛去背景，纯本地不联网）
 * → 拍立得白边卡（C 版：等宽白边 + 轻投影，小票页交替 ±2° 旋转；
 * 文件名带 sticker_sq_ 标记，调用方据此允许日后重抠，不再永久复用）。
 * 每一步失败都进可导出日志，带 installState / errorCode / statusCode，
 * 真机导出日志就能定位卡在哪一步。
 *
 * 原图只读不动；贴纸是衍生文件，生命周期由调用方管（删餐连带删、进备份、
 * 设置清缓存）。单道菜「一张原图 → 一个贴纸文件」；一图多道菜走
 * [generatePerDish] 分件（bbox 裁切 → 连通域 → 整图共用回退），每道菜
 * 各自指代，不再多道菜共用同一张整图贴纸。
 */
object FoodStickerGenerator {

    /** 贴纸长边像素（评估定版 512，防一年三餐膨胀）。 */
    const val OUTPUT_MAX_EDGE = 512

    /** 抠图输入长边：再大对分割精度帮助有限，只费内存和时间。 */
    private const val INPUT_MAX_EDGE = 1024

    /** ML Kit 单次分割超时：模型下载中/服务卡住不能让后台任务无限挂着。 */
    private const val SEGMENT_TIMEOUT_MS = 20_000L

    /** 模型首次下载等待上限：后台生成不阻塞保存，但也不能无限挂。 */
    private const val MODULE_INSTALL_TIMEOUT_MS = 60_000L

    /** areModulesAvailable 探活超时：GMS 卡住时快速转离线抠图。 */
    private const val MODULE_CHECK_TIMEOUT_MS = 5_000L

    /**
     * 模型下载失败后的冷却期：国内网络下每张新图都等满 60 秒下载超时
     * 再降级，贴纸会晚一分钟才出现。失败后 1 小时内直接走离线抠图，
     * 冷却过后下一张图再重试 ML Kit（换了网络/开了代理就能恢复）。
     */
    private const val INSTALL_FAILURE_COOLDOWN_MS = 60 * 60 * 1000L

    /** SERVICE_INVALID(17)=设备无 GMS：长周期跳过，别每张图都撞墙刷屏。 */
    private const val NO_GMS_COOLDOWN_MS = 24 * 60 * 60 * 1000L
    private const val STATUS_SERVICE_INVALID = 17

    private const val PREFS_NAME = "food_sticker"
    private const val PREF_INSTALL_FAIL_AT = "mlkit_install_fail_at"
    private const val PREF_INSTALL_FAIL_STATE = "mlkit_install_fail_state"
    private const val PREF_INSTALL_FAIL_CODE = "mlkit_install_fail_code"

    /**
     * 无 GMS 冷却期内每进程只探活一次：用户关掉谷歌服务测过一次会记
     * 24 小时冷却，之后重新开启谷歌服务，旧冷却不该继续挡 ML Kit
     * 一整天（2026-12-27 真机：开启谷歌本可正常抠图，却仍出拍立得）。
     * 探活成功清冷却；仍 SERVICE_INVALID 只记一行、不刷新冷却起点。
     */
    private val noGmsCooldownProbed = AtomicBoolean(false)

    enum class Kind { U2NETP, ML_KIT, OFFLINE_CUTOUT, FALLBACK_SQUARE }

    /**
     * [shared] = 一图多道菜实在分不开、回退整图共用一张（文件名带 _shared_ 标记，
     * 调用方据此不在每次打开详情时反复重抠）；[split] = 按 bbox 裁切或连通域
     * 分件得到的单道菜贴纸（文件名带 _part_ 标记）。
     */
    data class Result(
        val file: File,
        val kind: Kind,
        val shared: Boolean = false,
        val split: Boolean = false
    )

    /** 一图多道菜分件输入：[key] 一般传 food_log.id，[region] 为识别给的 bbox（可空）。 */
    data class DishInput(
        val key: Long,
        val region: NormalizedRegion? = null,
        val grams: Double = 0.0
    )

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
                    generateFromSource(context, source, outputDir, marker = "")
                } finally {
                    source.recycle()
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                AppErrorLog.record("饮食贴纸", "贴纸生成失败：${e.message}", e)
            }
        }

    /**
     * 一图多道菜：每道菜生成各自指代的贴纸，不再共用整图。
     *
     * 1. 每道菜都有可用 bbox（不高度重叠）→ 按区域外扩裁切后逐道抠图；
     * 2. 没有 bbox → 整图主体分割（ML Kit / 离线掩码）后按连通域分件，
     *    连通域按面积/位置分配给各道菜（见 [assignComponentsToDishes]）；
     * 3. 连通域不够分（菜都连成一片）→ 有 bbox 的先按框裁、其余回退整图
     *    共用一张（shared=true，文件名带 _shared_），并记可导出日志说明原因。
     *
     * 返回 key → 贴纸结果；共用回退时多道菜指向同一个 [Result] 文件。
     */
    suspend fun generatePerDish(
        context: Context,
        imagePath: String,
        dishes: List<DishInput>,
        outputDir: File? = null
    ): kotlin.Result<Map<Long, Result>> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(dishes.isNotEmpty()) { "分件贴纸至少要一道菜" }
                val source = decodeUpright(imagePath, INPUT_MAX_EDGE)
                    ?: throw IllegalStateException("原图打不开，无法生成贴纸")
                try {
                    generatePerDishFromSource(context, source, dishes, outputDir)
                } finally {
                    source.recycle()
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                AppErrorLog.record(
                    "饮食贴纸",
                    "多道菜分件贴纸生成失败 dishes=${dishes.size}：${e.message}",
                    e
                )
            }
        }

    private suspend fun generatePerDishFromSource(
        context: Context,
        source: Bitmap,
        dishes: List<DishInput>,
        outputDir: File?
    ): Map<Long, Result> {
        if (dishes.size == 1) {
            val region = dishes[0].region
            val result = if (region != null) {
                generateFromRegion(context, source, region, outputDir)
            } else {
                generateFromSource(context, source, outputDir, marker = "")
            }
            return mapOf(dishes[0].key to result)
        }

        // 1) bbox 齐全且不重叠：逐道裁切抠图
        if (NormalizedRegion.usableForSplit(dishes.map { it.region })) {
            AppErrorLog.record(
                "饮食贴纸",
                "一图 ${dishes.size} 道菜按识别 bbox 分件裁切抠图",
                null
            )
            return dishes.associate { dish ->
                dish.key to generateFromRegion(context, source, dish.region!!, outputDir)
            }
        }

        // 2) 无 bbox（或 bbox 不可用）：主体分割 + 连通域分件
        val foreground = foregroundAlpha(context, source)
        if (foreground != null) {
            try {
                val labeling = connectedComponents(
                    foreground.alpha, foreground.base.width, foreground.base.height
                )
                val assignment = assignComponentsToDishes(
                    labeling, dishes.map { it.grams }
                )
                if (assignment != null) {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "一图 ${dishes.size} 道菜无可用 bbox，按主体连通域分件" +
                            "（连通域 ${labeling.components.size} 个，kind=${foreground.kind}）",
                        null
                    )
                    val results = LinkedHashMap<Long, Result>()
                    dishes.forEachIndexed { index, dish ->
                        val sticker = buildMaskedSticker(
                            foreground.base, foreground.alpha, labeling, assignment[index]
                        )
                        results[dish.key] = if (sticker != null) {
                            Result(
                                savePng(context, sticker, outputDir, foreground.kind, "part_"),
                                foreground.kind, split = true
                            )
                        } else {
                            // 分件掩码裁不出内容（极端情况）：该道回退整图共用
                            AppErrorLog.record(
                                "饮食贴纸",
                                "连通域分件后第 ${index + 1} 道菜掩码为空，回退整图",
                                null
                            )
                            generateFromSource(context, source, outputDir, marker = "shared_")
                        }
                    }
                    return results
                }
                AppErrorLog.record(
                    "饮食贴纸",
                    "一图 ${dishes.size} 道菜连通域分不开" +
                        "（有效连通域不足，主体多半连成一片），回退整图共用贴纸",
                    null
                )
            } finally {
                if (foreground.recycleBase) foreground.base.recycle()
            }
        } else {
            AppErrorLog.record(
                "饮食贴纸",
                "一图 ${dishes.size} 道菜主体分割无前景，无法连通域分件，回退整图共用贴纸",
                null
            )
        }

        // 3) 分不开：有 bbox 的按框裁（至少这几道指代正确），其余整图共用
        val shared = generateFromSource(context, source, outputDir, marker = "shared_")
        return dishes.associate { dish ->
            val region = dish.region
            dish.key to if (region != null) {
                generateFromRegion(context, source, region, outputDir)
            } else {
                shared
            }
        }
    }

    /**
     * 按 bbox 外扩裁切后抠图；抠不出主体时用区域圆角图（仍只指代这道菜）。
     *
     * 2026-12-27 牛肉炊饭贴纸被竖切一半：模型 bbox 只框住半道菜，
     * 旧逻辑外扩 6% 后直接裁，抠图前景贴住裁切右缘、切口笔直。
     * 现在抠完先查前景贴边（[foregroundEdgeTouch]）：贴边说明框把菜切了，
     * 朝贴边侧外扩 40% 重裁重抠，最多 3 轮，直到前景不贴边或扩到原图边界。
     * bbox 本身每次识别都可能不一样，靠贴边自检兜底，不靠模型框准。
     */
    private suspend fun generateFromRegion(
        context: Context,
        source: Bitmap,
        region: NormalizedRegion,
        outputDir: File?
    ): Result {
        var current = region.padded(0.12f)
        var attempt = 0
        while (true) {
            val left = (current.left * source.width).toInt()
                .coerceIn(0, source.width - 1)
            val top = (current.top * source.height).toInt()
                .coerceIn(0, source.height - 1)
            val right = (current.right * source.width).toInt()
                .coerceIn(left + 1, source.width)
            val bottom = (current.bottom * source.height).toInt()
                .coerceIn(top + 1, source.height)
            val crop = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
            val built = try {
                buildStickerBitmap(context, crop, regionCropFallback = true)
            } finally {
                if (crop !== source) crop.recycle()
            }
            val expanded = current.expandedForEdgeTouch(built.edgeTouch)
            if (!built.edgeTouch.any || expanded == current || attempt >= 3) {
                if (built.edgeTouch.any) {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "bbox 扩框 $attempt 轮后前景仍贴${built.edgeTouch}边" +
                            "（已到原图边界或达上限），接受现状",
                        null
                    )
                }
                return Result(
                    savePng(context, built.bitmap, outputDir, built.kind, "part_"),
                    built.kind, split = true
                )
            }
            AppErrorLog.record(
                "饮食贴纸",
                "bbox 前景贴${built.edgeTouch}边，疑似框切掉菜的一部分，" +
                    "朝贴边侧扩框重抠（第 ${attempt + 1} 轮）",
                null
            )
            built.bitmap.recycle()
            current = expanded
            attempt++
        }
    }

    /** 主体前景 alpha（ML Kit 优先，离线掩码兜底）；判不出返回 null。 */
    private class ForegroundAlpha(
        val base: Bitmap,
        val alpha: IntArray,
        val kind: Kind,
        val recycleBase: Boolean
    )

    /** ML Kit 前景 alpha；模型未就绪且 [installIfMissing]=false 时快速返回 null。 */
    private suspend fun mlKitAlpha(
        context: Context,
        source: Bitmap,
        installIfMissing: Boolean
    ): IntArray? {
        val mlForeground = segmentForeground(context, source, installIfMissing)
            ?: return null
        try {
            // ML 前景与原图同尺寸（InputImage.fromBitmap 不缩放），
            // 尺寸对不上时不敢拿 alpha 套原图，转下一级。
            if (mlForeground.width != source.width ||
                mlForeground.height != source.height
            ) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "ML Kit 前景尺寸 ${mlForeground.width}x${mlForeground.height} " +
                        "与原图 ${source.width}x${source.height} 不一致，转下一级",
                    null
                )
                return null
            }
            val pixels = IntArray(mlForeground.width * mlForeground.height)
            mlForeground.getPixels(
                pixels, 0, mlForeground.width, 0, 0,
                mlForeground.width, mlForeground.height
            )
            return IntArray(pixels.size) { Color.alpha(pixels[it]) }
        } finally {
            if (mlForeground !== source) mlForeground.recycle()
        }
    }

    private suspend fun foregroundAlpha(context: Context, source: Bitmap): ForegroundAlpha? {
        // ML Kit 模型已就绪时优先（效果最好）；未就绪先 U2Netp，
        // 不让每张图都等 GMS 下载。U2 先填洞+清碎片再过语义门控：
        // 浅色食物常被判背景只剩碗沿，掏空掩码不能拿去连通域分件。
        mlKitAlpha(context, source, installIfMissing = false)?.let { alpha ->
            return ForegroundAlpha(source, alpha, Kind.ML_KIT, recycleBase = false)
        }
        val u2Raw = U2NetpSegmenter.foregroundAlpha(context, source)
        if (u2Raw != null) {
            val u2Alpha = cleanCutoutAlpha(
                repairCutoutAlpha(u2Raw, source.width, source.height),
                source.width, source.height, keepShareOfLargest = 0.08f
            )
            val reject = u2QualityRejectReason(u2Alpha, source.width, source.height)
            if (reject == null) {
                return ForegroundAlpha(source, u2Alpha, Kind.U2NETP, recycleBase = false)
            }
            AppErrorLog.record(
                "饮食贴纸", "U2Netp 前景未过质量门控：$reject，分件转下一级", null
            )
        }
        mlKitAlpha(context, source, installIfMissing = true)?.let { alpha ->
            return ForegroundAlpha(source, alpha, Kind.ML_KIT, recycleBase = false)
        }
        val scaled = scaleToMaxEdge(source, OUTPUT_MAX_EDGE)
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        val mask = offlineForegroundMask(pixels, scaled.width, scaled.height)
        if (mask.rejectReason != null) {
            AppErrorLog.record(
                "饮食贴纸", "离线抠图判不出主体：${mask.rejectReason}", null
            )
            if (scaled !== source) scaled.recycle()
            return null
        }
        return ForegroundAlpha(
            scaled,
            repairCutoutAlpha(mask.alpha, scaled.width, scaled.height),
            Kind.OFFLINE_CUTOUT,
            recycleBase = scaled !== source
        )
    }

    /** 只保留分到这道菜的连通域像素，裁边加白描边成贴纸。 */
    private fun buildMaskedSticker(
        base: Bitmap,
        alpha: IntArray,
        labeling: ComponentLabeling,
        componentIds: Set<Int>
    ): Bitmap? {
        val width = base.width
        val height = base.height
        val pixels = IntArray(width * height)
        base.getPixels(pixels, 0, width, 0, 0, width, height)
        val outPixels = IntArray(width * height)
        for (i in pixels.indices) {
            if (labeling.label[i] in componentIds) {
                outPixels[i] = (alpha[i] shl 24) or (pixels[i] and 0x00FFFFFF)
            }
        }
        val foreground = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        foreground.setPixels(outPixels, 0, width, 0, 0, width, height)
        try {
            return buildCutoutSticker(foreground)
        } finally {
            foreground.recycle()
        }
    }

    /**
     * 一张图（整图或 bbox 裁切图）→ 一张贴纸：ML Kit → 离线抠图 → 降级图。
     * [marker] 进文件名："" 整图、"part_" 分件、"shared_" 多道菜共用回退。
     */
    private suspend fun generateFromSource(
        context: Context,
        source: Bitmap,
        outputDir: File?,
        marker: String,
        regionCropFallback: Boolean = false
    ): Result {
        val built = buildStickerBitmap(context, source, regionCropFallback)
        return Result(
            savePng(context, built.bitmap, outputDir, built.kind, marker),
            built.kind, shared = marker == "shared_", split = marker == "part_"
        )
    }

    /** 未落盘的贴纸位图 + 前景贴边信息（bbox 裁切靠它判断框有没有切菜）。 */
    private class BuiltSticker(
        val bitmap: Bitmap,
        val kind: Kind,
        val edgeTouch: EdgeTouch
    )

    private suspend fun buildStickerBitmap(
        context: Context,
        source: Bitmap,
        regionCropFallback: Boolean
    ): BuiltSticker {
        // ML Kit 已就绪优先；未就绪先 U2Netp，U2 判不出再等 ML 下载。
        buildMlKitCutout(context, source, installIfMissing = false)?.let { return it }
        buildU2NetpCutout(context, source)?.let { return it }
        buildMlKitCutout(context, source, installIfMissing = true)?.let { return it }
        val offline = buildOfflineCutout(source)
        if (offline != null) return offline
        AppErrorLog.record(
            "饮食贴纸",
            "U2Netp/ML Kit 与离线抠图都判不出主体，本次降级" +
                if (regionCropFallback) {
                    "区域拍立得卡（只含这道菜的 bbox 区域）"
                } else {
                    "拍立得卡（文件名带 sticker_sq_ 标记，日后可重抠）"
                },
            null
        )
        val fallback = if (regionCropFallback) {
            buildFallbackCrop(source)
        } else {
            buildFallbackSquare(source)
        }
        // 降级图本身就是整块区域，四边必然贴边，不拿它触发扩框
        //（扩到整图就失去分件指代）；方图标记会让调用方日后重抠。
        return BuiltSticker(fallback, Kind.FALLBACK_SQUARE, EdgeTouch())
    }

    private suspend fun buildMlKitCutout(
        context: Context,
        source: Bitmap,
        installIfMissing: Boolean
    ): BuiltSticker? {
        val foreground = segmentForeground(context, source, installIfMissing)
            ?: return null
        try {
            val pixels = IntArray(foreground.width * foreground.height)
            foreground.getPixels(
                pixels, 0, foreground.width, 0, 0,
                foreground.width, foreground.height
            )
            val alpha = IntArray(pixels.size) { Color.alpha(pixels[it]) }
            val touch = foregroundEdgeTouch(alpha, foreground.width, foreground.height)
            // 整图抠图本身切掉半道菜时切口笔直但不在图缘（贴边的是
            // bbox 切菜，靠扩框修）；不在图缘的直边切口不落卡，转下一级。
            val cutSide = straightCutSide(alpha, foreground.width, foreground.height)
            if (cutSide != null && !touch.any) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "ML Kit 前景带直边切口（$cutSide），疑似只抠到半道菜，转下一级",
                    null
                )
                return null
            }
            val sticker = buildCutoutSticker(foreground) ?: return null
            return BuiltSticker(sticker, Kind.ML_KIT, touch)
        } finally {
            if (foreground !== source) foreground.recycle()
        }
    }

    /**
     * 抠图质量门控（2026-12-27 无 GMS 碎渣贴纸）：前景占比 7% 的零星
     * 青菜/肉渣曾被描白边落卡。三条硬门任一不过即放弃抠图、降级
     * 拍立得完整图——干净完整优先于硬抠：
     * 前景占比 ≥25%、最大连通域占总前景 ≥70%、包围盒填充率 ≥38%、
     * 中心 40%×40% 区域前景覆盖 ≥35%。返回拒绝原因，null=通过。
     */
    internal fun cutoutQualityRejectReason(
        foreground: BooleanArray,
        width: Int,
        height: Int,
        minFgRatio: Float = 0.25f,
        minLargestShare: Float = 0.70f,
        minExtent: Float = 0.38f,
        minCenterRatio: Float = 0.35f
    ): String? {
        val total = width * height
        if (width <= 0 || height <= 0 || foreground.size < total) return "掩码尺寸异常"
        var fgCount = 0
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (i in 0 until total) {
            if (!foreground[i]) continue
            fgCount++
            val x = i % width
            val y = i / width
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        val fgRatio = fgCount.toFloat() / total
        if (fgRatio < minFgRatio) return "前景占比过低 ${percent(fgRatio)}（<${percent(minFgRatio)}，疑似碎渣）"
        if (fgRatio > 0.92f) return "前景占比过高 ${percent(fgRatio)}（背景没去掉）"
        // 最大连通域占比
        val seen = BooleanArray(total)
        val stack = IntArray(total)
        var largest = 0
        for (start in 0 until total) {
            if (!foreground[start] || seen[start]) continue
            var size = 0
            var sp = 0
            seen[start] = true
            stack[sp++] = start
            while (sp > 0) {
                val index = stack[--sp]
                size++
                val x = index % width
                val y = index / width
                fun visit(n: Int) {
                    if (foreground[n] && !seen[n]) { seen[n] = true; stack[sp++] = n }
                }
                if (x > 0) visit(index - 1)
                if (x < width - 1) visit(index + 1)
                if (y > 0) visit(index - width)
                if (y < height - 1) visit(index + width)
            }
            if (size > largest) largest = size
        }
        val largestShare = largest.toFloat() / fgCount
        if (largestShare < minLargestShare) {
            return "最大连通域占比过低 ${percent(largestShare)}" +
                "（<${percent(minLargestShare)}，前景碎片化）"
        }
        // 包围盒填充率：蒸饺那类掏空掩码只剩蒸笼边框，前景占比和
        // 连通域都能过关，但主体包围盒里大半是空洞。完整碗盘填充率
        // 约 65% 以上；<38% 说明主体被掏空或只剩边框，降级完整图。
        val bboxArea = (maxX - minX + 1).toFloat() * (maxY - minY + 1)
        val extent = if (bboxArea > 0f) fgCount / bboxArea else 0f
        if (extent < minExtent) {
            return "主体包围盒填充过低 ${percent(extent)}" +
                "（<${percent(minExtent)}，疑似主体被掏空只剩边框）"
        }
        val cx0 = width * 3 / 10
        val cx1 = width * 7 / 10
        val cy0 = height * 3 / 10
        val cy1 = height * 7 / 10
        var centerFg = 0
        for (y in cy0 until cy1) for (x in cx0 until cx1) {
            if (foreground[y * width + x]) centerFg++
        }
        val centerArea = (cx1 - cx0) * (cy1 - cy0)
        val centerRatio = if (centerArea > 0) centerFg.toFloat() / centerArea else 0f
        if (centerRatio < minCenterRatio) {
            return "中心区域前景覆盖过低 ${percent(centerRatio)}" +
                "（<${percent(minCenterRatio)}，主体不在中心或只剩碎渣）"
        }
        return null
    }

    internal fun cutoutQualityRejectReason(
        alpha: IntArray,
        width: Int,
        height: Int,
        minFgRatio: Float = 0.25f,
        minLargestShare: Float = 0.70f,
        minExtent: Float = 0.38f,
        minCenterRatio: Float = 0.35f
    ): String? = cutoutQualityRejectReason(
        BooleanArray(width * height) { alpha.getOrElse(it) { 0 } > 128 },
        width, height, minFgRatio, minLargestShare, minExtent, minCenterRatio
    )

    /**
     * U2Netp 语义模型专用门控：它判的是显著主体，不像洪泛离线靠颜色
     * 猜背景，包装食品/小碗在画面里占比小（真机爆鸭腿包装约两成）
     * 不该被洪泛的 25% 下限一刀切成拍立得。碎渣仍由清碎片 +
     * 最大连通域 + 包围盒填充拦；洪泛离线保持原严格门控不变。
     */
    internal fun u2QualityRejectReason(
        alpha: IntArray,
        width: Int,
        height: Int
    ): String? = cutoutQualityRejectReason(
        alpha, width, height,
        minFgRatio = 0.10f,
        minLargestShare = 0.60f,
        minExtent = 0.30f,
        minCenterRatio = 0.20f
    )

    /**
     * 清掉 U2Netp 掩码里的分离碎片（桌面杂物、文字、阴影被判前景的
     * 小块）：只保留面积 ≥ 最大连通域 [keepShareOfLargest] 的连通域，
     * 其余像素 alpha 清零；保留域外扩 2px 内的柔和边缘 alpha 不动，
     * 远处低 alpha 雾气一并清掉，免得描边包围盒被噪声撑大。
     * 此前碎片会把最大连通域占比拉到门控线下，整张好图被降级拍立得。
     */
    internal fun cleanCutoutAlpha(
        alpha: IntArray,
        width: Int,
        height: Int,
        keepShareOfLargest: Float
    ): IntArray {
        val total = width * height
        if (width <= 0 || height <= 0 || alpha.size < total) return alpha
        val foreground = BooleanArray(total) { alpha[it] > 128 }
        val label = IntArray(total) { -1 }
        val sizes = mutableListOf<Int>()
        val stack = IntArray(total)
        for (start in 0 until total) {
            if (!foreground[start] || label[start] >= 0) continue
            val id = sizes.size
            var size = 0
            var sp = 0
            label[start] = id
            stack[sp++] = start
            while (sp > 0) {
                val index = stack[--sp]
                size++
                val x = index % width
                val y = index / width
                fun visit(n: Int) {
                    if (foreground[n] && label[n] < 0) {
                        label[n] = id
                        stack[sp++] = n
                    }
                }
                if (x > 0) visit(index - 1)
                if (x < width - 1) visit(index + 1)
                if (y > 0) visit(index - width)
                if (y < height - 1) visit(index + width)
            }
            sizes.add(size)
        }
        if (sizes.isEmpty()) return alpha
        val largest = sizes.max()
        val keep = BooleanArray(total) {
            label[it] >= 0 && sizes[label[it]] >= largest * keepShareOfLargest
        }
        val nearKeep = dilateMask(keep, width, height, 2)
        return IntArray(total) { if (nearKeep[it]) alpha[it] else 0 }
    }


    /**
     * 填洞修复（2026-12-27 无 GMS 蒸饺贴纸被掏空）：U2Netp/洪泛离线
     * 抠图会把浅色食物（蒸饺、米饭、汤面、白盘）判成背景，只剩
     * 蒸笼/碗沿边框描白边，看着像残骸。修法分两步：
     * 1. 对二值掩码做闭运算（膨胀→腐蚀，半径约短边 1/64），虚拟
     *    封住边框上的小缺口——只用它判断「洞是否被主体包围」，
     *    不拿闭运算结果当最终轮廓，外轮廓和凹口保持原样，
     *    不会把桌布补丁糊进贴纸；
     * 2. 闭运算后仍与图边不连通的背景区就是主体内部的洞，
     *    填回前景（原图像素本就在，蒸饺就回来了）。
     * 填完再过 [cutoutQualityRejectReason]：缺口太大封不住的掏空
     * 掩码会被包围盒填充率门控拦下，降级拍立得完整图。
     */
    internal fun repairCutoutAlpha(alpha: IntArray, width: Int, height: Int): IntArray {
        val total = width * height
        if (width <= 0 || height <= 0 || alpha.size < total) return alpha
        val foreground = BooleanArray(total) { alpha[it] > 128 }
        if (foreground.none { it }) return alpha
        val radius = (min(width, height) / 64).coerceIn(3, 12)
        val closed = erodeMask(dilateMask(foreground, width, height, radius), width, height, radius)
        // 从图边洪泛标记外部背景；没被标记到的背景就是内部洞
        val outside = BooleanArray(total)
        val stack = IntArray(total)
        var sp = 0
        fun seed(index: Int) {
            if (!closed[index] && !outside[index]) {
                outside[index] = true
                stack[sp++] = index
            }
        }
        for (x in 0 until width) {
            seed(x)
            seed((height - 1) * width + x)
        }
        for (y in 0 until height) {
            seed(y * width)
            seed(y * width + width - 1)
        }
        while (sp > 0) {
            val index = stack[--sp]
            val x = index % width
            val y = index / width
            if (x > 0) seed(index - 1)
            if (x < width - 1) seed(index + 1)
            if (y > 0) seed(index - width)
            if (y < height - 1) seed(index + width)
        }
        val out = alpha.copyOf()
        var filled = 0
        for (i in 0 until total) {
            if (!foreground[i] && !outside[i]) {
                out[i] = 255
                filled++
            }
        }
        if (filled > 0) {
            AppErrorLog.record(
                "饮食贴纸",
                "抠图填洞修复：内部空洞 ${percent(filled.toFloat() / total)} 已填回前景",
                null
            )
        }
        return out
    }

    /** 膨胀：半径内有前景即前景（积分图 O(n)，不随半径变慢）。 */
    private fun dilateMask(
        mask: BooleanArray, width: Int, height: Int, radius: Int
    ): BooleanArray {
        val integral = integralImage(mask, width, height)
        return BooleanArray(width * height) { i ->
            windowSum(integral, width, height, i % width, i / width, radius) > 0
        }
    }

    /** 腐蚀：半径内全是前景才保留前景（图外按前景算，不啃贴边主体）。 */
    private fun erodeMask(
        mask: BooleanArray, width: Int, height: Int, radius: Int
    ): BooleanArray {
        val integral = integralImage(mask, width, height)
        return BooleanArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val x0 = max(0, x - radius)
            val x1 = min(width - 1, x + radius)
            val y0 = max(0, y - radius)
            val y1 = min(height - 1, y + radius)
            windowSum(integral, width, height, x, y, radius) ==
                (x1 - x0 + 1) * (y1 - y0 + 1)
        }
    }

    private fun integralImage(mask: BooleanArray, width: Int, height: Int): IntArray {
        val integral = IntArray((width + 1) * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0
            for (x in 0 until width) {
                if (mask[y * width + x]) rowSum++
                integral[(y + 1) * (width + 1) + x + 1] =
                    integral[y * (width + 1) + x + 1] + rowSum
            }
        }
        return integral
    }

    private fun windowSum(
        integral: IntArray, width: Int, height: Int, x: Int, y: Int, radius: Int
    ): Int {
        val x0 = max(0, x - radius)
        val x1 = min(width - 1, x + radius)
        val y0 = max(0, y - radius)
        val y1 = min(height - 1, y + radius)
        val stride = width + 1
        return integral[(y1 + 1) * stride + x1 + 1] -
            integral[y0 * stride + x1 + 1] -
            integral[(y1 + 1) * stride + x0] +
            integral[y0 * stride + x0]
    }

    /**
     * 已落库贴纸是否稀疏碎渣/被掏空（旧版低门槛离线抠图产物）：
     * 贴纸已裁到主体包围盒，完整碗盘不透明覆盖率约 65% 以上；
     * <42% 说明只剩零星碎片，或浅色食物被判背景、只剩蒸笼/碗沿
     * 边框（2026-12-27 蒸饺）。详情打开时据此重抠，新链路先填洞
     * 修复、再过包围盒填充率门控，要么完整主体要么拍立得。
     * 降级方图本身全不透明，不误判。
     */
    fun isSparseStickerFile(path: String?): Boolean {
        if (path.isNullOrBlank() || isFallbackSquareFile(path)) return false
        val bitmap = BitmapFactory.decodeFile(path) ?: return false
        try {
            var opaque = 0
            var total = 0
            var y = 0
            while (y < bitmap.height) {
                var x = 0
                while (x < bitmap.width) {
                    if (Color.alpha(bitmap.getPixel(x, y)) > 128) opaque++
                    total++
                    x += 2
                }
                y += 2
            }
            return total > 0 && opaque.toFloat() / total < 0.42f
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * 判断一个已落库的贴纸文件是不是降级方图（可重抠）。
     * 新文件看文件名标记；旧版文件无标记，靠「恰好 512×512 且不透明
     * 覆盖率 ≥90%」识别（真抠图加白描边后长边是 528 或不规则尺寸，
     * 恰好 512 方且几乎全不透明的只可能是旧方图）。
     */
    fun isFallbackSquareFile(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val name = File(path).name
        if (name.startsWith("sticker_sq_")) return true
        if (name.startsWith("sticker_ml_") || name.startsWith("sticker_off_") ||
            name.startsWith("sticker_u2_")
        ) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth != OUTPUT_MAX_EDGE || bounds.outHeight != OUTPUT_MAX_EDGE) {
            return false
        }
        val bitmap = BitmapFactory.decodeFile(path) ?: return false
        try {
            var opaque = 0
            var total = 0
            var y = 0
            while (y < bitmap.height) {
                var x = 0
                while (x < bitmap.width) {
                    if (Color.alpha(bitmap.getPixel(x, y)) > 16) opaque++
                    total++
                    x += 2
                }
                y += 2
            }
            return total > 0 && opaque.toFloat() / total >= 0.90f
        } finally {
            bitmap.recycle()
        }
    }

    /** 多道菜分不开回退整图共用的贴纸（文件名 _shared_ 标记），不再反复重抠。 */
    fun isSharedFallbackFile(path: String?): Boolean =
        !path.isNullOrBlank() && File(path).name.contains("_shared_")

    /** 按 bbox/连通域分件得到的单道菜贴纸（文件名 _part_ 标记）。 */
    fun isSplitFile(path: String?): Boolean =
        !path.isNullOrBlank() && File(path).name.contains("_part_")

    /**
     * 已落库贴纸是否带单侧直边切口（旧版 bbox 切掉半道菜的存量贴纸，
     * 如 2026-12-27 牛肉炊饭右半被竖切）。详情打开时据此触发重抠，
     * 新生成走扩框自检不会再产出这种贴纸。判定见 [straightCutSide]。
     */
    fun isEdgeCutStickerFile(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val bitmap = BitmapFactory.decodeFile(path) ?: return false
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(
                pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height
            )
            val alpha = IntArray(pixels.size) { Color.alpha(pixels[it]) }
            return straightCutSide(alpha, bitmap.width, bitmap.height) != null
        } finally {
            bitmap.recycle()
        }
    }

    private fun createSegmenter(): SubjectSegmenter? {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        return try {
            SubjectSegmentation.getClient(options)
        } catch (e: Exception) {
            AppErrorLog.record(
                "饮食贴纸",
                "ML Kit 抠图客户端创建失败，转离线抠图：" +
                    "code=${(e as? MlKitException)?.errorCode} ${e.message}",
                e
            )
            null
        }
    }

    /**
     * ML Kit 前景分割。任何失败（无 GMS、模型下不下来、服务异常、超时、
     * 前景全透明）都返回 null 转离线抠图，并把原因记进可导出日志。
     */
    private suspend fun segmentForeground(
        context: Context,
        source: Bitmap,
        installIfMissing: Boolean = true
    ): Bitmap? {
        // 先用一个探活客户端查/装模型，装完关掉它、换全新客户端再分割：
        // 模型不在时创建的客户端内部可能绑着未就绪的动态模块，
        // 下载完成后复用旧客户端 process 仍可能失败。
        val probe = createSegmenter() ?: return null
        val ready = try {
            ensureModuleInstalled(context, probe, installIfMissing)
        } finally {
            runCatching { probe.close() }
        }
        if (!ready) return null

        for (attempt in 0..1) {
            val segmenter = createSegmenter() ?: return null
            try {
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
                        "ML Kit 抠图超时 ${SEGMENT_TIMEOUT_MS}ms（attempt=$attempt），转离线抠图",
                        null
                    )
                    return null
                }
                val foreground = result.foregroundBitmap
                if (foreground == null || alphaBounds(foreground) == null) {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "ML Kit 没分出前景（foregroundBitmap=" +
                            "${if (foreground == null) "null" else "全透明"}），转离线抠图",
                        null
                    )
                    foreground?.recycle()
                    return null
                }
                return foreground
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val code = (e as? MlKitException)?.errorCode
                AppErrorLog.record(
                    "饮食贴纸",
                    "ML Kit 抠图失败 attempt=$attempt code=$code ${e.message}" +
                        if (attempt == 0) "，1.5 秒后用新客户端重试一次" else "，转离线抠图",
                    e
                )
                if (attempt == 1) return null
                delay(1_500L)
            } finally {
                runCatching { segmenter.close() }
            }
        }
        return null
    }

    /**
     * 确认分割模型已在本机：不在就经 ModuleInstallClient 显式请求下载，
     * 等 InstallStatusListener 报 STATE_COMPLETED（installModules 的 Task
     * 成功只代表请求被受理，不代表装完）。每步状态/错误码都进日志。
     * 下载失败/超时记冷却，冷却期内直接返回 false 走离线抠图，
     * 不让每张新图都等满下载超时。
     */
    private suspend fun ensureModuleInstalled(
        context: Context,
        segmenter: SubjectSegmenter,
        installIfMissing: Boolean = true
    ): Boolean {
        // 先读冷却再探活：冷却期内直接转下一级。此前 areModulesAvailable
        // 在冷却判断之前，无 GMS 机型每张图都先抛 SERVICE_INVALID 堆栈刷屏。
        // 例外：无 GMS 冷却每进程探活一次，用户重新开启谷歌服务后
        // 模型其实已可用，旧 24 小时冷却不该继续挡 ML Kit。
        val cooldownLeft = installCooldownRemainingMs(context)
        val cooldownCode = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(PREF_INSTALL_FAIL_CODE, -1)
        }.getOrDefault(-1)
        val probeThroughCooldown = cooldownLeft > 0 &&
            cooldownCode == STATUS_SERVICE_INVALID &&
            noGmsCooldownProbed.compareAndSet(false, true)
        if (cooldownLeft > 0 && !probeThroughCooldown) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            AppErrorLog.record(
                "饮食贴纸",
                "ML Kit 模型未就绪且下载冷却中（上次 state=" +
                    "${prefs.getInt(PREF_INSTALL_FAIL_STATE, -1)} errorCode=" +
                    "${prefs.getInt(PREF_INSTALL_FAIL_CODE, -1)}，冷却还剩 " +
                    "${cooldownLeft / 1000} 秒），本次直接转下一级",
                null
            )
            return false
        }
        val client = try {
            ModuleInstall.getClient(context)
        } catch (e: Exception) {
            val statusCode = (e as? ApiException)?.statusCode ?: -1
            AppErrorLog.record(
                "饮食贴纸",
                "GMS 模块服务不可用，转离线抠图：statusCode=$statusCode ${e.message}",
                if (statusCode == STATUS_SERVICE_INVALID) null else e
            )
            if (!probeThroughCooldown) {
                recordInstallFailure(context, state = -1, errorCode = statusCode)
            }
            return false
        }

        // areModulesAvailable 失败（GMS 异常/超时）不等于模型装不了：
        // 记日志后继续走 installModules，由它的结果定性。
        var available: Boolean? = null
        try {
            available = withTimeoutOrNull(MODULE_CHECK_TIMEOUT_MS) {
                client.areModulesAvailable(segmenter).awaitTask()
            }?.areModulesAvailable()
            if (available == null) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "areModulesAvailable 超时 ${MODULE_CHECK_TIMEOUT_MS}ms，继续显式请求下载",
                    null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val statusCode = (e as? ApiException)?.statusCode ?: -1
            if (statusCode == STATUS_SERVICE_INVALID) {
                // 无 GMS 设备级不可用：记长冷却、单行日志，不再请求下载。
                // 冷却期探活仍无 GMS 时不刷新冷却起点，免得每开一次
                // App 就把 24 小时重新起算。
                if (!probeThroughCooldown) {
                    recordInstallFailure(context, state = -2, errorCode = statusCode)
                }
                AppErrorLog.record(
                    "饮食贴纸",
                    "无 GMS（SERVICE_INVALID），24小时内跳过 ML Kit 直接离线抠图",
                    null
                )
                return false
            }
            AppErrorLog.record(
                "饮食贴纸",
                "areModulesAvailable 失败，继续显式请求下载：" +
                    "statusCode=$statusCode ${e.message}",
                e
            )
        }
        if (available == true) {
            clearInstallFailure(context)
            return true
        }
        if (!installIfMissing) {
            // GMS 已响应只是模型没下：旧无 GMS 冷却作废，否则随后
            // installIfMissing=true 回来时仍被冷却挡住、永远下不了。
            if (available == false) clearInstallFailure(context)
            // 快速探活模式：模型没就绪就先用 U2Netp，不等 GMS 下载，
            // 也不记失败冷却（U2 判不出时还会以 installIfMissing=true 回来）。
            AppErrorLog.record(
                "饮食贴纸", "ML Kit 模型未就绪，先用 U2Netp 离线抠图", null
            )
            return false
        }

        AppErrorLog.record(
            "饮食贴纸",
            "ML Kit 分割模型未下载，显式请求 GMS 下载（侧载渠道不自动下，" +
                "国内网络可能下不下来）",
            null
        )
        val lastState = AtomicInteger(InstallState.STATE_UNKNOWN)
        val lastErrorCode = AtomicInteger(0)
        val lastProgressPct = AtomicInteger(-1)
        val done = withTimeoutOrNull(MODULE_INSTALL_TIMEOUT_MS) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val listener = object : InstallStatusListener {
                    override fun onInstallStatusUpdated(
                        update: ModuleInstallStatusUpdate
                    ) {
                        val state = update.installState
                        val prevState = lastState.getAndSet(state)
                        lastErrorCode.set(update.errorCode)
                        val progress = update.progressInfo?.let { info ->
                            if (info.totalBytesToDownload > 0) {
                                (info.bytesDownloaded * 100 / info.totalBytesToDownload).toInt()
                            } else {
                                -1
                            }
                        } ?: -1
                        val prevPct = lastProgressPct.getAndSet(progress)
                        if (state != prevState ||
                            (progress >= 0 && progress / 25 != prevPct / 25)
                        ) {
                            AppErrorLog.record(
                                "饮食贴纸",
                                "ML Kit 模型下载状态 state=$state" +
                                    " errorCode=${update.errorCode} progress=$progress%",
                                null
                            )
                        }
                        when (state) {
                            InstallState.STATE_COMPLETED -> {
                                client.unregisterListener(this)
                                clearInstallFailure(context)
                                AppErrorLog.record(
                                    "饮食贴纸",
                                    "ML Kit 分割模型下载完成，开始抠图",
                                    null
                                )
                                if (cont.isActive) cont.resume(true)
                            }
                            InstallState.STATE_FAILED,
                            InstallState.STATE_CANCELED -> {
                                client.unregisterListener(this)
                                recordInstallFailure(context, state, update.errorCode)
                                AppErrorLog.record(
                                    "饮食贴纸",
                                    "ML Kit 模型下载失败 state=$state" +
                                        " errorCode=${update.errorCode}，转离线抠图",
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
                            clearInstallFailure(context)
                            AppErrorLog.record(
                                "饮食贴纸",
                                "installModules 回报模型已安装，开始抠图",
                                null
                            )
                            if (cont.isActive) cont.resume(true)
                        } else {
                            AppErrorLog.record(
                                "饮食贴纸",
                                "installModules 请求已受理，等 STATE_COMPLETED",
                                null
                            )
                        }
                    }
                    .addOnFailureListener { e ->
                        client.unregisterListener(listener)
                        val statusCode = (e as? ApiException)?.statusCode ?: -1
                        recordInstallFailure(context, state = -2, errorCode = statusCode)
                        AppErrorLog.record(
                            "饮食贴纸",
                            "ML Kit 模型下载请求失败 statusCode=$statusCode" +
                                " ${e.message}，转离线抠图",
                            if (statusCode == STATUS_SERVICE_INVALID) null else e
                        )
                        if (cont.isActive) cont.resume(false)
                    }
                // 不在协程取消/超时时 unregister：监听留着，下载在后台
                // 继续，迟到的 STATE_COMPLETED 会清冷却，下一张图就能
                // 走 ML Kit；终态时监听自己注销，不泄漏。
            }
        }
        if (done == null) {
            recordInstallFailure(context, lastState.get(), lastErrorCode.get())
            AppErrorLog.record(
                "饮食贴纸",
                "ML Kit 模型下载超时 ${MODULE_INSTALL_TIMEOUT_MS}ms 未完成" +
                    " lastState=${lastState.get()} errorCode=${lastErrorCode.get()}" +
                    " progress=${lastProgressPct.get()}%，本次转离线抠图" +
                    "（下载监听保留，后台下完会清冷却）",
                null
            )
            return false
        }
        return done
    }

    private fun recordInstallFailure(context: Context, state: Int, errorCode: Int) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putLong(PREF_INSTALL_FAIL_AT, System.currentTimeMillis())
                .putInt(PREF_INSTALL_FAIL_STATE, state)
                .putInt(PREF_INSTALL_FAIL_CODE, errorCode)
                .apply()
        }
    }

    private fun clearInstallFailure(context: Context) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .remove(PREF_INSTALL_FAIL_AT)
                .remove(PREF_INSTALL_FAIL_STATE)
                .remove(PREF_INSTALL_FAIL_CODE)
                .apply()
        }
    }

    private fun installCooldownRemainingMs(context: Context): Long {
        val failAt = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(PREF_INSTALL_FAIL_AT, 0L)
        }.getOrDefault(0L)
        if (failAt <= 0L) return 0L
        val code = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(PREF_INSTALL_FAIL_CODE, -1)
        }.getOrDefault(-1)
        val cooldown = if (code == STATUS_SERVICE_INVALID) {
            NO_GMS_COOLDOWN_MS
        } else {
            INSTALL_FAILURE_COOLDOWN_MS
        }
        return (failAt + cooldown - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    private suspend fun <T> Task<T>.awaitTask(): T =
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
            addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
            addOnCanceledListener { if (cont.isActive) cont.cancel() }
        }

    // ---------- 离线抠图（ML Kit 模型下不来时的本地兜底） ----------

    /**
     * 离线前景掩码结果：[alpha] 每像素 0..255，[rejectReason] 非空表示
     * 判不出可靠主体（调用方降级方图），原因进日志。
     */
    internal class OfflineMask(
        val alpha: IntArray,
        val foregroundRatio: Float,
        val rejectReason: String?
    )

    /**
     * 边框背景建模去背景：食物照片的背景（桌面/餐布）与边框连通，
     * 主体不与边框大面积相连。取边框主色簇作背景色板，从边框洪泛
     * 标记与色板接近且颜色渐变平缓的像素为背景，其余为前景。
     * 白主体白背景这类分不开的图会被校验拒绝，不硬抠。
     */
    internal fun offlineForegroundMask(
        pixels: IntArray,
        width: Int,
        height: Int
    ): OfflineMask {
        val total = width * height
        if (width < 16 || height < 16 || pixels.size < total) {
            return OfflineMask(IntArray(0), 0f, "图片太小 ${width}x$height")
        }
        // 边框主色簇：4bit/通道量化计数，取覆盖 70% 边框的主簇（最多 6 个）
        val binCount = HashMap<Int, Int>()
        val binSum = HashMap<Int, LongArray>()
        var borderCount = 0
        fun sampleBorder(pixel: Int) {
            val key = ((Color.red(pixel) shr 4) shl 8) or
                ((Color.green(pixel) shr 4) shl 4) or (Color.blue(pixel) shr 4)
            binCount[key] = (binCount[key] ?: 0) + 1
            val sum = binSum.getOrPut(key) { LongArray(3) }
            sum[0] += Color.red(pixel)
            sum[1] += Color.green(pixel)
            sum[2] += Color.blue(pixel)
            borderCount++
        }
        for (x in 0 until width) {
            sampleBorder(pixels[x])
            sampleBorder(pixels[(height - 1) * width + x])
        }
        for (y in 1 until height - 1) {
            sampleBorder(pixels[y * width])
            sampleBorder(pixels[y * width + width - 1])
        }
        val palette = ArrayList<Int>()
        var covered = 0
        for ((key, count) in binCount.entries.sortedByDescending { it.value }) {
            if (palette.size >= 6 || covered >= borderCount * 0.7) break
            val sum = binSum.getValue(key)
            palette += Color.rgb(
                (sum[0] / count).toInt(),
                (sum[1] / count).toInt(),
                (sum[2] / count).toInt()
            )
            covered += count
        }
        if (palette.isEmpty()) return OfflineMask(IntArray(0), 0f, "边框无背景色")

        // 每像素到背景色板的最近距离
        val distPalette = FloatArray(total)
        for (i in 0 until total) {
            var best = Double.MAX_VALUE
            for (bg in palette) {
                val d = colorDistance(pixels[i], bg)
                if (d < best) best = d
            }
            distPalette[i] = best.toFloat()
        }

        // 从边框洪泛：弱背景（离色板 ≤58）且与来路像素色差平缓（≤18），
        // 或强背景（离色板 ≤30）直接通过。双门槛防渐变阴影链式漏进主体：
        // 主体颜色离背景色板远，洪泛在主体边缘的过渡带就会停住。
        val background = BooleanArray(total)
        val stack = IntArray(total)
        var sp = 0
        fun seed(index: Int) {
            if (!background[index] && distPalette[index] <= 58f) {
                background[index] = true
                stack[sp++] = index
            }
        }
        for (x in 0 until width) {
            seed(x)
            seed((height - 1) * width + x)
        }
        for (y in 1 until height - 1) {
            seed(y * width)
            seed(y * width + width - 1)
        }
        while (sp > 0) {
            val index = stack[--sp]
            val x = index % width
            val y = index / width
            fun visit(neighbor: Int) {
                if (background[neighbor] || distPalette[neighbor] > 58f) return
                if (distPalette[neighbor] > 30f &&
                    colorDistance(pixels[neighbor], pixels[index]) > 18.0
                ) {
                    return
                }
                background[neighbor] = true
                stack[sp++] = neighbor
            }
            if (x > 0) visit(index - 1)
            if (x < width - 1) visit(index + 1)
            if (y > 0) visit(index - width)
            if (y < height - 1) visit(index + width)
        }

        // 前景连通域清理：去掉小噪点块（桌面纹理/反光），保留主体块
        val label = IntArray(total) { -1 }
        val componentSize = ArrayList<Int>()
        var largestComponent = -1
        var largestSize = 0
        for (start in 0 until total) {
            if (background[start] || label[start] >= 0) continue
            val id = componentSize.size
            var size = 0
            sp = 0
            label[start] = id
            stack[sp++] = start
            while (sp > 0) {
                val index = stack[--sp]
                size++
                val x = index % width
                val y = index / width
                fun visit(neighbor: Int) {
                    if (!background[neighbor] && label[neighbor] < 0) {
                        label[neighbor] = id
                        stack[sp++] = neighbor
                    }
                }
                if (x > 0) visit(index - 1)
                if (x < width - 1) visit(index + 1)
                if (y > 0) visit(index - width)
                if (y < height - 1) visit(index + width)
            }
            componentSize += size
            if (size > largestSize) {
                largestSize = size
                largestComponent = id
            }
        }
        val minKeep = max(150, total / 300)
        val foreground = BooleanArray(total)
        var fgCount = 0
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (i in 0 until total) {
            val id = label[i]
            if (id < 0) continue
            if (id != largestComponent && componentSize[id] < minKeep) continue
            foreground[i] = true
            fgCount++
            val x = i % width
            val y = i / width
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            if (y > bottom) bottom = y
        }
        // 填洞修复先于门控：洪泛经渐变链漏进主体内部时，内部会被
        // 判成背景只剩边框；封住漏口填回，再让门控判修得好不好。
        val repaired = repairCutoutAlpha(
            IntArray(total) { if (foreground[it]) 255 else 0 }, width, height
        )
        for (i in 0 until total) {
            if (repaired[i] > 128 && !foreground[i]) {
                foreground[i] = true
                fgCount++
                val x = i % width
                val y = i / width
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        val fgRatio = fgCount.toFloat() / total
        // 质量门控：占比/连通域/包围盒填充/中心覆盖任一不过降级拍立得，不出碎渣
        cutoutQualityRejectReason(foreground, width, height)?.let { reason ->
            return OfflineMask(IntArray(0), fgRatio, reason)
        }
        var borderFg = 0
        for (x in 0 until width) {
            if (foreground[x]) borderFg++
            if (foreground[(height - 1) * width + x]) borderFg++
        }
        for (y in 1 until height - 1) {
            if (foreground[y * width]) borderFg++
            if (foreground[y * width + width - 1]) borderFg++
        }
        val borderFgRatio = borderFg.toFloat() / borderCount
        if (borderFgRatio > 0.45f) {
            return OfflineMask(
                IntArray(0), fgRatio,
                "边框前景占比过高 ${percent(borderFgRatio)}（主体贴满边框或背景判错）"
            )
        }
        if (right - left + 1 < width / 12 || bottom - top + 1 < height / 12) {
            return OfflineMask(IntArray(0), fgRatio, "主体包围盒过小")
        }

        // 3×3 均值羽化边缘，避免锯齿硬边
        val alpha = IntArray(total)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0
                var count = 0
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= height) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx < 0 || nx >= width) continue
                        if (foreground[ny * width + nx]) sum += 255
                        count++
                    }
                }
                alpha[y * width + x] = if (count == 0) 0 else sum / count
            }
        }
        return OfflineMask(alpha, fgRatio, null)
    }

    private fun percent(ratio: Float): String = "${(ratio * 100).toInt()}%"

    /** 加权 RGB 色距（人眼对绿最敏感），量级约 0..255。 */
    private fun colorDistance(a: Int, b: Int): Double {
        val dr = (Color.red(a) - Color.red(b)).toDouble()
        val dg = (Color.green(a) - Color.green(b)).toDouble()
        val db = (Color.blue(a) - Color.blue(b)).toDouble()
        return sqrt(0.299 * dr * dr + 0.587 * dg * dg + 0.114 * db * db)
    }

    /** 离线抠图：缩到 512 → 背景掩码 → 透明前景 → 裁边加白描边。判不出返回 null。 */
    /**
     * U2Netp 抠图：模型已下载才跑；alpha 套原图像素成前景，
     * 直边切口（只抠到半道菜）与 ML Kit 同口径不落卡、转下一级。
     */
    private fun buildU2NetpCutout(context: Context, source: Bitmap): BuiltSticker? {
        val rawAlpha = U2NetpSegmenter.foregroundAlpha(context, source) ?: return null
        val width = source.width
        val height = source.height
        // 浅色食物被判背景时先填洞（蒸饺回蒸笼里），清分离碎片，
        // 再过 U2 语义门控
        val alpha = cleanCutoutAlpha(
            repairCutoutAlpha(rawAlpha, width, height),
            width, height, keepShareOfLargest = 0.20f
        )
        u2QualityRejectReason(alpha, width, height)?.let { reason ->
            AppErrorLog.record(
                "饮食贴纸", "U2Netp 前景未过质量门控：$reason，转下一级", null
            )
            return null
        }
        val touch = foregroundEdgeTouch(alpha, width, height)
        val cutSide = straightCutSide(alpha, width, height)
        if (cutSide != null && !touch.any) {
            AppErrorLog.record(
                "饮食贴纸",
                "U2Netp 前景带直边切口（$cutSide），疑似只抠到半道菜，转下一级",
                null
            )
            return null
        }
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val outPixels = IntArray(width * height) { i ->
            (alpha[i].coerceIn(0, 255) shl 24) or (pixels[i] and 0x00FFFFFF)
        }
        val foreground = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        foreground.setPixels(outPixels, 0, width, 0, 0, width, height)
        try {
            val sticker = buildCutoutSticker(foreground) ?: return null
            AppErrorLog.record("饮食贴纸", "U2Netp 离线抠图完成", null)
            return BuiltSticker(sticker, Kind.U2NETP, touch)
        } finally {
            foreground.recycle()
        }
    }

    private fun buildOfflineCutout(source: Bitmap): BuiltSticker? {
        val scaled = scaleToMaxEdge(source, OUTPUT_MAX_EDGE)
        try {
            val width = scaled.width
            val height = scaled.height
            val pixels = IntArray(width * height)
            scaled.getPixels(pixels, 0, width, 0, 0, width, height)
            val mask = offlineForegroundMask(pixels, width, height)
            if (mask.rejectReason != null) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "离线抠图判不出主体：${mask.rejectReason}",
                    null
                )
                return null
            }
            // 洪泛漏进主体内部（渐变链）时同样填洞，封不住的过不了
            // 包围盒填充率门控会在 offlineForegroundMask 里先被拦
            val repairedAlpha = repairCutoutAlpha(mask.alpha, width, height)
            val outPixels = IntArray(width * height)
            for (i in pixels.indices) {
                outPixels[i] = (repairedAlpha[i] shl 24) or (pixels[i] and 0x00FFFFFF)
            }
            val foreground = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            foreground.setPixels(outPixels, 0, width, 0, 0, width, height)
            try {
                val sticker = buildCutoutSticker(foreground)
                if (sticker != null) {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "离线抠图完成，前景占比 ${percent(mask.foregroundRatio)}",
                        null
                    )
                }
                val touch = foregroundEdgeTouch(repairedAlpha, width, height)
                val cutSide = straightCutSide(repairedAlpha, width, height)
                if (sticker != null && cutSide != null && !touch.any) {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "离线抠图前景带直边切口（$cutSide），疑似只抠到半道菜，降级整图",
                        null
                    )
                    sticker.recycle()
                    return null
                }
                return sticker?.let { BuiltSticker(it, Kind.OFFLINE_CUTOUT, touch) }
            } finally {
                foreground.recycle()
            }
        } finally {
            if (scaled !== source) scaled.recycle()
        }
    }

    /**
     * 前景图 → 裁透明边 → 缩长边 512 → 白描边。裁不出内容返回 null 走降级。
     * [bakeOutline] 默认 true 且不要按描边设置传值：烘焙细白是规范输入，
     * 5 档描边在渲染时统一变换（ui.components.StickerOutlineStyle），
     * 切换设置旧贴纸也生效；此参数只为将来若改无烘焙生成留口。
     */
    internal fun buildCutoutSticker(
        foreground: Bitmap,
        bakeOutline: Boolean = true
    ): Bitmap? {
        val bounds = alphaBounds(foreground) ?: return null
        val cropped = Bitmap.createBitmap(
            foreground, bounds.left, bounds.top, bounds.width(), bounds.height()
        )
        val scaled = scaleToMaxEdge(cropped, OUTPUT_MAX_EDGE)
        if (scaled !== cropped) cropped.recycle()
        if (!bakeOutline) return scaled
        val outlined = addWhiteOutline(scaled)
        if (outlined !== scaled) scaled.recycle()
        return outlined
    }

    /**
     * 最后降级（拍立得 C 版）：中心裁方照片嵌进等宽白边卡 + 轻投影，
     * 512×512 透明底。小票页对这种卡交替 ±2° 旋转（渲染层做，
     * 不烘焙进图，详情/日历保持正放、morph 不跳）。
     * [bakeOutline] 为 false 时不画白卡（将来无烘焙生成留口），
     * 只剩圆角照片。
     */
    internal fun buildFallbackSquare(source: Bitmap, bakeOutline: Boolean = true): Bitmap {
        val side = min(source.width, source.height)
        val left = (source.width - side) / 2
        val top = (source.height - side) / 2
        val square = Bitmap.createBitmap(source, left, top, side, side)
        val photoEdge = (OUTPUT_MAX_EDGE * 0.86f).toInt()
        val scaled = Bitmap.createScaledBitmap(square, photoEdge, photoEdge, true)
            .also { if (it !== square) square.recycle() }
        val out = Bitmap.createBitmap(
            OUTPUT_MAX_EDGE, OUTPUT_MAX_EDGE, Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(out)
        drawPolaroidCard(canvas, scaled, OUTPUT_MAX_EDGE, OUTPUT_MAX_EDGE, bakeOutline)
        if (scaled !== source) scaled.recycle()
        return out
    }

    /**
     * 拍立得卡绘制：透明留白里放白卡（圆角 + 轻投影），照片居中内嵌，
     * 四边等宽白边（C 版）。卡与画布边的留白给投影和旋转留呼吸空间。
     */
    private fun drawPolaroidCard(
        canvas: Canvas,
        photo: Bitmap,
        canvasWidth: Int,
        canvasHeight: Int,
        bakeOutline: Boolean
    ) {
        val margin = max(canvasWidth, canvasHeight) * 0.035f
        val card = RectF(
            margin, margin, canvasWidth - margin, canvasHeight - margin
        )
        val cardRadius = min(canvasWidth, canvasHeight) * 0.055f
        if (bakeOutline) {
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                setShadowLayer(
                    margin * 0.9f, 0f, margin * 0.45f, 0x33000000
                )
            }
            canvas.drawRoundRect(card, cardRadius, cardRadius, cardPaint)
        }
        val photoRect = RectF(
            (canvasWidth - photo.width) / 2f,
            (canvasHeight - photo.height) / 2f,
            (canvasWidth + photo.width) / 2f,
            (canvasHeight + photo.height) / 2f
        )
        val photoRadius = min(photo.width, photo.height) * 0.045f
        val clip = Path().apply {
            addRoundRect(photoRect, photoRadius, photoRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(photo, null, photoRect, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
    }

    /**
     * bbox 区域抠不出主体时的降级：保留区域原比例的拍立得卡，
     * 不中心裁方（裁方会把这道菜切掉一半，又变成指代不清）。
     */
    internal fun buildFallbackCrop(source: Bitmap, bakeOutline: Boolean = true): Bitmap {
        val scaled = scaleToMaxEdge(source, (OUTPUT_MAX_EDGE * 0.86f).toInt())
        val border = max(10, (max(scaled.width, scaled.height) * 0.075f).toInt())
        val outWidth = scaled.width + border * 2
        val outHeight = scaled.height + border * 2
        val out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        drawPolaroidCard(canvas, scaled, outWidth, outHeight, bakeOutline)
        if (scaled !== source) scaled.recycle()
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

    /**
     * 存贴纸 PNG。文件名带生成方式标记（ml/off/sq），调用方靠它判断
     * 方图降级是否可重抠，不用加数据库列。
     */
    private fun savePng(
        context: Context,
        bitmap: Bitmap,
        outputDir: File?,
        kind: Kind,
        /** "" 整图 / "part_" 分件 / "shared_" 多道菜共用回退，进文件名供调用方判断。 */
        marker: String = ""
    ): File {
        val dir = (outputDir ?: File(context.filesDir, PhotoDirs.STICKERS_DIR)).apply { mkdirs() }
        val prefix = when (kind) {
            Kind.U2NETP -> "sticker_u2_"
            Kind.ML_KIT -> "sticker_ml_"
            Kind.OFFLINE_CUTOUT -> "sticker_off_"
            Kind.FALLBACK_SQUARE -> "sticker_sq_"
        } + marker
        val file = File(dir, "$prefix${UUID.randomUUID()}.png")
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

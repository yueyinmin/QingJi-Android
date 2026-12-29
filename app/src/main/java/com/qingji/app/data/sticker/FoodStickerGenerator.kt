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
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentationResult
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.qingji.app.data.local.PhotoDirs
import com.qingji.app.domain.ImageSizeCalculator
import com.qingji.app.ui.components.smoothSilhouetteBitmap
import com.qingji.app.ui.components.trimSubjectToSilhouette
import com.qingji.app.util.AppErrorLog
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.atan2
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
     * ML Kit 状态机持久化（决策纯逻辑见 [MlKitStateMachine]）：
     * ml_ever_succeeded 成功过就跳过 areModulesAvailable 直接 process；
     * ml_gms_unavailable(+until) 仅 SERVICE_INVALID/17 置位 24h；
     * ml_transient_fail_count + ml_cooldown_until 指数退避 60/180/600s
     * （废除旧「下载无回调锁 3600s」，国内网络换网后很快能重试）。
     */
    private const val PREFS_NAME = "food_sticker"
    private const val PREF_ML_EVER_SUCCEEDED = "ml_ever_succeeded"
    private const val PREF_ML_GMS_UNAVAILABLE = "ml_gms_unavailable"
    private const val PREF_ML_GMS_UNAVAILABLE_UNTIL = "ml_gms_unavailable_until"
    private const val PREF_ML_TRANSIENT_FAIL_COUNT = "ml_transient_fail_count"
    private const val PREF_ML_COOLDOWN_UNTIL = "ml_cooldown_until"
    private const val PREF_ML_INSTALL_FAIL_COUNT = "ml_install_fail_count"
    private const val PREF_ML_INSTALL_COOLDOWN_UNTIL = "ml_install_cooldown_until"
    // 旧冷却键（仅首次读取时迁移到新状态机，之后不再写）
    private const val PREF_INSTALL_FAIL_AT = "mlkit_install_fail_at"
    private const val PREF_INSTALL_FAIL_CODE = "mlkit_install_fail_code"

    /**
     * 无 GMS 冷却期内每进程只探活一次：用户关掉谷歌服务测过一次会记
     * 24 小时冷却，之后重新开启谷歌服务，旧冷却不该继续挡 ML Kit
     * 一整天（2026-12-27 真机：开启谷歌本可正常抠图，却仍出拍立得）。
     * 探活成功清冷却；仍 SERVICE_INVALID 只记一行、不刷新冷却起点。
     */
    private val noGmsCooldownProbed = AtomicBoolean(false)

    /** ml_ever_succeeded 历史回填每进程只查一次（见 ensureMlEverSucceededBackfill）。 */
    private val mlBackfillChecked = AtomicBoolean(false)

    /** install 单飞锁：并发贴纸只发一次 GMS 下载请求，其余等结果后复查。 */
    private val installMutex = Mutex()

    /**
     * 整图 alpha mask 缓存（2026-12-28 预览抠好了拆图却变方图）：
     * 识别等待页整图抠出的干净前景按原图路径缓存，落库分件时
     * 直接按 bbox 裁这份 mask，不再逐道重抠——逐道重抠叠加
     * 超时/冷却/质量门，整餐会跌成拍立得方图。只留最近几张、
     * 10 分钟过期，内存里一份 1024 长边 alpha 约 3MB。
     */
    private class WholeMask(
        val alpha: IntArray,
        val kind: Kind,
        val width: Int,
        val height: Int,
        val atMs: Long
    )

    private val wholeMaskCache = LinkedHashMap<String, WholeMask>()

    @Synchronized
    private fun cacheWholeMask(imagePath: String, mask: WholeMask) {
        wholeMaskCache[imagePath] = mask
        while (wholeMaskCache.size > 4) {
            wholeMaskCache.remove(wholeMaskCache.keys.first())
        }
    }

    @Synchronized
    private fun cachedWholeMask(imagePath: String, width: Int, height: Int): WholeMask? {
        val mask = wholeMaskCache[imagePath] ?: return null
        if (System.currentTimeMillis() - mask.atMs > 10 * 60_000L ||
            mask.width != width || mask.height != height
        ) {
            wholeMaskCache.remove(imagePath)
            return null
        }
        return mask
    }

    enum class Kind { U2NETP, ML_KIT, OFFLINE_CUTOUT, FALLBACK_SQUARE }

    /**
     * ML Kit 当前是否可能跑通（状态机非跳过档）。离线模型下载引导
     * 用它判定「ML 不可用才弹」，有 GMS 正常用户不被打扰。
     */
    fun mlKitMayRun(context: Context): Boolean {
        val decision = MlKitStateMachine.decide(
            loadMlState(context), System.currentTimeMillis(),
            noGmsCooldownProbed.get()
        )
        return decision != MlKitStateMachine.Decision.SKIP_GMS_UNAVAILABLE &&
            decision != MlKitStateMachine.Decision.SKIP_COOLDOWN
    }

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
    ) {
        /** 落库 stickerKind 列值（判定走列，不再靠文件名前缀）。 */
        val storedKind: String get() = StickerKindCodec.encode(kind.name, shared, split)
        val algoVer: Int get() = StickerKindCodec.CURRENT_ALGO_VER
    }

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
                    val built = buildStickerBitmap(
                        context, source, regionCropFallback = false
                    )
                    // 整图 mask 缓存：落库分件直接裁这份，不逐道重抠
                    built.maskAlpha?.let { mask ->
                        val alpha = if (built.maskWidth == source.width &&
                            built.maskHeight == source.height
                        ) {
                            mask
                        } else {
                            resampleAlpha(
                                mask, built.maskWidth, built.maskHeight,
                                source.width, source.height
                            )
                        }
                        cacheWholeMask(
                            imagePath,
                            WholeMask(
                                alpha, built.kind, source.width, source.height,
                                System.currentTimeMillis()
                            )
                        )
                    }
                    Result(
                        savePng(context, built.bitmap, outputDir, built.kind, ""),
                        built.kind
                    )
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
                    generatePerDishFromSource(context, source, dishes, outputDir, imagePath)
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
        outputDir: File?,
        imagePath: String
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

        // 1) bbox 齐全且不重叠：优先裁整图 mask 分件（等待页
        // 预览已抠好的那份优先，其次现场整图抠一次），不再逐道
        // 重抠——逐道重抠叠加超时/冷却/质量门，整餐跌成方图
        // （2026-12-28 真机）。单道裁切异常只回退那一道重抠。
        if (NormalizedRegion.usableForSplit(dishes.map { it.region })) {
            val cached = cachedWholeMask(imagePath, source.width, source.height)
            val foreground = if (cached == null) {
                foregroundAlpha(context, source)
            } else {
                null
            }
            try {
                val base = foreground?.base ?: source
                val wholeAlpha = cached?.alpha ?: foreground?.alpha
                val wholeKind = cached?.kind ?: foreground?.kind
                if (wholeAlpha != null && wholeKind != null) {
                    if (cached == null && foreground != null &&
                        base.width == source.width && base.height == source.height
                    ) {
                        cacheWholeMask(
                            imagePath,
                            WholeMask(
                                wholeAlpha, wholeKind, source.width,
                                source.height, System.currentTimeMillis()
                            )
                        )
                    }
                    AppErrorLog.record(
                        "饮食贴纸",
                        "一图 ${dishes.size} 道菜按 bbox 裁整图 mask 分件" +
                            "（kind=$wholeKind，缓存=${cached != null}）",
                        null
                    )
                    val results = LinkedHashMap<Long, Result>()
                    for (dish in dishes) {
                        results[dish.key] = buildFromWholeMask(
                            context, base, wholeAlpha, wholeKind,
                            dish.region!!, outputDir
                        ) ?: generateFromRegion(
                            context, source, dish.region, outputDir
                        )
                    }
                    return results
                }
            } finally {
                if (foreground?.recycleBase == true) foreground.base.recycle()
            }
            AppErrorLog.record(
                "饮食贴纸",
                "一图 ${dishes.size} 道菜整图 mask 不可用，按识别 bbox 逐道裁切抠图",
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
                            foreground.base, foreground.alpha, labeling, assignment[index],
                            foreground.kind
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
            val rawAlpha = IntArray(pixels.size) { Color.alpha(pixels[it]) }
            mlQualityRejectReason(rawAlpha, source.width, source.height)?.let { reason ->
                AppErrorLog.record("饮食贴纸", "$reason，分件转下一级", null)
                return null
            }
            // ML 路只填内部洞，不挂碗沿回收/椭圆补全/桌布回收/
            // 外圈光晕回收（2026-12-28 止血）：颜色规则会把 ML
            // 原本干净的掩码误裁掉一截（真机日志 ML 成功后紧跟
            // 光晕回收移除前景 20%/34%）。桌面回收三件套只留
            // U2NETP/OFFLINE_CUTOUT，ML 保持原生边缘。
            return finalizeCutoutAlpha(
                repairCutoutAlpha(rawAlpha, source.width, source.height),
                source.width, source.height
            )
        } finally {
            if (mlForeground !== source) mlForeground.recycle()
        }
    }


    /**
     * 抠图 alpha 收口（所有引擎共用，纯形状不动颜色）：
     * 先清孤立碎块/浮空弧条，再对规则圆碗做几何椭圆硬裁
     * （切同色碎渣与伸出勺柄，非圆菜门控不过原样保留），
     * 硬裁可能 sever 出新碎条，最后再清一遍碎块。
     * ML 路也走这里：它不是颜色回收，不会咬碎 ML 原生边缘。
     */
    internal fun finalizeCutoutAlpha(
        alpha: IntArray,
        width: Int,
        height: Int,
        offlineStrict: Boolean = false
    ): IntArray {
        val pruned = pruneSmallComponents(alpha, width, height)
        val cropped = geometricRoundCrop(pruned, width, height, offlineStrict)
        if (cropped !== pruned) {
            AppErrorLog.record(
                "饮食贴纸",
                "几何圆裁：圆碗椭圆外碎渣/勺柄已清" +
                    "（前景 ${pruned.count { it > 128 }}→${cropped.count { it > 128 }}）",
                null
            )
        }
        return pruneSmallComponents(cropped, width, height)
    }

    /**
     * 回收防碎回退闸门：桌布/光晕回收若把完整主体咬断成
     * 更多显著连通块（脱离主体的弧条就是这么来的），整体
     * 回退回收前 alpha——宁留一点浅底边，不碎成弧条泡泡。
     */
    internal fun guardAgainstFragmentation(
        before: IntArray, after: IntArray, width: Int, height: Int
    ): IntArray {
        if (before === after) return after
        fun significantCount(alpha: IntArray): Int {
            val labeling = connectedComponents(alpha, width, height, 128)
            if (labeling.components.isEmpty()) return 0
            val largest = labeling.components.maxOf { it.areaPx }
            return labeling.components.count { it.areaPx >= largest * 0.02f }
        }
        val beforeCount = significantCount(before)
        val afterCount = significantCount(after)
        if (afterCount > beforeCount + 1) {
            AppErrorLog.record(
                "饮食贴纸",
                "回收后连通块 $beforeCount→$afterCount，疑似咬断主体，回退原掩码",
                null
            )
            return before
        }
        return after
    }

    /** alpha 最近邻重采样（离线 mask 512 与原图 1024 对齐缓存用）。 */
    private fun resampleAlpha(
        alpha: IntArray, fromW: Int, fromH: Int, toW: Int, toH: Int
    ): IntArray {
        if (fromW <= 0 || fromH <= 0 || alpha.size < fromW * fromH) {
            return IntArray(toW * toH)
        }
        return IntArray(toW * toH) { i ->
            val x = (i % toW) * fromW / toW
            val y = (i / toW) * fromH / toH
            alpha[y * fromW + x]
        }
    }

    /**
     * 整图 mask 按 bbox 裁一道菜的贴纸：裁切框外扩留边，
     * 主体按 bbox 中心选连通域（邻菜被竖切一半探进框内
     * 不会被选进来），收口后过质量检查；裁切异常返回
     * null，调用方只回退这一道单件重抠，不连坐整餐。
     * 前景贴裁切边说明 bbox 切了菜，扩框再裁一次（整图
     * mask 里菜是完整的，扩框就能拿全，不用重抠）。
     */
    private fun buildFromWholeMask(
        context: Context,
        base: Bitmap,
        wholeAlpha: IntArray,
        kind: Kind,
        region: NormalizedRegion,
        outputDir: File?
    ): Result? {
        if (wholeAlpha.size < base.width * base.height) return null
        for (padRatio in listOf(0.12f, 0.40f)) {
            val padded = region.padded(padRatio)
            val left = (padded.left * base.width).toInt()
                .coerceIn(0, base.width - 1)
            val top = (padded.top * base.height).toInt()
                .coerceIn(0, base.height - 1)
            val right = (padded.right * base.width).toInt()
                .coerceIn(left + 1, base.width)
            val bottom = (padded.bottom * base.height).toInt()
                .coerceIn(top + 1, base.height)
            val cropW = right - left
            val cropH = bottom - top
            val cropAlpha = IntArray(cropW * cropH)
            for (y in 0 until cropH) {
                System.arraycopy(
                    wholeAlpha, (top + y) * base.width + left,
                    cropAlpha, y * cropW, cropW
                )
            }
            val labeling = connectedComponents(cropAlpha, cropW, cropH, 128)
            val ids = selectDishComponentIds(
                labeling,
                centerX = region.centerX * base.width - left,
                centerY = region.centerY * base.height - top,
                boxLeft = region.left * base.width - left,
                boxTop = region.top * base.height - top,
                boxRight = region.right * base.width - left,
                boxBottom = region.bottom * base.height - top
            )
            if (ids.isEmpty()) continue
            val masked = IntArray(cropW * cropH) {
                if (labeling.label[it] in ids) cropAlpha[it] else 0
            }
            val finalAlpha = finalizeCutoutAlpha(masked, cropW, cropH, offlineStrict = kind != Kind.ML_KIT)
            val fgCount = finalAlpha.count { it > 128 }
            if (fgCount < cropW * cropH * 0.06f) continue
            val touch = foregroundEdgeTouch(finalAlpha, cropW, cropH)
            val atImageEdge = left == 0 || top == 0 ||
                right == base.width || bottom == base.height
            if (touch.any && !atImageEdge && padRatio < 0.40f) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "整图 mask 裁件前景贴${touch}边，扩框再裁（不重抠）",
                    null
                )
                continue
            }
            val crop = Bitmap.createBitmap(base, left, top, cropW, cropH)
            try {
                val pixels = IntArray(cropW * cropH)
                crop.getPixels(pixels, 0, cropW, 0, 0, cropW, cropH)
                val outPixels = IntArray(cropW * cropH) { i ->
                    (finalAlpha[i].coerceIn(0, 255) shl 24) or
                        (pixels[i] and 0x00FFFFFF)
                }
                val foreground = Bitmap.createBitmap(
                    cropW, cropH, Bitmap.Config.ARGB_8888
                )
                foreground.setPixels(outPixels, 0, cropW, 0, 0, cropW, cropH)
                val sticker = try {
                    buildCutoutSticker(foreground)
                } finally {
                    foreground.recycle()
                } ?: continue
                return Result(
                    savePng(context, sticker, outputDir, kind, "part_"),
                    kind, split = true
                )
            } finally {
                if (crop !== base) crop.recycle()
            }
        }
        AppErrorLog.record(
            "饮食贴纸", "整图 mask 裁件异常，该道回退单件重抠", null
        )
        return null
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
            val u2Cleaned = cleanCutoutAlpha(
                repairCutoutAlpha(u2Raw, source.width, source.height),
                source.width, source.height, keepShareOfLargest = 0.08f
            )
            val sourcePixels = IntArray(source.width * source.height)
            source.getPixels(
                sourcePixels, 0, source.width, 0, 0, source.width, source.height
            )
            val u2Alpha = completeRoundBowlRim(
                recoverLightRim(
                    u2Cleaned, sourcePixels, source.width, source.height
                ), sourcePixels, source.width, source.height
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
            completeRoundBowlRim(
                recoverLightRim(
                    repairCutoutAlpha(mask.alpha, scaled.width, scaled.height),
                    pixels, scaled.width, scaled.height
                ), pixels, scaled.width, scaled.height
            ),
            Kind.OFFLINE_CUTOUT,
            recycleBase = scaled !== source
        )
    }

    /** 只保留分到这道菜的连通域像素，裁边加白描边成贴纸。 */
    private fun buildMaskedSticker(
        base: Bitmap,
        alpha: IntArray,
        labeling: ComponentLabeling,
        componentIds: Set<Int>,
        kind: Kind
    ): Bitmap? {
        val width = base.width
        val height = base.height
        val pixels = IntArray(width * height)
        base.getPixels(pixels, 0, width, 0, 0, width, height)
        val maskedAlpha = IntArray(width * height) {
            if (labeling.label[it] in componentIds) alpha[it] else 0
        }
        val finalAlpha = finalizeCutoutAlpha(maskedAlpha, width, height, offlineStrict = kind != Kind.ML_KIT)
        val outPixels = IntArray(width * height)
        for (i in pixels.indices) {
            outPixels[i] =
                (finalAlpha[i].coerceIn(0, 255) shl 24) or (pixels[i] and 0x00FFFFFF)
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
        val edgeTouch: EdgeTouch,
        /** 整图 alpha mask（供等待页预览后落库分件复用）；降级图为 null。 */
        val maskAlpha: IntArray? = null,
        val maskWidth: Int = 0,
        val maskHeight: Int = 0
    )

    private suspend fun buildStickerBitmap(
        context: Context,
        source: Bitmap,
        regionCropFallback: Boolean
    ): BuiltSticker {
        ensureMlEverSucceededBackfill(context)
        // 降级顺序（StickerFallbackOrder）：ML 已就绪 → U2 → ML 下载 → 离线 → 拍立得。
        // ML 在冷却/GMS 不可用时整段跳过，不让每张图都撞墙。
        val mlState = loadMlState(context)
        val mlDecision = MlKitStateMachine.decide(
            mlState, System.currentTimeMillis(), noGmsCooldownProbed.get()
        )
        val mlMayRun = mlDecision != MlKitStateMachine.Decision.SKIP_GMS_UNAVAILABLE &&
            mlDecision != MlKitStateMachine.Decision.SKIP_COOLDOWN
        for (step in StickerFallbackOrder.steps(mlMayRun, U2NetpModel.isDownloaded(context))) {
            val built = when (step) {
                StickerStep.ML_READY ->
                    buildMlKitCutout(context, source, installIfMissing = false)
                StickerStep.U2NETP -> buildU2NetpCutout(context, source)
                StickerStep.ML_INSTALL ->
                    buildMlKitCutout(context, source, installIfMissing = true)
                StickerStep.OFFLINE_CUTOUT -> buildOfflineCutout(source)
                StickerStep.FALLBACK_SQUARE -> null
            }
            if (built != null) return built
        }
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
            if (foreground.width != source.width ||
                foreground.height != source.height
            ) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "ML Kit 前景尺寸 ${foreground.width}x${foreground.height} " +
                        "与原图 ${source.width}x${source.height} 不一致，转下一级",
                    null
                )
                return null
            }
            val pixels = IntArray(foreground.width * foreground.height)
            foreground.getPixels(
                pixels, 0, foreground.width, 0, 0,
                foreground.width, foreground.height
            )
            val rawAlpha = IntArray(pixels.size) { Color.alpha(pixels[it]) }
            // ML 宽松门控：fg<8%/>98% 或最大连通域<50% 拒，转下一级
            mlQualityRejectReason(rawAlpha, foreground.width, foreground.height)?.let { reason ->
                AppErrorLog.record("饮食贴纸", "$reason，转下一级", null)
                return null
            }
            // ML 路只填内部洞，不挂碗沿回收/椭圆补全/桌布回收/
            // 外圈光晕回收（理由同 mlKitAlpha）。
            val sourcePixels = IntArray(source.width * source.height)
            source.getPixels(
                sourcePixels, 0, source.width, 0, 0, source.width, source.height
            )
            val alpha = finalizeCutoutAlpha(
                repairCutoutAlpha(rawAlpha, source.width, source.height),
                source.width, source.height
            )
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
            val outPixels = IntArray(sourcePixels.size) { i ->
                (alpha[i].coerceIn(0, 255) shl 24) or (sourcePixels[i] and 0x00FFFFFF)
            }
            val repairedForeground = Bitmap.createBitmap(
                source.width, source.height, Bitmap.Config.ARGB_8888
            )
            repairedForeground.setPixels(
                outPixels, 0, source.width, 0, 0, source.width, source.height
            )
            val sticker = try {
                buildCutoutSticker(repairedForeground)
            } finally {
                repairedForeground.recycle()
            } ?: return null
            return BuiltSticker(
                sticker, Kind.ML_KIT, touch,
                maskAlpha = alpha,
                maskWidth = source.width, maskHeight = source.height
            )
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
    ): String? = offlineEggRejectReason(alpha, width, height)
        ?: cutoutQualityRejectReason(
            alpha, width, height,
            minFgRatio = 0.10f,
            minLargestShare = 0.60f,
            minExtent = 0.30f,
            minCenterRatio = 0.20f
        )

    /**
     * 离线竖蛋形误抠门控（2026-12-29 砂锅虾粥真机，关 ML Kit）：
     * 深色砂锅占满画面时 U2 只认浅色粥面，mask 成为大面积
     * 竖椭圆，勺子侵入再留 notch，白描边贴着椭圆走成蛋形。
     * 这种 mask 不是完整主体，宁降级拍立得完整图保留砂锅，
     * 不要怪贴纸。只挂 U2/洪泛离线，ML 路不走这里。
     * 蒸饺蒸笼等横宽主体包围盒高宽比低，不受影响。
     */
    internal fun offlineEggRejectReason(
        alpha: IntArray,
        width: Int,
        height: Int
    ): String? {
        val total = width * height
        if (width <= 0 || height <= 0 || alpha.size < total) return null
        var fg = 0
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (i in 0 until total) {
            if (alpha[i] <= 128) continue
            fg++
            val x = i % width
            val y = i / width
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        if (fg == 0 || maxX < 0) return null
        val fgRatio = fg.toFloat() / total
        val boxW = maxX - minX + 1
        val boxH = maxY - minY + 1
        val extent = fg.toFloat() / (boxW.toFloat() * boxH)
        val verticalEgg = fgRatio >= 0.42f &&
            boxH >= boxW * 1.12f &&
            boxW >= width * 0.72f &&
            boxH >= height * 0.68f &&
            extent >= 0.68f
        return if (verticalEgg) {
            "前景呈大面积竖椭圆（占比 ${percent(fgRatio)}），疑似深色容器被判背景只剩食物表面"
        } else {
            null
        }
    }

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


    /**
     * 浅色餐具外沿回收（2026-12-28 真机：白碗红边、包子蒸笼已正常，
     * 牛肉盖浇饭碗右半外沿被吃掉、只剩内壁，左侧还带直边）。
     * 根因：填洞只能救「被主体包围」的浅色区，碗外沿与桌面同为
     * 浅色、和背景连通，ML Kit/U2/洪泛都会把外沿判成背景，
     * 轮廓在碗沿中间断开。修法是在填洞之后做一次有界区域生长：
     * 从已有前景边界出发，只吞与相邻前景颜色接近、且本身是浅色
     * 中性（白/米瓷）或红橙搪瓷边的像素，步数封顶短边 1/12，
     * 吞到桌面阴影/木纹（色距或饱和度超限）自然停。
     * 三道闸防漏进桌面：前景里浅色餐具像素占比 <3% 不启动
     *（深色碗配白桌布不误吞桌布）；单步色距 ≤42；回收面积
     * 超过原前景 60% 判定泄漏、整体回退原掩码（空碗厚沿可达五成）。
     */
    internal fun recoverLightRim(
        alpha: IntArray, pixels: IntArray, width: Int, height: Int
    ): IntArray {
        val total = width * height
        if (width <= 0 || height <= 0 || alpha.size < total ||
            pixels.size < total
        ) return alpha
        var fgCount = 0
        var lightFg = 0
        for (i in 0 until total) {
            if (alpha[i] > 128) {
                fgCount++
                if (isLightTablewareColor(pixels[i])) lightFg++
            }
        }
        if (fgCount == 0 || fgCount > total * 0.92f) return alpha
        if (lightFg < fgCount * 0.03f) return alpha
        // 图边主导色就是桌面样本（2026-12-28 蒸饺真机）：浅米色
        // 桌面本身也算「浅色餐具色」，不设这道闸，回收会顺着白盘
        // 一路长进桌面、贴纸带一圈桌面光晕。与桌面色接近的像素
        // 一律不回收；白碗沿与米色桌面色距大，不受影响。白桌布
        // 与白碗同色时宁可不回收，也不吞桌布。
        val borderColor = borderDominantColor(pixels, width, height)
        val maxDist = (min(width, height) / 16).coerceIn(6, 48)
        val dist = IntArray(total) { -1 }
        // 锚点色（2026-12-28 无 GMS 蒸饺光晕）：只看单步色距时，
        // 渐变桌面每步都只差一点点，回收会顺着渐变一路爬进桌面，
        // 图边主导色闸也拦不住主体边上被光照亮的那圈桌面。候选
        // 还必须与出发种子（前景边界像素）的颜色接近，爬得越远
        // 与锚点色差越大、自然停住；白盘种子到浅米桌面色距约 45，
        // 阈值 32 把桌面挡在外面，阴影里的白碗沿仍能补回。
        val anchorColor = IntArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            if (alpha[i] <= 128) continue
            val boundary = (x > 0 && alpha[i - 1] <= 128) ||
                (x < width - 1 && alpha[i + 1] <= 128) ||
                (y > 0 && alpha[i - width] <= 128) ||
                (y < height - 1 && alpha[i + width] <= 128)
            if (boundary) {
                dist[i] = 0
                anchorColor[i] = pixels[i]
                queue[tail++] = i
            }
        }
        val out = alpha.copyOf()
        var added = 0
        while (head < tail) {
            val index = queue[head++]
            if (dist[index] >= maxDist) continue
            val x = index % width
            val y = index / width
            fun visit(n: Int) {
                if (dist[n] >= 0 || alpha[n] > 128) return
                if (!isLightTablewareColor(pixels[n])) return
                if (borderColor != null &&
                    colorDistance(pixels[n], borderColor) <= 32.0
                ) return
                // 白瓷内壁到红搪瓷边的色距天然大，单步色距会把红边
                // 挡在外面；只放行「浅色餐具 → 红边」这一种跳变，
                // 红边 → 白桌布仍被色距挡住，不会借红边漏进桌面。
                val rimTransition = isRedRimColor(pixels[n]) &&
                    isLightTablewareColor(pixels[index])
                if (!rimTransition &&
                    colorDistance(pixels[n], pixels[index]) > 42.0
                ) return
                if (!rimTransition &&
                    colorDistance(pixels[n], anchorColor[index]) > 32.0
                ) return
                dist[n] = dist[index] + 1
                anchorColor[n] = anchorColor[index]
                out[n] = 255
                added++
                queue[tail++] = n
            }
            if (x > 0) visit(index - 1)
            if (x < width - 1) visit(index + 1)
            if (y > 0) visit(index - width)
            if (y < height - 1) visit(index + width)
        }
        if (added == 0) return alpha
        if (added > fgCount * 0.60f) {
            AppErrorLog.record(
                "饮食贴纸",
                "浅色碗沿回收面积 ${percent(added.toFloat() / fgCount)} " +
                    "超过前景 60%，疑似漏进桌面，回退原掩码",
                null
            )
            return alpha
        }
        AppErrorLog.record(
            "饮食贴纸",
            "浅色碗沿回收：补回前景 ${percent(added.toFloat() / fgCount)}" +
                "（上限距离 ${maxDist}px）",
            null
        )
        return out
    }

    /** 最大连通域二阶矩拟合的圆碗椭圆（轴对齐）。 */
    internal class BowlFit(
        val cx: Double, val cy: Double,
        val rx: Double, val ry: Double,
        val fgCount: Int, val largestSize: Int
    ) {
        fun q(x: Int, y: Int): Double {
            val dx = x - cx
            val dy = y - cy
            return dx * dx / (rx * rx) + dy * dy / (ry * ry)
        }
    }

    /**
     * 最大连通域拟合圆碗椭圆；连通域太小或长短轴比超 1.45
     * （长条/方盘）返回 null。二阶矩对完整椭圆恰好还原半轴
     * （var = r²/4），勺柄质量占比小，对中心/半轴的拉偏远小于
     * 外接矩形拟合；缺口不对称，带旋转角拟合会被缺口带偏，
     * 俯拍/微斜拍用轴对齐足够。
     */
    private fun fitRoundBowl(alpha: IntArray, width: Int, height: Int): BowlFit? {
        val total = width * height
        if (width <= 0 || height <= 0 || alpha.size < total) return null
        // 单遍累加（2026-12-28 提速）：连通域 DFS 时顺手累
        // sumX/sumY/sumX2/sumY2，方差用 E[x²]-cx² 算，不再为
        // 求中心和方差各扫一遍大图（旧版一共三遍全图扫描）。
        val seen = BooleanArray(total)
        val stack = IntArray(total)
        var largestSize = 0
        var largestSumX = 0L
        var largestSumY = 0L
        var largestSumX2 = 0L
        var largestSumY2 = 0L
        var fgCount = 0
        for (start in 0 until total) {
            if (alpha[start] < 128) continue
            fgCount++
            if (seen[start]) continue
            var size = 0
            var sumX = 0L
            var sumY = 0L
            var sumX2 = 0L
            var sumY2 = 0L
            var sp = 0
            seen[start] = true
            stack[sp++] = start
            while (sp > 0) {
                val index = stack[--sp]
                size++
                val x = index % width
                val y = index / width
                sumX += x
                sumY += y
                sumX2 += x.toLong() * x
                sumY2 += y.toLong() * y
                fun visit(n: Int) {
                    if (alpha[n] >= 128 && !seen[n]) {
                        seen[n] = true
                        stack[sp++] = n
                    }
                }
                if (x > 0) visit(index - 1)
                if (x < width - 1) visit(index + 1)
                if (y > 0) visit(index - width)
                if (y < height - 1) visit(index + width)
            }
            if (size > largestSize) {
                largestSize = size
                largestSumX = sumX
                largestSumY = sumY
                largestSumX2 = sumX2
                largestSumY2 = sumY2
            }
        }
        if (largestSize < total * 0.05f) return null
        val cx = largestSumX.toDouble() / largestSize
        val cy = largestSumY.toDouble() / largestSize
        val vxx = largestSumX2.toDouble() / largestSize - cx * cx
        val vyy = largestSumY2.toDouble() / largestSize - cy * cy
        if (vxx <= 0.0 || vyy <= 0.0) return null
        val rx = 2.0 * sqrt(vxx)
        val ry = 2.0 * sqrt(vyy)
        if (max(rx, ry) / min(rx, ry) !in 1.0..1.45) return null
        return BowlFit(cx, cy, rx, ry, fgCount, largestSize)
    }

    /**
     * 门控椭圆并集补全（2026-12-28 白碗沿收口）：recoverLightRim
     * 按颜色相似度向外生长，白碗沿与浅色桌面/反光阴影几乎同色时
     * 仍会留下内凹缺口（牛肉盖浇饭右侧 3–4 点钟位置）。只做并集
     * 不裁剪：椭圆外的勺柄等突出物原样保留。门控全部满足才补：
     * 原前景落在椭圆内比例 >=80%、椭圆面积被原前景覆盖 >=82%
     *（主体本来就是完整度很高的圆碗，只有小缺口）、新增填充
     * <= 原前景 12%、椭圆在图外面积 <=15%。
     * 填充只认浅色餐具色（白/米瓷面、红搪瓷边）：2026-12-28
     * 真机桌布渗入，拟合椭圆被桌面掩码撑大后，椭圆内的木桌
     * 也被一并填成前景、贴纸带整片木纹。木桌色缺口不填，
     * 填完再走 [trimTableIngress] 把已渗入的桌面回收掉。
     */
    internal fun completeRoundBowlRim(
        alpha: IntArray, pixels: IntArray, width: Int, height: Int
    ): IntArray {
        val total = width * height
        if (width <= 0 || height <= 0 || alpha.size < total ||
            pixels.size < total
        ) return alpha
        // 拟合失败（蒸笼长短轴比超 1.45 等）也不能整段跳过回收：
        // 无 GMS 蒸饺光晕正是拟合失败时没人回收桌面。转桌布回收，
        // 它内部再兜底到不依赖椭圆的外圈光晕回收。
        val fit = fitRoundBowl(alpha, width, height)
            ?: return trimTableIngress(alpha, pixels, width, height)
        // 只扫椭圆包围盒（2026-12-28 提速）：盒外 q 必 >1，
        // 旧版两遍全图扫描在大图上白跑。
        val boxX0 = max(0, (fit.cx - fit.rx).toInt() - 1)
        val boxX1 = min(width - 1, (fit.cx + fit.rx).toInt() + 1)
        val boxY0 = max(0, (fit.cy - fit.ry).toInt() - 1)
        val boxY1 = min(height - 1, (fit.cy + fit.ry).toInt() + 1)
        var ellipsePixels = 0
        var fgInside = 0
        var fillCount = 0
        for (y in boxY0..boxY1) for (x in boxX0..boxX1) {
            if (fit.q(x, y) <= 1.0) {
                ellipsePixels++
                val i = y * width + x
                if (alpha[i] >= 128) fgInside++
                else if (isLightTablewareColor(pixels[i])) fillCount++
            }
        }
        // fit 直接传给 trim 复用，不再对同一张大图重跑连通域拟合
        if (ellipsePixels == 0) {
            return trimTableIngress(alpha, pixels, width, height, fit)
        }
        // 椭圆大面积超出画布（主体被图边裁掉）不补，只回收桌面
        val ellipseArea = Math.PI * fit.rx * fit.ry
        val canFill = ellipsePixels >= ellipseArea * 0.85 &&
            fgInside >= fit.fgCount * 0.80f &&
            fgInside >= ellipsePixels * 0.82f &&
            fillCount in 1..(fit.fgCount * 0.12f).toInt()
        if (!canFill) return trimTableIngress(alpha, pixels, width, height, fit)
        val out = alpha.copyOf()
        for (y in boxY0..boxY1) for (x in boxX0..boxX1) {
            val i = y * width + x
            if (alpha[i] >= 128 || !isLightTablewareColor(pixels[i])) continue
            val q = fit.q(x, y)
            if (q <= 1.0) {
                // 边缘 1px 羽化，避免锯齿硬边；只升不降（并集）
                val filled = if (q > 0.98) 180 else 255
                if (filled > out[i]) out[i] = filled
            }
        }
        AppErrorLog.record(
            "饮食贴纸",
            "椭圆补全圆碗缺口：填充前景 ${percent(fillCount.toFloat() / fit.fgCount)}" +
                "（轴比 ${"%.2f".format(max(fit.rx, fit.ry) / min(fit.rx, fit.ry))}）",
            null
        )
        // 传填充前的 fit：填充不该撑大椭圆，trim 按原碗形回收
        return trimTableIngress(out, pixels, width, height, fit)
    }

    /**
     * 桌布渗入回收（2026-12-28 真机：牛肉盖浇饭贴纸带整片木桌、
     * 左右直边，碗沿外一圈木纹被当主体）。根因是引擎掩码本身
     * 把碗周桌面判成前景，填洞/回收/椭圆补全都只做并集，
     * 没人把渗入的桌面拿掉。回收口径四重门控，缺一不动：
     * 1. 图边主导色就是桌面色（边框像素分桶取最大桶，占比
     *    >=30%），候选像素与它色距 <=32 且不是浅色餐具色
     *    （白桌布与白碗同色时不回收，宁缺勿错杀碗沿）；
     * 2. 浅色/红边碗沿在拟合椭圆外圈 8 个方位至少占 2 个
     *    （蒸笼竹壁不是浅色、只有白色底盘占下半圈，旧门控
     *    要求 7 个方位，蒸饺贴纸带一圈浅米色桌面回收不掉；
     *    方位不满 7 个时回收上限收紧到前景 35%，竹壁与桌面
     *    色距大、本来就不是候选，不会被误回收）；
     * 3. 候选只在椭圆归一化半径 q>0.58 的外圈（拟合半径被
     *    渗入桌面撑大，碗沿 q 约 0.6、食物在更里面），且候选
     *    连通块必须贴着前景包围盒边缘（碗内食物色块不贴边）；
     * 4. 回收面积占前景 2%..45%，超了判定口径失真、整体不动。
     * 勺柄是金属灰、与桌面色距大，不会被回收。
     */
    internal fun trimTableIngress(
        alpha: IntArray, pixels: IntArray, width: Int, height: Int,
        precomputedFit: BowlFit? = null,
        // 防御性收口：false 时早退分支直接原样返回，绝不穿透进
        // trimBorderHalo。离线/U2 路保持默认 true；ML 路已整体
        // 摘掉本函数，不再调用。
        allowBorderHaloFallback: Boolean = true
    ): IntArray {
        val total = width * height
        if (width <= 0 || height <= 0 || alpha.size < total ||
            pixels.size < total
        ) return alpha
        val fit = precomputedFit ?: fitRoundBowl(alpha, width, height)
            ?: return if (allowBorderHaloFallback) {
                trimBorderHalo(alpha, pixels, width, height)
            } else {
                alpha
            }
        val bgColor = borderDominantColor(pixels, width, height)
        // 主体外侧紧邻一圈的桌面色（2026-12-28 无 GMS 蒸饺光晕）：
        // 实拍桌面有光照渐变，主体边上那圈浅米色与图边主导色
        // 色距常超 32，只认图边色就漏掉光晕。外侧邻圈色板就是
        // 光晕本身的颜色，候选与色板接近也算桌面；白盘与色板
        // 色距约 45、竹壁约 46，不会被误回收。
        val exteriorPalette = exteriorTablePalette(alpha, pixels, width, height)
        if (bgColor == null && exteriorPalette.isEmpty()) {
            return if (allowBorderHaloFallback) {
                trimBorderHalo(alpha, pixels, width, height)
            } else {
                alpha
            }
        }
        // 完整碗沿环门控：浅色/红边像素在外圈 8 方位至少占 7 个
        val sectors = BooleanArray(8)
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            if (alpha[i] < 128) continue
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            if (isLightTablewareColor(pixels[i]) && fit.q(x, y) in 0.45..1.05) {
                val angle = atan2((y - fit.cy) / fit.ry, (x - fit.cx) / fit.rx)
                val sector = ((angle + Math.PI) / (Math.PI / 4)).toInt()
                    .coerceIn(0, 7)
                sectors[sector] = true
            }
        }
        val sectorCount = sectors.count { it }
        if (sectorCount < 2) return if (allowBorderHaloFallback) {
                trimBorderHalo(alpha, pixels, width, height)
            } else {
                alpha
            }
        val maxRemovedRatio = if (sectorCount >= 7) 0.45f else 0.35f
        // 候选：外圈、与图边桌面色接近的前景像素。浅米色桌面
        // 本身算「浅色餐具色」，旧口径把浅色像素全排除，蒸饺
        // 那圈浅色桌面永远回收不掉；浅色候选额外要求暖色差
        // （spread>=28），白盘白碗是中性色、色差小，不误杀。
        fun isTableColor(color: Int): Boolean {
            val nearBorder = bgColor != null &&
                colorDistance(color, bgColor) <= 32.0
            val nearExterior = exteriorPalette.any {
                colorDistance(color, it) <= 32.0
            }
            if (!nearBorder && !nearExterior) return false
            if (!isLightTablewareColor(color)) return true
            val spread = max(max(Color.red(color), Color.green(color)), Color.blue(color)) -
                min(min(Color.red(color), Color.green(color)), Color.blue(color))
            return spread >= 22
        }
        // 候选必是前景，只扫前景包围盒（提速），盒外无候选。
        val candidate = BooleanArray(total)
        for (y in minY..maxY) for (x in minX..maxX) {
            val i = y * width + x
            if (alpha[i] < 128) continue
            if (fit.q(x, y) <= 0.58) continue
            if (isTableColor(pixels[i])) candidate[i] = true
        }
        // 只回收贴着前景包围盒边缘的候选连通块
        val remove = BooleanArray(total)
        val seen = BooleanArray(total)
        val stack = IntArray(total)
        // 连通块成员记进复用缓冲，不用 mutableList 装箱（提速）
        val component = IntArray(total)
        var removed = 0
        for (start in 0 until total) {
            if (!candidate[start] || seen[start]) continue
            var componentSize = 0
            var touchesBox = false
            var sp = 0
            seen[start] = true
            stack[sp++] = start
            while (sp > 0) {
                val index = stack[--sp]
                component[componentSize++] = index
                val x = index % width
                val y = index / width
                if (x == minX || x == maxX || y == minY || y == maxY) {
                    touchesBox = true
                }
                fun visit(n: Int) {
                    if (candidate[n] && !seen[n]) {
                        seen[n] = true
                        stack[sp++] = n
                    }
                }
                if (x > 0) visit(index - 1)
                if (x < width - 1) visit(index + 1)
                if (y > 0) visit(index - width)
                if (y < height - 1) visit(index + width)
            }
            if (touchesBox) {
                for (k in 0 until componentSize) remove[component[k]] = true
                removed += componentSize
            }
        }
        // 薄光晕回收量可能不到前景 2%，旧下限会整圈放过；薄的
        // 交给外圈光晕回收按连通性处理，超上限同样转它（自带
        // 面积帽），不再原样落卡。
        if (removed < fit.fgCount * 0.005f ||
            removed > fit.fgCount * maxRemovedRatio
        ) {
            return if (allowBorderHaloFallback) {
                trimBorderHalo(alpha, pixels, width, height)
            } else {
                alpha
            }
        }
        val out = alpha.copyOf()
        // 只扫前景包围盒外扩 8px：remove 必在盒内，半透明雾气
        // 只可能贴着前景边缘，盒外远处不用扫（提速）。
        val scanX0 = max(0, minX - 8)
        val scanX1 = min(width - 1, maxX + 8)
        val scanY0 = max(0, minY - 8)
        val scanY1 = min(height - 1, maxY + 8)
        for (y in scanY0..scanY1) for (x in scanX0..scanX1) {
            val i = y * width + x
            if (remove[i]) out[i] = 0
            // 半透明边缘的桌面色雾气一并清掉，免得描边包住木纹边
            else if (out[i] in 1..127 && fit.q(x, y) > 0.58 &&
                isTableColor(pixels[i])
            ) out[i] = 0
        }
        AppErrorLog.record(
            "饮食贴纸",
            "桌布渗入回收：移除前景 ${percent(removed.toFloat() / fit.fgCount)}" +
                "（桌面样本 #${"%06X".format((bgColor ?: exteriorPalette.firstOrNull() ?: 0) and 0xFFFFFF)}）",
            null
        )
        return guardAgainstFragmentation(alpha, out, width, height)
    }

    /**
     * 主体外侧邻圈桌面色板：透明像素里紧贴前景的那一圈，基本
     * 就是主体周围的桌面（光晕外侧同色）。按 32 级分桶取占比
     * >=8% 的前 3 桶平均色；只收亮度 >=80 的桶，深色邻菜/阴影
     * 不进色板，免得把邻菜颜色当桌面回收主体。
     */
    private fun exteriorTablePalette(
        alpha: IntArray, pixels: IntArray, width: Int, height: Int
    ): List<Int> {
        val total = width * height
        if (width <= 0 || height <= 0 || alpha.size < total ||
            pixels.size < total
        ) return emptyList()
        val bucketCount = IntArray(512)
        val bucketSum = LongArray(512 * 3)
        var ringCount = 0
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            if (alpha[i] >= 128) continue
            val nearFg = (x > 0 && alpha[i - 1] >= 128) ||
                (x < width - 1 && alpha[i + 1] >= 128) ||
                (y > 0 && alpha[i - width] >= 128) ||
                (y < height - 1 && alpha[i + width] >= 128)
            if (!nearFg) continue
            val c = pixels[i]
            val key = ((Color.red(c) shr 5) shl 6) or
                ((Color.green(c) shr 5) shl 3) or (Color.blue(c) shr 5)
            bucketCount[key]++
            bucketSum[key * 3] += Color.red(c)
            bucketSum[key * 3 + 1] += Color.green(c)
            bucketSum[key * 3 + 2] += Color.blue(c)
            ringCount++
        }
        if (ringCount == 0) return emptyList()
        return bucketCount.indices
            .filter { bucketCount[it] >= ringCount * 0.08f }
            .sortedByDescending { bucketCount[it] }
            .take(3)
            .map { key ->
                Color.rgb(
                    (bucketSum[key * 3] / bucketCount[key]).toInt(),
                    (bucketSum[key * 3 + 1] / bucketCount[key]).toInt(),
                    (bucketSum[key * 3 + 2] / bucketCount[key]).toInt()
                )
            }
            .filter { color ->
                0.299 * Color.red(color) + 0.587 * Color.green(color) +
                    0.114 * Color.blue(color) >= 80.0
            }
    }

    /**
     * 外圈光晕回收（2026-12-28 无 GMS 蒸饺）：不依赖椭圆拟合与
     * 碗沿方位门控的兜底。蒸笼长短轴比常超 1.45、拟合失败，
     * 旧链路整段跳过回收，U2 掩码带的一圈浅米桌面原样落卡。
     * 从图边透明区向内泛洪，只删与外侧桌面色板接近、且深度
     * 在外圈带宽内的前景像素：主体内部食物/竹壁不与外侧连通
     * 或色距大，白瓷（高亮中性）单独保护，红边不删。回收超
     * 前景 40% 判定口径失真、整体回退。
     */
    internal fun trimBorderHalo(
        alpha: IntArray, pixels: IntArray, width: Int, height: Int
    ): IntArray {
        val total = width * height
        if (width <= 0 || height <= 0 || alpha.size < total ||
            pixels.size < total
        ) return alpha
        val palette = exteriorTablePalette(alpha, pixels, width, height)
        if (palette.isEmpty()) return alpha
        var fgCount = 0
        for (i in 0 until total) if (alpha[i] >= 128) fgCount++
        if (fgCount == 0) return alpha
        fun isHaloColor(color: Int): Boolean {
            if (isRedRimColor(color)) return false
            val dist = palette.minOf { colorDistance(color, it) }
            if (dist > 30.0) return false
            val r = Color.red(color)
            val g = Color.green(color)
            val b = Color.blue(color)
            val lum = 0.299 * r + 0.587 * g + 0.114 * b
            val spread = max(max(r, g), b) - min(min(r, g), b)
            // 白瓷盘/碗沿高亮中性，无条件保护：白桌布与白盘
            // 同色时宁可留一圈光晕，也不啃盘沿（完整白椭圆
            // 贴纸不能被外圈回收削掉一圈）。
            if (lum >= 228.0 && spread <= 20) return false
            return spread >= 18 || dist <= 16.0
        }
        val band = (min(width, height) / 16).coerceIn(8, 48)
        val depth = IntArray(total) { -1 }
        val queue = IntArray(total)
        var head = 0
        var tail = 0
        fun seed(i: Int) {
            if (depth[i] >= 0 || alpha[i] >= 128) return
            depth[i] = 0
            queue[tail++] = i
        }
        for (x in 0 until width) {
            seed(x)
            seed((height - 1) * width + x)
        }
        for (y in 0 until height) {
            seed(y * width)
            seed(y * width + width - 1)
        }
        val remove = BooleanArray(total)
        var removed = 0
        while (head < tail) {
            val index = queue[head++]
            val x = index % width
            val y = index / width
            fun visit(n: Int) {
                if (depth[n] >= 0) return
                if (alpha[n] < 128) {
                    depth[n] = 0
                    queue[tail++] = n
                    return
                }
                if (depth[index] >= band) return
                if (!isHaloColor(pixels[n])) return
                depth[n] = depth[index] + 1
                remove[n] = true
                removed++
                queue[tail++] = n
            }
            if (x > 0) visit(index - 1)
            if (x < width - 1) visit(index + 1)
            if (y > 0) visit(index - width)
            if (y < height - 1) visit(index + width)
        }
        if (removed == 0 || removed > fgCount * 0.40f) return alpha
        val out = alpha.copyOf()
        for (i in 0 until total) {
            if (remove[i]) out[i] = 0
            // 半透明桌面色雾边一并清，免得描边包住光晕残边
            else if (out[i] in 1..127 && depth[i] >= 0 &&
                isHaloColor(pixels[i])
            ) out[i] = 0
        }
        AppErrorLog.record(
            "饮食贴纸",
            "外圈光晕回收：移除前景 ${percent(removed.toFloat() / fgCount)}" +
                "（带宽 ${band}px）",
            null
        )
        return guardAgainstFragmentation(alpha, out, width, height)
    }

    /**
     * 图边主导色（桌面样本）：边框像素按 32 级分桶取最大桶，
     * 占比 <30% 说明图边不是整片桌面，返回 null 不猜。
     * 定长数组分桶（8×8×8），不用 HashMap 装箱（提速）。
     */
    private fun borderDominantColor(pixels: IntArray, width: Int, height: Int): Int? {
        val bucketCount = IntArray(512)
        val bucketSum = LongArray(512 * 3)
        var borderCount = 0
        fun sampleBorder(i: Int) {
            val c = pixels[i]
            val key = ((Color.red(c) shr 5) shl 6) or
                ((Color.green(c) shr 5) shl 3) or (Color.blue(c) shr 5)
            bucketCount[key]++
            bucketSum[key * 3] += Color.red(c)
            bucketSum[key * 3 + 1] += Color.green(c)
            bucketSum[key * 3 + 2] += Color.blue(c)
            borderCount++
        }
        for (x in 0 until width) {
            sampleBorder(x)
            sampleBorder((height - 1) * width + x)
        }
        for (y in 0 until height) {
            sampleBorder(y * width)
            sampleBorder(y * width + width - 1)
        }
        var dominantKey = -1
        var dominantCount = 0
        for (key in bucketCount.indices) {
            if (bucketCount[key] > dominantCount) {
                dominantCount = bucketCount[key]
                dominantKey = key
            }
        }
        if (dominantKey < 0 || dominantCount < borderCount * 0.30f) return null
        return Color.rgb(
            (bucketSum[dominantKey * 3] / dominantCount).toInt(),
            (bucketSum[dominantKey * 3 + 1] / dominantCount).toInt(),
            (bucketSum[dominantKey * 3 + 2] / dominantCount).toInt()
        )
    }

    /** 浅色中性瓷面（白/米/浅灰）或红橙搪瓷边；木纹桌面两类都不算。 */
    internal fun isLightTablewareColor(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val lum = 0.299 * r + 0.587 * g + 0.114 * b
        val spread = max(max(r, g), b) - min(min(r, g), b)
        if (lum >= 150.0 && spread <= 48) return true
        return isRedRimColor(color)
    }

    /**
     * 红橙搪瓷边（白碗红边那一圈）。门槛收紧（2026-12-28 止血）：
     * 暖棕木桌（如 RGB 180,115,80）旧门槛 r-g>=50 也能过，
     * 被当红边一路往外吃；正红/橘红碗沿红绿差陡得多，
     * 要求 r-g/r-b 都 >=80 且 g 不超过 r 的 55%。
     */
    internal fun isRedRimColor(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val lum = 0.299 * r + 0.587 * g + 0.114 * b
        return r >= 150 && r - g >= 80 && r - b >= 80 &&
            g <= r * 0.55 && lum >= 90.0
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

    /**
     * 多道菜分不开回退整图共用的贴纸，不再反复重抠。
     * 判定走 stickerKind 列（备份改名不失效），列为空才回退文件名前缀。
     */
    fun isSharedFallbackFile(storedKind: String?, path: String?): Boolean =
        StickerKindCodec.isShared(storedKind, path)

    /** 按 bbox/连通域分件得到的单道菜贴纸（同上，列优先）。 */
    fun isSplitFile(storedKind: String?, path: String?): Boolean =
        StickerKindCodec.isSplit(storedKind, path)

    /**
     * 是否降级方图（可重抠）：kind 列有值直接判；列为空（旧记录/旧备份）
     * 才走文件名前缀 + 无标记旧方图的像素判定（[isFallbackSquareFile]）。
     */
    fun isFallbackSquare(storedKind: String?, path: String?): Boolean =
        if (!storedKind.isNullOrBlank()) {
            StickerKindCodec.isFallbackSquare(storedKind, path)
        } else {
            isFallbackSquareFile(path)
        }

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

    // ---------- ML Kit 状态机（决策见 MlKitStateMachine，这里只做 IO） ----------

    /**
     * W7：升级首次加载时若 prefs 还没有 ml_ever_succeeded、但历史
     * food_log 已有 stickerKind='ML_KIT' 记录，说明 ML Kit 在本机
     * 成功过，直接回填 true，省掉首张贴纸 areModulesAvailable 的
     * 5 秒探活超时。只在键不存在时查一次库，失败不阻断抠图、记日志。
     */
    private suspend fun ensureMlEverSucceededBackfill(context: Context) {
        if (!mlBackfillChecked.compareAndSet(false, true)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.contains(PREF_ML_EVER_SUCCEEDED)) return
        try {
            val count = com.qingji.app.data.local.AppDatabase.get(context)
                .foodLogDao().countMlKitStickers()
            if (count > 0) {
                saveMlState(context, loadMlState(context).copy(everSucceeded = true))
                AppErrorLog.record(
                    "饮食贴纸",
                    "历史已有 $count 条 ML_KIT 贴纸，回填 ml_ever_succeeded=true，跳过探活"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppErrorLog.record("饮食贴纸", "ml_ever_succeeded 历史回填失败，按未成功处理", e)
        }
    }

    private fun loadMlState(context: Context): MlKitState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(PREF_ML_EVER_SUCCEEDED) &&
            !prefs.contains(PREF_ML_COOLDOWN_UNTIL) &&
            !prefs.contains(PREF_ML_GMS_UNAVAILABLE_UNTIL)
        ) {
            // 旧冷却键迁移一次：17 → GMS 不可用到 failAt+24h；
            // 其余 → 瞬时失败 1 次、冷却 failAt+60s（早过期则自然失效）。
            val failAt = prefs.getLong(PREF_INSTALL_FAIL_AT, 0L)
            if (failAt > 0L) {
                val code = prefs.getInt(PREF_INSTALL_FAIL_CODE, -1)
                val migrated = if (code == MlKitCooldown.SERVICE_INVALID) {
                    MlKitState(gmsUnavailableUntilMs = failAt + MlKitCooldown.GMS_UNAVAILABLE_MS)
                } else {
                    MlKitState(
                        transientFailCount = 1,
                        cooldownUntilMs = failAt + MlKitCooldown.backoffMs(1)
                    )
                }
                saveMlState(context, migrated)
                return migrated
            }
        }
        return MlKitState(
            everSucceeded = prefs.getBoolean(PREF_ML_EVER_SUCCEEDED, false),
            gmsUnavailableUntilMs = prefs.getLong(PREF_ML_GMS_UNAVAILABLE_UNTIL, 0L),
            transientFailCount = prefs.getInt(PREF_ML_TRANSIENT_FAIL_COUNT, 0),
            cooldownUntilMs = prefs.getLong(PREF_ML_COOLDOWN_UNTIL, 0L),
            installFailCount = prefs.getInt(PREF_ML_INSTALL_FAIL_COUNT, 0),
            installCooldownUntilMs = prefs.getLong(PREF_ML_INSTALL_COOLDOWN_UNTIL, 0L)
        )
    }

    private fun saveMlState(context: Context, state: MlKitState) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_ML_EVER_SUCCEEDED, state.everSucceeded)
                .putBoolean(
                    PREF_ML_GMS_UNAVAILABLE,
                    state.gmsUnavailableUntilMs > System.currentTimeMillis()
                )
                .putLong(PREF_ML_GMS_UNAVAILABLE_UNTIL, state.gmsUnavailableUntilMs)
                .putInt(PREF_ML_TRANSIENT_FAIL_COUNT, state.transientFailCount)
                .putLong(PREF_ML_COOLDOWN_UNTIL, state.cooldownUntilMs)
                .putInt(PREF_ML_INSTALL_FAIL_COUNT, state.installFailCount)
                .putLong(PREF_ML_INSTALL_COOLDOWN_UNTIL, state.installCooldownUntilMs)
                .remove(PREF_INSTALL_FAIL_AT)
                .remove(PREF_INSTALL_FAIL_CODE)
                .apply()
        }
    }

    /**
     * ML Kit 前景分割。状态机入口决策：
     * ever_succeeded 跳过 areModulesAvailable 直接 process；
     * 仅 areModulesAvailable 明确 false 或 process code14 才 install；
     * areModules 超时/其它失败不假设未下载、直接 process 定性；
     * GMS 不可用（17）24h / 瞬时退避冷却期内跳过（无 GMS 每进程探活一次）。
     * 任何失败返回 null 转下一级，原因进可导出日志。
     */
    private suspend fun segmentForeground(
        context: Context,
        source: Bitmap,
        installIfMissing: Boolean = true
    ): Bitmap? {
        val now = System.currentTimeMillis()
        val state = loadMlState(context)
        val decision = MlKitStateMachine.decide(state, now, noGmsCooldownProbed.get())
        when (decision) {
            MlKitStateMachine.Decision.SKIP_GMS_UNAVAILABLE -> {
                AppErrorLog.recordThrottled(
                    "饮食贴纸",
                    "ML Kit GMS 不可用冷却中，本次转下一级（U2Netp 兜底）"
                )
                return null
            }
            MlKitStateMachine.Decision.SKIP_COOLDOWN -> {
                AppErrorLog.recordThrottled(
                    "饮食贴纸",
                    "ML Kit 瞬时失败退避冷却中，本次转下一级（U2Netp 兜底）"
                )
                return null
            }
            MlKitStateMachine.Decision.PROCESS_DIRECTLY -> {
                if (state.gmsUnavailableUntilMs > now) noGmsCooldownProbed.set(true)
                return processWithRetry(context, source, installIfMissing)
            }
            MlKitStateMachine.Decision.CHECK_MODULES -> Unit
        }
        val probingThroughGms = state.gmsUnavailableUntilMs > now
        if (probingThroughGms) noGmsCooldownProbed.set(true)
        val check = checkModules(context)
        val (nextState, action) = MlKitStateMachine.onModulesChecked(
            state, check.available, check.errorCode, System.currentTimeMillis(),
            refreshGmsUntil = !probingThroughGms
        )
        if (nextState != state) saveMlState(context, nextState)
        return when (action) {
            MlKitStateMachine.AfterCheck.SKIP -> {
                AppErrorLog.record(
                    "饮食贴纸",
                    "无 GMS（SERVICE_INVALID），24小时内跳过 ML Kit 直接转下一级",
                    null
                )
                null
            }
            MlKitStateMachine.AfterCheck.PROCESS -> {
                if (check.available == null && check.errorCode == null) {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "areModulesAvailable 超时 ${MODULE_CHECK_TIMEOUT_MS}ms，" +
                            "不假设未下载，直接 process 定性",
                        null
                    )
                }
                processWithRetry(context, source, installIfMissing)
            }
            MlKitStateMachine.AfterCheck.INSTALL -> {
                if (!installIfMissing) {
                    AppErrorLog.recordThrottled(
                        "饮食贴纸", "ML Kit 模型未就绪，先用 U2Netp 离线抠图"
                    )
                    null
                } else if (MlKitStateMachine.isInstallCoolingDown(
                        loadMlState(context), System.currentTimeMillis()
                    )
                ) {
                    // 下载请求冷却中：不再重复请求 GMS，U2Netp 兜底，
                    // 日志节流，不每次识别刷一遍。
                    AppErrorLog.recordThrottled(
                        "饮食贴纸",
                        "ML Kit 模型下载冷却中，不重复请求下载，先用 U2Netp 离线抠图"
                    )
                    null
                } else if (installModule(context)) {
                    processWithRetry(context, source, installIfMissing = false)
                } else {
                    null
                }
            }
        }
    }

    private class ModuleCheck(val available: Boolean?, val errorCode: Int?)

    /** areModulesAvailable 探活：true/false 明确结果；超时 available=null 且无错误码。 */
    private suspend fun checkModules(context: Context): ModuleCheck {
        val probe = createSegmenter() ?: return ModuleCheck(null, null)
        try {
            val client = try {
                ModuleInstall.getClient(context)
            } catch (e: Exception) {
                val statusCode = (e as? ApiException)?.statusCode ?: -1
                AppErrorLog.record(
                    "饮食贴纸",
                    "GMS 模块服务不可用：statusCode=$statusCode ${e.message}",
                    if (statusCode == MlKitCooldown.SERVICE_INVALID) null else e
                )
                return ModuleCheck(null, statusCode)
            }
            return try {
                val available = withTimeoutOrNull(MODULE_CHECK_TIMEOUT_MS) {
                    client.areModulesAvailable(probe).awaitTask()
                }?.areModulesAvailable()
                ModuleCheck(available, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val statusCode = (e as? ApiException)?.statusCode ?: -1
                if (statusCode != MlKitCooldown.SERVICE_INVALID) {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "areModulesAvailable 失败（statusCode=$statusCode），" +
                            "不假设未下载，直接 process 定性：${e.message}",
                        e
                    )
                }
                ModuleCheck(null, statusCode)
            }
        } finally {
            runCatching { probe.close() }
        }
    }

    private sealed interface ProcessOutcome {
        class Success(val bitmap: Bitmap) : ProcessOutcome
        class Failure(val code: Int?, val error: Exception) : ProcessOutcome
        object Timeout : ProcessOutcome
        object EmptyForeground : ProcessOutcome
    }

    /**
     * process（含一次新客户端重试）：成功置 ever_succeeded；
     * code14 且允许 install 时下载后重试一次；17 置 GMS 不可用；
     * 其余/超时记瞬时退避。重试期间的中间失败不重复计数。
     */
    private suspend fun processWithRetry(
        context: Context,
        source: Bitmap,
        installIfMissing: Boolean,
        afterInstall: Boolean = false
    ): Bitmap? {
        for (attempt in 0..1) {
            when (val outcome = processOnce(source)) {
                is ProcessOutcome.Success -> {
                    saveMlState(
                        context,
                        MlKitStateMachine.onProcessSuccess(loadMlState(context))
                    )
                    return outcome.bitmap
                }
                ProcessOutcome.EmptyForeground -> return null
                ProcessOutcome.Timeout -> {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "ML Kit 抠图超时 ${SEGMENT_TIMEOUT_MS}ms，转下一级",
                        null
                    )
                    saveMlState(
                        context,
                        MlKitStateMachine.onProcessFailure(
                            loadMlState(context), null, System.currentTimeMillis()
                        ).first
                    )
                    return null
                }
                is ProcessOutcome.Failure -> {
                    val code = outcome.code
                    AppErrorLog.record(
                        "饮食贴纸",
                        "ML Kit 抠图失败 attempt=$attempt code=$code " +
                            "${outcome.error.message}",
                        if (code == MlKitCooldown.SERVICE_INVALID) null else outcome.error
                    )
                    if (code == MlKitCooldown.MODEL_NOT_DOWNLOADED &&
                        installIfMissing && !afterInstall
                    ) {
                        // 仅 process code14（或 areModules 明确 false）才 install
                        return if (installModule(context)) {
                            processWithRetry(
                                context, source,
                                installIfMissing = false, afterInstall = true
                            )
                        } else {
                            null
                        }
                    }
                    val retryable = code != MlKitCooldown.SERVICE_INVALID &&
                        code != MlKitCooldown.MODEL_NOT_DOWNLOADED
                    if (attempt == 0 && retryable) {
                        delay(1_500L)
                        continue
                    }
                    saveMlState(
                        context,
                        MlKitStateMachine.onProcessFailure(
                            loadMlState(context), code, System.currentTimeMillis()
                        ).first
                    )
                    return null
                }
            }
        }
        return null
    }

    private suspend fun processOnce(source: Bitmap): ProcessOutcome {
        val segmenter = createSegmenter()
            ?: return ProcessOutcome.Failure(null, IllegalStateException("ML Kit 客户端创建失败"))
        try {
            val result = withTimeoutOrNull(SEGMENT_TIMEOUT_MS) {
                suspendCancellableCoroutine<SubjectSegmentationResult> { cont ->
                    segmenter.process(InputImage.fromBitmap(source, 0))
                        .addOnSuccessListener { r -> if (cont.isActive) cont.resume(r) }
                        .addOnFailureListener { e ->
                            if (cont.isActive) cont.resumeWithException(e)
                        }
                        .addOnCanceledListener { if (cont.isActive) cont.cancel() }
                }
            } ?: return ProcessOutcome.Timeout
            val foreground = result.foregroundBitmap
            if (foreground == null || alphaBounds(foreground) == null) {
                AppErrorLog.record(
                    "饮食贴纸",
                    "ML Kit 没分出前景（foregroundBitmap=" +
                        "${if (foreground == null) "null" else "全透明"}），转下一级",
                    null
                )
                foreground?.recycle()
                return ProcessOutcome.EmptyForeground
            }
            return ProcessOutcome.Success(foreground)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ProcessOutcome.Failure((e as? MlKitException)?.errorCode, e)
        } finally {
            runCatching { segmenter.close() }
        }
    }

    /**
     * 显式请求 GMS 下载分割模型（单飞：并发只发一次，其余等锁后复查
     * areModulesAvailable）。等 STATE_COMPLETED 才算装完；
     * 超时/取消 unregisterListener 并记瞬时退避（不再无回调锁 3600s，
     * 后台若下完，下一张图 areModulesAvailable/process 会自然恢复）。
     */
    private suspend fun installModule(context: Context): Boolean = installMutex.withLock {
        val state = loadMlState(context)
        val now = System.currentTimeMillis()
        if (state.gmsUnavailableUntilMs > now || state.cooldownUntilMs > now ||
            MlKitStateMachine.isInstallCoolingDown(state, now)
        ) {
            AppErrorLog.recordThrottled("饮食贴纸", "ML Kit install 跳过：冷却中")
            return@withLock false
        }
        // 等锁期间别人可能已下完：复查明确可用就不重复请求；
        // 复查撞 SERVICE_INVALID 直接置 GMS 不可用，不再发下载请求。
        val recheck = checkModules(context)
        if (recheck.errorCode == MlKitCooldown.SERVICE_INVALID) {
            saveMlState(
                context,
                MlKitStateMachine.onInstallFailure(
                    state, MlKitCooldown.SERVICE_INVALID, System.currentTimeMillis()
                )
            )
            return@withLock false
        }
        if (recheck.available == true) {
            saveMlState(context, MlKitStateMachine.onInstallSuccess(state))
            return@withLock true
        }
        val segmenter = createSegmenter() ?: return@withLock false
        try {
            val client = try {
                ModuleInstall.getClient(context)
            } catch (e: Exception) {
                val statusCode = (e as? ApiException)?.statusCode ?: -1
                saveMlState(
                    context,
                    MlKitStateMachine.onInstallFailure(state, statusCode, now)
                )
                AppErrorLog.record(
                    "饮食贴纸",
                    "GMS 模块服务不可用，下载请求未发出：statusCode=$statusCode ${e.message}",
                    if (statusCode == MlKitCooldown.SERVICE_INVALID) null else e
                )
                return@withLock false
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
            var listenerRef: InstallStatusListener? = null
            val done = try {
                withTimeoutOrNull(MODULE_INSTALL_TIMEOUT_MS) {
                    suspendCancellableCoroutine<Boolean> { cont ->
                        val listener = object : InstallStatusListener {
                            override fun onInstallStatusUpdated(
                                update: ModuleInstallStatusUpdate
                            ) {
                                val installState = update.installState
                                val prevState = lastState.getAndSet(installState)
                                lastErrorCode.set(update.errorCode)
                                val progress = update.progressInfo?.let { info ->
                                    if (info.totalBytesToDownload > 0) {
                                        (info.bytesDownloaded * 100 /
                                            info.totalBytesToDownload).toInt()
                                    } else {
                                        -1
                                    }
                                } ?: -1
                                val prevPct = lastProgressPct.getAndSet(progress)
                                if (installState != prevState ||
                                    (progress >= 0 && progress / 25 != prevPct / 25)
                                ) {
                                    AppErrorLog.record(
                                        "饮食贴纸",
                                        "ML Kit 模型下载状态 state=$installState" +
                                            " errorCode=${update.errorCode} progress=$progress%",
                                        null
                                    )
                                }
                                when (installState) {
                                    InstallState.STATE_COMPLETED -> {
                                        client.unregisterListener(this)
                                        AppErrorLog.record(
                                            "饮食贴纸", "ML Kit 分割模型下载完成，开始抠图", null
                                        )
                                        if (cont.isActive) cont.resume(true)
                                    }
                                    InstallState.STATE_FAILED,
                                    InstallState.STATE_CANCELED -> {
                                        client.unregisterListener(this)
                                        AppErrorLog.record(
                                            "饮食贴纸",
                                            "ML Kit 模型下载失败 state=$installState" +
                                                " errorCode=${update.errorCode}，转下一级",
                                            null
                                        )
                                        if (cont.isActive) cont.resume(false)
                                    }
                                    else -> Unit
                                }
                            }
                        }
                        listenerRef = listener
                        cont.invokeOnCancellation {
                            runCatching { client.unregisterListener(listener) }
                        }
                        val request = ModuleInstallRequest.newBuilder()
                            .addApi(segmenter)
                            .setListener(listener)
                            .build()
                        client.installModules(request)
                            .addOnSuccessListener { response ->
                                if (response.areModulesAlreadyInstalled()) {
                                    client.unregisterListener(listener)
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
                                lastErrorCode.set(statusCode)
                                AppErrorLog.record(
                                    "饮食贴纸",
                                    "ML Kit 模型下载请求失败 statusCode=$statusCode" +
                                        " ${e.message}，转下一级",
                                    if (statusCode == MlKitCooldown.SERVICE_INVALID) null else e
                                )
                                if (cont.isActive) cont.resume(false)
                            }
                    }
                }
            } finally {
                // 超时/取消/终态后统一注销，不留悬挂监听
                listenerRef?.let { runCatching { client.unregisterListener(it) } }
            }
            if (done == true) {
                saveMlState(
                    context,
                    MlKitStateMachine.onInstallSuccess(loadMlState(context))
                )
                true
            } else {
                val code = lastErrorCode.get().takeIf { it != 0 }
                saveMlState(
                    context,
                    MlKitStateMachine.onInstallFailure(
                        loadMlState(context), code, System.currentTimeMillis()
                    )
                )
                if (done == null) {
                    AppErrorLog.record(
                        "饮食贴纸",
                        "ML Kit 模型下载超时 ${MODULE_INSTALL_TIMEOUT_MS}ms 未完成" +
                            " lastState=${lastState.get()} errorCode=${lastErrorCode.get()}" +
                            " progress=${lastProgressPct.get()}%，已注销监听并记退避冷却，" +
                            "本次转下一级",
                        null
                    )
                }
                false
            }
        } finally {
            runCatching { segmenter.close() }
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T =
        suspendCancellableCoroutine<T> { cont ->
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
        val cleanedAlpha = cleanCutoutAlpha(
            repairCutoutAlpha(rawAlpha, width, height),
            width, height, keepShareOfLargest = 0.20f
        )
        val sourcePixels = IntArray(width * height)
        source.getPixels(sourcePixels, 0, width, 0, 0, width, height)
        val alpha = finalizeCutoutAlpha(
            completeRoundBowlRim(
                recoverLightRim(cleanedAlpha, sourcePixels, width, height),
                sourcePixels, width, height
            ), width, height, offlineStrict = true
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
        val outPixels = IntArray(width * height) { i ->
            (alpha[i].coerceIn(0, 255) shl 24) or (sourcePixels[i] and 0x00FFFFFF)
        }
        val foreground = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        foreground.setPixels(outPixels, 0, width, 0, 0, width, height)
        try {
            val sticker = buildCutoutSticker(foreground) ?: return null
            AppErrorLog.record("饮食贴纸", "U2Netp 离线抠图完成", null)
            return BuiltSticker(
                sticker, Kind.U2NETP, touch,
                maskAlpha = alpha, maskWidth = width, maskHeight = height
            )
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
            val repairedAlpha = finalizeCutoutAlpha(
                completeRoundBowlRim(
                    recoverLightRim(
                        repairCutoutAlpha(mask.alpha, width, height),
                        pixels, width, height
                    ), pixels, width, height
                ), width, height, offlineStrict = true
            )
            offlineEggRejectReason(repairedAlpha, width, height)?.let { reason ->
                AppErrorLog.record(
                    "饮食贴纸", "离线抠图前景未过质量门控：$reason，降级整图", null
                )
                if (scaled !== source) scaled.recycle()
                return null
            }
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
                return sticker?.let {
                    BuiltSticker(
                        it, Kind.OFFLINE_CUTOUT, touch,
                        maskAlpha = repairedAlpha,
                        maskWidth = width, maskHeight = height
                    )
                }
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
     * 描边宽约长边的 3.2%，512 图约 16px（2026-12-28 加粗模切边：
     * 细边压不住轮廓微小凹凸，粗边配合剪影平滑呈饱满模切感）。
     * 2 倍超采样绘制再缩回（2026-12-28 白边锯齿）：掩码 alpha 是
     * 硬边、偏移叠画把台阶原样放大成锯齿白边；超采样后缩回，
     * 白边外沿和主体边缘都带一圈抗锯齿过渡，不再是像素台阶。
     * 描边剪影先平滑去毛刺（同日白边毛刺，与渲染层
     * smoothStickerSilhouette 同一口径）：掩码边缘的细小毛刺和
     * 孤立碎点不再被白边放大成小耳朵，主体轻裁碎渣后盖正中。
     */
    internal fun addWhiteOutline(subject: Bitmap): Bitmap {
        val border = max(8, (max(subject.width, subject.height) * 0.032f).toInt())
        val outW = subject.width + border * 2
        val outH = subject.height + border * 2
        val subjectPixels = IntArray(subject.width * subject.height)
        subject.getPixels(
            subjectPixels, 0, subject.width, 0, 0, subject.width, subject.height
        )
        val trimmedPixels =
            trimSubjectToSilhouette(subjectPixels, subject.width, subject.height)
        val trimmed = Bitmap.createBitmap(
            subject.width, subject.height, Bitmap.Config.ARGB_8888
        )
        trimmed.setPixels(
            trimmedPixels, 0, subject.width, 0, 0, subject.width, subject.height
        )
        val mask = smoothSilhouetteBitmap(subjectPixels, subject.width, subject.height)
        val ss = 2
        val big = Bitmap.createBitmap(outW * ss, outH * ss, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(big)
        canvas.scale(ss.toFloat(), ss.toFloat())
        val silhouette = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        }
        val steps = 48
        for (i in 0 until steps) {
            val angle = 2.0 * Math.PI * i / steps
            val dx = border + (cos(angle) * border).toFloat()
            val dy = border + (sin(angle) * border).toFloat()
            canvas.drawBitmap(mask, dx, dy, silhouette)
        }
        canvas.drawBitmap(trimmed, border.toFloat(), border.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
        trimmed.recycle()
        mask.recycle()
        val out = Bitmap.createScaledBitmap(big, outW, outH, true)
        if (out !== big) big.recycle()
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

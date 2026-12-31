package com.qingji.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.qingji.app.data.sticker.pruneSmallComponents
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.util.AppErrorLog
import java.io.File
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 贴纸描边样式（设置 → 主题与外观 → 贴纸描边，5 档）。
 *
 * 贴纸 PNG 里烘焙的是规范细白描边（生成器默认，见
 * FoodStickerGenerator 的 bakeOutline 参数）；样式不在生成时决定，
 * 而是渲染时统一变换：先把烘焙白边剥掉拿到主体，再按当前档位
 * 重描/加阴影/不描。这样切换设置后旧贴纸立刻全档生效，
 * 不用重抠、不用改库。细白档也剥边重描（2026-12-28 白边
 * 锯齿）：旧烘焙边是硬 alpha 台阶，直显就是锯齿；剥掉后
 * 超采样重描，存量贴纸不用重抠也平滑。拍立得方图例外，
 * 细白档保持白卡原样。
 */
enum class StickerOutlineStyle(val key: String, val label: String) {
    NONE("none", "无描边"),
    THIN_WHITE("thin_white", "细白"),
    THICK_WHITE("thick_white", "粗白"),
    THEME("theme", "主题色"),
    SHADOW("shadow", "阴影");

    companion object {
        /** 非法/未存值回落细白（与烘焙原样一致，老用户升级观感不变）。 */
        fun fromKey(key: String?): StickerOutlineStyle =
            entries.firstOrNull { it.key == key } ?: THIN_WHITE
    }
}

/** 描边宽占主体长边的比例；无描边/阴影为 0（阴影另算留白）。 */
internal fun stickerOutlineFraction(style: StickerOutlineStyle): Float = when (style) {
    StickerOutlineStyle.NONE, StickerOutlineStyle.SHADOW -> 0f
    // 细白加粗到 3.2%（2026-12-28 模切边）：旧 1.6% 细边
    // 压不住轮廓微小凹凸，粗边配合剪影平滑呈饱满模切感；
    // 与生成器烘焙口径一致，粗白/主题色同步上调保持档差。
    StickerOutlineStyle.THIN_WHITE -> 0.032f
    StickerOutlineStyle.THICK_WHITE -> 0.055f
    StickerOutlineStyle.THEME -> 0.04f
}

/** 描边宽（px）：按主体长边比例，至少 2px；512 主体细白约 16px。 */
internal fun stickerOutlineWidthPx(style: StickerOutlineStyle, longEdgePx: Int): Int {
    val fraction = stickerOutlineFraction(style)
    if (fraction <= 0f || longEdgePx <= 0) return 0
    return max(2, (longEdgePx * fraction).toInt())
}

/**
 * 方图降级（没贴纸的实拍图）在各档下的描边宽（dp）：
 * 细白与旧口径一致（内容边长 4.5%、封顶 4dp），粗白/主题色按比例加宽，
 * 无描边/阴影为 0（阴影档靠投影区分，不描边）。
 */
internal fun stickerSquareBorderDp(style: StickerOutlineStyle, contentDp: Float): Float =
    when (style) {
        StickerOutlineStyle.NONE, StickerOutlineStyle.SHADOW -> 0f
        StickerOutlineStyle.THIN_WHITE -> (contentDp * 0.045f).coerceIn(1.5f, 4f)
        StickerOutlineStyle.THICK_WHITE -> (contentDp * 0.10f).coerceIn(3f, 9f)
        StickerOutlineStyle.THEME -> (contentDp * 0.07f).coerceIn(2f, 6.5f)
    }

/** 近白色：烘焙白边是纯白，只容抗锯齿混色的一点偏差，防误剥浅色食物。 */
internal fun isNearWhitePixel(pixel: Int): Boolean {
    val r = (pixel shr 16) and 0xFF
    val g = (pixel shr 8) and 0xFF
    val b = pixel and 0xFF
    val lo = min(r, min(g, b))
    val hi = max(r, max(g, b))
    return lo >= 232 && hi - lo <= 18
}

/**
 * 剥掉烘焙白边，返回新像素阵列（无白边可剥时原样返回入参）。
 *
 * 判据：贴着透明/画布外的边界像素绝大多数是近白色，才认定有烘焙白边
 * （抠图贴纸与降级方图都是整圈白边）；主体本身贴边且非白的图
 * （将来若改无烘焙生成）直接原样返回，不误吃食物边缘。
 *
 * 剥法：从透明区（及画布外）向内洪泛，只穿近白色像素，且深度封顶——
 * 抠图白边约长边 3.2%（旧贴纸 1.6%），封顶 4.2% 只多剥一点抗锯齿边，白色食物
 * （米饭/蛋清）连着白边也最多被啃掉这点深度；降级方图白环约 5.9%
 * 且几乎全图不透明，单独放宽到 7%。
 */
internal fun stripBakedWhiteOutline(pixels: IntArray, width: Int, height: Int): IntArray {
    if (width <= 0 || height <= 0 || pixels.size < width * height) return pixels
    fun alphaAt(x: Int, y: Int): Int =
        if (x !in 0 until width || y !in 0 until height) 0
        else (pixels[y * width + x] ushr 24) and 0xFF

    var boundary = 0
    var whiteBoundary = 0
    var opaque = 0
    for (y in 0 until height) {
        for (x in 0 until width) {
            val p = pixels[y * width + x]
            if (((p ushr 24) and 0xFF) <= 16) continue
            opaque++
            if (alphaAt(x - 1, y) <= 16 || alphaAt(x + 1, y) <= 16 ||
                alphaAt(x, y - 1) <= 16 || alphaAt(x, y + 1) <= 16
            ) {
                boundary++
                if (isNearWhitePixel(p)) whiteBoundary++
            }
        }
    }
    if (boundary == 0 || whiteBoundary.toFloat() / boundary < 0.5f) return pixels

    val longEdge = max(width, height)
    val squareLike = opaque.toFloat() / (width * height) >= 0.9f
    val maxDepth = if (squareLike) {
        max(6, (longEdge * 0.07f).toInt())
    } else {
        max(5, (longEdge * 0.042f).toInt())
    }

    // BFS：depth -1 未访；透明像素深度 0 作种子，画布外等同透明，
    // 所以贴边的近白像素（方图白环贴满画布边）深度 1 入队。
    val depth = IntArray(width * height) { -1 }
    val queue = IntArray(width * height)
    var head = 0
    var tail = 0
    fun enqueue(index: Int, d: Int) {
        if (depth[index] >= 0) return
        depth[index] = d
        queue[tail++] = index
    }
    for (y in 0 until height) {
        for (x in 0 until width) {
            val i = y * width + x
            val a = (pixels[i] ushr 24) and 0xFF
            when {
                a <= 16 -> enqueue(i, 0)
                (x == 0 || y == 0 || x == width - 1 || y == height - 1) &&
                    isNearWhitePixel(pixels[i]) -> enqueue(i, 1)
            }
        }
    }
    val stripped = BooleanArray(width * height)
    while (head < tail) {
        val i = queue[head++]
        val d = depth[i]
        val x = i % width
        val y = i / width
        if (d > 0) stripped[i] = true
        if (d >= maxDepth) continue
        // 四邻：只穿近白色不透明像素
        if (x > 0) visitNeighbor(pixels, i - 1) { enqueue(it, d + 1) }
        if (x < width - 1) visitNeighbor(pixels, i + 1) { enqueue(it, d + 1) }
        if (y > 0) visitNeighbor(pixels, i - width) { enqueue(it, d + 1) }
        if (y < height - 1) visitNeighbor(pixels, i + width) { enqueue(it, d + 1) }
    }
    if (stripped.none { it }) return pixels
    val out = pixels.copyOf()
    for (i in out.indices) if (stripped[i]) out[i] = 0
    return out
}

private inline fun visitNeighbor(
    pixels: IntArray,
    index: Int,
    enqueue: (Int) -> Unit
) {
    val p = pixels[index]
    if (((p ushr 24) and 0xFF) > 16 && isNearWhitePixel(p)) enqueue(index)
}

/** 不透明像素包围盒 [left, top, rightExclusive, bottomExclusive]；全透明返回 null。 */
internal fun stickerAlphaBounds(pixels: IntArray, width: Int, height: Int): IntArray? {
    var left = width
    var top = height
    var right = -1
    var bottom = -1
    for (y in 0 until height) {
        val row = y * width
        for (x in 0 until width) {
            if (((pixels[row + x] ushr 24) and 0xFF) > 16) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
    }
    if (right < 0) return null
    return intArrayOf(left, top, right + 1, bottom + 1)
}

/**
 * 贴纸剪影平滑（2026-12-28 白边毛刺）：抠图掩码边缘常带 1–6px 的
 * 细小毛刺、凸耳朵和孤立碎点，白描边沿剪影膨胀会把它们原样放大
 * 成锯齿。描边前先把 alpha 剪影平滑一遍：可分离盒子模糊
 * （水平+垂直）跑 2 遍近似高斯，孤立碎点/细毛刺被平均拉到阈值
 * 以下消失，小凹缺被拉平；再重新阈值化并带 1px 抗锯齿过渡，
 * 轮廓呈顺滑的模切贴纸边。只动 alpha 形状，不碰任何颜色规则，
 * 存量贴纸靠渲染层（及缓存键版本）直接生效，不用重抠。
 *
 * [radius] 由调用方按主体长边算：`(长边 * 0.008).coerceIn(3, 8)`。
 * [threshold] 默认 128 给描边剪影用；裁主体碎渣时传更低的阈值
 * （如 92）让裁切轮廓比描边剪影略外扩一圈，细勺柄不被啃细。
 * 安全保护：原图无前景、或平滑后前景面积异常（消失/暴涨）时
 * 回退原 alpha，绝不把主体平滑没了。
 */
internal fun smoothStickerSilhouette(
    alpha: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    threshold: Int = 128
): IntArray {
    if (width <= 0 || height <= 0 || alpha.size < width * height || radius <= 0) {
        return alpha
    }
    val originalForeground = alpha.count { it >= 128 }
    if (originalForeground == 0) return alpha
    var blurred = alpha
    repeat(3) { blurred = boxBlurAlpha(blurred, width, height, radius) }
    val out = IntArray(width * height)
    for (i in out.indices) {
        out[i] = ((blurred[i] - (threshold - 32)) * 255 / 64).coerceIn(0, 255)
    }
    val smoothedForeground = out.count { it >= 128 }
    if (smoothedForeground == 0 ||
        smoothedForeground < originalForeground / 2 ||
        smoothedForeground > originalForeground * 8 / 5
    ) {
        return alpha
    }
    return out
}

/**
 * 可分离盒子模糊一遍（水平 1D + 垂直 1D），滑动窗口 O(n)。
 * 画布外按透明（0）算且除数恒为窗口宽：贴边碎点同样被拉低，
 * 直边轮廓的阈值交点仍落在原边缘附近，不整体缩水。
 */
private fun boxBlurAlpha(
    src: IntArray,
    width: Int,
    height: Int,
    radius: Int
): IntArray {
    val window = radius * 2 + 1
    val horizontal = IntArray(width * height)
    for (y in 0 until height) {
        val row = y * width
        var sum = 0
        for (x in 0..min(radius, width - 1)) sum += src[row + x]
        for (x in 0 until width) {
            horizontal[row + x] = (sum + window / 2) / window
            if (x - radius >= 0) sum -= src[row + x - radius]
            if (x + radius + 1 < width) sum += src[row + x + radius + 1]
        }
    }
    val out = IntArray(width * height)
    for (x in 0 until width) {
        var sum = 0
        for (y in 0..min(radius, height - 1)) sum += horizontal[y * width + x]
        for (y in 0 until height) {
            out[y * width + x] = (sum + window / 2) / window
            if (y - radius >= 0) sum -= horizontal[(y - radius) * width + x]
            if (y + radius + 1 < height) sum += horizontal[(y + radius + 1) * width + x]
        }
    }
    return out
}

/**
 * 主体像素按平滑剪影轻裁：孤立碎点和毛刺尖端（平滑后 alpha 低）
 * 被切掉，主体内部与细勺柄（裁切阈值更低、轮廓略外扩）原样保留。
 * 返回新像素阵列，RGB 不动、只压 alpha。
 */
internal fun trimSubjectToSilhouette(
    subjectPixels: IntArray,
    width: Int,
    height: Int
): IntArray {
    if (width <= 0 || height <= 0 || subjectPixels.size < width * height) {
        return subjectPixels
    }
    val rawAlpha = IntArray(width * height) {
        (subjectPixels[it] ushr 24) and 0xFF
    }
    // 先清孤立碎块/浮空弧条（存量贴纸渲染层治），再平滑轻裁
    val alpha = pruneSmallComponents(rawAlpha, width, height)
    val radius = (max(width, height) * 0.014f).toInt().coerceIn(4, 14)
    val clip = smoothStickerSilhouette(alpha, width, height, radius, threshold = 92)
    val out = subjectPixels.copyOf()
    for (i in out.indices) {
        val a = min(alpha[i], clip[i])
        out[i] = if (a <= 0) 0 else (a shl 24) or (out[i] and 0x00FFFFFF)
    }
    return out
}

/** 平滑剪影的纯色 mask 图（白 + 平滑 alpha），描边/阴影膨胀的输入。 */
internal fun smoothSilhouetteBitmap(
    subjectPixels: IntArray,
    width: Int,
    height: Int
): Bitmap {
    val rawAlpha = IntArray(width * height) {
        (subjectPixels[it] ushr 24) and 0xFF
    }
    val alpha = pruneSmallComponents(rawAlpha, width, height)
    val radius = (max(width, height) * 0.014f).toInt().coerceIn(4, 14)
    val smooth = smoothStickerSilhouette(alpha, width, height, radius)
    val maskPixels = IntArray(width * height) {
        (smooth[it] shl 24) or 0x00FFFFFF
    }
    val mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    mask.setPixels(maskPixels, 0, width, 0, 0, width, height)
    return mask
}

/**
 * 把一张烘焙细白边的贴纸按 [style] 渲染成新 Bitmap。
 * 细白档剥掉旧烘焙边超采样重描同宽细白（治存量锯齿），
 * 拍立得方图（近全不透明）细白档原样返回保白卡。
 * [themeArgb] 只在主题色档用，传当前主题主色。
 */
internal fun renderStickerBitmap(
    source: Bitmap,
    style: StickerOutlineStyle,
    themeArgb: Int
): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    if (style == StickerOutlineStyle.THIN_WHITE) {
        // 拍立得方图近全不透明，细白档保持白卡原样，不剥成描边
        val opaque = pixels.count { ((it ushr 24) and 0xFF) > 16 }
        if (opaque.toFloat() / pixels.size >= 0.9f) return source
    }
    val stripped = stripBakedWhiteOutline(pixels, width, height)
    val bounds = stickerAlphaBounds(stripped, width, height) ?: return source
    val subjectW = bounds[2] - bounds[0]
    val subjectH = bounds[3] - bounds[1]
    val subjectPixels = IntArray(subjectW * subjectH)
    for (y in 0 until subjectH) {
        System.arraycopy(
            stripped, (bounds[1] + y) * width + bounds[0],
            subjectPixels, y * subjectW, subjectW
        )
    }
    // 描边剪影先平滑去毛刺（存量贴纸不用重抠），主体轻裁孤立碎渣；
    // 拍立得方图已在上面细白档原样返回，其余档剥边后主体同口径平滑。
    val trimmedPixels = trimSubjectToSilhouette(subjectPixels, subjectW, subjectH)
    val subject = Bitmap.createBitmap(subjectW, subjectH, Bitmap.Config.ARGB_8888)
    subject.setPixels(trimmedPixels, 0, subjectW, 0, 0, subjectW, subjectH)
    val mask = smoothSilhouetteBitmap(subjectPixels, subjectW, subjectH)

    val longEdge = max(subjectW, subjectH)
    val pad = when (style) {
        StickerOutlineStyle.SHADOW -> max(6, (longEdge * 0.06f).toInt())
        StickerOutlineStyle.NONE -> max(1, (longEdge * 0.008f).toInt())
        else -> stickerOutlineWidthPx(style, longEdge)
    }
    val outW = subjectW + pad * 2
    val outH = subjectH + pad * 2
    // 2 倍超采样绘制再缩回（白边锯齿）：偏移叠画的硬台阶在
    // 缩回时变成抗锯齿过渡。阴影档已有模糊，保持 1 倍。
    val ss = if (style == StickerOutlineStyle.SHADOW) 1 else 2
    val big = Bitmap.createBitmap(outW * ss, outH * ss, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(big)
    if (ss > 1) canvas.scale(ss.toFloat(), ss.toFloat())
    when (style) {
        StickerOutlineStyle.NONE -> Unit
        StickerOutlineStyle.SHADOW -> {
            // 主体剪影染半透明黑 + 模糊 + 下偏，贴纸浮起来的投影感
            val shadowPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(
                    0x66000000, PorterDuff.Mode.SRC_IN
                )
                maskFilter = BlurMaskFilter(pad * 0.7f, BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawBitmap(mask, pad.toFloat(), pad + pad * 0.45f, shadowPaint)
        }
        else -> {
            // 与生成器同法：平滑剪影染描边色沿一圈偏移叠画（膨胀），主体盖正中
            val color = if (style == StickerOutlineStyle.THEME) {
                themeArgb
            } else {
                android.graphics.Color.WHITE
            }
            val silhouette = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            }
            val steps = 48
            for (i in 0 until steps) {
                val angle = 2.0 * Math.PI * i / steps
                val dx = pad + (cos(angle) * pad).toFloat()
                val dy = pad + (sin(angle) * pad).toFloat()
                canvas.drawBitmap(mask, dx, dy, silhouette)
            }
        }
    }
    canvas.drawBitmap(
        subject, pad.toFloat(), pad.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG)
    )
    subject.recycle()
    mask.recycle()
    if (ss == 1) return big
    val out = Bitmap.createScaledBitmap(big, outW, outH, true)
    if (out !== big) big.recycle()
    return out
}

/**
 * 渲染结果缓存：键含文件路径/修改时间/大小/档位（主题色档再含主题色），
 * 切档或换主题色自动 miss 重渲，旧贴纸文件本身不动。
 * 上限 16MB，贴纸长边 512 一张约 1MB，够日历/贴纸堆一屏复用。
 */
private object StickerOutlineCache {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            max(1, value.byteCount / 1024)
    }

    fun key(file: File, style: StickerOutlineStyle, themeArgb: Int): String =
        // smooth4：轮廓平滑加强（半径/遍数/过渡带），圆润去多边形棱角，旧缓存渲染作废，
        // 存量贴纸装包后立刻按新轮廓重渲，不用清数据、不用重抠。
        "${file.absolutePath}|${file.lastModified()}|${file.length()}|${style.key}" +
            (if (style == StickerOutlineStyle.THEME) "|$themeArgb" else "") +
            "|smooth4"

    fun get(key: String): Bitmap? = cache.get(key)

    fun put(key: String, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }
}

/**
 * 贴纸图共用渲染件：所有贴纸出现处（首页时间轴/日历/贴纸堆/详情/
 * 小票/等待页）都走这里，描边档位读全局设置一处生效。
 * [styleOverride] 只给设置页预览逐档展示用，业务处不传。
 */
/** 采样解码：maxPx>0 时按 2 的幂采样到接近目标边长再精确缩放。 */
internal fun decodeSampled(path: String, maxPx: Int): android.graphics.Bitmap? {
    if (maxPx <= 0) return BitmapFactory.decodeFile(path)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
    val bmp = BitmapFactory.decodeFile(
        path, BitmapFactory.Options().apply { inSampleSize = sample }
    ) ?: return null
    val longest = maxOf(bmp.width, bmp.height)
    if (longest <= maxPx) return bmp
    val scale = maxPx.toFloat() / longest
    val scaled = android.graphics.Bitmap.createScaledBitmap(
        bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
        (bmp.height * scale).toInt().coerceAtLeast(1), true
    )
    if (scaled !== bmp) bmp.recycle()
    return scaled
}

@Composable
fun StickerOutlineImage(
    file: File,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    styleOverride: StickerOutlineStyle? = null,
    /** >0 时采样解码封顶边长（贴纸堆小图用，避免全尺寸纹理旋转）。 */
    maxDecodePx: Int = 0
) {
    val settings = LocalAppSettings.current
    val style = styleOverride ?: StickerOutlineStyle.fromKey(settings.stickerOutlineStyle)
    // 细白档也走渲染缓存：剥旧烘焙锯齿边、超采样重描；
    // 处理中/失败先显原图，不留空白（见下方回落）。
    val themeArgb = QingJiGreen.toArgb()
    val cacheKey = remember(file.absolutePath, style, themeArgb) {
        StickerOutlineCache.key(file, style, themeArgb) + "|" + maxDecodePx
    }
    var rendered by remember(cacheKey) {
        mutableStateOf(StickerOutlineCache.get(cacheKey))
    }
    LaunchedEffect(cacheKey) {
        if (rendered == null) {
            rendered = withContext(Dispatchers.Default) {
                runCatching {
                    val source = decodeSampled(file.absolutePath, maxDecodePx)
                        ?: error("贴纸文件打不开")
                    val result = renderStickerBitmap(source, style, themeArgb)
                    if (result !== source) source.recycle()
                    result
                }.onFailure { e ->
                    if (e !is kotlinx.coroutines.CancellationException) {
                        AppErrorLog.record(
                            "饮食贴纸", "贴纸描边渲染失败，回落原图：${e.message}", e
                        )
                    }
                }.getOrNull()?.also { StickerOutlineCache.put(cacheKey, it) }
            }
        }
    }
    val bitmap = rendered
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        // 处理中/失败先显原图（细白），不留空白槽
        AsyncImage(
            model = file,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    }
}

/**
 * 设置页预览小图：合成一张带烘焙细白边的示例贴纸（橙色圆果 + 绿叶），
 * 走与真实贴纸完全相同的 [renderStickerBitmap] 管线逐档渲染，
 * 预览所见即各档实际效果，不另画一套示意。
 */
@Composable
fun StickerOutlinePreview(style: StickerOutlineStyle, modifier: Modifier = Modifier) {
    val themeArgb = QingJiGreen.toArgb()
    val bitmap = remember(style, themeArgb) {
        val sample = buildStickerPreviewSample()
        try {
            renderStickerBitmap(sample, style, themeArgb)
        } finally {
            if (style != StickerOutlineStyle.THIN_WHITE) sample.recycle()
        }
    }
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier
    )
}

/** 示例贴纸：透明底 + 烘焙细白边 + 主体，和生成器产物同构。 */
private fun buildStickerPreviewSample(): Bitmap {
    val size = 160
    val subject = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(subject)
    val fruit = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2994A.toInt() }
    canvas.drawCircle(size / 2f, size / 2f + 8f, size * 0.34f, fruit)
    val leaf = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF299D76.toInt() }
    canvas.save()
    canvas.rotate(-30f, size / 2f + 14f, size * 0.16f)
    canvas.drawOval(
        size / 2f - 4f, size * 0.08f, size / 2f + 34f, size * 0.24f, leaf
    )
    canvas.restore()
    // 烘焙细白边：同生成器口径（长边 3.2%）
    val border = max(2, (size * 0.032f).toInt())
    val out = Bitmap.createBitmap(size + border * 2, size + border * 2, Bitmap.Config.ARGB_8888)
    val outCanvas = Canvas(out)
    val silhouette = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(
            android.graphics.Color.WHITE, PorterDuff.Mode.SRC_IN
        )
    }
    val steps = 24
    for (i in 0 until steps) {
        val angle = 2.0 * Math.PI * i / steps
        outCanvas.drawBitmap(
            subject,
            border + (cos(angle) * border).toFloat(),
            border + (sin(angle) * border).toFloat(),
            silhouette
        )
    }
    outCanvas.drawBitmap(
        subject, border.toFloat(), border.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG)
    )
    subject.recycle()
    return out
}

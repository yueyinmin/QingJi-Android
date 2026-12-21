package com.qingji.app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.qingji.app.data.prefs.QingJiSettings
import com.qingji.app.ui.theme.BackgroundContrast
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiThemeState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 自定义背景层（2026-12-20 mulin 选纯黑 A 版时一并定）：
 * 浅/深各一张图、蒙版不透明度浅/深各记一份，深浅切换两图交叉淡入 +
 * 新图 1.06→1 缓慢落定，蒙版颜色同步动画，不出现图动了字跳一下。
 * 没设当前模式的图时只铺页面底色（深色即纯黑），与旧行为一致。
 * 图片本体在 filesDir/backgrounds，只存相对文件名；不进备份。
 */
const val BACKGROUND_DIR = "backgrounds"

fun backgroundFile(context: android.content.Context, fileName: String): File? {
    if (fileName.isBlank()) return null
    // 只认相对文件名，防存进来的值带路径分隔符指到别处。
    val safe = File(fileName).name
    if (safe.isBlank()) return null
    val file = File(File(context.filesDir, BACKGROUND_DIR), safe)
    return file.takeIf { it.exists() && it.length() > 0 }
}

@Composable
fun CustomBackgroundLayer(settings: QingJiSettings, dark: Boolean) {
    val context = LocalContext.current
    val fileName = if (dark) settings.backgroundDarkFile else settings.backgroundLightFile
    val maskPct = if (dark) settings.backgroundMaskDark else settings.backgroundMaskLight

    // 切换动画：保留上一张图淡出，新图淡入并缩放落定；换图/清图/切深浅共用。
    var previous by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf(fileName) }
    var shownDark by remember { mutableStateOf(dark) }
    LaunchedEffect(fileName, dark) {
        if (fileName != shown || dark != shownDark) {
            previous = shown
            shown = fileName
            shownDark = dark
            delay(520)
            previous = null
        }
    }
    // 淡入靠 key 变化重启的动画值：
    var fade by remember(shown, shownDark) { mutableStateOf(0f) }
    LaunchedEffect(shown, shownDark) {
        fade = 0f
        // 下一帧再置 1，animateFloatAsState 才会从 0 补间过去。
        delay(16)
        fade = 1f
    }
    val fadeAnim by animateFloatAsState(
        targetValue = fade,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "customBackgroundAlpha"
    )
    val scaleAnim = 1.06f - 0.06f * fadeAnim

    val maskTarget = if (dark) {
        Color.Black.copy(alpha = maskPct / 100f)
    } else {
        Color(0xFFF7FAF8).copy(alpha = maskPct / 100f)
    }
    // 亮度采样：日期/周条/一句话与状态栏/导航栏图标都直接压在图上，
    // 深浅按采样结果选，花壁纸再给局部蒙版（见 BackgroundContrast）。
    val configuration = LocalConfiguration.current
    val screenAspect = configuration.screenWidthDp.toFloat() /
        configuration.screenHeightDp.toFloat().coerceAtLeast(1f)
    LaunchedEffect(fileName, dark, maskPct, screenAspect) {
        if (fileName.isBlank()) {
            QingJiThemeState.applyBackgroundContrast(null, 0f, null, null)
        } else {
            val sampled = withContext(Dispatchers.IO) {
                sampleBackgroundContrast(context, fileName, dark, maskPct, screenAspect)
            }
            if (sampled != null) {
                QingJiThemeState.applyBackgroundContrast(
                    sampled.top.darkText, sampled.top.scrimAlpha,
                    sampled.statusBarDarkText, sampled.navBarDarkText
                )
            } else {
                // 图文件缺失/损坏时背景层实际只剩页面底色+蒙版，
                // 文字与系统栏图标都回主题口径，不留上一张图的旧结论。
                QingJiThemeState.applyBackgroundContrast(null, 0f, null, null)
            }
        }
    }

    val maskColor by animateColorAsState(
        targetValue = maskTarget,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "customBackgroundMask"
    )

    Box(modifier = Modifier.fillMaxSize().background(PageBackground)) {
        val prev = previous
        if (prev != null && prev.isNotBlank()) {
            BackgroundImage(fileName = prev, alpha = 1f - fadeAnim, scale = 1f)
        }
        if (shown.isNotBlank()) {
            BackgroundImage(
                fileName = shown,
                alpha = if (prev == null && fadeAnim >= 1f) 1f else fadeAnim,
                scale = scaleAnim
            )
            Box(modifier = Modifier.fillMaxSize().background(maskColor))
        }
    }
}

@Composable
private fun BackgroundImage(fileName: String, alpha: Float, scale: Float) {
    val context = LocalContext.current
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null, fileName
    ) {
        value = withContext(Dispatchers.IO) {
            val file = backgroundFile(context, fileName) ?: return@withContext null
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) {
                    sample *= 2
                }
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val image = bitmap ?: return
    Image(
        bitmap = image,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                this.alpha = alpha.coerceIn(0f, 1f)
                scaleX = scale
                scaleY = scale
            }
    )
}


private data class SampledBackgroundContrast(
    /** 顶部文字区（上 34%）决策：日期/周条/一句话深浅字 + 局部蒙版 */
    val top: BackgroundContrast.Decision,
    /** 状态栏条带（最上 5%）是否偏亮到该用深图标 */
    val statusBarDarkText: Boolean,
    /** 导航栏条带（最下 5%）是否偏亮到该用深图标 */
    val navBarDarkText: Boolean
)

/**
 * 一次解码采样三处亮度分布：顶部文字区（上 34%）、状态栏条带（最上 5%）、
 * 导航栏条带（最下 5%）。按 ContentScale.Crop 的裁切关系把屏幕区域映射回
 * 原图，再叠加用户蒙版（浅色近白/深色黑）合成后算相对亮度；
 * 只解码小图网格采样，不常驻大图。失败返回 null，调用方回主题口径。
 */
private fun sampleBackgroundContrast(
    context: android.content.Context,
    fileName: String,
    dark: Boolean,
    maskPct: Int,
    screenAspect: Float
): SampledBackgroundContrast? {
    val file = backgroundFile(context, fileName) ?: return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 160) {
            sample *= 2
        }
        val bitmap = BitmapFactory.decodeFile(
            file.path, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return@runCatching null
        val imgAspect = bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f)
        // Crop：图比屏宽则左右裁，图比屏窄则上下裁（居中）
        val visibleW: Float
        val visibleH: Float
        val offsetX: Float
        val offsetY: Float
        if (imgAspect > screenAspect) {
            visibleH = bitmap.height.toFloat()
            visibleW = visibleH * screenAspect
            offsetX = (bitmap.width - visibleW) / 2f
            offsetY = 0f
        } else {
            visibleW = bitmap.width.toFloat()
            visibleH = visibleW / screenAspect.coerceAtLeast(0.1f)
            offsetX = 0f
            offsetY = (bitmap.height - visibleH) / 2f
        }
        val maskAlpha = (maskPct / 100f).coerceIn(0f, 1f)
        val maskR = if (dark) 0f else 0xF7 / 255f
        val maskG = if (dark) 0f else 0xFA / 255f
        val maskB = if (dark) 0f else 0xF8 / 255f
        val cols = 24
        // 采样屏幕纵向 [startFrac, endFrac) 区域的亮度分布（已合成蒙版）。
        fun collect(startFrac: Float, endFrac: Float, rows: Int): List<Float> {
            val luminances = ArrayList<Float>(cols * rows)
            for (row in 0 until rows) {
                val frac = startFrac + (endFrac - startFrac) * (row + 0.5f) / rows
                val y = (offsetY + visibleH * frac).toInt()
                    .coerceIn(0, bitmap.height - 1)
                for (col in 0 until cols) {
                    val x = (offsetX + visibleW * (col + 0.5f) / cols).toInt()
                        .coerceIn(0, bitmap.width - 1)
                    val px = bitmap.getPixel(x, y)
                    fun blend(channel: Int, mask: Float): Float =
                        (channel / 255f) * (1f - maskAlpha) + mask * maskAlpha
                    luminances += BackgroundContrast.relativeLuminance(
                        blend(android.graphics.Color.red(px), maskR),
                        blend(android.graphics.Color.green(px), maskG),
                        blend(android.graphics.Color.blue(px), maskB)
                    )
                }
            }
            return luminances
        }
        val sampled = SampledBackgroundContrast(
            top = BackgroundContrast.decide(collect(0f, 0.34f, 10)),
            // 系统栏图标没有局部蒙版兜底，只取条带决策的深浅一边
            // （decide 已按最不利百分位比 WCAG 对比度选边）。
            statusBarDarkText = BackgroundContrast.decide(collect(0f, 0.05f, 4)).darkText,
            navBarDarkText = BackgroundContrast.decide(collect(0.95f, 1f, 4)).darkText
        )
        bitmap.recycle()
        sampled
    }.getOrNull()
}

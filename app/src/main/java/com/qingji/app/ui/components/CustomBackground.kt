package com.qingji.app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateColorAsState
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
import androidx.compose.ui.platform.LocalContext
import com.qingji.app.data.prefs.QingJiSettings
import com.qingji.app.ui.theme.PageBackground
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

package com.qingji.app.ui.screen

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import java.io.File
import kotlin.math.roundToInt

/**
 * 重力堆物理：用成熟引擎 dyn4j（纯 Java、BSD-3、无依赖，约 1MB；
 * JBox2D 多年未维护不选）。旧手搓圆碰撞贴底摩擦每帧衰减 18%，
 * 贴纸贴底就被钉死，倾斜也不动（2026-12-25 mulin 真机左摇右晃没用）。
 * 坐标换算：100px = 1m。关静止休眠检测，倾斜立刻响应。
 */
internal class GravityPileWorld(
    widthPx: Float,
    heightPx: Float,
    radiusPx: Float,
    count: Int
) {
    private val scale = 100f
    private val world = org.dyn4j.dynamics.World<org.dyn4j.dynamics.Body>()
    val bodies: List<org.dyn4j.dynamics.Body>

    init {
        world.gravity = org.dyn4j.geometry.Vector2(0.0, -9.8)
        world.settings.isAtRestDetectionEnabled = false
        val w = (widthPx / scale).toDouble()
        val h = (heightPx / scale).toDouble()
        val r = (radiusPx / scale).toDouble()
        // 四面墙（无限质量），dyn4j y 轴向上，渲染时翻转
        fun wall(cx: Double, cy: Double, ww: Double, hh: Double) {
            val b = org.dyn4j.dynamics.Body()
            b.addFixture(org.dyn4j.geometry.Geometry.createRectangle(ww, hh))
            b.translate(cx, cy)
            b.setMass(org.dyn4j.dynamics.MassType.INFINITE)
            world.addBody(b)
        }
        wall(w / 2, -0.05, w + 0.2, 0.1)
        wall(w / 2, h + 0.05, w + 0.2, 0.1)
        wall(-0.05, h / 2, 0.1, h + 0.2)
        wall(w + 0.05, h / 2, 0.1, h + 0.2)
        val perRow = maxOf(1, (widthPx / (radiusPx * 2.05f)).toInt())
        bodies = (0 until count).map { index ->
            val row = index / perRow
            val col = index % perRow
            val body = org.dyn4j.dynamics.Body()
            val fixture = body.addFixture(org.dyn4j.geometry.Geometry.createCircle(r))
            fixture.friction = 0.35
            fixture.restitution = 0.35
            body.translate(
                w - r - col * r * 2.05 - if (row % 2 == 0) 0.0 else r * 0.8,
                r + row * r * 1.8
            )
            body.setMass(org.dyn4j.dynamics.MassType.NORMAL)
            body.linearDamping = 0.05
            body.angularDamping = 0.4
            body.isAtRestDetectionEnabled = false
            world.addBody(body)
            body
        }
    }

    /** gravityX/Y 为屏幕坐标 px/s²（y 向下为正），内部翻转 dyn4j y 轴。 */
    fun step(gravityX: Float, gravityY: Float, dtSeconds: Float) {
        world.gravity = org.dyn4j.geometry.Vector2(
            (gravityX / scale).toDouble(),
            (-gravityY / scale).toDouble()
        )
        world.step(1, dtSeconds.toDouble().coerceIn(0.001, 0.033))
    }

    fun centerPx(index: Int, heightPx: Float): Pair<Float, Float> {
        val tr = bodies[index].transform
        return (tr.translationX * scale).toFloat() to
            (heightPx - tr.translationY * scale).toFloat()
    }

    fun rotationDeg(index: Int): Float =
        (-Math.toDegrees(bodies[index].transform.rotationAngle)).toFloat()
}

/**
 * 近 30 天贴纸堆选材（2026-12-25 mulin 真机定版）：
 * 同一张图片只收一个、只出现一次——按贴纸路径去重，没有贴纸的按原图路径
 * 去重（一图多道菜只进一张，走 emoji），连原图也没有的按菜名去重；
 * 有贴纸优先、最近的优先；封顶 18 张，200dp 堆里 48dp 一张才堆得整齐不溢出。
 * 旧版只去重贴纸路径、其余全量进堆封顶 48，同图重复+溢出就是这么来的。
 */
internal fun gravityPileLogs(
    logs: List<FoodLog>,
    cap: Int = 18,
    fileExists: (String) -> Boolean = { File(it).exists() }
): List<FoodLog> {
    val recentFirst = logs.sortedByDescending { it.createdAt }
    val seen = mutableSetOf<String>()
    val picked = mutableListOf<FoodLog>()
    // 两趟：先贴纸、再 emoji，保证封顶时贴纸不被 emoji 挤掉
    for (stickerPass in listOf(true, false)) {
        for (log in recentFirst) {
            val sticker = log.stickerPath?.takeIf { it.isNotBlank() && fileExists(it) }
            if ((sticker != null) != stickerPass) continue
            // 去重键原图优先：同一张照片多道菜，每道各生成一个贴纸文件，
            // 按贴纸路径去重必然漏（2026-12-25 mulin 真机同图在堆里出现 3 次）。
            // 无原图无贴纸的按 emoji 去重，堆里不重复同一个表情。
            val key = when {
                !log.imagePath.isNullOrBlank() -> "image:${log.imagePath}"
                sticker != null -> "sticker:$sticker"
                else -> "emoji:${com.qingji.app.domain.FoodIcon.emoji(log.foodName)}"
            }
            if (seen.add(key)) picked += log
        }
    }
    return picked.take(cap)
}

/**
 * 贴纸堆自适应（2026-12-25 mulin 定）：数量少大图大表情、靠右下小堆；
 * 数量多缩小限量不溢出。返回 单张尺寸dp to 堆高dp。
 */
internal fun gravityPileLayout(count: Int): Pair<Int, Int> = when {
    count <= 6 -> 64 to 140
    count <= 12 -> 52 to 170
    else -> 42 to 190
}

/**
 * v1.5.7 底部重力贴纸堆：倾斜手机贴纸左右滑动弹跳。
 * 只在饮食日历 Tab 可见时跑传感器+帧循环（切 Tab/退后台暂停，
 * 同水杯离屏口径）；关动效或无加速度计走静态堆叠兜底。
 */
@Composable
fun FoodGravityPile(
    logs: List<FoodLog>,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val items = remember(logs) { gravityPileLogs(logs) }
    val settings = LocalAppSettings.current
    val animationOn = settings.progressAnimation
    SectionCard(modifier = modifier) {
        Text(
            text = s("贴纸堆") + " · " + s("近30天"),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Spacer(Modifier.height(10.dp))
        if (items.isEmpty()) {
            Text(
                text = s("记一餐带照片的饮食，这里会堆起贴纸"),
                fontSize = 13.sp,
                color = TextSecondary
            )
            return@SectionCard
        }
        GravityPileBox(items = items, active = visible && animationOn)
    }
}

@Composable
private fun GravityPileBox(items: List<FoodLog>, active: Boolean) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var gravity by remember { mutableStateOf(0f to 900f) }
    var hasSensor by remember { mutableStateOf(false) }

    DisposableEffect(active) {
        if (!active) return@DisposableEffect onDispose { }
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        hasSensor = sensor != null
        if (manager == null || sensor == null) return@DisposableEffect onDispose { }
        var smoothX = 0f
        var smoothY = 9.8f
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                // 低通滤波防抖；加速度计 x 向右为正、贴纸往左滑，取反
                smoothX += (event.values[0] - smoothX) * 0.18f
                smoothY += (event.values[1] - smoothY) * 0.18f
                gravity = (-smoothX * 220f) to (smoothY * 220f)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { manager.unregisterListener(listener) }
    }

    val (itemSizeDp, pileHeightDp) = gravityPileLayout(items.size)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(pileHeightDp.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceVariant.copy(alpha = 0.45f))
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { pileHeightDp.dp.toPx() }
        val radiusPx = with(density) { (itemSizeDp / 2).dp.toPx() }
        val pileWorld = remember(items.map { it.id }, widthPx) {
            GravityPileWorld(widthPx, heightPx, radiusPx, items.size)
        }
        var frame by remember { mutableStateOf(0L) }
        LaunchedEffect(active, hasSensor, pileWorld) {
            if (!active || !hasSensor) return@LaunchedEffect
            var last = withFrameMillis { it }
            while (true) {
                val now = withFrameMillis { it }
                val dt = (now - last) / 1000f
                last = now
                pileWorld.step(gravity.first, gravity.second, dt)
                frame = now
            }
        }
        // frame 读取触发重组，贴纸位置跟物理走
        val currentFrame = frame
        Box(modifier = Modifier.size(maxWidth, pileHeightDp.dp)) {
            items.forEachIndexed { index, log ->
                if (index >= pileWorld.bodies.size) return@forEachIndexed
                val sizeDp = itemSizeDp
                val (cx, cy) = pileWorld.centerPx(index, heightPx)
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (cx - radiusPx).roundToInt(),
                                (cy - radiusPx).roundToInt()
                            )
                        }
                        .size(sizeDp.dp)
                        .graphicsLayer {
                            rotationZ = pileWorld.rotationDeg(index)
                            // 读 frame 让位置更新被组合感知（静止时不重组）
                            if (currentFrame == Long.MIN_VALUE) alpha = 1f
                        }
                ) {
                    FoodStickerThumb(log = log, sizeDp = sizeDp, emojiIfNoSticker = true)
                }
            }
        }
    }
}

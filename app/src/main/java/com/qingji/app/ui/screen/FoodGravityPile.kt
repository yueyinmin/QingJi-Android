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
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 重力堆里的一张贴纸：圆形碰撞体，坐标为容器内像素（中心点）。 */
internal data class GravityBody(
    val logId: Long,
    var x: Float,
    var y: Float,
    var vx: Float = 0f,
    var vy: Float = 0f,
    val radius: Float
)

/**
 * 重力堆物理步进（纯函数可测）：重力加速 → 移动 → 撞墙反弹摩擦 →
 * 圆-圆碰撞分离+速度交换。静止休眠：速度与重力都很小时直接停，
 * 免得贴纸在底部永远微抖耗电。不引 Box2D，18 张圆碰撞足够。
 */
internal fun stepGravityBodies(
    bodies: List<GravityBody>,
    width: Float,
    height: Float,
    gravityX: Float,
    gravityY: Float,
    dtSeconds: Float
) {
    if (width <= 0f || height <= 0f || dtSeconds <= 0f) return
    val dt = dtSeconds.coerceAtMost(0.033f)
    val restitution = 0.42f
    val wallFriction = 0.82f
    for (body in bodies) {
        body.vx += gravityX * dt
        body.vy += gravityY * dt
        // 空气阻力：倾斜滑动不无限加速
        body.vx *= 0.995f
        body.vy *= 0.995f
        body.x += body.vx * dt
        body.y += body.vy * dt
        // 低速撞击不反弹（静止接触）：贴底的球每帧被重力压进地板，
        // 若照样反弹就永远微抖、进不了休眠。30px/s 以下直接贴住。
        if (body.x < body.radius) {
            body.x = body.radius
            body.vx = if (abs(body.vx) < 30f) 0f else -body.vx * restitution
            body.vy *= wallFriction
        } else if (body.x > width - body.radius) {
            body.x = width - body.radius
            body.vx = if (abs(body.vx) < 30f) 0f else -body.vx * restitution
            body.vy *= wallFriction
        }
        if (body.y < body.radius) {
            body.y = body.radius
            body.vy = if (abs(body.vy) < 30f) 0f else -body.vy * restitution
            body.vx *= wallFriction
        } else if (body.y > height - body.radius) {
            body.y = height - body.radius
            body.vy = if (abs(body.vy) < 30f) 0f else -body.vy * restitution
            body.vx *= wallFriction
        }
        // 静止休眠：贴底且慢就停死，等倾斜把重力带起来再动
        if (abs(body.vx) < 4f && abs(body.vy) < 4f &&
            abs(gravityX) < 60f && body.y >= height - body.radius - 1f
        ) {
            body.vx = 0f
            body.vy = 0f
        }
    }
    // 圆-圆碰撞：重叠就沿连心线各推一半，相对速度沿法线交换（等质量）
    for (i in bodies.indices) {
        for (j in i + 1 until bodies.size) {
            val a = bodies[i]
            val b = bodies[j]
            var dx = b.x - a.x
            var dy = b.y - a.y
            var dist = hypot(dx, dy)
            val minDist = a.radius + b.radius
            if (dist >= minDist) continue
            if (dist < 0.01f) {
                dx = 1f; dy = 0f; dist = 1f
            }
            val nx = dx / dist
            val ny = dy / dist
            val overlap = (minDist - dist) / 2f
            a.x -= nx * overlap
            a.y -= ny * overlap
            b.x += nx * overlap
            b.y += ny * overlap
            val relative = (b.vx - a.vx) * nx + (b.vy - a.vy) * ny
            if (relative < 0f) {
                val impulse = -relative * 0.7f
                a.vx -= impulse * nx
                a.vy -= impulse * ny
                b.vx += impulse * nx
                b.vy += impulse * ny
            }
        }
    }
    // 碰撞分离后可能被推出墙外，夹回容器
    for (body in bodies) {
        body.x = body.x.coerceIn(body.radius, (width - body.radius).coerceAtLeast(body.radius))
        body.y = body.y.coerceIn(body.radius, (height - body.radius).coerceAtLeast(body.radius))
    }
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
            val key = when {
                sticker != null -> "sticker:$sticker"
                !log.imagePath.isNullOrBlank() -> "image:${log.imagePath}"
                else -> "dish:${log.foodName.trim()}"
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
                gravity = (-smoothX * 160f) to (smoothY * 160f).coerceAtLeast(120f)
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
        val bodies = remember(items.map { it.id }, widthPx) {
            // 确定性初始排布：靠右下逐行堆起（参考图小堆），不随机，重启不跳样
            val perRow = maxOf(1, (widthPx / (radiusPx * 1.7f)).toInt())
            items.mapIndexed { index, log ->
                val row = index / perRow
                val col = index % perRow
                GravityBody(
                    logId = log.id,
                    x = widthPx - radiusPx - col * radiusPx * 1.7f -
                        if (row % 2 == 0) 0f else radiusPx * 0.8f,
                    y = heightPx - radiusPx - row * radiusPx * 1.55f,
                    radius = radiusPx
                ).also {
                    it.x = it.x.coerceIn(radiusPx, (widthPx - radiusPx).coerceAtLeast(radiusPx))
                    it.y = it.y.coerceIn(radiusPx, (heightPx - radiusPx).coerceAtLeast(radiusPx))
                }
            }
        }
        var frame by remember { mutableStateOf(0L) }
        LaunchedEffect(active, hasSensor, bodies) {
            if (!active || !hasSensor) return@LaunchedEffect
            var last = withFrameMillis { it }
            while (true) {
                val now = withFrameMillis { it }
                val dt = (now - last) / 1000f
                last = now
                stepGravityBodies(
                    bodies, widthPx, heightPx,
                    gravity.first, gravity.second, dt
                )
                frame = now
            }
        }
        // frame 读取触发重组，贴纸位置跟物理走
        val currentFrame = frame
        Box(modifier = Modifier.size(maxWidth, pileHeightDp.dp)) {
            items.forEachIndexed { index, log ->
                val body = bodies.getOrNull(index) ?: return@forEachIndexed
                val sizeDp = itemSizeDp
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (body.x - radiusPx).roundToInt(),
                                (body.y - radiusPx).roundToInt()
                            )
                        }
                        .size(sizeDp.dp)
                        .graphicsLayer {
                            rotationZ = ((log.id % 5) - 2) * 1.5f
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

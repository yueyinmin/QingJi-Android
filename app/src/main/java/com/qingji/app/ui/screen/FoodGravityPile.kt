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
import androidx.compose.runtime.mutableIntStateOf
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
    count: Int,
    /** true=贴纸从堆顶掉入带重力弹跳（竞品链路）；false=静态落位（关动效兜底）。 */
    dropIn: Boolean = true
) {
    private val scale = 100f
    private val world = org.dyn4j.world.World<org.dyn4j.dynamics.Body>()
    val bodies: List<org.dyn4j.dynamics.Body>
    /** 掉入分批释放：未释放的贴纸还没进物理世界、也不渲染，
     *  避免十几张同帧生成在堆顶互相重叠弹飞。 */
    private val released: BooleanArray
    private var releaseElapsed = 0.0
    private var nextRelease = 0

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
            b.setMass(org.dyn4j.geometry.MassType.INFINITE)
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
            fixture.friction = 0.85
            // 掉落弹跳：恢复系数略高于静态堆叠，落底弹一下再堆稳
            // 紧凑堆叠：回弹压低，落下贴住邻居不弹开留缝（竞品紧凑堆口径）
            fixture.restitution = if (dropIn) 0.12 else 0.08
            if (dropIn) {
                // 从堆顶掉入：x 按黄金角散开整宽（相邻序号不挨着），
                // 生成点贴顶墙内侧；分批释放见 step()，同帧不重叠生成。
                // 生成点收拢到中间 60% 宽：整宽散开落点太散、堆不满间隔大
                val spreadX = w * 0.2 + w * 0.6 * ((index * 0.618 + 0.5) % 1.0)
                body.translate(spreadX, h - r * 0.9)
            } else {
                body.translate(
                    w - r - col * r * 2.05 - if (row % 2 == 0) 0.0 else r * 0.8,
                    r + row * r * 1.8
                )
            }
            body.setMass(org.dyn4j.geometry.MassType.NORMAL)
            body.linearDamping = 0.28
            body.angularDamping = 0.65
            body.isAtRestDetectionEnabled = false
            // 静态落位全量进世界；掉入模式先只放前三张，其余 step 里分批放
            if (!dropIn || index < 3) world.addBody(body)
            body
        }
        released = BooleanArray(count) { !dropIn || it < 3 }
        nextRelease = if (dropIn) minOf(3, count) else count
    }

    fun isReleased(index: Int): Boolean = released.getOrElse(index) { true }

    /** gravityX/Y 为屏幕坐标 px/s²（y 向下为正），内部翻转 dyn4j y 轴。 */
    fun step(gravityX: Float, gravityY: Float, dtSeconds: Float) {
        // 每 70ms 放一张进世界从堆顶掉下，18 张约 1 秒落完，
        // 与月历贴纸错峰掉落同节奏。
        if (nextRelease < bodies.size) {
            releaseElapsed += dtSeconds
            while (nextRelease < bodies.size && releaseElapsed >= 0.05) {
                releaseElapsed -= 0.05
                world.addBody(bodies[nextRelease])
                released[nextRelease] = true
                nextRelease++
            }
        }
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
/**
 * 碰撞半径占单张槽位的比例（2026-12-26 mulin 真机：贴纸堆间隔大，
 * 要竞品紧凑堆叠）。视觉内容只占槽位 90%（贴纸/方图）或 70%（emoji），
 * 旧版碰撞半径取满槽一半，圆贴圆时视觉间还留 10–30% 空缝。
 * 取 0.40（碰撞直径=槽位 80%）：贴纸不规则透明边可轻微交叠、
 * emoji 字形正好贴住，堆出来紧凑不穿帮。
 */
internal const val GRAVITY_PILE_COLLISION_RADIUS_FRACTION = 0.40f

internal fun gravityPileLayout(count: Int): Pair<Int, Int> = when {
    count <= 3 -> 68 to 116
    count <= 6 -> 56 to 124
    count <= 12 -> 44 to 144
    else -> 36 to 160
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
        GravityPileBox(
            items = items,
            active = visible && animationOn,
            dropIn = animationOn
        )
    }
}

@Composable
private fun GravityPileBox(items: List<FoodLog>, active: Boolean, dropIn: Boolean = true) {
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
                gravity = (-smoothX * 210f) to (smoothY * 210f)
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
        val radiusPx = with(density) { (itemSizeDp * GRAVITY_PILE_COLLISION_RADIUS_FRACTION).dp.toPx() }
        val renderRadiusPx = with(density) { (itemSizeDp / 2).dp.toPx() }
        // 每次重新可见都重建物理世界：贴纸重新从堆顶掉入弹跳，
        // 不停在上次堆稳的位置（层常驻、只靠 visible 信号重播）。
        var dropEpoch by remember { mutableIntStateOf(0) }
        var wasActive by remember { mutableStateOf(active) }
        LaunchedEffect(active) {
            if (active && !wasActive) dropEpoch++
            wasActive = active
        }
        val pileWorld = remember(items.map { it.id }, widthPx, dropEpoch, dropIn) {
            GravityPileWorld(widthPx, heightPx, radiusPx, items.size, dropIn = dropIn)
        }
        var frame by remember { mutableStateOf(0L) }
        LaunchedEffect(active, pileWorld) {
            // 无加速度计时也跑帧循环（默认向下重力）：掉入动画照常播，
            // 只是不能倾斜滑动；旧版无传感器直接静态，掉入版会卡在堆顶。
            if (!active) return@LaunchedEffect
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
                // 还没轮到掉入的贴纸先不渲染，释放那帧从堆顶出现
                if (!pileWorld.isReleased(index)) return@forEachIndexed
                val sizeDp = itemSizeDp
                val (cx, cy) = pileWorld.centerPx(index, heightPx)
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (cx - renderRadiusPx).roundToInt(),
                                (cy - renderRadiusPx).roundToInt()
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

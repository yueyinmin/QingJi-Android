package com.qingji.app.ui.screen

import com.qingji.app.ui.guide.guideAnchor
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.rememberAnimationActive
import androidx.compose.ui.draw.clipToBounds
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.SurfaceVariant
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
        // 每 50ms 放一张进世界从堆顶掉下，36 张约 1.8 秒落完，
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

    /** 点按扰动：给已释放贴纸一个小冲量并唤醒（休眠后不死寂）。 */
    fun disturb() {
        bodies.forEachIndexed { index, body ->
            if (released[index]) {
                body.applyImpulse(
                    org.dyn4j.geometry.Vector2(
                        if (index % 2 == 0) 0.012 else -0.012, 0.03
                    )
                )
            }
        }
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
 * 近 30 天贴纸堆选材：
 * - 只合并真重复素材：同一真贴纸文件、同一原图、同一兜底方图；
 * - 不同餐、不同照片、不同贴纸即使同名/同 emoji 也保留；
 * - 旧记录无贴纸有原图走拍立得/方图，无图走 emoji，都进堆；
 * - 超过封顶时按时间等距采样，旧记录和最近记录都在，不只剩最近一小片。
 */
internal fun gravityPileLogs(
    logs: List<FoodLog>,
    cap: Int = GRAVITY_PILE_CAP,
    fileExists: (String) -> Boolean = { File(it).exists() }
): List<FoodLog> {
    val chronological = logs.sortedWith(
        compareBy<FoodLog> { it.createdAt }.thenBy { it.id }
    )
    val seen = mutableSetOf<String>()
    val deduped = chronological.filter { log ->
        val sticker = log.stickerPath?.takeIf { it.isNotBlank() && fileExists(it) }
        val image = log.imagePath?.takeIf { it.isNotBlank() && fileExists(it) }
        val fallbackSquare = sticker != null &&
            com.qingji.app.data.sticker.StickerKindCodec.isFallbackSquare(log.stickerKind, sticker)
        val key = when {
            sticker != null && !fallbackSquare -> "sticker:$sticker"
            image != null -> "image:$image"
            sticker != null -> "fallback:$sticker"
            else -> "log:${log.id}"
        }
        seen.add(key)
    }
    if (cap <= 0) return emptyList()
    if (deduped.size <= cap) return deduped
    // 等距采样含首尾：封顶张数覆盖整段 30 天，解码数量受控。
    return (0 until cap).map { index ->
        val pos = (index.toLong() * (deduped.size - 1) / (cap - 1)).toInt()
        deduped[pos]
    }.distinctBy { it.id }
}

/**
 * 碰撞半径占单张槽位的比例（2026-12-26 mulin 真机：贴纸堆间隔大，
 * 要竞品紧凑堆叠）。视觉内容只占槽位 90%（贴纸/方图）或 70%（emoji），
 * 旧版碰撞半径取满槽一半，圆贴圆时视觉间还留 10–30% 空缝。
 * 取 0.40（碰撞直径=槽位 80%）：贴纸不规则透明边可轻微交叠、
 * emoji 字形正好贴住，堆出来紧凑不穿帮。
 */
internal const val GRAVITY_PILE_COLLISION_RADIUS_FRACTION = 0.40f

/** 性能止血：封顶 24 张、物理约 30fps、单次活跃窗口封顶，倾斜大变化才唤醒。 */
internal const val GRAVITY_PILE_CAP = 24
internal const val GRAVITY_PILE_FRAME_MS = 33L
internal const val GRAVITY_PILE_ACTIVE_WINDOW_MS = 6_000L
internal const val GRAVITY_PILE_ROTATION_CAP_DEG = 18f

internal fun gravityPileRotationCapped(deg: Float): Float =
    deg.coerceIn(-GRAVITY_PILE_ROTATION_CAP_DEG, GRAVITY_PILE_ROTATION_CAP_DEG)

/** 倾斜唤醒阈值（px/s²）：重力向量变化超此值重启活跃窗口。 */
internal const val GRAVITY_PILE_WAKE_DELTA = 260f

internal fun gravityPileShouldWake(
    prevX: Float, prevY: Float, nextX: Float, nextY: Float
): Boolean {
    val dx = nextX - prevX
    val dy = nextY - prevY
    return dx * dx + dy * dy > GRAVITY_PILE_WAKE_DELTA * GRAVITY_PILE_WAKE_DELTA
}

/** 数量少不留大片空白，数量多缩小但堆高足够容纳 36 张。 */
internal fun gravityPileLayout(count: Int): Pair<Int, Int> = when {
    count <= 3 -> 64 to 104
    count <= 6 -> 56 to 118
    count <= 12 -> 46 to 138
    count <= 24 -> 38 to 156
    else -> 34 to 176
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
    // 滚动离屏/退后台/切页暂停物理与传感器，回可见再恢复静态快照续跑。
    val (active, visibilityModifier) = rememberAnimationActive(visible && animationOn)
    SectionCard(modifier = modifier.then(visibilityModifier).guideAnchor("food_calendar_pile")) {
        if (items.isEmpty()) {
            Text(
                text = s("记一餐饮食，这里会堆起贴纸和照片"),
                fontSize = 13.sp,
                color = TextSecondary
            )
            return@SectionCard
        }
        GravityPileBox(
            items = items,
            active = active,
            dropIn = animationOn
        )
    }
}

@Composable
private fun GravityPileBox(items: List<FoodLog>, active: Boolean, dropIn: Boolean = true) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // 重力是非状态持有者：传感器高频写入不触发重组，帧循环直接读。
    // 旧版 gravity 是 mutableStateOf，倾斜时整盒逐帧重组 24 张贴纸。
    val gravityHolder = remember { floatArrayOf(0f, 900f) }
    // 唤醒旗标：传感器倾斜大变化或点按扰动时置位，帧循环消费后
    // 重启活跃窗口。旧版 6 秒窗口结束循环永久退出，之后倾斜只写
    // gravityHolder 无人步进，贴纸堆彻底静止（v1.5.8 为常驻循环）。
    val wakeHolder = remember { booleanArrayOf(false) }

    DisposableEffect(active) {
        if (!active) return@DisposableEffect onDispose { }
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (manager == null || sensor == null) return@DisposableEffect onDispose { }
        var smoothX = 0f
        var smoothY = 9.8f
        var wakeBaseX = gravityHolder[0]
        var wakeBaseY = gravityHolder[1]
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                smoothX += (event.values[0] - smoothX) * 0.18f
                smoothY += (event.values[1] - smoothY) * 0.18f
                gravityHolder[0] = -smoothX * 210f
                gravityHolder[1] = smoothY * 210f
                if (gravityPileShouldWake(
                        wakeBaseX, wakeBaseY, gravityHolder[0], gravityHolder[1]
                    )
                ) {
                    wakeHolder[0] = true
                    wakeBaseX = gravityHolder[0]
                    wakeBaseY = gravityHolder[1]
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }

    val (itemSizeDp, pileHeightDp) = gravityPileLayout(items.size)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(pileHeightDp.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceVariant)
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { pileHeightDp.dp.toPx() }
        val radiusPx = with(density) { (itemSizeDp * GRAVITY_PILE_COLLISION_RADIUS_FRACTION).dp.toPx() }
        val renderRadiusPx = with(density) { (itemSizeDp / 2).dp.toPx() }
        // 不因离屏/回前台重建世界重掉：保留静态快照，恢复时续跑。
        val pileWorld = remember(items.map { it.id }, widthPx, dropIn) {
            GravityPileWorld(widthPx, heightPx, radiusPx, items.size, dropIn = dropIn)
        }
        // 位置/转角快照：只在 offset/graphicsLayer 的布局与绘制阶段读取，
        // 物理帧只失效布局不重组贴纸内容（旧版 frame 状态在组合期读取，
        // 30fps 整盒重组 + 逐张 File.exists，越堆越卡）。
        var transforms by remember(pileWorld) {
            mutableStateOf(
                List(items.size) { index ->
                    val (cx, cy) = pileWorld.centerPx(index, heightPx)
                    Triple(cx, cy, gravityPileRotationCapped(pileWorld.rotationDeg(index)))
                }
            )
        }
        var releasedCount by remember(pileWorld) {
            mutableStateOf(items.indices.count { pileWorld.isReleased(it) })
        }
        LaunchedEffect(active, pileWorld) {
            if (!active) return@LaunchedEffect
            // 活跃窗口内 30fps 步进；窗口结束休眠低频等唤醒（倾斜/
            // 点按/回前台 active 重启），不空转也不永久死寂。
            var elapsed = 0L
            while (true) {
                if (elapsed > GRAVITY_PILE_ACTIVE_WINDOW_MS) {
                    if (!wakeHolder[0]) {
                        kotlinx.coroutines.delay(120L)
                        continue
                    }
                    wakeHolder[0] = false
                    elapsed = 0L
                }
                kotlinx.coroutines.delay(GRAVITY_PILE_FRAME_MS)
                elapsed += GRAVITY_PILE_FRAME_MS
                pileWorld.step(
                    gravityHolder[0], gravityHolder[1],
                    GRAVITY_PILE_FRAME_MS / 1000f
                )
                transforms = List(items.size) { index ->
                    val (cx, cy) = pileWorld.centerPx(index, heightPx)
                    Triple(cx, cy, gravityPileRotationCapped(pileWorld.rotationDeg(index)))
                }
                val released = items.indices.count { pileWorld.isReleased(it) }
                if (released != releasedCount) releasedCount = released
            }
        }
        Box(
            modifier = Modifier.size(maxWidth, pileHeightDp.dp).clipToBounds()
                .androidx.compose.ui.input.pointer.pointerInput(pileWorld) {
                    androidx.compose.foundation.gestures.detectTapGestures {
                        pileWorld.disturb()
                        wakeHolder[0] = true
                    }
                }
        ) {
            items.forEachIndexed { index, log ->
                if (index >= pileWorld.bodies.size || index >= releasedCount) {
                    return@forEachIndexed
                }
                Box(
                    modifier = Modifier
                        .offset {
                            val t = transforms.getOrNull(index)
                            IntOffset(
                                ((t?.first ?: renderRadiusPx) - renderRadiusPx).roundToInt(),
                                ((t?.second ?: renderRadiusPx) - renderRadiusPx).roundToInt()
                            )
                        }
                        .size(itemSizeDp.dp)
                        .graphicsLayer {
                            rotationZ = transforms.getOrNull(index)?.third ?: 0f
                        }
                ) {
                    FoodStickerThumb(log = log, sizeDp = itemSizeDp)
                }
            }
        }
    }
}

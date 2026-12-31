package com.qingji.app.ui.screen

import com.qingji.app.ui.guide.guideAnchor
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.rememberAnimationActive
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalConfiguration
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.TextSecondary
import java.io.File
import kotlin.math.abs

/**
 * 重力堆物理：用成熟引擎 dyn4j（纯 Java、BSD-3、无依赖，约 1MB；
 * JBox2D 多年未维护不选）。旧手搓圆碰撞贴底摩擦每帧衰减 18%，
 * 贴纸贴底就被钉死，倾斜也不动（2026-12-25 mulin 真机左摇右晃没用）。
 * 坐标换算：100px = 1m。关静止休眠检测，倾斜立刻响应。
 */
/**
 * 入场生成横坐标（0..1）：正直时整宽散开；右歪时整批收进右半边落下、
 * 左歪时收进左半边（2026-12-31 mulin：跟随重力方向从对应侧落）。
 * 倾斜越大落区越靠边、越窄，但不贴墙堆成一条线。
 */
internal fun gravityPileSpawnXFraction(index: Int, gravityX: Float): Float {
    val frac = (index * 0.61803398875 + 0.5) % 1.0
    val tilt = (gravityX / 1200f).coerceIn(-1f, 1f).toDouble()
    val center = 0.5 + 0.28 * tilt
    val halfWidth = 0.42 - 0.20 * abs(tilt)
    return (center + (frac - 0.5) * 2.0 * halfWidth).coerceIn(0.06, 0.94).toFloat()
}

internal class GravityPileWorld(
    widthPx: Float,
    heightPx: Float,
    radiusPx: Float,
    count: Int,
    /** true=贴纸从堆顶掉入带重力弹跳（竞品链路）；false=静态落位（关动效兜底）。 */
    dropIn: Boolean = true,
    /**
     * 入场落高（px）：生成点在堆顶上方这么高处，UI 层按屏高给，
     * 使贴纸从状态栏上方落进堆里，而不是在堆顶凭空出现。
     * 0=旧口径堆顶生成（单测/兜底）。
     */
    entryDropPx: Float = 0f
) {
    private val scale = 100f
    private val world = org.dyn4j.world.World<org.dyn4j.dynamics.Body>()
    val bodies: List<org.dyn4j.dynamics.Body>
    /** 掉入分批释放：未释放的贴纸还没进物理世界、也不渲染，
     *  避免十几张同帧生成在堆顶互相重叠弹飞。 */
    private val released: BooleanArray
    private var releaseElapsed = 0.0
    /** 入场错峰：先等转场+拍立得自生长起步再放贴纸，三动画不同帧抢（2026-12-31 mulin 卡顿）。 */
    private var entryDelayRemaining = if (dropIn) 0.35 else 0.0
    private var nextRelease = 0
    private val widthM = (widthPx / scale).toDouble()
    private val heightM = (heightPx / scale).toDouble()
    private val radiusM = (radiusPx / scale).toDouble()
    private val entryDropM = (entryDropPx / scale).toDouble().coerceAtLeast(0.0)
    /** 堆顶封口墙：入场期间不加（贴纸要从上方穿进来），
     *  全部落进堆内后才封口，之后摇晃不飞出堆外盖住日历。 */
    private val topWall: org.dyn4j.dynamics.Body
    private var topWallAdded = false
    /** 固定步长累加器：帧间隔抖动不传进物理（见 step）。 */
    private var accumulator = 0.0
    private var lastWakeGravityX = Float.NaN
    private var lastWakeGravityY = Float.NaN
    /** 实际施加的重力（平滑后）：传感器噪声不逐帧灌进求解器。 */
    private var appliedGravityX = Float.NaN
    private var appliedGravityY = Float.NaN
    /** 渲染插值：上一物理步的位置/转角，帧间按累加器余量插值，
     *  固定步长下不插值会在 90/120Hz 屏上 judder（Fix Your Timestep）。 */
    private val prevX = DoubleArray(count)
    private val prevY = DoubleArray(count)
    private val prevRot = DoubleArray(count)
    private var interpAlpha = 1.0

    init {
        world.gravity = org.dyn4j.geometry.Vector2(0.0, -9.8)
        // 休眠开：堆稳后整堆睡死，不再每帧被求解器微推着抖
        // （2026-12-31 mulin 真机晃动时小抖动；旧版关休眠是怕倾斜
        // 不响应，现 step 里重力变化超阈值主动唤醒，两头兼顾）。
        world.settings.isAtRestDetectionEnabled = true
        // 休眠阈值按堆的尺度给足：旧值 0.08m/s 太低，堆内接触微速
        // 永远压不下去、整堆睡不着，晃动时一直被求解器微推着抖。
        // Box2D/dyn4j 官方口径都是靠休眠消堆抖，阈值太低等于没开。
        world.settings.maximumAtRestLinearVelocity = 0.22
        world.settings.maximumAtRestAngularVelocity = 0.35
        world.settings.minimumAtRestTime = 0.25
        val w = widthM
        val h = heightM
        val r = radiusM
        val ceiling = h + entryDropM
        // 墙（无限质量），dyn4j y 轴向上，渲染时翻转。
        // 侧墙一直砌到入场生成高度，贴纸从上方落时不横穿出界；
        // 天花板封在生成点上方，倒置摇晃也不飞出屏幕。
        fun wall(cx: Double, cy: Double, ww: Double, hh: Double): org.dyn4j.dynamics.Body {
            val b = org.dyn4j.dynamics.Body()
            b.addFixture(org.dyn4j.geometry.Geometry.createRectangle(ww, hh))
            b.translate(cx, cy)
            b.setMass(org.dyn4j.geometry.MassType.INFINITE)
            return b
        }
        world.addBody(wall(w / 2, -0.05, w + 0.2, 0.1))
        world.addBody(wall(w / 2, ceiling + r + 0.05, w + 0.2, 0.1))
        world.addBody(wall(-0.05, ceiling / 2, 0.1, ceiling + 0.2))
        world.addBody(wall(w + 0.05, ceiling / 2, 0.1, ceiling + 0.2))
        topWall = wall(w / 2, h + 0.05, w + 0.2, 0.1)
        if (!dropIn) {
            world.addBody(topWall)
            topWallAdded = true
        }
        val perRow = maxOf(1, (widthPx / (radiusPx * 2.05f)).toInt())
        bodies = (0 until count).map { index ->
            val row = index / perRow
            val col = index % perRow
            val body = org.dyn4j.dynamics.Body()
            val fixture = body.addFixture(org.dyn4j.geometry.Geometry.createCircle(r))
            fixture.friction = 0.85
            // 回弹压低：落下贴住邻居不弹开，堆稳后也不靠回弹续抖
            fixture.restitution = if (dropIn) 0.05 else 0.03
            if (dropIn) {
                // 占位在生成高度，真正释放时按当时重力方向定横坐标
                // （见 releaseNext），构造时传感器读数还没进来。
                body.translate(w / 2, ceiling - r)
            } else {
                body.translate(
                    w - r - col * r * 2.05 - if (row % 2 == 0) 0.0 else r * 0.8,
                    r + row * r * 1.8
                )
            }
            body.setMass(org.dyn4j.geometry.MassType.NORMAL)
            // 线性阻尼按 Box2D 官方口径 0–0.1：旧值 0.35 让贴纸
            // 下落像在水里飘（mulin：下落太慢、感觉奇怪），
            // 堆稳靠摩擦+低回弹+休眠，不靠阻尼拖住。
            body.linearDamping = 0.08
            body.angularDamping = 0.45
            body.isAtRestDetectionEnabled = true
            if (!dropIn) world.addBody(body)
            body
        }
        bodies.forEachIndexed { i, b ->
            prevX[i] = b.transform.translationX
            prevY[i] = b.transform.translationY
            prevRot[i] = b.transform.rotationAngle
        }
        released = BooleanArray(count) { !dropIn }
        nextRelease = if (dropIn) 0 else count
    }

    fun isReleased(index: Int): Boolean = released.getOrElse(index) { true }

    /** 按当前重力方向把下一张放进世界：右歪从右边落、左歪从左边落。 */
    private fun releaseNext(gravityX: Float) {
        val index = nextRelease
        val body = bodies[index]
        val x = widthM * gravityPileSpawnXFraction(index, gravityX)
        body.transform.setTranslation(x, heightM + entryDropM - radiusM)
        // 初速随落高给足：从状态栏上方落十几米只给 -2m/s，
        // 一张要飘 1 秒多、24 张分批放完两秒多（mulin：太耽误）。
        // 给足初速后单张约 0.6 秒进堆，落地速度与旧版同量级，
        // 不额外砸堆。成熟堆示例都是生成即带下落速度，不从静止飘。
        body.linearVelocity = org.dyn4j.geometry.Vector2(
            (gravityX / scale * 0.15).toDouble().coerceIn(-1.2, 1.2),
            -(7.2 + entryDropM * 0.54).coerceAtMost(15.6)
        )
        body.angularVelocity = if (index % 2 == 0) 0.4 else -0.4
        body.isAtRest = false
        world.addBody(body)
        released[index] = true
        prevX[index] = body.transform.translationX
        prevY[index] = body.transform.translationY
        prevRot[index] = body.transform.rotationAngle
        nextRelease++
        // 新贴纸砸下来要能推醒已睡的堆
        wakeAll()
    }

    private fun wakeAll() {
        bodies.forEachIndexed { index, body ->
            if (released[index] && body.isAtRest) body.isAtRest = false
        }
    }

    /**
     * gravityX/Y 为屏幕坐标 px/s²（y 向下为正），内部翻转 dyn4j y 轴。
     *
     * 固定 1/120s 子步 + 累加器（成熟物理口径）：旧版直接拿 vsync
     * 帧间隔当步长，帧间隔一抖（8/16/25ms）求解结果跟着抖，
     * 堆里贴纸肉眼小抖动。固定步长后同样输入必得同样轨迹；
     * 120Hz 屏一帧一步、60Hz 一帧两步，都不 judder。
     */
    fun step(gravityX: Float, gravityY: Float, dtSeconds: Float) {
        // 重力方向/大小变化超阈值唤醒睡堆：倾斜立刻响应，
        // 手持微噪不反复唤醒（阈值内堆保持睡死不抖）。
        if (lastWakeGravityX.isNaN() ||
            gravityPileShouldWake(lastWakeGravityX, lastWakeGravityY, gravityX, gravityY)
        ) {
            wakeAll()
            lastWakeGravityX = gravityX
            lastWakeGravityY = gravityY
        }
        // 每 15ms 放一张从上方落下，24 张约 0.36 秒放完（下落再快约 20%，2026-12-31 mulin）：
        // 旧版 45ms 一张像排队下雨，整批两秒多才落完。
        if (entryDelayRemaining > 0.0) {
            entryDelayRemaining -= dtSeconds
        } else if (nextRelease < bodies.size) {
            releaseElapsed += dtSeconds
            while (nextRelease < bodies.size && releaseElapsed >= 0.015) {
                releaseElapsed -= 0.015
                releaseNext(gravityX)
            }
            if (nextRelease == 0 && bodies.isNotEmpty()) {
                // 首帧立刻放第一张，不等满一个释放间隔才见贴纸
                releaseElapsed = 0.0
                releaseNext(gravityX)
            }
        }
        // 施加重力先平滑+死区：手持噪声让重力向量逐帧小跳，
        // 直接灌进世界等于每帧换一次推力方向，堆面贴纸肉眼抖。
        // 变化小于死区保持不变，大倾斜按时间常数快速跟上不迟钝。
        if (appliedGravityX.isNaN()) {
            appliedGravityX = gravityX
            appliedGravityY = gravityY
        } else {
            val dx = gravityX - appliedGravityX
            val dy = gravityY - appliedGravityY
            if (dx * dx + dy * dy > 30f * 30f) {
                val k = (dtSeconds * 14f).coerceIn(0f, 1f)
                appliedGravityX += dx * k
                appliedGravityY += dy * k
            }
        }
        world.gravity = org.dyn4j.geometry.Vector2(
            (appliedGravityX / scale).toDouble(),
            (-appliedGravityY / scale).toDouble()
        )
        accumulator += dtSeconds.toDouble().coerceIn(0.0, 0.05)
        val fixedStep = 1.0 / 120.0
        var subSteps = 0
        while (accumulator >= fixedStep && subSteps < 6) {
            bodies.forEachIndexed { i, b ->
                prevX[i] = b.transform.translationX
                prevY[i] = b.transform.translationY
                prevRot[i] = b.transform.rotationAngle
            }
            world.step(1, fixedStep)
            accumulator -= fixedStep
            subSteps++
        }
        if (subSteps == 6) accumulator = 0.0
        interpAlpha = (accumulator / fixedStep).coerceIn(0.0, 1.0)
        // 全部释放且都落进堆内后封堆顶，之后摇晃只在堆里滚
        if (!topWallAdded && nextRelease >= bodies.size &&
            bodies.all { it.transform.translationY < heightM - radiusM * 0.5 }
        ) {
            world.addBody(topWall)
            topWallAdded = true
        }
    }

    /** 点按扰动：给已释放贴纸一个小冲量并唤醒（休眠后不死寂）。 */
    fun disturb() {
        bodies.forEachIndexed { index, body ->
            if (released[index]) {
                body.isAtRest = false
                body.linearVelocity = org.dyn4j.geometry.Vector2(
                    if (index % 2 == 0) 0.35 else -0.35, 0.9
                )
            }
        }
    }

    fun centerPx(index: Int, heightPx: Float): Pair<Float, Float> {
        val tr = bodies[index].transform
        val x = prevX[index] + (tr.translationX - prevX[index]) * interpAlpha
        val y = prevY[index] + (tr.translationY - prevY[index]) * interpAlpha
        return (x * scale).toFloat() to (heightPx - y * scale).toFloat()
    }

    fun rotationDeg(index: Int): Float {
        val rot = prevRot[index] +
            (bodies[index].transform.rotationAngle - prevRot[index]) * interpAlpha
        return (-Math.toDegrees(rot)).toFloat()
    }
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
internal const val GRAVITY_PILE_WAKE_DELTA = 160f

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
    if (items.isEmpty()) {
        SectionCard(modifier = modifier.then(visibilityModifier).guideAnchor("food_calendar_pile")) {
            Text(
                text = s("记一餐饮食，这里会堆起贴纸和照片"),
                fontSize = 13.sp,
                color = TextSecondary
            )
        }
        return
    }
    val pileHeightDp = gravityPileLayout(items.size).second
    // 贴纸层必须在卡片外覆盖渲染：卡片会把内容裁进圆角内，
    // 贴纸就没法从状态栏上方落下来盖过日历进堆（2026-12-31 mulin）。
    // 卡片只留堆底背景占位，贴纸层同位置同内边距叠在上面、不裁剪。
    Box(modifier = modifier.then(visibilityModifier).guideAnchor("food_calendar_pile")) {
        SectionCard {
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(pileHeightDp.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SurfaceVariant)
            )
        }
        GravityPileBox(
            items = items,
            active = active,
            dropIn = animationOn,
            modifier = Modifier
                .padding(16.dp)
                .zIndex(2f)
        )
    }
}

@Composable
private fun GravityPileBox(
    items: List<FoodLog>,
    active: Boolean,
    dropIn: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    // 重力是非状态持有者：传感器高频写入不触发重组，帧循环直接读。
    // 旧版 gravity 是 mutableStateOf，倾斜时整盒逐帧重组 24 张贴纸。
    val gravityHolder = remember { floatArrayOf(0f, 2058f) }

    DisposableEffect(active) {
        if (!active) return@DisposableEffect onDispose { }
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (manager == null || sensor == null) return@DisposableEffect onDispose { }
        var smoothX = 0f
        var smoothY = 9.8f
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                // 低通加强：手持微噪不直接灌进物理，是小抖动来源之一；
                // 真倾斜 0.12 在 GAME 档下约 150ms 跟上，不迟钝。
                smoothX += (event.values[0] - smoothX) * 0.12f
                smoothY += (event.values[1] - smoothY) * 0.12f
                gravityHolder[0] = -smoothX * 210f
                gravityHolder[1] = smoothY * 210f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { manager.unregisterListener(listener) }
    }

    val (itemSizeDp, pileHeightDp) = gravityPileLayout(items.size)
    // 入场落高按屏高：堆顶在屏中下部，落高取屏高六成上下，
    // 生成点在状态栏上方；关动效静态落位不用落高。
    val entryDropPx = if (dropIn) {
        with(density) {
            (configuration.screenHeightDp * 0.62f).coerceIn(360f, 640f).dp.toPx()
        }
    } else {
        0f
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(pileHeightDp.dp)
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { pileHeightDp.dp.toPx() }
        val radiusPx = with(density) { (itemSizeDp * GRAVITY_PILE_COLLISION_RADIUS_FRACTION).dp.toPx() }
        val renderRadiusPx = with(density) { (itemSizeDp / 2).dp.toPx() }
        // 不因离屏/回前台重建世界重掉：保留静态快照，恢复时续跑。
        val pileWorld = remember(items.map { it.id }, widthPx, dropIn, entryDropPx) {
            GravityPileWorld(
                widthPx, heightPx, radiusPx, items.size,
                dropIn = dropIn, entryDropPx = entryDropPx
            )
        }
        var releasedCount by remember(pileWorld) {
            mutableStateOf(items.indices.count { pileWorld.isReleased(it) })
        }
        // 持续重力（1.5.8 cb85af73 口径）：可见期间 vsync 帧循环常驻，
        // 摇晃随时响应，不做活跃窗口到期停摆。旧优化 delay(33) 非 vsync
        // 对齐、传感器降 UI 档、每帧新建 transforms 列表，是越优化越卡
        // 的主因；现 frame 只作绘制阶段失效信号，位置在 graphicsLayer
        // 里现算，零列表分配、贴纸内容不重组。
        var frame by remember(pileWorld) { mutableStateOf(0L) }
        LaunchedEffect(active, pileWorld) {
            if (!active) return@LaunchedEffect
            var last = androidx.compose.runtime.withFrameMillis { it }
            while (true) {
                val now = androidx.compose.runtime.withFrameMillis { it }
                val dt = ((now - last) / 1000f).coerceIn(0.001f, 0.033f)
                last = now
                pileWorld.step(gravityHolder[0], gravityHolder[1], dt)
                frame = now
                val released = items.indices.count { pileWorld.isReleased(it) }
                if (released != releasedCount) releasedCount = released
            }
        }
        Box(
            modifier = Modifier.size(maxWidth, pileHeightDp.dp)
                .pointerInput(pileWorld) {
                    detectTapGestures {
                        pileWorld.disturb()
                    }
                }
        ) {
            items.forEachIndexed { index, log ->
                if (index >= pileWorld.bodies.size || index >= releasedCount) {
                    return@forEachIndexed
                }
                Box(
                    modifier = Modifier
                        .size(itemSizeDp.dp)
                        .graphicsLayer {
                            frame
                            // 浮点平移不取整：旧版 IntOffset 取整让慢速
                            // 移动按 1px 台阶跳，是肉眼小抖动的一半来源。
                            val (cx, cy) = pileWorld.centerPx(index, heightPx)
                            translationX = cx - renderRadiusPx
                            translationY = cy - renderRadiusPx
                            rotationZ = gravityPileRotationCapped(
                                pileWorld.rotationDeg(index)
                            )
                        }
                ) {
                    FoodStickerThumb(log = log, sizeDp = itemSizeDp, maxDecodePx = 192)
                }
            }
        }
    }
}

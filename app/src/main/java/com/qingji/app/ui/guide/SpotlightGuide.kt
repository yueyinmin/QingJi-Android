package com.qingji.app.ui.guide

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.components.QingJiCapsuleButton
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.SurfaceDialog
import com.qingji.app.ui.theme.SurfaceGuideCard
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 完成标记同步镜像：DataStore 落盘与设置流回灌都是异步的，宿主按路由
 * 重挂时若只认 settings.completedGuides，标记还没回灌就会反复触发。
 * 完成当刻同步写进程集 + SharedPreferences，宿主先查镜像；重看时清镜像。
 */
object GuideCompletionMirror {
    private val done = mutableSetOf<String>()
    fun mark(context: android.content.Context, key: String) {
        done += key
        runCatching {
            context.applicationContext.getSharedPreferences("guide_completed_mirror", android.content.Context.MODE_PRIVATE)
                .edit().putStringSet("done", done.toSet()).apply()
        }
    }
    fun clear(context: android.content.Context, key: String? = null) {
        if (key == null) done.clear() else done -= key
        runCatching {
            context.applicationContext.getSharedPreferences("guide_completed_mirror", android.content.Context.MODE_PRIVATE)
                .edit().putStringSet("done", done.toSet()).apply()
        }
    }
    fun isDone(context: android.content.Context, key: String): Boolean {
        if (key in done) return true
        val persisted = runCatching {
            context.applicationContext.getSharedPreferences("guide_completed_mirror", android.content.Context.MODE_PRIVATE)
                .getStringSet("done", emptySet()).orEmpty()
        }.getOrDefault(emptySet())
        done += persisted
        return key in done
    }
}

enum class GuideId(val key: String) {
    AI_CONFIG("ai_config"), AI_CHAT("ai_chat"), FOOD_CALENDAR("food_calendar"),
    HOME("home"), PROGRESS("progress"), FASTING("fasting"),
    TRAINING("training"), BACKUP("backup")
}

data class GuideStep(val anchor: String, val title: String, val body: String)

object GuideCatalog {
    val steps: Map<GuideId, List<GuideStep>> = mapOf(
        GuideId.AI_CONFIG to listOf(
            GuideStep("ai_config_add", "添加 AI 服务", "先添加一个服务，接口地址和模型名会按服务商预填。"),
            GuideStep("ai_config_key", "填写 API Key", "去对应 AI 官网申请一个 Key 填进来，先测试连接再保存。Key 只加密存在本机。"),
            GuideStep(
                "ai_config_test_save", "测试并保存",
                "先测试连接，通了再保存。语音默认用 AI 转写；没填 API Key 时会直接提示，不会录音白等。"
            )
        ),
        GuideId.AI_CHAT to listOf(
            GuideStep("ai_chat_input", "和管家说话", "打字或点语音都可以。语音默认 AI 转写，没填 API Key 会先提示去设置填写。"),
            GuideStep("ai_chat_candidate", "确认后才写入", "AI 只生成候选卡或提案，你确认后才写入本地记录。")
        ),
        GuideId.FOOD_CALENDAR to listOf(
            GuideStep("food_calendar_grid", "饮食日历", "有原图的日子显示原图拍立得，没原图用图标拍立得。点一天看当天饮食。"),
            GuideStep("food_calendar_pile", "近三十天贴纸", "下方是近三十天的餐食贴纸堆，滚动时会自动暂停物理效果。")
        ),
        GuideId.HOME to listOf(
            GuideStep("home_remaining", "今日剩余", "这里看今天还能吃多少，营养素和饮水也在首页。"),
            GuideStep(
                "home_record", "记一笔",
                "拍照识别、语音、打字或食物库选现成的都能记；语音默认 AI 转写，没填 API Key 会先提示。AI 结果先出候选卡，确认后才入账。"
            )
        ),
        GuideId.PROGRESS to listOf(
            GuideStep("progress_body", "身体数据", "体重、体脂和围度趋势在这里看，没有记录时显示空状态。"),
            GuideStep("progress_compare", "周期对比", "本期和上期的摄入、饮水、训练量差值一眼能看清。")
        ),
        GuideId.FASTING to listOf(
            GuideStep("fasting_ring", "断食计时", "圆环显示当前阶段和还剩多久，开始时间可在设置里用滚轮调整。"),
            GuideStep("fasting_more", "更多入口", "历史记录和注意事项收在右上角更多菜单里。")
        ),
        GuideId.TRAINING to listOf(
            GuideStep("training_start", "开始训练", "选计划或自由训练，动作会自动带出上次成绩。"),
            GuideStep("training_history", "训练历史", "练完的记录按日归档，点日期能看当天明细。")
        ),
        GuideId.BACKUP to listOf(
            GuideStep("backup_export", "先导出备份", "换机或清数据前先导出备份包，恢复会覆盖本机记录，操作前看清提示。")
        )
    )
}

/** 纯状态机：缺锚点跳步，全部缺失安全结束，绝不卡死页面。 */
sealed interface GuideState {
    data object Idle : GuideState
    data class Waiting(val step: Int) : GuideState
    data class Showing(val step: Int) : GuideState
    data object Done : GuideState
}

object GuideStateMachine {
    fun start(stepCount: Int): GuideState = if (stepCount <= 0) GuideState.Done else GuideState.Waiting(0)
    fun anchorReady(state: GuideState): GuideState =
        if (state is GuideState.Waiting) GuideState.Showing(state.step) else state
    fun anchorMissing(state: GuideState, stepCount: Int): GuideState = when (state) {
        is GuideState.Waiting -> if (state.step + 1 >= stepCount) GuideState.Done else GuideState.Waiting(state.step + 1)
        else -> state
    }
    fun next(state: GuideState, stepCount: Int): GuideState = when (state) {
        is GuideState.Showing -> if (state.step + 1 >= stepCount) GuideState.Done else GuideState.Waiting(state.step + 1)
        else -> state
    }
    fun previous(state: GuideState): GuideState = when (state) {
        is GuideState.Showing -> GuideState.Waiting((state.step - 1).coerceAtLeast(0))
        else -> state
    }
    fun skip(): GuideState = GuideState.Done

    /**
     * 结束时是否落「已完成」标记（2026-12-30 mulin 录屏根因）：
     * 一步都没展示出来（锚点全在折叠下方被跳过）绝不能标完成，
     * 否则下次进页再也不弹，要靠反复清标记才成功一次。
     * 用户主动跳过/完成、或至少展示过一步，才标完成。
     */
    fun shouldMarkCompleted(shownStepCount: Int, userDismissed: Boolean): Boolean =
        userDismissed || shownStepCount > 0
}

/**
 * 重播请求总线（2026-12-30 mulin 录屏：三次才成功一次）。
 * 旧链路只清 DataStore 完成标记再导航：设置流回灌时机、上一轮
 * markGuideCompleted 异步落盘都可能把标记写回去，宿主看到「已完成」
 * 就静默不弹。重播改为显式 nonce 请求：宿主只认未消费的 nonce，
 * 完成标记是什么状态都不挡重播；页内重看（宿主已在场、state=Done）
 * 同样能重新拉起，不再被 `state == Idle` 门禁吞掉。
 */
object GuideReplayRequests {
    private val nonces = mutableStateMapOf<GuideId, Int>()
    private val consumed = mutableMapOf<GuideId, Int>()

    fun request(guideId: GuideId): Int {
        val next = (nonces[guideId] ?: 0) + 1
        nonces[guideId] = next
        return next
    }

    /** 宿主组合时读：nonce 是 snapshot state，页内请求会触发宿主重组。 */
    fun nonceOf(guideId: GuideId): Int = nonces[guideId] ?: 0

    fun hasPending(guideId: GuideId): Boolean =
        nonceOf(guideId) > 0 && nonceOf(guideId) != (consumed[guideId] ?: 0)

    fun consume(guideId: GuideId) {
        consumed[guideId] = nonceOf(guideId)
    }
}

/**
 * 锚点坐标表。刻意不用 snapshotStateMap（2026-12-30 卡顿根因）：
 * 滚动/转场时每个锚点逐帧写坐标，snapshot 写会失效所有读过它的
 * 组合，宿主整棵（含全屏 Canvas）逐帧重组。坐标只被等待协程轮询
 * 读取，展示后冻结 stableRect，普通 HashMap 足够；写入再加
 * 「变化超过 1px 才写」节流，静止页面零写入。
 */
object GuideAnchors {
    val bounds = mutableMapOf<String, Rect>()
    /** 宿主根尺寸（px），判锚点是否在屏内；0 表示尚未量到。 */
    @Volatile var rootWidth: Float = 0f
    @Volatile var rootHeight: Float = 0f

    fun update(id: String, rect: Rect) {
        val old = bounds[id]
        if (old == null || !rectClose(old, rect, tolerance = 1f)) bounds[id] = rect
    }

    fun remove(id: String) {
        bounds.remove(id)
    }

    /** 锚点与屏幕交集占自身面积过半才算可见，离屏/被滚动带走不展示。 */
    fun isVisible(rect: Rect): Boolean {
        if (rect.width <= 0f || rect.height <= 0f) return false
        if (rootWidth <= 0f || rootHeight <= 0f) return rect.bottom > 0f && rect.right > 0f
        val ix = minOf(rect.right, rootWidth) - maxOf(rect.left, 0f)
        val iy = minOf(rect.bottom, rootHeight) - maxOf(rect.top, 0f)
        return ix > 0f && iy > 0f && ix * iy >= rect.width * rect.height * 0.5f
    }
}

private fun rectClose(a: Rect, b: Rect, tolerance: Float = 2f): Boolean =
    abs(a.left - b.left) < tolerance && abs(a.top - b.top) < tolerance &&
        abs(a.width - b.width) < tolerance && abs(a.height - b.height) < tolerance

fun Modifier.guideAnchor(id: String): Modifier = composed {
    DisposableEffect(id) {
        onDispose { GuideAnchors.remove(id) }
    }
    this.onGloballyPositioned { coords ->
        if (coords.isAttached) GuideAnchors.update(id, coords.boundsInRoot())
    }
}

/**
 * 每步展示前的页面准备（展开表单、滚到锚点）。
 * 锚点在折叠下方/表单未展开时，光等坐标永远等不到——旧版等 2.5s
 * 直接跳步，是录屏里第一步被吞的真因。页面注册 prepare，宿主在
 * Waiting 阶段先跑 prepare（与遮罩淡入错峰：遮罩还没出现），
 * 准备完再测稳定坐标。handler 返回 true 表示已处理该锚点。
 */
object GuidePrepare {
    private val handlers = mutableMapOf<GuideId, suspend (String) -> Boolean>()

    fun register(guideId: GuideId, handler: suspend (String) -> Boolean) {
        handlers[guideId] = handler
    }

    fun unregister(guideId: GuideId) {
        handlers.remove(guideId)
    }

    fun hasHandler(guideId: GuideId): Boolean = handlers.containsKey(guideId)

    suspend fun run(guideId: GuideId, anchor: String): Boolean =
        handlers[guideId]?.invoke(anchor) ?: false
}

/** 页面侧注册 prepare；handler 捕获的页面状态每次重组刷新。 */
@Composable
fun RegisterGuidePrepare(guideId: GuideId, handler: suspend (String) -> Boolean) {
    SideEffect { GuidePrepare.register(guideId, handler) }
    DisposableEffect(guideId) {
        onDispose { GuidePrepare.unregister(guideId) }
    }
}

/** 等锚点注册（表单刚展开时坐标还没量到），超时返回 null。 */
suspend fun awaitGuideAnchor(anchor: String, timeoutMs: Long = 1_200L): Rect? {
    var waited = 0L
    while (waited <= timeoutMs) {
        GuideAnchors.bounds[anchor]?.let { return it }
        delay(50L); waited += 50L
    }
    return GuideAnchors.bounds[anchor]
}

/**
 * 把滚动容器滚到锚点进入视口上部（给说明卡留对侧空间）。
 * 锚点已大半可见就不滚，避免无谓动画抢帧；用户拖动打断滚动时
 * 不把取消当失败吞掉宿主协程。
 */
suspend fun scrollToGuideAnchor(
    scrollState: ScrollState,
    anchor: String,
    viewportTopOffsetPx: Float
): Boolean {
    val rect = awaitGuideAnchor(anchor) ?: return false
    if (GuideAnchors.isVisible(rect) &&
        rect.top >= viewportTopOffsetPx * 0.5f &&
        rect.bottom <= GuideAnchors.rootHeight - viewportTopOffsetPx * 0.5f
    ) return true
    val target = (scrollState.value + rect.top - viewportTopOffsetPx)
        .roundToInt().coerceIn(0, scrollState.maxValue)
    if (target == scrollState.value) return GuideAnchors.isVisible(rect)
    try {
        scrollState.animateScrollTo(target)
    } catch (e: CancellationException) {
        if (!currentCoroutineContext().isActive) throw e
        // 用户拖动打断了程序滚动：落点以当前坐标为准，交给稳定门控判定。
    }
    return true
}

enum class GuideCardSide { ABOVE, BELOW }

data class GuideCardPlacement(
    val side: GuideCardSide,
    /** 卡片顶边 y（px，宿主坐标系） */
    val y: Float,
    /** 卡片可用最大高（px）；放不下时正文区滚动，按钮常驻可点 */
    val maxHeight: Float
)

/**
 * 说明卡定位纯逻辑（2026-12-30 mulin 真机：卡会挡住被圈区域）。
 * 锚点在上半屏卡放下方、下半屏放上方；偏好侧放不下而对侧放得下
 * 时换对侧；两侧都放不下选空间大的一侧并限高。safeTop/safeBottom
 * 已含状态栏/导航栏/IME，卡片永不进安全区外、永不压锚点
 * （空间实在不够时限高滚动，也不压锚点）。
 */
object GuidePlacement {
    fun place(
        holeTop: Float,
        holeBottom: Float,
        containerHeight: Float,
        cardHeight: Float,
        safeTop: Float,
        safeBottom: Float,
        gap: Float,
        margin: Float
    ): GuideCardPlacement {
        val spaceBelow = (safeBottom - margin - (holeBottom + gap)).coerceAtLeast(0f)
        val spaceAbove = ((holeTop - gap) - (safeTop + margin)).coerceAtLeast(0f)
        val preferred = if ((holeTop + holeBottom) / 2f <= containerHeight / 2f) {
            GuideCardSide.BELOW
        } else GuideCardSide.ABOVE
        val other = if (preferred == GuideCardSide.BELOW) GuideCardSide.ABOVE else GuideCardSide.BELOW
        fun space(side: GuideCardSide) = if (side == GuideCardSide.BELOW) spaceBelow else spaceAbove
        val side = when {
            space(preferred) >= cardHeight -> preferred
            space(other) >= cardHeight -> other
            space(preferred) >= space(other) -> preferred
            else -> other
        }
        val maxHeight = space(side).coerceAtLeast(0f)
        val usedHeight = minOf(cardHeight, maxHeight)
        val y = when (side) {
            GuideCardSide.BELOW -> holeBottom + gap
            GuideCardSide.ABOVE -> holeTop - gap - usedHeight
        }.coerceIn(safeTop + margin, (safeBottom - margin - usedHeight).coerceAtLeast(safeTop + margin))
        return GuideCardPlacement(side, y, maxHeight)
    }
}

/**
 * 聚光引导宿主：遮罩拦截点击、目标挖洞、说明卡实心（浅色纯白/
 * 深色实心深色，不吃卡片透明度）。每步先跑页面 prepare（展开/
 * 滚动）再等锚点稳定约 350ms 展示；展示后冻结坐标，滚动与
 * 遮罩不逐帧重组。减少动画时不播淡入。
 */
@Composable
fun SpotlightGuideHost(
    guideId: GuideId,
    forceReplay: Boolean = false,
    /** 弹层/弹窗在场时为 true：不启动引导，弹层关闭后 effect 重跑再启动。 */
    blocked: Boolean = false,
    delayMs: Long = 450L,
    onFinished: () -> Unit = {}
) {
    val context = LocalContext.current
    val settings = LocalAppSettings.current
    val steps = GuideCatalog.steps[guideId].orEmpty()
    var state by remember(guideId) { mutableStateOf<GuideState>(GuideState.Idle) }
    var stableRect by remember(guideId) { mutableStateOf<Rect?>(null) }
    var shownStepCount by remember(guideId) { mutableIntStateOf(0) }
    var userDismissed by remember(guideId) { mutableStateOf(false) }
    val replayNonce = GuideReplayRequests.nonceOf(guideId)

    LaunchedEffect(guideId, forceReplay, replayNonce, settings.completedGuides, settings.onboardingDone, blocked) {
        if (blocked) return@LaunchedEffect
        if (!settings.onboardingDone) return@LaunchedEffect
        val replayPending = forceReplay || GuideReplayRequests.hasPending(guideId)
        if (!replayPending && (guideId.key in settings.completedGuides || GuideCompletionMirror.isDone(context, guideId.key))) return@LaunchedEffect
        if (!replayPending && state != GuideState.Idle) return@LaunchedEffect
        // 等页面转场落定再 prepare；锚点稳定门控会兜住残余移动。
        delay(delayMs)
        // delay 期间可能被新请求/标记变化取消重跑：消费与启动都放在
        // delay 之后，被取消的那一轮不会把 nonce 误消费掉。
        if (replayPending) GuideReplayRequests.consume(guideId)
        shownStepCount = 0
        userDismissed = false
        stableRect = null
        state = GuideStateMachine.start(steps.size)
    }

    val waitingStep = (state as? GuideState.Waiting)?.step
    LaunchedEffect(waitingStep) {
        val step = waitingStep ?: return@LaunchedEffect
        stableRect = null
        val anchor = steps.getOrNull(step)?.anchor ?: run {
            state = GuideState.Done; return@LaunchedEffect
        }
        // 先 prepare（展开表单/滚到锚点），遮罩还没出现，不抢帧；
        // prepare 超时不卡死，落回坐标等待判定。
        val prepared = withTimeoutOrNull(4_000L) {
            runCatching { GuidePrepare.run(guideId, anchor) }.getOrDefault(false)
        } ?: false
        // 有 prepare 的页给足滚动+展开时间并中途重试一次 prepare；
        // 无 prepare 且锚点本就不存在（如还没有候选卡）保持短等跳步。
        val timeoutMs = if (prepared || GuidePrepare.hasHandler(guideId)) 6_000L else 2_500L
        var last: Rect? = null
        var stableMs = 0L
        var waitedMs = 0L
        var retriedPrepare = false
        while (waitedMs < timeoutMs) {
            val rect = GuideAnchors.bounds[anchor]
            if (rect != null && GuideAnchors.isVisible(rect)) {
                if (last != null && rectClose(last, rect)) stableMs += 50L else stableMs = 0L
                last = rect
                if (stableMs >= 350L) {
                    stableRect = rect
                    shownStepCount += 1
                    state = GuideStateMachine.anchorReady(state)
                    return@LaunchedEffect
                }
            } else {
                stableMs = 0L; last = null
                if (!retriedPrepare && waitedMs >= 2_500L && GuidePrepare.hasHandler(guideId)) {
                    retriedPrepare = true
                    withTimeoutOrNull(3_000L) {
                        runCatching { GuidePrepare.run(guideId, anchor) }.getOrDefault(false)
                    }
                }
            }
            delay(50L); waitedMs += 50L
        }
        state = GuideStateMachine.anchorMissing(state, steps.size)
    }

    LaunchedEffect(state) {
        if (state == GuideState.Done) {
            if (GuideStateMachine.shouldMarkCompleted(shownStepCount, userDismissed)) {
                GuideCompletionMirror.mark(context, guideId.key)
                SettingsStore.markGuideCompleted(context, guideId.key)
            }
            onFinished()
        }
    }

    // 根尺寸探针：不展示时也量，供离屏判定；不拦截触摸，变化才写。
    Box(Modifier.fillMaxSize().onGloballyPositioned { coords ->
        val r = coords.boundsInRoot()
        if (abs(GuideAnchors.rootWidth - r.width) > 1f) GuideAnchors.rootWidth = r.width
        if (abs(GuideAnchors.rootHeight - r.height) > 1f) GuideAnchors.rootHeight = r.height
    })
    val showing = state as? GuideState.Showing ?: return
    val step = steps.getOrNull(showing.step) ?: return
    // 展示后冻结坐标：不再读锚点表，页面滚动/布局变化不逐帧重组宿主。
    val rect = stableRect ?: return
    val reduceMotion = !settings.pageTransition ||
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val alpha by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(if (reduceMotion) 0 else 220),
        label = "spotlightAlpha"
    )
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    val statusTop = WindowInsets.statusBars.getTop(density)
    // 实测卡高（首帧用估值，量到后 placement 自动校正一次）
    var measuredCardHeight by remember(guideId, showing.step) { mutableIntStateOf(0) }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { /* 遮罩拦截，不穿透到页面 */ } }
    ) {
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val pad = with(density) { 8.dp.toPx() }
        val hole = Rect(
            (rect.left - pad).coerceAtLeast(0f), (rect.top - pad).coerceAtLeast(0f),
            (rect.right + pad).coerceAtMost(maxW), (rect.bottom + pad).coerceAtMost(maxH)
        )
        Canvas(Modifier.fillMaxSize()) {
            // alpha 只在 draw 阶段读，淡入不触发重组；遮罩均匀置灰。
            val path = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(Offset.Zero, Size(size.width, size.height)))
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        hole, CornerRadius(16.dp.toPx(), 16.dp.toPx())
                    )
                )
            }
            drawPath(path, Color.Black.copy(alpha = 0.58f * alpha))
            // 挖洞边框克制：细边、低饱和白，不抢眼（旧版 2dp 高饱和主题色）
            drawRoundRect(
                color = Color.White.copy(alpha = 0.65f * alpha),
                topLeft = hole.topLeft, size = hole.size,
                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
        val marginPx = with(density) { 16.dp.toPx() }
        val cardWidthPx = minOf(with(density) { 320.dp.toPx() }, (maxW - marginPx * 2).coerceAtLeast(0f))
        val cardX = (hole.center.x - cardWidthPx / 2f)
            .coerceIn(marginPx, (maxW - cardWidthPx - marginPx).coerceAtLeast(marginPx))
        val estimatedCardHeight = with(density) { 176.dp.toPx() }
        val placement = GuidePlacement.place(
            holeTop = hole.top,
            holeBottom = hole.bottom,
            containerHeight = maxH,
            cardHeight = if (measuredCardHeight > 0) measuredCardHeight.toFloat() else estimatedCardHeight,
            safeTop = statusTop.toFloat(),
            safeBottom = maxH - maxOf(imeBottom, navBottom).toFloat(),
            gap = with(density) { 12.dp.toPx() },
            margin = marginPx
        )
        Column(
            modifier = Modifier
                .offset { IntOffset(cardX.roundToInt(), placement.y.roundToInt()) }
                .width(with(density) { cardWidthPx.toDp() })
                .heightIn(max = with(density) { placement.maxHeight.toDp() })
                .onSizeChanged { if (it.height > 0) measuredCardHeight = it.height }
                .clip(RoundedCornerShape(18.dp))
                // 实心不透明：浅色纯白、深色实心深色，绝不用吃透明度的 CardWhite
                .background(SurfaceGuideCard)
                .padding(16.dp)
        ) {
            // 正文区可滚动、按钮常驻：空间不够时限高也不挡按钮
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .qingJiVerticalScrollWithEdgeFade(rememberScrollState())
            ) {
                Text(s(step.title), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(s(step.body), fontSize = 13.sp, color = TextSecondary, lineHeight = 19.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                QingJiCapsuleButton(
                    s("跳过引导"),
                    onClick = { userDismissed = true; state = GuideStateMachine.skip() },
                    backgroundColor = SurfaceDialog
                )
                Spacer(Modifier.weight(1f))
                if (showing.step > 0) {
                    QingJiCapsuleButton(
                        s("上一步"),
                        onClick = { state = GuideStateMachine.previous(state) },
                        backgroundColor = SurfaceDialog
                    )
                    Spacer(Modifier.width(8.dp))
                }
                QingJiCapsuleButton(
                    s(if (showing.step >= steps.lastIndex) "完成引导" else "下一步"),
                    onClick = {
                        if (showing.step >= steps.lastIndex) userDismissed = true
                        state = GuideStateMachine.next(state, steps.size)
                    },
                    backgroundColor = QingJiGreen, contentColor = Color.White
                )
            }
            Spacer(Modifier.height(6.dp))
            Text("${showing.step + 1} / ${steps.size}", fontSize = 11.sp, color = TextSecondary)
        }
    }
}

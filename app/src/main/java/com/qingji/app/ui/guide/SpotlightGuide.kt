package com.qingji.app.ui.guide

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.components.QingJiCapsuleButton
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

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
            GuideStep("ai_config_voice", "语音转写", "语音默认用 AI 转写；没填 API Key 时会直接提示，不会录音白等。")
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
            GuideStep("home_record", "记一笔", "拍照、语音、文字都能记；AI 结果先出候选卡，确认后才入账。")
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
}

object GuideAnchors {
    val bounds = mutableStateMapOf<String, Rect>()
    /** 宿主根尺寸（px），判锚点是否在屏内；0 表示尚未量到。 */
    @Volatile var rootWidth: Float = 0f
    @Volatile var rootHeight: Float = 0f

    /** 锚点与屏幕交集占自身面积过半才算可见，离屏/被滚动带走不展示。 */
    fun isVisible(rect: Rect): Boolean {
        if (rect.width <= 0f || rect.height <= 0f) return false
        if (rootWidth <= 0f || rootHeight <= 0f) return rect.bottom > 0f && rect.right > 0f
        val ix = minOf(rect.right, rootWidth) - maxOf(rect.left, 0f)
        val iy = minOf(rect.bottom, rootHeight) - maxOf(rect.top, 0f)
        return ix > 0f && iy > 0f && ix * iy >= rect.width * rect.height * 0.5f
    }
}

fun Modifier.guideAnchor(id: String): Modifier = composed {
    DisposableEffect(id) {
        onDispose { GuideAnchors.bounds.remove(id) }
    }
    this.onGloballyPositioned { coords ->
        if (coords.isAttached) GuideAnchors.bounds[id] = coords.boundsInRoot()
    }
}

/**
 * 聚光引导宿主：遮罩拦截点击、目标挖洞、说明卡实心。
 * 锚点需连续稳定约 350ms 才展示；2.5s 还没有就跳步。
 * 键盘展开时说明卡上移避让；减少动画时不播淡入。
 */
@Composable
fun SpotlightGuideHost(
    guideId: GuideId,
    forceReplay: Boolean = false,
    delayMs: Long = 650L,
    onFinished: () -> Unit = {}
) {
    val context = LocalContext.current
    val settings = LocalAppSettings.current
    val steps = GuideCatalog.steps[guideId].orEmpty()
    var state by remember(guideId, forceReplay) { mutableStateOf<GuideState>(GuideState.Idle) }
    var stableRect by remember(guideId) { mutableStateOf<Rect?>(null) }

    LaunchedEffect(guideId, forceReplay, settings.completedGuides, settings.onboardingDone) {
        if (!settings.onboardingDone) return@LaunchedEffect
        if (!forceReplay && guideId.key in settings.completedGuides) return@LaunchedEffect
        delay(delayMs)
        if (state == GuideState.Idle) state = GuideStateMachine.start(steps.size)
    }

    val waitingStep = (state as? GuideState.Waiting)?.step
    LaunchedEffect(waitingStep) {
        val step = waitingStep ?: return@LaunchedEffect
        stableRect = null
        val anchor = steps.getOrNull(step)?.anchor ?: run {
            state = GuideState.Done; return@LaunchedEffect
        }
        var last: Rect? = null
        var stableMs = 0L
        var waitedMs = 0L
        while (waitedMs < 2_500L) {
            val rect = GuideAnchors.bounds[anchor]
            if (rect != null && GuideAnchors.isVisible(rect)) {
                if (last != null && rectClose(last, rect)) stableMs += 50L else stableMs = 0L
                last = rect
                if (stableMs >= 350L) {
                    stableRect = rect
                    state = GuideStateMachine.anchorReady(state)
                    return@LaunchedEffect
                }
            } else {
                stableMs = 0L; last = null
            }
            delay(50L); waitedMs += 50L
        }
        state = GuideStateMachine.anchorMissing(state, steps.size)
    }

    LaunchedEffect(state) {
        if (state == GuideState.Done) {
            SettingsStore.markGuideCompleted(context, guideId.key)
            onFinished()
        }
    }

    // 根尺寸探针：不展示时也量，供离屏判定；不拦截触摸。
    Box(Modifier.fillMaxSize().onGloballyPositioned { coords ->
        val r = coords.boundsInRoot()
        GuideAnchors.rootWidth = r.width
        GuideAnchors.rootHeight = r.height
    })
    val showing = state as? GuideState.Showing ?: return
    val step = steps.getOrNull(showing.step) ?: return
    val rect = GuideAnchors.bounds[step.anchor]?.takeIf { GuideAnchors.isVisible(it) } ?: stableRect ?: return
    val reduceMotion = !settings.pageTransition ||
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    val alpha by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(if (reduceMotion) 0 else 220),
        label = "spotlightAlpha"
    )
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { /* 遮罩拦截，不穿透到页面 */ } }
    ) {
        val density = LocalDensity.current
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val pad = with(density) { 8.dp.toPx() }
        val hole = Rect(
            (rect.left - pad).coerceAtLeast(0f), (rect.top - pad).coerceAtLeast(0f),
            (rect.right + pad).coerceAtMost(maxW), (rect.bottom + pad).coerceAtMost(maxH)
        )
        Canvas(Modifier.fillMaxSize()) {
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
            drawRoundRect(
                color = QingJiGreen.copy(alpha = alpha),
                topLeft = hole.topLeft, size = hole.size,
                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                style = Stroke(width = 2.dp.toPx())
            )
        }
        val cardWidth = 320.dp
        val cardX = with(density) {
            (hole.center.x - cardWidth.toPx() / 2f).coerceIn(16.dp.toPx(), (maxW - cardWidth.toPx() - 16.dp.toPx()).coerceAtLeast(16.dp.toPx()))
        }
        val below = hole.bottom + with(density) { 14.dp.toPx() }
        val cardY = if (below + with(density) { 190.dp.toPx() } < maxH - imeBottom) below
            else (hole.top - with(density) { 204.dp.toPx() }).coerceAtLeast(with(density) { 16.dp.toPx() })
        Column(
            modifier = Modifier
                .offset { IntOffset(cardX.roundToInt(), cardY.roundToInt()) }
                .widthIn(max = cardWidth)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(CardWhite)
                .padding(16.dp)
        ) {
            Text(s(step.title), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text(s(step.body), fontSize = 13.sp, color = TextSecondary, lineHeight = 19.sp)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                QingJiCapsuleButton(s("跳过引导"), onClick = { state = GuideStateMachine.skip() })
                Spacer(Modifier.weight(1f))
                if (showing.step > 0) {
                    QingJiCapsuleButton(s("上一步"), onClick = { state = GuideStateMachine.previous(state) })
                    Spacer(Modifier.width(8.dp))
                }
                QingJiCapsuleButton(
                    s(if (showing.step >= steps.lastIndex) "完成引导" else "下一步"),
                    onClick = { state = GuideStateMachine.next(state, steps.size) },
                    backgroundColor = QingJiGreen, contentColor = Color.White
                )
            }
            Spacer(Modifier.height(6.dp))
            Text("${showing.step + 1} / ${steps.size}", fontSize = 11.sp, color = TextSecondary)
        }
    }
}

private fun rectClose(a: Rect, b: Rect): Boolean =
    kotlin.math.abs(a.left - b.left) < 2f && kotlin.math.abs(a.top - b.top) < 2f &&
        kotlin.math.abs(a.width - b.width) < 2f && kotlin.math.abs(a.height - b.height) < 2f

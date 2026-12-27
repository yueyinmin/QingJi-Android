package com.qingji.app.ui.screen.aichat

import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.ui.theme.personaSharedTransitionEnabled
import kotlin.math.PI
import kotlin.math.sin

/**
 * v1.5.6 角色形象 A+C（mulin 选定）：头像右上角状态徽章 + 点头/庆祝小跳。
 *
 * 这里只放纯逻辑（状态映射、计时、防抖、动效曲线），不碰 Compose，
 * 方便单测锁住口径；绘制在 PersonaUi，状态来源在 AiChatViewModel。
 *
 * 边界：徽章/动效只改呈现，不改健康事实、计算、工具权限和候选确认；
 * 状态必须来自真实 AgentEvent / 真实终态（提案落卡、确认入账、失败、取消），
 * 不编状态。眨眼按 mulin 定版砍掉，不做。
 */

/** 头像徽章状态。null（不在枚举里）= 空闲，胶囊显示姓名、无徽章。 */
enum class PersonaBadgeStatus {
    /** 思考中：蓝底「?」 */
    Thinking,

    /** 查各类记录中：绿底「◎」 */
    CheckingRecords,

    /** 生成/整理中：紫底「…」 */
    Generating,

    /** 候选卡已生成、等用户确认：橙底「!」，确认前不庆祝 */
    WaitingConfirmation,

    /** 真完成（回复完成 / 确认入账）：绿底「✓」，短暂停留后回姓名 */
    Completed,

    /** 出错：红底「×」，留到下一次请求再覆盖 */
    Failed,

    /** 用户取消：灰底「—」，短暂停留，不庆祝 */
    Cancelled
}

/** 一次性微动效。id 单调递增，同一 id 只播一次（离屏回来不补播）。 */
enum class PersonaMotionKind { Nod, Celebrate }

data class PersonaMotionEvent(val id: Long, val kind: PersonaMotionKind)

/** 徽章线条图标种类，PersonaUi 用 Canvas 画白色线条，不用表情贴纸。 */
enum class PersonaBadgeGlyph { Question, Target, Ellipsis, Exclamation, Check, Cross, Dash }

data class PersonaBadgeVisual(
    val glyph: PersonaBadgeGlyph,
    /** 色底 ARGB；语义色固定，不跟用户主题色走，免得换主题后状态认不出。 */
    val colorArgb: Long,
    /** 无障碍描述的中文 key（走 s() 翻译）。 */
    val labelKey: String,
    /**
     * 非运行态时胶囊显示的文案 key；运行态（思考/查记录/生成）为 null，
     * 胶囊继续显示 stageLabel 的具体动态（查饮食记录中…等），口径照旧。
     */
    val capsuleLabelKey: String?
)

fun personaBadgeVisual(status: PersonaBadgeStatus): PersonaBadgeVisual = when (status) {
    PersonaBadgeStatus.Thinking -> PersonaBadgeVisual(
        PersonaBadgeGlyph.Question, 0xFF4A90D9, "思考中…", null
    )
    PersonaBadgeStatus.CheckingRecords -> PersonaBadgeVisual(
        PersonaBadgeGlyph.Target, 0xFF2E9E62, "查记录中…", null
    )
    PersonaBadgeStatus.Generating -> PersonaBadgeVisual(
        PersonaBadgeGlyph.Ellipsis, 0xFF8B6FC7, "生成中…", null
    )
    PersonaBadgeStatus.WaitingConfirmation -> PersonaBadgeVisual(
        PersonaBadgeGlyph.Exclamation, 0xFFE8930C, "等你确认", "等你确认"
    )
    PersonaBadgeStatus.Completed -> PersonaBadgeVisual(
        PersonaBadgeGlyph.Check, 0xFF2E9E62, "记好了", "记好了"
    )
    PersonaBadgeStatus.Failed -> PersonaBadgeVisual(
        PersonaBadgeGlyph.Cross, 0xFFE5544B, "出错了", "出错了"
    )
    PersonaBadgeStatus.Cancelled -> PersonaBadgeVisual(
        PersonaBadgeGlyph.Dash, 0xFF8B968D, "已取消", "已取消"
    )
}

/**
 * 真实 AgentEvent → 徽章状态。
 *
 * Completed 也映射到 Completed，但 ViewModel 不在事件到达时立刻显示：
 * 事件先于候选卡落卡，若本轮生成了候选卡，终态应是「等你确认」而不是
 * 「记好了」提前庆祝；由 ViewModel 在收尾时按 linkedProposalId 定终态。
 */
fun AgentEvent.personaBadgeStatus(): PersonaBadgeStatus = when (this) {
    AgentEvent.RequestReceived, is AgentEvent.Planned -> PersonaBadgeStatus.Thinking
    is AgentEvent.ToolStarted -> PersonaBadgeStatus.CheckingRecords
    // 查完记录回到模型下一轮，如实回思考（与 uiLabel 同口径）
    is AgentEvent.ToolCompleted -> PersonaBadgeStatus.Thinking
    AgentEvent.Streaming, AgentEvent.Analyzing -> PersonaBadgeStatus.Generating
    is AgentEvent.WaitingConfirmation -> PersonaBadgeStatus.WaitingConfirmation
    is AgentEvent.Completed -> PersonaBadgeStatus.Completed
    is AgentEvent.Failed -> PersonaBadgeStatus.Failed
    AgentEvent.Cancelled -> PersonaBadgeStatus.Cancelled
}

/** 完成态停留时长：mulin 预览定的约 1.6 秒。 */
const val PERSONA_COMPLETED_HOLD_MS = 1600L

/** 已取消灰徽章停留时长：短暂示意后回姓名，不庆祝。 */
const val PERSONA_CANCELLED_HOLD_MS = 1200L

/** 短暂态停留时长；null = 不是短暂态（运行态/等确认/出错不自动消失）。 */
fun personaTransientHoldMs(status: PersonaBadgeStatus): Long? = when (status) {
    PersonaBadgeStatus.Completed -> PERSONA_COMPLETED_HOLD_MS
    PersonaBadgeStatus.Cancelled -> PERSONA_CANCELLED_HOLD_MS
    else -> null
}

/**
 * 短暂态到期后回到什么：还有候选卡等确认就回「等你确认」，
 * 否则回空闲（胶囊显示姓名）。新请求在到期前到达时由 ViewModel
 * 直接覆盖状态并取消计时，不走这里。
 */
fun personaStatusAfterTransient(hasPendingProposal: Boolean): PersonaBadgeStatus? =
    if (hasPendingProposal) PersonaBadgeStatus.WaitingConfirmation else null

/**
 * 动效总开关：系统关动画（ANIMATOR_DURATION_SCALE==0）或应用内关掉
 * 页面切换动画时全静止——徽章静态显示、点头小跳停、呼吸停。
 * 复用共享转场同一判定，避免两套口径。
 */
fun personaMotionEnabled(pageTransition: Boolean, animatorDurationScale: Float): Boolean =
    personaSharedTransitionEnabled(pageTransition, animatorDurationScale)

/** 点头防抖：连续查多条记录时不连播，间隔内只点一次。 */
const val PERSONA_NOD_MIN_INTERVAL_MS = 900L

fun shouldPlayPersonaNod(lastNodAtMs: Long, nowMs: Long): Boolean =
    lastNodAtMs <= 0L || nowMs - lastNodAtMs >= PERSONA_NOD_MIN_INTERVAL_MS

/**
 * 一次性动效是否该播：关动画不播；同一 id 已播过不重播
 * （切页/退后台回来时 PersonaHeader 重新组合，旧事件不补播）。
 */
fun shouldPlayPersonaMotion(
    lastPlayedId: Long,
    event: PersonaMotionEvent?,
    motionEnabled: Boolean
): Boolean = motionEnabled && event != null && event.id != lastPlayedId

/**
 * 主头像尺寸随字号档等比放大（2026-12-27 mulin：大字版头像没有变大）。
 * 标准档 92dp 为基准，大字 115% 约 106dp、特大 130% 约 120dp；
 * 小字档不缩头像，避免人物反而变小。首页人格层与 AI 页共用同一函数，
 * 两端尺寸一致，共享 morph 只平移不缩放变形。
 */
fun personaAvatarSizeDp(fontScale: Float): Float =
    92f * fontScale.coerceIn(1f, 1.3f)

/** 徽章尺寸随头像等比走：标准 28dp，大字约 32dp，特大约 36dp。 */
fun personaBadgeSizeDp(avatarSizeDp: Int): Int = when {
    avatarSizeDp >= 114 -> 36
    avatarSizeDp >= 100 -> 32
    avatarSizeDp >= 92 -> 28
    avatarSizeDp >= 84 -> 26
    else -> 24
}

// ---------- 动效曲线（progress 0..1，端点都回 0，与呼吸浮动叠加不打架） ----------

/** 点头下沉量（dp）：中段最深约 3.5dp。 */
fun personaNodOffsetDp(progress: Float): Float =
    3.5f * sin(PI * progress.coerceIn(0f, 1f)).toFloat()

/** 点头 rotationX（度）：小角度约 9°，不把圆头像扭变形。 */
fun personaNodRotationX(progress: Float): Float =
    9f * sin(PI * progress.coerceIn(0f, 1f)).toFloat()

/** 庆祝小跳上移量（dp，负值向上）：一大跳约 8dp + 一小跳约 2.8dp。 */
fun personaCelebrateOffsetDp(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return if (p < 0.55f) {
        -8f * sin(PI * (p / 0.55f)).toFloat()
    } else {
        -2.8f * sin(PI * ((p - 0.55f) / 0.45f)).toFloat()
    }
}

/** 庆祝缩放：中段约 1.04，端点回 1。 */
fun personaCelebrateScale(progress: Float): Float =
    1f + 0.04f * sin(PI * progress.coerceIn(0f, 1f)).toFloat()

/** 叶子色粒子透明度：中段最亮，端点消失。 */
fun personaCelebrateParticleAlpha(progress: Float): Float =
    sin(PI * progress.coerceIn(0f, 1f)).toFloat()

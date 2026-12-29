package com.qingji.app.ui.theme

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * 首页人格头像 → AI 页头像的共享元素转场（2026-12-21 mulin 真机反馈：
 * 点头像进 AI 页硬切、无动画）。
 *
 * 两边本来就是同一个 PersonaHeader（标准档 92dp、大字档等比放大
 * 的头像 + 白胶囊压下半部），
 * 只是位置不同：首页在下拉人格层里，AI 页贴顶居中。给两边挂同一个
 * key 的 sharedElement，NavHost 转场期间头像胶囊就从首页位置 morph
 * 到 AI 页位置，返回时反向 morph 回人格层，其余内容照旧淡入淡出。
 *
 * 降级：设置里关掉「页面切换动画」，或系统动画缩放为 0（无障碍关动效）
 * 时不挂共享元素，只留原有淡入淡出，不硬切也不强行动。
 * Root 负责提供 scope 与开关，页面只挂 modifier，不感知导航结构。
 */

/** 首页与 AI 页 PersonaHeader 共用的共享元素 key，两边必须一致。 */
const val PERSONA_HEADER_SHARED_KEY = "persona-header"

/** 共享 morph 时长：400–500ms 减速档（太短像硬切、太长拖沓），页面淡变在 Root 同步到这个总时长。 */
const val PERSONA_SHARED_DURATION_MS = 450

/**
 * 共享元素转场时两页内容的淡变时序（头像进 AI 页、贴纸进餐详情共用）。
 *
 * 进场：旧页 140ms 先淡出，新页延迟 120ms 再淡入 330ms，总长与 morph
 * 的 450ms 对齐。旧版头像链路两页同为 200ms 无延迟交叉淡变，AI 页聊天
 * 卡里的实心食物图（煲仔饭缩略图）在首页还没退完时就透出来一闪而过，
 * 且内容 200ms 已全显、头像 morph 还剩 250ms 在飞（2026-12-27 mulin
 * 录屏）。餐详情同日已改延迟淡入，头像链路漏跟，现统一到同一组常量防漂移。
 *
 * 返回镜像：当前页 140ms 先淡出，来源页延迟 260ms、淡入 190ms，
 * 等 morph 接近落位才显形，总长同样 450ms，落位瞬间不双影。
 */
const val SHARED_PAGE_EXIT_MS = 140
const val SHARED_PAGE_ENTER_DELAY_MS = 120
const val SHARED_PAGE_ENTER_MS = 330
const val SHARED_PAGE_POP_ENTER_DELAY_MS = 260
const val SHARED_PAGE_POP_ENTER_MS = 190

/** 是否启用共享 morph：页面切换动画开着且系统没关动画才启用。 */
fun personaSharedTransitionEnabled(pageTransition: Boolean, animatorDurationScale: Float): Boolean =
    pageTransition && animatorDurationScale != 0f

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalNavAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }
val LocalPersonaSharedEnabled = compositionLocalOf { false }

/**
 * 给 PersonaHeader 挂共享元素。scope 缺失或降级关闭时原样返回，
 * 页面在预览/测试里单独组合也不会崩。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.personaHeaderSharedElement(): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val visibilityScope = LocalNavAnimatedVisibilityScope.current
    val enabled = LocalPersonaSharedEnabled.current
    if (!enabled || sharedScope == null || visibilityScope == null) return this
    return with(sharedScope) {
        this@personaHeaderSharedElement.sharedElement(
            state = rememberSharedContentState(PERSONA_HEADER_SHARED_KEY),
            animatedVisibilityScope = visibilityScope,
            boundsTransform = { _, _ ->
                tween(PERSONA_SHARED_DURATION_MS, easing = LinearOutSlowInEasing)
            },
            // clipInOverlayDuringTransition 默认 ParentClip（本版本无公开
            // 引用，显式传参编译不过）；形状裁剪靠下方 sharedElement 后 clip。
            zIndexInOverlay = 2f
        )
            // 形状裁剪必须放在 sharedElement 之后（官方口径），
            // 只在内容内部 clip 转场中不生效。
            .clip(RoundedCornerShape(28.dp))
    }
}

/**
 * 食物贴纸 → 餐详情大图的共享元素转场（2026-12-26 mulin 批准竞品动画链路：
 * 点贴纸放大进详情、返回缩回原位）。
 *
 * key 按来源面 + logId 区分（2026-12-26 mulin 录屏：进日历时首页贴纸
 * 飞过去）。旧版只按 logId，首页时间轴与日历当天明细/小票同 key，
 * 导航转场两页同在组合时共享层把首页贴纸 morph 到日历行——不是进详情
 * 却飞图。来源面分命名空间后，进日历/小票无同 key 不飞，点贴纸进详情
 * 时详情按来源面匹配同一 key，放大 morph 与返回缩回照常。
 * 详情缩略条、月历圆格、餐卡行不挂，避免同 key 冲突。
 * 降级口径与人格头像一致：关页面切换动画或系统关动效时不挂，
 * 只留页面横滑/淡变，不硬切也不强行动。
 */
fun foodStickerSharedKey(logId: Long, source: String = "home"): String =
    "food-sticker-$source-$logId"

/**
 * 详情内选中菜的对账（纯函数，六用例代码层锁）：
 * - 点第一/二道进来：initial 在列表里就选它，key 随它；
 * - 详情内切换/同组循环：selected 在列表里就保持，返回 key 跟随当前选中，
 *   不再固定 initialLogId 飞回点进来那道；
 * - 删掉选中：落到原位置的下一道（没有则上一道），不跳回 initial/首道；
 * - 列表空返回 null。
 */
fun reconcileMealDetailSelectedId(
    previousIds: List<Long>,
    currentIds: List<Long>,
    selectedId: Long?,
    initialLogId: Long
): Long? {
    if (currentIds.isEmpty()) return null
    if (selectedId != null && selectedId in currentIds) return selectedId
    if (selectedId != null && previousIds.isNotEmpty()) {
        val idx = previousIds.indexOf(selectedId)
        if (idx >= 0) return currentIds[idx.coerceAtMost(currentIds.lastIndex)]
    }
    return initialLogId.takeIf { it in currentIds } ?: currentIds.first()
}

/** 同贴纸组内循环切换下一道（末道回首道）；当前不在组内选首道。 */
fun nextCyclicLogId(groupIds: List<Long>, currentId: Long): Long? {
    if (groupIds.isEmpty()) return null
    val idx = groupIds.indexOf(currentId)
    return if (idx < 0) groupIds.first() else groupIds[(idx + 1) % groupIds.size]
}

/**
 * 连点防叠详情：已在详情页、或距上次打开不足 morph 时长（450ms，
 * 转场还没落位 currentDestination 可能还没更新）时拒绝再次打开。
 */
fun canOpenMealDetail(
    alreadyOnMealDetail: Boolean,
    lastOpenAtMs: Long,
    nowMs: Long,
    windowMs: Long = FOOD_STICKER_SHARED_DURATION_MS.toLong()
): Boolean = !alreadyOnMealDetail && nowMs - lastOpenAtMs >= windowMs

/** 贴纸 morph 时长：与头像进 AI 页同为 450ms 减速档（2026-12-26 mulin 真机：
 *  详情点击抽搐、不如头像顺畅，两条链路本应一致）；页面淡变在 Root 对齐此总长。 */
const val FOOD_STICKER_SHARED_DURATION_MS = 450

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.foodStickerSharedElement(logId: Long, source: String = "home"): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val visibilityScope = LocalNavAnimatedVisibilityScope.current
    val enabled = LocalPersonaSharedEnabled.current
    if (!enabled || sharedScope == null || visibilityScope == null || logId <= 0L) return this
    return with(sharedScope) {
        // 复用头像转场口径（450ms 减速、ParentClip、sharedElement 后裁剪），
        // 区别只在食物要放大：84dp→220dp 用 sharedBounds +
        // RemeasureToBounds 按目标尺寸重测内容（emoji 字号/贴纸解码随
        // bounds 长），不用 sharedElement 图形拉伸小图——拉伸正是
        // 放大过程抽搐发糊、与页面淡变串扰重影的来源（官方 resizeMode 口径）。
        // enter/exit 只淡内容不淡 bounds，放大本身由 boundsTransform 驱动。
        this@foodStickerSharedElement.sharedBounds(
            sharedContentState = rememberSharedContentState(foodStickerSharedKey(logId, source)),
            animatedVisibilityScope = visibilityScope,
            enter = fadeIn(tween(FOOD_STICKER_SHARED_DURATION_MS, easing = LinearOutSlowInEasing)),
            exit = fadeOut(tween(140, easing = LinearOutSlowInEasing)),
            boundsTransform = { _, _ ->
                tween(FOOD_STICKER_SHARED_DURATION_MS, easing = LinearOutSlowInEasing)
            },
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            zIndexInOverlay = 1f
        ).clip(RoundedCornerShape(percent = 18))
    }
}

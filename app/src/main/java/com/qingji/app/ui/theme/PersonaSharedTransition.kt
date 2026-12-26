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
 * 两边本来就是同一个 PersonaHeader（92dp 头像 + 白胶囊压下半部），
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
            // 共享元素在 overlay 渲染、逃逸父级裁剪（官方口径）：不设
            // ParentClip 时点头像几帧实物图会突出来（2026-12-26 mulin 录屏）。
            clipInOverlayDuringTransition =
                SharedTransitionScope.OverlayClip.ParentClip,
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
 * key 按 logId 区分：同一屏每条记录只在一处挂（首页时间轴 / 小票 /
 * 日历当天明细三选一的来源面 + 详情大图），同 logId 绝不在同屏出现两次，
 * 否则 SharedTransitionLayout 同 key 双注册会串图。详情缩略条、月历圆格、
 * 餐卡行不挂，避免与大图/明细行同 key 冲突。
 * 降级口径与人格头像一致：关页面切换动画或系统关动效时不挂，
 * 只留页面横滑/淡变，不硬切也不强行动。
 */
fun foodStickerSharedKey(logId: Long): String = "food-sticker-$logId"

/** 贴纸 morph 时长：与头像进 AI 页同为 450ms 减速档（2026-12-26 mulin 真机：
 *  详情点击抽搐、不如头像顺畅，两条链路本应一致）；页面淡变在 Root 对齐此总长。 */
const val FOOD_STICKER_SHARED_DURATION_MS = 450

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.foodStickerSharedElement(logId: Long): Modifier {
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
            state = rememberSharedContentState(foodStickerSharedKey(logId)),
            animatedVisibilityScope = visibilityScope,
            enter = fadeIn(tween(FOOD_STICKER_SHARED_DURATION_MS, easing = LinearOutSlowInEasing)),
            exit = fadeOut(tween(140, easing = LinearOutSlowInEasing)),
            boundsTransform = { _, _ ->
                tween(FOOD_STICKER_SHARED_DURATION_MS, easing = LinearOutSlowInEasing)
            },
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            clipInOverlayDuringTransition =
                SharedTransitionScope.OverlayClip.ParentClip,
            zIndexInOverlay = 1f
        ).clip(RoundedCornerShape(percent = 18))
    }
}

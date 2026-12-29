package com.qingji.app.ui.screen.aichat

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.qingji.app.R
import com.qingji.app.domain.ai.persona.PersonaDefinition
import com.qingji.app.domain.ai.persona.displayName
import com.qingji.app.domain.ai.persona.PersonaRegistry
import com.qingji.app.domain.ai.persona.PersonaSnapshot
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.theme.LocalNavAnimatedVisibilityScope
import com.qingji.app.domain.ai.persona.PersonaStyleProfile
import com.qingji.app.domain.ai.persona.PersonaStyleSettings
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 内置人物图映射；未知 key 回退大肥鱼，图缺失不崩。 */
fun personaDrawableRes(imageKey: String): Int = when (imageKey) {
    "gentle" -> R.drawable.persona_gentle
    "tsundere" -> R.drawable.persona_tsundere
    "energetic" -> R.drawable.persona_energetic
    "strategist" -> R.drawable.persona_strategist
    "literary" -> R.drawable.persona_literary
    "coach" -> R.drawable.persona_coach
    "clingy" -> R.drawable.persona_clingy
    else -> R.drawable.persona_humorous
}

@Composable
fun PersonaAvatar(
    imageKey: String,
    imagePath: String,
    modifier: Modifier = Modifier,
    breathing: Boolean = false,
    breathingPaused: Boolean = false
) {
    val context = LocalContext.current
    val reduceMotion = remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            ) == 0f
        }.getOrDefault(false)
    }
    var offsetY = 0f
    var scale = 1f
    if (breathing && !reduceMotion) {
        val transition = rememberInfiniteTransition(label = "persona-breathing")
        val t by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600),
                repeatMode = RepeatMode.Reverse
            ),
            label = "persona-breathing-t"
        )
        // 转场期间两边头像各跑一份呼吸、相位不同，morph 叠加就抽搐
        // （2026-12-22 mulin 录屏）。幅度平滑收至 0 再放开，不硬停跳位。
        val amp by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (breathingPaused) 0f else 1f,
            animationSpec = tween(durationMillis = 180),
            label = "persona-breathing-amp"
        )
        offsetY = -5f * t * amp
        scale = 1f + 0.02f * t * amp
    }
    val density = LocalDensity.current
    val animated = modifier.graphicsLayer {
        translationY = with(density) { offsetY.dp.toPx() }
        scaleX = scale
        scaleY = scale
    }
    if (imagePath.isNotBlank() && File(imagePath).exists()) {
        AsyncImage(
            model = File(imagePath),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = animated.clip(CircleShape)
        )
    } else {
        Image(
            painter = painterResource(personaDrawableRes(imageKey)),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = animated.clip(CircleShape)
        )
    }
}

/**
 * v1.5.4 顶部人物（仿 Muse 排法）：头像居中浮在渐变遮挡上，
 * 胶囊压在头像下半部——平时只显示 AI 管家姓名，工作时同一颗胶囊
 * 换成动态文字（思考中/查记录中/生成中/等你确认），做完换回姓名。
 * 点头像或胶囊打开换人物抽屉，不再单独挂按钮。
 * 胶囊宽度随文字伸缩、中心不动，本身不跟头像浮，免得文字晃。
 * 呼吸浮动只在页面可见时跑（离屏即不组合），系统关动画时静止。
 *
 * v1.5.6 A+C（mulin 选定）：头像右上角加状态徽章（思考?蓝/查记录◎绿/
 * 生成…紫/等确认!橙/记好了✓绿/出错×红/已取消灰—），胶囊文字照旧；
 * 有徽章时去掉胶囊里的绿点，避免双信号重复播报（无徽章但有动态文字时
 * 保留绿点兜底）。查完记录点头一次、真完成庆祝小跳一次（带叶子色
 * 粒子），与呼吸叠加；关系统动画或关页面切换动画时徽章静止、
 * 点头小跳呼吸全停，徽章本身静态显示。眨眼不做。
 * 首页下拉人格层复用本组件但不传状态（首页无 Agent 状态源），
 * 保持空闲无徽章，不编状态；自定义人物同样显示徽章（与图片无关）。
 */
@Composable
fun PersonaHeader(
    persona: PersonaSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 头像下动态状态（思考中/查记录中/生成中）；null = 空闲，胶囊显示姓名。 */
    statusLabel: String? = null,
    /** v1.5.6 状态徽章；null = 无徽章（空闲/首页下拉层）。 */
    badgeStatus: PersonaBadgeStatus? = null,
    /** v1.5.6 一次性点头/庆祝事件；同一 id 只播一次，离屏回来不补播。 */
    motionEvent: PersonaMotionEvent? = null
) {
    val fontScale = LocalDensity.current.fontScale
    // 大字档头像随字号等比变大（92→约106→约120dp），不再反向缩小；
    // 首页层高与 AI 页消息顶距同步预留增量，放大后不遮一句话/首条消息。
    val avatarSize = personaAvatarSizeDp(fontScale).dp
    val context = LocalContext.current
    val animatorScale = remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            )
        }.getOrDefault(1f)
    }
    val motionEnabled = personaMotionEnabled(
        pageTransition = LocalAppSettings.current.pageTransition,
        animatorDurationScale = animatorScale
    )
    // 首页↔AI 页共享 morph 进行中：呼吸收幅、胶囊不弹簧伸缩、
    // 按压不缩放，三处独立动画叠加正是头像抽搐来源。
    val navTransitionRunning =
        LocalNavAnimatedVisibilityScope.current?.transition?.isRunning == true

    // 一次性动效：首次组合时已有的事件视为已播（切页回来不补播），
    // 之后 id 变化才播；关动画时直接记为已播，不排队等开动画再补。
    var lastPlayedMotionId by remember { mutableStateOf(motionEvent?.id ?: 0L) }
    var activeMotion by remember { mutableStateOf<PersonaMotionEvent?>(null) }
    val motionProgress = remember { Animatable(0f) }
    LaunchedEffect(motionEvent?.id, motionEnabled) {
        val event = motionEvent ?: return@LaunchedEffect
        if (!shouldPlayPersonaMotion(lastPlayedMotionId, event, motionEnabled)) {
            lastPlayedMotionId = event.id
            if (!motionEnabled) activeMotion = null
            return@LaunchedEffect
        }
        lastPlayedMotionId = event.id
        activeMotion = event
        motionProgress.snapTo(0f)
        motionProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = if (event.kind == PersonaMotionKind.Nod) 420 else 620
            )
        )
        activeMotion = null
        motionProgress.snapTo(0f)
    }
    val density = LocalDensity.current
    val progress = motionProgress.value
    val nodActive = activeMotion?.kind == PersonaMotionKind.Nod
    val celebrateActive = activeMotion?.kind == PersonaMotionKind.Celebrate

    Column(
        // 按压 A 版（浅绿底轻缩裁圆角），不用裸 clickable 的灰方片
        // 固定宽度：首页与 AI 页胶囊文字宽不同时头部 bounds 宽度不一致，
        // morph 横向缩放把圆头像拉成椭圆、实物图几帧突出来；两端同宽只平移。
        modifier = modifier.width(168.dp)
            .pressable(cornerRadius = 24.dp, scaleOnPress = false) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.BottomCenter) {
            // 头像 + 徽章 + 粒子同层变换：点头/小跳时徽章跟着走，不脱节；
            // 胶囊不在这层里，文字不晃（与呼吸浮动同口径）。
            Box(
                modifier = Modifier
                    .size(avatarSize)
                    .graphicsLayer {
                        val offsetDp = when {
                            nodActive -> personaNodOffsetDp(progress)
                            celebrateActive -> personaCelebrateOffsetDp(progress)
                            else -> 0f
                        }
                        translationY = with(density) { offsetDp.dp.toPx() }
                        rotationX = if (nodActive) personaNodRotationX(progress) else 0f
                        cameraDistance = 20f * density.density
                        val scale = if (celebrateActive) personaCelebrateScale(progress) else 1f
                        scaleX = scale
                        scaleY = scale
                    }
            ) {
                PersonaAvatar(
                    imageKey = persona.imageKey,
                    imagePath = persona.imagePath,
                    breathing = motionEnabled,
                    breathingPaused = navTransitionRunning,
                    modifier = Modifier
                        .size(avatarSize)
                        .shadow(10.dp, CircleShape)
                        .border(3.dp, CardWhite.copy(alpha = 0.95f), CircleShape)
                )
                if (celebrateActive) {
                    PersonaCelebrateParticles(
                        progress = progress,
                        modifier = Modifier
                            .size(avatarSize + 28.dp)
                            .align(Alignment.Center)
                    )
                }
                if (badgeStatus != null) {
                    PersonaStatusBadge(
                        status = badgeStatus,
                        badgeSizeDp = personaBadgeSizeDp(avatarSize.value.toInt()),
                        motionEnabled = motionEnabled,
                        // 骑在头像右上边缘：只探出右上一点，不伸出顶部被首页
                        // 人格层/AI 页顶边裁掉；徽章随头像等比放大。
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 3.dp, y = 1.dp)
                    )
                }
            }
            // 胶囊压头像下半部：负偏移让它骑在头像下沿上
            Row(
                modifier = Modifier
                    .offset(y = 14.dp)
                    .shadow(8.dp, RoundedCornerShape(999.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(CardWhite.copy(alpha = 0.96f))
                    .animateContentSize(
                        animationSpec = if (motionEnabled && !navTransitionRunning) {
                            spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        } else {
                            tween(durationMillis = 0)
                        }
                    )
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 有徽章时去绿点：徽章已给一眼状态，绿点再呼吸是双信号；
                // 无徽章但有动态文字（排队等）保留绿点兜底。
                if (statusLabel != null && badgeStatus == null) {
                    var dotAlpha = 1f
                    if (motionEnabled) {
                        val transition = rememberInfiniteTransition(label = "persona-status-dot")
                        val a by transition.animateFloat(
                            initialValue = 0.35f, targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 700),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "persona-status-dot-alpha"
                        )
                        dotAlpha = a
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .graphicsLayer { alpha = dotAlpha }
                            .clip(CircleShape)
                            .background(QingJiGreenDark)
                    )
                    Spacer(Modifier.width(7.dp))
                }
                Text(
                    // 运行态显 stageLabel 具体动态；等确认/记好了/出错/已取消
                    // 显徽章同口径文案；其余显姓名。胶囊文字口径照旧。
                    text = statusLabel
                        ?: badgeStatus?.let { personaBadgeVisual(it).capsuleLabelKey }?.let { s(it) }
                        ?: persona.displayName(com.qingji.app.ui.i18n.LocalUiLang.current),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        // 给压下来的胶囊留位，避免盖住下面第一条消息
        Spacer(Modifier.height(18.dp))
    }
}

/**
 * 状态徽章：圆形色底 + 白色线条图标 + 白描边，与八人格/自定义图无关，
 * 一套共用。关动画时静态显示（不弹入、不闪烁）。
 */
@Composable
private fun PersonaStatusBadge(
    status: PersonaBadgeStatus,
    badgeSizeDp: Int,
    motionEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val visual = personaBadgeVisual(status)
    val description = s(visual.labelKey)
    val scale = remember { Animatable(1f) }
    LaunchedEffect(status, motionEnabled) {
        if (motionEnabled) {
            scale.snapTo(0.7f)
            scale.animateTo(1f, animationSpec = tween(durationMillis = 180))
        } else {
            scale.snapTo(1f)
        }
    }
    Box(
        modifier = modifier
            .size(badgeSizeDp.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .shadow(4.dp, CircleShape)
            .clip(CircleShape)
            .background(Color(visual.colorArgb))
            // 硬编码核查：彩色徽章上白描边/白字形为 on-color，保留
            .border(2.dp, Color.White, CircleShape)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size((badgeSizeDp * 0.62f).dp)) {
            val stroke = size.minDimension * 0.11f
            val white = Color.White
            val cx = size.width / 2f
            val cy = size.height / 2f
            when (visual.glyph) {
                PersonaBadgeGlyph.Question -> {
                    // 问号上半弧 + 竖笔 + 圆点
                    drawArc(
                        color = white,
                        startAngle = -200f,
                        sweepAngle = 250f,
                        useCenter = false,
                        topLeft = Offset(cx - size.width * 0.26f, cy - size.height * 0.42f),
                        size = androidx.compose.ui.geometry.Size(
                            size.width * 0.52f, size.height * 0.52f
                        ),
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                    drawLine(
                        white,
                        Offset(cx + size.width * 0.17f, cy + size.height * 0.04f),
                        Offset(cx, cy + size.height * 0.20f),
                        strokeWidth = stroke, cap = StrokeCap.Round
                    )
                    drawCircle(white, radius = stroke * 0.62f, center = Offset(cx, cy + size.height * 0.40f))
                }
                PersonaBadgeGlyph.Target -> {
                    drawCircle(
                        white, radius = size.minDimension * 0.34f,
                        center = Offset(cx, cy), style = Stroke(width = stroke)
                    )
                    drawCircle(
                        white, radius = size.minDimension * 0.15f,
                        center = Offset(cx, cy), style = Stroke(width = stroke)
                    )
                }
                PersonaBadgeGlyph.Ellipsis -> {
                    listOf(-0.30f, 0f, 0.30f).forEach { dx ->
                        drawCircle(
                            white, radius = stroke * 0.72f,
                            center = Offset(cx + size.width * dx, cy)
                        )
                    }
                }
                PersonaBadgeGlyph.Exclamation -> {
                    drawLine(
                        white,
                        Offset(cx, cy - size.height * 0.38f),
                        Offset(cx, cy + size.height * 0.14f),
                        strokeWidth = stroke, cap = StrokeCap.Round
                    )
                    drawCircle(white, radius = stroke * 0.62f, center = Offset(cx, cy + size.height * 0.36f))
                }
                PersonaBadgeGlyph.Check -> {
                    drawLine(
                        white,
                        Offset(cx - size.width * 0.34f, cy + size.height * 0.02f),
                        Offset(cx - size.width * 0.10f, cy + size.height * 0.30f),
                        strokeWidth = stroke, cap = StrokeCap.Round
                    )
                    drawLine(
                        white,
                        Offset(cx - size.width * 0.10f, cy + size.height * 0.30f),
                        Offset(cx + size.width * 0.36f, cy - size.height * 0.32f),
                        strokeWidth = stroke, cap = StrokeCap.Round
                    )
                }
                PersonaBadgeGlyph.Cross -> {
                    val r = size.minDimension * 0.28f
                    drawLine(
                        white, Offset(cx - r, cy - r), Offset(cx + r, cy + r),
                        strokeWidth = stroke, cap = StrokeCap.Round
                    )
                    drawLine(
                        white, Offset(cx + r, cy - r), Offset(cx - r, cy + r),
                        strokeWidth = stroke, cap = StrokeCap.Round
                    )
                }
                PersonaBadgeGlyph.Dash -> {
                    drawLine(
                        white,
                        Offset(cx - size.width * 0.30f, cy),
                        Offset(cx + size.width * 0.30f, cy),
                        strokeWidth = stroke, cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

/** 庆祝小跳的叶子色粒子：几颗小圆点向外散开后消失，克制不俗。 */
@Composable
private fun PersonaCelebrateParticles(progress: Float, modifier: Modifier = Modifier) {
    val alpha = personaCelebrateParticleAlpha(progress)
    if (alpha <= 0.01f) return
    val colors = listOf(
        Color(0xFF2E9E62), Color(0xFF7BC47F), Color(0xFF1F8A70),
        Color(0xFF2E9E62), Color(0xFF7BC47F), Color(0xFF1F8A70), Color(0xFF7BC47F)
    )
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val baseRadius = size.minDimension / 2f - 14.dp.toPx()
        val radius = baseRadius + progress * 10.dp.toPx()
        colors.forEachIndexed { index, color ->
            // 只在上半圈和两侧散，不压胶囊
            val angle = PI * (0.08 + index * 0.14)
            val x = center.x + (cos(angle) * radius).toFloat()
            val y = center.y - (sin(angle) * radius).toFloat()
            drawCircle(
                color = color.copy(alpha = alpha),
                radius = (2.6f - progress * 0.9f).dp.toPx(),
                center = Offset(x, y)
            )
        }
    }
}

/** 人格选择抽屉：预设横滑卡 + 自定义列表 + 新建入口。 */
@Composable
fun PersonaPickerSheet(
    currentId: String,
    currentName: String,
    customs: List<PersonaDefinition>,
    style: PersonaStyleSettings,
    onSelect: (PersonaDefinition) -> Unit,
    onStyleChange: (PersonaStyleSettings) -> Unit,
    onStyleProfile: (PersonaStyleProfile) -> Unit,
    onAddCustom: () -> Unit,
    onEditCustom: (PersonaDefinition) -> Unit,
    /** v1.5.8 酒馆角色卡导入（PNG/JSON，确认预览后才写入）。 */
    onImportCard: () -> Unit = {},
    /** v1.5.8 把自定义人物导出为角色卡（PNG/JSON 分享或另存）。 */
    onExportCustom: (PersonaDefinition) -> Unit = {},
    onDismiss: () -> Unit
) {
    AppBottomSheet(
        title = s("换个陪你记录的人物"),
        subtitle = s("只换说话风格，记录和确认规则不变"),
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .qingJiVerticalScrollWithEdgeFade()
                .padding(bottom = 12.dp)
        ) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)
            ) {
                items(PersonaRegistry.presets, key = { it.id }) { preset ->
                    PersonaCard(preset, selected = preset.id == currentId) { onSelect(preset) }
                }
            }
            if (customs.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    s("我的人物"),
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)
                ) {
                    items(customs, key = { it.id }) { custom ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PersonaCard(custom, selected = custom.id == currentId) { onSelect(custom) }
                            Row {
                                Text(
                                    s("编辑"),
                                    fontSize = 11.sp, color = QingJiGreenDark,
                                    modifier = Modifier.clickable { onEditCustom(custom) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                                Text(
                                    s("导出角色卡"),
                                    fontSize = 11.sp, color = QingJiGreenDark,
                                    modifier = Modifier.clickable { onExportCustom(custom) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            PersonaStyleSection(
                currentId = currentId,
                currentName = currentName,
                style = style,
                onStyleChange = onStyleChange,
                onStyleProfile = onStyleProfile
            )
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(QingJiGreenLight)
                    .clickable { onAddCustom() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(s("+ 自定义人物（上传图片 + 写人设）"), fontSize = 13.sp, color = QingJiGreenDark)
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CardWhite)
                    .border(1.dp, TextSecondary.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                    .clickable { onImportCard() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(s("导入角色卡（PNG / JSON）"), fontSize = 13.sp, color = TextPrimary)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                s("角色卡只导入名字和说话风格，卡里的系统提示会被丢弃，不会改记录和确认规则。导入前会先给你看。"),
                fontSize = 11.sp, color = TextSecondary, lineHeight = 15.sp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

/**
 * v1.5.4 风格滑杆 B 版：温和/均衡/犀利快捷档一点全变，下面五根细调。
 * 拖动时只改本地草稿，松手才落盘，避免每帧写 DataStore；改完当前会话立刻生效。
 * 每个人格各记一份，标题带当前人物名避免调错人。
 */
@Composable
private fun PersonaStyleSection(
    currentId: String,
    currentName: String,
    style: PersonaStyleSettings,
    onStyleChange: (PersonaStyleSettings) -> Unit,
    onStyleProfile: (PersonaStyleProfile) -> Unit
) {
    var draft by remember(currentId, style) { mutableStateOf(style) }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s("说话风格") + " · " + currentName,
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                s("恢复默认"),
                fontSize = 11.sp, color = QingJiGreenDark,
                modifier = Modifier
                    .clickable { onStyleChange(PersonaRegistry.defaultStyleFor(currentId)) }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PersonaStyleProfile.entries.forEach { profile ->
                val selected = draft.matchingProfile() == profile
                Text(
                    s(profile.label),
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) QingJiGreenDark else TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) QingJiGreenLight else CardWhite)
                        .then(
                            if (selected) Modifier.border(1.dp, QingJiGreenDark, RoundedCornerShape(999.dp))
                            else Modifier
                        )
                        .clickable { draft = profile.settings; onStyleProfile(profile) }
                        .padding(horizontal = 18.dp, vertical = 7.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        StyleSliderRow(s("温暖"), draft.warmth, { draft = draft.copy(warmth = it) }) { onStyleChange(draft) }
        StyleSliderRow(s("幽默"), draft.humor, { draft = draft.copy(humor = it) }) { onStyleChange(draft) }
        StyleSliderRow(s("直接"), draft.directness, { draft = draft.copy(directness = it) }) { onStyleChange(draft) }
        StyleSliderRow(s("主动"), draft.proactivity, { draft = draft.copy(proactivity = it) }) { onStyleChange(draft) }
        StyleSliderRow(s("表达长度"), draft.verbosity, { draft = draft.copy(verbosity = it) }) { onStyleChange(draft) }
        Text(
            s("只改说话方式，不改记录、计算和确认规则；每个人物各记一份，改完立刻生效。"),
            fontSize = 11.sp, color = TextSecondary, lineHeight = 15.sp
        )
    }
}

@Composable
private fun StyleSliderRow(
    label: String,
    value: Int,
    onDraftChange: (Int) -> Unit,
    onFinished: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            label, fontSize = 13.sp, color = TextPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(64.dp)
        )
        com.qingji.app.ui.components.QingJiSlider(
            value = value.toFloat(),
            onValueChange = { onDraftChange(it.toInt().coerceIn(0, 100)) },
            onValueChangeFinished = onFinished,
            valueRange = 0f..100f,
            modifier = Modifier.weight(1f)
        )
        Text(
            value.toString(), fontSize = 12.sp, color = TextSecondary,
            maxLines = 1, modifier = Modifier.width(32.dp)
        )
    }
}

@Composable
private fun PersonaCard(
    definition: PersonaDefinition,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(92.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (selected) Modifier.border(2.dp, QingJiGreenDark, RoundedCornerShape(16.dp))
                else Modifier
            )
            .background(if (selected) QingJiGreenLight else CardWhite)
            .clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = 6.dp)
    ) {
        PersonaAvatar(
            imageKey = definition.imageKey,
            imagePath = definition.imagePath,
            modifier = Modifier.size(60.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            definition.displayName(com.qingji.app.ui.i18n.LocalUiLang.current), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            s(definition.label), fontSize = 11.sp, color = TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (definition.example.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                definition.example, fontSize = 10.sp, color = TextSecondary,
                maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 13.sp
            )
        }
    }
}

/** 自定义人物编辑：名字 + 图片 + 整段人设；保存后立即切到这个人物。 */
@Composable
fun CustomPersonaEditorDialog(
    existing: PersonaDefinition?,
    pickedImagePath: String,
    onPickImage: () -> Unit,
    onSave: (name: String, prompt: String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var prompt by remember(existing?.id) { mutableStateOf(existing?.customPrompt.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        containerColor = com.qingji.app.ui.theme.SurfaceDialog,
        onDismissRequest = onDismiss,
        title = { Text(s(if (existing == null) "自定义人物" else "编辑人物")) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .qingJiVerticalScrollWithEdgeFade()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PersonaAvatar(
                        imageKey = existing?.imageKey.orEmpty(),
                        imagePath = pickedImagePath.ifBlank { existing?.imagePath.orEmpty() },
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        s("上传人物图片"),
                        // 同类胶囊统一轻断食配色：极浅半透底+深灰字+细描边
                        fontSize = 13.sp, color = TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(com.qingji.app.ui.theme.CardWhite)
                            .border(1.dp, TextSecondary.copy(alpha = 0.10f), RoundedCornerShape(999.dp))
                            .clickable { onPickImage() }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(PersonaRegistry.CUSTOM_NAME_MAX_CHARS) },
                    singleLine = true,
                    label = { Text(s("名字")) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text(s("人设（整段写：性格、说话方式、口头禅…）")) },
                    placeholder = { Text(s("例如：你是我多年的健身搭子，说话直来直去，爱用短句催我记录…")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)
                )
                Text(
                    "${prompt.length} / ${PersonaRegistry.CUSTOM_PROMPT_MAX_CHARS}",
                    fontSize = 11.sp, color = TextSecondary
                )
                Text(
                    s("人设只改变说话风格；最后还是陪你做减脂记录，数据和确认规则不会变。"),
                    fontSize = 11.sp, color = TextSecondary, lineHeight = 15.sp
                )
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, fontSize = 12.sp, color = DangerRed)
                }
                if (onDelete != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        s("删除这个人物"),
                        fontSize = 13.sp, color = DangerRed,
                        modifier = Modifier.clickable { onDelete() }.padding(vertical = 6.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val problem = PersonaRegistry.validateCustom(name, prompt)
                if (problem != null) error = problem else onSave(name.trim(), prompt.trim())
            }) { Text(s("保存并使用")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s("取消")) }
        }
    )
}

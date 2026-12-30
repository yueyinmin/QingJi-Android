package com.qingji.app.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.displayName
import com.qingji.app.domain.FoodIcon
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.i18n.LocalUiLang
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.BorderSubtle
import com.qingji.app.ui.theme.Motion
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.SurfaceElevated
import com.qingji.app.ui.theme.SurfaceSelected
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable
import java.io.File
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 饮食日历拍立得素材收口：
 * - 原图优先进拍立得；
 * - 无原图用食物图标进拍立得；
 * - 历史抠图只作兼容回退，不再白框套白边。
 */
internal sealed interface PolaroidSource {
    data class Sticker(val path: String) : PolaroidSource
    data class Photo(val path: String) : PolaroidSource
    data object MinimalIcon : PolaroidSource
}

internal fun resolvePolaroidSource(
    log: FoodLog,
    fileExists: (String) -> Boolean = { File(it).exists() }
): PolaroidSource {
    val sticker = log.stickerPath?.takeIf { it.isNotBlank() && fileExists(it) }
    val image = log.imagePath?.takeIf { it.isNotBlank() && fileExists(it) }
    val fallbackSquare = sticker != null &&
        com.qingji.app.data.sticker.StickerKindCodec.isFallbackSquare(log.stickerKind, sticker)
    return when {
        // 原图优先：有原图就用原图拍立得，抠图白描边不再套进白框。
        image != null -> PolaroidSource.Photo(image)
        // 兜底方图本质是完整图，作原图兼容。
        sticker != null && fallbackSquare -> PolaroidSource.Photo(sticker)
        // 无原图（含只有历史真抠图）用图标拍立得，不全量退化旧抠图。
        else -> PolaroidSource.MinimalIcon
    }
}

/** 坏图判定：文件存在但图片头解不出尺寸时按极简态处理，不参与自生长。 */
internal fun isUsableCalendarImage(path: String): Boolean {
    val file = File(path)
    if (!file.isFile || file.length() <= 0L) return false
    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, options)
    return options.outWidth > 0 && options.outHeight > 0
}

internal data class DayMixedLayer(
    val log: FoodLog,
    val source: PolaroidSource
)

/**
 * A 版数量角标口径（2026-12-30 mulin 选定）：右上角蓝色角标只显
 * 当天照片/记录实际总数，单张不显、多张才显；同图多道菜仍计总数，
 * 沿用原角标「显实际总数」口径，只改阈值与位置。
 */
internal fun calendarPhotoCountBadgeCount(totalCount: Int): Int? =
    totalCount.takeIf { it > 1 }

/** 数量角标蓝：与预览 A 版一致，壁纸/深色上靠蓝底白字可读。 */
internal val CalendarPhotoCountBadgeBlue = Color(0xFF2F6FED)

/**
 * 角标偏移（dp）：必须落在相纸内（x<=0 向内、y>=0 向下）。
 * 旧版 (+4,-4) 把角标推出格子右上，被相邻格盖掉一半只露半圆
 * （2026-12-30 mulin 真机截图）。
 */
internal fun calendarBadgeOffsetDp(expanded: Boolean): Pair<Float, Float> =
    if (expanded) -8f to 8f else -2f to 2f

/** 单日混排聚合：叠放最多 3 层，数量角标见 [calendarPhotoCountBadgeCount]。 */
internal data class DayPolaroidSummary(
    val totalCount: Int,
    val visibleLogs: List<FoodLog>,
    val photoCountBadgeCount: Int?,
    val layers: List<DayMixedLayer> = visibleLogs.map { DayMixedLayer(it, PolaroidSource.MinimalIcon) },
    val showDayOval: Boolean = totalCount == 0
)

internal fun buildDayPolaroidSummary(
    logs: List<FoodLog>,
    fileExists: (String) -> Boolean = { File(it).exists() }
): DayPolaroidSummary {
    val sorted = logs.sortedWith(compareBy<FoodLog> { it.createdAt }.thenBy { it.id })
    // 只合并真重复素材：同一原图拍立得只叠一次。
    // 不同餐同名/同 emoji 的图标拍立得都保留，不能消失。
    val seen = mutableSetOf<String>()
    val layers = sorted.mapNotNull { log ->
        val source = resolvePolaroidSource(log, fileExists)
        val key = when (source) {
            is PolaroidSource.Sticker -> "sticker:${source.path}"
            is PolaroidSource.Photo -> "photo:${source.path}"
            PolaroidSource.MinimalIcon -> "log:${log.id}"
        }
        if (seen.add(key)) DayMixedLayer(log, source) else null
    }
    val visible = layers.take(3)
    return DayPolaroidSummary(
        totalCount = sorted.size,
        visibleLogs = visible.map { it.log },
        photoCountBadgeCount = calendarPhotoCountBadgeCount(sorted.size),
        layers = visible,
        showDayOval = sorted.isEmpty()
    )
}

/** 确定性微倾角 -3..+3 度：同 log+槽位恒定，重组不抖。 */
internal fun polaroidCellRotationDeg(logId: Long, slotIndex: Int): Float {
    val seed = (logId * 31L + slotIndex * 17L).mod(13L) // 0..12
    return -3f + seed * 0.5f
}

/** 拍立得层倾角统一：轻微手帐感，防跨格穿模。 */
internal fun mixedLayerRotationDeg(logId: Long, slotIndex: Int, source: PolaroidSource): Float {
    val base = polaroidCellRotationDeg(logId, slotIndex)
    return when (source) {
        is PolaroidSource.Sticker -> base * 0.8f
        is PolaroidSource.Photo -> base * 0.8f
        PolaroidSource.MinimalIcon -> base * 0.65f
    }
}

/** 叠层居中偏移：1/2/3 层偏移和为 0，不再整体偏左上。 */
internal fun mixedLayerOffsetDp(slotIndex: Int, layerCount: Int): Pair<Float, Float> {
    val centered = slotIndex - (layerCount - 1) / 2f
    return centered * 2f to centered * 1.5f
}

/**
 * 主题自适应拍立得卡：纸面取 SurfaceElevated（随浅/深/OLED 调色板走、
 * 弹窗级不透明，自定义壁纸上也读得清），边框 BorderSubtle，
 * 极简态底色 SurfaceSelected。compact=格内叠放，expanded=浮层放大。
 * 原图坏/被删时 Coil onError 自动降级极简态，不留空白死框。
 *
 * A 版日期（2026-12-30 mulin 选定）：日期小字印在相纸顶部白边内左上
 * （纸面不透明、字色 TextPrimary，浅色纸上深字、深色纸上浅字，
 * 壁纸/深色下都可读），不再和数量挤成双角标；右上角蓝色角标只显
 * 照片数量、单张不显（见 [calendarPhotoCountBadgeCount]）。
 * 格内叠放时每层都预留同高顶部白边、只有最上层印日期与角标，
 * 叠层边缘齐平；放大浮层同口径。
 */
@Composable
internal fun PolaroidCard(
    log: FoodLog,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    dateLabel: String? = null,
    photoCountBadgeCount: Int? = null,
    reserveDateStrip: Boolean = dateLabel != null
) {
    val lang = LocalUiLang.current
    var photoFailed by remember(log.id, log.imagePath, log.stickerPath) { mutableStateOf(false) }
    val source = remember(log.id, log.imagePath, log.stickerPath, log.stickerKind) { resolvePolaroidSource(log) }
    val shape = RoundedCornerShape(if (expanded) 10.dp else 4.dp)
    val pad = if (expanded) 14.dp else 3.dp
    // 有日期白边时顶部/底部收窄，给日期行腾高，格内总高不溢出
    val topPad = when {
        expanded && reserveDateStrip -> 10.dp
        reserveDateStrip -> 2.dp
        else -> pad
    }
    val bottomPad = when {
        expanded -> 14.dp
        reserveDateStrip -> 5.dp
        else -> 9.dp
    }
    Box(modifier = modifier) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .shadow(
                elevation = if (expanded) 18.dp else 4.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.35f),
                spotColor = Color.Black.copy(alpha = 0.35f)
            )
            .clip(shape)
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, shape)
            .padding(start = pad, end = pad, top = topPad, bottom = bottomPad)
    ) {
        if (reserveDateStrip) {
            // 日期在相纸顶部白边内左上；非最上层只留白边不印字
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (expanded) 20.dp else 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (dateLabel != null) {
                    Text(
                        text = dateLabel,
                        fontSize = if (expanded) 15.sp else 9.sp,
                        lineHeight = if (expanded) 15.sp else 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.height(if (expanded) 8.dp else 1.dp))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(if (expanded) 6.dp else 2.dp))
                .background(SurfaceSelected),
            contentAlignment = Alignment.Center
        ) {
            if (source is PolaroidSource.Photo && !photoFailed) {
                val context = LocalContext.current
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(File(source.path))
                        // 解码上限：格内缩略 192px、浮层 1080px，快滑多餐不 OOM
                        .size(if (expanded) 1080 else 192)
                        .crossfade(false)
                        .build(),
                    contentDescription = log.displayName(lang),
                    contentScale = ContentScale.Crop,
                    onError = { photoFailed = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = FoodIcon.emoji(log.foodName),
                    fontSize = if (expanded) 72.sp else 18.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = log.displayName(lang),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = s(MealRules.label(log.mealType)) + " · " +
                    "${log.kcal.roundToInt()} " + s("千卡"),
                fontSize = 13.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
    // 右上角蓝色角标只显照片数量，单张不显；压在相纸角上随卡倾斜
    photoCountBadgeCount?.takeIf { it > 1 }?.let { count ->
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(
                    x = calendarBadgeOffsetDp(expanded).first.dp,
                    y = calendarBadgeOffsetDp(expanded).second.dp
                )
                .defaultMinSize(
                    minWidth = if (expanded) 26.dp else 16.dp,
                    minHeight = if (expanded) 26.dp else 16.dp
                )
                .clip(CircleShape)
                .background(CalendarPhotoCountBadgeBlue)
                .border(1.dp, SurfaceElevated, CircleShape)
                .padding(horizontal = if (expanded) 7.dp else 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = count.toString(),
                fontSize = if (expanded) 14.sp else 9.sp,
                lineHeight = if (expanded) 14.sp else 9.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
    }
}


/** 指示点搓选：x 坐标映射页码，边界钳制。 */
internal fun indicatorPageForX(x: Float, width: Float, count: Int): Int {
    if (count <= 1 || width <= 0f) return 0
    return ((x / width) * count).toInt().coerceIn(0, count - 1)
}

/** 可见点窗口：最多 9 点，当前页居中附近，首尾钳制。 */
internal fun indicatorWindow(count: Int, current: Int, visible: Int = 9): IntRange {
    if (count <= visible) return 0 until count.coerceAtLeast(0)
    val start = (current - visible / 2).coerceIn(0, count - visible)
    return start until start + visible
}

@Composable
internal fun PhotoIndicatorScrubber(
    count: Int,
    current: Int,
    onScrub: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (count <= 1) return
    val window = indicatorWindow(count, current)
    Box(
        modifier = modifier
            .height(36.dp)
            .widthIn(min = 72.dp)
            .pointerInput(count) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown()
                        onScrub(indicatorPageForX(down.position.x, size.width.toFloat(), count))
                        var change = down
                        while (change.pressed) {
                            val event = awaitPointerEvent()
                            change = event.changes.firstOrNull() ?: break
                            if (change.pressed) {
                                onScrub(indicatorPageForX(change.position.x, size.width.toFloat(), count))
                                change.consume()
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            window.forEach { i ->
                val edge = i == window.first || i == window.last
                val dot = when {
                    i == current -> 8.dp
                    edge && count > 9 -> 4.dp
                    else -> 6.dp
                }
                Box(
                    modifier = Modifier.size(dot).clip(CircleShape).background(
                        if (i == current) QingJiGreen else Color.White.copy(alpha = 0.45f)
                    )
                )
            }
        }
    }
}

/** 手绘红圈几何：单笔略椭圆，顶部留口（角度 -68°..-18° 不画），两端收尖。 */
internal data class RedCirclePoint(val x: Float, val y: Float, val widthFraction: Float)

internal fun handDrawnRedCirclePoints(segments: Int = 72): List<RedCirclePoint> {
    val startDeg = -18f
    val sweepDeg = 310f
    return (0..segments).map { i ->
        val f = i.toFloat() / segments
        val rad = (startDeg + sweepDeg * f) * PI.toFloat() / 180f
        // 轻微手绘抖动：半径随角度小幅起伏，不做规整几何圆
        val wobble = 1f + 0.018f * sin(rad * 3f + 0.7f) + 0.010f * sin(rad * 5f)
        val taper = sin(PI.toFloat() * f.coerceIn(0.02f, 0.98f)).coerceAtLeast(0.08f)
        RedCirclePoint(
            x = 0.5f + 0.455f * wobble * cos(rad),
            y = 0.515f + 0.465f * wobble * sin(rad),
            widthFraction = 0.25f + 0.75f * taper
        )
    }
}

/** 自绘手绘红圈（不用图库素材）：分段变宽实现两端收尖，顶部留口避开日期与角标。 */
@Composable
internal fun HandDrawnRedCircle(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val pts = handDrawnRedCirclePoints()
        val maxStroke = (size.minDimension * 0.055f).coerceIn(2.2f, 9f)
        for (i in 0 until pts.lastIndex) {
            val a = pts[i]; val b = pts[i + 1]
            drawLine(
                color = Color(0xFFE5392B),
                start = Offset(a.x * size.width, a.y * size.height),
                end = Offset(b.x * size.width, b.y * size.height),
                strokeWidth = maxStroke * (a.widthFraction + b.widthFraction) / 2f,
                cap = StrokeCap.Round
            )
        }
    }
}

internal data class FoodCalendarPreviewState(
    val date: LocalDate,
    val logs: List<FoodLog>,
    val initialIndex: Int,
    val sourceRotationDeg: Float
)

/**
 * 拍立得预览浮层：遮罩渐显 + 选中卡从格子倾角回正（scale 0.90→1），
 * HorizontalPager 左右滑同天多餐（侧页轻缩放/微倾/变淡抽牌视差），
 * 点图片关浮层进今日小票；遮罩点击/返回键/关闭钮都能关。
 * 不挂 foodStickerSharedElement，避免翻页飞错/残影。
 */
@Composable
internal fun FoodCalendarPolaroidPreview(
    state: FoodCalendarPreviewState,
    onDismiss: () -> Unit,
    onOpenReceipt: (LocalDate) -> Unit
) {
    BackHandler { onDismiss() }
    val pagerState = rememberPagerState(
        initialPage = state.initialIndex.coerceIn(0, (state.logs.size - 1).coerceAtLeast(0)),
        pageCount = { state.logs.size }
    )
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f, tween(Motion.Normal, easing = Motion.decelerate))
    }
    var navigated by remember { mutableStateOf(false) }
    val scrubScope = rememberCoroutineScope()
    val haptics = com.qingji.app.ui.components.rememberQingJiHaptics()
    val preheatContext = LocalContext.current
    LaunchedEffect(state.logs.map { it.id }) {
        val loader = coil.Coil.imageLoader(preheatContext)
        state.logs.forEach { log ->
            val source = resolvePolaroidSource(log)
            if (source is PolaroidSource.Photo) {
                loader.enqueue(ImageRequest.Builder(preheatContext).data(File(source.path)).size(1080).build())
            }
        }
    }
    val receiptDesc = s("点图片看当天小票")
    val scrimInteraction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f * enter.value))
            .clickable(
                interactionSource = scrimInteraction,
                indication = null
            ) { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                pageSpacing = 16.dp,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 44.dp)
            ) { page ->
                val log = state.logs[page]
                val offset = (pagerState.currentPage - page) +
                    pagerState.currentPageOffsetFraction
                val isInitial = page == state.initialIndex
                Box {
                PolaroidCard(
                    log = log,
                    expanded = true,
                    dateLabel = state.date.dayOfMonth.toString(),
                    photoCountBadgeCount = calendarPhotoCountBadgeCount(state.logs.size),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 340.dp)
                        .graphicsLayer {
                            val p = enter.value
                            alpha = (p * (1f - 0.35f * abs(offset).coerceIn(0f, 1f)))
                                .coerceIn(0f, 1f)
                            val enterScale = 0.90f + 0.10f * p
                            val pageScale = 1f - 0.06f * abs(offset).coerceIn(0f, 1f)
                            scaleX = enterScale * pageScale
                            scaleY = enterScale * pageScale
                            rotationZ = offset * -2.5f +
                                if (isInitial) state.sourceRotationDeg * (1f - p) else 0f
                        }
                        .semantics { contentDescription = receiptDesc }
                        .pressable(cornerRadius = 10.dp) {
                            if (!navigated) {
                                navigated = true
                                onDismiss()
                                onOpenReceipt(state.date)
                            }
                        }
                )
                if (page == pagerState.currentPage) {
                    HandDrawnRedCircle(
                        modifier = Modifier.matchParentSize().padding(horizontal = 2.dp)
                    )
                }
                }
            }
            Spacer(Modifier.height(16.dp))
            PhotoIndicatorScrubber(
                count = state.logs.size,
                current = pagerState.currentPage,
                onScrub = { page ->
                    if (page != pagerState.currentPage && page != pagerState.targetPage) {
                        haptics(com.qingji.app.ui.components.HapticLevel.Light)
                        scrubScope.launch { pagerState.scrollToPage(page) }
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${pagerState.currentPage + 1} / ${state.logs.size}",
                fontSize = 13.sp,
                color = Color.White.copy(alpha = 0.85f)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = s("点图片看当天小票"),
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.65f)
            )
        }
        val closeDesc = s("关闭餐食预览")
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 48.dp, end = 20.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.38f))
                .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                .semantics { contentDescription = closeDesc }
                .pressable(cornerRadius = 20.dp) { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Text(text = "✕", fontSize = 16.sp, color = Color.White)
        }
    }
}

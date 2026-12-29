package com.qingji.app.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.Color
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
import kotlin.math.roundToInt

/**
 * 饮食日历单一混排层素材：
 * - 真抠图贴纸：透明轮廓；
 * - 原图/兜底方图：拍立得卡；
 * - 无可用图片：极简拍立得。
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
        sticker != null && !fallbackSquare -> PolaroidSource.Sticker(sticker)
        image != null -> PolaroidSource.Photo(image)
        sticker != null -> PolaroidSource.Photo(sticker)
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

/** 单日混排聚合：叠放最多 3 层，超过 3 条角标显实际记录总数。 */
internal data class DayPolaroidSummary(
    val totalCount: Int,
    val visibleLogs: List<FoodLog>,
    val overflowBadgeCount: Int?,
    val layers: List<DayMixedLayer> = visibleLogs.map { DayMixedLayer(it, PolaroidSource.MinimalIcon) },
    val showDayOval: Boolean = totalCount == 0
)

internal fun buildDayPolaroidSummary(
    logs: List<FoodLog>,
    fileExists: (String) -> Boolean = { File(it).exists() }
): DayPolaroidSummary {
    val sorted = logs.sortedWith(compareBy<FoodLog> { it.createdAt }.thenBy { it.id })
    // 只合并真重复素材：同一真贴纸文件、同一原图拍立得、同一兜底方图。
    // 同图分出的不同真贴纸、不同餐同名/同 emoji 都保留，不能消失。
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
        overflowBadgeCount = if (sorted.size > 3) sorted.size else null,
        layers = visible,
        showDayOval = sorted.isEmpty()
    )
}

/** 确定性微倾角 -3..+3 度：同 log+槽位恒定，重组不抖。 */
internal fun polaroidCellRotationDeg(logId: Long, slotIndex: Int): Float {
    val seed = (logId * 31L + slotIndex * 17L).mod(13L) // 0..12
    return -3f + seed * 0.5f
}

/** 混排层倾角收敛：真贴纸更稳，拍立得保留轻微手帐感，防跨格穿模。 */
internal fun mixedLayerRotationDeg(logId: Long, slotIndex: Int, source: PolaroidSource): Float {
    val base = polaroidCellRotationDeg(logId, slotIndex)
    return when (source) {
        is PolaroidSource.Sticker -> base * 0.45f
        is PolaroidSource.Photo -> base * 0.8f
        PolaroidSource.MinimalIcon -> base * 0.65f
    }
}

/** 叠层居中偏移：1/2/3 层偏移和为 0，不再整体偏左上。 */
internal fun mixedLayerOffsetDp(slotIndex: Int, layerCount: Int): Pair<Float, Float> {
    val centered = slotIndex - (layerCount - 1) / 2f
    return centered * 3f to centered * 2f
}

/**
 * 主题自适应拍立得卡：纸面取 SurfaceElevated（随浅/深/OLED 调色板走、
 * 弹窗级不透明，自定义壁纸上也读得清），边框 BorderSubtle，
 * 极简态底色 SurfaceSelected。compact=格内叠放，expanded=浮层放大。
 * 原图坏/被删时 Coil onError 自动降级极简态，不留空白死框。
 */
@Composable
internal fun PolaroidCard(
    log: FoodLog,
    expanded: Boolean,
    modifier: Modifier = Modifier
) {
    val lang = LocalUiLang.current
    var photoFailed by remember(log.id, log.imagePath, log.stickerPath) { mutableStateOf(false) }
    val source = remember(log.id, log.imagePath, log.stickerPath, log.stickerKind) { resolvePolaroidSource(log) }
    val shape = RoundedCornerShape(if (expanded) 10.dp else 4.dp)
    val pad = if (expanded) 14.dp else 3.dp
    val bottomPad = if (expanded) 56.dp else 9.dp
    Column(
        modifier = modifier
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
            .padding(start = pad, end = pad, top = pad, bottom = bottomPad)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(if (expanded) 6.dp else 2.dp))
                .background(SurfaceSelected),
            contentAlignment = Alignment.Center
        ) {
            if (source is PolaroidSource.Sticker && !photoFailed) {
                com.qingji.app.ui.components.StickerOutlineImage(
                    file = File(source.path),
                    contentDescription = log.displayName(lang),
                    modifier = Modifier.fillMaxSize().padding(if (expanded) 18.dp else 2.dp)
                )
            } else if (source is PolaroidSource.Photo && !photoFailed) {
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
                    fontSize = if (expanded) 96.sp else 20.sp,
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
                PolaroidCard(
                    log = log,
                    expanded = true,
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
            }
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.logs.indices.forEach { i ->
                    Box(
                        modifier = Modifier
                            .size(if (i == pagerState.currentPage) 8.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (i == pagerState.currentPage) QingJiGreen
                                else Color.White.copy(alpha = 0.45f)
                            )
                    )
                }
            }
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

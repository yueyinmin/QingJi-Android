package com.qingji.app.ui.screen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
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
import com.qingji.app.domain.BodyMetricsCalculator
import com.qingji.app.domain.BodyMetricsCalculator.BodyFatSource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.domain.AppClock
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.ThinProgressBar
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.theme.WarnOrange
import com.qingji.app.ui.theme.pressable


/**
 * 身体数据仪表盘（工单 P0）：一张大圆角卡整合体重 / 体脂率 / BMI / 减重进度。
 * 数据全部来自外部（已按全量记录计算），本组件只负责展示，不含业务公式。
 */
@Composable
internal fun BodyDataCard(
    profile: UserProfile?,
    currentWeight: Double,
    targetWeight: Double,
    bmi: Double,
    category: String,
    categoryColor: Color,
    progress: Float,
    remain: Double,
    /** 目标预估短文案（2026-12-19 并入减重进度小字，不再单独成卡）；空串不显示 */
    forecastText: String = "",
    unit: String,
    /** 体脂展示（实测优先，无实测则 Deurenberg 估算；含来源状态） */
    bodyFatDisplay: com.qingji.app.domain.BodyMetricsCalculator.BodyFatDisplay =
        com.qingji.app.domain.BodyMetricsCalculator.BodyFatDisplay(
            null, com.qingji.app.domain.BodyMetricsCalculator.BodyFatSource.NONE
        ),
    /** 目标是否已达成 */
    goalReached: Boolean = false,
    /** QJ-PROGRESS-V2：减重进度条特效样式 */
    progressBarStyle: com.qingji.app.ui.components.ProgressBarStyle =
        com.qingji.app.ui.components.ProgressBarStyle.SIMPLE,
    progressAnimation: Boolean = true,
    /** 点卡片进记体重页 */
    onClick: () -> Unit = {}
) {
    // 入场生长只播一次（2026-12-23 mulin 录屏）：切 Tab 时页面重建，
    // 旧写法每次进进展页都从 0% 用 900ms 重新长一遍，连点时百分比在
    // 0/2/4/5% 间跳、还和页面转场叠着重绘。进程内播过就首帧直达，
    // 之后数据真变化仍走补间（与首页 kcal 进度条首帧 snap 同口径）。
    var entered by remember { mutableStateOf(ProgressEntryAnim.bodyPlayed) }
    LaunchedEffect(Unit) {
        entered = true
        ProgressEntryAnim.bodyPlayed = true
    }
    val animProgress by animateFloatAsState(
        targetValue = if (entered) progress else 0f,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "progressGrow"
    )

    SectionCard {
        // 顶部：标题（点进详情）。本轮按工单移除健康同步占位入口。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = s("身体数据"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.clickable { onClick() }
            )
        }

        Spacer(Modifier.height(12.dp))

        // 主体左右双栏：左体重/体脂，右 BMI 仪表盘
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                BodyWeightSummary(currentWeight, targetWeight, unit)
                Spacer(Modifier.height(8.dp))
                BodyFatSummary(bodyFatDisplay)
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                BodyBmiSummary(bmi, category, categoryColor, profile != null)
            }
        }

        Spacer(Modifier.height(14.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DividerColor))
        Spacer(Modifier.height(12.dp))

        WeightLossProgressSection(animProgress, remain, unit, forecastText, goalReached, progressBarStyle, progressAnimation)
        if (profile == null) {
            Spacer(Modifier.height(6.dp))
            Text(text = s("个人资料还没填完整，进度可能显示为 0"), fontSize = 11.sp, color = WarnOrange)
        }
    }
}

/** 左栏：当前体重（视觉主体）+ 目标体重 */
@Composable
private fun BodyWeightSummary(currentWeight: Double, targetWeight: Double, unit: String) {
    Text(text = s("体重"), fontSize = 11.sp, color = TextSecondary)
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = if (currentWeight > 0) com.qingji.app.domain.WeightUnit.format(currentWeight, unit) else "--",
            fontSize = 32.sp, fontWeight = FontWeight.Bold, color = TextPrimary
        )
        Text(
            text = " ${com.qingji.app.domain.WeightUnit.symbol(unit)}",
            fontSize = 12.sp, color = TextSecondary, modifier = Modifier.padding(bottom = 5.dp)
        )
    }
    Spacer(Modifier.height(2.dp))
    Text(
        text = "${s("目标 ")}${
            if (targetWeight > 0) com.qingji.app.domain.WeightUnit.format(targetWeight, unit) else "--"
        } ${com.qingji.app.domain.WeightUnit.symbol(unit)}",
        fontSize = 12.sp, color = TextSecondary
    )
}

/** 左栏：体脂率（实测优先；无实测时按资料推算，但不标注估算/参考字样） */
@Composable
private fun BodyFatSummary(display: com.qingji.app.domain.BodyMetricsCalculator.BodyFatDisplay) {
    Text(text = s("体脂率"), fontSize = 11.sp, color = TextSecondary)
    when {
        display.source == BodyFatSource.UNSUPPORTED -> {
            Text(text = s("暂不支持"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        }
        display.value == null -> {
            Text(text = s("完善资料后显示"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        }
        else -> {
            Text(
                text = "${String.format("%.1f", display.value!!)}%",
                fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
            )
            // 实测显示记录日期；推算值不再附加「估算/仅供趋势参考」说明
            if (display.source == BodyFatSource.MEASURED) {
                Text(
                    text = "${display.measuredDate}${s(" 记录")}",
                    fontSize = 10.sp, color = TextSecondary
                )
            }
        }
    }
}

/** 右栏：BMI 极简渐变轮盘（约 240° 包裹数字），BMI 三字在弧圈内数字上方，分级标签在右上角 */
@Composable
private fun BodyBmiSummary(bmi: Double, category: String, categoryColor: Color, profileReady: Boolean) {
    val hasData = profileReady && bmi > 0
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasData && category.isNotEmpty()) {
            Text(
                text = s(category),
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = categoryColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(categoryColor.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
    if (!hasData) {
        // 无数据时没有弧圈，BMI 三字仍保留在数字上方
        Text(text = "BMI", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Text(text = "--", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
        Spacer(Modifier.height(4.dp))
        Text(text = s("补全身高体重后显示"), fontSize = 10.sp, color = TextSecondary)
        return
    }
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        MiniBmiGauge(
            bmi = bmi, categoryColor = categoryColor,
            width = 152.dp, height = 112.dp, showLabels = true
        )
    }
    // 轮盘下小字：健康范围与当前差距，正常范围内直接肯定
    val gapText = when {
        bmi < 18.5 -> s("还差 ") + String.format("%.1f", 18.5 - bmi)
        bmi > 24.0 -> s("还差 ") + String.format("%.1f", bmi - 24.0)
        else -> s("已在健康范围")
    }
    // 半宽列里单行塞不下，固定分两行居中，避免「还/差 0.9」孤字断行
    Text(
        text = s("健康范围") + " 18.5–24\n" + gapText,
        fontSize = 10.sp, color = TextSecondary,
        lineHeight = 14.sp,
        modifier = Modifier.fillMaxWidth(),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center
    )
}

/** 底部：减重进度（百分比 / 进度条 / 还差多少） */
@Composable
private fun WeightLossProgressSection(
    progress: Float, remain: Double, unit: String, forecastText: String, goalReached: Boolean,
    progressBarStyle: com.qingji.app.ui.components.ProgressBarStyle =
        com.qingji.app.ui.components.ProgressBarStyle.SIMPLE,
    progressAnimation: Boolean = true
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = s("减重进度"), fontSize = 14.sp, color = TextPrimary)
        Text(
            text = "${(progress * 100).toInt()}%",
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = QingJiGreen
        )
    }
    Spacer(Modifier.height(8.dp))
    // QJ-PROGRESS-V2：减重进度接入同一套七种特效（barHeight 保持 8dp 原尺寸）
    com.qingji.app.ui.components.StyledProgressBar(
        progress = progress.coerceIn(0f, 1f),
        barHeight = 8.dp,
        style = progressBarStyle,
        animationEnabled = progressAnimation
    )
    Spacer(Modifier.height(8.dp))
    // 2026-12-19 mulin：小字缩短——不显示记录次数（「记 4 次」不明确），
    // 目标预估并进这一行：「还差 32.0 斤 · 再记 3 天体重看预测」
    Text(
        text = when {
            goalReached -> s("已达成目标")
            forecastText.isBlank() -> s("还差 ") +
                com.qingji.app.domain.WeightUnit.format(remain, unit) +
                " " + com.qingji.app.domain.WeightUnit.symbol(unit)
            else -> s("还差 ") + com.qingji.app.domain.WeightUnit.format(remain, unit) +
                " " + com.qingji.app.domain.WeightUnit.symbol(unit) +
                " · " + forecastText
        },
        fontSize = 12.sp, color = TextSecondary
    )
}


/**
 * BMI 极简渐变轮盘：约 240° 加粗渐变弧包裹中心大数字（底部留 120° 缺口），
 * 白色圆点标记当前值（分级标签在卡片右上角）；无刻度、无指针。
 * Canvas 绘制 lambda 不是 @Composable，主题色先在 Composable 作用域取好。
 */
@Composable
internal fun MiniBmiGauge(
    bmi: Double,
    categoryColor: Color,
    width: androidx.compose.ui.unit.Dp = 152.dp,
    height: androidx.compose.ui.unit.Dp = 112.dp,
    /** 中心是否显示大数字 */
    showLabels: Boolean = true
) {
    val hasData = bmi > 0
    val thin = QingJiGreen.copy(alpha = 0.35f)
    val normal = QingJiGreen
    val warn = WarnOrange
    val danger = DangerRed
    val track = DividerColor

    Box(modifier = Modifier.size(width = width, height = height), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(width = width, height = height)) {
            val stroke = 11.dp.toPx()
            val pad = stroke / 2 + 2.dp.toPx()
            // 240° 弧：弧端下探到圆心下方 radius/2 处，半径同时受宽高约束不裁切
            val radius = minOf(
                (size.width - pad * 2) / 2,
                (size.height - pad - stroke / 2 - 2.dp.toPx()) / 1.5f
            )
            val cx = size.width / 2
            val cy = pad + radius
            val arcSize = Size(width = radius * 2, height = radius * 2)
            val topLeft = Offset(cx - radius, cy - radius)
            if (hasData) {
                // 渐变弧：偏瘦→正常→超重→肥胖横向渐变，圆头收尾
                drawArc(
                    brush = Brush.linearGradient(
                        colors = listOf(thin, normal, warn, danger),
                        start = Offset(cx - radius, cy),
                        end = Offset(cx + radius, cy)
                    ),
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                )
                // 加大白色圆点标记当前值（保留彩色描边层区分底色）
                val a = Math.toRadians(150.0 + 240.0 * (bmi.coerceIn(15.0, 35.0) - 15.0) / 20.0)
                val dot = Offset(
                    cx + (radius * kotlin.math.cos(a)).toFloat(),
                    cy + (radius * kotlin.math.sin(a)).toFloat()
                )
                drawCircle(color = categoryColor, radius = 10.dp.toPx(), center = dot)
                drawCircle(color = CardWhite, radius = 7.5.dp.toPx(), center = dot)
            } else {
                drawArc(
                    color = track,
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                )
            }
        }
        if (showLabels) {
            // BMI 三字在弧圈内数字上方，整列下移使数字仍落在弧的圆心附近
            Column(
                modifier = Modifier.padding(top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = "BMI", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                Text(
                    text = if (hasData) String.format("%.1f", bmi) else "--",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
        }
    }
}


/** 身体维度内容（2026-12-19 与进度照片合并一卡，不再自带 SectionCard）：最新一次量的五个围度。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BodyMeasureContent(
    latest: com.qingji.app.data.local.entity.BodyMeasure?,
    onAdd: () -> Unit,
    title: String? = null,
    /** 海军围度法估算 + FFMI（v1.5.8，domain 组装；null = 不显示这一块） */
    navyEstimate: BodyMetricsCalculator.NavyEstimate? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 标题列占剩余宽可换行，右侧按钮固定尺寸：
        // 以前 Column 不带 weight，英文长标题「Measurements · Progress photos」
        // 把「+ Log」挤成窄高两行；现在长标题自己换行、按钮一行完整。
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title ?: s("身体维度"),
                fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (latest == null) s("还没量过围度") else "${s("最近一次：")}${latest.date}",
                fontSize = TextSizes.Caption,
                color = TextSecondary
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = s("+ 记录"),
            fontSize = 12.sp,
            color = QingJiGreenDark,
            maxLines = 1, softWrap = false,
            modifier = Modifier
                .clip(RoundedCornerShape(Dimens.TinyCorner))
                .background(QingJiGreenLight)
                .pressable { onAdd() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }

    if (latest == null) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = s("量一次腰围、胸围、臀围，变化比体重更早看得出来"),
            fontSize = 12.sp,
            color = TextSecondary
        )
    }
    Spacer(Modifier.height(12.dp))
    // 大字版五项一行会裁掉最右「上臂 cm」并贴悬浮按钮，改 FlowRow
    // 自动换行、右侧留安全边距；正常字号保持一行均分原样。
    if (com.qingji.app.ui.components.isLargeFont()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MeasureCell(s("腰围"), latest?.waistCm)
            MeasureCell(s("颈围"), latest?.neckCm)
            MeasureCell(s("胸围"), latest?.chestCm)
            MeasureCell(s("臀围"), latest?.hipCm)
            MeasureCell(s("大腿"), latest?.thighCm)
            MeasureCell(s("上臂"), latest?.armCm)
        }
    } else {
        // 六项一行：FlowRow 均分，英文长标签/大字自动折行不截断
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MeasureCell(s("腰围"), latest?.waistCm)
            MeasureCell(s("颈围"), latest?.neckCm)
            MeasureCell(s("胸围"), latest?.chestCm)
            MeasureCell(s("臀围"), latest?.hipCm)
            MeasureCell(s("大腿"), latest?.thighCm)
            MeasureCell(s("上臂"), latest?.armCm)
        }
    }
    if (navyEstimate != null) {
        Spacer(Modifier.height(12.dp))
        NavyEstimateBlock(navyEstimate)
    }
}

/**
 * 海军围度法估算 + FFMI（v1.5.8）：估算值与实测体脂分开标，不覆盖身体数据卡的实测值。
 * 缺项明说缺哪项，入口就是本卡右上「+ 记录」（围度）/ 个人资料（性别身高）；
 * 齐了但算不出（腰围≤颈围等异常）提示核对围度，不给误导值。
 */
@Composable
internal fun NavyEstimateBlock(estimate: BodyMetricsCalculator.NavyEstimate) {
    val missingNames = estimate.missing.map { missing ->
        when (missing) {
            BodyMetricsCalculator.NavyMissing.GENDER -> s("性别")
            BodyMetricsCalculator.NavyMissing.HEIGHT -> s("身高")
            BodyMetricsCalculator.NavyMissing.NECK -> s("颈围")
            BodyMetricsCalculator.NavyMissing.WAIST -> s("腰围")
            BodyMetricsCalculator.NavyMissing.HIP -> s("臀围")
            BodyMetricsCalculator.NavyMissing.WEIGHT -> s("体重")
        }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = s("海军围度法估算"),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
        )
        Spacer(Modifier.height(4.dp))
        when {
            estimate.navyBodyFatPct != null -> {
                Text(
                    text = s("估算体脂率") + " " +
                        String.format(java.util.Locale.US, "%.1f%%", estimate.navyBodyFatPct) +
                        " · " + s("按最近围度估算，与实测体脂分开看"),
                    fontSize = 12.sp, color = TextSecondary
                )
            }
            missingNames.isNotEmpty() -> {
                Text(
                    text = s("还缺") + missingNames.joinToString(s("、")) +
                        s("，点右上「+ 记录」补围度后自动估算"),
                    fontSize = 12.sp, color = TextSecondary
                )
            }
            else -> {
                Text(
                    text = s("围度数值对不上（腰围需大于颈围），核对后再看估算"),
                    fontSize = 12.sp, color = TextSecondary
                )
            }
        }
        if (estimate.ffmi != null && estimate.ffmiHeightAdjusted != null) {
            Spacer(Modifier.height(4.dp))
            val sourceText = when (estimate.ffmiBodyFatSource) {
                BodyFatSource.MEASURED -> s("按实测体脂算")
                else -> s("按海军法估算体脂算")
            }
            Text(
                text = "FFMI " + String.format(java.util.Locale.US, "%.1f", estimate.ffmi) +
                    " · " + s("身高修正") + " " +
                    String.format(java.util.Locale.US, "%.1f", estimate.ffmiHeightAdjusted) +
                    "（" + sourceText + "）",
                fontSize = 12.sp, color = TextSecondary
            )
            Text(
                text = s("FFMI 是去脂体重÷身高²，修正版按 1.80m 口径；都是估算，不是医疗测量"),
                fontSize = 11.sp, color = TextSecondary
            )
        }
    }
}

@Composable
internal fun MeasureCell(label: String, value: Double?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = if (value == null) "—" else "${value.toInt()}",
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Spacer(Modifier.height(2.dp))
        Text(text = "$label cm", fontSize = 10.sp, color = TextSecondary)
    }
}


/** 身体进度合并记录表（A 版）：照片在上、六项围度在下（v1.5.8 加颈围），都可不填。 */
@Composable
internal fun BodyMeasureDialog(
    initial: com.qingji.app.data.local.entity.BodyMeasure?,
    onDismiss: () -> Unit,
    onConfirm: (com.qingji.app.data.local.entity.BodyMeasure) -> Unit,
    photoPath: String? = null,
    onPickPhoto: () -> Unit = {},
    onRemovePhoto: () -> Unit = {}
) {
    var waist by remember { mutableStateOf(initial?.waistCm?.toInt()?.toString().orEmpty()) }
    var neck by remember { mutableStateOf(initial?.neckCm?.toInt()?.toString().orEmpty()) }
    var chest by remember { mutableStateOf(initial?.chestCm?.toInt()?.toString().orEmpty()) }
    var hip by remember { mutableStateOf(initial?.hipCm?.toInt()?.toString().orEmpty()) }
    var thigh by remember { mutableStateOf(initial?.thighCm?.toInt()?.toString().orEmpty()) }
    var arm by remember { mutableStateOf(initial?.armCm?.toInt()?.toString().orEmpty()) }

    com.qingji.app.ui.components.AppBottomSheet(
        title = s("记一次身体进度"),
        subtitle = s("先选照片，下面顺手填围度，只填量过的就行"),
        confirmText = s("保存照片和围度"),
        onConfirm = {
            onConfirm(
                com.qingji.app.data.local.entity.BodyMeasure(
                    date = AppClock.today(),
                    waistCm = waist.toDoubleOrNull(),
                    neckCm = neck.toDoubleOrNull(),
                    chestCm = chest.toDoubleOrNull(),
                    hipCm = hip.toDoubleOrNull(),
                    thighCm = thigh.toDoubleOrNull(),
                    armCm = arm.toDoubleOrNull()
                )
            )
        },
        onDismiss = onDismiss
    ) {
        Column {
            if (photoPath == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(92.dp)
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(PageBackground)
                        .pressable { onPickPhoto() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = s("＋ 选进度照片（可不选）"), fontSize = 13.sp, color = TextSecondary)
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxWidth().height(160.dp)
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(PageBackground)
                        .pressable { onPickPhoto() }
                ) {
                    coil.compose.AsyncImage(
                        model = java.io.File(photoPath),
                        contentDescription = s("进度照片"),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(160.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = s("已选照片，点图换一张"), fontSize = 12.sp, color = TextSecondary)
                    Text(
                        text = s("移除照片"), fontSize = 12.sp, color = QingJiGreenDark,
                        modifier = Modifier.pressable { onRemovePhoto() }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            MeasureField(s("腰围"), waist) { waist = it }
            MeasureField(s("颈围"), neck) { neck = it }
            MeasureField(s("胸围"), chest) { chest = it }
            MeasureField(s("臀围"), hip) { hip = it }
            MeasureField(s("大腿围"), thigh) { thigh = it }
            MeasureField(s("上臂围"), arm) { arm = it }
        }
    }
}


@Composable
internal fun MeasureField(label: String, value: String, onChange: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f))
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
            ),
            modifier = Modifier.width(110.dp)
        )
    }
}


/** 进展页入场动画进程级开关：减重进度与体重曲线各只播一次，切 Tab 回来不重播。 */
internal object ProgressEntryAnim {
    var bodyPlayed: Boolean = false
    var chartPlayed: Boolean = false
}

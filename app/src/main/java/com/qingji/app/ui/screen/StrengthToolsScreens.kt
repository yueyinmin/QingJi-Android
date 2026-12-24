package com.qingji.app.ui.screen

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.WorkoutExercise
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.domain.ChartMath
import com.qingji.app.domain.NavyBodyFat
import com.qingji.app.domain.OneRepMax
import com.qingji.app.domain.PlateCalculator
import com.qingji.app.domain.StrengthHistory
import com.qingji.app.ui.components.ChoiceRow
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.exerciseSnapshotDisplayName
import com.qingji.app.ui.i18n.repsUnit
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.SurfaceInput
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import java.util.Locale

/**
 * 工具增强（2026-12-13）：1RM / 杠铃片 / 海军围度体脂三个小工具，
 * 与卡路里换算同风格（PageTopBar + SectionCard），入口在工具页并列。
 */

private fun fmtKg(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString()
    else String.format(Locale.US, "%.1f", v)

@Composable
private fun ToolScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(title = s(title), onBack = onBack)
        Column(
            modifier = Modifier.weight(1f).qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(12.dp))
            content()
            Spacer(Modifier.height(Dimens.FabSpace))
        }
    }
}

@Composable
private fun ToolNumberField(
    label: String,
    unit: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(s(label), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.padding(start = 6.dp))
        Text(unit, fontSize = 12.sp, color = TextSecondary)
    }
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = value,
        onValueChange = { input -> onValueChange(input.filter { it.isDigit() || it == '.' }) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary),
        placeholder = { Text(s(placeholder), fontSize = 16.sp, color = Color(0xFFC4C9CE)) },
        shape = RoundedCornerShape(Dimens.ItemCorner),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = SurfaceInput,
            unfocusedContainerColor = SurfaceInput,
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ResultNumber(value: String, caption: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        Text(caption, fontSize = TextSizes.Caption, color = TextSecondary)
    }
}

@Composable
private fun HintText(text: String) {
    Text(s(text), fontSize = TextSizes.Body, color = TextSecondary)
}

// ---------------- 1RM 计算器 ----------------

@Composable
fun OneRepMaxScreen(
    onBack: () -> Unit,
    sessions: List<WorkoutSession> = emptyList(),
    exercises: List<WorkoutExercise> = emptyList(),
    onAskAiPlan: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var weight by remember { mutableStateOf("") }
    var reps by remember { mutableStateOf("") }
    val w = weight.toDoubleOrNull() ?: 0.0
    val r = reps.toIntOrNull() ?: 0
    val estimate = OneRepMax.estimate(w, r)

    ToolScaffold(title = "1RM 计算器", onBack = onBack) {
        SectionCard {
            ToolNumberField("重量", "kg", weight, { weight = it }, "请输入重量")
            Spacer(Modifier.height(14.dp))
            ToolNumberField("次数", s("次"), reps, { reps = it }, "请输入次数")
            if (r > OneRepMax.MAX_REPS) {
                Spacer(Modifier.height(8.dp))
                HintText(s("次数超过 30 次误差很大，已按 30 次估算"))
            }
        }
        Spacer(Modifier.height(12.dp))
        SectionCard {
            if (estimate > 0.0) {
                ResultNumber(fmtKg(estimate) + " kg", s("估算 1RM（Epley 与 Brzycki 平均）"))
                Spacer(Modifier.height(4.dp))
                OneRepMax.percentTable(estimate).forEach { (pct, kg) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("$pct%", fontSize = TextSizes.Body, color = TextSecondary)
                        Text(
                            fmtKg(kg) + " kg",
                            fontSize = TextSizes.Body,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }
            } else {
                HintText(s("输入重量和次数后自动估算，并给出 60%–100% 训练重量"))
            }
        }
        Spacer(Modifier.height(12.dp))
        StrengthCurveCard(sessions = sessions, exercises = exercises)
        if (onAskAiPlan != null) {
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text(
                    s("按估算 1RM 生成训练计划"),
                    fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                HintText(s("AI 会按各动作估算 1RM 给出组数、次数与建议重量，先出候选卡，你确认后才写入计划"))
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(999.dp))
                        .background(QingJiGreenLight)
                        .clickable { onAskAiPlan() }
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    Text(
                        s("让 AI 按 1RM 生成计划"),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = QingJiGreenDark
                    )
                }
            }
        }
    }
}

/**
 * 力量曲线卡：从力量组记录自动估算每动作 1RM（进展页与 1RM 工具页共用）。
 * 纵轴复用 ChartMath.paddedBounds 贴近数据，刻度带具体数值；无数据紧凑空状态。
 */
@Composable
fun StrengthCurveCard(
    sessions: List<WorkoutSession>,
    exercises: List<WorkoutExercise>,
    modifier: Modifier = Modifier
) {
    val strengths = remember(sessions, exercises) { StrengthHistory.aggregate(sessions, exercises) }
    var selectedName by remember { mutableStateOf<String?>(null) }
    val selected = strengths.firstOrNull { it.name == selectedName } ?: strengths.firstOrNull()

    SectionCard(modifier = modifier) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(s("力量曲线"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(s("估算 1RM"), fontSize = 12.sp, color = TextSecondary,
                maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.height(10.dp))
        if (selected == null) {
            HintText(s("暂无可估算的力量记录（记一次带重量和次数的力量训练后自动出现）"))
            return@SectionCard
        }
        // 动作切换 chips（最多列 8 个最近练过的动作）
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            strengths.take(8).forEach { item ->
                val isSel = item.name == selected.name
                Box(
                    modifier = Modifier.padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isSel) QingJiGreen else SurfaceVariant)
                        .clickable { selectedName = item.name }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        exerciseSnapshotDisplayName(item.name),
                        fontSize = 12.sp,
                        color = if (isSel) Color.White else TextSecondary
                    )
                }
            }
        }
        val latest = selected.latest
        if (latest != null) {
            Text(
                "${exerciseSnapshotDisplayName(selected.name)} · ${s("最新估算")} ${fmtKg(latest.estimated1RM)} kg" +
                    "（${fmtKg(latest.basisWeightKg)}kg×${latest.basisReps}${repsUnit()} · ${latest.date}）",
                fontSize = TextSizes.Caption,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
        }
        StrengthLineChart(points = selected.points)
    }
}

@Composable
private fun StrengthLineChart(points: List<StrengthHistory.Point>) {
    val values = points.map { it.estimated1RM.toFloat() }
    val textMeasurer = rememberTextMeasurer()
    Canvas(modifier = Modifier.fillMaxWidth().height(150.dp)) {
        val axisW = 38.dp.toPx()
        val insetX = 12.dp.toPx()
        val topPad = 16.dp.toPx()
        val bottomPad = 18.dp.toPx()
        val plotW = (size.width - axisW - insetX * 2).coerceAtLeast(1f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        val bounds = ChartMath.paddedBounds(values)
        fun yOf(v: Float) = topPad + ChartMath.yOf(v, bounds, plotH)
        val pts = ChartMath.points(values, bounds, plotW, plotH)
            .map { Offset(axisW + insetX + it.x, topPad + it.y) }
        val axisStyle = TextStyle(fontSize = 10.sp, color = TextSecondary)
        for (i in 0..3) {
            val v = bounds.min + bounds.span * i / 3f
            val y = yOf(v)
            drawLine(
                color = DividerColor.copy(alpha = 0.35f),
                start = Offset(axisW, y), end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx()
            )
            val label = fmtKg(v.toDouble())
            val measured = textMeasurer.measure(label, axisStyle)
            drawText(
                measured,
                topLeft = Offset(
                    (axisW - 6.dp.toPx() - measured.size.width).coerceAtLeast(0f),
                    y - measured.size.height / 2f
                )
            )
        }
        if (pts.size >= 2) {
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                pts.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(path, color = QingJiGreen, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        }
        pts.forEach { p ->
            drawCircle(color = QingJiGreen, radius = 3.dp.toPx(), center = p)
        }
        // 首尾日期标签
        if (points.isNotEmpty()) {
            val first = textMeasurer.measure(points.first().date.toString().substring(5), axisStyle)
            drawText(first, topLeft = Offset(axisW + insetX, size.height - first.size.height))
            if (points.size > 1) {
                val last = textMeasurer.measure(points.last().date.toString().substring(5), axisStyle)
                drawText(
                    last,
                    topLeft = Offset(size.width - insetX - last.size.width, size.height - last.size.height)
                )
            }
        }
    }
}

// ---------------- 杠铃片计算器 ----------------

@Composable
fun PlateCalculatorScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    var target by remember { mutableStateOf("") }
    var bar by remember { mutableStateOf("20") }
    var available by remember { mutableStateOf(PlateCalculator.DEFAULT_PLATES.toSet()) }
    val result = PlateCalculator.solve(
        target.toDoubleOrNull() ?: 0.0,
        bar.toDoubleOrNull() ?: 0.0,
        available.toList()
    )

    ToolScaffold(title = "杠铃片计算器", onBack = onBack) {
        SectionCard {
            ToolNumberField("目标重量", "kg", target, { target = it }, "请输入目标重量")
            Spacer(Modifier.height(14.dp))
            Text(s("杆重"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            ChoiceRow(
                options = PlateCalculator.BAR_PRESETS.map { fmtKg(it) + " kg" to fmtKg(it) },
                selected = bar,
                onSelect = { bar = it }
            )
            Spacer(Modifier.height(10.dp))
            ToolNumberField("自定义杆重", "kg", bar, { bar = it }, "请输入杆重")
        }
        Spacer(Modifier.height(12.dp))
        SectionCard {
            Text(s("可用片重（每侧）"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(10.dp))
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlateCalculator.DEFAULT_PLATES.forEach { plate ->
                    val isSel = plate in available
                    Box(
                        modifier = Modifier.padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isSel) QingJiGreen else SurfaceVariant)
                            .clickable {
                                available = if (isSel) available - plate else available + plate
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            fmtKg(plate) + " kg",
                            fontSize = 13.sp,
                            color = if (isSel) Color.White else TextSecondary
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SectionCard {
            if (result == null) {
                HintText(s("输入目标重量后自动算每侧配片"))
            } else {
                ResultNumber(fmtKg(result.achievedKg) + " kg", s("实际总重量"))
                Spacer(Modifier.height(4.dp))
                Text(
                    s("每侧") + "：" + if (result.perSide.isEmpty()) s("不加片")
                    else result.perSide.joinToString(" + ") { fmtKg(it) } + " kg",
                    fontSize = TextSizes.Body,
                    color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        result.exact -> s("正好凑齐目标重量")
                        result.diffKg < 0 ->
                            s("凑不齐目标重量，这是最接近的组合，还差 ") + fmtKg(-result.diffKg) + " kg"
                        else ->
                            s("凑不齐目标重量，这是最接近的组合，多 ") + fmtKg(result.diffKg) + " kg"
                    },
                    fontSize = TextSizes.Body,
                    color = TextSecondary
                )
            }
        }
    }
}

// ---------------- 海军围度法体脂率 ----------------

@Composable
fun NavyBodyFatScreen(
    onBack: () -> Unit,
    initialFemale: Boolean? = null,
    initialHeightCm: Double? = null,
    modifier: Modifier = Modifier
) {
    var female by remember { mutableStateOf(initialFemale ?: false) }
    var height by remember { mutableStateOf(initialHeightCm?.takeIf { it > 0 }?.let { fmtKg(it) } ?: "") }
    var neck by remember { mutableStateOf("") }
    var waist by remember { mutableStateOf("") }
    var hip by remember { mutableStateOf("") }
    // 资料异步到达时带入（只在用户还没改过对应项时填充）
    LaunchedEffect(initialFemale, initialHeightCm) {
        if (initialFemale != null) female = initialFemale
        if (height.isBlank() && initialHeightCm != null && initialHeightCm > 0) {
            height = fmtKg(initialHeightCm)
        }
    }
    val result = NavyBodyFat.estimate(
        female = female,
        heightCm = height.toDoubleOrNull() ?: 0.0,
        neckCm = neck.toDoubleOrNull() ?: 0.0,
        waistCm = waist.toDoubleOrNull() ?: 0.0,
        hipCm = if (female) hip.toDoubleOrNull() else null
    )

    ToolScaffold(title = "体脂率估算", onBack = onBack) {
        SectionCard {
            Text(s("性别"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            ChoiceRow(
                options = listOf("男" to "male", "女" to "female"),
                selected = if (female) "female" else "male",
                onSelect = { female = it == "female" }
            )
            Spacer(Modifier.height(14.dp))
            ToolNumberField("身高", "cm", height, { height = it }, "请输入身高")
            Spacer(Modifier.height(14.dp))
            ToolNumberField("颈围", "cm", neck, { neck = it }, "请输入颈围")
            Spacer(Modifier.height(14.dp))
            ToolNumberField("腰围", "cm", waist, { waist = it }, "请输入腰围")
            if (female) {
                Spacer(Modifier.height(14.dp))
                ToolNumberField("臀围", "cm", hip, { hip = it }, "请输入臀围")
            }
        }
        Spacer(Modifier.height(12.dp))
        SectionCard {
            if (result != null) {
                ResultNumber(
                    String.format(Locale.US, "%.1f%%", result),
                    s("估算体脂率") + " · " + s(NavyBodyFat.category(female, result).labelZh) + s("区间")
                )
            } else {
                HintText(s("填齐围度后自动估算（腰围需大于颈围）"))
            }
            Spacer(Modifier.height(6.dp))
            HintText(s("海军围度法估算，仅供参考，不是医疗测量；围度量法不同结果会有偏差"))
        }
    }
}

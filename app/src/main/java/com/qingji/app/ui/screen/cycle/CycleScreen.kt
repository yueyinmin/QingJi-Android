package com.qingji.app.ui.screen.cycle

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import com.qingji.app.ui.components.QingJiOutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.CycleDayLogEntity
import com.qingji.app.data.local.entity.CycleFeeling
import com.qingji.app.data.local.entity.CycleFlow
import com.qingji.app.data.local.entity.CyclePeriodEntity
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.CycleAnalysis
import com.qingji.app.domain.CyclePeriodRange
import com.qingji.app.domain.CyclePhase
import com.qingji.app.domain.CyclePrediction
import com.qingji.app.domain.CyclePredictor
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.CyclePeriodDot
import com.qingji.app.ui.components.CyclePeriodMark
import com.qingji.app.ui.components.DiaryPrivacyGate
import com.qingji.app.ui.components.MonthPickerSheet
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.DiaryPrivacyViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

// 阶段色：日间原色；夜间按 Material dark tonal 压暗降饱和
// （2026-12-21 晚 mulin：生理周期夜间粉色太亮无透明）。
// 粉 #F06292→#B44F72、蓝/紫/橙/黄同比例压，选中块白字对比仍够；
// 浅粉底/警示底夜间改低明度 tonal + 半透明跟卡片融合，不再是
// 纯黑上贴一块近白粉/奶黄实心块。
private val cycleDark: Boolean
    get() = com.qingji.app.ui.theme.QingJiThemeState.darkMode
private val PeriodPink: Color
    get() = if (cycleDark) Color(0xFFB44F72) else Color(0xFFF06292)
private val PeriodPinkSoft: Color
    get() = (if (cycleDark) Color(0xFF3A1F2A) else Color(0xFFFCE4EC))
        .copy(alpha = com.qingji.app.ui.theme.containerAlpha(
            com.qingji.app.ui.theme.QingJiThemeState.cardAlpha))
private val FollicularBlue: Color
    get() = if (cycleDark) Color(0xFF5B8FC4) else Color(0xFF64B5F6)
private val OvulationPurple: Color
    get() = if (cycleDark) Color(0xFF8A76B8) else Color(0xFF9575CD)
private val LutealOrange: Color
    get() = if (cycleDark) Color(0xFFC98F4E) else Color(0xFFFFB74D)
private val WarnYellow: Color
    get() = if (cycleDark) Color(0xFFC79A45) else Color(0xFFF2B544)
private val WarnBg: Color
    get() = (if (cycleDark) Color(0xFF2A2110) else Color(0xFFFFF6E0))
        .copy(alpha = com.qingji.app.ui.theme.containerAlpha(
            com.qingji.app.ui.theme.QingJiThemeState.cardAlpha))

private fun phaseColor(phase: CyclePhase): Color = when (phase) {
    CyclePhase.MENSTRUAL -> PeriodPink
    CyclePhase.FOLLICULAR -> FollicularBlue
    CyclePhase.OVULATION -> OvulationPurple
    CyclePhase.LUTEAL -> LutealOrange
    CyclePhase.UNKNOWN -> TextSecondary
}

private fun phaseLabel(phase: CyclePhase): String = when (phase) {
    CyclePhase.MENSTRUAL -> "经期"
    CyclePhase.FOLLICULAR -> "卵泡期"
    CyclePhase.OVULATION -> "排卵期"
    CyclePhase.LUTEAL -> "黄体期"
    CyclePhase.UNKNOWN -> "暂无阶段"
}

private fun fmtDate(date: LocalDate): String = "${date.monthValue}/${date.dayOfMonth}"

/**
 * 生理周期一期：工具入口独立页，双 Tab（生理周期月历 / 分析 B 版）。
 * 首次进入完整引导；隐私门复用日记同款；纯本地，AI 上下文不带入。
 */
@Composable
fun CycleScreen(
    onBack: () -> Unit,
    privacyVm: DiaryPrivacyViewModel? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(title = s("生理周期"), onBack = onBack)
        if (privacyVm != null) {
            DiaryPrivacyGate(vm = privacyVm, hiddenText = s("生理周期已隐藏")) {
                CycleContent()
            }
        } else {
            CycleContent()
        }
    }
}

@Composable
private fun CycleContent() {
    val context = LocalContext.current
    val settings = LocalAppSettings.current
    val scope = rememberCoroutineScope()
    val dao = remember { AppDatabase.get(context).cycleDao() }
    val periodEntities by dao.observePeriods().collectAsState(initial = emptyList())
    val dayLogs by dao.observeDayLogs().collectAsState(initial = emptyList())
    val today = remember { AppClock.today() }
    val periods = remember(periodEntities) {
        CyclePredictor.normalize(periodEntities.map { CyclePeriodRange(it.startDate, it.endDate) })
    }
    val paused = settings.cyclePausePrediction || settings.cycleStage == "postmenopause"
    val prediction = remember(periods, settings.cycleTypicalDays, paused) {
        CyclePredictor.predict(periods, today, settings.cycleTypicalDays, paused)
    }

    fun savePeriods(ranges: List<CyclePeriodRange>) {
        scope.launch {
            val now = System.currentTimeMillis()
            dao.clearPeriods()
            CyclePredictor.normalize(ranges).forEach {
                dao.insertPeriod(
                    CyclePeriodEntity(startDate = it.start, endDate = it.end, createdAt = now, updatedAt = now)
                )
            }
        }
    }

    if (!settings.cycleGuideSeen) {
        CycleGuide(
            today = today,
            onSkip = {
                scope.launch { SettingsStore.set(context, SettingsKeys.CYCLE_GUIDE_SEEN, true) }
            },
            onFinish = { stage, lastStart, typicalDays ->
                scope.launch {
                    SettingsStore.set(context, SettingsKeys.CYCLE_STAGE, stage)
                    SettingsStore.set(context, SettingsKeys.CYCLE_TYPICAL_DAYS, typicalDays)
                    if (lastStart != null && periods.none { it.contains(lastStart) }) {
                        val now = System.currentTimeMillis()
                        val end = lastStart.plusDays(4)
                        val merged = CyclePredictor.normalize(
                            periods + CyclePeriodRange(lastStart, if (end.isAfter(today)) today else end)
                        )
                        dao.clearPeriods()
                        merged.forEach {
                            dao.insertPeriod(
                                CyclePeriodEntity(
                                    startDate = it.start, endDate = it.end,
                                    createdAt = now, updatedAt = now
                                )
                            )
                        }
                    }
                    SettingsStore.set(context, SettingsKeys.CYCLE_GUIDE_SEEN, true)
                }
            }
        )
        return
    }

    var showDeleteAll by remember { mutableStateOf(false) }
    if (!settings.cycleEnabled) {
        // 关闭功能 ≠ 删数据（行业口径：停用追踪保留记录，删除单独确认）。
        Column(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionCard {
                Text(s("生理周期已关闭"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(
                    s("首页和月历不再标生理期，之前的记录还留着，重新开启就能接着看。要彻底删掉记录，开启后在周期设置里删。"),
                    fontSize = 12.sp, color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        scope.launch { SettingsStore.set(context, SettingsKeys.CYCLE_ENABLED, true) }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = QingJiGreen)
                ) { Text(s("重新开启生理周期"), color = Color.White) }
            }
        }
        return
    }

    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(14.dp)).background(CardWhite).padding(4.dp)
        ) {
            listOf("生理周期", "分析").forEachIndexed { index, label ->
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                        .background(if (tab == index) QingJiGreenLight else Color.Transparent)
                        .clickable { tab = index }.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        s(label), fontSize = 14.sp,
                        fontWeight = if (tab == index) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (tab == index) QingJiGreenDark else TextSecondary
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxSize().qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (tab == 0) {
                CycleCalendarTab(
                    today = today,
                    periods = periods,
                    prediction = prediction,
                    dayLogs = dayLogs,
                    weekStartDay = settings.weekStartDay,
                    onMark = { date -> savePeriods(CyclePredictor.markDay(periods, date)) },
                    onUnmark = { date -> savePeriods(CyclePredictor.unmarkDay(periods, date)) },
                    onSaveDayLog = { log -> scope.launch { dao.upsertDayLog(log) } },
                    onReplacePeriod = { old, start, end ->
                        savePeriods(CyclePredictor.replacePeriod(periods, old, start, end))
                    },
                    onDeletePeriod = { target ->
                        savePeriods(CyclePredictor.deletePeriod(periods, target))
                    },
                    onDeleteDayLog = { date ->
                        scope.launch { dao.deleteDayLog(date.toString()) }
                    }
                )
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s("暂停预测"), fontSize = 14.sp, color = TextPrimary)
                            Text(
                                s("怀孕、服药或周期暂停时开启，只记录不预测"),
                                fontSize = 11.sp, color = TextSecondary
                            )
                        }
                        Switch(
                            checked = settings.cyclePausePrediction,
                            onCheckedChange = { value ->
                                scope.launch {
                                    SettingsStore.set(context, SettingsKeys.CYCLE_PAUSE_PREDICTION, value)
                                }
                            }
                        )
                    }
                }
                SectionCard {
                    Text(s("周期设置"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s("生理周期功能"), fontSize = 14.sp, color = TextPrimary)
                            Text(
                                s("关闭后首页和月历不再标生理期，记录保留不删"),
                                fontSize = 11.sp, color = TextSecondary
                            )
                        }
                        Switch(
                            checked = settings.cycleEnabled,
                            onCheckedChange = { value ->
                                scope.launch {
                                    SettingsStore.set(context, SettingsKeys.CYCLE_ENABLED, value)
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(s("当前阶段"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    val stages = listOf("regular", "perimenopause", "postmenopause")
                    ChipRow(
                        labels = listOf("规律经期", "围绝经期", "绝经后期"),
                        selected = setOf(stages.indexOf(settings.cycleStage).coerceAtLeast(0))
                    ) { index ->
                        scope.launch {
                            SettingsStore.set(context, SettingsKeys.CYCLE_STAGE, stages[index])
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s("平常周期天数"), fontSize = 14.sp, color = TextPrimary)
                            Text(
                                s("记录满 3 个完整周期后改用你的数据预测"),
                                fontSize = 11.sp, color = TextSecondary
                            )
                        }
                        QingJiOutlinedButton(onClick = {
                            scope.launch {
                                SettingsStore.set(
                                    context, SettingsKeys.CYCLE_TYPICAL_DAYS,
                                    (settings.cycleTypicalDays - 1).coerceAtLeast(15)
                                )
                            }
                        }) { Text("−", fontSize = 16.sp) }
                        Text(
                            "${settings.cycleTypicalDays} " + s("天"),
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                            textAlign = TextAlign.Center, modifier = Modifier.width(64.dp)
                        )
                        QingJiOutlinedButton(onClick = {
                            scope.launch {
                                SettingsStore.set(
                                    context, SettingsKeys.CYCLE_TYPICAL_DAYS,
                                    (settings.cycleTypicalDays + 1).coerceAtMost(60)
                                )
                            }
                        }) { Text("+", fontSize = 16.sp) }
                    }
                    Spacer(Modifier.height(12.dp))
                    QingJiOutlinedButton(
                        onClick = { showDeleteAll = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(s("删除全部周期记录"), fontSize = 13.sp, color = DangerRed) }
                }
            } else {
                CycleAnalysisTab(
                    today = today,
                    periods = periods,
                    prediction = prediction,
                    analysis = remember(periods) { CyclePredictor.analysis(periods, today) }
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (showDeleteAll) {
        AppDialog(
            title = "删除全部周期记录？",
            onDismiss = { showDeleteAll = false },
            confirmText = "删除",
            danger = true,
            onConfirm = {
                scope.launch {
                    dao.clearDayLogs()
                    dao.clearPeriods()
                }
            }
        ) {
            Text(
                s("所有经期区间和每天的出血量、感受、备注都会删掉，删了找不回来。只是不想再标生理期的话，关掉上面的生理周期功能就行，记录会留着。"),
                fontSize = 13.sp, color = TextSecondary
            )
        }
    }
}

@Composable
private fun CycleGuide(
    today: LocalDate,
    onSkip: () -> Unit,
    onFinish: (stage: String, lastStart: LocalDate?, typicalDays: Int) -> Unit
) {
    var page by remember { mutableIntStateOf(0) }
    var stage by remember { mutableStateOf("regular") }
    var lastStartOffset by remember { mutableIntStateOf(-3) }
    var useLastStart by remember { mutableStateOf(true) }
    var typicalDays by remember { mutableIntStateOf(CyclePredictor.DEFAULT_CYCLE_DAYS) }
    // 引导第 2 页的出血/感受芯片是可点的示例选择（单选出血、多选感受），
    // 不能长得像按钮却点了没反应；示例选择不落库，正式记录在月历下方的当日卡。
    var guideFlow by remember { mutableIntStateOf(2) }
    var guideFeelings by remember { mutableStateOf(setOf(0, 4)) }
    var showDatePicker by remember { mutableStateOf(false) }
    val pageCount = 6
    Column(
        Modifier.fillMaxSize().qingJiVerticalScrollWithEdgeFade()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s("跳过"), fontSize = 13.sp, color = TextSecondary,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onSkip() }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(pageCount) { i ->
                    Box(
                        Modifier.size(if (i == page) 18.dp else 7.dp, 7.dp)
                            .clip(CircleShape)
                            .background(if (i == page) QingJiGreen else QingJiGreenLight)
                    )
                }
            }
        }
        when (page) {
            0 -> GuidePage(
                title = "记录并预测经期",
                body = "记录经期日期，了解周期阶段并预测下一次经期。预测给的是日期范围，不假装精确到某一天。"
            ) {
                LegendRow()
                Spacer(Modifier.height(10.dp))
                Text(
                    s("下次经期") + " 1/10–1/14 · " + s("范围估算"),
                    fontSize = 13.sp, color = PeriodPink, fontWeight = FontWeight.SemiBold
                )
            }
            1 -> GuidePage(
                title = "记录出血与感受",
                body = "记录出血量、腹痛、腹胀、疲惫和食欲变化，帮助追踪经期期间的身体变化。"
            ) {
                ChipRow(
                    CycleFlow.ALL.map { CycleFlow.label(it) },
                    selected = setOf(guideFlow)
                ) { guideFlow = it }
                Spacer(Modifier.height(8.dp))
                ChipRow(
                    CycleFeeling.ALL.map { CycleFeeling.label(it) },
                    selected = guideFeelings
                ) { index ->
                    guideFeelings =
                        if (index in guideFeelings) guideFeelings - index else guideFeelings + index
                }
            }
            2 -> GuidePage(
                title = "了解周期规律",
                body = "追踪周期长度、经期持续天数和周期变化。经期前后体重上涨多为水分波动，不代表减脂失败。"
            ) {
                Text(s("平均周期") + " 29 " + s("天"), fontSize = 14.sp, color = TextPrimary)
                Text(s("平均经期") + " 5 " + s("天"), fontSize = 14.sp, color = TextPrimary)
                Text(s("周期变化") + " 3 " + s("天"), fontSize = 14.sp, color = TextPrimary)
            }
            3 -> GuidePage(
                title = "你当前处于哪个周期阶段？",
                body = "只影响预测口径，之后可以在记录里调整；数据只存本机。"
            ) {
                listOf(
                    "regular" to ("规律经期" to "月经规律出现，周期基本稳定"),
                    "perimenopause" to ("围绝经期" to "月经开始不规律，但尚未停经满 12 个月"),
                    "postmenopause" to ("绝经后期" to "月经停止已满 12 个月，只记录不预测")
                ).forEach { (key, texts) ->
                    val selected = stage == key
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(if (selected) QingJiGreenLight else PageBackground)
                            .border(
                                1.dp,
                                if (selected) QingJiGreen else Color.Transparent,
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { stage = key }.padding(14.dp)
                    ) {
                        Text(s(texts.first), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(s(texts.second), fontSize = 12.sp, color = TextSecondary)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            4 -> GuidePage(
                title = "上次经期开始日",
                body = "填了就能开始初步预测；记不清可以跳过这一项，之后在月历上标记。"
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 日期本身可点开月历直接选（复用首页 MonthPickerSheet），
                    // 下面的 -7/-1/+1/+7 只是微调，不能只有微调没有点选。
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                            .clickable { showDatePicker = true }
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            today.plusDays(lastStartOffset.toLong()).toString(),
                            fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary
                        )
                        Text(s("点选日期"), fontSize = 11.sp, color = QingJiGreenDark)
                    }
                    Switch(checked = useLastStart, onCheckedChange = { useLastStart = it })
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(-7, -1, 1, 7).forEach { delta ->
                        QingJiOutlinedButton(
                            onClick = { lastStartOffset = (lastStartOffset + delta).coerceAtMost(0) },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (delta > 0) "+$delta" else "$delta", fontSize = 12.sp) }
                    }
                }
            }
            else -> GuidePage(
                title = "平常周期多少天？",
                body = "两次经期开始日之间相隔的天数。记录满 3 个完整周期后，会改用你自己的数据预测。预测不能作避孕或医疗依据。"
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QingJiOutlinedButton(onClick = { typicalDays = (typicalDays - 1).coerceAtLeast(15) }) {
                        Text("−", fontSize = 16.sp)
                    }
                    Text(
                        "$typicalDays " + s("天"), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        color = TextPrimary, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                    QingJiOutlinedButton(onClick = { typicalDays = (typicalDays + 1).coerceAtMost(60) }) {
                        Text("+", fontSize = 16.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                if (page < pageCount - 1) page++ else {
                    onFinish(
                        stage,
                        if (useLastStart) today.plusDays(lastStartOffset.toLong()) else null,
                        typicalDays
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = QingJiGreen)
        ) {
            Text(s(if (page < pageCount - 1) "继续" else "开始记录"), fontSize = 15.sp, color = Color.White)
        }
        if (page > 0) {
            QingJiOutlinedButton(onClick = { page-- }, modifier = Modifier.fillMaxWidth()) {
                Text(s("上一步"), fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
    if (showDatePicker) {
        MonthPickerSheet(
            selected = today.plusDays(lastStartOffset.toLong()),
            onSelect = { date ->
                lastStartOffset =
                    ChronoUnit.DAYS.between(today, date).toInt().coerceAtMost(0)
                useLastStart = true
            },
            onDismiss = { showDatePicker = false }
        )
    }
}

@Composable
private fun GuidePage(title: String, body: String, content: @Composable () -> Unit) {
    Text(s(title), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
    Text(s(body), fontSize = 14.sp, color = TextSecondary)
    SectionCard { content() }
}

@Composable
private fun LegendRow() {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        listOf(
            CyclePhase.MENSTRUAL, CyclePhase.FOLLICULAR,
            CyclePhase.OVULATION, CyclePhase.LUTEAL
        ).forEach { phase ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 图例与日历格子同一语言：未选中是对应阶段色的虚线圆。
                val legendColor = phaseColor(phase)
                Box(
                    Modifier.size(12.dp).drawBehind {
                        drawCircle(
                            color = legendColor,
                            radius = (size.minDimension - 2.dp.toPx()) / 2,
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 1.5.dp.toPx()))
                            )
                        )
                    }
                )
                Spacer(Modifier.width(4.dp))
                Text(s(phaseLabel(phase)), fontSize = 12.sp, color = TextPrimary)
            }
        }
    }
}

@Composable
private fun ChipRow(labels: List<String>, selected: Set<Int>, onToggle: (Int) -> Unit) {
    // 等宽三列网格：芯片按内容自然宽度排会长短不一、第二行错位看着乱；
    // 每格同宽同高、文字居中，不满一行用等宽空位补齐（出血量第 4 个不拉满整行）。
    val columns = com.qingji.app.ui.components.adaptiveColumns(normal = 3, large = 3, huge = 2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.chunked(columns).forEachIndexed { rowIndex, rowLabels ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowLabels.forEachIndexed { colIndex, label ->
                    val index = rowIndex * columns + colIndex
                    val isSelected = index in selected
                    Box(
                        Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(50))
                            .background(if (isSelected) QingJiGreen else PageBackground)
                            .clickable { onToggle(index) },
                        contentAlignment = Alignment.Center
                    ) {
                        val text = s(label)
                        Text(
                            text,
                            // 英文长词（Strong appetite）在等宽格里缩小一号防截断
                            fontSize = if (text.length > 10) 11.sp else 13.sp,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            color = if (isSelected) Color.White else TextPrimary
                        )
                    }
                }
                repeat(columns - rowLabels.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun CycleCalendarTab(
    today: LocalDate,
    periods: List<CyclePeriodRange>,
    prediction: CyclePrediction,
    dayLogs: List<CycleDayLogEntity>,
    weekStartDay: Int,
    onMark: (LocalDate) -> Unit,
    onUnmark: (LocalDate) -> Unit,
    onSaveDayLog: (CycleDayLogEntity) -> Unit,
    onReplacePeriod: (CyclePeriodRange, LocalDate, LocalDate) -> Unit,
    onDeletePeriod: (CyclePeriodRange) -> Unit,
    onDeleteDayLog: (LocalDate) -> Unit
) {
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var selected by remember { mutableStateOf(today) }
    val selectedLog = dayLogs.firstOrNull { it.date == selected }
    var note by remember(selected, selectedLog?.note) { mutableStateOf(selectedLog?.note ?: "") }
    var editTarget by remember { mutableStateOf<CyclePeriodRange?>(null) }
    var editStart by remember { mutableStateOf(today) }
    var editEnd by remember { mutableStateOf(today) }
    var pickingEditStart by remember { mutableStateOf<Boolean?>(null) }
    var deleteTarget by remember { mutableStateOf<CyclePeriodRange?>(null) }
    var deleteLogDate by remember { mutableStateOf<LocalDate?>(null) }
    val todayPhase = CyclePredictor.phaseOn(today, periods, prediction)
    val currentPeriod = periods.firstOrNull { it.contains(today) }

    SectionCard {
        Text(
            when {
                currentPeriod != null -> s("经期第") +
                    (ChronoUnit.DAYS.between(currentPeriod.start, today) + 1) + s("天")
                todayPhase == CyclePhase.UNKNOWN -> s("还没有周期记录")
                else -> s(phaseLabel(todayPhase)) +
                    if (todayPhase == CyclePhase.OVULATION) " · " + s("估算") else ""
            },
            fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                prediction.paused -> s("预测已暂停，只记录不预测")
                prediction.nextStart == null -> s("标记一次经期开始日后开始预测")
                else -> s("下次经期") + " " + fmtDate(prediction.windowStart!!) + "–" +
                    fmtDate(prediction.windowEnd!!) + " · " +
                    s(if (prediction.formal) "范围估算" else "初步估算")
            },
            fontSize = 13.sp, color = TextSecondary
        )
    }

    SectionCard {
        LegendRow()
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            QingJiOutlinedButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, modifier = Modifier.size(20.dp)) }
            Text(
                "${month.year} · ${month.monthValue}" + s("月"),
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
            )
            QingJiOutlinedButton(onClick = { month = month.plusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(20.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        val weekLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        val firstWeekday = if (weekStartDay == 7) 7 else 1
        val orderedLabels = (0 until 7).map { weekLabels[(firstWeekday - 1 + it) % 7] }
        Row(Modifier.fillMaxWidth()) {
            orderedLabels.forEach {
                Text(
                    s(it), fontSize = 11.sp, color = TextSecondary,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        val firstDay = month.atDay(1)
        val leading = (firstDay.dayOfWeek.value - firstWeekday + 7) % 7
        val cells = leading + month.lengthOfMonth()
        val rows = (cells + 6) / 7
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(rows) { row ->
                Row(Modifier.fillMaxWidth()) {
                    repeat(7) { col ->
                        val dayNum = row * 7 + col - leading + 1
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            if (dayNum in 1..month.lengthOfMonth()) {
                                val date = month.atDay(dayNum)
                                CycleDayCell(
                                    date = date,
                                    today = today,
                                    selected = date == selected,
                                    actual = periods.any { it.contains(date) },
                                    predicted = CyclePredictor.isPredictedPeriodDay(date, prediction),
                                    inWindow = CyclePredictor.isInPredictionWindow(date, prediction),
                                    phase = CyclePredictor.phaseOn(date, periods, prediction),
                                    onClick = { selected = date }
                                )
                            } else {
                                Spacer(Modifier.size(42.dp))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            s("选中为对应阶段色块，未选中为虚线圈；经期数字下有实心小点，预测经期为空心点，排卵期为估算"),
            fontSize = 11.sp, color = TextSecondary
        )
    }

    SectionCard {
        val isPeriod = periods.any { it.contains(selected) }
        val periodOfSelected = periods.firstOrNull { it.contains(selected) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${selected.monthValue}" + s("月") + "${selected.dayOfMonth}" + s("日"),
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
                )
                Text(
                    if (periodOfSelected != null) {
                        s("经期第") +
                            (ChronoUnit.DAYS.between(periodOfSelected.start, selected) + 1) + s("天")
                    } else s(phaseLabel(CyclePredictor.phaseOn(selected, periods, prediction))),
                    fontSize = 12.sp, color = TextSecondary
                )
            }
            QingJiOutlinedButton(onClick = { if (isPeriod) onUnmark(selected) else onMark(selected) }) {
                Text(s(if (isPeriod) "取消标记" else "标记经期"), fontSize = 12.sp)
            }
        }
        if (periodOfSelected != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                s("这一段经期") + " " + periodOfSelected.start.toString() + " – " +
                    periodOfSelected.end.toString() + " · " + periodOfSelected.days + " " + s("天"),
                fontSize = 12.sp, color = TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QingJiOutlinedButton(
                    onClick = {
                        editTarget = periodOfSelected
                        editStart = periodOfSelected.start
                        editEnd = periodOfSelected.end
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(s("编辑这段经期"), fontSize = 12.sp) }
                QingJiOutlinedButton(
                    onClick = { deleteTarget = periodOfSelected },
                    modifier = Modifier.weight(1f)
                ) { Text(s("删除这段经期"), fontSize = 12.sp, color = DangerRed) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(s("出血量"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        ChipRow(
            labels = CycleFlow.ALL.map { CycleFlow.label(it) },
            selected = CycleFlow.ALL.indexOf(selectedLog?.flow ?: "")
                .let { if (it >= 0) setOf(it) else emptySet() }
        ) { index ->
            val flow = CycleFlow.ALL[index]
            if (!isPeriod) onMark(selected)
            onSaveDayLog(
                (selectedLog ?: CycleDayLogEntity(date = selected)).copy(
                    flow = if (selectedLog?.flow == flow) "" else flow,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(s("感受"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        val feelings = CycleFeeling.parse(selectedLog?.feelings ?: "")
        ChipRow(
            labels = CycleFeeling.ALL.map { CycleFeeling.label(it) },
            selected = CycleFeeling.ALL.indices.filter { CycleFeeling.ALL[it] in feelings }.toSet()
        ) { index ->
            val key = CycleFeeling.ALL[index]
            val next = if (key in feelings) feelings - key else feelings + key
            onSaveDayLog(
                (selectedLog ?: CycleDayLogEntity(date = selected)).copy(
                    feelings = CycleFeeling.encode(next),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = note,
            onValueChange = { note = it },
            label = { Text(s("备注")) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 1
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                onSaveDayLog(
                    (selectedLog ?: CycleDayLogEntity(date = selected)).copy(
                        note = note, updatedAt = System.currentTimeMillis()
                    )
                )
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = QingJiGreen)
        ) { Text(s("保存"), color = Color.White) }
        if (selectedLog != null) {
            Spacer(Modifier.height(8.dp))
            QingJiOutlinedButton(
                onClick = { deleteLogDate = selected },
                modifier = Modifier.fillMaxWidth()
            ) { Text(s("删除这天的出血量、感受和备注"), fontSize = 12.sp, color = DangerRed) }
        }
    }

    Button(
        onClick = { selected = today; month = YearMonth.from(today) },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = QingJiGreen)
    ) { Text(s("记录今天"), color = Color.White) }

    editTarget?.let { target ->
        AppDialog(
            title = "编辑这段经期",
            onDismiss = { editTarget = null },
            confirmText = "保存",
            onConfirm = {
                onReplacePeriod(target, editStart, editEnd)
                editTarget = null
            }
        ) {
            Text(
                s("改开始日和结束日，保存后预测会按新的日期重算。和相邻经期接上会自动合并。"),
                fontSize = 12.sp, color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s("开始日"), fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                QingJiOutlinedButton(onClick = { pickingEditStart = true }) {
                    Text(editStart.toString(), fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s("结束日"), fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                QingJiOutlinedButton(onClick = { pickingEditStart = false }) {
                    Text(editEnd.toString(), fontSize = 13.sp)
                }
            }
            if (editEnd.isBefore(editStart)) {
                Spacer(Modifier.height(8.dp))
                Text(
                    s("结束日早于开始日，保存时会自动对调"),
                    fontSize = 12.sp, color = DangerRed
                )
            }
        }
    }
    pickingEditStart?.let { isStart ->
        MonthPickerSheet(
            selected = if (isStart) editStart else editEnd,
            onSelect = { date ->
                if (isStart) editStart = date else editEnd = date
                pickingEditStart = null
            },
            onDismiss = { pickingEditStart = null }
        )
    }
    deleteTarget?.let { target ->
        AppDialog(
            title = "删除这段经期？",
            onDismiss = { deleteTarget = null },
            confirmText = "删除",
            danger = true,
            onConfirm = {
                onDeletePeriod(target)
                deleteTarget = null
            }
        ) {
            Text(
                target.start.toString() + " – " + target.end.toString() + " · " +
                    target.days + " " + s("天") + "。" +
                    s("整段删掉，预测按剩下的记录重算。只是某一天标错了，用取消标记只去掉那一天。"),
                fontSize = 13.sp, color = TextSecondary
            )
        }
    }
    deleteLogDate?.let { date ->
        AppDialog(
            title = "删除这天的记录？",
            onDismiss = { deleteLogDate = null },
            confirmText = "删除",
            danger = true,
            onConfirm = {
                onDeleteDayLog(date)
                deleteLogDate = null
            }
        ) {
            Text(
                s("这天的出血量、感受和备注会删掉，经期标记本身不受影响。"),
                fontSize = 13.sp, color = TextSecondary
            )
        }
    }
}

@Composable
private fun CycleDayCell(
    date: LocalDate,
    today: LocalDate,
    selected: Boolean,
    actual: Boolean,
    predicted: Boolean,
    inWindow: Boolean,
    phase: CyclePhase,
    onClick: () -> Unit
) {
    val color = phaseColor(phase)
    // 跟首页日期条同一套语言：选中是对应颜色的圆角方块，没选中是虚线圆。
    // 颜色取这一天所属阶段（经期粉/卵泡蓝/排卵紫/黄体橙），无阶段时用主题绿；
    // 之前未选中是实线空心圈、实际经期整颗实心粉，选中方块混在里面看着怪。
    // 经期区分与首页/月历同口径（B 版）：数字下实心小点=实际、空心点=预测，
    // 不再靠虚线粗细和浅粉底区分；阶段虚线圈只表阶段。
    // 「今日」不把小字塞进格子挤日期，仍是日期下方一个小圆点；与经期点同日并排。
    val blockColor = when {
        actual || predicted -> PeriodPink
        phase == CyclePhase.UNKNOWN -> QingJiGreen
        else -> color
    }
    val dashColor = when {
        actual -> PeriodPink
        predicted -> PeriodPink.copy(alpha = 0.75f)
        phase == CyclePhase.UNKNOWN -> QingJiGreen.copy(alpha = 0.42f)
        else -> color.copy(alpha = 0.75f)
    }
    val shape = if (selected) RoundedCornerShape(12.dp) else CircleShape
    Box(
        Modifier.size(42.dp).clip(shape)
            .background(
                when {
                    selected -> blockColor
                    // 预测窗口（范围）保留浅粉底表「可能在这几天」，
                    // 实际经期本身靠实心小点，不再整格铺粉。
                    inWindow -> PeriodPinkSoft
                    else -> Color.Transparent
                }
            )
            .then(
                if (selected) {
                    Modifier
                } else {
                    Modifier.drawBehind {
                        drawCircle(
                            color = dashColor,
                            radius = (size.minDimension - 2.dp.toPx()) / 2,
                            style = Stroke(
                                width = 1.2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(
                                    floatArrayOf(2.5.dp.toPx(), 2.dp.toPx())
                                )
                            )
                        )
                    }
                }
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        val dateScale = LocalDensity.current.fontScale.let { fs ->
            fs.coerceIn(1f, 1.15f) / fs.coerceAtLeast(1f)
        }
        Text(
            "${date.dayOfMonth}", fontSize = 14.sp * dateScale,
            lineHeight = 17.sp * dateScale, maxLines = 1, softWrap = false,
            fontWeight = if (actual || selected || date == today) {
                FontWeight.Bold
            } else {
                FontWeight.Normal
            },
            // 硬编码核查：选中实色块（粉/绿）上白字为 on-color，深浅同理保留
            color = when {
                selected -> Color.White
                actual || predicted -> PeriodPink
                phase == CyclePhase.UNKNOWN -> TextPrimary
                else -> color
            }
        )
        // 底部小点行：经期点（实际实心/预测空心，与首页月历同形态）+
        // 今日绿点，同日并排不互相盖掉；选中实色块上都翻白。
        val periodMark = when {
            actual -> CyclePeriodMark.ACTUAL
            predicted -> CyclePeriodMark.PREDICTED
            else -> null
        }
        if (periodMark != null || date == today) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (periodMark != null) {
                    CyclePeriodDot(periodMark, onFilledBackground = selected)
                }
                if (date == today) {
                    Box(
                        Modifier.size(4.dp).clip(CircleShape)
                            .background(if (selected) Color.White else QingJiGreen)
                    )
                }
            }
        }
    }
}

@Composable
private fun CycleAnalysisTab(
    today: LocalDate,
    periods: List<CyclePeriodRange>,
    prediction: CyclePrediction,
    analysis: CycleAnalysis
) {
    val outOfRange = mutableListOf<String>()
    analysis.avgCycleDays?.let {
        if (it < CyclePredictor.COMMON_CYCLE_MIN || it > CyclePredictor.COMMON_CYCLE_MAX) {
            outOfRange += "平均周期"
        }
    }
    analysis.avgPeriodDays?.let {
        if (it > CyclePredictor.COMMON_PERIOD_MAX) outOfRange += "平均经期"
    }
    analysis.variationDays?.let {
        if (it > CyclePredictor.COMMON_VARIATION_MAX) outOfRange += "周期变化"
    }
    if (outOfRange.isNotEmpty()) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(WarnBg).padding(16.dp)
        ) {
            Text(s("需要关注时"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                s("有指标超出常见范围，不代表身体出了问题。先继续记录观察；若长期不规律或伴随不适，建议咨询医生。"),
                fontSize = 12.sp, color = TextSecondary
            )
        }
    }

    SectionCard {
        Text(s("最近周期"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        if (periods.isEmpty()) {
            Text(s("还没有经期记录"), fontSize = 13.sp, color = TextSecondary)
        } else {
            periods.takeLast(4).reversed().forEachIndexed { index, period ->
                val realIndex = periods.size - 1 - index
                val cycleLength = if (realIndex > 0) {
                    ChronoUnit.DAYS.between(periods[realIndex - 1].start, period.start).toInt()
                } else null
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (index == 0) s("当前周期") + " · " else "") +
                                fmtDate(period.start) + "–" + fmtDate(period.end),
                            fontSize = 14.sp, color = TextPrimary
                        )
                        Text(
                            s("经期") + " " + period.days + " " + s("天") +
                                (cycleLength?.let { " · " + s("周期") + " " + it + " " + s("天") } ?: ""),
                            fontSize = 12.sp, color = TextSecondary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        repeat(period.days.coerceAtMost(10)) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(PeriodPink))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    val periodBars = periods.filter { it.end.isBefore(today) }.takeLast(6)
        .map { fmtDate(it.start) to it.days }
    val currentPeriod = periods.lastOrNull()?.takeIf { !it.end.isBefore(today) }
    SectionCard {
        Text(s("经期持续天数"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.height(10.dp))
        if (periodBars.isEmpty() && currentPeriod == null) {
            Text(s("数据不足"), fontSize = 13.sp, color = TextSecondary)
        } else {
            CycleBarChart(
                bars = periodBars + listOfNotNull(
                    currentPeriod?.let { fmtDate(it.start) to it.days }
                ),
                maxScale = 10,
                topLabel = "第10天",
                bottomLabel = "第0天",
                barColor = { value -> if (value > CyclePredictor.COMMON_PERIOD_MAX) WarnYellow else PeriodPink },
                currentLast = currentPeriod != null
            )
        }
        Spacer(Modifier.height(12.dp))
        AverageRow(
            label = "平均月经持续天数",
            value = analysis.avgPeriodDays,
            preliminary = !prediction.formal,
            scaleMin = 0f, scaleMax = 12f,
            commonMin = 0f, commonMax = CyclePredictor.COMMON_PERIOD_MAX.toFloat(),
            commonText = "常见 ≤8 天"
        )
        if (analysis.avgPeriodDays == null) {
            Text(
                s("记录完一次经期后显示平均值"),
                fontSize = 11.sp, color = TextSecondary
            )
        }
    }

    val cycleBars = periods.zipWithNext { a, b ->
        fmtDate(b.start) to ChronoUnit.DAYS.between(a.start, b.start).toInt()
    }.filter { it.second in CyclePredictor.MIN_CYCLE_DAYS..CyclePredictor.MAX_CYCLE_DAYS }
        .takeLast(6)
    SectionCard {
        Text(s("生理周期长度"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.height(10.dp))
        if (cycleBars.isEmpty()) {
            Text(
                s("至少记录 2 次经期开始日，才能算出 1 个完整周期"),
                fontSize = 13.sp, color = TextSecondary
            )
        } else {
            CycleBarChart(
                bars = cycleBars,
                maxScale = 45,
                topLabel = "第45天",
                bottomLabel = "第0天",
                barColor = { value ->
                    if (value < CyclePredictor.COMMON_CYCLE_MIN ||
                        value > CyclePredictor.COMMON_CYCLE_MAX
                    ) WarnYellow else QingJiGreen
                },
                currentLast = false
            )
            if (cycleBars.size < 3) {
                Spacer(Modifier.height(6.dp))
                Text(s("样本还少"), fontSize = 11.sp, color = TextSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))
        AverageRow(
            label = "平均生理周期长度",
            value = analysis.avgCycleDays,
            preliminary = !prediction.formal,
            scaleMin = 15f, scaleMax = 45f,
            commonMin = CyclePredictor.COMMON_CYCLE_MIN.toFloat(),
            commonMax = CyclePredictor.COMMON_CYCLE_MAX.toFloat(),
            commonText = "常见 24–38 天"
        )
        Spacer(Modifier.height(14.dp))
        Text(s("生理周期变化"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        AverageRow(
            label = "近 6 个周期最长与最短差值",
            value = analysis.variationDays?.toDouble(),
            preliminary = false,
            scaleMin = 0f, scaleMax = 20f,
            commonMin = 0f, commonMax = CyclePredictor.COMMON_VARIATION_MAX.toFloat(),
            commonText = "常见 ≤7–9 天"
        )
        if (analysis.variationDays == null) {
            Text(
                s("需要至少 2 个完整周期后显示"),
                fontSize = 11.sp, color = TextSecondary
            )
        }
    }

    SectionCard {
        Text(s("与体重一起看"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            s("黄体期和经期前后体重上涨 0.5–2kg 多为水分波动，不代表减脂失败。先只展示和解释，不自动调整热量目标。"),
            fontSize = 12.sp, color = TextSecondary
        )
    }
    Text(
        s("基于最近 6 个周期 · 只存本机 · 预测不能作避孕或医疗依据"),
        fontSize = 11.sp, color = TextSecondary, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun AverageRow(
    label: String,
    value: Double?,
    preliminary: Boolean,
    scaleMin: Float,
    scaleMax: Float,
    commonMin: Float,
    commonMax: Float,
    commonText: String
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(com.qingji.app.ui.theme.SurfaceVariant).padding(12.dp)
    ) {
        Text(s(label), fontSize = 12.sp, color = TextSecondary)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (value == null) "— " + s("天")
                else "${value.roundToInt()} " + s("天") +
                    if (preliminary) "（" + s("初步") + "）" else "",
                fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary
            )
            Spacer(Modifier.weight(1f))
            if (value != null) {
                val inRange = value >= commonMin && value <= commonMax
                Text(
                    s(if (inRange) "常见范围内" else "建议关注"),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = if (inRange) QingJiGreenDark else DangerRed
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        // 范围条不是装饰：绿段 = 常见范围天数区间，圆点按实际天数落点，超出变红
        BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
            val width = maxWidth
            fun frac(v: Float): Float = ((v - scaleMin) / (scaleMax - scaleMin)).coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxWidth().height(6.dp).align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(3.dp)).background(QingJiGreenLight)
            )
            Box(
                Modifier.width(width * (frac(commonMax) - frac(commonMin)))
                    .offset(x = width * frac(commonMin))
                    .height(6.dp).align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(3.dp)).background(QingJiGreen)
            )
            if (value != null) {
                val inRange = value >= commonMin && value <= commonMax
                Box(
                    Modifier.size(14.dp)
                        .offset(x = width * frac(value.toFloat()) - 7.dp)
                        .align(Alignment.CenterStart)
                        .clip(CircleShape)
                        .background(if (inRange) QingJiGreenDark else DangerRed)
                        .border(2.dp, CardWhite, CircleShape)
                )
            }
        }
        Text(s(commonText), fontSize = 11.sp, color = TextSecondary)
    }
}

@Composable
private fun CycleBarChart(
    bars: List<Pair<String, Int>>,
    maxScale: Int,
    topLabel: String,
    bottomLabel: String,
    barColor: (Int) -> Color,
    currentLast: Boolean
) {
    Row(Modifier.fillMaxWidth()) {
        Column(
            Modifier.width(44.dp).height(120.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(s(topLabel), fontSize = 10.sp, color = TextSecondary)
            Text(s(bottomLabel), fontSize = 10.sp, color = TextSecondary)
        }
        Row(
            Modifier.weight(1f).height(120.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom
        ) {
            bars.forEachIndexed { index, (label, value) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$value", fontSize = 10.sp, color = TextSecondary)
                    Spacer(Modifier.height(2.dp))
                    val isCurrent = currentLast && index == bars.lastIndex
                    Box(
                        Modifier.width(22.dp)
                            .height((88f * value / maxScale).coerceAtLeast(4f).dp)
                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                            .background(barColor(value).copy(alpha = if (isCurrent) 0.45f else 1f))
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(label, fontSize = 10.sp, color = TextSecondary)
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(QingJiGreen))
            Spacer(Modifier.width(4.dp))
            Text(s("常见范围内"), fontSize = 11.sp, color = TextSecondary)
        }
        Spacer(Modifier.width(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(WarnYellow))
            Spacer(Modifier.width(4.dp))
            Text(s("超出常见范围"), fontSize = 11.sp, color = TextSecondary)
        }
    }
}

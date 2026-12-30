package com.qingji.app.ui.screen

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import com.qingji.app.ui.theme.QingJiChevronDown

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.collect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.ui.viewmodel.ProgressViewModel
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.components.AppearItem
import com.qingji.app.ui.components.QuickActionColumn
import com.qingji.app.ui.components.ThinProgressBar
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.viewmodel.TrainingPlanViewModel
import com.qingji.app.ui.viewmodel.TrainingViewModel
import com.qingji.app.ui.viewmodel.SelfDisciplineViewModel
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.MultiColor
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.theme.OnBackgroundTextPrimary
import com.qingji.app.ui.theme.OnBackgroundTextShadow
import com.qingji.app.ui.theme.QingJiThemeState
import com.qingji.app.ui.viewmodel.HomeViewModel
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * ============================================================
 * 首页（M1 已经换成真数据）
 * ------------------------------------------------------------
 * 数据来源：HomeViewModel 订阅 Room 的四个 Flow。
 * 只要数据库里任何一条记录变了，这一屏会自动刷新，不用手动下拉。
 *
 * 能做的事：
 * 1. 点日期条切换查看历史某天（不允许翻到未来）
 * 2. 看当天剩余热量、三大营养素、饮水进度
 * 3. 按四餐看吃过的每一条，点 × 可以删
 * 4. 点饮水快捷按钮直接加 200 / 300 / 500 ml
 * ============================================================
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onAddRecord: () -> Unit = {},
    /** 统一 AI 管家入口：所有业务页上下文都进入同一会话系统。 */
    onOpenAiChat: () -> Unit = {},
    onOpenDailyReview: (java.time.LocalDate) -> Unit = {},
    onOpenWeight: () -> Unit = {},
    onOpenImage: () -> Unit = {},
    /** 点某一餐卡片 → 进用餐详情（带那一天 + 餐次）。 */
    onOpenMealDetail: (java.time.LocalDate, String, Long) -> Unit = { _, _, _ -> },
    /** 点识别占位行 → 进识别任务页。 */
    onOpenRecognitionTask: (String) -> Unit = {},
    /** 点断食条 → 进轻断食页 */
    onOpenFasting: () -> Unit = {},
    /** 点「食物库」→ 进食物库页 */
    onOpenFoodLibrary: () -> Unit = {},
    /** 2026-11-24：今日记录右侧工具图标 → 进工具页 */
    onOpenTools: () -> Unit = {},
    /** v1.5.7 今日饮食「全部」→ 小票页；点日期 → 饮食月历照片墙。 */
    onOpenReceipt: (java.time.LocalDate) -> Unit = {},
    onOpenFoodCalendar: () -> Unit = {},
    /** 点合并卡「今日训练」+ → 进训练日记 */
    onOpenTraining: () -> Unit = {},
    /** 点「自律管理」卡 → 进自律管理首页 */
    onOpenSelfDiscipline: () -> Unit = {},
    /** P1-4：餐次卡「+ 添加」带 date+mealType 进记录 */
    onAddToMeal: (java.time.LocalDate, String) -> Unit = { _, _ -> },
    /** 自律模块 VM：和模块内各页共用，首页只读主要目标和统计 */
    selfDisciplineVm: SelfDisciplineViewModel = viewModel(),
    /** 首页合并卡下半部运动消耗复用进展页数据源（统一账本 + 近 30 天有氧明细） */
    progressVm: ProgressViewModel = viewModel(),
    /** 今日自律菜单的三个快捷动作（Root 解析当前主要目标） */
    onSelfDisciplineCheckin: (Long) -> Unit = {},
    /** 记一次运动（走现有的运动选择页） */
    onOpenExercise: () -> Unit = {},
    /** 合并卡运动消耗明细改一条有氧记录（与进展页同一跳转逻辑，Root 传入） */
    onEditExercise: (com.qingji.app.data.local.entity.ExerciseLog) -> Unit = {},
    /** 合并卡运动消耗明细改一条训练场次（力量 / 有氧训练） */
    onEditTrainingSession: (String) -> Unit = {},
    /** 健康体系 V1.1（工单 10.3）：点睡眠摘要卡 → 进睡眠记录页 */
    onOpenSleep: () -> Unit = {},
    /** 右下快捷列可选入口（记一笔全部记录，设置里逐颗开关）：语音/文字/扫码/打卡/有氧/训练/心情 */
    onOpenVoice: () -> Unit = {},
    onOpenTextAi: () -> Unit = {},
    onOpenBarcode: () -> Unit = {},
    onOpenCheckin: () -> Unit = {},
    onOpenAerobic: () -> Unit = {},
    onStartTraining: () -> Unit = {},
    onOpenMood: () -> Unit = {},
    /** 健康体系 V1.1：昨晚睡眠数据（null = 尚未记录）。Root 层 collect，保持和其它卡同一数据流模式 */
    lastNightSleep: com.qingji.app.data.local.entity.SleepRecordEntity? = null,
    /** 近 30 晚记录：首页睡眠评分的规律性项用（Root 层 collect，和睡眠页同源） */
    recentSleepNights: List<com.qingji.app.data.local.entity.SleepRecordEntity> = emptyList(),
    /** 与日记页、训练页共用同一个 ViewModel，进行中状态才对得上 */
    trainingVm: TrainingViewModel = viewModel(),
    /** P1：读当前启用的计划，给合并卡「今日训练」显示今日安排 */
    planVm: TrainingPlanViewModel = viewModel(),
    modifier: Modifier = Modifier,
    /**
     * 状态栏高度（Root 传入保留）：页面不画顶部渐变后首页不再用它
     * 补画，状态栏遮挡由 Root 纯色层负责。
     */
    statusBarTop: Dp = 0.dp,
    /** tabfix：滚动状态由 Root 持有，页面被导航销毁再重建时位置不丢。 */
    scrollState: ScrollState = rememberScrollState(),
    vm: HomeViewModel = viewModel()
) {
    val state by vm.uiState.collectAsState()
    // 合并卡下半部运动消耗：复用进展页同一份账本 + 近 30 天有氧明细，
    // 同一个 progressVm 实例，显示口径与原来进展页的 ExerciseWeekCard 完全一致。
    val exerciseMonth by progressVm.exerciseMonth.collectAsState()
    val exerciseLedger by progressVm.exerciseLedger.collectAsState()
    val trainingSessions by trainingVm.sessions.collectAsState()
    val allWorkoutExercises by trainingVm.allWorkoutExercises.collectAsState()
    val allWorkoutCardio by trainingVm.allWorkoutCardio.collectAsState()
    val trainingDraft by trainingVm.draft.collectAsState()
    // 订阅计划相关的三份流，计划一变首页卡就跟着重组
    val activePlan by planVm.activePlan.collectAsState()
    val planDays by planVm.activePlanDays.collectAsState()
    val planExercises by planVm.planExercises.collectAsState()
    val todayArrangement = planVm.todayArrangement()
    val today = AppClock.today()

    // 首页要读几项显示设置：饮水卡显隐、AI 分析按钮显隐、悬浮按钮开关
    // TASK-05：从统一出口取值，不再自己订阅 SettingsStore。
    val context = LocalContext.current
    val settings = com.qingji.app.ui.LocalAppSettings.current
    // QJ-HOME-UX-V2：模式只决定展示哪些组件，不参与任何数据查询或计算
    val displayMode = com.qingji.app.ui.screen.home.HomeDisplayMode.fromKey(settings.homeDisplayMode)

    // 日期下拉面板
    // 四餐折叠状态：key = 日期|餐次，切换日期不串用；默认「有记录的餐次展开」
    val mealExpanded = remember { mutableStateMapOf<String, Boolean>() }
    var showDatePicker by remember { mutableStateOf(false) }

    // 人格主角层（2026-12-21 mulin 定 A 版）：平时数据版，顶部手柄/下拉拉出，
    // 上滑/点手柄/返回收起。fraction 0=收起 1=展开，跟手拖动与动画共用。
    // 展开状态要跨导航保存：点头像进 AI 页再返回，人格层还在展开位，
    // 共享元素 morph 才有落点；不保存的话返回时层已收起、头像无处落。
    var personaExpanded by rememberSaveable { mutableStateOf(false) }
    val personaFraction = remember {
        androidx.compose.animation.core.Animatable(if (personaExpanded) 1f else 0f)
    }
    val personaScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val personaLayerPx = with(density) {
        com.qingji.app.ui.screen.home.homePersonaLayerHeightDp(density.fontScale).dp.toPx()
    }
    // 二段下拉同步 Health Connect（2026-12-26 mulin）：第一段下拉显 AI 头像，
    // 头像层展开后再下拉一段松手同步；不再放右上显眼按钮（不是人人需要），
    // 设置→首页布局可关（沿用 showWatchSyncButton 开关位）。
    // healthPullArmed 是防误同步的门：一次下拉只展开头像，松手后
    // 才武装，下一次下拉才累积同步进度（2026-12-27 mulin）。
    var healthPullPx by remember { mutableStateOf(0f) }
    var healthPullArmed by remember { mutableStateOf(personaExpanded) }
    val healthPullThresholdPx = with(density) { 72.dp.toPx() }
    val watchSyncing by vm.watchSyncing.collectAsState()
    val watchMsg by vm.watchSyncMessage.collectAsState()
    fun settlePersona(expanded: Boolean) {
        personaExpanded = expanded
        // 展开落定才武装二段同步，收起解除；同一次下拉拉满不算武装，
        // 必须松手后再下拉一次才同步（2026-12-27 mulin）。
        healthPullArmed = expanded
        if (!expanded) healthPullPx = 0f
        personaScope.launch {
            personaFraction.animateTo(
                if (expanded) 1f else 0f,
                androidx.compose.animation.core.tween(260)
            )
        }
    }
    fun dragPersona(deltaPx: Float) {
        personaScope.launch {
            personaFraction.snapTo(
                com.qingji.app.ui.screen.home.personaPullFraction(
                    personaFraction.value, deltaPx * 0.72f, personaLayerPx
                )
            )
        }
    }
    // 列表到顶后继续下拉喂给人格层；展开后上滑先收层再滚列表。
    val personaNestedScroll = remember(scrollState, personaLayerPx, settings.showWatchSyncButton) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (healthPullPx > 0f && available.y < 0f) {
                    healthPullPx = (healthPullPx + available.y).coerceAtLeast(0f)
                    return Offset(0f, available.y)
                }
                if (personaFraction.value > 0f && available.y < 0f) {
                    // 上滑先收人格层，收完下一帧位移再滚列表；开始收起即解除武装
                    healthPullArmed = false
                    dragPersona(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override fun onPostScroll(
                consumed: Offset, available: Offset, source: NestedScrollSource
            ): Offset {
                if (scrollState.value == 0 && available.y > 0f && personaFraction.value < 1f) {
                    dragPersona(available.y)
                    return Offset(0f, available.y)
                }
                if (scrollState.value == 0 && available.y > 0f &&
                    personaFraction.value >= 0.99f
                ) {
                    // 头像已展开：只有松手武装过的下一次下拉才累积二段进度，
                    // 同一次长下拉拉满后的剩余位移只吞掉不累积，防误同步。
                    if (com.qingji.app.ui.screen.home.shouldAccumulateHealthPull(
                            healthPullArmed, personaFraction.value, settings.showWatchSyncButton
                        )
                    ) {
                        healthPullPx = (healthPullPx + available.y * 0.72f)
                            .coerceAtMost(healthPullThresholdPx * 1.6f)
                    }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (healthPullPx > 0f) {
                    if (healthPullPx >= healthPullThresholdPx) vm.syncWatchNow()
                    healthPullPx = 0f
                    // 头像层还展开着，下一次下拉仍可同步
                    healthPullArmed = com.qingji.app.ui.screen.home
                        .healthPullArmedAfterGesture(personaFraction.value)
                    return available
                }
                if (personaFraction.value >= 0.99f) {
                    // 这一次下拉只展开了头像，松手后才武装，下一次下拉才同步
                    healthPullArmed = true
                    return available
                }
                if (personaFraction.value in 0.01f..0.99f) {
                    settlePersona(
                        com.qingji.app.ui.screen.home.personaPullSettleExpanded(
                            personaFraction.value, available.y
                        )
                    )
                    return available
                }
                return Velocity.Zero
            }
        }
    }
    androidx.activity.compose.BackHandler(enabled = personaExpanded) {
        settlePersona(false)
    }

    // QJ-FOOD-LOG-SWIPE-DELETE-UX-V2：全局唯一的删除展开项。
    // 由首页父级持有，四餐共用；右滑新条目时换 id，旧项自动收回。
    var expandedFoodLogId by remember { mutableStateOf<Long?>(null) }
    // 日期切换时清空展开状态（工单 C1）。
    LaunchedEffect(state.date) {
        expandedFoodLogId = null
    }
    // QJ-FOOD-LOG-SWIPE-V2：删除失败轻量提示（不阻塞页面）
    // 运动状态后台自动刷新（2026-12-21 mulin 定）：下拉让给人格层，
    // 进首页/切回首页静默同步一次，节流在 VM 内，不露动画不弹提示。
    LaunchedEffect(Unit) { vm.syncHealthAuto() }
    LaunchedEffect(Unit) {
        vm.deleteFailed.collect {
            android.widget.Toast.makeText(context, com.qingji.app.ui.i18n.sNow("删除失败，记录已保留"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // 点水杯弹出的三级：先选做什么 → 首页设置 / 今日详情
    var showCupMenu by remember { mutableStateOf(false) }
    var showCupDetail by remember { mutableStateOf(false) }
    // 单条饮水可逆编辑（v1.5.9）：点行改量/删，删完撤销条 8 秒。
    var editingWater by remember {
        mutableStateOf<com.qingji.app.data.local.entity.WaterLog?>(null)
    }
    var pendingDeleteWater by remember {
        mutableStateOf<com.qingji.app.data.local.entity.WaterLog?>(null)
    }
    val undoWater by vm.undoWater.collectAsState()
    // QJ-HOME-UX-V2：今日数据弹窗（点击「今日剩余」卡片非交互区打开）
    var showTodayData by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        // 花壁纸局部蒙版：采样对比度不够时顶部轻压暗/提亮保文字可读
        // （深字白蒙版/浅字黑蒙版）；对比度够或没设背景图时 alpha=0 不画。
        // 以前是 300dp 纯色半透明矩形+底部圆角，人格层展开后黑块硬边
        // 横在头像一句话后面与壁纸割裂（2026-12-21 mulin）。
        // 现在全宽羽化：顶部区保持原强度（日期/一句话/周条对比度不变），
        // 下段渐隐到透明融进壁纸；高度随展开进度同步长高，
        // 羽化段始终落在周条下方的卡片区，不切人格层。
        val topScrimAlpha = QingJiThemeState.backgroundTopScrimAlpha
        if (topScrimAlpha > 0f) {
            val scrimBase = if (QingJiThemeState.backgroundTopDarkText == true) {
                androidx.compose.ui.graphics.Color.White
            } else {
                androidx.compose.ui.graphics.Color.Black
            }
            val scrimTopAlpha = topScrimAlpha * 0.8f
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(
                        com.qingji.app.ui.screen.home
                            .personaScrimHeightDp(
                                personaFraction.value,
                                density.fontScale
                            ).dp
                    )
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            colorStops = com.qingji.app.ui.screen.home
                                .PERSONA_SCRIM_STOPS
                                .map { (pos, rel) ->
                                    pos to scrimBase.copy(alpha = scrimTopAlpha * rel)
                                }
                                .toTypedArray()
                        )
                    )
            )
        }
        // 页面不画顶部渐变（2026-12-20 mulin：所有页面渐变去掉）：
        // 直接露出页面底色/自定义背景，日期日历照常在内容层。
        Column(
            modifier = Modifier
                .fillMaxSize()
                // tabfix：状态栏内边距已由 Scaffold 统一提供，这里不能再加，
                // 否则首页内容会比其它页面多沉一个状态栏高度、切页时又跳一次。
                .nestedScroll(personaNestedScroll)
                .qingJiVerticalScrollWithEdgeFade(scrollState)
                .padding(horizontal = com.qingji.app.ui.theme.Dimens.ScreenPadding)
        ) {
        Spacer(Modifier.height(com.qingji.app.ui.theme.Dimens.PageTopPadding))
        // 问候不再常驻首页顶部（2026-12-26 mulin：Hi,晚上好~ 很怪），
        // 时段问候并入下拉人格层的一句话，见 homePersonaLine。
        // ---------- 顶部区：平时数据版，日期左上 + 人格手柄居中 ----------
        // 2026-12-21 mulin 定 A 版：大头像平时藏进下拉层，首屏先看数据；
        // 手柄带小头像+名字做发现性，点按或下拉拉出人格主角层（截图形态），
        // 上滑/点手柄/返回收起。周条形态不变，连续天数在今日剩余卡。
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .height(com.qingji.app.ui.theme.Dimens.PageHeaderHeight),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .pressable { onOpenFoodCalendar() }
                        .padding(end = 6.dp, top = 8.dp, bottom = 8.dp)
                ) {
                    Text(
                        text = com.qingji.app.ui.i18n.monthDayLabel(state.date),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OnBackgroundTextPrimary,
                        style = androidx.compose.ui.text.TextStyle(
                            shadow = androidx.compose.ui.graphics.Shadow(
                                color = OnBackgroundTextShadow,
                                offset = androidx.compose.ui.geometry.Offset(0f, 1f),
                                blurRadius = 6f
                            )
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                    QingJiChevronDown(
                        tint = OnBackgroundTextPrimary,
                        modifier = Modifier.size(16.dp),
                        contentDescription = s("选择日期")
                    )
                }
            }
            // 右上角与日期同行对应（2026-12-22 mulin）：
            // 以前紧挨日期在左侧，居中人格手柄展开/名字长时直接压住它；
            // 右上与日期、手柄三者各占一段，互不遮挡。
            // 2026-12-27 mulin：复盘今日放右上角，切换到别的日期时
            // 同一位置改成回到今天，不再在饮食标题旁另放复盘胶囊。
            if (state.date != today) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .height(com.qingji.app.ui.theme.Dimens.PageHeaderHeight),
                    contentAlignment = Alignment.Center
                ) {
                    com.qingji.app.ui.components.QingJiCapsuleButton(
                        text = s("回到今天"),
                        // 与居中人格胶囊同高（44dp）；配色按轻断食胶囊
                        // （2026-12-27 mulin）：极浅中性半透底 + 深灰字
                        // （组件默认 TextSecondary，不带主题蓝）+ 细描边。
                        modifier = Modifier.height(44.dp),
                        fontSize = 13.sp,
                        onClick = { vm.backToToday() }
                    )
                }
            } else if (settings.showAiAnalysis) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .height(com.qingji.app.ui.theme.Dimens.PageHeaderHeight),
                    contentAlignment = Alignment.Center
                ) {
                    com.qingji.app.ui.components.QingJiCapsuleButton(
                        text = s("复盘今日"),
                        modifier = Modifier.height(44.dp),
                        fontSize = 13.sp,
                        onClick = { onOpenDailyReview(state.date) }
                    )
                }
            }
            com.qingji.app.ui.screen.home.HomePersonaPullHandle(
                expanded = personaExpanded,
                onToggle = { settlePersona(!personaExpanded) },
                onDrag = { dragPersona(it) },
                onDragEnd = { velocity ->
                    settlePersona(
                        com.qingji.app.ui.screen.home.personaPullSettleExpanded(
                            personaFraction.value, velocity
                        )
                    )
                },
                modifier = Modifier.align(Alignment.TopCenter),
                fraction = personaFraction.value
            )
        }

        // 人格主角层：高度随下拉进度展开，收起时不组合（呼吸动画随之停）。
        if (personaFraction.value > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(
                        (com.qingji.app.ui.screen.home.homePersonaLayerHeightDp(
                            androidx.compose.ui.platform.LocalDensity.current.fontScale
                        ) * personaFraction.value).dp
                    )
                    .clip(RoundedCornerShape(24.dp))
                    .alpha(personaFraction.value)
            ) {
                com.qingji.app.ui.screen.home.HomePersonaHero(
                    state = state,
                    isToday = state.date == today,
                    onOpenAiChat = onOpenAiChat,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = ((1f - personaFraction.value) * -24).dp)
                )
            }
        }

        // 二段下拉同步提示：只在头像层展开时出现，不占平时首页
        if (personaFraction.value > 0.9f && settings.showWatchSyncButton &&
            (healthPullPx > 0f || watchSyncing || watchMsg.isNotBlank())
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        watchSyncing -> s("同步中…")
                        healthPullPx >= healthPullThresholdPx -> s("松开同步 Health Connect")
                        healthPullPx > 0f -> s("继续下拉同步 Health Connect")
                        else -> watchMsg
                    },
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(SurfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // ---------- 一周日期条（可点，原形态不改、不居中收窄） ----------
        DateStrip(state = state, onSelect = vm::selectDate)

        Spacer(Modifier.height(8.dp))

        // ---------- 今日剩余（热量卡）+ 营养素卡 + 水杯卡，三者分开 ----------
        // 卡片依次浮上来（每张错开 45ms），比整页「啪」一下出现柔和得多
        AppearItem(index = 0) {
        TodaySummaryCard(
            state = state,
            waterGoal = settings.waterGoalMl,
            showWater = settings.showWaterCard,
            animateProgress = settings.progressAnimation,
            progressBarStyle = com.qingji.app.ui.components.ProgressBarStyle.fromKey(settings.progressBarStyle),
            waterCupAnimation = settings.waterCupAnimation,
            waterBubbles = settings.waterBubbles,
            waterCupStyle = com.qingji.app.ui.components.WaterCupStyle.fromKey(settings.waterCupStyle),
            exerciseCompensation = settings.exerciseCompensation,
            exerciseCompensationPct = settings.exerciseCompensationPct,
            onCupClick = { showCupMenu = true },
            fastingEnabled = settings.fastingEnabled,
            fastingPlanHours = settings.fastingPlanHours,
            fastingEatStart = settings.fastingEatStartMinute,
            fastingEatEnd = settings.fastingEatEndMinute,
            fastingDays = settings.fastingDays,
            fastingFreeStart = settings.fastingFreeStart,
            fastingPlanEndedUntil = settings.fastingPlanEndedUntil,
            onOpenFasting = { onOpenFasting() },
            onOpenTodayData = { showTodayData = true }
        )
        }

        Spacer(Modifier.height(com.qingji.app.ui.theme.Dimens.Gap))

        // ---------- 今日饮食（v1.5.7 时间轴骨架，不分早午餐） ----------
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (state.date == today) s("今日饮食") else s("当日饮食"),
                    fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }
            // 主次拉开（2026-12-31 首页收口）：扳手是工具入口，轻描边
            // 浅底小圆钮不抢眼；「全部」是进今日饮食手帐的文字按钮。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(CardWhite.copy(alpha = 0.72f))
                        .border(
                            1.dp,
                            TextSecondary.copy(alpha = 0.28f),
                            androidx.compose.foundation.shape.CircleShape
                        )
                        .clickable { onOpenTools() },
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Outlined.Build,
                        contentDescription = s("工具"),
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = s("全部"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = QingJiGreenDark,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onOpenReceipt(state.date) }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        AppearItem(index = 2) {
            com.qingji.app.ui.screen.home.HomeFoodTimeline(
                date = state.date,
                logs = state.logs,
                recognitionTasks = state.recognitionTasks,
                onOpenMealDetail = onOpenMealDetail,
                onOpenRecognitionTask = onOpenRecognitionTask,
                onAddToMeal = onAddToMeal
            )
        }
        Spacer(Modifier.height(10.dp))

        // ---------- QJ-HOME-UX-V2：双模式内容分发 ----------
        // FULL 保留近7天运动消耗卡、睡眠、自律卡；
        // SIMPLE 只跳过这些次要卡片，统计仍可从「今日数据」弹窗与各业务页查看。
        // 两种模式都不复制任何业务计算，运动账本口径与原 ExerciseWeekCard 一致。
        if (displayMode == com.qingji.app.ui.screen.home.HomeDisplayMode.FULL) {
          // 非首屏次要卡（运动周卡图表/睡眠/自律）等 Tab 转场播完再组合，
          // 首帧只组首屏数据卡；深滚返回时直接组合保滚动位置。
          com.qingji.app.ui.components.DeferredTabSection(
            enabled = remember { scrollState.value == 0 },
            placeholderHeight = 360.dp
          ) {
            // ---------- 近7天运动消耗（合并前形态） ----------
            // mulin 2026-12-13 真机反馈：今日训练合并卡仍重复，不要了；
            // 恢复合并前的独立运动消耗卡：标题「近7天运动消耗」、默认近7天、
            // 右上角「+ 记一次」，今日/近30天仍可切换。账本口径与明细改/删不变。
            Spacer(Modifier.height(12.dp))
            ExerciseWeekCard(
                list = exerciseMonth,
                ledger = exerciseLedger,
                sessions = trainingSessions,
                workoutExercises = allWorkoutExercises,
                workoutCardio = allWorkoutCardio,
                onAdd = onOpenExercise,
                onEdit = onEditExercise,
                onEditSession = onEditTrainingSession,
                onDelete = { id -> progressVm.deleteExercise(id) },
                onDeleteSession = { uuid -> trainingVm.deleteSession(uuid) }
            )

            Spacer(Modifier.height(12.dp))
            SleepSummaryCard(
                lastNight = lastNightSleep,
                recentNights = recentSleepNights,
                onClick = onOpenSleep
            )

            // 自律快捷卡：只在已经建过目标时出现，没建过就不占首页位置
            Spacer(Modifier.height(12.dp))
            SelfDisciplineQuickCard(
                vm = selfDisciplineVm,
                onOpen = onOpenSelfDiscipline,
                onCheckin = onSelfDisciplineCheckin
            )
          }
        }
        // SIMPLE 模式把这些次要统计收纳到「今日数据」与各业务页，
        // 不复制任何业务计算，只跳过对应组件的渲染。

        // v8：本周小结仍在进展页；运动消耗在 FULL 模式是独立的近7天卡（见上）

        // 底部留白：给悬浮按钮腾位置，不然会盖住最后一餐。
        // v9：悬浮底栏模式再让出 Dock 高度，最后的餐卡能完整滚出来。
        Spacer(Modifier.height(if (settings.floatingBottomBar) com.qingji.app.ui.theme.Dimens.BottomSafeSpace + 24.dp else 112.dp))
        }

        // ---------- 实时刷新率徽章（主题与显示里开关，平时关掉） ----------
        if (settings.showRefreshRate) {
            com.qingji.app.ui.components.RefreshRateBadge(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 6.dp, start = 16.dp)
            )
        }

        // ---------- 右侧悬浮快捷按钮（M2 第 4 条，可在设置里关掉） ----------
        if (settings.showQuickButtons) {
            QuickActionColumn(
                // v3.2.4：点水滴 = 和点水杯一样弹出「快速记录喝水」菜单。
                // v1.0.2：「记体重」从今日记录行挪回悬浮栏（第二颗）。
                onWater = { showCupMenu = true },
                onWeight = { onOpenWeight() },
                onOpenFoodLibrary = onOpenFoodLibrary,
                onPhoto = onOpenImage,
                onOpenAiChat = onOpenAiChat,
                onVoice = onOpenVoice,
                onTextAi = onOpenTextAi,
                onBarcode = onOpenBarcode,
                onCheckin = onOpenCheckin,
                onSleep = onOpenSleep,
                onAerobic = onOpenAerobic,
                onStartTraining = onStartTraining,
                onMood = onOpenMood,
                scrolling = scrollState.isScrollInProgress,
                scrollOffsetPx = { scrollState.value },
                // 与进展/日记页完全一致：右下原位、原尺寸（2026-12-21 mulin 截图修正，
                // 不再移到主角区右侧紧凑排）。悬浮底栏避让由组件内部 bottomGap 处理。
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    // ---------- 日期下拉：月历 + 年份切换 ----------
    if (showDatePicker) {
        com.qingji.app.ui.components.MonthPickerSheet(
            selected = state.date,
            onSelect = { vm.selectDate(it) },
            onDismiss = { showDatePicker = false }
        )
    }

    // ---------- 点水杯：先选做什么 ----------
    // 用底部弹层而不是弹窗：和「+ 记一笔」的记录面板是同一套交互语言
    if (showCupMenu) {
        QuickWaterSheet(
            waterMl = state.waterMl,
            goalMl = settings.waterGoalMl,
            // QJ-HEALTH-DATE-WATER-004：首页喝水带日期时间（默认首页选中日期 + 当前时刻，可改）
            onAdd = { ml, date, time -> vm.addWater(ml, date, time) },
            onOpenDetail = {
                showCupMenu = false
                showCupDetail = true
            },
            onDismiss = { showCupMenu = false },
            initialDate = state.date
        )
    }

    // ---------- 首页显示设置（气泡量 + 餐次营养比例） ----------
    // ---------- 今日饮水详情 ----------
    if (showCupDetail) {
        val goal = settings.waterGoalMl.coerceAtLeast(1)
        val percent = (state.waterMl * 100 / goal).coerceIn(0, 100)
        com.qingji.app.ui.components.AppBottomSheet(
            title = s("今日饮水"),
            subtitle = s("水和饮食一样，记了才有趋势"),
            confirmText = s("知道了"),
            // 逐笔饮水多时可能超屏：限高滚动
            scrollableContent = true,
            onDismiss = { showCupDetail = false }
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "${state.waterMl}",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = MultiColor.WaterText
                )
                Text(
                    text = " / $goal ml",
                    fontSize = 13.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            ThinProgressBar(
                progress = state.waterMl.toFloat() / goal,
                color = MultiColor.WaterFill
            )
            Spacer(Modifier.height(10.dp))
            Text(text = s("完成") + " $percent%", fontSize = 12.sp, color = TextSecondary)
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (state.waterMl >= goal) {
                    s("今天已经达标，保持就行")
                } else {
                    "还差 ${goal - state.waterMl} ml，大概 ${
                        ((goal - state.waterMl) / 250.0).let { if (it < 1) 1 else it.toInt() }
                    } 杯（250ml 一杯）"
                },
                fontSize = 13.sp,
                color = if (state.waterMl >= goal) QingJiGreen else TextPrimary
            )

            // ---------- QJ-HEALTH-DATE-WATER-004：逐笔饮水明细（当前查看日期，时间升序） ----------
            Spacer(Modifier.height(14.dp))
            Text(text = s("饮水记录"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            if (state.waterLogs.isEmpty()) {
                Text(text = s("这天还没有饮水记录"), fontSize = 12.sp, color = TextSecondary)
            } else {
                state.waterLogs.forEach { log ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceVariant)
                            .clickable { editingWater = log }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = java.time.Instant.ofEpochMilli(log.createdAt)
                                .atZone(AppClock.zone)
                                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) +
                                // 饮料/汤自动计入的带餐食名，如「12:30 · 汤面」
                                if (log.note.isNotBlank()) " · ${log.note}" else "",
                            fontSize = 13.sp, color = TextPrimary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(text = "${log.ml} ml", fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold, color = MultiColor.WaterText)
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            undoWater?.let { deleted ->
                Spacer(Modifier.height(8.dp))
                com.qingji.app.ui.components.UndoDeleteBar(
                    message = s("已删除饮水记录") + " ${deleted.ml} ml",
                    onUndo = { vm.undoDeleteWater() }
                )
            }
        }
    }

    editingWater?.let { log ->
        com.qingji.app.ui.components.WaterLogEditDialog(
            log = log,
            onSave = { ml ->
                vm.updateWater(log.id, ml)
                editingWater = null
            },
            onDelete = {
                pendingDeleteWater = log
                editingWater = null
            },
            onDismiss = { editingWater = null }
        )
    }
    pendingDeleteWater?.let { log ->
        com.qingji.app.ui.components.DeleteRecordConfirmDialog(
            title = "删除这条饮水记录？",
            message = "删完可以撤销。",
            onConfirm = {
                vm.deleteWater(log.id)
                pendingDeleteWater = null
            },
            onDismiss = { pendingDeleteWater = null }
        )
    }

    // ---------- QJ-HOME-UX-V2：今日数据（点击「今日剩余」卡片非交互区打开） ----------
    // selectedDate 直接传首页 state.date，弹窗内不读系统当天；两模式共用同一个弹窗。
    if (showTodayData) {
        com.qingji.app.ui.screen.home.HomeTodayDataSheet(
            selectedDate = state.date,
            state = state,
            waterGoalMl = settings.waterGoalMl,
            exerciseCompensation = settings.exerciseCompensation,
            exerciseCompensationPct = settings.exerciseCompensationPct,
            exerciseLogs = exerciseMonth,
            sessions = trainingSessions,
            sleep = lastNightSleep,
            recentSleep = recentSleepNights,
            plan = activePlan,
            planDays = planDays,
            planExercises = planExercises,
            onDismiss = { showTodayData = false }
        )
    }
}

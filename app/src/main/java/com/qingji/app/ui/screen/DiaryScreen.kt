package com.qingji.app.ui.screen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.qingji.app.ui.components.DiaryPrivacyGate
import com.qingji.app.ui.viewmodel.DiaryPrivacyViewModel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.local.entity.Diary
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.components.QuickActionColumn
import com.qingji.app.ui.screen.training.DiaryModeSwitch
import com.qingji.app.ui.screen.training.MoodDiaryContent
import com.qingji.app.ui.screen.training.TrainingDiaryContent
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.viewmodel.DiaryViewModel
import com.qingji.app.ui.viewmodel.ProgressViewModel
import com.qingji.app.ui.viewmodel.TrainingViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/**
 * 日记双 Tab 哪层在上（2026-12-20「日记页点不动了」根因）：
 * 切换淡出中出层在上单向淡出、入层在下不透明（防闪）；但停稳后
 * 必须选中层回顶层。上一版出层恒在上，停稳后非选中层 alpha=0
 * 还挂着 blockGestures 全屏消费点击，选中层在下面什么都点不动、
 * 也滚不动。停稳瞬间非选中层已全透明，z 序换回不闪。
 * progress：0=训练停稳，1=心情停稳，中间为切换中。
 */
internal fun diaryTrainingLayerOnTop(trainingTab: Boolean, progress: Float): Boolean =
    if (trainingTab) progress <= 0f else progress < 1f

/**
 * ============================================================
 * 日记页（v1.0.10 改造 / 2026-11-13 再调）
 * ------------------------------------------------------------
 * 顶部结构固定在这里，不再由两个 Tab 各自画：
 *   大标题「日记」 → 「训练日记 / 心情日记」胶囊 → 内容区
 * 以前「清空」和胶囊写在心情日记内部，导致切到心情日记时整块菜单比
 * 训练日记低一行（主人反馈「不统一」）。现在标题和胶囊提到外层，
 * 两个 Tab 从同一高度开始，只切换下面的内容。
 * ============================================================
 */
@Composable
fun DiaryScreen(
    onOpenEdit: (Long) -> Unit,
    onOpenWeight: () -> Unit = {},
    onOpenImage: () -> Unit = {},
    /** v3.2.4：悬浮栏第二颗换成食物库 */
    onOpenFoodLibrary: () -> Unit = {},
    /** V2 工单：点水滴只打开「记录饮水」弹层，不再直接 addWater(200)。 */
    onOpenWaterSheet: () -> Unit = {},
    /** 睡眠日记卡空态「去记录」直达睡眠页（卡已从进展页搬进心情日记） */
    onOpenSleep: () -> Unit = {},
    /** 点睡眠日记某条：带日期进睡眠页改那条；点饮食日记某条：进餐详情改那条。 */
    onOpenSleepDate: (java.time.LocalDate) -> Unit = {},
    onOpenMealDetail: (java.time.LocalDate, String, Long) -> Unit = { _, _, _ -> },
    /** 快捷列最下面一颗进 AI 管家，与首页/进展一致。 */
    onOpenAiChat: () -> Unit = {},
    /** 默认进训练日记（主人 2026-11-13 指定） */
    trainingTab: Boolean = true,
    onTrainingTabChange: (Boolean) -> Unit = {},
    onStartTraining: () -> Unit = {},
    onEditTraining: () -> Unit = {},
    /** 右下快捷列可选入口（记一笔全部记录，设置里逐颗开关） */
    onOpenVoice: () -> Unit = {},
    onOpenTextAi: () -> Unit = {},
    onOpenBarcode: () -> Unit = {},
    onOpenCheckin: () -> Unit = {},
    onOpenAerobic: () -> Unit = {},
    onOpenMood: () -> Unit = {},
    /** 与首页 / 训练页共用同一个实例，草稿状态不打架 */
    trainingVm: TrainingViewModel = viewModel(),
    /** 训练日记里的「饮食 30 天」用进展页的数据源，保证两边口径一致 */
    progressVm: ProgressViewModel = viewModel(),
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    /** 训练层滚动状态由 Root 持有（再点导航回顶部 / 切 Tab 保留位置）。 */
    trainingScrollState: ScrollState = rememberScrollState(),
    vm: DiaryViewModel = viewModel(),
    /** 日记隐私锁：Activity 作用域统一状态；不传则不启用（兼容旧调用）。 */
    privacyVm: DiaryPrivacyViewModel? = null
) {
    val diaries by vm.diaries.collectAsState()
    val activityByDate by vm.activityByDate.collectAsState()
    // 饮食/睡眠日记数据：复用 progressVm 既有数据流（与进展页运动日记共用日期状态）
    val sleepMonth by progressVm.sleepMonth.collectAsState()
    val diaryDate by progressVm.diaryDate.collectAsState()
    val diaryFoods by progressVm.diaryFoods.collectAsState()
    val foodMonth by vm.foodMonth.collectAsState()
    val foodMonthLogs by vm.foodMonthLogs.collectAsState()
    val recentFoodLogs by vm.recentFoodLogs.collectAsState()
    val scope = rememberCoroutineScope()
    var pendingDelete by remember { mutableStateOf<Diary?>(null) }
    var showClearAll by remember { mutableStateOf(false) }

    // 两个 Tab **共用同一个月份状态**：旧版训练页的月份在外层、心情页自己
    // remember 一份，翻过月再切回来日历会跳到另一月，看起来像换了一整个页面。
    var diaryMonth by remember { mutableStateOf(YearMonth.now()) }
    // 训练日记选中日期也放外层：AnimatedContent 切 Tab 会 dispose 内容层，
    // 放 TrainingDiaryContent 内部会在「训练 ↔ 心情」来回切换后重置为今天（日期切换工单）。
    var diarySelectedDate by remember {
        mutableStateOf<LocalDate>(com.qingji.app.domain.AppClock.today())
    }

    // ========== 日记 Tab 切换 · 唯一动画源（专项工单 2026-11-16）==========
    // · 全页只有一个 progress：胶囊位移、内容层位移全部从这一个值推导，
    //   以前「胶囊 200ms + 内容 250ms 各跑各的」导致胶囊和页面永远对不齐，
    //   现在物理上同源，不可能不同步。
    // · 200ms / FastOutSlowInEasing：落在工单要求的 180~220ms 区间。
    // v1.5.7 第三 Tab「饮食日历」：本地状态覆盖在训练/心情双层之上，
    // 双层原有防闪/防点不动逻辑不动；切回训练/心情时饮食层淡出。
    var foodTab by remember { mutableStateOf(false) }
    var foodVisited by remember { mutableStateOf(false) }
    // 饮食日历贴纸掉落重播：每次切进饮食 Tab +1，月历贴纸重新从上方掉进格子
    // （2026-12-26 竞品动画链路）；层常驻不 dispose，靠信号触发而非重组合。
    var foodDropReplay by remember { mutableIntStateOf(0) }
    LaunchedEffect(foodTab) { if (foodTab) foodDropReplay++ }
    val diarySelectedIndex = if (foodTab) 2 else if (trainingTab) 0 else 1
    val progress = animateFloatAsState(
        targetValue = diarySelectedIndex.toFloat(),
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "diaryTabProgress"
    )
    // 非激活层在下层时仍可能从选中层空隙命中点击，靠它吞掉防误触；
    // 停稳后它绝不能在顶层（见 diaryTrainingLayerOnTop），否则全屏吃点击
    val blockGestures = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            while (true) {
                val event = awaitPointerEvent()
                event.changes.forEach { it.consume() }
                if (!event.changes.any { it.pressed }) break
            }
        }
    }
    val dualProgress = progress.value.coerceIn(0f, 1f)
    val foodAlpha = (progress.value - 1f).coerceIn(0f, 1f)
    val trainingOnTop = diaryTrainingLayerOnTop(trainingTab, dualProgress)
    // 未打开过的层先不组合（2026-12-23 连点卡顿）：旧写法训练/心情两层
    // 每次进日记页都全量组合（两套月历+统计+列表），没看的那层白付一半
    // 组合与测量成本。首次切到哪层才组合哪层，之后常驻不 dispose，
    // 内部状态照常保留；切层动画与层级口径不变。
    var trainingVisited by remember { mutableStateOf(trainingTab) }
    var moodVisited by remember { mutableStateOf(!trainingTab) }
    LaunchedEffect(trainingTab) {
        if (trainingTab) trainingVisited = true else moodVisited = true
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        // ---------- 固定头部：标题 + 胶囊 ----------
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding)) {
            Spacer(Modifier.height(16.dp))
            Row(
                // 固定标题行高：训练页右上角加号与心情页「清空」高度一致，
                // 切 Tab 时标题/胶囊不上下跳。
                modifier = Modifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s("日记"),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                // 右上角加号 = 补记训练直达入口（2026-12-17 mulin）：
                // 「开始训练」已回到训练日记顶部整宽主按钮（与心情页
                // 「写一篇日记」同位置同高），加号不再弹下拉选，
                // 点一下直接进补记模式；心情页不显示此入口。
                if (!foodTab && trainingTab) {
                    IconButton(
                        onClick = {
                            trainingVm.startBackfill()
                            onStartTraining()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = s("补记训练"),
                            tint = QingJiGreen,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                // 清空只对心情日记有意义，放在标题右侧，不占额外一行
                if (!foodTab && !trainingTab && diaries.isNotEmpty()) {
                    Text(
                        text = s("清空"),
                        fontSize = 13.sp,
                        color = Color(0xFFD64545),
                        modifier = Modifier
                            .clip(RoundedCornerShape(Dimens.PillCorner))
                            .clickable { showClearAll = true }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            // 专项工单：胶囊和内容共用同一个 progress（上面那一个动画源），
            // 胶囊走到哪一帧、内容就走到哪一帧，节奏完全一致
            DiaryModeSwitch(
                selectedIndex = diarySelectedIndex,
                progress = progress.value,
                onChange = { index ->
                    when (index) {
                        2 -> { foodTab = true; foodVisited = true }
                        else -> {
                            foodTab = false
                            onTrainingTabChange(index == 0)
                        }
                    }
                }
            )
            Spacer(Modifier.height(12.dp))
        }

        // ---------- 内容区：两个 Tab 常驻，覆盖式轻微横移过渡（专项工单）----------
        // · 旧方案是 30% 容器宽度的大横移：切换中段屏幕一半是旧页一半是新页，
        //   被感知为「右侧残留内容」「横向错位」；且动画中途反方向点击时 zIndex
        //   瞬间翻转，顶层带着大偏移突然出现 → 「闪烁、短暂回退」。
        // · 新方案（覆盖式）：
        //   1) 选中层 zIndex 恒为顶层。旧版靠顶层不透明盖住下层，但自定义
        //      背景上线后页面底透明、卡片半透明（透明度还可调到 40%），
        //      下层会从卡片和卡间空隙透出来，两个 Tab 静止时也重叠残影
        //      （2026-12-20 真机截图）。交叉淡入淡出中段两层都半透明、
        //      总不透明度掉下去露出背景，看着闪（同日 mulin 点名）。
        //      现在切换中入层在下层保持不透明、出层在上层单向淡出，
        //      全程总覆盖不掉；停稳后选中层回顶层（非选中层 alpha=0
        //      若还压在上面挂着 blockGestures 会全屏吃点击，点不动），
        //      静止时非选中层 alpha=0，
        //      静止后同时清掉非选中层语义，
        //      读屏也不会读到另一 Tab。两层仍常驻不 dispose，
        //      内部状态（展开心情、详情弹窗、缓存）切回来不丢；
        //   2) 只滑入容器宽度的 4%（约 16dp）的轻微位移，滑到中段旧页最多露出
        //      2% 宽的窄条，肉眼几乎不可见；
        //   3) clipToBounds() 把滑动层裁在内容区边界内，任何东西都不会越界绘制；
        //   4) 快速连点 = 同一个 progress 反向走，出层始终在上淡出盖得住，
        //      无跳变、无回退、无白空白。
        // · 两个 Tab 的日历、主按钮、三栏统计用同一套组件 + 同一个 month，
        //   位置尺寸字号完全一致，切换时上半部分静止不动。
        // · 顶部标题、切换胶囊、悬浮快捷栏在这层之外，完全不参与动画。
        if (privacyVm != null) {
            DiaryPrivacyGate(vm = privacyVm, hiddenText = s("训练与心情日记已隐藏")) {
        Box(modifier = Modifier
            .weight(1f)
            .clipToBounds()
            ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (trainingOnTop) 1f else 0f)
                    .graphicsLayer {
                        val w = size.width
                        // 训练层：未选中时停在左侧 4% 处等待，选中时滑回原位
                        translationX = -dualProgress * w * 0.04f
                        // 半透明卡片盖不住下层：非选中层必须淡到 0，
                        // 否则静止时另一 Tab 从卡片里透出来重叠残影
                        alpha = (if (trainingTab) 1f else 1f - dualProgress) * (1f - foodAlpha)
                    }
                    .then(if (dualProgress >= 1f) Modifier.clearAndSetSemantics {} else Modifier)
                    .then(if (trainingTab && !foodTab) Modifier else blockGestures)
            ) {
                if (trainingVisited) TrainingDiaryContent(
                    vm = trainingVm,
                    onStartTraining = onStartTraining,
                    onEditSession = onEditTraining,
                    onBackfill = onStartTraining,
                    showStartActions = false,
                    month = diaryMonth,
                    onMonthChange = { diaryMonth = it },
                    scrollState = trainingScrollState,
                    selectedDate = diarySelectedDate,
                    onSelectedDateChange = { diarySelectedDate = it }
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (trainingOnTop) 0f else 1f)
                    .graphicsLayer {
                        val w = size.width
                        // 心情层：未选中时停在右侧 4% 处等待，选中时滑回原位
                        translationX = (1f - dualProgress) * w * 0.04f
                        alpha = (if (trainingTab) dualProgress else 1f) * (1f - foodAlpha)
                    }
                    .then(if (dualProgress <= 0f) Modifier.clearAndSetSemantics {} else Modifier)
                    .then(if (!trainingTab && !foodTab) Modifier else blockGestures)
            ) {
                if (moodVisited) MoodDiaryContent(
                    diaries = diaries,
                    onOpenEdit = onOpenEdit,
                    onRequestDelete = { pendingDelete = it },
                    month = diaryMonth,
                    onMonthChange = { diaryMonth = it },
                    activityByDate = activityByDate,
                    onQuickMood = { vm.quickMood(it) },
                    sleepRecords = sleepMonth,
                    foodDiaryDate = diaryDate,
                    foodLogs = diaryFoods,
                    onOpenSleep = onOpenSleep,
                    onOpenSleepDate = onOpenSleepDate,
                    onOpenMealDetail = onOpenMealDetail,
                    onOpenFoodLibrary = onOpenFoodLibrary,
                    onSelectFoodDate = { progressVm.selectDiaryDate(it) },
                    onShiftFoodDate = { progressVm.shiftDiaryDate(it) },
                    onFoodBackToToday = { progressVm.backToDiaryToday() },
                    scrollState = scrollState
                )
            }
            // v1.5.7 饮食日历层：选中/切换中覆盖双层之上（zIndex 1.5，快捷列 2
            // 仍在最上）；未选中停稳后必须沉到双层之下（zIndex -1）——上一版
            // 恒 1.5 且挂 blockGestures，alpha=0 仍全屏吃手势，训练/心情
            // 日记划不动点不动（2026-12-26 mulin 报）。沉底后只在双层空隙
            // 吞手势防误触到不可见的饮食层，清语义防读屏读到。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (foodTab || progress.value > 1f) 1.5f else -1f)
                    .background(ScreenBackground)
                    .graphicsLayer {
                        // 饮食层从右侧横滑入（与训练/心情 4% 横移同口径、略大一点），
                        // 不再纯淡入；出层反向滑回，方向与胶囊移动一致。
                        alpha = foodAlpha
                        translationX = (1f - foodAlpha) * size.width * 0.06f
                    }
                    .then(if (!foodTab && progress.value <= 1f) Modifier.clearAndSetSemantics {} else Modifier)
                    .then(if (foodTab) Modifier else blockGestures)
            ) {
                if (foodVisited) FoodCalendarContent(
                    month = foodMonth,
                    monthLogs = foodMonthLogs,
                    onMonthChange = { vm.setFoodMonth(it) },
                    onOpenMealDetail = onOpenMealDetail,
                    dropReplayKey = foodDropReplay,
                    gravityPile = {
                        FoodGravityPile(logs = recentFoodLogs, visible = foodTab)
                    }
                )
            }
            // 右下角悬浮快捷按钮：两个 Tab 都显示，位置和其它页完全一致
            QuickActionColumn(
                onWater = onOpenWaterSheet,
                onWeight = onOpenWeight,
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
                scrolling = if (trainingTab) trainingScrollState.isScrollInProgress
                    else scrollState.isScrollInProgress,
                scrollOffsetPx = {
                    if (trainingTab) trainingScrollState.value else scrollState.value
                },
                // 悬浮小窗必须压在 Tab 层（zIndex 0/1/1.5）之上
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
            )
        }
            }
        } else {
        Box(modifier = Modifier
            .weight(1f)
            .clipToBounds()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (trainingOnTop) 1f else 0f)
                    .graphicsLayer {
                        val w = size.width
                        // 训练层：未选中时停在左侧 4% 处等待，选中时滑回原位
                        translationX = -dualProgress * w * 0.04f
                        // 半透明卡片盖不住下层：非选中层必须淡到 0，
                        // 否则静止时另一 Tab 从卡片里透出来重叠残影
                        alpha = (if (trainingTab) 1f else 1f - dualProgress) * (1f - foodAlpha)
                    }
                    .then(if (dualProgress >= 1f) Modifier.clearAndSetSemantics {} else Modifier)
                    .then(if (trainingTab && !foodTab) Modifier else blockGestures)
            ) {
                if (trainingVisited) TrainingDiaryContent(
                    vm = trainingVm,
                    onStartTraining = onStartTraining,
                    onEditSession = onEditTraining,
                    onBackfill = onStartTraining,
                    showStartActions = false,
                    month = diaryMonth,
                    onMonthChange = { diaryMonth = it },
                    scrollState = trainingScrollState,
                    selectedDate = diarySelectedDate,
                    onSelectedDateChange = { diarySelectedDate = it }
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (trainingOnTop) 0f else 1f)
                    .graphicsLayer {
                        val w = size.width
                        // 心情层：未选中时停在右侧 4% 处等待，选中时滑回原位
                        translationX = (1f - dualProgress) * w * 0.04f
                        alpha = (if (trainingTab) dualProgress else 1f) * (1f - foodAlpha)
                    }
                    .then(if (dualProgress <= 0f) Modifier.clearAndSetSemantics {} else Modifier)
                    .then(if (!trainingTab && !foodTab) Modifier else blockGestures)
            ) {
                if (moodVisited) MoodDiaryContent(
                    diaries = diaries,
                    onOpenEdit = onOpenEdit,
                    onRequestDelete = { pendingDelete = it },
                    month = diaryMonth,
                    onMonthChange = { diaryMonth = it },
                    activityByDate = activityByDate,
                    onQuickMood = { vm.quickMood(it) },
                    sleepRecords = sleepMonth,
                    foodDiaryDate = diaryDate,
                    foodLogs = diaryFoods,
                    onOpenSleep = onOpenSleep,
                    onOpenSleepDate = onOpenSleepDate,
                    onOpenMealDetail = onOpenMealDetail,
                    onOpenFoodLibrary = onOpenFoodLibrary,
                    onSelectFoodDate = { progressVm.selectDiaryDate(it) },
                    onShiftFoodDate = { progressVm.shiftDiaryDate(it) },
                    onFoodBackToToday = { progressVm.backToDiaryToday() },
                    scrollState = scrollState
                )
            }
            // v1.5.7 饮食日历层：选中/切换中覆盖双层之上（zIndex 1.5，快捷列 2
            // 仍在最上）；未选中停稳后必须沉到双层之下（zIndex -1）——上一版
            // 恒 1.5 且挂 blockGestures，alpha=0 仍全屏吃手势，训练/心情
            // 日记划不动点不动（2026-12-26 mulin 报）。沉底后只在双层空隙
            // 吞手势防误触到不可见的饮食层，清语义防读屏读到。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (foodTab || progress.value > 1f) 1.5f else -1f)
                    .background(ScreenBackground)
                    .graphicsLayer {
                        // 饮食层从右侧横滑入（与训练/心情 4% 横移同口径、略大一点），
                        // 不再纯淡入；出层反向滑回，方向与胶囊移动一致。
                        alpha = foodAlpha
                        translationX = (1f - foodAlpha) * size.width * 0.06f
                    }
                    .then(if (!foodTab && progress.value <= 1f) Modifier.clearAndSetSemantics {} else Modifier)
                    .then(if (foodTab) Modifier else blockGestures)
            ) {
                if (foodVisited) FoodCalendarContent(
                    month = foodMonth,
                    monthLogs = foodMonthLogs,
                    onMonthChange = { vm.setFoodMonth(it) },
                    onOpenMealDetail = onOpenMealDetail,
                    dropReplayKey = foodDropReplay,
                    gravityPile = {
                        FoodGravityPile(logs = recentFoodLogs, visible = foodTab)
                    }
                )
            }
            // 右下角悬浮快捷按钮：两个 Tab 都显示，位置和其它页完全一致
            QuickActionColumn(
                onWater = onOpenWaterSheet,
                onWeight = onOpenWeight,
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
                scrolling = if (trainingTab) trainingScrollState.isScrollInProgress
                    else scrollState.isScrollInProgress,
                scrollOffsetPx = {
                    if (trainingTab) trainingScrollState.value else scrollState.value
                },
                // 悬浮小窗必须压在 Tab 层（zIndex 0/1/1.5）之上
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
            )
        }
        }
    }

    // ---------- 清空全部确认 ----------
    if (showClearAll) {
        AppDialog(
            title = s("清空全部日记？"),
            confirmText = s("全部删除"),
            onConfirm = {
                scope.launch { vm.clearAllDiaries() }
                showClearAll = false
            },
            dismissText = s("取消"),
            danger = true,
            onDismiss = { showClearAll = false }
        ) {
            Text(s("会把所有心情日记都删掉，删了就找不回来了。建议先导出备份。"),
                fontSize = 14.sp, color = TextPrimary)
        }
    }

    // ---------- 删除单篇确认 ----------
    pendingDelete?.let { target ->
        AppDialog(
            title = s("删掉这篇日记？"),
            confirmText = s("删除"),
            onConfirm = {
                scope.launch { vm.delete(target.id) }
                pendingDelete = null
            },
            dismissText = s("取消"),
            danger = true,
            onDismiss = { pendingDelete = null }
        ) {
            Text(s("删了就找不回来了，确认一下。"), fontSize = 14.sp, color = TextPrimary)
        }
    }
}

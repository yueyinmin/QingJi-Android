package com.qingji.app.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import com.qingji.app.ui.viewmodel.OnboardingViewModel
import com.qingji.app.ui.viewmodel.HomeViewModel
import com.qingji.app.ui.viewmodel.ProgressViewModel
import com.qingji.app.ui.viewmodel.DiaryViewModel
import com.qingji.app.ui.viewmodel.MineViewModel
import com.qingji.app.ui.screen.BackupScreen
import com.qingji.app.ui.screen.AiChatScreen
import com.qingji.app.ui.screen.AiConfigScreen
import com.qingji.app.ui.screen.DiaryEditScreen
import com.qingji.app.ui.screen.DiaryScreen
import com.qingji.app.ui.screen.ExerciseConfirmScreen
import com.qingji.app.ui.screen.ExercisePickerScreen
import com.qingji.app.ui.screen.StrengthQuickRecordScreen
import com.qingji.app.ui.screen.FastingScreen
import com.qingji.app.ui.screen.FoodLibraryScreen
import com.qingji.app.ui.screen.CustomFoodEditScreen
import com.qingji.app.ui.screen.UserBrandManageScreen
import com.qingji.app.ui.screen.FoodLibrarySearchScreen
import com.qingji.app.ui.screen.WidgetSettingsScreen
import com.qingji.app.ui.screen.health.DeviceBindingScreen
import com.qingji.app.ui.screen.health.HealthDataCenterScreen
import com.qingji.app.ui.screen.FoodPreferenceScreen
import com.qingji.app.ui.screen.OnboardingScreen
import com.qingji.app.ui.screen.HomeScreen
import com.qingji.app.ui.screen.MealDetailScreen
import com.qingji.app.ui.screen.MineScreen
import com.qingji.app.ui.screen.ProfileScreen
import com.qingji.app.ui.screen.GoalCalorieScreen
import com.qingji.app.ui.screen.ProgressScreen
import com.qingji.app.ui.screen.SettingsScreen
import com.qingji.app.ui.screen.record.AddRecordSheet
import com.qingji.app.ui.screen.record.ExerciseChoiceSheet
import com.qingji.app.ui.screen.record.BarcodeScreen
import com.qingji.app.ui.screen.record.ImageRecordScreen
import com.qingji.app.ui.screen.record.RecognitionTaskScreen
import com.qingji.app.ui.screen.record.SearchFoodScreen
import com.qingji.app.ui.screen.record.TextAiScreen
import com.qingji.app.ui.screen.record.VoiceRecordScreen
import com.qingji.app.ui.screen.record.WeightScreen
import com.qingji.app.ui.screen.training.TrainingActiveScreen
import com.qingji.app.ui.screen.training.TrainingHistoryScreen
import com.qingji.app.ui.screen.training.ExerciseLibraryScreen
import com.qingji.app.ui.screen.training.ExerciseDetailScreen
import com.qingji.app.ui.screen.training.TrainingPlanScreen
import com.qingji.app.ui.screen.training.PersonalBestScreen
import com.qingji.app.ui.viewmodel.TrainingPlanViewModel
import com.qingji.app.ui.viewmodel.TrainingViewModel
import com.qingji.app.ui.viewmodel.SelfDisciplineViewModel
import com.qingji.app.ui.screen.selfdiscipline.SelfDisciplineDashboardScreen
import com.qingji.app.ui.screen.selfdiscipline.SelfDisciplineGoalsScreen
import com.qingji.app.ui.screen.selfdiscipline.SelfDisciplineGoalEditScreen
import com.qingji.app.ui.screen.selfdiscipline.SelfDisciplineCheckinScreen
import com.qingji.app.ui.screen.selfdiscipline.SelfDisciplineRegretScreen
import com.qingji.app.ui.screen.selfdiscipline.SelfDisciplineHistoryScreen
import com.qingji.app.ui.screen.selfdiscipline.SelfDisciplineSettingsScreen
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground

/**
 * ============================================================
 * App 的骨架：底部导航 + 页面容器 + 记录弹层
 * ------------------------------------------------------------
 * M1 的变化：
 * 1. 中间「+」不再是 Toast，改成真正的底部弹层，能跳到三个记录页。
 * 2. 加了 5 个全屏子页面（搜索 / 文字 AI / 体重 / AI 配置 / 个人资料）。
 * 3. 全屏子页面统一隐藏底部导航栏，返回键和左上角箭头都能回退。
 * ============================================================
 */
/**
 * 一级 Tab 转场总长：横滑入层 180ms（2026-12-26 方向感知 shared-axis；
 * 同日 mulin 录屏点击卡顿没满足要求再缩短：旧 260ms 入层与 220ms
 * 出层半透明反向横滑重叠约 220ms 就是双影，连点锁 260ms 排队
 * 像点不动。现在入 180/淡 120、出 140/淡 90 出层先淡完，
 * 连点锁同步 180ms）；关页面切换动画时降级 fade-through
 * （出 50 + 延迟 40 淡入 120）。锁与横滑总长同长防三页叠影。
 */
internal const val TAB_TRANSITION_MS = 180L
internal const val TAB_SLIDE_MS = 180
internal const val TAB_EXIT_MS = 50
internal const val TAB_ENTER_DELAY_MS = 40
internal const val TAB_ENTER_MS = 120

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun QingJiAppRoot(
    /** 桌面小组件要求直达的页面路由，null 表示正常从首页打开。 */
    startTarget: String? = null,
    /** 每次点小组件都会 +1，用来强制触发一次跳转（同一按钮连点两次也能跳）。 */
    startTargetRequestId: Long = 0L,
    /** 目标用完后立刻回告 MainActivity 清空，避免残留目标被反复消费。 */
    onTargetConsumed: () -> Unit = {},
    /** 日记隐私锁：Activity 作用域状态，Root 只负责导航跃迁触发锁定。 */
    diaryPrivacyVm: com.qingji.app.ui.viewmodel.DiaryPrivacyViewModel? = null
) {
    val navController = rememberNavController()

    // tabfix：Tab 切换会销毁旧页面的 Composable（popUpTo 明确不带 saveState，
    // 见下方 v3.2.3 的注释），页面内部的 rememberScrollState 会跟着重建、回到顶部。
    // 把四个 Tab 的滚动状态提到这里 —— Root 永远不会被导航销毁，
    // 切回来时 ScrollState 对象还在，滚动位置自然保留。
    val tabScrollStates = remember {
        QingJiTab.values().associateWith { ScrollState(0) }
    }
    // 日记页有训练 / 心情两层独立滚动：心情层用上面的 Diary 状态，
    // 训练层单独一份也提在这里，再点当前「日记」导航时才能滚回顶部，
    // 切走再回来位置也保留（与其它 Tab 同一口径）。
    val diaryTrainingScrollState = remember { ScrollState(0) }

    // tabfix：状态栏高度在 Scaffold 外面读，这里的 insets 还没被 Scaffold 消耗。
    // 顶部纯色遮罩盖状态栏高度用（页面不画渐变）。
    val statusBarTopDp = with(LocalDensity.current) {
        WindowInsets.statusBars.getTop(this).toDp()
    }

    // 是否展开「记一笔」底部弹层
    var showAddSheet by remember { mutableStateOf(false) }

    // 记一笔 → 运动 → 二级选择弹层
    // QJ-SPORTS-ENTRY-FINAL-01：首页「近七天运动消耗」的「+ 记一次」与「记一笔」共用同一入口。
    var showExerciseChoiceSheet by remember { mutableStateOf(false) }
    val openExerciseChoiceSheet: () -> Unit = { showExerciseChoiceSheet = true }

    // V2 工单：四个一级页面 + 「＋」面板共用的喝水入口。
    // 这里只控制弹层显隐，绝不在这里写库 —— 写库只发生在弹层点「确认记录」之后。
    var showWaterSheet by remember { mutableStateOf(false) }
    var showMoodSheet by remember { mutableStateOf(false) }
    val openWaterSheet: () -> Unit = { showWaterSheet = true }

    // 小组件点进来 → 直接跳到目标页。
    // v3.2.3：不管最后有没有真的跳，都要把目标「消费掉」并回告 MainActivity 清空。
    // 以前 target=="home" 或空值时直接 return，目标就永远留在 Activity 里；
    // 之后只要 Root 因换主题、转屏、设置变化重新组合，这段就会再跑一次，
    // 用户看到的就是「点首页，最后却停在别的页」。
    LaunchedEffect(startTarget, startTargetRequestId) {
        val target = startTarget ?: return@LaunchedEffect
        // V3.0：水杯点击特判——先回首页 Tab，再打开全局「记录饮水」弹窗。
        // 必须在下面的 navController.navigate 之前拦截，否则 "water" 会被当成不存在的路由。
        if (target == com.qingji.app.widget.WidgetRefresher.TARGET_WATER) {
            if (navController.currentDestination?.route != QingJiTab.Home.route) {
                runCatching {
                    navController.navigate(QingJiTab.Home.route) {
                        popUpTo(QingJiTab.Home.route) { saveState = false }
                        launchSingleTop = true
                    }
                }
            }
            showWaterSheet = true
            onTargetConsumed()
            return@LaunchedEffect
        }
        if (target != QingJiTab.Home.route && target.isNotBlank()) {
            // 断食常驻通知专项（2026-11-11）：冷启动带 target（通知 / 小组件）时，
            // NavHost 的 graph 可能还没挂上，直接 navigate 会抛
            // IllegalArgumentException: Navigation graph has not been set → 整个 App 崩掉。
            // 以前小组件多数在 App 已运行时才点，所以没暴露。
            // 现在等 currentDestination 出现再跳，最多等 15 秒；超时就放弃跳转（宁可停首页，也不崩）。
            var waited = 0L
            while (navController.currentDestination == null && waited < 15_000L) {
                kotlinx.coroutines.delay(16L)
                waited += 16L
            }
            runCatching {
                navController.navigate(target) { launchSingleTop = true }
            }
        }
        // 放在最后调用：它把 startTarget 变成 null，会让本 LaunchedEffect
        // 重启一次；重启后 target 已是 null，第一行就直接返回，不会重复跳。
        onTargetConsumed()
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: QingJiTab.Home.route
    val showBottomBar = currentRoute !in QingJiRoutes.fullScreenRoutes

    // 日记隐私锁 V1：基于真实导航 route 的「进入/离开日记区域」跃迁判断。
    // 日记区域 = 所有会挂 DiaryPrivacyGate 的页面：
    //   · 日记 Tab + 日记编辑页（编辑同份私密内容，属内部操作，不重锁）
    //   · 进展 Tab（三张日记卡：睡眠/运动/饮食各自带 Gate）
    //   · 睡眠独立页（SleepScreen 带 Gate）
    // 漏掉 Progress/Sleep 会导致：页面显示 Gate，但 _inDiaryArea=false，
    // 用户认证成功后 onAuthenticated 因「不在日记区」拒绝解锁 → 一直锁着。
    // 绝不用 onDispose / 底栏点击判断（会漏系统返回、滑动、通知跳转）。
    if (diaryPrivacyVm != null) {
        val diaryArea = QingJiRoutes.privacyAreaRoutes
        var wasInDiary by remember { mutableStateOf(false) }
        LaunchedEffect(currentRoute) {
            val inside = currentRoute in diaryArea
            if (inside != wasInDiary) {
                if (inside) diaryPrivacyVm.enterDiaryArea()
                else diaryPrivacyVm.leaveDiaryArea() // 离开立即锁定，内部弹窗/分类切换不触发
                wasInDiary = inside
            }
        }
    }

    // 底部导航要不要显示某个 Tab、首页要不要显示某些卡片，都从这里读。
    // TASK-05：不再自己订阅 SettingsStore，改用 MainActivity 发下来的同一份设置。
    val context = LocalContext.current
    val settings = com.qingji.app.ui.LocalAppSettings.current
    val scope = rememberCoroutineScope()
    val appRepo = remember { com.qingji.app.data.repository.QingJiRepository.getInstance(context) }

    // 离线抠图模型首次下载引导（工单 C）：ML Kit 不可用且模型未下时
    // 贴纸降级方图后弹出；确认下载成功自动重抠触发的那张图。
    val offlinePrompt by com.qingji.app.data.sticker.OfflineCutoutPrompt
        .state.collectAsState()
    var offlineDownloading by remember { mutableStateOf(false) }
    var offlineProgress by remember { mutableIntStateOf(0) }
    offlinePrompt?.let { prompt ->
        com.qingji.app.ui.components.AppDialog(
            title = com.qingji.app.ui.i18n.s("下载离线抠图模型"),
            confirmText = com.qingji.app.ui.i18n.s("下载并抠图"),
            dismissText = com.qingji.app.ui.i18n.s("暂不"),
            confirmEnabled = !offlineDownloading,
            onConfirm = {
                if (!offlineDownloading) {
                    offlineDownloading = true
                    offlineProgress = 0
                    scope.launch {
                        val result = com.qingji.app.data.sticker.U2NetpModel
                            .download(context) { offlineProgress = it }
                        offlineDownloading = false
                        com.qingji.app.data.sticker.OfflineCutoutPrompt.consume()
                        if (result.isSuccess) {
                            android.widget.Toast.makeText(
                                context,
                                com.qingji.app.ui.i18n.sNow("下载完成，正在重新抠图"),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            appRepo.recutStickerAfterModelDownload(prompt.logId)
                        } else {
                            android.widget.Toast.makeText(
                                context,
                                com.qingji.app.ui.i18n.sNow(
                                    "离线模型下载失败，已保留原图贴纸。检查网络后去设置重试下载"
                                ),
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            },
            onDismiss = {
                if (!offlineDownloading) {
                    com.qingji.app.data.sticker.OfflineCutoutPrompt.dismiss(context)
                }
            }
        ) {
            androidx.compose.material3.Text(
                text = if (offlineDownloading) {
                    com.qingji.app.ui.i18n.s("正在下载") + " $offlineProgress%"
                } else {
                    com.qingji.app.ui.i18n.s(
                        "当前无法使用谷歌抠图服务。下载约 2.4MB 的本地模型后即可离线完整抠图，仅需下载一次，图片不上传，可随时在设置里删除。"
                    )
                }
            )
        }
    }

    // ============================================================
    // 一级页面左右滑动切换（UI-NAV-006）
    // ------------------------------------------------------------
    // 关键设计：
    // 1) 只有一个切换入口 goToTab()，底部点击和滑动都走它，动画方向一致；
    // 2) 手势挂在整个页面容器上，但不消费事件 —— 子组件（LazyRow、图表、
    //    月历）先拿到事件并消费，我们检测到 isConsumed 就放弃，天然不打架；
    // 3) 只在四个一级 Tab 上启用；详情页 tabIndex = -1，直接不响应；
    // 4) 左右各留 24dp 给系统返回手势，避免抢系统滑动；
    // 5) 垂直位移一旦超过 touchSlop 就判定为滚动，整次手势不再考虑切换。
    // ============================================================
    val tabList = QingJiTab.values()
    val tabIndex = tabList.indexOfFirst { it.route == currentRoute }
    var navDirection by remember { mutableIntStateOf(0) }   // 1=去右边, -1=去左边, 0=淡入
    var tabSwitching by remember { mutableStateOf(false) }
    // 转场中连点的最后一击排队（2026-12-23 mulin 录屏卡顿）：旧锁 200ms 就
    // 解锁、转场总长却 300ms，连点在入层还没淡完时再 navigate，三页同时在
    // 组合树里半透明叠影、整页重绘，越点越卡；直接吞掉点击又像没反应。
    // 现在锁与转场同长，转场中的点击只记最后一击，转场结束立刻执行，
    // 中间页不逐个播转场。
    var pendingTab by remember { mutableStateOf<QingJiTab?>(null) }
    // 注意：这里故意不看 settings.swipeNavigate。
    // 只要在一级页，就始终拦截「横向拖拽」——否则拖到卡片上会被当成点击，
    // 顺手把用餐详情之类的页面打开（实测踩到）。开关只决定「拦下来之后切不切」。
    val swipeEnabled = !showAddSheet && tabIndex >= 0 && !tabSwitching

    fun goToTab(tab: QingJiTab, direction: Int) {
        if (tabSwitching) {
            pendingTab = tab
            return
        }
        // 日记页每次切入都从顶部开始（2026-12-17 mulin 录屏）：训练/心情两层
        // 滚动状态在 Root 常驻保留，切走再回来仍停在上次深滚位置，月历和
        // 「开始训练」被固定标题/胶囊遮住，视口顶部只剩被裁一半的卡片，
        // 看着像有东西盖住内容、整页往下滑。切入瞬间把两层都归零，第一帧
        // 就是顶部；同一次停留内训练↔心情互切、进子页返回都不走这里，
        // 位置照常保留。其它 Tab 维持原有保留位置口径，不动。
        if (tab == QingJiTab.Diary && currentRoute != QingJiTab.Diary.route) {
            scope.launch {
                diaryTrainingScrollState.scrollTo(0)
                tabScrollStates.getValue(QingJiTab.Diary).scrollTo(0)
            }
        }
        navDirection = direction
        tabSwitching = true
        navController.navigate(tab.route) {
            popUpTo(QingJiTab.Home.route) { saveState = false }
            launchSingleTop = true
        }
        scope.launch {
            // 锁与 Tab 横滑转场同长（180ms；降级淡变 160ms 亦在锁内）：
            // 转场没播完不接受下一次 navigate，防三页同屏叠影整页重绘。
            kotlinx.coroutines.delay(TAB_TRANSITION_MS)
            tabSwitching = false
            // V2：方向用完就归零。否则下一次系统返回 / 二级页进出时，
            // 还会拿着上一次的方向算转场，出现「方向不对」的残留问题。
            navDirection = 0
            // 转场中连点的最后一击：和当前页不同才执行，方向按索引重算。
            val next = pendingTab
            pendingTab = null
            val nowRoute = navController.currentDestination?.route
            if (next != null && next.route != nowRoute) {
                val from = tabList.indexOfFirst { it.route == nowRoute }
                val to = tabList.indexOfFirst { it.route == next.route }
                goToTab(next, if (from >= 0 && to >= 0 && to != from) (if (to > from) 1 else -1) else 0)
            }
        }
    }

    val edgeGuardPx = with(LocalDensity.current) { 24.dp.toPx() }
    val triggerPx = with(LocalDensity.current) { 72.dp.toPx() }
    val flickPx = with(LocalDensity.current) { 28.dp.toPx() }

    // ============================================================
    // 首次启动引导（v1.5：10 步精简成 5 步）
    // ------------------------------------------------------------
    // 以前这里是三个独立协程（存档案 / 存偏好 / 写完成标记）各跑各的，
    // 「完成标记」经常最先落库，界面先切到首页、档案却还没写完。
    // 现在只调 viewModel 里一条按顺序执行的流程，
    // 档案和设置都成功才会写 ONBOARDING_DONE，settings 流再自动把界面切走。
    // ============================================================
    if (!settings.onboardingDone) {
        val onboardingVm: OnboardingViewModel = viewModel()
        val saving by onboardingVm.saving.collectAsState()
        val onboardingError by onboardingVm.error.collectAsState()
        OnboardingScreen(
            saving = saving,
            saveError = onboardingError,
            onSubmit = { answers -> onboardingVm.submit(answers) }
        )
        return
    }

    // tabfix：四个 Tab 的 ViewModel 提到 Root（= Activity 作用域）创建。
    // 原来页面里 viewModel() 的默认作用域是 NavBackStackEntry，切 Tab 时
    // popUpTo 会销毁它，回来时新 VM 的 stateIn 先发 initial 空值，
    // 进展页第一帧就变成「-- kg / 待记录 / 还没有体重记录」，
    // 数据到了再跳回真实卡片 —— 录屏里那一下「内容闪跳」就是它。
    // 这里创建后传给页面，StateFlow 保留最后一次的值，切回来第一帧就是真数据。
    // VM 全是 WhileSubscribed(5_000) 且没有 init 副作用，常驻是安全的。
    val homeVm: HomeViewModel = viewModel()
    // 开始识别先在识别页等待（2026-12-26 mulin 定）：提交后直接进识别任务页
    // 等待形态停留，不直接退出回首页；想退出时点「先离开」/返回回首页，
    // 任务后台继续、完成通知、首页占位行待确认。记录页从栈里清掉，
    // 等待页返回直达首页不回记录页。图片/文字/语音同一口径。
    val onRecognitionSubmitted: (java.time.LocalDate, String) -> Unit = { date, taskId ->
        homeVm.selectDate(date)
        navController.navigate(QingJiRoutes.recognitionTask(taskId)) {
            popUpTo(QingJiTab.Home.route) { inclusive = false }
            launchSingleTop = true
        }
    }
    // 餐详情统一入口：连点防叠。五处来源面（首页/日历/日级/小票）
    // 共用这一道闸：已在详情或 morph 转场未落位（450ms 内）重复
    // 点击直接吞掉，launchSingleTop 再兜一层，返回栈不叠两份详情。
    var lastMealDetailOpenAtMs by remember { mutableStateOf(0L) }
    val openMealDetail: (java.time.LocalDate, String, Long, String) -> Unit =
        { date, meal, logId, source ->
            val now = System.currentTimeMillis()
            if (com.qingji.app.ui.theme.canOpenMealDetail(
                    alreadyOnMealDetail =
                        navController.currentDestination?.route == QingJiRoutes.MealDetail,
                    lastOpenAtMs = lastMealDetailOpenAtMs,
                    nowMs = now
                )
            ) {
                lastMealDetailOpenAtMs = now
                navController.navigate(
                    QingJiRoutes.mealDetail(date, meal, logId, source = source)
                ) { launchSingleTop = true }
            }
        }
    // v8：本周小结数据在 HomeViewModel，进展页要展示，Root 收好传下去
    val weeklySummary by homeVm.weeklySummary.collectAsState()
    // V2：Root 级喝水弹层要显示「已喝 / 目标」，读的是首页同一份 state，不另查数据库
    val homeUiState by homeVm.uiState.collectAsState()
    val progressVm: ProgressViewModel = viewModel()
    val diaryVm: DiaryViewModel = viewModel()
    val mineVm: MineViewModel = viewModel()

    // 成就达成庆祝：Root 全局监听（成就可能在首页记一笔、记体重、写日记时解锁，
    // 不能只挂在「我的」页）。已庆祝 id 存 DataStore，同一枚只弹一次；
    // 首次判定只种子不弹，老用户升级不会被历史成就连环弹窗。
    // 已庆祝串必须等 DataStore 真值读到再判定——settings 快照初值是默认空设置，
    // 拿它判定会把「还没读到」误当「还没种子」，吞掉待庆祝的成就。
    val achievements by mineVm.achievements.collectAsState()
    var celebrationQueue by remember {
        mutableStateOf<List<com.qingji.app.domain.Achievement>>(emptyList())
    }
    var celebratedRaw by remember { mutableStateOf<String?>(null) }
    var celebratedLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        celebratedRaw = com.qingji.app.data.prefs.SettingsStore.observe(context)
            .first().achievementCelebratedIds
        celebratedLoaded = true
    }
    LaunchedEffect(achievements, celebratedLoaded) {
        if (!celebratedLoaded || achievements.isEmpty()) return@LaunchedEffect
        val plan = com.qingji.app.domain.Achievements.celebrationPlan(achievements, celebratedRaw)
        if (plan.celebratedRaw != celebratedRaw) {
            celebratedRaw = plan.celebratedRaw
            scope.launch {
                com.qingji.app.data.prefs.SettingsStore.set(
                    context,
                    com.qingji.app.data.prefs.SettingsKeys.ACHIEVEMENT_CELEBRATED_IDS,
                    plan.celebratedRaw
                )
            }
        }
        if (plan.toCelebrate.isNotEmpty()) {
            celebrationQueue = (celebrationQueue + plan.toCelebrate).distinctBy { it.id }
        }
    }

    // 训练中心的草稿状态必须在 Root（Activity）作用域共享：
    // 首页卡、日记页、进行中训练页、训练日记页读的是同一个 ViewModel，
    // 否则切一次页面就换一个实例，「进行中」状态会对不上。
    val trainingVm: TrainingViewModel = viewModel()
    /** P1：计划 / 动作库 / 个人最佳也挂在 Activity 作用域，首页和设置页读同一份。 */
    val planVm: TrainingPlanViewModel = viewModel()
    /** 自律管理：模块内所有页面共用一份（和训练中心一致，挂 Activity 作用域）。 */
    val selfDisciplineVm: SelfDisciplineViewModel = viewModel()
    /** 日记页默认进「训练日记」（主人 2026-11-13 指定）；状态放 Root，切 Tab 回来不丢。 */
    var diaryTrainingTab by remember { mutableStateOf(true) }
    /** 日记编辑保存的落库日期：回心情日记切到该日，消费后清空。 */
    var diaryFocusDate by remember { mutableStateOf<java.time.LocalDate?>(null) }

    // 每日打卡入口（记一笔与右下快捷列共用同一逻辑）：有目标进目标列表
    // （每条带「去打卡」），没目标先进自律管理首页建目标。
    val openCheckin: () -> Unit = {
        val hasGoal = selfDisciplineVm.primaryGoal.value?.id != null
        navController.navigate(
            if (hasGoal) QingJiRoutes.SelfDisciplineGoals else QingJiRoutes.SelfDiscipline
        )
    }
    // 记录心情入口（记一笔与右下快捷列共用 Root 的心情弹层）。
    val openMood: () -> Unit = { showMoodSheet = true }

    // tabfix（首页→进展抖动的真正根因）：这里原来按路由切 contentWindowInsets
    // —— 首页给全 0，其他页给默认 systemBars。currentRoute 在 navigate() 那一帧
    // 就变了，可 NavHost 的转场动画才刚开始，于是：
    //   1) 内容区 top padding 从 0 瞬间变成状态栏高度，新旧两页同时被重新测量下移；
    //   2) 还没淡出的首页自己也带 statusBarsPadding，退出帧变成双重内边距；
    //   3) 内容区高度一变，slideInVertically 的 height/28 目标位移也跟着变。
    // 现在所有路由统一用 Scaffold 默认值，innerPadding 切换前后恒定；
    // 页面不画顶部渐变，状态栏后只露页面底色/自定义背景。
    // barfx v4：底栏选中回调提到 Scaffold 外——经典款（bottomBar 槽）和
    // 悬浮款（内容上层 Overlay）共用同一个入口，切换皮肤时行为完全一致。
    val onBarTabSelected: (QingJiTab) -> Unit = { tab ->
        // 再点当前导航 = 平滑回页面顶部（经典款与悬浮款共用此入口）。
        // 日记页滚当前可见层（训练 / 心情），另一层位置保留不动。
        // 点击和左右滑动统一走 goToTab，动画方向按索引判断。
        if (tab.route == currentRoute) {
            val target = if (tab == QingJiTab.Diary && diaryTrainingTab) {
                diaryTrainingScrollState
            } else {
                tabScrollStates.getValue(tab)
            }
            if (target.value > 0) {
                scope.launch { target.animateScrollTo(0) }
            }
        } else {
            val from = tabList.indexOfFirst { it.route == currentRoute }
            val to = tabList.indexOfFirst { it.route == tab.route }
            goToTab(tab, if (from >= 0 && to >= 0 && to != from) (if (to > from) 1 else -1) else 0)
        }
    }

    // QJ-DESIGN-SYSTEM-V1：背景层与内容层分离。
    // 外层 Box 铺满含状态栏/手势区，保证系统栏背后始终有主题背景色；
    // Scaffold 透明，让自定义背景能连续画到屏幕最上方，不出现横向断层。
    Box(modifier = Modifier.fillMaxSize().background(ScreenBackground)) {
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            // barfix：经典款进出二级页时底栏平滑收放（尺寸动画带动 innerPadding 逐帧变化，
            // 内容区跟手长回来；底边锚定，视觉上是「底栏沉下去、新页面同时补位」）。
            // 悬浮款不在这里——见 Scaffold 后面的 Overlay，它要盖在内容上，不能占布局槽。
            bottomBar = {
                AnimatedVisibility(
                    visible = showBottomBar && !settings.floatingBottomBar,
                    enter = expandVertically(
                        expandFrom = Alignment.Bottom,
                        animationSpec = tween(com.qingji.app.ui.theme.Motion.Normal, easing = FastOutSlowInEasing)
                    ) + fadeIn(tween(com.qingji.app.ui.theme.Motion.Fast)),
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Bottom,
                        animationSpec = tween(com.qingji.app.ui.theme.Motion.Normal, easing = FastOutSlowInEasing)
                    ) + fadeOut(tween(com.qingji.app.ui.theme.Motion.Fast))
                ) {
                    QingJiBottomBar(
                        currentRoute = currentRoute,
                        onTabSelected = onBarTabSelected,
                        onAddClick = { showAddSheet = true },
                        settings = settings
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // Tab 横滑入/出层带 72/40dp 位移，容器不裁剪时
                    // 出层卡片阴影与贴纸溢出会在屏幕边缘留残影；
                    // 裁到内容区边界内，二级页横滑同理受益。
                    .clipToBounds()
                    .padding(
                        start = innerPadding.calculateStartPadding(LocalLayoutDirection.current),
                        top = innerPadding.calculateTopPadding(),
                        end = innerPadding.calculateEndPadding(LocalLayoutDirection.current),
                        // 悬浮款：内容一直铺到手势条上沿，Dock 盖在内容上层，两侧能看见列表；
                        // 经典款：照旧让出整个 bottomBar 的高度。
                        bottom = if (settings.floatingBottomBar)
                            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        else
                            innerPadding.calculateBottomPadding()
                    )
                    // 一级页面左右滑动切换（UI-NAV-006）
                    // 用系统 detectHorizontalDragGestures：
                    // · 它只在横向超过 touchSlop 后才启动，纵向滚动完全不触发；
                    // · 启动后会 consume，子组件的 clickable 收到 consumed 就取消点击，
                    //   所以「在列表行上横滑」不会顺手把页面点开（第一版踩过这个坑）；
                    // · 子组件（LazyRow / 图表）先处理事件，它们消费后这里根本不会启动，
                    //   天然做到「子组件优先」。
                    .pointerInput(swipeEnabled, tabIndex, settings.swipeNavigate) {
                        if (!swipeEnabled) return@pointerInput
                        var total = 0f
                        var blocked = false
                        var startedAt = 0L
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                total = 0f
                                blocked = offset.x < edgeGuardPx || offset.x > size.width - edgeGuardPx
                                startedAt = System.currentTimeMillis()
                            },
                            onDragCancel = { total = 0f },
                            onHorizontalDrag = { change, dragAmount ->
                                if (!blocked) {
                                    total += dragAmount
                                    change.consume()
                                }
                            },
                            onDragEnd = {
                                if (blocked) return@detectHorizontalDragGestures
                                // 用户在设置里关掉了滑动切换：手势照样拦截，但不翻页
                                if (!settings.swipeNavigate) return@detectHorizontalDragGestures
                                val elapsed = System.currentTimeMillis() - startedAt
                                val passed = kotlin.math.abs(total) >= triggerPx ||
                                    (kotlin.math.abs(total) >= flickPx && elapsed <= 260)
                                if (!passed) return@detectHorizontalDragGestures
                                if (total < 0 && tabIndex < tabList.lastIndex) {
                                    goToTab(tabList[tabIndex + 1], 1)
                                } else if (total > 0 && tabIndex > 0) {
                                    goToTab(tabList[tabIndex - 1], -1)
                                }
                            }
                        )
                    }
            ) {
                val tabRoutes = remember { tabList.map { it.route }.toSet() }
                // 首页头像 → AI 页共享元素转场：关页面切换动画或系统关动效时降级纯淡入。
                val animatorScale = remember {
                    runCatching {
                        android.provider.Settings.Global.getFloat(
                            context.contentResolver,
                            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f
                        )
                    }.getOrDefault(1f)
                }
                val personaSharedEnabled = com.qingji.app.ui.theme.personaSharedTransitionEnabled(
                    settings.pageTransition, animatorScale
                )
                // 横滑位移（shared-axis 口径）：页面底透明、卡片半透明，
                // 整页全宽滑动会同屏透叠撕裂（2026-12-23 连点卡顿教训）；
                // 入层滑 72/96dp + 淡入、出层反向滑 40dp + 快淡出，
                // 方向感明确又不双影。关页面切换动画/系统关动效降级纯淡变。
                val density = LocalDensity.current
                val tabSlideEnterPx = with(density) { 72.dp.roundToPx() }
                val pageSlideEnterPx = with(density) { 96.dp.roundToPx() }
                val slideExitPx = with(density) { 40.dp.roundToPx() }
                SharedTransitionLayout {
                CompositionLocalProvider(
                    com.qingji.app.ui.theme.LocalSharedTransitionScope provides this,
                    com.qingji.app.ui.theme.LocalPersonaSharedEnabled provides personaSharedEnabled
                ) {
                NavHost(
                    navController = navController,
                    startDestination = QingJiTab.Home.route,
                    // 页面转场（2026-12-26 mulin 批准竞品动画链路）：
                    // 1) 一级 Tab：方向感知横滑（shared-axis），去右 Tab 新页从右滑入、
                    //    旧页向左滑出，方向跟手势/点击走；连点锁与总长同长防叠影。
                    // 2) 二级页：右进左出横滑，返回镜像左进右出。
                    // 3) 贴纸进餐详情 / 头像进 AI 页：共享元素 morph 为主角，
                    //    页面内容延迟淡入、旧页先淡出，两页不同时半透明叠加防双影。
                    // 位移只取 72/96dp 入、40dp 出（非整页全宽）：页面底透明、
                    // 卡片半透明，全宽滑动同屏透叠撕裂（2026-12-23 教训），
                    // 且不整页缩放（半透明卡片整层重绘是连点卡顿成本）。
                    // 关页面切换动画或系统关动效：全部降级原 fade-through/淡变。
                    enterTransition = {
                        val from = initialState.destination.route
                        val to = targetState.destination.route
                        when {
                            personaSharedEnabled &&
                                ((from == QingJiTab.Home.route && to == QingJiRoutes.AiChat) ||
                                    to == QingJiRoutes.MealDetail) ->
                                // 共享 morph 450ms 为主角：新页内容延迟 120ms 后
                                // 淡入、总长对齐 morph，旧页先淡出（见 exit）。
                                // 旧版头像链路两页 200ms 无延迟交叉淡变，AI 页
                                // 聊天卡的实心食物图在首页未退完时透出来一闪而过
                                // （2026-12-27 mulin 录屏煲仔饭图）；餐详情同理
                                // 防来源贴纸与飞行贴纸同屏重影。时序常量见
                                // PersonaSharedTransition.kt，两条链路共用防漂移。
                                fadeIn(tween(com.qingji.app.ui.theme.SHARED_PAGE_ENTER_MS, delayMillis = com.qingji.app.ui.theme.SHARED_PAGE_ENTER_DELAY_MS, easing = androidx.compose.animation.core.LinearEasing))
                            from in tabRoutes && to in tabRoutes ->
                                if (personaSharedEnabled && navDirection != 0) {
                                    slideInHorizontally(
                                        tween(TAB_SLIDE_MS, easing = FastOutSlowInEasing)
                                    ) { navDirection * tabSlideEnterPx } +
                                        fadeIn(tween(120, easing = LinearOutSlowInEasing))
                                } else {
                                    fadeIn(tween(TAB_ENTER_MS, delayMillis = TAB_ENTER_DELAY_MS))
                                }
                            personaSharedEnabled ->
                                slideInHorizontally(
                                    tween(200, easing = FastOutSlowInEasing)
                                ) { pageSlideEnterPx } +
                                    fadeIn(tween(140, easing = LinearOutSlowInEasing))
                            else -> com.qingji.app.ui.theme.Motion.pageEnter
                        }
                    },
                    exitTransition = {
                        val from = initialState.destination.route
                        val to = targetState.destination.route
                        when {
                            personaSharedEnabled &&
                                ((from == QingJiTab.Home.route && to == QingJiRoutes.AiChat) ||
                                    to == QingJiRoutes.MealDetail) ->
                                // 来源页快速淡出：飞行元素由共享层单独画，来源页
                                // 留得越久越与新页内容交叉透叠（煲仔饭图闪/双贴纸）。
                                fadeOut(tween(com.qingji.app.ui.theme.SHARED_PAGE_EXIT_MS, easing = androidx.compose.animation.core.LinearEasing))
                            from in tabRoutes && to in tabRoutes ->
                                if (personaSharedEnabled && navDirection != 0) {
                                    slideOutHorizontally(
                                        tween(140, easing = FastOutSlowInEasing)
                                    ) { -navDirection * slideExitPx } +
                                        fadeOut(tween(90, easing = LinearOutSlowInEasing))
                                } else {
                                    fadeOut(tween(TAB_EXIT_MS))
                                }
                            personaSharedEnabled ->
                                slideOutHorizontally(
                                    tween(150, easing = FastOutSlowInEasing)
                                ) { -slideExitPx } +
                                    fadeOut(tween(100, easing = LinearOutSlowInEasing))
                            else -> com.qingji.app.ui.theme.Motion.pageExit
                        }
                    },
                    popEnterTransition = {
                        val from = initialState.destination.route
                        val to = targetState.destination.route
                        when {
                            // 返回镜像：morph 回来源页，来源页等 morph 接近落位
                            // （260ms）才淡入、总长对齐 450ms，当前页先淡出
                            // （见 popExit），落位瞬间不双影、不透出食物图。
                            personaSharedEnabled &&
                                ((from == QingJiRoutes.AiChat && to == QingJiTab.Home.route) ||
                                    from == QingJiRoutes.MealDetail) ->
                                fadeIn(tween(com.qingji.app.ui.theme.SHARED_PAGE_POP_ENTER_MS, delayMillis = com.qingji.app.ui.theme.SHARED_PAGE_POP_ENTER_DELAY_MS, easing = androidx.compose.animation.core.LinearEasing))
                            from in tabRoutes && to in tabRoutes ->
                                fadeIn(tween(TAB_ENTER_MS, delayMillis = TAB_ENTER_DELAY_MS))
                            personaSharedEnabled ->
                                slideInHorizontally(
                                    tween(200, easing = FastOutSlowInEasing)
                                ) { -pageSlideEnterPx } +
                                    fadeIn(tween(140, easing = LinearOutSlowInEasing))
                            else -> com.qingji.app.ui.theme.Motion.popEnter
                        }
                    },
                    popExitTransition = {
                        val from = initialState.destination.route
                        val to = targetState.destination.route
                        when {
                            personaSharedEnabled &&
                                ((from == QingJiRoutes.AiChat && to == QingJiTab.Home.route) ||
                                    from == QingJiRoutes.MealDetail) ->
                                fadeOut(tween(com.qingji.app.ui.theme.SHARED_PAGE_EXIT_MS, easing = androidx.compose.animation.core.LinearEasing))
                            from in tabRoutes && to in tabRoutes ->
                                fadeOut(tween(TAB_EXIT_MS))
                            personaSharedEnabled ->
                                slideOutHorizontally(
                                    tween(150, easing = FastOutSlowInEasing)
                                ) { slideExitPx } +
                                    fadeOut(tween(100, easing = LinearOutSlowInEasing))
                            else -> com.qingji.app.ui.theme.Motion.popExit
                        }
                    }
                ) {
                    composable(QingJiTab.Home.route) {
                      CompositionLocalProvider(
                        com.qingji.app.ui.theme.LocalNavAnimatedVisibilityScope provides this
                      ) {
                        // 健康体系 V1.1：首页睡眠摘要卡的数据源（与睡眠页共用同一个 VM）
                        val sleepVm: com.qingji.app.ui.viewmodel.SleepViewModel =
                            androidx.lifecycle.viewmodel.compose.viewModel()
                        val lastNightSleep by sleepVm.lastNight.collectAsState()
                        val recentSleepNights by sleepVm.recent30.collectAsState()
                        HomeScreen(
                            onAddRecord = { showAddSheet = true },
                            onOpenAiChat = { navController.navigate(QingJiRoutes.aiChat("首页")) },
                            onOpenDailyReview = { date ->
                                navController.navigate(
                                    QingJiRoutes.aiChat(com.qingji.app.domain.ai.AiAnalysisLauncher.contextFor(date))
                                )
                            },
                            onOpenWeight = { navController.navigate(QingJiRoutes.Weight) },
                            onOpenImage = { navController.navigate(QingJiRoutes.ImageRecord) },
                            onOpenMealDetail = { date, meal, logId ->
                                openMealDetail(date, meal, logId, "home")
                            },
                            onOpenRecognitionTask = { taskId ->
                                navController.navigate(QingJiRoutes.recognitionTask(taskId))
                            },
                            onAddToMeal = { date, meal ->
                                navController.navigate(QingJiRoutes.textAiContext(date, meal))
                            },
                            onOpenFasting = { navController.navigate(QingJiRoutes.Fasting) },
                            onOpenFoodLibrary = { navController.navigate(QingJiRoutes.FoodLibrary) },
                            onOpenTools = { navController.navigate(QingJiRoutes.Tools) },
                            onOpenReceipt = { date ->
                                navController.navigate(QingJiRoutes.foodReceipt(date))
                            },
                            onOpenFoodCalendar = {
                                navController.navigate(QingJiRoutes.FoodCalendar)
                            },
                            onOpenTraining = { navController.navigate(QingJiRoutes.TrainingHistory) },
                            onOpenSleep = { navController.navigate(QingJiRoutes.Sleep) },
                            onOpenVoice = { navController.navigate(QingJiRoutes.VoiceRecord) },
                            onOpenTextAi = { navController.navigate(QingJiRoutes.TextAi) },
                            onOpenBarcode = { navController.navigate(QingJiRoutes.Barcode) },
                            onOpenCheckin = openCheckin,
                            onOpenAerobic = { navController.navigate(QingJiRoutes.AerobicLibrary) },
                            onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) },
                            onOpenMood = openMood,
                            lastNightSleep = lastNightSleep,
                            recentSleepNights = recentSleepNights,
                            // 首页「今日自律·查看全部」进全部目标列表（可暂停/删除），
                            // 不进单目标 Dashboard（戒色页），否则管理个人行为等目标无处砍。
                            onOpenSelfDiscipline = { navController.navigate(QingJiRoutes.SelfDisciplineGoals) },
                            // QJ-SPORTS-ENTRY-FINAL-01：首页七天运动消耗「+ 记一次」改走统一二级入口，
                            // 与「记一笔」完全一致；旧 ExercisePicker 仅保留高级录入/历史管理能力。
                            onOpenExercise = openExerciseChoiceSheet,
                            // 七天卡里的训练场次「改」：先按 uuid 加载原场次到草稿再进训练页，
                            // 不能忽略 uuid 直接跳转（那样会新建一场训练计划）
                            onEditTrainingSession = { uuid ->
                                trainingVm.editSession(uuid) {
                                    navController.navigate(QingJiRoutes.TrainingActive)
                                }
                            },
                            // 首页「本周运动消耗」卡改一条有氧记录：与进展页同一跳转逻辑
                            onEditExercise = { log ->
                                val presetId = progressVm.exercisePresets.value
                                    .firstOrNull { it.name == log.type }?.id
                                if (presetId != null) {
                                    navController.navigate(QingJiRoutes.exerciseConfirm(presetId, log.id))
                                } else {
                                    navController.navigate(QingJiRoutes.ExercisePicker)
                                }
                            },
                            onSelfDisciplineCheckin = { id -> navController.navigate(QingJiRoutes.selfDisciplineCheckin(id)) },
                            trainingVm = trainingVm,
                            planVm = planVm,
                            selfDisciplineVm = selfDisciplineVm,
                            progressVm = progressVm,
                            statusBarTop = statusBarTopDp,
                            scrollState = tabScrollStates.getValue(QingJiTab.Home),
                            vm = homeVm
                        )
                      }
                    }
                    composable(QingJiTab.Progress.route) {
                        // 运动日记统一账本口径：训练场次由 trainingVm 提供
                        val trainingSessions by trainingVm.sessions.collectAsState()
                        val trainingWorkoutExercises by trainingVm.allWorkoutExercises.collectAsState()
                        val trainingWorkoutCardio by trainingVm.allWorkoutCardio.collectAsState()
                        val trainingLibrary by trainingVm.exercises.collectAsState()
                        ProgressScreen(
                            onOpenWeight = { navController.navigate(QingJiRoutes.Weight) },
                            onOpenImage = { navController.navigate(QingJiRoutes.ImageRecord) },
                            // v3.2.4：悬浮栏第二颗换成食物库，这里接上跳转
                            onOpenFoodLibrary = { navController.navigate(QingJiRoutes.FoodLibrary) },
                            // V2：点水滴只开弹层，不再直接写 200ml
                            onOpenWaterSheet = openWaterSheet,
                            // QJ-UNIFIED-REPAIR-V1：进展页运动卡也走共享二级入口，与首页一致。
                            onOpenExercise = openExerciseChoiceSheet,
                            // v1.3.7：改一条有氧记录。用类型名找预设拿 id，
                            // 自建/已删的预设找不到就回去让用户重新记，不跳到空白确认页。
                            onEditExercise = { log ->
                                val presetId = progressVm.exercisePresets.value
                                    .firstOrNull { it.name == log.type }?.id
                                if (presetId != null) {
                                    navController.navigate(QingJiRoutes.exerciseConfirm(presetId, log.id))
                                } else {
                                    navController.navigate(QingJiRoutes.ExercisePicker)
                                }
                            },
                            trainingSessions = trainingSessions,
                            trainingWorkoutExercises = trainingWorkoutExercises,
                            trainingWorkoutCardio = trainingWorkoutCardio,
                            trainingCategoryByExerciseUuid = trainingLibrary.associate { it.uuid to it.category },
                            onEditTrainingSession = { session ->
                                trainingVm.editSession(session.uuid) {
                                    navController.navigate(QingJiRoutes.TrainingActive)
                                }
                            },
                            onDeleteTrainingSession = { uuid -> trainingVm.deleteSession(uuid) },
                            privacyVm = diaryPrivacyVm,
                            onOpenAiChat = { navController.navigate(QingJiRoutes.aiChat("统计页")) },
                            onOpenDailyReview = { date ->
                                navController.navigate(
                                    QingJiRoutes.aiChat(com.qingji.app.domain.ai.AiAnalysisLauncher.contextFor(date))
                                )
                            },
                            onOpenWeeklyReview = {
                                navController.navigate(
                                    QingJiRoutes.aiChat(com.qingji.app.domain.ai.AiAnalysisLauncher.contextForWeekly())
                                )
                            },
                            onOpenVoice = { navController.navigate(QingJiRoutes.VoiceRecord) },
                            onOpenTextAi = { navController.navigate(QingJiRoutes.TextAi) },
                            onOpenBarcode = { navController.navigate(QingJiRoutes.Barcode) },
                            onOpenCheckin = openCheckin,
                            onOpenSleep = { navController.navigate(QingJiRoutes.Sleep) },
                            onOpenAerobic = { navController.navigate(QingJiRoutes.AerobicLibrary) },
                            onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) },
                            onOpenMood = openMood,
                            scrollState = tabScrollStates.getValue(QingJiTab.Progress),
                            weeklySummary = weeklySummary,
                            vm = progressVm
                        )
                    }
                    composable(QingJiTab.Diary.route) {
                      CompositionLocalProvider(
                        com.qingji.app.ui.theme.LocalNavAnimatedVisibilityScope provides this
                      ) {
                        DiaryScreen(
                            onOpenEdit = { id, date -> navController.navigate(QingJiRoutes.diaryEdit(id, date)) },
                            onOpenWeight = { navController.navigate(QingJiRoutes.Weight) },
                            onOpenImage = { navController.navigate(QingJiRoutes.ImageRecord) },
                            onOpenFoodLibrary = { navController.navigate(QingJiRoutes.FoodLibrary) },
                            onOpenWaterSheet = openWaterSheet,
                            // 睡眠日记卡已搬进心情日记，空态直达睡眠页从这里接
                            onOpenSleep = { navController.navigate(QingJiRoutes.Sleep) },
                            // 点饮食/睡眠日记某条改选中的内容：饮食进餐详情、睡眠带日期进编辑
                            onOpenSleepDate = { date ->
                                navController.navigate(QingJiRoutes.sleep(date))
                            },
                            onOpenMealDetail = { date, meal, logId ->
                                openMealDetail(date, meal, logId, "calendar")
                            },
                            onOpenAiChat = { navController.navigate(QingJiRoutes.aiChat("日记")) },
                            trainingTab = diaryTrainingTab,
                            onTrainingTabChange = { diaryTrainingTab = it },
                            onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) },
                            onEditTraining = { navController.navigate(QingJiRoutes.TrainingActive) },
                            onOpenVoice = { navController.navigate(QingJiRoutes.VoiceRecord) },
                            onOpenTextAi = { navController.navigate(QingJiRoutes.TextAi) },
                            onOpenBarcode = { navController.navigate(QingJiRoutes.Barcode) },
                            onOpenCheckin = openCheckin,
                            onOpenAerobic = { navController.navigate(QingJiRoutes.AerobicLibrary) },
                            onOpenMood = openMood,
                            trainingVm = trainingVm,
                            progressVm = progressVm,
                            scrollState = tabScrollStates.getValue(QingJiTab.Diary),
                            trainingScrollState = diaryTrainingScrollState,
                            vm = diaryVm,
                            privacyVm = diaryPrivacyVm,
                            diaryFocusDate = diaryFocusDate,
                            onDiaryFocusConsumed = { diaryFocusDate = null }
                        )
                      }
                    }
                    composable(QingJiTab.Mine.route) {
                        MineScreen(
                            onOpenSettings = { navController.navigate(QingJiRoutes.Settings) },
                            onOpenProfile = { navController.navigate(QingJiRoutes.Profile) },
                            onOpenGoalCalorie = { navController.navigate(QingJiRoutes.GoalCalorie) },
                            onOpenTrainingHistory = { navController.navigate(QingJiRoutes.TrainingHistory) },
                            onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) },
                            onOpenTrainingPlan = { navController.navigate(QingJiRoutes.TrainingPlan) },
                            onOpenExerciseLibrary = { navController.navigate(QingJiRoutes.ExerciseLibrary) },
                            onOpenAerobicLibrary = { navController.navigate(QingJiRoutes.AerobicLibrary) },
                            onOpenExerciseFavorites = { navController.navigate(QingJiRoutes.ExerciseFavorites) },
                            onOpenCustomExerciseManage = { navController.navigate(QingJiRoutes.CustomExerciseManage) },
                            onOpenPersonalBest = { navController.navigate(QingJiRoutes.PersonalBest) },
                            onOpenCycle = { navController.navigate(QingJiRoutes.Cycle) },
                            onOpenTools = { navController.navigate(QingJiRoutes.Tools) },
                            onOpenSelfDiscipline = {
                                // 有目标直接进全部目标列表（只看一个项目找不到其他目标）；
                                // 没目标才进 Dashboard 建第一个。
                                if (selfDisciplineVm.primaryGoal.value?.id != null) {
                                    navController.navigate(QingJiRoutes.SelfDisciplineGoals)
                                } else {
                                    navController.navigate(QingJiRoutes.SelfDiscipline)
                                }
                            },
                            onOpenSelfDisciplineSettings = { navController.navigate(QingJiRoutes.SelfDisciplineSettings) },
                            scrollState = tabScrollStates.getValue(QingJiTab.Mine),
                            vm = mineVm
                        )
                    }
                    composable(QingJiRoutes.Settings) {
                        SettingsScreen(
                            onBack = { navController.popBackStack() },
                            onOpenFoodPreference = { navController.navigate(QingJiRoutes.FoodPreference) },
                            onOpenWidget = { navController.navigate(QingJiRoutes.WidgetSettings) },
                            onOpenAiConfig = { navController.navigate(QingJiRoutes.AiConfig) },
                            onOpenProfile = { navController.navigate(QingJiRoutes.Profile) },
                            onOpenGoalCalorie = { navController.navigate(QingJiRoutes.GoalCalorie) },
                            onOpenCycle = { navController.navigate(QingJiRoutes.Cycle) },
                            onOpenBackup = { navController.navigate(QingJiRoutes.Backup) },
                            onOpenHealthData = { navController.navigate(QingJiRoutes.HealthDataCenter) },
                            privacyVm = diaryPrivacyVm
                        )
                    }
                    composable(QingJiRoutes.Backup) {
                        BackupScreen(onBack = { navController.popBackStack() })
                    }
                    composable(QingJiRoutes.SearchFood) {
                        SearchFoodScreen(onBack = { navController.popBackStack() })
                    }
                    composable(QingJiRoutes.TextAi) {
                        TextAiScreen(
                            onBack = { navController.popBackStack() },
                            onOpenAiConfig = { navController.navigate(QingJiRoutes.AiConfig) },
                            onSubmitted = onRecognitionSubmitted
                        )
                    }
                    // 阶段 D：AI 管家「去记一笔」深链。仅预填输入，保存链路完全不变。
                    composable(
                        route = QingJiRoutes.TextAiWithPrefill,
                        arguments = listOf(
                            navArgument("prefill") {
                                type = NavType.StringType
                                defaultValue = ""
                            }
                        )
                    ) { entry ->
                        val prefill = remember(entry) {
                            QingJiRoutes.textAiPrefill(entry.arguments?.getString("prefill"))
                        }
                        TextAiScreen(
                            initialInput = "",
                            prefillToken = prefill,
                            onBack = { navController.popBackStack() },
                            onOpenAiConfig = { navController.navigate(QingJiRoutes.AiConfig) },
                            onSubmitted = onRecognitionSubmitted
                        )
                    }
                    // P1-4：餐次卡带 date+mealType 进入文字记录
                    composable(
                        route = QingJiRoutes.TextAiWithContext,
                        arguments = listOf(
                            navArgument("date") { type = NavType.StringType },
                            navArgument("mealType") { type = NavType.StringType },
                            navArgument("logId") {
                                type = NavType.LongType; defaultValue = -1L
                            },
                            navArgument("source") {
                                type = NavType.StringType; defaultValue = "home"
                            }
                        )
                    ) { entry ->
                        TextAiScreen(
                            initialDate = runCatching {
                                java.time.LocalDate.parse(entry.arguments?.getString("date"))
                            }.getOrNull(),
                            initialMealType = entry.arguments?.getString("mealType").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onOpenAiConfig = { navController.navigate(QingJiRoutes.AiConfig) },
                            onSubmitted = onRecognitionSubmitted
                        )
                    }
                    composable(QingJiRoutes.Weight) {
                        WeightScreen(
                            onBack = { navController.popBackStack() },
                            onOpenAiChat = { navController.navigate(QingJiRoutes.aiChat("身体数据")) }
                        )
                    }
                    composable(QingJiRoutes.AiConfig) {
                        AiConfigScreen(onBack = { navController.popBackStack() })
                    }
                    composable(QingJiRoutes.Profile) {
                        ProfileScreen(
                            onBack = { navController.popBackStack() },
                            onOpenGoalCalorie = { navController.navigate(QingJiRoutes.GoalCalorie) }
                        )
                    }
                    composable(QingJiRoutes.GoalCalorie) {
                        GoalCalorieScreen(onBack = { navController.popBackStack() })
                    }
                    composable(QingJiRoutes.ImageRecord) {
                        ImageRecordScreen(
                            onBack = { navController.popBackStack() },
                            onFallback = { navController.navigate(QingJiRoutes.SearchFood) },
                            onOpenAiConfig = { navController.navigate(QingJiRoutes.AiConfig) },
                            onBarcode = { code, meal, date ->
                                navController.navigate(QingJiRoutes.barcode(code, meal, date))
                            },
                            onSubmitted = onRecognitionSubmitted
                        )
                    }
                    composable(
                        route = QingJiRoutes.RecognitionTask,
                        arguments = listOf(
                            navArgument("taskId") { type = NavType.StringType }
                        )
                    ) { entry ->
                        RecognitionTaskScreen(
                            taskId = entry.arguments?.getString("taskId").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onOpenAiConfig = { navController.navigate(QingJiRoutes.AiConfig) }
                        )
                    }
                    composable(QingJiRoutes.VoiceRecord) {
                        VoiceRecordScreen(
                            onBack = { navController.popBackStack() },
                            onFallback = { navController.navigate(QingJiRoutes.SearchFood) },
                            onOpenAiConfig = { navController.navigate(QingJiRoutes.AiConfig) },
                            onSubmitted = onRecognitionSubmitted
                        )
                    }
                    composable(QingJiRoutes.Barcode) {
                        BarcodeScreen(onBack = { navController.popBackStack() })
                    }
                    composable(
                        route = QingJiRoutes.BarcodeWithCode,
                        arguments = listOf(
                            navArgument("code") { type = NavType.StringType; defaultValue = "" },
                            navArgument("mealType") { type = NavType.StringType; defaultValue = "" },
                            navArgument("date") { type = NavType.StringType; defaultValue = "" }
                        )
                    ) { entry ->
                        BarcodeScreen(
                            onBack = { navController.popBackStack() },
                            initialCode = entry.arguments?.getString("code").orEmpty(),
                            initialMealType = entry.arguments?.getString("mealType").orEmpty(),
                            initialDate = entry.arguments?.getString("date").orEmpty()
                        )
                    }
                    // 阶段 D：AiAnalysisScreen 的独立路由已下线（文件保留备查）。
                    // 复盘任务改由进展页 context 进入统一 AI 管家，见 ProgressScreen 的 onOpenDailyReview / onOpenWeeklyReview。
                    composable(
                        route = QingJiRoutes.AiChat,
                        arguments = listOf(
                            navArgument("context") {
                                type = NavType.StringType
                                defaultValue = "首页"
                            }
                        )
                    ) { entry ->
                      CompositionLocalProvider(
                        com.qingji.app.ui.theme.LocalNavAnimatedVisibilityScope provides this
                      ) {
                        val context = entry.arguments?.getString("context") ?: "首页"
                        AiChatScreen(
                            onBack = { navController.popBackStack() },
                            context = context,
                            onOpenMemory = { navController.navigate(QingJiRoutes.AiMemory) },
                            onOpenNudge = { navController.navigate(QingJiRoutes.AiNudge) },
                            // 阶段 D：去记一笔深链。只带原始描述预填，不在这里写任何库。
                            onOpenRecord = { link ->
                                if (link.prefillToken.isNotBlank()) {
                                    navController.navigate(QingJiRoutes.textAiPrefill(link.prefillToken))
                                } else {
                                    navController.navigate(QingJiRoutes.textAi(link.text))
                                }
                            }
                        )
                      }
                    }
                    // 阶段 I：长期记忆管理（查看/纠正/失效/删除/关类别）
                    composable(route = QingJiRoutes.AiMemory) {
                        com.qingji.app.ui.screen.MemoryScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                    // 阶段 J：管家提醒设置与历史（开关/静默时段/每日条数/回看）
                    composable(route = QingJiRoutes.AiNudge) {
                        com.qingji.app.ui.screen.NudgeScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(
                        route = QingJiRoutes.DiaryEdit,
                        arguments = listOf(
                            navArgument("diaryId") {
                                type = NavType.LongType
                                defaultValue = 0L
                            },
                            navArgument("date") {
                                type = NavType.LongType
                                defaultValue = -1L
                            }
                        )
                    ) { entry ->
                        DiaryEditScreen(
                            diaryId = entry.arguments?.getLong("diaryId") ?: 0L,
                            initialDate = entry.arguments?.getLong("date")
                                ?.takeIf { it >= 0 }
                                ?.let { java.time.LocalDate.ofEpochDay(it) },
                            onSaved = { diaryFocusDate = it },
                            onBack = { navController.popBackStack() },
                            privacyVm = diaryPrivacyVm
                        )
                    }
                    composable(QingJiRoutes.HealthDataCenter) {
                        HealthDataCenterScreen(
                            onBack = { navController.popBackStack() },
                            onOpenDeviceBinding = { navController.navigate(QingJiRoutes.DeviceBinding) }
                        )
                    }
                    composable(QingJiRoutes.DeviceBinding) {
                        DeviceBindingScreen(onBack = { navController.popBackStack() })
                    }
                    composable(QingJiRoutes.WidgetSettings) {
                        WidgetSettingsScreen(onBack = { navController.popBackStack() })
                    }
                    composable(QingJiRoutes.FoodLibrary) {
                        FoodLibraryScreen(
                            onBack = { navController.popBackStack() },
                            onAddCustomFood = { navController.navigate(QingJiRoutes.customFoodEdit(0L)) },
                            onEditCustomFood = { id -> navController.navigate(QingJiRoutes.customFoodEdit(id)) },
                            onManageBrands = { navController.navigate(QingJiRoutes.UserBrandManage) },
                            onOpenSearch = { navController.navigate(QingJiRoutes.FoodLibrarySearch) },
                            // B5：记录完可以直接去看这一天吃了什么
                            onOpenFoodDayDetail = { date ->
                                navController.navigate(QingJiRoutes.foodDayDetail(date)) {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }
                    // B5：日级饮食详情（某天四餐汇总，复用首页 MealCard）
                    composable(
                        route = QingJiRoutes.FoodDayDetail,
                        arguments = listOf(navArgument("date") { type = NavType.StringType })
                    ) { entry ->
                      // 日级 morph：与首页/日历/小票同口径提供 AnimatedVisibilityScope，
                      // 否则 MealCard 贴纸挂不上共享元素、进详情只剩 450ms 延迟淡入白等。
                      CompositionLocalProvider(
                        com.qingji.app.ui.theme.LocalNavAnimatedVisibilityScope provides this
                      ) {
                        com.qingji.app.ui.screen.food.FoodDayDetailScreen(
                            dateIso = entry.arguments?.getString("date").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onOpenMealDetail = { date, meal, logId ->
                                openMealDetail(date, meal, logId, "day")
                            },
                            onOpenReceipt = { date ->
                                navController.navigate(QingJiRoutes.foodReceipt(date))
                            },
                            onOpenAiAdvice = { dateIso ->
                                val target = runCatching { java.time.LocalDate.parse(dateIso) }
                                    .getOrDefault(com.qingji.app.domain.AppClock.today())
                                navController.navigate(
                                    QingJiRoutes.aiChat(
                                        com.qingji.app.domain.ai.AiAnalysisLauncher.contextFor(target)
                                    )
                                )
                            }
                        )
                      }
                    }
                    // v1.5.7 今日饮食「全部」小票页
                    composable(
                        route = QingJiRoutes.FoodReceipt,
                        arguments = listOf(navArgument("date") { type = NavType.StringType })
                    ) { entry ->
                      CompositionLocalProvider(
                        com.qingji.app.ui.theme.LocalNavAnimatedVisibilityScope provides this
                      ) {
                        com.qingji.app.ui.screen.food.FoodReceiptScreen(
                            dateIso = entry.arguments?.getString("date").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onOpenMealDetail = { date, meal, logId ->
                                openMealDetail(date, meal, logId, "receipt")
                            }
                        )
                      }
                    }
                    composable(QingJiRoutes.FoodCalendar) {
                      CompositionLocalProvider(
                        com.qingji.app.ui.theme.LocalNavAnimatedVisibilityScope provides this
                      ) {
                        com.qingji.app.ui.screen.FoodCalendarScreen(
                            onBack = { navController.popBackStack() },
                            onOpenMealDetail = { date, meal, logId ->
                                openMealDetail(date, meal, logId, "calendar")
                            },
                            onOpenReceipt = { date ->
                                navController.navigate(QingJiRoutes.foodReceipt(date))
                            }
                        )
                      }
                    }
                    composable(QingJiRoutes.UserBrandManage) {
                        UserBrandManageScreen(onBack = { navController.popBackStack() })
                    }
                    composable(QingJiRoutes.FoodLibrarySearch) {
                        FoodLibrarySearchScreen(
                            onBack = { navController.popBackStack() },
                            onAddCustomFood = { navController.navigate(QingJiRoutes.customFoodEdit(0L)) },
                            onManageBrands = { navController.navigate(QingJiRoutes.UserBrandManage) },
                            onOpenFoodDayDetail = { date ->
                                navController.navigate(QingJiRoutes.foodDayDetail(date)) {
                                    launchSingleTop = true
                                }
                            }
                        )
                    }
                    composable(
                        route = QingJiRoutes.CustomFoodEdit,
                        arguments = listOf(navArgument("editFoodId") {
                            type = NavType.LongType; defaultValue = 0L
                        })
                    ) { entry ->
                        CustomFoodEditScreen(
                            editId = entry.arguments?.getLong("editFoodId") ?: 0L,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(QingJiRoutes.FoodPreference) {
                        FoodPreferenceScreen(onBack = { navController.popBackStack() })
                    }
                    composable(QingJiRoutes.Fasting) {
                        FastingScreen(onBack = { navController.popBackStack() })
                    }
                    // 2026-11-24：工具页 / 卡路里换算；2026-12-13 新增三件套
                    composable(QingJiRoutes.Tools) {
                        com.qingji.app.ui.screen.ToolsScreen(
                            onBack = { navController.popBackStack() },
                            onOpenCalorieConverter = { navController.navigate(QingJiRoutes.CalorieConverter) },
                            onOpenOneRepMax = { navController.navigate(QingJiRoutes.OneRepMax) },
                            onOpenPlateCalculator = { navController.navigate(QingJiRoutes.PlateCalculator) },
                            onOpenNavyBodyFat = { navController.navigate(QingJiRoutes.NavyBodyFat) },
                            onOpenWoodenFish = { navController.navigate(QingJiRoutes.WoodenFish) }
                        )
                    }
                    composable(QingJiRoutes.CalorieConverter) {
                        com.qingji.app.ui.screen.CalorieConverterScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(QingJiRoutes.OneRepMax) {
                        val toolSessions by trainingVm.sessions.collectAsState()
                        val toolExercises by trainingVm.allWorkoutExercises.collectAsState()
                        com.qingji.app.ui.screen.OneRepMaxScreen(
                            onBack = { navController.popBackStack() },
                            sessions = toolSessions,
                            exercises = toolExercises,
                            onAskAiPlan = {
                                navController.navigate(QingJiRoutes.aiChat("训练计划"))
                            }
                        )
                    }
                    composable(QingJiRoutes.PlateCalculator) {
                        com.qingji.app.ui.screen.PlateCalculatorScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(QingJiRoutes.NavyBodyFat) {
                        val toolProfile by progressVm.profile.collectAsState()
                        com.qingji.app.ui.screen.NavyBodyFatScreen(
                            onBack = { navController.popBackStack() },
                            initialFemale = toolProfile?.let { it.gender == "female" },
                            initialHeightCm = toolProfile?.heightCm?.takeIf { it > 0 }
                        )
                    }
                    composable(QingJiRoutes.WoodenFish) {
                        com.qingji.app.ui.screen.WoodenFishScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(QingJiRoutes.Cycle) {
                        com.qingji.app.ui.screen.cycle.CycleScreen(
                            onBack = { navController.popBackStack() },
                            privacyVm = diaryPrivacyVm
                        )
                    }
                    composable(
                        route = QingJiRoutes.MealDetail,
                        arguments = listOf(
                            navArgument("date") { type = NavType.StringType },
                            navArgument("mealType") { type = NavType.StringType },
                            navArgument("logId") {
                                type = NavType.LongType; defaultValue = -1L
                            },
                            navArgument("source") {
                                type = NavType.StringType; defaultValue = "home"
                            }
                        )
                    ) { entry ->
                      CompositionLocalProvider(
                        com.qingji.app.ui.theme.LocalNavAnimatedVisibilityScope provides this
                      ) {
                        MealDetailScreen(
                            dateIso = entry.arguments?.getString("date").orEmpty(),
                            mealType = entry.arguments?.getString("mealType").orEmpty(),
                            initialLogId = entry.arguments?.getLong("logId") ?: -1L,
                            sharedSource = entry.arguments?.getString("source") ?: "home",
                            onBack = { navController.popBackStack() },
                            onOpenDiary = { id -> navController.navigate(QingJiRoutes.diaryEdit(id)) },
                            onOpenAiChat = { date, meal ->
                                navController.navigate(
                                    QingJiRoutes.aiChat(
                                        com.qingji.app.domain.ai.AiAnalysisLauncher.contextForMeal(date, meal)
                                    )
                                )
                            }
                        )
                      }
                    }
                    // v3.3.0 运动模块：二级选运动 → 三级确认记录
                    composable(QingJiRoutes.ExercisePicker) {
                        ExercisePickerScreen(
                            onBack = { navController.popBackStack() },
                            onPick = { id ->
                                // 「更换」会 pop 回本页；再选别的运动时把旧的确认页弹掉，
                                // 避免返回栈里堆一串确认页。
                                navController.navigate(QingJiRoutes.exerciseConfirm(id)) {
                                    popUpTo(QingJiRoutes.ExercisePicker) { inclusive = false }
                                    launchSingleTop = true
                                }
                            },
                            onOpenStrengthTraining = { navController.navigate(QingJiRoutes.TrainingActive) },
                            // 阶段 C：力量动作直接快速补记
                            onOpenStrengthQuick = { uuid -> navController.navigate(QingJiRoutes.strengthQuick(uuid)) },
                            onOpenCreatedExercise = { entity ->
                                if (entity.recordType == com.qingji.app.domain.ExerciseRecordType.STRENGTH.key) {
                                    navController.navigate(QingJiRoutes.strengthQuick(entity.uuid))
                                } else {
                                    trainingVm.queueExercise(entity)
                                    navController.navigate(QingJiRoutes.TrainingActive)
                                }
                            }
                        )
                    }
                    composable(
                        route = QingJiRoutes.StrengthQuickRecord,
                        arguments = listOf(navArgument("uuid") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val uuid = java.net.URLDecoder.decode(
                            backStackEntry.arguments?.getString("uuid").orEmpty(), "UTF-8"
                        )
                        StrengthQuickRecordScreen(
                            exerciseUuid = uuid,
                            onBack = { navController.popBackStack() },
                            onSaved = { navController.popBackStack() }
                        )
                    }
                    composable(
                        route = QingJiRoutes.ExerciseConfirm,
                        arguments = listOf(
                            navArgument("presetId") { type = NavType.LongType },
                            navArgument("editLogId") { type = NavType.LongType; defaultValue = -1L }
                        )
                    ) { entry ->
                        ExerciseConfirmScreen(
                            presetId = entry.arguments?.getLong("presetId") ?: 0L,
                            // v1.3.7：>0 = 修改已有有氧记录；-1 = 新建
                            editLogId = entry.arguments?.getLong("editLogId") ?: -1L,
                            onBack = { navController.popBackStack() },
                            onSaved = { navController.popBackStack(QingJiTab.Home.route, false) }
                        )
                    }
                    // ---------- 训练中心 P0 ----------
                    composable(QingJiRoutes.TrainingActive) {
                        TrainingActiveScreen(
                            vm = trainingVm,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    // 入口整理批次 2：训练中心二级页，原我的页 8 行全在这里、去处不变
                    composable(QingJiRoutes.TrainingCenter) {
                        com.qingji.app.ui.screen.training.TrainingCenterScreen(
                            onBack = { navController.popBackStack() },
                            onOpenTrainingHistory = { navController.navigate(QingJiRoutes.TrainingHistory) },
                            onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) },
                            onOpenTrainingPlan = { navController.navigate(QingJiRoutes.TrainingPlan) },
                            onOpenExerciseLibrary = { navController.navigate(QingJiRoutes.ExerciseLibrary) },
                            onOpenAerobicLibrary = { navController.navigate(QingJiRoutes.AerobicLibrary) },
                            onOpenFavorites = { navController.navigate(QingJiRoutes.ExerciseFavorites) },
                            onOpenCustomExerciseManage = { navController.navigate(QingJiRoutes.CustomExerciseManage) },
                            onOpenPersonalBest = { navController.navigate(QingJiRoutes.PersonalBest) }
                        )
                    }
                    composable(QingJiRoutes.TrainingHistory) {
                        TrainingHistoryScreen(
                            vm = trainingVm,
                            onBack = { navController.popBackStack() },
                            onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) },
                            onEditSession = { navController.navigate(QingJiRoutes.TrainingActive) },
                            onBackfill = { navController.navigate(QingJiRoutes.TrainingActive) },
                            onOpenAiChat = { navController.navigate(QingJiRoutes.aiChat("训练历史")) }
                        )
                    }
                    // ---------- 训练中心 P1 ----------
                    composable(QingJiRoutes.ExerciseLibrary) {
                        ExerciseLibraryScreen(
                            vm = planVm,
                            onBack = { navController.popBackStack() },
                            onOpenDetail = { uuid -> navController.navigate(QingJiRoutes.exerciseDetail(uuid)) }
                        )
                    }
                    composable(QingJiRoutes.AerobicLibrary) {
                        com.qingji.app.ui.screen.training.AerobicLibraryScreen(
                            planVm = planVm,
                            onBack = { navController.popBackStack() },
                            onOpenDetail = { uuid -> navController.navigate(QingJiRoutes.exerciseDetail(uuid)) },
                            onRecord = { uuid ->
                                // 同一入口两类来源：预设带 MET 走旧确认页；302 条 CARDIO 动作
                                // 寄存在 trainingVm，训练页第一帧取走后按 recordType 进非力量编辑器。
                                val presetId = com.qingji.app.domain.AerobicLibrary.presetIdOf(uuid)
                                if (presetId != null) {
                                    navController.navigate(QingJiRoutes.exerciseConfirm(presetId, -1L))
                                } else {
                                    val entity = planVm.exercises.value.firstOrNull { it.uuid == uuid }
                                    if (entity != null) {
                                        trainingVm.queueExercise(entity)
                                        navController.navigate(QingJiRoutes.TrainingActive)
                                    }
                                }
                            }
                        )
                    }
                    composable(QingJiRoutes.CustomExerciseManage) {
                        com.qingji.app.ui.screen.training.CustomExerciseManageScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(QingJiRoutes.ExerciseFavorites) {
                        ExerciseLibraryScreen(
                            vm = planVm,
                            onBack = { navController.popBackStack() },
                            onOpenDetail = { uuid -> navController.navigate(QingJiRoutes.exerciseDetail(uuid)) },
                            favoritesOnly = true
                        )
                    }
                    composable(
                        route = QingJiRoutes.ExerciseDetail,
                        arguments = listOf(navArgument("uuid") { type = NavType.StringType })
                    ) { entry ->
                        ExerciseDetailScreen(
                            vm = planVm,
                            uuid = entry.arguments?.getString("uuid").orEmpty(),
                            onBack = { navController.popBackStack() },
                            onStartRecord = { ex ->
                                // 力量动作与 302 条 CARDIO 动作共用此回调：
                                // 先寄存在 VM，训练页第一帧取走；addExercise 按 recordType
                                // 分流，CARDIO 进非力量编辑器，不会生成力量组。
                                trainingVm.queueExercise(ex)
                                navController.navigate(QingJiRoutes.TrainingActive)
                            },
                            onRecordPreset = { presetId ->
                                navController.navigate(QingJiRoutes.exerciseConfirm(presetId, -1L))
                            }
                        )
                    }
                    composable(QingJiRoutes.TrainingPlan) {
                        TrainingPlanScreen(
                            vm = planVm,
                            onBack = { navController.popBackStack() },
                            onOpenCustomEdit = { navController.navigate(QingJiRoutes.CustomPlanEdit) },
                            onOpenAiChat = { navController.navigate(QingJiRoutes.aiChat("训练计划")) }
                        )
                    }
                    // QJ 训练联动：自定义计划独立全屏编辑页
                    composable(QingJiRoutes.CustomPlanEdit) {
                        com.qingji.app.ui.screen.training.CustomPlanEditScreen(
                            vm = planVm,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(QingJiRoutes.PersonalBest) {
                        PersonalBestScreen(
                            vm = planVm,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    // ---------- 健康体系 V1.1：睡眠（工单 9，记一笔直达） ----------
                    composable(QingJiRoutes.Sleep) {
                        val sleepVm: com.qingji.app.ui.viewmodel.SleepViewModel =
                            androidx.lifecycle.viewmodel.compose.viewModel()
                        com.qingji.app.ui.screen.SleepScreen(
                            vm = sleepVm,
                            onBack = { navController.popBackStack() },
                            privacyVm = diaryPrivacyVm
                        )
                    }
                    // 睡眠日记点某条：带日期进入，定位那一晚并直接打开编辑表单
                    composable(
                        route = QingJiRoutes.SleepWithDate,
                        arguments = listOf(navArgument("date") { type = NavType.StringType })
                    ) { entry ->
                        val sleepVm: com.qingji.app.ui.viewmodel.SleepViewModel =
                            androidx.lifecycle.viewmodel.compose.viewModel()
                        val initialDate = entry.arguments?.getString("date")
                            ?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                        com.qingji.app.ui.screen.SleepScreen(
                            vm = sleepVm,
                            onBack = { navController.popBackStack() },
                            privacyVm = diaryPrivacyVm,
                            initialDate = initialDate,
                            autoOpenEdit = initialDate != null
                        )
                    }

                    // ==================== 自律管理（P0） ====================
                    composable(QingJiRoutes.SelfDiscipline) {
                        SelfDisciplineDashboardScreen(
                            onBack = { navController.popBackStack() },
                            vm = selfDisciplineVm,
                            onOpenGoals = { navController.navigate(QingJiRoutes.SelfDisciplineGoals) },
                            onOpenCheckin = { id -> navController.navigate(QingJiRoutes.selfDisciplineCheckin(id)) },
                            onOpenUrge = { id -> navController.navigate(QingJiRoutes.selfDisciplineRegret(id)) },
                            onOpenHistory = { id -> navController.navigate(QingJiRoutes.selfDisciplineHistory(id)) },
                            onOpenSettings = { navController.navigate(QingJiRoutes.SelfDisciplineSettings) }
                        )
                    }
                    composable(QingJiRoutes.SelfDisciplineGoals) {
                        SelfDisciplineGoalsScreen(
                            onBack = { navController.popBackStack() },
                            vm = selfDisciplineVm,
                            onCreate = { navController.navigate(QingJiRoutes.selfDisciplineGoalEdit(0L)) },
                            onEdit = { id -> navController.navigate(QingJiRoutes.selfDisciplineGoalEdit(id)) },
                            onOpenCheckin = { id -> navController.navigate(QingJiRoutes.selfDisciplineCheckin(id)) },
                            onOpenRegret = { id -> navController.navigate(QingJiRoutes.selfDisciplineRegret(id)) },
                            onOpenHistory = { id -> navController.navigate(QingJiRoutes.selfDisciplineHistory(id)) }
                        )
                    }
                    composable(
                        route = QingJiRoutes.SelfDisciplineGoalEdit,
                        arguments = listOf(navArgument("goalId") {
                            type = NavType.LongType
                            defaultValue = 0L
                        })
                    ) { entry ->
                        SelfDisciplineGoalEditScreen(
                            goalId = entry.arguments?.getLong("goalId") ?: 0L,
                            vm = selfDisciplineVm,
                            onBack = { navController.popBackStack() },
                            onSaved = { navController.popBackStack() }
                        )
                    }
                    composable(
                        route = QingJiRoutes.SelfDisciplineCheckin,
                        arguments = listOf(navArgument("goalId") { type = NavType.LongType })
                    ) { entry ->
                        SelfDisciplineCheckinScreen(
                            goalId = entry.arguments?.getLong("goalId") ?: 0L,
                            vm = selfDisciplineVm,
                            onBack = { navController.popBackStack() },
                            onSaved = { navController.popBackStack() }
                        )
                    }
                    composable(
                        route = QingJiRoutes.SelfDisciplineRegret,
                        arguments = listOf(navArgument("goalId") { type = NavType.LongType })
                    ) { entry ->
                        SelfDisciplineRegretScreen(
                            goalId = entry.arguments?.getLong("goalId") ?: 0L,
                            vm = selfDisciplineVm,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(
                        route = QingJiRoutes.SelfDisciplineHistory,
                        arguments = listOf(navArgument("goalId") { type = NavType.LongType })
                    ) { entry ->
                        SelfDisciplineHistoryScreen(
                            goalId = entry.arguments?.getLong("goalId") ?: 0L,
                            vm = selfDisciplineVm,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(QingJiRoutes.SelfDisciplineSettings) {
                        SelfDisciplineSettingsScreen(
                            onBack = { navController.popBackStack() },
                            vm = selfDisciplineVm,
                            onOpenGoals = { navController.navigate(QingJiRoutes.SelfDisciplineGoals) }
                        )
                    }
                }
                }
                }
            }
        }

        // 顶部遮罩：所有页面不画渐变（2026-12-20 mulin），只用纯色
        // 页面底盖住状态栏高度，滚动内容不钻到状态栏文字下面；
        // 不再留 16dp 淡出尾，标题区不被淡化。有自定义背景时
        // ScreenBackground 透明，背景图完整透到状态栏。
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(statusBarTopDp)
                .background(ScreenBackground)
        )

        // barfx v4：悬浮底栏是 Overlay——盖在内容上层，不占布局槽。
        // 之前放在 bottomBar 槽里，Scaffold 给它让出一整块背景，Dock 两侧/下方
        // 露出一截空底色，看起来像给底栏蒙了层遮罩；现在内容延伸到 Dock 背后，
        // 两侧直接能看到页面列表。进出二级页沿用滑落/滑入 + 淡入淡出。
        if (settings.floatingBottomBar) {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = slideInVertically(
                    animationSpec = tween(200, easing = FastOutSlowInEasing)
                ) { it / 3 } + fadeIn(tween(200)),
                exit = slideOutVertically(
                    animationSpec = tween(200, easing = FastOutSlowInEasing)
                ) { it / 3 } + fadeOut(tween(200)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                QingJiFloatingBar(
                    currentRoute = currentRoute,
                    onTabSelected = onBarTabSelected,
                    onAddClick = { showAddSheet = true },
                    settings = settings
                )
            }
        }
    }

    // 弹层放在 Scaffold 外面，避免被底部导航栏遮住
    if (showAddSheet) {
        AddRecordSheet(
            onDismiss = { showAddSheet = false },
            // 食物库入口直接进食物库页（在那里选好加到某一餐）
            onSearchFood = { navController.navigate(QingJiRoutes.FoodLibrary) },
            onTextAi = { navController.navigate(QingJiRoutes.TextAi) },
            onWeight = { navController.navigate(QingJiRoutes.Weight) },
            onImage = { navController.navigate(QingJiRoutes.ImageRecord) },
            onVoice = { navController.navigate(QingJiRoutes.VoiceRecord) },
            onBarcode = { navController.navigate(QingJiRoutes.Barcode) },
            // V2：记一杯水改为「先开确认弹层」，点击本身绝不落库。
            // 两个 ModalBottomSheet 不能同时存在，先收起「＋」再开喝水弹层。
            onWater = {
                showAddSheet = false
                showWaterSheet = true
            },
            // 用户确认保留「记录有氧 / 开始训练」直达卡：必须真实接线，不能只留空回调。
            // AddRecordSheet 的 go() 会先收起弹层，这里只负责导航。
            onAerobic = { navController.navigate(QingJiRoutes.AerobicLibrary) },
            onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) },
            // 保留兼容：首页七天卡等仍使用共享二级弹窗；记一笔不再经过它。
            onExercise = {
                showAddSheet = false
                openExerciseChoiceSheet()
            },
            onBodyPhoto = { navController.navigate(QingJiTab.Progress.route) },
            onAiChat = { navController.navigate(QingJiRoutes.aiChat("记一笔")) },
            onMood = openMood,
            // v1.4（工单 9）：睡眠从记一笔直达记录页
            onSleep = { navController.navigate(QingJiRoutes.Sleep) },
            // v1.4（工单 3）：自律管理统一入口，直达「目标与打卡」页面（SelfDisciplineGoals
            // 的目标列表里每条目标带「去打卡」）；没有目标先进模块首页建目标。
            onSelfDiscipline = openCheckin
        )
    }

    if (showExerciseChoiceSheet) {
        ExerciseChoiceSheet(
            onDismiss = { showExerciseChoiceSheet = false },
            onAerobic = { navController.navigate(QingJiRoutes.AerobicLibrary) },
            onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) }
        )
    }

    // V2 工单：统一的喝水记录弹层（进展 / 日记 / 我的 / 「＋」面板共用）。
    // 弹层内部默认 200ml、可改、必须点「确认记录」才会调用 onAdd；
    // 取消 / 下拉 / 点遮罩都不写库。写库走同一个 QingJiRepository.addWater，
    // 不新建第二套饮水逻辑，日期用 AppClock.today() 保证跨午夜取本地当天。
    if (showMoodSheet) {
        androidx.compose.material3.AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { showMoodSheet = false },
            title = { androidx.compose.material3.Text(com.qingji.app.ui.i18n.s("记录心情")) },
            text = {
                androidx.compose.foundation.layout.Column {
                    com.qingji.app.domain.SelfDisciplineContracts.MOODS.forEach { mood ->
                        androidx.compose.material3.TextButton(onClick = {
                            showMoodSheet = false
                            scope.launch {
                                appRepo.recordMood(com.qingji.app.domain.AppClock.today(), mood)
                            }
                        }) { androidx.compose.material3.Text(mood) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showMoodSheet = false }) {
                    androidx.compose.material3.Text(com.qingji.app.ui.i18n.s("取消"))
                }
            }
        )
    }

    if (showWaterSheet) {
        com.qingji.app.ui.screen.QuickWaterSheet(
            waterMl = homeUiState.waterMl,
            goalMl = settings.waterGoalMl,
            // QJ-HEALTH-DATE-WATER-004：全局喝水弹层也支持改日期时间
            onAdd = { ml, date, time ->
                scope.launch {
                    appRepo.addWater(ml, date, time)
                }
            },
            onDismiss = { showWaterSheet = false },
            initialDate = homeUiState.date
        )
    }

    // QJ-ONBOARDING-3STEP-V1：首次设置后三步引导，底部浮卡不遮底栏、可跳过。
    // 老用户 guide3StepState=null 永不自动弹；完成/跳过落终态；设置重看走独立弹层不改状态。
    var guideStep by remember { mutableIntStateOf(0) }
    val guideState = settings.guide3StepState
    LaunchedEffect(guideState) {
        if (guideState == com.qingji.app.domain.Guide3StepRules.PENDING) {
            com.qingji.app.data.prefs.SettingsStore.set(
                context,
                com.qingji.app.data.prefs.SettingsKeys.GUIDE_3STEP_STATE,
                com.qingji.app.domain.Guide3StepRules.IN_PROGRESS
            )
        }
    }
    if (com.qingji.app.domain.Guide3StepRules.shouldAutoShow(guideState) &&
        (currentRoute == QingJiTab.Home.route || currentRoute == QingJiTab.Progress.route)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            com.qingji.app.ui.components.Guide3StepCard(
                step = guideStep,
                onStepChange = { next ->
                    guideStep = next
                    val target = if (next == 1) QingJiTab.Progress else QingJiTab.Home
                    if (currentRoute != target.route) onBarTabSelected(target)
                },
                onSkip = {
                    scope.launch {
                        com.qingji.app.data.prefs.SettingsStore.set(
                            context,
                            com.qingji.app.data.prefs.SettingsKeys.GUIDE_3STEP_STATE,
                            com.qingji.app.domain.Guide3StepRules.SKIPPED
                        )
                    }
                },
                onFinish = {
                    scope.launch {
                        com.qingji.app.data.prefs.SettingsStore.set(
                            context,
                            com.qingji.app.data.prefs.SettingsKeys.GUIDE_3STEP_STATE,
                            com.qingji.app.domain.Guide3StepRules.COMPLETED
                        )
                    }
                    if (currentRoute != QingJiTab.Home.route) onBarTabSelected(QingJiTab.Home)
                },
                modifier = Modifier.padding(bottom = 104.dp)
            )
        }
    }

    // Spotlight 聚光引导：按路由触发，锚点在各页真实元素上注册。
    // 三步引导在场时让路不叠；完成集与 onboardingDone/版本标记独立。
    if (!com.qingji.app.domain.Guide3StepRules.shouldAutoShow(guideState)) {
        val spotlightGuide = when (currentRoute) {
            QingJiRoutes.AiConfig -> com.qingji.app.ui.guide.GuideId.AI_CONFIG
            QingJiRoutes.AiChat -> com.qingji.app.ui.guide.GuideId.AI_CHAT
            QingJiRoutes.FoodCalendar -> com.qingji.app.ui.guide.GuideId.FOOD_CALENDAR
            QingJiTab.Home.route -> com.qingji.app.ui.guide.GuideId.HOME
            QingJiTab.Progress.route -> com.qingji.app.ui.guide.GuideId.PROGRESS
            QingJiRoutes.Fasting -> com.qingji.app.ui.guide.GuideId.FASTING
            QingJiRoutes.TrainingCenter -> com.qingji.app.ui.guide.GuideId.TRAINING
            QingJiRoutes.Backup -> com.qingji.app.ui.guide.GuideId.BACKUP
            else -> null
        }
        if (spotlightGuide != null) {
            com.qingji.app.ui.guide.SpotlightGuideHost(guideId = spotlightGuide)
        }
    }

    // GitHub Star 引导：使用满 7 天且有记录才弹一次（判定 GitHubStarPromptRules，
    // 状态只存本机）。只在首页弹，成就庆祝和三步引导在场时让路，不叠弹窗。
    val starPromptStore = remember {
        com.qingji.app.data.prefs.GitHubStarPromptStore(context)
    }
    var showStarPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val today = com.qingji.app.domain.AppClock.today()
        val firstUse = starPromptStore.ensureFirstUseEpochDay(today.toEpochDay())
        val activeDates = appRepo.observeActiveDates().first()
        showStarPrompt = com.qingji.app.domain.GitHubStarPromptRules.shouldShow(
            todayEpochDay = today.toEpochDay(),
            firstUseEpochDay = firstUse,
            earliestRecordEpochDay = activeDates.minOrNull()?.toEpochDay(),
            hasRecord = activeDates.isNotEmpty(),
            state = starPromptStore.state,
            snoozeUntilEpochDay = starPromptStore.snoozeUntilEpochDay
        )
    }
    if (showStarPrompt &&
        currentRoute == QingJiTab.Home.route &&
        celebrationQueue.isEmpty() &&
        !com.qingji.app.domain.Guide3StepRules.shouldAutoShow(guideState)
    ) {
        com.qingji.app.ui.components.GitHubStarPromptDialog(
            onOpenRepo = {
                showStarPrompt = false
                try {
                    context.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(
                                com.qingji.app.domain.GitHubStarPromptRules.REPO_URL
                            )
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    starPromptStore.markDone()
                } catch (e: Exception) {
                    // 没浏览器打不开：记日志，7 天后再问，不把这次点击记成已完成
                    com.qingji.app.util.AppErrorLog.record(
                        "GitHubStar引导/打开仓库", "打开仓库失败", e
                    )
                    starPromptStore.snooze(
                        com.qingji.app.domain.AppClock.today().toEpochDay()
                    )
                }
            },
            onLater = {
                showStarPrompt = false
                starPromptStore.snooze(
                    com.qingji.app.domain.AppClock.today().toEpochDay()
                )
            },
            onNever = {
                showStarPrompt = false
                starPromptStore.markNever()
            }
        )
    }

    // 成就奖杯弹窗：队列逐枚弹，点「太棒了 / 下一枚」或点遮罩都进下一枚。
    celebrationQueue.firstOrNull()?.let { achievement ->
        com.qingji.app.ui.components.AchievementCelebrationDialog(
            achievement = achievement,
            remainingCount = celebrationQueue.size - 1,
            animationEnabled = settings.progressAnimation,
            onDismiss = { celebrationQueue = celebrationQueue.drop(1) }
        )
    }
}

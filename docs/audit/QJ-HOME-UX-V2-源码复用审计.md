# QJ-HOME-UX-V2 首页双模式重构 · 执行前源码审计

> 审计基线：`5e8ada3685ef96cb35c6f9dfdaa1668cb2fe7ec5`（已推送 GitHub `origin/main`）
> 仓库：`C:/qingji-git/QingJi-Android-phase2` ｜ 新分支：`feature/home-dual-display-mode`
> 审计时间：2026-12-08 ｜ 方式：直读当前源码 + 全仓库检索，不依赖旧报告

## 一、Git 与基线（工单 2.1）

| 项 | 实测 |
|---|---|
| 仓库实际路径 | `C:/qingji-git/QingJi-Android-phase2` |
| 审计时分支 | `feature/ui-theme-visual-rework`（已推送 main） |
| HEAD | `5e8ada3` |
| `git status --short` | **空**：无未提交修改、无未跟踪文件 |
| 版本 | `versionCode = 147`，`versionName = "1.4.7"` |
| 主业务库 | `AppDatabase version = 27` |
| 测试基线 | 1556 例 / 0 失败 / 0 错误 / 0 跳过（237 suites，2026-12-08 11:00） |

工作区干净，未执行任何 reset / checkout -- / clean / 删除文件；新建 `feature/home-dual-display-mode` 后再动手。

## 二、首页真实结构（工单 2.2）

### 2.1 组件与数据源

`HomeScreen.kt`（587 行）是首页唯一容器，`@Composable fun HomeScreen`（:90）。按渲染顺序：

| 顺序 | 组件 | 文件:行 | 展示内容 | 数据来源 |
|---|---|---|---|---|
| 1 | 日期标题 + 回到今天 + 连续天数 | `HomeScreen.kt:227-304` | `state.date`、profile 创建日 | `vm.uiState`（HomeViewModel）、`AppClock.today()` |
| 2 | `DateStrip` | `HomeSheets.kt:322`，调用于 `HomeScreen.kt:309` | 一周日期、选中态 | `state = HomeUiState`，`onSelect = vm::selectDate` |
| 3 | `TodaySummaryCard` | `HomeCards.kt:98`，调用于 `:316` | 今日剩余热量、营养、水杯、断食入口 | `HomeUiState`（totalKcal/Protein/Carb/Fat、waterMl、exerciseKcal）+ `QingJiSettings` |
| 4 | 今日记录标题 + AI 管家 | `HomeScreen.kt:343-381` | 餐次标题、AI 入口、工具入口 | `settings.showAiAnalysis`、`state.date` |
| 5 | `MealCard` × 4 | `HomeCards.kt`，调用于 `HomeScreen.kt:392` | 四餐记录、营养比例、左滑删除 | `state.logs.filter { mealType }` |
| 6 | `ExerciseWeekCard` | `HomeScreen.kt:414` | 本周运动消耗、账本明细 | `progressVm.exerciseMonth / exerciseLedger / trainingVm.sessions` |
| 7 | `TodayTrainingCard` | `HomeScreen.kt:427` | 当日训练安排 | `trainingVm.sessions.filter { it.date == today }`、`planVm.todayArrangement()` |
| 8 | `SleepSummaryCard` | `HomeSleepCard.kt`，调用于 `:436` | 昨晚睡眠与规律性 | Root 传入 `lastNightSleep` / `recentSleepNights`（`QingJiAppRoot.kt:503-519`，来自 `SleepViewModel`） |
| 9 | `SelfDisciplineQuickCard` | `HomeScreen.kt:445` | 自律目标快捷操作 | `selfDisciplineVm` |
| 10 | 悬浮快捷按钮 | `HomeScreen.kt:470` | 喝水/体重/拍照 | `settings.showQuickButtons` |
| 11 | 弹层 | `HomeScreen.kt:487/497/513` | 月历、饮水选择、饮水详情 | `MonthPickerSheet`、`QuickWaterSheet`、`AppBottomSheet` |

### 2.2 首页 UI State

`HomeUiState.kt`（25 行）包含：`date`、`profile`、`totalKcal`、`totalProtein`、`totalCarb`、`totalFat`、`waterMl`、`waterLogs`、`exerciseKcal`、`logs`。**已覆盖热量/营养/饮水三组数据，今日数据弹窗可直接复用，不需要新 ViewModel。**

### 2.3 关键风险点（如实记录，不在本工单改动）

1. `TodayTrainingCard` 用 `today = AppClock.today()` 过滤（`HomeScreen.kt:428`），不是 `state.date`。这是**既有行为**；工单要求「历史日期规则不得改变」，本次保持原样，只在审计报告标注。
2. 睡眠数据按 `SleepViewModel` 的既有日期归属规则（Root 传入），弹窗直接复用 `lastNightSleep`，**不自行按结束日期重算**。
3. 运动统计已走统一账本（`exerciseLedger` + `sessions`），弹窗只读同一份，不重新计算，避免 ExerciseLog 与 WorkoutSession 重复计入。
4. 连续天数用 `profile.createdAt` 与 `today` 计算（`:287-290`），与选中日期无关，保持不动。

## 三、数据来源对照表（工单 2.4）

| 数据模块 | 当前组件 | 数据来源 | 已有计算逻辑 | 可直接复用 | 目标位置 |
|---|---|---|---|---|---|
| 热量预算 | `TodaySummaryCard` | `HomeUiState.totalKcal/profile/exerciseKcal` + `ExerciseCompensation` | 是 | 是 | 今日数据 |
| 营养素 | `TodaySummaryCard` 左栏 | `HomeUiState.totalProtein/Carb/Fat` | 是 | 是 | 今日数据 |
| 饮水 | `TodaySummaryCard` 水杯 + `QuickWaterSheet` | `HomeUiState.waterMl/waterLogs` + `SettingsStore.waterGoalMl` | 是 | 是 | 今日数据 |
| 今日运动 | `ExerciseWeekCard` / `TodayTrainingCard` | `progressVm.exerciseMonth/exerciseLedger` + `trainingVm.sessions` | 是（统一账本） | 是 | 今日数据 |
| 睡眠 | `SleepSummaryCard` | Root 传入 `lastNightSleep/recentSleepNights` | 是 | 是 | 今日数据 |
| 体重 | 首页当前无；`WeightViewModel`/`MineViewModel`/`ProfileViewModel` 有 | `QingJiRepository.latestWeight()` | 是 | 是 | 今日数据（新增展示，复用查询） |
| 周统计 | `ExerciseWeekCard` | `progressVm` 同上 | 是 | 是 | 今日数据 |
| 训练计划 | `TodayTrainingCard` | `planVm.activePlan/activePlanDays/planExercises/todayArrangement()` | 是 | 是 | 今日数据 |

体重必须显示 `WeightLog.date` 实际记录日期；选中日期无记录时不得伪装成当天记录。

## 四、设置系统（工单 2.3）

| 项 | 真实实现 |
|---|---|
| 存储 | DataStore：`SettingsStore.kt:35` 的 `SettingsKeys`、`QingJiSettings`（:152）、`observe()`（:242）、`set()`（:329） |
| ViewModel | `SettingsViewModel.put(...)`，已有 `setShowAiAnalysis`、`setShowWaterCard`、`setThemeColor` 等同类 setter |
| 设置页 | `SettingsScreen.kt:247`「显示与交互」→ `:296`「首页布局」→ `DialogKind.CAT_HOME_LAYOUT`（:494） |
| 现有控件 | `ToggleDetailPage`（`settings/SettingsDetailPages.kt:222`）支持 `extra` 槽；`OptionDetailPage`（:160）为单选型 |
| 已有配置 | **没有**首页显示模式配置 |

**实施方式**：不新建页面/入口。在 `SettingsKeys` 加 `HOME_DISPLAY_MODE`（stringPreferencesKey `"home_display_mode"`），`QingJiSettings` 加 `homeDisplayMode: String = "FULL"`，`SettingsViewModel` 加 `setHomeDisplayMode(key)` 并做非法值回落；在现有「首页布局」页的 `extra` 槽放两个选项（完整 / 简洁）。**无 Room 迁移。**

## 五、日期传递链路（工单 6）

```
AppClock.today() → HomeViewModel.uiState.date
    → HomeScreen.state.date
        → DateStrip(onSelect = vm::selectDate)  ← 唯一日期状态
        → MealCard / state.logs（按日期过滤，expandKey 带日期）
        → TodaySummaryCard（按日期聚合）
        → HomeTodayDataSheet(selectedDate = state.date)  ← 新增，只读传入
```

弹窗内部**禁止** `LocalDate.now()`；副标题显示传入 `state.date` 的中文日期。历史/未来日期规则完全沿用现有 `HomeViewModel.selectDate`。

## 六、主题 Token 现状（工单 8.2）

V1 主题重构刚落地：`Color.kt` 的 `CardWhite` / `PageBackground` / `DividerColor` / `SurfaceElevated` / `SurfaceSheet` / `SurfaceInput` / `GradientStart|Middle|End` 均从 `AccentThemes.palette(key,dark)` 读取；`AppBottomSheet`（`AppDialogs.kt`）容器色为 `SurfaceSheet`，遮罩按深浅分级。新弹窗复用这些 Token，不写死 `Color.White` / 固定灰绿。

## 七、需要新增的文件（最小集）

| 文件 | 用途 |
|---|---|
| `ui/screen/home/HomeDisplayMode.kt` | `enum class HomeDisplayMode { FULL, SIMPLE }` + `fromKey()`（非法回落 FULL） |
| `ui/screen/home/HomeTodayDataSheet.kt` | 复用 `AppBottomSheet` 承载八组数据分区 |
| `docs/implementation/QJ-HOME-UX-V2-实施报告.md` | 交付报告 |
| 测试文件 | 设置持久化、双模式、卡片交互、日期一致性 |

不新增 UI State、Repository、ViewModel；`TodaySummaryCard` 只加一个外层点击回调参数。

## 八、实施前后页面结构对照

**实施前**：日历 → 今日剩余 → 四餐 → 周运动 → 今日训练 → 睡眠 → 自律 → 悬浮按钮。

**FULL**：日历 → 今日剩余（+整卡点击）→ 四餐 → 今日训练简要 → 睡眠简要 → 自律 → 悬浮按钮；周运动收进今日数据（仍保留原页面入口）。

**SIMPLE**：日历 → 今日剩余（+整卡点击）→ 四餐 → 悬浮按钮；训练/睡眠/自律/周运动收进今日数据与各自原有页面。

两种模式共用：同一 `DateStrip`、同一 `TodaySummaryCard`、同一 `HomeUiState`、同一 `HomeTodayDataSheet`、同一组 ViewModel；**不复制任何业务计算**。

## 九、可能影响现有功能的风险

1. 外层点击与卡片内部水杯/断食点击冲突 → 用 Compose 事件消费机制 + 回归测试验证；不改内部控件。
2. FULL 收纳 `ExerciseWeekCard` 后，确保「运动页」「进展页」仍可访问（首页 `onOpenExercise` 与导航 Tab 保留）。
3. SIMPLE 收纳 `SelfDisciplineQuickCard` 后，确保自律模块仍可从既有导航进入。
4. 弹窗体重查询若每次重组执行会造成重复数据库读 → 用 `LaunchedEffect(key)` 单次加载并缓存到局部 state。
5. 模式切换不应触发数据重载 → 模式只影响 `HomeScreen` 组合树，不进入任何 ViewModel 查询参数。

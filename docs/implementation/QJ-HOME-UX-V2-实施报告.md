# QJ-HOME-UX-V2 首页双模式重构 · 实施报告

> 结论先行：日历与「今日剩余」卡片内部**一行业务逻辑都没改**；双模式只控制次要组件是否渲染，新增的「今日数据」BottomSheet 只读首页传入的 `state.date` 和现有 ViewModel 数据，不重复计算。**真机视觉/交互验收 BLOCKED：adb 无设备，不伪造。**

## 1. 基线与分支

| 项 | 值 |
|---|---|
| 基线 | `5e8ada3`（已推送 `origin/main`） |
| 分支 | `feature/home-dual-display-mode` |
| 提交链 | `6c1dbf1` 审计 → `e9de99f` 设置 → `a187496` 代码/测试 → 报告提交 |
| 代码 HEAD | `a187496`（报告为其后紧邻提交） |
| 推送状态 | **未推送**（工单未要求），未合并 main，未发版 |

## 2. 实际修改文件清单

| 文件 | 修改原因 |
|---|---|
| `docs/audit/QJ-HOME-UX-V2-源码复用审计.md`（新） | 执行前审计：组件结构、数据来源、日期链路、风险点 |
| `data/prefs/SettingsStore.kt` | 新增 `home_display_mode` DataStore key 与 `QingJiSettings.homeDisplayMode`（默认 FULL，非法值回落） |
| `ui/screen/home/HomeDisplayMode.kt`（新） | FULL / SIMPLE 枚举与 `fromKey()` 安全回退 |
| `ui/viewmodel/SettingsViewModel.kt` | 新增 `setHomeDisplayMode()` |
| `ui/screen/SettingsScreen.kt` | 在现有「显示与交互 → 首页布局」页 extra 槽加两个模式选项 |
| `ui/screen/HomeCards.kt` | `TodaySummaryCard` 只加一个外层 `onOpenTodayData` 回调；内部文字/计算/样式/水杯/断食交互未动 |
| `ui/screen/home/HomeTodayDataSheet.kt`（新） | 八分区今日数据弹窗，复用现有数据 |
| `ui/screen/HomeScreen.kt` | 持有 `showTodayData`、计算 `displayMode`、按模式条件渲染次要组件、传入弹窗 |
| `app/src/test/java/com/qingji/app/ui/HomeDualModeTest.kt`（新） | 10 例接线回归（模式、保护点、日期、数据、主题） |

**没有修改**：日历组件 `DateStrip`、`HomeViewModel.selectDate`、热量公式 `ExerciseCompensation`、`AppDatabase`（仍 v27）、导航结构、其它业务模块。

## 3. 原有组件复用情况

| 复用项 | 复用方式 |
|---|---|
| `DateStrip`（`HomeSheets.kt:322`） | 两模式同一实例，调用与参数完全不变 |
| `TodaySummaryCard`（`HomeCards.kt:98`） | 两模式同一实例；只在最外层加 `Modifier.clickable` |
| `MealCard` 四餐 | 两模式都渲染，参数不变，左滑删除 V4 不受影响 |
| AI 管家 / 悬浮快捷按钮 | 两模式都保留，位置不变 |
| `TodayTrainingCard` / `SleepSummaryCard` / `SelfDisciplineQuickCard` | FULL 保留；SIMPLE 不渲染，功能仍可从原页面进入 |
| `AppBottomSheet` / `SectionCard` / `ThinProgressBar` | 今日数据弹窗直接复用，未引入新 UI 库 |
| `HomeUiState` / `ProgressViewModel` / `TrainingViewModel` / `TrainingPlanViewModel` / `SleepViewModel` / `WeightViewModel` | 弹窗只读现有流与现有查询，无新 Repository |

## 4. 双模式实现

`val displayMode = HomeDisplayMode.fromKey(settings.homeDisplayMode)` 只在 `HomeScreen` 组合期计算一次，仅用于一个 `if`：

- FULL：日历 → 今日剩余 → 四餐 → 今日训练 → 昨晚睡眠 → 自律快捷卡 → 悬浮按钮。
- SIMPLE：日历 → 今日剩余 → 四餐 → 悬浮按钮；训练/睡眠/自律/周统计收纳。

模式不进入任何 ViewModel 查询参数，不触发数据重载，不复制业务计算。周统计两种模式都不在首页重复展示，统一进入「今日数据」H 区。

## 5. 今日数据弹窗实现

点击 `TodaySummaryCard` 外层非交互区 → `showTodayData = true` → `HomeTodayDataSheet(selectedDate = state.date, ...)`。

内部按钮（水杯 `onClick = onCupClick`、断食 `.clickable`）由子控件消费事件，不触发外层弹窗；静态接线测试已锁定这一点，**真实点击手势待真机验收**。

八个分区：
A 热量预算（复用 `ExerciseCompensation.remainingWithBonus`，无 BMR/TDEE 字段时显示「档案暂无可靠数据」）；B 营养素（实际值 + profile 目标）；C 饮水（总量 + 逐笔）；D 今日运动（`ExerciseLog` 按 `selectedDate` 过滤 + 训练场次，注明统一账本不重复计入）；E 睡眠（用既有归属日期与原始起止时间）；F 体重（显示 `WeightLog.date` 实际日期，非当天则明确说明）；G 训练计划与实际完成（按 `selectedDate.dayOfWeek` 取计划日，明确「计划不计入完成量」）；H 周统计（以 `selectedDate` 所在周一~周日为范围）。

## 6. 设置与持久化

沿用 DataStore：`SettingsKeys.HOME_DISPLAY_MODE = stringPreferencesKey("home_display_mode")`，`QingJiSettings.homeDisplayMode = "FULL"`。读取时用 `takeIf { it == "FULL" || it == "SIMPLE" } ?: "FULL"` 处理非法值与老用户缺省。设置入口为现有「我的 → 设置 → 显示与交互 → 首页布局」，用该页已有的 `extra` 槽放两选项。**无 Room 迁移。**

## 7. 日期传递链路

```
AppClock.today() → HomeViewModel.uiState.date
  → DateStrip(onSelect = vm::selectDate)   ← 唯一日期状态
  → TodaySummaryCard → HomeTodayDataSheet(selectedDate = state.date)
  → ExerciseLog / WorkoutSession / TrainingPlanDay / SleepRecord 按同一日期过滤
```

弹窗副标题显示传入日期的中文日期；历史/未来日期规则完全沿用现有 `HomeViewModel.selectDate`。弹窗内没有取系统当天日期的代码。

## 8. 重复统计与数据风险处理

- 运动：只读 `progressVm.exerciseMonth` / `trainingVm.sessions`，不在弹窗里重新计算账本；带 `sourceId` 的力量日志与训练场次不重复计入。
- 睡眠：沿用 `SleepViewModel` 归属日期，不按结束时间重算跨午夜。
- 体重：每次打开弹窗读取一次 `WeightViewModel.latest()`（`LaunchedEffect(Unit)`），避免每次重组查库。
- 计划：`TrainingPlanDay` 按选中日期星期取，实际完成取同日 `WorkoutSession`，两者分开显示。
- 已知既有行为未改：`TodayTrainingCard` 首页仍用 `AppClock.today()` 过滤；工单要求历史日期规则不变，故本次不动。

## 9. 主题适配

弹窗复用 `AppBottomSheet`（容器 `SurfaceSheet`、遮罩按深浅分级）、`SectionCard`（`surface`）、`ThinProgressBar`（`progressTrack/Fill`）、`TextPrimary/Secondary/Tertiary`、`QingJiGreen`。没有写死 `Color.White`、固定灰或固定渐变。V1 主题系统下 20 套主题自动跟随。

## 10. 测试与构建

| 项 | 结果 |
|---|---|
| 新增测试 | `HomeDualModeTest` 10 例：模式回退、设置持久化、日历保护、卡片内部保护、共用组件、分发、日期、八分区、计划区分、主题 Token |
| 全量单测 | **1566 例 / 0 失败 / 0 错误 / 0 跳过**（238 suites） |
| Debug 构建 | BUILD SUCCESSFUL，`app-debug.apk` 47,814,894 B |
| Release 构建 | BUILD SUCCESSFUL，`app-release.apk` **20,586,685 B** |
| Release SHA-256 | `c0949bd8fc8cbbdec065d0163780dab724bfbc28b4fe89320bee659b721c849c` |

## 11. 真机验收（BLOCKED）

`adb devices` 无设备。工单第 12 章 6 个场景（完整模式、简洁模式、设置持久化、历史日期、卡片点击、主题视觉）**全部未执行**，不写「通过」。解除条件：接入设备后逐条过并截图。

## 12. 逐项验收清单

| 项 | 判定 | 说明 |
|---|---|---|
| 日历布局 / 日期选择 / 历史规则未改 | PASS | 静态接线断言；组件与 ViewModel 未改 |
| TodaySummaryCard 内容未变 | PASS | 只加外层 clickable；热量公式、水杯、断食实参未变 |
| 饮水 +100/+200/+300 不误触发弹窗 | 未验证 | 子控件消费事件，静态断言锁定；需真机点击 |
| 完整/简洁默认与切换 | PASS | 枚举与 DataStore 逻辑测试 |
| 两模式共用核心组件 | PASS | 静态断言：日历/今日剩余/弹窗各只有一处 |
| 被收纳功能仍可访问 | PASS | 今日数据 H 区 + 原有运动/睡眠/体重/训练/进展页面 |
| 弹窗日期跟随选中日期 | PASS | 参数直传 `state.date`，无系统当天调用 |
| 热量/营养/饮水/运动/睡眠/体重/计划/周统计 | PASS（数据接线） | 八分区全在，复用现有计算；数值正确性需真机核 |
| 训练计划不计入完成 | PASS | 分区明确分开显示 |
| 不重复统计运动 | PASS | 复用统一账本数据源 |
| 主题 Token 复用 | PASS | 无写死白色/固定色 |
| 真机视觉与交互 | **未验证** | 无设备 |
| Debug / Release 构建 | PASS | 见第 10 节 |

## 13. 未完成事项与已知风险

1. 真机 6 场景未验，尤其「点击卡片空白区打开弹窗、点饮水按钮不误触发」只做了静态接线锁定。
2. `TodayTrainingCard` 用 `AppClock.today()` 的既有行为未改（工单要求规则不变）；历史日期下该卡仍显示今天的训练，若后续要改应单开工单。
3. 体重读取是打开弹窗时一次性查库，不是 Flow；弹窗开着时外部新增体重不会实时刷新（关闭重开即可）。
4. AI 推荐与 Proposal 机制未触碰，弹窗只读展示。

## 14. Git

分支 `feature/home-dual-display-mode`，代码 HEAD `a187496`，报告为随后提交；**未推送**（工单未要求），未合并 main，未发版。

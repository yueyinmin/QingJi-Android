# QJ-THEME-DESIGN-SYSTEM-EDGE-TO-EDGE-V2 · 阶段 A 审计报告

时间：2026-12-07 21:35 ｜ 分支：`feature/theme-design-system-edge-to-edge-v2` ｜ 基线：`021980a`（V1 审计 `f944901`）｜ 只读审计

## 一句话结论

主题状态单一来源已具备（`QingJiThemeState`），Material3 ColorScheme 已存在；问题集中在：**语义 Token 不全、功能色容器未分离、系统栏图标色写死浅色、首页渐变靠负 offset、6 处硬编码白底、Widget 与 App 色板各自维护**。本轮在现有机制上补齐，不建立第二套主题状态、不重写 NavHost、不批量替换颜色。

## P0（本轮必须修）

| # | 问题 | 证据 |
|---|---|---|
| P0-1 | 系统栏图标色写死浅色模式 | `res/values/themes.xml`：`windowLightStatusBar=true`；无 `values-night/themes.xml`；Compose 侧无 `WindowInsetsControllerCompat`。切深色后状态栏图标不可见 |
| P0-2 | 首页渐变依赖负 offset 补状态栏 | `HomeScreen.kt:193` `.offset(y=-statusBarTop)` + `:194` `height(250.dp)`，与 Scaffold insets 互相补偿 |
| P0-3 | Root Scaffold 无背景层/内容层分离 | `QingJiAppRoot.kt:342` `containerColor = PageBackground`（非 Transparent），状态栏背后衔接依赖页面各自处理 |
| P0-4 | 6 处硬编码白底 | `AiAnalysisScreen.kt:118,201`、`HomeCards.kt:829,947`、`ProgressChartCards.kt:250`、`AddRecordSheet.kt:175`、`VoiceRecordScreen.kt:334` |
| P0-5 | 固定浅色功能色未主题适配 | `Color.kt:106-121` `WarnOrange`/`DangerRed`/`NormalGreen`/`DeleteActionBg·Icon·Text` 均为固定 `val`；`MultiColor` 全对象固定值；`FastingBackground`/`StreakBackground=#FFF3DF` 深色下过亮 |
| P0-6 | 语义 Token 缺失 | 无 `SurfaceInput`/`SurfaceDialog`/`SurfaceSheet`/`SurfaceSecondary`/`TextTertiary`/`TextDisabled`/`BorderSubtle`/`BorderFocused`/`SuccessContainer` 等 |
| P0-7 | Material3 ColorScheme 不完整 | `Theme.kt:25-61` 缺 `tertiary`/`surfaceContainer*` 等 8 个角色，公共 Material 组件可能回退默认白 |

## P1（本轮尽量修）

| # | 问题 | 证据 |
|---|---|---|
| P1-1 | Widget 色板独立维护且与 App 不一致 | `WidgetTheme.kt` LIGHT/DARK 硬编码值与 `Color.kt`、`AccentThemes` 不同（如 green `0xFF0E7A5F` vs `0xFF1F8A70`） |
| P1-2 | Insets 疑似重复 | Root 悬浮款 `:377` navigationBars padding + BottomBar 悬浮款 `:263` `navigationBarsPadding()`；无真机无法确认是否双算 |
| P1-3 | 无 IME insets | 全项目无 `imePadding()`，键盘弹出风险待真机 |
| P1-4 | 引导页刚修过（021980a）需回归 | 已改 `CardWhite`，纳入回归测试 |

## P2（记录不修）

| # | 问题 | 说明 |
|---|---|---|
| P2-1 | `Color.White` 95 处 | 多数为按钮前景/图标色，正确；不做批量替换 |
| P2-2 | `Color(0xFFD64545)` 9 处 | 危险红前景，保留亮度，仅补深色容器 |
| P2-3 | 图片/图表颜色 | 按工单 E3 保持自然，不加滤镜 |

## 主题状态来源确认

- 唯一来源：`QingJiThemeState.darkMode` / `accentKey`（`Color.kt:23-38`），由 `QingJiTheme` 的 `SideEffect` 写入。
- 所有页面通过 `Color.kt` getter 读取，getter 读 State → 自动重组。✅ 单一机制。
- `MaterialTheme.colorScheme` 由 `Theme.kt` 的 lightScheme/darkScheme 构建，与全局 State 同步（同一 `dark` 变量）。✅ 无双源。

## Insets 所有权现状

| 层 | 处理 | 风险 |
|---|---|---|
| MainActivity | `enableEdgeToEdge()` 唯一一处 | ✅ |
| Root Scaffold | 默认 `contentWindowInsets`（systemBars），`innerPadding` 拆四边使用 | 默认 + 手动可能有叠加 |
| Root 悬浮款 | 额外 `navigationBars.asPaddingValues()` 取 bottom | 与 BottomBar 内 padding 可能双算 |
| BottomBar 经典款 | `navigationBarsPadding()` 一处 | 合理 |
| BottomBar 悬浮款 | `navigationBarsPadding()` + 22dp bottom | 合理，但与 Root 叠加风险 |
| HomeScreen | 接收 `statusBarTop` 做负 offset | P0-2 |

## 审计限制

- `adb devices` 为空 → 真机视觉验收无法执行，报告如实标注。
- 不做批量颜色替换；每处保留/迁移都在实施报告中分类说明。

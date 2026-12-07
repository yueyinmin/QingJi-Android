# QJ-THEME-EDGE-TO-EDGE-V1 · 阶段 A 只读审计报告

审计时间：2026-12-07 21:30 ｜ 审计人：木木 ｜ 性质：**只读，未改任何代码**

## 一句话结论

主题系统已有单一机制（`QingJiThemeState` + getter，`Color.kt`），Edge-to-Edge 已在 `MainActivity` 启用；问题是**语义色不全（多个固定浅色未随主题变）+ 部分页面硬编码白底 + Root 无系统栏图标色控制 + Insets 处理分散**。改造应在这套现有机制上补齐，不另起主题管理、不重写 NavHost、不批量替换颜色。基线：`fix/onboarding-icon-theme-ui-2026-12-07` / `021980a`，工作区干净。

## 1. Git 基线

| 项 | 值 |
|---|---|
| 当前分支 | `fix/onboarding-icon-theme-ui-2026-12-07` |
| HEAD | `021980a`（夜间引导/图标/主题色修复） |
| 上游提交 | `d1a6d6e`(报告) → `5e2f31e`(V4 引擎) → `822f398`(V3) |
| 工作区 | 干净 |
| 建议新分支 | `feature/theme-edge-to-edge-v1`，从 `021980a` 切出（保留 V4 + UI 修复成果） |
| 推送状态 | 本地分支，未推 main；本轮默认不推送 |

## 2. 系统栏与 Edge-to-Edge 现状

| 检查项 | 实测结果 | 判断 |
|---|---|---|
| `enableEdgeToEdge()` | `MainActivity.kt:50` 已调用，且是唯一一处 | ✅ 保留 |
| 重复系统栏配置 | 全项目只有这一处 | ✅ 无重复 |
| 系统栏图标明暗控制 | **无** `WindowInsetsControllerCompat` / `isAppearanceLightStatusBars` 相关代码 | ❌ 缺失（工单 C1 核心） |
| 依赖 XML 决定图标色 | 存在 `themes.xml` 等传统配置，但 enableEdgeToEdge 后 Compose 侧未接管 | ⚠️ 需评估 |
| Scaffold `contentWindowInsets` | 未显式设置，走默认 systemBars | ⚠️ 与页面手动 padding 可能重复 |
| Scaffold `containerColor` | `QingJiAppRoot.kt:342` = `PageBackground`（非 Transparent） | ⚠️ 不符合工单建议的背景层/内容层分离 |
| Root 背景覆盖状态栏背后 | Box(fillMaxSize) 无显式 background；Scaffold 自带 PageBackground，覆盖到状态栏下（因 EdgeToEdge） | ⚠️ 部分满足 |
| `statusBarsPadding` 手动应用 | 全项目 0 处（Root 用 `WindowInsets.statusBars.getTop` 读高度传给首页） | ✅ 无重复 |
| `navigationBarsPadding` 手动应用 | BottomBar 经典款 `:226`、悬浮款 `:263` 各一处；Root 悬浮款 `:377` 又加一次 | ⚠️ 需确认是否叠加 |
| `innerPadding` 使用 | Root `:370-380` 正确拆 start/top/end/bottom，悬浮款 bottom 改用 navigationBars | ⚠️ 与 Scaffold 默认 insets 可能重复 |
| IME Insets | 无显式 `imePadding()` | ⚠️ 键盘弹出风险，待真机确认 |
| 底部悬浮导航手势区 | 悬浮款已有 navigationBarsPadding + 22dp 底距 | ✅ 基本合理 |

## 3. 主题系统现状

| 项 | 实测 |
|---|---|
| 主题机制 | `QingJiThemeState.darkMode`/`accentKey`（`Color.kt:23-38`）两个全局 State；`QingJiTheme` 用 `SideEffect` 写入；所有颜色 getter 读 State → 自动重组。**单一机制** |
| Material3 ColorScheme | `Theme.kt:25-61` lightScheme/darkScheme 已定义，primary/background/surface 等映射现有语义色 |
| 主题色（accent） | `AccentThemes.kt` 8 套，含浅/深/软三色 + 营养素色 + dock 色 |
| 语义色现状 | 已有：`PageBackground` / `CardWhite` / `TextPrimary` / `TextSecondary` / `DividerColor` / `QingJiGreen*`（深浅感知） |
| 缺失的语义色 | **输入框背景、Dialog 背景、BottomSheet 背景、二级卡片、三级文字、禁用文字、focus 边框、success/info、四餐深色容器、删除区深色、警告深色** |
| 固定浅色未适配 | `WarnOrange` / `DangerRed` / `NormalGreen` / `DeleteActionBg/Icon/Text`（`Color.kt:106-121`）均为 `val` 固定值；`MultiColor` 全对象 20+ 色固定值 |
| 不符合工单的部分 | 功能色应"深色下调整为低明度容器"而非灰化；当前 MultiColor 前景色在深色底仍够亮，但**背景色（FastingBackground/StreakBackground = #FFF3DF）在深色下过亮** |

## 4. 硬编码颜色排查

| 类别 | 数量 | 影响较大的遗漏点 |
|---|---:|---|
| 文件含 `Color.White`/`Color(0xFF` | 64 个文件 | 详见下方 |
| `Color.White` 出现 | 95 处 | 多为按钮文字/图标色（正确），少数为白底（问题） |
| `Color.Black` 出现 | 6 处 | 多为遮罩，需逐个判断 |
| `Color(0xFFD64545)` | 9 处 | 删除危险红（固定亮度，深色下过亮） |
| `Color(0xFFFFFFFF)` | 3 处 | 白底风险 |
| 硬编码白底（背景用途） | 6 处 | `AiAnalysisScreen.kt:118,201`、`HomeCards.kt:829,947`、`ProgressChartCards.kt:250`、`AddRecordSheet.kt:175`、`VoiceRecordScreen.kt:334` |

**分类结论**（工单要求不能批量替换）：
- 前景文字/图标白 → 保留（深色上正好）
- 固定功能色前景（MultiColor 前景）→ 保留，仅补深色容器映射
- 白底容器（上表 6 处）→ 改为 `CardWhite` 语义色
- 危险红/删除红 → 补深色 variant
- 图片蒙层/遮罩黑 → 保留

## 5. 首页渐变现状

| 项 | 实测 |
|---|---|
| 渐变代码 | `HomeScreen.kt:190-202` `Box.offset(y=-statusBarTop).height(250.dp) + Brush.verticalGradient([QingJiGreenLight, QingJiGreenLight.copy(0.45f), PageBackground])` |
| 品牌渐变 | ✅ 存在，必须保留 |
| 断层根因 | 渐变起点在状态栏下方 0dp 处（Root 给 top padding），再用负 offset 往上画回状态栏；若 statusBarTop 读数为 0 或 Scaffold 未消耗，会出现断层 |
| 工单建议 | 移除负偏移，背景从屏幕顶部连续绘制；但必须保证状态栏背后仍有色，不能简单删 |

## 6. 改造范围建议（请主人确认）

### 纳入本轮（P0）
1. **系统栏图标色**：`MainActivity` 用 `WindowInsetsControllerCompat` 按 `QingJiThemeState.darkMode` 动态切换 status/navigation bar 图标明暗；保留 `enableEdgeToEdge()`。
2. **补语义色**：在 `Color.kt` 现有机制上新增 `SurfaceInput` / `SurfaceDialog` / `SurfaceSheet` / `SurfaceSecondary` / `TextTertiary` / `TextDisabled` / `Border` / `Success` / `Info` 等 getter（深浅双值）；`MultiColor` 补深色容器映射（新增 `BreakfastBg/LunchBg/...` getter，不改前景色）。
3. **修 6 处硬编码白底** → `CardWhite`/语义色。
4. **删除区/警告色深色适配**：`DeleteActionBg/Icon/Text`、`WarnOrange`、`DangerRed` 改 getter。
5. **首页渐变连续**：保留渐变，把负 offset 改为 Root 背景层统一绘制（或安全保留负 offset 但确保状态栏有色），不破坏热量卡布局。
6. **Root 背景层/内容层分离**：Scaffold `containerColor = Color.Transparent`，外层 Box 加 `PageBackground`；保留 NavHost/路由/转场/底栏/弹层不动。

### 谨慎处理（需真机，本轮只做最小安全改动）
- Insets 重复：Root 悬浮款 `navigationBars.asPaddingValues()` + BottomBar 内 `navigationBarsPadding()` 可能双算。改前需真机验证；无设备时保持现状并标记"待真机确认"。
- IME insets：无显式 `imePadding()`，不在本轮盲加，标记真机验收项。

### 不纳入（工单禁止）
- 不改 NavHost 结构、不动路由、不改底栏业务、不改首页卡片顺序、不动业务功能。
- 不批量替换 95 处 `Color.White`（多数是正确的前景色）。
- 不引入第二套主题管理机制。
- 不把深色模式做成纯黑。

## 7. 验收限制

- `adb devices` 为空 → 无法真机验收；工单阶段 E 的系统栏、滚动、键盘、弹窗、BottomSheet 等项目**只能由主人真机完成**，报告如实写"未执行"。
- 自动化只能覆盖：语义色 getter 深浅值、主题状态切换、系统栏配置逻辑（纯函数）、无重复 Insets 的源码断言。视觉结果不虚报。

## 8. 输出物

- 本报告：`docs/audit/QJ-THEME-EDGE-TO-EDGE-V1-审计报告.md`
- 确认后进入阶段 B/C/D 实施，最终报告：`docs/reports/QJ-THEME-EDGE-TO-EDGE-V1-实施报告.md`

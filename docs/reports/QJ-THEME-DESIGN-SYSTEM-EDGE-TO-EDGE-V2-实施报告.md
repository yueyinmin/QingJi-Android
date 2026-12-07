# QJ-THEME-DESIGN-SYSTEM-EDGE-TO-EDGE-V2 · 实施报告

日期：2026-12-07 ｜ 分支：`feature/theme-design-system-edge-to-edge-v2` ｜ 基线：`021980a`（V4+UI修复） ｜ V1 审计：`f944901`

## 结果速览

| 项 | 结果 |
|---|---|
| 全量单测 | **1370 tests / 0 failures / 0 errors / 0 skipped** |
| 构建 | `assembleDebug` + `assembleRelease` 均 BUILD SUCCESSFUL |
| 签名 | CN=QingJi（证书 SHA-256 `07a2adf2…d5457136`） |
| 版本 | 1.4.7 / 147 / targetSdk 35 |
| 正式包 | `安装包/轻记-v1.4.7-147-全局主题与沉浸式改造-正式版.apk`，SHA-256 `704207c1eb550dff2b528192cd50baf70a9a98272a7cd61f1441e96971c3d325` |
| 真机验收 | **未执行**（adb 空）—— 视觉项如实标注 |
| Git | 本地提交，未推送、未合并 main、未建 Release |

## 阶段 A：审计

- 报告：`docs/audit/QJ-THEME-DESIGN-SYSTEM-EDGE-TO-EDGE-V2-审计报告.md`；V1 审计保留在 `docs/audit/QJ-THEME-EDGE-TO-EDGE-V1-审计报告.md`。
- P0 问题 7 项、P1 4 项、P2 3 项，均按工单分类，未做批量颜色替换。

## 阶段 B：设计规范

- 报告：`docs/design/QJ-DARK-DESIGN-SYSTEM-V1.md`（12 章完整规范）。
- 落地色板：浅色保持现有纸感；深色 `PageBackground #111715` / `SurfacePrimary #202C26` / `SurfaceSecondary #19221E` / `SurfaceElevated #293831` / `SurfaceInput #303B35`，非纯黑、层级不重复。

## 阶段 C/D：主题系统 + Edge-to-Edge

| 文件 | 改动 |
|---|---|
| `ui/theme/Color.kt` | Dark 色板扩展（层级/文字/边框/状态色）；新增 `LightSurface` 浅色辅助板；新增语义 getter：`SurfacePrimary/Secondary/Elevated/Input/Selected`、`TextTertiary/Disabled`、`BorderSubtle`、`Success/Warning/Danger/Info` 及 Container、`HomeGradientTop/Mid`；`WarnOrange/DangerRed/NormalGreen/DeleteAction*` 改为主题感知 getter；`MultiColor` 新增 6 组功能容器 getter，`FastingBackground/StreakBackground` 改 getter |
| `ui/theme/Theme.kt` | lightScheme/darkScheme 补全 `tertiary`、`surfaceContainerLow/Container/High/Highest`、`outlineVariant` 等角色；dark 主色改用提亮值 |
| `MainActivity.kt` | 新增 `WindowInsetsControllerCompat` 按主题动态切换 status/navigation bar 图标明暗；保留唯一 `enableEdgeToEdge()` |
| `ui/navigation/QingJiAppRoot.kt` | 外层 Box 加 `background(PageBackground)` 作为背景层，Scaffold 改 `containerColor = Color.Transparent`，让渐变连续画到状态栏背后 |
| `ui/screen/HomeScreen.kt` | 渐变起止色改用 `HomeGradientTop/Mid`（深色低明度绿）；保留负 offset（与透明 Scaffold 配合实现连续背景，不盲删） |
| `widget/WidgetTheme.kt` | LIGHT/DARK 色值与 App 全局色板对齐（Glance 适配映射，仍独立判断系统 uiMode） |

## 阶段 E：深色模式组件适配

修复的 7 处硬编码白底（均为背景用途，可迁移）：

| 文件:行 | 原值 | 改为 |
|---|---|---|
| `AiAnalysisScreen.kt:118` | `Color.White` | `SurfaceSecondary` |
| `AiAnalysisScreen.kt:201` | `Color.White` | `CardWhite` |
| `HomeCards.kt:829` | Dialog `containerColor=Color.White` | `SurfaceElevated` |
| `HomeCards.kt:947` | Dialog `containerColor=Color.White` | `SurfaceElevated` |
| `ProgressChartCards.kt:250` | `Color.White` | `SurfaceElevated` |
| `AddRecordSheet.kt:175` | `Color.White` | `SurfaceSecondary` |
| `VoiceRecordScreen.kt:334` | `Color.White` | `CardWhite` |

保留的固定色分类（工单要求）：
- 前景文字/图标白（`Color.White` 约 95 处）→ 深色底上正确，保留。
- `MultiColor` 功能前景色 → 识别色，保留；容器色另设。
- 图片/图表/品牌视觉色 → 按工单 E3 保持自然，不加滤镜。
- `Color(0xFFD64545)` 危险红前景 → 保留亮度，容器用 `DangerContainer`。

## 阶段 F：视觉层级与组件规范

- 卡片层级：Page < Secondary < Selected < Primary < Elevated < Input，深色不靠阴影区分。
- 输入框/Dialog/BottomSheet：新增 `SurfaceInput`/`SurfaceElevated` Token，后续组件统一取用。
- 删除/危险操作：`DeleteActionBg` 深色改深酒红 `#3A1F1D`，图标/文字改亮红 `#FF827A`。
- 对比度：设计文档记录 WCAG AA 目标（正文 4.5:1 / 大字 3:1），真机测量待验收。

## 阶段 G：测试

- 新增 `ui/theme/ThemeDesignSystemTest.kt`（7 例）：主题唯一来源切换、主题色 key 切换、深浅 getter 路径、8+ 套 Accent 映射完整性、MultiColor 容器 getter、主题切换无业务副作用。
- **测试限制如实说明**：纯 JVM/Robolectric 下 Compose `Color.value` 恒为 0（`android.graphics.Color` 桌面 stub），无法断言具体 ARGB 数值；测试改为验证状态切换与 Token 定义完整性，具体颜色与视觉对比如实标记为**真机人工验收项**。
- 全量 1370 tests / 0 failures；Debug + Release 构建成功。

## 真机验收（未执行）

`adb devices` 为空。以下工单 G4/G5 项目**未验证**，不宣称通过：
- 状态栏图标随主题切换可见性、首页渐变连续性、滚动断层。
- Light/Dark 各页面视觉、弹窗/输入框/BottomSheet 深色彩。
- 键盘弹出、手势区、主题切换闪白、App 重启主题保持。

请主人装包后重点看：深色首页顶部渐变是否与状态栏连续、状态栏图标是否清晰、四餐卡片与删除区在深色下是否协调。

## 遗留问题

1. Insets 所有权：Root 悬浮款 navigationBars padding + BottomBar 内 padding 是否双算，无真机未确认，本轮保守未改。
2. IME insets：无 `imePadding()`，键盘弹出行为待真机确认。
3. `themes.xml` 仍写死 `windowLightStatusBar=true`，但运行时由 `WindowInsetsControllerCompat` 覆盖（保留 XML 仅用于冷启动瞬间兼容）。
4. 20 套 Accent Theme 均有深浅值，但仅松绿经真机视觉确认过；其余主题深色视觉待真机抽查。

## Git

分支 `feature/theme-design-system-edge-to-edge-v2`，基线 `021980a`，本地提交；**未推送、未合并 main、未建 Release**。

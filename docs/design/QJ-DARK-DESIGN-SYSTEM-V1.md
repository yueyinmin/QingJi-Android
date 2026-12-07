# 轻记 QingJi · 全局视觉设计系统 V1

版本：V1 ｜ 日期：2026-12-07 ｜ 工单：QJ-THEME-DESIGN-SYSTEM-EDGE-TO-EDGE-V2

## 1. 设计原则

- 浅色：柔和、清爽、纸感、低饱和 —— 保持轻记原有视觉，不重做。
- 深色：深色、温润、层次清晰、低刺激 —— **不是纯黑开发者工具**，卡片分层靠颜色 + 细边框，不只靠阴影。
- 品牌：保留松绿主题色与首页顶部绿色渐变；多主题色 8 套都支持深浅。
- 功能：早餐橙 / 午餐绿 / 晚餐蓝 / 加餐紫 / 喝水蓝 / 断食橙的识别色保留，容器色另设深色映射。
- 信息优先：数据和操作优先于装饰。
- 一致性：同类组件（卡片/输入框/弹窗/按钮）在所有页面使用统一 Token。

## 2. 色板（实际落地值）

### Light（保持现有）

| Token | 值 | 说明 |
|---|---|---|
| PageBackground | `#F3F3F6` | 页面底 |
| SurfacePrimary | `#FFFFFF` | 一级卡片 |
| SurfaceSecondary | `#F7F7F5` | 次级容器/输入框 |
| SurfaceElevated | `#FFFFFF` | 弹窗/BottomSheet |
| TextPrimary | `#263B33` | 主文字 |
| TextSecondary | `#9AA8A1` | 次文字 |
| DividerColor | `#EEF0F0` | 分割线 |
| BrandPrimary | `#1F8A70` | 松绿主色 |

### Dark（本轮落地）

| Token | 值 | 说明 |
|---|---|---|
| PageBackground | `#111715` | 页面底，非纯黑 |
| SurfacePrimary | `#202C26` | 一级卡片 |
| SurfaceSecondary | `#19221E` | 次级容器 |
| SurfaceElevated | `#293831` | 弹窗/BottomSheet |
| SurfaceInput | `#303B35` | 输入框 |
| SurfaceSelected | `#172923` | 选中态容器 |
| TextPrimary | `#F0F5F2` | 主文字 |
| TextSecondary | `#B4C2BA` | 次文字 |
| TextTertiary | `#899990` | 三级文字 |
| TextDisabled | `#64736B` | 禁用文字 |
| DividerColor | `#344039` | 分割线 |
| BorderSubtle | `#2B3832` | 细边框 |
| BrandPrimary | `#4DBB9B` | 深色提亮绿 |

> 深色亮度层级：Page(最暗) < Secondary < Selected < Primary < Elevated < Input。不同层级不重复用同一色。

## 3. 语义 Token 清单

页面/容器：`PageBackground`、`SurfacePrimary`、`SurfaceSecondary`、`SurfaceElevated`、`SurfaceInput`、`SurfaceSelected`、`SurfaceDisabled`

文字：`TextPrimary`、`TextSecondary`、`TextTertiary`、`TextDisabled`、`TextOnPrimary`、`TextOnAccent`

边框：`DividerColor`、`BorderSubtle`、`BorderDefault`、`BorderFocused`

品牌：`BrandPrimary`(=QingJiGreen)、`BrandPrimaryContainer`(=QingJiGreenLight)、`BrandPrimaryPressed`(=QingJiGreenDark)、`BrandOnPrimary`

功能状态：`Success`、`SuccessContainer`、`Warning`、`WarningContainer`、`Danger`、`DangerContainer`、`Info`、`InfoContainer`

交互：`Overlay`、`Scrim`

删除操作（专用）：`DeleteActionBg`、`DeleteActionIcon`、`DeleteActionText`

## 4. 品牌色规则

- 8 套 AccentThemes（松绿/海蓝/黛紫/暖橙/樱粉/珊瑚红/靛蓝/青碧）均已有 lightMain/lightDark/lightSoft + darkMain/darkDark/darkSoft 三套值。
- 深色下主色提亮（如松绿 `#1F8A70` → `#4DBB9B`），确保按钮文字、进度条、小图标清晰。
- 主题色只管主按钮、选中态、进度条、顶部渐变、周历方块；功能识别色由 MultiColor 负责。

## 5. 功能色与容器色映射（前景保留，新增深色容器）

| 功能 | 前景（深/浅共用） | 深色容器 |
|---|---|---|
| 早餐 | `#F5A623` | `#3A2D18` |
| 午餐 | `#299D76` | `#173329` |
| 晚餐 | `#5B8DEF` | `#1C2C44` |
| 加餐 | `#9B8AFB` | `#2B2645` |
| 喝水 | `#4FA9C9` | `#16303A` |
| 断食/连续 | `#E0803A` | `#3A2A18` |
| 成功 | `#3CBF6E` | `#173327` |
| 警告 | `#F5A623` | `#3A2D18` |
| 危险/删除 | `#E5544B` → 深 `#FF827A` | `#3A1F1D` |

前景色不随主题变（靠亮度已能在深色底识别），容器色单独适配；图标、文字、背景各取不同角色，不让一套颜色同时承担三者。

## 6. 文字层级

- 一级（标题/数据）：`TextPrimary` 17–28sp SemiBold/Bold
- 二级（说明/标签）：`TextSecondary` 12–15sp
- 三级（占位符/辅助）：`TextTertiary` 11–12sp
- 禁用：`TextDisabled`
- 主按钮上文字：`TextOnPrimary`（深色模式主按钮用深色文字 `Color(0xFF10251F)`）

## 7. 圆角/间距/卡片

- 卡片圆角：`Dimens.CardCorner=16dp`；列表项 `Dimens.ItemCorner=10dp`；小胶囊 `Dimens.TinyCorner`。
- 卡片间距：8/10/12dp（沿用现有）。
- 深色卡片：不用强阴影，用 `SurfacePrimary` + `BorderSubtle` 1dp 细边框分层。

## 8. Material 3 角色映射

| M3 角色 | Light | Dark |
|---|---|---|
| primary / onPrimary | Brand / White | Brand亮 / `#10251F` |
| primaryContainer / onPrimaryContainer | BrandSoft / BrandDark | BrandSoft深 / Brand亮 |
| secondary / onSecondary | BrandDark / White | BrandDark / `#10251F` |
| tertiary / onTertiary | MultiColor.Lunch / White | MultiColor.Lunch / `#10251F` |
| background / onBackground | PageBackground / TextPrimary | 同左（深色值） |
| surface / onSurface | SurfacePrimary / TextPrimary | 同左 |
| surfaceVariant / onSurfaceVariant | SurfaceSecondary / TextSecondary | 同左 |
| surfaceContainerLow/Container/High/Highest | PageBackground / SurfaceSecondary / SurfacePrimary / SurfaceElevated | 同左（深色值） |
| outline / outlineVariant | DividerColor | 同左 |
| error / onError | Danger / White | Danger亮 / White |

## 9. 公共组件主题规范

- 卡片：`SurfacePrimary` + `Dimens.CardCorner`；次级内容 `SurfaceSecondary`。
- 输入框：`SurfaceInput` 背景 + `BorderDefault` 边框 + `TextPrimary` 输入 + `TextTertiary` 占位 + `BorderFocused` 聚焦。
- Dialog / BottomSheet：`SurfaceElevated` + `TextPrimary`/`TextSecondary` + `DividerColor`。
- 危险操作：`DangerContainer` 背景 + `Danger` 图标/文字，禁止大面积鲜红。
- 底部导航：`SurfacePrimary`（深色下 `BorderSubtle` 顶边）+ 系统手势区自然衔接。

## 10. 无障碍对比度

- 正文/背景 ≥ 4.5:1；大号文字 ≥ 3:1；重要图标与交互边界 ≥ 3:1。
- 禁用文字按禁用规则处理，不影响关键信息理解。
- Light / Dark 两套都需检查。

## 11. 新增页面约束

新增 UI 必须：
1. 从本 Token 取色，不写死 `Color.White`/固定浅色背景。
2. 深浅两套都在设计评审中确认。
3. 功能色用前景 + 容器分离写法。
4. 仅在确有视觉资源需求时使用固定色，并在代码注释标明分类。

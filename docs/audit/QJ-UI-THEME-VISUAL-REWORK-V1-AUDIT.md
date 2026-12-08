# QJ-UI-THEME-VISUAL-REWORK-V1 全仓库主题审计

> 审计基线：`origin/main` = `5bdf779762d5916e204cf6a5ad38db49fc537e3a`（2026-12-07，执行时重新 fetch，未使用过期 SHA）
> 工作分支：`feature/ui-theme-visual-rework`（从上述 main 新建）
> 审计方式：直接读取本仓库源码 + 全仓库正则扫描，不依赖截图与旧报告
> 审计时间：2026-12-08

## 一、结论先行

用户判断成立：**项目已有多主题系统，但只覆盖主色/深浅/营养素，页面背景、卡片、弹窗、分隔线、输入框、导航没有跟随主题。**

三条根因均已定位到具体代码：

1. `Color.kt` 的 `PageBackground`、`CardWhite`、`TextPrimary`、`TextSecondary`、`DividerColor` 只读 `Light`/`Dark` 固定色，完全不读 `accentKey`。
2. `Theme.kt` 的 `lightScheme()` / `darkScheme()` 用 `Light.Page` / `Dark.Page` / `Light.Card` / `Dark.Card` 固定值，MaterialTheme 与自定义 Token 不是同一来源。
3. `Theme.kt` 用 `SideEffect` 写 `QingJiThemeState`，**首帧必然使用上一主题的颜色**，切换时会出现旧色残留/跳变。

顶部渐变不是硬编码绿色：`HomeScreen.kt:196` 用 `QingJiGreenLight`（当前主题 soft）+ `QingJiGreenLight.copy(alpha=0.45f)` + `PageBackground`。「选天青却看到绿」的直接原因是第 3 条时序问题：首帧仍是上一套主题（多为松绿）。

## 二、现有 20 套主题（全部保留，不删不改名）

`green` 松绿、`blue` 海蓝、`purple` 黛紫、`orange` 暖橙、`pink` 樱粉、`coral` 珊瑚红、`indigo` 靛蓝、`teal` 青碧、`amber` 琥珀、`rose` 玫红、`charcoal` 墨黑、`sky` 天青、`grass` 草绿、`lilac` 丁香、`bronze` 青铜、`peach` 蜜桃、`steel` 钢蓝、`olive` 橄榄、`rouge` 胭脂、`slate` 青灰。

`AccentThemes.Spec` 现有字段：`key/label`、`lightMain/lightDark/lightSoft`、`darkMain/darkDark/darkSoft`、`macroProtein/macroCarb/macroFat`、`dockSoft/dockContent`。
**缺失**：页面背景、顶部背景、标准/浮层/次级/选中/输入/导航/弹窗/弹层容器、文字三档、分隔线三档、描边、禁用容器、进度轨道/填充、焦点、顶部渐变三档。

## 三、固定色与主题入口现状

| 文件 | 现状 | 影响 |
|---|---|---|
| `ui/theme/AccentThemes.kt`（222 行） | 只有主色三档 + 营养素 + dock 专用色 | 20 套主题只改按钮和选中，容器不变 |
| `ui/theme/Color.kt`（179 行） | `Light.Page/Text/Divider`、`Dark.Page/Text/Divider` 固定；`Dark.Page=#121416`、`Dark.Card=#1E2124`、`Dark.Divider=#2C3136` | 深色模式脏灰/灰绿，卡片与页面层次弱 |
| `ui/theme/Theme.kt`（139 行） | `lightScheme()/darkScheme()` 用固定 Light/Dark；`SideEffect` 写主题状态 | MaterialTheme 与自定义 Token 不一致；首帧旧色 |
| `ui/components/AppDialogs.kt`（213 行） | `AppDialog` / `AppBottomSheet` 的 `containerColor = CardWhite` | 改 CardWhite getter 即可覆盖，但弹层专用色仍需独立 Token |
| `ui/components/Common.kt`（172 行） | `SectionCard` 用 `CardWhite`；进度轨道用 `DividerColor` | 同上，需补 surfaceElevated/surfaceInput/progressTrack 等 |

## 四、全仓库硬编码扫描（436 个 Kotlin 文件）

| 模式 | 次数 | 文件数 | 处理策略 |
|---|---:|---:|---|
| `Color.White` | 96 | 48 | 绝大多数是「主色按钮上的白字」或「选中态白字」，**保留**；仅白色容器逐处改（见下表） |
| `Color.Black` | 6 | 5 | 遮罩/图片叠加，按语义保留或改主题遮罩 |
| `Color(0x…)` | 151 | 31 | 44 处在 `Color.kt` 的 `MultiColor`（固定语义色，保留）；其余逐处审查 |
| `CardWhite` | 212 | 67 | 改 getter 指向 Palette.surface，页面无需逐个改 |
| `PageBackground` | 218 | 78 | 改 getter 指向 Palette.pageBackground |
| `DividerColor` | 118 | 39 | 改 getter 指向 Palette.divider |
| `containerColor` | 20 | 14 | 逐处核对是否固定白/灰 |
| `background(` | 508 | 119 | 大部分已用 Token，少数白色容器需改 |
| `HorizontalDivider` | 1 | 1 | 改主题色 |
| `border(` | 6 | 6 | 改 outline Token |
| `AlertDialog` | 22 | 10 | 逐处统一 containerColor / 文字色 |
| `ModalBottomSheet` | 42 | 12 | 逐处统一 surfaceSheet |
| `TextFieldDefaults.colors` | 9 | 8 | 统一 surfaceInput / 聚焦主色 |
| `OutlinedTextFieldDefaults.colors` | 3 | 3 | 同上 |

### 4.1 必须处理的白色容器（App 内 8 处）

| 文件:行 | 现状 |
|---|---|
| `screen/AiAnalysisScreen.kt:118` | `.background(Color.White)` |
| `screen/AiAnalysisScreen.kt:201` | `.background(Color.White)` |
| `screen/HomeCards.kt:821` | `containerColor = Color.White` |
| `screen/HomeCards.kt:939` | `containerColor = Color.White` |
| `screen/ProgressChartCards.kt:250` | `.background(Color.White)` |
| `screen/record/AddRecordSheet.kt:175` | `.background(Color.White)` |
| `screen/record/VoiceRecordScreen.kt:334` | `.background(Color.White)` |
| `screen/record/AddRecordSheet.kt:152` | `.background(Color.White.copy(alpha=0.24f))` —— 渐变半透白，改用主题浮层色 |

`widget/WidgetSpec.kt`、`widget/WidgetTheme.kt` 的白色卡片属于**桌面小组件独立渲染**，不随 App 主题切换，按工单第 14 章保持不变。

### 4.2 允许保留的固定色（分类 D/E/F）

- 主色胶囊/按钮上的白字：`AppDialogs.kt:129/186`、`Common.kt:133`、`ExerciseWheelPickers.kt:330`、`AiConfigScreen.kt:409` 等。
- `MultiColor` 的固定语义色：喝水蓝、四餐橙绿蓝紫、断食橙等（工单第 11 章明确允许）。
- 状态语义色：`WarnOrange`、`DangerRed`、`NormalGreen`、删除操作红。
- 图片、插画、品牌资源颜色。

## 五、弹窗/弹层/输入框入口清单（需逐处核对）

- 公共组件：`AppDialogs.kt`（`AppBottomSheet`、`AppDialog`）
- 直接调用 `ModalBottomSheet`：`ExerciseWheelPickers.kt:169/258`、`MonthPickerSheet.kt`、`SleepScreen.kt`、训练相关页面等 12 个文件
- 直接调用 `AlertDialog`：10 个文件
- 输入框：`TextFieldDefaults.colors` 8 个文件、`OutlinedTextFieldDefaults.colors` 3 个文件
- 工单点名的页面均存在固定色入口：`HomeSheets.kt`、`AddRecordSheet.kt`、`FoodRecordSheet.kt`、`SleepScreen.kt`、`TrainingComponents.kt`、`TrainingPlanScreens.kt`、`ProgressCardManagerSheet.kt`、`UpdateNoticeDialog.kt`、`RecordConfirm.kt`、`ExercisePickerScreen.kt`、`ImageRecordScreen.kt`、`CustomFoodLibraryScreen.kt`、`SelfDisciplineComponents.kt`

## 六、顶部渐变与状态时序

- 渐变位置：`HomeScreen.kt:190-204`，`Brush.verticalGradient(QingJiGreenLight, QingJiGreenLight.copy(alpha=0.45f), PageBackground)`。
- 未发现 `remember` 缓存旧颜色（全仓库检索 `remember{}` 中的颜色引用，命中的都是状态变量与紧接着的背景调用）。
- 真正问题在 `Theme.kt:79-82` 的 `SideEffect`：它在组合提交后才写 `QingJiThemeState`，因此首帧使用上一主题；必须改为组合期按 `dark/accentKey` 同步写入且仅在值变化时写。

## 七、审计结论对实施路径的约束

1. **必须改 getter 源头**：`Color.kt` 的旧入口保留名称，但全部从 Palette 读取；这样 212+218+118 处引用一次改完，且不破坏现有 API。
2. **MaterialTheme 与 Token 同源**：`Theme.kt` 的 ColorScheme 必须从同一 Palette 取色，禁止两套颜色并存。
3. **禁止全局替换 `Color.White`**：只处理 8 处白色容器，其余白字保留。
4. **深色背景统一算法生成**：低饱和冷灰基底 + 少量主题色相，保证 20 套主题都清透、不脏灰绿；浅色用近白 + 轻微主题染色。
5. **渐变必须从主题主色生成**：天青取蓝青色系，不得再因时序问题显示松绿。
6. **不做无关业务重构**：不动 Room、AI、饮食/运动/睡眠/体重逻辑、导航结构、小组件独立渲染。

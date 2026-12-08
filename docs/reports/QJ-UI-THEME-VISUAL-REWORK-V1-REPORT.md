# QJ-UI-THEME-VISUAL-REWORK-V1 实施报告

> 结论先行：**20 套主题从「只换按钮颜色」升级为「40 套完整 Palette」**，页面、卡片、弹窗、弹层、输入框、分隔线、导航、渐变全部走同一套颜色来源。用户反馈的「天青却看到绿」「深色脏灰」「白色分隔线扎眼」三项根因已定位并修复。**真机视觉验收 BLOCKED：当前 `adb devices` 无设备，不伪报。**

## 1. 基线与分支

| 项 | 值 |
|---|---|
| 基线 | `origin/main` = `5bdf779762d5916e204cf6a5ad38db49fc537e3a`（执行时重新 fetch，未使用过期 SHA） |
| 分支 | `feature/ui-theme-visual-rework`（从上述 main 新建，未提交 main） |
| 提交链 | `6956b46` 审计 → `efe2679` Palette → `6d345a6` 全局接线 → `e2a04aa` 渐变/时序 → `f7d57a0` 测试/Gallery |
| 最终 HEAD | `f7d57a0` |
| 工作区 | 未推送、未合并 main、未发版 |

## 2. 根因与修复

| 根因 | 证据 | 修复 |
|---|---|---|
| 背景/卡片/文字/分隔线不读 accentKey | `Color.kt` 旧 getter 只读 `Light`/`Dark` | 旧入口保留名称，getter 全部改读 `AccentThemes.palette(key,dark)`；212 `CardWhite` + 218 `PageBackground` + 118 `DividerColor` 处引用一次覆盖 |
| MaterialTheme 与自定义 Token 两套色 | `Theme.kt` 用 `Light.Page`/`Dark.Card` 固定值 | `schemeFor(key,dark)` 与自定义 Token 共用同一 Palette |
| 首帧旧色（选天青先画松绿） | `Theme.kt` 用 `SideEffect` 在提交后才写主题 State | 改为组合期 `remember(dark,accentKey)` 同步，仅在值变化时写 |
| 顶部渐变颜色来源 | `HomeScreen.kt:196` 用 `QingJiGreenLight` + 固定 alpha | 改由 `GradientStart/Middle/End` 生成，天青为蓝青色相 |
| 8 处白色容器 | 审计扫描 | 全部改为 `SurfaceElevated`/`SurfaceSheet`/`CardWhite`；回归测试锁死 |

## 3. Palette 体系

`ThemePalette.kt` 为每套主题 × 深浅生成 30 个 Token：

- 页面与容器：`pageBackground`、`pageBackgroundTop`、`surface`、`surfaceElevated`、`surfaceVariant`、`surfaceSelected`、`surfaceInput`、`surfaceNavigation`、`surfaceDialog`、`surfaceSheet`
- 文字：`textPrimary`、`textSecondary`、`textTertiary`、`textOnPrimary`、`textOnAccent`
- 边界：`divider`、`dividerStrong`、`outline`、`outlineVariant`、`disabledContainer`
- 品牌状态：`primary`、`primaryDark`、`primarySoft`、`selected`、`progressTrack`、`progressFill`、`focusIndicator`
- 渐变：`gradientStart`、`gradientMiddle`、`gradientEnd`

生成原则：深色用「70% 冷灰相 + 30% 主题色相」的低饱和基底（松绿不会把整页染成灰绿，天青偏蓝青）；浅色用主题色相轻微染色（饱和度 ≤ 0.09）的近白背景。按 `key+dark` 缓存，不重复计算。

## 4. 全局接线清单（25 个文件）

| 类别 | 文件 |
|---|---|
| 主题内核 | `theme/ThemePalette.kt`（新）、`theme/AccentThemes.kt`、`theme/Color.kt`、`theme/Theme.kt` |
| 公共组件 | `components/AppDialogs.kt`、`components/Common.kt`、`components/FormWidgets.kt`、`navigation/BottomBar.kt` |
| 弹层/记录 | `screen/HomeSheets.kt`（原 CardWhite 已随主题）、`record/AddRecordSheet.kt`、`record/RecordConfirm.kt`、`record/ImageRecordScreen.kt`、`record/VoiceRecordScreen.kt`、`food/FoodRecordSheet.kt` |
| 页面卡片 | `screen/HomeCards.kt`、`screen/HomeScreen.kt`、`screen/AiAnalysisScreen.kt`、`screen/ProgressChartCards.kt`、`selfdiscipline/SelfDisciplineComponents.kt`、`ExercisePickerScreen.kt`、`CustomFoodLibraryScreen.kt`、`CalorieConverterScreen.kt` |
| 入口与调试 | `MainActivity.kt`、`ui/debug/ThemeGallery.kt`（新） |
| 测试 | `theme/ThemePaletteTest.kt`（新）、`theme/HardcodedWhiteBackgroundTest.kt`（新） |

Diff 合计 **25 文件 / +980 / -105**。

## 5. 硬编码颜色审计清单

| 模式 | 次数 | 文件数 | 处理 |
|---|---:|---:|---|
| `Color.White` | 96 | 48 | 白字保留；8 处白容器已改，回归扫描 0 违规 |
| `Color(0x…)` | 151 | 31 | 44 处 `MultiColor` 固定语义色保留；其余逐处审查 |
| `CardWhite` | 212 | 67 | getter 改走 Palette.surface |
| `PageBackground` | 218 | 78 | getter 改走 Palette.pageBackground |
| `DividerColor` | 118 | 39 | getter 改走 Palette.divider |
| `containerColor` | 20 | 14 | 白色容器已清，其余跟随主题 |
| `AlertDialog` / `ModalBottomSheet` | 22 / 42 | 10 / 12 | 公共组件已用主题 Token；其余未指定容器色的走 MaterialTheme（同源） |
| 输入框 colors | 12 | 11 | 11 处容器改 `surfaceInput`，聚焦边框改主题主色 |

`widget/WidgetSpec.kt`、`widget/WidgetTheme.kt` 的白色卡片是桌面小组件独立渲染，按工单第 14 章保持不动。

## 6. 20 套主题 × 深浅模式验收清单

单元测试对 **40 种组合**逐一校验：Token 完整不透明、卡片与页面层次、深色低饱和、主文字对比度 ≥ 4.5、次级文字 ≥ 4.0、分隔线对比度 1.05~2.2、渐变终点=页面背景。下表「单元」指这些断言全部通过；「视觉」因无设备未验。

| 主题 key | 名称 | 浅色单元 | 浅色视觉 | 深色单元 | 深色视觉 |
|---|---|---|---|---|---|
| green | 松绿 | PASS | 未验 | PASS | 未验 |
| blue | 海蓝 | PASS | 未验 | PASS | 未验 |
| purple | 黛紫 | PASS | 未验 | PASS | 未验 |
| orange | 暖橙 | PASS | 未验 | PASS | 未验 |
| pink | 樱粉 | PASS | 未验 | PASS | 未验 |
| coral | 珊瑚红 | PASS | 未验 | PASS | 未验 |
| indigo | 靛蓝 | PASS | 未验 | PASS | 未验 |
| teal | 青碧 | PASS | 未验 | PASS | 未验 |
| amber | 琥珀 | PASS | 未验 | PASS | 未验 |
| rose | 玫红 | PASS | 未验 | PASS | 未验 |
| charcoal | 墨黑 | PASS | 未验 | PASS | 未验 |
| sky | 天青 | PASS | 未验 | PASS | 未验 |
| grass | 草绿 | PASS | 未验 | PASS | 未验 |
| lilac | 丁香 | PASS | 未验 | PASS | 未验 |
| bronze | 青铜 | PASS | 未验 | PASS | 未验 |
| peach | 蜜桃 | PASS | 未验 | PASS | 未验 |
| steel | 钢蓝 | PASS | 未验 | PASS | 未验 |
| olive | 橄榄 | PASS | 未验 | PASS | 未验 |
| rouge | 胭脂 | PASS | 未验 | PASS | 未验 |
| slate | 青灰 | PASS | 未验 | PASS | 未验 |

**不允许用少量截图代替 40 组合验收**，因此视觉列全部如实标「未验」。可复现方式见第 9 节。

## 7. Theme Gallery（Debug-only）

`ui/debug/ThemeGallery.kt`：横向滚动 20 个主题 chip + 深浅切换，展示渐变、标准卡片、浮层卡片、次级容器、选中容器、弹窗、BottomSheet、导航栏、输入框、分隔线、进度条、主/次/禁用按钮、三档文字。

正式版 `BuildConfig.DEBUG=false`，**没有任何用户入口**。Debug 包复现：

```bash
adb shell am start -n com.qingji.app/.MainActivity --ez theme_gallery true
```

## 8. 测试与构建

| 项 | 结果 |
|---|---|
| 全量单测 | **1371 例 / 0 失败 / 0 错误 / 0 跳过**（213 个测试类，解析 XML 统计） |
| 主题包测试 | 14 例全绿（Palette 12 + 白色容器回归 2） |
| Debug 构建 | BUILD SUCCESSFUL，`app-debug.apk` **45,868,382 B** |
| Release 构建 | BUILD SUCCESSFUL，`app-release.apk` **20,458,681 B** |
| Release SHA-256 | `2ced287d800ef0ac3af6a3f670877caec953a09059a6e818e8563663ccb14e04` |
| Debug SHA-256 | `b1ed7d58a1c047cd70672981507db8ddf40720f7baf7086393967829e14f625c` |
| 包体积对比 | V6.0 基线 20,504,765 B → 20,458,681 B，**减少 46,084 B（-0.22%）**，未新增依赖 |

## 9. 真机验收（BLOCKED）

`adb devices` 输出只有 `List of devices attached`，**无连接设备**。未做真机截图、未做滚动/弹窗/切换/重启持久化验证。解除条件：接入 Android 设备后按工单第 16 章 10 项逐条过，截图存 `文档/验收截图/`。

## 10. 最终验收标准对照

| 标准 | 判定 | 依据 |
|---|---|---|
| 20 套主题全部保留 | PASS | `AccentThemes.ALL` 20 key 不删不改名，测试断言 |
| 所有主题有完整 Palette | PASS | 40 组合 × 30 Token 完整性测试 |
| 深色卡片不脏灰脏绿 | PARTIAL | 算法与低饱和测试通过；真机视觉未验 |
| 天青顶部不再偏绿 | PARTIAL | 色相测试通过（蓝青 180~220°）；真机视觉未验 |
| 卡片与页面层次清晰 | PASS | 明度差测试 + 深色卡片 L 0.105→0.210 |
| 白色分隔线已处理 | PASS | DividerColor 走主题 + 回归扫描 |
| 白色弹窗背景已处理 | PASS | `surfaceDialog`/`surfaceSheet` + 白容器扫描 0 违规 |
| BottomSheet 跟随主题 | PASS | `surfaceSheet` + 深浅分级遮罩 |
| 输入框跟随主题 | PASS | 11 处 `surfaceInput` + 聚焦主色 |
| 日期时间选择器跟随主题 | PARTIAL | 容器走主题 Token，真机交互未验 |
| 底部导航跟随主题 | PASS | `surfaceNavigation`；选中态沿用主题主色 |
| 所有页面跟随切换 | PASS | 旧 getter 源头改造 + 8 处白容器清除；回归扫描 |
| 浅色模式未破坏 | PASS | 40 组合对比度测试，浅色 0.945/0.992 分层 |
| 20 × 2 全部验证 | PARTIAL | 单元 40 组合通过；视觉 40 组合未验 |
| 无旧颜色残留 | PARTIAL | 组合期同步修复；真机未验 |
| 无白屏/颜色闪烁 | PARTIAL | 同上 |
| 测试通过 | PASS | 1371/0/0/0 |
| Debug / Release 构建通过 | PASS | 本次实测 |
| 交付文档完整 | PASS | 审计报告 + 本报告 + 验收清单 + 审计清单 + 文件列表 + 构建/测试证据 |

**无 FAIL**。PARTIAL 与 BLOCKED 的原因统一是「无真机，视觉与持久化无法验证」，没有用截图或推断替代。

## 11. 禁止事项遵守情况

未只改天青；未删主题；未统一成蓝色；未全局正则替换 `Color.White`；未只改首页；未只改主题文件而不检查页面；MaterialTheme 与硬编码颜色都处理；未大量加边框造层次；未重构无关业务模块；未改变功能行为；真机限制如实说明；未用少量截图代替 40 组合；未合并 main、未发版。

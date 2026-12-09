# QJ-UI-VISUAL-FIX-V3 实施报告

- 基线：`8f5bb52`（用户确认的 UI V3 基线，01 工单 PASS WITH RISKS）
- 性质：视觉修复，不重做产品；未 commit / push / merge
- 完成时间：2026-12-09 13:5x

## 1. 审计结论

主题系统为 20 套主题 × 深浅两态；深色页面背景原为 `Color.Black`，卡片为极暗灰；顶部栏 `PageTopBar` 已用 `PageBackground`，浅色主题未受影响。首页 FULL/SIMPLE、ExerciseWeekCard、今日数据面板均存在，E 阶段已接三源去重。

## 2. 修改文件

| 文件 | 改动 |
| :--- | :--- |
| `ui/theme/ThemePalette.kt` | 深色页面背景从 `Color.Black` 改为深炭灰 token；重排页面/普通卡片/抬升卡片三层亮度 |
| `ui/components/FormWidgets.kt` | 更新 PageTopBar 注释口径（OLED 纯黑 → 深炭灰），实现不变 |
| `test/.../ui/theme/ThemePaletteTest.kt` | 从硬编码 `Color.Black` 断言改为亮度区间 + 层级关系 + 对比度语义断言，未删测试 |
| `test/.../ui/TopBarSeamlessTest.kt` | 从锁死 `.background(PageBackground)` 字符串改为「引用页面背景 token + 不使用卡片色背景」语义断言，未删测试 |

## 3. 深色层级表

| 层级 | 原值 | 新值 | 说明 |
| :--- | :--- | :--- | :--- |
| 页面背景 / 顶部 | `Color.Black` (0) | `hsl(base, 0.10f, 0.055f)` | 柔和深炭灰，不再纯黑 |
| 普通卡片 surface | 0.210 | 0.105 | 比页面亮一档，克制分离 |
| 抬升卡片 elevated | 0.250 | 0.145 | 比普通卡片再亮一档 |
| 变体 / 导航 | 0.150 / 0.140 | 0.080 / 0.085 | 更贴近页面 |
| 渐变终点 | 页面黑 | 页面深炭灰 | 仍与页面同源，避免灰带 |

`base = 0.72×205 + 0.28×主题色相`，20 套主题各自保留冷灰倾向；文字、强调色、分割线未改。

## 4. 测试与验证

定向测试：`ThemePaletteTest` / `TopBarSeamlessTest` / `HomeDualModeTest` / `NutritionMatchTest` / `AiRecognitionQualityTest` 全绿（本工单与 AI V2 共用一次定向运行）。全量测试与构建见工单 04 集成验收报告。

## 5. 未验证 / 风险

- 真机浅色/深色切换、天青主题观感、状态栏连续性、页面切换黑块/残影：**NOT VERIFIED**（无设备）。
- 亮度和层级依据来自现有 token 系统与测试约束，不是真机视觉标定；若真机观感仍偏暗/偏亮，可只调 `page` 与 `surface` 的 lightness，不动架构。
- `Motion.kt` 已审计，本次未发现可复现的动画缺陷，未做无关改动。

## 6. 结论

代码层完成，未破坏双模式与 A–F 能力；真机观感待验收。

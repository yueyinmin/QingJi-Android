# QJ-NEXT-E 首页双模式与交互体验 · 实施报告

- 工单：`QJ-NEXT-E-HOME-UX`
- 分支：`feature/qj-next-e-home-ux`
- 基线：`317d5dc`（含 C/D 遗留接线修复）
- 真机 / 截图：**BLOCKED**

## 1. Gate 执行

| Gate | 结果 |
| :--- | :--- |
| Gate 0 | 工作区 clean，从 `317d5dc` 切独立分支 |
| Gate 1 | `docs/audit/QJ-NEXT-E-首页交互基线审计.md` |
| Gate 2 | `docs/design/QJ-NEXT-E-首页交互补齐设计.md` |
| Gate 3 | 见 §2 |
| Gate 4 | 全量单测 + Debug/Release 构建（见最终验证记录） |
| Gate 5 | 本报告 |

## 2. 交付内容

双模式（FULL/SIMPLE）、DataStore 持久化、非法值回退、今日数据中心弹窗、OLED/顶栏连续背景均已在 A 基线落地。本阶段只做差距补齐：

1. **运动三源去重接入弹窗**：`HomeTodayDataSheet` 把当天 `ExerciseLog` / `WorkoutSession`（含 HC 来源）统一映射成 `ExerciseRecord`，调用 D 阶段 `ExerciseThreeSourceDeduplicator.dedupe()`；只显示主导记录，折叠数如实提示，不重复计入。
2. **睡眠回退标注**：所选日期没有睡眠记录时，明确写「显示最近一次记录（日期）」，不把别的日期伪装成当日。
3. **测试同步**：`HomeDualModeTest` 的源码断言改为新的三源去重口径。

## 3. 红线保持

- 日历标题 / 周历 / 左右切换 / 日期选择 / 历史判断：零改动。
- `TodaySummaryCard` 内部内容与交互：零改动。
- 未新增首页右上角设置齿轮、未新增底部导航、未新建独立设置页。
- 颜色继续用主题 Token，未写死纯白或刺眼分隔线。

## 4. 数据库影响

无。不新增 Entity、不改 version、不写 Migration。

## 5. BLOCKED / 风险

- 真机点击热区、FULL/SIMPLE 快速切换、历史日期切换、天青主题、滚动流畅性、截图：无设备，整组 BLOCKED。
- 三源 30 分钟重叠窗口是 D 阶段既定启发式，本阶段只是复用，未改规则。
- 分支未推送、未合并 main、未发版。

# QJ-NEXT-E 首页双模式与交互体验 · 只读审计

- 工单：`QJ-NEXT-E-HOME-UX`；基线 `317d5dc`；分支 `feature/qj-next-e-home-ux`
- 时间：2026-12-09 12:2x（Gate 1，只读）

## 1. 四态总览

| 项 | 已完成 | 部分完成 | 未完成 | 风险 |
| :--- | :--- | :--- | :--- | :--- |
| FULL / SIMPLE 双模式 | 主体已在 A 基线落地：设置开关、DataStore 持久化、非法值回退、两模式共用弹窗 | — | — | 真机无验收 → BLOCKED |
| 今日数据中心 | 日期绑定 selectedDate、两模式共用、体重显示真实记录日期 | 运动段把 `ExerciseLog` 与 `WorkoutSession/HC` 分两行列出 | 三源去重规则未接进弹窗 | 同一次运动可能显示两次，与 D 阶段去重口径不一致 |
| 日历 / TodaySummaryCard 红线 | 现有实现未改日历与卡片内部逻辑；非交互区点击打开弹窗 | — | — | 需真机确认点击热区不被水杯/断食吞掉 |
| 主题 Token | OLED / 顶栏已在 A 基线完成 | 弹窗内少量颜色直引主题常量，未见写死白 | — | 天青主题需真机看 |
| 性能 | 列表项稳定 key 已在既有实现中 | — | 无真机基线 | 滚动/重组无实测 |

## 2. 源码证据

| 检查点 | 结论 | 证据 |
| :--- | :--- | :--- |
| 枚举与默认值 | 完成：`HomeDisplayMode.fromKey()` + 默认 FULL | `HomeScreen.kt:162`；`SettingsViewModel.kt:191` |
| 日期绑定 | 完成：弹窗直接收 `state.date`，内部不取系统当天 | `HomeScreen.kt:599-602`；`HomeTodayDataSheet.kt:49-85` |
| 体重真实日期 | 完成：非当日测量标注真实日期 | `HomeTodayDataSheet.kt:191-195` |
| 运动三源 | **缺口**：dayLogs 与 daySessions 分别 forEach 展示 | `HomeTodayDataSheet.kt:82-83`、`:141-153` |
| 睡眠归属 | 完成：按归属日期；但无匹配时回退到传入的 `sleep`，需明确标注 | `HomeTodayDataSheet.kt:84`、`:163-169` |
| 真机 | **BLOCKED**（无设备） | 交接包验证记录 |

## 3. Gate 2 结论

1. 不重做双模式；本阶段只补「今日数据中心」运动三源去重与睡眠回退标注。
2. 三源去重直接复用 D 阶段 `ExerciseThreeSourceDeduplicator`，不在 UI 另写规则。
3. 动态列表使用稳定 key；不新增导航入口、不改日历与 `TodaySummaryCard` 内部。
4. 真机截图 / 点击热区 / 主题：BLOCKED。

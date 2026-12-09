# QJ-NEXT-E 首页交互补齐设计（Gate 2）

- 基线 `317d5dc`；分支 `feature/qj-next-e-home-ux`
- 依据 `docs/audit/QJ-NEXT-E-首页交互基线审计.md`

## 1. 范围

双模式主体已在 A 基线落地，本阶段**只做差距补齐**，不重写 `HomeScreen` / `HomeCards` / 日历 / `TodaySummaryCard`。

## 2. 修改清单

| 文件 | 改动 |
| :--- | :--- |
| `ui/screen/home/HomeTodayDataSheet.kt` | 运动段改为复用 `ExerciseThreeSourceDeduplicator.dedupe()`；只显示主导记录，显示折叠条数；睡眠回退时明确标注「显示最近一次记录」 |
| `test/.../ui/HomeTodayDataSheetDedupeTest.kt` | 纯函数验证三源折叠逻辑（不依赖 Compose） |

## 3. 数据库影响

无。不新增 Entity、不改 version、不写 Migration。

## 4. 三源映射

| 来源 | 映射 |
| :--- | :--- |
| `ExerciseLog`（手动） | `MANUAL_LOG`，起点 createdAt，终点 createdAt + minutes*60000 |
| `WorkoutSession` 且 source=HEALTH_CONNECT | `HEALTH_CONNECT` |
| 其它 `WorkoutSession` | `WORKOUT_SESSION` |

30 分钟重叠窗口内只保留优先级最高的一条；`dropped` 只用于提示，不参与展示与求和。

## 5. 不改动红线

- 日历标题 / 周历 / 左右切换 / 日期选择 / 历史判断：零改动。
- `TodaySummaryCard` 内部内容与交互：零改动。
- 不新增首页右上角齿轮、不新增底部导航、不新建独立设置页。
- 颜色继续用主题 Token，不写死白色 / 灰分隔线。

## 6. BLOCKED

真机点击热区、FULL/SIMPLE 切换、天青主题、滚动流畅性、截图：无设备，整组 BLOCKED。

# QJ-NEXT-B 统一健康数据中心 · 实施报告

- 工单：`QJ-NEXT-B-HEALTH-DATA`
- 分支：`feature/qj-next-b-health-data`
- 基线：`0367b2d`（A 阶段 + 遗留修复完成后）
- 完成时间：2026-12-09 11:07
- 真机 / OPPO / 真实模型：BLOCKED（无设备）

## 1. Gate 执行

| Gate | 结果 |
| :--- | :--- |
| Gate 0 | 通过：工作区 clean，从 `0367b2d` 切独立分支 |
| Gate 1 | `docs/audit/QJ-NEXT-B-健康数据基线审计.md` |
| Gate 2 | `docs/design/QJ-NEXT-B-健康数据V6.2-设计.md` |
| Gate 3 | 见 §2 |
| Gate 4 | 1584 单测全绿，Debug/Release 构建通过 |
| Gate 5 | 本报告 |

## 2. 交付内容

| 项 | 实现 |
| :--- | :--- |
| B1 指标补齐 | `VitalSummary` / `VitalPoint` / `BloodPressurePoint`；`getVitalSummary()` 合并本地画像、体重体脂与 HC 身高/体脂/血压/血氧。血压保留收缩压+舒张压双值；HC 身高米→厘米只在 Domain 做一次；未授权返回 UNSUPPORTED，不编造 |
| B2 完整度 | `MetricCoverage` / `CompletenessSummary` / `getCompleteness()`；日级（步数/饮水/营养/心率）、夜级（睡眠）、周期（体重/体脂按周窗口）分开算；旧 `completeness` 语义保留，注释明示「不是医学健康评分」 |
| B3 冲突 | `HealthDataResult.conflicts`（默认空，向后兼容）；`HealthDataDeduplicator.findConflicts()` 保留原始值、来源与选择依据；阈值 20% 为启发式，报告里如实标注；禁止 `max()` 取大值 |
| B4 HC/OPPO | 可用性已由 `HealthConnectManager` 走官方 SDK 状态 API；新增 `HealthConnectPermissionState` 三态（GRANTED / REVOKED_OR_MISSING / UNAVAILABLE），「已授权但无数据」由查询结果 MISSING 表达 |
| B5 时间范围 | `HealthDataTimeRange` 已是唯一入口；补 DST/366 天/跨午夜边界测试，不改规则 |

## 3. 数据库影响

无。不新增 Entity、不改 Room version、不写 Migration、`app/schemas/` 不变。

## 4. 验证

| 项 | 结果 |
| :--- | :--- |
| 新增 B 单测 | **7/7 通过**（`HealthDataV62Test`） |
| 全量单测 | **1584 / 0 失败 / 0 错误 / 0 跳过**（242 suites） |
| 全量构建 | `assembleDebug` / `assembleRelease` 通过 |
| Release APK | **20,619,453 B**，SHA-256 `c0d0cba4e1c335eae3bf3ec2c1cac55559ae0ca16c2279c25bd30e6e0996fafd` |
| 真机 / OPPO / 撤权重授权 / 进程恢复 | **BLOCKED** |

验证过程中 `BackupExportScopeTest` 因 v10 新增两段导致顶层键断言过期，已同步更新；`TrainingViewModelB112Test` 首轮全量失败、复跑通过，属既有 flaky，未改动其逻辑。

## 5. 未完成 / 风险

- OPPO 健康 → Health Connect 写入可见性、撤权→重授权、进程重启恢复、跨时区/跨午夜真机：无设备，整组 BLOCKED。
- 冲突 20% 阈值是启发式，只用于提示，不是医学判断。
- `getCompleteness()` 新增方法目前只服务 Agent/报告；E 阶段「今日数据中心」是否展示由 E 工单决定。
- 未新增第二套 Repository，未引入新 Agent 框架。
- 分支未推送、未合并 main、未发版。

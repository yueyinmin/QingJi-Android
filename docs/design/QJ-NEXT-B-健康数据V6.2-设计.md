# QJ-NEXT-B 健康数据 V6.2 设计（Gate 2）

- 基线：`0367b2d`；分支 `feature/qj-next-b-health-data`
- 依据：`docs/audit/QJ-NEXT-B-健康数据基线审计.md`

## 1. 复用 / 修改 / 新增

### 复用（禁止重写）
`HealthDataRepository` / `DefaultHealthDataRepository` / `HealthDataResult` / `HealthDataTimeRange` / `HealthDataQualityEvaluator` / `HealthDataDeduplicator` / `ExternalHealthAggregator` / `HealthConnectDataTypes` / `HealthConnectRecordMapper` / `HealthConnectChangesSyncer`。

### 修改
| 文件 | 改动 |
| :--- | :--- |
| `health/data/HealthDataModels.kt` | 新增 `VitalSummary`、`VitalPoint`、`MetricCoverage`、`CompletenessSummary`、`MetricConflict`；`HealthDataResult` 增加 `conflicts`（默认空）与废弃标记注释 |
| `health/data/HealthDataRepository.kt` | 新增 `getVitalSummary()`、`getCompleteness()` |
| `health/data/DefaultHealthDataRepository.kt` | 实现两项新查询；给外部来源结果附 conflicts |
| `health/data/HealthDataQualityEvaluator.kt` | 新增按采样频率的完整度计算，保留旧函数 |
| `health/data/HealthDataDeduplicator.kt` | 新增 `findConflicts()` 与 `explainConflict()` |
| `healthconnect/HealthConnectAvailability.kt` | 新增 SDK 状态 → 枚举映射（纯函数） |
| `healthconnect/HealthConnectPermissionManager.kt` | 新增 `stateFor(type)` 三态判断 |

### 新增
- `test/.../health/data/HealthDataV62Test.kt`（7 个用例：生命体征、UNSUPPORTED 边界、按频率完整度、冲突保留、近似值不报冲突、权限三态、时间范围边界）
- B4 可用性探测复用 `HealthConnectManager.availability()`（已走官方 SDK 状态 API），本阶段不重复实现。

## 2. 数据库影响

**无**：不新增 Entity、不改 version、不写 Migration、`app/schemas/` 不变。所有新数据来自已有本地表与 `external_health_record`。

## 3. B1 指标口径

| 指标 | 来源 | 单位收口 | 无数据时 |
| :--- | :--- | :--- | :--- |
| 身高 | `LocalProfile.heightCm` + HC `HEIGHT` | 本地 cm；HC 米→cm（Domain 内） | `null` + `MISSING` |
| 体脂率 | `WeightLog.bodyFat` + HC `BODY_FAT` | % | `null` |
| 血压 | HC `BLOOD_PRESSURE` primary/secondary | mmHg，双值结构 | `null`；未授权 `UNSUPPORTED` |
| 血氧 | HC `OXYGEN_SATURATION` primary | % | `null`；未授权 `UNSUPPORTED` |

单点数据不生成趋势；`VitalSummary` 明示最新记录日期与来源。

## 4. B2 完整度

- 保留旧 `completeness` = 有记录天数 / 自然日数，并在注释标注「仅记录覆盖率」。
- 新增 `CompletenessSummary`：
  - 日级高频（步数、心率、饮水、热量摄入）：按天；
  - 夜级（睡眠）：按归属夜；
  - 周期（体重、体脂、围度）：按范围内用户设定频率或周窗口，不要求每日。
- 每项返回 `coverage`、`expected`、`actual`、`cadence`、`warnings`。
- 不把它解释成医学健康评分；UI 文案后续由 E 阶段接。

## 5. B3 冲突

- `MetricConflict(type, date, sources, values, chosen, rationale)`。
- 同源重复仍由 `dedupeSameSource` 折叠；跨源明显不同值（相对差 > 20%）进入 conflicts，**原始值全部保留**，按来源优先级选主导值，不 `max()`。
- 冲突列表进入 `HealthDataResult.conflicts` 与 warnings，调用方不得静默丢弃。

## 6. B4 HC / OPPO

- `HealthConnectAvailability` 映射 SDK status：SDK 不可用 → `SDK_UNAVAILABLE`；需更新 → `PROVIDER_UPDATE_REQUIRED`；未安装 → `NOT_INSTALLED`；其余 → `AVAILABLE`/`UNSUPPORTED`。
- 权限三态：`GRANTED` / `REVOKED_OR_MISSING` / `UNAVAILABLE`；「已授权但无数据」由查询结果 `MISSING` 表达，不混入权限态。
- token 失效继续走现有 expired 信号 + 受控窗口重拉；不本阶段改同步引擎主体。
- 真机清单整组 BLOCKED。

## 7. B5 时间范围

`HealthDataTimeRange` 已是唯一查询入口；本阶段只加边界单测（跨午夜、DST、366 天上限），不改规则。

## 8. 风险 / BLOCKED

- OPPO 健康 → Health Connect 写入可见性、撤权→重授权、进程重启恢复：无设备，BLOCKED。
- 多源冲突阈值 20% 是启发式，报告中明示；不假装医学结论。

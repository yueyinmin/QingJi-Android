# QJ-NEXT-B 统一健康数据中心 · 只读审计

- 工单：`QJ-NEXT-B-HEALTH-DATA`
- 时间：2026-12-09 10:5x（Gate 1，只读）
- 基线：`0367b2d`（分支 `feature/qj-next-b-health-data`，A 阶段已完成后置入）
- 事实源：真实源码；README 不作为依据。

## 0. Gate 0

工作区 clean；HEAD `0367b2d`；新分支 `feature/qj-next-b-health-data` 已切出；未推送、未合并、未 reset。

## 1. 四态总览

| 项 | 已完成 | 部分完成 | 未完成 | 风险 |
| :--- | :--- | :--- | :--- | :--- |
| B1 指标补齐 | 身高/体脂/血压/血氧在 HC 类型表与 RecordMapper 有映射 | 统一 Repository 未暴露 | 无统一 `getVitalSummary` | UI/Agent 直接读各源会出现单位与来源口径不一致 |
| B2 完整度 | 有 `completeness(expectedDays, actualDays)` | 所有指标都用「有记录天数/自然日数」 | `expectedMetrics` 与按采样频率的覆盖率 | 一天只记体重就算「完整」；周期指标被当成日级指标 |
| B3 多源去重 | fingerprint 入库幂等；同源读出去重；ExternalHealthAggregator 选主导来源 | 冲突只写 warnings 文本 | 结构化 `conflicts` 列表 + 选择依据；三源运动去重 | 手机+手表同一次活动只保留一个值，但没有留下被舍弃的原始值 |
| B4 HC/OPPO | 可用性枚举 + 官方 SDK 状态探测、权限读取、Changes token、历史导入均存在 | 权限状态未显式三态 | `REVOKED_OR_MISSING` / `UNAVAILABLE` / `NO_DATA` 区分 | 无 OPPO 真机 → 整组 BLOCKED |
| B5 时间范围 | `HealthDataTimeRange` 已收口时区/自然日/DST/366 天上限 | UI 有本地日期展示逻辑 | AI Tool 侧的私自日期拼接审计 | 跨午夜归属依赖 RecordMapper，需在测试中锁定 |

## 2. 源码证据

| 检查点 | 结论 | 证据 |
| :--- | :--- | :--- |
| 统一入口唯一 | 完成：13 个查询方法、无第二套 Repository | `HealthDataRepository.kt:13-40`；`DefaultHealthDataRepository.kt` |
| 缺失≠0 | 完成：`HealthDataResult.data` 可空；`missing()`/`unsupported()` 工厂 | `HealthDataModels.kt:122-154` |
| 时间范围 | 完成：`MAX_SPAN_DAYS=366`、开区间 end、DST 由 ZoneId 处理 | `HealthDataModels.kt:55-111` |
| 完整度口径 | 缺口：只有天数比例，无指标期望集 | `HealthDataQualityEvaluator.kt:49-52`；`DefaultHealthDataRepository.kt:73/146/197/264…` |
| 指标映射 | 完成：HC 支持 HEIGHT/BODY_FAT/BLOOD_PRESSURE/OXYGEN_SATURATION | `HealthConnectDataTypes.kt:34-39`、`:60-66` |
| 值映射 | 完成：血压收缩压=primary、舒张压=secondary；血氧=primary(%)；身高=米 | `HealthConnectRecordMapper.kt:183-207` |
| 同源去重 | 完成：同来源+类型+时间窗+数值，保留 importedAt 最大 | `HealthDataDeduplicator.kt:32-40`、`:56-63` |
| 跨源策略 | 部分完成：ExternalHealthAggregator 按主导来源，不相加 | `ExternalHealthAggregator.kt` |
| 结构化冲突 | 缺口：`HealthDataResult` 只有 warnings/reason，没有 conflicts | `HealthDataModels.kt:122-133` |
| 可用性 | 已完成：走官方 `HealthConnectClient.getSdkStatus`，映射四态 | `HealthConnectManager.kt:9-21`；`HealthConnectAvailability.kt:1-10` |
| 权限 | 部分完成：`grantedPermissionKeys()` 把「无权限」和「SDK 不可用」都返回 emptySet | `HealthConnectPermissionManager.kt:14-25` |
| Changes token | 完成：一类型一 token、先落库后推进、expired 信号 | `HealthConnectChangesSyncer.kt:17-27`、`:106-126` |
| 真机 | **BLOCKED**：无设备 / 无 OPPO 健康 App | 交接包验证记录 |

## 3. Gate 2 前置结论

1. 不新建第二套 Repository；所有新指标查询加在 `HealthDataRepository` + `DefaultHealthDataRepository`。
2. B1 单位换算收口 Domain：身高米→厘米，血压保留双值，血氧百分比；HC 未授权/无数据时返回 `UNSUPPORTED` / `MISSING`，不编造。
3. B2 新增 `MetricCoverage` 与 `CompletenessSummary`，保留旧 `completeness` 字段语义（有记录天数占比）并在模型中写明差异，避免悄悄改数学含义。
4. B3 增加结构化 `conflicts` 字段（默认空列表，向后兼容），冲突保留原始值与选择依据。
5. B4 增加 SDK 状态探测与权限三态；真机验收整组 BLOCKED。
6. B5 `HealthDataTimeRange` 已是唯一入口，本阶段只补测试与注释，不改规则。

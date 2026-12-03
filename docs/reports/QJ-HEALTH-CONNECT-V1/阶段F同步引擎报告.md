# 阶段F 同步引擎报告

- `HealthConnectSyncEngine`：读取当日快照 → 幂等 upsert 本地每日汇总 → 每类型更新 state → 写同步日志并保留最近 200 条。
- `HealthConnectSyncWorker`：WorkManager CoroutineWorker。
- `HealthConnectSyncScheduler`：立即同步 + 6 小时周期同步，约束为电池不低于低电量、无需网络。
- `getChangesToken` 调用已具备，完整 Changes API 分页/Token 过期流程仍需真机联调。
- 不承诺实时同步。

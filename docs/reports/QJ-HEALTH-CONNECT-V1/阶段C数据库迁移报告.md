# 阶段C 数据库迁移报告

- Room 24→25，新增 `MIGRATION_24_25`。
- 新增表：`health_connect_sync_record`（唯一键 recordType+sourcePackage+externalRecordId）、`health_connect_sync_state`（每类型独立 changesToken）、`health_connect_sync_log`、`health_connect_daily_snapshot`（外部每日汇总，独立口径）。
- 新增 3 个同步 DAO + 1 个每日快照 DAO。
- 未删除旧表、未改旧业务日期、未把旧记录标记为外部数据。
- `25.json` 由 Room schema export 生成；androidTest 已补 24→25 旧数据保留与表存在性测试。

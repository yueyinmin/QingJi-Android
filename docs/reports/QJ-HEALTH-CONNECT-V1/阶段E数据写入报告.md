# 阶段E 数据写入报告

`HealthConnectDataWriter` 使用 `insertRecords` + `Metadata.activelyRecorded(clientRecordId)` 写入：NutritionRecord、HydrationRecord、WeightRecord/BodyFatRecord、ExerciseSessionRecord、SleepSessionRecord。

- clientRecordId 稳定，重复写入按版本覆盖。
- 无体脂时不写 BodyFatRecord。
- 不写估算步数、编造心率或推测睡眠阶段。
- 支持 updateRecords 与按 clientRecordId 删除。

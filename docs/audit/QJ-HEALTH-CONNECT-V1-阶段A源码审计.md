# QJ-HEALTH-CONNECT-V1 阶段 A 源码审计

分支：`feature/health-connect-v1`
起始 HEAD：`67f62cda6e561e9c863cdc6fa16098fbc140c7e1`
工作区：干净
审计方式：只读源码审计，未修改文件

## 1. 已有功能

- Room 2.6.1，数据库版本 24，`exportSchema=true`，最后迁移 `MIGRATION_23_24`（`AppDatabase.kt:174-175,544-555,1036-1054`）。
- `SleepRecordEntity` 已有 `sourceType / externalId` 与唯一索引 `(sourceType, externalId)`；`SleepDao` 已有 `deleteByExternal`（`SleepRecordEntity.kt:24-27,51-60`；`SleepDao.kt:34-45`）。
- `ExerciseSessionCalorieEntity` 已有 `(sourceType, sourceId)` 唯一索引与 `upsert=REPLACE`（`HealthEntities.kt:50-52`；`HealthDaos.kt:89-94`）。
- `HealthRepository` 已有 `DEVICE_IMPORTED` 常量与统一账本热量口径（`HealthRepository.kt:25,140-175,320-324`）。
- `DailyHealthRepository` / `DailyHealthAggregator` 已有五源轻量聚合和签名缓存失效，可直接作为 AI 健康事实源（`DailyHealthRepository.kt:35-97`；`DailyHealthAggregator.kt:27-107`）。
- `NudgeFactsSource` 已是「事实快照」抽象，注释明确预留 Health Connect 接入（`NudgeFactsSource.kt:12-25`）。
- 设置中心已有六类卡片、二级入口、搜索注册表结构；新增健康数据中心入口需改 6 处（`SettingsScreen.kt:122,161-171,223-234,239-328`）。

## 2. 缺失功能

- 无 Health Connect SDK 依赖、Client、权限合同、Reader、Writer、Worker、Changes API。
- `AndroidManifest.xml:5-16` 无 HC 权限与 `<queries>`。
- 无健康数据中心页面、路由、ViewModel。
- `WeightLog` / `WaterLog` / `FoodLog` 无统一 `source / externalId / payloadHash` 去重列。
- 训练侧只有 `source` 常量，无 `externalId`；`TrainingEntities.kt:132-148` 注释已写明应加列与部分唯一索引。
- AI 事实 `QingJiRepository.buildDailyFacts()`（`:1613-1635`）只含饮食、饮水、档案目标，不含睡眠、训练时长、体重、设备来源。
- `AgentRequest` / `ContextBuilder` 无结构化健康字段；未注册基于 `DailyHealthRepository` 的只读工具。
- OPPO 来源识别完全缺失，仅存在无关系统弹窗文案；无 Health Connect 数据来源读取逻辑。
- 无 `23→24` 迁移测试，更无 `24→25`。

## 3. 可复用文件

- `app/src/main/java/com/qingji/app/data/local/AppDatabase.kt`（迁移纪律、schema export）
- `.../data/local/entity/SleepRecordEntity.kt`、`.../dao/SleepDao.kt`、`.../repository/SleepRepository.kt`
- `.../data/local/entity/HealthEntities.kt`、`.../dao/HealthDaos.kt`、`.../repository/HealthRepository.kt`
- `.../data/repository/DailyHealthRepository.kt`、`.../domain/DailyHealthAggregator.kt`
- `.../data/repository/QingJiRepository.kt`（饮食/饮水/体重/运动写入入口）
- `.../ui/screen/SettingsScreen.kt`、`.../ui/navigation/QingJiAppRoot.kt`、`.../ui/navigation/Destinations.kt`
- `.../ai/nudge/NudgeFactsSource.kt`、`.../ai/agent/ContextBuilder.kt`、`.../ai/tools/ReadonlyToolFactory.kt`

## 4. 需新增文件

- `healthconnect/HealthConnectManager.kt`
- `healthconnect/HealthConnectAvailability.kt`
- `healthconnect/HealthConnectPermissionManager.kt`
- `healthconnect/HealthConnectDataTypes.kt`
- `healthconnect/HealthConnectError.kt`
- `healthconnect/HealthConnectRepository.kt`
- `healthconnect/HealthConnectDataReader.kt`
- `healthconnect/HealthConnectDataWriter.kt`
- `healthconnect/HealthConnectSyncEngine.kt`
- `healthconnect/HealthConnectSyncWorker.kt`
- `healthconnect/HealthConnectSyncScheduler.kt`
- `data/local/entity/HealthConnectSyncEntities.kt`
- `data/local/dao/HealthConnectSyncDaos.kt`
- `ui/screen/health/HealthDataCenterScreen.kt`
- `ui/viewmodel/HealthDataCenterViewModel.kt`
- `docs/reports/QJ-HEALTH-CONNECT-V1/` 下 9 份阶段报告

## 5. 需修改文件

- `gradle/libs.versions.toml`（AGP 8.9.1+、Health Connect 1.1.0、WorkManager）
- `gradle/wrapper/gradle-wrapper.properties`（Gradle 按 AGP 8.9.1 兼容版本升级）
- `app/build.gradle.kts`（compileSdk/targetSdk 36，依赖）
- `AndroidManifest.xml`（权限、`<queries>`、隐私说明入口）
- `AppDatabase.kt`（版本 24→25、MIGRATION_24_25、DAO 注册）
- `Entities.kt` / `TrainingEntities.kt`（外部 ID 与来源列）
- `SettingsScreen.kt` / `Destinations.kt` / `QingJiAppRoot.kt`（入口与路由）
- `QingJiRepository.buildDailyFacts()`、`ContextBuilder.kt`、`ReadonlyToolFactory.kt`（AI 健康上下文）

## 6. 数据库迁移方案

24→25 新增：

- `health_connect_sync_record`：唯一索引 `(recordType, sourcePackage, externalRecordId)`，索引 `clientRecordId`、`localEntityType+localEntityId`、`nextSyncTime/updatedAt`。
- `health_connect_sync_state`：主键 `recordType`，独立维护 changesToken。
- `health_connect_sync_log`：自增主键，记录同步统计与错误，保留最近 200 条。
- 为饮水/体重/食物/训练增加来源与外部 ID 列时全部带默认值，不修改旧记录业务日期、不把旧记录标记为外部数据。

禁止 destructive migration；必须新增 `25.json` 与 `MigrationTestHelper` 覆盖 24→25。

## 7. 依赖升级风险

- AGP 8.7.3 → 8.9.1+ 必须同步升级 Gradle Wrapper；Kotlin 2.0.21 / KSP 2.0.21-1.0.28 暂保持。
- compileSdk/targetSdk 35→36 可能影响权限与后台行为；minSdk 保持 26。
- Health Connect 1.1.0 要求 Android 14 系统集成或 Android 13 及以下安装 Health Connect 应用；API 26/27、无 Google Play 服务、Provider 不可用时必须降级。
- 仓库使用镜像源，新增 androidx.health.connect / work-runtime 需确认镜像可得，google() 作兜底。

## 8. 测试覆盖计划

- 基础：SDK 不可用、Provider 未安装、授权拒绝/撤销/部分授权、版本不兼容、缺 Play 服务。
- 读取：步数/活动能量汇总、ExerciseSession、SleepSession+Stage、Nutrition、Hydration、Weight/BodyFat、HeartRate。
- 同步：首次导入、重复导入、更新、删除、分页、Token 过期、中途异常、前后台切换。
- 安全：手动记录不被覆盖、外部删除不误删手动数据、同一外部记录只导入一次、24→25 不丢数据。
- 仪器测试：`connectedDebugAndroidTest` 仅在实际设备可用时运行；无设备时如实标记未运行。

# QJ-HEALTH-PLATFORM-V3 · 现状审计（阶段 A）

审计时间：2026-12-07
审计方式：只读检查工作区源码、Git 状态、Room 定义、SDK 依赖包反编译签名核对
审计结论一句话：**V2.0 未实施。现有代码是「V1 骨架」——能读当天快照、能导入运动、能写回，但没有记录级存储、没有真正的 Changes API、没有历史导入、错误被静默吞掉。**

---

## 1. 基线

| 项 | 实际值 |
|---|---|
| 工作区 | `C:/qingji-git/QingJi-Android-phase2` |
| 当前分支 | `feature/theme-design-system-edge-to-edge-v2` |
| HEAD | `6b81553`（feat(ui): unify theme design system and edge-to-edge） |
| 工作区状态 | 干净，无未提交修改 |
| 远端 | `https://github.com/yueyinmin/QingJi-Android.git`，本地领先 origin/main 多个提交，**未推送** |
| Room 版本 | 26（`AppDatabase.version = 26`），迁移链 1→26 完整，无 `fallbackToDestructiveMigration` |
| Health Connect SDK | `androidx.health.connect:connect-client:1.1.0` |
| compileSdk / targetSdk | 35 |
| 现有 health 相关源文件 | 13 个，共 791 行（`app/src/main/java/com/qingji/app/healthconnect/`） |
| 现有 health 测试 | `HealthConnectDataTypesTest`、`DailyHealthAggregatorTest`、`HealthReportBuilderTest`、`DailyHealthWidgetMinutesTest`（4 个，均为纯逻辑，无同步/去重/Token 测试） |

> 说明：本次审计以**工作区实际源码**为准。GitHub 远端快照与本地不一致，不得据远端判断手机安装版本的能力。

---

## 2. 五类分类（工单要求）

### A. 已存在且能工作

| 能力 | 证据 | 备注 |
|---|---|---|
| Provider 可用性检测 | `HealthConnectManager.availability()` 返回 5 态枚举 `HealthConnectAvailability` | 有 `getSdkStatus` 分支，含 `SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED` |
| 权限申请合同 | `HealthConnectPermissionManager.requestContract()` | 走官方 `PermissionController.createRequestPermissionResultContract()` |
| 已授权类型查询 | `grantedPermissionKeys()` → 反查 `permissionToType()` | 只取 READ 权限映射 |
| 16 种数据类型 + 权限映射 | `HealthConnectDataTypes`：RECORDS / READ_ONLY / permissionsFor / allPermissions | 类型到 `KClass`、读写权限一一对应 |
| 单日快照读取 | `HealthConnectDataReader.readDay(date)` | 读 8 种 Record，汇总成 `HealthConnectDailySnapshot`，记录 DataOrigin 包名集合 |
| 运动会话导入轻记运动库 | `HealthConnectExerciseImporter.importDay()` | 以 `record.metadata.id` 派生 UUID，`findByUuid` 判重，走 `TrainingRepository.saveUnifiedSession`，`source = SOURCE_HEALTH_CONNECT` |
| 写回开关 | `HealthConnectWriteBack`（饮食/饮水/体重/运动/经期 5 开关，SharedPreferences） | 未开启/未授权/不可用时静默跳过，不抛错给业务 |
| WorkManager 定时 | `HealthConnectSyncScheduler.enablePeriodic()` 6 小时 + `RequiresBatteryNotLow` | `enqueueUniquePeriodicWork(KEEP)` |
| 健康数据中心页面 | `HealthDataCenterScreen` 165 行 + `HealthDataCenterViewModel` 142 行 | 已有路由 `health_data_center`、设置页入口 |
| 权限声明 | `AndroidManifest.xml` 28 条 health 权限 + `com.google.android.apps.healthdata` queries | 按类型声明，不是无脑全量 |

### B. 有接口/空实现/未接业务

| 项 | 实际情况 |
|---|---|
| `HealthConnectDataReader.readChangesToken(types)` | **签名有、语义错**：忽略 `types` 参数，永远用 `ALL_RECORD_CLASSES` 取 token；且**没有任何调用方**，返回结果被丢弃 |
| `HealthConnectSyncStateEntity.changesToken` | 字段存在、DAO 可读写，但**同步引擎从不写入、从不读取**，永远是空串 |
| `health_connect_sync_record` 表（record 级映射 + payloadHash） | 表、`HealthConnectSyncRecordDao` 全齐（findExternal / findByClientRecordId / findByLocal / markDeleted / pruneDeleted），**但生产代码零调用**；运动导入改用 `workoutSessionDao.findByUuid` 另起一套判重 |
| `HealthConnectSyncStateEntity.historyStartTime` | 只在同步时写入当天 0 点，**无历史导入逻辑读取它** |
| `HealthConnectDataWriter`（164 行） | 写入实现存在且被 `HealthConnectWriteBack` 调用；但 `HealthConnectWriteBack.CYCLE`（经期）开关在 UI 里可切换，**无对应 writer 方法**，属空开关 |
| `HealthReportBuilder` / `DailyHealthAggregator` | 服务于轻记自身数据（饮食/运动/睡眠手动记录），**与 Health Connect 外部数据无连接** |

### C. 只有文档规划、无代码

| 项 | 说明 |
|---|---|
| QJ-HEALTH-PLATFORM-V2.0 全部规划内容 | 仓库内不存在 V2 的报告、设计或数据表。**不得在本次交付中声称 V2 已实现** |
| 历史数据导入（90 天/分批/断点续传） | 无类、无表字段支撑、无入口 |
| 记录级外部健康数据存储 | 无表（只有按日快照 `health_connect_daily_snapshot`） |
| 睡眠记录导入 | `sleep_record` 表有 `sourceType`/`externalId` 唯一索引（V1.1 预留），**无任何代码写入** |
| 体重记录导入 | `weight_log` 无外部来源字段，**无导入代码** |
| 多来源优先级 / 冲突解决 | 无 |
| AI 健康上下文 | `ContextBuilder`（92 行）只拼摘要+记忆+页面+领域提示，**不含任何 Health Connect 数据** |
| OPPO 适配 | 无代码、无文档 |

### D. 已存在但有缺陷

| 缺陷 | 位置 | 影响 |
|---|---|---|
| **静默吞错** | `HealthConnectDataReader.read()`：`catch (e: Throwable) { emptyList() }` | 权限不足、Provider 崩、解析失败、网络 RPC 失败全部表现为「今日 0 步」，UI 无法区分「没数据」和「读失败」。**工单 6.6 明令禁止** |
| 同步状态造假 | `HealthConnectSyncEngine` 写 `HealthConnectSyncStateEntity(lastSyncStatus="synced")` | 即使 `importer` 失败、部分类型没读到，也标 `synced` |
| 快照冒充增量 | `syncDay` 只按 `LocalDate.now()` 重算当天快照 | 历史数据永远不进；手表延迟上报（隔天补数据）永远丢失 |
| 统计口径错误 | `readDay` 把各来源 `steps.sumOf` 直接相加 | 手机+手表双来源会把同一天步数算两遍（工单 7.6 禁止「简单相加」） |
| 睡眠归属规则 | `sleepMinutes` 按 `startTime` 所在日过滤（`TimeRangeFilter` 起点落在当天） | 23:30 入睡 07:30 起床的睡眠被算到前一天，与轻记 `sleep_record` 的「起床日归属」（工单 9.4）冲突 |
| UI 数据造假风险 | `HealthDataCenterViewModel.refresh()` 里 `readItems` 前 7 项后**重复塞 3 条 NUTRITION**，再用 `index>=7` 硬改标签为「其它 App 饮食/蛋白质/碳水/脂肪」 | 蛋白质、碳水、脂肪显示的数值实际是「营养记录条数」，属**展示错误数据** |
| 导入数统计错 | `_importedSessions.value = it.readCount` | 把「读到条数」当「导入会话数」显示 |
| 失败不可区分 | `HealthConnectSyncWorker`：`success=false → Result.failure()` | 权限失效也当可重试失败，WorkManager 会一直重试直到放弃，无退避分类 |
| `getChangesToken` 类型错配 | `readChangesToken` 用所有类型取一个 token | 一旦启用会拿到覆盖 16 类型的 token，无法按类型独立游标 |

### E. 完全缺失、需新建

1. 记录级外部健康数据表 + DAO（幂等指纹、来源、删除标记、日期归属）
2. 真正的 Changes API 增量同步（`getChanges` / `nextChangesToken` / `changesTokenExpired` / `hasMore`）
3. 历史导入（分批 7 天窗口、分页 `pageToken`、进度、断点续传）
4. 多来源统计口径（按类型选主导来源，禁止跨来源相加）
5. 睡眠 / 体重 / 营养 / 饮水 / 心率 / 步数的记录级落库与业务整合
6. 类型化错误分类（无数据 / 权限不足 / Provider 不可用 / RPC 失败 / Token 失效 / 解析失败 / DB 失败）
7. AI 健康上下文（按问题动态选取）
8. 健康数据中心 UI 重做（连接态、权限态、最近同步、概览、来源、趋势、同步态）
9. 同步相关自动化测试（去重、幂等、Token 生命周期、日期边界、单位换算、来源冲突）

---

## 3. 逐项核对工单审计清单

| 工单要求 | 结论 |
|---|---|
| Health Connect SDK | 1.1.0 已接入；`getChanges` / `ChangesTokenRequest` / `pageToken` 签名已用 javap 核对存在 |
| Provider 状态判断 | 有，5 态枚举，但 `SDK_UNAVAILABLE` 与 `NOT_INSTALLED` 未在 UI 区分引导动作 |
| 权限管理 | 有申请与查询；**无「部分授权」组合处理**，`allPermissions(includeWrite=true)` 一次性请求全部 16 类（违反「按需申请」精神） |
| 数据读取 | 有单日快照；**无分页**（`ReadRecordsRequest` 未传 `pageSize`/`pageToken`，超过默认页大小会截断） |
| 数据写入 | 有 4 类（营养/饮水/体重/运动），经期开关空转 |
| Changes API | **未实现**。仅存在一个错误取 token 的死代码 |
| Room 数据模型 | 快照表 + 同步簿记表齐全；**缺记录级健康数据表** |
| WorkManager | 有 6 小时周期与手动触发；无退避策略、无任务分类、失败原因不分级 |
| 运动模块 | 导入闭环可用（含判重） |
| 睡眠模块 | 轻记手动记录可用；**外部导入缺失** |
| 体重模块 | 轻记手动可用；**外部导入缺失**，`weight_log` 无来源字段 |
| 饮食模块 | 可写回；**读到外部营养只用于计数，未整合进每日统计** |
| 饮水模块 | 同上，只统计毫升数，未与轻记 `water_log` 对账 |
| 每日统计 | 轻记自有 `DailyHealthSummaryEntity` 与 HC 快照表**两张互不相通的表** |
| AI 管家 | 与健康数据完全解耦 |
| 数据备份和恢复 | 备份走轻记自有表结构；新增外部健康表需纳入备份范围（否则恢复后丢来源元数据） |
| 主题和页面组件 | V2 主题系统已完成，健康数据中心需沿用 Token |

---

## 4. 本轮改造基线

- 分支：`feature/health-platform-v3`，从 `6b81553` 切出
- Room：26 → 27（新增一张记录级表，纯 CREATE TABLE，不动既有表）
- 不修改：训练 MET、运动热量公式、营养公式、食物识别、AI 写入保护链路
- 不推送远端（工单要求不强制推送；本地提交并如实报告）

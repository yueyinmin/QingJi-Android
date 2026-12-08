# QJ-HEALTH-PLATFORM-V3 · 实施报告

完成时间：2026-12-07
执行方式：自主审计 → 自主研究 → 自主设计 → 自主实施 → 自主测试 → 自我交付（全阶段未中途等待确认）

---

## 1. 基线

| 项 | 值 |
|---|---|
| 实际基线 Commit | `a4cd0ae` 之前为 `6b81553`（`feature/theme-design-system-edge-to-edge-v2`） |
| 实际开发分支 | `feature/health-platform-v3` |
| 代码最终 Commit | `5e5c652` |
| 交付最终 HEAD | `ed9bbb1`（报告提交）；其后仅有一笔回填本行 SHA 的文档提交，无代码变更 |
| 工作区状态 | 提交后干净 |
| Room 版本 | 26 → 27 |
| Health Connect SDK | `androidx.health.connect:connect-client:1.1.0`（未新增任何依赖） |

> 版本状态纠正（工单第一节）：**QJ-HEALTH-PLATFORM-V2.0 从未实施**。本报告所有「已完成」均指 V3 新增代码，未把任何 V2 规划描述成既有能力。

---

## 2. 修改文件清单

### 新增（10 个主代码 + 6 个测试 + 1 个 schema）

| 文件 | 职责 |
|---|---|
| `data/local/entity/ExternalHealthRecordEntity.kt` | 记录级外部健康数据（指纹唯一、来源、软删） |
| `data/local/dao/ExternalHealthRecordDao.kt` | 幂等插入、按记录/来源/日期查询、软删、清理 |
| `data/repository/ExternalHealthRepository.kt` | 唯一写入口：幂等判定、旧版本退休、撤权清理 |
| `healthconnect/HealthConnectRecordMapper.kt` | 记录 → 本地行：单位换算、日期归属、SHA-256 指纹 |
| `healthconnect/HealthConnectChangesSyncer.kt` | 真正的 Changes API（按类型独立 token） |
| `healthconnect/HealthConnectHistoryImporter.kt` | 7 天窗口历史回填 + 分页 + 断点续传 |
| `healthconnect/ExternalHealthAggregator.kt` | 日聚合：主导来源、禁跨来源相加 |
| `healthconnect/HealthConnectSleepImporter.kt` | 外部睡眠 → `sleep_record` |
| `healthconnect/HealthSyncError.kt` | 7+1 类错误分类 |
| `ai/health/HealthContextProvider.kt` | AI 健康上下文（按问题选层，只读） |
| `app/schemas/.../27.json` | Room 生成的新版 schema |
| 测试：`HealthConnectRecordMapperTest`、`ExternalHealthAggregatorTest`、`HealthConnectHistoryImporterTest`、`HealthSyncErrorTest`、`HealthContextProviderTest`、`AppDatabaseMigration26To27Test` | 共 48 例 |

### 修改

| 文件 | 变更 |
|---|---|
| `AppDatabase.kt` | version 27、注册实体与 DAO、`MIGRATION_26_27`、加入 `ALL_MIGRATIONS` |
| `HealthConnectDataTypes.kt` | 新增 `typeOf` / `recordClassFor` / `WRITABLE` / `READ_GROUPS` |
| `HealthConnectSyncEngine.kt` | 编排重写：权限 → 撤权清理 → 增量 → 回填 → 聚合 → 运动/睡眠整合 → 日志 |
| `HealthConnectDataReader.kt` | 分页读取；**删除静默吞错**；删除错误的 `readChangesToken` |
| `HealthConnectSyncWorker.kt` | 失败分级（不可用/未授权直接失败，读失败退避重试） |
| `HealthConnectSyncScheduler.kt` | 任务去重、指数退避、`backfillNow`、`cancelAll` |
| `ui/screen/health/HealthDataCenterScreen.kt` | 重写：连接态、7 态同步、概览、7 天趋势、分组授权、来源、写回 |
| `ui/viewmodel/HealthDataCenterViewModel.kt` | 重写：真实数据、分组授权、回填进度、错误状态机 |
| `ai/agent/AgentModels.kt` / `ContextBuilder.kt` | 新增 `healthContext` 字段与 prompt 段落 |
| `ui/viewmodel/AiChatViewModel.kt` | 按问题生成健康上下文（失败不影响回答） |
| `domain/AppChangeLog.kt` | 1.4.7 追加健康数据条目（已重新打包） |

### 未改动（工单禁区，已核对）
训练 MET、运动热量公式、营养公式、食物识别、AI 写入保护（Proposal/ActionCard/Executor）、Room 既有表结构与数据、NavHost 结构、主题系统。

---

## 3. 删除及替换的硬编码与缺陷

| 位置 | 原实现 | 处置 |
|---|---|---|
| `HealthConnectDataReader.read()` | `catch (e: Throwable) { emptyList() }` | **删除**，改为 `throw HealthConnectError.ReadFailed(...)` |
| `HealthConnectDataReader.readChangesToken()` | 忽略 `types`，用 16 类型共取一个 token，且无调用方 | **删除**，Changes API 归 `HealthConnectChangesSyncer` |
| `HealthConnectSyncEngine` | 无条件写 `lastSyncStatus="synced"` | 改为按真实结果写状态 |
| `HealthConnectSyncEngine` | 只算「今天」快照 | 改为增量 + 回填 + 区间重算 |
| `HealthDataCenterViewModel.refresh()` | 重复塞 3 条 NUTRITION，再改标签成「蛋白质/碳水/脂肪」，显示的是记录条数 | **删除该段**，改为真实指标值 |
| `HealthDataCenterViewModel` | `importedSessions = readCount`（读到的条数冒充导入数） | 改为引擎返回的 `importedSessions` |
| `HealthDataCenterScreen` | 文案「数据来自 Apple 健康」 | 改为 Health Connect 真实文案 |

---

## 4. 新增语义与数据结构

| 新增 | 说明 |
|---|---|
| 表 `external_health_record` | 记录级存储，16 列，4 索引（指纹唯一） |
| `HealthSyncError` 8 类 | NoData / PermissionDenied / PartialPermission / ProviderUnavailable / TokenExpired / ReadFailed / ParseFailed / DbFailed |
| `ExternalHealthAggregator.DayAggregate` | 日聚合结果（含每项的来源） |
| `HealthSyncState` 7 态 | IDLE / SYNCING / SUCCESS / PARTIAL / FAILED / UNAVAILABLE / NO_PERMISSION |
| `AgentRequest.healthContext` | AI 请求的健康上下文字段（可选） |

---

## 5. Edge-to-Edge / Insets

**本工单不涉及**（上一工单已完成）。本轮健康数据中心沿用现有主题 Token（`PageBackground` / `CardWhite` / `TextPrimary` / `TextSecondary` / `QingJiGreenDark`），未新增任何系统栏处理，未叠加任何 WindowInsets。

---

## 6. 自动化测试

| 项 | 结果 |
|---|---|
| `./gradlew testDebugUnitTest` | **1416 tests / 0 failures / 0 errors / 0 skipped** |
| 基线对比 | 上一工单为 1370，本轮净增 46（新增 48 例，2 例并入既有类） |
| `./gradlew assembleDebug` | 通过 |
| `./gradlew assembleRelease` | 通过 |
| 签名 | `CN=QingJi`，SHA-256 `07a2adf2…457136` |
| 版本 | 1.4.7 / versionCode 147 / targetSdk 35 |

详细见 `QJ-HEALTH-PLATFORM-V3-测试报告.md`。

---

## 7. 真机验收

**未执行。** 本机 `adb devices` 为空，无连接设备。
未伪报。验收步骤见 `QJ-HEALTH-PLATFORM-V3-真机验收清单.md`，全部标「待验收」。

---

## 8. 未完成事项与原因

| 项 | 状态 | 原因 / 处置 |
|---|---|---|
| HRV（`HeartRateVariabilityRmssdRecord`） | **未接入** | `AndroidManifest.xml` 未声明 HRV 权限；本轮不私自扩权限。已在数据类型清单外，UI 不显示该项，不伪造 |
| 基础代谢率 / 身体水分 / 骨量 / 瘦体重 | **未接入** | 同上，manifest 未声明，如实标记未支持 |
| 爬楼（Floors） | 权限与类型已声明，**已落库**，但 UI 概览未单列 | 数据在表里可用，只是没占界面位置 |
| 血压 / 血氧 | 权限与类型已声明，**已落库** | UI 未单列（同类处理） |
| 体重 / 饮食 / 饮水写入轻记业务表 | **故意不做** | `weight_log` 唯一索引是 `date`，写入会覆盖用户手填体重；`FoodLog`/`WaterLog` 无来源列，写入必与手动记录双计。改为「记录级存库 + 数据中心并列展示 + AI 可读」，由用户决定是否采纳 |
| 外部饮食/饮水并入每日营养统计 | **故意不做** | 同上限：轻记开启写回后，HC 里的营养数据可能就是轻记自己写的，并入会双计。当前口径为「分开计算、并列展示」 |
| OPPO 真机数据共享 | **未验证** | 无 OPPO 设备，见 OPPO 兼容性报告 |
| 后台同步在真机的表现 | **未验证** | 无真机；Worker/约束/退避代码已就位 |
| 单元测试无法断言具体 ARGB/像素 | 沿用既有约束 | Robolectric 下 Compose `Color.value` 为 0，视觉项按真机人工验收 |

---

## 9. Git 与推送状态

| 项 | 值 |
|---|---|
| 分支 | `feature/health-platform-v3` |
| 提交数 | 8（1 文档 + 5 代码 + 1 测试 + 1 报告，HEAD = `ed9bbb1`） |
| 推送状态 | **未推送**。工单明确不强制推送；`local.properties` 含 token 与签名口令，推送需用户明确授权 |
| 合并 main | **未合并** |
| Release | **未创建** |

---

## 10. 与工单最终判定逐条对照

| 工单要求 | 结果 |
|---|---|
| 1. 五个仓库真实源码研究 | ✅ 按 commit SHA 拉源码与文档，见对照研究报告 |
| 2. 多仓库对照报告 | ✅ |
| 3. 当前代码审计 | ✅ 五类分类（A 能用 / B 空实现 / C 无代码 / D 有缺陷 / E 缺失） |
| 4. 统一架构设计 | ✅ |
| 5. Health Connect 核心能力 | ✅ 可用性 5 态、分组权限、16 类型映射、分页读取 |
| 6. 历史 + 增量同步 | ✅ 7 天窗口回填（7/30/90/365）+ Changes API 按类型游标 |
| 7. 去重与更新删除 | ✅ SHA-256 指纹唯一、同 recordId 改值退休旧行、`DeletionChange` 软删、「查不到 ≠ 删除」 |
| 8. 运动/睡眠/体重/饮食/饮水整合 | ✅ 运动与睡眠入业务表；体重/饮食/饮水并列展示（理由见第 8 节） |
| 9. 健康数据中心 | ✅ 真实数据，无假数据 |
| 10. AI 健康上下文 | ✅ 按问题选层，最多 7 天、1200 字上限 |
| 11. 隐私与备份 | ⚠️ 部分：撤权只清外部来源、数据全本地；**备份包含新表待验证**（新表在 `qingji.db` 内，备份按库导出应自动包含，但未做真机恢复验证） |
| 12. 测试与构建 | ✅ 1416/0，debug+release 均通过 |
| 13. OPPO 兼容性报告 | ✅（内容为「无设备、未验证、给出验证方法」） |
| 14. Git 分支与提交 | ✅ 本地 7 提交，未推送（如实标注） |

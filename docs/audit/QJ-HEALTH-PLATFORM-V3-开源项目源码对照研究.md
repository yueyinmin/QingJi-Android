# QJ-HEALTH-PLATFORM-V3 · 开源项目源码对照研究（阶段 B）

研究时间：2026-12-07
研究方法：GitHub API 取元数据与 commit SHA；`raw.githubusercontent.com` 按 SHA 拉取源码与设计文档原文；本地 `javap` 反编译核对 Health Connect 1.1.0 SDK 签名。
**本报告区分三类信息：【源码事实】【文档描述】【木木判断】。**

---

## B1. android/health-samples（官方示例）

| 项 | 值 |
|---|---|
| 仓库 | https://github.com/android/health-samples |
| commit SHA | `67c9a3a5335171d9b56a50767096145cdb02f2ce` |
| 最近提交 | 2026-12-03T11:35:41Z（`Merge pull request #356 from android/fix/exercise-foreground-state`） |
| 许可证 | Apache-2.0 |
| 技术栈 | Kotlin + Compose，多 module 示例集（`health-connect/HealthConnectSample` 为完整参考 App） |
| Stars / 语言 | 349 / Kotlin |

### 关键源码路径（真实存在）
- `health-connect/HealthConnectSample/app/src/main/java/com/example/healthconnectsample/presentation/screen/changes/DifferentialChangesViewModel.kt`
- `.../presentation/screen/changes/DifferentialChanges.kt`
- `.../presentation/component/FormattedChanges.kt`

### 【源码事实】Changes API 标准用法
```kotlin
// 取初始 token：按「一份记录类型集合」取，token 与该集合绑定
changesToken.value = healthConnectManager.getChangesToken(changesDataTypes)

// 之后每次拉取
val response = client.getChanges(token)
response.changes          // List<Change>：UpsertionChange(record) / DeletionChange(recordId)
response.nextChangesToken // 下次的 token
response.hasMore          // 还有更多，需继续循环
response.changesTokenExpired // true 表示 token 失效，必须重新 getChangesToken
```
示例把 UI 状态建模为 `UiState.Uninitialized / Done / Error`，**错误显式上报给界面**，不是返回空列表。

### 【源码事实】读取要分页
`ReadRecordsRequest` 支持 `pageSize` + `pageToken`，`ReadRecordsResponse` 返回 `records` 与 `pageToken`，末页 `pageToken == null`。示例在 `HealthConnectManager.readAllRecords` 里循环翻页。

### 【源码事实】权限只申请用到的类型
`changesDataTypes` 只有 8 个 `KClass`，`permissions` 由它 `map { getReadPermission(it) }` 得出。示例没有一次性申请全部权限。

### 【木木判断】可借鉴
1. token 与「记录类型集合」绑定 → 轻记若要按类型独立游标，就必须**每种类型（或每个类型组）单独取 token**，不能一个 token 通吃。现有 V1 代码正好错在这里。
2. `changesTokenExpired` 必须当一等公民处理，不能 catch 后重试。
3. 错误进 UI，不进 `emptyList()`。

### 许可证限制
Apache-2.0，可参考与复制，需保留版权声明。

---

## B2. sqrlwallet/hangry

| 项 | 值 |
|---|---|
| 仓库 | https://github.com/sqrlwallet/hangry |
| commit SHA | `24dafb61c2cd5eba2614a69a47fc77e048ef130f`（v1.55.0） |
| 最近提交 | 2026-11-27T20:52:20Z |
| 许可证 | **NOASSERTION（GitHub 识别为 Other）** — 不是标准 SPDX 许可证 |
| 技术栈 | Kotlin + Compose + Room + WorkManager，local-first |
| Stars / 语言 | 2 / Kotlin（新仓库，代码量 7.6MB） |

### 关键源码路径（真实存在）
- 文档：`SYNC_DESIGN.md`、`DATA_MODEL.md`、`HEALTH_CONNECT.md`、`ARCHITECTURE.md`、`CALCULATIONS.md`、`PRIVACY.md`、`TESTING.md`
- 代码：`app/src/main/java/com/kevan/hangry/data/local/entity/SyncStateEntity.kt`、`data/local/dao/SyncStateDao.kt`、`data/repository/HealthSyncPlan.kt`、`data/repository/DefaultHealthSyncManager.kt`、`data/datasource/RealHealthConnectDataSource.kt`、`data/worker/HealthSyncWorker.kt`、`domain/model/SyncProgress.kt`

### 【源码事实】SyncStateEntity 游标设计
```kotlin
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val dataType: String,
    val lastSuccessfulSyncTimestamp: Instant?,
    val historicalImportStart: Instant?,
    val historicalImportEnd: Instant?,
    val currentCursor: String?,
    val syncStatus: String = "IDLE",   // IDLE / IN_PROGRESS / SUCCESS / FAILED
    val lastError: String?,
    val recordsRead: Int, val recordsInserted: Int,
    val recordsUpdated: Int, val recordsSkipped: Int,
    val syncTimestamp: Instant
)
```
**每种数据类型一行**，历史导入有独立起止时间，游标与状态机分离。

### 【源码事实】HealthSyncPlan：把「同步决策」抽成纯函数
`readableTypes(granted)` 只返回已授权类型（未授权是「跳过」，**不是「空结果」**）；`stale(stored, fetched)` 用「本地有、本次没读到」判删除；`reimportSucceeded(status)` 只在 `SUCCESS` 时认账；`sleepDate()` 明确「睡眠归到起床日」；`primarySleep()` 取当日最长一段。

### 【文档描述】SYNC_DESIGN.md 的幂等规范
- SHA-256 指纹：`sha256("$dataType|$sourcePackage|$sourceRecordId|${start.toEpochMilli()}|${end.toEpochMilli()}|$primaryValue")`，`UNIQUE` 约束在 `recordFingerprint`。
- 增量查询窗口 = `lastSuccessfulSync - 2h`（重叠窗口，防手表延迟上报漏数据）。
- **「查不到 ≠ 删除」**：查询返回变少不触发本地删除，只有用户显式删除或 Changes API 的 `DeletionChange` 才删。
- 历史导入按 7/14 天分块，绝不整年进内存；逐块读→映射→指纹→事务写→释放。
- 日志**不打印原始生理数值**，只打条数与状态码。

### 【木木判断】可借鉴 / 不照搬
- 借鉴：指纹唯一索引 + 每类型游标 + 2 小时重叠窗口 + `HealthSyncPlan` 的纯函数可测设计 + 「查不到 ≠ 删除」。
- 借鉴：`SyncProgress(currentChunk, totalChunks, currentDataType, percentage)` 的进度模型。
- 不照搬：它用「时间戳游标 + 重叠窗口」，轻记本轮要用官方 Changes API（更精确，能拿 `DeletionChange`）。二者可并存：Changes API 拿删除，历史回填用时间窗口。
- 不照搬：14 张表太重，轻记只需一张通用记录表。

### 许可证限制
**GitHub 识别不出标准许可证**。因此本轮**只借鉴设计思想与字段命名，不复制其代码文本**。

---

## B3. Hale-MTU/OpenVitals

| 项 | 值 |
|---|---|
| 仓库 | https://github.com/Hale-MTU/OpenVitals |
| commit SHA | `f20c96ede984168cfb05ae9be6ae5f1cbc60d894` |
| 最近提交 | 2026-12-06T21:46:40Z（活跃） |
| 许可证 | **AGPL-3.0** |
| 技术栈 | Kotlin + Compose，单 module 分层（`data/` `healthconnect/` `ui/`） |
| Stars / 规模 | 94 / 78MB（大仓库，含文档站与构建脚本） |

### 关键源码路径（真实存在）
- `app/src/main/kotlin/tech/mmarca/openvitals/data/local/syncorigin/SyncedRecordOriginEntity.kt`
- `app/src/main/kotlin/tech/mmarca/openvitals/data/local/syncorigin/SyncedRecordOriginDao.kt`
- `app/src/main/kotlin/tech/mmarca/openvitals/data/mirror/sync/MirrorPullEngine.kt`
- `.../data/mirror/sync/MirrorSyncWorker.kt`、`MirrorTypeGroup.kt`、`MirrorAccess.kt`
- `.../healthconnect/HealthConnectRateLimitBackoff.kt`、`HealthConnectReaderSupport.kt`、`HealthRecordInternals.kt`
- 文档：`docs/app/health-connect.md`、`PRIVACY.md`、`Features.md`

### 【源码事实】来源追踪表
```kotlin
@Entity(tableName = "synced_record_origins")
data class SyncedRecordOriginEntity(
    @PrimaryKey @ColumnInfo(name = "client_record_id") val clientRecordId: String,
    @ColumnInfo(name = "origin_package") val originPackage: String,
)
```
注释写明原因：**「Health Connect re-stamps the writer, so the origin survives only here」** —— HC 会改写写入方，只有自己存一份才能保留真实来源。

### 【源码事实】MirrorPullEngine 的拉取次序
1. `forgetUnreadable(readable)`：某类型授权被撤，就忘掉**其它 App 写的**该类型记录（本 App 自己写的不删）。
2. 按 `MirrorTypeGroup` 分组，逐组读变更日志到末尾并应用：`UpsertionChange` 存、`DeletionChange` 删。**没有 token 的组先领一个 token**，避免「拷贝期间发生的变更」丢失。
3. `backfill(readable)`：历史回填，**每种类型轮流走一步**（先让所有类型都有最近几天，再让任何类型深入），每一步结束才整体落库，然后该类型的 `reach` 往前推。
4. 全程 `Mutex` 串行；`CancellationException` 必须重抛；限流走 `HealthConnectRateLimitBackoff`；失败**保留已保存的部分**，下次接着来。

### 【源码事实】返回类型是密封接口而非布尔
```kotlin
sealed interface MirrorPullResult {
    data class Skipped(val reason: Reason)   // Paused / OtherAppsHidden / RateLimited
    data class Pulled(val changesApplied, val windowsRead, val backfillComplete, val medicalFailure)
    data class Stopped(val rateLimited: Boolean, val cause: Throwable)
}
```

### 【木木判断】可借鉴
- **「授权撤销 → 只忘掉其它 App 的记录，保留自己写的」**：这是轻记必须实现的隐私边界，直接对应工单阶段 I。
- 类型轮流回填（round-robin）而非一类型挖到底：用户第二天打开就有近期全量数据，体验更好。
- 失败保留已落库部分 + 下次续传，不整批回滚。
- 密封结果类型 + `Skipped.Reason` 枚举，UI 能显示真实原因。

### 许可证限制
**AGPL-3.0-or-later**。轻记是本地优先闭源分发，AGPL 与本项目不兼容。**不复制任何代码文本**，仅采用「来源追踪表」「round-robin 回填」「撤权清理」等设计思想，自行实现。

---

## B4. AnthonyHervy/ALIS-HEALTH

| 项 | 值 |
|---|---|
| 仓库 | https://github.com/AnthonyHervy/ALIS-HEALTH |
| commit SHA | `f421201c731212fb0863332f59c7064a4230c3f0` |
| 最近提交 | 2026-06-16T19:34:17Z（半年无更新） |
| 许可证 | **AGPL-3.0** |
| 技术栈 | **TypeScript / React Native + 后端服务**（不是原生 Android） |
| Stars / 规模 | 2 / 2.3MB |

### 【源码事实】
- 仓库描述写的是 “Open Source Android Health Application”，但语言统计为 TypeScript，结构为 React Native + 服务端，与轻记（Kotlin 原生 + 无服务端）架构不同。
- 最近一个提交是 `merge: strict Garmin step preference` —— 说明它处理过「多设备步数优先级」问题。

### 【木木判断】只取产品与 AI 上下文思想
1. **「strict step preference」的存在本身印证一个事实**：多来源步数不能相加，必须有优先来源策略。轻记采用「按类型选主导来源」而不是求和。
2. AI 上下文分层：日摘要（today）→ 周期趋势（7/30 天）→ 关联分析（睡眠×运动×营养）。轻记实现为「按问题关键词选层」，不整包塞给模型。
3. 它的后端聚合层轻记**不采用**（轻记本地优先，无服务器）。

### 许可证限制
AGPL-3.0，且技术栈不通用。**零代码复制**，仅记录产品思路。

---

## B5. krtkygpta/Vital.ity

| 项 | 值 |
|---|---|
| 仓库 | https://github.com/krtkygpta/Vital.ity |
| commit SHA | `c22ea68e639e0c973dae239f2406a9224644baaa` |
| 最近提交 | 2026-10-07T16:12:55Z |
| 许可证 | **MIT** |
| 技术栈 | Kotlin + Compose，单 module，MIT（最宽松） |
| Stars / 规模 | 2 / **362KB**（极小） |

### 【源码事实】`HealthConnectManager`
- `getStatus()` 三态：`AVAILABLE / NOT_INSTALLED / UPDATE_REQUIRED`。
- `permissions` 是一个 22 条的硬编码合集（读 11 + 写 11），**一次性全要**——这正好是轻记要避免的反面。
- `readAllRecords()` 实现了**完整分页**：
```kotlin
do {
    val response = client.readRecords(ReadRecordsRequest(recordType, timeRangeFilter, pageToken = pageToken))
    allRecords.addAll(response.records)
    pageToken = response.pageToken
} while (pageToken != null)
```
- `catch (e: CancellationException) { throw e }` 显式重抛，其余 `catch (e: Exception)` 记日志返回空。
- **未使用 Changes API**，全靠「按时间范围重读」。

### 【木木判断】
- 分页写法标准，可直接采用（MIT，且是官方 API 的自然写法）。
- 其余为反面教材：权限全量申请、无 Changes API、无去重指纹 → 说明「只是一个仪表盘」，不是同步引擎。
- UI 层：Material 3 Expressive、日/周/月趋势图、hypnogram 睡眠图，可作健康数据中心的视觉参考（轻记按其主题 Token 重画，不复制代码）。

---

## B6. 横向对照结论

| 维度 | health-samples | Hangry | OpenVitals | ALIS | Vital.ity | **轻记 V3 采用** |
|---|---|---|---|---|---|---|
| Changes API | ✅ 标准 | 部分（游标+窗口） | ✅ 分组+回填 | 不详 | ❌ | ✅ 按类型独立 token |
| 去重 | ❌ | ✅ SHA-256 指纹 | ✅ clientRecordId 指纹 | 部分 | ❌ | ✅ SHA-256 指纹唯一索引 |
| 删除同步 | ✅ DeletionChange | 「查不到≠删除」 | ✅ DeletionChange | 不详 | ❌ | ✅ DeletionChange + 不按缺失删 |
| 历史导入 | 示例级 | ✅ 7/14 天分块 | ✅ round-robin | 不详 | 按范围重读 | ✅ 7 天分块 + 分页 + 断点 |
| 来源追踪 | 读 DataOrigin | ✅ sourcePackage | ✅ 独立来源表 | 优先来源 | 读 DataOrigin | ✅ 记录级 sourcePackage + 撤权清理 |
| 错误分类 | ✅ UI 状态 | ✅ SyncStatus | ✅ 密封结果 | 不详 | 弱 | ✅ 7 类密封错误 |
| 权限按需 | ✅ | ✅ per-type | ✅ | 不详 | ❌ 全量 | ✅ 按功能分组申请 |
| 许可证 | Apache-2.0 | Other | AGPL-3.0 | AGPL-3.0 | MIT | — |

### 许可证处置
| 仓库 | 处置 |
|---|---|
| health-samples（Apache-2.0） | 可参考 API 用法，无文本复制 |
| Hangry（Other） | **仅设计思想**，不复制文本 |
| OpenVitals（AGPL-3.0） | **仅设计思想**，不复制文本（AGPL 与本地优先闭源分发不兼容） |
| ALIS-HEALTH（AGPL-3.0） | **仅产品思路**，零代码 |
| Vital.ity（MIT） | 分页写法可直接采用 |

> 本轮实现全部为**独立编写**：所有类名、字段、函数按轻记现有代码风格命名（`HealthConnect*` 前缀、`recordType` 常量、中文注释习惯），不引入任何第三方健康库，未新增依赖。

---

## B7. 对轻记的直接结论

1. **V1 的 `readChangesToken` 必须废弃重写**：一个 token 无法覆盖 16 类型，必须按类型（或类型组）独立领取与持久化。
2. **必须有记录级表**：只有快照无法回答「这条步数是谁写的」「这条记录被源端删了没有」。指纹唯一索引是幂等的根。
3. **撤权清理要分清来源**：撤权只删「其它 App 写的」，轻记自己写回的不删（工单阶段 I 要求「撤销权限不能擅自删除用户已有的本地数据」）。
4. **日历口径统一**：睡眠归起床日（轻记 `sleep_record` 已是此规则，与 Hangry 一致）。
5. **多来源不求和**：按类型选主导来源，其余来源保留但不进统计。
6. **错误必须分类到 UI**：`Skipped` / `Partial` / `Failed` 各有文案，禁止「0 步」冒充成功。

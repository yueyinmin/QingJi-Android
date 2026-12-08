# QJ-HEALTH-PLATFORM-V3 · 架构设计（阶段 C）

基线：`6b81553`（`feature/theme-design-system-edge-to-edge-v2`）
目标分支：`feature/health-platform-v3`
设计原则：**沿用现有包结构，不新建平行体系，不改既有业务公式。**

---

## 1. 数据链路

```
Health Connect Provider
        │
        ├─ HealthConnectManager        可用性 5 态
        ├─ HealthConnectPermissionManager  权限（按功能组申请）
        │
        ├─ HealthConnectRecordMapper    Record → ExternalHealthRecord（指纹 / 单位 / 日期归属）
        │
        ├─ HealthConnectChangesSyncer   增量：按类型独立 token，getChanges 循环
        ├─ HealthConnectHistoryImporter 历史：7 天窗口 + pageToken 分页 + 断点续传
        │
        ├─ ExternalHealthRepository     幂等写入（指纹唯一）+ 撤权清理 + 删除标记
        │        │
        │        └─ external_health_record（Room 27）
        │
        ├─ ExternalHealthAggregator     日聚合：按类型选主导来源，禁止跨来源相加
        │        │
        │        └─ health_connect_daily_snapshot（沿用既有表）
        │
        ├─ HealthConnectExerciseImporter  运动 → workout_session（沿用）
        ├─ HealthConnectSleepImporter     睡眠 → sleep_record（新，走既有唯一索引）
        ├─ HealthConnectWeightImporter    体重 → weight_log（新）
        │
        ├─ DailyHealthRepository          轻记自有统计（不改口径）
        └─ HealthContextProvider          AI 上下文（按问题选层）
```

---

## 2. 新增 Room 表（version 26 → 27）

`external_health_record` —— **记录级外部健康数据**，唯一一张新表。

| 列 | 类型 | 说明 |
|---|---|---|
| id | INTEGER PK autoincrement | |
| recordType | TEXT NOT NULL | `HealthConnectDataTypes` 常量（steps/sleep/weight/…） |
| recordDate | TEXT NOT NULL | ISO 日期，**睡眠 = 起床日**，其余 = 起始日 |
| sourcePackage | TEXT NOT NULL | DataOrigin 包名，来源追踪根 |
| externalRecordId | TEXT NOT NULL | HC `metadata.id` |
| fingerprint | TEXT NOT NULL | SHA-256，幂等键 |
| startTime / endTime | INTEGER NOT NULL | epoch 毫秒，原始区间完整保留 |
| primaryValue | REAL NOT NULL | 主值（步数=步；睡眠=分钟；体重=kg；营养=kcal；饮水=ml；心率=bpm） |
| secondaryValue / tertiaryValue | REAL NULL | 睡眠=深睡/REM 分钟；体重=体脂%；营养=蛋白/碳水（见 unit） |
| unit | TEXT NOT NULL | `count` / `min` / `kg` / `kcal` / `ml` / `bpm` / `percent` |
| extraJson | TEXT NOT NULL DEFAULT '' | 阶段明细、运动类型等扩展，不塞进固定列 |
| lastModifiedTime | INTEGER NOT NULL DEFAULT 0 | 源端最后修改，用于更新判定 |
| deletedAt | INTEGER NULL | 源端删除标记（软删，可审计） |
| importedAt | INTEGER NOT NULL DEFAULT 0 | |

索引：
- `UNIQUE(fingerprint)`
- `(recordDate, recordType)`
- `(recordType, sourcePackage, externalRecordId)` — 源端更新命中用
- `(deletedAt)`

迁移：`MIGRATION_26_27` 只 `CREATE TABLE` + `CREATE INDEX`，一行旧数据不动。`@ColumnInfo(defaultValue=…)` 与 SQL DEFAULT 逐字一致。

**为什么不复用 `health_connect_sync_record`**：那是「同步簿记」（映射本地实体），现有 V1 生产代码零调用；本轮保留不动（不删表、不破坏），新表专库存「值本身」，职责单一，避免一张表两个含义。

---

## 3. 幂等与去重

### 3.1 指纹
```kotlin
fun fingerprint(type, pkg, externalId, startMs, endMs, primaryValue): String =
    sha256("$type|$pkg|$externalId|$startMs|$endMs|$primaryValue")
```
- 同一记录重复同步 → 指纹相同 → `UNIQUE` 冲突 → `Upsert` 覆盖，行数不涨。
- 源端「编辑」了记录（值变、ID 不变）→ 指纹变 → 新行插入，再用 `(recordType, sourcePackage, externalRecordId)` 找到旧行软删。**这是唯一能同时满足「值变了要更新」和「ID 相同不能堆积」的做法**。
- **同一日期可有多条合法记录**（多条步数记录、多段睡眠）：**绝不按日期去重**，只按指纹/记录 ID。

### 3.2 「查不到 ≠ 删除」
历史回填某窗口读完，若本地有该窗口内、该类型、**同一来源**的记录而本次没读到 → 标记 `deletedAt`（工单 D5 要求「获取删除记录」）。但仅当：
- 该类型权限仍授予
- 该窗口读取成功（非异常）
- 记录完整落在窗口内（跨窗口边界的记录跳过，避免误删）

Changes API 的 `DeletionChange` 直接按 `recordId` 软删，优先级最高。

### 3.3 撤权清理
某类型权限被撤 → 删除该类型的**外部来源记录**（所有 `sourcePackage != 轻记包名` 的行）。轻记自己写回的不动（工单阶段 I）。

---

## 4. Changes API 实现

```kotlin
// 每个类型独立 token，存 health_connect_sync_state.changesToken
for (type in grantedTypes) {
    val state = stateDao.get(type)
    val token = state?.changesToken?.takeIf { it.isNotBlank() }
        ?: client.getChangesToken(ChangesTokenRequest(setOf(recordClassOf(type)))).also { saveToken(type, it) }

    var cursor = token
    do {
        val resp = client.getChanges(cursor)
        if (resp.changesTokenExpired) { dropToken(type); break }   // 下次重建
        applyChanges(type, resp.changes)                            // 落库成功
        saveToken(type, resp.nextChangesToken)                      // 落库后才推进游标
        cursor = resp.nextChangesToken
    } while (resp.hasMore)
}
```
要点：
- **token 与类型集合绑定** → 必须单类型取，不能 16 类型共用一个。
- **先落库，后推进 token**。落库失败保留旧 token（工单 D4）。
- `changesTokenExpired=true` → 清空 token，回退为「最近 30 天窗口全量重读」，不报错给用户。
- `hasMore` 循环，单次上限 50 轮防死循环。

---

## 5. 历史导入

- 默认 90 天，可选 7 / 30 / 90 / 365。
- 窗口 7 天一块（`ChunkDays = 7`）。
- 每块内按类型分页读：`ReadRecordsRequest(pageSize = 1000, pageToken = …)` 循环到 `pageToken == null`。
- 进度：`(已处理块 / 总块)`，通过 `StateFlow<SyncProgress>` 给 UI。
- 断点：`health_connect_sync_state.historyStartTime` 记录已回填到的时间点，中断后从该点继续。
- 幂等：靠指纹，重复回填不产生新行。
- **不做**「整年一次读进内存」。

---

## 6. 多来源统计口径（禁止简单相加）

`ExternalHealthAggregator`：
1. 按 `(recordType, sourcePackage)` 分组，各组当日求和 → 得到「每个来源的当日总量」。
2. **选主导来源**：取当日总量最大的来源作为该类型的统计来源。
3. 其余来源的数据**保留在库里**（可展示「还有 X 个来源」），但不进统计。
4. 权重类（体重、体脂）不求和，取当日最晚一条。
5. 睡眠：取当日最长一段为主睡眠，其余为小睡单列。

理由：手机与手表同时记录同一天步数，是**同一次活动的两份观测**，相加会把 8 000 步算成 16 000 步。取最大值是保守且可解释的策略。

---

## 7. 错误分类

```kotlin
sealed class HealthSyncError {
    object NoData              // 成功但无记录
    object PermissionDenied    // 一个有效权限都没有
    data class PartialPermission(val granted: Set<String>)  // 只授了一部分
    object ProviderUnavailable // 未安装 / 需更新 / 系统不支持
    object TokenExpired        // 已内部恢复，仅记录
    data class ReadFailed(val detail: String)   // RPC 失败
    data class ParseFailed(val recordType: String, val detail: String)
    data class DbFailed(val detail: String)
}
```
UI 上每类有独立文案，**不允许「0 步」冒充成功**。

---

## 8. AI 健康上下文

`HealthContextProvider.buildFor(question): String`
- 关键词路由：
  - 运动/步数/跑步/走路/消耗 → 运动层（步数、距离、活动千卡、运动时长）
  - 睡眠/睡/困/熬夜 → 睡眠层（时长、主睡眠区间、最近 7 天均值）
  - 体重/胖/瘦/减脂 → 体重层 + 饮食层 + 运动层（组合趋势）
  - 心率/心跳 → 心率层
  - 泛健康/整体/怎么样 → 概览层（当日 + 7 天均值，最多 12 行）
- **无匹配关键词 → 只给概览层**，不读全量。
- 每次最多 7 天数据，字符上限 1 200，与 `ContextBuilder.maxSummaryChars` 对齐。
- 只读，不参与任何写入；写入仍走 Proposal → ActionCard → 用户确认 → Executor。

---

## 9. 与轻记既有业务的边界

| 业务 | 整合方式 | 不改动 |
|---|---|---|
| 运动 | 沿用 `HealthConnectExerciseImporter` → `TrainingRepository.saveUnifiedSession` | MET、热量公式、力量/有氧区分 |
| 睡眠 | 新 `HealthConnectSleepImporter` → `sleep_record`（走已有 `(sourceType, externalId)` 唯一索引） | 手动记录与用户修正优先 |
| 体重 | 新 `HealthConnectWeightImporter` → `weight_log` | 体重曲线口径 |
| 饮食 | 记录级落库 + 每日统计读取；写回不变 | `FoodLog` 结构与营养公式 |
| 饮水 | 记录级落库 + 与 `water_log` 对账展示 | 饮水目标逻辑 |
| 每日统计 | `DailyHealthSummaryEntity` **不改**（轻记自有口径）；HC 快照单独一张表，UI 并列展示 | 两者不互相覆盖 |

---

## 10. 预计修改文件

新增：
```
data/local/entity/ExternalHealthRecordEntity.kt
data/local/dao/ExternalHealthRecordDao.kt
data/repository/ExternalHealthRepository.kt
healthconnect/HealthConnectRecordMapper.kt
healthconnect/HealthConnectChangesSyncer.kt
healthconnect/HealthConnectHistoryImporter.kt
healthconnect/HealthConnectSleepImporter.kt
healthconnect/HealthConnectWeightImporter.kt
healthconnect/ExternalHealthAggregator.kt
healthconnect/HealthSyncError.kt
healthconnect/SyncProgressState.kt
ai/health/HealthContextProvider.kt
ui/screen/health/HealthDataCenterScreen.kt（重写）
ui/viewmodel/HealthDataCenterViewModel.kt（重写）
```

修改：
```
data/local/AppDatabase.kt          version 26→27 + MIGRATION_26_27 + DAO 注册
healthconnect/HealthConnectSyncEngine.kt   编排重写（变化 + 历史 + 聚合 + 快照）
healthconnect/HealthConnectDataReader.kt   分页 + 错误分类（不再吞错）
healthconnect/HealthConnectSyncWorker.kt   错误分级 + 退避
healthconnect/HealthConnectSyncScheduler.kt 任务去重与取消
ai/agent/ContextBuilder.kt                 挂载健康上下文
```

不动：
```
训练 MET、运动热量、营养公式、食物识别、AI 写入保护、NavHost 结构、DB 既有表
```

---

## 11. 测试策略

可自动化（Robolectric / 纯 JVM）：
- 指纹计算与稳定性、单位换算、日期归属（睡眠=起床日）、跨午夜边界
- 主导来源选择、不跨来源相加、权重取最晚
- Changes token 生命周期（先落库后推进 / 失效重建 / 空 token 领取）
- 撤权清理只删外部来源
- 「查不到 ≠ 删除」的窗口边界保护
- 错误分类映射
- AI 上下文关键词路由（选层正确、超限截断）

必须真机（无法在本机验证，报告中如实标注）：
- OPPO 健康是否写入 HC、授权流程、同步延迟
- 首次授权系统弹窗、部分授权、撤销后重新授权
- 后台同步、重启后恢复
- 深色模式下的健康数据中心视觉

# QJ-HEALTH-DATA-ARCHITECTURE-V6.1 · 统一健康数据中心

- 分支：`feature/health-agent-v6.1`
- 代码位置：`app/src/main/java/com/qingji/app/health/data/`（6 个文件，共 1 304 行）

> 一句话：所有健康数据（本地 + 外部）只有一个查询入口 `HealthDataRepository`，只产出一种结果 `HealthDataResult<T>`，Agent 工具、界面、诊断都用同一份口径。**没有第二套求和逻辑。**

---

## 1. 分层

```text
Room / Health Connect
   │  (LocalHealthSource / ExternalHealthSource)
   ▼
RoomHealthDataSource.kt   ← 适配层：把 Repository 与 HC 记录包成统一原始点
   │
   ▼
DefaultHealthDataRepository.kt   ← 唯一聚合/合并/判定实现
   │   ├─ HealthDataDeduplicator     去重
   │   ├─ HealthDataQualityEvaluator 新鲜度/质量/完整度
   │   └─ HealthDataTimeRange        统一时间范围
   ▼
HealthDataResult<T>  →  HealthDataTools(13 个)  →  Agent  /  UI  /  输出校验
```

| 文件 | 行数 | 职责 |
|---|---|---|
| `HealthDataModels.kt` | 295 | 枚举 + 13 个域模型 + `HealthDataResult` |
| `HealthDataTimeRange.kt`（在 Models 内） | — | 时间范围值对象（时区、跨午夜、上下限） |
| `HealthDataRepository.kt` | 112 | 接口 + 原始点 + 两个 Source 抽象 |
| `DefaultHealthDataRepository.kt` | 626 | 唯一实现：合并规则、缺失判定、来源选择 |
| `HealthDataDeduplicator.kt` | 64 | 同来源重复同步去重 |
| `HealthDataQualityEvaluator.kt` | 61 | 新鲜度/质量/完整度 |
| `RoomHealthDataSource.kt` | 146 | Room 与 HC 适配 + `HealthDataRepositoryFactory` |

## 2. 统一模型

### 2.1 来源

```kotlin
enum class HealthDataSource { LOCAL_QINGJI, HEALTH_CONNECT, MANUAL_INPUT, AI_ESTIMATED, OTHER_EXTERNAL }
```

`AI_ESTIMATED` 存在的唯一目的：任何模型推算出来的数必须能被标出来，界面与回答都不许把它说成实测。

### 2.2 结果信封

```kotlin
data class HealthDataResult<T>(
    val data: T?,
    val source: List<HealthDataSource>,
    val startTime: Instant?, val endTime: Instant?,
    val syncedAt: Instant?,
    val freshness: DataFreshness,     // FRESH / STALE / UNKNOWN
    val quality: DataQuality,         // VERIFIED / PARTIAL / ESTIMATED / MISSING / CONFLICTED / UNSUPPORTED
    val completeness: Float,
    val warnings: List<String>
)
```

配套工厂：`missing(reason)`、`unsupported(reason)`。**`data == null` 永远不转 0**，这一点有测试锁住（`DefaultHealthDataRepositoryTest.没有记录时返回 null 而不是 0`）。

### 2.3 域模型（11 个查询 + 2 个档案）

`NutritionSummary`、`WeightTrend`、`WaterSummary`、`SleepSummary`（含 `nights: List<SleepNight>`）、`ExerciseSummary`、`TrainingSummary`、`StepsSummary`、`DistanceSummary`、`HeartRateSummary`、`EnergySummary`、`ExternalOverview`、`HealthProfileSummary`、`HealthGoalsSummary`。

> 睡眠趋势不单独建模型：`getSleepSummary(range)` 已返回逐夜 `nights`，趋势从同一份数据算，避免两个口径。

## 3. 时间规则

```kotlin
data class HealthDataTimeRange(val start: LocalDate, val end: LocalDate, val zoneId: ZoneId)
```

| 规则 | 实现 | 测试 |
|---|---|---|
| 用户本地自然日 | 由 `zoneId` 换算 `LocalDate`，不用 UTC 日期 | `HealthDataTimeRangeTest` |
| 最多 366 天 | `MAX_SPAN_DAYS = 366`，超出抛 `IllegalArgumentException` | `超过一年直接拒绝` |
| 起止倒序拒绝 | `end < start` 抛异常 | `起止倒序被拒绝` |
| 夏令时/跨午夜 | 先用 `LocalDate` 定界，再按需换 `Instant`，不靠 `plusHours(24)` | `夏令时不改变自然日边界` |
| 历史日期 | 工具与界面都按用户选的日期构造 range，不回退今天 | `getDailySummary` 用例 |

## 4. 合并与去重规则（唯一口义）

| 场景 | 规则 | 理由 |
|---|---|---|
| 同一天，本地有记录 | **本地优先**，外部只作补充 | 用户亲手记的更可信 |
| 同一天，本地无记录 | 用外部（HC） | 手表/手机是当时唯一来源 |
| 同一天，两个外部来源都有步数 | 取**主导来源**（单来源最大/最长那条链路），**不相加** | 手机与手表会把同一次走路算两遍 |
| 同来源重复同步 | `HealthDataDeduplicator.dedupeSameSource()` 按 `type+source+start+end+primaryValue` 去重，保留 `importedAt` 最新 | 增量同步会重复投递 |
| 单点数据（体重） | 不编造变化率，`WeightTrend` 单点时 `changeKg = null` | 一个点没有趋势 |
| 无记录 | `missing("该时间段没有记录")` | 缺失不是 0 |
| 未授权 | `unsupported("未授权读取 X")` | 未授权不是缺失 |

代码位置：`DefaultHealthDataRepository.kt` 的「同一天本地优先」分支与 `dominantTotal`（`ExternalHealthAggregator`，本轮抽出为公开方法）。

## 5. 数据质量判定

`HealthDataQualityEvaluator`：

| 判定 | 规则 |
|---|---|
| `freshness` | `syncedAt` 距今 ≤ **24 小时** 为 `FRESH`，超过为 `STALE`，无 `syncedAt` 为 `UNKNOWN` |
| `quality` | 全量数据 `VERIFIED`；部分来源缺 `PARTIAL`；含估算 `ESTIMATED`；无数据 `MISSING`；多源冲突且无法选主导 `CONFLICTED`；不支持 `UNSUPPORTED` |
| `completeness` | 该范围内「有记录的天数 / 应有天数」 |
| `staleWarning` | `STALE` 时产出「数据截至 X，可能不是最新」提示，随回答一起给出 |

## 6. 权限未知 ≠ 不支持

`ExternalHealthSource.grantedTypes()` 返回 `Set<String>?`：

- 返回集合：按集合判定「已授权 / 未授权」。
- 返回 `null`：**拿不到权限状态**（例如 HC 不可用），此时只能说「没有数据」，**不许断言「不支持」**。

这是 V6.1 修掉的一个真实风险：把「查询失败」写成「设备不支持」，用户会以为功能坏了。

## 7. 工厂与依赖方向

```kotlin
HealthDataRepositoryFactory.create(context)  // → DefaultHealthDataRepository(RoomLocalHealthSource, HealthConnectExternalSource)
```

- 依赖方向单向：`health/data` 依赖 `data/local` 与 `healthconnect`，**反向没有任何依赖**。
- `health/data` 不 import 任何 `ui/*`、`ai/*`（Agent 工具反过来依赖它）。

## 8. 与既有模块的边界（没有重造 V3）

| V3 已有 | V6.1 的处理 |
|---|---|
| `HealthConnectRepository` / `SyncEngine` / `ChangesSyncer` | 原样复用，只读 `external_health_record` |
| `ExternalHealthAggregator` | 复用；新增公开 `dominantTotal()` 供统一层调用 |
| `ExternalHealthRepository` | 复用；新增 `sourceStats()` 供界面展示来源 |
| `SleepRepository` / `TrainingRepository` / `QingJiRepository` | 通过 `RoomLocalHealthSource` 适配，**不改它们的业务方法** |
| `HealthContextProvider` | 保留，不删不改语义 |

## 9. 已知限制（如实记录）

1. **体脂/身高/血氧/血压**没有进入统一层模型：这些目前只由旧 `get_body_metrics` 读 `MeasurePoint`，Agent 问「体脂多少」走的是旧工具。补齐属于后续工单。
2. **外部营养/饮水与本地饮食不做相加**：同一天外部营养只在 `ExternalOverview` 里体现，不与 `food_log` 合并——宁可少算，不可双计。
3. `completeness` 按「天」算，不按「数据类型」算；一天内只记了体重也算这天有记录。

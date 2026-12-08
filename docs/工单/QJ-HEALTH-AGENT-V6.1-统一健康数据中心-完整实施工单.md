你说得对。上一版虽然列出了很多模块，但更偏向开发范围和验收目标，还没有把关键实现方案、模块之间的调用关系、数据处理规则、异常处理和逐项验收步骤全部写实，WorkBuddy 仍然需要自己补充大量设计。

这次我把它补成真正可以执行的工程工单：不仅告诉它要做什么，还明确规定怎么接、怎么处理数据、怎么调用、怎么写入、怎么测试，以及什么情况才算完成。不再让它只交接口和架构文档。

# QJ-HEALTH-AGENT-V6.1
# 统一健康数据中心 + AI Agent 完整闭环
## 完整实施工单（最终执行版）

**项目：** QingJi / 轻记
**仓库：** `yueyinmin/QingJi-Android`
**开发分支：** `feature/health-agent-v6.1`
**基线：** 以执行当天 Git 实际 HEAD 为准
**目标：** 完成轻记本地健康数据、外部健康平台、AI Agent、健康分析、计划调整和安全写入的完整链路。

---

# 0. 本次任务的最终定义

本次不是单纯升级 AI 聊天，也不是只增加 Health Connect 权限。

本次必须将以下系统真正连接起来：

```text
手机 / 手表 / 手环 / 用户手动记录
                |
                v
       健康数据采集与同步
                |
                v
       统一健康数据中心
                |
                v
       健康数据查询与计算引擎
                |
                v
       AI Agent 意图识别
                |
                v
       按需选择健康数据工具
                |
                v
       跨领域健康分析
                |
                v
       健康建议 / 修改提案
                |
                v
          用户确认
                |
                v
       ProposalExecutor
                |
                v
        业务数据库写入
                |
                v
       写入结果验证与审计
                |
                v
       AI 反馈最终执行结果
```

最终必须实现：

1. 轻记本地健康数据可以统一读取。
2. 已接入的外部健康数据可以统一读取。
3. OPPO 健康在实际支持的设备和数据类型范围内完成联动。
4. AI 能根据问题判断需要读取哪些数据。
5. AI 能进行单领域和跨领域健康分析。
6. AI 能识别缺失、过期、重复和不可信数据。
7. AI 能提出健康目标和训练计划修改建议。
8. 所有业务修改都必须由用户确认。
9. 用户确认后真正执行业务写入。
10. 系统验证写入结果，并保存审计记录。
11. Agent 能处理任务取消、失败、恢复和并发请求。
12. 整套系统在普通 Android 设备上可用，不强制依赖自建服务器或端侧大模型。

**不接受只完成接口定义、模拟数据、空实现、Prompt 改写或演示性质的实现。**

---

# 1. 执行前置要求

## 1.1 Git 基线确认

开始前执行：

```bash
git status --short
git branch --show-current
git rev-parse HEAD
git log -10 --oneline
```

记录：

- 当前分支。
- 当前 HEAD。
- 工作区状态。
- 最近提交。
- 当前数据库版本。
- 当前测试数量。
- 当前 Debug / Release 构建状态。

创建：

`feature/health-agent-v6.1`

不得覆盖用户未提交的工作。

不得直接修改 main。

不得自动推送、合并或发布。

## 1.2 现有代码审计

必须搜索真实源码，禁止按照旧报告猜测文件位置。

重点审计以下模块：

**AI Agent**

- `HealthIntent.kt`
- `QingJiAgent.kt`
- `AgentEvent.kt`
- `AgentTaskManager.kt`
- `ModelGateway.kt`
- `AiChatViewModel.kt`
- `ToolRegistry.kt`
- `ToolExecutor.kt`
- `AiActionCardGenerator.kt`
- `ProposalManager`
- `ProposalExecutor`

**健康数据**

- `HealthContextProvider`
- `ExternalHealthRepository`
- `ExternalHealthAggregator`
- Health Connect 相关代码
- 饮食 Repository
- 运动 Repository
- 睡眠 Repository
- 体重 Repository
- 饮水 Repository
- 健康画像 Repository
- 训练计划 Repository
- 健康目标 Repository

**数据库**

- 主业务数据库。
- AI 数据库。
- 外部健康数据表。
- AI Task 表。
- Proposal 表。
- 消息表。
- 训练计划及健康目标表。

输出审计结果：

`docs/audit/QJ-HEALTH-AGENT-V6.1-BASELINE.md`

审计必须明确：

| 审计内容 | 必须提供的结果 |
|---|---|
| 本地健康数据 | 真实表、Entity、DAO、Repository |
| 外部健康数据 | 真实采集和存储实现 |
| Health Connect | 已接入的数据类型和权限 |
| OPPO 健康 | 实际数据通道和设备限制 |
| Agent 工具 | 已注册工具及实际调用路径 |
| 数据注入 | HealthContextProvider 的实际使用情况 |
| 数据库 | 主库和 AI 库版本 |
| 测试 | 当前测试基线 |
| 未完成内容 | 明确列出，不得隐藏 |

审计完成后继续实施，不需要等待用户确认。

---

# 2. 统一健康数据中心

## 2.1 建立统一数据访问层

新增或扩展：

```text
health/data/
    HealthDataRepository.kt
    HealthDataAggregator.kt
    HealthDataSourceResolver.kt
    HealthDataDeduplicator.kt
    HealthDataQualityEvaluator.kt
    HealthDataTimeRange.kt
    HealthDataModels.kt
```

具体目录根据当前工程分层确定，不允许为了照搬目录结构而重复创建已有类。

职责：

### HealthDataRepository

唯一统一健康数据查询入口。

至少提供：

```kotlin
interface HealthDataRepository {

    suspend fun getNutrition(
        range: HealthDataTimeRange
    ): HealthDataResult<NutritionSummary>

    suspend fun getWeightTrend(
        range: HealthDataTimeRange
    ): HealthDataResult<WeightTrend>

    suspend fun getWaterSummary(
        range: HealthDataTimeRange
    ): HealthDataResult<WaterSummary>

    suspend fun getSleepSummary(
        range: HealthDataTimeRange
    ): HealthDataResult<SleepSummary>

    suspend fun getExerciseSummary(
        range: HealthDataTimeRange
    ): HealthDataResult<ExerciseSummary>

    suspend fun getTrainingSummary(
        range: HealthDataTimeRange
    ): HealthDataResult<TrainingSummary>

    suspend fun getStepsSummary(
        range: HealthDataTimeRange
    ): HealthDataResult<StepsSummary>

    suspend fun getHeartRateSummary(
        range: HealthDataTimeRange
    ): HealthDataResult<HeartRateSummary>

    suspend fun getEnergySummary(
        range: HealthDataTimeRange
    ): HealthDataResult<EnergySummary>

    suspend fun getHealthProfile(): HealthDataResult<HealthProfile>

    suspend fun getHealthGoals(): HealthDataResult<HealthGoals>
}
```

这是接口设计目标。必须根据当前项目实际数据结构实现，不得为了满足签名而创建没有数据来源的假结果。

### HealthDataAggregator

负责：

- 跨 Repository 聚合。
- 多来源数据合并。
- 按时间范围统计。
- 数据缺失判断。
- 来源冲突处理。
- 统一统计口径。

### HealthDataDeduplicator

负责：

- 外部重复同步去重。
- 相同来源记录去重。
- 跨来源重复记录识别。
- 保留原始来源信息。
- 防止重复计入热量、步数、运动时长等汇总。

### HealthDataQualityEvaluator

负责：

- 数据是否完整。
- 数据是否过期。
- 数据是否估算。
- 数据是否存在冲突。
- 是否具备分析条件。

## 2.2 统一数据模型

建立以下统一模型：

```kotlin
enum class HealthDataSource {
    LOCAL_QINGJI,
    HEALTH_CONNECT,
    MANUAL_INPUT,
    AI_ESTIMATED,
    OTHER_EXTERNAL
}

enum class DataFreshness {
    FRESH,
    STALE,
    UNKNOWN
}

enum class DataQuality {
    VERIFIED,
    PARTIAL,
    ESTIMATED,
    MISSING,
    CONFLICTED,
    UNSUPPORTED
}

data class HealthDataResult<T>(
    val data: T?,
    val source: List<HealthDataSource>,
    val startTime: Instant?,
    val endTime: Instant?,
    val syncedAt: Instant?,
    val freshness: DataFreshness,
    val quality: DataQuality,
    val completeness: Float,
    val warnings: List<String>
)
```

要求：

1. `data == null` 不得自动转成 0。
2. 估算值必须明确标记。
3. 多来源数据必须保留来源列表。
4. 过期数据不能标记为最新。
5. 未授权数据返回明确状态。
6. 不支持的数据类型返回 UNSUPPORTED。
7. 数据库原始记录不能因为聚合而丢失。
8. 不允许为了生成 AI 上下文而覆盖原始数据。

## 2.3 统一时间处理

所有健康查询使用统一时间范围对象：

```kotlin
data class HealthDataTimeRange(
    val start: Instant,
    val end: Instant,
    val zoneId: ZoneId
)
```

必须处理：

- 用户所在时区。
- 当地自然日。
- 跨午夜。
- 夏令时。
- 不同数据来源的时间格式。
- 设备时区变化。
- 历史日期查询。

不能简单使用 UTC 日期代替用户当地日期。

历史日期分析必须读取用户选定日期，不能错误地回退到今天。

---

# 3. 外部健康数据接入

## 3.1 Health Connect 正式接入

首先复用当前项目已有实现。

如果缺少正式实现，则完成：

```text
health/connect/
    HealthConnectManager.kt
    HealthConnectAvailability.kt
    HealthConnectPermissionManager.kt
    HealthConnectReader.kt
    HealthConnectSyncManager.kt
    HealthConnectChangeTracker.kt
    HealthConnectDataMapper.kt
```

必须遵循当前 Android 官方 Health Connect SDK 和权限要求。

不能使用未经授权的私有接口。

## 3.2 数据类型

按当前 SDK 和设备支持情况接入：

| 数据领域 | 数据类型 |
|---|---|
| 步数 | Steps |
| 距离 | Distance |
| 心率 | Heart Rate |
| 静息心率 | Resting Heart Rate |
| 睡眠 | Sleep Session |
| 运动 | Exercise Session |
| 活动热量 | Active Calories Burned |
| 总热量 | Total Calories Burned |
| 体重 | Weight |
| 身高 | Height |
| 体脂 | Body Fat |
| 血氧 | Oxygen Saturation |
| 血压 | Blood Pressure |

营养和水分数据在来源应用真实提供且授权允许时接入。

对于不支持的数据类型：

- 不创建虚假数据。
- 不返回 0。
- 显示未支持或无数据。
- 不影响其他数据类型正常工作。

## 3.3 权限管理

实现独立权限管理。

必须支持：

- 检查 Health Connect 可用性。
- 检查 SDK 版本及系统支持。
- 查询当前授权状态。
- 按需申请权限。
- 部分授权。
- 权限撤销检测。
- 重新授权。
- 断开连接。
- 权限不足时降级。

禁止一次性强制申请全部健康权限。

AI 查询某项数据时，如果没有权限，应明确提示用户授权，而不是假装查询成功。

## 3.4 首次同步

实现首次同步流程：

```text
检查 Health Connect
        |
检查权限
        |
读取支持的数据类型
        |
按分页获取历史数据
        |
转换统一数据模型
        |
执行去重
        |
写入外部健康数据存储
        |
记录同步游标和时间
        |
更新同步状态
```

必须限制首次同步的历史时间范围，避免无限制读取全部数据。

具体历史窗口应根据 SDK 限制和产品需要确定，并记录在配置中。

## 3.5 增量同步

实现增量同步。

要求：

- 使用 Health Connect 当前支持的变更令牌或等价机制。
- 记录同步游标。
- 记录新增记录。
- 记录更新记录。
- 处理删除记录。
- 同步中断后能够继续。
- 同一批数据重复执行不会重复入库。
- 令牌失效时安全重新建立同步基线。

同步过程必须可观测：

```text
IDLE
CHECKING_PERMISSION
SYNCING
SUCCESS
PARTIAL_SUCCESS
FAILED
PERMISSION_REQUIRED
UNAVAILABLE
```

## 3.6 OPPO 健康联动

单独调查 OPPO 健康的数据通道。

必须在真实设备上验证：

1. OPPO 健康是否安装。
2. Health Connect 是否可用。
3. OPPO 健康是否写入对应数据类型。
4. 轻记是否具有读取权限。
5. 读取到的数据是否真实。
6. 数据来源是否能够识别。
7. 时间戳和单位是否正确。

如果 OPPO 通过 Health Connect 间接提供数据，就明确标记：

`OPPO 健康 → Health Connect → 轻记`

不能声称轻记已经直接接入 OPPO 私有接口。

如果 OPPO 当前版本没有提供某类数据，记录实际限制并保证其他数据正常运行。

输出：

`docs/audit/QJ-OPPO-HEALTH-INTEGRATION.md`

---

# 4. 健康数据同步管理 UI

在轻记现有设置体系中增加健康数据管理入口。

不要新建与现有 UI 不一致的独立设计体系。

页面至少包括：

### 4.1 连接状态

展示：

- Health Connect 是否可用。
- 当前连接状态。
- 最近同步时间。
- 最近同步结果。
- 当前可用数据类型。

### 4.2 权限管理

按数据类型展示：

- 已授权。
- 未授权。
- 不支持。
- 已撤销。

用户可以独立授权或取消授权。

### 4.3 同步操作

支持：

- 首次同步。
- 手动同步。
- 自动同步状态。
- 同步失败重试。
- 查看最近同步结果。

### 4.4 数据来源

展示数据来源，例如：

```text
步数
来源：Health Connect
最近同步：今天 18:30

睡眠
来源：Health Connect
最近同步：今天 08:10

体重
来源：轻记手动记录
```

没有真实数据时显示无数据状态。

不得使用固定示例数据冒充真实同步。

---

# 5. AI 健康数据工具体系

## 5.1 建立统一工具层

新增或扩展：

`HealthDataTools.kt`

所有健康工具必须通过 HealthDataRepository 读取数据。

不允许 Agent 直接访问业务 DAO。

## 5.2 必须支持的工具

```text
get_daily_health_summary
get_nutrition_summary
get_weight_trend
get_body_metrics
get_water_summary
get_sleep_summary
get_sleep_trend
get_training_history
get_training_load
get_steps_summary
get_distance_summary
get_heart_rate_summary
get_energy_expenditure
get_health_profile
get_health_goals
get_external_health_data
```

可以合并职责相近的工具，但不能丢失对应领域的查询能力。

## 5.3 工具参数

每个工具必须支持必要的时间范围参数。

示例：

```json
{
  "startDate": "2026-12-01",
  "endDate": "2026-12-07",
  "sourceFilter": [
    "LOCAL_QINGJI",
    "HEALTH_CONNECT"
  ]
}
```

同时支持：

- 开始时间。
- 结束时间。
- 用户时区。
- 来源过滤。
- 是否包含估算数据。
- 必要时的分页参数。

参数必须经过验证。

禁止：

- 无限时间范围查询。
- 随意扩大用户指定的日期范围。
- 将未授权数据自动加入查询。
- 对缺失数据返回虚假数值。

## 5.4 工具结果格式

工具结果必须能够让 Agent 区分：

```text
数据值
数据单位
开始时间
结束时间
数据来源
数据质量
数据完整性
最近同步时间
警告信息
```

例如：

```text
步数：8236
来源：Health Connect
统计日期：2026-12-07
质量：VERIFIED
最近同步：2026-12-07 20:30
```

没有数据时：

```text
步数：无可用数据
原因：当前未授权步数读取
```

不能返回：

```text
步数：0
```

来代替未授权状态。

---

# 6. HealthIntent 和工具授权重构

## 6.1 统一意图体系

最终至少支持：

```text
CHAT
QUERY
ANALYSIS
ACTION
CLARIFY
```

支持多个领域：

```text
NUTRITION
WEIGHT
EXERCISE
TRAINING
SLEEP
WATER
STEPS
DISTANCE
HEART_RATE
ENERGY
HEALTH_PROFILE
GOALS
```

## 6.2 多意图处理

必须支持一个问题同时包含分析和动作。

例如：

“帮我分析最近睡眠和训练情况，并调整训练计划。”

结果应包括：

```text
intents:
  ANALYSIS
  ACTION

domains:
  SLEEP
  TRAINING

proposedActions:
  TRAINING_PLAN_UPDATE
```

不得因为先识别出 ANALYSIS，就丢失 ACTION。

## 6.3 按需授权

工具白名单由意图和数据领域共同决定。

示例：

| 用户输入 | 允许调用 |
|---|---|
| 你好 | 无工具 |
| 今天吃了多少热量 | 饮食 |
| 昨晚睡眠怎么样 | 睡眠 |
| 今天走了多少步 | 步数 |
| 最近体重变化 | 体重 |
| 最近睡眠和训练有什么关系 | 睡眠、训练 |
| 分析最近减脂效果 | 按需读取饮食、体重、运动等 |
| 分析并修改训练计划 | 相关数据读取 + 修改提案 |
| 我最近状态不好 | 先澄清 |

必须防止：

- 关键词误触发。
- 单个宽泛词授权过多工具。
- CHAT 默认读取全部健康数据。
- ANALYSIS 丢失 ACTION。
- 未授权领域被调用。

## 6.4 CLARIFY 机制

对于模糊问题，AI 必须先澄清。

例如：

“我最近状态不好。”

可以追问：

“你主要是睡眠不好、身体疲劳、训练状态下降，还是近期体重变化让你感到困扰？”

在用户回答前，不得无条件查询全部数据或直接给出确定性结论。

---

# 7. ModelGateway 正式接线

将现有 ModelGateway 接入真实 Agent 执行路径。

不得仅新增调用接口而不修改实际模型请求流程。

## 7.1 能力状态

统一采用：

```text
UNKNOWN
SUPPORTED
UNSUPPORTED
TEMPORARILY_UNAVAILABLE
```

每种能力独立判断：

- 普通文本。
- 流式输出。
- Tool Calling。
- 结构化输出。
- 图片输入。

## 7.2 能力验证

实现：

- Provider 配置读取。
- 用户 Key 状态检查。
- 能力探测。
- 验证时间持久化。
- 验证失败状态。
- 冷却状态。
- 恢复检测。

未验证不能直接认定不支持。

暂时不可用不能直接认定永久不支持。

## 7.3 路由策略

优先顺序：

1. 用户当前选择的 Provider。
2. 用户当前选择的模型。
3. 检查当前任务所需能力。
4. 当前模型可用时执行。
5. 当前模型不满足任务能力时，检查用户允许的备用模型。
6. 无合适模型时明确告知用户。

不能未经用户允许将用户请求发送给其他 Provider。

不能将不支持 Tool Calling 的普通模型当作具备工具调用能力的模型。

## 7.4 失败处理

必须处理：

- 网络错误。
- 请求超时。
- API Key 无效。
- Provider 限流。
- 模型不可用。
- Tool Calling 失败。
- 结构化输出解析失败。
- 用户取消。
- 流式响应中断。

失败时不得伪造成功消息。

---

# 8. AgentTask 生命周期与并发安全

## 8.1 修复全局 currentTask

当前全局任务变量存在串任务风险。

必须让每个 Agent 请求拥有独立 taskId。

建议：

```kotlin
data class AgentEventEnvelope(
    val taskId: String,
    val event: AgentEvent
)
```

所有事件必须带 taskId。

不能通过全局 currentTask 决定事件归属。

## 8.2 任务状态

统一：

```text
CREATED
RUNNING
WAITING_CONFIRMATION
COMPLETED
CANCELLED
FAILED
INTERRUPTED
```

所有状态变化持久化。

必须防止：

- 旧事件覆盖新任务。
- 已取消任务继续生成提案。
- 已完成任务再次变成 RUNNING。
- 重复事件导致重复写入。
- 应用重启后任务一直转圈。

## 8.3 任务与提案关联

必须建立真实关联。

一个任务可以关联多个提案。

推荐关联表：

```text
ai_agent_task_proposal
```

字段：

```text
id
taskId
proposalId
conversationId
userMessageId
createdAt
updatedAt
```

添加必要唯一索引，避免重复关联。

Proposal 状态变化必须能够反馈至对应 AgentTask。

## 8.4 双数据库一致性

主业务库和 AI 数据库不假设存在跨库事务。

必须使用：

- 幂等操作。
- 任务与提案关联。
- 业务执行结果记录。
- 启动时状态对账。
- 可重试状态更新。
- 操作审计。

测试：

1. 业务写入成功但 AI 任务更新失败。
2. AI 任务完成但消息保存失败。
3. 用户重复确认。
4. 提案执行失败。
5. 应用在执行中被杀死。
6. 应用重启后恢复。
7. 两个请求并发执行。

---

# 9. HealthOutputValidator 健康输出校验

新增：

`HealthOutputValidator.kt`

不能只依赖 Prompt。

必须对模型输出进行后置校验。

## 9.1 数据事实

检查：

- 是否有真实数据依据。
- 数据日期是否正确。
- 时间范围是否正确。
- 是否混淆历史和实时数据。
- 是否将估算值说成实测值。
- 是否将缺失值说成 0。
- 是否混淆活动热量和总能量。
- 是否将手动数据说成设备数据。

## 9.2 健康建议

检查：

- 不得伪造医疗诊断。
- 不得把单次异常数据直接解释为疾病。
- 数据不足时必须表达不确定性。
- 不得鼓励极端节食。
- 不得建议危险的快速减重方式。
- 不能根据不完整睡眠数据给出过度确定的训练结论。
- 出现明显紧急健康风险时提示及时寻求专业帮助。

## 9.3 确定性计算

关键指标由本地代码计算。

至少检查并统一：

- BMI。
- 体重变化。
- 体重变化率。
- 热量摄入汇总。
- 饮水汇总。
- 步数汇总。
- 距离汇总。
- 训练时长。
- 心率统计。
- 活动消耗。
- 训练负荷。

AI 只解释计算结果。

禁止让模型凭空计算关键健康指标并将结果当作真实数据。

---

# 10. 健康目标和训练计划修改

## 10.1 健康目标修改提案

完成：

`HEALTH_GOAL_UPDATE`

至少覆盖当前业务中已有的：

- 目标体重。
- 目标减重速度。
- 每日热量目标。
- 营养目标。
- 饮水目标。
- 运动目标。

不得为了满足列表而创建当前产品不支持的虚假目标字段。

执行流程：

```text
读取当前目标
    |
生成修改提案
    |
展示修改前后
    |
用户确认
    |
检查当前版本
    |
事务写入
    |
重新读取验证
    |
更新 Proposal 状态
    |
更新 AgentTask
    |
写入审计
```

必须解决并发修改问题。

用户在 AI 生成提案后手动修改目标，旧提案不能覆盖新数据。

## 10.2 训练计划修改提案

完成：

`TRAINING_PLAN_UPDATE`

支持当前训练计划中已经存在的字段：

- 训练日期。
- 动作。
- 组数。
- 次数。
- 重量。
- 有氧安排。
- 训练时长。
- 训练量。

执行前必须检查计划版本。

如果用户已经手动修改计划，则旧提案失效，并提示重新生成。

不能让 AI 直接写训练 DAO。

## 10.3 Proposal 执行安全

统一：

```text
AI 生成候选
    |
ProposalManager
    |
展示 ActionCard
    |
用户确认
    |
ProposalExecutor
    |
业务事务
    |
结果校验
    |
审计记录
```

确认操作必须幂等。

重复点击不能重复写入。

用户拒绝后不得继续执行。

---

# 11. ActionCard 与 AI 界面

保持现有轻记 AI 页面结构，不做无关视觉重构。

## 11.1 实时状态

使用真实 AgentEvent 显示：

```text
正在理解问题
正在读取健康数据
正在分析健康情况
正在生成建议
正在准备修改提案
等待确认
执行成功
执行失败
```

事件必须来自真实任务状态。

不能只显示固定思考动画。

## 11.2 数据依据展示

在有必要的健康分析后展示：

```text
分析依据

体重：轻记记录
睡眠：Health Connect
步数：Health Connect
训练：轻记训练记录

分析范围：最近 7 天
```

必须来自真实工具返回结果。

不要每条聊天消息都显示完整数据来源，避免界面冗余。

## 11.3 ActionCard

支持：

- 健康目标修改。
- 训练计划修改。
- 饮食记录建议。
- 运动记录建议。
- 自定义食物提案。
- 当前项目已有的其他安全写入业务。

卡片必须包含：

- 标题。
- 修改内容。
- 修改前后对比。
- 数据依据。
- 确认。
- 拒绝。
- 执行中状态。
- 成功状态。
- 失败原因。

---

# 12. 隐私和数据清理

必须完成：

1. API Key 脱敏。
2. 健康数据日志脱敏。
3. AgentTask 不无必要保存完整用户问题。
4. 支持主动清理任务历史。
5. 删除聊天时处理相关任务。
6. 断开 Health Connect 后停止对应数据读取。
7. 撤销授权后更新权限状态。
8. 用户删除外部健康数据时按实际平台能力处理。
9. 保留必要的业务审计。
10. 不因清理 AI 任务而误删用户原始健康记录。

必须明确：

- 任务数据保存周期。
- 聊天数据保存周期。
- 健康业务数据保存周期。
- 外部同步数据清理策略。

---

# 13. 测试要求

不以测试数量作为交付标准，以关键风险覆盖作为标准。

## 13.1 Repository 测试

覆盖：

- 本地数据读取。
- 外部数据读取。
- 多来源聚合。
- 数据去重。
- 数据冲突。
- 缺失数据。
- 过期数据。
- 单位转换。
- 时间范围。
- 时区处理。
- 空数据。
- 部分授权。

## 13.2 Health Connect 测试

覆盖：

- 不可用设备。
- 首次授权。
- 部分授权。
- 撤销授权。
- 首次同步。
- 增量同步。
- 重复同步。
- 删除记录。
- 令牌失效。
- 同步中断。
- 网络或系统错误。

## 13.3 意图测试

至少覆盖：

```text
你好
今天吃了多少热量
昨晚睡眠怎么样
今天走了多少步
最近一周体重变化
最近训练和睡眠有什么关系
分析最近减脂效果
分析并修改训练计划
我最近状态不好
我走了之后腿疼
今天心率怎么样
全面复盘最近一个月
```

每条必须断言：

- 意图。
- 领域。
- 工具白名单。
- 禁止工具。
- 是否需要澄清。

## 13.4 Agent 任务测试

覆盖：

- 单任务执行。
- 两个任务并发。
- 取消任务。
- 旧任务事件。
- 任务失败。
- 任务中断。
- 重启恢复。
- Proposal 关联。
- 重复确认。
- 业务成功但 AI 状态更新失败。

## 13.5 模型测试

真实 Provider 验证：

- 普通聊天。
- 单领域工具调用。
- 多领域工具调用。
- 多轮工具调用。
- 流式输出。
- 结构化输出。
- 图片输入（模型支持时）。
- ActionCard。
- Proposal。
- 用户确认。
- 失败降级。
- 取消。

没有真实 API Key 时，标记未验证，不得把 Mock 测试写成真实模型通过。

## 13.6 构建

执行：

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleRelease
```

Windows：

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
```

所有 Room Migration 必须经过迁移测试。

不得通过删除原有测试、降低断言或跳过失败测试来实现全绿。

---

# 14. 真机验收

至少使用一台真实 Android 设备。

必须验证：

1. 应用正常安装。
2. Health Connect 可用性。
3. 权限申请。
4. 部分授权。
5. 数据同步。
6. 数据来源识别。
7. AI 查询步数。
8. AI 查询睡眠。
9. AI 查询体重。
10. AI 查询运动。
11. 跨领域分析。
12. 取消权限。
13. 手动同步。
14. 同步失败处理。
15. 健康目标修改提案。
16. 训练计划修改提案。
17. 用户确认。
18. 真实业务写入。
19. 两个问题连续发送。
20. 应用重启后的任务状态。

如果设备是 OPPO 手机，额外验证 OPPO 健康是否向 Health Connect 提供数据。

没有真实设备时，不能标记真机通过。

---

# 15. 必须提供的实际使用场景

开发完成后，必须用真实数据完成以下场景。

## 场景 A：今日健康概览

用户：

“帮我看看今天的健康情况。”

AI 应该：

1. 识别为多领域查询。
2. 查询今天已有的饮食、饮水、运动、步数、睡眠等相关数据。
3. 不查询无关食物库。
4. 不将缺失数据说成 0。
5. 生成今日健康概览。
6. 显示数据来源和缺失情况。

## 场景 B：睡眠与训练分析

用户：

“昨天睡眠不好，今天还适合训练吗？”

AI 应该：

1. 读取昨天睡眠。
2. 读取近期训练记录。
3. 读取今天训练计划。
4. 结合数据分析。
5. 说明数据依据和不确定性。
6. 给出合理建议。

如果需要修改训练计划，生成 Proposal，不直接写入。

## 场景 C：减脂效果分析

用户：

“分析一下我最近一个月减脂效果。”

AI 应该：

1. 读取最近一个月体重。
2. 读取饮食摄入。
3. 读取运动和训练。
4. 读取健康目标。
5. 计算体重变化趋势。
6. 计算相关统计。
7. 识别数据缺失。
8. 分析目前减脂情况。
9. 给出有依据的调整建议。

## 场景 D：修改健康目标

用户：

“根据我最近的情况调整一下减脂目标。”

AI 应该：

1. 读取现有健康目标。
2. 读取必要健康数据。
3. 生成目标修改建议。
4. 显示修改前后对比。
5. 等待用户确认。
6. 执行安全写入。
7. 验证新目标。
8. 返回真实执行结果。

## 场景 E：修改训练计划

用户：

“最近恢复不太好，帮我调整这周的训练计划。”

AI 应该：

1. 读取睡眠和近期训练数据。
2. 读取当前周训练计划。
3. 分析训练安排。
4. 生成计划修改提案。
5. 显示修改前后对比。
6. 用户确认。
7. 检查计划版本。
8. 执行写入。
9. 验证结果。
10. 返回执行成功状态。

## 场景 F：无数据场景

用户：

“今天心率怎么样？”

但用户没有授权心率读取。

AI 必须明确提示：

“目前没有获得心率数据读取权限，暂时无法分析今天的心率。”

不能返回 0，也不能编造心率。

---

# 16. 实施顺序和阶段交付

本工单必须完整执行，不需要每个阶段停下来等待用户批准。

**阶段 A：基线和审计**

- Git 基线。
- V3 健康数据审计。
- V6 Agent 审计。
- Health Connect 审计。
- OPPO 通道审计。

**阶段 B：统一数据中心**

- 统一模型。
- Repository。
- Aggregator。
- Deduplicator。
- QualityEvaluator。
- 时间范围处理。

**阶段 C：外部健康数据**

- Health Connect 权限。
- 数据读取。
- 首次同步。
- 增量同步。
- 删除处理。
- 同步状态。
- OPPO 实测。

**阶段 D：Agent 工具和意图**

- HealthDataTools。
- HealthIntent。
- 工具白名单。
- CLARIFY。
- 数据驱动回归测试。

**阶段 E：Agent Runtime**

- ModelGateway 接线。
- 任务隔离。
- Proposal 关联。
- 任务恢复。
- 双数据库状态对账。

**阶段 F：业务闭环**

- HealthOutputValidator。
- HEALTH_GOAL_UPDATE。
- TRAINING_PLAN_UPDATE。
- ActionCard。
- 用户确认。
- 真实写入。
- 执行验证。

**阶段 G：界面和隐私**

- 健康数据管理页面。
- 执行状态。
- 数据来源展示。
- 任务清理。
- 权限撤销处理。

**阶段 H：测试和交付**

- 单元测试。
- 集成测试。
- Room Migration 测试。
- Debug 构建。
- Release 构建。
- 真机验证。
- 真实模型验证。
- 最终审计。

前一阶段的代码必须能通过必要的基础测试后再继续，不能将大量未编译代码堆到最后。

---

# 17. 文件和文档交付

必须提供：

```text
docs/audit/QJ-HEALTH-AGENT-V6.1-BASELINE.md

docs/audit/QJ-OPPO-HEALTH-INTEGRATION.md

docs/architecture/QJ-HEALTH-DATA-ARCHITECTURE-V6.1.md

docs/architecture/QJ-HEALTH-AGENT-TOOLS-V6.1.md

docs/test/QJ-HEALTH-AGENT-V6.1-TEST-REPORT.md

docs/release/QJ-HEALTH-AGENT-V6.1-IMPLEMENTATION-REPORT.md
```

如果项目中已有相同用途文档，可以更新原文档，但必须在最终报告中注明。

最终实施报告必须提供：

1. 基线 HEAD。
2. 最终 HEAD。
3. 分支。
4. 所有代码变更。
5. 所有数据库迁移。
6. 新增依赖。
7. 测试总数、通过数、失败数、跳过数。
8. Debug 构建结果。
9. Release 构建结果。
10. 真机测试证据。
11. 真实模型测试证据。
12. Health Connect 真实数据验证。
13. OPPO 健康数据通道验证。
14. 典型对话执行记录。
15. 未完成事项及原因。

必须区分：

- 已实现且通过自动化测试。
- 已实现但未真机验证。
- 已实现但未真实模型验证。
- 受设备或外部平台限制。
- 尚未实现。

---

# 18. 最终验收清单

以下项目必须逐项给出 PASS / PARTIAL / FAIL / BLOCKED。

| 编号 | 验收内容 |
|---|---|
| A01 | V3 现有健康数据设施已审计并复用 |
| A02 | 本地健康数据统一 Repository |
| A03 | 外部健康数据统一 Repository |
| A04 | 数据来源和时间统一 |
| A05 | 数据去重 |
| A06 | 数据质量和缺失处理 |
| A07 | Health Connect 权限管理 |
| A08 | Health Connect 首次同步 |
| A09 | Health Connect 增量同步 |
| A10 | 外部记录删除处理 |
| A11 | OPPO 健康真实数据通道验证 |
| A12 | AI 健康工具全部接入 |
| A13 | 按意图选择工具 |
| A14 | 多领域分析 |
| A15 | 模糊问题澄清 |
| A16 | ModelGateway 真实接线 |
| A17 | AgentTask 并发隔离 |
| A18 | AgentTask 与 Proposal 关联 |
| A19 | 双数据库状态对账 |
| A20 | HealthOutputValidator |
| A21 | 健康目标修改提案 |
| A22 | 训练计划修改提案 |
| A23 | 用户确认安全写入 |
| A24 | 写入结果验证 |
| A25 | ActionCard 完整执行 |
| A26 | 健康数据管理 UI |
| A27 | 任务及隐私清理 |
| A28 | 自动化测试通过 |
| A29 | Debug / Release 构建通过 |
| A30 | 真机验证完成 |
| A31 | 真实模型验证完成 |

所有 PARTIAL、FAIL 和 BLOCKED 必须附带原因、影响范围和后续措施。

不能将 BLOCKED 伪装成 PASS。

---

# 19. 严格禁止事项

1. 不重新选择 Agent 框架。
2. 不重新开发 V3 已经实现的模块。
3. 不创建第二套互相独立的健康数据系统。
4. 不让 AI 直接访问业务 DAO 写入。
5. 不让 AI 每次无条件读取全部健康数据。
6. 不将未授权数据当作 0。
7. 不将模拟数据标记为真实设备数据。
8. 不将 AI 估算标记为真实检测。
9. 不把 Health Connect 支持等同于 OPPO 一定支持。
10. 不使用未经授权的 OPPO 私有接口。
11. 不将 ModelGateway 只做成没有调用方的独立模块。
12. 不让多个 Agent 互相聊天代替主 Orchestrator。
13. 不引入必须自建服务器的强制依赖。
14. 不为完成测试而删除原有测试。
15. 不进行无关 UI 大规模重构。
16. 不破坏现有饮食、运动、睡眠、体重和饮水业务。
17. 不跳过数据库迁移验证。
18. 不伪造真机测试。
19. 不伪造真实模型测试。
20. 不自动合并 main 或发布版本。

---

# 20. 最终交付判定

本次 V6.1 不是以新增文件数量、代码行数或测试数量作为完成标准。

必须证明：

**第一，数据真实。**

轻记本地记录和已授权外部健康数据能够被统一读取，数据来源和时间可追溯。

**第二，读取正确。**

用户问什么，Agent 就读取什么，不无条件扫描所有数据。

**第三，分析可信。**

关键指标由确定性代码计算，AI 不得编造数据和结论。

**第四，执行安全。**

所有健康目标和训练计划修改必须经过用户确认、版本校验和业务执行器。

**第五，过程可靠。**

任务能够取消、恢复、并发隔离，Proposal 能够追踪，写入结果能够验证。

**第六，设备可用。**

在实际 Android 设备上验证权限、同步、数据读取和 AI 查询。OPPO 健康只对实测可用的数据类型宣称接入成功。

最终产品定位：

**轻记是一个以真实健康数据为基础，能够主动理解用户需求、按需读取健康信息、跨领域分析健康变化，并在用户授权下执行健康管理任务的个人健康 Agent。**

---

# 21. 立即执行指令

现在开始实施，不要只回复计划。

先完成真实源码审计，然后直接实施完整 V6.1。

如果发现旧模块已经具备某项能力，优先复用并补齐测试，不重复造轮子。

如果发现旧模块存在结构性缺陷，限定在本工单范围内修复，不进行无关大重构。

如果某个外部平台能力受限，先完成能够独立完成的全部代码和测试，再如实标记待外部验证。

每完成一个阶段，必须编译和运行对应测试。

最终交付代码、文档、测试证据和完整实施报告。

**本工单要求交付完整实现，而不是交付下一轮开发计划。**

这次版本与上一版的核心区别是：把“统一健康数据中心”明确成真实的数据访问与同步体系，把 Agent 的工具调用、任务管理、提案执行和业务验证连成了实际调用链。

\*\*验收时最重要的底线：\*\*即使 WorkBuddy 把所有 Kotlin 代码都写完了，只要没有证明真实健康数据能够进入 Agent、Agent 能按需读取、用户确认后能真正写入业务数据库，就不能宣布 V6.1 完成。
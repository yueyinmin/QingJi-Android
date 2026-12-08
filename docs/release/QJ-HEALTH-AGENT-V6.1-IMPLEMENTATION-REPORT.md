# QJ-HEALTH-AGENT-V6.1 · 实施报告

- 工单：`docs/工单/QJ-HEALTH-AGENT-V6.1-统一健康数据中心-完整实施工单.md`
- 分支：`feature/health-agent-v6.1`（未推送、未合并 `main`、未发版）
- 基线 HEAD：`eb08e57`
- 代码提交 HEAD：`288c5ee`（`test(agent): 1542 例全绿，新行为都有断言锁住`）
- 文档提交 HEAD：本文件所在提交（见 `git log -1 --stat`）

> 结论先行：**数据真的进来了，Agent 真的按需读了，用户确认后真的写进业务库了。** 三件事都有代码 + 自动化测试 + 可复现命令。**但真机、真实模型、OPPO 通道三项没验，一律记 BLOCKED，不写成通过。**

---

## 1. 本轮做了什么（按工单阶段）

| 阶段 | 交付 | 证据 |
|---|---|---|
| A 基线审计 | 直接读源码重做审计，纠正了「主库要升 v28 加 version」的旧判断（`user_profile.goalVersion` 早就有） | `docs/audit/QJ-HEALTH-AGENT-V6.1-BASELINE.md` |
| B 统一数据中心 | `health/data/` 6 个文件、11 个域查询 + 2 个档案，唯一入口 `HealthDataRepository` | 提交 `e4916e8`，`DefaultHealthDataRepositoryTest` 16 例 |
| C 外部数据（HC/OPPO） | 复用 V3 采集链路，统一层包装；来源可追溯；OPPO 只经 HC | `QJ-OPPO-HEALTH-INTEGRATION.md`，A11 BLOCKED |
| D 工具与意图 | 13 个工具全走统一层 + 统一 envelope；意图决定工具白名单；CLARIFY 本地追问 | 提交 `ec678ba`，`IntentAuthorizationMatrixTest` 14 例 |
| E ModelGateway | 能力四态 + `verifiedAt` 落盘 + 候选链降级，`route()` 每次请求真实调用 | 提交 `97ac118`，`ModelRoutingTest` 8 例 |
| F 业务闭环 | 任务按 taskId 隔离、任务↔提案关联表、目标/计划两个执行器（CAS + 重读校验） | 提交 `bc073d1`，`AgentTaskIsolationTest` 10 例 / `ProposalBuildersTest` 12 例 |
| G 界面与隐私 | 提案卡前后对比、健康数据来源展示、任务清理入口、任务表去明文 | 提交 `959ff52`，`ProposalCardUiTest` 5 例 / `HealthDataSourceUiTest` 4 例 |
| H 测试与交付 | 1542 例全绿、Debug/Release 构建、6 份文档、A01~A31 逐项判定 | `QJ-HEALTH-AGENT-V6.1-TEST-REPORT.md` |

## 2. 三条底线的实际证明

### 2.1 数据真实

- 本地：`RoomLocalHealthSource` 适配 `QingJiRepository` / `SleepRepository` / `TrainingRepository`，读的是真实表（`food_log`、`weight_log`、`water_log`、`sleep_record`、`workout_session`、`user_profile`）。
- 外部：`HealthConnectExternalSource` 读 `external_health_record`（V3 真实落库表，`fingerprint` 幂等）。
- 每个结果都带 `source / syncedAt / freshness / completeness`，回答里能追溯「这个数是哪来的、什么时候同步的」。

### 2.2 读取正确（按需，不扫全量）

`AiChatViewModel.agentRequest()` 的工具白名单**只**来自 `healthIntent.tools`，不再与旧路由并集。三条可验证的行为差异：

| 用户话 | 之前 | 现在 |
|---|---|---|
| 我今天走了多少步 | 白名单含睡眠/饮水/报告等多个工具 | 只有 `get_steps_summary` |
| 我走了之后腿有点疼 | 命中步数域，读一次健康数据 | CLARIFY，一个工具都不给，本地追问 |
| 我最近状态不好 | 拉健康报告 | CLARIFY，不读任何数据 |

### 2.3 分析可信

- `HealthOutputValidator` 在写消息前做 6 类后置校验（诊断、极端节食、急症、无据报数、0 当缺失、估算当实测）。
- 工具的 `note` 字段明确写给模型：「没有数据不等于 0，不要据此推断」。

### 2.4 用户确认后真的写入

```text
用户提问 → Agent(只读工具) → 回答 + ProposedAction
    → HealthGoalUpdateBuilder / TrainingPlanUpdateBuilder（读当前版本，生成 before/after）
    → ProposalManager.createProposal（PENDING_CONFIRMATION）
    → 卡片展示「旧值 → 新值」（HealthGoalUpdateCard / TrainingPlanUpdateCard）
    → 用户点「确认」
    → ProposalManager.confirm（幂等键 + 外层事务）
    → HealthGoalUpdateExecutor：casUpdateHealthGoals(baseVersion) → 重新读取逐字段比对
       TrainingPlanUpdateExecutor：casBumpVersion(父计划) → 改子表 → 重新读取比对
    → 主库 ai_proposal_execution 落执行记录 + 提案状态回写任务（EXECUTED → COMPLETED）
    → 卡片状态变「已执行」
```

关键安全点：

- 用户在确认前手动改过目标/计划 → `goalVersion` / `plan.version` 变了 → CAS 返回 0 → 一个字段都不写，提案标 `STALE`，卡片提示「提案不再执行」。
- 同一提案重复确认 → 幂等键相同 → 不重复执行。
- 执行器**不信任 UPDATE 返回值**：写完必须重新读出来逐字段比对，不一致就报失败。

## 3. 代码变更清单

新增（1 840 行主代码）：

| 文件 | 行数 |
|---|---|
| `health/data/HealthDataModels.kt` | 295 |
| `health/data/HealthDataRepository.kt` | 112 |
| `health/data/DefaultHealthDataRepository.kt` | 626 |
| `health/data/HealthDataDeduplicator.kt` | 64 |
| `health/data/HealthDataQualityEvaluator.kt` | 61 |
| `health/data/RoomHealthDataSource.kt` | 146 |
| `ai/tools/HealthDataTools.kt` | 527 |
| `ai/tools/HealthDataToolFactory.kt` | 37 |
| `ai/orchestrator/HealthIntentAdapter.kt` | 61 |
| `ai/model/ModelRouting.kt` | 153 |
| `ai/validate/HealthOutputValidator.kt` | 151 |
| `ai/proposal/HealthGoalUpdateExecutor.kt` | 175 |
| `ai/proposal/TrainingPlanUpdateExecutor.kt` | 176 |
| `ui/screen/aichat/proposal/HealthGoalUpdateCard.kt` | 201 |
| `ui/screen/aichat/proposal/TrainingPlanUpdateCard.kt` | 203 |

修改（`git diff --stat eb08e57..288c5ee`，节选关键）：

| 文件 | 变更 |
|---|---|
| `ai/orchestrator/HealthIntent.kt` | +260（kinds 集合、4 个新域、CLARIFY、复合分析、工具常量） |
| `ai/task/AgentTaskManager.kt` | +204（按 id 收尾、终态保护、提案关联、恢复中断） |
| `ui/viewmodel/AiChatViewModel.kt` | +460（候选链路由、CLARIFY 短路、校验器、意图提案、清理入口） |
| `data/local/ai/AiDatabase.kt` | 5→6 迁移 |
| `ai/tools/ReadonlyTools.kt` | −187（删除与统一层重复的三个旧工具） |
| `ai/model/ModelGateway.kt` / `ModelEndpoints.kt` | 能力四态、`enabled`/`hasKey` 分离 |
| `data/local/dao/Daos.kt` / `TrainingDaos.kt` / `QingJiRepository.kt` / `TrainingRepository.kt` | CAS 写入与重读所需方法 |

## 4. 数据库迁移

| 库 | 版本变化 | 具体变更 | 验证 |
|---|---|---|---|
| `qingji.db` | 27 → **27**（不变） | 无 schema 变更；只新增 DAO 方法与 `casUpdateHealthGoals` 使用既有 `goalVersion` | `compilation + 既有测试` |
| `qingji_ai.db` | 5 → **6** | ① `ai_agent_task` 加 `questionHash TEXT`、`questionLength INTEGER`；② `UPDATE ai_agent_task SET question=''` 清历史明文；③ 新增 `ai_agent_task_proposal`（`taskId+proposalId` 唯一索引，`proposalId`、`conversationId` 各一索引） | `AiDatabaseMigration5To6Test` 3 例：列到位 / 明文已清 / 3 个索引存在且唯一索引挡重复 |

未使用 `fallbackToDestructiveMigration`，未改动任何已发布迁移。

## 5. 新增依赖

**无。** 未引入 Koog / ADK / LangChain4j / 任何新三方库；依旧只有 `androidx.health.connect:connect-client:1.1.0`。

## 6. 测试

| 项 | 数值 |
|---|---|
| 用例总数 | **1542** |
| 通过 | 1542 |
| 失败 | 0 |
| 错误 | 0 |
| 跳过 | 0 |
| 测试类 | 235 |

命令与逐类明细见 `docs/test/QJ-HEALTH-AGENT-V6.1-TEST-REPORT.md`。

## 7. 构建

| 任务 | 结果 | 产物 | 字节数 |
|---|---|---|---|
| `:app:assembleDebug` | BUILD SUCCESSFUL | `app/build/outputs/apk/debug/app-debug.apk` | 47 789 613 |
| `:app:assembleRelease` | BUILD SUCCESSFUL | `app/build/outputs/apk/release/app-release.apk` | **20 570 301** |

包体积对照：V6.0 基线 20 504 765 B → 20 570 301 B，**+65 536 B（+0.32%）**。增量来自 1 840 行新代码与两张卡片，未引入新依赖，属正常范围。

## 8. 真机测试证据

**无（BLOCKED）。**

```text
$ adb devices
* daemon started successfully
List of devices attached
（空）
```

影响范围：UI 实际渲染与点击、Health Connect 权限弹窗、真实健康数据读取、后台同步、OPPO 通道。
后续措施：接一台 Android 13+ 真机后按 `docs/reports/QJ-HEALTH-PLATFORM-V3-真机验收清单.md` + 本报告 §13 的 12 条场景逐条过。

## 9. 真实模型测试证据

**无（BLOCKED）。** 无真实 API Key，所有模型调用路径均未在网络上跑通。

已做的替代验证：`ModelRoutingTest`（8 例）覆盖路由决策——四态能力、缺 Key、全关、冷却、降级到次选；
`AiChatViewModel` 的候选链逐端点尝试逻辑本身也是代码路径，但**没有一次真实往返**，所以不能声称「多模型降级链路验证通过」。

后续措施：填入真实 Key 后，用「首选端点填错 Key + 次选正确」跑一次，确认回答正常且 `verifiedAt` 落盘。

## 10. Health Connect 真实数据验证

**未验证（BLOCKED，无设备）。** 代码层事实：权限分组申请、Availability 5 态文案、首次/增量同步、Changes API、写回开关均已实现（V3），V6.1 未改这段，只把读取结果接进统一层。

## 11. OPPO 健康数据通道验证

**未验证（BLOCKED）。** 7 项全部未做，明细见 `docs/audit/QJ-OPPO-HEALTH-INTEGRATION.md`。已明确写死：`OPPO 健康 → Health Connect → 轻记`，不存在私有接口。

## 12. 典型对话执行记录

**没有真实模型对话记录（BLOCKED，与 §9 同因）。** 下面给的是**可复现的代码路径 + 自动化断言**，不是伪造的对话文本：

| 场景 | 路径 | 断言位置 |
|---|---|---|
| 「我今天走了多少步」 | 意图 STEPS → 工具仅 `get_steps_summary` → 统一层 `getStepsSummary` → envelope 带 `source=HEALTH_CONNECT` | `IntentAuthorizationMatrixTest.步数只给步数工具` |
| 「我最近状态不好」 | `VAGUE_COMPLAINT` → CLARIFY → 本地追问（`taskType="clarify"`），零工具调用 | `IntentAuthorizationMatrixTest.模糊主诉走澄清` |
| 「帮我把目标体重改成 65 公斤」 | `GOAL` 域 → `HEALTH_GOAL_UPDATE` → Builder 生成 before/after（记 `goalVersion`） → 卡片 → 确认 → `casUpdateHealthGoals` → 重读校验 | `ProposalBuildersTest.公斤`、`AgentTaskProposalLinkTest.EXECUTED 回写` |
| 「把周三训练量降低 20%」 | `TRAINING_PLAN` → 4 组×60kg → 3 组×48kg → 确认 → CAS 父版本 → 改子表 → 重读 | `ProposalBuildersTest.工时 4 组降 20%` |
| 数据缺失时提问 | `get_sleep_summary` 返回 `data:null + reason`，模型被 `note` 约束不许说 0 | `DefaultHealthDataRepositoryTest.没有记录返回 null` |

## 13. 未完成事项及原因

### 13.1 已实现且通过自动化测试

统一数据中心（11 域）、13 个工具、意图授权矩阵、CLARIFY、网关四态路由、任务隔离、任务↔提案关联、目标/计划两个执行器、输出校验、两张提案卡、来源展示、任务清理、AI 库 5→6 迁移。

### 13.2 已实现但未真机验证

- 两张提案卡的实际渲染与点击（`HealthGoalUpdateCard` / `TrainingPlanUpdateCard`）。
- 「健康数据」页来源展示与「清理任务记录」入口的实际交互。
- Health Connect 同步与写回。

### 13.3 已实现但未真实模型验证

ModelGateway 全链路（`route()` 已被 ViewModel 每次调用，但没跑过真实网络）。

### 13.4 受设备或外部平台限制

OPPO 健康 7 项、HC 真实数据读取、后台同步在 ColorOS 下的存活。

### 13.5 尚未实现（明确的后续工作）

| # | 缺口 | 原因 | 建议工单 |
|---|---|---|---|
| 1 | 9 个旧工具（`get_body_metrics`、`get_training_history`、`get_daily_nutrition`、`get_health_report`、`get_today_summary`、`get_training_plan`、`analyze_training`、`get_exercise_library`、`suggest_plan_change`）仍直连业务 Repository，未走 `HealthDataRepository` | 它们的返回结构是 V3 的富对象（围度、BMI、RPE 明细），迁到统一层要扩模型（体脂/身高/围度/血氧/血压），超出本工单「不重造 V3」的边界 | 健康数据中心二期 |
| 2 | `get_sleep_trend` 未单独注册 | 工单允许合并职责；`get_sleep_summary(range)` 已返回逐夜明细，趋势可从同一份数据算 | —（已合并） |
| 3 | 双库状态全量对账（定期 reconcile）没有独立任务 | 现在靠「确认/忽略/执行结果回写 + 页面重建时加载展示状态」保证一致，没有周期性扫全表 | 提案对账工单 |
| 4 | `HealthContextProvider` 仍无条件注入今日/近 7 天摘要 | V6.1 只把工具白名单收严；上下文注入本身未按意图裁剪 | Agent 上下文裁剪工单 |

## 14. 逐项验收（A01~A31）

| 编号 | 验收内容 | 判定 | 说明 |
|---|---|---|---|
| A01 | V3 现有健康数据设施已审计并复用 | **PASS** | 审计直接读源码；19 个 HC 文件、`external_health_record`、`HealthContextProvider` 全部复用，未重造 |
| A02 | 本地健康数据统一 Repository | **PASS** | 11 个域 + 档案/目标；体脂/围度/血氧/血压未纳入（见 13.5-1） |
| A03 | 外部健康数据统一 Repository | **PASS** | `HealthConnectExternalSource` + `getExternalOverview`，来源、条数、最后同步可查 |
| A04 | 数据来源和时间统一 | **PASS** | `HealthDataSource` 列表 + `HealthDataTimeRange(zoneId, ≤366天)`；`HealthDataTimeRangeTest` 4 例 |
| A05 | 数据去重 | **PASS** | 指纹唯一索引 + `dedupeSameSource`；测试锁「重复同步仍 8000」 |
| A06 | 数据质量和缺失处理 | **PASS** | `quality/freshness/completeness/warnings`；`data=null` 不转 0，有测试 |
| A07 | Health Connect 权限管理 | **PASS** | 分组申请、部分授权、撤权检测、5 态可用性文案（V3 实现，本工单未改） |
| A08 | Health Connect 首次同步 | **PARTIAL** | 代码与分页导入已实现（`HealthConnectHistoryImporter`），**真机未验证**；影响：首次同步真实成功率未知 |
| A09 | Health Connect 增量同步 | **PARTIAL** | `HealthConnectChangesSyncer` + 变更令牌已实现，真机未验证；影响：重复/漏同步未知 |
| A10 | 外部记录删除处理 | **PARTIAL** | 软删 + `markDeletedBySource/RecordId` 已实现，真机删除事件未验证 |
| A11 | OPPO 健康真实数据通道验证 | **BLOCKED** | 无 OPPO 真机；7 项全未验证；解除条件：接入 OPPO 机型 |
| A12 | AI 健康工具全部接入 | **PARTIAL** | 13 个新工具走统一层；9 个 V3 富对象工具未迁（原因见 13.5-1）；`get_sleep_trend` 按工单允许合并 |
| A13 | 按意图选择工具 | **PASS** | 白名单只来自 `healthIntent.tools`；矩阵测试逐条断言「禁止工具」 |
| A14 | 多领域分析 | **PASS** | `domains` 多选 + `COMPOSITE_ANALYSIS` 自动补域；`ANALYSIS+ACTION` 可同时成立 |
| A15 | 模糊问题澄清 | **PASS** | `VAGUE_COMPLAINT` → CLARIFY → 本地追问，零数据读取，`taskType="clarify"` |
| A16 | ModelGateway 真实接线 | **PASS** | `route()` 在每次请求真实调用，候选链逐个降级，`verifiedAt` 落盘；**真实模型往返属 A31** |
| A17 | AgentTask 并发隔离 | **PASS** | 事件/收尾按 `taskId`，终态不可覆盖；`AgentTaskIsolationTest` 10 例 |
| A18 | AgentTask 与 Proposal 关联 | **PASS** | 关联表 + 唯一索引 + 状态回写；迁移测试 3 例 + 关联测试 9 例 |
| A19 | 双数据库状态对账 | **PARTIAL** | 主库执行台账权威 + 状态回写 + 页面重建加载；缺周期性全量对账（13.5-3） |
| A20 | HealthOutputValidator | **PASS** | 6 类规则 + 后置追加更正；8 例测试 |
| A21 | 健康目标修改提案 | **PASS** | Builder + CAS 执行器 + 重读校验 + 专用卡；真机点击未验证 |
| A22 | 训练计划修改提案 | **PASS** | 同上；解析不出百分比不生成提案，不瞎改计划 |
| A23 | 用户确认安全写入 | **PASS** | 唯一入口 `confirmProposal` → 幂等键 + 事务 + CAS；AI 无 DAO 写权限 |
| A24 | 写入结果验证 | **PASS** | 两个执行器写后重新读取逐字段比对，不一致即失败 |
| A25 | ActionCard 完整执行 | **PASS** | 10 类写动作均有执行器与卡片分流；确认/忽略/执行中/终态齐全 |
| A26 | 健康数据管理 UI | **PASS** | 连接状态、同步 7 态、分类型授权、来源（条数/最后写入/类型）、写回开关；真机渲染未验证 |
| A27 | 任务及隐私清理 | **PASS** | 任务表只存 `questionHash`+长度，历史明文已清；按会话/全量清理 + UI 入口 |
| A28 | 自动化测试通过 | **PASS** | 1542 / 0 / 0 / 0 |
| A29 | Debug / Release 构建通过 | **PASS** | 两包均成功；release 20 570 301 B（+0.32%） |
| A30 | 真机验证完成 | **BLOCKED** | `adb devices` 空；解除条件：接入真机 |
| A31 | 真实模型验证完成 | **BLOCKED** | 无 API Key；解除条件：填入真实 Key 跑「首选错 Key + 次选正确」 |

### 14.1 汇总

| 判定 | 数量 |
|---|---|
| PASS | 23 |
| PARTIAL | 5（A08、A09、A10、A12、A19） |
| FAIL | 0 |
| BLOCKED | 3（A11、A30、A31） |

PARTIAL 的影响范围：都在「真机/网络未验证」或「V3 富对象工具未迁」两类，不影响本工单的核心闭环（读 → 分析 → 提案 → 确认 → 写入 → 验证）。

## 15. 是否满足工单 §20 的四条完成判定

| 判定 | 结论 | 依据 |
|---|---|---|
| 第一，数据真实 | 满足（代码层） | 真实表/真实 HC 记录，来源与时间可追溯；真机读取未验（A30） |
| 第二，读取正确 | 满足 | 白名单由意图决定，矩阵测试逐条断言 |
| 第三，分析可信 | 满足 | 后置校验 6 类 + 工具 `note` 纪律 |
| 第四，写入可控 | 满足 | 提案 → 确认 → CAS → 重读校验 → 审计，AI 无直接 DAO 写 |

**不宣称「完整健康 Agent 已完成」**：真机与真实模型两项未验，且 9 个 V3 富对象工具尚未并入统一层。

## 16. 复现命令

```bash
git log --oneline eb08e57..HEAD
.\gradlew.bat :app:testDebugUnitTest --console=plain
.\gradlew.bat :app:assembleDebug :app:assembleRelease
adb devices
```

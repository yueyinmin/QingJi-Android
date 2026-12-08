# QJ-HEALTH-AGENT-V6.0 · 代码审查材料

生成时间：2026-12-08　适用分支：`feature/health-agent-v6`
用途：配合你对交付报告的验收，提供**逐文件事实**、**真实语料实测结果**、以及**我自查出的 8 个实现缺口**（3 个已在本地修好，5 个未修并说明原因）。

---

## 1. 先回应你的版本质疑（这条你是对的）

| 提交 | 性质 | 内容 |
|---|---|---|
| `dbc8b3b` | 文档 | V3 健康平台收尾（基线） |
| `a653ac7` | **代码** | V6 全部代码（15 文件，+1920/−9） |
| `b1c1bec` | 文档 | 实施报告 + 测试报告 |
| `4ae74f7` | 文档 | 回填交付 HEAD（**零代码**） |
| `d2557f1` | 文档 | 11 份文档合并总交付（**零代码**） |
| `360474c` | **代码** | 本轮修补（3 文件，+135/−3） |

你指出的“`a653ac7` 是代码提交、`4ae74f7` 是后续文档提交”完全正确。当前分支实际 HEAD 是 **`360474c`**，代码基线应视为 `360474c`，不是 `a653ac7`，也不是 `4ae74f7`。

我报告里写“交付 HEAD `4ae74f7`”在语义上指的是“报告交付时点”，但把代码提交和文档提交混在同一张表里，容易让人拿文档 SHA 去比对代码。这是表述缺陷，不改代码，但以后版本表会把**代码 SHA**与**报告 SHA**分成两列。

---

## 2. 变更清单

| 范围 | 文件 | 增删 |
|---|---|---|
| 新增（7） | `ai/event/AgentEvent.kt`(83)、`ai/model/ModelGateway.kt`(255)、`ai/model/ModelEndpoints.kt`(56)、`ai/orchestrator/HealthIntent.kt`(283)、`ai/task/AgentTaskManager.kt`(104)、`data/local/ai/AiAgentTaskEntity.kt`(83)、测试 5 个 | — |
| 修改（5） | `ai/agent/QingJiAgent.kt`(+42)、`ai/tools/ReadonlyTools.kt`(+185)、`data/local/ai/AiDatabase.kt`(+39)、`ui/viewmodel/AiChatViewModel.kt`(+95)、`orchestrator/HealthIntent.kt`(修补 +7) | — |
| 合计 | `app/src` 16 文件 | **+2052 / −9**，diff 2318 行 |
| 未动 | 主业务库（仍 v27）、ProposalManager 及其执行器、图片识别链路、UI 主题 | 0 行 |

数据库：只有 `qingji_ai.db` 4→5，新增 `ai_agent_task`（13 列 + 3 索引），**只 CREATE**。

---

## 3. 你点名的五个文件：报告怎么说 vs 代码实际

### 3.1 `HealthIntent.kt`（283 行，纯函数）

| 报告描述 | 代码实际 | 差异 |
|---|---|---|
| “多域意图，不早退” | 13 条 `DomainRule` 全部遍历，命中即累加 `tools`；**不 return** | 一致 |
| “跨域 + 分析信号 → ANALYSIS” | 代码是 `isAnalysis -> ANALYSIS`，**不要求多域**；单域带“看看/是不是”也是 ANALYSIS | 报告含糊，实测见 §5 第 4 行 |
| 分类优先级 | `PROPOSAL_REVISION` → `isAnalysis` → `VAGUE_ACTION(长度≤8)` → `isAction` → `QUERY` | 报告未写优先级，**ANALYSIS 会压住 ACTION**：`"帮我分析一下顺便改掉"`判成 ANALYSIS，不出提案 |
| `requiresProposal` | **字段存在，但全仓库无消费点**（`grep` 只命中定义与 `start()` 赋值） | 报告把它写成能力，实际是死字段 |
| 域枚举 15 个 | `CHAT` 与 `PENDING_PROPOSAL` **没有 RULES**，分别由空命中分支与前置判断产生 | 一致，但“15 域”里有 2 个不是规则命中 |

### 3.2 `AgentTaskManager.kt`（104 行）

| 报告描述 | 代码实际 |
|---|---|
| “任务中断标记 `INTERRUPTED`” | 是 **`status=FAILED` + `errorCode="INTERRUPTED"`**，不是独立状态。`AgentTaskStatus` 只有 `RUNNING/COMPLETED/FAILED/CANCELLED` 四值 |
| “原文截断 500 字” | `question.take(500)`，另有 `lastStep.take(120)`、`errorCode.take(120)` |
| “7 天清理” | `prune(days=7)` **此前零调用点**（实测 `grep` 只有定义）。等于承诺的清理从未执行。已在 `360474c` 接线 |
| “幂等：同一 userMessageId 一行” | 真实：`dao.findByUserMessage` 先查再 `upsert`，靠 UNIQUE 索引兜底；并发下仍可能撞约束 |
| 写库频率 | **每个事件一次 `upsert`**。一次带 5 个工具的回答 ≈ 1+1+5×2+1 = 13 次写 |

### 3.3 `ModelGateway.kt`（255 行）

| 报告描述 | 代码实际 |
|---|---|
| “能力路由/降级/冷却” | 类都写完了：`ModelRequirement` / `ModelCapabilities` / `ModelEndpoint` / `ModelEndpointMapper` / `EndpointHealthTracker` / `ModelRouter` |
| “已就绪未接线” | **`ModelRouter(`、`EndpointHealthTracker(`、`ModelEndpointMapper.` 在主代码里零引用**（`grep` 无命中）。当前真实调用仍走 `OpenAiCompatibleProvider` 单配置 |
| 能力默认值 | `ModelCapabilities(streaming=false, toolCalling=false, jsonOutput=false, imageInput=false, verifiedAt=0)`；`isVerified()` 看 `verifiedAt>0` |

### 3.4 `QingJiAgent.kt`（+42 行）

| 报告描述 | 代码实际 |
|---|---|
| “真实执行事件” | 实际只发 **5 类**：`Streaming`(78)、`Planned`(138)、`Completed`(155)、`ToolStarted`(184)、`ToolCompleted`(199) |
| 事件定义 11 类 | `RequestReceived`、`Analyzing`、`WaitingConfirmation`、`Failed`、`Cancelled` **从未被发出** |
| 后果 | `WaitingConfirmation` 不发 → 任务表 `proposalId` **永远为空** → 任务与提案在数据层**根本没有关联**（见 §4 #7） |
| `Planned.domains` 来源 | 取 `request.intent?.domains`，是**旧** `AiDomain`，不是新 `HealthDomain`；任务表 `domains` 列才来自新意图 |

### 3.5 `AiChatViewModel.kt`（1229 行，+95）

| 报告描述 | 代码实际 |
|---|---|
| “任务生命周期” | `taskManager` 是 `by lazy`，`usesRealStore == false` 时返回 null（单测不拉真实 Room） |
| 结束状态 | `catch(CancellationException)` → CANCELLED；`catch(Throwable)` → FAILED；`finally` 里 `if (currentTask != null) finish(COMPLETED)`。**正常路径先被 finally 标 COMPLETED，异常路径已在 catch 里清空 currentTask，所以不会被覆盖** |
| 崩溃恢复 | `init` 里 `recoverInterrupted()`，**全库扫 `RUNNING`**（`sweepStatus`），不限会话 |
| 工具白名单合成 | `intent.allowedTools ∪ crossIntent.tools`，**合并条件本轮已修**（原实现要求 `isCrossDomain || ANALYSIS`，导致单域拿不到新工具） |

---

## 4. 我自查出的 8 个实现缺口

| # | 缺口 | 证据 | 状态 |
|---|---|---|---|
| 1 | **新增工具在单域提问下不可达** | 实测“昨天深睡多长时间”白名单只有 `get_health_report`，`get_sleep_summary` 从未进入 | ✅ `360474c` 已修（改为“本域有工具就并入”） |
| 2 | **“我今天走了多少步”零工具** | 旧路由 + 新规则都只认“步数”，不认“多少步/走了”，实测 `finalTools = {}` | ✅ `360474c` 已修（补 5 个步数表达） |
| 3 | **7 天清理从未生效** | `prune()` 无调用点 | ✅ `360474c` 已修（`init` 内接线） |
| 4 | **“帮我把下周训练量降低一点”判成 QUERY，不出提案** | `ACTION_HINTS` 只有“改/调整/设成”，没有“降低/减少/提高” | ⛔ 故意未修：`TRAINING_PLAN_UPDATE` 执行器尚不存在（你的 P2），此时判 ACTION 只会造出没人能执行的提案，比不判更危险 |
| 5 | **“我最近状态不好”判成 CHAT，不追问** | 无域命中即 CHAT | ⛔ 未修：问“该不该追问”是产品决策。若改，需要 `CLARIFY` 的文案与分析入口，属 V6.1 |
| 6 | **ModelGateway 零使用点** | `grep ModelRouter(` 主代码无命中 | ⛔ 未修（你的 P0），方案见 §8 |
| 7 | **任务与提案无数据关联** | `WaitingConfirmation` 事件从未发出，`ai_agent_task.proposalId` 恒为空 | ⛔ 未修；修法很轻：提案创建成功后发一次事件即可，但本轮没动，等你确认关联语义（提案 ID 是唯一键还是可能一对多） |
| 8 | **`requiresProposal` 是死字段** | 无消费点 | ⛔ 未修；建议 V6.1 删除或接入任务表（当前 `toolsPlanned` 已够用） |

另有两个“报告没写、但值得你知道”的事实：

- `recoverInterrupted()` 全局扫 `RUNNING`：若将来出现两个 AI 入口（例如悬浮球 + 全屏聊天）同时跑，后启动的实例会把前一个正在跑的任务误标 `FAILED/INTERRUPTED`。现在只有单一入口，未触发。
- 任务表每个事件写一次库，13 次写/回答。`ai_agent_task` 在独立库，不与业务事务竞争，暂可接受；但如果以后往这张表塞 token 用量与工具入参，写入频率要重新评估。

---

## 5. 真实语料工具授权矩阵（实测，非推断）

测试：`app/src/test/java/com/qingji/app/ai/orchestrator/IntentAuthorizationMatrixTest.kt`
它原样复现 `agentRequest()` 的并集逻辑，跑真实 `AiIntentRouter.route` + `HealthIntentResolver.resolve`。

### 5.1 修补前（`a653ac7`）

| 提问 | kind | 最终白名单 | 问题 |
|---|---|---|---|
| 我最近状态不好 | CHAT | — | 不追问（产品争议，见 §4 #5） |
| 我今天走了多少步 | CHAT | — | **零工具，答不出** |
| 今天喝了多少水 | QUERY | `get_today_summary` | 拿不到 `get_water_summary` |
| 我昨天深睡多长时间 | QUERY | `get_health_report` | 拿不到 `get_sleep_summary` |
| 帮我把下周的训练量降低一点 | QUERY | 4 个训练只读工具 | 不出提案 |
| 我昨天睡得不好，今天训练是不是应该减量？ | ANALYSIS | 6 个（含 sleep） | 正确 |

### 5.2 修补后（`360474c`）

| # | 提问 | kind | 域 | 最终白名单 | 合并 |
|---|---|---|---|---|---|
| 1 | 我最近状态不好 | CHAT | CHAT | — | 否 |
| 2 | 我想瘦一点，但不想影响力量 | ANALYSIS | TRAINING,GOAL | `analyze_training` `get_health_profile` `get_health_report` `get_training_history` | 是 |
| 3 | 我昨天睡得不好，今天训练是不是应该减量？ | ANALYSIS | TRAINING,SLEEP | `analyze_training` `get_health_report` `get_sleep_summary` `get_training_history` `get_training_plan` `suggest_plan_change` | 是 |
| 4 | 帮我看看最近怎么样 | ANALYSIS | REPORT | `get_health_report` | 是 |
| 5 | 最近体重下降慢，是不是训练量不够 | ANALYSIS | TRAINING,TRAINING_PLAN,WEIGHT | `analyze_training` `get_body_metrics` `get_health_report` `get_training_history` `get_training_plan` `suggest_plan_change` | 是 |
| 6 | 我今天走了多少步 | **QUERY** | HEALTH_DATA | `get_health_report` | 是 |
| 7 | 你好 | CHAT | CHAT | — | 否 |
| 8 | 帮我把下周的训练量稍微降低一点 | QUERY | TRAINING,TRAINING_PLAN | 4 个训练只读工具 | 是 |
| 9 | 我今天已经摄入多少蛋白质 | QUERY | FOOD_LOG,NUTRITION_TARGET | `get_daily_nutrition` `get_today_summary` | 是 |
| 10 | 帮我记一下 | CLARIFY | — | — | 否 |
| 11 | 今天喝了多少水 | QUERY | WATER | `get_today_summary` `get_water_summary` | 是 |
| 12 | 我昨天深睡多长时间 | QUERY | SLEEP | `get_health_report` `get_sleep_summary` | 是 |

**仍然不好的一条**：#12 里 `get_health_report` 是旧路由给的，属于多余授权；白名单是“可用集合”，模型花一次调用去拿全景报告是浪费。这属于旧路由与新意图**两套规则并存**的固有成本，V6.1 应该合并成单一来源。这也是你担心的“不必要读取”的真实风险点——不是“拉全部”，而是“多给一两个”。

---

## 6. 你的三个澄清点，逐条答复

### 6.1 多域意图的工具授权范围

- 已给出实测矩阵（§5），并把它做成了回归测试：以后任何人改关键词，12 条真实语料的授权结果变化都会被看到。
- 已知覆盖不足的真实表达（关键词表还没收录）：`走几步 / 步数多少 / 睡了几个小时 / 昨天睡得咋样 / 体重没动 / 卡住了 / 我该怎么调整`。这些现在会落到 CHAT 或单域，靠 `maxToolsPerRound` 限流兜底，不会崩，但也答不准。
- 你担心的“帮我看看最近怎么样”**已经**会读 `get_health_report`（ANALYSIS 单域 + REPORT 域），这条我认为合理；真正该警惕的是“状态不好”这种没有域的词——现在完全不读，也不追问，是最差的一档，V6.1 应改成 `CLARIFY`。

### 6.2 任务记录的隐私

| 你的问题 | 事实 |
|---|---|
| 用户能否主动清理任务记录？ | **不能**。没有 UI 入口，也没有“清空 AI 记录”联动到任务表。建议 V6.1 在 AI 设置里加“清除任务历史”，与既有“清除聊天记录”并列 |
| 是否必须存完整原文？ | 现在存前 500 字。任务表只用于“恢复/展示进度”，**不需要原文**。建议改为存 `questionHash + 域 + 长度`，原文留在既有聊天表（本来就有），任务表只引用 `userMessageId` |
| 备份/导出是否含任务内容？ | **不含**。`backup_rules.xml` 与 `data_extraction_rules.xml` 都显式 `exclude qingji_ai.db`（+ `-shm` / `-wal`），任务表跟着 AI 库一起不备份、不随换机直传 |
| 异常日志是否间接带健康信息？ | `errorCode` 只存异常类名（`e::class.simpleName`）与固定码（`INTERRUPTED`/`USER_CANCELLED`），不存入参；`lastStep` 存的是 `uiLabel` + 工具名，不含数据值。**但 `question` 列是原文**，这是唯一可能带健康信息的地方 |
| 7 天清理 | 报告写了，实际没生效，**本轮已接线** |

### 6.3 工具数量 vs 能力

12 个只读工具全部注册成功：`get_today_summary` `get_daily_nutrition` `get_training_history` `get_training_plan` `analyze_training` `suggest_plan_change` `get_body_metrics` `get_health_report` `get_exercise_library` `get_sleep_summary` `get_water_summary` `get_health_profile`。

但“12 个都可用”不等于“12 个都有用”：

| 工具 | 可达性 |
|---|---|
| `get_exercise_library` | 只由旧路由授权，新意图规则里**没有映射** |
| `get_health_profile` | 只在 GOAL 域命中时授权；问“我的目标是啥”能命中，问“我是谁”不能 |
| `get_sleep_summary` / `get_water_summary` | 修补前单域不可达，现在可达 |
| 食物库 / 外部健康数据 | **没有工具**。你说得对，这一块没接 |

所以我接受你的判断：**工具从 9 增到 12，是覆盖面的小步扩张，不是健康管理能力的完成**。真正的能力缺口集中在“食物库检索、外部健康数据统一读取、目标/计划写入”。

---

## 7. 验收表自评（按你的表逐项填）

| 验收项 | 我的结论 | 依据 |
|---|---|---|
| Runtime 选型 | ✅ 通过 | 独立工程实测编译/打包，加权 4.10 > 3.65 / 3.35 / 3.25 |
| 多域意图基础实现 | ✅ 通过（有修补） | 12 条真实语料矩阵可复现；修补掉 2 处不可达 |
| 真实事件流 | ⚠️ 部分通过 | 11 类事件只发 5 类；`WaitingConfirmation`/`Analyzing` 等未接 |
| 任务持久化 | ⚠️ 部分通过 | 表与生命周期在；但 7 天清理此前未生效（已修）、`proposalId` 恒空 |
| 只读工具扩展 | ⚠️ 部分通过 | 12 个注册成功；单域可达性是修补后才有；食物库/外部健康数据缺失 |
| ProposalManager 写入安全 | ✅ 通过（未改动） | 旧链路一行未改，Agent 侧无 DAO 写入口 |
| ModelGateway | ❌ 未完成 | 类齐全，零使用点 |
| 健康输出安全校验 | ❌ 未完成 | 只有提示词软约束，无 `HealthOutputValidator` |
| 真实模型调用 | ❌ 未做 | 无 API Key，一次都没调 |
| 真机端到端体验 | ❌ 未做 | `adb devices` 空 |
| 完整健康 Agent | ❌ 未完成 | 缺闭环四块：网关接线、输出校验、数据统一层、目标/计划写入 |

**总计：3 通过 / 3 部分 / 5 未完成。** 与你“有条件通过”的结论一致，我不打算把它说成更漂亮的数字。

---

## 8. V6.1 建议的改动点（文件级，不是口号）

| 优先级 | 动作 | 落点 | 风险与前置 |
|---|---|---|---|
| P0 | ModelGateway 接线 | 新增 `AiProviderRegistry`；`ai/model/ModelEndpoints.kt` 已有映射；在 `AiChatViewModel` 的 `agentRequest()` 前做 `router.route(requirements)`；把 `report(configId, ok)` 接进 `OpenAiCompatibleProvider` 的失败分支；能力探测结果持久化到 `AiConfig`（需加列 = AI 库迁移 5→6，或另建 `ai_model_probe` 表） | 必须先把 `AiProviderCapabilities.toolCalling` 默认 false 与“未探测”区分开，否则一接线就把没测过的用户降级 |
| P0 | 端到端真实模型验证 | `spike/` 里加 `ModelSmokeTest`（JVM 直连），用你的 Key 跑：普通聊天 / 跨域 / 流式 / 取消 / 失败 | 需要你提供 Key 与允许的域名 |
| P1 | `HealthOutputValidator` | 新文件 `ai/safety/HealthOutputValidator.kt`，在 `AgentResponseParser.parse` 之后、写入消息之前 | 先定 FACT/CALCULATED/INFERRED/UNKNOWN/SUGGESTION 的标记语法，否则校验器只能做事后正则 |
| P1 | 健康数据统一读取层 | 新 `ai/tools/HealthDataTools.kt`；复用 V3 的 `ExternalHealthRepository.activeInRange` + `ExternalHealthAggregator` | 与 `HealthContextProvider` 的选层逻辑合并，避免两套口径 |
| P1 | 任务/提案一致性 | `QingJiAgent` 在提案创建处补发 `WaitingConfirmation(proposalId)`；`AgentTaskManager` 增 `linkProposal`；补 5 个故障测试（见报告 §L2 清单） | 需先定“一个任务能否对应多个提案” |
| P2 | 目标/计划调整闭环 | `HEALTH_GOAL_UPDATE` 需 `user_profile.version` 列（主库 → v28）；`TRAINING_PLAN_UPDATE` 需与 UI 编辑路径共用 CAS | 会动主库，必须单独工单 + 迁移测试 |
| P2 | 意图与旧路由合并 | 把 `AiIntentRouter.route` 的职责并入 `HealthIntentResolver`，消除 §5 #12 的多余授权 | 旧路由被 8+ 处调用，需逐步替换，不能一刀切 |

---

## 9. 怎么复核

```bash
cd C:/qingji-git/QingJi-Android-phase2
git log --oneline dbc8b3b..HEAD                 # 6 笔：2 代码 + 4 文档
git show a653ac7 --stat                        # V6 原始代码变更
git show 360474c                               # 本轮 3 处修补（可逐行否掉）

# 授权矩阵（会打印 12 条真实语料的最终白名单）
./gradlew :app:testDebugUnitTest --tests "com.qingji.app.ai.orchestrator.IntentAuthorizationMatrixTest"

# 全量
./gradlew :app:testDebugUnitTest               # 1460 tests / 0 fail / 0 error / 0 skip
```

代码变更全文另附：`docs/review/QJ-HEALTH-AGENT-V6.0-代码变更/`（`V6-原始变更.diff`、`V6.0-修补.diff`、5 个关键文件全文）。

---

## 10. 我对你这轮结论的回应

你列的 6 个问题我全部接受，没有一条需要争辩：

| 你的判断 | 我的回应 |
|---|---|
| P0 ModelGateway 未接线 | 认。这就是“报告写了、代码没接”，是本次交付最名不副实的一项 |
| P0 缺真实模型与真机验证 | 认。单测证明不了链路可用 |
| P1 缺结构化输出后置校验 | 认。提示词层约束挡不住编造 |
| P1 健康数据未打通工具层 | 认。V3 把数据存下来了，但 Agent 只能通过 `healthContext` 只读注入，没有工具 |
| P1 任务与提案跨库一致性 | 认，而且比你说的更严重：**关联字段根本没人写**（§4 #7） |
| P2 目标/计划调整缺失 | 认，且我同意先解决 version/CAS 再动手 |

同时补一条你没提、但同等重要的：**旧路由与新意图两套规则并存**，是 §5 里多余授权与不可达的根因。V6.1 如果不合并成单一来源，这种“一边多给、一边不给”的偏差会持续复发。

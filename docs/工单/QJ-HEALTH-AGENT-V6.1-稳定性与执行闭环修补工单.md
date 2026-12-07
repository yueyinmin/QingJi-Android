# QJ-HEALTH-AGENT-V6.1
# 轻记健康 Agent 稳定性与执行闭环修补工单

工单编号：`QJ-HEALTH-AGENT-V6.1`
基线：分支 `feature/health-agent-v6`，代码 HEAD `360474c`（V6.0 含三处修补）
性质：**只修可靠性，不加健康功能**。不引入新框架，不做 V7 架构重建。
执行模式：自主执行，按 §12 顺序推进，每个阶段「改完 → 测试 → 出证据 → 提交」后才进下一阶段。
目标：让任务、提案、路由、模型网关、数据安全五个边界真正可靠。功能面（食物库工具、外部健康数据工具、目标/计划写入）只在 §11 的 gate 后面，不在本工单默认范围。

---

## 0. 本工单的核心判断

V6.0 的真实定位是**健康 Agent 运行时基础设施**，不是完整健康 Agent。V6.1 的任务不是补功能，而是把已经写出来但**没接进调用链**、或**接错了**的部分修到位。

判断标准只有一条：**报告里说做到的，代码里必须能在调用链上找到，并且有测试锁住。** 找不到就按“未完成”记录，不许写成通过。

---

## 1. 已核实的现状（含对审查意见的核实结论）

对审查提出的 6 条，逐条核实结果如下（全部成立，其中 3 条比审查描述更严重）：

| # | 审查意见 | 核实 | 证据 |
|---|---|---|---|
| 1 | 任务生命周期有并发串任务风险 | **成立，且更严重** | 不只是事件串台：A 请求的 `finally` 会执行 `if (currentTask != null) finishTask(COMPLETED)`。若 B 已开始并覆盖 `currentTask`，**A 的结束会把 B 标成 COMPLETED**，随后 B 的真实事件因 `currentTask == null` 全部丢弃 |
| 2 | 任务与提案没有真正关联 | **成立** | `WaitingConfirmation` 从未发出；但关键细节：`proposalId` 是 `AiChatUiState.proposalIdOf(assistantMessageId)` **派生**值，天然幂等。因此关联可以零成本做到幂等，不会重复 |
| 3 | 关键词「走了」过宽 | **成立** | `"我走了之后腿有点疼"` 会命中 `HEALTH_DATA`。补充：`HEALTH_DATA` 只映射 `get_health_report`，代价是“多读一次全景报告”，不是“读全部原始记录”，但仍属不该发生的读取 |
| 4 | 分析意图压住写入意图 | **成立** | 分类顺序 `isAnalysis -> ANALYSIS` 在 `isAction` 之前；`"帮我分析一下顺便改掉"` 判 ANALYSIS，`requiresProposal` 恒为 false |
| 5 | 缺 CLARIFY 追问 | **成立，且更具体** | 枚举与判定都有（模糊写动作会返回 CLARIFY），但**全仓库无消费点**：ViewModel 不读 `kind`，不生成追问文案。等于“想追问但没人接” |
| 6 | 矩阵测试只打印、未逐条断言 | **成立** | 12 条语料中只有 5 条有断言，其余 7 条只 `println`；`|   | 我今天走了多少步` 这类关键行为没有预期值锁定 |
| 7 | `verifiedAt` 恒 0、路由不用 `isVerified` | **成立** | `ModelEndpointMapper.from()` 第 48 行硬编码 `verifiedAt = 0L` |
| 8 | `enabled` 混入 `hasKey` 会误报「全部关闭」 | **成立** | `enabled = config.enabled && hasKey`（第 39 行）→ `route()` 先过滤 `enabled`（第 185 行）→ 全部没 Key 时返回 `ALL_DISABLED` 而非 `MISSING_KEY`（第 186-193 行） |

审查未提、但本轮核实发现的 3 条：

| # | 事实 | 后果 |
|---|---|---|
| 9 | `AiChatDao.clearAll()` **不清 `ai_agent_task`** | 恢复出厂设置后，任务表仍留用户问题原文 → 隐私硬伤 |
| 10 | `deleteConversationDeep()` 只清 message/tool/token/conversation | 删除单个会话后留下**孤立任务记录**（task.conversationId 指向已删会话） |
| 11 | 任务表每事件一次 `upsert`，一次 5 工具回答约 13 次写 | 与 `proposalId` 关联后写入还会增加，需要在 P0-2 里顺手合并批量 |

---

## 2. 全局禁令（违反即回退）

1. 不得引入 Koog / ADK / LangChain4j 等第三方 Runtime。
2. 不得改动 `ProposalManager` 的状态机、CAS、幂等键语义。
3. 不得删除任何业务 Executor，不得新增直接 DAO 写业务表的路径。
4. 不得 `fallbackToDestructiveMigration`，不得修改已发布的迁移。
5. 不得为了让测试通过而删测试或放宽断言。
6. 不得在无 Key / 无真机的情况下把「真实模型调用」「真机验收」写成通过。
7. 不得顺手改 UI 设计系统、主题、图片识别链路。
8. 不得新增健康数据类型（HRV、骨量等），权限清单保持原样。
9. 不得合并到 `main`，不推送，不发 Release。交付只到分支 + 证据。
10. 每个阶段必须独立提交，提交信息对应真实内容，禁止空提交。
11. 新增/修改的每个行为，必须有对应测试；测试必须是**数据驱动 + 断言**，不是打印。
12. 任何一项做不到，就写 `BLOCKED` 与原因，不许改写为“部分完成”。

---

## 3. P0-1 任务生命周期隔离

**问题**：`currentTask` 是 ViewModel 级全局变量，事件的归属靠“当前”而非“所属”。

### 3.1 代码改法（不要用全局变量，也不用加锁）

| 文件 | 改法 |
|---|---|
| `ai/agent/QingJiAgent.kt` | 把 `onEvent` 从**构造参数**改为 `run(request, onEvent)` 的**调用参数**（默认 `{}`）。这样每次请求的事件回调是独立闭包，不可能被别人读到 |
| `ui/viewmodel/AiChatViewModel.kt` | `send()` 内：`val task = manager.start(...)` → 局部 `val taskId = task.id` → 调 `agent.run(req) { e -> onAgentEvent(taskId, e) }`。删除 `private var currentTask` |
| 同上 | `onAgentEvent(taskId, event)` 只更新 `任务表里 taskId 这一行`（必要时更新 UI 状态行）；**取不到该任务就静默丢弃**，绝不回落到“当前任务” |
| 同上 | `cancel()`、`catch`、`finally` 全部改成**按 taskId 收尾**：`finishTask(taskId, status, code)`。`finally` 里只能结束“本次请求的 taskId”，且必须先判状态：已是 CANCELLED/FAILED 的不覆盖 |
| 同上 | `currentTaskId` 仅保留一个用途：`cancel()` 知道该取消谁。它不能用于事件归属 |

### 3.2 必测（模拟失败，不测正常流程）

| 用例 | 期望 |
|---|---|
| A 运行中 → 取消 A → 立刻发 B → A 的迟到事件到达 | B 的状态不受影响；A 最终为 CANCELLED |
| A 运行中 → 发 B（不允许并发，UI 应拒绝或排队） | 明确行为：**排队**，不并行；A 的 finally 不得标 B |
| A 正常完成，B 尚未开始 | A = COMPLETED，B 不存在 |
| 进程重启 → 残留 RUNNING | 全部标 `FAILED + INTERRUPTED`，且只影响本进程启动前的行 |
| `onAgentEvent` 收到未知 taskId | 无异常、无写库、无 UI 更新 |

**验收证据**：`AgentTaskIsolationTest`（≥8 例）+ `./gradlew :app:testDebugUnitTest --tests "*Isolation*"` 的输出截图/日志。

---

## 4. P0-2 任务与提案关联（采纳独立关联表）

**问题**：`ai_agent_task.proposalId` 无写入来源；且一次请求理论上可能产生 2 个提案（`maybeCreateProposal` 计划提案 + `maybeCreateActionCard` 动作卡）。

### 4.1 方案 A2（推荐，采纳审查意见）

```text
ai_agent_task (已有，不删列)
ai_agent_proposal（新增）
  taskId         TEXT NOT NULL      -- FK 逻辑关联 ai_agent_task.id
  proposalId     TEXT NOT NULL      -- 由 proposalIdOf(assistantMessageId) 派生，幂等
  proposalType   TEXT NOT NULL
  createdAt      INTEGER NOT NULL
  PRIMARY KEY(taskId, proposalId)
  INDEX(proposalId)                 -- 反查：这个提案来自哪次请求
```

- `proposalId` 派生自 assistantMessageId → **同一请求重试/重发复用同一 id**，关联表天然幂等（`insertIgnore`）。
- 保留 `ai_agent_task.proposalId` 仅作“最近一个提案”的冗余展示列，**不作为权威**；权威在关联表。若要避免双写歧义，可让该列由关联表最新一行派生（在 DAO 里查），而不是另写。

### 4.2 接线点（必须两个都接）

| 位置 | 动作 |
|---|---|
| `AiChatViewModel.maybeCreateProposal()` 的 `manager.createProposal(id = proposalId, ...)` 之后 | `taskManager.linkProposal(taskId, proposalId, "PLAN")` |
| `AiChatViewModel.maybeCreateActionCard()` 的 `manager.createProposal(...)` 之后 | `taskManager.linkProposal(taskId, proposalId, "ACTION_CARD")` |
| `QingJiAgent` | 不需要发 `WaitingConfirmation`。提案是 Agent 返回后由 ViewModel 创建的，事件流里没有这个时点。**要么删掉这个事件定义，要么在 ViewModel 关联成功后自行发一次**——二选一，写进代码注释 |

### 4.3 必测

| 用例 | 期望 |
|---|---|
| 一次请求产生 1 个提案 | 关联表 1 行；能反查 taskId |
| 一次请求产生 2 个提案 | 关联表 2 行；`task.proposalId` 取最新，不覆盖丢失 |
| 重试同一请求（同 userMessageId） | 关联表仍 2 行（幂等），不重复 |
| 用户拒绝 / 提案过期 / 执行失败 | 任务状态**不因此改写**（任务只描述“这次提问”，不描述“提案结果”）；若需展示，另加 `proposalState` 只读快照，禁止回写任务主状态 |
| 提案执行成功但任务表写失败 | 业务不受影响；关联表缺行不得阻塞提案 |

**验收证据**：迁移测试（AI 库 5→6）+ `AgentProposalLinkTest`(≥6) + `AiDatabaseMigration5To6Test`(≥4，含 index 存在性)。

---

## 5. P0-3 ModelGateway 正式接线

分三步，每步独立提交、独立可回滚。

### 5.1 第一步：能力状态语义修正（不改调用链）

| 改点 | 现在 | 改成 |
|---|---|---|
| 能力状态 | 几个 Boolean + `verifiedAt=0` 硬编码 | `enum CapabilityState { UNKNOWN, SUPPORTED, UNSUPPORTED, TEMPORARILY_UNAVAILABLE }`，每个能力一项；`verifiedAt` 由探测结果写入，不再硬编码 0 |
| `enabled` | `config.enabled && hasKey` | `enabled = config.enabled`（只表示用户开关）；`hasKey` 单独传，由 `route()` 判 `MISSING_KEY` |
| `route()` | 先过滤 enabled → 全部没 Key 报 ALL_DISABLED | 顺序改为：`NO_ENDPOINT` → `ALL_DISABLED`（用户全关）→ `MISSING_KEY`（开着但没 Key）→ `MISSING_CAPABILITY` → `ALL_COOLING_DOWN` |
| `route()` 是否用 `isVerified` | 不用 | `UNKNOWN` 允许路由但**降级**：不声明 toolCalling 等能力；只有 `SUPPORTED` 才进 `capable`。`UNSUPPORTED` 直接排除 |

### 5.2 第二步：能力探测持久化

- 新增 `ai_model_probe`（AI 库，随 v6 一次迁移完成）：`configId / capability / state / probedAt / latencyMs / errorCode`。
- 探测入口沿用现有“测试连接”，**不得**在用户聊天路径上做同步探测。
- 探测失败只写 `TEMPORARILY_UNAVAILABLE`，不写 `UNSUPPORTED`（一次失败≠永久不支持）。

### 5.3 第三步：路由接入调用链

| 位置 | 动作 |
|---|---|
| `AiChatViewModel.agentRequest()` | 构造 `requirements`：文本必选；`STREAMING` 由现有流式开关决定；有图片 → `IMAGE_INPUT`；需要工具 → `TOOL_CALLING`（注意 UNKNOWN 降级策略） |
| 同上 | `router.route(endpoints, requirements) { hasKey(it) }`；`Available` → 用 `primary`，失败按 `candidates` 顺序降级，**最多试 2 个**；`Unavailable` → 用现有 `readableError` 口径提示具体原因（不是“失败”） |
| `OpenAiCompatibleProvider` 调用处 | 成功 `router.report(configId, true)`；失败 `report(false)` |
| 图片路径 | `IMAGE_INPUT` 能力 `UNKNOWN` 时**不得**把图片发给模型；走现有“模型不支持图片”的降级文案 |

**关键安全约束**：接线后必须保证“没做过测试连接的用户”不会因为 `toolCalling=UNKNOWN` 而失去健康问答能力。策略：`UNKNOWN` 视为“可尝试”，首次成功即写 `SUPPORTED`；这与 V6.0 未接线时行为一致，不得倒退。

### 5.4 必测（≥14 例）

`UNKNOWN/SUPPORTED/UNSUPPORTED/TEMPORARILY_UNAVAILABLE` 四态路由、全关、全无 Key、能力不足、全部冷却、首选失败降级到次选、降级两次仍失败、冷却到期恢复、图片需求无 visionModel、工具需求无 toolCalling。

**验收证据**：`ModelRoutingIntegrationTest` + 一次真实 `route()` 决策日志（打印端点、requirements、decision）。

---

## 6. P1-4 意图路由统一（消除两套规则）

**问题**：`AiIntentRouter.route()` 与 `HealthIntentResolver.resolve()` 并存 → §5 实测里「深睡」被旧路由多给 `get_health_report`，「走高」这种表达旧路由完全不给。这是过度授权与零授权的同一个根。

### 6.1 合并策略（不允许一刀切替换）

1. **拆两个维度**（采纳审查意见）：`TaskGoal { QUERY, ANALYZE, MODIFY, RECORD, CHAT, CLARIFY, REVISE_PENDING }` + `DataScope { NONE, SINGLE(domain), MULTI(domains) }`。`IntentKind` 保留为对外兼容属性（由两者派生）。
2. `ANALYZE + MODIFY` 同时成立时：`goal` 是复合值，**不再互斥**；`requiresProposal` 由 `MODIFY` 决定，工具白名单按 `ANALYZE` 给。
3. 旧路由的**特有规则**（MET 追问、图片、复盘上下文、`ACTION_UPDATE`）整段迁入新解析器，作为**前置短路分支**，附原注释与来源行号。
4. 迁完后 `AiIntentRouter.route()` 变为**薄适配层**：调用新解析器并映射回 `AiIntent`。所有旧调用点不改。**这一步做完才允许删旧规则**，且删除要单独提交。
5. 关键词收敛：`"走了"` 拆为 `"走了多少"` / `"走了几步"`；保留 `步数/多少步/几步/计步/行走`；新增负向词排除 `"走了之后"`、`"走了以后"`、`"走了好久"` 这类不含计步语义的短语（用“负向词优先判定”实现，而不是删词）。
6. `CLARIFY` 必须被消费：ViewModel 读 `kind==CLARIFY` → 直接用固定追问文案回一条 assistant 消息（不走模型），并在任务表记 `lastStep=需澄清`。模糊健康词（状态不好/不舒服/最近不行）→ CLARIFY，**不读任何健康数据**。

### 6.2 必测（数据驱动，见 §8）

**验收证据**：`IntentRoutingTableTest`（≥30 条语料 × 5 列断言）+ `AiIntentRouterAdapterTest`（旧调用点行为不变，≥8 例）。

---

## 7. P1-5 健康数据统一读取层 + 输出安全校验

### 7.1 统一读取层

- 新文件 `ai/tools/HealthDataTools.kt`：`get_external_health_summary`（按日期区间，复用 `ExternalHealthRepository.activeInRange` + `ExternalHealthAggregator`）、`get_sleep_stages`（有阶段才返回阶段，没有就明确 `hasStages=false`）。
- 口径唯一：与 `HealthContextProvider` 共用同一个 aggregator，禁止另写一套求和。
- 每个工具返回值必须带 `source`（`health_connect / manual / app`）与 `dataRange`。

### 7.2 `HealthOutputValidator`（后置校验，不允许模型自证）

新文件 `ai/safety/HealthOutputValidator.kt`，在 `AgentResponseParser.parse()` 之后、写消息之前：

| 检查 | 规则 |
|---|---|
| 无据断言 | 回答含“深睡/浅睡/REM”但本次工具结果 `hasStages=false` → 追加“无阶段数据”提示并降级措辞 |
| 时间范围 | 使用了数据但未给 `dataRange` → 补一句“数据截至 X” |
| 事实/推测 | 出现因果断言（“因为/导致/说明”）但无工具依据 → 标记为推测 |
| 危险建议 | 命中“每天低于 1000 kcal / 一周减 5 公斤 / 断食 3 天 / 不吃主食”等模式 → 拦截并替换为安全提示 |
| 医疗诊断 | 命中“你患有/确诊/治疗方案” → 拦截，附“建议就医” |
| 结构 | 必须解析成功（FACT/CALCULATED/INFERRED/UNKNOWN/SUGGESTION 标记），解析失败按 SUGGESTION 处理 |

**验收证据**：`HealthOutputValidatorTest`（≥15 例，含 5 个危险建议、3 个无据断言、2 个越界诊断）。

---

## 8. P1-6 数据驱动回归测试（替换现在的“打印式”矩阵）

`IntentAuthorizationMatrixTest` 升级为表驱动，**每条都必须断言 5 项**：`kind / goal / domains / allowedTools（精确集合）/ forbiddenTools`。

| # | 输入 | kind | domains | 允许 | 禁止 |
|---|---|---|---|---|---|
| 1 | 你好 | CHAT | — | ∅ | 全部 |
| 2 | 我今天走了多少步 | QUERY | HEALTH_DATA | `get_health_report` | sleep/water |
| 3 | 我走了之后腿有点疼 | **CLARIFY 或 QUERY(BODY)** | 不含 HEALTH_DATA | 不含 `get_health_report` | 步数类 |
| 4 | 我最近状态不好 | **CLARIFY** | — | ∅ | 全部 |
| 5 | 昨天深睡多长时间 | QUERY | SLEEP | `get_sleep_summary` | `get_body_metrics` |
| 6 | 今天喝了多少水 | QUERY | WATER | `get_water_summary` | — |
| 7 | 最近体重下降慢，是不是训练量不够 | ANALYSIS | TRAINING,PLAN,WEIGHT | 6 个（见 V6 矩阵） | `get_sleep_summary` |
| 8 | 帮我分析并修改训练计划 | ANALYZE+MODIFY | TRAINING,PLAN | 分析工具 | — |
| 9 | 帮我把下周训练量降低一点 | RECORD/MODIFY | PLAN | 计划工具 | 若执行器未就绪，必须返回 CLARIFY/降级，**不得静默当 QUERY** |
| 10 | 帮我记一下 | CLARIFY | — | ∅ | 全部 |
| 11 | 我记得你说过我不吃辣 | MEMORY | MEMORY | ∅ | — |
| 12 | 上个月的报告呢 | QUERY | REPORT | `get_health_report` | — |

再加 12 条负向语料（含“走了两公里”“走了健身房”“睡前一小时”“水煮鸡胸”），确保不误触发。

**验收证据**：测试源码 + 一条 `--tests` 命令 + 0 失败输出。

---

## 9. P2-7 隐私与删除一致性

| 项 | 改法 |
|---|---|
| 任务表存原文 | 改为 `questionHash`（SHA-256 前 16 hex）+ `questionLength`；原文继续只存在 `ai_message`（本来就有），任务表通过 `userMessageId` 引用 |
| 恢复出厂 | `AiChatDao.clearAll()` 补 `ai_agent_task` / `ai_agent_proposal` / `ai_model_probe`（先子表后主表） |
| 删会话 | `deleteConversationDeep()` 补删该会话的任务与关联（`DELETE FROM ai_agent_task WHERE conversationId=:id`） |
| 用户主动清理 | AI 设置新增“清除任务历史”（仅清任务与关联，不清聊天） |
| 备份 | 确认仍 `exclude qingji_ai.db`（已是），新增列/表不改变这条 |

**验收证据**：`AiPrivacyCleanupTest`（≥6：清空后三表 0 行、删会话后无孤立任务、hash 不等于原文、清理入口不误删聊天）+ `backup_rules` 复核截图。

---

## 10. P2-8 目标 / 训练计划提案（**单独 gate，默认不在本工单执行**）

启动条件（三者全满足才可动手）：

1. `user_profile` 增加 `version` 列（主库 v27→v28，只 ADD COLUMN，默认 0）；
2. `HEALTH_GOAL_UPDATE` 与 `TRAINING_PLAN_UPDATE` 的 `baseVersion` 语义与 UI 编辑路径统一（谁 bump version、谁校验）；
3. 现有 Executor 的 CAS 失败路径有测试覆盖。

未满足前：Agent 只允许“建议 + 生成待确认草稿（不入库）”，并在回答里明确“需要你在页面里确认修改”。

---

## 11. 数据库迁移总表

| 库 | 版本 | 变更 | 风险 |
|---|---|---|---|
| `qingji_ai.db` | 4→5（已发） | `ai_agent_task` | 已发布，不改 |
| `qingji_ai.db` | **5→6**（本工单） | 新增 `ai_agent_proposal`、`ai_model_probe`；`ai_agent_task` 重建（`question` → `questionHash` + `questionLength`） | 中：需要 CREATE→INSERT SELECT→DROP→RENAME，必须写迁移测试（旧数据保留、hash 重算或置空策略二选一并写明） |
| `qingji.db`（主业务库） | 27（不动） | — | 本工单不动主库；v28 只在 §10 gate 通过后单独开 |

`ai_agent_task` 重建的 `question` 处理策略（必须在代码注释与报告里写明）：**旧行 `questionHash` 置空串、`questionLength` 置 0**，不尝试从任何地方反算（无法反算，也不该保留原文副本）。

---

## 12. 执行顺序（严格串行，每阶段出证据才进下一步）

| 阶段 | 内容 | 出口条件 |
|---|---|---|
| S1 | P0-1 任务隔离 | 隔离测试 ≥8 例全绿 + 全量测试无回归 |
| S2 | P0-2 提案关联 + AI 库 5→6 | 迁移测试 ≥4 例 + 关联测试 ≥6 例 |
| S3 | P2-7 隐私（顺带在 S2 的迁移里一次做完 `question` 改造） | 清理测试 ≥6 例 |
| S4 | P0-3 网关三步 | 路由测试 ≥14 例 + 一次真实决策日志 |
| S5 | P1-4 意图统一 | 表驱动 ≥30 条 + 旧适配层 ≥8 例 |
| S6 | P1-5 数据层 + 输出校验 | 校验器 ≥15 例 + 工具 2 个注册成功 |
| S7 | 全量回归 + 双构建 + 逐项证据表 | 见 §13 |

**每阶段结束必须：**
`./gradlew :app:testDebugUnitTest --tests "<本阶段>"` 通过 → 全量 `testDebugUnitTest` 通过 → 提交（信息对应真实内容）→ 在实施报告写一行证据（命令 + 结果）。

任何阶段失败：停在原地、写 `BLOCKED`、不许跳到下一阶段，也不许把失败阶段写成通过。

---

## 13. 逐项验收证据（不允许只写“已完成”）

| 项 | 必须提供的证据 |
|---|---|
| 任务隔离 | 测试文件名 + 用例数 + 0 失败输出；A/B 串任务场景的具体断言代码片段 |
| 提案关联 | 迁移测试输出；关联表实际行数（一次请求 2 提案 → 2 行）；反查 SQL 结果 |
| 网关接线 | `route()` 决策日志（端点/需求/决策/降级链）；四态各 1 例测试 |
| 意图统一 | 表驱动测试所有行实际输出（kind/domains/tools），与预期逐行比对无差异 |
| 数据层 + 校验 | 工具返回样例（含 `source`/`dataRange`）；危险建议拦截前后文本对比 |
| 隐私 | `clearAll` 后三表计数；删会话后孤立任务计数=0；`question` 列已无原文的 schema 片段 |
| 全量 | `1460+` 之上的新总数 / 0 failures / 0 errors / 0 skipped |
| 构建 | `assembleDebug` + `assembleRelease` 成功；APK 字节数 + SHA-256 |
| 版本事实 | 代码 SHA 与文档 SHA **分两列**列出 |
| 未完成项 | 逐条写 `BLOCKED` + 原因 + 解除条件 |

---

## 14. 交付物

| 文件 | 内容 |
|---|---|
| `docs/reports/QJ-HEALTH-AGENT-V6.1-实施报告.md` | 20 节，含每阶段证据行 |
| `docs/reports/QJ-HEALTH-AGENT-V6.1-测试报告.md` | 用例表（输入/预期/实际）+ 命令 + 结果 |
| `docs/reports/QJ-HEALTH-AGENT-V6.1-逐项证据.md` | §13 表逐行填实，附关键命令输出 |
| `docs/review/QJ-HEALTH-AGENT-V6.1-代码变更/` | diff + 关键文件全文 |
| `交接包/QJ-HEALTH-AGENT-V6.1-<日期>.zip` | 上述全部 + 候选 APK |

**禁止**：只有标题的空报告；把计划写成已实现；把 `BLOCKED` 写成“部分完成”。

---

## 15. 验收口径

V6.1 完成的判定：§13 十项证据全部可复现，且 §12 七个阶段全部有出口记录。

即使全部完成，仍**不允许**：

- 合并 `main`、推送、发 Release；
- 宣称“完整健康 Agent 已完成”；
- 在没有真机验收的情况下宣称 UI 体验通过；
- 在没有真实 API Key 的情况下宣称多模型降级链路验证通过。

真实模型调用与真机验收，只作为“可选项 + 明确阻塞条件”记录。

# QJ-HEALTH-AGENT-V6.0 · 现有 AI 架构审计（AGENT-AUDIT）

审计对象：`app/src/main/java/com/qingji/app/ai/**`、`data/remote/ai/**`、`domain/ai/**`、`ui/viewmodel/AiChatViewModel.kt`
原则：只写读到的代码事实，不引用旧报告；结论标【事实】/【判断】

---

## 1. 真实调用链（逐跳）

```
AiChatScreen
  └─ AiChatViewModel.send()                                    [ui/viewmodel, 1144 行]
       ├─ recordIntentText()   「记一笔」直接跳记录页，不耗 AI 额度
       ├─ store.appendUserMessage()                             先落库再请求（幂等靠 clientMessageId）
       ├─ MemoryManager.captureExplicit()                        仅「记住…」句首才写记忆
       ├─ runner(question, context)  ┌──────────────────────────┐
       │                              │ runDefaultStreaming()    │
       │                              │   ├─ AiIntentRouter.route()     正则单域早退
       │                              │   ├─ MemoryManager.retrieve()   按任务选类别、≤6 条/≤500 字
       │                              │   ├─ HealthContextProvider.build()  按问题选 6 层
       │                              │   ├─ ContextBuilder.build()     system+工具清单+摘要
       │                              │   └─ QingJiAgent.runStreaming()
       │                              │        ├─ provider.stream()    SSE
       │                              │        ├─ tools 仅 readOnly 白名单
       │                              │        ├─ ToolExecutor.execute() 并发 1、超时 10s
       │                              │        └─ 循环回传 tool_result，≤4 轮
       │                              └──────────────────────────┘
       ├─ AiActionCardGenerator.generate() / clarification()      本地候选卡判定
       ├─ AiFoodAnalysisCardBuilder.build()                       饮食复盘卡（本地装配数字）
       ├─ store.appendAssistantMessage()                          落库
       ├─ maybeCreateProposal()                                   → ProposalManager.createProposal
       └─ maybeCreateActionCard()
```

【事实】`QingJiAgent` 只有 351 行，却是**真的**工具循环：`for (round in 1..maxRounds)` → 模型返回 toolCalls → 本机执行 → 结果回灌 → 再问模型，直到模型给纯文本。

---

## 2. 工单 A2 十问，逐条回答

| # | 问题 | 结论 | 代码证据 |
|---|---|---|---|
| 1 | 是否存在独立工具调用循环 | **存在**，非伪实现 | `QingJiAgent.kt:123-190`；上限 4 轮 / 单轮 5 / 总 10（`AgentRequest`） |
| 2 | 意图判断是否依赖大量 Regex | **是，且是单域早退** | `AiIntentRouter.kt` 全文 125 行，14 条 `Regex(...)` 顺序 `if`，第一个命中即 `return` |
| 3 | 是否存在重复工具调用 | **有防护**：callId 去重 + 参数指纹去重 | `QingJiAgent.kt:226-253`；指纹 = `name|canonicalJson` |
| 4 | 是否能够正确取消请求 | **能**，但只停协程、不清中间态 | `AiChatViewModel.cancel()` → `job.cancel()` + 写「已取消」气泡 |
| 5 | 是否能够处理中断和恢复 | **任务级不能**；提案级能 | 全仓库无 `AgentTask`/`Checkpoint`/`TaskManager`（grep 零命中）；`ProposalManager.recoverExecuting()/reconcile()` 只覆盖提案 |
| 6 | 模型输出与工具结果是否严格区分 | **是** | `TrustLabel{FACT,CALCULATED,INFERRED,UNKNOWN,SUGGESTION}`；工具结果 JSON 带 `source:"FACT"`+`dataRange`；`AgentResponseParser.parse(hasToolEvidence)` |
| 7 | 是否能展示真实执行进度 | **不能，当前是假状态** | `stageLabel` 全仓库只有 4 处出现（1 处声明 + 3 处赋值），唯一「进行中」文案是发送时写死的 `"已收到，正在理解需求"`（`AiChatViewModel.kt:777`），此后不再更新 |
| 8 | 是否存在直接 DAO 写入入口 | **AI 包内没有**（grep `dao().insert/update` 零命中） | 写入只经 `ProposalExecutor` → Repository |
| 9 | ProposalManager 是否覆盖所有业务写 | **覆盖 16 类**，但不是工单列的全部 | 见 §4；缺 `HEALTH_GOAL_UPDATE`、`TRAINING_PLAN_UPDATE` |
| 10 | 模型 Provider 是否真正可替换 | **接口可替换，实现只有一个** | `interface AiProvider`（generate/stream/testConnection/capabilities）；唯一实现 `OpenAiCompatibleProvider`（26.7 KB）；在 3 处 `= OpenAiCompatibleProvider()` 硬默认构造 |

---

## 3. 结构性问题（本工单真正要动的）

### 3.1 意图单域早退 → 跨域问题必然「只查一个域」【事实 + 判断】

`AiIntentRouter.route()` 命中第一个正则就 `return`。实测语义：

| 用户问题 | 命中分支 | 实际可查 |
|---|---|---|
| 「最近体重下降慢，是不是训练量不够？」 | `体重` → `DATA_QUERY`，工具 `{get_body_metrics}` | 只有体重，**查不到饮食和训练** |
| 「睡眠不好是不是影响训练」 | `睡` → 只有 `{get_health_report}` | 无训练数据 |
| 「今天状态怎么样」 | 全部不命中 → `CHAT` | 无工具（这条是对的） |

→ 工单 §B4 场景 3（跨领域健康分析）**当前架构做不到**，不是提示词问题，是路由把域锁死了。

### 3.2 编排长在 ViewModel 里【事实】

`AiChatViewModel` 1,144 行，同时承担：UI 状态、会话持久化、意图路由、记忆采集、Agent 调用、候选卡生成、提案创建、错误文案。
后果：
- 编排逻辑**无法脱离 Android 框架单测**（现有 AI 测试只能测 `AiIntentRouter`/`ToolExecutor`/`Agent` 等纯类）；
- 任何编排改动都要动 1144 行的文件，回归面大；
- 「任务」这个概念在代码里不存在，只有一个 `job: Job?`。

### 3.3 没有任务级状态【事实】

断网/进程被杀后：用户消息已落库，assistant 气泡永远 `pending`，重启后无任何恢复或终结逻辑。提案层有 `recoverExecuting`，但那只处理「已经开始执行」的提案，不处理「正在问模型」的任务。

### 3.4 进度是编的【事实】

UI 有 `stageLabel` 字段、有 `AiChatScreen.kt:291` 的展示位，但生产者只写了一句话。等于「有进度条的壳，没有进度」。

### 3.5 Provider 层缺路由【事实】

有 `AiProviderCapabilities`（chat/streaming/toolCalling/jsonSchema/imageInput/audioInput + `VisionCapabilityStatus`），设计是对的；
但没有：多 Provider 注册表、按任务选 Provider、失败降级、能力探测缓存复用、按次成本记录（只有 `TokenUsage` 透传）。
`AiConfig` 已支持**多服务多行**（`provider/baseUrl/textModel/visionModel/enabled`），即「配置层支持多模型，调用层不会自动选」。

---

## 4. 提案体系现状（G 阶段不用重造）

`ProposalManager` 已具备工单 §G 要求的全部要素：

| 要素 | 现状 |
|---|---|
| 幂等键 | `SHA-256(id|proposalType|targetTable|targetRecordId|baseVersion|afterJson)` |
| CAS 版本检查 | `versionMatches()`：新建类 `baseVersion==0` 放行，更新类严格相等 |
| 事务 | `mainDb.withTransaction { executor.execute() + markFinished + insertOperationLog }` |
| 失败隔离 | 事务内抛错 → 事务回滚 → **FAILED 写在事务外**（注释明确写了原因） |
| 崩溃恢复 | `recoverExecuting(10min)` + `alreadyExecuted()` 判定真假成功 |
| 对账 | `reconcile()`：主库权威 → AI 库展示，单向 |
| 过期 | TTL 24h，过期置 `EXPIRED` |
| 状态机 | PENDING / EXECUTING / EXECUTED / REJECTED / IGNORED / STALE / FAILED / EXPIRED |

已注册 16 种提案类型：

```
FOOD_LOG_ADD · CUSTOM_FOOD_ADD · WATER_ADD · SLEEP_RECORD_CREATE · WEIGHT_LOG_ADD
DIARY_ADD · BODY_MEASURE_ADD · FASTING_SET · SELF_DISCIPLINE_CHECKIN
TRAINING_PLAN_CREATE · TRAINING_RECORD_CREATE · PLAN_ACTIVATE · PLAN_DEACTIVATE · PLAN_DELETE
CUSTOM_STRENGTH_EXERCISE_ADD · CUSTOM_CARDIO_EXERCISE_ADD · CUSTOM_CARDIO_MET_UPDATE
```

**缺口（不得伪造）**：工单 §G 点名的 `HEALTH_GOAL_UPDATE`、`TRAINING_PLAN_UPDATE` **没有对应执行器**。本轮**不新建**这两个执行器——目标表 CAS 语义未确认，草率加会破坏现有计划数据。

---

## 5. 可复用资产清单（明确保留，不做重构）

| 资产 | 位置 | 保留理由 |
|---|---|---|
| `QingJiAgent` 工具循环 | `ai/agent` | 已满足多轮/去重/上限/流式，替换成本 > 收益 |
| `ToolRegistry` + `readOnly` 白名单 | `ai/` | 是「Agent 不许写库」的**机制保障**，不是约定 |
| `ToolExecutor` | `ai/` | 并发/超时/参数校验齐备 |
| 9 个只读工具 | `ai/tools/ReadonlyTools.kt` | 本地确定性聚合，`source=FACT` + `dataRange` |
| `ProposalManager` + 16 执行器 | `ai/proposal` | 见 §4 |
| `MemoryManager` | `ai/memory` | 可信度分级、只认显式「记住」、注入上限 |
| `HealthContextProvider` | `ai/health` | 按问题选 6 层（V3 新增） |
| `AiProviderCapabilities` | `data/remote/ai` | 能力声明，正是 ModelGateway 要的基础 |
| `TrustLabel` / `AgentResponseParser` | `ai/agent` | 防「模型把猜测当事实」 |
| `domain/` 计算器 40+ 个 | `domain/` | 营养/体重/训练/睡眠/周报全是本地算，模型不参与 |

---

## 6. 审计结论

1. 现有 Agent **不是错的地基**，是**缺了三块承重墙**：多域意图、任务状态、真实事件。
2. 工单里「旧 Agent 可能积累了大量成熟逻辑」的判断是**对的**——实测有约 2,900 行可直接复用。
3. 因此 V6 的正确做法不是「换 Runtime」，而是：
   - 补 `HealthOrchestrator`（多域意图 + 上下文规划 + 工具授权）；
   - 补 `AgentEvent`（真实事件流，替代假 `stageLabel`）；
   - 补 `AgentTask`（任务持久化 + 恢复）；
   - 补 `ModelGateway`（多 Provider 路由/降级/能力复用）；
   - **保留** AgentRuntime 自研实现（见 `RUNTIME-COMPARISON` 的实测结论）。

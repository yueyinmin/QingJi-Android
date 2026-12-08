# QJ-HEALTH-AGENT-V6.0 · 最终架构（FINAL-ARCHITECTURE）

前置结论（来自实测，不是设想）：
- 第三方 Agent Runtime 在本工程当前工具链下**不可用或不划算**（见 `RUNTIME-COMPARISON`）；
- 现有自研 Runtime（约 2,900 行）已具备工具循环、去重、上限、流式、取消；
- 真正缺的是 **多域意图 / 任务状态 / 真实事件 / 模型路由** 四块。

因此 V6 的架构不是「换地基」，而是**在现有地基上补四面承重墙**。

---

## 1. 分层（目标态）

```
┌─────────────────────────────────────────────────────────────┐
│ UI 层（Compose）                                             │
│  AiChatScreen · HealthDataCenterScreen · ActionCard          │
│  只读 uiState，只发用户意图；不碰 DAO、不拼 prompt            │
└───────────────▲─────────────────────────────────────────────┘
                │ AgentEvent（真实事件 → 一行摘要）
┌───────────────┴─────────────────────────────────────────────┐
│ 编排层 ai/orchestrator                                       │
│  HealthIntentResolver：多域意图（不早退）                     │
│  产出：domains / kind / tools / requiresProposal / evidence   │
└───────────────▲─────────────────────────────────────────────┘
                │ HealthIntent
┌───────────────┴─────────────────────────────────────────────┐
│ 任务层 ai/task                                               │
│  AgentTaskManager：开始 / 记录真实步骤 / 结束 / 崩溃收尾       │
│  存储：独立 AI 库 ai_agent_task（v5），不进主业务库            │
└───────────────▲─────────────────────────────────────────────┘
                │ 状态推进
┌───────────────┴─────────────────────────────────────────────┐
│ 运行时 ai/agent（保留自研）                                   │
│  QingJiAgent：多轮工具循环 / callId+指纹去重 / 上限 / 流式     │
│  ToolRegistry(readOnly) · ToolExecutor(并发/超时/校验)        │
└───────────────▲─────────────────────────────────────────────┘
                │ AiRequest / AiResponse
┌───────────────┴─────────────────────────────────────────────┐
│ 模型层 ai/model + data/remote/ai                              │
│  ModelRouter：任务需求 → 候选链 → 降级 → 冷却                  │
│  AiProvider（现网唯一实现 OpenAiCompatibleProvider）           │
└───────────────▲─────────────────────────────────────────────┘
                │
┌───────────────┴─────────────────────────────────────────────┐
│ 领域层 domain/**（40+ 计算器，全本地确定性计算）               │
│  Nutrition / Body / Training / Sleep / Weekly / HealthReport  │
└───────────────▲─────────────────────────────────────────────┘
                │ 只读工具返回 source + dataRange
┌───────────────┴─────────────────────────────────────────────┐
│ 数据层 data/local（主业务库 v27，本轮零迁移）                  │
│  + 写入安全闸门 ai/proposal（16 类执行器 + CAS + 幂等 + 审计） │
└─────────────────────────────────────────────────────────────┘
```

---

## 2. 一次问答的真实链路（V6 之后）

```
用户：最近体重下降慢，是不是训练量不够？
  │
  ├─ HealthIntentResolver.resolve()
  │    domains = {WEIGHT, TRAINING_PLAN}      ← 不再只取第一个
  │    kind = ANALYSIS                        ← 命中「是不是/原因」
  │    tools = {get_body_metrics, get_training_plan, suggest_plan_change, get_health_report}
  │    evidence = [体重, 训练量]                ← 可解释
  │
  ├─ AgentTaskManager.start()  → ai_agent_task(RUNNING, domains="WEIGHT,TRAINING_PLAN")
  │
  ├─ QingJiAgent
  │    ├─ event: Planned(tools=4)
  │    ├─ 模型要求 get_body_metrics → event: ToolStarted/Completed（真实耗时）
  │    ├─ 模型要求 get_training_plan → event: ToolStarted/Completed
  │    └─ 模型给纯文本 → event: Streaming → Completed
  │
  ├─ UI 状态行：正在读取：体重与身体数据 → 正在读取：训练计划 → 正在整理结论
  │   （全部来自真实事件，不是写死文案）
  │
  └─ 若模型建议改计划 → ActionCard → ProposalManager.createProposal
       → 用户确认 → Executor → 事务 → 审计（既有链路，未改动）
```

---

## 3. 已实现 / 未实现（如实）

| 层 | 状态 |
|---|---|
| 多域意图 | ✅ 已实现并接线（`AiChatViewModel.agentRequest` 跨域时并集工具白名单） |
| 真实事件 | ✅ 已实现并接线（`QingJiAgent.onEvent` → `stageLabel` + 任务表） |
| 任务持久化 | ✅ 表 + 迁移 + 生命周期已实现；启动收尾已接线 |
| 模型路由 | ⚠️ **已实现未接线**（见 `MODEL-GATEWAY.md` §3 的接线前置条件） |
| 只读工具 | ✅ 从 9 个扩到 12 个（新增睡眠/饮水/画像） |
| 领域服务 | ⚠️ 未新建「NutritionService 等空壳」；改为工具直接调既有计算器（见 `HEALTH-DOMAIN.md`） |
| 图片链路 | 未改动（现状可用，改它不在本轮风险预算内） |
| 提案执行器 | 未新增类型（`HEALTH_GOAL_UPDATE` / `TRAINING_PLAN_UPDATE` 说明见 `MIGRATION-MAP` §4） |

---

## 4. 为什么不引入第三个「层」中间件

工单提到 LangChain4j。它的定位是 JVM 侧 LLM 编排库，实测可编译（+1.69 MB），但：
- 它的核心价值（Chain / Retriever / Memory）与现有 `ProposalManager` + `MemoryManager` 重叠；
- 引入后会出现两套记忆、两套工具调用协议，反而增加不一致风险；
- 本轮不引入，`RUNTIME-COMPARISON` 里给了复核条件。

---

## 5. 架构不变式（后续迭代必须守住）

1. **Agent 永远拿不到写工具**：`ToolRegistry` 只注册 `readOnly=true` 的工具，`QingJiAgent` 与 `ToolExecutor` 双重拒绝非只读工具。
2. **业务写入只有一条路**：ActionCard → 用户确认 → `ProposalManager` → `ProposalExecutor` → 事务 → 审计。
3. **数字来自本地**：营养、BMI、训练量、睡眠时长全部由 `domain/**` 计算；模型只解释。
4. **没数据就说没数据**：工具返回 `source` + `dataRange`，缺失标 `UNKNOWN`，禁止推测填充。
5. **事件必须真实**：`AgentEvent` 只由宿主在执行点发出，模型输出不参与生成事件。
6. **观察设施不阻塞主链路**：任务表写入失败不影响回答（全部 `runCatching`）。

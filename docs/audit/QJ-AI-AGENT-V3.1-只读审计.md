# QJ-AI-AGENT-V3.1 只读审计

分支：`feature/test-governance-v1`（审计时），HEAD：`2b842e8`
审计范围：消息模型、发送生命周期、图片附件、AgentRequest、卡片/Proposal/Executor、UI、测试。

## 1. 消息模型与幂等

- `clientMessageId` 全仓不存在。
- `AiMessageEntity` 唯一索引只有 `(conversationId, sequence)`；`sequence = MAX+1`，逻辑重复消息可同时落库。
- `AiChatViewModel.send()` 每次新生成 `userId/pendingId`；`retry()`/`retryFrom()` 删除错误助手消息后重新 `send()`，会新增一条用户消息。
- 自动发送去重仅有 VM `consumedAutoContexts` + Compose `rememberSaveable` 两层内存状态，进程/VM 重建后失效。
- `setContext` 与自动发送并发，存在写错会话时序窗口。

## 2. 图片附件

- 图片仅存在 `AiChatUiState.attachedImageBase64/Mime`，由 `agentRequest()` 现读后发给 Provider。
- `PersistedChatMessage`、`AiMessageEntity`、`ChatMessageUi` 均无附件字段。
- `ChatBubble` 无图片渲染位。
- `send()` finally 清空附件；重试不带图。
- 结论：图片不是用户消息，只是请求 payload，发送后只清 Composer 状态，用户视觉上会认为图片滞留。

## 3. 卡片与执行器

- `AiRichMessageType` 有 TEXT/FOOD_ANALYSIS/FOOD_RECOMMENDATION/PLAN_PROPOSAL/SYSTEM，无 ACTION_CARD。
- `FOOD_RECOMMENDATION` 走深链预填 + RecordConfirm + AiSaveGate，不进入 ProposalManager，无状态持久化/审计。
- ProposalManager 已有 PENDING/EXECUTING/EXECUTED/STALE/FAILED 状态和幂等键，但仅支持 PLAN_ACTIVATE/DEACTIVATE/DELETE。
- PlanProposalExecutor 语义是“更新已存在目标并做版本 CAS”，不适用于新增食物/训练记录。
- 只读约束在 Tool 接口、ContextBuilder、Agent、ToolExecutor 四处强制；ToolRegistry.register() 未校验 readOnly。

## 4. 可复用入口

- 自定义食物：`QingJiRepository.addUserFood/saveCustomFood`
- 饮食记录：`QingJiRepository.addFoodLogs/addFoodLogAt`
- 训练记录：`TrainingRepository.saveSession/saveUnifiedSession`
- 训练计划提案：`ProposalManager` + `PlanProposalExecutor`

## 5. 实施结论

必须按依赖顺序：
1. 消息幂等：`clientMessageId` + DB 唯一索引 + 发送锁 + retry 复用原消息。
2. 附件生命周期：附件绑定消息 ID，进入持久化、AgentRequest 与气泡渲染。
3. ACTION_CARD：统一卡片承载层 + 类型化 Proposal + 本地 Executor + 用户确认。
4. 卡片状态持久化与恢复。
5. 六个真实场景验收。

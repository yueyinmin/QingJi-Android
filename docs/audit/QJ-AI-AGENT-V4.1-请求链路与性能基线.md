# 请求链路与性能基线

## 链路

UI send → AiChatViewModel.send → agentRequest → QingJiAgent.runStreaming → ContextBuilder → ToolRegistry → OpenAiCompatibleProvider → AiRecognitionParser/AgentResultParser → AiActionCardGenerator → ProposalManager → Executor → Repository。

## 已证实问题

- agentRequest 无条件 buildDailyFacts，导致每次聊天查询饮食/饮水/Health Connect。
- 工具注册表全量暴露给 Agent，未按业务域过滤。
- 流式状态目前只有 pendingMessage 文本；无细分状态机。

## 性能基线

当前没有埋点；不伪造数据。修复方向：减少无关 DAO 查询、工具白名单、真实状态事件。

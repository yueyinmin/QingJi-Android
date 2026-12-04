# QJ-AI-AGENT-V3.2.1 只读审计

基线：`feature/ai-agent-v3.2 @ 635fe64`

## A1 提示词审计

- `ai/agent/ContextBuilder.kt`：硬规则仍写「只能调用上列只读工具；不得写库，不得要求宿主执行写操作」。
- 该规则与 V3.2 的 Proposal → 用户确认 → Executor 能力冲突，模型会继续输出「只能查询、不能写入、请手动添加」。
- `QingJiAgent.kt` 的「上一轮工具调用全部无效。只能使用已注册只读工具」会强化旧话术。

## A2 ACTION_CARD 生成触发

- `domain/ai/AiActionCardGenerator.kt` 仅在用户原话匹配「自定义食物/食物库」「记录到午餐」等固定 phrase 时生成。
- 「我吃了一碗我计入今天的饮食」不匹配 FOOD_LOG_ADD 规则，也不含食物名，直接 return null。
- 结果：AI 回答是普通文本，卡片不出现。
- 生成器在 `AiChatViewModel.maybeCreateActionCard()` 中于回答后调用，能持久化 ACTION_CARD，但触发条件过窄。

## A3 饮食闭环

- `FoodLogAddProposalExecutor` 能按 date/mealType/foodName/grams/kcal 写入。
- Issue：生成器未覆盖「计入今天的饮食」等自然表达；未覆盖信息不足追问。
- 日期使用 `AppClock.today()`；历史日期需由上下文另行提供。

## A4 重复回答

- AI 原回答包含「没有记录 + 无法写入 + 手动添加」；本地后续没有统一改写。
- 若之后再加卡片说明，会出现普通文本与卡片说明双重表达。
- 应在写入消息前统一生成最终回答。

## 最小修复方案

1. 修改 ContextBuilder/QingJiAgent 提示词：AI 不直接写库，但可通过候选卡让用户确认写入。
2. ActionCardGenerator 增加统一 `generate()` 和写意图追问。
3. AiChatViewModel 在落库前生成最终回复：能出卡就出卡；信息不足就追问一次。
4. 补专项测试覆盖：完整记录、缺食物、缺分量、估算营养、拒绝误生成。

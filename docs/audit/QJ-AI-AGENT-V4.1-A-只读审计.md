# QJ-AI-AGENT-V4.1 阶段 A 只读审计

基线 HEAD：`7e67a941b1878889bf829e6f6d7291c16e53dd55`
工作分支：`feature/ai-agent-v4.1`
前置修复分支：V3.2.1 → V3.2.2 → home/review/food-edit/training-intent 系列均已并入当前 HEAD。

## 1. 已证实根因

### 1.1 ACTION_CARD 被错误渲染为 PlanProposalCard
`RichMessageRenderer.kt:64-79`：`message.proposal != null` 分支位于 `rich.messageType` 判断之前。
所有带 Proposal 的 ACTION_CARD 都会先进入 `PlanProposalCard`，与 V4.0 截图一致。
修复方案：按 `messageType` 与 `proposalType` 分流；`message.proposal != null` 只用于 PLAN_PROPOSAL 或旧_TEXT 兼容。

### 1.2 普通聊天无条件加载饮食数据
`AiChatViewModel.agentRequest()` 无条件调用 `repo.buildDailyFacts(factsDate)`。
`QingJiRepository.buildDailyFacts():1645-1675` 读取 userProfile / foodLogDao / waterLogDao / Health Connect。
因此“你好”也会查询饮食汇总。这不是食物目录 food_catalog，但确实是饮食业务库。
修复方案：新增意图路由；仅 DATA_QUERY / DATA_ANALYSIS / 复盘 时构建每日事实。

### 1.3 训练意图误入食物追问
历史分支 `fix/training-intent-routing` 已修：训练/饮食意图分流，训练表达不再问食物。当前基线已包含。

### 1.4 图片视觉链路
`feature/food-vision-v3.2.2` 已修：testConnection 不再误报视觉能力；新增真实图片测试；GLM-5.3-F 截图中 `finish_reason=length` 已通过 max_tokens 800→4096 修复。当前基线已包含。

### 1.5 状态同步与提案幂等
V3.2.1 起：ACTION_CARD 通过 payload.proposalId 关联 Proposal；展示状态来自 ProposalManager；updatePending 支持版本校验；执行器逐类幂等。当前基线已包含。

## 2. 未证实 / 待真机验证

- GLM-4V-Flash 的具体多模态兼容性；需真机「测试图片识别」证据。
- 流式首 token 时间、TTFB、完整响应时间；当前无量化基线。
- 真机人工 E2E 尚未提供。

## 3. 能力矩阵（当前已存在）

- 饮食：FOOD_LOG_ADD / CUSTOM_FOOD_ADD、编辑、首页与详情页查询。
- 训练：TRAINING_PLAN_CREATE / TRAINING_RECORD_CREATE、计划执行器。
- 饮水/睡眠/体重/自律/日记/身体数据/断食：Repository/页面存在；AI Action 未全部接入。
- 食物库：只读标准库 + 用户自定义库；AI 不直接写库。

## 4. 后续实施拆分

P0：
1. RichMessageRenderer 分流修复。
2. 专用 FOOD_LOG_ADD 卡片 + 克数编辑 + 营养重算。
3. 意图路由 + 按需 buildDailyFacts + 工具白名单。

P1：
4. 单餐详情三列营养素。
5. 普通聊天即时反馈与状态文案。
6. 更多业务 Action 接入（按审计优先饮食、训练）。

风险：保留 ProposalManager、幂等、版本校验；不改 DAO 写权限；不重写 AI Agent。

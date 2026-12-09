# C/D 阶段遗留项接线修复

- 时间：2026-12-09 12:1x
- 分支：在 `feature/qj-next-d-nutrition-training` 上修复，随后继续 E/F

## 修复内容

| 遗留项 | 处理 | 证据 |
| :--- | :--- | :--- |
| `AgentTaskStateMachine` 只是纯函数层 | 接进 `AgentTaskManager.onEvent()`：终态任务拒绝后续事件，阶段流转统一走状态机 | `AgentTaskManager.kt`；`AgentTaskManagerTest` 新增「终态任务拒绝后续事件不会复活」 |
| `MemoryPrivacyRules` 只是纯函数层 | 接进 `MemoryManager.save()`：所有长期记忆写入前先过门禁，拒绝 Key / 图片路径 / 完整健康明细 | `MemoryManager.kt:254-` |
| D3 多菜品解析未接真实 AI 链路 | `AiRecognitionParser.parse()` 兼容结构化 `dishes` 数组，循环不设上限，6+ 项不截断，餐次仍取模型明确给出的值 | `AiRecognitionParser.kt:31-`；`NutritionTrainingV1Test` 新增 8 道菜用例 |
| C4 `LowRiskNudgeRules` 与既有 `NudgeRuleEngine` 重复 | 不接线。既有 `NudgeManager` 已走 `domain.nudge.NudgeRuleEngine`（含频控、Dismiss/Snooze），重复层保留为参考实现，不冒称已上线 | 本文件如实记录 |

## 未修复（无法本地完成）

- 真实模型文字 / 视觉端到端：无 API Key，BLOCKED。
- 真机跨设备 / OPPO：无设备，BLOCKED。
- 分支未推送 / 未合并 main：需用户决策，未擅自动。

## 验证

定向测试：`AgentTaskManagerTest` / `NutritionTrainingV1Test` / `MemoryManagerTest` / `NudgeManagerTest` 全绿。全量验证随 E/F 阶段 Gate 4 一并留档。

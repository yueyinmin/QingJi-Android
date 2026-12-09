# QJ-NEXT-C AI 健康管家 · 实施报告

- 工单：`QJ-NEXT-C-HEALTH-AGENT`
- 分支：`feature/qj-next-c-health-agent`
- 基线：`fcddfd7`（阶段 B 完成态）
- 完成时间：2026-12-09 11:26
- 真实模型端到端：**BLOCKED**（无 API Key）

## 1. Gate 执行

| Gate | 结果 |
| :--- | :--- |
| Gate 0 | 工作区 clean，从 `fcddfd7` 切独立分支 |
| Gate 1 | `docs/audit/QJ-NEXT-C-AI管家基线审计.md` |
| Gate 2 | `docs/design/QJ-NEXT-C-健康管家V6.3-设计.md` |
| Gate 3 | 见 §2 |
| Gate 4 | 1591 单测全绿，Debug/Release 构建通过 |
| Gate 5 | 本报告 |

## 2. 交付内容

| 项 | 实现 |
| :--- | :--- |
| C1 按需快照 | `HealthContextProvider` 接 Intent：CHAT / CLARIFY **0 读数据库**；新增 `PersonalHealthSnapshot` + `HealthSnapshotBuilder`，按 HealthDomain 懒加载，单域饮水只拉饮水+目标；携带 `generatedAt` / `invalidatedBy` / `asOfLabel` |
| C2 任务状态机 | `AgentTaskStateMachine` 11 阶段、合法流转校验、终态保护、taskId 门禁；落库仍复用既有 `AgentTaskStatus`，不推翻 V6.1 |
| C3 幂等/取消/重试 | `AgentRetryPolicy`：5 类错误分类，仅网络/限流/超时有限退避（500/1000/2000ms，最多 3 次），AUTH_ERROR 立即失败；`idempotencyKey()` 防连点 |
| C4 主动提醒 | `LowRiskNudgeRules` 5 类确定性规则，稳定去重键 `ruleId|date|entityId` + 冷却期；只产出候选，**不写任何业务数据** |
| C5 输出校验 | 新增 `STALE_WITHOUT_AS_OF`：给出具体数值却没标数据截至时间 → WARN |
| C6 记忆隐私 | `MemoryPrivacyRules` 拒绝 Key / token / 图片路径 / 完整健康记录 / 32 位以上密钥串写入长期记忆 |

## 3. 数据库影响

无。不新增 Entity、不改 version、不写 Migration、`app/schemas/` 不变。Nudge 去重沿用既有 `AiNudgeEntity` 字段。

## 4. 验证

| 项 | 结果 |
| :--- | :--- |
| 新增 C 单测 | **7/7 通过**（`AgentV63Test`） |
| 全量单测 | **1591 / 0 失败 / 0 错误 / 0 跳过** |
| 构建 | `assembleDebug` / `assembleRelease` 通过 |
| Release APK | **20,619,453 B**，SHA-256 `87e6a02e06c42e601922dabc8706cd810faa598de965539ac0abb8ea591a83c0` |
| 真实文字 / 视觉模型 | **BLOCKED**（无 API Key） |

首轮全量 `TrainingViewModelB112Test` 失败（既有 flaky），单独复跑通过，随后全量复跑全绿；未改动该测试逻辑。

## 5. 未完成 / 风险

- 真实模型文字 + 视觉端到端验收、服务商/模型/耗时记录：无 Key，BLOCKED。
- AgentTaskStateMachine / RetryPolicy / NudgeRules / MemoryPrivacyRules 目前是纯函数层，尚未全部挂到 UI 事件总线；本次接线只做了 C1（AiChatViewModel 传 healthIntent）。
- 规则阈值（营养进度 0.8、连续中断 3 天等）是启发式，已在设计文档标注。
- 未引入新 Agent 框架，未新建第二套 Repository，AI 仍未直接写 DAO。
- 分支未推送、未合并 main、未发版。

# QJ-NEXT-C AI 健康管家 V6.3 设计（Gate 2）

- 基线 `fcddfd7`；分支 `feature/qj-next-c-health-agent`
- 依据 `docs/audit/QJ-NEXT-C-AI管家基线审计.md`

## 1. 复用 / 修改 / 新增

### 复用
`HealthIntentResolver` / `AgentTaskManager` / `AgentEvent` / `HealthDataRepository` / `HealthContextProvider` / `HealthOutputValidator` / `ProposalManager` / `MemoryStore`。禁止引入 Koog / ADK / LangChain4j，禁止 AI 直接写 DAO。

### 修改
| 文件 | 改动 |
| :--- | :--- |
| `ai/health/HealthContextProvider.kt` | `sectionsFor/build` 接 `HealthIntent`；CHAT / CLARIFY / needsClarification → 空集合且 **0 读数据库** |
| `ui/viewmodel/AiChatViewModel.kt` | 调用 `healthContextProvider.build(question, date, intent)` 时把本轮 intent 传进去 |
| `ai/validate/HealthOutputValidator.kt` | 新增 `STALE_WITHOUT_AS_OF` WARN：引用历史数值却无数据截至时间 |

### 新增
| 文件 | 职责 |
| :--- | :--- |
| `ai/health/PersonalHealthSnapshot.kt` | 确定性快照模型 + 按 Intent 懒加载 builder；`generatedAt` / `invalidatedBy` / `loadedDomains` |
| `ai/task/AgentTaskStateMachine.kt` | 细粒度阶段、合法流转、终态判定、事件→阶段映射 |
| `ai/task/AgentRetryPolicy.kt` | 错误分类（TIMEOUT/RATE_LIMITED/NETWORK_ERROR/AUTH_ERROR/MODEL_UNAVAILABLE）与有限指数退避；幂等键 |
| `ai/nudge/LowRiskNudgeRules.kt` | 5 类低风险规则、稳定去重键、冷却期；只产出候选，不写业务数据 |
| `ai/memory/MemoryPrivacyRules.kt` | 写入前敏感字段门禁（Key / 图片路径 / 完整健康明细） |
| `test/.../ai/health/AgentV63Test.kt` | 统一回归 |

## 2. 数据库影响

**无**。不新增 Entity、不改 version、不写 Migration、`app/schemas/` 不变。Nudge 去重键使用既有 `AiNudgeEntity.dateKey/kind`，不扩列。

## 3. C1 按需快照

- `HealthSnapshotBuilder.build(intent, range, now)` 按 `HealthDomain` 决定拉取哪些域：
  - `CHAT` / `CLARIFY`：0 次 `HealthDataRepository` 调用，返回 `loadedDomains=emptySet()`；
  - `WATER`：只 `getWaterSummary()` + `getHealthGoals()`；
  - `WEIGHT` / `BODY`：只 `getWeightTrend()` + `getVitalSummary()`；
  - `SLEEP`：只 `getSleepSummary()`；
  - `TRAINING`：只 `getTrainingSummary()`；
  - `REPORT` / `HEALTH_DATA`：允许多个域，但仍按 intent.domains 白名单，不全量 dump。
- 快照携带 `generatedAt`、`invalidatedBy`（业务写库 / HC 同步 / 跨自然日），过期使用必须显式标注截至时间。
- 不复制第二套聚合器，全部复用 B 阶段 `HealthDataRepository`。

## 4. C2 任务状态机

标准阶段：`QUEUED → IDENTIFYING_INTENT → FETCHING_CONTEXT → CALLING_MODEL → VALIDATING_OUTPUT → PREPARING_PROPOSAL → (AWAITING_CONFIRMATION) → COMPLETED/FAILED/CANCELLED/INTERRUPTED`。
映射回既有 `AgentTaskStatus`：RUNNING 覆盖中间阶段，WAITING_CONFIRMATION 对应 AWAITING_CONFIRMATION，终态一一对应。纯函数校验流转合法性，拒绝终态被覆盖。

## 5. C3 幂等 / 取消 / 重试

- `idempotencyKey(conversationId, userMessageId)` 生成稳定键；同键重复发送不新建任务。
- 错误分类：仅 NETWORK_ERROR / RATE_LIMITED / 部分 TIMEOUT 可重试；AUTH_ERROR 立即失败。
- 退避序列 500ms / 1s / 2s，最多 3 次；取消后任何迟到事件按 taskId 丢弃。

## 6. C4 主动提醒

首批 5 类规则：营养进度偏差、用户开启的饮水提醒、计划与实际差异、连续记录中断、HC 权限失效。每条规则产出 `NudgeCandidate(ruleId, date, entityId, title, body)`，去重键 `ruleId|date|entityId`，冷却期默认 1 天。**规则层不写任何业务数据**；用户采纳后仍走 Proposal。

## 7. C5 / C6

- 输出校验新增时效检查：回答含具体健康数值且 `AgentConclusion.dataRange` 为空 → WARN。
- 记忆写入门禁：Key、token、`imagePath`、完整健康记录 JSON 一律拒绝写入长期记忆；只留摘要与来源时间戳。

## 8. BLOCKED / 风险

- 真实模型文字 + 视觉端到端：无 API Key，BLOCKED。
- 规则阈值（0.8 目标进度、连续 3 天中断等）是启发式，报告标注。

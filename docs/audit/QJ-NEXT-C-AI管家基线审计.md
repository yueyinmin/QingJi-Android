# QJ-NEXT-C AI 健康管家 · 只读审计

- 工单：`QJ-NEXT-C-HEALTH-AGENT`；基线 `fcddfd7`；分支 `feature/qj-next-c-health-agent`
- 时间：2026-12-09 11:1x（Gate 1，只读）

## 1. 四态总览

| 项 | 已完成 | 部分完成 | 未完成 | 风险 |
| :--- | :--- | :--- | :--- | :--- |
| C1 按需快照 | IntentResolver 已给每个意图工具白名单；HealthContextProvider 有纯函数路由 | 路由没接 Intent，闲聊/CLARIFY 仍 `OVERVIEW` 并读 DB | 确定性 `PersonalHealthSnapshot` 与 `generatedAt/invalidatedBy` | 闲聊也读 7 天健康数据；模型拿到过期数据不告知 |
| C2 任务状态 | 真实事件、taskId 定位、终态保护、崩溃标 INTERRUPTED 已有 | 状态枚举只有 CREATED/RUNNING/WAITING/CANCELLED/FAILED/COMPLETED/INTERRUPTED | 工单要求的细分阶段与 UI 文案映射 | 进度只落库，UI 可能无法区分「正在查数据」和「正在调模型」 |
| C3 幂等取消重试 | `findByUserMessage` 防重复任务；`finishById` 终态保护 | 无统一错误分类与退避策略 | `clientMessageId`、CANCELLED 后迟到 chunk 丢弃的显式门禁 | 限流/鉴权/网络错误混成一句失败 |
| C4 主动提醒 | NudgePrefs / RoomNudgeStore / AiNudge 表已有 | 规则触发未见确定性引擎 | 5 类低风险规则、去重键、冷却期、Dismiss/Snooze/Irrelevant | AI 盲扫全库决定提醒，不可控 |
| C5 输出校验 | 医疗诊断、极端节食、急症、无证据数字、0/缺失、估算/实测 6 类检查已有 | — | 时效标注（数据截至时间）检查 | 引用历史数据不说截至时间 |
| C6 记忆与隐私 | 任务只存问题哈希+长度；记忆带 truth/category/source；AI Key 不进日志 | — | 写入前敏感字段门禁的显式规则 | 图片路径 / Key / 完整健康明细可能被写进长期记忆 |

## 2. 源码证据

| 检查点 | 结论 | 证据 |
| :--- | :--- | :--- |
| 工具白名单 | 完成：CLARIFY / CHAT 工具集为空 | `HealthIntent.kt:85-90`、`:293-298` |
| 上下文注入 | 部分：`ContextBuilder` 只注入传入的 healthContext | `ContextBuilder.kt:66-70` |
| 健康上下文读取 | **缺口**：`route()` 无命中返回 OVERVIEW，`build()` 无条件 `repo.inRange()` | `HealthContextProvider.kt:35-39`、`:134-150` |
| 任务防串线 | 完成：`onEventById` 找不到任务直接返回 null；迟到事件不改库 | `AgentTaskManager.kt:98-107` |
| 终态保护 | 完成：`finishById` 终态不覆盖 | `AgentTaskManager.kt:115-130` |
| 事实源 | 完成：Agent 不直接写 DAO，全部经 Proposal/Executor | `ProposalManager.kt`、`BusinessProposalExecutor.kt` |
| 输出校验 | 完成 6 类硬检查 | `HealthOutputValidator.kt:64-135` |
| 真机/真实模型 | **BLOCKED**：无 API Key | 交接包验证记录 |

## 3. Gate 2 结论

1. C1 改 `HealthContextProvider`：接入 Intent，闲聊/CLARIFY 直接返回空上下文且 0 读；新增 `PersonalHealthSnapshot` + 懒加载 builder。
2. C2 新增纯状态机对象，不推翻既有 `AgentTaskStatus`，只做阶段映射与合法性校验。
3. C3 新增错误分类与幂等键纯函数；UI 事件仍按 taskId 过滤。
4. C4 新增确定性规则引擎，规则只产出候选提醒，绝不写业务数据。
5. C5 在 `HealthOutputValidator` 加「时效未标注」WARN。
6. C6 新增记忆写入前敏感字段门禁；不改既有 MemoryStore 结构。
7. 不新增 Room Migration；真实模型端到端 BLOCKED。

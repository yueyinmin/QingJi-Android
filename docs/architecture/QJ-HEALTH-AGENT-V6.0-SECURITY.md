# QJ-HEALTH-AGENT-V6.0 · 安全与可靠性（SECURITY）

本文只写**能在代码里指出来**的约束。凡是"靠提示词保证"的，都标「软约束」。

---

## 1. 写入安全（硬约束，代码强制）

| 不变式 | 强制点 | 证据 |
|---|---|---|
| Agent 不能直接写业务库 | AI 包内 `dao().insert/update` 零命中（`grep` 实测） | `ai/**` |
| 非只读工具不能注册进工具表 | `ToolRegistry.register` 只被只读工具调用；`AiTool.readOnly` 由实现声明 | `ai/ToolRegistry.kt` |
| 非只读调用在执行前被拒 | `QingJiAgent.prepareCalls` 判 `!tool.readOnly` → `PermissionDenied`；`ToolExecutor` 二次校验 | `QingJiAgent.kt:272`、`ToolExecutor.kt` |
| 业务写入必须用户确认 | `ProposalManager.confirm()` 是唯一执行入口，由 UI 确认按钮调用 | `ai/proposal/ProposalManager.kt` |
| 重复确认不重复写 | SHA-256 幂等键 + `findByIdempotencyKey` 短路 | 同上 `:43,136` |
| 数据变了不许硬写 | CAS：`versionMatches()`，更新类严格相等，失败标 `STALE` | 同上 `:260` |
| 事务失败可回滚 | `mainDb.withTransaction { execute + markFinished + log }`；FAILED 写在事务外 | 同上 `:166-197` |
| 崩溃后不重复执行 | `recoverExecuting()` + `executor.alreadyExecuted()` | 同上 `:216` |

结论：工单 §L4 的「Agent 无直接 DAO 写入、未确认提案不能执行、过期不能执行、重复不能重复写」四条，**现状即满足**，本轮未削弱。

---

## 2. 本轮新增代码的安全影响

| 新增 | 风险 | 控制 |
|---|---|---|
| `AgentEvent` | 无（只读观测） | 事件只在宿主执行点发出，模型无法生成 |
| `ai_agent_task` 表 | 隐私：存了用户问题原文（截断 500 字） | 只存问题、不存回答、不存工具返回内容；仅本机；7 天清理 |
| `AgentTaskManager` | 写库失败可能影响主链路 | 全部调用点 `runCatching`，失败即跳过 |
| 多域工具白名单并集 | 可能多查数据 | 只在「多域 / 分析」时并集；纯聊天仍是空工具集 |
| 3 个新只读工具 | 暴露更多个人数据给模型 | 都是用户自己的健康数据，且是新问题需要的最小集合；无身份/位置信息 |

---

## 3. 隐私与最小必要

| 项 | 现状 |
|---|---|
| 数据出网范围 | 只有本地组装后的摘要（工具 JSON / 上下文摘要），不传原始表、不传全部历史 |
| 上下文上限 | `ContextBuilder` 摘要 1200 字、问题 4000 字；记忆 ≤6 条/≤500 字 |
| 图片 | base64 只在单次请求内使用，不落库、不进日志（`pendingImageBase64`） |
| 健康数据 | V3 的 `HealthContextProvider` 按问题选 6 层，`null` 表示本次不需要 |
| 日志 | 只打错误码/模型名/任务类型，不打 Key、不打消息正文 |

---

## 4. 密钥

| 项 | 现状 |
|---|---|
| 硬编码 | 无（无 `sk-` 常量、无内置厂商 Key） |
| 存储 | 由 `repo.getApiKeyFor(id)` 管理，不进 Git |
| 日志 | 不打印 |
| 共享发行 | **客户端内置 Key ≠ 服务端保护**；本项目定位是用户自填 Key，因此不内置 |
| 服务端代理 | 未实现（可选方案，工单允许） |

---

## 5. 软约束（必须如实标注：靠提示词，不是代码闸门）

| 规则 | 为什么是软约束 |
|---|---|
| 不做医疗诊断 | 提示词禁止 + 输出 schema；没有医学规则库做拦截 |
| 不建议极端节食 | 没有「热量下限」数值校验；用户若要求极端目标，模型可能顺从 |
| 不编造睡眠质量 | 工具层没有阶段数据可编，但模型仍可能用自然语言描述「深睡」——**未做后置校验** |
| 结构化输出校验 | `AgentResponseParser` 只做解析兜底，不拒绝缺 `dataRange` 的结论 |

这三条是本轮明确**没有**做完的部分，列在实施报告的「未完成/风险」里。

---

## 6. 可靠性

| 场景 | 现状 |
|---|---|
| 模型超时 | `AiConfig.timeoutSec` + `ToolExecutor` 单工具 10s 超时 |
| Provider 不可用 | 抛 `AiError.ModelUnavailable`，UI 显示可读原因 |
| 工具失败 | 单个工具失败不影响其他（`ToolExecutor` 按 callId 返回） |
| 用户取消 | `job.cancel()` + 任务标 `CANCELLED` |
| 进程被杀 | 启动 `recoverInterrupted()` 把 RUNNING 标 `INTERRUPTED`，UI 可提示重试；**不自动重放**（避免重复扣费/重复请求） |
| 后台任务 | 沿用 WorkManager 既有链路（每日/每周），本轮未改 |

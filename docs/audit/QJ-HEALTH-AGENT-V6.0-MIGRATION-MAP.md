# QJ-HEALTH-AGENT-V6.0 · 旧架构 → 目标架构映射（MIGRATION-MAP）

原则：**能留的留、能包的不改、必须换的才换**。没有任何一项是「因为想重构」而动的。

---

## 1. 保留（不改一行）

| 资产 | 理由 |
|---|---|
| `ai/agent/QingJiAgent.kt` 工具循环 | 多轮、callId 去重、参数指纹去重、轮次/数量上限、流式、取消全部已实现；本轮只在构造器加了一个可选 `onEvent`（默认 no-op） |
| `ai/ToolRegistry.kt` + `ToolModels.kt` | `readOnly` 标记是「Agent 不能写库」的机制保障 |
| `ai/ToolExecutor.kt` | 并发、超时、参数校验齐备 |
| `ai/proposal/**` 全部 16 类执行器 | SHA-256 幂等 + CAS + 事务 + 审计 + 崩溃恢复，重写风险极高、收益为零 |
| `ai/memory/MemoryManager.kt` | 可信度分级、只认显式「记住」、注入上限 |
| `ai/health/HealthContextProvider.kt` | V3 刚交付的按问题选层 |
| `data/remote/ai/OpenAiCompatibleProvider.kt` | 26.7 KB，SSE + 工具参数流 + 视觉 + 连接测试都在里面；不换实现，只在外面加路由 |
| `domain/**` 40+ 计算器 | 营养/体重/训练/睡眠/周报全在本地算 |
| `data/local/**` 主业务库（60+ 表，v27） | 本轮**零迁移** |
| `AiIntentRouter.kt` | 保留为「提示词层意图」来源，不删；新解析器只负责工具授权与跨域 |

---

## 2. 新增（不改旧代码结构）

| 新文件 | 位置 | 作用 |
|---|---|---|
| `ModelGateway.kt` | `ai/model/` | 能力声明 / 任务需求 / 路由 / 冷却降级（纯 Kotlin） |
| `HealthIntent.kt` | `ai/orchestrator/` | 多域意图解析（不早退） |
| `AgentEvent.kt` | `ai/event/` | 真实执行事件 + UI 一行摘要 |
| `AgentTaskManager.kt` | `ai/task/` | 任务生命周期、幂等开始、崩溃收尾 |
| `AiAgentTaskEntity.kt` | `data/local/ai/` | 任务表 + DAO（**独立 AI 库 v5**） |
| `GetSleepSummaryTool` / `GetWaterSummaryTool` / `GetHealthProfileTool` | `ai/tools/ReadonlyTools.kt` 内 | 补 3 个只读工具（睡眠/饮水/画像） |

---

## 3. 修改（最小切口，逐条可审）

| 文件 | 改了什么 | 影响面 |
|---|---|---|
| `ai/agent/QingJiAgent.kt` | 加可选 `onEvent` 参数；在规划、工具开始/结束、完成处发事件；流式首帧发 `Streaming` | 既有调用方与测试不传即零变化 |
| `data/local/ai/AiDatabase.kt` | v4 → v5，新增 `MIGRATION_4_5`（只 CREATE 一表三索引），注册 `aiAgentTaskDao()` | 只影响 `qingji_ai.db`，**不碰主业务库** |
| `ai/tools/ReadonlyTools.kt` | 工厂增加可选 `sleepRepository`；注册 3 个新工具 | 不传 sleep 仓库时不注册睡眠工具 |
| `ui/viewmodel/AiChatViewModel.kt` | ①工具工厂传睡眠仓库；②`QingJiAgent` 注入 `onEvent`；③新增 `taskManager`/`currentTask`/`onAgentEvent`/`finishTask`；④`send()` 开始时建任务、结束/取消/失败时收尾；⑤`init` 收尾残留任务；⑥跨域问题时并集工具白名单 | 唯一有行为变化的文件，改动集中在「观测 + 授权」，不改回答生成链路 |

---

## 4. 明确「不做」的替换

| 工单提到 | 本轮决定 | 原因 |
|---|---|---|
| 用 Koog / ADK 替换 Agent Runtime | **不替换** | 见 `RUNTIME-COMPARISON`：Koog 在本工具链下编不过；ADK 需 compileSdk37+AGP/Gradle 升级且强带 Room 2.8.4、appsearch、opentelemetry |
| 删除旧 `AiIntentRouter` | **不删** | 它仍在为提示词层提供 `type` 与域规则；删了要重做提示词兼容 |
| 重建 Room 主库 | **不动** | 主库仍是 v27；任务表放独立 AI 库 |
| 把体重/饮食写入改成 Agent 直写 | **不做** | 现有提案 CAS 是安全底线 |
| 新建 `HEALTH_GOAL_UPDATE` / `TRAINING_PLAN_UPDATE` 执行器 | **不做** | `user_profile` 无 version 列（要加列=迁移 28）；计划更新需与 UI 编辑路径的 version 语义对齐，草率做会改坏用户计划 |
| 端侧本地大模型作为主通道 | **不做** | LiteRT-LM 实测 +71.6 MB，ML Kit 依赖设备内置 Gemini Nano，国内主流机型没有 |

---

## 5. 风险与回滚

| 风险 | 缓解 | 回滚 |
|---|---|---|
| AI 库 v5 迁移失败 | 只 CREATE 表 + 索引，不改老表；Robolectric 4 例覆盖 | App 打不开 AI 页面；可回滚 APK |
| 跨域白名单扩大导致多查数据 | 只在「多域 / 分析」时并集；纯聊天保持空工具 | 去掉 `allowedTools` 并集两行即可 |
| 事件回调影响主链路 | `taskManager == null`（测试或注入 store）时全部短路；事件处理全部 `runCatching` | 删 `onEvent` 参数即恢复原行为 |
| 任务表增长 | `prune(7 天)` | — |

# QJ-HEALTH-AGENT-V6.1 · 测试报告

- 分支：`feature/health-agent-v6.1`
- 测试环境：Windows 10 / JDK（Gradle Wrapper）/ Robolectric 本地单测（无真机、无真实 API Key）
- 执行时间：2026-12-08 01:02

---

## 1. 结果总表

| 项 | 数值 |
|---|---|
| 测试类（结果文件） | 235 |
| 用例总数 | **1542** |
| 失败 | **0** |
| 错误 | **0** |
| 跳过 | **0** |
| 结论 | 全绿 |

基线对照：V6.0 交付记录 1460 例；本轮开工前实测 1533 例；最终 1542 例（+9：新增两个 UI 接线测试类）。

命令：

```powershell
.\gradlew.bat :app:testDebugUnitTest --console=plain
# BUILD SUCCESSFUL in 52s
```

结果计数方式（不依赖 HTML 报告，直接数 XML）：

```powershell
$d="app\build\test-results\testDebugUnitTest"
$files=Get-ChildItem $d -Filter *.xml
foreach($x in $files){ $raw=Get-Content $x.FullName -Raw; ... <testcase / <failure / <error / <skipped 计数 }
# files=235 testcases=1542 failures=0 errors=0 skipped=0
```

## 2. 本轮新增/重写的测试

| 测试类 | 用例数 | 锁住什么 |
|---|---|---|
| `health/data/DefaultHealthDataRepositoryTest.kt`（含 `HealthDataTimeRangeTest`） | 16 | null ≠ 0、本地优先不相加、未授权 UNSUPPORTED、重复同步去重、双来源取主导、软删、单点不编变化、睡眠本地优先、训练缺失、外部概况；时间范围 7 日/夏令时/超一年拒绝/倒序拒绝 |
| `ai/orchestrator/IntentAuthorizationMatrixTest.kt`（重写） | 14 | 12 条工单语料 + 心率 + 腿疼 + 宽泛词的 **意图/领域/必给工具/禁止工具/是否澄清** 逐项断言 |
| `ai/model/ModelRoutingTest.kt` | 8 | 缺 Key 报 `MISSING_KEY` 而非 `ALL_DISABLED`、`verifiedAt` 非 0、`UNKNOWN` ≠ `UNSUPPORTED`、未验证仍可尝试但排后、临时不可用、能力持久化读回、网关翻译、成功写回 |
| `ai/validate/HealthOutputValidatorTest.kt` | 8 | 6 类规则的命中与不误伤 |
| `ai/proposal/ProposalBuildersTest.kt` | 12 | 公斤/斤换算、只改提到的字段、越界拒绝、4 组降 20% → 3 组 48kg、无百分比不生成、`parseChanges` |
| `ai/task/AgentTaskProposalLinkTest.kt` | 9 | 不存明文、重复关联不产生两行、一任务多提案、`EXECUTED`→`COMPLETED`、`FAILED/EXPIRED` 回写、终态不被改回、未知提案不误改、无 linkDao 安全失败 |
| `ai/task/AgentTaskIsolationTest.kt` | 10 | A/B 串任务事件归属、取消后迟到事件、进程重启残留、未知 taskId 静默丢弃 |
| `data/local/ai/AiDatabaseMigration5To6Test.kt` | 3 | 列到位、历史明文清空、关联表 3 索引、唯一索引挡重复 |
| `ui/ProposalCardUiTest.kt`（新） | 5 | 渲染器按类型分流、提案 id 必须由消息 id 派生、两类卡片有前后对比与依据、终态无确认入口、卡片不越权写库 |
| `ui/HealthDataSourceUiTest.kt`（新） | 4 | 来源聚合只统计未软删、页面区分本机/外部、类型码翻译不猜、清理入口有确认且只清任务 |
| 原有测试的同步修改 | — | `AgentTaskManagerTest`（`INTERRUPTED` 断言）、`ModelRouterTest`（`enabled` 与 `hasKey` 分离）——**修正断言而非放宽断言**，原用例语义保留 |

## 3. 分阶段定向测试记录

| 阶段 | 命令 | 结果 |
|---|---|---|
| 数据中心 | `--tests "com.qingji.app.health.data.*"` | BUILD SUCCESSFUL |
| 意图 | `--tests "com.qingji.app.ai.orchestrator.*"` | BUILD SUCCESSFUL |
| 网关 | `--tests "com.qingji.app.ai.model.*"` | BUILD SUCCESSFUL |
| 任务/提案 | `--tests "com.qingji.app.ai.task.*"` `--tests "com.qingji.app.ai.proposal.*"` | BUILD SUCCESSFUL |
| 校验器 | `--tests "com.qingji.app.ai.validate.*"` | BUILD SUCCESSFUL |
| 迁移 | `--tests "com.qingji.app.data.local.ai.*"` | BUILD SUCCESSFUL |
| UI 接线 | `--tests "com.qingji.app.ui.*"` | BUILD SUCCESSFUL |
| 全量 | `:app:testDebugUnitTest` | 1542 / 0 / 0 / 0 |

## 4. 关键用例：断言的原文（节选）

**A/B 不串任务**（`AgentTaskIsolationTest`）

```kotlin
manager.start(taskA, conversationId, "问题A")
manager.start(taskB, conversationId, "问题B")
manager.onEventById(taskA, AgentEvent.ToolStarted("get_steps_summary"))  // A 的迟到事件
assertEquals(AgentTaskStatus.RUNNING, manager.get(taskB)!!.status)       // B 不受影响
manager.finishById(taskA, AgentTaskStatus.CANCELLED, "USER_CANCELLED")
```

**双来源不相加**（`DefaultHealthDataRepositoryTest`）

```kotlin
// 手机 8000 步 + 手表 9000 步，同一天
assertEquals(9000L, result.data!!.totalSteps)   // 取主导来源，不是 17000
assertEquals(1, result.source.size)
```

**缺 Key 不是全关**（`ModelRoutingTest`）

```kotlin
assertEquals(RouteUnavailable.MISSING_KEY, (decision as RouteUnavailable).reason)
assertTrue(endpoint.enabled)   // 用户开关是开的
assertFalse(endpoint.hasKey)   // 只是没填 Key
```

**提案 id 必须由消息 id 派生**（`ProposalCardUiTest`，静态接线回归）

```kotlin
assertTrue(viewModel.contains("AiChatUiState.proposalIdOf(assistantMessageId)"))
assertFalse(viewModel.contains("\"goal-\$assistantMessageId\""))
```

> 为什么这条值钱：旧实现用 `goal-` / `planu-` 前缀，提案会落库，但会话页按 `plan-<messageId>` 反查不到 → 卡片不显示、用户点不到确认。功能"跑通"了，闭环其实是断的，且不会报错。

## 5. 未覆盖 / 无法自动化验证的部分（如实记录）

| 项 | 状态 | 原因 |
|---|---|---|
| 真机 UI 交互（点击确认、卡片渲染效果） | **未验证** | `adb devices` 空列表，无连接设备 |
| Health Connect 真实权限弹窗与真实数据读取 | **未验证** | 同上，HC 依赖真机系统组件 |
| OPPO 健康真实数据通道（7 项） | **未验证** | 同上 |
| 真实模型调用 / 多模型降级链路 | **未验证** | 无真实 API Key；单测覆盖的是路由决策，不是网络往返 |
| Compose 截图/交互自动化 | 未做 | 项目现有 UI 测试惯例是静态接线断言（见 `HomeMealCardUiTest`），本轮沿用，不引入新测试框架 |
| 数据库迁移的真实旧库升级 | 部分验证 | `AiDatabaseMigration5To6Test` 用真实 Room 迁移验证结构；但没有"线上旧库样本"升级验证（无法获取用户库） |

以上 5 项在验收表里一律记 `BLOCKED` 或 `PARTIAL`，**不写成通过**。

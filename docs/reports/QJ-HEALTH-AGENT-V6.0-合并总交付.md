# 轻记 · Health Agent V6.0 合并总交付文档

| 项 | 值 |
|---|---|
| 工单 | `QJ-HEALTH-AGENT-V6.0`（P0 核心架构升级） |
| 仓库 / 分支 | `C:/qingji-git/QingJi-Android-phase2` · `feature/health-agent-v6` |
| 交付 HEAD | `4ae74f7`（代码提交 `a653ac7`） |
| 合并生成时间 | 2026-12-08 |
| 内容来源 | 11 份独立文档，**原文未删改**，仅统一标题层级与编号 |
| 打包状态 | 本地提交，**未推送 / 未合并 / 未发 Release** |
| 真机验收 | **未执行**（adb 无设备） |

---

## 摘要（一页看完）

**一句话结论：不引入 Koog / ADK，保留并加固自研 Agent Runtime；主业务库零迁移，单测 1453 全绿，功能真实可用但未上真机。**

| 关键结果 | 值 |
|---|---|
| Runtime 选型 | 自研 **4.10** ＞ Koog 3.65 ＞ ADK 3.35 ＞ LangChain4j 3.25（工单权重加权） |
| 不采用 Koog 的硬原因 | Kotlin 2.0.21 下 **30 余模块 metadata 不兼容，编译直接失败**；包体积 +8.26 MB |
| 不采用 ADK 的硬原因 | 需 compileSdk 37 + AGP 8.13 + Gradle 8.13 整链升级，强带 Room 2.8.4；包体积 **+23.2 MB** |
| 实际新增代码 | 多域意图、真实执行事件、Agent 任务表（AI 库 v4→v5）、ModelGateway、3 个只读工具 |
| 主业务库 | **仍 v27，一行未改**（无新增迁移） |
| 单测 | **1453 / 0 failures / 0 errors / 0 skipped**（基线 1416，+37） |
| 包体积 | 20,488,381 → **20,504,765 B**（+16 KB） |
| 签名 / 版本 | `CN=QingJi`；1.4.7 / 147 / targetSdk 35 |
| 交付状态 | 本地 5 笔提交，**未推送 / 未合并 / 未发 Release**；真机 **未验收** |

### 三件必须知道的事

| # | 事 | 影响 |
|---|---|---|
| 1 | 工单前提「无论问什么都先查食物库」**在现状不成立** | V4.1 起已按意图给工具白名单，纯聊天工具集为空。未把「修已修的问题」算工作量 |
| 2 | **体重/饮食/饮水不自动写入业务表** | `weight_log` 唯一索引按 date 会覆盖手填；`FoodLog/WaterLog` 无来源列会双计。改为记录级存库 + UI 并列 + AI 可读 |
| 3 | ModelGateway **只就绪未接线** | 能力探测结果未持久化，此刻接线会让未点过「测试连接」的用户被判成不支持工具，健康问答直接退化 |

### 未做清单（每条在第十部分 §18/§19 有原因与后续动作）

健康目标/训练计划调整提案（缺 version 列与 CAS 语义）、食物库与外部健康数据工具、结构化输出后置校验、本地模型、真机与真实模型调用。

---

## 目录

- **第一部分　工程基线（BASELINE）**
  - 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-BASELINE.md`
- **第二部分　现有 AI 架构审计（AGENT-AUDIT）**
  - 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-AGENT-AUDIT.md`
- **第三部分　健康业务域审计（DOMAIN-AUDIT）**
  - 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-DOMAIN-AUDIT.md`
- **第四部分　旧架构 → 目标架构映射（MIGRATION-MAP）**
  - 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-MIGRATION-MAP.md`
- **第五部分　Agent Runtime 双方案实测对比（RUNTIME-COMPARISON）**
  - 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-RUNTIME-COMPARISON.md`
- **第六部分　最终架构（FINAL-ARCHITECTURE）**
  - 原文：`docs/architecture/QJ-HEALTH-AGENT-V6.0-FINAL-ARCHITECTURE.md`
- **第七部分　ModelGateway 设计（MODEL-GATEWAY）**
  - 原文：`docs/architecture/QJ-HEALTH-AGENT-V6.0-MODEL-GATEWAY.md`
- **第八部分　健康领域引擎（HEALTH-DOMAIN）**
  - 原文：`docs/architecture/QJ-HEALTH-AGENT-V6.0-HEALTH-DOMAIN.md`
- **第九部分　安全与可靠性（SECURITY）**
  - 原文：`docs/architecture/QJ-HEALTH-AGENT-V6.0-SECURITY.md`
- **第十部分　实施报告（IMPLEMENTATION-REPORT）**
  - 原文：`docs/reports/QJ-HEALTH-AGENT-V6.0-IMPLEMENTATION-REPORT.md`
- **第十一部分　测试报告（TEST-REPORT）**
  - 原文：`docs/reports/QJ-HEALTH-AGENT-V6.0-TEST-REPORT.md`

---

> 阅读建议：急着看结论看 **第十部分 §1～§3** 与 **第五部分 §选型结论**；
> 想看「哪些没做、为什么」看 **第十部分 §18 / §19**。

---

# 第一部分　工程基线（BASELINE）

> 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-BASELINE.md`

采集时间：2026-12-07 22:51 ~ 23:05（全量单测一次复跑见 §8）
采集方式：`git` / `gradlew` / 直接读源码文件，**未引用任何历史报告结论**

---

### 1. 仓库与工作区

| 项 | 实测值 | 证据 |
|---|---|---|
| 仓库路径 | `C:/qingji-git/QingJi-Android-phase2` | `pwd` |
| 当前分支 | `feature/health-platform-v3` | `git branch --show-current` |
| 当前 HEAD | `dbc8b3b docs(health): backfill final head sha into implementation and testing reports` | `git log -1` |
| 工作区状态 | **干净**（`git status --short` 无输出） | `git status --short` |
| 未提交改动 | 无 | 同上 |
| 远端配置 | 存在 `origin`，本工单**未推送**（见报告 §Git） | — |

> 工单要求「工作区干净则新建 `feature/health-agent-v6`」。当前工作区干净，分支从 `dbc8b3b` 切出。

---

### 2. 版本与构建配置

| 项 | 实测值 | 来源 |
|---|---|---|
| versionName | `1.4.7` | `app/build.gradle.kts:126` |
| versionCode | `147` | `app/build.gradle.kts:125` |
| compileSdk | `36` | `app/build.gradle.kts:44` |
| minSdk | `26` | `app/build.gradle.kts:50` |
| targetSdk | `35` | `app/build.gradle.kts:51` |
| AGP | `8.9.1` | `gradle/libs.versions.toml:8` |
| Kotlin | `2.0.21` | `gradle/libs.versions.toml:9` |
| KSP | `2.0.21-1.0.28` | `gradle/libs.versions.toml:10` |
| Compose BOM | `2024.12.01` | `gradle/libs.versions.toml:14` |
| Gradle | `8.11.1`（腾讯镜像分发） | `gradle/wrapper/gradle-wrapper.properties` |
| JDK | Temurin `21.0.9` | `java -version` |
| Room | `2.6.1` | `gradle/libs.versions.toml:16` |
| OkHttp | `4.12.0` | `gradle/libs.versions.toml:23` |
| 数据库版本 | `27` | `AppDatabase.kt:191` |
| app 模块声明依赖 | 39 条 | `grep -c` `app/build.gradle.kts` |
| 主代码规模 | 446 个 `.kt`，约 4.39 MB 源码 | `find`/`wc` |
| 测试文件数 | 214 个 `.kt`（`app/src/test`） | `find` |
| 现有正式包 | `轻记-v1.4.7-147-健康数据增量同步-正式版.apk`，20,488,381 B，SHA-256 `9375d9f7…cdf1d` | `sha256sum` |

#### 2.1 依赖解析策略（对本工单有直接影响）

`settings.gradle.kts` 使用 `RepositoriesMode.FAIL_ON_PROJECT_REPOS`，仓库顺序为：

```
maven.aliyun.com/repository/google → public → repo.huaweicloud.com → google() → mavenCentral()
```

**实测**：`ai.koog` 在阿里云 public 镜像下返回空目录（`curl` 404/空），`com.google.adk` 同样不在阿里云镜像。两者都必须走 `mavenCentral()` 直连，或另配镜像。
→ 结论：引入这两个框架会让**中国网络环境下的首次构建**依赖对 Maven Central 的直连能力，这是「普通 Android 手机可用」之外的第二个可用性风险（构建期，非运行期）。

---

### 3. 现有构建健康度

| 项 | 结果 |
|---|---|
| `assembleDebug` | 通过（本轮 `spike` 壳工程与主工程分别验证，主工程本工单未改依赖） |
| `assembleRelease` | 通过（2026-12-07 22:35 产出正式包，签名 `CN=QingJi`） |
| 全量单测 | 1416 / 0 failures / 0 errors / 0 skipped（本工单结束前复跑，见 `QJ-HEALTH-AGENT-V6.0-TEST-REPORT.md`） |
| CI | **无 CI 配置**（仓库内无 `.github/workflows`、无 Jenkinsfile） |

---

### 4. 现有 AI 代码规模（真实统计）

`app/src/main/java/com/qingji/app/ai/` 共 **26 个文件、约 2,900 行**：

| 文件 | 行数 | 职责 |
|---|---|---|
| `tools/ReadonlyTools.kt` | 720 | 9 个只读工具（本地确定性聚合） |
| `agent/QingJiAgent.kt` | 351 | 工具调用循环、去重、上限、流式 |
| `proposal/ProposalManager.kt` | 337 | 提案状态机、幂等、CAS、审计 |
| `memory/MemoryManager.kt` | 283 | 长期记忆规则层 |
| `health/HealthContextProvider.kt` | 164 | 按问题选层的健康上下文（V3 新增） |
| `proposal/BusinessProposalExecutor.kt` | 130 | 饮水/睡眠/体重/日记/身体/断食/自律 7 类提案执行 |
| `nudge/NudgeManager.kt` | 129 | 主动提示 |
| `ToolExecutor.kt` | 118 | 并发/超时/参数校验 |
| `proposal/CustomExerciseProposalExecutors.kt` | 104 | 自定义动作 3 类 |
| `agent/ContextBuilder.kt` | 97 | 上下文最小化 |
| `agent/AgentModels.kt` | 86 | 请求/结果/可信度标签 |
| 其余 15 个文件 | ≤81 | 解析、过滤、隐私、计划建议、训练 |

模型层 `data/remote/ai/` 共 8 个文件，其中 `OpenAiCompatibleProvider.kt` 单文件 **26,756 字节**，是唯一的 Provider 实现。

---

### 5. 与工单假设的差异（必须纠正的先验）

工单 §D1 提到旧系统「无论用户问什么都先查食物库」。**现状不成立**：

- `AiIntentRouter.route()`（`domain/ai/AiIntentRouter.kt`）对 `CHAT` 返回空工具集；
- `QingJiAgent` 只把 `request.allowedToolNames` 白名单内的工具交给模型（`QingJiAgent.kt:109-112`）；
- `ContextBuilder` 对空工具集显式写入「当前没有可用工具；只能基于已给上下文回答」。

→ 这一点在 V4.1 已修。本工单不应把「重复修复已修问题」算作工作量，也不应据此判定架构落后。

---

### 6. 环境限制（真机/设备）

| 项 | 实测 |
|---|---|
| `adb devices` | **空**（无连接设备） |
| 可用 Android 平台 | `android-35`、`android-36`（`android-37.0` 本工单已按需下载，见运行记录） |
| 结论 | 一切设备相关结论只能标「未验证」，不得写成已通过 |

---

### 7. 基线结论（供后续阶段引用）

1. 工程本身健康：能编译、能出包、1416 单测通过。
2. AI 侧不是「一穷二白」：已有真实工具循环、Provider 抽象、能力声明、提案 CAS 状态机、记忆可信度体系。**可复用资产远大于待替换资产。**
3. 真正的结构性缺口只有四个，本工单据此设计（详见 `AGENT-AUDIT`）：
   - 意图是**单域早退**的正则链，跨域问题必然只查一个域；
   - 编排逻辑长在 `AiChatViewModel`（1,144 行）里，UI 与业务不可分割、不可单测；
   - 没有**任务级**持久化与恢复（提案级有，任务级没有）；
   - 执行进度是**假状态**：`stageLabel` 只在开始时写死一句 `"已收到，正在理解需求"`。

---

# 第二部分　现有 AI 架构审计（AGENT-AUDIT）

> 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-AGENT-AUDIT.md`

审计对象：`app/src/main/java/com/qingji/app/ai/**`、`data/remote/ai/**`、`domain/ai/**`、`ui/viewmodel/AiChatViewModel.kt`
原则：只写读到的代码事实，不引用旧报告；结论标【事实】/【判断】

---

### 1. 真实调用链（逐跳）

```
AiChatScreen
  └─ AiChatViewModel.send()                                    [ui/viewmodel, 1144 行]
       ├─ recordIntentText()   「记一笔」直接跳记录页，不耗 AI 额度
       ├─ store.appendUserMessage()                             先落库再请求（幂等靠 clientMessageId）
       ├─ MemoryManager.captureExplicit()                        仅「记住…」句首才写记忆
       ├─ runner(question, context)  ┌──────────────────────────┐
       │                              │ runDefaultStreaming()    │
       │                              │   ├─ AiIntentRouter.route()     正则单域早退
       │                              │   ├─ MemoryManager.retrieve()   按任务选类别、≤6 条/≤500 字
       │                              │   ├─ HealthContextProvider.build()  按问题选 6 层
       │                              │   ├─ ContextBuilder.build()     system+工具清单+摘要
       │                              │   └─ QingJiAgent.runStreaming()
       │                              │        ├─ provider.stream()    SSE
       │                              │        ├─ tools 仅 readOnly 白名单
       │                              │        ├─ ToolExecutor.execute() 并发 1、超时 10s
       │                              │        └─ 循环回传 tool_result，≤4 轮
       │                              └──────────────────────────┘
       ├─ AiActionCardGenerator.generate() / clarification()      本地候选卡判定
       ├─ AiFoodAnalysisCardBuilder.build()                       饮食复盘卡（本地装配数字）
       ├─ store.appendAssistantMessage()                          落库
       ├─ maybeCreateProposal()                                   → ProposalManager.createProposal
       └─ maybeCreateActionCard()
```

【事实】`QingJiAgent` 只有 351 行，却是**真的**工具循环：`for (round in 1..maxRounds)` → 模型返回 toolCalls → 本机执行 → 结果回灌 → 再问模型，直到模型给纯文本。

---

### 2. 工单 A2 十问，逐条回答

| # | 问题 | 结论 | 代码证据 |
|---|---|---|---|
| 1 | 是否存在独立工具调用循环 | **存在**，非伪实现 | `QingJiAgent.kt:123-190`；上限 4 轮 / 单轮 5 / 总 10（`AgentRequest`） |
| 2 | 意图判断是否依赖大量 Regex | **是，且是单域早退** | `AiIntentRouter.kt` 全文 125 行，14 条 `Regex(...)` 顺序 `if`，第一个命中即 `return` |
| 3 | 是否存在重复工具调用 | **有防护**：callId 去重 + 参数指纹去重 | `QingJiAgent.kt:226-253`；指纹 = `name|canonicalJson` |
| 4 | 是否能够正确取消请求 | **能**，但只停协程、不清中间态 | `AiChatViewModel.cancel()` → `job.cancel()` + 写「已取消」气泡 |
| 5 | 是否能够处理中断和恢复 | **任务级不能**；提案级能 | 全仓库无 `AgentTask`/`Checkpoint`/`TaskManager`（grep 零命中）；`ProposalManager.recoverExecuting()/reconcile()` 只覆盖提案 |
| 6 | 模型输出与工具结果是否严格区分 | **是** | `TrustLabel{FACT,CALCULATED,INFERRED,UNKNOWN,SUGGESTION}`；工具结果 JSON 带 `source:"FACT"`+`dataRange`；`AgentResponseParser.parse(hasToolEvidence)` |
| 7 | 是否能展示真实执行进度 | **不能，当前是假状态** | `stageLabel` 全仓库只有 4 处出现（1 处声明 + 3 处赋值），唯一「进行中」文案是发送时写死的 `"已收到，正在理解需求"`（`AiChatViewModel.kt:777`），此后不再更新 |
| 8 | 是否存在直接 DAO 写入入口 | **AI 包内没有**（grep `dao().insert/update` 零命中） | 写入只经 `ProposalExecutor` → Repository |
| 9 | ProposalManager 是否覆盖所有业务写 | **覆盖 16 类**，但不是工单列的全部 | 见 §4；缺 `HEALTH_GOAL_UPDATE`、`TRAINING_PLAN_UPDATE` |
| 10 | 模型 Provider 是否真正可替换 | **接口可替换，实现只有一个** | `interface AiProvider`（generate/stream/testConnection/capabilities）；唯一实现 `OpenAiCompatibleProvider`（26.7 KB）；在 3 处 `= OpenAiCompatibleProvider()` 硬默认构造 |

---

### 3. 结构性问题（本工单真正要动的）

#### 3.1 意图单域早退 → 跨域问题必然「只查一个域」【事实 + 判断】

`AiIntentRouter.route()` 命中第一个正则就 `return`。实测语义：

| 用户问题 | 命中分支 | 实际可查 |
|---|---|---|
| 「最近体重下降慢，是不是训练量不够？」 | `体重` → `DATA_QUERY`，工具 `{get_body_metrics}` | 只有体重，**查不到饮食和训练** |
| 「睡眠不好是不是影响训练」 | `睡` → 只有 `{get_health_report}` | 无训练数据 |
| 「今天状态怎么样」 | 全部不命中 → `CHAT` | 无工具（这条是对的） |

→ 工单 §B4 场景 3（跨领域健康分析）**当前架构做不到**，不是提示词问题，是路由把域锁死了。

#### 3.2 编排长在 ViewModel 里【事实】

`AiChatViewModel` 1,144 行，同时承担：UI 状态、会话持久化、意图路由、记忆采集、Agent 调用、候选卡生成、提案创建、错误文案。
后果：
- 编排逻辑**无法脱离 Android 框架单测**（现有 AI 测试只能测 `AiIntentRouter`/`ToolExecutor`/`Agent` 等纯类）；
- 任何编排改动都要动 1144 行的文件，回归面大；
- 「任务」这个概念在代码里不存在，只有一个 `job: Job?`。

#### 3.3 没有任务级状态【事实】

断网/进程被杀后：用户消息已落库，assistant 气泡永远 `pending`，重启后无任何恢复或终结逻辑。提案层有 `recoverExecuting`，但那只处理「已经开始执行」的提案，不处理「正在问模型」的任务。

#### 3.4 进度是编的【事实】

UI 有 `stageLabel` 字段、有 `AiChatScreen.kt:291` 的展示位，但生产者只写了一句话。等于「有进度条的壳，没有进度」。

#### 3.5 Provider 层缺路由【事实】

有 `AiProviderCapabilities`（chat/streaming/toolCalling/jsonSchema/imageInput/audioInput + `VisionCapabilityStatus`），设计是对的；
但没有：多 Provider 注册表、按任务选 Provider、失败降级、能力探测缓存复用、按次成本记录（只有 `TokenUsage` 透传）。
`AiConfig` 已支持**多服务多行**（`provider/baseUrl/textModel/visionModel/enabled`），即「配置层支持多模型，调用层不会自动选」。

---

### 4. 提案体系现状（G 阶段不用重造）

`ProposalManager` 已具备工单 §G 要求的全部要素：

| 要素 | 现状 |
|---|---|
| 幂等键 | `SHA-256(id|proposalType|targetTable|targetRecordId|baseVersion|afterJson)` |
| CAS 版本检查 | `versionMatches()`：新建类 `baseVersion==0` 放行，更新类严格相等 |
| 事务 | `mainDb.withTransaction { executor.execute() + markFinished + insertOperationLog }` |
| 失败隔离 | 事务内抛错 → 事务回滚 → **FAILED 写在事务外**（注释明确写了原因） |
| 崩溃恢复 | `recoverExecuting(10min)` + `alreadyExecuted()` 判定真假成功 |
| 对账 | `reconcile()`：主库权威 → AI 库展示，单向 |
| 过期 | TTL 24h，过期置 `EXPIRED` |
| 状态机 | PENDING / EXECUTING / EXECUTED / REJECTED / IGNORED / STALE / FAILED / EXPIRED |

已注册 16 种提案类型：

```
FOOD_LOG_ADD · CUSTOM_FOOD_ADD · WATER_ADD · SLEEP_RECORD_CREATE · WEIGHT_LOG_ADD
DIARY_ADD · BODY_MEASURE_ADD · FASTING_SET · SELF_DISCIPLINE_CHECKIN
TRAINING_PLAN_CREATE · TRAINING_RECORD_CREATE · PLAN_ACTIVATE · PLAN_DEACTIVATE · PLAN_DELETE
CUSTOM_STRENGTH_EXERCISE_ADD · CUSTOM_CARDIO_EXERCISE_ADD · CUSTOM_CARDIO_MET_UPDATE
```

**缺口（不得伪造）**：工单 §G 点名的 `HEALTH_GOAL_UPDATE`、`TRAINING_PLAN_UPDATE` **没有对应执行器**。本轮**不新建**这两个执行器——目标表 CAS 语义未确认，草率加会破坏现有计划数据。

---

### 5. 可复用资产清单（明确保留，不做重构）

| 资产 | 位置 | 保留理由 |
|---|---|---|
| `QingJiAgent` 工具循环 | `ai/agent` | 已满足多轮/去重/上限/流式，替换成本 > 收益 |
| `ToolRegistry` + `readOnly` 白名单 | `ai/` | 是「Agent 不许写库」的**机制保障**，不是约定 |
| `ToolExecutor` | `ai/` | 并发/超时/参数校验齐备 |
| 9 个只读工具 | `ai/tools/ReadonlyTools.kt` | 本地确定性聚合，`source=FACT` + `dataRange` |
| `ProposalManager` + 16 执行器 | `ai/proposal` | 见 §4 |
| `MemoryManager` | `ai/memory` | 可信度分级、只认显式「记住」、注入上限 |
| `HealthContextProvider` | `ai/health` | 按问题选 6 层（V3 新增） |
| `AiProviderCapabilities` | `data/remote/ai` | 能力声明，正是 ModelGateway 要的基础 |
| `TrustLabel` / `AgentResponseParser` | `ai/agent` | 防「模型把猜测当事实」 |
| `domain/` 计算器 40+ 个 | `domain/` | 营养/体重/训练/睡眠/周报全是本地算，模型不参与 |

---

### 6. 审计结论

1. 现有 Agent **不是错的地基**，是**缺了三块承重墙**：多域意图、任务状态、真实事件。
2. 工单里「旧 Agent 可能积累了大量成熟逻辑」的判断是**对的**——实测有约 2,900 行可直接复用。
3. 因此 V6 的正确做法不是「换 Runtime」，而是：
   - 补 `HealthOrchestrator`（多域意图 + 上下文规划 + 工具授权）；
   - 补 `AgentEvent`（真实事件流，替代假 `stageLabel`）；
   - 补 `AgentTask`（任务持久化 + 恢复）；
   - 补 `ModelGateway`（多 Provider 路由/降级/能力复用）；
   - **保留** AgentRuntime 自研实现（见 `RUNTIME-COMPARISON` 的实测结论）。

---

# 第三部分　健康业务域审计（DOMAIN-AUDIT）

> 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-DOMAIN-AUDIT.md`

审计方式：读 `data/local/entity/**`、`data/repository/**`、`domain/**`、`ai/tools/ReadonlyTools.kt`
判定口径：**已实现** = 有表 + 有写入路径 + 有读取路径；**部分** = 三缺一；**缺失** = 无表或无路径

---

### 0. 总览

数据库共 **60+ 张表**（`grep tableName` 实测），7 个 Repository：

`QingJiRepository`（饮食/体重/饮水/日记/画像）· `TrainingRepository` · `SleepRepository` · `HealthRepository` · `DailyHealthRepository` · `ExternalHealthRepository`（V3 新增）· `SelfDisciplineRepository`

领域计算器 **40+ 个**（`domain/*.kt`），包括 `NutritionCalculator`、`BodyAnalysisEngine`、`BodyMetricsCalculator`、`TrainingAnalysisEngine`、`SleepScoreCalculator`、`WeightForecastCalculator`、`WeeklySummaryCalculator`、`DailyHealthAggregator`、`HealthReportBuilder`。

**这是本工单最大的好消息：健康领域「算什么」已经写好了，缺的只是「Agent 怎么问」。**

---

### 1. 逐模块判定

| 模块 | 状态 | 真实实现证据 | 可直接复用 | 有 Agent 只读工具 | 需 DB 迁移 |
|---|---|---|---|---|---|
| 用户画像 | **已实现** | `user_profile` 单行表：gender/birthday/heightCm/startWeight/targetWeight/activityLevel/dailyKcalGoal/蛋白-碳水-脂肪-纤维-钠-钙目标/waterGoalMl/unit | 是 | **无**（画像只隐式进 prompt） | 否 |
| 饮食 | **已实现** | `food_log`(date, mealType, foodName, grams, kcal, P/C/F) + `NutritionCalculator` + `MealRules` + `FoodDayGrouping` | 是 | 是：`get_today_summary`、`get_daily_nutrition` | 否 |
| 食物库 | **已实现（很重）** | `food_entity`/`food_catalog`/`food_composition`/`nutrition_sample`/`brand`/`brand_dish_*`/`takeaway_*`/`user_food`/`food_favorite`/`food_search_history` + `FoodMatchingEngine` | 是 | 部分：只有 `get_exercise_library`，**没有食物库查询工具** | 否 |
| 图片识别 | **已实现** | `AiRecognitionParser` + `AiRecognitionSanitizer` + `RecognitionRequestBuilder` + `AiProvider.testVisionConnection` + `VisionCapabilityStatus` + `AiSaveGate` | 是 | 不适用 | 否 |
| 运动（力量/有氧） | **已实现** | `workout_session`/`workout_exercise`/`workout_cardio_detail`/`exercise_log`/`exercise_preset` + `ExerciseRecordType`（显式区分力量/有氧） | 是 | 是：`get_training_history`、`analyze_training` | 否 |
| 训练计划 | **已实现** | `training_plan`(version 列)/`training_plan_day`/`plan_exercise`/`training_plan_template` + CAS（`casSetActiveForProposal` 等） | 是 | 是：`get_training_plan`、`suggest_plan_change` | 否 |
| 睡眠 | **已实现** | `sleep_record`(date, startTime, endTime, durationMinutes, sourceType, externalId) + `SleepScoreCalculator` | 是 | **无独立睡眠工具**（只能在 `get_health_report` 里间接拿） | 否 |
| 饮水 | **已实现** | `water_log`(date, ml) + `WaterQuickAdd` + 目标在 `user_profile.waterGoalMl` | 是 | 部分：`get_today_summary` 只给当天 ml | 否 |
| 体重 | **已实现** | `weight_log`(date 唯一索引, weightKg, bodyFat) + `BodyMetricsCalculator` + `WeightForecastCalculator` | 是 | 是：`get_body_metrics`（含 BMI/体脂/围度/趋势/完整性） | 否 |
| 健康数据（HC） | **已实现（V3）** | `external_health_record` + `health_connect_daily_snapshot` + `health_connect_sync_log` + `health_connect_sync_record` + `health_connect_sync_state` | 是 | **无工具**（V3 走 prompt 注入 `HealthContextProvider`） | 否（V3 已迁移到 27） |
| AI 记忆 | **已实现** | `ai_memory` + `MemoryManager`（USER_FACT / INFERRED 分级、只认显式「记住」、注入 ≤6 条/≤500 字） | 是 | 不适用 | 否 |
| 健康报告 | **已实现** | `HealthReportBuilder` + `daily_health_summary` + `WeeklySummaryCalculator` | 是 | 是：`get_health_report` | 否 |
| 自律/断食 | 已实现（非本工单范围） | `self_discipline_*` 6 表 + `fasting_log` | 是 | 提案有，工具无 | 否 |

---

### 2. 只读工具的真实覆盖缺口

现有 **9 个**工具，与 12 个业务域的对照：

| 业务域 | 工具 | 缺口 |
|---|---|---|
| 饮食 | `get_today_summary` / `get_daily_nutrition` | — |
| 训练 | `get_training_history` / `analyze_training` / `get_training_plan` | — |
| 体重 | `get_body_metrics` | — |
| 报告 | `get_health_report` | — |
| 动作库 | `get_exercise_library` | — |
| **睡眠** | — | 无 `get_sleep_summary` |
| **饮水** | 仅今日合计 | 无 `get_water_detail`（时间分布/目标完成率） |
| **画像** | — | 无 `get_health_profile`（目标/偏好/限制） |
| **食物库** | — | 无 `search_food_library`（回答「这个能吃吗」要查库） |
| **外部健康数据** | — | 无 `get_external_health`（HC 数据只能进 prompt，模型不能主动加查） |

→ 这 5 个工具是本工单要补的（第 E 阶段），全部是**只读**，不碰写入安全。

---

### 3. 训练计划更新的真实缺口（对应工单 §G）

工单要求 `TRAINING_PLAN_UPDATE` 提案。**现状没有**：

- `ProposalManager` 已注册的计划类提案只有 `TRAINING_PLAN_CREATE` / `PLAN_ACTIVATE` / `PLAN_DEACTIVATE` / `PLAN_DELETE`；
- 计划内容编辑（改动作/组数/重量）当前走 UI 直接编辑（`PlanDayBatchCopier`/`PlanToDraftMapper` 等），**没有提案执行器**；
- `training_plan.version` 列存在且在 CAS 里使用，因此**技术上可做**，但需要新的 `PlanUpdateProposalExecutor` + 精确定义 afterJson schema。

→ 本轮判断：**不做**。理由：改计划的 CAS 语义要与 UI 编辑路径对齐（UI 是否递增 version 需确认），一旦做错会让用户计划被 Agent 悄悄改掉。列为下一阶段。

同理 `HEALTH_GOAL_UPDATE`（改目标）：`user_profile` 无 version 列，做 CAS 要加列 = 数据库迁移 28。本轮**不做**，记入风险。

---

### 4. 结论

1. **业务层不需要重构**：12 个域全部有真实表与真实读写路径，40+ 计算器在本地算，模型不参与数字。
2. 缺口集中在**Agent 侧的读取面**（5 个只读工具）与**计划/目标的提案执行器**（2 类，需 schema 设计与迁移，故本轮不做）。
3. 所有新增工具都应遵循现有契约：`readOnly=true`、返回 `source + dataRange + trustLegend`、数字来自 domain 计算器。

---

# 第四部分　旧架构 → 目标架构映射（MIGRATION-MAP）

> 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-MIGRATION-MAP.md`

原则：**能留的留、能包的不改、必须换的才换**。没有任何一项是「因为想重构」而动的。

---

### 1. 保留（不改一行）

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

### 2. 新增（不改旧代码结构）

| 新文件 | 位置 | 作用 |
|---|---|---|
| `ModelGateway.kt` | `ai/model/` | 能力声明 / 任务需求 / 路由 / 冷却降级（纯 Kotlin） |
| `HealthIntent.kt` | `ai/orchestrator/` | 多域意图解析（不早退） |
| `AgentEvent.kt` | `ai/event/` | 真实执行事件 + UI 一行摘要 |
| `AgentTaskManager.kt` | `ai/task/` | 任务生命周期、幂等开始、崩溃收尾 |
| `AiAgentTaskEntity.kt` | `data/local/ai/` | 任务表 + DAO（**独立 AI 库 v5**） |
| `GetSleepSummaryTool` / `GetWaterSummaryTool` / `GetHealthProfileTool` | `ai/tools/ReadonlyTools.kt` 内 | 补 3 个只读工具（睡眠/饮水/画像） |

---

### 3. 修改（最小切口，逐条可审）

| 文件 | 改了什么 | 影响面 |
|---|---|---|
| `ai/agent/QingJiAgent.kt` | 加可选 `onEvent` 参数；在规划、工具开始/结束、完成处发事件；流式首帧发 `Streaming` | 既有调用方与测试不传即零变化 |
| `data/local/ai/AiDatabase.kt` | v4 → v5，新增 `MIGRATION_4_5`（只 CREATE 一表三索引），注册 `aiAgentTaskDao()` | 只影响 `qingji_ai.db`，**不碰主业务库** |
| `ai/tools/ReadonlyTools.kt` | 工厂增加可选 `sleepRepository`；注册 3 个新工具 | 不传 sleep 仓库时不注册睡眠工具 |
| `ui/viewmodel/AiChatViewModel.kt` | ①工具工厂传睡眠仓库；②`QingJiAgent` 注入 `onEvent`；③新增 `taskManager`/`currentTask`/`onAgentEvent`/`finishTask`；④`send()` 开始时建任务、结束/取消/失败时收尾；⑤`init` 收尾残留任务；⑥跨域问题时并集工具白名单 | 唯一有行为变化的文件，改动集中在「观测 + 授权」，不改回答生成链路 |

---

### 4. 明确「不做」的替换

| 工单提到 | 本轮决定 | 原因 |
|---|---|---|
| 用 Koog / ADK 替换 Agent Runtime | **不替换** | 见 `RUNTIME-COMPARISON`：Koog 在本工具链下编不过；ADK 需 compileSdk37+AGP/Gradle 升级且强带 Room 2.8.4、appsearch、opentelemetry |
| 删除旧 `AiIntentRouter` | **不删** | 它仍在为提示词层提供 `type` 与域规则；删了要重做提示词兼容 |
| 重建 Room 主库 | **不动** | 主库仍是 v27；任务表放独立 AI 库 |
| 把体重/饮食写入改成 Agent 直写 | **不做** | 现有提案 CAS 是安全底线 |
| 新建 `HEALTH_GOAL_UPDATE` / `TRAINING_PLAN_UPDATE` 执行器 | **不做** | `user_profile` 无 version 列（要加列=迁移 28）；计划更新需与 UI 编辑路径的 version 语义对齐，草率做会改坏用户计划 |
| 端侧本地大模型作为主通道 | **不做** | LiteRT-LM 实测 +71.6 MB，ML Kit 依赖设备内置 Gemini Nano，国内主流机型没有 |

---

### 5. 风险与回滚

| 风险 | 缓解 | 回滚 |
|---|---|---|
| AI 库 v5 迁移失败 | 只 CREATE 表 + 索引，不改老表；Robolectric 4 例覆盖 | App 打不开 AI 页面；可回滚 APK |
| 跨域白名单扩大导致多查数据 | 只在「多域 / 分析」时并集；纯聊天保持空工具 | 去掉 `allowedTools` 并集两行即可 |
| 事件回调影响主链路 | `taskManager == null`（测试或注入 store）时全部短路；事件处理全部 `runCatching` | 删 `onEvent` 参数即恢复原行为 |
| 任务表增长 | `prune(7 天)` | — |

---

# 第五部分　Agent Runtime 双方案实测对比（RUNTIME-COMPARISON）

> 原文：`docs/audit/QJ-HEALTH-AGENT-V6.0-RUNTIME-COMPARISON.md`

验证工程：`spike/agent-runtime/`（独立 Gradle 工程，未 include 到主工程，主工程零改动）
验证方式：**真实依赖 + 真实编译 + 真实打包**，不使用 README 结论
验证时间：2026-12-07 22:53 ~ 23:20
基线环境：AGP 8.9.1 / Kotlin 2.0.21 / Gradle 8.11.1 / compileSdk 36 / minSdk 26 / JDK 21

---

### 1. 实测结果总表（每条都有构建日志支撑）

| 探针 | 依赖坐标 | 结果 | 失败点 | APK 体积 | 相对基线 |
|---|---|---|---|---|---|
| **基线 none** | 无 | ✅ 成功 | — | 874,589 B | — |
| **Koog** | `ai.koog:koog-agents:1.4.0` | ❌ 在 Kotlin 2.0.21 下**编不过**；升 Kotlin 2.3.10 后 ✅ | 38 个模块 `metadata is 2.3.0, expected 2.0.0` | 9,135,443 B（Kotlin 2.3.10） | **+8.26 MB（+945%）** |
| **Google ADK core** | `com.google.adk:google-adk-kotlin-core:2.0.0` | ✅（需 4 处工具链升级） | 见 §2.2 | 24,072,396 B | **+23.2 MB（+2653%）** |
| **ADK + LiteRT-LM** | `google-adk-kotlin-litertlm-android:2.0.0` | ✅ 编译通过 | — | 72,459,423 B | **+71.6 MB** |
| **ADK + ML Kit** | `google-adk-kotlin-mlkit-android:2.0.0-beta` | ✅ 编译通过（须用 `-android` 后缀） | 无后缀坐标在仓库不存在 | ≈26.4 MB | **+25.5 MB** |
| **LangChain4j** | `dev.langchain4j:langchain4j:1.0.0` | ✅ 编译通过 | — | 2,562,052 B | +1.69 MB |

> 体积口径：debug、未混淆、单探针 clean 构建。绝对值不重要，**相对基线的增量**才是判断依据（主工程 release 现为 20.5 MB）。

---

### 2. 关键失败与修复的逐条记录

#### 2.1 Koog：卡在 Kotlin 编译器版本，不是卡在 Android

```
e: agents-core_release.kotlin_module Module was compiled with an incompatible version of Kotlin.
   The binary version of its metadata is 2.3.0, expected version is 2.0.0.
```
同时报错的还有 `ktor-client-core`、`ktor-client-content-negotiation`、`okio-jvm`（metadata 2.2.0）、`prompt-executor-*`、`agents-features-*` 等 30 余个模块。

**升到 Kotlin 2.3.10 后第一个新错**：
```
e: build.gradle.kts:32:9: Using 'jvmTarget: String' is an error.
   Please migrate to the compilerOptions DSL.
```
→ 说明 Koog 1.x 的引入**同时要求**：Kotlin 2.3 + 构建脚本 DSL 迁移。
→ 对主工程意味着：Kotlin 2.0.21 → 2.3.x、KSP `2.0.21-1.0.28` → 对应 2.3 版本、Compose Compiler 插件跟着换、446 个主代码文件全量重编译。这是**整条工具链升级**，不是"加一行依赖"。

**依赖面（POM 实测）**：`ktor-client-okhttp-jvm`、`prompt-executor-{bedrock,anthropic,ollama,openai}-client`、`agents-features-{trace,memory,opentelemetry,snapshot}`、`rag-base`、`embeddings-llm`……
一个只用"工具循环 + 流式"的手机 App，要连带亚马逊 Bedrock、Anthropic、Ollama 的客户端全部打进包。

#### 2.2 Google ADK：连续 4 道门槛，每道都必须动主工程

| 顺序 | 报错 | 含义 |
|---|---|---|
| 1 | `Dependency 'google-adk-kotlin-core-android:2.0.0' requires ... compile against version 37 or later` | 必须 `compileSdk = 37` |
| 2 | `Minimum supported Gradle version is 8.13. Current version is 8.11.1`（AGP 8.9.1 不支持 37，换 AGP 8.13.2 后） | 必须 Gradle ≥ 8.13 |
| 3 | `3 files found with path 'META-INF/INDEX.LIST'`（google-auth-library-oauth2-http / api-common / google-auth-library-credentials） | 必须加 `packaging.resources.excludes` |
| 4 | `Could not find com.google.adk:google-adk-kotlin-mlkit:2.0.0-beta` | 部分模块**只发布 `-android` 变体**，坐标必须写全 |

全部满足后编译通过，Kotlin **2.0.21 可用**（这点与 Koog 不同，是 ADK 的优势）。

**依赖面（POM 实测）**：`google-genai-kotlin-android`、`google-auth-library-oauth2-http`、`room-runtime:2.8.4` + `room-ktx:2.8.4`、`appsearch` + `appsearch-local-storage`、`snakeyaml`、`opentelemetry-api`、`kotlinx-coroutines-guava`、`kxml2`。

两个致命冲突点：
- ADK 强带 **Room 2.8.4**，主工程是 **Room 2.6.1**。Room 大版本升级会牵动 KSP、编译器与全部 DAO 校验；
- ADK 强带 **appsearch**（系统级全文检索）与 **opentelemetry**，对一个本地健康 App 是纯负担。

#### 2.3 本地模型三条路线必须分开看（工单 §B2 特别提醒）

| 路线 | 产物 | 实测 | 中国大陆可用性 |
|---|---|---|---|
| LiteRT-LM | `google-adk-kotlin-litertlm-android` | 可编译，**+71.6 MB** | 模型需自行分发，不依赖 Google 云；但体积与首次加载不可接受 |
| ML Kit Gemini Nano | `google-adk-kotlin-mlkit-android` | 可编译，+25.5 MB | **依赖设备内置 Gemini Nano**（Pixel / 部分新机），国内主流机型基本没有 |
| Firebase AI | 未纳入本轮（需 Firebase 项目 + 网络） | 未验证 | 中国大陆**不可用**，不能作默认通道 |

→ 结论：三者不能混为一谈。**本地模型在普通国产手机上目前不具备作为 Agent 主通道的条件**，只能做降级辅助。

#### 2.4 镜像可用性（构建期风险）

`ai.koog` 与 `com.google.adk` 在阿里云 public 镜像下**均返回空**（实测 `curl`），必须走 `mavenCentral()` 直连。
主工程 `settings.gradle.kts` 用的是镜像优先 + 官方兜底，因此引入这两个框架会让**首次构建**变成"必须能连上 Maven Central"。

---

### 3. 评分（工单给定权重，1~5 分）

| 对比项 | 权重 | 现有自研 | Koog 1.4.0 | Google ADK 2.0.0 | LangChain4j 1.0.0 |
|---|---|---|---|---|---|
| Android 兼容 | 20% | **5**（零新增依赖） | 2（须 Kotlin 2.3 全链升级） | 3（须 compileSdk37+AGP+Gradle+Kotlin 2.1+） | 3（可编译，JVM 优先） |
| 多模型兼容 | 20% | 4（OpenAI 兼容协议已覆盖 DeepSeek/Qwen/GLM/Kimi） | **5** | 4（官方 openai 集成 + genai） | 4 |
| Agent 编排能力 | 15% | 3（有循环，无快照/子图） | **5** | **5** | 4 |
| 稳定性与恢复 | 15% | 3（任务级缺失，本轮补） | 4（snapshot 特性） | 4 | 3 |
| 普通设备性能 | 10% | **5** | 3（+8.26 MB，ktor 全家桶） | 1（+23.2 MB，appsearch/oauth/otel） | 3 |
| Room 与持久化 | 10% | **5**（Room 2.6.1 自控） | 3 | 2（强带 Room 2.8.4，与主工程冲突） | 2 |
| 长期维护成本 | 10% | 4（2,900 行自有代码，可控） | 3（版本迭代快，紧跟最新 Kotlin） | 3（2.0 刚发布，API 演进中） | 3 |
| **加权总分** | 100% | **4.10** | **3.65** | **3.35** | **3.25** |

计算过程（自研）：`5×.2 + 4×.2 + 3×.15 + 3×.15 + 5×.1 + 5×.1 + 4×.1 = 1.00+0.80+0.45+0.45+0.50+0.50+0.40 = 4.10`

---

### 4. 最终选型

> **不引入第三方 Agent Runtime。保留并加强现有自研 Runtime。**

理由（按工单 §B6 的裁决规则「差距不明显时优先依赖更少、Android 更稳、对 Google 服务依赖更低」逐条对齐）：

1. **依赖更少**：自研 0 个新运行时依赖；Koog 带 38+ 模块、ADK 带 20+（含 Room 大版本冲突）。
2. **Android 更稳**：自研已在本工程 147 个版本、20.5 MB 包里跑过；Koog 需整链升 Kotlin，ADK 需升 compileSdk/AGP/Gradle。
3. **对 Google 服务依赖最低**：ADK 的默认推理侧是 GenAI/Gemini，国内不可用；自研走 OpenAI 兼容协议，DeepSeek/Qwen 直接能用。
4. **不满足最低条件的方案不得强行选择**：Koog 在**当前工具链**下无法编译，属于硬阻塞；ADK 可编译但四项升级全部超出"允许重构范围"。

#### 4.1 但这不是"什么都不改"

Koog / ADK 值得抄的是**架构概念**，不是依赖包。本轮按此补齐自研运行时：

| 借鉴点 | 来源 | 本轮落地 |
|---|---|---|
| 事件驱动的执行过程（EventHandler） | Koog `agents-features-event-handler` | `AgentEvent` 密封类 + `QingJiAgent` 真实事件回调 |
| 快照/检查点 | Koog `agents-features-snapshot` | `ai_agent_task` 表持久化任务与步骤 |
| 多 Provider 路由与降级 | Koog `MultiLLMPromptExecutor` | `ModelGateway` / `ModelRouter` |
| 显式能力声明 | 现有 `AiProviderCapabilities`（已领先） | 扩展为 `ModelCapabilities` + 任务需求匹配 |
| 取消/恢复语义 | 两家都有 | `AgentTask` 状态机 + 恢复不重复执行 |

#### 4.2 明确的复核条件（什么情况下应该重新评估）

- 主工程计划升到 Kotlin 2.3+ 时（例如为了 Compose 新特性），Koog 的迁移成本会**大幅下降**，届时应重跑本验证工程；
- ADK 若发布不再强依赖 appsearch/opentelemetry 且兼容 Room 2.6.x 的精简产物，可重新评估；
- 若未来需要真正的多 Agent 协作（例如"营养师 Agent + 教练 Agent 会诊"），Koog 的图编排价值才会超过成本。

---

### 5. 未验证项（如实标注）

| 项 | 原因 |
|---|---|
| Koog / ADK 在真机上的运行内存、首 Token 延迟 | 无连接设备（`adb devices` 为空） |
| ADK 与 Gemini / Firebase AI 的真实连通 | 中国大陆不可达，且本轮不引入 Google 云 |
| LiteRT-LM 实际推理速度与耗电 | 需下载模型（GB 级）与真机，未做 |
| ML Kit Gemini Nano 真机可用性 | 本机无 Nano 设备 |
| 流式工具调用在 Koog/ADK 下的行为差异 | 未写调用代码（仅验证构建与体积） |

以上任何一项都**没有**用推断代替实测写成"通过"。

---

# 第六部分　最终架构（FINAL-ARCHITECTURE）

> 原文：`docs/architecture/QJ-HEALTH-AGENT-V6.0-FINAL-ARCHITECTURE.md`

前置结论（来自实测，不是设想）：
- 第三方 Agent Runtime 在本工程当前工具链下**不可用或不划算**（见 `RUNTIME-COMPARISON`）；
- 现有自研 Runtime（约 2,900 行）已具备工具循环、去重、上限、流式、取消；
- 真正缺的是 **多域意图 / 任务状态 / 真实事件 / 模型路由** 四块。

因此 V6 的架构不是「换地基」，而是**在现有地基上补四面承重墙**。

---

### 1. 分层（目标态）

```
┌─────────────────────────────────────────────────────────────┐
│ UI 层（Compose）                                             │
│  AiChatScreen · HealthDataCenterScreen · ActionCard          │
│  只读 uiState，只发用户意图；不碰 DAO、不拼 prompt            │
└───────────────▲─────────────────────────────────────────────┘
                │ AgentEvent（真实事件 → 一行摘要）
┌───────────────┴─────────────────────────────────────────────┐
│ 编排层 ai/orchestrator                                       │
│  HealthIntentResolver：多域意图（不早退）                     │
│  产出：domains / kind / tools / requiresProposal / evidence   │
└───────────────▲─────────────────────────────────────────────┘
                │ HealthIntent
┌───────────────┴─────────────────────────────────────────────┐
│ 任务层 ai/task                                               │
│  AgentTaskManager：开始 / 记录真实步骤 / 结束 / 崩溃收尾       │
│  存储：独立 AI 库 ai_agent_task（v5），不进主业务库            │
└───────────────▲─────────────────────────────────────────────┘
                │ 状态推进
┌───────────────┴─────────────────────────────────────────────┐
│ 运行时 ai/agent（保留自研）                                   │
│  QingJiAgent：多轮工具循环 / callId+指纹去重 / 上限 / 流式     │
│  ToolRegistry(readOnly) · ToolExecutor(并发/超时/校验)        │
└───────────────▲─────────────────────────────────────────────┘
                │ AiRequest / AiResponse
┌───────────────┴─────────────────────────────────────────────┐
│ 模型层 ai/model + data/remote/ai                              │
│  ModelRouter：任务需求 → 候选链 → 降级 → 冷却                  │
│  AiProvider（现网唯一实现 OpenAiCompatibleProvider）           │
└───────────────▲─────────────────────────────────────────────┘
                │
┌───────────────┴─────────────────────────────────────────────┐
│ 领域层 domain/**（40+ 计算器，全本地确定性计算）               │
│  Nutrition / Body / Training / Sleep / Weekly / HealthReport  │
└───────────────▲─────────────────────────────────────────────┘
                │ 只读工具返回 source + dataRange
┌───────────────┴─────────────────────────────────────────────┐
│ 数据层 data/local（主业务库 v27，本轮零迁移）                  │
│  + 写入安全闸门 ai/proposal（16 类执行器 + CAS + 幂等 + 审计） │
└─────────────────────────────────────────────────────────────┘
```

---

### 2. 一次问答的真实链路（V6 之后）

```
用户：最近体重下降慢，是不是训练量不够？
  │
  ├─ HealthIntentResolver.resolve()
  │    domains = {WEIGHT, TRAINING_PLAN}      ← 不再只取第一个
  │    kind = ANALYSIS                        ← 命中「是不是/原因」
  │    tools = {get_body_metrics, get_training_plan, suggest_plan_change, get_health_report}
  │    evidence = [体重, 训练量]                ← 可解释
  │
  ├─ AgentTaskManager.start()  → ai_agent_task(RUNNING, domains="WEIGHT,TRAINING_PLAN")
  │
  ├─ QingJiAgent
  │    ├─ event: Planned(tools=4)
  │    ├─ 模型要求 get_body_metrics → event: ToolStarted/Completed（真实耗时）
  │    ├─ 模型要求 get_training_plan → event: ToolStarted/Completed
  │    └─ 模型给纯文本 → event: Streaming → Completed
  │
  ├─ UI 状态行：正在读取：体重与身体数据 → 正在读取：训练计划 → 正在整理结论
  │   （全部来自真实事件，不是写死文案）
  │
  └─ 若模型建议改计划 → ActionCard → ProposalManager.createProposal
       → 用户确认 → Executor → 事务 → 审计（既有链路，未改动）
```

---

### 3. 已实现 / 未实现（如实）

| 层 | 状态 |
|---|---|
| 多域意图 | ✅ 已实现并接线（`AiChatViewModel.agentRequest` 跨域时并集工具白名单） |
| 真实事件 | ✅ 已实现并接线（`QingJiAgent.onEvent` → `stageLabel` + 任务表） |
| 任务持久化 | ✅ 表 + 迁移 + 生命周期已实现；启动收尾已接线 |
| 模型路由 | ⚠️ **已实现未接线**（见 `MODEL-GATEWAY.md` §3 的接线前置条件） |
| 只读工具 | ✅ 从 9 个扩到 12 个（新增睡眠/饮水/画像） |
| 领域服务 | ⚠️ 未新建「NutritionService 等空壳」；改为工具直接调既有计算器（见 `HEALTH-DOMAIN.md`） |
| 图片链路 | 未改动（现状可用，改它不在本轮风险预算内） |
| 提案执行器 | 未新增类型（`HEALTH_GOAL_UPDATE` / `TRAINING_PLAN_UPDATE` 说明见 `MIGRATION-MAP` §4） |

---

### 4. 为什么不引入第三个「层」中间件

工单提到 LangChain4j。它的定位是 JVM 侧 LLM 编排库，实测可编译（+1.69 MB），但：
- 它的核心价值（Chain / Retriever / Memory）与现有 `ProposalManager` + `MemoryManager` 重叠；
- 引入后会出现两套记忆、两套工具调用协议，反而增加不一致风险；
- 本轮不引入，`RUNTIME-COMPARISON` 里给了复核条件。

---

### 5. 架构不变式（后续迭代必须守住）

1. **Agent 永远拿不到写工具**：`ToolRegistry` 只注册 `readOnly=true` 的工具，`QingJiAgent` 与 `ToolExecutor` 双重拒绝非只读工具。
2. **业务写入只有一条路**：ActionCard → 用户确认 → `ProposalManager` → `ProposalExecutor` → 事务 → 审计。
3. **数字来自本地**：营养、BMI、训练量、睡眠时长全部由 `domain/**` 计算；模型只解释。
4. **没数据就说没数据**：工具返回 `source` + `dataRange`，缺失标 `UNKNOWN`，禁止推测填充。
5. **事件必须真实**：`AgentEvent` 只由宿主在执行点发出，模型输出不参与生成事件。
6. **观察设施不阻塞主链路**：任务表写入失败不影响回答（全部 `runCatching`）。

---

# 第七部分　ModelGateway 设计（MODEL-GATEWAY）

> 原文：`docs/architecture/QJ-HEALTH-AGENT-V6.0-MODEL-GATEWAY.md`

代码：`app/src/main/java/com/qingji/app/ai/model/ModelGateway.kt` + `ModelEndpoints.kt`
测试：`ModelRouterTest`（10 例）+ `ModelEndpointMapperTest`（3 例），全绿

---

### 1. 现状问题（代码事实）

| 问题 | 证据 |
|---|---|
| 只有一个 Provider 实现 | `OpenAiCompatibleProvider`（26.7 KB），在 3 处 `= OpenAiCompatibleProvider()` 硬默认构造 |
| 一次请求只用一个配置 | `AiChatViewModel.runDefaultStreaming` → `repo.ensureAiAvailable(date)` 取当前启用行 |
| 失败没有降级 | 抛 `AiError` 就到顶，用户看到报错 |
| 能力声明存在但没用于选路 | `AiProviderCapabilities`（chat/streaming/toolCalling/streamingToolCalling/jsonSchema/imageInput/audioInput + `VisionCapabilityStatus`）定义齐备，但调用方不读 |
| 多配置只是「多行数据」 | `AiConfig` 支持多行（id/displayName/provider/baseUrl/textModel/visionModel/enabled），运行时只取一行 |

---

### 2. 设计

#### 2.1 用「任务需求」而不是厂商名选模型

```kotlin
enum class ModelRequirement { TEXT, STREAMING, TOOL_CALLING, JSON_OUTPUT, IMAGE_INPUT }

ModelRouter.CHAT_WITH_TOOLS  // 健康问答：必须能发工具调用，否则数据只能靠猜
ModelRouter.PLAIN_CHAT       // 纯聊天：弱模型也能答，省成本
ModelRouter.VISION           // 看图：必须真能读图
```

理由：健康问答的答案必须来自工具（本地数据），所以「支持工具调用」是硬门槛，不能靠「这个模型听说挺强」。

#### 2.2 能力必须实测，不许猜

```kotlin
ModelCapabilities(text, streaming, toolCalling, jsonOutput, imageInput, verifiedAt)
companion object { UNKNOWN = 只有 text 可试; TEXT_ONLY = 能聊能流式，不会工具/看图 }
```

`ModelEndpointMapper.from(config, capabilities, hasKey)`：
- `imageInput` 只有 `VisionCapabilityStatus.SUPPORTED` 才算 true；
- `enabled = config.enabled && hasKey`（没 key 的配置不参与排序）；
- `verifiedAt = 0` 表示「这份能力还没被验证过」。

#### 2.3 路由与降级

排序：`未冷却 > priority 升序 > configId 升序`（最后一项保证结果稳定可测）。

`RouteDecision` 只有两种，且失败必带原因：

| reason | 何时 | 给用户看的话 |
|---|---|---|
| `NO_ENDPOINT` | 一条配置都没有 | 还没有配置任何模型服务 |
| `ALL_DISABLED` | 有配置但全关 | 所有模型服务都处于关闭状态 |
| `MISSING_KEY` | 启用但都没填 key | 已启用的模型服务都没有填写 API Key |
| `MISSING_CAPABILITY` | 能力不够（会列出缺哪几项） | 没有模型满足本次任务要求（工具调用）；当前配置缺少：工具调用 |
| `ALL_COOLING_DOWN` | 全在冷却 | 全部可用模型刚刚连续失败，已进入冷却 |

冷却：`EndpointHealthTracker`（内存，阈值 2 次，冷却 5 分钟），成功一次清零。
**不落库**：进程重启后重新探测是合理的，把冷却状态持久化反而会让坏配置一直不可用。

---

### 3. 接线状态：**已就绪，未接入主链路**（如实说明）

为什么没接：

1. `AiProviderCapabilities` 的 `toolCalling` / `streaming` / `jsonSchema` **默认 false**，只有连接测试跑过才会变 true。
2. 现在没有「能力探测结果持久化」的地方：`testConnection` 的结果没有落到 `AiConfig` 或独立表。
3. 如果此时把 Router 接进主链路，绝大多数用户（从没点过「测试连接」）会被判成「不支持工具调用」→ 工具被禁用 → **健康问答直接退化**。

这是一个会比现状更糟的改动，所以本轮**不接**。

接线的前置条件（下一阶段，按顺序做）：

| 步骤 | 内容 | 风险 |
|---|---|---|
| 1 | AI 库加 `ai_model_capability` 表（configId, capability, verifiedAt） | 低（只加表，v6） |
| 2 | `testConnection` / `testVisionConnection` 成功后写能力 | 低 |
| 3 | `AiChatViewModel` 用 `ModelRouter.route()` 决定候选链，按序尝试，失败 `report(false)` | 中（要动发送链路） |
| 4 | 设置页展示「当前模型能做什么」，让用户看得见 | 低 |

本轮已交付 1 的前置件（纯函数映射 + 13 例测试），接线本身留到下一阶段，**不写成已完成**。

---

### 4. 密钥安全（现状 + 约束）

| 项 | 现状 |
|---|---|
| Key 存储 | `repo.getApiKeyFor(config.id)`，不进源码；本仓库无硬编码 Key（`grep` 无 `sk-` 常量） |
| Key 打印 | 日志只打错误码与模型名；`AgentResult` 只带 `providerId/modelId/taskType` |
| 共享发行 | **客户端内置 Key 永远不等于服务端保护**。本项目的定位是「用户自己填自己的 Key」，因此不内置任何厂商 Key |
| 代理模式 | 未实现（工单列为可选）。若未来要做，必须放在服务端，且客户端仍不内置长期密钥 |

---

### 5. 国内 / 海外 / 本地三种模式的实际状态

| 模式 | 状态 | 说明 |
|---|---|---|
| 国内云模型 | ✅ 可用 | 只要兼容 OpenAI 协议（DeepSeek / 通义 / 智谱 / Kimi / 硅基流动），现有 Provider 就能调；`AiConfig.provider` 已有这些预设字符串 |
| 海外云模型 | ✅ 可用（需网络） | 同上，OpenAI 协议；**不作为默认通道**（中国大陆不可达） |
| 本地模型 | ❌ 未接入 | 实测 LiteRT-LM +71.6 MB、ML Kit 依赖设备内置 Gemini Nano；普通国产机不具备条件。降级策略：本地不可用时全部走云，业务不受影响 |
| 自动降级 | ⚠️ 未接线 | 见 §3 |

> 「可用」指协议兼容与代码路径存在；**没有**用真实 Key 在本轮跑过一次真实调用（无可用 Key），所以不写「已验证调用成功」。

---

# 第八部分　健康领域引擎（HEALTH-DOMAIN）

> 原文：`docs/architecture/QJ-HEALTH-AGENT-V6.0-HEALTH-DOMAIN.md`

工单 §E 要求「让轻记具备真正的健康管理专业能力，而不是把所有计算交给大模型」。

审计结论（详见 `DOMAIN-AUDIT`）：**这件事已经做了一大半**——40+ 个本地计算器覆盖了营养、体重、训练、睡眠、周报。真正缺的是「Agent 能不能读到」。

所以本阶段做的是**把已有的确定性计算接到模型手上**，而不是再造一套 Service 壳。

---

### 1. 已有能力（不改，直接被工具调用）

| 领域 | 计算器 | 工具入口 |
|---|---|---|
| 营养 | `NutritionCalculator` / `FoodNutritionCalculator` / `NutritionMatch` | `get_today_summary` / `get_daily_nutrition` |
| 体重身体 | `BodyAnalysisEngine` / `BodyMetricsCalculator` / `WeightForecastCalculator` | `get_body_metrics` |
| 训练 | `TrainingAnalysisEngine` / `WorkoutCalorieCalculator` / `ExerciseLedgerCalculator` | `get_training_history` / `analyze_training` |
| 训练计划 | `PlanToDraftMapper` / `PlanVersionConflictException`（CAS） | `get_training_plan` / `suggest_plan_change` |
| 睡眠 | `SleepScoreCalculator` | **本轮新增** `get_sleep_summary` |
| 饮水 | `WaterQuickAdd` | **本轮新增** `get_water_summary` |
| 画像 | —（`user_profile` 直接读） | **本轮新增** `get_health_profile` |
| 报告 | `HealthReportBuilder` / `WeeklySummaryCalculator` | `get_health_report` |

---

### 2. 新增的三个工具（本轮唯一新增的领域能力）

#### 2.1 `get_sleep_summary`

| 项 | 实现 |
|---|---|
| 入参 | `days`（7~90） |
| 计算 | 按 `date` 分组累加 `durationMinutes + napMinutes`；**只对有记录的日子求平均** |
| 明确不做的 | 不推测深睡/浅睡/REM（`sleep_record` 表根本没这些字段，无设备数据时不存在） |
| 缺失处理 | 无记录 → `source=UNKNOWN` + note「不要推测睡眠质量或深浅睡」 |
| 附带 | 最近一晚明细（时长/质量是否填写/夜醒次数/午睡/来源） |

#### 2.2 `get_water_summary`

| 项 | 实现 |
|---|---|
| 计算 | 逐日总量、平均、达标天数（目标取 `user_profile.waterGoalMl`） |
| 缺失处理 | 无记录 → `source=UNKNOWN`；目标为 0 时 `goalMl=null` 而不是编一个默认值 |
| 口径 | 「再喝」是增量，历史 `water_log` 已是最终值，不重复累加 |

#### 2.3 `get_health_profile`

| 项 | 实现 |
|---|---|
| 内容 | 性别/年龄（由生日算）/身高/起始与目标体重/活动水平/热量与三大营养素目标/饮水目标/单位 |
| 纪律 | `source=FACT`，note 写明「用户自己设置的值，不是推断」；没填过 → `UNKNOWN` + 不要假设 |

---

### 3. 为什么不建 `NutritionService` / `ExerciseService` 这些类

工单 §E 列了 7 个 Service。本轮**没有**建，理由：

1. 它们要做的计算，`domain/**` 已经在做，而且是纯函数、有单测。再包一层 Service 只会多一层转发，没有新逻辑。
2. 真正需要「服务」的地方是**跨域综合分析**（`HealthInsightService`）。而跨域分析在 V6 的做法是：
   意图解析给多个域的工具 → 模型分别取数 → 本地汇总 → 模型解释。
   如果把跨域判断写死进一个 Service，反而会退化成「固定模板」，与「按问题选上下文」冲突。
3. 工单自己也写了「不要一开始设计过度复杂的多 Agent 系统，采用一个主 Agent + 领域服务 + 工具模块」。
   当前形态就是「一个主 Agent + 12 个只读工具 + 40 个计算器」，符合这条。

如果后续确实需要 `HealthInsightService`，它应该只承担一件事：**把多域工具结果按固定结构组装成「事实 / 计算 / 不确定 / 建议」四段**，而不是重新算数。这件事目前由提示词层的 `OUTPUT_SCHEMA` 与 `TrustLabel` 承担。

---

### 4. 跨域分析的产出结构（工单 §E7 要求）

工单要求输出包含：观察到的事实、数据时间范围、计算指标、可能原因、不确定性、建议、是否需要进一步数据。

现状：`TrustLabel{FACT, CALCULATED, INFERRED, UNKNOWN, SUGGESTION}` + 工具返回 `source`/`dataRange` + `AiPromptLayers.OUTPUT_SCHEMA` 共同约束。**没有新增结构体**，因为现有 `AgentConclusion(text, trust, dataRange)` 已经能表达前三项，其余由提示词约束。

诚实说明：**没有**做「结构化校验器」去拒绝不合规输出（例如缺 dataRange 就报错）。当前是提示词约束 + `AgentResponseParser` 兜底，属于软约束。列为下一阶段风险。

---

### 5. 健康安全边界（代码层可验证的部分）

| 规则 | 落地位置 |
|---|---|
| 不做医疗诊断 | `AiPromptLayers.CORE_SYSTEM` 明确禁止；工具不返回诊断性结论 |
| 数据不足要说不足 | `insufficientData` / `source=UNKNOWN` / note 文案 |
| 不极端节食建议 | 提示词约束（软约束，未做数值闸门） |
| 数字不许模型自己算 | 全部工具返回本地计算结果；`note` 说明口径 |

---

# 第九部分　安全与可靠性（SECURITY）

> 原文：`docs/architecture/QJ-HEALTH-AGENT-V6.0-SECURITY.md`

本文只写**能在代码里指出来**的约束。凡是"靠提示词保证"的，都标「软约束」。

---

### 1. 写入安全（硬约束，代码强制）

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

### 2. 本轮新增代码的安全影响

| 新增 | 风险 | 控制 |
|---|---|---|
| `AgentEvent` | 无（只读观测） | 事件只在宿主执行点发出，模型无法生成 |
| `ai_agent_task` 表 | 隐私：存了用户问题原文（截断 500 字） | 只存问题、不存回答、不存工具返回内容；仅本机；7 天清理 |
| `AgentTaskManager` | 写库失败可能影响主链路 | 全部调用点 `runCatching`，失败即跳过 |
| 多域工具白名单并集 | 可能多查数据 | 只在「多域 / 分析」时并集；纯聊天仍是空工具集 |
| 3 个新只读工具 | 暴露更多个人数据给模型 | 都是用户自己的健康数据，且是新问题需要的最小集合；无身份/位置信息 |

---

### 3. 隐私与最小必要

| 项 | 现状 |
|---|---|
| 数据出网范围 | 只有本地组装后的摘要（工具 JSON / 上下文摘要），不传原始表、不传全部历史 |
| 上下文上限 | `ContextBuilder` 摘要 1200 字、问题 4000 字；记忆 ≤6 条/≤500 字 |
| 图片 | base64 只在单次请求内使用，不落库、不进日志（`pendingImageBase64`） |
| 健康数据 | V3 的 `HealthContextProvider` 按问题选 6 层，`null` 表示本次不需要 |
| 日志 | 只打错误码/模型名/任务类型，不打 Key、不打消息正文 |

---

### 4. 密钥

| 项 | 现状 |
|---|---|
| 硬编码 | 无（无 `sk-` 常量、无内置厂商 Key） |
| 存储 | 由 `repo.getApiKeyFor(id)` 管理，不进 Git |
| 日志 | 不打印 |
| 共享发行 | **客户端内置 Key ≠ 服务端保护**；本项目定位是用户自填 Key，因此不内置 |
| 服务端代理 | 未实现（可选方案，工单允许） |

---

### 5. 软约束（必须如实标注：靠提示词，不是代码闸门）

| 规则 | 为什么是软约束 |
|---|---|
| 不做医疗诊断 | 提示词禁止 + 输出 schema；没有医学规则库做拦截 |
| 不建议极端节食 | 没有「热量下限」数值校验；用户若要求极端目标，模型可能顺从 |
| 不编造睡眠质量 | 工具层没有阶段数据可编，但模型仍可能用自然语言描述「深睡」——**未做后置校验** |
| 结构化输出校验 | `AgentResponseParser` 只做解析兜底，不拒绝缺 `dataRange` 的结论 |

这三条是本轮明确**没有**做完的部分，列在实施报告的「未完成/风险」里。

---

### 6. 可靠性

| 场景 | 现状 |
|---|---|
| 模型超时 | `AiConfig.timeoutSec` + `ToolExecutor` 单工具 10s 超时 |
| Provider 不可用 | 抛 `AiError.ModelUnavailable`，UI 显示可读原因 |
| 工具失败 | 单个工具失败不影响其他（`ToolExecutor` 按 callId 返回） |
| 用户取消 | `job.cancel()` + 任务标 `CANCELLED` |
| 进程被杀 | 启动 `recoverInterrupted()` 把 RUNNING 标 `INTERRUPTED`，UI 可提示重试；**不自动重放**（避免重复扣费/重复请求） |
| 后台任务 | 沿用 WorkManager 既有链路（每日/每周），本轮未改 |

---

# 第十部分　实施报告（IMPLEMENTATION-REPORT）

> 原文：`docs/reports/QJ-HEALTH-AGENT-V6.0-IMPLEMENTATION-REPORT.md`

执行时间：2026-12-07 22:51 ~ 2026-12-08 00:05
执行方式：审计 → 实测验证 → 选型 → 设计 → 实施 → 测试 → 交付（未中途等待确认）

---

### 1. 原始工程基线

| 项 | 值 |
|---|---|
| 仓库 | `C:/qingji-git/QingJi-Android-phase2` |
| 起点分支 / HEAD | `feature/health-platform-v3` / `dbc8b3b` |
| 工作区 | 干净 |
| 版本 | versionName `1.4.7` / versionCode `147` / targetSdk 35 / minSdk 26 / compileSdk 36 |
| 工具链 | AGP 8.9.1 / Kotlin 2.0.21 / KSP 2.0.21-1.0.28 / Compose BOM 2024.12.01 / Gradle 8.11.1 / JDK 21 |
| 主库 | Room v27，60+ 表 |
| AI 库 | Room v4（`qingji_ai.db`） |
| 单测基线 | 1416 / 0 / 0 / 0 |
| 真机 | `adb devices` 为空 |

详见 `docs/audit/QJ-HEALTH-AGENT-V6.0-BASELINE.md`。

---

### 2. 当前架构问题（审计结论，逐条有代码证据）

1. **意图单域早退**：`AiIntentRouter` 14 条正则顺序 `if`，命中即 `return`。实测「最近体重下降慢，是不是训练量不够」只拿到 `get_body_metrics`，训练与饮食永远查不到 → 工单场景 3 在当前架构下不可能成立。
2. **编排长在 UI**：`AiChatViewModel` 1,144 行，UI 状态 + 会话持久化 + 意图 + 记忆 + Agent 调用 + 候选卡 + 提案创建混在一起，编排无法脱离 Android 单测。
3. **没有任务级状态**：全仓库无 `AgentTask`/`Checkpoint`；断网或进程被杀后 assistant 气泡永远 `pending`。
4. **进度是假的**：`stageLabel` 全仓库仅 4 处出现（1 处声明 + 3 处赋值），唯一"进行中"文案是发送时写死的 `"已收到，正在理解需求"`。
5. **Provider 无路由**：`AiProviderCapabilities` 定义齐备但调用方不读；3 处硬构造 `OpenAiCompatibleProvider()`；失败无降级。
6. **只读工具覆盖不全**：9 个工具缺睡眠、饮水明细、健康画像、食物库、外部健康数据。

**同时确认的好消息**：`QingJiAgent`（工具循环/去重/上限/流式/取消）、`ProposalManager`（幂等/CAS/事务/审计/恢复）、`MemoryManager`（可信度分级）、40+ 领域计算器全部可用，**约 2,900 行 AI 代码不需要重写**。

---

### 3. 最终 Runtime 选择

**不引入第三方 Agent Runtime，保留并加强自研 Runtime。**

| | 自研 | Koog 1.4.0 | ADK 2.0.0 | LangChain4j 1.0.0 |
|---|---|---|---|---|
| 当前工具链能否编译 | ✅ | ❌（Kotlin 2.0.21 下 30 余个模块 metadata 2.3.0 不兼容） | ⚠️（需 compileSdk 37 + AGP 8.13 + Gradle 8.13 + packaging excludes） | ✅ |
| 包体积增量（debug） | 0 | **+8.26 MB** | **+23.2 MB** | +1.69 MB |
| 加权得分 | **4.10** | 3.65 | 3.35 | 3.25 |

证据与逐条失败日志见 `docs/audit/QJ-HEALTH-AGENT-V6.0-RUNTIME-COMPARISON.md`。

---

### 4. 选择依据

1. **硬阻塞**：Koog 在 Kotlin 2.0.21 下直接编不过（不是配置问题）；升 Kotlin 2.3 会连带 KSP、Compose 编译器、446 个源文件全量重编译，并触发 `kotlinOptions.jvmTarget` DSL 报错。
2. **依赖冲突**：ADK 强带 Room **2.8.4**（主工程 2.6.1）、appsearch、opentelemetry、google-auth-library、snakeyaml。
3. **地域**：ADK 默认推理侧是 GenAI/Gemini，中国大陆不可用；自研走 OpenAI 兼容协议，DeepSeek/通义/智谱/Kimi 直接可用。
4. **体量**：一个 20.5 MB 的 App 为了"工具循环"多吃 8~23 MB，普通设备不划算。
5. 工单裁决规则："差距不明显时优先依赖更少、Android 更稳、对 Google 服务依赖更低"——三条全部指向自研。

---

### 5. 国内外模型接入结果

| 模式 | 结论 | 说明 |
|---|---|---|
| 国内云 | ✅ 代码路径可用 | 现有 `OpenAiCompatibleProvider` 即 OpenAI 协议，`AiConfig.provider` 已预设 deepseek/qwen/doubao/kimi/glm/siliconflow |
| 海外云 | ✅ 代码路径可用 | 同一实现，改 baseUrl/model 即可；**不作默认通道** |
| 本地模型 | ❌ 未接入 | LiteRT-LM 实测 +71.6 MB；ML Kit 依赖设备内置 Gemini Nano（国内主流机型无）；Firebase AI 国内不可达 |
| 真实调用验证 | ❌ **未做** | 本轮无可用 API Key，未发起任何真实模型调用。不写"已连通" |

---

### 6. 本地模型验证结果

| 路线 | 编译 | 体积 | 可用性判断 |
|---|---|---|---|
| LiteRT-LM（`google-adk-kotlin-litertlm-android:2.0.0`） | ✅ | +71.6 MB | 普通机不可接受；模型还要单独分发 |
| ML Kit Gemini Nano（`...-mlkit-android:2.0.0-beta`） | ✅（坐标必须带 `-android`） | +25.5 MB | 依赖设备内置 Nano，国内基本没有 |
| Firebase AI | 未验证 | — | 中国大陆不可用，不作为候选 |

结论：**端侧模型不作为 Agent 主通道**；降级策略是"本地不可用则全走云"，业务功能不受影响。

---

### 7. 健康领域能力完成情况

| 能力 | 状态 |
|---|---|
| 健康画像读取 | ✅ 新增 `get_health_profile`（性别/年龄/身高/目标/活动水平/营养目标，`source=FACT`） |
| 饮食分析 | ✅ 既有 `get_today_summary` / `get_daily_nutrition` |
| 运动分析 | ✅ 既有 `get_training_history` / `analyze_training` |
| 睡眠分析 | ✅ 新增 `get_sleep_summary`（不推测深浅睡） |
| 饮水分析 | ✅ 新增 `get_water_summary`（达标天数/平均，目标取画像） |
| 体重趋势 | ✅ 既有 `get_body_metrics`（BodyAnalysisEngine） |
| 跨域分析 | ✅ 意图层多域 + 综合报告工具；提示词层沿用既有 `OUTPUT_SCHEMA`/`TrustLabel` |
| 目标与计划管理 | ⚠️ 部分：计划有 create/activate/deactivate/delete；**无 update**；**无目标更新提案**（见 §18） |
| 周期性复盘 | ⚠️ 沿用既有 NudgeManager + 报告工具，本轮未改 |

---

### 8. ProposalManager 接入情况

**未改动一行**。审计确认其已满足工单 §G 要求：SHA-256 幂等键、CAS 版本校验、事务执行、审计台账、`recoverExecuting`、`reconcile`、TTL 过期、8 态状态机、16 类执行器。

本轮所有新增能力都是**只读**，不产生新的写入路径，因此不需要新执行器。

---

### 9. 数据库变化

| 库 | 变化 | 风险 |
|---|---|---|
| 主业务库 `qingji.db` | **无变化**，仍 v27 | 零 |
| AI 库 `qingji_ai.db` | v4 → **v5**：新增 `ai_agent_task` + 3 索引，`MIGRATION_4_5` 只 CREATE | 低（不动老表；4 例 Robolectric 覆盖） |

`app/schemas/com.qingji.app.data.local.ai.AiDatabase/5.json` 已随代码提交。

---

### 10. 新增文件

```
app/src/main/java/com/qingji/app/ai/model/ModelGateway.kt        模型能力/路由/冷却
app/src/main/java/com/qingji/app/ai/model/ModelEndpoints.kt      AiConfig → 端点映射
app/src/main/java/com/qingji/app/ai/orchestrator/HealthIntent.kt 多域意图解析
app/src/main/java/com/qingji/app/ai/event/AgentEvent.kt          真实执行事件
app/src/main/java/com/qingji/app/ai/task/AgentTaskManager.kt     任务生命周期
app/src/main/java/com/qingji/app/data/local/ai/AiAgentTaskEntity.kt  任务表 + DAO
spike/agent-runtime/**                                            隔离验证工程
docs/audit/*.md (5)  docs/architecture/*.md (4)  docs/reports/*.md (2)
```

### 11. 修改文件

```
ai/agent/QingJiAgent.kt            加 onEvent（默认 no-op）+ 4 处发事件
ai/tools/ReadonlyTools.kt          工厂加 sleepRepository + 3 个新工具
data/local/ai/AiDatabase.kt        v5 + MIGRATION_4_5 + aiAgentTaskDao()
ui/viewmodel/AiChatViewModel.kt    建任务/收尾/事件驱动状态行/跨域工具并集
```

### 12. 删除文件

**无**。没有删除任何旧代码、旧工具、旧提案执行器。

---

### 13. 测试命令

```bash
./gradlew :app:testDebugUnitTest                    # 全量单测
./gradlew :app:assembleDebug :app:assembleRelease    # 打包
# 阶段 B 探针（独立工程，不影响主工程）
./gradlew -p spike/agent-runtime :app:assembleDebug -Pprobe=koog
```

### 14. 测试结果

**1453 tests / 0 failures / 0 errors / 0 skipped**（224 个 suite，较基线 1416 增 37）
详见 `QJ-HEALTH-AGENT-V6.0-TEST-REPORT.md`。

### 15. 构建结果

| 项 | 结果 |
|---|---|
| assembleDebug | ✅ |
| assembleRelease | ✅ 20,504,765 B（基线 20,488,381，+16 KB） |
| 签名 | `CN=QingJi`，证书 SHA-256 `07a2adf2…457136`（与历史包一致） |
| 产物 | `安装包/轻记-v1.4.7-147-健康Agent架构V6-正式版.apk`，SHA-256 `d55e5a6e…45df745` |

### 16. Git 分支

`feature/health-agent-v6`（从 `dbc8b3b` 切出）

### 17. Commit SHA

| Commit | 内容 |
|---|---|
| `4c7a7d3` | docs(agent): 5 份审计 + 4 份架构 |
| `1607362` | chore(agent): 隔离验证工程（spike） |
| `a653ac7` | feat(agent): ModelGateway / 多域意图 / 真实事件 / 任务持久化 |
| `b1c1bec` | docs(agent): 实施报告与测试报告（交付时 HEAD） |
| 其后一笔 | 仅回填本行 SHA 的文档提交，无代码变更 |

**推送状态：未推送**（工单要求不擅自推送；`local.properties` 含 token 与签名口令）。未合并 main，未创建 Release。

---

### 18. 未完成内容（逐条说明，不修饰）

| 项 | 状态 | 原因 |
|---|---|---|
| ModelGateway 接入主链路 | ❌ 未接线 | `AiProviderCapabilities` 的工具/流式能力默认 false，且**能力探测结果没有持久化**；此时接线会让"从没点过测试连接"的用户被判成不支持工具 → 健康问答直接退化。前置条件与四步接线计划见 `MODEL-GATEWAY.md` §3 |
| `HEALTH_GOAL_UPDATE` 提案 | ❌ 未实现 | `user_profile` 无 version 列，做 CAS 需要加列=迁移 28；不做则等于放弃并发保护 |
| `TRAINING_PLAN_UPDATE` 提案 | ❌ 未实现 | 计划更新走 UI 直接编辑，version 递增语义未确认；Agent 侧草率接入有改坏用户计划的风险 |
| 食物库查询工具 | ❌ 未实现 | 需要新的 SQL + 多表（food/brand/takeaway）聚合，时间不够，宁缺毋滥 |
| 外部健康数据工具 | ❌ 未实现 | V3 走 prompt 注入（`HealthContextProvider`），改成工具要重做选层策略 |
| 结构化输出校验器 | ❌ 未实现 | 现在靠提示词 + `AgentResponseParser` 兜底，属软约束 |
| 真机验证 | ❌ 未做 | `adb devices` 为空 |
| 真实模型调用验证 | ❌ 未做 | 无可用 API Key |

### 19. 剩余风险

| 风险 | 影响 | 缓解 |
|---|---|---|
| AI 库 v5 迁移 | 升级后 AI 页面打不开 | 只 CREATE；4 例 Robolectric；可回滚 APK |
| 跨域工具并集导致多查 | 多耗 token | 只在多域/分析时并集；纯聊天仍空工具 |
| 规则关键词覆盖不全 | 某些问法仍单域 | `evidence` 可追溯；下一步可加"低置信度时先追问" |
| 任务表存问题原文 | 隐私 | 截断 500 字、仅本机、7 天清理 |
| 软约束型健康安全 | 模型可能越界表述 | 已在 SECURITY 文档标记；下一阶段做后置校验 |
| 未做真实模型调用 | 提示词与工具协议在真模型上的表现未知 | 需用户提供 Key 后跑一次端到端 |

### 20. 下一阶段建议（按收益/风险排序）

1. **能力探测持久化 + ModelGateway 接线**（4 步，见 `MODEL-GATEWAY.md` §3）——这是"多模型可切换"的最后一公里。
2. **真机端到端跑一遍**：问一句跨域问题，确认工具事件与状态行在真机上的表现。
3. **`TRAINING_PLAN_UPDATE` 提案**：先确认 UI 编辑路径的 version 语义，再写执行器。
4. **结构化输出校验**：拒绝缺 `dataRange` 或把 INFERRED 写成 FACT 的结论。
5. **结构化长期记忆→健康画像**：把用户明确设置的长期目标与 Agent 记忆打通（现在两者是分开的）。

---

# 第十一部分　测试报告（TEST-REPORT）

> 原文：`docs/reports/QJ-HEALTH-AGENT-V6.0-TEST-REPORT.md`

分支：`feature/health-agent-v6`　测试时间：2026-12-08 00:29
命令：`./gradlew :app:testDebugUnitTest`

---

### 1. 结论

| 项 | 结果 |
|---|---|
| 用例总数 | **1453** |
| 失败 | **0** |
| 错误 | **0** |
| 跳过 | **0** |
| Suite 数 | 224 |
| 基线对比 | 1416 → 1453（**+37**） |
| assembleDebug | ✅ |
| assembleRelease | ✅ |

---

### 2. 本轮新增用例（37 例，逐个说明它锁住了什么）

#### 2.1 `ModelRouterTest`（10 例）

| 用例 | 锁住的约束 |
|---|---|
| 没有任何端点时明确说没有配置 | 失败必须有原因，不能只说"失败" |
| 全部关闭与全部缺 key 要分开报 | 两种不可用不能混成一句 |
| 任务要工具调用时不会选只会聊天的模型 | 功能门槛生效；不支持的端点不进候选链 |
| 不满足能力时要说清缺哪几项 | UI 能提示"换个支持工具的模型" |
| 看图任务必须真有 visionModel | 声明 `imageInput=true` 但没有视觉模型名，仍然不算能看图 |
| 按优先级排序，同优先级按 id 稳定 | 结果可复现，便于测试与排查 |
| 连续失败达到阈值后进入冷却并排到后面 | 不会每次都先撞挂掉的服务 |
| 全部在冷却中时明确告知稍后再试 | 不假装还有可用模型 |
| 成功一次会清零失败计数 | 恢复后不能永远背着失败记录 |
| 没验证过的能力声明不会被当成支持 | `verifiedAt=0` 只算"可试文本"，不算"支持工具" |

#### 2.2 `ModelEndpointMapperTest`（3 例）

| 用例 | 锁住 |
|---|---|
| 未测过的视觉能力不会被当成支持 | `NOT_TESTED` ≠ `SUPPORTED` |
| 实测通过的视觉能力才写入端点 | 正向路径；`modelFor(IMAGE_INPUT)` 用 visionModel |
| 没填 key 的配置直接不可用 | 没 key 不参与排序 |

#### 2.3 `HealthIntentResolverTest`（10 例）

| 用例 | 锁住 |
|---|---|
| 纯聊天不查任何数据 | 工单场景 1 |
| 空问题按聊天处理，不抛异常 | 健壮性 |
| 单域查询只给该域工具 | 不多授权 |
| **体重下降慢是不是训练不够 必须同时拿到体重与训练** | 工单场景 3：旧路由在此必败 |
| **分析类问题不会退化成只查一个域** | 睡眠+减脂跨域 |
| 写操作要走提案，且工具仍然只有只读的 | 写入仍走提案 |
| 含糊的写操作先追问，不瞎猜 | 「帮我记一下」→ CLARIFY |
| 有待确认提案时的"改成"走原卡修改 | 不新建重复记录 |
| 没有待确认提案时"改成"不当成改卡 | 防误判 |
| 证据词可追溯 | 出问题能解释为什么走了这条分支 |

#### 2.4 `QingJiAgentEventTest`（3 例）

| 用例 | 锁住 |
|---|---|
| 工具执行会按真实顺序发出事件 | `Planned → ToolStarted → ToolCompleted → Completed`，且 `ToolStarted.uiLabel()` = 「正在读取：今日饮食与饮水」 |
| 没有工具调用时不会凭空发出工具事件 | **进度不能编**：没执行就没有工具事件 |
| 工具失败也会如实发出失败事件 | `ok=false` 且文案含「失败」 |

#### 2.5 `AgentTaskManagerTest`（7 例）

| 用例 | 锁住 |
|---|---|
| 开始任务记录真实域与工具数 | 状态从真实意图来 |
| 同一条用户消息重复开始不会产生两个任务 | 幂等（表上有唯一索引兜底） |
| 工具完成事件会让执行计数加一 | 计数不是摆设 |
| 结束任务写入状态与错误码 | FAILED + 原因可追 |
| 崩溃恢复把残留的 RUNNING 收尾成 INTERRUPTED | 不会永远转圈；且**不重放** |
| 待确认事件会记录提案 id | 任务与提案可关联 |
| 清理只删过旧任务 | 7 天保留策略生效 |

#### 2.6 `AiDatabaseMigration4To5Test`（4 例，Robolectric）

| 用例 | 锁住 |
|---|---|
| 迁移后新表与三个索引都存在 | 索引名与实体声明一致（Room 启动校验） |
| 迁移不动老表与老数据 | `ai_message` 数据仍在 |
| 新表可以插入并按 userMessageId 查回 | 默认值合法 |
| userMessageId 唯一索引真的能挡住重复 | 唯一约束真的生效（插入第二条抛错） |

---

### 3. 回归覆盖（原有 1416 例全绿）

重点关注了被改动文件相关的既有测试：

| 改动 | 相关既有测试 | 结果 |
|---|---|---|
| `QingJiAgent` 加 `onEvent` | `QingJiAgentTest`（工具循环/去重/上限/流式/取消） | ✅ 全绿（默认 no-op，零行为变化） |
| `ReadonlyTools` 加工具 | `ai/tools/*` 既有工具测试 | ✅ |
| `AiDatabase` v5 | 无既有 AI 库迁移测试（本轮新增 4 例） | ✅ |
| `AiChatViewModel` 加任务/事件 | `AiChatViewModel*`、`AiHistoryDate*` 等 | ✅ |
| `AiIntentRouter` 未改 | `AiIntentRouterTest`、`V21IntentRecognitionTest` | ✅ |

---

### 4. 未覆盖（如实列出）

| 场景 | 为什么没覆盖 |
|---|---|
| 真实模型调用（国内/海外） | 无可用 API Key |
| 真机上的事件刷新频率与 UI 表现 | `adb devices` 为空 |
| 进程被杀后的恢复 | 需要真机/模拟器杀进程，Robolectric 无法真实模拟 |
| ModelGateway 的降级链路 | 尚未接线，只有纯函数级测试 |
| 图片识别链路 | 本轮未改该链路 |
| 端侧模型运行 | 未接入 |

**没有**任何一项被写成"通过"。

---

### 5. 构建与产物校验

| 项 | 结果 |
|---|---|
| `assembleDebug` | BUILD SUCCESSFUL |
| `assembleRelease` | BUILD SUCCESSFUL，20,504,765 B |
| 签名校验 | `apksigner verify --print-certs`：`CN=QingJi, OU=QingJi, O=QingJi, L=Shanghai, ST=Shanghai, C=CN`，证书 SHA-256 `07a2adf268cbe8a6f8655db41437a950525570d32ee4ee9c6feba1bdf5457136` |
| 产物 SHA-256 | `d55e5a6efa0e84fc606db8c896d9f34341310142af04eef8c379eeb4545df745` |
| 体积变化 | 20,488,381 → 20,504,765（+16,384 B，新代码 + 新表无影响） |

---

### 6. 阶段 B 验证工程的可复现命令

```bash
# 需要 Gradle ≥ 8.13 与 compileSdk 37 才能跑 ADK 分支
cd <repo>
./gradlew -p spike/agent-runtime :app:assembleDebug -Pprobe=none     # 基线
./gradlew -p spike/agent-runtime :app:assembleDebug -Pprobe=koog     # 需先把 Kotlin 改成 2.3.10
./gradlew -p spike/agent-runtime :app:assembleDebug -Pprobe=adk      # 需 compileSdk 37 + AGP 8.13.2
```

实测体积：`none 874,589 / koog 9,135,443 / adk 24,072,396 / litertlm 72,459,423 / langchain4j 2,562,052`。

---

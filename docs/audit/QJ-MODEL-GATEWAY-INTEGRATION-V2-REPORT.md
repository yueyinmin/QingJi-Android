# QJ-MODEL-GATEWAY-INTEGRATION-V2 · 全量交付报告

> 本文档合并了原来的两份文档：接入前审计（Gate A）、交付报告。
> 执行时间：2026-12-17（本机 20:51–21:40 +0800）
> 工单：把食物文字/图片/多图/重新拆解接入现有 ModelGateway
> 承诺：**未执行 git commit / git push**（工作区保留全部改动，交用户验收后自行提交）

## 0. 状态总表

| 项 | 状态 | 说明 |
|---|---|---|
| Gate A 审计 | **PASS** | 见本文第 1 部分；审计阶段未修改任何业务代码 |
| 食物文字识别接入网关 | **PASS** | `recognizeText` → FOOD_TEXT，真实 HTTP 断言模型名 |
| 单图/多图识别接入网关 | **PASS** | `recognizeImage(s)` → FOOD_VISION，多图不丢图、一次请求 |
| 餐食重新拆解接入网关 | **PASS** | `refineMeal` → FOOD_TEXT |
| 内部重新识别接入网关 | **PASS** | `refineFoodRecognition` → FOOD_TEXT（`generateViaGateway`） |
| 模型能力按任务筛选 | **PASS** | FOOD_TEXT/FOOD_VISION 不含 TOOL_CALLING/STREAMING |
| 候选切换有限可控 | **PASS** | 首选 5xx → 备用成功，候选数即上限 |
| UNKNOWN ≠ UNSUPPORTED | **PASS** | 修复多模态端点把 verifiedAt 误标为 now 的缺陷 |
| 取消请求不切换 | **PASS（代码层）** | `CancellationException` 直接透传；端到端取消模拟 NOT RUN |
| 截断重试保留 | **PASS** | `recognizeWithOneProvider` / `generateWithTruncationRetry` 原逻辑未改 |
| 真实 HTTP 测试 | **PASS** | 6 项 MockWebServer + 真 Room + 真 ModelGateway |
| 全量单测 | **PASS** | 2079/0/0/0（327 suites） |
| assembleDebug | **PASS** | BUILD SUCCESSFUL |
| connectedDebugAndroidTest | **BLOCKED** | adb 无设备 |
| Room schema / Migration | **未变** | 主库 33 / AI 库 6，无新表新列 |

---

# 第一部分 · 接入前审计（Gate A）

## 1. Git 状态（实测）

| 项 | 值 |
|---|---|
| HEAD | `df50649e706bb393d3044d64ff01274fa62096d4`（`df50649`），与远程 main 一致 |
| origin/main | 同为 `df50649`，ahead 0 / behind 0 |
| 工作区 | 上一轮 `QJ-DEEP-AUDIT-REPAIR-V1` 的 15 个改动/新增**全部仍在**（未提交、未推送、未被替代） |
| 上一轮关键改动确认 | `AgentTaskManager.kt` / `AiAgentTaskEntity.kt` / `OpenAiCompatibleProvider.kt` / `QingJiRepository.kt` / 3 个 FakeDao 测试 / 2 个新增实现 + 3 个新增测试 + 合并后的全量报告均在 |

结论：从工作区现状继续，不重置、不覆盖。

## 2. 现有网关能力（可复用，不新建）

- `ai/model/ModelGateway.kt`
  - `CapabilityState`：UNKNOWN / SUPPORTED / UNSUPPORTED / TEMPORARILY_UNAVAILABLE
  - `ModelRequirement`：TEXT / STREAMING / TOOL_CALLING / JSON_OUTPUT / IMAGE_INPUT
  - `ModelEndpoint.modelFor(requirements)`、`missing()`、`temporarilyUnavailable()`
  - `route()` → `RouteDecision.Available(candidates)` / `.Unavailable(reason)`
  - `reportSuccess()` / `reportFailure()` / `reportUnsupported()`（落 `ModelCapabilityStore`）
  - 自带常量：`HEALTH_CHAT`、`VISION_CHAT`（均含 TOOL_CALLING，**食物识别不得使用**）
- `ai/model/ModelRouting.kt`：`ModelRouter`（能力筛选、冷却、优先级排序）、`ModelCapabilityStore`（SP 持久化）
- `ai/model/ModelEndpoints.kt`：`ModelEndpointMapper.from(...)`
- 现有接入样板：`AiChatViewModel.routePlan()` / `runDefault()`（第 1484–1585 行）——按"当前配置优先 + 候选链 + 可重试错误判断 + reportSuccess/reportFailure"逐候选执行

## 3. 食物识别真实调用链（审计结果）

| 入口 | 调用链 | 当前模型来源 | 网关 |
|---|---|---|---|
| `recognizeText` | `QingJiRepository.recognizeText` → `recognizeWithProvider` → `aiProvider.generate` | `requireAi()` 单一 `AiConfig`（当前激活配置） | **未经过** |
| `recognizeImage` | `recognizeImage(s)` → `recognizeWithProvider` → `aiProvider.generate` | 单一 config + `effectiveVisionModel()` | **未经过** |
| `recognizeImages`（多图） | 同上，多张 `AiContentPart.ImageBase64` 放一个 userMessage | 同上 | **未经过** |
| `refineMeal` | `QingJiRepository.refineMeal` → `refineFoodRecognition` → `generateWithTruncationRetry` → `aiProvider.generate` | `requireAi()` 单一 config | **未经过** |
| `refineFoodRecognition` | 同上（内部请求） | 单一 config | **未经过** |

细节：
- `recognizeWithProvider`（`:254`）自带 2 次尝试 + 截断时 maxTokens 翻倍（封顶 8192，glm 1024），保留必须不动
- `generateWithTruncationRetry`（`:349`）是 refine 链路的截断重试
- Repository 构造（`:73-87`）：`aiProvider: AiProvider = OpenAiCompatibleProvider()`，可注入；**无 gateway 注入点**，需新增可选构造参数（默认生产网关）以可测
- `requireAi(date)` 提供当前激活配置（额度/开关闸门），`getApiKeyFor(config.id)` 取 Key
- 连接测试与 `SpeechTranscriber`、`AiClient` 兼容门面按工单第 6 节保持独立，本工单不碰

## 4. 上一轮已完成的相邻修复（本工单直接复用）

- `OpenAiCompatibleProvider.cacheKey` 已含 configId + 规范化 baseUrl + text/vision/speech，无 Key
- 临时网络失败/缓存未命中返回 UNKNOWN（`NOT_TESTED`, `verifiedAt=0`），不再误标 UNSUPPORTED
- 相关测试 `ModelCapabilityFingerprintTest`（7 项）已通过

## 5. 接入方案（不改业务语义）

1. **新增可选 gateway 构造参数**：`QingJiRepository(..., modelGateway: ModelGateway? = null)`，默认按有无 `ModelCapabilityStore` 构造；测试可注入无 store 的 gateway，保持既有构造函数调用方零改动
2. **新增任务能力常量**（放在 `ModelGateway` companion 或 `ModelRequirement` 扩展，避免新建第二套路由）：
   - `FOOD_TEXT = setOf(TEXT, JSON_OUTPUT)`
   - `FOOD_VISION = setOf(IMAGE_INPUT, JSON_OUTPUT)`
   - 明确**不含 TOOL_CALLING / STREAMING**
3. **统一候选执行辅助**（Repository 私有方法）：按任务能力调 `gateway.route()`，逐候选把原 `recognizeWithProvider`/`generateWithTruncationRetry` 用该候选的 config+key 跑一遍；`reportSuccess/reportFailure`；`CancellationException` 立即透传不切换；只对可重试错误（网络/超时/限流/模型不可用）切换，401/403/404/JSON 解析错误不切换
4. **保持幂等**：候选切换只换请求参数，**不创建 RecognitionTask、不写候选卡、不写 FoodLog**——识别任务创建与候选落库维持现有 `RecognitionTaskRepository` 流程（本工单只替换"拿到 AI 文本"这一步的取数方式）
5. **多图**：把整组图片作为一个 userMessage 传给每个候选模型，不拆任务；若端点 `visionModel` 为空或能力明确 UNSUPPORTED，route 阶段排除；不改动压缩/裁剪/旋转
6. **重试预算**：单候选内部沿用原有 2 次/截断翻倍；候选切换上限 = 路由返回的候选数（天然有限）；总请求上限 = 候选数 × 单次预算，不新增无限循环
7. **错误语义**：`RouteDecision.Unavailable` 抛 `AiError.Configuration(detail)`，detail 来自网关（缺什么能力），不写 UNSUPPORTED；JSON 解析失败原样返回解析错误

## 6. 缺失能力与验证点（Gate B 要暴露的）

- 现有测试无任何"食物识别实际经过网关、HTTP 请求模型名与网关选择一致"的覆盖
- `ModelRouterTest` 只测纯路由决策，不测 Repository 链路
- `ModelCapabilityFingerprintTest` 测配置指纹，不测食物识别
- 需要新增：MockWebServer 端到端测试（文字/单图/多图/refine），断言实际请求体 model 名、图片数量、JSON mode、候选切换、取消、截断重试；以及能力筛选单测（文字任务排除纯视觉、图片任务排除纯文字、UNKNOWN/UNSUPPORTED 策略）

## 7. 风险与不做

- 不改 `RecognitionTaskRepository` / 候选确认事务 / FoodLog 写入规则
- 不改 AI 提示词、营养计算、FoodMatchingEngine、Agent 相关类
- 不改连接测试 / 语音转写 / 旧 AiClient
- 不改 Room schema（无新表新列）
- 不 commit / push
- 恢复出厂真机验收仍 BLOCKED，与本工单无关，不混合

---

# 第二部分 · 实施与交付报告

## 8. 执行基线

- HEAD / origin/main：`df50649`（ahead 0 / behind 0）
- 上一轮 15 个改动/新增全部仍在，未提交；本轮在其之上继续，未覆盖、未重置

## 9. 修改文件清单

**实现（2）**
- `app/src/main/java/com/qingji/app/ai/model/ModelRouting.kt` — 新增 `FOOD_TEXT` / `FOOD_VISION` 能力常量；修复多模态端点 `verifiedAt` 被误标导致 JSON_OUTPUT 被判 UNSUPPORTED 的缺陷
- `app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt` — 注入 `modelGateway` / `apiKeyReader`；新增 `recognizeViaGateway` / `generateViaGateway`；5 个食物识别入口改走网关；`recognizeWithProvider` 更名 `recognizeWithOneProvider` 作为单候选执行器
- （无新增 Room 表、无 schema 变更）

**测试（2）**
- `FoodRecognitionGatewayTest.kt`（新增，6 项）— MockWebServer 真 HTTP + 真 Room + 真网关
- `AiTokenBudgetRepositoryTest.kt` — 两个 repo() 工厂注入假 Key 以适配网关候选闸门（未删任何测试）

**文档（1）**
- `docs/audit/QJ-MODEL-GATEWAY-INTEGRATION-V2-REPORT.md`（本文，审计 + 报告合一）

## 10. 每个入口的接入情况

| 入口 | 任务能力 | 网关调用 | 单候选执行 |
|---|---|---|---|
| `recognizeText` | TEXT + JSON_OUTPUT | `recognizeViaGateway` | `recognizeWithOneProvider` |
| `recognizeImage` | IMAGE_INPUT + JSON_OUTPUT | 转 `recognizeImages` → `recognizeViaGateway` | 同上 |
| `recognizeImages` | IMAGE_INPUT + JSON_OUTPUT | `recognizeViaGateway` | 同上（整组图片同一请求） |
| `refineMeal` | TEXT + JSON_OUTPUT | `recognizeViaGateway` | 同上 |
| `refineFoodRecognition` | TEXT + JSON_OUTPUT | `generateViaGateway` | `generateWithTruncationRetry` |

边界（按工单第 6 节保留独立）：文本/图片连接测试、`SpeechTranscriber`、`AiClient` 兼容门面。

## 11. 模型候选与错误/重试策略

- 候选来源：`getAiConfigs()` + `getApiKeyFor()`，当前激活配置优先，其余按配置顺序备用
- 排序/筛选：全复用 `ModelGateway.route()`（能力筛选、UNKNOWN 排后但不排除、冷却、优先级）
- 候选切换：`isSwitchableRecognitionFailure` 只对网络/连接/超时/限流/模型暂不可用放行；401/403/404/JSON 解析错误立即返回，不切换
- 取消：`CancellationException` 在 `recognizeViaGateway` / `generateViaGateway` 均直接 `throw e`，不切换、不写候选
- 重试预算：单候选内部沿用原 2 次 + 截断翻倍（8192 封顶）；候选切换上限 = 网关返回候选数；无新增无限循环
- 额度：逐候选在发请求前检查 `todayAiCalls(date) >= dailyLimit`，成功由入口统一 increment 一次

## 12. 任务与写入安全

- 本工单只替换"用哪个 config/key 发请求"，**未触碰** `RecognitionTaskRepository` 的任务创建/状态更新、候选卡写入与确认事务
- 测试断言：识别成功仅返回 `AiRecognitionResult` 并本地校正；未出现自动写 FoodLog、失败写默认营养、未确认计入统计的路径变更
- 多图：整组图片放同一个 `AiMessage.userImages(...)`，切换候选仍带完整集合；测试断言 3 张图全在请求体且 `requestCount=1`

## 13. 测试命令与结果

| 命令 | 结果 |
|---|---|
| `testDebugUnitTest --tests FoodRecognitionGatewayTest`（6 项） | PASS 6/6 |
| 同上单项（调试过程） | 曾红：KeyStore/能力误判/JSON 转义/旧预算测试 Key 闸门，均已修正 |
| `./gradlew testDebugUnitTest`（全量） | **PASS 2079/0/0/0（327 suites）** |
| `./gradlew assembleDebug` | **PASS** |
| `./gradlew connectedDebugAndroidTest` | **BLOCKED**（adb 无设备） |

## 14. 遗留风险 / 后续

1. **NOT RUN**：用户取消的端到端模拟（真实中断 OkHttp 请求后验证不切换）未做；代码层已明确透传 `CancellationException`，但未用真实并发取消测试背书。
2. **BLOCKED**：真机验收未做（adb 无设备）；恢复出厂真机验收仍未做（工单要求本轮不混合）。
3. **已知限制**：`isSwitchableRecognitionFailure` 基于 legacy `AiException` 的 message 关键字判断（网络/超时/限流/暂不可用）。若将来 provider 改错误文案，需同步更新该判断；更彻底的方案是让 `AiError` 原始类型贯穿到 Repository 层（超出本工单范围）。
4. **测试环境**：MockWebServer 测试用 `DISCONNECT_AT_START` 会导致本地 OkHttp 长重试卡住，已改用 503 快速失败模拟可切换错误。
5. **CI**：未运行 GitHub Actions（本地无 CI 触发），标 NOT RUN；Gradle 本地等价任务已全部通过。

## 15. 交付物定位

- 全量报告：`docs/audit/QJ-MODEL-GATEWAY-INTEGRATION-V2-REPORT.md`（本文，含 Gate A 审计与交付报告）
- 工作区：17 个文件改动/新增，**未 commit、未 push**

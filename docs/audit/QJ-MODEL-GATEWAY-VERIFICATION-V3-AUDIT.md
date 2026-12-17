# QJ-MODEL-GATEWAY-VERIFICATION-V3 · Gate A 只读审计

> 生成时间：2026-12-17（本机 21:50 +0800）
> 审计阶段**未修改任何业务代码**；所有结论均来自当前工作区实际源码，不沿用 V2 报告假设。

## 1. Git 基线（实测）

| 项 | 值 |
|---|---|
| HEAD | `df50649e706bb393d3044d64ff01274fa62096d4`（`df50649`），`main` |
| origin/main | 同为 `df50649`，ahead 0 / behind 0 |
| 已暂存 | 无（`git diff --cached --stat` 为空） |
| 已修改（9） | `ModelRouting.kt`、`AgentTaskManager.kt`、`AiAgentTaskEntity.kt`、`OpenAiCompatibleProvider.kt`、`QingJiRepository.kt`、3 个 AgentTask 测试、`AiTokenBudgetRepositoryTest.kt` |
| 未跟踪（8） | `FactoryResetProgress.kt`、`FactoryResetRunner.kt`、`AgentTaskConcurrencyRoomTest.kt`、`FactoryResetInterruptionTest.kt`、`ModelCapabilityFingerprintTest.kt`、`FoodRecognitionGatewayTest.kt`、`QJ-DEEP-AUDIT-REPAIR-REPORT.md`、`QJ-MODEL-GATEWAY-INTEGRATION-V2-REPORT.md` |
| 结论 | V1/V2 累计 17 个工作区文件/新增全部在；本轮在其之上继续，不重置、不覆盖 |

## 2. ModelGateway 当前实现

- `ModelRequirement` 现有 5 项：`TEXT` / `STREAMING` / `TOOL_CALLING` / `JSON_OUTPUT` / `IMAGE_INPUT`。**没有多图能力项**。
- `ModelCapabilities`：`text/streaming/toolCalling/jsonOutput/imageInput` + `verifiedAt` + `states: Map<ModelRequirement, CapabilityState>`。
  - `stateOf()`：显式 states 优先；否则按 boolean 声明 → `SUPPORTED`；`verifiedAt > 0` 时未声明项 → `UNSUPPORTED`，否则 `UNKNOWN`。
  - `supports()` 只有 `SUPPORTED` 才为 true；`UNKNOWN` 不能当支持。
  - `withState()` 会同时把 `verifiedAt` 设为当前时间（V2 已修复 `ModelGateway.endpoints()` 里多模态分支不再借 `withState`，只 copy states）。
- 路由：`ModelRouter.route()` 排除 `enabled=false`、无 Key、`missing()`（显式 UNSUPPORTED）、`temporarilyUnavailable()`（TEMPORARILY_UNAVAILABLE）、`IMAGE_INPUT` 且 `visionModel` 为空；`UNKNOWN` 不排除，按不确定度排在已验证支持之后；全部冷却返回 `ALL_COOLING_DOWN`；无候选返回明确 `Unavailable(reason, detail, missing)`。
- 冷却：`EndpointHealthTracker` 连续失败 2 次进入 5 分钟冷却，成功清零；只在内存。
- `ModelGateway` 默认构造 `store = null`，生产 `QingJiRepository` 默认注入 `ModelGateway(ModelCapabilityStore(context))`。
- 能力持久化 `ModelCapabilityStore`：SP `ai_model_capabilities`，key `caps_$configId`，按 `ModelRequirement.name` / `CapabilityState.name` 序列化 states，**不存 Key**。
- 指纹：`OpenAiCompatibleProvider.cacheKey` = `config.id | normalize(baseUrl) | textModel | effectiveVisionModel | speechModel`，不含 API Key，大小写/尾斜杠 URL 归一化。
- 现状缺陷（V3 待补）：
  1. `IMAGE_INPUT` 同时承担单图/多图语义，Provider 带 3 张图与带 1 张图走的是同一个需求；
  2. `ModelEndpoint.modelFor()` / `ModelRouter` 只判断 `IMAGE_INPUT`；
  3. `ModelCapabilityStore.decode()` 只还原 5 个 boolean，不会还原未来新增能力；
  4. `RecognizeImages` 无图片数量上限校验（UI 相机限 3 张，但直接调用/任务恢复可传任意数量，含空列表）。

## 3. 多图能力审计

### 3.1 Provider 实际支持程度

| 项 | 现状 |
|---|---|
| 单图 | `AiMessage.userImage()` → `messageToJson()` 输出 `content: [{type:text},{type:image_url}]`，单模型 `visionModel` |
| 多图 | `AiMessage.userImages()` → 一条 user 消息，`content` 数组 = 文本 + 按输入顺序全部 `image_url`；一次 HTTP 请求 |
| 文本+多图混合 | 支持；text parts 全部在前、image parts 全部按顺序在后 |
| 多图数量限制 | Provider **无**硬限制；UI `InAppCameraRules.MAX_SCAN_PHOTOS=3` / `MAX_BEFORE_AFTER_PHOTOS=2`，`RecognitionEntities` 注释“最多 3 张” |
| 图片总大小限制 | 无请求体大小校验；压缩在相机/选图侧完成 |
| 图片顺序 | `AiMessage.parts` 列表顺序 → JSON Array 顺序；候选切换复用同一 `AiMessage`，顺序保留 |
| 候选切换后保留 | `recognizeViaGateway` 每个候选都用同一 `userMessage`，不重建、不裁剪 |
| 模型多图能力识别 | 当前**完全没有**：无 `MULTI_IMAGE_INPUT`、能力探测/连接测试只测单图、存储无多图状态 |

结论：Provider 线上格式支持多图，但路由无法区分“只支持单图的视觉模型”和“支持多图的视觉模型”，可能把多图任务派给单图模型。

### 3.2 关键区分

- 模型支持视觉输入（`IMAGE_INPUT`）≠ 支持多张图片（`MULTI_IMAGE_INPUT`）；
- 当前 Provider 实现支持多图请求格式 ≠ 所有视觉模型都接受多图；
- 绝不能把 `IMAGE_INPUT` 自动推断/复制为 `MULTI_IMAGE_INPUT`。

## 4. 取消链路审计

```text
UI (rememberCoroutineScope / viewModelScope)
  → TextAiViewModel.submitTextTask / ImageRecordViewModel.submitImageTask
  → RecognitionExecutor.scope (SupervisorJob + Dispatchers.Default, 单队列 Mutex)
  → QingJiRepository.recognizeText/recognizeImages/refineMeal/refineFoodRecognition
  → recognizeViaGateway / generateViaGateway
  → recognizeWithOneProvider / generateWithTruncationRetry
  → OpenAiCompatibleProvider.generate → call() → post()
  → OkHttp Call.enqueue + suspendCancellableCoroutine
```

| 环节 | 现状 | 结论 |
|---|---|---|
| 协程取消 → Repository | `recognizeWithOneProvider` 首 catch `CancellationException` 重抛；`recognizeViaGateway`/`generateViaGateway` 重抛；`recognizeImages` 只 catch `AiException`；`refineFoodRecognition` catch 后重抛；`refineMeal`/`recognizeText` 无吞异常 | 可透传 |
| 取消 → HTTP 取消 | `post()` 用 `suspendCancellableCoroutine`，`invokeOnCancellation { call.cancel() }`；回调里 `continuation.isActive` 防止取消后恢复 | 已有实现，但**缺真实并发断言** |
| 取消后是否切换备用 | `recognizeViaGateway` catch `CancellationException` 直接 `throw e`；`generateViaGateway` 同 | 逻辑上否，缺端到端测试 |
| 截断重试期间取消 | 第一次 `finishReason=length` 后直接 `continue`/再次 `generate`；循环与调用前**没有** `ensureActive()` 检查；`post()` 在 suspendCancellableCoroutine 块里先 `enqueue` 再依赖取消回调 | **存在竞态**：取消发生在两次尝试之间仍可能发起下一次请求 |
| 取消后更新能力状态 | `reportSuccess`/`reportFailure` 仅在正常结果/错误路径调用，取消走异常透传 | 逻辑安全，需测试锁住 |
| 取消后迟到写入候选 | `RecognitionExecutor` 取消先落库代次、`completeWithCandidates`/`failTask` 均校验 `RUNNING + generation` | 已有 CAS；本工单通过取消测试验证无写入 |
| 页面退出 | 文字/图片提交建持久任务，模型调用由进程内 `RecognitionExecutor` 持有（设计如此）；页面作用域取消只影响提交调用；`RecognitionRequestGuard` 管理进行中 Job | 需区分：页面退出≠任务取消；任务取消走 `cancelTask` 代次失效 |
| 额度递增时机 | 各入口仅在结果 `isSuccess` 后 `usageStatDao.increment(date,"ai")`；异常/取消不递增 | 取消不扣额度；需测试锁住 |
| 三类取消区分 | 协程 Job 取消会级联到 OkHttp Call；`RecognitionTaskRepository.cancelTask` 是业务任务取消（落库+job.cancel）；HTTP 取消由 `call.cancel()` 完成 | 三者分开，不混为一谈 |

## 5. 错误分类审计

### 5.1 现有 `AiError` 类型

`Configuration` / `Network` / `InvalidApiKey` / `RateLimited` / `InsufficientBalance` / `ModelUnavailable` / `Timeout` / `StreamInterrupted` / `InvalidResponse` / `ToolArgument` / `PermissionDenied` / `VersionConflict` / `Cancelled` / `Unknown`，均带 `code`、`retryable`。

### 5.2 当前 Provider HTTP / 网络映射

| 场景 | 当前映射 | 现状问题 |
|---|---|---|
| 401 | `AiError.InvalidApiKey` | 正确 |
| 402 | `InsufficientBalance` | 正确 |
| 403 | `Configuration` | 正确（不切换） |
| 404 | `Configuration` | 正确（不切换） |
| 408 | **落入 else → `InvalidResponse`（retryable=false）** | **错误**：应为超时、可切换有限尝试 |
| 413 | **落入 else → `InvalidResponse`** | **缺失**：应明确“图片过大”不可切换不可重试 |
| 429 | `RateLimited(retryAfterSec)` | 正确 |
| 5xx | `ModelUnavailable(detail)` | 正确 |
| 400 | `Configuration`（按 hasImage 给图/文文案） | 正确，不切换 |
| 其他非 2xx | `InvalidResponse` | 不可切换 |
| 超时（Socket/InterruptedIO） | `Timeout` | 正确 |
| DNS/连接拒绝/TLS/断流/IO | `Network(detail)` | 正确 |
| JSON 解析失败 | `InvalidResponse` | 正确，但仓库层仍按 message 含 "JSON" 自动重试一次 |
| 用户取消 | `CancellationException` | 未映射为 `AiError`，直接透传（符合预期） |
| API Key 缺失 | `Configuration`（Provider）或 route `MISSING_KEY` | 正确 |
| 图片过大（本地） | 无校验 | 需图片数量上限 + 413 分类 |
| 能力不足 | route `Unavailable` → `Configuration(detail)` | 正确（但缺多图需求） |

### 5.3 仓库层错误判定问题

- `recognizeWithOneProvider` 把 `AiError` 转成 legacy `AiException(message)`，结构化类型丢失；
- `isSwitchableRecognitionFailure` 依赖 `AiException.message` 关键字（“连不上/网络/超时/太频繁/暂不可用/稍后”），一旦文案改动即误判；
- `generateViaGateway` 用 `e.retryable` 判断切换，对 `AiError` 尚可，但 catch `Exception` 会吞掉非 `AiError` 继续切换（包括未知异常），与“稳定类型判断”不符；
- `recognizeWithOneProvider` 的 `fastFailure` 里 `message.contains("JSON")` 会把 JSON 格式错误自动重试，与 V3 错误表（JSON 格式错误：不切换、不重试）冲突；
- 通用 `catch (e: Exception)` 把未知异常包装成“连不上 AI 服务”，既误导又会被旧关键字判成可切换。

## 6. 生产注入复核

| 检查项 | 结果 |
|---|---|
| 生产 Gateway | `QingJiRepository` 主构造默认 `modelGateway = ModelGateway(store = ModelCapabilityStore(context))` |
| Key Reader | 默认 `apiKeyReader = { id -> ApiKeyStore.load(context, id).orEmpty() }`；`getApiKeyFor` 只走它；未写入能力缓存/日志 |
| 测试注入 | 构造参数可注入 `modelGateway` / `apiKeyReader` / `aiProvider`，不影响生产默认 |
| 生产调用构造 | 全文 `QingJiRepository(app/context)` 均为默认参数，无第二构造入口绕过 |
| 5 个识别入口 | `recognizeText` / `recognizeImage` / `recognizeImages` / `refineMeal` / `refineFoodRecognition` 均经 `recognizeViaGateway` 或 `generateViaGateway` |
| 其他 `aiProvider.generate` 调用 | 仅 `recognizeWithOneProvider`、`generateWithTruncationRetry`（被 `analyze` 使用，非食物识别）、连接测试 `testConnection`/`testVisionConnection`（按边界保留）、`SpeechTranscriber`（独立） |
| 旧 `AiClient` | 仅兼容门面定义，`app/src/main` 无调用点 |

## 7. V1/V2 累计修复保护审计

| 项 | 证据 | 状态 |
|---|---|---|
| AgentTask 原子 DAO | `AiAgentTaskEntity.kt` 仍有 `finishIfNonTerminal` / `updateIfStatus` / `incrementToolCallCountIfRunning` / `updateProgressIfRunning` / `insertIfAbsent` | 在 |
| AgentTaskManager CAS | `AgentTaskManager.kt` 仍调 `insertIfAbsent` / `updateIfStatus` / `finishIfNonTerminal` | 在 |
| 恢复出厂状态机 | `FactoryResetProgress.kt`（独立 SP，6 阶段），`FactoryResetRunner.kt`，`QingJiRepository.factoryResetDetailed()` | 在 |
| 能力指纹修复 | `OpenAiCompatibleProvider.cacheKey` + `isTemporary` + `ModelCapabilityFingerprintTest` | 在 |
| V2 网关接入 | `ModelGateway.FOOD_TEXT/FOOD_VISION`、`recognizeViaGateway`、`generateViaGateway`、`FoodRecognitionGatewayTest` | 在 |
| 多模态端点误标修复 | `ModelGateway.endpoints()` 多模态分支只 copy states，不改 `verifiedAt` | 在 |

## 8. 本轮实施缺口（Gate B/C/D）

1. Gate B：新增 `ModelRequirement.MULTI_IMAGE_INPUT` + `ModelCapabilities` 声明；单图任务仅要求 `IMAGE_INPUT`，多图任务要求 `IMAGE_INPUT + MULTI_IMAGE_INPUT`；显式 `UNSUPPORTED` 路由阶段排除；`UNKNOWN` 遵循现有“可试但排后、不算支持”安全策略；多图请求数量上限（3 张，与相机扫描上限一致）与空图明确失败；禁止静默降级为单图/拆任务/丢图；`ModelCapabilityStore` 序列化支持新枚举。
2. Gate C：补真实 HTTP 并发取消测试（主请求/截断重试/备用切换/页面作用域），加 `ensureActive()` 消除重试与候选切换间的取消竞态；撤回仓库层字符串关键字切换，改用 `AiError` 类型；408→`Timeout`、413→新增 `AiError.ImageTooLarge`；JSON 格式错误不重试；`AiException` 保留兼容并附带结构化 `aiError`；确认取消不写任务/候选/FoodLog/额度、不更新能力缓存。
3. Gate D：复核生产默认注入与 5 入口全走网关，跑 V1/V2 保护回归、全量单测、`assembleDebug`，记录 instrumentation/CI/真机状态。

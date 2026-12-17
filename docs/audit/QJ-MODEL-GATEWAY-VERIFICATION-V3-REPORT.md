# QJ-MODEL-GATEWAY-VERIFICATION-V3 · 交付报告

> 执行时间：2026-12-17（本机 21:48–22:30 +0800）
> 范围：在 V1/V2 累计工作区上补齐多图能力边界、真实请求取消、结构化错误分类与生产路径复核；**未 commit、未 push**。
> 审计文档：`docs/audit/QJ-MODEL-GATEWAY-VERIFICATION-V3-AUDIT.md`

## 1. 执行基线

| 项 | 值 |
|---|---|
| HEAD | `df50649e706bb393d3044d64ff01274fa62096d4`（`df50649`，main） |
| origin/main | `df50649`（ahead 0 / behind 0） |
| 开始前工作区 | 9 个已修改 + 8 个未跟踪 = **17 个**（V1+V2 累计全部在；无已暂存文件） |
| 外部未提交修改 | 无；均为 V1/V2 同源累计交付 |
| 操作约束 | 未 reset/checkout 覆盖；未改 Git 历史 |

## 2. 审计结果（Gate A）

- **多图实现**：Provider 已能一条 user 消息发送文本+多张图片且保持顺序，但 `ModelRequirement` 只有 `IMAGE_INPUT`，无多图能力概念；`ModelRouter`/`ModelEndpoint.modelFor` 只认 `IMAGE_INPUT`；`recognizeImages` 无图片数量校验，可能把多图派给单图模型；`ModelCapabilityStore` 只序列化/还原 5 个 boolean 状态。
- **取消链路**：`post()` 已用 `suspendCancellableCoroutine + invokeOnCancellation { call.cancel() }`；`CancellationException` 在仓库/网关/执行器透传；但重试与候选循环缺少 `ensureActive()`，若取消恰好发生在截断重试或候选切换间隙，仍可能 enqueue 下一次请求；无真实 HTTP 取消证据测试。
- **错误分类**：`AiError` 已有较完整类型；Provider 401→InvalidApiKey、403/404→Configuration、402→InsufficientBalance、429→RateLimited、5xx→ModelUnavailable、网络/超时→Network/Timeout、JSON→InvalidResponse；但 **408 落入 InvalidResponse**、**413 无分类**；仓库层把 `AiError` 压成 legacy `AiException(message)`，并用 `isSwitchableRecognitionFailure` 匹配中文关键字；JSON 格式错误仍按 message 含 "JSON" 重试一次；未知异常被包成"连不上"并可被误切换。
- **生产注入**：`QingJiRepository` 默认 `modelGateway = ModelGateway(ModelCapabilityStore(context))`、`apiKeyReader = { ApiKeyStore.load(context, id).orEmpty() }`；生产构造均走默认参数；5 个识别入口均走网关；`aiProvider.generate` 仅剩单候选执行器、`generateWithTruncationRetry`（analyze/refine）与连接测试边界。
- **V1/V2 保护**：AgentTask 原子 DAO/CAS、FactoryReset 6 阶段状态机与独立进度、能力缓存指纹（configId+规范化 URL+text/vision/speech，无 Key）、V2 FOOD_TEXT/FOOD_VISION 网关接入全部仍在，无退化。

## 3. 实施结果（Gate B/C/D）

### 3.1 V3 修改文件清单

**实现（6）**
1. `ai/model/ModelGateway.kt`：新增 `ModelRequirement.MULTI_IMAGE_INPUT` 与 `ModelCapabilities.multiImageInput`（默认未声明）；`stateOf()` 对多图不做推断（无显式状态=UNKNOWN，不由 `IMAGE_INPUT` 或其它已验能力推导）；`modelFor()`/路由视觉模型校验同时识别多图需求；新增 `FOOD_VISION_MULTI = {IMAGE_INPUT, MULTI_IMAGE_INPUT, JSON_OUTPUT}` 与 `MAX_FOOD_RECOGNITION_IMAGES = 3`；错误文案补“多图输入”。
2. `ai/model/ModelRouting.kt`：能力存储解码还原 `MULTI_IMAGE_INPUT`；`reportSuccess` 仅在本次任务要求多图且成功时记 SUPPORTED（视觉/多图都要求 visionModel 非空）；多图常量与能力指纹保持。
3. `data/remote/ai/AiError.kt`：新增 `ImageTooLarge`（HTTP 413，不重试不可切换）、`CapabilityMissing`（路由无候选）、`QuotaExceeded`（本地单日额度）。
4. `data/remote/ai/OpenAiCompatibleProvider.kt`：HTTP 408→`Timeout`、413→`ImageTooLarge`；`isTemporary` 纳入图片过大（不误判模型不支持）；`generate`/`post`/响应解析后加 `ensureActive()`，已取消不再 enqueue、不再把迟到响应当成功；取消回调仍 `call.cancel()`。
5. `data/repository/QingJiRepository.kt`：
   - 新增 `RecognitionAttempt`（Success/Failure(AiError)），单候选执行器保留快失败（仅 Network / 5xx 模型暂不可用重试一次）与截断翻倍重试；JSON/解析/配置/超时/限流/取消不自动重试；
   - 候选切换改为 `isSwitchableFailure(AiError)` 类型判断（Network/Timeout/RateLimited/ModelUnavailable/StreamInterrupted 可切；401/403/404/400/402/413/JSON/额度/未知/取消不切），彻底移除消息关键字判断；
   - `routeUnavailableError()` 将无配置/缺 Key→Configuration、临时不可用→ModelUnavailable、能力不足/全部冷却→CapabilityMissing；
   - `recognizeImages`：空图失败；超过 3 张明确失败（不发请求）；1 张用 `FOOD_VISION`，2 张及以上用 `FOOD_VISION_MULTI`；不拆任务/不丢图/不降级单图；
   - 重试/候选循环与成功记账前加 `ensureActive()`；取消透传且不计额度；
   - 各入口预检查失败附带结构化 `aiError`（QuotaExceeded/Configuration）。
6. `data/remote/AiClient.kt`：legacy `AiException` 增加可选 `aiError` 字段（默认 null，文案构造不变）；`toLegacy()` 附带原始 `AiError`。

**测试（新增 5 个文件 / 39 项）**
- `ai/model/ModelMultiImageRoutingTest.kt`（8）：单图/多图能力分离、单图模型排除多图、UNKNOWN 策略、存储往返、reportSuccess 边界。
- `data/repository/RecognitionCancellationRoomTest.kt`（5）：真实 MockWebServer+OkHttp EventListener 取消证据：主请求、截断重试中、重试发出前、备用切换中、页面作用域退出。
- `data/repository/RecognitionErrorClassificationTest.kt`（17）：401/402/403/404/408/413/429/5xx/网络/连接超时/读取超时/JSON/解析/图片数量/多图能力不足/缺 Key/额度；逐项验证类型、切换、重试、能力不写、额度不增。
- `data/repository/FoodRecognitionMultiImageTest.kt`（5）：2/3 图完整与顺序、备用切换不丢图、单图视觉模型、refineMeal 真 HTTP 文字模型。
- `data/repository/GatewayProductionWiringTest.kt`（4）：生产默认注入、5 入口经网关、无关键字切换、V1/V2 保护源码断言。

**文档（2）**
- `docs/audit/QJ-MODEL-GATEWAY-VERIFICATION-V3-AUDIT.md`（Gate A 审计）
- `docs/audit/QJ-MODEL-GATEWAY-VERIFICATION-V3-REPORT.md`（本文）

### 3.2 关键语义

- **多图边界**：单图任务仅要求 `IMAGE_INPUT + JSON_OUTPUT`；2 张及以上要求 `IMAGE_INPUT + MULTI_IMAGE_INPUT + JSON_OUTPUT`。显式 `UNSUPPORTED` 路由排除并提示“多图输入”；`UNKNOWN` 按现有策略允许排后试探但不算支持、成功后回写 `MULTI_IMAGE_INPUT=SUPPORTED`；单图成功绝不写多图支持。无候选时返回 `CapabilityMissing`，不会静默降级单图或丢弃多余图片。
- **取消**：协程取消→`ensureActive`/`suspendCancellableCoroutine`→OkHttp `Call.cancel()`；取消不切换、不重试、不写能力、不计额度；业务任务取消仍由 `RecognitionExecutor.cancelTask` 代次 CAS 防迟到写入（未改动）。
- **错误与额度**：新链路结果均为结构化 `AiError`（legacy `AiException` 同时携带 `aiError` 兼容旧 UI）；仅成功且仍活跃时 increment 一次 AI 额度，失败/取消不扣；单日额度/余额不足不可切换。
- **数据写入安全**：未改 `RecognitionTaskRepository` 任务创建/候选确认事务；识别函数仍只返回结果，不写 FoodLog/候选，取消与失败测试断言四张表（usage_stat/recognition_task/recognition_candidate/food_log）均无新增。

## 4. 测试结果（Gate D）

| 项 | 命令 | 结果 |
|---|---|---|
| 专项（新增 39 项） | `testDebugUnitTest --tests ModelMultiImageRoutingTest --tests RecognitionCancellationRoomTest --tests RecognitionErrorClassificationTest --tests FoodRecognitionMultiImageTest --tests GatewayProductionWiringTest` | **PASS 39/39** |
| 全量单测 | `./gradlew testDebugUnitTest` | **PASS 2118 / 0 失败 / 0 错误 / 0 跳过（332 suites）** |
| Debug 构建 | `./gradlew assembleDebug` | **PASS**（BUILD SUCCESSFUL 1m24s） |
| Instrumentation | `./gradlew connectedDebugAndroidTest` | **BLOCKED**：`DeviceException: No connected devices!`（adb devices 为空） |
| 真机验收 | — | **BLOCKED**（无设备） |
| GitHub Actions / CI | — | **NOT RUN**（未触发远端 CI） |
| V1/V2 回归 | 全量内 | AgentTaskConcurrencyRoomTest 9、FactoryResetInterruptionTest 7、ModelCapabilityFingerprintTest 7、FoodRecognitionGatewayTest 6 全部通过 |

真实 HTTP 证据：`canceledUrls` 由 OkHttp `EventListener.canceled(Call)` 记录到主请求/重试请求/备用请求被真实取消；请求体断言解析 `messages[user].content[]` 中 `image_url` 顺序与输入完全一致；错误分类全部走 MockWebServer 状态码与真实响应。

## 5. 遗留问题

| 级别 | 问题 | 影响范围 | 复现条件 | 当前状态 | 阻断发布 | 后续建议 |
|---|---|---|---|---|---|---|
| P1 | 真机 / Instrumentation 未执行（无设备） | 真机实际 ROM KeyStore、网络、页面生命周期 | `adb devices` 为空后跑 connectedDebugAndroidTest 报 No connected devices | **BLOCKED** | 发布前需补真机验收（非代码失败） | 连真机跑 connected 与 5 入口手工冒烟 |
| P2 | 生产缺少多图能力的“负向声明”入口：单图模型只有被显式写 `UNSUPPORTED` 才路由排除；否则首次多图请求仍会尝试并以 400 失败 | 首次把多图发给单图模型会失败而非自动切候选 | 配置单图视觉模型、未在 `ModelCapabilityStore` 记 `MULTI_IMAGE_INPUT=UNSUPPORTED` 时传 2 张图 | 按 V3 安全策略为 UNKNOWN 可试；显式声明 API（`reportUnsupported`/store）已具备 | 否 | 后续在配置页/连接测试增加多图能力探测或“支持多图”开关 |
| P2 | `ModelCapabilityStore` key 仅 `configId`，未纳入 baseUrl/模型指纹；用户在同一配置改模型后旧多图/视觉状态不会自动失效 | 能力状态可能过期（当前生产尚无自动写 UNSUPPORTED 的调用点，风险低） | 修改同一 id 配置的 visionModel 后加载旧 states | 既有设计遗留（V1 指纹只覆盖 Provider 内存缓存） | 否 | 后续把指纹纳入 store key 或 `saveAiConfig` 时 clearance |
| P2 | HTTP 408 会被 OkHttp 传输层自动重试一次（有界），随后 Provider 映射 Timeout 交网关切换 | 单候选 408 实际最多 2 次 HTTP 请求 | 默认 OkHttpClient + 服务端 408 | 已验证为有界 2 次；网关层不再额外重试 | 否 | 如需严格单次可关闭该 follow-up 或显式文档化 |
| P2 | 多图数量上限固定 3（与相机扫描上限一致） | 未来若有 4+ 图入口需同步 | `recognizeImages` 传 4 张 | 明确失败文案，不静默截断 | 否 | 新入口复用 `MAX_FOOD_RECOGNITION_IMAGES` 或集中配置 |
| P2 | CI 未执行 | 远端流水线回归未验证 | 本地未 commit/push | **NOT RUN** | 否（本地等价任务通过） | 人工提交后触发 CI 复核 |

无 P0 代码或自动化测试失败。

## 6. Git 交付状态

- Git 历史：**未修改**（无 rebase/reset/amend）。
- commit：**未执行**。
- push：**未执行**；origin/main 仍 `df50649`。
- 工作区：V1/V2/V3 累计改动全部保留（当前 12 个已修改 + 15 个未跟踪，含 4 份 audit 报告/工单文档与全部新增测试），可进入人工验收；按工单禁止自动提交。

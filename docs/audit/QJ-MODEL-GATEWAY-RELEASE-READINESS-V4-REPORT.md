# QJ-MODEL-GATEWAY-RELEASE-READINESS-V4 交付报告

> 工单：`QJ-MODEL-GATEWAY-RELEASE-READINESS-V4`
> 性质：V3 遗留问题修复 + 发布前验证（P0/P1）
> 原则：先审计、再修复、最后验证；最小改动，不重构已有架构。
> 报告生成时间：2026-12-17 23:58（GMT+8）

---

## 1. 执行基线与执行前状态

### 1.1 Git 基线（修改前）

执行工单要求的只读检查：

```bash
git fetch origin
git status --short --branch
git log -5 --oneline --decorate
git rev-parse HEAD
git rev-parse origin/main
git diff --stat
git diff --name-only
git ls-files --others --exclude-standard
```

结果：

- `HEAD`：`df50649e706bb393d3044d64ff01274fa62096d4`（`main`）
- `origin/main`：`df50649e706bb393d3044d64ff01274fa62096d4`（与本地一致，无落后/领先）
- 远端无新提交；V1/V2/V3 累计成果完整保留在工作区：
  - 已跟踪修改：12 个文件
  - 未跟踪文件：15 个（含 V1/V2/V3 新增源码、测试与报告）
- 执行前未做任何 `reset` / `clean` / `checkout` / `restore`，未覆盖用户已有修改，未 commit / push / merge。

### 1.2 本轮实际基线

- 代码基线：工作区 `df50649` + V1/V2/V3 累计未提交改动。
- 测试基线：V3 报告为 2118 测试 / 332 suites。
- 本轮结束时：**2145 测试 / 335 suites / 0 失败 / 0 错误 / 0 跳过**（净增 27 项，均为 V4 新增专项测试）。

---

## 2. Gate A 只读审计结果

逐项核对当前源码后，V3 报告列出的遗留问题**全部仍然存在**，无历史报告与代码不一致的情况：

| 审计项 | 结论 | 源码证据 |
|---|---|---|
| 多图 UNKNOWN 首次请求 400 直接终止 | **存在（P0）** | `OpenAiCompatibleProvider.mapHttpError` 将带图 400 一律映射为 `AiError.Configuration`；`QingJiRepository.isSwitchableFailure` 对 `Configuration` 返回 `false`，首个 UNKNOWN 候选失败后不会尝试备用候选。 |
| `ModelCapabilityStore` 缓存指纹失效 | **存在（P0）** | `ModelCapabilityStore.key = "caps_$configId"`，`load/save/clear` 全部只按 `configId`；同一 id 修改 Base URL/模型名后仍读回旧能力。Provider 内存 `cacheKey` 已含 5 字段指纹，但持久化缓存未同步。 |
| 页面退出 / 业务取消边界 | **现状需补验证（P1）** | 生产文字/图片/语音识别页只创建持久化 `RecognitionTask` 并调用 `RecognitionExecutor.submit`（单例独立 scope），未绑定 `viewModelScope`；识别页 ViewModel 无 `onCleared` 取消逻辑；用户取消走 `RecognitionExecutor.cancel → cancelTask(CAS CANCELLED, generation+1) → jobs[taskId].cancel()`。`MealDetailViewModel.refine` 与 `TextAiScreen` 内 `refineFoodRecognition` 是页面作用域直调临时请求（不建任务）。缺口：缺少从生产 `RecognitionExecutor` 全链路出发的真实 Room/OkHttp 生命周期测试与测试注入点。 |
| 取消链路完整性 | **基础已具备，V4 复验** | `ensureActive()`、`invokeOnCancellation { call.cancel() }`、代次 CAS、取消不切换/不重试/不计额度已存在；本轮通过执行器级真实测试复验并确认无退化。 |
| 多图能力区分 | **已具备** | `MULTI_IMAGE_INPUT` 与 `IMAGE_INPUT` 分离；`FOOD_VISION_MULTI` 三项要求；UNKNOWN 可试但排后、不算支持；显式 UNSUPPORTED 路由阶段排除。 |
| V1/V2/V3 累计保护 | **完整** | V1：AgentTask DAO 5 个原子方法、FactoryReset 六阶段、Provider 指纹仍在；V2：5 个食物识别入口全部经网关；V3：多图能力/结构化 `AiError`/408/413/真实取消测试仍在。 |

---

## 3. Gate B：两项 P0 修复

### 3.1 多图 UNKNOWN 首次探测与备用路由

#### 错误分类表（`AiImageErrorClassifier` + Provider 映射）

分类优先读取响应 `error.code / error.type / error.param` 结构化字段；字段无法判定时使用窄范围中英文明确短语作为补充证据并记录 `evidence`，不依赖单一中文关键字。

| 场景 | 判定依据（示例） | 映射错误类型 | 可切换备用 | 同候选重试 | 能力缓存 | 计额度 |
|---|---|---|---|---|---|---|
| 401 未授权 | HTTP 401 | `InvalidApiKey` | 否 | 否 | 不写 | 否 |
| 403 权限不足 | HTTP 403 | `Configuration` | 否 | 否 | 不写 | 否 |
| 404 模型不存在 | HTTP 404 | `Configuration` | 否 | 否 | 不写 | 否 |
| 408 超时 | HTTP 408 | `Timeout` | 是 | 否（OkHttp 传输层有界自动重试 1 次） | 不写 | 否 |
| 429 限流 | HTTP 429 | `RateLimited`（保留 Retry-After） | 是 | 否 | 不写 | 否 |
| 5xx 服务端错误 | HTTP 5xx | `ModelUnavailable` | 是 | 是（快失败一次） | 不写 | 否 |
| 网络异常 | DNS/连接/TLS/断流 IOException | `Network` | 是 | 是（快失败一次） | 不写 | 否 |
| 连接/读取超时 | SocketTimeout / InterruptedIO | `Timeout` | 是 | 否 | 不写 | 否 |
| 图片过大 | 413 或 400 + `image_too_large`/明确体积短语 | `ImageTooLarge` | 否 | 否 | 不写 | 否 |
| 图片格式错误 | 400 + `invalid_image_format`/`unsupported_image_format`/明确格式短语 | `ImageFormatInvalid`（V4 新增） | 否 | 否 | 不写 | 否 |
| 图片数量超限 | 400 + `too_many_images`/`image_count_exceeded`/明确数量短语 | `ImageCountExceeded`（V4 新增） | 否 | 否 | 不写 | 否 |
| 普通 HTTP 400 | 参数错误/JSON 参数错误（如 temperature 越界） | `Configuration` | 否 | 否 | 不写 | 否 |
| 多图能力不支持（结构化） | 400 且图片数 >1 + `multi_image_not_supported`/`multiple_images_unsupported`/`only_one_image`/明确“不支持多图/仅支持一张”等 | `CapabilityUnsupported(MULTI_IMAGE_INPUT)`（V4 新增） | **仅当该候选多图能力原为 UNKNOWN**；记 UNSUPPORTED 后切换 | 否 | 仅此场景记该能力 UNSUPPORTED | 否 |
| JSON 格式/解析错误 | 响应非合法 JSON 或解析失败 | `InvalidResponse` | 否 | 否 | 不写 | 否 |
| 用户取消 | `CancellationException` | 透传取消（不包装） | 否 | 否 | 不写 | 否 |
| 本地单日额度已满 | 请求前闸门 | `QuotaExceeded` | 否 | 否 | 不写 | 不增 |
| 全部候选多图不支持 | 候选耗尽且最后一次为多图能力不支持 | `CapabilityMissing`（明确“多图输入”文案） | — | — | 各失败候选记 UNSUPPORTED | 否 |

#### 修复前后行为对比

| 环节 | 修复前（V3） | 修复后（V4） |
|---|---|---|
| UNKNOWN 多图候选被路由 | 允许尝试，排在已验证支持的候选之后 | 保持一致（不臆断为支持，也不凭空判不支持） |
| 该候选返回带图 HTTP 400 | 一律 `Configuration`（视觉模型不接受图片） | 先结构化分类；只有明确多图不支持才生成 `CapabilityUnsupported(MULTI_IMAGE_INPUT)` |
| 普通 400 / 格式 / 体积 / 数量超限 / 鉴权 | `Configuration` 或对应错误 | 分别映射，**均不切候选、不记 UNSUPPORTED** |
| 多图 UNKNOWN + 明确不支持 | 立即返回失败，备用模型没有机会执行 | 记录该候选 MULTI UNSUPPORTED（按配置指纹）→ 继续下一个候选 |
| 备用候选状态 | 不会被请求 | 明确 UNSUPPORTED 在路由阶段排除；UNKNOWN 允许受控真实请求验证一次；成功才记 SUPPORTED |
| 全部候选不支持多图 | 返回首个候选的 `Configuration` | 返回 `CapabilityMissing`，文案明确“没有模型支持多图识别（多图输入）” |
| 切换时图片 | — | 同一个 `userMessage`、完整图片集合、顺序不变；不拆请求、不降级单图、不重复计额度 |
| 切换过程中取消 | — | `ensureActive()` 与作业取消生效：终止真实 OkHttp Call，不继续后续候选 |

### 3.2 ModelCapabilityStore 缓存指纹

#### 设计

新增 `ModelCapabilityFingerprint`（`ai/model/ModelCapabilityFingerprint.kt`），字段与 Provider 内存 `cacheKey` 完全一致：

```
configId | normalizeBaseUrl(baseUrl) | textModel.trim() | effectiveVisionModel().trim() | speechModel.trim()
```

- `normalizeBaseUrl`：`trim()` → 去尾部 `/` → 小写（与 Provider endpoint 逻辑一致）。
- 空 `visionModel` 语义：使用 `effectiveVisionModel()`——文本模型本身多模态时取文本模型，否则为空；因此“空”与“显式填同一个默认视觉模型”指向同一实际模型，指纹相同、可复用。
- **API Key 不参与指纹**，不写日志、不写错误信息；指纹与存储 key 中均不出现 Key 值。
- 存储 key：`caps_v2_<configId>_<sha256(fingerprint).take(32)>`，按 configId 前缀分桶便于删除清理。
- 能力条目仍只存 `states` + `verifiedAt`（`states` 含 `MULTI_IMAGE_INPUT`），不存 Key、不存对话。

#### 旧缓存与配置变更处理

| 场景 | 策略 |
|---|---|
| 已有旧版 `caps_$configId` | **绝不读取**；`load/save/clear` 时幂等 `remove("caps_$id")`，重复执行安全；只操作 `ai_model_capabilities` 内能力 key，不影响其他偏好/配置/Key。 |
| 同一配置同指纹 | 可复用；跨进程/新 Store 实例可读回。 |
| 修改 Base URL / textModel / visionModel / speechModel | 指纹变化，新指纹 key 无数据 → 旧能力自然失效，需重新探测。 |
| 修改配置后写入新能力 | 写入新指纹 key，同时清理同 configId 旧指纹条目（改回旧配置也需重新验证）。 |
| 切换 configId | key 前缀隔离，互不影响。 |
| 删除配置 | `QingJiRepository.deleteAiConfig` 调 `ModelCapabilityStore.clear(id)`，清理该 id 全部旧版+新指纹缓存，不影响其他配置；Key/设置清理沿用原路径。 |
| 配置更新失败 | 指纹计算只读；`load(newConfig)` 不删除任何旧条目；只有成功 `save(newFingerprint)` 才清理旧指纹，因此失败不会误删当前有效状态。 |

---

## 4. Gate C：页面退出与业务任务取消语义

### 4.1 生产真实调用链（审计确认）

```
文字/图片/语音录入页
  → TextAiViewModel.submitTextTask / ImageRecordViewModel.submitImageTask
  → RecognitionTaskRepository.createTask（Room recognition_task，QUEUED）
  → RecognitionExecutor.submit（单例 CoroutineScope(SupervisorJob+Default)，独立于 ViewModel/页面）
  → RecognitionExecutor.execute → claimTask(CAS QUEUED+generation+lease)
  → executeClaimed → QingJiRepository.recognizeText / recognizeImages
  → recognizeViaGateway → ModelGateway → OpenAiCompatibleProvider.generate
  → suspendCancellableCoroutine + OkHttp Call（invokeOnCancellation { call.cancel() }）
```

- **任务创建者**：文字/图片/语音页对应 ViewModel（`submitTextTask` / `submitImageTask`）。
- **Job 持有者**：`RecognitionExecutor` 单例 `scope`（map `jobs[taskId]` 仅用于进程内执行）；**不绑定 `viewModelScope`**，识别页 ViewModel 无 `onCleared` 取消逻辑。
- **页面退出**：Compose 页面销毁/ViewModel 清理不触发 `RecognitionExecutor` 取消；任务继续执行，Room 是唯一事实来源。
- **重新进入**：`RecognitionTaskViewModel` 通过 `observeTask(taskId)` 继续观察同一任务；`RecognitionExecutor.submit` 对活跃任务幂等（`jobs[taskId]?.isActive` 直接返回），已终态任务 CAS 认领失败不会重放。
- **用户主动取消**：任务页 → `RecognitionTaskViewModel.cancelTask()` → `RecognitionExecutor.cancel()` → 先 `cancelTask`（`UPDATE ... SET CANCELLED, generation+1 WHERE status IN (QUEUED,RUNNING)`），再取消 `jobs[taskId]` → `CancellationException` 透传至 Repository/OkHttp，终止真实网络请求；`finally` 释放前台保活。
- **App 进入后台**：独立进程内 scope 继续执行；恢复 Worker 走同一 CAS 认领，不会隐式重复提交。
- **进程被杀**：Room 任务保留；`RecognitionWorker` 启动对账 `expireLeases()` 后 CAS 认领，不盲目重放已终态任务（既有 `RecognitionWorkerTest` 回归通过）。
- **任务终态**：`completeWithCandidates` 事务校验 `RUNNING + 同 generation`；`markFailed` 同样条件更新；迟到/旧代次结果被拒绝，不能覆盖 CANCELLED/SUCCEEDED。
- **页面作用域临时请求**（明确边界，不混同于持久化任务）：`MealDetailViewModel.refine` 与 `TextAiScreen` 的 `refineFoodRecognition` 是当前页内直接发起的一次性修改请求，不创建 `RecognitionTask`，随发起页作用域取消；`RecognitionRequestGuard` 仍用于防连点并取消当前页直发请求（V3 场景 D 保持有效）。

### 4.2 生命周期规则表（最终设计）

| 事件 | 实际行为 | 验证 |
|---|---|---|
| 页面暂时退出 | 持久化识别任务继续执行，不自动取消 | `RecognitionLifecycleExecutorTest.页面退出与ViewModel销毁...` |
| 页面重新进入 | 观察同一 Room 任务，不重复创建/不重复发请求 | 同上（含已终态重复提交不再请求） |
| 用户主动点击取消 | 目标任务落库 CANCELLED + generation+1；取消协程；终止真实 OkHttp；不重试/不切换/不计额度/不写候选/不写 FoodLog | `用户主动取消只取消目标任务...`、`取消后迟到成功响应...` |
| ViewModel 销毁 | 不默认取消独立业务任务（真实 `RecognitionTaskViewModel` + `ViewModelStore.clear()` 验证） | 页面退出测试 |
| App 进入后台 | 执行器独立 scope 继续；恢复 Worker 同 CAS，不隐式重复提交 | 执行器生命周期测试 + 既有 Worker 测试 |
| 进程被杀 | Room 持久化任务 + Worker 过期租约回收 + CAS 认领，不盲目重放 | 既有 `RecognitionWorkerTest` 回归 |
| 任务已终态 | 迟到响应被代次/状态 CAS 拒绝，不写入 | 生命周期测试（旧代次 completeWithCandidates=false）+ 取消测试 |
| 两任务并发取消其一 | 只取消目标任务；另一任务正常成功；无全局锁 | `两个并发识别请求取消其中一个不影响另一个` + 执行器双任务测试 |

### 4.3 取消链路与额度/写入保护

1. 循环/重试/候选切换间隙：`currentCoroutineContext().ensureActive()`，已取消不再发新请求。
2. 单次 HTTP：`suspendCancellableCoroutine` + `continuation.invokeOnCancellation { call.cancel() }`，真实 OkHttp `EventListener.canceled` 可观测。
3. Provider 返回响应后、落库/记账前：`ensureActive()`；取消按 `CancellationException` 透传，不返回成功。
4. AI 额度：`recognizeText/recognizeImages/refineMeal` 仅在成功且仍活跃时 `increment(date, "ai")`；取消/失败/切换中间不计数；成功切换只计一次。
5. 写入安全：`RecognitionExecutor` 取消后 `CancellationException` 不落失败；`completeWithCandidates`/`failTask` 依赖 generation CAS；取消后迟到成功响应对应 `ensureActive()` 抛取消，不写候选/FoodLog/额度。
6. 未使用全局 Mutex 取消所有任务；`RecognitionExecutor` 的单队列 Mutex 仅用于既有排队串行执行，取消只针对 `taskId` 的 Job。

---

## 5. 修改文件完整列表（V4 本轮）

### 生产代码

| 文件 | 变更 |
|---|---|
| `app/src/main/java/com/qingji/app/ai/model/ModelCapabilityFingerprint.kt` | **新增**：配置指纹（configId/normalizeBaseUrl/text/effectiveVision/speech）、SHA-256 存储 key。 |
| `app/src/main/java/com/qingji/app/ai/model/ModelRouting.kt` | `ModelCapabilityStore` 改为配置指纹桶 `caps_v2_<id>_<hash>`；旧 `caps_<id>` 不读并幂等清理；`clear(id)` 清整桶；`save` 清理同 id 旧指纹；Gateway 读写按 endpoint 指纹。 |
| `app/src/main/java/com/qingji/app/ai/model/ModelGateway.kt` | `ModelEndpoint` 增加 `speechModel`（默认 `""`）参与指纹；`endpoints()` 传入。 |
| `app/src/main/java/com/qingji/app/ai/model/ModelEndpoints.kt` | `ModelEndpointMapper` 映射 `speechModel` 保持指纹一致。 |
| `app/src/main/java/com/qingji/app/data/remote/ai/AiError.kt` | 新增 `UnsupportedCapability`、`CapabilityUnsupported`、`ImageCountExceeded`、`ImageFormatInvalid`。 |
| `app/src/main/java/com/qingji/app/data/remote/ai/AiImageErrorClassifier.kt` | **新增**：图片 400/413 结构化错误分类（code/type/param 优先 + 窄短语补充）。 |
| `app/src/main/java/com/qingji/app/data/remote/ai/OpenAiCompatibleProvider.kt` | 统计请求图片数并传入错误映射；400 带图先结构化分类；413/400 体积/数量/格式/多图不支持分别映射；其余 HTTP 映射保持。 |
| `app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt` | `recognizeViaGateway` 多图 UNKNOWN 结构化能力失败 → 记 UNSUPPORTED 并切备用；全部不支持返回明确 `CapabilityMissing`；`isSwitchableFailure` 覆盖新错误类型（均不切换）；`deleteAiConfig` 清理能力缓存。 |
| `app/src/main/java/com/qingji/app/notify/RecognitionExecutor.kt` | 仅新增 `@Volatile internal var repositoryFactory` 测试注入点（生产默认 `QingJiRepository(it)` 不变），三处仓库构造改为工厂调用；无行为变更。 |

### 测试

| 文件 | 变更 |
|---|---|
| `app/src/test/java/com/qingji/app/data/repository/MultiImageProbeFallbackTest.kt` | **新增**：10 项多图 UNKNOWN 路由/分类/取消/图片完整性/额度测试。 |
| `app/src/test/java/com/qingji/app/ai/model/ModelCapabilityStoreFingerprintTest.kt` | **新增**：13 项缓存指纹、旧缓存、删除与失败保护测试。 |
| `app/src/test/java/com/qingji/app/notify/RecognitionLifecycleExecutorTest.kt` | **新增**：4 项生产执行器生命周期/取消/迟到响应/并发隔离测试。 |
| `app/src/test/java/com/qingji/app/ai/model/ModelRoutingTest.kt` | 适配 `ModelCapabilityStore` 新 API（同一测试名与断言强度不变）。 |
| `app/src/test/java/com/qingji/app/ai/model/ModelMultiImageRoutingTest.kt` | 适配 `ModelCapabilityStore` 新 API（同一测试名与断言强度不变）。 |
| `app/src/test/java/com/qingji/app/data/repository/RecognitionErrorClassificationTest.kt` | 适配 `ModelCapabilityStore` 新 API（同一测试名与断言强度不变）。 |

### 文档

| 文件 | 变更 |
|---|---|
| `docs/audit/QJ-MODEL-GATEWAY-RELEASE-READINESS-V4-REPORT.md` | **新增**：本报告。 |

> 工作区仍保留 V1/V2/V3 累计修改（未删除、未覆盖）。

---

## 6. 新增测试清单及结果

### 6.1 `MultiImageProbeFallbackTest`（10/10 PASS）

| 测试 | 结果 |
|---|---|
| UNKNOWN 多图候选结构化不支持时切换备用并成功且图片完整顺序一致只计一次额度 | PASS |
| 备用候选 UNKNOWN 允许受控验证并成功 | PASS |
| 备用候选明确 UNSUPPORTED 在路由阶段被排除 | PASS |
| 普通 HTTP 400 不得误判为多图能力不足也不切换 | PASS |
| 图片格式错误分类为 ImageFormatInvalid 不得误判多图能力不足 | PASS |
| 图片体积超限不得误判多图能力不足（413 + 400 结构化体积码） | PASS |
| 图片数量超出模型限制单独分类不记多图 UNSUPPORTED | PASS |
| 多图请求鉴权失败不切换 | PASS |
| 全部候选都不支持多图返回明确错误且不降级单图 | PASS |
| 多图切换过程中取消不再继续备用且终止真实 HTTP | PASS |

### 6.2 `ModelCapabilityStoreFingerprintTest`（13/13 PASS）

| 测试 | 结果 |
|---|---|
| 同一配置相同指纹能力状态可复用且跨实例可读 | PASS |
| Base URL 规范化等价复用但修改后旧能力不复用 | PASS |
| 修改 textModel 后旧能力不复用 | PASS |
| 修改 visionModel 后旧能力不复用 | PASS |
| 修改 speechModel 后旧能力不复用 | PASS |
| 空 visionModel 与默认视觉模型语义明确 | PASS |
| 切换 configId 能力状态隔离 | PASS |
| API Key 变化不影响能力指纹 | PASS |
| 旧版 caps_configId 缓存安全失效且清理可重复不影响其他偏好 | PASS |
| 多图能力状态能够正确持久化并读取 | PASS |
| 配置更新失败不误删当前有效能力状态 | PASS |
| 恢复到旧配置需重新验证且旧指纹在写入新指纹时清理 | PASS |
| 删除配置清理对应配置缓存且不影响其他配置 | PASS |

### 6.3 `RecognitionLifecycleExecutorTest`（4/4 PASS）

| 测试 | 结果 |
|---|---|
| 页面退出与 ViewModel 销毁不取消独立任务且可重新观察同一任务不重复请求 | PASS |
| 用户主动取消只取消目标任务并终止真实 OkHttp 且后续任务继续执行 | PASS |
| 取消后迟到成功响应不写候选不覆写 CANCELLED 且不计额度 | PASS |
| 两个并发识别请求取消其中一个不影响另一个 | PASS |

**本轮新增测试合计：27 项，全部 PASS。**

---

## 7. V1/V2/V3 保护回归

| 类别 | 套件/结果 |
|---|---|
| V1 并发原子性 | `AgentTaskConcurrencyRoomTest` 9/9 PASS |
| V1 恢复出厂中断恢复 | `FactoryResetInterruptionTest` 7/7 PASS |
| V1 能力指纹 | `ModelCapabilityFingerprintTest` 7/7 PASS |
| V2 网关接入 | `FoodRecognitionGatewayTest` 6/6 PASS |
| V2 多图真实请求 | `FoodRecognitionMultiImageTest` 5/5 PASS |
| V3 多图路由 | `ModelMultiImageRoutingTest` 8/8 PASS |
| V3 真实取消 | `RecognitionCancellationRoomTest` 5/5 PASS |
| V3 错误分类 | `RecognitionErrorClassificationTest` 17/17 PASS |
| V3 生产接线与累计修复保护 | `GatewayProductionWiringTest` 4/4 PASS |
| 路由基础 | `ModelRoutingTest` 8/8 PASS |
| Provider 基础 | `OpenAiCompatibleProviderTest` 38/38 PASS |
| 全量回归 | **2145 测试 / 335 suites / 0 失败 / 0 错误 / 0 跳过 PASS** |

---

## 8. 构建与验证结果

| 验证项 | 命令 | 结果 |
|---|---|---|
| 本轮专项测试 | `./gradlew testDebugUnitTest --tests "...MultiImageProbeFallbackTest" --tests "...ModelCapabilityStoreFingerprintTest" --tests "...RecognitionLifecycleExecutorTest"` | **PASS**（27/27） |
| 全量单元测试 | `./gradlew testDebugUnitTest` | **PASS**（2145/0/0/0，335 suites） |
| Debug 构建 | `./gradlew assembleDebug` | **PASS**（1m24s） |
| Instrumentation | `./gradlew connectedDebugAndroidTest` | **BLOCKED**（`com.android.builder.testing.api.DeviceException: No connected devices!`；`adb devices` 列表为空） |
| 真机验收 | 无可用 Android 设备 | **BLOCKED** |
| GitHub Actions CI | 未触发远端流水线 | **NOT RUN** |

### 真机验收步骤（设备接入后可直接执行）

1. 安装 Debug APK：`adb install -r app/build/outputs/apk/debug/app-debug.apk`。
2. 模型配置：
   - 配置两个 AI 服务（A、B），A 填仅支持单图/不保证多图的视觉模型，B 填确认支持多图的视觉模型；保持 A 为激活。
   - 清空应用能力缓存或在设置页重新保存 A 的 Base URL/模型名，使 A 多图能力处于未验证状态。
   - 用 3 张图片提交识别：预期 A 返回明确“不支持多图”结构化错误时自动切到 B 并成功；回到配置页确认 A/B 能力状态变化与预期一致。
   - 修改 A 的 Base URL / 文本模型 / 视觉模型 / 语音模型后重新识别：预期触发重新探测，不复用旧能力状态。
   - 仅修改 A 的 API Key 后识别：预期不导致能力状态无谓失效。
3. 食物识别：
   - 单张、两张、三张图片分别识别，确认请求体图片数量与顺序、结果候选正确。
   - 配置两个都不支持多图的服务，三张图片识别应显示明确“多图输入/能力不足”错误，不静默降级单图。
   - 普通 400（如 temperature 参数错误）不应提示“不支持多图”。
4. 取消与生命周期：
   - 提交识别后立即退出识别页回首页：任务应继续执行完成并出现候选。
   - 重新进入任务页观察同一任务：不重复创建任务、不重复请求。
   - 长耗时请求中点击“取消识别”：任务变 CANCELLED，抓包/日志确认网络请求终止，无候选、无餐食、无额度增加。
   - 同时提交两个识别任务，取消其中一个：另一个正常完成。
   - 取消后观察一段时间：无迟到候选或餐食写入。

---

## 9. 未解决问题与风险

| 级别 | 问题 | 影响范围 | 复现条件 | 当前状态 | 是否阻断发布 | 后续建议 |
|---|---|---|---|---|---|---|
| P2 | 真机验收未执行 | 全部 UI/设备相关行为 | 无 adb 设备 | BLOCKED | **是（发布验收前必须补做）** | 接入至少一台真机按第 8 节步骤验收。 |
| P2 | 远端 CI 未运行 | 远端环境一致性与构建 | 本轮未触发 | NOT RUN | 发布前建议补跑 | 推送后关注 GitHub Actions 或手动触发。 |
| P2 | Provider 厂商自定义错误码覆盖有限 | 多图 UNKNOWN 首次探测的切换机会 | 服务商返回未收录的自定义 code/message | 已缓解：未知 400 保持普通 Configuration，不误记 UNSUPPORTED、不误切换，但可能错失一次备用机会 | 否 | 收集真实服务商 400 响应，向 `AiImageErrorClassifier` 增补**结构化** code/type 映射与回归用例。 |
| P2 | SUPPORTED 多图候选返回明确“不支持多图” | 已标记支持但模型实际变更/下线的场景 | 能力缓存与真实模型不一致 | 当前按工单条件仅对 UNKNOWN 候选自动切换；该场景会记录 UNSUPPORTED，但本次请求不切换（下次路由排除） | 否 | 若需要，可评审允许 SUPPORTED 状态也直接切换，并补相应测试。 |
| P2 | 恢复 Worker 执行中的任务被用户取消 | 进程重启/租约回收后 Worker 正在执行的极端场景 | 进程被杀后 Worker 已认领且用户随后取消 | DB 代次 CAS 会阻止候选/状态写入；但 Worker 自身 Job 不在 `RecognitionExecutor.jobs` 表内，无法保证立即取消 Worker 内的 OkHttp Call；正常进程内提交路径已完整取消 | 否（极端恢复场景） | 后续可让 Worker 执行路径注册可取消句柄（注意不影响 Worker 队列恢复），并补测试。 |
| P2 | 408 传输层自动重试 | HTTP 408 请求次数 | OkHttp 对 408 的有界重试 | 既有行为（最多 2 次），已由 V3/V4 测试锁定；网关不再额外同候选重试 | 否 | 如需严格单次请求，可改用自定义重试策略，需评估对其它网络错误影响。 |

无 P0 代码或自动化测试失败项。

---

## 10. Git 最终状态

- 是否修改 Git 历史：**否**
- 是否 commit：**否**
- 是否 push：**否**
- `HEAD` 仍为 `df50649e706bb393d3044d64ff01274fa62096d4`，`origin/main` 未变。
- 工作区包含 V1/V2/V3/V4 累计改动：
  - 已跟踪修改：**15 个文件**
  - 未跟踪文件：**21 个**（含 V4 新增 4 个源码文件、3 个测试文件、本报告，以及 V1/V2/V3 既有 13 个未跟踪文件与报告）
- 未执行 `git reset --hard` / `git clean -fd` / `checkout` / `restore`；未覆盖或删除任何既有成果。

---

## 11. 发布条件判断

| 项目 | 状态 |
|---|---|
| Gate A 只读审计 | **PASS** |
| P0 多图 UNKNOWN 首次探测与备用路由 | **PASS** |
| P0 ModelCapabilityStore 配置指纹 | **PASS** |
| P1 页面退出/业务取消生命周期与真实调用链测试 | **PASS**（自动化）；真机验收 **BLOCKED** |
| V1/V2/V3 保护回归 | **PASS** |
| 全量单元测试 | **PASS**（2145/0/0/0） |
| Debug 构建 | **PASS** |
| connectedDebugAndroidTest | **BLOCKED**（无设备，未伪装通过） |
| 真机验收 | **BLOCKED** |
| GitHub Actions CI | **NOT RUN** |

**V4 主体结论：PARTIAL PASS。**
代码修复与自动化验证全部通过，无 P0 阻断；但真机验收 BLOCKED、CI NOT RUN，尚不能视为完成发布验收，也**暂不具备直接发布条件**。待接入设备按第 8 节完成真机验收（并建议补跑 CI）后，可判定为可发布。

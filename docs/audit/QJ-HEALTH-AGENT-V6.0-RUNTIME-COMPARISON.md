# QJ-HEALTH-AGENT-V6.0 · Agent Runtime 双方案实测对比（RUNTIME-COMPARISON）

验证工程：`spike/agent-runtime/`（独立 Gradle 工程，未 include 到主工程，主工程零改动）
验证方式：**真实依赖 + 真实编译 + 真实打包**，不使用 README 结论
验证时间：2026-12-07 22:53 ~ 23:20
基线环境：AGP 8.9.1 / Kotlin 2.0.21 / Gradle 8.11.1 / compileSdk 36 / minSdk 26 / JDK 21

---

## 1. 实测结果总表（每条都有构建日志支撑）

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

## 2. 关键失败与修复的逐条记录

### 2.1 Koog：卡在 Kotlin 编译器版本，不是卡在 Android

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

### 2.2 Google ADK：连续 4 道门槛，每道都必须动主工程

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

### 2.3 本地模型三条路线必须分开看（工单 §B2 特别提醒）

| 路线 | 产物 | 实测 | 中国大陆可用性 |
|---|---|---|---|
| LiteRT-LM | `google-adk-kotlin-litertlm-android` | 可编译，**+71.6 MB** | 模型需自行分发，不依赖 Google 云；但体积与首次加载不可接受 |
| ML Kit Gemini Nano | `google-adk-kotlin-mlkit-android` | 可编译，+25.5 MB | **依赖设备内置 Gemini Nano**（Pixel / 部分新机），国内主流机型基本没有 |
| Firebase AI | 未纳入本轮（需 Firebase 项目 + 网络） | 未验证 | 中国大陆**不可用**，不能作默认通道 |

→ 结论：三者不能混为一谈。**本地模型在普通国产手机上目前不具备作为 Agent 主通道的条件**，只能做降级辅助。

### 2.4 镜像可用性（构建期风险）

`ai.koog` 与 `com.google.adk` 在阿里云 public 镜像下**均返回空**（实测 `curl`），必须走 `mavenCentral()` 直连。
主工程 `settings.gradle.kts` 用的是镜像优先 + 官方兜底，因此引入这两个框架会让**首次构建**变成"必须能连上 Maven Central"。

---

## 3. 评分（工单给定权重，1~5 分）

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

## 4. 最终选型

> **不引入第三方 Agent Runtime。保留并加强现有自研 Runtime。**

理由（按工单 §B6 的裁决规则「差距不明显时优先依赖更少、Android 更稳、对 Google 服务依赖更低」逐条对齐）：

1. **依赖更少**：自研 0 个新运行时依赖；Koog 带 38+ 模块、ADK 带 20+（含 Room 大版本冲突）。
2. **Android 更稳**：自研已在本工程 147 个版本、20.5 MB 包里跑过；Koog 需整链升 Kotlin，ADK 需升 compileSdk/AGP/Gradle。
3. **对 Google 服务依赖最低**：ADK 的默认推理侧是 GenAI/Gemini，国内不可用；自研走 OpenAI 兼容协议，DeepSeek/Qwen 直接能用。
4. **不满足最低条件的方案不得强行选择**：Koog 在**当前工具链**下无法编译，属于硬阻塞；ADK 可编译但四项升级全部超出"允许重构范围"。

### 4.1 但这不是"什么都不改"

Koog / ADK 值得抄的是**架构概念**，不是依赖包。本轮按此补齐自研运行时：

| 借鉴点 | 来源 | 本轮落地 |
|---|---|---|
| 事件驱动的执行过程（EventHandler） | Koog `agents-features-event-handler` | `AgentEvent` 密封类 + `QingJiAgent` 真实事件回调 |
| 快照/检查点 | Koog `agents-features-snapshot` | `ai_agent_task` 表持久化任务与步骤 |
| 多 Provider 路由与降级 | Koog `MultiLLMPromptExecutor` | `ModelGateway` / `ModelRouter` |
| 显式能力声明 | 现有 `AiProviderCapabilities`（已领先） | 扩展为 `ModelCapabilities` + 任务需求匹配 |
| 取消/恢复语义 | 两家都有 | `AgentTask` 状态机 + 恢复不重复执行 |

### 4.2 明确的复核条件（什么情况下应该重新评估）

- 主工程计划升到 Kotlin 2.3+ 时（例如为了 Compose 新特性），Koog 的迁移成本会**大幅下降**，届时应重跑本验证工程；
- ADK 若发布不再强依赖 appsearch/opentelemetry 且兼容 Room 2.6.x 的精简产物，可重新评估；
- 若未来需要真正的多 Agent 协作（例如"营养师 Agent + 教练 Agent 会诊"），Koog 的图编排价值才会超过成本。

---

## 5. 未验证项（如实标注）

| 项 | 原因 |
|---|---|
| Koog / ADK 在真机上的运行内存、首 Token 延迟 | 无连接设备（`adb devices` 为空） |
| ADK 与 Gemini / Firebase AI 的真实连通 | 中国大陆不可达，且本轮不引入 Google 云 |
| LiteRT-LM 实际推理速度与耗电 | 需下载模型（GB 级）与真机，未做 |
| ML Kit Gemini Nano 真机可用性 | 本机无 Nano 设备 |
| 流式工具调用在 Koog/ADK 下的行为差异 | 未写调用代码（仅验证构建与体积） |

以上任何一项都**没有**用推断代替实测写成"通过"。

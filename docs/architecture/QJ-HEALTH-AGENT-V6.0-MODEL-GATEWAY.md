# QJ-HEALTH-AGENT-V6.0 · ModelGateway 设计（MODEL-GATEWAY）

代码：`app/src/main/java/com/qingji/app/ai/model/ModelGateway.kt` + `ModelEndpoints.kt`
测试：`ModelRouterTest`（10 例）+ `ModelEndpointMapperTest`（3 例），全绿

---

## 1. 现状问题（代码事实）

| 问题 | 证据 |
|---|---|
| 只有一个 Provider 实现 | `OpenAiCompatibleProvider`（26.7 KB），在 3 处 `= OpenAiCompatibleProvider()` 硬默认构造 |
| 一次请求只用一个配置 | `AiChatViewModel.runDefaultStreaming` → `repo.ensureAiAvailable(date)` 取当前启用行 |
| 失败没有降级 | 抛 `AiError` 就到顶，用户看到报错 |
| 能力声明存在但没用于选路 | `AiProviderCapabilities`（chat/streaming/toolCalling/streamingToolCalling/jsonSchema/imageInput/audioInput + `VisionCapabilityStatus`）定义齐备，但调用方不读 |
| 多配置只是「多行数据」 | `AiConfig` 支持多行（id/displayName/provider/baseUrl/textModel/visionModel/enabled），运行时只取一行 |

---

## 2. 设计

### 2.1 用「任务需求」而不是厂商名选模型

```kotlin
enum class ModelRequirement { TEXT, STREAMING, TOOL_CALLING, JSON_OUTPUT, IMAGE_INPUT }

ModelRouter.CHAT_WITH_TOOLS  // 健康问答：必须能发工具调用，否则数据只能靠猜
ModelRouter.PLAIN_CHAT       // 纯聊天：弱模型也能答，省成本
ModelRouter.VISION           // 看图：必须真能读图
```

理由：健康问答的答案必须来自工具（本地数据），所以「支持工具调用」是硬门槛，不能靠「这个模型听说挺强」。

### 2.2 能力必须实测，不许猜

```kotlin
ModelCapabilities(text, streaming, toolCalling, jsonOutput, imageInput, verifiedAt)
companion object { UNKNOWN = 只有 text 可试; TEXT_ONLY = 能聊能流式，不会工具/看图 }
```

`ModelEndpointMapper.from(config, capabilities, hasKey)`：
- `imageInput` 只有 `VisionCapabilityStatus.SUPPORTED` 才算 true；
- `enabled = config.enabled && hasKey`（没 key 的配置不参与排序）；
- `verifiedAt = 0` 表示「这份能力还没被验证过」。

### 2.3 路由与降级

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

## 3. 接线状态：**已就绪，未接入主链路**（如实说明）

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

## 4. 密钥安全（现状 + 约束）

| 项 | 现状 |
|---|---|
| Key 存储 | `repo.getApiKeyFor(config.id)`，不进源码；本仓库无硬编码 Key（`grep` 无 `sk-` 常量） |
| Key 打印 | 日志只打错误码与模型名；`AgentResult` 只带 `providerId/modelId/taskType` |
| 共享发行 | **客户端内置 Key 永远不等于服务端保护**。本项目的定位是「用户自己填自己的 Key」，因此不内置任何厂商 Key |
| 代理模式 | 未实现（工单列为可选）。若未来要做，必须放在服务端，且客户端仍不内置长期密钥 |

---

## 5. 国内 / 海外 / 本地三种模式的实际状态

| 模式 | 状态 | 说明 |
|---|---|---|
| 国内云模型 | ✅ 可用 | 只要兼容 OpenAI 协议（DeepSeek / 通义 / 智谱 / Kimi / 硅基流动），现有 Provider 就能调；`AiConfig.provider` 已有这些预设字符串 |
| 海外云模型 | ✅ 可用（需网络） | 同上，OpenAI 协议；**不作为默认通道**（中国大陆不可达） |
| 本地模型 | ❌ 未接入 | 实测 LiteRT-LM +71.6 MB、ML Kit 依赖设备内置 Gemini Nano；普通国产机不具备条件。降级策略：本地不可用时全部走云，业务不受影响 |
| 自动降级 | ⚠️ 未接线 | 见 §3 |

> 「可用」指协议兼容与代码路径存在；**没有**用真实 Key 在本轮跑过一次真实调用（无可用 Key），所以不写「已验证调用成功」。

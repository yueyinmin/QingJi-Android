# QJ-FOOD-VISION-V3.2.2 只读审计

基线：`feature/ai-agent-v3.2.1 @ 0087d40`
未读取真实 API Key。

## 核心结论

- 配置读取：`SettingsStore.aiActiveProviderId` → `QingJiRepository.getActiveAiConfig()` → Room `AiConfig`。
- 模型选择：`OpenAiCompatibleProvider.modelFor()` 按消息是否含图片选择 `visionModel` 或 `textModel`。
- 图片序列化：`ImageRecorder.compressFileToBase64()` → `AiMessage.userImage()` → `buildBodyJson()` 生成 `image_url` + `data:image/jpeg;base64,...`。
- 响应解析：`OpenAiCompatibleProvider.parseResponse()` 读 choices/message/content/usage/tool_calls/finish_reason；`AiRecognitionParser` 从 content 提取 JSON。

## 确定性缺陷

1. `testConnection()` 只发纯文本请求，且使用 `textModel`；`imageInput = config.visionModel.isNotBlank()`，仅凭字符串非空就声明视觉能力。该判断不可靠。
2. 能力缓存 `markCapability()` 只增不减；误判后无法回退。
3. `ConnectionResult.capabilities` 被 Repository/ViewModel/UI 丢弃，配置页只看字符串。
4. Provider 未解析服务端返回的真实 model；`AiResponse.model` 是请求模型。
5. `finishReason` 已解析但未用于识别链路；`length` 截断会静默进入空 items/解析失败。
6. 错误分类三套并存：AiError 类型、Repository 中文子串、UI 关键字，互不统一。
7. `AiRecognitionParser` 把「items 缺失/空/无有效 name/非 JSON/截断」混为软失败，难以定位。
8. `AiConfigScreen` 保存前只校验 baseUrl/textModel，未对 visionModel 空值给出专门拦截。

## 最小修复方向

- testConnection 只报告文本能力；imageInput 默认 NOT_TESTED。
- 新增独立图片识别测试：用 visionModel + 真实 data URL 测试图，解析有效食物名才算 SUPPORTED。
- 记录请求模型、服务端 model、finish_reason、响应长度、图片数量/MIME/Base64 长度；禁止记录 Key 和完整 Base64。
- 错误按 code 分类，区分 400/401/403/404/413/429/超时/非 JSON/截断/无食物。
- Parser 增加可诊断原因，区分错误响应与真实空 items。
- 统一 SYSTEM_PROMPT 与 VISION_PROMPT 的拆分原则。

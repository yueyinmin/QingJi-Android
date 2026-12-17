# QJ-VOICE-RECOGNITION-FIX 审计

基线：远程 main `e2cc6f1`；装机包 `10612ea` 或更早（工单口径）。
关键提交 `1737239` 将语音记录页与 AI 管家主路径改为 ProviderVoiceRecorder 服务商转写，系统识别降为兜底，Room 32→33。本工单不回退该提交、不回退 Room 33、保留 ProviderVoiceRecorder/SpeechTranscriber/ModelCapabilities。

## 调用链（改前）
- 语音记录页主按钮 → ProviderVoiceRecorder 录音 → QingJiRepository.transcribeSpeech（消耗 AI 额度）；系统语音界面仅次入口，失败文案「这台手机连系统的语音输入界面都没有」。
- AI 管家麦克风 → 同上；InAppVoiceRecognizer 仅系统界面失败后兜底。
- `10612ea` 主路径为 InAppVoiceRecognizer：枚举已注册 RecognitionService、默认优先、失败换服务、语言错误去语言重试、离线识别最后尝试，全部失败才兜底系统界面。

## 已排除
Manifest 已有 RecognitionService/RECOGNIZE_SPEECH `<queries>` 与 RECORD_AUDIO；compileSdk 36/targetSdk 35/minSdk 26。不重复添加、不删除。

## 未确认根因（真机）
真我手机上 isRecognitionAvailable、默认服务、候选服务、中文/离线支持与真实错误码均无日志证据，标记 BLOCKED: DEVICE VALIDATION REQUIRED。已加结构化诊断摘要进可导出日志（不含识别文字/录音/Key），下次真机失败可区分服务不存在/启动失败/语言失败。

## 最小改动方案
主按钮恢复 InAppVoiceRecognizer；AI 转写保留为显式次入口并明示额度；系统语音界面保留为用户主动次入口；partial 不覆盖用户手改；识别成功只填文字框，点「用 AI 拆成食物条目」才建 RecognitionTask。

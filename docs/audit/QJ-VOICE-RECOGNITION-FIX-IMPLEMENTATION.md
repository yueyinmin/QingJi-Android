# QJ-VOICE-RECOGNITION-FIX 实施报告

结论：PARTIAL（代码与自动化测试待 CI，真机 BLOCKED）

## 基线
实施前远程 main `e2cc6f1`。未回退 `1737239`、未回退 Room 33、未删 AI 转写实现、未改 Manifest 权限/queries。

## 根因
`1737239` 后主路径默认走 AI 服务商转写，系统 SpeechRecognizer 不再是主入口；系统语音界面不存在时文案误导为整机无语音。真机服务枚举/错误码无证据，BLOCKED: DEVICE VALIDATION REQUIRED，不宣称已定位具体服务故障。

## 实施
- 语音记录页与 AI 管家主按钮恢复 InAppVoiceRecognizer（默认服务优先、换服务、语言回退、离线尝试沿用既有实现），不调用 transcribeSpeech、不计 AI 额度。
- 「使用 AI 转写」显式次入口，明示需配置支持语音转写的模型、会消耗 AI 调用额度；录音权限说明按模式区分。
- 系统语音输入界面保留为用户主动次入口；全部候选失败文案改为「当前手机没有可用的系统语音识别服务，你可以直接输入文字，或使用 AI 转写。」
- partial 以识别开始时文字为底拼接，用户中途手改后不再自动覆盖；识别成功只填文字框，不自动建任务/写 FoodLog；AI 拆解沿用 RecognitionTask。
- InAppVoiceRecognizer 新增 stop/cancel；voiceDiagnosticSummary 进可导出日志。
- README 与项目状态同步系统优先口径。

## 测试
单元测试更新 VoiceRecognitionAvailabilityTest（系统优先、AI 可选、诊断/停止）。CI 结果以 GitHub Actions 为准。真机验收 BLOCKED：需 mulin 本机正式签名覆盖安装后验证无 AI Key 系统识别、中文识别、失败错误码、连续开始/停止、离开页面释放。

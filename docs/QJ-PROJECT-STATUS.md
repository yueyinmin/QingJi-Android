# 轻记项目状态（唯一可信基准）

更新：2026-12-16。历史审计/实施报告只作历史记录，基线与数字以本文件和远程 main 代码为准；每次正式发版更新本文件。

| 项目 | 当前值 | 核对来源 |
|---|---|---|
| 版本 | v1.5.1 / versionCode 151（main 开发状态，不等于已正式发版） | app/build.gradle.kts |
| compileSdk / targetSdk / minSdk | 36 / 35 / 26（Android 8.0+） | app/build.gradle.kts |
| 主数据库 / 食物库 / AI 数据库 | Room 33 / 6 / 6 | app/schemas/ 最新 schema |
| 备份 | ZIP V2，payload v12（含识别任务段与生理周期段），兼容旧 JSON 导入 | BackupArchive |
| 系统备份 | 云备份全关；换机直传带主库+照片，AI 对话与 Key 不直传 | data_extraction_rules / backup_rules |
| 相机 | CameraX 应用内相机，CAMERA 按需申请 | AndroidManifest / InAppCamera |
| 动作库 | 302 条 | docs/exercise-library-302 |
| AI 识别 | 拍照/文字/语音持久化任务占位，逐张确认后写入，未确认不计统计 | RecognitionTask/Candidate |
| 测试 | 2016 JVM 单元测试（2026-12-16 CI 口径） | GitHub Actions |

## 已完成（待真机/发版口径分开）
- 十六项验收（FIX-01 健康同步、FIX-02 备份安全等）2026-12-16 真机全部通过。
- 识别占位链路阶段 0–4 代码完成、CI 绿，待真机验收（杀进程恢复、备份恢复须真机）。
- 生理周期一期代码完成（工具入口、完整引导、双 Tab 月历/分析、统计预测、隐私门、备份 v12），待真机验收。
- 语音：系统 SpeechRecognizer 优先（不耗 AI 额度），AI 服务商转写为显式可选入口；代码完成，真机验证 BLOCKED 待 mulin 真机验收。

## 未完成
- FIX-04 本批：README/状态文档收敛；CI Schema 上传仍写死旧版（12/3），需改 workflow（见下）。
- 界面与权限：营养排版、食物库列表、单独选份数、份量抽屉形态、录音权限审计。
- 发版：更新日志重写、本机正式签名、冻结；分发：酷安回复、Topics、F-Droid。

## CI Schema 上传（待 mulin 改 workflow）
`.github/workflows/build-apk.yml` 仍上传 AppDatabase 12.json 与 FoodCatalogDatabase 3.json，应改为 31.json / 6.json 并加 AiDatabase 6.json。当前 token 无 workflow 权限，不能代改。

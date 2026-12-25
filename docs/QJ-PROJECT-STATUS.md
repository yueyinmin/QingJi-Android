# 轻记项目状态（唯一可信基准）

更新：2026-12-25。历史审计/实施报告只作历史记录，基线与数字以本文件和远程 main 代码为准；每次正式发版更新本文件。

| 项目 | 当前值 | 核对来源 |
|---|---|---|
| 版本 | v1.5.7 / versionCode 157（main 开发状态，不等于已正式发版；最新正式版 v1.5.6 已于 2026-12-24 发布，118 项真机验收完成；v1.5.7 饮食贴纸线第一批为升版+抠图地基，待真机验收；update.json 指已发版 v1.5.6，发 1.5.7 时再同步） | app/build.gradle.kts |
| compileSdk / targetSdk / minSdk | 36 / 35 / 26（Android 8.0+） | app/build.gradle.kts |
| 主数据库 / 食物库 / AI 数据库 | Room 36 / 6 / 7（34→35 food_log.stickerPath 饮食贴纸；35→36 food_log.stickerRegion 一图多道菜分件 bbox；v1.5.4 人格快照迁移 6→7） | app/schemas/ 最新 schema |
| 备份 | ZIP V2，payload v12（含识别任务段与生理周期段），兼容旧 JSON 导入 | BackupArchive |
| 系统备份 | 云备份全关；换机直传带主库+照片，AI 对话与 Key 不直传 | data_extraction_rules / backup_rules |
| 相机 | CameraX 应用内相机，CAMERA 按需申请 | AndroidManifest / InAppCamera |
| 动作库 | 302 条 | docs/exercise-library-302 |
| AI 识别 | 拍照/文字/语音持久化任务占位，逐张确认后写入，未确认不计统计；五识别入口统一 ModelGateway 路由（多图探测/备用切换/结构化错误/真取消） | RecognitionTask/Candidate/ModelGateway |
| 测试 | 2050 JVM 单元测试（2026-12-17 本机全量口径） | GitHub Actions |

## 已完成（待真机/发版口径分开）
- 十六项验收（FIX-01 健康同步、FIX-02 备份安全等）2026-12-16 真机全部通过。
- 识别占位链路阶段 0–4 代码完成、CI 绿，待真机验收（杀进程恢复、备份恢复须真机）。
- 生理周期一期代码完成（工具入口、完整引导、双 Tab 月历/分析、统计预测、隐私门、备份 v12），待真机验收。
- 语音：系统 SpeechRecognizer 优先（不耗 AI 额度），AI 服务商转写为显式可选入口；代码完成，真机验证 BLOCKED 待 mulin 真机验收。

## 未完成
- 真机验收：识别占位杀进程恢复/备份恢复、生理周期一期、语音系统识别（BLOCKED，adb 无设备）。
- 发版分发：酷安回复、Topics、F-Droid；GitHub Release 仅到 v1.5.1 首版，v1.5.2 尚未发布。

## CI Schema 上传（已收敛）
`.github/workflows/build-apk.yml` 现上传 `AppDatabase/36.json`、`FoodCatalogDatabase/6.json`、`AiDatabase/7.json`（2026-12-25 核对），与 main 数据库版本一致。

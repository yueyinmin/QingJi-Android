# QJ-NEXT-F 工程稳定化 · 实施报告

- 工单：`QJ-NEXT-F-STABILITY`
- 分支：`feature/qj-next-f-stability`
- 基线：`13fa894`（阶段 E 完成态）
- 完成时间：2026-12-09 12:39
- 真机性能基线：**BLOCKED**

## 1. Gate 执行

| Gate | 结果 |
| :--- | :--- |
| Gate 0 | 工作区 clean，从 `13fa894` 切独立分支 |
| Gate 1 | `docs/audit/QJ-NEXT-F-工程稳定化基线审计.md` |
| Gate 2 | `docs/design/QJ-NEXT-F-工程稳定化设计.md` |
| Gate 3 | README 同步；不做大重构 |
| Gate 4 | 1599 单测全绿，Debug/Release 构建通过 |
| Gate 5 | 本报告 |

## 2. 交付内容

| 项 | 处理 |
| :--- | :--- |
| README 同步 | 过时下载链接改为「当前源码 v1.4.7，未发版」；备份说明改为 `.qjbackup` + 旧 JSON；Room 11/28 表改为「主库 27 / 43 Entity；AI 库 6」；测试 328 改为 1599；Release 体积 3.2MB 改为约 20.6MB |
| 依赖边界 | 实测 `domain/` 无 `androidx.compose.*`、无 DB 单例调用；AI 写库仍走 Proposal/Executor；留档不整改 |
| 大文件 | 不拆分：`AiChatViewModel` / `SleepScreen` / `HomeCards` 需要真机交互回归，无设备时强拆风险大于收益 |
| 轻量容器 | 不引入 Hilt / Koin；现有注入点保留，不做无目标重构 |
| 测试金字塔 | 1599 JVM 单测；不删关键边界用例；`TrainingViewModelB112Test` 既有 flaky 如实留档 |
| 性能基线 | 仅 APK 体积可本地测；其余 8 项无设备/系统版本记录，全部 BLOCKED |
| 许可证 | `license: null`，不擅自加 LICENSE；保留 `THIRD_PARTY_NOTICES.md`，策略交项目所有者 |

## 3. 验证

| 项 | 结果 |
| :--- | :--- |
| 全量单测 | **1599 / 0 失败 / 0 错误 / 0 跳过** |
| 构建 | `assembleDebug` / `assembleRelease` 通过 |
| Release APK | **20,619,453 B**，SHA-256 `ecc24bb8656823742b1f2631c5584218cd2033d8ad4c629f20d2b2baa7260ce3` |
| 冷/热启动、首帧、掉帧、重组、解码、Flow 重复订阅、WorkManager 重复调度、峰值内存 | **BLOCKED**（无真机） |

## 4. 未完成 / 风险

- README 中「未发版」是当前事实；后续发版需单独改链接与版本号。
- 性能基线 8 项无设备，未写任何主观结论。
- 大文件拆分、AppContainer 全量注入：明确不在本阶段做，需真机回归后另立工单。
- 所有阶段分支仍未推送、未合并 main、未发版。

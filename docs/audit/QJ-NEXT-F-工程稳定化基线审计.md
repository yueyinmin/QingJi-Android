# QJ-NEXT-F 工程稳定化 · 只读审计

- 工单：`QJ-NEXT-F-STABILITY`；基线：阶段 E 完成后
- 时间：2026-12-09 12:3x（Gate 1，只读）

## 1. 四态总览

| 项 | 已完成 | 部分完成 | 未完成 | 风险 |
| :--- | :--- | :--- | :--- | :--- |
| 依赖边界 | `domain/` 无 `androidx.compose.*`、无 Room/DB 单例调用 | ViewModel 直接构造 Repository 的情况未全量扫描 | 循环依赖清单 | 单模块工程，不做强制多模块化 |
| 大类拆分 | 不机械拆分；V2/V6.1 已有多个局部抽离 | `AiChatViewModel` / `SleepScreen` / `HomeCards` 仍较大 | 按职责拆分需 UI 真机回归 | 无设备 → 拆分后交互无法验收，暂不大改 |
| 轻量容器注入 | 部分 Repository/ViewModel 支持注入 Fake | 全局 `AppDatabase.get()` 仍存在 | 全量 AppContainer | 不做 Hilt/Koin，避免引入大依赖 |
| 测试金字塔 | 1599 JVM 单测；迁移链有覆盖 | Compose 交互测试少 | 性能基线 | `TrainingViewModelB112Test` 既有 flaky |
| 性能基线 | 构建产物体积可测 | — | 冷/热启动、首帧、掉帧、重组、内存 | 无真机，整组 BLOCKED |
| README / 许可证 | THIRD_PARTY_NOTICES 存在 | README 严重过时 | 许可证策略 | 仓库 `license: null`，禁止擅自加 MIT/Apache |

## 2. README 过时证据

| 位置 | 现状 | 应以什么为准 |
| :--- | :--- | :--- |
| `README.md:7` | 「下载 v1.1.4」 | 当前 `versionCode=147` / `versionName=1.4.7`，未发版 |
| `README.md:108` | 「Room 11 版 / 28 张用户表；迁移链 1→11」 | `AppDatabase.kt:191` version=27；43 个 Entity；迁移链到 27 |
| `README.md:113` | 「328 个单元测试」 | 全量 1599 例 |

## 3. Gate 2 结论

1. 不拆大文件（无真机验收，强行拆风险大于收益），只记录后续候选。
2. 修 README 三处硬过时数据；不改功能描述口径。
3. 输出依赖边界审计文档，明确「domain 不依赖 Compose / DB」实测通过。
4. 性能基线 9 项全部 BLOCKED，严禁写「感觉更快」。
5. 许可证策略留给项目所有者，不新加 LICENSE 文件。
6. 不引入 Hilt / Koin / 新 Agent 框架。

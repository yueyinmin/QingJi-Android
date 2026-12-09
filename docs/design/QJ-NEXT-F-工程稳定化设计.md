# QJ-NEXT-F 工程稳定化设计（Gate 2）

- 依据 `docs/audit/QJ-NEXT-F-工程稳定化基线审计.md`

## 1. 范围（克制）

不推翻 V6.1，不重建 Repository，不强推多模块化，不拆大文件（无真机验收），不引入 Hilt/Koin/新 Agent 框架。

## 2. 修改清单

| 文件 | 改动 |
| :--- | :--- |
| `README.md` | 三处硬过时数据：下载链接/版本、Room 版本与表数、单测数量 |
| `docs/audit/QJ-NEXT-F-工程稳定化基线审计.md` | 依赖边界与风险留档 |
| `docs/implementation/QJ-NEXT-F-实施报告.md` | 交接 |

## 3. 依赖边界

- 实测 `domain/` 无 `androidx.compose.*`、无 `AppDatabase.get()` / `AiDatabase.get()` / `FoodCatalogDatabase.get()`。
- AI 写库仍全部走 Proposal/Executor；本阶段不改。
- ViewModel → Repository 直接构造不作为本阶段整改项：有真机回归能力后再做。

## 4. 测试金字塔

- 已有 1599 JVM 单测；本阶段不为了数字删测试或加无意义测试。
- `TrainingViewModelB112Test` 既有 flaky：多次全量中偶发失败、单独重跑通过；留档，不在无根因前改测试逻辑。
- Compose 关键交互与真机性能：BLOCKED。

## 5. 性能基线

9 项（冷/热启动、首帧、滚动掉帧、重组次数、图片解码、Room Flow 重复订阅、WorkManager 重复调度、峰值内存、APK 体积）只记录可本地测的 APK 体积；其它 8 项设备型号/系统版本缺失 → BLOCKED，严禁主观描述。

## 6. 许可证

仓库 `license: null`。不擅自加 MIT/GPL/Apache 文件；第三方依赖说明保留 `THIRD_PARTY_NOTICES.md`，许可证策略由项目所有者决定。

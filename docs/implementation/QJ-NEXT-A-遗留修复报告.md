# QJ-NEXT-A 遗留风险修复报告

- 时间：2026-12-09 10:49
- 范围：修复阶段 A 实施报告中「可本地修复」的 3 项遗留风险
- 真机类 BLOCKED（跨设备附件恢复、恢复出厂端到端、真实模型）**无法本地消除**，继续如实标注

## 1. 修复项

| 遗留项 | 修复动作 | 证据 |
| :--- | :--- | :--- |
| 睡眠 / 外部健康记录未进备份 | 备份格式升 v10，新增 `sleep` 与 `externalHealthRecords` 两段；`HealthBackup.kt` 负责纯 JSON 映射；恢复时按 version>=10 且段存在才清表灌入；同步清 HC 游标避免旧 token 跳过新记录 | `BackupFormat.VERSION=10`、`ParsedBackup.kt`、`BackupManager.kt`、`HealthBackup.kt` |
| V2 恢复后旧附件残留 | 恢复成功后，仅删除「不被任何 DB 记录引用、不是头像、位于本 App 三个图片目录内」的旧附件；拿不准一律保留 | `BackupArchive.deleteUnreferencedOldAttachments()` |
| 食物库 `fallbackToDestructiveMigration()` | 移除兜底；换库统一走 `prepareFresh()` + `CATALOG_VERSION` 两阶段提交，版本不一致明确失败而非静默清库 | `FoodCatalogDatabase.kt:179-190` |

顺带修复：恢复出厂补清睡眠、外部健康记录、HC 同步记录/状态/日志/快照 6 张表。

## 2. 兼容性

- v1~v9 老备份仍可导入：缺 `sleep` / `externalHealthRecords` 段时不动本机对应表。
- v10 备份的 `payload.json` 仍是原 JSON 结构，只是多两段；旧版 App 读到未知段会忽略（不会崩）。
- 备份 manifest 声明 `payloadFormatVersion=10`，导出域列表补两项。
- 不新增 Room Migration，`app/schemas/` 不变。

## 3. 验证

| 项 | 结果 |
| :--- | :--- |
| `BackupArchiveTest` | **6/6 通过**（新增 v10 睡眠/外部健康往返用例） |
| `FactoryResetCoverageTest` | **1/1 通过** |
| `TrainingB111IntegrationTest`（版本断言改为 10） | **10/10 通过** |
| 全量单测 / 构建 | 随阶段 B Gate 4 一并复跑留档 |

## 4. 仍保留的 BLOCKED / 风险

- 真机跨设备附件恢复、恢复出厂端到端、真实模型 API：无设备 / 无 Key，保持 BLOCKED。
- 合并导入仍跳过档案、训练、自律、品牌/食物组、AI 数据（设计边界，非缺陷）。
- 食物库移除破坏性兜底后，若 `CATALOG_VERSION` 与 Room version 不一致会明确失败；这是刻意选择，需靠换库流程保证一致。

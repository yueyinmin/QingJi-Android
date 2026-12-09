# QJ-NEXT-A · 备份 V2 方案与影响评估（Gate 2）

- 工单：`QJ-NEXT-A-DATA-SAFETY` / `QJ-BACKUP-V2`
- 基线：`27f287f`（分支 `feature/qj-next-a-data-safety`）
- 依据：`docs/audit/QJ-NEXT-A-数据安全基线审计.md`

## 1. 决策矩阵结论

审计确认存在 5 类真实附件路径引用（进度照、饮食图、日记图、食物组封面、AI 消息图），且 AI 消息 `imagePath` 当前连路径都没导出。按工单 A2 决策矩阵：**升级为 ZIP 容器**，扩展名 `.qjbackup`（本质是 ZIP），同时 100% 保留旧 JSON 导入入口。

## 2. 包结构

```
qingji-backup-<stamp>.qjbackup   (ZIP)
├── manifest.json
├── payload.json                  (与现有 v9 exportJson 完全同构)
└── attachments/
    ├── progress/<index>-<safeName>
    ├── food_log/<index>-<safeName>
    ├── diary/<index>-<safeName>
    ├── food_group/<index>-<safeName>
    └── ai_message/<index>-<safeName>
```

`manifest.json` 必填字段：

| 字段 | 说明 |
| :--- | :--- |
| `formatVersion` | 固定 `2` |
| `appVersionName` / `appVersionCode` | 导出端 App 版本 |
| `dbSchemas` | `{main:27, ai:6, catalog:5}` |
| `createdAt` | ISO-8601 UTC |
| `exportedDomains` | 与 payload 实际写出段一致 |
| `payloadChecksum` | payload.json 原始字节的 SHA-256 |
| `attachments` | `{relativePath, sizeBytes, sha256, sourcePath, domain}` 数组 |
| `warnings` | 附件缺失、读取失败等非致命警告 |

附加可选字段 `payloadFormatVersion = 9`，用于复用现有 `parseBackup()`。

## 3. 复用 / 修改 / 新增文件清单

### 复用（不重写）
- `BackupManager.buildJson()` / `parseBackup()` / `restoreInto()` / `restoreAiData()` / `summaryText()`
- `ParsedBackup`、`AiBackup`、`TrainingBackup`、`SelfDisciplineBackup` 及其解析
- 现有 7 份备份测试与 17 份迁移测试

### 修改
| 文件 | 改动 |
| :--- | :--- |
| `BackupManager.kt` | 暴露 `internal exportJsonText()`、`database`、`aiDatabase`、`applySideEffects()`、`restoreAiData()`；新增 `exportV2()` |
| `ParsedBackup.kt` / `AiBackup.kt` | 增加 `withRemappedAttachments(map)`；AI 消息补 `imagePath` 导出/解析 |
| `BackupViewModel.kt` | 增加 `inspect()`、预览状态、`importV2(uri, mode)`；保留旧 `importJson()` |
| `BackupScreen.kt` | 增加 Replace/Merge 选择、解析摘要预览弹窗；旧文案保留 |
| `QingJiRepository.kt` | `factoryReset()` 补齐 6 个缺口 |
| `PhotoDirs.kt` | `clearDirs()` 纳入 `food_group_covers` |

### 新增
| 文件 | 职责 |
| :--- | :--- |
| `domain/BackupManifest.kt` | manifest 数据类 + JSON 编解码 + 常量（限额、版本） |
| `data/backup/BackupArchive.kt` | ZIP 导出/解包/校验、附件安装与路径重映射、两段式预览、Replace/Merge 落库 |
| `test/.../BackupArchiveTest.kt` | 旧格式兼容、附件往返、Zip Slip/Bomb、校验失败、幂等、Merge 去重 |
| `test/.../FactoryResetCoverageTest.kt` | 恢复出厂缺口回归（能 JVM 验证的部分） |

## 4. 数据库影响

- **不改 Room version**，不新增 Entity、不写 Migration、不动 `app/schemas/`。V2 只改变备份容器格式与 DB 内已有路径字段的值。
- `AiBackup` 增加 `imagePath` 字段属于备份 JSON 结构扩展，解析端 `optString(..., "")` 兜底，旧备份读出来是空串，不需要版本迁移。
- `app/schemas/` 无变化。

## 5. 向后兼容

1. `importJson(uri)` 原样保留：老 JSON 仍可导入，行为完全不变（Replace、无附件）。UI 入口保留为「旧版 JSON 导入」。
2. `BackupArchive.inspect()` 先嗅探内容：ZIP magic（`PK\x03\x04`）走 V2；否则按旧 JSON 解析。
3. V2 的 `payload.json` 就是现有 v9 JSON，因此 `parseBackup()` 一行不改即可复用。
4. 旧备份里的路径字符串原样保留，不猜测、不静默改成新路径。

## 6. A3 跨存储事务设计（对工单原文的必要修正）

工单 Stage 2 写「在 Room 事务中完成主 DB、AI DB 及 DataStore 更新」——Android 上 DataStore 与 AI DB 都不可能进入主库的 Room 事务。现状代码已把 DataStore 副作用延后（`BackupManager.kt:585-603`），本次沿用并强化：

```
阶段 1  解包到 staging → 校验 manifest / checksum / 条目数 / 大小 / 路径穿越 → 解析 payload → 产出预览
阶段 2  用户确认后：把附件以唯一新文件名写入正式目录（不覆盖旧文件、不删旧文件）
        → 任何失败：删除刚写入的新文件，DB 零接触
阶段 3  Room 事务内 Replace 或 Merge 落库（路径字段已指向阶段 2 的新文件）
        → 失败：事务自动回滚；删除阶段 2 新文件（此时无人引用）
阶段 4  提交后应用 DataStore 副作用与 AI 库恢复；结果逐项写入报告
        → 附件旧文件在成功后 best-effort 清理，失败只记 warning，绝不影响数据可用性
```

**为什么调整顺序**：把「附件先落、库后写」替代工单的「库先写、附件后移动」，可以避免「DB 已提交但附件移动失败」这个无法用 Room 事务补偿的状态。阶段 2 使用唯一文件名，不覆盖任何旧文件，所以不需要 `backup_old_<uuid>` 也能做到可回滚。报告里逐项记录 DataStore/AI 库结果，不再静默吞错。

## 7. 合并导入（Merge）边界

- Merge 只处理有稳定业务键的核心记录域：体重（date）、饮食（date+餐次+名称+创建时间）、饮水（date+ml+创建时间）、日记（date）、围度（date）、运动（date+类型+时长+创建时间）、断食（date）、进度照（date+路径+创建时间）、自建食物（name）、收藏（name）、使用统计（date+type）。
- 训练 / 自律 / 食物品牌与食物组 / 档案 / AI 配置 / AI 数据在 Merge 模式下**跳过**（避免用不稳定的自增 ID 误合并），报告里明确列出跳过域。
- 用户要完整恢复这些域时选 Replace（有二次确认）。

## 8. 安全限额

| 项 | 上限 |
| :--- | :--- |
| ZIP 条目数 | 5000 |
| 单文件解压后大小 | 50 MB |
| 总解压大小 | 500 MB |
| 路径 | `canonicalPath` 必须位于 staging 目录内；拒绝 `..` 与绝对路径；拒绝重复条目 |

## 9. 风险与 BLOCKED

- 真机跨设备恢复、OPPO/大图场景：**BLOCKED**（无设备），仅 JVM/Robolectric 覆盖。
- `TrainingViewModelB111/B112` 既有 flaky，全量单测可能偶发失败，需单独重跑确认。
- 食物库 `fallbackToDestructiveMigration()` 是既有代码，A 阶段不新增同类用法；是否整改留待 F 阶段依赖边界审计。

# QJ-NEXT-A 数据安全收口 · 实施报告

- 工单：`QJ-NEXT-A-DATA-SAFETY`
- 分支：`feature/qj-next-a-data-safety`
- 基线：`27f287f`（用户明确指令把此前 7 个未推送提交纳入 A 基线；未合并 main、未推送、未 reset）
- 完成时间：2026-12-09 10:40
- 最终 HEAD：`9f021fd8da15845a83a74f6626fc0f46ffc0b423`（分支领先基线 3 个提交）

## 1. Gate 执行情况

| Gate | 结果 | 证据 |
| :--- | :--- | :--- |
| Gate 0 预检 | 通过（有明确基线豁免） | `git status` clean；HEAD `27f287f`；已切独立分支 |
| Gate 1 只读审计 | 完成 | `docs/audit/QJ-NEXT-A-数据安全基线审计.md`（四态表 + 源码路径行号） |
| Gate 2 方案与影响 | 完成 | `docs/design/QJ-NEXT-A-BACKUP-V2-设计.md`（复用/修改/新增清单、DB 影响、兼容方案） |
| Gate 3 编码 | 完成 | 见 §2 变更清单 |
| Gate 4 验证 | 完成（真机项 BLOCKED） | 1576 单测全绿 + Debug/Release 构建通过 |
| Gate 5 交接 | 本报告 | 含 BLOCKED、剩余风险、提交 SHA |

## 2. 变更清单

`git diff --stat 27f287f..HEAD`：**14 文件，+1307 / -32**

| 文件 | 作用 |
| :--- | :--- |
| `docs/audit/QJ-NEXT-A-数据安全基线审计.md` | 七项只读审计，四态表 + 行号证据 |
| `docs/design/QJ-NEXT-A-BACKUP-V2-设计.md` | V2 容器结构、A3 顺序修正理由、Merge 边界、安全限额 |
| `domain/BackupManifest.kt` | manifest 数据类、JSON 编解码、SHA-256、五重限额常量 |
| `data/backup/BackupArchive.kt` | ZIP 导出、两段式预览/导入、附件重映射、Replace/Merge、Zip Slip/Bomb 防护 |
| `data/backup/BackupManager.kt` | 暴露 JSON 序列化/恢复/副作用入口，供 V2 复用（不重写第二套） |
| `data/backup/ParsedBackup.kt` | `withRemappedAttachments()`：饮食/日记/进度照/食物组封面路径重写 |
| `data/backup/AiBackup.kt` | 补 `imagePath` 导出/解析 + AI 消息路径重写（兼容老备份空串） |
| `data/local/PhotoDirs.kt` | 恢复出厂清 `food_group_covers` |
| `data/prefs/UpdateNoticeStore.kt` | 新增 `clear()`，恢复出厂清已读版本标记 |
| `data/repository/QingJiRepository.kt` | 恢复出厂补 AI 任务 2 表、隐私锁、WorkManager、通知栏、更新标记；补 KeyStore 策略说明 |
| `ui/viewmodel/BackupViewModel.kt` | 预览状态、`inspect()`、`importV2()`、报告状态 |
| `ui/screen/BackupScreen.kt` | Replace/Merge 选择、摘要预览、结果告警弹窗 |
| `test/.../BackupArchiveTest.kt` | 5 个用例：V2 往返与重映射、旧 JSON 兼容、路径穿越、校验失败、Merge 去重 |
| `test/.../FactoryResetCoverageTest.kt` | 1 个用例：图片目录（含食物组封面）清理清单 |

## 3. 关键实现决策

1. **备份 V2 = ZIP 容器 `.qjbackup`**：`manifest.json` + `payload.json`（复用原 v9 JSON）+ `attachments/<domain>/...`。旧 JSON 导入入口原样保留。
2. **A3 顺序按工程现实调整**：附件先用唯一新文件名落盘 → 全成功才开 Room 事务改路径 → 事务失败删除新附件。避免「库已提交但附件没到位」这种 Room 无法补偿的状态。设计文档已写明理由。
3. **合并导入有边界**：仅按稳定业务键合并体重/饮食/饮水/日记/围度/运动/断食/进度照/自建食物/收藏/使用统计；档案、训练、自律、品牌/食物组、AI 数据跳过并在报告里列出。用户要完整恢复选 Replace。
4. **不新增 Room Migration**：主库 v27 / AI 库 v6 / 食物库 v5 均未变，`app/schemas/` 未变。
5. **恢复出厂补 6 个缺口**：AI 任务 2 表、食物组封面目录、WorkManager、通知栏、日记隐私锁、更新提示标记；备份目录刻意保留。

## 4. 验证结果

| 项 | 结果 |
| :--- | :--- |
| 新增定向单测 | **6/6 通过**（BackupArchiveTest 5 + FactoryResetCoverageTest 1） |
| 全量单测 | **1576 例 / 0 失败 / 0 错误 / 0 跳过**（241 suites；基线 1570 + 新增 6） |
| `assembleDebug` | 通过 |
| `assembleRelease` | 通过，**20,619,453 B** |
| Release APK SHA-256 | `f252d876e77a11bf2a8ae539b22f846dc5d0f6d9e8c23837f67106dd959c2b71` |
| `adb devices` | 无设备 → Instrumentation / 真机恢复 **BLOCKED** |
| 真实模型 API | 无 Key → 本阶段不涉及，标记 **BLOCKED** |

## 5. 提交记录

```
9f021fd test(backup): 备份V2往返、Zip防护、合并幂等与清理清单回归
bacb0a5 feat(backup): 备份V2 ZIP容器、两段式导入与恢复出厂补漏
02efaa9 docs(audit): QJ-NEXT-A 数据安全只读审计与备份V2方案
```

## 6. 未完成 / 遗留风险 / BLOCKED

| 项 | 状态 | 说明 |
| :--- | :--- | :--- |
| 真机跨设备附件恢复 | **BLOCKED** | 无设备；仅 Robolectric/JVM 验证 |
| 恢复出厂端到端 | **BLOCKED** | `QingJiRepository` 用全局 DB 单例，无法 JVM 注入；已逐行审计 + 图片目录回归 |
| 旧附件文件 | 刻意保留 | 新备份可用后用户可手动清理；避免误删仍被其它记录引用的图 |
| 睡眠 / 外部健康记录 | 未纳入备份 | 审计确认缺口，留待阶段 B 契约冻结后再定；V2 manifest 已声明导出域 |
| 食物库 `fallbackToDestructiveMigration()` | 既有代码未改 | 只读公共库，注释说明不丢用户数据；本阶段未新增同类用法，留待 F 阶段治理 |
| `TrainingViewModelB111/B112` 既有 flaky | 本次未复现 | 全量单测一次通过；历史记录为三次中两次失败、单独重跑通过 |
| 未推送 / 未合并 / 未发版 | 是 | 按工单红线执行，等用户决定 |

## 7. 阶段 A 验收门禁对照

- [x] 只读审计报告落盘且逐域有源码证据
- [x] `QJ-BACKUP-V2` 设计与格式兼容说明落盘
- [x] 旧版 JSON 仍可正常读取恢复（定向单测覆盖）
- [x] 图片/附件可随备份迁移且恢复后正常引用（JVM/Robolectric 覆盖；真机 BLOCKED）
- [x] API Key 不泄漏至明文备份与日志（保持既有约束，审计确认）
- [x] 恢复失败无半成品（新附件唯一文件名 + 删除补偿）；恢复出厂无遗留（缺口已补，真机 BLOCKED）
- [x] 数据库迁移无 `fallbackToDestructiveMigration`（A 阶段未新增；食物库既有项如实标注）
- [x] 无法在本地/无真机运行的测试已明确标注 `BLOCKED`

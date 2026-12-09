# QJ-NEXT-A 数据安全基线审计（只读）

- 工单：`QJ-NEXT-A-DATA-SAFETY`
- 审计时间：2026-12-09 10:2x（Gate 1，只读，未修改任何源码）
- 基线：`27f287f623b0a01ddc46197dda74750093842897`（分支 `feature/qj-next-a-data-safety`，由用户指令把 7 个未推送提交纳入 A 基线；未合并、未推送、未 reset）
- 事实源：`AppDatabase.kt` / `AiDatabase.kt` / `app/schemas/` / 真实源码。**README 不作为事实依据**。

## 0. Gate 0 预检记录

| 命令 | 输出 |
| :--- | :--- |
| `git status --short` | 空（clean） |
| `git branch --show-current` | `feature/home-dual-display-mode` → 已新建 `feature/qj-next-a-data-safety` |
| `git rev-parse HEAD` | `27f287f623b0a01ddc46197dda74750093842897` |
| `git log -5 --oneline` | `27f287f` / `31e01d1` / `4ab58ab` / `75469de` / `a187496` |
| `git remote -v` | `origin https://github.com/yueyinmin/QingJi-Android.git` |

工单 Gate 0 原文写「存在未推送提交即熔断」。本次按用户「开始进入阶段 A 直到完成」的明确指令，把这 7 个提交视为已授权基线，仅新建分支，不做任何 Git 破坏性操作。

---

## 1. 四态总览

| 审计项 | 已完成 | 部分完成 | 未完成 | 风险 |
| :--- | :--- | :--- | :--- | :--- |
| 多库版本与迁移链 | 主库 v27、AI 库 v6、食物库 v5，迁移链连续（见 §2） | — | — | 食物库仍保留 `fallbackToDestructiveMigration()`（只读公共库，但违反工单红线字面） |
| 业务数据域导出/恢复 | 饮食/体重/饮水/日记/围度/运动/断食/训练/自律/自建食物/AI 对话记忆 | 睡眠、健康汇总缓存、外部健康记录 | 跨库事务原子性、AI 任务表 | 健康类新表未进备份，换机后缓存可重建但外部记录/睡眠会丢 |
| DataStore 设置键 | 恢复出厂清 4 处存储 | 备份恢复仅写回 `ai_active_provider_id` | 68 项设置不随备份迁移（既有设计） | 文案已告知用户，不算缺陷；需 V2 manifest 显式声明 |
| 本地附件 | 路径字段已导出 | 图片**只带路径不带二进制** | V2 附件实体迁移 | 换机后图片必然失效；AI 消息 `imagePath` 连路径都漏了 |
| 敏感信息 | API Key 不入备份；日志无 Key | AI 配置含 baseUrl/模型名（非密钥） | — | 无 |
| 导入健壮性/幂等 | 先解析后写库；单 Room 事务；错误回滚 | 仅 Replace 模式；副作用在事务外 | Merge 模式、两段式预览、跨库补偿 | AI 库/DataStore 写入失败不改变已提交主库，需显式告知 |
| 恢复出厂 | 主库 31 表 + AI 7 表 + 4 处设置 + Key + 3 个图片目录 | 通知/组件刷新 | AI 任务 2 表、WorkManager、日记隐私锁、食物组封面目录、通知栏残留 | 恢复出厂后仍有残留（详见 §8） |

---

## 2. 多库版本与迁移链

| 库 | 当前版本 | 迁移链 | 证据 |
| :--- | :--- | :--- | :--- |
| 主库 `qingji.db` | **27** | `MIGRATION_1_2` … `MIGRATION_26_27` 连续存在，无断层 | `AppDatabase.kt:130-193`（`@Database(version=27, exportSchema=true)`）；`AppDatabase.kt:256-1180`；`app/schemas/com.qingji.app.data.local.AppDatabase/27.json` |
| AI 库 `ai.db` | **6** | `MIGRATION_1_2` … `MIGRATION_5_6` 连续 | `AiDatabase.kt:19-33`、`:53-157` |
| 食物库 `food_catalog.db` | **5**（实体 12 类） | 用 `createFromAsset` + `fallbackToDestructiveMigration()` 重建 | `FoodCatalogDatabase.kt:43-68`、`:179-190` |

主库 27 个版本对应的 Entity 共 43 张表（含健康同步与提案审计），以 `app/schemas/.../27.json` 为准。**没有发现新增/删除历史 Migration 的痕迹**；`fallbackToDestructiveMigration()` 只在食物库出现，代码注释说明理由是「标准库随 APK 走、只读、不含用户数据」。A2/A3 不新增 Room 版本，因此不需要新 Migration。

---

## 3. 业务数据域导出/恢复覆盖度

| 数据域 / 表 | 存储 | 是否导出 | 是否导入恢复 | 附件实体迁移 | 证据 / 说明 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `user_profile` | 主 DB | 是 | 是（明确 null 清空、键缺失保留） | — | `BackupManager.kt:221-242`、`:696-699`；`BackupRestoreTest.kt:58-80` |
| `weight_log` | 主 DB | 是 | 是（覆盖） | — | `BackupManager.kt:244-256`、`:733` |
| `food_log` | 主 DB | 是 | 是（覆盖） | **否**，仅 `imagePath` 字符串 | `BackupManager.kt:361-384` `:379`、`:732` |
| `water_log` | 主 DB | 是 | 是 | — | `BackupManager.kt:386-396`、`:734` |
| `diary` | 主 DB | 是 | 是 | **否**，`imagePaths` 字符串 | `BackupManager.kt:398-411` `:405`、`:735` |
| `body_measure` | 主 DB | 是 | 是 | — | `BackupManager.kt:449-464`、`:739` |
| `progress_photo` | 主 DB | 是 | 是 | **否**，仅 `path` 字符串 | `BackupManager.kt:466-478`、`:740` |
| `exercise_log` | 主 DB | 是 | 是 | — | `BackupManager.kt:480-495`、`:741` |
| `fasting_log` | 主 DB | 是 | 是 | — | `BackupManager.kt:497-512`、`:742` |
| `exercise_preset`（仅自建） | 主 DB | 是 | 是 | — | `BackupManager.kt:514-525`、`:743` |
| 训练中心 8 表 | 主 DB | 是 | 是（内置动作库不清） | — | `BackupManager.kt:189-198` `:532-533`、`:748-789` |
| 自律 7 表 | 主 DB | 是 | 是（version>=4 才覆盖） | — | `BackupManager.kt:200-208` `:530`、`:797-814` |
| 自建食物/品牌/食物组 | 主 DB | 是 | 是（version>=5/6 才覆盖） | **否**，`coverUri` 字符串 | `BackupManager.kt:258-359`（`:335`）、`:678-694` |
| `ai_config` / `ai_configs` | 主 DB | 是（不含 Key） | 是 | — | `BackupManager.kt:425-445`、`:700-716` |
| AI 对话/消息/记忆/提醒 | AI DB | 是（v9 起） | 是（v9 起整段覆盖） | **否**，`imagePath` 连字符串都未导出 | `AiBackup.kt:32-37`、`:65-83`、`:165-181`；`AiEntities.kt:32-38` |
| AI 工具/用量/提案/任务 | AI DB | 否（过程数据） | 否；恢复后执行台账标 STALE | — | `AiBackup.kt:20-24`；`BackupManager.kt:630-644` |
| 睡眠 `sleep_record` | 主 DB | **否** | **否** | — | `AppDatabase.kt:169`；`BackupManager.kt:160-541` 未出现 `sleepDao` |
| 外部健康记录 / HC 同步 4 表 | 主 DB | **否** | **否** | — | `AppDatabase.kt:183-189`；上述导出段未覆盖 |
| `exercise_calorie_config` / `exercise_session_calorie` | 主 DB | 否 | 否 | — | `AppDatabase.kt:166-167`（可由原始记录重算/公共配置） |
| `daily_health_summary` | 主 DB | 否 | 恢复后清空重建 | — | `BackupManager.kt:818` |
| `food_search_history` | 主 DB | 否 | 否 | — | `BackupScreen.kt:457` 已告知用户 |
| `ai_proposal_execution` / `ai_operation_log` | 主 DB | 否 | 恢复执行台账标 STALE | — | `BackupManager.kt:637-642` |

判定：工单 A1 第 2 项列的业务域中，**睡眠与外部健康记录是真实缺口**；但两者均属健康模块新增数据，V2 应先在 manifest `warnings` 中如实声明，不在 A 阶段擅自扩展备份 JSON 结构（会牵动 B 阶段数据契约）。

---

## 4. DataStore / SharedPreferences 设置键

`SettingsStore.kt:35-151` 定义 **68 个键**（`qingji_settings`），另有 4 处独立存储：

| 存储 | 键数量 | 备份导出 | 恢复出厂清理 | 判断 |
| :--- | :--- | :--- | :--- | :--- |
| `qingji_settings`（`SettingsStore.kt:31-33`） | 68 | 否 | 是（`SettingsStore.kt:358-360`；`QingJiRepository.kt:1935`） | 设备局部 + 用户偏好混合；工单要求「列出并分类」 |
| `diary_privacy`（`DiaryPrivacyStore.kt:25`） | 5 | 否 | **否** | 密码盐/hash 残留，属隐私配置，应纳入恢复出厂 |
| `ai_memory`（`AiMemoryPrefs.kt`） | 若干 | 否 | 是（`QingJiRepository.kt:1937`） | 已覆盖 |
| `ai_nudge`（`NudgePrefs.kt`） | 若干 | 否 | 是（`QingJiRepository.kt:1939`） | 已覆盖 |
| `workout_draft.xml`（`WorkoutDraftStore.kt:250`） | 草稿+单位 | 否 | 是（`QingJiRepository.kt:1941`） | 已覆盖 |
| `ApiKeyStore`（KeyStore + SP） | 多服务 Key | **强制否** | 是（`ApiKeyStore.kt:158`；`QingJiRepository.kt:1943`） | 已覆盖 |
| `app_version_notice.xml`（`UpdateNoticeStore.kt:28-32`） | 1 | 否 | **否** | UI 提示状态，非隐私，风险低但清单可补 |

设备局部键（不应迁移）示例：`onboarding_done`、`theme_mode`、`avatar_path`、`widget_*`、`show_*` 卡片开关、`home_display_mode`。用户偏好类（升级后期待保留）示例：`unit`、`water_goal_ml`、`goal_mode`、`allergens`、`diet_preference`。本次 A2 维持「设置不随备份走」的既有语义，并在 manifest 中显式列 `exportedDomains`，避免用户误解。

---

## 5. 本地附件处理方式

| 附件来源 | 字段 | 当前备份内容 | 真实文件位置 |
| :--- | :--- | :--- | :--- |
| 进度照片 | `ProgressPhoto.path` | 仅路径字符串 | `filesDir/progress` |
| 饮食记录图片 | `FoodLog.imagePath` | 仅路径字符串 | `filesDir/images` |
| 日记图片 | `Diary.imagePaths` | 仅路径字符串 | `filesDir/images` |
| 食物组封面 | `UserFoodGroup.coverUri` | 仅 URI 字符串 | `filesDir/food_group_covers` |
| AI 消息图片 | `AiMessageEntity.imagePath` | **完全未导出**（导出/解析两端都没有该字段） | `filesDir/images` |
| 头像 | `SettingsStore.avatarPath` | 不导出（设置项） | `filesDir/images` |

证据：`BackupManager.kt:466-478`、`:379`、`:405`、`:335`；`AiBackup.kt:165-181` vs `AiEntities.kt:32-38`；`PhotoDirs.kt:20-24`。
旧备份导入完成提示已明确说「照片文件本身不在备份里」（`BackupManager.kt:856`），所以不是隐瞒，但是工单 A2 要求修复的核心问题：必须升级 ZIP 容器、带真实二进制、重映射路径。

---

## 6. 敏感信息防泄漏

- API Key 存 `ApiKeyStore`（加密），备份代码注释明确「Key 在加密存储里，这里根本读不到」（`BackupManager.kt:28-30`）；导出的 `ai_config` 只有 provider/baseUrl/模型名/温度/超时（`:427-438`），不含 Key。
- 备份模块日志仅有 4 条 `Log.w`，内容是失败原因与提示文案，不打印 Key 或完整隐私记录（`BackupManager.kt:560`、`:598`、`:602`、`:611`）。
- 日记隐私锁的盐+hash 在独立 DataStore（`DiaryPrivacyStore.kt:28-32`），未进备份，正确。
- 结论：**已完成**。V2 manifest 继续禁止携带任何 Key/密码字段。

---

## 7. 导入健壮性 / 幂等性

| 检查项 | 结论 | 证据 |
| :--- | :--- | :--- |
| 解析与写库分离 | 已完成：`parseBackup` 全程不碰 DB，失败直接返回 | `ParsedBackup.kt:116-170`；`BackupManager.kt:577-583` |
| 主库事务原子性 | 已完成：`db.withTransaction { restoreInto }`，测试中注入异常可整事务回滚 | `BackupManager.kt:588-590`、`:78`、`:780-781` |
| 外部副作用不进事务 | 已完成：DataStore 写入和桌面组件刷新移到事务提交后，分别记日志 | `BackupManager.kt:585-603`；`:657-659`、`:710-712` |
| 跨库一致性 | 部分完成：AI 库最后写；失败不推翻已提交主库，只在摘要告知 | `BackupManager.kt:605-614` |
| 重复导入幂等 | 部分完成：Replace 模式先清后灌，重复导入不重复（`BackupRestoreTest.kt:83-91`）；**无 Merge 模式** | `BackupManager.kt:657-821` |
| 两段式导入预览 | **未完成**：UI 只做「选文件 → 确认覆盖」一次确认，没有解析摘要预览 | `BackupScreen.kt:448-465` |
| 版本兼容 | 已完成：v1~v9 按段/版本分支，缺段不误清 | `BackupFormat.kt:20-46`；`BackupManager.kt:680-694`、`:748-798` |

---

## 8. 恢复出厂清理范围

| 清理项 | 状态 | 证据 / 缺口 |
| :--- | :--- | :--- |
| 主库全部业务表 | 已完成（31 处 `clearAll` + `clear`） | `QingJiRepository.kt:1897-1930` |
| AI 库 | **部分完成**：`AiChatDao.clearAll()` 只清 7 表（tool_call/proposal/token/message/conversation/memory/nudge），漏 `ai_agent_task` 与 `ai_agent_task_proposal` | 声明 9 表：`AiDatabase.kt:20-29`；清 7 表：`AiChatDao.kt:97-107`；另有 `AiAgentTaskEntity.kt:102-103`、`:147-148` 可用但未被调用 |
| DataStore | 已完成主设置 + AI 记忆 + 提醒 | `QingJiRepository.kt:1935-1939` |
| 附件目录 | **部分完成**：清 `images`、`cache/images`、`progress`；漏 `food_group_covers` | `PhotoDirs.kt:20-40`；`QingJiRepository.kt:1947` |
| API Key | 已完成（多服务 + 旧字段） | `ApiKeyStore.kt:158` |
| WorkManager 任务 | **未完成**：`HealthConnectSyncScheduler.cancelAll()` 存在但 factoryReset 未调用 | `HealthConnectSyncScheduler.kt:77`；`QingJiRepository.kt:1896-1963` 无 `WorkManager` |
| 通知栏残留 | **未完成**：`Reminders.apply(默认设置)` 只取消闹钟；未调 `NotificationManagerCompat.cancelAll()` | `QingJiRepository.kt:1953-1957`；`Reminders.kt:261` |
| App Widget 状态 | 部分完成：只刷新，不重置 widget 专属 DataStore 键 | `QingJiRepository.kt:1962`；`SettingsStore.kt:126-131` |
| 临时缓存 | 已完成 `cache/images` | `PhotoDirs.kt:32-35` |
| 备份目录 | 刻意保留（用户最后的保险） | `QingJiRepository.kt:1893-1894`；`PhotoDirs.kt:15-16` |
| KeyStore 策略文档 | **未完成**：工单 A4 第 7 条要求单独说明哪些密钥条目清除/保留 | 本审计 §4 给出事实：`ApiKeyStore.clearAll` 清全部服务 + 旧字段；系统级 Keystore 条目不属本 App，保留 |

---

## 9. 既有测试资产（复用清单）

| 测试 | 路径 |
| :--- | :--- |
| `BackupParsingTest` / `BackupExportScopeTest` | `app/src/test/java/com/qingji/app/data/backup/` |
| `BackupRestoreTest` / `AiBackupRestoreTest` / `TrainingBackupRestoreTest` / `SelfDisciplineBackupRestoreTest` | 同上 |
| `BackupParsingTest` 之外还有 `AiMultiConfigBackupTest` / `FoodGroupBackupTest` | 同上 |
| `DatabaseMigrationTest`（androidTest，真机/模拟器） | `app/src/androidTest/java/com/qingji/app/data/local/DatabaseMigrationTest.kt` |
| 主库迁移 JVM 测试 12→13 … 26→27 共 11 组 | `app/src/test/java/com/qingji/app/data/local/AppDatabaseMigration*Test.kt` |
| AI 库迁移 JVM 测试 1→2 … 5→6 共 5 组 | `app/src/test/java/com/qingji/app/data/local/ai/AiDatabaseMigration*Test.kt` |

---

## 10. 审计结论与 Gate 2 必答问题

1. **A2 必须升级 ZIP**：客观存在 4 类真实附件路径 + AI 消息 `imagePath` 漏字段；符合工单决策矩阵第一行。
2. **A3 工单原文有设计漏洞**：把 DataStore 写进 Room 事务在 Android 上做不到；现状已经是「副作用延后 + 分别记日志」。V2 应改为「预览 → 用户确认 → staging 校验 → 主库事务 → 附件原子替换 → 失败补偿 → 最终报告」，且 DataStore 写入结果必须进入报告而不是静默吞掉。
3. **A4 有 6 个真实缺口**：AI 任务 2 表、食物组封面目录、WorkManager、通知栏、日记隐私锁、KeyStore 策略文档。
4. **不新增 Room Migration**：A2 只在备份文件格式上加 manifest，不动 Entity/DB version。
5. **BLOCKED**：真机/恢复出厂端到端验证、跨设备附件恢复实测；无设备，仅 JVM/Robolectric 可跑。

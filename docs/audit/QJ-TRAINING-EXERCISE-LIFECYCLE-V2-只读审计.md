# QJ-TRAINING-EXERCISE-LIFECYCLE-V2 只读审计

审计时间：2026-12-05（GMT+8）
审计对象：轻记 Android 工程 `QingJi-Android-phase2`
审计性质：阶段 A 只读审计；审计期间未改代码、未改用户文件。

## A1 当前仓库状态

| 项目 | 实测结果 |
|---|---|
| 仓库路径 | `C:/qingji-git/QingJi-Android-phase2` |
| 审计前分支 | `feature/cardio-met-v1` |
| 审计前 HEAD | `9965704152e3fd40ecb59048c7e95dbda9bd2a2f` |
| 功能分支 | `feature/training-exercise-lifecycle-v2`（从上述 HEAD 创建） |
| versionCode / versionName | `147 / 1.4.7`（`app/build.gradle.kts:125-126`） |
| Room 数据库版本 | `26`（`AppDatabase.kt:187`） |
| 工作区状态 | 创建分支前 `git status --porcelain` 为空，无未提交修改 |
| V2.1 是否已合入 | 是。`944db89` 是当前分支祖先 |
| MET V1 是否已合入 | 是。`421910f` 是当前分支祖先 |
| MET V1.1 部分实现 | 未发现独立实现；仅 V1 的幂等写入与动作级覆盖存在，不具备 MET 修改/清除 Proposal |
| 真机/模拟器 | `adb devices` 列表为空；当前环境不能执行真机验收 |

结论：当前基线是 MET V1 的 docs commit，包含 V2.1 与 MET V1 全部功能；本工单在最新 HEAD 上新建分支，不覆盖历史分支。

## A2 所有动作创建入口审计

| 入口 | 实际代码位置 | 创建方式 | Validator | Repository | 动作 UUID | MET 支持 | 结论 |
|---|---|---|---|---|---|---|---|
| 管理页创建 | `CustomExerciseManageScreen.kt` → `CustomExerciseCreateSheet.kt` | 正式 `ExerciseEntity`，力量/有氧分表单 | 是，力量/有氧双 Validator，Repository 再校验 | `TrainingRepository.addCustomStrengthExercise/addCustomCardioExercise` | 新建 `user-UUID` | 有氧支持 | 合规 |
| 训练动作选择器创建 | `TrainingComponents.kt:794` `ExercisePickerSheet` → `TrainingActiveScreen.kt:406-439` | V2.1 已统一打开完整创建表单 | 是 | 同上 | 新建 `user-UUID` | 有氧支持 | 合规 |
| 训练页其他添加动作 | `TrainingActiveScreen.kt:382-411` | 只打开 `ExercisePickerSheet`，不再直写 | 是 | 同上 | 创建后 `vm.addExercise(entity)` 加入草稿 | 有氧支持 | 合规 |
| AI 创建 | `AiActionCardGenerator.forCustomStrengthExercise/forCustomCardioExercise` → `ProposalManager.confirm` → `CustomExerciseProposalExecutors` | 候选卡 + 用户确认 | 卡片与 Executor/Repository 均校验 | 只调 Repository，不直接 DAO | Executor 创建，UI 不预先写库 | 有氧支持 | 合规 |
| 动作库「记录运动」页新建 | `ExercisePickerScreen.kt:335-380` → `ExerciseViewModel.addCustomExercise(name, met)` → `QingJiRepository.addCustomExercise` | 写 `exercise_preset`，category=`自定义` | 无正式动作 Validator；仅界面检查名称与 MET 0.5–20 | 不是 TrainingRepository 正式动作入口 | 无 ExerciseEntity UUID | 有（写在 preset.met） | **不合规：需纳入统一创建机制** |
| 旧轻量正式动作入口 | `TrainingRepository.addCustomExercise(name, category)`，`TrainingViewModel.addCustomExercise(name, category)` | 只写 `name/category/isBuiltIn=false`，`recordType` 留空 | 无 | 直接 DAO insert | 有 `user-UUID` | 无 | **旧接口仍存在，虽当前训练页 UI 不再调用，仍是绕过 Validator 的正式动作写入路径，必须移除或收口** |

补充：`QingJiRepository.addCustomExercise(name, met)` 写的是 `ExercisePreset`，用于 `exercise_log` 快速记录，不是 `ExerciseEntity`，没有正式动作 UUID。它与管理页/训练页中的自定义动作不是同一套数据。

## A3 「其他 · 天龙人」专项结论

界面文案来自 `TrainingActiveScreen.kt:693-710`：卡片标题为 `"$typeLabel · ${draft.name}"`；当 `type == ExerciseRecordType.OTHER` 时 `typeLabel = "其他"`。

1. 「其他」：`TrainingItemMapper.resolveType()` 对未知/空 `recordType` 且无法按 UUID 映射、名称、exerciseType 推断时返回 `ExerciseRecordType.OTHER`。
2. 「天龙人」：`DraftExercise.name`，来自被选中的 `ExerciseEntity.name`；不是独立临时记录表的字段。
3. 数据类/Entity：`DraftExercise` → `WorkoutItem.Other` → `WorkoutExercise.itemMetaJson`；动作来源是 `ExerciseEntity`（`exercise` 表）。
4. 添加入口：旧版 `TrainingViewModel.addCustomExercise(name, category)` 会调 `TrainingRepository.addCustomExercise(name, category)`；后者用名称查重并复用已有行，然后 `exerciseDao.insertAll()`。当前 UI 已改走完整表单，但历史行仍可能由旧入口产生。
5. 最终写入：`exercise` 表；`uuid = user-<UUID>`；`isBuiltIn=false`；`recordType=""`。
6. 与 `ExerciseLog`：不直接写 `exercise_log`；训练保存时进 `workout_session` + `workout_exercise`。
7. 与 `WorkoutSession`：是，保存后属于一场正式训练。
8. 热量计算：`WorkoutItem.Other` 只有时长/次数；`saveUnifiedSession` 只把 STRENGTH 与 null 类型行纳入 `settleStrengthSession`，OTHER 不生成 MET 热量，卡片提示「不生成估算热量」与实际一致。
9. 每日统计：该 Other 行本身没有热量；同场若有力量/有氧则按既有账本汇总，不会给 Other 伪造 MET。
10. UUID 一致性：管理页与训练页都从 `exercise` 表读同一个 `uuid`；名称唯一索引保证同名只有一行。若「天龙人」由旧入口创建，则两处是**同一个 ExerciseEntity UUID**，但 `recordType` 为空，导致训练页显示 OTHER。若由 V2 表单创建，则 recordType 为 STRENGTH/CARDIO，不会显示「其他」。

根因不是「训练页存在另一套临时动作数据」，而是**旧轻量入口写入的正式动作缺少 recordType，编辑能力又缺失，用户无法把它补成力量/有氧资料**。

## A4 现有 MET 架构

已确认以下调用链真实存在：

- 配置实体：`ExerciseCalorieConfigEntity`，表 `exercise_calorie_config`，`exerciseId = 自定义动作 UUID` 表示动作级覆盖，`exerciseId = ''` 表示类型默认。
- DAO：`HealthDaos.kt` 提供 `findAllActionOverrides()`、`deleteByExerciseId()`、`findByExerciseId()`、`insertMissing()`。
- Repository：`HealthRepository.actionMetOverrides()`、`saveActionMet()`、`deleteActionMet()`、`metFor()`。
- 创建：`TrainingRepository.addCustomCardioExercise()` 在 `db.withTransaction` 内写动作 + `saveActionMet()`。
- 计算：`TrainingViewModel.metOverrides/metForExercise()` → `NonStrengthEditorCard` → `ExerciseCalculator.estimate()` → `WorkoutItem.Cardio.calculatedKcal` → `WorkoutCalorieCalculator` → `saveUnifiedSession()` → `exercise_session_calorie`。
- 公式：`MET × 体重kg × 时长h`，强度系数 0.85/1.00/1.15，未改算法。
- 历史保护：训练保存时把 `calculatedKcal`、weightSnapshot、method/version 写入明细与账本快照；修改 MET 不会回写已完成训练。

问题：
1. `saveActionMet()` 使用 `insertMissing()`，只适合创建，不能修改已有 MET。
2. `TrainingViewModel.metOverrides` 是一次性 `flow { emit(...) }`，MET 修改后不会自动刷新。
3. 尚无 `CUSTOM_CARDIO_MET_UPDATE` Proposal/Executor。
4. 尚无真实 Room 的事务回滚测试覆盖「动作成功、MET 失败」。

## A5 现有 Proposal 架构

- 数据模型：`AiProposalEntity`（AI 库展示）+ `AiProposalExecutionEntity`（主库权威）。
- 状态：`PENDING_CONFIRMATION / EXECUTING / EXECUTED / REJECTED / IGNORED / STALE / FAILED / EXPIRED`。
- `ProposalManager.updatePending()` 只允许修改 `PENDING` 提案，并校验 `afterJson` 为合法 JSON；修改后 `updatedAt` 改变，`idempotencyKey()` 随 afterJson 改变。
- `ProposalManager.confirm()` 先查幂等键，再检查 `targetExists/currentVersion == baseVersion`，在 `mainDb.withTransaction` 内调用 Executor、写执行台账与操作日志；CAS 失败标 STALE，异常标 FAILED。
- 自定义动作 Executor 只调用 Repository，AI 不直接写 DAO。
- 已有原卡片更新能力：`applyPendingProposalRevision()` 已用 `updatePending()` 修改食物卡；证明架构支持 PENDING 原卡片补充，不需要绕过 CAS。
- 缺口：`AiIntentRouter` 的 ACTION_UPDATE 正则不识别「MET 应该填多少」；`CustomExerciseActionCard` 的 `remember(proposal.id)` 不随 `afterJson` 更新；没有已有动作 MET 更新 Proposal。

结论：Proposal 架构允许安全实现阶段 D/E；实现必须继续使用 `updatePending()` + `confirm()`，不得直接改已确认提案或直接 DAO 写 MET。

## A6 审计结论与实施边界

必须收口：
1. 移除 `TrainingRepository.addCustomExercise(name, category)` 与 `TrainingViewModel.addCustomExercise(name, category)` 的正式动作轻量写入路径。
2. 动作库 `ExercisePickerScreen` 的「新建」改为统一 `CustomExerciseCreateSheet`，创建正式动作并进入训练/快速记录。
3. 管理页增加详情编辑，原地按 UUID 更新，力量/有氧与 MET 全部可维护。
4. MET 保存/修改/清除共用 Validator + Repository；AI 修改走 ProposalManager。
5. 补齐真实 Room 事务测试、UUID/历史快照保护测试。
6. 不改数据库版本、不改 MET 公式、不引入第二套动作表或 MET 表、不支持时长+距离组合模式。

真机验收：当前 `adb devices` 为空，本审计不宣称任何真机项目通过；报告和最终验收中必须逐项标注未执行。

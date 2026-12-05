# QJ-TRAINING-EXERCISE-LIFECYCLE-V2 实施报告

## 1. 基线与交付信息

| 项目 | 结果 |
|---|---|
| 工单 | `QJ-TRAINING-EXERCISE-LIFECYCLE-V2`：轻记｜训练动作全生命周期统一与 MET 数据管理闭环 |
| 基线分支 | `feature/cardio-met-v1` |
| 基线 HEAD | `9965704152e3fd40ecb59048c7e95dbda9bd2a2f` |
| 实施分支 | `feature/training-exercise-lifecycle-v2` |
| 代码提交 | `59c0f3b9078d52ecf0f70ad8bed5c46a21bf0a4e` |
| 版本 | `147 / 1.4.7` |
| Room 数据库 | `26`，未升级 |
| 真机/模拟器 | `adb devices` 为空，真机验收未执行 |

阶段 A 只读审计见 `docs/audit/QJ-TRAINING-EXERCISE-LIFECYCLE-V2-只读审计.md`。本报告只记录已实际完成并通过自动化验证的内容。

## 2. 工单约束执行情况

| 约束 | 执行情况 |
|---|---|
| 不重构整个运动系统 | 已遵守；只在既有 `ExerciseEntity`、Validator、Repository、ProposalManager 链路上收口 |
| 不升级数据库 | 已遵守；DB 仍为 26，无新表、无字段迁移 |
| 不删除重建动作 | 已遵守；力量/有氧编辑均为原 UUID 原地 `update` |
| 不修改历史热量 | 已遵守；有真实 Room 测试断言三个历史快照不变 |
| AI 不直接写 DAO | 已遵守；AI 只生成 Proposal，确认后由 Executor 调 Repository |
| 不绕过 ProposalManager | 已遵守；创建、更新原卡、确认均走 `create/updatePending/confirm` |
| 不实现“时长 + 距离”组合模式 | 已遵守；未引入新模式 |

## 3. 实际修改文件与原因

### 3.1 创建入口统一

- `TrainingRepository.kt`
  - 删除旧轻量接口 `addCustomExercise(name, category)`。
  - `addCustomCardioExercise` 补齐 `description`、MET 校验、事务内写动作与 MET。
  - 新增按 UUID 原地编辑力量/有氧接口，编辑保留原 UUID。
  - 新增 `findCustomExercise()` / `customActionMet()`。
  - 删除动作与 MET 清理放入同一事务，并注入 `metHook` 供失败回滚测试。
- `TrainingViewModel.kt`
  - 删除旧轻量入口。
  - `metOverrides` 从一次性 Flow 改为 `observeActionMetOverrides()` 实时观察。
- `QingJiRepository.kt`
  - 删除 `addCustomExercise(name, met)`，不再写 `ExercisePreset` 作为“新建运动”入口。
- `ExercisePickerScreen.kt`
  - 删除旧“新建运动”预设弹窗，改为力量/有氧类型选择 + 统一 `CustomExerciseCreateSheet`。
  - 新增创建后回调，正式动作直接进入训练/快速记录。
- `QingJiAppRoot.kt`
  - 创建力量动作后进入 `strengthQuick(uuid)`；有氧动作入训练草稿并进入训练页。
- `TrainingComponents.kt`
  - 训练动作选择器在“全部”筛选下先选择力量/有氧，再打开正式创建表单。
- `TrainingActiveScreen.kt`
  - 有氧创建调用统一表单并传说明字段。
- `CustomExerciseCreateSheet.kt`
  - 同一表单支持创建与编辑；编辑时回显数据库原始名称、字段、记录方式和 MET。
  - 编辑模式显示动作 UUID 与“历史训练不变”提示。
- `ExerciseViewModel.kt`
  - 删除预设写入入口；新增力量/有氧原地编辑和 `customActionMet()`。
- `CustomExerciseManageScreen.kt`
  - 列表项整体可点击进入详情编辑；删除按钮独立。
  - 力量显示主肌群/器械，有氧显示记录方式。
  - 有氧详情支持修改/清除 MET、AI 建议、动作说明。

### 3.2 MET 数据闭环

- `HealthDaos.kt`
  - 新增 `observeAllActionOverrides()`、`findByExerciseIdAny()`、`updateActionMet()`。
- `HealthRepository.kt`
  - 新增 `observeActionMetOverrides()`、`actionMetValue()`。
  - `saveActionMet()` 从只插入改为按 UUID 幂等更新/插入，解决“修改已有 MET 无效”。
- `TrainingRepository.kt`
  - 创建、编辑、删除均复用同一 MET 写入/清理入口；不同 UUID 严格隔离。
- `CustomExerciseManageScreen.kt` / `CustomExerciseCreateSheet.kt` / `TrainingViewModel.kt`
  - MET 修改后训练页实时读取新覆盖值，并继续沿用既有 `ExerciseCalculator.estimate()`。

### 3.3 AI Proposal 闭环

- `AiActionCardGenerator.kt`
  - 新增 `generateWithExercises()` 与 `forCustomCardioMetUpdate()`。
  - 只按动作名精确匹配已有自定义有氧动作，按 UUID 绑定目标，`baseVersion = updatedAt / 1000`。
  - 明确排除新增动作、模糊描述和 MET 知识查询。
- `AiIntentRouter.kt`
  - 有 PENDING 候选卡时，“MET 应该填多少 / 改成 / 清除”等识别为 `ACTION_UPDATE`，不再生成第二张动作卡。
  - 排除“是什么 / 含义 / 知识 / 科普 / 为什么”等知识查询。
- `CustomExerciseProposalExecutors.kt`
  - 新增 `CustomCardioMetUpdateProposalExecutor`，只调 Repository 原地更新，不做删除重建。
- `ProposalManager.kt`
  - 修正新建类提案的一致性判断：`baseVersion=0` 且执行器返回 `null` 表示目标尚未创建，应视为有效；更新类提案仍严格 CAS。
  - 该修复避免 AI 新增有氧/力量动作确认时被误判为 STALE。
- `AiChatViewModel.kt`
  - 注册 MET 更新 Executor；创建 Proposal 时传 `generated.baseVersion`。
  - 新增 `applyPendingCustomMetRevision()`：对 PENDING 的有氧新增卡或已有 MET 修改卡原地更新 `afterJson`，不新建卡片。
- `QingJiApp.kt`
  - 启动恢复 ProposalManager 时注册 MET 更新 Executor。
- `CustomExerciseActionCard.kt`
  - 卡片 key 改为 `proposal.id + proposal.updatedAt`，原卡更新后重新回显。
- `CustomCardioMetUpdateActionCard.kt`
  - 新增 MET 修改候选卡，显示当前 MET、UUID、估算说明、历史不回算说明，支持修改/清除/保存/保存并确认/忽略。
- `RichMessageRenderer.kt`
  - 新增 `CUSTOM_CARDIO_MET_UPDATE` 分流。

### 3.4 测试与审计产物

- `TrainingLifecycleRoomV2Test.kt`：真实 Room 事务、UUID、跨动作隔离、历史快照保护。
- `CustomCardioMetProposalV2Test.kt`：AI 生成、路由、原卡更新、Proposal 确认、Executor、清除 MET。
- `app/schemas/.../26.json`：补齐 DB 26 的 Room schema 导出（数据库版本未变）。
- `docs/audit/...只读审计.md`：阶段 A 审计基线。
- `docs/releases/文案-v1.4.7发布-2026-12-05.md`：v1.4.7 正式发布文案，承接 1.4.6 内容并补充动作生命周期与 MET 闭环。
- `docs/reports/...实施报告.md`：本报告。

## 4. 正式动作创建调用链

### 4.1 自定义动作管理页

`CustomExerciseManageScreen` → `CustomExerciseCreateSheet` → `ExerciseViewModel.addCustomStrengthExercise / addCustomCardioExercise` → `TrainingRepository.addCustomStrengthExercise / addCustomCardioExercise` → `db.withTransaction { exerciseDao.insertAll + saveActionMet }` → `ExerciseEntity(uuid=user-UUID, isBuiltIn=false, recordType=STRENGTH/CARDIO)`。

### 4.2 训练页动作选择器

`TrainingComponents.ExercisePickerSheet` →（“全部”时先选力量/有氧）→ `CustomExerciseCreateSheet` → `TrainingActiveScreen` 创建回调 → `trainingVm.queueExercise(entity)` → 训练草稿。

### 4.3 动作库“记录运动”页新建

`ExercisePickerScreen` → 类型选择 → `CustomExerciseCreateSheet` → `QingJiAppRoot.onOpenCreatedExercise(entity)` → 力量进 `strengthQuick(uuid)`；有氧入草稿并进入 `TrainingActive`。

### 4.4 AI 创建

`AiActionCardGenerator.forCustomStrengthExercise / forCustomCardioExercise` → `ProposalManager.createProposal` → 用户确认 → `ProposalManager.confirm` → `CustomStrengthExerciseAddProposalExecutor / CustomCardioExerciseAddProposalExecutor` → `TrainingRepository` 同一条正式创建链路。

## 5. 旧入口/临时动作收口结果

| 旧入口 | 处理结果 |
|---|---|
| `TrainingRepository.addCustomExercise(name, category)` | 已删除 |
| `TrainingViewModel.addCustomExercise(name, category)` | 已删除 |
| `QingJiRepository.addCustomExercise(name, met)` | 已删除 |
| `ExercisePickerScreen` 的 `ExercisePreset` 新建弹窗 | 已删除 |
| 全仓搜索 `addCustomExercise(` | `app/src` 下 0 处引用 |

“其他 · 天龙人”仍来自历史 `ExerciseEntity`：`recordType=""` 被 `TrainingItemMapper` 降级为 `OTHER`。本轮没有删除该行，而是允许在管理页详情里原地补齐资料并转成 `STRENGTH`，UUID 不变。

## 6. 力量编辑调用链

`CustomExerciseManageScreen` 点击列表项 → `CustomExerciseCreateSheet(initial=entity)` → 用户修改名称/分类/主肌群/器械/动作说明 → `ExerciseViewModel.updateCustomStrengthExercise` → `TrainingRepository.updateCustomStrengthExercise`：

1. 按 UUID 找到原动作，拒绝系统动作和非力量/OTHER 类型。
2. `StrengthExerciseValidator` 校验必填字段。
3. 同名检查排除自身。
4. 原地 `exerciseDao.update(updated)`，`recordType` 写为 `STRENGTH`，UUID 不变。

## 7. 有氧编辑与 MET 调用链

`CustomExerciseManageScreen` → `CustomExerciseCreateSheet(initial=entity, initialMet=...)` → `ExerciseViewModel.updateCustomCardioExercise(uuid, name, mode, description, met, clearMet)` → `TrainingRepository.updateCustomCardioExercise`：

1. 按 UUID 找到原动作，校验自定义/有氧类型。
2. `AerobicExerciseValidator` 校验名称与记录方式；`validateMet` 校验 MET。
3. 同名检查排除自身。
4. 同一事务内：`exerciseDao.update(updated)` → `metHook()` → `saveActionMet(uuid, met)` 或 `deleteActionMet(uuid)`。
5. UUID 不变；`clearMet=true` 只清当前动作配置。

实时计算链：`HealthRepository.observeActionMetOverrides()` → `TrainingViewModel.metOverrides` → `metForExercise(uuid)` → `NonStrengthEditorCard` → `ExerciseCalculator.estimate()` → `WorkoutItem.Cardio.calculatedKcal` → `WorkoutCalorieCalculator` → `saveUnifiedSession()`。

## 8. AI Proposal 调用链

### 8.1 新增动作

`generate()` → `ProposalManager.createProposal(baseVersion=0)` → 用户确认 → `confirm()` → Add Executor → `TrainingRepository` 正式创建。`ProposalManager` 现在允许新建类提案在目标不存在时通过版本预检。

### 8.2 原候选卡 MET 补充

用户问“MET 应该填多少”或在 PENDING 卡上继续说“改成 4.3 / 清除 MET” → `AiIntentRouter` 返回 `ACTION_UPDATE` → `AiChatViewModel.applyPendingCustomMetRevision()` → `ProposalManager.updatePending()` 修改原提案 `afterJson` → `CustomExerciseActionCard` 按 `updatedAt` 重新回显 → 用户确认 → `confirm()` → Add Executor 用更新后的 MET 创建动作。全程不新建第二张卡。

### 8.3 修改已有动作 MET

“把快走A的MET改成5.5” / “清除椭圆机的MET” → `AiActionCardGenerator.forCustomCardioMetUpdate()` → UUID 绑定 + `baseVersion` → `ProposalManager.createProposal()` → 用户确认 → `CustomCardioMetUpdateProposalExecutor` → `TrainingRepository.updateCustomCardioExercise()` → MET 保存/清除。AI 不直接 DAO。

## 9. 事务与数据安全验证

`TrainingLifecycleRoomV2Test` 使用真实 Room 内存库和 `metHook` 注入，覆盖：

1. 创建有氧带 MET / 不带 MET。
2. MET 写入失败时动作创建整体回滚；重试成功。
3. 编辑保留 UUID、更新 MET、跨动作 MET 隔离。
4. 删除动作时 MET 清理失败整体回滚；成功时只清目标动作。
5. 历史 `OTHER` 动作补齐字段转为 `STRENGTH`，UUID 不变。
6. MET 更新后历史三处快照保持不变：
   - `WorkoutItem.Cardio.calculatedKcal`
   - `exercise_cardio_detail.calculatedKcal`
   - `exercise_session_calorie.caloriesGross`

`CustomCardioMetProposalV2Test` 覆盖：

- Proposal 按 UUID 绑定、baseVersion 正确、清除/修改区分。
- MET 知识查询不生成写 Proposal。
- 有 PENDING 卡时 MET 追问路由到 `ACTION_UPDATE`，不生成第二张卡。
- 原卡 `afterJson` 更新后仍只有 1 张 Proposal。
- 候选阶段不写主库；版本匹配时 reconcile 不误标 STALE。
- 确认后由 Executor 经 Repository 写入；清除 MET 不影响其他动作。

## 10. 历史数据兼容性

- 未升级 Room 数据库，未新增动作表或 MET 表。
- 历史 `recordType=""` 自定义动作保留，可在详情中原地编辑为力量动作。
- 历史训练热量快照不回算；修改 MET 只影响未来训练。
- 既有 `exercise_calorie_config` 行继续复用；`saveActionMet()` 改为幂等更新/插入，同一 UUID 只有一行动作级配置。
- `met-v2` 版本标记只用于本轮保存/更新，不改变计算公式。

## 11. 测试结果

| 验证项 | 结果 |
|---|---|
| `compileDebugKotlin` | 通过 |
| 专项测试（Room 6 + AI Proposal 5 + ProposalManager 4） | 15/15 通过 |
| 全量 `testDebugUnitTest` | 1335 tests，0 failures，0 errors，0 skipped（209 个 XML suite） |
| `assembleRelease` | 通过；最终包在更新正式发布文案后重新构建 |
| APK | `app/build/outputs/apk/release/app-release.apk`，`147 / 1.4.7`，SHA-256 `a768cae6163b149d9489d98c2269ccdea1ed36f89b6a94741235a074babf9f71` |
| GitHub Release | `v1.4.7`，资产 `QingJi-v1.4.7-147-release.apk`，发布地址 `https://github.com/yueyinmin/QingJi-Android/releases/tag/v1.4.7` |

构建环境说明：Windows 下 Gradle 偶发 `java.net.BindException: Address already in use: bind`，使用 `GRADLE_OPTS=-Djava.net.preferIPv4Stack=true` 与 `--no-daemon` 后稳定通过；未改动项目构建配置。

## 12. 真机验收结果

当前环境 `adb devices` 为空，以下项目全部**未执行**，不宣称通过：

1. 训练页创建力量/有氧动作并加入草稿。
2. 动作库新建力量动作后进入快速记录、新建有氧后进入训练页。
3. 自定义动作管理页列表点击进入详情、修改资料、删除引用保护。
4. 历史“其他 · 天龙人”动作补录为力量动作且 UUID 不变。
5. MET 创建、修改、清除后参与实际热量计算。
6. AI 原候选卡“MET 应该填多少”补充后仍只有一张卡。
7. AI 生成“修改/清除已有动作 MET”候选卡并确认。
8. 修改 MET 后历史训练详情热量不变。
9. 1.4.7 覆盖安装后历史动作、计划、训练记录稳定。

## 13. 未完成事项

1. 真机验收未执行：环境无真机/模拟器，需在有设备环境按第 12 节逐项验收。
2. “时长 + 距离”组合记录模式按工单要求未实现。
3. AI MET 建议仍是基于现有种子的估算值，不是权威测量值；已在卡片文案中标注。
4. 本机无 `gh` CLI，但已通过 GitHub API 完成 `v1.4.7` Release、标签、正式安装包资产和发布文案同步；该遗留项已完成。

## 14. 结论

本轮已完成训练页、动作库、AI 创建三条入口统一，自定义动作详情编辑、MET 保存/修改/清除、AI 原卡补充与独立 MET 提案闭环，并通过真实 Room 事务测试与全量自动化测试。数据库未升级、历史热量未回写、AI 未绕过 ProposalManager。真机验收仍为未执行状态。

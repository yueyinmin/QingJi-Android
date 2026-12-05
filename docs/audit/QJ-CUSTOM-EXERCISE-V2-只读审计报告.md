# QJ-CUSTOM-EXERCISE-V2 阶段 A 只读审计报告

工单编号：`QJ-CUSTOM-EXERCISE-V2`
基线分支：`feature/custom-exercise-v2`（从 `main` 创建）
基线 HEAD：`075552230aa8ad7a896ca0d7055c02861d48dd3e`
基线版本：`1.4.6 / 146`；后续版本按工单要求使用 `1.4.7`
数据库版本：`AppDatabase.version = 25`

本阶段只审计，不修改业务代码、数据库结构或 AI 执行逻辑。

---

## A1. 自定义动作页面审计

### 相关文件

- `ui/screen/training/CustomExerciseManageScreen.kt`
- `ui/viewmodel/ExerciseViewModel.kt:181-210`
- `ui/screen/MineScreen.kt:543`

### 现状

页面顶部只有返回按钮和标题：

- `PageTopBar(title = "我的自定义动作", onBack = onBack)`（`CustomExerciseManageScreen.kt:71`）
- 没有 `actionText` / `onAction`，也没有 `+` 按钮。
- 页面有三个视觉区域，但实际只有两类数据：
  1. `自定义力量 / 有氧动作（N）` ← `vm.customExercises`
  2. `自定义运动预设（N）` ← `vm.customPresets`
  3. 搜索框与删除确认弹窗

### A1 问题回答

1. **为什么没有新增按钮？**
   `PageTopBar` 调用未传 `actionText/onAction`，页面也没有 FAB；因此没有入口。

2. **现有新增动作入口在哪里？**
   - 有氧/运动预设：`ExercisePickerScreen.kt:333-365` 的 `showNewDialog`，调用 `ExerciseViewModel.addCustomExercise(name, met)`
   - 力量/动作库自定义动作：`TrainingComponents.kt:951-987` 的 `showCustom` 输入区，调用 `TrainingViewModel.addCustomExercise(name, category)`

3. **为什么提示“训练时添加”？**
   `CustomExerciseManageScreen.kt:105` 的文案写死为“训练时点「添加自定义动作」即可创建”，但当前页面没有相同入口，属于设计缺失。

4. **力量和有氧分别保存在哪里？**
   - 力量/动作库动作：`exercise` 表（`ExerciseEntity`）
   - 有氧/运动预设：`exercise_preset` 表（`ExercisePreset`）；同时 302 条动作库中被正式映射为 `CARDIO` 的 `ExerciseEntity` 也算有氧动作库来源。

5. **自定义运动预设是否独立于动作？**
   是。`ExerciseViewModel.customPresets` 只取 `category == ExerciseCalculator.CUSTOM_CATEGORY`（“自定义”），独立于 `ExerciseEntity`。

6. **是否存在系统内置动作和用户自定义动作混淆？**
   数据层用 `isBuiltIn` 区分，删除安全入口 `deleteCustomExerciseChecked` 明确保护 `isBuiltIn=true`；但管理页列表标题把力量和有氧合在一起，且没有按 `recordType` 分组，用户视角会混淆。`CustomExerciseManageScreen.kt:102` 的标题即为“自定义力量 / 有氧动作”。

---

## A2. 力量动作数据库审计

### 实体与约束

文件：`data/local/entity/TrainingEntities.kt:23-53`

| 字段 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `uuid` | String | 无 | 主键；自定义为 `user-...` |
| `name` | String | 无 | 唯一索引 |
| `category` | String | `""` | chest/back/shoulder/arm/leg/core/stretch 等 |
| `primaryMuscles` | String | `""` | 主肌群 |
| `secondaryMuscles` | String | `""` | 次肌群 |
| `equipment` | String | `""` | 器械 |
| `steps` | String | `""` | 动作步骤，`\n` 分隔 |
| `commonMistakes` | String | `""` | 常见错误 |
| `isBuiltIn` | Boolean | false | 系统内置标记 |
| `isFavorite` | Boolean | false | 收藏 |
| `createdAt` / `updatedAt` | Long | 0 | 时间戳 |
| `englishName` / `slug` / `exerciseType` | String | `""` | 动作库元数据 |
| `isStretch` | Boolean | false | 柔韧标记 |
| `assetPath` / `attribution` | String | `""` | 图示素材 |
| `recordType` | String | `""` | 正式记录类型；空串走映射表 |

约束：

- `@Entity(tableName = "exercise", indices = [Index("category"), Index(value = ["name"], unique = true)])`：数据库强制 `name` 唯一。
- 唯一索引在 `name`，不是大小写不敏感索引；Repository 以 `trim()` 后精确匹配复用同名动作。

### Repository / ViewModel

- `TrainingRepository.addCustomExercise(name, category)`（`TrainingRepository.kt:117-137`）
  - 校验：`name.trim().isNotEmpty()`
  - 同名复用，不重复插入
  - 默认分类为 `TrainingSeed.CORE`
  - 只写：`name / category / isBuiltIn=false / 时间戳`
- `TrainingViewModel.addCustomExercise(name, category)`（`TrainingViewModel.kt:365-...`）
- `TrainingRepository.deleteCustomExerciseChecked(uuid)`（`:148-160`）：事务内保护系统动作、训练计划引用、未保存草稿引用。

### 真正业务必填字段结论

当前代码里**实际强制执行**的只有：

- `name`（非空 + 唯一）

当前代码里**未强制执行、但动作库详情页作为核心展示/动作说明使用**的字段：

- `category`
- `primaryMuscles`
- `equipment`
- `steps`

因此：

- 数据库强制约束：`name` 非空/唯一。
- Repository 业务约束：`name` 非空；同名复用。
- UI 表单校验：`TrainingComponents.kt` 只校验 `customName.isNotBlank()`。
- 展示用可选信息：`primaryMuscles / equipment / steps / secondaryMuscles / commonMistakes`。

工单要求“没有完整填写不能添加”和“对比数据库提醒缺哪些”需要先确认这些展示字段中哪些升级为**业务必填**；不能直接把 Room 默认空串字段全当必填。

---

## A3. 有氧动作数据库审计

### 两套来源

1. `ExerciseEntity` 中正式映射为 `CARDIO` 的动作（302 条动作库的一部分）
2. `exercise_preset` 中 `category == "有氧"` 的运动预设（跑步/快走/骑行等带 MET）

`AerobicLibrary.isAerobic(entity)` 复用 `TrainingItemMapper.resolveType`，不允许按名称猜测。

### ExercisePreset 字段

文件：`data/local/entity/Entities.kt:306-314`

| 字段 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `id` | Long | 0 / autoGenerate | 主键 |
| `name` | String | 无 | 名称 |
| `met` | Double | 无 | 消耗系数 |
| `category` | String | `"有氧"` | 有氧 / 力量 / 柔韧 / 自定义 |
| `favorite` | Boolean | false | 收藏 |

约束：

- DAO `insertOne` 为 `OnConflictStrategy.REPLACE`，没有数据库层唯一索引。
- UI 层 `ExercisePickerScreen.kt:345` 做同名检查：`presets.any { it.name == name }`；MET 限定 `0.5..20.0`。

### 有氧记录方式

文件：`domain/CardioInputMode.kt`

支持三种模式：

- `minutes` 时长
- `steps` 步数
- `km` 公里

换算常量在 `ExerciseCalculator`：

- `STEPS_PER_MINUTE = 100.0`
- `MINUTES_PER_KM = 10.0`

记录方式当前**不是动作库字段**，而是训练记录页根据动作 UUID 白名单 `CardioInputMode.supportsDistanceModes(uuid)` 动态决定。`CardioInputMode.WALKABLE_UUIDS` 只包含 6 个内置 UUID。

因此：

- 自定义有氧动作若要“指定默认记录方式”，当前数据库没有承载字段。
- 若直接写 `ExercisePreset(category="自定义")`，`UnifiedExerciseOptionFactory.fromPreset` 会把 category=自定义 解析为 `OTHER`，不是 `CARDIO`（`UnifiedExerciseOption.kt:48-53`），这是现有风险。

### 必填字段结论

当前有氧预设新增 UI 实际校验：

- `name` 非空
- 无同名 preset
- `met` 在 `0.5..20.0`

当前没有记录方式字段校验；没有默认模式落库逻辑。工单要求的“默认时长”必须在数据状态和保存逻辑中生效，不能只显示默认选中。

---

## A4. 统一训练体系审计

关键文件：

- `domain/UnifiedExerciseOption.kt`
- `ui/viewmodel/ExerciseViewModel.kt:51-74`
- `ui/screen/training/TrainingComponents.kt:794+`
- `ui/screen/training/TrainingActiveScreen.kt`
- `data/repository/TrainingRepository.kt`

结论：

1. 自定义力量动作进入 `ExerciseViewModel.customExercises`，同时 `unifiedOptions` 从 `trainingRepo.observeExercises()` 汇总所有 `ExerciseEntity`（含 `isBuiltIn=false`），所以能进入统一选择器。
2. 自定义有氧如果写成 `ExerciseEntity(recordType=CARDIO)`，会进入 `unifiedOptions` 并被识别为 CARDIO。
3. 自定义有氧如果写成 `ExercisePreset(category="自定义")`，会被解析为 `OTHER`，存在进入错误记录表单的风险。
4. 删除动作保护：
   - 系统动作：`isBuiltIn=true` 禁止删
   - 已被计划引用：禁止删
   - 未保存草稿引用：禁止删
   - 历史训练记录使用名称快照，不依赖实时动作库，删除不影响历史详情。
5. `TrainingRepository.saveUnifiedSession` 把力量/有氧整场结算为一条账本，避免纯有氧写成 `SOURCE_STRENGTH_TRAINING`；AI 导入 Health Connect 也走此入口。

---

## A5. AI 管家架构审计

关键文件：

- `ai/agent/QingJiAgent.kt`
- `ai/ToolRegistry.kt`
- `ai/tools/ReadonlyTools.kt`
- `domain/ai/AiActionCardGenerator.kt`
- `ai/proposal/ProposalManager.kt`
- `ai/proposal/ProposalExecutor.kt`
- `ai/proposal/FoodLibraryProposalExecutor.kt`
- `ui/screen/aichat/action/ActionCard.kt`
- `ui/screen/aichat/action/FoodLogActionCard.kt`
- `ui/viewmodel/AiChatViewModel.kt`

### 当前链路

1. `AiChatViewModel.maybeCreateActionCard()` 调 `AiActionCardGenerator.generate(question, answer, lastAssistantAnswer())`
2. `generate()` 按业务顺序生成候选：`forTrainingRecord → forBusinessAction → forFoodLog → forCustomFood → forTrainingPlan`
3. `maybeCreateActionCard()` 调 `ProposalManager.createProposal(...)`
4. 消息通过 `payload.proposalId` 关联 Proposal
5. UI 通过 `RichMessageRenderer` 按 `messageType/actionType` 分流到专用卡片
6. 用户确认 → `ProposalManager.confirm()`
7. `ProposalManager.confirm()` 做：PENDING 检查、过期检查、幂等键、Executor 查找、CAS/版本检查、事务执行、审计日志、状态回写
8. `FoodLibraryProposalExecutor` 是“自定义食物新增”的现有完整闭环参考；`CUSTOM_FOOD_ADD` 类型已注册。

### 当前能力

- Proposal 类型是字符串常量，不是 sealed enum；Room 存 String，兼容性风险低。
- `ProposalExecutor.supportedTypes` 注册 executor。
- `ProposalManager.confirm()` 有幂等键和执行日志。
- `updatePending()` 支持 PENDING 状态编辑，并保留 baseVersion 校验。
- 只读工具注册表当前有：今日摘要、饮食营养、训练历史、训练计划、训练分析、计划建议、身体指标、健康报告；**没有动作库查询工具**。
- 当前 ActionCard 支持通用 JSON 编辑和专用饮食卡；没有“字段级补充表单”的通用机制。

### AI 自定义动作扩展方案（建议）

- 新增 Proposal 类型：
  - `CUSTOM_STRENGTH_EXERCISE_ADD`
  - `CUSTOM_CARDIO_EXERCISE_ADD`
- 新增两个 Executor，分别调用对应 Repository 写入路径；禁止直接 DAO。
- 新增只读工具：查询动作库/预设，返回是否重名、类型、关键字段摘要；只在动作相关意图时注册。
- 新增生成器：`forCustomStrengthExercise()` / `forCustomCardioExercise()`，复用手动创建的 Validator。
- 信息不完整时生成 PENDING 但 `requiresSupplement = true` 的卡片；UI 显示缺失字段，用户补充后走同一 Validator，再开放确认。
- 复用 `ProposalManager.confirm()` 的幂等、CAS、日志，不另造确认机制。

---

## 当前缺失能力

1. 自定义动作管理页右上角无新增入口。
2. 力量和有氧动作在管理页未按业务类型分区统计。
3. 没有可复用的完整力量动作创建表单；现有入口只填名称+分类。
4. 没有力量动作完整性 Validator。
5. 有氧动作没有“记录方式”字段，也没有默认值落库逻辑。
6. 自定义 preset 的 `category=自定义` 会被统一选择器解析为 OTHER。
7. 没有 AI 自定义动作 Proposal / Generator / Executor。
8. 没有动作库只读查询工具，AI 无法可靠查重。
9. 没有 ActionCard 字段级补充表单。
10. 没有针对自定义动作创建、入库、选择器联动、历史保护的专项测试。

---

## 数据库迁移风险

建议尽量不新增动作主表。若工单确认有氧必须保存“默认记录方式”，现有 `ExerciseEntity` / `ExercisePreset` 都没有对应字段，需迁移：

方案（待确认）：

- `AppDatabase.version`: 25 → 26
- `ALTER TABLE exercise ADD COLUMN defaultInputMode TEXT NOT NULL DEFAULT ''`
- 仅 `recordType=CARDIO` 的自定义 `ExerciseEntity` 使用该字段；空串代表默认 `minutes`
- 风险：Room schema hash 变化，必须补 `app/schemas/.../26.json`；迁移需覆盖历史库升级和备份恢复。
- 回滚：不做降级迁移；通过新版本覆盖安装保持数据不动，字段空串按默认时长处理。

如果选择写 `ExercisePreset` 并新增同名字段，则迁移影响 `exercise_preset`，同样需要 25→26 和 schema/测试。

---

## 现有测试覆盖

已存在相关测试：

- `ProposalManagerTest.kt`
- `AiActionCardGeneratorTest.kt`
- `AiChatViewModelTest.kt`
- `UnifiedExerciseOptionTest.kt`
- `UnifiedExerciseRecordTest.kt`
- `ExerciseCalculatorTest.kt`
- `ExerciseRecordTypeMappingTest.kt`
- `TrainingViewModelB111Test.kt` / `B112Test.kt`
- `SessionLedgerSourceTest.kt`
- `Rule/` 训练与账本回归测试

缺口：

- 没有 `CustomExerciseManageScreen` 新增入口测试。
- 没有力量/有氧 Validator 测试。
- 没有自定义动作 Proposal / Executor 测试。
- 没有“AI创建动作后进入统一选择器并记录”的测试。
- 没有删除动作后历史记录保护测试（仅有删除安全入口代码）。

---

## 建议修改文件列表（阶段 C）

### 新增

- `domain/exercise/StrengthExerciseValidator.kt`
- `domain/exercise/AerobicExerciseValidator.kt`
- `domain/exercise/ExerciseValidationResult.kt`
- `ai/proposal/CustomStrengthExerciseAddProposalExecutor.kt`
- `ai/proposal/CustomCardioExerciseAddProposalExecutor.kt`
- `ui/screen/aichat/action/CustomExerciseActionCard.kt`
- `ai/tools/ExerciseLibraryLookupTool.kt`
- 测试：Validator / Generator / Executor / 管理页 / 联动测试

### 修改

- `ui/screen/training/CustomExerciseManageScreen.kt`（右上角添加、分区、刷新）
- `ui/viewmodel/ExerciseViewModel.kt`（新增自定义动作统一入口、列表分区）
- `ui/screen/training/TrainingComponents.kt` 或 `ExercisePickerScreen.kt`（扩展现有表单，避免新建第二套）
- `data/repository/TrainingRepository.kt`（完整字段新增入口与 Repository 校验）
- `data/repository/QingJiRepository.kt`（有氧 preset 入口如需调整）
- `domain/ai/AiActionCardGenerator.kt`
- `domain/ai/AiIntentRouter.kt`
- `ai/proposal/ProposalManager.kt` 注册（通过执行器列表）
- `ui/viewmodel/AiChatViewModel.kt` 注册执行器
- `QingJiApp.kt` 崩溃恢复执行器注册
- `ui/screen/aichat/RichMessageRenderer.kt`（新卡片分流）
- `AppDatabase.kt` + Entity（若确认新增 `defaultInputMode` 字段）

---

## 实施顺序建议

1. C1：管理页右上角入口 + 类型选择弹窗 + 分区统计
2. C2：力量完整性 Validator + Repository 再次校验 + 复用/扩展现有力量表单
3. C3：有氧记录方式 + 默认值落库 + Validator + 复用/扩展现有有氧表单
4. C4：AI Proposal / Generator / Executor / ActionCard / 只读查重工具
5. C5：统一选择器联动验证
6. C6：编辑、删除、历史保护
7. D：专项测试、回归、CI、Release

---

## 预估代码范围

- UI：管理页、两个表单、ActionCard、类型选择弹窗
- Domain：两个 Validator、统一校验结果、记录方式默认值
- Data：Repository 完整字段入口；可能 1 个 Room 字段迁移
- AI：2 个 Proposal 类型、2 个 Executor、2 个 Generator、1 个只读工具、ActionCard 分流
- Test：约 8-12 个测试类，覆盖 Validator / Proposal / Executor / 选择器 / 历史保护

结论：**可以基于现有架构实现，不需要新建第三套动作主表；但必须先确认字段必填口径和有氧记录方式落库位置。**

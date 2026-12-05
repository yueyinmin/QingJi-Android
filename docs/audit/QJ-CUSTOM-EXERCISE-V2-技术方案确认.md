# QJ-CUSTOM-EXERCISE-V2 阶段 B 技术方案确认

> 本文基于阶段 A 只读审计，提出最终实施方案。按工单要求，阶段 B 完成后暂停，等待确认后再进入阶段 C。

## 一、总体结论

不新建第三套动作主表。用户自定义力量动作和用户自定义有氧动作都复用现有 `ExerciseEntity`（`exercise` 表），以 `isBuiltIn=false` 标识用户自定义：

- 力量：`recordType = STRENGTH`
- 有氧：`recordType = CARDIO`

现有 `exercise_preset` 保持不变，继续承载原有的运动预设，不把新的自定义有氧动作写成 `category=自定义` 的 preset，避免统一选择器把 `自定义` 解析为 `OTHER`。

---

## 二、工单十个必答问题

### 1. 是否需要修改数据库结构？

**需要，但只加 1 个字段。**

原因：工单要求“有氧要可以定记录方式，如果没有选择就默认是时长”，而当前 `ExerciseEntity` / `ExercisePreset` 都没有记录方式字段。为了不新增主表、不改变历史记录结构，建议在 `exercise` 表新增：

- `defaultInputMode: String = ""`
  - 空串 = 默认 `minutes`（时长）
  - 可选值：`minutes` / `steps` / `km`（与 `CardioInputMode` 完全一致）

迁移：`AppDatabase.version 25 → 26`，Room schema 导出 `26.json`。

### 2. 是否可以直接复用 ExerciseEntity？

**是。** 两类动作都用 `ExerciseEntity`，用 `recordType` 区分，用 `isBuiltIn=false` 标识用户自定义。

### 3. 是否需要新增字段？

**是，仅 `defaultInputMode` 一个字段。**

不加第二套字段，不改历史 `workout_session` / `workout_exercise` / `workout_cardio` / `exercise_log`。

### 4. 是否需要新增 Proposal 类型？

**是。**

- `CUSTOM_STRENGTH_EXERCISE_ADD`
- `CUSTOM_CARDIO_EXERCISE_ADD`

使用字符串常量，和现有 `CUSTOM_FOOD_ADD` / `FOOD_LOG_ADD` 一致；Room 列是 String，无序列化枚举兼容风险。

### 5. 是否需要新增 Executor？

**是，两个独立 Executor。**

- `CustomStrengthExerciseAddProposalExecutor`
- `CustomCardioExerciseAddProposalExecutor`

都必须调用 Repository，不直接 DAO。

### 6. 是否可以复用现有 ActionCard 组件？

**复用现有 ActionCard 体系，但新增专用卡片。**

- 复用：Proposal 关联、状态展示、确认/忽略、编辑入口、RichMessageRenderer 分流机制。
- 新增：`CustomExerciseActionCard`，显示动作名称、类型、分类、器械/记录方式、添加目标、缺失字段。
- 不复用通用 JSON 编辑作为主要交互；用户应看到字段级补充入口。

### 7. 是否需要扩展 ActionCard 的表单补充能力？

**需要。**

信息不完整时生成 PENDING 卡片，但不可确认。卡片展示：

- 缺失字段列表
- 为什么需要
- 可选值（如分类、记录方式）
- 字段输入入口

用户补充后重新执行对应 Validator；通过后开放确认。实现上复用 `ProposalManager.updatePending()`，不新增第二套提案更新机制。

### 8. 力量和有氧校验规则分别在哪里维护？

新增两个独立 Validator：

- `domain/exercise/StrengthExerciseValidator.kt`
- `domain/exercise/AerobicExerciseValidator.kt`

共用结果模型：

- `ExerciseValidationResult(isValid, missingFields, errors)`

### 9. 如何确保手动创建和 AI 创建使用同一套校验规则？

- 手动表单提交前调用 Validator
- AI Generator 生成候选前调用 Validator
- AI 用户补充字段后调用 Validator
- Executor 在 Repository 写入前再次调用 Validator
- Repository 保留最终业务校验（名称非空、重名处理、类型正确）

即：UI / AI / Repository 三层都调用同一份 Validator，AI 不另写一份。

### 10. 如何避免历史记录因动作删除而失效？

沿用现有架构：

- 历史训练明细保存动作名称快照
- 删除自定义动作时继续走 `TrainingRepository.deleteCustomExerciseChecked`
- 已被计划引用或未保存草稿引用时禁止删除
- 不删除 `workout_exercise` / `workout_cardio` / `exercise_log` 历史行
- 不改写历史 `WorkoutSession`

---

## 三、字段与必填对照表

### 力量动作（ExerciseEntity）

| 字段 | 是否必填 | 说明 |
|---|---|---|
| `name` | 是 | 数据库唯一、Repository已校验 |
| `recordType` | 是 | 固定 `STRENGTH` |
| `category` | 是 | 使用现有分类选择器 |
| `primaryMuscles` | 是 | 动作库详情核心字段 |
| `equipment` | 是 | 动作库详情核心字段 |
| `steps` | 是 | 动作库详情动作步骤 |
| `englishName` | 否 | 可选 |
| `secondaryMuscles` | 否 | 可选 |
| `commonMistakes` | 否 | 可选 |
| `assetPath` | 否 | 可选 |

### 有氧动作（ExerciseEntity）

| 字段 | 是否必填 | 说明 |
|---|---|---|
| `name` | 是 | 数据库唯一 |
| `recordType` | 是 | 固定 `CARDIO` |
| `defaultInputMode` | 是 | 用户未选时填 `minutes` |
| `category` | 否/可选 | 有氧动作可不填力量分类 |
| `met` | 不适用 | 不写 preset；如需热量按现有有氧计算器 |
| `duration/distance` | 否 | 那是训练记录字段，不是动作定义字段 |

> 力量必填字段比当前轻量弹层多，这是工单明确要求“按现有动作库添加页/数据库提示缺失内容”。阶段 C 会扩展现有表单，不新建第二套力量表单。

---

## 四、数据库迁移方案

版本：`25 → 26`

SQL：

```sql
ALTER TABLE exercise ADD COLUMN defaultInputMode TEXT NOT NULL DEFAULT ''
```

兼容性：

- 历史行默认空串，读取时视为 `minutes`
- 不 modify/drop 任何旧列
- 不涉及 `exercise_preset`
- 不涉及历史训练表
- 需要补齐 `app/schemas/com.qingji.app.data.local.AppDatabase/26.json`
- 需要迁移测试：旧库升级后历史动作可读、自定义动作可继续添加

回滚风险：

- 不做降级迁移；新版本覆盖安装保留数据
- 如果回滚到 25，AppDatabase 会因版本不一致报 Room 校验失败，因此发布前需确认版本策略

---

## 五、AI 链路设计

1. `AiIntentRouter` 识别“新增动作”意图并区分力量/有氧；歧义时走 CLARIFICATION。
2. 只读工具 `get_exercise_library` 只在动作意图下注册，返回重名与类型信息。
3. `AiActionCardGenerator.forCustomStrengthExercise()` / `forCustomCardioExercise()` 生成候选。
4. `CustomExerciseActionCard` 展示业务字段和缺失字段；未补齐不能确认。
5. `ProposalManager` 保持原有 PENDING / EXECUTING / EXECUTED / FAILED / STALE 状态与幂等。
6. 两个 Executor 分别调用：
   - `TrainingRepository.addCustomStrengthExercise(...)`
   - `TrainingRepository.addCustomCardioExercise(...)`
7. 成功后 AI 回复：
   - “已成功添加到我的自定义力量动作库。”
   - “已成功添加到我的自定义有氧动作库。”

---

## 六、阶段 C 实施拆分

1. C1：`CustomExerciseManageScreen` 右上角添加入口、类型选择、三组独立统计。
2. C2：`ExerciseEntity` 新增 `defaultInputMode` + 迁移 + 两个 Validator。
3. C3：扩展现有力量表单，接 Validator 与 Repository 完整字段写入。
4. C4：扩展现有有氧表单，接记录方式与 Validator。
5. C5：AI Proposal / Generator / ActionCard / Executor / 只读工具。
6. C6：统一选择器联动、删除保护、历史保护。
7. D：专项测试与回归。

---

## 七、待确认事项

请确认以下三点后进入阶段 C：

1. 是否同意“自定义有氧动作写入 `ExerciseEntity(recordType=CARDIO)`，不改 `exercise_preset`”？
2. 是否同意“力量动作必填字段为 name/category/primaryMuscles/equipment/steps”？
3. 是否同意新增 `defaultInputMode` 字段并做 Room 25→26 迁移？

确认后按本方案连续实施；若任一项不同意，请先给出替代口径。

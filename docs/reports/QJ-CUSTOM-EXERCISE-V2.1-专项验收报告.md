# QJ-CUSTOM-EXERCISE-V2.1 专项验收报告

## 1. 当前分支与 commit

- 分支：`feature/custom-exercise-v2`
- 基线 commit：`a29f39b5b1c3bf9d41206ef758c356e16fbcfb27`
- 收尾 commit：`944db89`（含 `ci: enable V2 branch builds`）
- 版本：`1.4.7 / 147`
- 数据库版本：`26`

## 2. 旧入口整改情况

### 审计结论

旧入口位于 `TrainingComponents.kt` 的 `ExercisePickerSheet`：

- 旧参数：`onAddCustom: (String, String) -> Unit`
- 旧表单：只填动作名称，分类直接取当前筛选或 `TrainingSeed.CORE`
- 调用 `TrainingViewModel.addCustomExercise(name, category)`
- 该路径只写 `name / category / isBuiltIn=false`，不经过 `StrengthExerciseValidator` / `AerobicExerciseValidator`

因此旧入口确实可能创建缺少主肌群、器械、动作步骤的自定义力量动作，且无法指定有氧记录方式，数据完整性不一致。

### 整改

1. `ExercisePickerSheet` 删除旧轻量表单。
2. 新增参数：
   - `preferredKind: CustomExerciseKind`
   - `onOpenCustomCreator: (CustomExerciseKind) -> Unit`
3. 点击“添加自定义动作”统一打开 `CustomExerciseCreateSheet`：
   - 力量训练上下文 → 力量表单
   - 有氧训练上下文 → 有氧表单
   - 选择器筛选“力量/有氧”时覆盖上下文推断
4. `TrainingActiveScreen` 创建成功后：
   - 调用 `vm.addExercise(created)` 自动加入当前训练草稿
   - 关闭创建弹窗
   - 不要求用户重新搜索

结论：管理页和训练页现在共用完整表单、Validator 和 Repository 入口。

## 3. 两套表单是否统一业务校验

是。`CustomExerciseCreateSheet` 和 AI 候选卡 `CustomExerciseActionCard` 都调用：

- `StrengthExerciseValidator`
- `AerobicExerciseValidator`

Repository 再次校验：

- `TrainingRepository.addCustomStrengthExercise`
- `TrainingRepository.addCustomCardioExercise`

AI Executor 只调用 Repository，不直接 DAO。

## 4. 有氧记录方式核查

### 当前支持模式

`CardioInputMode` 实际支持：

- `minutes` 时长
- `steps` 步数
- `km` 公里

### 不支持组合模式

审计 `NonStrengthEditorCard.emit()`：

- 当前模式只取一个 `cardioMode`
- 公里模式写 `distanceMeters`
- 步数模式写 `steps`
- 时长模式写 `durationSec`

当前数据库字段可以承载 `durationSec + distanceMeters + steps` 同时存在，但 UI 和写入逻辑是单选模式，不支持“时长 + 距离”组合输入。

按工单要求：不擅自新增不兼容字段；组合模式未实施，列为方案项。

### 默认值一致性修复

V2 已把 `defaultInputMode` 落到 `ExerciseEntity`，但 V2 记录页仍用内置 UUID 白名单 `CardioInputMode.supportsDistanceModes()`，导致自定义动作即使保存了 `steps/km` 也被强制回退到时长。

V2.1 修复：

- `NonStrengthEditorCard` 接收 `defaultInputMode`
- 自定义动作若 `defaultInputMode in {steps, km}`，记录页允许选择对应模式
- 初值按已有实际值 → 动作默认模式 → minutes 的顺序决定

结论：未选默认 minutes；已选步数/公里会读取并生效。

## 5. MET 配置审计结果

现有架构：

- `ExerciseCalorieConfigEntity` 已有动作级覆盖：`exerciseId`
- `HealthRepository.metFor(exerciseId, activityType)` 先查动作级，再回退类型默认
- `ExerciseCalorieConfigDao.insertMissing()` 可幂等插入动作级 MET 配置

结论：

- 不需要新建 MET 表。
- 自定义有氧动作可以复用 `exercise_calorie_config`，以 `exerciseId = 自定义动作uuid` 写入动作级 MET。
- 当前未给自定义有氧动作表单增加 MET 输入，也未让 AI 自动建议 MET。
- 缺少 MET 时不阻断记录，沿用现有人工确认/手填热量和类型默认逻辑。
- 本轮只输出方案，不实施数据库或表单变更，符合工单“先审计和确定方案”的要求。

建议后续方案：

1. 自定义有氧动作表单增加可选 MET 字段。
2. `addCustomCardioExercise` 接收 `met: Double?`，有值时插入 `exercise_calorie_config`。
3. AI 只能建议 MET，必须用户确认后写入。
4. `metFor` 继续复用，按 `exerciseId` 读取动作级配置。

## 6. AI 意图测试结果

新增 `V21IntentRecognitionTest`，覆盖：

1. `帮我添加哑铃侧平举` → 力量动作候选
2. `添加一个跑步机快走` → 有氧动作候选，默认 minutes
3. `帮我添加杠铃划船` → 力量动作候选，不误判为有氧
4. `帮我添加椭圆机` → 有氧动作候选
5. `帮我添加一个新运动` → CLARIFICATION，先询问类型
6. `帮我记录今天做了哑铃卧推` → TRAINING，不生成自定义动作卡
7. `帮我新增动作，但我不知道需要填写什么信息` → 不生成虚假候选

修复：

- `AiIntentRouter` 对无明确力量/有氧类型的“新增运动”返回 CLARIFICATION。
- `AiActionCardGenerator` 不再对模糊动作名直接猜力量动作。

内置动作误判：路由层把“记录今天做了…”归入 TRAINING，不进入 CUSTOM_EXERCISE。

## 7. 数据库升级结果

- 迁移：`MIGRATION_25_26`
- 测试：`AppDatabaseMigration25To26Test`
- 结果：历史行保留，`defaultInputMode` 默认 `minutes`
- 本轮未新增迁移

## 8. 真机验收结果

未执行。

原因：当前环境无法连接 Android 真机/模拟器执行 `connectedDebugAndroidTest` 与人工交互验收。

必须后续在真机验证：

1. 1.4.6 → 1.4.7 升级
2. 历史动作与训练记录保留
3. 管理页手动创建力量/有氧
4. 训练页快速创建并自动选中
5. AI 创建力量/有氧
6. AI 字段补充与重复确认
7. 新动作实际参与训练记录和统计

## 9. 测试数量与失败数量

CI run `47484530684`（push 触发，因 GitHub API 临时不可达改由 push 触发）：

- 最终状态：completed / success
- tests：1313
- failures：0
- skipped：0
- duration：21.976s
- `assembleRelease`：通过

说明：此前 run `47484068207` 曾出现 `TrainingViewModelB112Test > T17` 偶发失败，与自定义动作无关；重跑后全绿。本次没有删除或降低断言。

## 10. 遗留问题

1. “时长 + 距离”组合记录未支持；当前只支持时长/步数/公里三选一。
2. 自定义有氧动作 MET 表单与动作级配置写入未实施，仅有方案。
3. 真机验收未执行。
4. CI 因 GitHub API 临时不可达改用 push trigger，workflow 已加入 `feature/custom-exercise-v2`。
5. `TrainingViewModelB112Test` 偶发失败仍需单独治理，但本轮未降低断言。

## 11. 最终验收结论

| 项目 | 结论 |
|---|---|
| 训练页旧入口统一 | 通过 |
| 两套表单统一 Validator / Repository | 通过 |
| 有氧记录方式核查 | 通过 |
| 有氧默认值实际生效 | 通过 |
| MET 配置方案 | 通过（方案，未实施写入） |
| AI 意图专项测试 | 通过 |
| 数据库升级测试 | 通过 |
| 真机验收 | 未通过（未执行） |
| 组合记录模式 | 未实施 |

总体结论：V2.1 的 P0 与专项测试完成；真机验收和组合模式/MET 写入作为后续独立项，不得写成本轮已完成。

# QJ-CARDIO-MET-V1 实施报告

## 1. 基线信息

- 分支：`feature/cardio-met-v1`
- 功能基线：`944db89`（QJ-CUSTOM-EXERCISE-V2.1）
- 最终 commit：`421910f8f8bd8939d379f40931e9530976f7a525`
- 版本：`1.4.7 / 147`
- 数据库版本：`26`（未升级）

## 2. 修改文件清单

### 新增

- `domain/exercise/ExerciseValidationResult.kt`（V2 已存在，本轮复用）
- `domain/exercise/AerobicExerciseValidator.kt`（扩展 MET 校验与建议）
- `data/repository/MetRepositoryV1Test.kt`
- `domain/MetCalculationV1Test.kt`
- `domain/ai/MetProposalV1Test.kt`
- `domain/exercise/MetValidatorV1Test.kt`

### 修改

- `data/local/dao/HealthDaos.kt`：新增动作级 MET 全量查询、删除、幂等写入复用
- `data/repository/HealthRepository.kt`：新增 `actionMetOverrides()` / `saveActionMet()` / `deleteActionMet()`
- `data/repository/TrainingRepository.kt`：
  - `addCustomCardioExercise()` 接收可选 MET 并在事务内保存动作与配置
  - 删除自定义动作时清理对应 MET 配置
- `ui/viewmodel/ExerciseViewModel.kt` / `TrainingViewModel.kt`：传递 MET、加载动作级覆盖
- `ui/screen/training/CustomExerciseCreateSheet.kt`：有氧表单新增 MET 输入、AI 建议按钮、说明文案
- `ui/screen/training/CustomExerciseManageScreen.kt` / `TrainingActiveScreen.kt`：传递 MET 参数
- `ai/proposal/CustomExerciseProposalExecutors.kt`：Executor 保存用户确认后的 MET
- `domain/ai/AiActionCardGenerator.kt`：生成 MET 建议值并标注来源
- `ui/screen/aichat/action/CustomExerciseActionCard.kt`：展示/编辑 MET，明确标注 AI 估算

## 3. 数据库变更情况

未新增表，未升级 Room 版本。

复用现有 `exercise_calorie_config`：

- `exerciseId = 自定义有氧动作 UUID`
- `activityType = custom_cardio`
- `metLow / metModerate / metHigh = 用户确认的 MET`
- `source = 用户自定义有氧动作`
- `version = met-v1`
- `isEnabled = true`

使用 DAO `insertMissing()` 的幂等语义：已有有效配置不会被覆盖。

## 4. MET 配置保存链路

手动：

`CustomExerciseCreateSheet` → `AerobicExerciseValidator.validateMet()` → `ExerciseViewModel` → `TrainingRepository.addCustomCardioExercise()` → `db.withTransaction { exerciseDao.insertAll + health().saveActionMet() }`

AI：

`AiActionCardGenerator` 生成建议值 → `CustomExerciseActionCard` 显示“AI建议，非权威数据，可修改” → 用户确认 → `ProposalManager.confirm()` → `CustomCardioExerciseAddProposalExecutor` → `TrainingRepository.addCustomCardioExercise()` → 同一条保存链路。

未填写 MET 时不写配置，不阻断创建。

## 5. MET 实际查询链路

`HealthRepository.metFor(exerciseId, activityType)` 已支持动作级覆盖优先。

本轮补齐训练页实际使用：

`HealthRepository.actionMetOverrides()` → `TrainingViewModel.metOverrides` → `TrainingViewModel.metForExercise(uuid)` → `NonStrengthEditorCard` → `ExerciseCalculator.estimate()` → `WorkoutItem.Cardio.calculatedKcal` → `WorkoutCalorieCalculator` → `TrainingRepository.saveUnifiedSession()` → `ExerciseSessionCalorieEntity` / 每日统计。

内置动作继续使用原有类型默认；无动作级 MET 时沿用现有回退；不同 UUID 严格隔离。

## 6. 热量计算公式及来源

复用现有 `ExerciseCalculator.estimate()`：

- `kcal = MET × 体重kg × 时长小时`
- 强度系数：`light=0.85 / medium=1.0 / high=1.15`
- 体重来源：`repo.observeSettleWeight()`，未硬编码
- 时长来源：时长/步数/公里按 `CardioInputMode` 与 `ExerciseCalculator` 既有口径折算为分钟
- 不新增第二套算法，不重复结算

## 7. AI 推荐与确认流程

- 仅根据现有内置 MET 种子做建议：快走 4.3、跑步 8.3、慢跑 7.0、骑行 6.8、游泳 6.0、HIIT 8.0、拉伸 2.3。
- 无可靠依据时不猜（例如椭圆机不生成 MET 建议）。
- 建议值在卡片中标注“AI 建议值，非数据库权威数据，可修改或删除”。
- 用户可直接填写、修改、删除 MET。
- 用户确认后 Executor 才通过 Repository 写入，AI 不直接 DAO。
- “帮我记录今天跑步30分钟”仍走 TRAINING，不进入新增动作卡。

## 8. 历史记录保护

- 已完成训练保存 `WorkoutItem.Cardio.calculatedKcal` 与账本快照。
- 后续修改动作 MET 不影响已完成训练的历史热量。
- 删除自定义动作时只删除该 UUID 对应的 `exercise_calorie_config`，不影响其他动作或内置动作。
- 删除动作仍遵循 V2 的计划引用/草稿引用保护。

## 9. 自动化测试数量及结果

CI run `47495311858`：

- tests：1324
- failures：0
- ignored：0
- duration：21.199s
- `assembleRelease`：通过

新增覆盖：

- MET 为空/合法/0/负数/非法字符串/NaN/Infinity/超范围/三位小数
- 基于现有种子值的建议与不猜值
- MET 与体重分别影响热量、强度系数
- 动作级 MET 保存、查询、删除、跨动作隔离
- AI 建议标注、显式 MET 不标建议、无建议不伪造、训练记录意图不误判

## 10. Release 构建结果

`assembleRelease` 通过，正式签名安装包已生成：

`轻记-v1.4.7-147-自定义有氧MET闭环-正式版.apk`

## 11. 真机验收情况

未执行。当前环境无法连接 Android 真机/模拟器。

需真机验证：

- 手动创建有氧动作并填写 MET
- AI 创建有氧动作并接受/修改 MET 建议
- 新动作参与实际训练记录
- 每日/每周运动消耗统计
- 删除自定义动作后其他 MET 配置不受影响
- 1.4.7 升级历史数据稳定

## 12. 尚未解决的问题

1. 未实现“修改已有动作 MET”的独立 Proposal 流程，本轮只覆盖创建时配置。
2. 未实现对话式追问“MET 应该填多少”后的原地补充；AI 建议发生在创建候选卡生成时。
3. “时长 + 距离”组合记录按工单要求未纳入本轮。
4. 未做真机验收。
5. Repository 测试覆盖 `HealthRepository` 的动作级 MET 读写删；未覆盖完整 `TrainingRepository.addCustomCardioExercise()` 的失败回滚路径。

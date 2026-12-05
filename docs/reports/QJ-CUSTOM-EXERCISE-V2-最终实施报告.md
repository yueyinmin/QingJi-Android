# QJ-CUSTOM-EXERCISE-V2 最终实施报告

## 1. 基线信息

- 分支：`feature/custom-exercise-v2`
- 基线 commit：`075552230aa8ad7a896ca0d7055c02861d48dd3e`
- 最终 commit：`c98474f`（功能）+ `chore(release): bump to 1.4.7...`（版本）
- 项目版本：`1.4.7 / 147`
- 数据库版本：`26`（基线 25）
- 阶段 A 审计：`docs/audit/QJ-CUSTOM-EXERCISE-V2-只读审计报告.md`
- 阶段 B 方案：`docs/audit/QJ-CUSTOM-EXERCISE-V2-技术方案确认.md`

## 2. 变更文件清单

### 新增

- `domain/exercise/ExerciseValidationResult.kt`：统一校验结果
- `domain/exercise/StrengthExerciseValidator.kt`：力量动作必填校验
- `domain/exercise/AerobicExerciseValidator.kt`：有氧动作记录方式校验与默认值
- `ui/screen/training/CustomExerciseCreateSheet.kt`：管理页新增动作表单（力量/有氧独立字段）
- `ai/proposal/CustomExerciseProposalExecutors.kt`：两个 Proposal Executor
- `ui/screen/aichat/action/CustomExerciseActionCard.kt`：AI 自定义动作候选卡
- `ai/tools/GetExerciseLibraryTool`（位于 `ReadonlyTools.kt`）：动作库只读查重工具
- 测试：`ExerciseValidatorV2Test.kt`、`CustomExerciseProposalTest.kt`、`AppDatabaseMigration25To26Test.kt`

### 修改

- `CustomExerciseManageScreen.kt`：右上角「+ 添加」、类型选择弹窗、力量/有氧/预设三区独立统计
- `ExerciseViewModel.kt`：分区列表、两类自定义动作新增入口、消息反馈
- `TrainingRepository.kt`：两类动作完整字段 Repository 入口和再次校验
- `ExerciseEntity.kt`：新增 `defaultInputMode`
- `AppDatabase.kt`：版本 25→26 与 `MIGRATION_25_26`
- `AiActionCardGenerator.kt`：两类自定义动作候选生成
- `AiIntentRouter.kt` / `AiPromptLayers.kt`：自定义动作意图与业务域提示词
- `RichMessageRenderer.kt`：自定义动作卡分流
- `AiChatViewModel.kt` / `QingJiApp.kt`：注册两个 Executor
- `app/build.gradle.kts` / `AppChangeLog.kt`：版本 1.4.7 与更新记录

## 3. 数据库变更

- 是否修改数据库：是
- 修改：`exercise` 表新增 `defaultInputMode TEXT NOT NULL DEFAULT 'minutes'`
- 迁移：`MIGRATION_25_26`
- 兼容性：历史行默认 `minutes`；未修改任何旧列；不新增动作主表；不动历史训练表
- 测试：新增 `AppDatabaseMigration25To26Test`，验证老数据存在且默认值为 `minutes`

## 4. 手动创建结果

### 力量动作

- 创建页面：管理页右上角「+ 添加」→「力量训练」→ `CustomExerciseCreateSheet`
- 字段：动作名称、动作分类、主要肌群、使用器械、动作步骤
- 校验：`StrengthExerciseValidator`，缺字段明确提示；分类必须在七类常量内
- 写入：`TrainingRepository.addCustomStrengthExercise`，Repository 再次校验并查重
- 列表刷新：新增成功后关闭弹窗，Flow 自动刷新数量和列表
- 训练选择器：通过 `ExerciseViewModel.unifiedOptions` 纳入统一选择器，recordType=STRENGTH

### 有氧动作

- 创建页面：管理页右上角「+ 添加」→「有氧运动」→ `CustomExerciseCreateSheet`
- 字段：动作名称、记录方式（时长/步数/公里）
- 默认值：未选择时 `AerobicExerciseValidator.normalizeMode()` 归一为 `minutes`，并落库
- 校验：名称必填，记录方式非法时拒绝
- 写入：`TrainingRepository.addCustomCardioExercise`，recordType=CARDIO，isBuiltIn=false
- 训练选择器：通过统一选择器纳入有氧列表，默认方式随动作保存

### 部分通过项

- 训练页内旧的轻量「添加自定义动作」入口仍保留，尚未替换为新的完整字段表单；管理页新增入口已成为完整创建入口。工单要求“完全复用现有添加页”，此项未完全达成。

## 5. AI 创建结果

- Proposal 类型：
  - `CUSTOM_STRENGTH_EXERCISE_ADD`
  - `CUSTOM_CARDIO_EXERCISE_ADD`
- Generator：`AiActionCardGenerator.forCustomStrengthExercise()` / `forCustomCardioExercise()`
- 路由：`AiIntentRouter` 将新增动作意图路由到 `get_exercise_library` 只读工具
- ActionCard：`CustomExerciseActionCard`
  - 字段完整：显示确认添加
  - 字段不足：显示缺失字段，禁用确认；用户可直接在卡片内补充并保存
- Executor：两个独立 Executor，分别调用对应 Repository
- 安全：
  - 未确认不执行
  - 复用 `ProposalManager` 的 PENDING 检查、幂等键、CAS/版本检查、执行日志
  - 重复确认不会重复入库
  - AI 不直接写 DAO
- 成功反馈：卡片显示“已成功添加到我的自定义力量/有氧动作库”

## 6. 测试结果

执行命令（CI）：

- `./gradlew testDebugUnitTest`
- `./gradlew assembleRelease`

真实结果（CI run `47480491197`）：

- tests：1306
- failures：0
- ignored：0
- duration：19.457s
- assembleRelease：通过
- 首次编译修复 2 处，随后训练 ViewModel 偶发用例失败，重跑后全绿

新增测试：

- 力量必填字段、非法分类、完整通过
- 有氧默认时长、非法记录方式
- AI 力量/有氧候选生成、缺失字段、路由工具白名单
- Room 25→26 迁移保留历史数据

## 7. 遗留问题

1. 训练页内旧的轻量自定义动作入口未完全替换为完整字段表单（管理页新入口已完成）。
2. 有氧热量计算未为自定义动作新增 MET 配置；当前动作定义只保存记录方式，热量仍走训练记录页的现有确认/手填逻辑。
3. connectedDebugAndroidTest 与本轮无关，未执行。
4. 真机人工验收未做，需验证权限/迁移升级/卡片交互。
5. 如果历史库中有同名动作，Repository 会返回“已有同名动作”，不会自动覆盖。

## 8. 最终验收结论

| 项目 | 结论 |
|---|---|
| 页面管理能力 | 通过 |
| 力量创建能力 | 通过 |
| 有氧创建能力 | 通过 |
| 数据完整性校验 | 通过 |
| AI 创建能力 | 通过 |
| 统一训练联动 | 部分通过（新动作进入选择器；旧轻量入口未替换） |
| 历史记录安全性 | 通过（迁移测试 + 现有删除保护） |

总体结论：核心闭环已完成，未满足“完全复用现有添加页”的字面要求，已在遗留问题中列明，不把该项写成完成。

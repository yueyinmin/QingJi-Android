# QJ-HEALTH-AGENT-V6.1 · 基线审计

- 分支：`feature/health-agent-v6.1`（原 `feature/health-agent-v6`）
- 基线 HEAD：`eb08e57`（`docs(agent): code review package with diffs, key file snapshots and findings`）
- 审计方式：直接读工作区真实源码 + `git log`，**不引用任何旧报告结论**
- 审计时间：2026-12-08

> 结论先行：V3 那套健康数据设施（Health Connect 读取/同步/写回、`external_health_record`、`HealthContextProvider`）是真实可用的，V6.1 直接复用，没有重写第二套。真正的缺口不在「读不到数据」，而在三处：**没有统一的数据访问层**（11 个业务域各读各的）、**没有按意图选工具**（工具全量授权）、**没有真正的写入闭环**（提案生成后没有 UI 承载、没有执行器落地）。

---

## 1. 本地健康数据（已存在，V6.1 复用）

| 域 | 真实存储 | 读取实现 | V6.1 处理 |
|---|---|---|---|
| 饮食 | `food_log`（`FoodLogDao`） | `QingJiRepository.observeFoodLogs(date)` | 统一层包装为 `getNutrition(range)` |
| 体重/体脂/围度 | `weight_log` / `body_measure` | `QingJiRepository`（`WeightPoint` / `MeasurePoint`） | 统一层 `getWeightTrend`；体脂围度仍由旧 `get_body_metrics` 读取 |
| 饮水 | `water_log`（`WaterCupMath` 出处） | `QingJiRepository` | 统一层 `getWaterSummary` |
| 睡眠 | `sleep_record` / `sleep_stage` | `SleepRepository` / `SleepDao` | 统一层 `getSleepSummary`（含逐夜列表） |
| 训练 | `workout_session` / `workout_exercise` / `training_plan*` | `TrainingRepository` | 统一层 `getTrainingSummary` / `getTrainingLoad` |
| 健康目标/档案 | `user_profile`（含 `goalVersion`） | `QingJiRepository.observeProfile()` | 统一层 `getHealthProfile` / `getHealthGoals` + CAS 写入 |

- 主业务库：`qingji.db`，**版本 27**（V6.1 不动主库 schema，只加 DAO 方法与 `goalVersion` CAS 使用）。
- 关键事实：`user_profile` 早已有 `goalVersion` 列（V3 落地），因此工单 §10 里「v27→v28 加 version」的 gate **不成立**，不需要动主库。

## 2. 外部健康数据（已存在，V6.1 复用）

| 项 | 事实 |
|---|---|
| 采集 | `healthconnect/` 19 个文件：`HealthConnectManager`、`HealthConnectPermissionManager`、`HealthConnectDataReader`、`HealthConnectSyncEngine`、`HealthConnectChangesSyncer`、`HealthConnectHistoryImporter`、`HealthConnectRecordMapper`、`HealthConnectDataWriter`、`HealthConnectWriteBack`、`HealthConnectSyncWorker/Scheduler` |
| 存储 | `external_health_record`（`ExternalHealthRecordDao`），以 `fingerprint` 唯一索引做幂等，删除一律软删 `deletedAt` |
| 接入方式 | 只依赖 `androidx.health.connect:connect-client:1.1.0`，**没有任何 OPPO 私有接口** |
| 去重 | 指纹 = `type + sourcePackage + externalRecordId + start + end + primaryValue`；重复同步撞 UNIQUE 被丢弃 |
| 跨来源 | `ExternalHealthAggregator` 按「主导来源」取值，同一天不会把手机和手表相加 |

## 3. Health Connect 已接入的数据类型（真实清单）

`HealthConnectDataTypes.READ_GROUPS` 中的类型：Steps、Distance、ActiveCalories、TotalCalories、ExerciseSession、SleepSession、Weight、Height、BodyFat、HeartRate、RestingHeartRate、OxygenSaturation、BloodPressure、Nutrition、Hydration。

权限按「活动与步数 / 睡眠 / 身体指标 / 心率血氧 / 饮食饮水」分组申请，不一上来要全部。

## 4. OPPO 健康

- 代码里**不存在**任何 OPPO 直连通道，也没有 OPPO SDK 依赖。
- 唯一可行链路：`OPPO 健康 → Health Connect → 轻记`（详见 `docs/audit/QJ-OPPO-HEALTH-INTEGRATION.md`）。
- 本轮无 OPPO 真机（`adb devices` 空列表），故 OPPO 侧全部为「未验证」，不写成通过。

## 5. Agent 工具（V6.1 之前的状态）

注册工具 22 个，全部 `readOnly = true`（除了 `suggest_plan_change` 出草稿、不写库）：

`get_daily_nutrition`、`get_nutrition_summary`、`get_weight_trend`、`get_body_metrics`、`get_water_summary`、`get_sleep_summary`、`get_steps_summary`、`get_distance_summary`、`get_heart_rate_summary`、`get_energy_expenditure`、`get_external_health_data`、`get_training_history`、`get_training_load`、`get_training_plan`、`get_health_profile`、`get_health_goals`、`get_daily_health_summary`、`get_today_summary`、`get_health_report`、`analyze_training`、`get_exercise_library`、`suggest_plan_change`。

审计发现的三个真实问题：

1. **工具不统一**：睡眠/饮水/档案三个工具各写了一套读取与口径，`get_sleep_summary` 读 `SleepRepository`、`get_water_summary` 读饮水表，与 `HealthContextProvider` 的统计规则不完全一致。
2. **授权过宽**：`AiChatViewModel` 把「旧路由白名单 ∪ 新意图工具」并集交给模型，问「今天喝水多少」也可能拿到睡眠工具。
3. **无时间范围校验**：工具接受 `days` 但无上限约束，模型可以传 3650 天。

## 6. 数据注入（`HealthContextProvider`）

- `ai/health/HealthContextProvider.kt` 真实存在且在 `AiChatViewModel` 中被调用，每轮问答**无条件**把今日/近 7 天的健康摘要塞进 system prompt。
- 这与工单「不让 AI 每次无条件读全部健康数据」冲突：上下文注入是固定全景，与用户问什么无关。
- V6.1 处理：保留 `HealthContextProvider`（不动它的业务语义），但**按意图选工具**成为唯一取数入口；意图为 `CLARIFY` 时直接本地追问，不读任何健康数据。

## 7. 数据库版本

| 库 | 基线版本 | V6.1 版本 | 变更 |
|---|---|---|---|
| `qingji.db`（主业务库） | 27 | 27 | 不变 |
| `qingji_ai.db`（AI 库） | 5 | **6** | 新增 `ai_agent_task_proposal`；`ai_agent_task` 加 `questionHash`、`questionLength`；清空历史明文 `question` |

## 8. 任务与提案（V6.1 之前的真实状态）

| 项 | 事实 | 后果 |
|---|---|---|
| `ai_agent_task` | 有 `proposalId` 列，但**全仓库无写入点** | 任务与提案无关联，`WaitingConfirmation` 事件从未发出 |
| 任务事件归属 | `AiChatViewModel.currentTask` 是 ViewModel 级全局变量 | A 请求的 `finally` 可能把 B 标成 COMPLETED |
| 提案持久化 | `ProposalManager` 正常，CAS + 幂等键齐全 | 状态机可用，缺执行器与 UI |
| 提案 ↔ 消息 | 靠 `AiChatUiState.proposalIdOf(messageId)` 派生 | 派生规则被破坏时卡片静默消失 |
| 提案执行器 | 已有 8 个（饮食/饮水/体重/睡眠/日记/体测/禁食/自定义动作/计划增删改） | **缺** `HEALTH_GOAL_UPDATE`、`TRAINING_PLAN_UPDATE` |
| 模型网关 | `ModelRouter` + `ModelGateway` 存在，但 `route()` 无调用方 | 网关是「没有调用方的模块」 |
| 能力验证 | `ModelEndpointMapper.from()` 硬编码 `verifiedAt = 0L`，`enabled = config.enabled && hasKey` | 全部没 Key 时报 `ALL_DISABLED` 而非 `MISSING_KEY` |

## 9. 测试基线

- 基线全量单测：**1460 例**（V6.0 交付时记录），本轮开工前实测 1533 例 / 0 失败（V6.1 修补工单的测试已在基线里）。
- 既有 `IntentAuthorizationMatrixTest` 12 条语料里只有 5 条有断言，其余只 `println`（打印式测试，锁不住行为）。
- 无 UI 卡片的接线测试，无迁移测试（AI 库 5→6 之前不存在）。

## 10. 明确未完成 / 缺口清单（本工单要补的）

| # | 缺口 | 归属阶段 |
|---|---|---|
| 1 | 无统一 `HealthDataRepository`（11 域各读各的） | 阶段 B |
| 2 | 工具无统一 envelope（source/quality/freshness/dataRange） | 阶段 D |
| 3 | 意图授权过宽、`CLARIFY` 无人消费、`kinds` 互斥 | 阶段 D |
| 4 | `ModelGateway` 无调用方、`verifiedAt` 恒 0 | 阶段 E |
| 5 | 任务事件串台、任务与提案无关联 | 阶段 F |
| 6 | 无 `HealthOutputValidator` 后置校验 | 阶段 F |
| 7 | 无 `HEALTH_GOAL_UPDATE` / `TRAINING_PLAN_UPDATE` 执行器与卡片 | 阶段 F/G |
| 8 | 健康数据页不展示「谁写进来的」与任务清理入口 | 阶段 G |
| 9 | 真机、真实模型、OPPO 通道未验证 | 全程 BLOCKED |

---

## 附：审计方法与可复现命令

```bash
git log --oneline -3
git branch --show-current
grep -rn "override val name" app/src/main/java/com/qingji/app/ai/tools/*.kt
grep -rn "version = " app/src/main/java/com/qingji/app/data/local/AppDatabase.kt
grep -rn "version = " app/src/main/java/com/qingji/app/data/local/ai/AiDatabase.kt
adb devices
```

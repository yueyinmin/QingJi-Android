# QJ-HEALTH-AGENT-V6.0 · 健康业务域审计（DOMAIN-AUDIT）

审计方式：读 `data/local/entity/**`、`data/repository/**`、`domain/**`、`ai/tools/ReadonlyTools.kt`
判定口径：**已实现** = 有表 + 有写入路径 + 有读取路径；**部分** = 三缺一；**缺失** = 无表或无路径

---

## 0. 总览

数据库共 **60+ 张表**（`grep tableName` 实测），7 个 Repository：

`QingJiRepository`（饮食/体重/饮水/日记/画像）· `TrainingRepository` · `SleepRepository` · `HealthRepository` · `DailyHealthRepository` · `ExternalHealthRepository`（V3 新增）· `SelfDisciplineRepository`

领域计算器 **40+ 个**（`domain/*.kt`），包括 `NutritionCalculator`、`BodyAnalysisEngine`、`BodyMetricsCalculator`、`TrainingAnalysisEngine`、`SleepScoreCalculator`、`WeightForecastCalculator`、`WeeklySummaryCalculator`、`DailyHealthAggregator`、`HealthReportBuilder`。

**这是本工单最大的好消息：健康领域「算什么」已经写好了，缺的只是「Agent 怎么问」。**

---

## 1. 逐模块判定

| 模块 | 状态 | 真实实现证据 | 可直接复用 | 有 Agent 只读工具 | 需 DB 迁移 |
|---|---|---|---|---|---|
| 用户画像 | **已实现** | `user_profile` 单行表：gender/birthday/heightCm/startWeight/targetWeight/activityLevel/dailyKcalGoal/蛋白-碳水-脂肪-纤维-钠-钙目标/waterGoalMl/unit | 是 | **无**（画像只隐式进 prompt） | 否 |
| 饮食 | **已实现** | `food_log`(date, mealType, foodName, grams, kcal, P/C/F) + `NutritionCalculator` + `MealRules` + `FoodDayGrouping` | 是 | 是：`get_today_summary`、`get_daily_nutrition` | 否 |
| 食物库 | **已实现（很重）** | `food_entity`/`food_catalog`/`food_composition`/`nutrition_sample`/`brand`/`brand_dish_*`/`takeaway_*`/`user_food`/`food_favorite`/`food_search_history` + `FoodMatchingEngine` | 是 | 部分：只有 `get_exercise_library`，**没有食物库查询工具** | 否 |
| 图片识别 | **已实现** | `AiRecognitionParser` + `AiRecognitionSanitizer` + `RecognitionRequestBuilder` + `AiProvider.testVisionConnection` + `VisionCapabilityStatus` + `AiSaveGate` | 是 | 不适用 | 否 |
| 运动（力量/有氧） | **已实现** | `workout_session`/`workout_exercise`/`workout_cardio_detail`/`exercise_log`/`exercise_preset` + `ExerciseRecordType`（显式区分力量/有氧） | 是 | 是：`get_training_history`、`analyze_training` | 否 |
| 训练计划 | **已实现** | `training_plan`(version 列)/`training_plan_day`/`plan_exercise`/`training_plan_template` + CAS（`casSetActiveForProposal` 等） | 是 | 是：`get_training_plan`、`suggest_plan_change` | 否 |
| 睡眠 | **已实现** | `sleep_record`(date, startTime, endTime, durationMinutes, sourceType, externalId) + `SleepScoreCalculator` | 是 | **无独立睡眠工具**（只能在 `get_health_report` 里间接拿） | 否 |
| 饮水 | **已实现** | `water_log`(date, ml) + `WaterQuickAdd` + 目标在 `user_profile.waterGoalMl` | 是 | 部分：`get_today_summary` 只给当天 ml | 否 |
| 体重 | **已实现** | `weight_log`(date 唯一索引, weightKg, bodyFat) + `BodyMetricsCalculator` + `WeightForecastCalculator` | 是 | 是：`get_body_metrics`（含 BMI/体脂/围度/趋势/完整性） | 否 |
| 健康数据（HC） | **已实现（V3）** | `external_health_record` + `health_connect_daily_snapshot` + `health_connect_sync_log` + `health_connect_sync_record` + `health_connect_sync_state` | 是 | **无工具**（V3 走 prompt 注入 `HealthContextProvider`） | 否（V3 已迁移到 27） |
| AI 记忆 | **已实现** | `ai_memory` + `MemoryManager`（USER_FACT / INFERRED 分级、只认显式「记住」、注入 ≤6 条/≤500 字） | 是 | 不适用 | 否 |
| 健康报告 | **已实现** | `HealthReportBuilder` + `daily_health_summary` + `WeeklySummaryCalculator` | 是 | 是：`get_health_report` | 否 |
| 自律/断食 | 已实现（非本工单范围） | `self_discipline_*` 6 表 + `fasting_log` | 是 | 提案有，工具无 | 否 |

---

## 2. 只读工具的真实覆盖缺口

现有 **9 个**工具，与 12 个业务域的对照：

| 业务域 | 工具 | 缺口 |
|---|---|---|
| 饮食 | `get_today_summary` / `get_daily_nutrition` | — |
| 训练 | `get_training_history` / `analyze_training` / `get_training_plan` | — |
| 体重 | `get_body_metrics` | — |
| 报告 | `get_health_report` | — |
| 动作库 | `get_exercise_library` | — |
| **睡眠** | — | 无 `get_sleep_summary` |
| **饮水** | 仅今日合计 | 无 `get_water_detail`（时间分布/目标完成率） |
| **画像** | — | 无 `get_health_profile`（目标/偏好/限制） |
| **食物库** | — | 无 `search_food_library`（回答「这个能吃吗」要查库） |
| **外部健康数据** | — | 无 `get_external_health`（HC 数据只能进 prompt，模型不能主动加查） |

→ 这 5 个工具是本工单要补的（第 E 阶段），全部是**只读**，不碰写入安全。

---

## 3. 训练计划更新的真实缺口（对应工单 §G）

工单要求 `TRAINING_PLAN_UPDATE` 提案。**现状没有**：

- `ProposalManager` 已注册的计划类提案只有 `TRAINING_PLAN_CREATE` / `PLAN_ACTIVATE` / `PLAN_DEACTIVATE` / `PLAN_DELETE`；
- 计划内容编辑（改动作/组数/重量）当前走 UI 直接编辑（`PlanDayBatchCopier`/`PlanToDraftMapper` 等），**没有提案执行器**；
- `training_plan.version` 列存在且在 CAS 里使用，因此**技术上可做**，但需要新的 `PlanUpdateProposalExecutor` + 精确定义 afterJson schema。

→ 本轮判断：**不做**。理由：改计划的 CAS 语义要与 UI 编辑路径对齐（UI 是否递增 version 需确认），一旦做错会让用户计划被 Agent 悄悄改掉。列为下一阶段。

同理 `HEALTH_GOAL_UPDATE`（改目标）：`user_profile` 无 version 列，做 CAS 要加列 = 数据库迁移 28。本轮**不做**，记入风险。

---

## 4. 结论

1. **业务层不需要重构**：12 个域全部有真实表与真实读写路径，40+ 计算器在本地算，模型不参与数字。
2. 缺口集中在**Agent 侧的读取面**（5 个只读工具）与**计划/目标的提案执行器**（2 类，需 schema 设计与迁移，故本轮不做）。
3. 所有新增工具都应遵循现有契约：`readOnly=true`、返回 `source + dataRange + trustLegend`、数字来自 domain 计算器。

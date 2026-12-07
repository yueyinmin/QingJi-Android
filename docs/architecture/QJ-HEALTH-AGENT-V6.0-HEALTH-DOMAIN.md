# QJ-HEALTH-AGENT-V6.0 · 健康领域引擎（HEALTH-DOMAIN）

工单 §E 要求「让轻记具备真正的健康管理专业能力，而不是把所有计算交给大模型」。

审计结论（详见 `DOMAIN-AUDIT`）：**这件事已经做了一大半**——40+ 个本地计算器覆盖了营养、体重、训练、睡眠、周报。真正缺的是「Agent 能不能读到」。

所以本阶段做的是**把已有的确定性计算接到模型手上**，而不是再造一套 Service 壳。

---

## 1. 已有能力（不改，直接被工具调用）

| 领域 | 计算器 | 工具入口 |
|---|---|---|
| 营养 | `NutritionCalculator` / `FoodNutritionCalculator` / `NutritionMatch` | `get_today_summary` / `get_daily_nutrition` |
| 体重身体 | `BodyAnalysisEngine` / `BodyMetricsCalculator` / `WeightForecastCalculator` | `get_body_metrics` |
| 训练 | `TrainingAnalysisEngine` / `WorkoutCalorieCalculator` / `ExerciseLedgerCalculator` | `get_training_history` / `analyze_training` |
| 训练计划 | `PlanToDraftMapper` / `PlanVersionConflictException`（CAS） | `get_training_plan` / `suggest_plan_change` |
| 睡眠 | `SleepScoreCalculator` | **本轮新增** `get_sleep_summary` |
| 饮水 | `WaterQuickAdd` | **本轮新增** `get_water_summary` |
| 画像 | —（`user_profile` 直接读） | **本轮新增** `get_health_profile` |
| 报告 | `HealthReportBuilder` / `WeeklySummaryCalculator` | `get_health_report` |

---

## 2. 新增的三个工具（本轮唯一新增的领域能力）

### 2.1 `get_sleep_summary`

| 项 | 实现 |
|---|---|
| 入参 | `days`（7~90） |
| 计算 | 按 `date` 分组累加 `durationMinutes + napMinutes`；**只对有记录的日子求平均** |
| 明确不做的 | 不推测深睡/浅睡/REM（`sleep_record` 表根本没这些字段，无设备数据时不存在） |
| 缺失处理 | 无记录 → `source=UNKNOWN` + note「不要推测睡眠质量或深浅睡」 |
| 附带 | 最近一晚明细（时长/质量是否填写/夜醒次数/午睡/来源） |

### 2.2 `get_water_summary`

| 项 | 实现 |
|---|---|
| 计算 | 逐日总量、平均、达标天数（目标取 `user_profile.waterGoalMl`） |
| 缺失处理 | 无记录 → `source=UNKNOWN`；目标为 0 时 `goalMl=null` 而不是编一个默认值 |
| 口径 | 「再喝」是增量，历史 `water_log` 已是最终值，不重复累加 |

### 2.3 `get_health_profile`

| 项 | 实现 |
|---|---|
| 内容 | 性别/年龄（由生日算）/身高/起始与目标体重/活动水平/热量与三大营养素目标/饮水目标/单位 |
| 纪律 | `source=FACT`，note 写明「用户自己设置的值，不是推断」；没填过 → `UNKNOWN` + 不要假设 |

---

## 3. 为什么不建 `NutritionService` / `ExerciseService` 这些类

工单 §E 列了 7 个 Service。本轮**没有**建，理由：

1. 它们要做的计算，`domain/**` 已经在做，而且是纯函数、有单测。再包一层 Service 只会多一层转发，没有新逻辑。
2. 真正需要「服务」的地方是**跨域综合分析**（`HealthInsightService`）。而跨域分析在 V6 的做法是：
   意图解析给多个域的工具 → 模型分别取数 → 本地汇总 → 模型解释。
   如果把跨域判断写死进一个 Service，反而会退化成「固定模板」，与「按问题选上下文」冲突。
3. 工单自己也写了「不要一开始设计过度复杂的多 Agent 系统，采用一个主 Agent + 领域服务 + 工具模块」。
   当前形态就是「一个主 Agent + 12 个只读工具 + 40 个计算器」，符合这条。

如果后续确实需要 `HealthInsightService`，它应该只承担一件事：**把多域工具结果按固定结构组装成「事实 / 计算 / 不确定 / 建议」四段**，而不是重新算数。这件事目前由提示词层的 `OUTPUT_SCHEMA` 与 `TrustLabel` 承担。

---

## 4. 跨域分析的产出结构（工单 §E7 要求）

工单要求输出包含：观察到的事实、数据时间范围、计算指标、可能原因、不确定性、建议、是否需要进一步数据。

现状：`TrustLabel{FACT, CALCULATED, INFERRED, UNKNOWN, SUGGESTION}` + 工具返回 `source`/`dataRange` + `AiPromptLayers.OUTPUT_SCHEMA` 共同约束。**没有新增结构体**，因为现有 `AgentConclusion(text, trust, dataRange)` 已经能表达前三项，其余由提示词约束。

诚实说明：**没有**做「结构化校验器」去拒绝不合规输出（例如缺 dataRange 就报错）。当前是提示词约束 + `AgentResponseParser` 兜底，属于软约束。列为下一阶段风险。

---

## 5. 健康安全边界（代码层可验证的部分）

| 规则 | 落地位置 |
|---|---|
| 不做医疗诊断 | `AiPromptLayers.CORE_SYSTEM` 明确禁止；工具不返回诊断性结论 |
| 数据不足要说不足 | `insufficientData` / `source=UNKNOWN` / note 文案 |
| 不极端节食建议 | 提示词约束（软约束，未做数值闸门） |
| 数字不许模型自己算 | 全部工具返回本地计算结果；`note` 说明口径 |

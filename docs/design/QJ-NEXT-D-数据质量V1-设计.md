# QJ-NEXT-D 饮食与训练数据质量 V1 设计（Gate 2）

- 基线 `e14464e`；分支 `feature/qj-next-d-nutrition-training`
- 依据 `docs/audit/QJ-NEXT-D-饮食训练基线审计.md`

## 1. 复用 / 修改 / 新增

### 复用
`FoodNutritionCalculator` / `FoodMatchingEngine` / `FoodSeedImporter` / `TrainingAnalysisEngine` / `TrainingMath` / `HealthConnectExerciseImporter` / `FoodLogAddProposalExecutor`。

### 修改
| 文件 | 改动 |
| :--- | :--- |
| `domain/FoodMatchingEngine.kt` | 新增 `explain(candidate)` 输出命中依据标签；新增 `rerankWithCorrections()`，纠错权重有上限且随时间衰减 |
| 无 DB / Entity 改动 | 本阶段不新增字段、不写 Migration |

### 新增
| 文件 | 职责 |
| :--- | :--- |
| `domain/FoodTrustEvaluator.kt` | 食物来源可信度与营养完整度评估（纯函数） |
| `domain/FoodSeedMerger.kt` | 公共库 seed 与用户自定义条目的幂等合并，保护 user 来源 |
| `domain/FoodRecognitionParser.kt` | 结构化多菜品解析；6+ 不截断；保留日期/餐次/草稿；不写库 |
| `domain/ExerciseThreeSourceDeduplicator.kt` | 手动 / 会话 / HC 三源按时间窗与来源优先级去重，不相加 |
| `domain/TrainingQualityStats.kt` | 周频率、容量趋势、有氧时长、计划完成率；样本不足返回状态 |
| `test/.../domain/NutritionTrainingV1Test.kt` | 统一回归 |

## 2. 数据库影响

无。不新增 Entity、不改 version、不写 Migration、`app/schemas/` 不变。

## 3. D1 食物可信度

- 输入：source、externalId、updatedAt、isEstimated、fiber/sugar/sodium/saturatedFat 是否缺失。
- 输出：`FoodTrust(level, reasons, completeness)`；缺失保持 `null`，不填 0。
- 展示分层：日常列表仍只显示热量 + 三大营养素；扩展营养素只在详情页展开（E 阶段接 UI）。

## 4. D2 匹配与种子

- `explain()` 返回可解释标签：`NAME_EXACT` / `PINYIN_EXACT` / `ALIAS_PATCH` / `LIKE_CONTAINS` + `ESTIMATED_MATCH`。不把启发式分数说成概率百分比。
- `rerankWithCorrections()`：单次纠错最多提升 10 分，30 天后权重衰减到 0；用户纠错不能无限放大错误候选。
- `FoodSeedMerger.merge()`：按归一化名称去重；`source=user` 的条目永远保留，不被公共库覆盖；重复 seed 不产生第二行。

## 5. D3 AI 多菜品

- 解析结构化候选列表，最多 50 项；单餐 6+ 项不截断。
- `MealDraft` 保留原图路径、用户文字、日期、餐次；解析失败或用户未确认前不写 `food_log`。
- 日期/餐次严格取用户发起时的选择，禁止 `LocalDate.now()`。

## 6. D4 三源去重与统计

- 同一时间窗（默认 30 分钟重叠）内：本地显式记录 > 结构化会话 > HC 外部记录；只保留主导记录，冲突留痕，不累加消耗。
- 训练计划不等于完成训练；计划完成率 = 实际会话数 / 计划次数，缺计划时返回 `INSUFFICIENT_DATA`。
- 样本不足（<3 次）直接返回状态，不编造趋势。

## 7. BLOCKED / 风险

- 视觉模型 6+ 菜品端到端、OPPO/真机：BLOCKED。
- 时间窗 30 分钟、纠错上限 10 分 / 30 天衰减是启发式，设计文档已标注。

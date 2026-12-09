# QJ-NEXT-D 饮食与训练数据质量 · 只读审计

- 工单：`QJ-NEXT-D-NUTRITION-TRAINING`；基线 `e14464e`；分支 `feature/qj-next-d-nutrition-training`
- 时间：2026-12-09 11:3x（Gate 1，只读）

## 1. 四态总览

| 项 | 已完成 | 部分完成 | 未完成 | 风险 |
| :--- | :--- | :--- | :--- | :--- |
| D1 食物可信度 | UserFood 已有 fiber/sodium/sugar/calcium 可空字段、source、nutritionBasis；Calculator 保留 null 语义 | 无统一「来源可信度 / 估算标记 / 完整度」评估 | 详情页分层展示由 E/F 决定 | 启发式匹配得分可能被当成高精度概率 |
| D2 匹配与种子 | 匹配引擎有 NAME/PINYIN/ALIAS_PATCH/LIKE 分层；补丁多候选保留 | 分数只有 int，无可解释依据标签；纠错权重无上限/衰减 | Seed 与用户自定义条目的保护 merge | 公共库升级可能覆盖用户改过的食物 |
| D3 AI 多菜品 | 写入仍走 `FoodLogAddProposalExecutor` 确认门禁 | 无结构化多菜品解析与 6+ 项不截断保证 | 确认前草稿保护、日期/餐次严格尊重 | 历史日期被写成 today；失败丢原图/草稿 |
| D4 训练统计与三源去重 | 已有 `TrainingAnalysisEngine`（频率/容量/RPE/样本不足降级）、HC 会话按 recordId 幂等 | 手动 ExerciseLog / WorkoutSession / HC 三源之间没有统一时间窗去重 | 三源统一账本与计划完成率 | 同一次运动被算 2~3 次 |
| D5 迁移规范 | 主库 v27、AI 库 v6、食物库 v5 稳定；A 阶段已移除食物库破坏性兜底 | — | — | 本阶段不改 Entity/DB，无新 Migration |

## 2. 源码证据

| 检查点 | 结论 | 证据 |
| :--- | :--- | :--- |
| 微量营养素 null 语义 | 完成：`Double?`，null=未收录 | `UserFood.kt:41-44`；`FoodNutritionCalculator.kt:66-96` |
| 计算基准 | 完成：PER_100G / PER_SERVING 统一收口 | `FoodNutritionCalculator.kt:36-61` |
| 匹配分层 | 完成，但得分不可解释 | `FoodMatchingEngine.kt:21-124` |
| Seed 导入 | 纯函数、不碰 DB；无「保护用户修改」merge | `FoodSeedImporter.kt:19-52` |
| 写入门禁 | 完成：AI 不直接写 food_log | `FoodLogAddProposalExecutor.kt` |
| 训练分析 | 完成基础指标与样本不足降级 | `TrainingAnalysisEngine.kt:36-105` |
| HC 会话幂等 | 完成：recordId → UUID，重复同步跳过 | `HealthConnectExerciseImporter.kt:46-50` |
| 三源去重 | **缺口**：没有跨三源时间窗合并 | 全局搜索无统一实现 |
| 真机 / 视觉模型 | **BLOCKED**（无设备、无 API Key） | 交接包验证记录 |

## 3. Gate 2 结论

1. 不改 Entity / DB version / schemas；D5 本阶段为「验证无迁移需求」。
2. D1 新增纯评估器：`FoodTrustEvaluator`（source / externalId / estimated / 缺失字段完整度）。
3. D2 `FoodMatchingEngine` 增 `explain()` 与 `rerankWithCorrections()`（权重上限 + 衰减）；新增 `FoodSeedMerger.merge()` 保护 user 来源。
4. D3 新增 `FoodRecognitionParser`：结构化多菜品，6+ 不截断，保留日期/餐次/草稿，不写库。
5. D4 新增 `ExerciseThreeSourceDeduplicator`（时间窗重叠 + 来源优先级，不相加）与 `TrainingQualityStats`（样本不足状态）。
6. 真机/视觉模型 BLOCKED，不包装成通过。

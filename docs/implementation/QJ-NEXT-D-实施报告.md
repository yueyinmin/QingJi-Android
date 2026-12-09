# QJ-NEXT-D 饮食与训练数据质量 · 实施报告

- 工单：`QJ-NEXT-D-NUTRITION-TRAINING`
- 分支：`feature/qj-next-d-nutrition-training`
- 基线：`e14464e`（阶段 C 完成态）
- 完成时间：2026-12-09 12:05
- 真机 / 视觉模型：**BLOCKED**

## 1. Gate 执行

| Gate | 结果 |
| :--- | :--- |
| Gate 0 | 工作区 clean，从 `e14464e` 切独立分支 |
| Gate 1 | `docs/audit/QJ-NEXT-D-饮食训练基线审计.md` |
| Gate 2 | `docs/design/QJ-NEXT-D-数据质量V1-设计.md` |
| Gate 3 | 见 §2 |
| Gate 4 | 1597 单测全绿，Debug/Release 构建通过 |
| Gate 5 | 本报告 |

## 2. 交付内容

| 项 | 实现 |
| :--- | :--- |
| D1 食物可信度 | `FoodTrustEvaluator`：source / externalId / 估算标记 / 扩展营养素完整度；缺失保持 null，不填 0 |
| D2 匹配可解释 | `FoodMatchingEngine.explain()` 输出命中依据标签，不把排序分包装成概率；`rerankWithCorrections()` 单次最多 +10 分、30 天衰减到 0 |
| D2 Seed 幂等 | `FoodSeedMerger.merge()`：`source=user` 的条目永不被公共库覆盖；重复 seed 不产生第二行 |
| D3 多菜品 | `FoodRecognitionParser`：结构化解析、8 项测试不截断（上限 50）、保留日期/餐次/原图/文字草稿；只产出草稿，不写 `food_log` |
| D4 三源去重 | `ExerciseThreeSourceDeduplicator`：手动 > 会话 > HC，30 分钟时间窗重叠只留主导记录，冲突留痕，不相加消耗 |
| D4 训练统计 | `TrainingQualityStats`：周频率、容量、有氧时长、计划完成率；样本 <3 次返回 `INSUFFICIENT_DATA`，不编趋势 |
| D5 迁移规范 | 审计确认本阶段无 Entity/DB 改动，不写 Migration，`app/schemas/` 不变 |

## 3. 数据库影响

无。不新增 Entity、不改 version、不写 Migration。

## 4. 验证

| 项 | 结果 |
| :--- | :--- |
| 新增 D 单测 | **6/6 通过**（`NutritionTrainingV1Test`） |
| 全量单测 | **1597 / 0 失败 / 0 错误 / 0 跳过** |
| 构建 | `assembleDebug` / `assembleRelease` 通过 |
| Release APK | **20,619,453 B**，SHA-256 `1895e383e444606c91108a2b935f294c62b2f37181cbf7a1aefa8299afbda7f9` |
| 视觉模型 6+ 菜品、真机 | **BLOCKED** |

## 5. 未完成 / 风险

- 本阶段新增的是**纯函数领域层**：食物可信度、Seed 合并、多菜品解析、三源去重、训练统计尚未全部接到 UI / AI 调用链；禁止把它说成全链路打通。
- 30 分钟时间窗、纠错 +10 分 / 30 天衰减、上限 50 道菜均是启发式，已在设计文档标注。
- 扩展营养素（纤维/糖/钠/饱和脂肪）的详情展示属于 E 阶段 UI 范围。
- 分支未推送、未合并 main、未发版。

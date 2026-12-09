# QJ-AI-RECOG-FIX-V2 实施报告

- 基线：UI V3 完成态（同一工作区，未 commit / push / merge）
- 完成时间：2026-12-09 13:5x
- 原则：用户输入优先；候选不自动写入；确认边界不变；错误不压扁

## 1. 实际调用链（审计结论）

```
图片/文本输入（VoiceRecordScreen / RecordConfirm）
  → ImageRecorder（压缩 + EXIF 方向 + 尺寸计算）
  → OpenAiCompatibleProvider（endpoint / Key / 模型 / 超时 / HTTP）
  → AiRecognitionParser（JSON code fence / 缺字段 / 截断兜底）
  → AiRecognitionSanitizer（调味料合并 + 原料误拆提示）
  → NutritionMatch（本地食物库匹配）
  → RecordConfirm 可编辑确认页
  → FoodRefinePatch / AiPrompts（用户修正、reSplit、userEdited 保护）
  → AiSaveGate（用户确认后写入）
```

链路中 `AiSaveGate` / `RecordConfirm` 的确认写入边界未改；AI 仍未绕过门禁直接写 DAO。

## 2. 根因与修复

| P0 问题 | 审计结论 | 处理 |
| :--- | :--- | :--- |
| `NutritionMatch` 60 分保底 | 确认存在：`score()` 对包含关系 `(88 - diff*4).coerceAtLeast(60)`，单字「西」也能拿 84 分 | 移除保底；单字重叠直接 0；括号修饰不参与主名匹配；新增 `explainMatch()` |
| `NutritionMatch` 默认接受线过低 | `pick()` 默认 threshold=55，部分重合候选会被接受 | 默认阈值改 75；精确/包含匹配（≥80）可通过，仅部分重合（≤70）拒绝 |
| `AiError` 被压扁 | Provider 已将多数错误正确分类；但 404（模型/接口不存在）落入 `InvalidResponse`，408（超时）亦未独立 | 404 → `ModelUnavailable`，408 → `Timeout`；其余映射保留 |
| 用户编辑被覆盖 | `FoodRefinePatch` 已有 `userEdited` / `editedFields` 字段级保护，`AiPrompts` 有对应规则 | 审计确认存在且未被本次改动破坏；不重复造字段 |
| Sanitizer 覆盖用户输入 | 当前 `AiRecognitionSanitizer` 只合并调味料、降置信度，不改名、不改用户明确重量 | 审计确认；不重写 |
| 图片压缩 / EXIF | `ImageRecorder` + `ImageSizeCalculator` 已有尺寸分层；真机大图/旋转未验证 | 本轮不改；标 `NOT VERIFIED` |

## 3. NutritionMatch 评分前后对比

| 输入 | 本地候选 | 修复前 | 修复后 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| 米饭 / 米饭 | 米饭 | 100 | 100 | 完全一致 |
| 白米饭 / 米饭 | 米饭 | 84 | 84 | 包含且差 1 字，仍可通过 |
| 米饭（熟）/ 米饭 | 米饭 | 60 | 100 | 括号修饰剥离 |
| 西 / 西瓜 | 西瓜 | 84 | **0** | 单字不再保底，默认拒绝 |
| 西红柿 / 西瓜 | 西瓜 | 0 | 0 | 非包含且公共子串不足 |
| 佛跳墙 / 米饭等 | — | 0 | 0 | 空结果 |

阈值依据：现有 `NutritionMatchTest` 样本 + 「西红柿→西瓜」误配样本；75 是保守接受线，不是医学结论。

## 4. AiError 映射表（关键变化）

| HTTP / 异常 | 修复前 | 修复后 |
| :--- | :--- | :--- |
| 401/403 | `InvalidApiKey` | 不变 |
| 402 | `InsufficientBalance` | 不变 |
| 404 | `InvalidResponse` | `ModelUnavailable` |
| 408 | `InvalidResponse` | `Timeout` |
| 429 | `RateLimited` | 不变 |
| 5xx | `ModelUnavailable` | 不变 |
| 400 / 其它 | `InvalidResponse` | 不变 |
| IOException / JSONException | `Network` / `InvalidResponse` | 不变 |
| 其它异常 | `Unknown`（脱敏） | 不变 |

## 5. Prompt 关键规则（审计确认已存在）

`AiPrompts` 已要求：用户说清名称/份量则保留；`userEdited=true` 或 `editedFields` 命中字段默认不覆盖；未点名条目不动；SPLIT 保留稳定 clientId；新条目营养估算需降低置信度。本轮未重写 Prompt。

## 6. 修改文件

- `app/src/main/java/com/qingji/app/domain/NutritionMatch.kt`
- `app/src/main/java/com/qingji/app/data/remote/ai/OpenAiCompatibleProvider.kt`
- `app/src/test/java/com/qingji/app/domain/NutritionMatchTest.kt`

## 7. 验证与未验证

- 定向测试：`NutritionMatchTest` / `AiRecognitionQualityTest` 等全绿。
- 全量测试与构建见工单 04。
- **NOT VERIFIED**：真实模型文字/视觉端到端、401/429/5xx 真响应、大图/旋转/损坏图真机行为、语音识别真机路径。

## 8. 结论

已消除「60 分保底」与 404/408 错误压扁两个确定性缺陷；用户编辑保护链路经审计确认存在且未破坏。真机/真实模型项保持 BLOCKED。

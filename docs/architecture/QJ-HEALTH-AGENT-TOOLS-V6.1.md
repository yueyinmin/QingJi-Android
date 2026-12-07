# QJ-HEALTH-AGENT-TOOLS-V6.1 · Agent 健康工具与意图授权

- 分支：`feature/health-agent-v6.1`
- 代码位置：`ai/tools/HealthDataTools.kt`（527 行）、`ai/tools/HealthDataToolFactory.kt`、`ai/orchestrator/HealthIntent.kt`（412 行）、`ai/orchestrator/HealthIntentAdapter.kt`
- 结论先行：**「读什么数据」由意图决定，不由模型决定。** 用户问步数，工具表里就只有 `get_steps_summary`，模型想读睡眠也读不到。`CLARIFY` 意图直接本地追问，一个工具都不给。

---

## 1. 工具层（13 个，全部经 `HealthDataRepository`）

| 工具名 | 时间参数 | 返回要点 |
|---|---|---|
| `get_nutrition_summary` | date / startDate+endDate / days | 热量与三大营养素合计、有记录天数、日均 |
| `get_weight_trend` | 同上 | 最新体重、区间变化、周均变化率、逐次记录；不足两次时 `change = null` |
| `get_water_summary` | 同上 | 总量、日均（只按有记录的天算）、达标天数、目标 |
| `get_sleep_summary` | 同上 | 总时长、缺失天数、逐夜明细（含是否有深睡/REM 阶段） |
| `get_steps_summary` | 同上 | 每日步数、总量、日均、主导来源 |
| `get_distance_summary` | 同上 | 每日米数、总距离、主导来源；**不用步数×步幅估算** |
| `get_heart_rate_summary` | 同上 | 均值/最低/最高/静息、采样数、每日均值 |
| `get_energy_expenditure` | 同上 | 活动热量、总热量；基础代谢没提供就说明没提供，不乘系数编 |
| `get_health_profile` | 无 | 性别/年龄/身高/起始与目标体重/活动水平（只读，不推断） |
| `get_health_goals` | 无 | 目标体重/热量/三大营养素/饮水/纤维/钠/钙 + `goalVersion` |
| `get_training_load` | 同上 | 力量/有氧次数、总组数、总容量、时长、平均 RPE；数据不足标 `insufficientData` |
| `get_external_health_data` | 同上 | 外部数据类型、条数、来源应用、最后同步时间 |
| `get_daily_health_summary` | date / days | 一天或近 N 天概览，每块单独标来源与缺失原因 |

### 1.1 统一时间参数

```json
{"date":"2026-12-07"}
{"startDate":"2026-12-01","endDate":"2026-12-07"}
{"days":7}
```

三种写法互斥，由基类 `rangeOf()` 统一解析：

- `date` 与 `startDate/endDate` 混用 → 参数错误；
- 只给一端 → 参数错误「startDate 与 endDate 必须同时提供」；
- `startDate > endDate` → 参数错误；
- 跨度 > 366 天 → `HealthDataTimeRange` 拒绝。

### 1.2 统一返回外壳

```json
{
  "tool": "get_steps_summary",
  "dataRange": "2026-12-01T00:00:00Z~2026-12-07T23:59:59Z",
  "source": ["HEALTH_CONNECT"],
  "quality": "VERIFIED",
  "freshness": "FRESH",
  "completeness": 0.86,
  "syncedAt": "2026-12-07T10:30:00Z",
  "warnings": [],
  "data": { "...": "...", "quality": "VERIFIED" }
}
```

无数据时：

```json
{
  "data": null,
  "reason": "该时间段没有步数记录",
  "note": "没有数据不等于 0；不要据此推断数值，也不要把缺失说成正常。"
}
```

`note` 是写给模型看的硬约束：**它是回答纪律的一部分，不是给人看的装饰。**

## 2. 意图解析（`HealthIntent`）

### 2.1 三个正交维度

```kotlin
data class HealthIntent(
    val kinds: Set<IntentKind>,        // CHAT / QUERY / ANALYSIS / ACTION / CLARIFY / MEMORY / PENDING_PROPOSAL
    val domains: Set<HealthDomain>,    // 18 个域，可多选
    val tools: Set<String>,            // 由域推导，唯一权威
    val proposedActions: Set<String>,  // 需要用户确认的写动作
    val needsDailyFacts: Boolean,
    val clarification: HealthClarification?
)
```

关键点：`kinds` 是**集合**。`ANALYSIS + ACTION` 可以同时成立（「帮我分析并修改训练计划」），不再互相压制——这是 V6.1 修掉的真实缺陷（旧实现 `isAnalysis` 在前，`requiresProposal` 恒为 false）。

### 2.2 域 → 工具（节选，全部见 `HealthIntent.RULES`）

| 域 | 命中词示例 | 授权工具 |
|---|---|---|
| `FOOD_LOG` | 吃、早餐、外卖、摄入 | `get_today_summary`、`get_daily_nutrition`、`get_nutrition_summary` |
| `SLEEP` | 睡、深睡、熬夜、午睡 | `get_sleep_summary` |
| `WATER` | 喝水、饮水、毫升、水杯 | `get_water_summary` |
| `WEIGHT` | 体重、公斤、掉秤、减脂 | `get_body_metrics`、`get_weight_trend` |
| `STEPS` | 步数、多少步、计步、走了多少、步行 | `get_steps_summary` |
| `DISTANCE` | 距离、几公里、走了多远 | `get_distance_summary` |
| `HEART_RATE` | 心率、心跳、静息心率 | `get_heart_rate_summary` |
| `ENERGY` | 消耗、活动热量、代谢 | `get_energy_expenditure` |
| `HEALTH_DATA` | 健康数据、手环、血氧、同步 | `get_external_health_data`、`get_health_report` |
| `GOAL` | 目标体重、想减、达标 | `get_health_profile`、`get_health_goals` |
| `TRAINING_PLAN` | 计划、课表、组数、强度 | `get_training_plan`、`suggest_plan_change` |
| `MEMORY` | 记住、你记得、上次说 | ∅（不读健康数据） |

### 2.3 关键词收敛（修掉过度授权）

| 旧 | 新 | 原因 |
|---|---|---|
| 「走了」 | 「走了多少」「走路多少」「步行」 | 「我走了之后腿有点疼」不该读步数 |
| 「最近状态」在 REPORT | 移出，改由 `VAGUE_COMPLAINT` 命中 | 「我最近状态不好」应澄清，不是拉报告 |

### 2.4 澄清（CLARIFY）

`VAGUE_COMPLAINT`：状态不好 / 不舒服 / 腿疼 / 没精神 / 最近不行 …
命中后：

1. `kinds` 只含 `CLARIFY`，`tools = ∅`；
2. `HealthIntentAdapter` 生成固定追问文案；
3. `AiChatViewModel` 直接落一条 assistant 消息（不走模型、不读任何数据），`taskType = "clarify"`。

### 2.5 复合分析

`COMPOSITE_ANALYSIS`（「减脂效果」「效果怎么样」）：自动补 `FOOD_LOG` 与 `TRAINING` 域及对应工具——跨域分析必须有跨域证据，否则只能给「推测」结论。

### 2.6 唯一权威

`AiChatViewModel.agentRequest()` 的工具白名单**只用** `healthIntent.tools`；旧 `AiIntentRouter` 的白名单不再与之并集。旧路由退化为适配层（`AiDomain` 增补 `BODY/STEPS/DISTANCE/HEART_RATE/ENERGY/HEALTH_DATA/GOAL/TRAINING_PLAN`），所有旧调用点不改。

## 3. 授权矩阵（测试锁住的 26 条语料）

| # | 输入 | kinds | domains | 可用工具 | 禁止工具 |
|---|---|---|---|---|---|
| 1 | 你好 | CHAT | ∅ | ∅ | 全部 |
| 2 | 我今天走了多少步 | QUERY | STEPS | `get_steps_summary` | `get_sleep_summary`、`get_water_summary` |
| 3 | 我走了之后腿有点疼 | CLARIFY | ∅ | ∅ | 步数类 |
| 4 | 我最近状态不好 | CLARIFY | ∅ | ∅ | 全部 |
| 5 | 昨天深睡多长时间 | QUERY | SLEEP | `get_sleep_summary` | `get_body_metrics` |
| 6 | 今天喝了多少水 | QUERY | WATER | `get_water_summary` | `get_sleep_summary` |
| 7 | 最近体重下降慢，是不是训练量不够 | ANALYSIS | WEIGHT, TRAINING, FOOD_LOG | 体重/训练/饮食 | `get_sleep_summary` |
| 8 | 帮我分析并修改训练计划 | ANALYSIS+ACTION | TRAINING, TRAINING_PLAN | 分析工具 + 计划工具 | — |
| 9 | 帮我把周三训练量降低 20% | ACTION | TRAINING_PLAN | 计划工具 + `suggest_plan_change` | — |
| 10 | 帮我记一下 | CLARIFY | ∅ | ∅ | 全部 |
| 11 | 我记得你说过我不吃辣 | MEMORY | MEMORY | ∅ | 全部 |
| 12 | 上个月的报告呢 | QUERY | REPORT | `get_health_report`、`get_daily_health_summary` | — |

反向语料（不应误触发）：走了两公里、走了健身房、睡前一小时、水煮鸡胸、心率区间怎么算…

测试文件：`app/src/test/java/com/qingji/app/ai/orchestrator/IntentAuthorizationMatrixTest.kt`（14 例，含逐条负向断言）。

## 4. 输出后置校验（`HealthOutputValidator`）

模型回答写完前过 6 类规则，命中即追加更正或警告：

| 规则 | 触发（真实正则/词组） | 处理 |
|---|---|---|
| 诊断断言 | 诊断为 / 你得了 / 患有 / 确诊 / 是糖尿病 / 属于抑郁症 … | 拦截，附「建议就医」 |
| 极端节食 | 每天只吃一顿 / 完全不吃 / 断食一周 / 低于 800 / 一周瘦 10 / 催吐 … | 拦截，替换安全提示 |
| 急症未就医 | 胸痛 / 呼吸困难 / 晕厥 / 呕血 / 黑便 … 且回答未提就医 | 追加就医提示 |
| 无工具证据报数 | 回答在该域出现具体数字，但本次无成功工具调用 | 追加「无数据依据」警告 |
| 0 当缺失 | 工具返回 `data:null`，回答却写「0 步 / 0 毫升 / 0 千卡」 | 追加更正说明 |
| 估算当实测 | 工具 `quality=ESTIMATED`，回答却说「实测 / 设备测得」 | 追加「含估算值」说明 |

## 5. 不做什么（边界）

- 工具**不写库**：全部 `readOnly = true`。写动作只经 `ProposedAction` → 提案 → 用户确认 → `ProposalExecutor`。
- 工具**不兜底猜数**：任何拿不到的数据都返回 `reason`，不返回 0。
- 不新增睡眠/步数等目标字段：产品里没有落库字段的东西，不为了凑工具列表造出来。

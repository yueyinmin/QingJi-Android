# QJ-HEALTH-AGENT-V6.0 · 实施报告（IMPLEMENTATION-REPORT）

执行时间：2026-12-07 22:51 ~ 2026-12-08 00:05
执行方式：审计 → 实测验证 → 选型 → 设计 → 实施 → 测试 → 交付（未中途等待确认）

---

## 1. 原始工程基线

| 项 | 值 |
|---|---|
| 仓库 | `C:/qingji-git/QingJi-Android-phase2` |
| 起点分支 / HEAD | `feature/health-platform-v3` / `dbc8b3b` |
| 工作区 | 干净 |
| 版本 | versionName `1.4.7` / versionCode `147` / targetSdk 35 / minSdk 26 / compileSdk 36 |
| 工具链 | AGP 8.9.1 / Kotlin 2.0.21 / KSP 2.0.21-1.0.28 / Compose BOM 2024.12.01 / Gradle 8.11.1 / JDK 21 |
| 主库 | Room v27，60+ 表 |
| AI 库 | Room v4（`qingji_ai.db`） |
| 单测基线 | 1416 / 0 / 0 / 0 |
| 真机 | `adb devices` 为空 |

详见 `docs/audit/QJ-HEALTH-AGENT-V6.0-BASELINE.md`。

---

## 2. 当前架构问题（审计结论，逐条有代码证据）

1. **意图单域早退**：`AiIntentRouter` 14 条正则顺序 `if`，命中即 `return`。实测「最近体重下降慢，是不是训练量不够」只拿到 `get_body_metrics`，训练与饮食永远查不到 → 工单场景 3 在当前架构下不可能成立。
2. **编排长在 UI**：`AiChatViewModel` 1,144 行，UI 状态 + 会话持久化 + 意图 + 记忆 + Agent 调用 + 候选卡 + 提案创建混在一起，编排无法脱离 Android 单测。
3. **没有任务级状态**：全仓库无 `AgentTask`/`Checkpoint`；断网或进程被杀后 assistant 气泡永远 `pending`。
4. **进度是假的**：`stageLabel` 全仓库仅 4 处出现（1 处声明 + 3 处赋值），唯一"进行中"文案是发送时写死的 `"已收到，正在理解需求"`。
5. **Provider 无路由**：`AiProviderCapabilities` 定义齐备但调用方不读；3 处硬构造 `OpenAiCompatibleProvider()`；失败无降级。
6. **只读工具覆盖不全**：9 个工具缺睡眠、饮水明细、健康画像、食物库、外部健康数据。

**同时确认的好消息**：`QingJiAgent`（工具循环/去重/上限/流式/取消）、`ProposalManager`（幂等/CAS/事务/审计/恢复）、`MemoryManager`（可信度分级）、40+ 领域计算器全部可用，**约 2,900 行 AI 代码不需要重写**。

---

## 3. 最终 Runtime 选择

**不引入第三方 Agent Runtime，保留并加强自研 Runtime。**

| | 自研 | Koog 1.4.0 | ADK 2.0.0 | LangChain4j 1.0.0 |
|---|---|---|---|---|
| 当前工具链能否编译 | ✅ | ❌（Kotlin 2.0.21 下 30 余个模块 metadata 2.3.0 不兼容） | ⚠️（需 compileSdk 37 + AGP 8.13 + Gradle 8.13 + packaging excludes） | ✅ |
| 包体积增量（debug） | 0 | **+8.26 MB** | **+23.2 MB** | +1.69 MB |
| 加权得分 | **4.10** | 3.65 | 3.35 | 3.25 |

证据与逐条失败日志见 `docs/audit/QJ-HEALTH-AGENT-V6.0-RUNTIME-COMPARISON.md`。

---

## 4. 选择依据

1. **硬阻塞**：Koog 在 Kotlin 2.0.21 下直接编不过（不是配置问题）；升 Kotlin 2.3 会连带 KSP、Compose 编译器、446 个源文件全量重编译，并触发 `kotlinOptions.jvmTarget` DSL 报错。
2. **依赖冲突**：ADK 强带 Room **2.8.4**（主工程 2.6.1）、appsearch、opentelemetry、google-auth-library、snakeyaml。
3. **地域**：ADK 默认推理侧是 GenAI/Gemini，中国大陆不可用；自研走 OpenAI 兼容协议，DeepSeek/通义/智谱/Kimi 直接可用。
4. **体量**：一个 20.5 MB 的 App 为了"工具循环"多吃 8~23 MB，普通设备不划算。
5. 工单裁决规则："差距不明显时优先依赖更少、Android 更稳、对 Google 服务依赖更低"——三条全部指向自研。

---

## 5. 国内外模型接入结果

| 模式 | 结论 | 说明 |
|---|---|---|
| 国内云 | ✅ 代码路径可用 | 现有 `OpenAiCompatibleProvider` 即 OpenAI 协议，`AiConfig.provider` 已预设 deepseek/qwen/doubao/kimi/glm/siliconflow |
| 海外云 | ✅ 代码路径可用 | 同一实现，改 baseUrl/model 即可；**不作默认通道** |
| 本地模型 | ❌ 未接入 | LiteRT-LM 实测 +71.6 MB；ML Kit 依赖设备内置 Gemini Nano（国内主流机型无）；Firebase AI 国内不可达 |
| 真实调用验证 | ❌ **未做** | 本轮无可用 API Key，未发起任何真实模型调用。不写"已连通" |

---

## 6. 本地模型验证结果

| 路线 | 编译 | 体积 | 可用性判断 |
|---|---|---|---|
| LiteRT-LM（`google-adk-kotlin-litertlm-android:2.0.0`） | ✅ | +71.6 MB | 普通机不可接受；模型还要单独分发 |
| ML Kit Gemini Nano（`...-mlkit-android:2.0.0-beta`） | ✅（坐标必须带 `-android`） | +25.5 MB | 依赖设备内置 Nano，国内基本没有 |
| Firebase AI | 未验证 | — | 中国大陆不可用，不作为候选 |

结论：**端侧模型不作为 Agent 主通道**；降级策略是"本地不可用则全走云"，业务功能不受影响。

---

## 7. 健康领域能力完成情况

| 能力 | 状态 |
|---|---|
| 健康画像读取 | ✅ 新增 `get_health_profile`（性别/年龄/身高/目标/活动水平/营养目标，`source=FACT`） |
| 饮食分析 | ✅ 既有 `get_today_summary` / `get_daily_nutrition` |
| 运动分析 | ✅ 既有 `get_training_history` / `analyze_training` |
| 睡眠分析 | ✅ 新增 `get_sleep_summary`（不推测深浅睡） |
| 饮水分析 | ✅ 新增 `get_water_summary`（达标天数/平均，目标取画像） |
| 体重趋势 | ✅ 既有 `get_body_metrics`（BodyAnalysisEngine） |
| 跨域分析 | ✅ 意图层多域 + 综合报告工具；提示词层沿用既有 `OUTPUT_SCHEMA`/`TrustLabel` |
| 目标与计划管理 | ⚠️ 部分：计划有 create/activate/deactivate/delete；**无 update**；**无目标更新提案**（见 §18） |
| 周期性复盘 | ⚠️ 沿用既有 NudgeManager + 报告工具，本轮未改 |

---

## 8. ProposalManager 接入情况

**未改动一行**。审计确认其已满足工单 §G 要求：SHA-256 幂等键、CAS 版本校验、事务执行、审计台账、`recoverExecuting`、`reconcile`、TTL 过期、8 态状态机、16 类执行器。

本轮所有新增能力都是**只读**，不产生新的写入路径，因此不需要新执行器。

---

## 9. 数据库变化

| 库 | 变化 | 风险 |
|---|---|---|
| 主业务库 `qingji.db` | **无变化**，仍 v27 | 零 |
| AI 库 `qingji_ai.db` | v4 → **v5**：新增 `ai_agent_task` + 3 索引，`MIGRATION_4_5` 只 CREATE | 低（不动老表；4 例 Robolectric 覆盖） |

`app/schemas/com.qingji.app.data.local.ai.AiDatabase/5.json` 已随代码提交。

---

## 10. 新增文件

```
app/src/main/java/com/qingji/app/ai/model/ModelGateway.kt        模型能力/路由/冷却
app/src/main/java/com/qingji/app/ai/model/ModelEndpoints.kt      AiConfig → 端点映射
app/src/main/java/com/qingji/app/ai/orchestrator/HealthIntent.kt 多域意图解析
app/src/main/java/com/qingji/app/ai/event/AgentEvent.kt          真实执行事件
app/src/main/java/com/qingji/app/ai/task/AgentTaskManager.kt     任务生命周期
app/src/main/java/com/qingji/app/data/local/ai/AiAgentTaskEntity.kt  任务表 + DAO
spike/agent-runtime/**                                            隔离验证工程
docs/audit/*.md (5)  docs/architecture/*.md (4)  docs/reports/*.md (2)
```

## 11. 修改文件

```
ai/agent/QingJiAgent.kt            加 onEvent（默认 no-op）+ 4 处发事件
ai/tools/ReadonlyTools.kt          工厂加 sleepRepository + 3 个新工具
data/local/ai/AiDatabase.kt        v5 + MIGRATION_4_5 + aiAgentTaskDao()
ui/viewmodel/AiChatViewModel.kt    建任务/收尾/事件驱动状态行/跨域工具并集
```

## 12. 删除文件

**无**。没有删除任何旧代码、旧工具、旧提案执行器。

---

## 13. 测试命令

```bash
./gradlew :app:testDebugUnitTest                    # 全量单测
./gradlew :app:assembleDebug :app:assembleRelease    # 打包
# 阶段 B 探针（独立工程，不影响主工程）
./gradlew -p spike/agent-runtime :app:assembleDebug -Pprobe=koog
```

## 14. 测试结果

**1453 tests / 0 failures / 0 errors / 0 skipped**（224 个 suite，较基线 1416 增 37）
详见 `QJ-HEALTH-AGENT-V6.0-TEST-REPORT.md`。

## 15. 构建结果

| 项 | 结果 |
|---|---|
| assembleDebug | ✅ |
| assembleRelease | ✅ 20,504,765 B（基线 20,488,381，+16 KB） |
| 签名 | `CN=QingJi`，证书 SHA-256 `07a2adf2…457136`（与历史包一致） |
| 产物 | `安装包/轻记-v1.4.7-147-健康Agent架构V6-正式版.apk`，SHA-256 `d55e5a6e…45df745` |

## 16. Git 分支

`feature/health-agent-v6`（从 `dbc8b3b` 切出）

## 17. Commit SHA

| Commit | 内容 |
|---|---|
| `4c7a7d3` | docs(agent): 5 份审计 + 4 份架构 |
| `1607362` | chore(agent): 隔离验证工程（spike） |
| `a653ac7` | feat(agent): ModelGateway / 多域意图 / 真实事件 / 任务持久化 |
| `b1c1bec` | docs(agent): 实施报告与测试报告（交付时 HEAD） |
| 其后一笔 | 仅回填本行 SHA 的文档提交，无代码变更 |

**推送状态：未推送**（工单要求不擅自推送；`local.properties` 含 token 与签名口令）。未合并 main，未创建 Release。

---

## 18. 未完成内容（逐条说明，不修饰）

| 项 | 状态 | 原因 |
|---|---|---|
| ModelGateway 接入主链路 | ❌ 未接线 | `AiProviderCapabilities` 的工具/流式能力默认 false，且**能力探测结果没有持久化**；此时接线会让"从没点过测试连接"的用户被判成不支持工具 → 健康问答直接退化。前置条件与四步接线计划见 `MODEL-GATEWAY.md` §3 |
| `HEALTH_GOAL_UPDATE` 提案 | ❌ 未实现 | `user_profile` 无 version 列，做 CAS 需要加列=迁移 28；不做则等于放弃并发保护 |
| `TRAINING_PLAN_UPDATE` 提案 | ❌ 未实现 | 计划更新走 UI 直接编辑，version 递增语义未确认；Agent 侧草率接入有改坏用户计划的风险 |
| 食物库查询工具 | ❌ 未实现 | 需要新的 SQL + 多表（food/brand/takeaway）聚合，时间不够，宁缺毋滥 |
| 外部健康数据工具 | ❌ 未实现 | V3 走 prompt 注入（`HealthContextProvider`），改成工具要重做选层策略 |
| 结构化输出校验器 | ❌ 未实现 | 现在靠提示词 + `AgentResponseParser` 兜底，属软约束 |
| 真机验证 | ❌ 未做 | `adb devices` 为空 |
| 真实模型调用验证 | ❌ 未做 | 无可用 API Key |

## 19. 剩余风险

| 风险 | 影响 | 缓解 |
|---|---|---|
| AI 库 v5 迁移 | 升级后 AI 页面打不开 | 只 CREATE；4 例 Robolectric；可回滚 APK |
| 跨域工具并集导致多查 | 多耗 token | 只在多域/分析时并集；纯聊天仍空工具 |
| 规则关键词覆盖不全 | 某些问法仍单域 | `evidence` 可追溯；下一步可加"低置信度时先追问" |
| 任务表存问题原文 | 隐私 | 截断 500 字、仅本机、7 天清理 |
| 软约束型健康安全 | 模型可能越界表述 | 已在 SECURITY 文档标记；下一阶段做后置校验 |
| 未做真实模型调用 | 提示词与工具协议在真模型上的表现未知 | 需用户提供 Key 后跑一次端到端 |

## 20. 下一阶段建议（按收益/风险排序）

1. **能力探测持久化 + ModelGateway 接线**（4 步，见 `MODEL-GATEWAY.md` §3）——这是"多模型可切换"的最后一公里。
2. **真机端到端跑一遍**：问一句跨域问题，确认工具事件与状态行在真机上的表现。
3. **`TRAINING_PLAN_UPDATE` 提案**：先确认 UI 编辑路径的 version 语义，再写执行器。
4. **结构化输出校验**：拒绝缺 `dataRange` 或把 INFERRED 写成 FACT 的结论。
5. **结构化长期记忆→健康画像**：把用户明确设置的长期目标与 Agent 记忆打通（现在两者是分开的）。

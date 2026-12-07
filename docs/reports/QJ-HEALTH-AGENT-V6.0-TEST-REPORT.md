# QJ-HEALTH-AGENT-V6.0 · 测试报告（TEST-REPORT）

分支：`feature/health-agent-v6`　测试时间：2026-12-08 00:29
命令：`./gradlew :app:testDebugUnitTest`

---

## 1. 结论

| 项 | 结果 |
|---|---|
| 用例总数 | **1453** |
| 失败 | **0** |
| 错误 | **0** |
| 跳过 | **0** |
| Suite 数 | 224 |
| 基线对比 | 1416 → 1453（**+37**） |
| assembleDebug | ✅ |
| assembleRelease | ✅ |

---

## 2. 本轮新增用例（37 例，逐个说明它锁住了什么）

### 2.1 `ModelRouterTest`（10 例）

| 用例 | 锁住的约束 |
|---|---|
| 没有任何端点时明确说没有配置 | 失败必须有原因，不能只说"失败" |
| 全部关闭与全部缺 key 要分开报 | 两种不可用不能混成一句 |
| 任务要工具调用时不会选只会聊天的模型 | 功能门槛生效；不支持的端点不进候选链 |
| 不满足能力时要说清缺哪几项 | UI 能提示"换个支持工具的模型" |
| 看图任务必须真有 visionModel | 声明 `imageInput=true` 但没有视觉模型名，仍然不算能看图 |
| 按优先级排序，同优先级按 id 稳定 | 结果可复现，便于测试与排查 |
| 连续失败达到阈值后进入冷却并排到后面 | 不会每次都先撞挂掉的服务 |
| 全部在冷却中时明确告知稍后再试 | 不假装还有可用模型 |
| 成功一次会清零失败计数 | 恢复后不能永远背着失败记录 |
| 没验证过的能力声明不会被当成支持 | `verifiedAt=0` 只算"可试文本"，不算"支持工具" |

### 2.2 `ModelEndpointMapperTest`（3 例）

| 用例 | 锁住 |
|---|---|
| 未测过的视觉能力不会被当成支持 | `NOT_TESTED` ≠ `SUPPORTED` |
| 实测通过的视觉能力才写入端点 | 正向路径；`modelFor(IMAGE_INPUT)` 用 visionModel |
| 没填 key 的配置直接不可用 | 没 key 不参与排序 |

### 2.3 `HealthIntentResolverTest`（10 例）

| 用例 | 锁住 |
|---|---|
| 纯聊天不查任何数据 | 工单场景 1 |
| 空问题按聊天处理，不抛异常 | 健壮性 |
| 单域查询只给该域工具 | 不多授权 |
| **体重下降慢是不是训练不够 必须同时拿到体重与训练** | 工单场景 3：旧路由在此必败 |
| **分析类问题不会退化成只查一个域** | 睡眠+减脂跨域 |
| 写操作要走提案，且工具仍然只有只读的 | 写入仍走提案 |
| 含糊的写操作先追问，不瞎猜 | 「帮我记一下」→ CLARIFY |
| 有待确认提案时的"改成"走原卡修改 | 不新建重复记录 |
| 没有待确认提案时"改成"不当成改卡 | 防误判 |
| 证据词可追溯 | 出问题能解释为什么走了这条分支 |

### 2.4 `QingJiAgentEventTest`（3 例）

| 用例 | 锁住 |
|---|---|
| 工具执行会按真实顺序发出事件 | `Planned → ToolStarted → ToolCompleted → Completed`，且 `ToolStarted.uiLabel()` = 「正在读取：今日饮食与饮水」 |
| 没有工具调用时不会凭空发出工具事件 | **进度不能编**：没执行就没有工具事件 |
| 工具失败也会如实发出失败事件 | `ok=false` 且文案含「失败」 |

### 2.5 `AgentTaskManagerTest`（7 例）

| 用例 | 锁住 |
|---|---|
| 开始任务记录真实域与工具数 | 状态从真实意图来 |
| 同一条用户消息重复开始不会产生两个任务 | 幂等（表上有唯一索引兜底） |
| 工具完成事件会让执行计数加一 | 计数不是摆设 |
| 结束任务写入状态与错误码 | FAILED + 原因可追 |
| 崩溃恢复把残留的 RUNNING 收尾成 INTERRUPTED | 不会永远转圈；且**不重放** |
| 待确认事件会记录提案 id | 任务与提案可关联 |
| 清理只删过旧任务 | 7 天保留策略生效 |

### 2.6 `AiDatabaseMigration4To5Test`（4 例，Robolectric）

| 用例 | 锁住 |
|---|---|
| 迁移后新表与三个索引都存在 | 索引名与实体声明一致（Room 启动校验） |
| 迁移不动老表与老数据 | `ai_message` 数据仍在 |
| 新表可以插入并按 userMessageId 查回 | 默认值合法 |
| userMessageId 唯一索引真的能挡住重复 | 唯一约束真的生效（插入第二条抛错） |

---

## 3. 回归覆盖（原有 1416 例全绿）

重点关注了被改动文件相关的既有测试：

| 改动 | 相关既有测试 | 结果 |
|---|---|---|
| `QingJiAgent` 加 `onEvent` | `QingJiAgentTest`（工具循环/去重/上限/流式/取消） | ✅ 全绿（默认 no-op，零行为变化） |
| `ReadonlyTools` 加工具 | `ai/tools/*` 既有工具测试 | ✅ |
| `AiDatabase` v5 | 无既有 AI 库迁移测试（本轮新增 4 例） | ✅ |
| `AiChatViewModel` 加任务/事件 | `AiChatViewModel*`、`AiHistoryDate*` 等 | ✅ |
| `AiIntentRouter` 未改 | `AiIntentRouterTest`、`V21IntentRecognitionTest` | ✅ |

---

## 4. 未覆盖（如实列出）

| 场景 | 为什么没覆盖 |
|---|---|
| 真实模型调用（国内/海外） | 无可用 API Key |
| 真机上的事件刷新频率与 UI 表现 | `adb devices` 为空 |
| 进程被杀后的恢复 | 需要真机/模拟器杀进程，Robolectric 无法真实模拟 |
| ModelGateway 的降级链路 | 尚未接线，只有纯函数级测试 |
| 图片识别链路 | 本轮未改该链路 |
| 端侧模型运行 | 未接入 |

**没有**任何一项被写成"通过"。

---

## 5. 构建与产物校验

| 项 | 结果 |
|---|---|
| `assembleDebug` | BUILD SUCCESSFUL |
| `assembleRelease` | BUILD SUCCESSFUL，20,504,765 B |
| 签名校验 | `apksigner verify --print-certs`：`CN=QingJi, OU=QingJi, O=QingJi, L=Shanghai, ST=Shanghai, C=CN`，证书 SHA-256 `07a2adf268cbe8a6f8655db41437a950525570d32ee4ee9c6feba1bdf5457136` |
| 产物 SHA-256 | `d55e5a6efa0e84fc606db8c896d9f34341310142af04eef8c379eeb4545df745` |
| 体积变化 | 20,488,381 → 20,504,765（+16,384 B，新代码 + 新表无影响） |

---

## 6. 阶段 B 验证工程的可复现命令

```bash
# 需要 Gradle ≥ 8.13 与 compileSdk 37 才能跑 ADK 分支
cd <repo>
./gradlew -p spike/agent-runtime :app:assembleDebug -Pprobe=none     # 基线
./gradlew -p spike/agent-runtime :app:assembleDebug -Pprobe=koog     # 需先把 Kotlin 改成 2.3.10
./gradlew -p spike/agent-runtime :app:assembleDebug -Pprobe=adk      # 需 compileSdk 37 + AGP 8.13.2
```

实测体积：`none 874,589 / koog 9,135,443 / adk 24,072,396 / litertlm 72,459,423 / langchain4j 2,562,052`。

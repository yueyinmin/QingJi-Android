# QJ-HEALTH-AGENT-V6.0 · 工程基线（BASELINE）

采集时间：2026-12-07 22:51 ~ 23:05（全量单测一次复跑见 §8）
采集方式：`git` / `gradlew` / 直接读源码文件，**未引用任何历史报告结论**

---

## 1. 仓库与工作区

| 项 | 实测值 | 证据 |
|---|---|---|
| 仓库路径 | `C:/qingji-git/QingJi-Android-phase2` | `pwd` |
| 当前分支 | `feature/health-platform-v3` | `git branch --show-current` |
| 当前 HEAD | `dbc8b3b docs(health): backfill final head sha into implementation and testing reports` | `git log -1` |
| 工作区状态 | **干净**（`git status --short` 无输出） | `git status --short` |
| 未提交改动 | 无 | 同上 |
| 远端配置 | 存在 `origin`，本工单**未推送**（见报告 §Git） | — |

> 工单要求「工作区干净则新建 `feature/health-agent-v6`」。当前工作区干净，分支从 `dbc8b3b` 切出。

---

## 2. 版本与构建配置

| 项 | 实测值 | 来源 |
|---|---|---|
| versionName | `1.4.7` | `app/build.gradle.kts:126` |
| versionCode | `147` | `app/build.gradle.kts:125` |
| compileSdk | `36` | `app/build.gradle.kts:44` |
| minSdk | `26` | `app/build.gradle.kts:50` |
| targetSdk | `35` | `app/build.gradle.kts:51` |
| AGP | `8.9.1` | `gradle/libs.versions.toml:8` |
| Kotlin | `2.0.21` | `gradle/libs.versions.toml:9` |
| KSP | `2.0.21-1.0.28` | `gradle/libs.versions.toml:10` |
| Compose BOM | `2024.12.01` | `gradle/libs.versions.toml:14` |
| Gradle | `8.11.1`（腾讯镜像分发） | `gradle/wrapper/gradle-wrapper.properties` |
| JDK | Temurin `21.0.9` | `java -version` |
| Room | `2.6.1` | `gradle/libs.versions.toml:16` |
| OkHttp | `4.12.0` | `gradle/libs.versions.toml:23` |
| 数据库版本 | `27` | `AppDatabase.kt:191` |
| app 模块声明依赖 | 39 条 | `grep -c` `app/build.gradle.kts` |
| 主代码规模 | 446 个 `.kt`，约 4.39 MB 源码 | `find`/`wc` |
| 测试文件数 | 214 个 `.kt`（`app/src/test`） | `find` |
| 现有正式包 | `轻记-v1.4.7-147-健康数据增量同步-正式版.apk`，20,488,381 B，SHA-256 `9375d9f7…cdf1d` | `sha256sum` |

### 2.1 依赖解析策略（对本工单有直接影响）

`settings.gradle.kts` 使用 `RepositoriesMode.FAIL_ON_PROJECT_REPOS`，仓库顺序为：

```
maven.aliyun.com/repository/google → public → repo.huaweicloud.com → google() → mavenCentral()
```

**实测**：`ai.koog` 在阿里云 public 镜像下返回空目录（`curl` 404/空），`com.google.adk` 同样不在阿里云镜像。两者都必须走 `mavenCentral()` 直连，或另配镜像。
→ 结论：引入这两个框架会让**中国网络环境下的首次构建**依赖对 Maven Central 的直连能力，这是「普通 Android 手机可用」之外的第二个可用性风险（构建期，非运行期）。

---

## 3. 现有构建健康度

| 项 | 结果 |
|---|---|
| `assembleDebug` | 通过（本轮 `spike` 壳工程与主工程分别验证，主工程本工单未改依赖） |
| `assembleRelease` | 通过（2026-12-07 22:35 产出正式包，签名 `CN=QingJi`） |
| 全量单测 | 1416 / 0 failures / 0 errors / 0 skipped（本工单结束前复跑，见 `QJ-HEALTH-AGENT-V6.0-TEST-REPORT.md`） |
| CI | **无 CI 配置**（仓库内无 `.github/workflows`、无 Jenkinsfile） |

---

## 4. 现有 AI 代码规模（真实统计）

`app/src/main/java/com/qingji/app/ai/` 共 **26 个文件、约 2,900 行**：

| 文件 | 行数 | 职责 |
|---|---|---|
| `tools/ReadonlyTools.kt` | 720 | 9 个只读工具（本地确定性聚合） |
| `agent/QingJiAgent.kt` | 351 | 工具调用循环、去重、上限、流式 |
| `proposal/ProposalManager.kt` | 337 | 提案状态机、幂等、CAS、审计 |
| `memory/MemoryManager.kt` | 283 | 长期记忆规则层 |
| `health/HealthContextProvider.kt` | 164 | 按问题选层的健康上下文（V3 新增） |
| `proposal/BusinessProposalExecutor.kt` | 130 | 饮水/睡眠/体重/日记/身体/断食/自律 7 类提案执行 |
| `nudge/NudgeManager.kt` | 129 | 主动提示 |
| `ToolExecutor.kt` | 118 | 并发/超时/参数校验 |
| `proposal/CustomExerciseProposalExecutors.kt` | 104 | 自定义动作 3 类 |
| `agent/ContextBuilder.kt` | 97 | 上下文最小化 |
| `agent/AgentModels.kt` | 86 | 请求/结果/可信度标签 |
| 其余 15 个文件 | ≤81 | 解析、过滤、隐私、计划建议、训练 |

模型层 `data/remote/ai/` 共 8 个文件，其中 `OpenAiCompatibleProvider.kt` 单文件 **26,756 字节**，是唯一的 Provider 实现。

---

## 5. 与工单假设的差异（必须纠正的先验）

工单 §D1 提到旧系统「无论用户问什么都先查食物库」。**现状不成立**：

- `AiIntentRouter.route()`（`domain/ai/AiIntentRouter.kt`）对 `CHAT` 返回空工具集；
- `QingJiAgent` 只把 `request.allowedToolNames` 白名单内的工具交给模型（`QingJiAgent.kt:109-112`）；
- `ContextBuilder` 对空工具集显式写入「当前没有可用工具；只能基于已给上下文回答」。

→ 这一点在 V4.1 已修。本工单不应把「重复修复已修问题」算作工作量，也不应据此判定架构落后。

---

## 6. 环境限制（真机/设备）

| 项 | 实测 |
|---|---|
| `adb devices` | **空**（无连接设备） |
| 可用 Android 平台 | `android-35`、`android-36`（`android-37.0` 本工单已按需下载，见运行记录） |
| 结论 | 一切设备相关结论只能标「未验证」，不得写成已通过 |

---

## 7. 基线结论（供后续阶段引用）

1. 工程本身健康：能编译、能出包、1416 单测通过。
2. AI 侧不是「一穷二白」：已有真实工具循环、Provider 抽象、能力声明、提案 CAS 状态机、记忆可信度体系。**可复用资产远大于待替换资产。**
3. 真正的结构性缺口只有四个，本工单据此设计（详见 `AGENT-AUDIT`）：
   - 意图是**单域早退**的正则链，跨域问题必然只查一个域；
   - 编排逻辑长在 `AiChatViewModel`（1,144 行）里，UI 与业务不可分割、不可单测；
   - 没有**任务级**持久化与恢复（提案级有，任务级没有）；
   - 执行进度是**假状态**：`stageLabel` 只在开始时写死一句 `"已收到，正在理解需求"`。

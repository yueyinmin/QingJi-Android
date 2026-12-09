# QJ-BASELINE-RECONCILE-V1 · 只读基线核对报告

- 审计时间：2026-12-09 12:41–12:47
- 仓库：`C:/qingji-git/QingJi-Android-phase2`
- 工单性质：只读审计（本报告是唯一落盘产物）
- **基线覆盖**：用户已确认以 A–F 完成后的 `feature/qj-next-f-stability @8f5bb52` 作为 UI V3 实施基线；原交接记录中的 `27f287f` 仅作历史对照。
- 结论：**PASS WITH RISKS** —— 基线关系清楚，可进入 UI V3；真机/远端后续变化仍有风险。

## 1. 前置状态

| 项 | 实测值 |
| :--- | :--- |
| `git status --short` | 空（clean；本报告落盘前） |
| 当前分支 | `feature/qj-next-f-stability` |
| HEAD | `8f5bb520f6211baf538e7fd0e83d578100477f18` |
| `git log -1 --oneline --decorate` | `8f5bb52 (HEAD -> feature/qj-next-f-stability) docs(f): README 同步真实版本与测试规模，补齐工程稳定化交接` |
| `origin` | `https://github.com/yueyinmin/QingJi-Android.git` |
| fetch 前本地 `origin/main` | `5bdf779762d5916e204cf6a5ad38db49fc537e3a`（过期引用） |

## 2. fetch 结果

`git fetch origin` 成功：

```
5bdf779..5e8ada3  main       -> origin/main
```

| 项 | 实测值 |
| :--- | :--- |
| 真实 `origin/main` | `5e8ada3685ef96cb35c6f9dfdaa1668cb2fe7ec5` |
| `git log -1 --oneline --decorate origin/main` | `5e8ada3 (origin/main, origin/HEAD, feature/ui-theme-visual-rework) merge: 合并健康 Agent V6.1 与全局主题重构 V1` |
| fetch 后工作区 | 无跟踪文件改动；只有本报告未跟踪 |

交接材料中「Bundle 内 origin/main 曾指向旧 5bdf779」的警告已被本次 fetch 消除。

## 3. 基线关系

| 检查 | 结果 |
| :--- | :--- |
| `git cat-file -t 5e8ada3 / 27f287f / 8f5bb52` | 三者均为 `commit` |
| `git merge-base 5e8ada3 8f5bb52` | `5e8ada3`（新基线直接建立在工单参考基线之上） |
| `git merge-base 27f287f 8f5bb52` | `27f287f`（历史 7 提交也包含在新基线内） |
| `git rev-list --left-right --count 5e8ada3...8f5bb52` | `0 24`：真实 origin/main 无独占提交，新基线领先 24 个本地提交 |
| `git rev-list --left-right --count 27f287f...8f5bb52` | `0 17`：历史 HEAD 无独占提交，新基线再领先 17 个 A–F 提交 |
| `git diff --stat 5e8ada3..8f5bb52` | 81 files changed, 5061 insertions(+), 114 deletions(-) |

结论：新基线 `8f5bb52` 是 `5e8ada3` 与 `27f287f` 的**严格后代**，没有分叉提交，适合作为 UI V3 的唯一实施基线。

## 4. 交接记录中 7 个本地提交逐项核对

| 提交 | 完整 SHA / 父提交 | 文件与性质 | 是否在 `origin/main` |
| :--- | :--- | :--- | :--- |
| `6c1dbf1` | `6c1dbf17811a3b144040964ebe08f0bde086b5b2` ← `5e8ada3` | A 审计报告 1 文件 | NO |
| `e9de99f` | `e9de99fbfa0bda9179ec9f40c80cefe93e2ab72b` ← `6c1dbf1` | SettingsStore / SettingsScreen / HomeDisplayMode / SettingsViewModel（源码 + 设置持久化） | NO |
| `a187496` | `a18749664363f477c9885384f850068e3f1a8533` ← `e9de99f` | HomeCards / HomeScreen / HomeTodayDataSheet / HomeDualModeTest（源码 + 测试） | NO |
| `75469de` | `75469deb08a258b14cbf1ba69847e323899bee23` ← `a187496` | A 实施报告 1 文件 | NO |
| `4ab58ab` | `4ab58ab487832a7760d828e5dd30186528c6d941` ← `75469de` | HomeScreen / HomeDualModeTest，恢复 FULL 模式 ExerciseWeekCard | NO |
| `31e01d1` | `31e01d19c6c3ab4fbbe36c150ce5d96a92c591ed` ← `4ab58ab` | ThemePalette / ThemePaletteTest，OLED 纯黑 | NO |
| `27f287f` | `27f287f623b0a01ddc46197dda74750093842897` ← `31e01d1` | FormWidgets / TopBarSeamlessTest，PageTopBar 去灰带 | NO |

7 个提交均未进入 `origin/main`，但全部是新基线 `8f5bb52` 的祖先；不存在丢失或被覆盖。

## 5. 主题与顶部栏现状（只读）

| 文件 | 现状 |
| :--- | :--- |
| `ThemePalette.kt:93-102` | 深色页面背景 `Color.Black`；卡片 `hsl(base,0.15f,0.210f)`，抬升卡片 `0.250f`；与工单描述一致 |
| `ThemePaletteTest.kt:98-107` | 硬编码断言 20 套深色主题页面背景必须是 `Color.Black`，卡片不得纯黑；UI V3 若改深炭灰需改断言但**不得删测试** |
| `FormWidgets.kt:65,79` | `PageTopBar` 背景用 `.background(PageBackground)`，与状态栏/内容区连续 |
| `TopBarSeamlessTest.kt:28-36` | 静态断言 `.background(PageBackground)` 且不含 `.background(CardWhite)`；工单提示后续应按语义连续性验证，不锁死具体 Compose API 字符串 |

## 6. 首页双模式现状（只读）

| 检查点 | 结论 | 证据 |
| :--- | :--- | :--- |
| 模式定义与非法值回退 | FULL / SIMPLE；`fromKey()` 非法值回 FULL | `HomeDisplayMode.kt:9-20` |
| 持久化 | DataStore key `home_display_mode`，默认 FULL | `SettingsStore.kt:38,157,253`；`SettingsViewModel.kt:191` |
| 同一数据口径 | 两模式共用同一 `progressVm` / 业务数据；显示模式只决定组件是否出现 | `HomeScreen.kt:145,418-423` |
| ExerciseWeekCard | FULL 模式已恢复 | `HomeScreen.kt:419-423` |
| 今日数据面板 | 两模式共用，日期绑定 `state.date`，弹窗不取系统当天 | `HomeScreen.kt:599-602`；`HomeTodayDataSheet.kt:49-85` |
| 关键测试 | `HomeDualModeTest` 存在；E 阶段已同步三源去重断言 | `app/src/test/java/com/qingji/app/ui/HomeDualModeTest.kt` |
| 真机行为（重启保持、闪烁、热区、滚动） | **NOT VERIFIED** | 无设备 |

## 7. 测试与构建基线

本次 01 工单为只读审计，**未运行**测试或构建，不产生本轮实测数据。历史记录（F 阶段留档，非本轮实测）：

- 1599 例 / 0 失败 / 0 错误 / 0 跳过。
- `assembleDebug` / `assembleRelease` 通过。
- Release APK 20,619,453 B，SHA-256 `ecc24bb8656823742b1f2631c5584218cd2033d8ad4c629f20d2b2baa7260ce3`。
- `TrainingViewModelB112Test` 既有 flaky：曾偶发失败、单独复跑通过。

## 8. UI V3 推荐实施基线

**`feature/qj-next-f-stability @8f5bb520f6211baf538e7fd0e83d578100477f18`**（用户已确认）。

理由：它是 `origin/main 5e8ada3` 与历史 `27f287f` 的严格后代；A–F 六阶段成果全部保留；无分叉提交。

## 9. 风险与阻塞项

| 项 | 状态 |
| :--- | :--- |
| 6 条阶段分支未推送 / 未合并 main | 需用户后续决策，本工单未执行 |
| 真机 UI / 主题 / 热区 / 滚动 | BLOCKED |
| OPPO / Health Connect / 真实模型 | BLOCKED |
| 训练并发测试偶发失败 | 既有 flaky，已留档 |
| 远端 main 在 UI V3 期间可能变化 | 每次开工前重新 fetch 核对 |

## 10. 结论

`PASS WITH RISKS`。基线核对完成，UI V3 可在 `8f5bb52` 上启动；本次到此停止，等待用户确认后再执行工单 02。禁止跳过 02 / 03 直接做集成验收。

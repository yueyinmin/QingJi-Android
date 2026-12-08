# QJ-FOOD-LOG-SWIPE-ENGINE-V4 · 基线审计（阶段 A）

审计时间：2026-12-07 17:52 ｜ 审计人：木木 ｜ 性质：**只读审计，未改任何代码**

## 一句话结论

当前基线 = `fix/home-meal-card-swipe-delete` / `822f398`（V3 布局重构），工作区干净，本地领先 `origin/main`（`5bdf779`）1 个提交未推。V2 已合并进 main。**V3 就是本轮重构的起点**；旧版交接包（09:11，`5f1f31a`）是常驻按钮时期的过期快照，不得作为基线。**本机无真机、且本轮未收到录屏文件**，"视频现象"无法直接核验，本审计以真实代码 + 交接记录为依据。

## 1. Git 基线（命令输出实录）

| 项 | 实测值 |
|---|---|
| 当前分支 | `fix/home-meal-card-swipe-delete` |
| HEAD | `822f3984989c70b99d99dadb16b8057607ab9a67` — `feat(home): 餐食删除 UX V3（布局层级重构）`（2026-12-07 17:27:23 +0800） |
| 工作区 | `git status --short --branch` → `## fix/home-meal-card-swipe-delete`，**无未提交修改** |
| origin/main | `5bdf779` — `docs(home): 补充 V2 实施报告` |
| origin/fix/home-meal-card-swipe-delete | `5bdf779`（远端分支停在 V2，V3 未推） |
| 领先/落后 | `origin/main...HEAD` → `0  1`（领先 1，落后 0） |
| 未推送提交 | 仅 `822f398`（V3） |
| V2 是否已合并 | 是。`d9ee13c`（V2）已进 `origin/main`（`5bdf779` 为其后的报告提交） |

提交链（本次问题的相关部分）：
```
0f709db  重写滑动组件（Channel），未改首页 → 真机看不到
967ea5f  改常驻删除图标（用户否决：拥挤）
4578f35  恢复左滑 + 方向锁定，根治整页滚动抢手势   ┐
5f1f31a  真机「能点但看不到红色区」修复            ├─ 均已进 main
d9ee13c  V2：柔和视觉/全局唯一展开/FloatState/失败 Toast ┘
5bdf779  V2 实施报告（origin/main 当前）
822f398  V3：布局层级重构（本地，未推）  ← 本轮基线
```

## 2. 手机安装版本核对

| 项 | 结果 |
|---|---|
| `adb devices` | 空（守护进程已启动，无设备） |
| 能否读取手机当前安装版本 | **不能**。无设备，无法反查 `dumpsys package` / APK 签名 |
| 本机最新正式包 | `轻记-v1.4.7-147-删除布局UX优化-正式版.apk`，SHA-256 `974182fa0db02df3a4c849a19cfaf2c3a460af1e6bbdd9e68dae6de1a8fa6069` — 与交接记录一致，对应 V3 代码 |
| 同版本其它包 | `删除交互UX优化`（`a7e4a0f4…`，V2）、`首页左滑删除红色可见修复`（`82607be0…`，早期修复）。**v1.4.7 同版本 3 包并存** |

**结论**：禁止假设 GitHub main = 手机当前版本。目前只能确认"本机最新包对应 V3 代码"；主人手机实际装的哪个包，只有真机连接或主人告知才能确定。这是本工单第 6 条基线检查的**未闭合项**。

## 3. 其它分支是否改过同一滑动组件

`git log --all -- app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt`：

| 分支 | 该组件最新提交 | 判断 |
|---|---|---|
| `main` | `d9ee13c` V2 | 已合并，无独立改动 |
| `fix/home-meal-card-swipe-delete` | `822f398` V3 | 本轮基线 |
| `feature/global-ui-consistency` | `18e02ec`（v1.1.1 前景白底修复，很旧） | 无本轮相关改动 |
| `feature/ui-unify-swipe` | `18e02ec`（同上） | 无本轮相关改动 |
| `feature/training-exercise-lifecycle-v2` | `fcf53c7`（swipe settle 修复，较早） | 无本轮相关改动 |

**结论**：没有其它活跃分支在本轮期间修改该组件，不存在合并冲突风险；但它是公共组件，必须保持默认行为（`softStyle=false`、非受控）不变。

## 4. Compose 版本与 AnchoredDraggable 可用性

| 项 | 实测值 |
|---|---|
| Compose BOM | `2024.12.01`（`gradle/libs.versions.toml:14`） |
| 对应 Foundation | 1.7.x（缓存有 `1.7.6` / `1.7.7` 元数据） |
| AnchoredDraggable 状态 | Foundation 1.7.0 起**已稳定**，无需 `@OptIn(ExperimentalFoundationApi)` |
| 依赖现状 | `app/build.gradle.kts` 未显式声明 foundation 库；`ui` / `material3` 经 BOM 传递依赖已包含 Foundation 1.7.x，编译期可直接 import |
| Gradle / JDK | Gradle 8.11.1 / AGP 8.9.1 / Kotlin 2.0.21 / JDK 17 |

**结论**：技术选型可行，**不需要新增任何第三方依赖**。具体 API 签名将在阶段 B 技术方案中给出，实现时以编译验证为准。

## 5. 现行代码状态（V3 真实实现，阶段 B 的输入）

| 检查项 | 实测结果 |
|---|---|
| 拖动引擎 | 手写 `pointerInput + awaitEachGesture`，逐帧 `dx` 累加 + 方向锁定；**非 AnchoredDraggable** |
| 展开状态源 | `isRevealed ?: internalRevealed`（受控/非受控双轨）+ `dragRevealed` 已移除；V3 仅剩组件内部 `offsetPx` 临时位移 |
| 唯一展开 | 父级 `HomeScreen.expandedFoodLogId: Long?`，四餐共用；`LaunchedEffect(state.date)` 切日期清空 |
| 列表身份 | `HomeCards.kt:715` `shownFoods.forEachIndexed { index, log -> }` — **用下标判断分隔线，无 `key(log.id)`** |
| 滚动结构 | 首页整页 `Column + verticalScroll`（`HomeScreen.kt:210`）；餐卡内 `expandedFoods` 时再套 `heightIn(max=300dp) + verticalScroll`（`HomeCards.kt:706-713`）；**嵌套滚动** |
| 删除区 | V3 两层：底层固定删除区 + 上层内容 `offset` 平移 + 展开时透明点击层（`SwipeToRevealDelete.kt:125-232`） |
| 视觉 Token | `DeleteActionBg #FCEBE8` / `DeleteActionIcon #C96D65` / `DeleteActionText #B95F59`（`Color.kt:112-118`）；`Dimens.ItemCorner=10dp`、`CardCorner=16dp` |
| 动作宽度 | soft 模式 76dp，非 soft 112dp（保持旧行为） |
| 删除链路 | `HomeCards` 二次确认弹窗 → `HomeViewModel.deleteLog(id)` → `QingJiRepository.deleteFoodLog`(返回 Boolean) → `DAO.deleteByIdCount` → Room Flow 自动刷新；失败 Toast「删除失败，记录已保留」 |
| 公共组件调用方 | `HomeCards.kt`（首页受控）、`CustomFoodLibraryScreen.kt:337`（非受控、默认参数）、`FoodDayDetailScreen.kt` 复用 `MealCard` |
| 测试 | `SwipeToRevealDeleteUiTest`（6 例）、`HomeMealCardUiTest`；基线 1358 tests / 0 failures（交接记录，本轮未重跑） |

## 6. 基线审计发现的问题清单（交阶段 B 处理）

| # | 问题 | 证据 | 严重度 |
|---|---|---|---|
| A1 | 拖动引擎为手写 pointerInput，逐帧分配 + 与父级滚动抢手势 | `SwipeToRevealDelete.kt:174-214` | 高 |
| A2 | 列表用 `forEachIndexed`，无稳定 `key(log.id)` | `HomeCards.kt:715` | 高 |
| A3 | 首页整页 verticalScroll + 餐卡内嵌套 verticalScroll | `HomeScreen.kt:210`、`HomeCards.kt:710-712` | 高 |
| A4 | 内部仍有 `internalRevealed` + `offsetPx` 两套状态，受控时父级 ID 与子项临时态并存 | `SwipeToRevealDelete.kt:98-101` | 中高 |
| A5 | 无真机、无录屏文件，无法复现"视频现象"与采集帧时间 | `adb devices` 空；工作区/桌面未找到视频文件 | 高（验收缺口） |
| A6 | v1.4.7 三个包并存，存在误装旧包风险 | `安装包/` 目录哈希实测 | 中 |
| A7 | lint 与 UI Instrumentation Test 均未跑 | 交接记录 + 项目无对应用例 | 低 |

## 7. 本轮实际修改基线

**基线 Commit**：`822f398`（V3，工作区干净）。
**建议分支**：`feature/food-log-swipe-engine-v4`，从 `822f398` 切出（保留 V3 成果，不丢弃未推提交）。
**推送状态**：本轮所有提交默认**只本地**，不推送、不合并 main、不建 Release，等主人明确授权。

## 8. 交接包合并补记（2026-12-07 17:49）

主人要求把 `交接包/` 全部 15 项合并为一份。已执行：保留 `QJ-全量交接-2026-12-07-最终版/`，其余 14 项整体移入其 `历史归档/`；264 文件 SHA-256 多重集校验零丢失；备份在 `C:/Users/22109/AppData/Local/Temp/qingji-archive-backup-2026-12-07/`。旧版全量交接（`5f1f31a`，常驻按钮时期）已降级为历史参考，**本审计以最终版 + 真实代码为准**。

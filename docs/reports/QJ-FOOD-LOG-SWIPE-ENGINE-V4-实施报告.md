# QJ-FOOD-LOG-SWIPE-ENGINE-V4 · 实施报告

日期：2026-12-07 ｜ 分支：`feature/food-log-swipe-engine-v4` ｜ 基线：`822f398`（V3）

## 结果速览

| 项 | 结果 |
|---|---|
| 引擎 | AnchoredDraggable（Compose Foundation 1.7.x，无新增依赖） |
| 锚点 | Settled(0) / Revealed(-76dp)，两态，无半开 |
| 全量单测 | **1363 tests / 0 failures / 0 errors / 0 skipped** |
| Release 构建 | BUILD SUCCESSFUL |
| 签名 | CN=QingJi（证书 SHA-256 `07a2adf2…d5457136`） |
| 版本 | versionCode 147 / versionName 1.4.7 / targetSdk 35 |
| 正式包 | `轻记-v1.4.7-147-滑动引擎V4重构-正式版.apk`，SHA-256 `3f306b94a09cb308ad8dc317e2ba60f4d8721174b7e8092f688cb2f1958a0f4f` |
| 真机验收 | **未执行**（`adb devices` 为空；本轮亦未收到录屏文件）——不伪报 |
| 推送 / Release | **未做**（等主人明确授权） |

## 修改文件

| 文件 | 改动 |
|---|---|
| `ui/components/SwipeToRevealDelete.kt` | 手写 `pointerInput + FloatState + Animatable` → `AnchoredDraggableState`；位移在 `graphicsLayer` 绘制阶段读；两锚点 + 速度/位移阈值；删除区底层固定 + 上层内容平移 + 展开时透明点击层 |
| `ui/screen/HomeCards.kt` | `shownFoods.forEachIndexed` → `forEach + key(log.id)`；分隔线按首条 id 判断；注释更新为 V4 |
| `ui/components/SwipeToRevealDeleteUiTest.kt` | 新增 5 个 V4 专项用例（默认态、过半展开/收回、唯一展开切换、非受控兼容、父级清 ID 关闭）；原 V2 用例补 `waitForIdle` |
| `ui/HomeMealCardUiTest.kt` | V2 性能断言升级为 V4 等价断言（校验 AnchoredDraggable + graphicsLayer，禁止手写 pointerInput/Channel），未删除测试、未降低断言强度 |
| `domain/AppChangeLog.kt` | 追加 1.4.7 的 V4 条目；改后已重打 release |
| `docs/audit/QJ-FOOD-LOG-SWIPE-ENGINE-V4-基线审计.md` | 阶段 A 交付 |
| `docs/audit/QJ-FOOD-LOG-SWIPE-ENGINE-V4-技术方案.md` | 阶段 B 交付 |

## 原有手势实现的问题（已解决）

1. **手写逐帧位移**：`pointerInput + awaitEachGesture` + `dx` 累加 + `FloatState` + `Animatable` 双写，每帧有 lambda 分配与方向判定。
2. **状态双轨**：父级 `expandedFoodLogId` + 子项 `internalRevealed` + `offsetPx` 三处状态；V3 虽去掉 `dragRevealed`，但受控/非受控双轨仍在。
3. **列表身份不稳**：`forEachIndexed` 以下标为身份，删除后错位。
4. **跟手与吸附分裂**：拖动走 FloatState，松手走独立 Animatable，可能出现先反向再展开。

## 新手势引擎架构

```
Box(clip=Dimens.ItemCorner)
├── DeleteActionBackground  matchParentSize，固定；76dp 图标上文字下；revealed 才可点
├── FoodContentCard         graphicsLayer { translationX = state.requireOffset() }
│                           .anchoredDraggable(state, Orientation.Horizontal)
│                           └── content()  测量宽度不变，食物信息不压缩
└── 透明点击层               revealed 时存在，width=actionWidth，接右侧点击
```

- 引擎：`AnchoredDraggableState<FoodSwipeState>`，锚点 `Settled=0f` / `Revealed=-76dp.toPx()`。
- 阈值：`positionalThreshold = distance * 0.5f`（过半展开）、`velocityThreshold = 400f px/s`（快速甩动）。
- 吸附：框架统一 `settle`，不再叠加第二套动画。
- 横纵仲裁：交给 Foundation 的 `Orientation.Horizontal`（竖滑交还父级 `verticalScroll`，横滑进入拖动）。首页整页滚动与餐卡内嵌套滚动结构**未改**。

## 状态管理

- 父级 `HomeScreen.expandedFoodLogId: Long?` 是唯一业务状态，四餐共用。
- 子项只保留锚点 `currentValue` 作为临时位移态，无独立长期展开布尔态。
- 受控：`isRevealed` 变化时 `animateTo` 目标锚点；`currentValue` 落点与父级不一致时上报一次。
- 非受控（自定义食物库）：默认参数 `softStyle=false`、`isRevealed=null`，锚点 state 自管，行为与旧版一致。
- 首帧跳过上报：修复初始 `isRevealed=true` 被误清零的问题。
- 清理：切日期清 ID；删除成功清 ID；列表用 `key(log.id)`，数据消失即组合销毁，不留幽灵态。
- 页面退出：HomeScreen 是可组合函数，ID 随组合销毁自然清理。

**未实现**：工单 D7"点空白处关闭"。首页根层加点击会吞掉子交互，风险大于收益；V2/V3 亦无此功能且用户未反馈。列为遗留项。

## 性能优化措施

- 位移在 `graphicsLayer` 的绘制 lambda 读 `state.requireOffset()` —— 不触发重组、不重测。
- `state.updateAnchors(anchors)` 同步调用（非 LaunchedEffect），避免首帧读到 NaN。
- 锚点 `remember(maxSwipePx)` 只在尺寸变化时重建；state 只 remember 一次。
- `key(log.id)` 隔离条目重组。
- 拖动阶段无数据库访问、无整页计算、无同步日志。

## 删除链路（未改）

`HomeCards` 确认弹窗 → `HomeViewModel.deleteLog` → `QingJiRepository.deleteFoodLog` → `DAO.deleteByIdCount` → Room Flow 刷新 + Widget。只删指定记录，不碰食物库/自定义食物/其它餐次；失败保留并 Toast；二次确认弹窗点击后清 `pendingDeleteLog` 防重复。

## 测试

| 层 | 结果 |
|---|---|
| `SwipeToRevealDeleteUiTest` | 11 例全过（含 5 个 V4 专项） |
| `HomeMealCardUiTest` | 全过（V4 断言已升级） |
| 全量 `testDebugUnitTest` | 1363 / 0 / 0 / 0 |
| UI Instrumentation Test | 项目无对应用例，未运行 |
| lint | `lintVitalRelease` 随 assembleRelease 执行通过；完整 lint 未跑 |

## 真机验收（未执行）

`adb devices` 为空；本轮也未收到工单提到的录屏文件。以下工单项只能由主人真机验证，**本报告不宣称通过**：

- 连续快速滑动 10 次、跨餐次切换、横滑中纵向滚动、展开后立即删除。
- 帧时间、重组次数、主线程耗时（需 Android Studio Profiler / Layout Inspector）。
- 不同屏幕宽度下的布局与圆角衔接。

## 遗留问题

1. 点空白处关闭未实现（见上）。
2. 真机流畅度与帧时间未验证。
3. 首页整页 `verticalScroll` + 餐卡内嵌套滚动的架构性卡顿根因未动（工单明确本轮不重写首页）。
4. 当前分支领先 `origin/main`（基线 V3 + 本轮 V4），未推送、未合并、未建 Release。

## 提交

本轮所有代码提交到 `feature/food-log-swipe-engine-v4`（本地），最终 Commit `5e2f31e`（`feat(home): 餐食滑动删除引擎 V4 重构（AnchoredDraggable）`），8 files changed / 626 insertions / 109 deletions；工作区干净。**未推送、未合并 main、未建 Release**。

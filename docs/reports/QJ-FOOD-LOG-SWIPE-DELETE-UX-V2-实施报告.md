# QJ-FOOD-LOG-SWIPE-DELETE-UX-V2 实施报告

- 日期：2026-12-07
- 分支：`fix/home-meal-card-swipe-delete`（工单建议分支 `feature/food-log-swipe-delete-ux-v2` 未新建，就地实施；本地 ahead 5，未推送）
- 最终 Commit：`d9ee13c`
- 审计先行：`docs/audit/QJ-FOOD-LOG-SWIPE-DELETE-UX-V2-只读审计.md`
- 范围：仅首页当日记录餐食条目删除。训练动作、自定义动作、MET 未动。

## 一、视频现象 → 代码位置 → 根因

| 视频现象 | 代码位置 | 根因 |
|---|---|---|
| 红色删除区突兀 | `SwipeToRevealDelete.kt` 原 `Color(0xFFD64545)` + 白色实心垃圾桶 + 14sp 白字，112dp 宽 | 硬编码高饱和红，未用主题 Token；与纸感卡片割裂 |
| 多条同时展开 | 组件内 `var revealed by remember{}` 每条独立 | 首页父级无统一展开状态，四餐各自为政 |
| 偶发卡顿 | `HomeScreen:194` 整页 `verticalScroll` + 每餐 `Column` + 展开时再套 `verticalScroll`；手势每帧 Channel→协程→Animatable→重组；删除后整页 `state.logs` 重算 | 三层滚动嵌套 + 每帧跨协程 + 全量刷新 |

## 二、实施内容

### 阶段 B 视觉重设计
- 新增主题 Token（`Color.kt`）：`DeleteActionBg=#FCEBE8`、`DeleteActionIcon=#C96D65`、`DeleteActionText=#B95F59`，遵循工单建议值、集中在主题文件。
- 组件新增 `softStyle` 开关：**首页传 true** → 浅暖红背景 + `Icons.Outlined.Delete` 线性图标（19dp）+ 12sp 常规字重文字 + 88dp 宽 + 右侧圆角跟随卡片；默认 false 保持旧样式，不影响自定义食物库等其他调用方。
- 拖动时删除按钮透明度随位移平滑变化（`graphicsLayer`，仅绘制层，不重组），无弹跳、无阴影、无渐变。

### 阶段 C 统一展开状态（工单重点）
- `HomeScreen` 父级持有 `expandedFoodLogId: Long?`，四餐共用。
- `MealCard` 新增 `expandedFoodLogId / onExpandedFoodLogIdChange / dateKey` 参数，下传给每条食物行的 `SwipeToRevealDelete`。
- 组件新增受控参数 `isRevealed / onRevealChanged`：滑开某条 → 父级 id 换成它 → 旧项 `isRevealed` 变 false 自动收起；右滑收回 → 回调清空 id。
- 日期切换（`LaunchedEffect(state.date)`）与删除确认后均清空展开 id。
- 未再用每个 Item 内部 `remember revealed` 作为唯一来源（`softStyle/isRevealed` 默认参数保证旧调用方行为不变）。

### 阶段 D 性能
- **位移状态局部化**：`offsetPx = mutableFloatStateOf(0f)`，手势里直接赋值；删除 `Channel<SwipeEvent>` 跨协程传递。`.offset{}` 在布局阶段读取，只触发重排不触发整页重组。
- **修复读旧值 bug**：`pointerInput` lambda 只注册一次，用 `rememberUpdatedState(revealed / onRevealChanged)` 让手势读到最新状态（否则右滑收不回）。
- **动画收敛**：吸附用独立 `Animatable`，`spring(damping 0.8, StiffnessMedium)`，平稳无夸张回弹；只有被操作项动画。
- **方向锁定保留**：首次超 `touchSlop` 判方向后锁死，横滑消费、竖滑交还父级，纵向滚动正常。
- 未替换为 `SwipeToDismissBox`/`AnchoredDraggable`：现有自管手势在方向锁定下已满足需求，全量重写风险高，符合工单 D1「先查原因再决定」。

### 阶段 E 数据一致性
- 链路保留：`点击删除 → 二次确认 → HomeViewModel.deleteLog → QingJiRepository.deleteFoodLog → DAO.deleteByIdCount → Room Flow 自动刷新 UI + Widget`。
- `deleteFoodLog` 改为返回 `Boolean`（DAO 已有 `deleteByIdCount`），VM 用 `try/catch` 包住，失败发一次性 `deleteFailed` 事件，首页 Toast「删除失败，记录已保留」。
- 防重复点击：确认弹窗点击后立即置空 `pendingDeleteLog`，弹窗消失；删除以 id 幂等（0 行不报错）。
- 无假成功：UI 依赖 Room Flow，只有真删到记录才会移除条目；失败时记录本来就在。
- 未改表结构、未改营养公式、未改 ViewModel/Repository/DAO 架构、未新增动画依赖。

## 三、修改文件清单

| 文件 | 改动 |
|---|---|
| `ui/components/SwipeToRevealDelete.kt` | 受控状态、softStyle、FloatState 位移、rememberUpdatedState、动画收敛 |
| `ui/theme/Color.kt` | 3 个删除语义色 Token |
| `ui/screen/HomeCards.kt` | MealCard 接收并下传全局展开 id；删除后清 id |
| `ui/screen/HomeScreen.kt` | 父级持有 expandedFoodLogId；日期切换清空；失败 Toast |
| `ui/viewmodel/HomeViewModel.kt` | deleteLog 捕获失败并发事件 |
| `data/repository/QingJiRepository.kt` | deleteFoodLog 返回 Boolean |
| `domain/AppChangeLog.kt` | 1.4.7 首条更新说明 |
| `test/.../HomeMealCardUiTest.kt` | 新增 3 个 V2 静态断言 |
| `test/.../SwipeToRevealDeleteUiTest.kt` | 新增 2 个受控唯一展开交互测试 |
| `docs/audit/...只读审计.md` | 阶段 A 审计报告 |

## 四、测试

| 项 | 结果 |
|---|---|
| 专项 `SwipeToRevealDeleteUiTest` + `HomeMealCardUiTest` | 通过（含 4 个 V2 新增用例） |
| 全量 `testDebugUnitTest` | **1357 tests / 0 failures / 0 errors / 0 skipped**（原 1350，新增 7） |
| `assembleRelease` | BUILD SUCCESSFUL |
| 签名 | CN=QingJi, OU=QingJi, O=QingJi, L=Shanghai, ST=Shanghai, C=CN |
| 版本 | versionCode 147 / versionName 1.4.7 |
| 正式包 | `轻记-v1.4.7-147-删除交互UX优化-正式版.apk`，SHA-256 `a7e4a0f46d2f259c20fab3960f476ee0656daeb19866fa383b27a5a671eb3c79` |

## 五、真机验收（未执行，如实标注）

本机 `adb devices` 为空，**无法连接真实 Android 设备**，工单第八节的 10 个真机场景（连续滑动、跨餐次切换、快速滑动、删除后营养校验等）**均未执行**。单元测试通过 ≠ 真机交互验收通过。

需用户在真机装包后验证：
1. 早餐多条连续左滑，是否始终只有一条展开。
2. 早餐展开后滑开午餐条目，早餐项是否自动收起。
3. 快速连续左滑/右滑是否卡顿、闪烁、跳动。
4. 左滑后立即纵向滚动是否正常。
5. 删除成功后营养合计与当日总计是否即时正确、连续删除下一条。
6. 切换日期、返回重进后状态是否清空。

## 六、剩余问题 / 未做项

- 真机帧时间、主线程耗时、Compose 重组计数未采集（无设备 + 无 Profiler）。
- `SwipeToDismissBox` / `AnchoredDraggable` 替换方案未采用（理由见阶段 D）。
- 首页整页 `verticalScroll`（非 LazyColumn）的架构性卡顿未根治——本轮在手势层与状态层优化，未重写首页布局（工单边界第 5 条）。
- 未推送 GitHub、未创建 Release（沿用历史约定：需用户明确授权）。

## 七、最终验收清单对照

- 视觉：浅暖红/线性图标/小字/88dp/圆角/点击区 ≥ 44dp — 代码层达成，待真机确认。
- 交互：唯一展开（跨餐次）、左滑跟手、右滑收回、纵向滚动正常、删除后清空 — 代码层 + 单元测试达成，待真机确认。
- 性能：FloatState 局部化、无 Channel、局部动画 — 代码层达成；掉帧/主线程待真机确认。
- 数据：删除成功、失败保留、防重复、餐次/每日营养由 Room Flow 自动刷新、历史数据安全 — 代码层达成。
- 交付：审计报告 ✅、实施报告 ✅、单测 ✅、Release ✅、真机 ⏳（未执行）、Commit `d9ee13c` ✅。

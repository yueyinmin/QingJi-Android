# QJ-FOOD-LOG-SWIPE-DELETE-UX-V2 只读代码审计

- 审计日期：2026-12-07
- 审计基线：本地 HEAD `5f1f31a`（分支 `fix/home-meal-card-swipe-delete`，比 `origin/main` ahead 4）
- 审计方式：只读。未修改任何源码、未提交。
- 范围：仅首页「当日记录」餐食条目删除。训练动作、自定义动作、MET 不在范围内。

## 结论先行

1. 视频中「 deletions 视觉突兀」「多条同时展开」「滑动偶发卡顿」三个现象，**代码层面全部能找到对应根因**，不是视频与代码不符。
2. **多项同时展开根因**：每个 `SwipeToRevealDelete` 各自持有私有 `revealed` 状态，四餐之间、条目之间零协调。首页没有任何统一展开状态。
3. **视觉突兀根因**：当前删除区仍是高饱和红 `0xFFD64545` + 白色大垃圾桶 + 白色「删除」文字；项目主题里已有更低饱和的 `DangerRed=0xFFE5544B`，但组件没用，而是硬编码了一个更刺眼的值。
4. **卡顿根因**：首页根本没有 `LazyColumn`，是**整页 `verticalScroll` + 四餐 `Column` + 每餐内部再一层 `verticalScroll`（展开全部时）** 的三层滚动嵌套；手势位移每次发送 `Channel` 事件跨协程写 `Animatable`，一帧一次 `snapTo` 触发重组；且删除一项会使 `observeFoodLogs` Flow 发新列表 → 整个首页 `state.logs` 重算 → 四餐全部 `filter` 重建。
5. **删除失败不可恢复**：`deleteLog` 是 fire-and-forget（`viewModelScope.launch { repo.deleteFoodLog(id) }`），无结果回传；DAO 有 `deleteByIdCount` 可返回删除行数，但 Repository 和 ViewModel 都没往上传，UI 层无法知道失败。
6. **方向澄清**：工单文字写「右滑删除」，但你 2026-12-07 明确要求的是 **左滑露出删除、右滑收回**。当前代码是左滑（内容 `offsetX` 取负值左移，右侧露删除）。**审计与后续实施一律以你的明确要求（左滑）为准**，工单里的「右滑」按「滑动删除动作」理解。

## 工单 12 问逐条回答

### 1. 首页当日记录实际使用哪个页面和组件

- 页面：`app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt`
- 餐次卡：`app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt` 的 `MealCard`（`:504`）
- 调用：`HomeScreen.kt:372` `MealCard(...)`，`MealRules.ALL.forEachIndexed` 固定渲染早/午/晚/加餐四餐。
- 饮食详情页 `FoodDayDetailScreen.kt:167` 和 `MealDetailScreen.kt:247` 复用同类删除入口，但**不是本次范围**。

### 2. 食物条目右滑（实为左滑）删除的实际实现方式

- 组件：`app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt`（V3 方向锁定版）。
- 结构：底层红色 Box（`matchParentSize`）+ 前景内容 Box（`CardWhite` 背景 + `offset`）+ 露出时最上层删除按钮 Box。
- 手势：`pointerInput` + `awaitEachGesture` 自管手势；累计位移超 `touchSlop` 时**只判一次方向并锁死**；横滑 `change.consume()` 阻止父级抢手势，竖滑不消费交还父级。
- 位移传递：`Channel<SwipeEvent>(CONFLATED)` → 单一 `LaunchedEffect` 消费者 → `Animatable.snapTo/animateTo`。
- 删除触发：露出后点最上层删除 Box → `HomeCards.kt:717` `onDelete = { pendingDeleteLog = log }` → 二次确认弹窗（`:800`）→ `onDelete(target.id)` → `HomeScreen:373` `vm::deleteLog`。

### 3. 每个餐次是否使用独立列表

**是，但不是 LazyColumn，是普通 Column。**
- `HomeScreen.kt:190-194`：整页一个 `Column + verticalScroll(scrollState)`。
- `HomeCards.kt:696-703`：每餐食物列表一个 `Column`，「展开全部」时该 Column 再套一层 `verticalScroll`。
- 四餐 = 四个独立 `MealCard` = 四个互不相干的食物 Column；食物行是 `forEachIndexed` 直接铺在 Column 里，**没有 `key`**。

### 4. 当前删除展开状态存储在哪里

**没有统一状态，完全分散在组件内部。**
- 每个 `SwipeToRevealDelete` 用一个 `var revealed by remember { mutableStateOf(false) }`（组件 `:84`）保存自己是否展开。
- `HomeCards.kt` 里的 `pendingDeleteLog`（`:520`）只是「待确认删除的记录」，用于弹确认框，不是展开状态。
- 首页 `HomeScreen.kt` 只有 `mealExpanded`（餐次卡整体折叠，`mutableStateMapOf<String, Boolean>`，`:98`），与删除展开无关。

### 5. 为什么不同餐食条目能够同时展开

直接原因：每条食物各自一个 `SwipeToRevealDelete`，各自的 `revealed` 是独立 `remember`。A 展开不会通知 B 收起。四餐又是四个独立 `MealCard`，更没有跨餐协调通道。
→ 视频里「早餐多条同时展开、早餐+午餐同时展开」与代码完全一致。

### 6. 当前手势阈值、展开宽度、动画参数

| 参数 | 值 | 位置 |
|---|---|---|
| 最大展开宽度 `maxSwipePx` | `112.dp` | `SwipeToRevealDelete.kt:80` |
| 展开阈值 `revealThreshold` | `maxSwipePx * 0.45f` ≈ 50.4dp | `:81` |
| 方向判定阈值 `touchSlop` | 系统 `viewConfiguration.touchSlop` | `:140` |
| 拖动位移 | 直接累加 `dx`，无衰减 | `:169` |
| 吸附动画 | `spring(dampingRatio=0.75, stiffness=StiffnessMediumLow)` | `:91-94` |
| 删除按钮宽度 | `112.dp`，与展开宽度一致 | `:194` |
| 事件通道 | `Channel.CONFLATED` | `:83` |

### 7. 删除操作是否运行在主线程

**否，在 `viewModelScope` 的后台协程。**
- `HomeViewModel.kt:151` `fun deleteLog(id: Long) { viewModelScope.launch { repo.deleteFoodLog(id) } }`
- `viewModelScope` 默认 `Dispatchers.Main.immediate`，但 `repo.deleteFoodLog` → `db.foodLogDao().deleteByIdCount(id)` 是 Room 的 `suspend` 函数，Room 会把 DB 操作切到事务/磁盘执行器，**不阻塞主线程**。
- `refreshHook(...WIDGET)` 同样是 widget 刷新，非重活。
- 结论：卡顿**不是删除本身阻塞主线程**，而是手势状态更新 + 重组链路（见第 11 问）。

### 8. 删除后如何更新餐次合计和每日营养数据

**依赖 Room Flow 自动刷新，没有第二套机制。**
- `HomeViewModel.kt:48-70`：`uiState = _date.flatMapLatest { d -> combine(repo.observeProfile(), repo.observeDailySummary(d), repo.observeFoodLogs(d), repo.observeWaterMl(d), healthRepo.observeDailyExerciseCalories(d), ...) }`
- `QingJiRepository.kt:283` `observeDailySummary(date) = db.foodLogDao().observeDailySummary(date)`
- `Daos.kt:154` `observeMealSummary(date)` + `observeByDate(date)`：DAO 层是 Flow，Room 在 `food_log` 表变更后自动重发。
- `Repository.deleteFoodLog`（`:1097`）额外调 `refreshHook(WIDGET)` 刷新桌面小组件。
- 餐次小计：`HomeCards.kt:552` `items.sumOf { it.kcal }` 从传入的 items 现算；每日营养：`HomeUiState.totalKcal` 等来自 `observeDailySummary`。
- 结论：删除成功 → Room Flow 自动推新 `logs` + 新 `summary` → 首页重算。链路正确，但触发的是**整页数据重算**（见第 10/11 问）。

### 9. LazyColumn 是否具有稳定 key

**首页没有 LazyColumn，不适用。** 首页是整页 `Column + verticalScroll`（`HomeScreen.kt:190-194`），食物行是 `shownFoods.forEachIndexed`（`HomeCards.kt:705`）铺开，**没有 `key()`**。`HomeScreen.kt:368` 有一处 `key(expandKey)`，但那是餐次日期 key，不是食物条目 key。
- 对比：自定义食物库 `CustomFoodLibraryScreen.kt:207/263` 用的是 `LazyColumn`，所以同一个滑动组件在那里流畅 —— 这与「首页卡顿、食物库不卡」的用户体感吻合。

### 10. 是否存在整页重组或全量列表刷新

**存在，两处：**
1. **手势每帧重组**：`SwipeToRevealDelete` 的 `offsetX` 是组件级 `Animatable`，每帧 `snapTo` 都写状态；而 `revealed` 变化会触发整个组件重组（含最上层删除按钮 Box 的创建/销毁）。多条同时展开时，多个组件各自重组。
2. **删除后整页刷新**：`deleteFoodLog` 改表 → `observeFoodLogs(d)` 与 `observeDailySummary(d)` 两股 Flow 同时发新值 → `HomeUiState` 整体换新 → `HomeScreen` 整个重组 → 四餐 `state.logs.filter { it.mealType == type }` 全部重算 → 四个 `MealCard` 全部重组。
- 另：`HomeScreen` 在 Root 层 collect 了 **7+ 股 StateFlow**（profile/summary/logs/water/exercise/training/plan…，`HomeScreen.kt:77-87`），其中任何一股变化都会让整个首页重组，删除导致的 logs 变化只是其中之一。

### 11. 卡顿最可能发生在哪个具体环节

按可能性排序：
1. **整页 verticalScroll + 三层滚动嵌套**（`HomeScreen:194` → `HomeCards:696` → `HomeCards:701`）：横滑时手势要与父级 `verticalScroll` 竞争，方向锁定虽已避免误判，但每帧 `change.consume()` + Channel 跨协程写状态仍有开销。
2. **手势位移跨协程传递**：`awaitPointerEvent` 里 `events.trySend(Drag)` → `LaunchedEffect` 消费者 `snapTo` → 重组 → 下一帧。相比官方 `AnchoredDraggable` 直接在同一手势作用域更新状态，多了一跳协程调度。
3. **删除后整页重算**（第 10 问第 2 点）：一次删除让 4 餐全部 filter + 重建，餐次多时明显。
4. **多条同时展开放大上述开销**：N 条同时 revealed = N 个删除按钮 Box + N 套 Animatable 在跑。
5. **非 LazyColumn 的整页组合**：所有餐次、所有条目一次性组合，无懒加载，条目多时首次组合与重组成本线性上升。

### 12. 当前删除失败时是否可以恢复原记录

**不能，代码层面没有失败反馈机制。**
- `deleteByIdCount(id)`（`Daos.kt:174`）返回实际删除行数，0 表示记录不存在；Repository `deleteFoodLog`（`:1097-1102`）读取了该值，但**只在 `deleted > 0` 时刷 widget，失败时静默返回**。
- `HomeViewModel.deleteLog` 不接收结果，UI 无 Snackbar/Toast 错误提示。
- UI 是「先删数据库、等 Flow 推新列表再移除条目」，所以**不会出现「UI 已删但数据库没删」的假成功**；但也**没有「删除失败恢复」的状态**，因为失败时列表本来就没变（记录仍在），只是用户不知道失败了。
- 结论：数据一致性方向是安全的（不会假成功），但失败可感知性缺失。

## 视频现象与代码差异说明

- **方向用词差异**：工单写「右滑」，代码与用户明确要求是「左滑」（内容左移、右侧露删除）。以用户要求为准。
- **颜色差异**：工单描述「高饱和红色矩形」，代码是 `0xFFD64545`（比主题 `DangerRed 0xFFE5544B` 更饱和），且删除按钮自带同色背景（2026-12-07 刚加，为修复真机看不到红色区）。两者一致。
- **多项同时展开**：代码完全支持且无阻止机制，与视频一致。
- **卡顿**：代码层面存在明确的重组放大链路（第 10/11 问），与用户体感一致。真机帧时间未采集（本机 `adb devices` 为空，**无法真机验证，不得伪报**）。

## 实施建议（供阶段 B~E 采用）

| 项 | 建议 |
|---|---|
| 展开状态 | 在 `HomeScreen` 父级提升 `expandedFoodLogId: Long?`，经 `MealCard` 下传给每条 `SwipeToRevealDelete`；右滑设 ID，其他自动关；日期切换/删除后清空。禁用组件内 `remember revealed` 作为唯一来源。 |
| 视觉 | 用主题 Token 派生低饱和暖红（如 `DangerRed.copy(alpha=...)` 或新增语义 Token），图标线性化、文字缩小、宽度收至 ~88dp、圆角跟随卡片；保留足够点击区。 |
| 性能 | 优先在现有 `pointerInput` 上优化（去掉 Channel 跨协程，改手势作用域内直接更新 `Animatable`）；食物行加 `key(log.id)`；把位移状态局部化到条目；删除后避免整页重组（拆分 `HomeUiState` collect 范围）。 |
| 数据 | 复用 Room Flow；让 `deleteFoodLog` 返回 `Result`/Boolean，VM 向上传递，失败给轻量提示；保留确认弹窗与防重复点击。 |
| 边界 | `SwipeToRevealDelete` 还被 `CustomFoodLibraryScreen` 使用；改公共组件必须评估影响，或为首页做受控封装（新增参数而非改全局行为）。 |

## 审计确认

以上 12 问均有真实文件路径与行号支撑。根因已确认，可进入阶段 B。

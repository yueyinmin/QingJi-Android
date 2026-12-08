# QJ-FOOD-LOG-SWIPE-DELETE-UX-V3 只读代码审计

- 审计日期：2026-12-07
- **基线 Commit**：`5bdf779762d5916e204cf6a5ad38db49fc537e3a`（分支 `fix/home-meal-card-swipe-delete`，与 `origin/main` 一致）
- 说明：工单要求「不得假设此前工单已合并」——已实测确认 V2（`d9ee13c`/`5bdf779`）确在本基线内，非假设。
- 视频：工单依据 `1000045690.mp4`。工作区未找到该文件名的视频（微信视频目录仅有哈希名 mp4），故以工单文字描述的现象 + 实际代码为准；**未观看原始视频**，相关结论如实标注。
- 审计方式：只读，未改任何源码、未提交。

## 结论先行

1. V2 已完成「唯一展开、柔和视觉、FloatState 位移、失败反馈」。**V3 剩下的真问题是布局结构**，不是颜色或状态。
2. **内容"拥挤/裁切"根因**：前景内容 Box 用 `.offset` 平移（不改测量宽度），但删除按钮 Box 是**兄弟节点、绝对定位在最上层**（`CenterEnd + width(88dp)`）。平移后前景右侧 88dp 被最上层的删除 Box 覆盖；食物行的热量文字和尾部 14dp 间距正好落在这 88dp 区域内 → 滑动时热量数字被盖住/贴边，看起来像"拥挤、被裁切"。底层删除区其实是**冗余**的（被前景盖住，真正可见的是最上层按钮 Box）。
3. **圆角不协调根因**：组件 `cornerRadius=8.dp`（写死在调用处），但项目统一卡片圆角是 `Dimens.CardCorner=16.dp` / `ItemCorner=10.dp`，SectionCard 是 20dp。8dp 与卡片体系不一致。
4. **卡顿**：V2 已消除 Channel 跨协程，当前每帧只写 FloatState；剩余卡顿更可能来自「整页 verticalScroll 三层嵌套」+「删除后 Room Flow 触发整页 7 股 StateFlow 重组」+「`revealed || dragRevealed` 变化导致删除 Box 创建/销毁」。非单一组件问题。
5. **视频未证明多项同时展开**：审计承认——V2 已实现全局唯一展开（父级 `expandedFoodLogId`），当前代码层面**不可能**同时展开两条。V3 继续验证但不再当 Bug 修。
6. **方向**：工单写「右滑」，你明确要求是「左滑露出、右滑收回」。基线代码是左滑。以你的要求为准。

## 工单 15 问逐条回答

### 1. 首页当日记录由哪些组件构成
- `HomeScreen.kt`：整页容器，`Column + verticalScroll`（`:210`），`MealRules.ALL.forEachIndexed` 渲染四餐（`:365+`）。
- `HomeCards.kt`：`MealCard`（`:502`）每餐一张卡；卡内食物列表 `shownFoods.forEachIndexed`（`:713`）。
- `SwipeToRevealDelete.kt`：每条食物行的滑动删除组件。

### 2. 四餐是否独立列表
是，但都是普通 `Column`，不是 LazyColumn。四餐 = 四个 `MealCard`，每餐内部一个食物 Column；「展开全部」时该 Column 再套 `verticalScroll`（三层滚动嵌套）。

### 3. 删除实际用什么组件
`SwipeToRevealDelete.kt`（V2 方向锁定版）：`pointerInput + awaitEachGesture`，方向锁定，横滑消费、竖滑交还父级；`isRevealed/onRevealChanged` 受控。

### 4. 当前删除区域如何布局
**三层结构（Box 内三个子节点）**：
- 底层：红色/浅暖红 Box，`matchParentSize()` + background + clip。
- 中层：前景内容 Box，`fillMaxWidth + background(CardWhite) + offset{IntOffset(offsetPx,0)}`，内放食物 Row。
- 顶层：`if (revealed || dragRevealed)` 时创建一个 `CenterEnd + width(88.dp) + fillMaxHeight` 的删除按钮 Box（`graphicsLayer alpha` 随位移渐显）。
→ **底层删除区与顶层删除按钮重复**：真正显示的是顶层按钮，底层红色永远被前景盖住（除非前景 offset 超出）。

### 5. 食物内容如何移动
前景 Box 整体 `offset` 平移最多 88dp（左移）。`offset` 是**绘制/布局位置偏移，不改变测量宽度**——食物 Row 仍按整行宽度测量，只是被画到左边 88dp。

### 6. 是否存在裁切或宽度重新测量
- **无宽度重新测量**：offset 不改测量，食物名称字号、营养信息换行不会因滑动改变（这点代码层面 OK）。
- **存在视觉覆盖/裁切**：前景被外层 `.clip(RoundedCornerShape(8.dp))` 裁剪；左移后右侧 88dp 区域被顶层删除按钮 Box 覆盖。食物行尾部有 `Spacer(14.dp)` + 热量文字 `Text("${kcal} 千卡")`（`:764-770`），这段在最右，正好落进被覆盖的 88dp → 视频里"热量拥挤/看不见"由此而来。

### 7. 删除区域与卡片是否同一层级
**是兄弟节点、同在一个 Box 内**，但顶层按钮 Box 绝对定位覆盖前景，不是"底层揭示"结构。工单 4.1 建议的「底层删除区固定 + 上层内容卡片平移露出底层」在当前代码里**没有真正实现**——因为又额外叠了一个顶层按钮 Box。

### 8. 展开状态存储在哪里
`HomeScreen.kt` 父级 `var expandedFoodLogId by remember { mutableStateOf<Long?>(null) }`，下传 `MealCard` → `SwipeToRevealDelete(isRevealed/onRevealChanged)`。V2 已提升，非 Item 内部 remember。

### 9. 是否支持跨餐次唯一展开
支持。四餐共用父级一个 id；右滑 B 时 id 换 B，A 的 `isRevealed` 变 false 自动收起。日期切换、删除后均清空。

### 10. 快速滑动是否大量重组
- 每帧只写 `offsetPx`（FloatState），`.offset{}` 在布局阶段读取 → **不触发整页重组**。
- `dragRevealed` 只在跨越阈值时变（同值不重组）→ 顶层按钮 Box 只在阈值点创建/销毁。
- 快速连续滑动本身重组可控；但 `revealed` 变化会触发父级 `expandedFoodLogId` 更新 → `HomeScreen` 重组（含四餐 filter 重算）。

### 11. LazyColumn 稳定 key
首页无 LazyColumn（整页 verticalScroll）。食物行 `forEachIndexed` 无 key。`HomeScreen:386` 有 `key(expandKey)` 但那是餐次日期 key，非条目 key。

### 12. 删除是否阻塞主线程
否。`HomeViewModel.deleteLog` → `viewModelScope.launch { repo.deleteFoodLog }` → Room suspend DAO，后台执行。Repository 改返回 Boolean，失败发事件，UI Toast。

### 13. 删除成功是否全量刷新
是。Room Flow（`observeFoodLogs(d)` + `observeDailySummary(d)`）发新值 → `HomeUiState` 整体换新 → `HomeScreen` 重组 → 四餐 `state.logs.filter` 全部重算。工单允许复用 Room Flow，但"全量列表刷新"确实存在，是卡顿来源之一。

### 14. 卡顿可能路径
1. 整页 `verticalScroll` + 每餐 Column + 展开时再 `verticalScroll` 三层嵌套。
2. 顶层删除 Box 的 `if (revealed || dragRevealed)` 创建/销毁 + `graphicsLayer alpha` 每帧读取。
3. `expandedFoodLogId` 变化触发 HomeScreen 重组 + 四餐 filter。
4. 删除后 Room Flow 全量刷新（7 股 StateFlow collect）。
5. 无 LazyColumn，所有条目一次性组合。

### 15. 删除失败时 UI 如何恢复
Room Flow 未在数据库删除 → 列表本就不移除条目（记录保留）；VM 发 `deleteFailed` 一次性事件，首页 Toast「删除失败，记录已保留」。无"假成功"。

## 视频现象 ↔ 代码对应

| 视频现象 | 代码根因 | 是否 V2 已修 |
|---|---|---|
| 内容左移后拥挤/裁切 | 前景 offset 平移 + 顶层删除 Box 覆盖右侧 88dp，热量文字/尾部间距落在覆盖区 | 否（V2 只改视觉/状态/性能，未改层级） |
| 删除区域像叠加矩形 | 顶层按钮 Box 绝对定位 + 独立背景 + 直角左侧，与卡片不是一体 | 部分（改了颜色，未改层级） |
| 圆角不协调 | 调用处写死 `cornerRadius=8.dp`，与 Dimens.CardCorner=16dp / SectionCard 20dp 不一致 | 否 |
| 多项同时展开 | V2 已全局唯一，代码层面不可能 | 是（已修，非 Bug） |
| 偶发卡顿 | 见第 14 问 | 部分（Channel 已去，整页重组未解决） |

## 实施建议（阶段 B~F）

1. **改层级（核心）**：去掉重复的底层删除区或顶层按钮 Box 二选一。推荐保留「底层删除区 + 前景内容平移」，删除按钮直接画在底层区域内（不再叠顶层 Box），点击命中给底层区域。这样前景平移露出的是同一块区域，热量文字随前景移出可视区但不被"另一个按钮"盖住。
2. **避免热量被盖**：前景内容右侧预留删除宽度（`end padding = actionWidth` 仅在展开态？）——不能改测量宽度。更稳做法：删除按钮区域渐变露出，前景平移时热量文字自然移出卡片左边界（可接受），但**食物名称/图标/营养在剩余可见区内完整**（它们靠左，不会被盖）。
3. **圆角统一**：`cornerRadius` 用 `Dimens.CardCorner`（16dp）或 `ItemCorner`（10dp），不用 8dp 硬编码。
4. **宽度**：soft 模式建议 76dp（工单 72~84dp 区间），图标上、文字下垂直排列。
5. **唯一展开/视觉/数据链路**：V2 已达成，本轮不重复改，只验证。
6. **卡顿**：本轮不重写首页布局（边界第 6 条），只做局部优化（去掉顶层 Box 创建销毁、减少 alpha 每帧读取）。
7. **公共组件影响**：`SwipeToRevealDelete` 还被 `CustomFoodLibraryScreen` 使用；改动必须保持 softStyle=false 默认行为不变。

## 审计确认

15 问均有真实文件路径 / 行号 / 调用链支撑。根因已确认（核心是布局层级，非颜色/状态），可进入阶段 B。

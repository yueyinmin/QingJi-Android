# QJ-FOOD-LOG-SWIPE-ENGINE-V4 · 技术方案（阶段 B）

编写时间：2026-12-07 17:55 ｜ 基线：`822f398`（V3）｜ 依据：真实代码审计 + 基线审计报告

## 一句话方案

用 Compose Foundation 自带的 `AnchoredDraggable` 替换手写 `pointerInput` 位移引擎；只保留 `Settled(0dp)` / `Revealed(-80dp)` 两个锚点；底层固定删除区 + 上层内容卡片 `graphicsLayer` 平移；父级 `expandedFoodLogId` 是唯一业务状态，子项只保留锚点位移这个临时态；列表用 `key(log.id)` 稳定身份；删除链路不动。**不新增第三方依赖、不重写首页滚动架构。**

## 1. 当前手势问题（代码实证）

| 问题 | 证据 | 后果 |
|---|---|---|
| 手写逐帧位移 | `SwipeToRevealDelete.kt:174-214` `awaitEachGesture` + `dx` 累加 + `change.consume()` | 每帧发生 lambda 分配与方向判定；`offsetPx` 在组合作用域写，`LaunchedEffect` 用 `Animatable` 每帧回写，两套写入路径竞争 |
| 与父级滚动抢手势 | 方向锁定靠 `totalDx/totalDy` 自判，首页整页 `verticalScroll`（`HomeScreen.kt:210`）+ 卡内嵌套 `verticalScroll`（`HomeCards.kt:710`） | 斜向起手仍可能误判；嵌套滚动下事件消费链复杂 |
| 列表身份不稳 | `shownFoods.forEachIndexed`（`HomeCards.kt:715`） | 删除/插入后 Item 位置漂移，Compose 复用错配，可能出现"多条展开"错觉或残留动画 |
| 双轨状态 | `isRevealed ?: internalRevealed` + `offsetPx.floatValue`（`SwipeToRevealDelete.kt:98-101`） | 父级已换 ID，子项内部位移仍在动画中，短时多条可见 |
| 拖动中读组合状态 | `currentRevealed` / `currentOnRevealChanged` 靠 `rememberUpdatedState`  wraps | 可行但绕；松手阈值判断与吸附动画不在同一驱动里 |

## 2. AnchoredDraggable 实现方式

### 2.1 依赖与版本兼容性

- 当前 `composeBom = 2024.12.01`，对应 Compose Foundation **1.7.x**（本机缓存有 1.7.6/1.7.7 元数据）。
- `AnchoredDraggable` 自 Foundation **1.7.0 起稳定**，不需要 `@OptIn(ExperimentalFoundationApi)`。
- 项目已通过 `androidx.compose.ui` / `material3` 传递依赖 Foundation 1.7.x，**无需新增依赖**（工单"不新增第三方滑动库"红线满足）。
- 关键 import：
  ```kotlin
  import androidx.compose.foundation.gestures.AnchoredDraggableState
  import androidx.compose.foundation.gestures.DraggableAnchors
  import androidx.compose.foundation.gestures.Orientation
  import androidx.compose.foundation.gestures.anchoredDraggable
  import androidx.compose.foundation.gestures.rememberAnchoredDraggableState
  ```
- 具体重载签名以实现时编译为准；若 1.7.x 的 `rememberAnchoredDraggableState` 参数形态与预期不同，以编译错误为准调整，不改变架构。

### 2.2 两个锚点

```kotlin
enum class FoodSwipeState { Settled, Revealed }
```

| 状态 | 位移 | 说明 |
|---|---:|---|
| Settled | `0f` | 默认，删除区不可见 |
| Revealed | `-80.dp.toPx()` | 删除区露出；宽度与删除区同宽 |

- 锚点用 `DraggableAnchors` 按实际像素构造一次（`remember(density)`），尺寸变化才更新。
- `positionalThreshold = { total -> total * 0.5f }`：过半吸附展开，未过半回弹。
- `velocityThreshold = { 400f }`（px/s）：快速甩动按速度判定，不依赖位移过半。
- `confirmStateChange = { true }`：无多级半开状态。
- 禁止：按钮宽度随手指变化、内容重新测量、二级锚点。

### 2.3 分层结构（与 compose-swipeBox 同思路，自行适配）

```
Box (clip = Dimens.ItemCorner)
├── DeleteActionBackground        ← matchParentSize，固定，不参与内容测量
│   └── DeleteButton (76~80dp，图标上文字下)
├── FoodContentCard               ← graphicsLayer { translationX = state.offset }
│   └── content()                 ← 测量宽度始终整行，不缩窄
└── (取消透明点击层)               ← 由 AnchoredDraggable 命中直接处理
```

- 删除区固定在底层；只有上层内容平移。
- 内容卡片保持 `CardWhite` 背景与 `Dimens.ItemCorner` 圆角，露出侧自然衔接底层暖红。
- V3 的"展开时透明点击层"取消：锚点状态下删除区本身就是可点目标，命中区域由 `matchParentSize` 的底层 Box 保证。
- 触控：删除区整块 80dp 宽 × 整行高可点，满足常规触控尺寸；按钮点击后立即锁定重复删除。

**与 compose-swipeBox 的对比**（参考 `KevinnZou/compose-swipeBox` 的 `AnchoredDragBox`）：

| 维度 | compose-swipeBox | 轻记 V4 适配 |
|---|---|---|
| 引擎 | `anchoredDraggable` | 相同 |
| 位移读取 | `Modifier.offset { IntOffset(state.offset…) }` | 采用 `graphicsLayer { translationX = state.offset }`，**布局阶段零重测** |
| 操作区 | 底层固定宽度 | 相同，76~80dp；沿用现有 `DeleteActionBg/Icon/Text` Token |
| 状态 | 组件内部 `currentValue` | 父级 `expandedFoodLogId` 唯一业务态；锚点 currentValue 仅临时位移态 |
| 依赖 | 独立库 | **不引入**，只借鉴结构 |

不整库复制；只借鉴"底层操作区 + 上层平移 + 两锚点"三点。

### 2.4 跟手性

- 拖动中位移直接由 `AnchoredDraggableState.offset` 给出，在 `graphicsLayer` 的绘制lambda里读，**不走动画、不触发重组**。
- 松手后由框架 `settle(velocity)` 统一按位置/速度吸附到唯一锚点。
- 不叠加 `animate*AsState` / `Animatable` / 第二套 `graphicsLayer`。
- 拖动阶段无 DB / 无整页计算 / 无日志。

### 2.5 状态唯一性（父级 ID 是唯一业务状态）

```
父级 HomeScreen.expandedFoodLogId: Long?（默认 null）
   │
   ├─ 下传 isRevealed = (expandedFoodLogId == log.id)
   │     └─ 子项 LaunchedEffect(isRevealed) → state.animateTo(目标锚点)
   │
   └─ 子项手势结束 → onRevealChanged(true/false)
         └─ 父级设 id 或 null → 其它项 isRevealed=false → 自动关闭
```

- 父级 ID 变化时，所有子项收到 `isRevealed=false/true`，旧项立即开始关闭动画。
- 子项**不保留**独立的长期展开布尔态；`internalRevealed` 删除（非受控调用方用 `rememberAnchoredDraggableState` 的 `currentValue` 即可）。
- 切换顺序：拖动期间由框架实时跟手；松手 settle 后一次性通知父级；父级换 ID 触发旧项关闭；旧项动画期间删除区仍绑定 `isRevealed=false`，不可点。
- 清理时机：切日期、删除成功、页面退出、数据消失（用 `key(log.id)` 使消失项组合销毁）、点空白处关闭。

**非受控兼容**：`CustomFoodLibraryScreen.kt:337` 用 `SwipeToRevealDelete(onDelete=…)`，默认参数必须保持 `softStyle=false`、112dp 宽、非受控行为不变。改造后组件签名保留 `isRevealed: Boolean? = null`，内部用 `currentValue == Revealed` 作为唯一态。

## 3. 横向与纵向手势仲裁

- `Modifier.anchoredDraggable(state, Orientation.Horizontal)` 框架内部用 `awaitHorizontalTouchSlopOrCancellation` 做方向判定：
  - 纵向意图明显 → 不消费，交还父级 `verticalScroll`；
  - 横向意图明确 → 消费，进入拖动；
  - 轻微横向抖动 → 未过 touchSlop 不触发。
- 首页整页 `verticalScroll` 与卡内嵌套 `verticalScroll` **保持不变**（工单允许保留）；仲裁交给框架，不再自己写第二套状态机。
- 若实测嵌套滚动仍有冲突，备选是在卡内 `verticalScroll` 外包 `nestedScroll` 协调，**但需先给影响分析，不擅自重写首页**。
- 手势取消：框架自动回弹到当前锚点，不留半开状态。

## 4. 性能治理

| 措施 | 做法 |
|---|---|
| 重组隔离 | 位移在 `graphicsLayer` lambda 读 `state.offset`，属绘制阶段；不读取为组合状态 |
| 稳定 key | `shownFoods.forEach { log -> key(log.id) { … } }` 替代 `forEachIndexed`；分隔线改为 `if (log.id != shownFoods.first().id)` |
| 父级重组范围 | `expandedFoodLogId` 只在松手/删除/切日期更新，非高频；下传的是布尔 `isRevealed`，配合 `key` 只有相关项重组 |
| 锚点对象 | `remember(density)` 只构造一次；`updateAnchors` 仅在尺寸变化时调用 |
| 动画驱动 | 单一 `AnchoredDraggableState`，不再有 `Animatable` + `FloatState` 双写 |
| 无主线程 IO | 拖动阶段不碰数据库；删除仍走 VM→Repo 协程 |

## 5. 删除业务链路保护（不动）

`HomeCards` 确认弹窗 → `HomeViewModel.deleteLog(id)` → `QingJiRepository.deleteFoodLog` → `DAO.deleteByIdCount` → Room Flow 自动刷新 + Widget 刷新。

- 只删指定 `FoodLog`；不碰 `FoodEntity` / `CustomFood` / 其它餐次 / 历史日期。
- 删除成功清 `expandedFoodLogId`；失败保留记录并 Toast。
- 确认弹窗点击后立即清 `pendingDeleteLog`，防重复点击。
- VM/Repo/DAO/数据库表结构**均不修改**。

## 6. 视觉

- 删除区沿用现有 Token：`DeleteActionBg #FCEBE8`、`DeleteActionIcon #C96D65`、`DeleteActionText #B95F59`（与工单建议一致）。
- 宽度 soft 76dp（工单建议 76~80，取现行值保持视觉一致）；图标 20dp、文字 12sp、图标上文字下。
- 圆角：内容卡与删除区同用 `Dimens.ItemCorner(10dp)`；底层 `clip` 保证不溢出、无白缝。
- 不加渐变、不加阴影、不加弹跳动画。

## 7. 测试策略

| 层 | 内容 |
|---|---|
| 组件单测（Robolectric + Compose） | 默认 Settled；左滑过半展开；未过半回弹；右滑关闭；快速甩动展开；受控切换 A→B 唯一展开；删除回调；非受控默认行为不变 |
| 布局单测 | 展开后"删除"节点存在且可点；关闭后不存在；食物名/热量节点不消失 |
| 数据回归 | 复用现有 `HomeMealCardUiTest`；删除链路 VM/Repo 现有测试不删不改 |
| 真机性能 | **本机无设备，未执行**。工单要求的连续滑动 10 次、跨餐次切换、帧时间等只能由主人真机验收；报告如实写"未执行" |

## 8. 预计修改文件

| 文件 | 改动 |
|---|---|
| `ui/components/SwipeToRevealDelete.kt` | 重写为 AnchoredDraggable 引擎（核心） |
| `ui/screen/HomeCards.kt` | `key(log.id)`、分隔线改为 ID 判断、`isRevealed` 接线 |
| `ui/screen/HomeScreen.kt` | 点空白处关闭、状态清理接线（如需） |
| `ui/components/SwipeToRevealDeleteUiTest.kt` | 新增/调整锚点测试 |
| `ui/HomeMealCardUiTest.kt` | 断言适配 |
| `domain/AppChangeLog.kt` | 追加 V4 条目（**改后必须重打 release**） |

**不改**：VM / Repository / DAO / 数据库 / 主题 Token / 首页滚动架构 / 其它业务页。

## 9. 风险与回退

| 风险 | 应对 |
|---|---|
| AnchoredDraggable 在 1.7.x API 签名与方案不符 | 编译期暴露；按实际签名调整调用，架构不变 |
| 嵌套滚动下横向仍被抢 | 先加 `nestedScroll` 协调并给影响分析；不重写首页 |
| 公共组件改坏自定义食物库 | 保留默认参数行为；专项测试覆盖非受控调用 |
| 真机跟手性无法本机验证 | 如实标注"未执行"，出包后请主人验收；不做伪报 |

## 10. 关口安排

1. **审计（本次已完成）**：基线审计 + 本方案。
2. **重构**：从 `822f398` 切 `feature/food-log-swipe-engine-v4`，先改组件并用 Compose 单测验证锚点行为，再接首页。
3. **验收**：本机跑全量单测 + release + 验签出包；真机项由主人完成。
4. **推送/发版**：默认不做，等主人明确授权。

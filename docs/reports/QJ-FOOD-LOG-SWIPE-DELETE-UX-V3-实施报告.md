# QJ-FOOD-LOG-SWIPE-DELETE-UX-V3 实施报告

- 日期：2026-12-07
- **基线 Commit**：`5bdf779`（V2 已合并进 main，已实测确认非假设）
- 分支：`fix/home-meal-card-swipe-delete`
- 审计：`docs/audit/QJ-FOOD-LOG-SWIPE-DELETE-UX-V3-只读审计.md`
- 范围：仅首页当日记录餐食条目删除；训练/自定义动作/MET 未动。

## 一、当前实现架构与视频现象对应

V2 已完成：全局唯一展开（`expandedFoodLogId`）、柔和纸感视觉、FloatState 位移（去 Channel）、删除失败 Toast。V3 审计确认这些**非 Bug**，本轮不重复改。

本轮真问题（视频"内容拥挤/裁切"）：
- V2 组件有三层：底层删除区 Box + 前景内容 Box（offset 平移）+ **顶层删除按钮 Box**（`CenterEnd + width(88dp)`，自带背景/图标/文字）。
- 顶层按钮 Box 绝对定位盖在前景右侧 88dp 上；食物行尾部的热量文字 + 14dp 间距正好落在这 88dp 内 → 滑动时热量被盖/贴边，视觉上"拥挤、被裁切"。
- 圆角写死 8dp，与项目 `Dimens.CardCorner=16dp`/`ItemCorner=10dp`、SectionCard 20dp 不一致。

## 二、修改后的布局结构（阶段 B 核心）

改为标准两层 + 透明点击层：

| 层 | 内容 | 行为 |
|---|---|---|
| 底层 | 删除区背景 + 图标（上）+ 文字（下），固定 `matchParentSize` | 前景平移后自然露出；视觉全部在此，不再叠独立按钮块 |
| 上层 | 完整食物内容卡片，`fillMaxWidth + CardWhite + offset` | 随手势平移，**测量宽度不变**（食物名/图标/营养不压缩、不重排） |
| 透明点击层 | 展开时位于 `CenterEnd + width(76dp)` 的透明 Box | 只接点击（offset 不改命中区域，前景会吞点击），无视觉 |

- 删除按钮宽度：soft 模式 **76dp**（工单 72~84dp 区间），旧样式保持 112dp 不影响自定义食物库。
- 圆角：调用处改用 `Dimens.ItemCorner`（10dp）Token，不再写死 8dp。
- 无障碍：未展开时底层删除区 `clearAndSetSemantics`，不被朗读到隐藏的"删除"。
- 食物内容稳定：靠左的图标/名称/营养在前景左移后仍在可见区；热量文字随前景移出左侧（不再被另一块按钮盖住）。

## 三、视觉规范（阶段 C）

沿用 V2 主题 Token：`DeleteActionBg=#FCEBE8`、`DeleteActionIcon=#C96D65`、`DeleteActionText=#B95F59`。线性垃圾桶图标 20dp、12sp 常规字重「删除」、图标上文字下垂直排列、间距 4dp。无高饱和红、无渐变、无阴影、无夸张动画。

## 四、唯一展开状态（阶段 D）

V2 已实现，本轮**未改动**：`HomeScreen.expandedFoodLogId` 全局唯一，四餐共用；右滑 B 换 id 自动收起 A；日期切换/删除后清空；跨餐次切换正常。测试验证未被破坏。

## 五、卡顿根因与优化（阶段 E）

- 已做（V2）：位移 FloatState 直接写，去掉 Channel 跨协程；方向锁定横滑消费/竖滑交还。
- 本轮做：去掉顶层按钮 Box 的 `if (revealed || dragRevealed)` 创建/销毁与每帧 `graphicsLayer alpha` 读取；展开态变化只切换透明点击层的存在。
- 未做（边界第 6 条"不重写首页整体布局"）：首页整页 `verticalScroll` 三层嵌套、无 LazyColumn、删除后 Room Flow 触发整页 7 股 StateFlow 重组 —— 架构性卡顿保留，未重写。真机帧时间未采集。

## 六、删除数据链路（阶段 F）

V2 已实现，本轮未改：`点击 → 二次确认 → HomeViewModel.deleteLog → Repository.deleteFoodLog(返回 Boolean) → DAO.deleteByIdCount → Room Flow 刷新 + Widget`。失败发一次性事件 → Toast「删除失败，记录已保留」；防重复点击；只删指定 id，不碰食物库/自定义食物/营养公式。

## 七、修改文件清单

| 文件 | 改动 |
|---|---|
| `ui/components/SwipeToRevealDelete.kt` | 三层→两层+透明点击层；宽度 88→76dp；图标文字垂直；语义清理；圆角默认 Dimens.CardCorner |
| `ui/screen/HomeCards.kt` | 圆角改 Dimens.ItemCorner Token |
| `domain/AppChangeLog.kt` | 1.4.7 首条更新说明 |
| `test/.../HomeMealCardUiTest.kt` | 更新 V3 结构断言 + 新增布局规范测试 |
| `test/.../SwipeToRevealDeleteUiTest.kt` | 调整视口外点击断言 |
| `docs/audit/...V3-只读审计.md` | 阶段 A 审计报告 |

## 八、测试结果

| 项 | 结果 |
|---|---|
| 专项（Swipe + HomeMealCard） | 通过 |
| 全量 `testDebugUnitTest` | **1358 tests / 0 failures / 0 errors / 0 skipped**（基线 1357 + 新增 1） |
| `assembleRelease` | BUILD SUCCESSFUL |
| 签名 | CN=QingJi（证书 SHA-256 `07a2adf2…57136`） |
| 版本 | 1.4.7 / 147 |
| 正式包 | `轻记-v1.4.7-147-删除布局UX优化-正式版.apk`，SHA-256 `974182fa0db02df3a4c849a19cfaf2c3a460af1e6bbdd9e68dae6de1a8fa6069` |

## 九、真机验收（未执行，如实标注）

本机 `adb devices` 为空，**无法连接真 Android 设备**，工单第十节的 10 个场景（长名称/带图片/连续滑动/跨餐次/快速操作/删除后统计等）**均未执行**。单元测试通过 ≠ 真机交互验收通过。

需用户真机验证：长食物名右滑是否仍清晰、热量是否不再被盖、删除区是否不溢出卡片、跨餐次切换、快速连续滑动、删除后营养统计。

## 十、剩余问题

- 真机帧时间/主线程耗时/重组次数未采集（无设备）。
- 首页整页 verticalScroll 架构性卡顿未根治（边界限制未重写）。
- 未推送 GitHub、未创建 Release（用户本轮未要求；V2 已推 main，本轮改动为本地新 commit）。
- 视频 `1000045690.mp4` 文件未在工作区找到，以工单描述 + 代码为准，未观看原片。

## 十一、验收清单对照

- 布局：内容不压缩/名称可读/图标不变形/营养不换行/删除区不溢出 — 代码层达成，待真机确认。
- 视觉：低饱和/线性图标/12sp 文字/10dp 圆角/无阴影渐变 — 代码层达成。
- 交互：唯一展开/跨餐次/跟手/左滑收回/纵向滚动 — 代码层 + 测试达成，待真机确认。
- 性能：无 Channel/局部动画/语义清理 — 代码层达成；掉帧待真机确认。
- 数据：V2 链路保留，失败保留/防重复/营养由 Room Flow — 代码层达成。
- 交付：审计 ✅、实施报告 ✅、单测 ✅、Release ✅、真机 ⏳（未执行）。

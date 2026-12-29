package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** QJ-HOME-MEAL-CARD-UI-V2 / V3：静态接线回归；Compose 真机交互另由人工验收覆盖。 */
class HomeMealCardUiTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun `滑动删除区显示图标和删除文字`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt")
        assertTrue(source.contains("Icons.Filled.Delete"))
        assertTrue(source.contains("text = s(\"删除\")"))
        // 删除胶囊视觉与点击同一层：展开后才 clickable，未展开不拦截。
        assertTrue(source.contains("删除胶囊：视觉与点击同一层"))
        assertTrue(source.contains("if (revealed) Modifier.clickable { onDelete() }"))
        assertFalse("V3 不应再有顶层删除按钮 Box 覆盖前景", source.contains("if (revealed || dragRevealed)"))
        assertTrue(source.contains("DeleteActionBg"))
    }

    @Test
    fun `餐次卡不再左滑删点行进详情`() {
        // 2026-12-28 mulin 定：删除只进详情页操作（带撤销），
        // 餐卡手一滑整条删掉太折腾
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        assertFalse(source.contains("SwipeToRevealDelete("))
        assertFalse(source.contains("pendingDeleteLog"))
        assertTrue(source.contains(".pressable { onOpenDetail(log.id) }"))
    }

    @Test
    fun `首页普通列表不外露待核对和AI标签`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        assertFalse(source.contains("⚠待核对"))
        assertFalse(source.contains("text = \"AI\""))
        assertTrue(source.contains("查看明细"))
    }

    // ---------- QJ-FOOD-LOG-SWIPE-DELETE-UX-V2 新增 ----------

    @Test
    fun `V2 唯一展开状态由餐详情父级持有 首页时间轴点行进详情`() {
        val home = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt")
        val timeline = sourceOf("app/src/main/java/com/qingji/app/ui/screen/home/HomeFoodTimeline.kt")
        val detail = sourceOf("app/src/main/java/com/qingji/app/ui/screen/MealDetailScreen.kt")
        val cards = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        // v1.5.7 首页改时间轴、不分餐次，行上无左滑删：点行进餐详情删单条，
        // 不再由首页父级持有展开 id 并跨餐次下发给四餐 MealCard
        assertTrue(home.contains("com.qingji.app.ui.screen.home.HomeFoodTimeline("))
        assertFalse(home.contains("expandedFoodLogId = expandedFoodLogId"))
        assertFalse(home.contains("onExpandedFoodLogIdChange = { expandedFoodLogId = it }"))
        assertTrue(timeline.contains(".clickable { onOpenMealDetail(log.date, log.mealType, log.id) }"))
        assertFalse(timeline.contains("SwipeToRevealDelete("))
        // 2026-12-27 mulin：今日饮食下四餐次添加胶囊原样加回，带日期+餐次预选进记录
        assertTrue(timeline.contains("MealRules.ALL.forEach"))
        assertTrue(timeline.contains(".clickable { onAddToMeal(date, type) }"))
        assertTrue(home.contains("onAddToMeal = onAddToMeal"))
        // 2026-12-28 起饮食记录全线无左滑删：详情行内明确删除+撤销，
        // MealCard 点行带 id 进详情
        assertFalse(detail.contains("SwipeToRevealDelete("))
        assertTrue(detail.contains("vm.undoDelete()"))
        assertFalse(cards.contains("expandedFoodLogId"))
        assertTrue(cards.contains("onOpenDetail: (Long) -> Unit"))
    }

    @Test
    fun `V2 删除走撤销快照且失败可提示`() {
        val vm = sourceOf("app/src/main/java/com/qingji/app/ui/viewmodel/HomeViewModel.kt")
        val repo = sourceOf("app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt")
        // 详情删除留撤销快照，窗口内不删图
        assertTrue(repo.contains("suspend fun deleteFoodLogForUndo(id: Long): DeletedFoodLog?"))
        assertTrue(repo.contains("suspend fun restoreDeletedFoodLog(deleted: DeletedFoodLog)"))
        assertTrue(repo.contains("suspend fun deleteFoodLog(id: Long): Boolean"))
        assertTrue(vm.contains("val deleteFailed"))
        assertTrue(vm.contains("if (!ok) _deleteFailed.tryEmit(Unit)"))
    }

    @Test
    fun `V3 布局 删除区在底层且宽度圆角符合规范`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt")
        val cards = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        // 删除区宽度 84dp（工单 72~84dp 区间取上限，按钮一眼看清）
        assertTrue(source.contains("if (softStyle) 84.dp else 112.dp"))
        // 删除按钮是内嵌圆角胶囊，不再整块实红贴边
        assertTrue(source.contains("删除按钮是内嵌圆角胶囊"))
        assertTrue(source.contains("actionCornerRadius: Dp = 16.dp"))
        // 图标与文字横排居中：44dp 行高下竖排会溢出胶囊裁切文字
        assertTrue(source.contains("horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center"))
        assertTrue(source.contains("verticalAlignment = Alignment.CenterVertically"))
        // 食物行内层卡圆角跟随主题 Token，不再写死 8dp
        assertTrue(cards.contains("RoundedCornerShape(com.qingji.app.ui.theme.Dimens.ItemCorner)"))
        assertFalse("不应再写死 cornerRadius = 8.dp", cards.contains("cornerRadius = 8.dp"))
    }

    @Test
    fun `V2 性能 位移状态局部化且默认样式兼容旧调用方`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt")
        // V4：位移改由 AnchoredDraggableState 在绘制阶段读取（graphicsLayer），
        // 不再用 FloatState 逐帧写、也不再手写 pointerInput / Channel 跨协程。
        assertTrue(source.contains("AnchoredDraggableState<FoodSwipeState>"))
        assertTrue(source.contains(".graphicsLayer { translationX = state.requireOffset() }"))
        assertTrue(source.contains(".anchoredDraggable(state, Orientation.Horizontal)"))
        assertFalse("不应再有手写逐帧位移", source.contains("mutableFloatStateOf(0f)"))
        assertFalse("不应再有跨协程 Channel 位移", source.contains("Channel<SwipeEvent>"))
        assertFalse("不应再手写 awaitEachGesture", source.contains("awaitEachGesture"))
        // softStyle 默认 false，不影响自定义食物库等旧调用方
        assertTrue(source.contains("softStyle: Boolean = false"))
        assertTrue(source.contains("isRevealed: Boolean? = null"))
    }

    @Test
    fun `餐次卡标题行有记录不显示添加空餐次保留`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        // 左侧标题区占剩余宽度，右侧查看明细按固有宽度完整显示
        assertTrue(source.contains(".weight(1f)") && source.contains(".pressable { onToggleExpand() }"))
        // 小计宽度不足时省略，不再 softWrap=false 硬挤右侧
        assertTrue(source.contains("overflow = TextOverflow.Ellipsis") && source.contains("modifier = Modifier.weight(1f, fill = false)"))
        // 有记录只显示查看明细（添加走记一笔）；空餐次保留 + 添加入口
        assertTrue(source.contains("空餐次保留「+ 添加」入口"))
        assertTrue(source.contains("text = s(\"+ 添加\")"))
        assertTrue(source.contains("} else {"))
        // 删除按钮露出动画：红底 + 图标随滑动进度淡入滑入
        val swipe = sourceOf("app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt")
        assertTrue(swipe.contains("露出动画"))
        assertTrue(swipe.contains("val progress = (-state.requireOffset() / maxSwipePx).coerceIn(0f, 1f)"))
        val color = sourceOf("app/src/main/java/com/qingji/app/ui/theme/Color.kt")
        assertTrue(color.contains("DeleteActionBg: Color get() = if (isDark) Color(0xFFC93A34) else Color(0xFFD64545)"))
        // 食物行缩略图走贴纸共用件（与首页时间轴/日历同一件），槽位 44dp；
        // 不再在餐卡里裸写 44dp 方图 clip 12dp 圆角的旧内联实现
        // v1.5.9 P2 日级 morph：缩略图带 sharedSource 修饰，字面量随之更新
        assertTrue(source.contains("sizeDp = 44,") &&
            source.contains("foodStickerSharedElement(log.id, source = sharedSource)"))
        assertFalse(source.contains("Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))"))
        // 共用件内三形态同槽同中心：外槽 sizeDp，贴纸/方图同为 contentDp
        // 边长（方图白描边圆角贴纸化），无图 emoji 同槽占位
        val thumb = sourceOf("app/src/main/java/com/qingji/app/ui/screen/FoodCalendarContent.kt")
        assertTrue(thumb.contains("modifier = modifier.size(sizeDp.dp)"))
        assertTrue(thumb.contains("modifier = Modifier.size(contentDp.dp)"))
        assertTrue(thumb.contains("StickerOutlineImage") || thumb.contains(".border(foodSquarePhotoBorderDp(sizeDp).dp, Color.White, shape)"))
        // 无实拍走食物 emoji（自绘标准化贴纸 2026-12-26 定删，
        // 还不如 emoji）；实拍抠图分支保留
        assertTrue(thumb.contains("FoodIcon.emoji(log.foodName)"))
        assertFalse(thumb.contains("FoodStandardStickerImage"))
    }

    @Test
    fun `餐食行内容不贴内层卡边缘`() {
        // 行自铺 CardWhite 底，是餐卡内的次级卡；内容零内边距时
        // 缩略图贴左边缘、文字贴上下边，自定义背景下内层卡显形后很明显。
        val cards = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        assertTrue(cards.contains(".pressable { onOpenDetail(log.id) }\n                        .padding(horizontal = 10.dp, vertical = 8.dp)"))
        val detail = sourceOf("app/src/main/java/com/qingji/app/ui/screen/MealDetailScreen.kt")
        assertTrue(detail.contains(".padding(horizontal = 10.dp, vertical = 8.dp)"))
        // 内层卡之间只留空隙，不再画分隔线穿过卡间
        assertFalse(cards.contains("if (log.id != shownFoods.first().id)"))
    }
}

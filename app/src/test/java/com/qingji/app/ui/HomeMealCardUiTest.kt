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
    fun `餐次卡每条食物左滑露出删除并二次确认`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        assertTrue(source.contains("SwipeToRevealDelete("))
        assertTrue(source.contains("onDelete = { pendingDeleteLog = log }"))
        assertFalse(source.contains("IconButton("))
        assertTrue(source.contains("pendingDeleteLog = log"))
        assertTrue(source.contains("删除这条食物记录？"))
        assertTrue(source.contains("onDelete(target.id)"))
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
    fun `V2 首页父级持有唯一展开状态并跨餐次下发`() {
        // v1.5.7 首页改时间轴流水：四餐 MealCard 不再在首页渲染，
        // 左滑删除的唯一展开状态随之退役；点行进餐详情编辑/删除。
        // MealCard 组件本身保留（日详情等处仍用），受控展开接线不变。
        val home = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt")
        val cards = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        val timeline = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/home/HomeFoodTimeline.kt"
        )
        assertTrue(home.contains("HomeFoodTimeline("))
        assertTrue(timeline.contains("onOpenMealDetail"))
        // 记录仍记餐次：空态四餐添加胶囊走 MealRules.ALL
        assertTrue(timeline.contains("MealRules.ALL.forEach"))
        // MealCard 受控展开接线保留
        assertTrue(cards.contains("expandedFoodLogId: Long? = null"))
        assertTrue(cards.contains("isRevealed = expandedFoodLogId == log.id"))
        assertTrue(cards.contains("onExpandedFoodLogIdChange(if (reveal) log.id else null)"))
    }

    @Test
    fun `V2 删除后清理展开状态且失败可提示`() {
        val cards = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        val vm = sourceOf("app/src/main/java/com/qingji/app/ui/viewmodel/HomeViewModel.kt")
        val repo = sourceOf("app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt")
        // 删除确认后清理展开 id
        assertTrue(cards.contains("if (expandedFoodLogId == target.id) onExpandedFoodLogIdChange(null)"))
        // Repository 返回删除结果，VM 失败发事件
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
        assertTrue(source.contains(".clip(RoundedCornerShape(16.dp))"))
        // 图标与文字横排居中：44dp 行高下竖排会溢出胶囊裁切文字
        assertTrue(source.contains("horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center"))
        assertTrue(source.contains("verticalAlignment = Alignment.CenterVertically"))
        // 圆角跟随主题 Token，不再写死 8dp
        assertTrue(cards.contains("cornerRadius = com.qingji.app.ui.theme.Dimens.ItemCorner"))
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
        // 照片缩略图与 emoji 图标同尺寸同圆角
        assertTrue(source.contains("Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))"))
        assertTrue(source.contains(".size(44.dp)") && source.contains(".clip(RoundedCornerShape(12.dp))"))
    }

    @Test
    fun `餐食行内容不贴内层卡边缘`() {
        // Swipe 容器铺 CardWhite 底，行是餐卡内的次级卡；内容零内边距时
        // 缩略图贴左边缘、文字贴上下边，自定义背景下内层卡显形后很明显。
        val cards = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        assertTrue(cards.contains(".pressable { onOpenDetail() }\n                        .padding(horizontal = 10.dp, vertical = 8.dp)"))
        val detail = sourceOf("app/src/main/java/com/qingji/app/ui/screen/MealDetailScreen.kt")
        assertTrue(detail.contains(".padding(horizontal = 10.dp, vertical = 8.dp)"))
        // 内层卡之间只留空隙，不再画分隔线穿过卡间
        assertFalse(cards.contains("if (log.id != shownFoods.first().id)"))
    }
}

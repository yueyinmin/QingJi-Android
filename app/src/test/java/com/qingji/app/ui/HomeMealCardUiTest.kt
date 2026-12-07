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
        assertTrue(source.contains("text = \"删除\""))
        assertTrue(source.contains("if (revealed || dragRevealed)"))
        assertTrue(source.contains("clickable(enabled = revealed) { onDelete() }"))
        // 删除按钮自带背景（前景 CardWhite 会盖住底层，不能只靠透出）。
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
        val home = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt")
        val cards = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        // 父级持有全局唯一 id
        assertTrue(home.contains("var expandedFoodLogId by remember { mutableStateOf<Long?>(null) }"))
        // 下传给四餐 MealCard
        assertTrue(home.contains("expandedFoodLogId = expandedFoodLogId"))
        assertTrue(home.contains("onExpandedFoodLogIdChange = { expandedFoodLogId = it }"))
        // 日期切换清空
        assertTrue(home.contains("LaunchedEffect(state.date)"))
        // MealCard 接收并下传给每条食物（受控模式）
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
    fun `V2 性能 位移状态局部化且默认样式兼容旧调用方`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt")
        // 位移用 FloatState 直接赋值，不再 Channel 跨协程
        assertTrue(source.contains("mutableFloatStateOf(0f)"))
        assertTrue(source.contains("offsetPx.floatValue = dragX"))
        assertFalse("不应再有跨协程 Channel 位移", source.contains("Channel<SwipeEvent>"))
        // softStyle 默认 false，不影响自定义食物库等旧调用方
        assertTrue(source.contains("softStyle: Boolean = false"))
        assertTrue(source.contains("isRevealed: Boolean? = null"))
    }
}

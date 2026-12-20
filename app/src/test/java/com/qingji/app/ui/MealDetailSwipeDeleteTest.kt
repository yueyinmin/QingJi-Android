package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 餐详情食物行（2026-12-13 mulin 反馈）：三大营养素不再换行到下一行，
 * 去掉常驻 × 删除钮，改复用首页左滑删除 + 二次确认。沿用静态源码断言惯例。
 */
class MealDetailSwipeDeleteTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val detail by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/MealDetailScreen.kt")
    }

    @Test
    fun `餐详情复用首页左滑删除且二次确认`() {
        assertTrue("应复用 SwipeToRevealDelete", detail.contains("SwipeToRevealDelete("))
        assertTrue("应为首页 softStyle", detail.contains("softStyle = true"))
        assertTrue("删除应先弹二次确认", detail.contains("pendingDeleteLog"))
        assertFalse("不应再有常驻 × 删除钮", detail.contains("text = \"×\""))
    }

    @Test
    fun `克数合并营养行这一份共多少克首页详情共用`() {
        // 2026-12-20 mulin 改定：克数不再孤零零单独一行，
        // 写成「这一份共 X 克」打头合并进营养行，首页详情共用。
        assertTrue("详情应复用 FoodMacroLines", detail.contains("FoodMacroLines(log.grams"))
        assertFalse("详情不应再把克数拼进营养行", detail.contains("g · 蛋白"))
        assertTrue("详情保留修改入口", detail.contains("text = s(\"修改\")"))
        val home = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        assertTrue("首页应复用 FoodMacroLines", home.contains("FoodMacroLines(log.grams"))
        assertFalse("首页不应再拼 macroText 单行", home.contains("val macroText"))
        val comp = sourceOf("app/src/main/java/com/qingji/app/ui/components/NutrientSummary.kt")
        val macro = comp.indexOf("fun FoodMacroLines")
        assertTrue("应有共用组件", macro >= 0)
        val body = comp.substring(macro)
        assertTrue("三大营养一排", body.contains("蛋白") && body.contains("碳水") && body.contains("脂肪"))
        assertTrue("克数注释份量打头", body.contains("这一份共"))
        assertTrue("份量在营养前面同一行", body.indexOf("这一份共") < body.indexOf("蛋白"))
        assertFalse("不再单独一行克数", body.contains("\"\${grams.toInt()} g\""))
    }

    @Test
    fun `删除已展开条目后剩余行不继承展开锚点残影`() {
        // 真机视频：删第一条（已左滑展开）后，剩余行短暂残留粉色删除胶囊。
        // 根因是 forEachIndexed 无 key 按下标复用槽位，下一条继承 Revealed
        // 锚点再动画收回。必须与首页一致用 log.id 作稳定组合身份。
        assertTrue("食物行应以 log.id 作 key", detail.contains("key(log.id)"))
        assertFalse("不应再用下标身份遍历食物行", detail.contains("state.logs.forEachIndexed"))
    }

    @Test
    fun `更多是带图标下拉菜单不是居中确认弹窗`() {
        // 2026-12-17 mulin：更多操作只有字体、还带无对应选择的「确定」，改右上角下拉+图标。
        assertTrue("应锚定下拉菜单", detail.contains("DropdownMenu("))
        assertTrue("改餐次和日期配日历图标", detail.contains("Icons.Outlined.CalendarMonth"))
        assertTrue("写日记配 EditNote", detail.contains("Icons.Outlined.EditNote"))
        assertTrue("重新识别配 Refresh", detail.contains("Icons.Outlined.Refresh"))
        assertTrue("存食物库配 MenuBook", detail.contains("Icons.AutoMirrored.Outlined.MenuBook"))
        assertFalse("不应再弹更多操作居中弹窗", detail.contains("title = s(\"更多操作\")"))
        assertFalse("不应再有纯文字 MenuRow", detail.contains("private fun MenuRow"))
    }
}

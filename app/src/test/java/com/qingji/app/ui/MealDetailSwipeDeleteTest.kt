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
    fun `三大营养素单行省略不换行`() {
        val macro = detail.indexOf("g · 脂肪")
        assertTrue("应有营养素行", macro >= 0)
        assertTrue("营养素行应单行省略",
            detail.substring(macro).contains("maxLines = 1"))
    }

    @Test
    fun `删除已展开条目后剩余行不继承展开锚点残影`() {
        // 真机视频：删第一条（已左滑展开）后，剩余行短暂残留粉色删除胶囊。
        // 根因是 forEachIndexed 无 key 按下标复用槽位，下一条继承 Revealed
        // 锚点再动画收回。必须与首页一致用 log.id 作稳定组合身份。
        assertTrue("食物行应以 log.id 作 key", detail.contains("key(log.id)"))
        assertFalse("不应再用下标身份遍历食物行", detail.contains("state.logs.forEachIndexed"))
    }
}

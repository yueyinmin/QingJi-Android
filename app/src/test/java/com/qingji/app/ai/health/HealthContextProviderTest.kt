package com.qingji.app.ai.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-HEALTH-PLATFORM-V3 · AI 健康上下文路由回归。
 *
 * 关键约束：问什么读什么。不命中关键词时只给概览，**绝不无条件读全量**。
 */
class HealthContextProviderTest {

    private fun route(q: String) = HealthContextProvider.route(q)

    @Test
    fun `问运动只读运动层`() {
        val s = route("我今天走了多少步")
        assertTrue(s.contains(HealthContextProvider.Section.ACTIVITY))
        assertFalse(s.contains(HealthContextProvider.Section.SLEEP))
        assertFalse(s.contains(HealthContextProvider.Section.WEIGHT))
    }

    @Test
    fun `问睡眠只读睡眠层`() {
        val s = route("最近睡得怎么样，有没有熬夜")
        assertTrue(s.contains(HealthContextProvider.Section.SLEEP))
        assertFalse(s.contains(HealthContextProvider.Section.ACTIVITY))
    }

    @Test
    fun `问体重组合体重+饮食+运动`() {
        val s = route("我体重怎么不降，是不是吃太多了")
        assertTrue(s.contains(HealthContextProvider.Section.WEIGHT))
        assertTrue(s.contains(HealthContextProvider.Section.NUTRITION))
        assertTrue(s.contains(HealthContextProvider.Section.ACTIVITY))
    }

    @Test
    fun `问心率只读心率层`() {
        val s = route("我的静息心率正常吗")
        assertTrue(s.contains(HealthContextProvider.Section.HEART))
        assertFalse(s.contains(HealthContextProvider.Section.SLEEP))
    }

    @Test
    fun `问饮食只读营养层`() {
        val s = route("今天蛋白质摄入够吗")
        assertTrue(s.contains(HealthContextProvider.Section.NUTRITION))
        assertFalse(s.contains(HealthContextProvider.Section.WEIGHT))
    }

    @Test
    fun `没有关键词时只给概览，不给全量`() {
        val s = route("你好")
        assertEquals(setOf(HealthContextProvider.Section.OVERVIEW), s)
    }

    @Test
    fun `一句话里两个领域都要覆盖`() {
        val s = route("昨天跑步之后睡得好吗")
        assertTrue(s.contains(HealthContextProvider.Section.ACTIVITY))
        assertTrue(s.contains(HealthContextProvider.Section.SLEEP))
    }

    @Test
    fun `英文大小写不影响路由`() {
        assertTrue(route("我的心率 BPM 是多少").contains(HealthContextProvider.Section.HEART))
    }

    @Test
    fun `回看窗口与字数上限固定`() {
        assertEquals(7, HealthContextProvider.LOOKBACK_DAYS)
        assertEquals(1200, HealthContextProvider.MAX_CHARS)
    }
}

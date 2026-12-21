package com.qingji.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 滚动边缘淡出（2026-12-21 mulin 定：AI 页截断淡出应用全部页面）。
 * 强度随滚动位置走：静止在顶部/底部不淡，截断处才淡；
 * 全 App 纵向滚动统一走共用组件，不再裸写 verticalScroll/LazyColumn。
 */
class ScrollEdgeFadeTest {

    @Test
    fun `静止在顶部不淡 滚离后顶部拉满`() {
        assertEquals(0f to 1f, scrollEdgeFadeStrengths(0, 1000, 80f, 80f))
        assertEquals(0.5f to 1f, scrollEdgeFadeStrengths(40, 1000, 80f, 80f))
        assertEquals(1f to 1f, scrollEdgeFadeStrengths(500, 1000, 80f, 80f))
    }

    @Test
    fun `到底底部不淡 未布局不淡`() {
        assertEquals(1f to 0f, scrollEdgeFadeStrengths(1000, 1000, 80f, 80f))
        assertEquals(1f to 0.5f, scrollEdgeFadeStrengths(960, 1000, 80f, 80f))
        assertEquals(0f to 0f, scrollEdgeFadeStrengths(0, Int.MAX_VALUE, 80f, 80f))
        assertEquals(0f to 0f, scrollEdgeFadeStrengths(0, 0, 80f, 80f))
    }

    @Test
    fun `懒列表强度`() {
        assertEquals(0f to 1f, lazyEdgeFadeStrengths(0, 0, true, 80f))
        assertEquals(0.5f to 1f, lazyEdgeFadeStrengths(0, 40, true, 80f))
        assertEquals(1f to 0f, lazyEdgeFadeStrengths(3, 0, false, 80f))
    }

    @Test
    fun `全App无裸纵向滚动 统一走边缘淡出组件`() {
        var dir = File(System.getProperty("user.dir"))
        var mainDir: File? = null
        repeat(6) {
            val candidate = File(dir, "app/src/main/java")
            if (candidate.exists()) mainDir = candidate
            dir = dir.parentFile ?: return@repeat
        }
        val root = mainDir ?: error("找不到 app/src/main/java")
        // 豁免：组件本体、AI 消息列表（顶部 56dp 专属淡出）、滚轮选择器（自带选中淡出）
        val exempt = setOf("ScrollEdgeFade.kt", "ChatMessageList.kt", "ExerciseWheelPickers.kt")
        val offenders = mutableListOf<String>()
        root.walkTopDown().filter { it.extension == "kt" && it.name !in exempt }.forEach { file ->
            val text = file.readText()
            if (text.contains(".verticalScroll(")) offenders += "${file.name}: verticalScroll"
            if (Regex("""(?m)^\s*LazyColumn\(""").containsMatchIn(text)) {
                offenders += "${file.name}: LazyColumn"
            }
        }
        assertTrue("裸滚动未接边缘淡出: $offenders", offenders.isEmpty())
    }
}

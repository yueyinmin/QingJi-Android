package com.qingji.app.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 叶子图标对齐回归（2026-12-20 mulin 指出叶子突出来）：
 * 三层叶子以前各走各的右边缘，中层右端 (385,207) 比外层边界 (381.7,207)
 * 突出 3.3 个单位、深绿层 (365,301) 比外层 (352.6,301) 突出 12.4 个单位，
 * 启动动画和桌面图标右下角都有尖角顶出来。
 * 现在中/深两层右端点落在外层边界上，往下走外层同一段曲线的后半段
 * （de Casteljau 分割），三层右边缘重合；居中按叶子包围盒中心
 * (246.9,249.9)，旧值 (246.5,257) 让叶子整体偏上。
 * 沿用项目惯例做静态源码断言，真机观感由人工验收覆盖。
 */
class QingJiLeafLogoTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val splash by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/components/QingJiSplash.kt")
    }
    private val launcher by lazy {
        sourceOf("app/src/main/res/drawable/ic_launcher_foreground.xml")
    }

    @Test
    fun `中深两层右端落在外层边界 不再突出`() {
        // 启动动画与桌面图标同一套路径数据，两处都要改
        assertTrue(splash.contains("381.7f, 207f"))
        assertTrue(splash.contains("352.6f, 301f"))
        assertTrue(launcher.contains("381.7,207"))
        assertTrue(launcher.contains("352.6,301"))
        // 旧的突出端点不能回来
        assertFalse(splash.contains("271f, 241f, 385f, 207f"))
        assertFalse(splash.contains("270f, 288f, 365f, 301f"))
        assertFalse(launcher.contains("271,241 385,207"))
        assertFalse(launcher.contains("270,288 365,301"))
    }

    @Test
    fun `叶子按包围盒中心居中`() {
        assertTrue(splash.contains("246.9f * scale"))
        assertTrue(splash.contains("249.9f * scale"))
        assertTrue(launcher.contains("android:pivotX=\"246.9\""))
        assertTrue(launcher.contains("android:pivotY=\"249.9\""))
        assertTrue(launcher.contains("android:translateX=\"9.1\""))
        assertTrue(launcher.contains("android:translateY=\"6.1\""))
    }
}

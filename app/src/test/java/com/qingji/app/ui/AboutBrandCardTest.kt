package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 关于页 A 版品牌卡（2026-12-21 mulin 选 A）：品牌卡主角、绿竖条分组标题、
 *  行图标去方块底；全部入口一个不少（预览图只画首屏五项，下面的都在）。 */
class AboutBrandCardTest {
    private fun source(): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val f = File(dir, "app/src/main/java/com/qingji/app/ui/screen/AboutScreen.kt")
            if (f.exists()) return f.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun `A版品牌卡与绿竖条标题`() {
        val src = source()
        assertTrue(src.contains("品牌区 A 版"))
        assertTrue(src.contains("clip(CircleShape)"))
        assertTrue(src.contains("AboutGroupHeader"))
        assertFalse("行图标不再带方块底", src.contains("FeatureIcon("))
    }

    @Test
    fun `全部入口保留`() {
        val src = source()
        listOf(
            "检查更新", "自动检查更新", "版本信息", "更新记录", "定版下载",
            "qingji-article-download.app.workbuddy.host/?sharecode=FAN3INMFZI",
            "隐私与安全", "AI 能力说明", "故障排查", "ExportLogButton()",
            "数据与算法口径", "开源许可", "源代码", "维护者", "当前版本", "查看能力说明详情", "CapabilityContent"
        ).forEach { assertTrue("入口缺失: $it", src.contains(it)) }
    }
}

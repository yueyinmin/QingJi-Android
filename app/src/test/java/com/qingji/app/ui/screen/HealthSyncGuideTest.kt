package com.qingji.app.ui.screen

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HealthSyncGuideTest {
    @Test
    fun `三星小米同步引导存在`() {
        val src = File("src/main/java/com/qingji/app/ui/screen/health/HealthDataCenterScreen.kt").readText()
        assertTrue(src.contains("三星健康 / 小米运动健康怎么同步"))
        assertTrue(src.contains("Health Connect"))
    }
}

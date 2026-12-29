package com.qingji.app.ui

import com.qingji.app.ui.screen.fastingMinuteOfDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 断食开始时间滚轮弹层回归：回写取模、派生可进食时间、pending 暂存口径。 */
class FastingStartTimePickerTest {

    @Test
    fun minuteOfDayWrapsAcrossMidnight() {
        assertEquals(8 * 60 + 10, fastingMinuteOfDay(8, 10))
        assertEquals(8 * 60 + 13, fastingMinuteOfDay(8, 13))
        assertEquals(0, fastingMinuteOfDay(24, 0))
        assertEquals(23 * 60 + 59, fastingMinuteOfDay(-1, -1))
    }

    @Test
    fun derivedEatStartFollowsPlanHours() {
        // 断食开始 20:00 + 16 小时方案 → 可进食 12:00（与对话框派生公式一致）
        val endMinute = fastingMinuteOfDay(20, 0)
        assertEquals(12 * 60, (endMinute + 16 * 60) % 1440)
    }

    @Test
    fun dialogUsesPendingStateAndSharedWheel() {
        val src = listOf(
            File("app/src/main/java/com/qingji/app/ui/screen/FastingSettingsDialog.kt"),
            File("src/main/java/com/qingji/app/ui/screen/FastingSettingsDialog.kt")
        ).first { it.exists() }.readText()
        assertTrue(src.contains("showStartTimePicker"))
        assertTrue(src.contains("pendingHour"))
        assertTrue(src.contains("WheelTimePicker"))
        assertTrue(src.contains("AppDialog"))
        // 确认才写回，取消只关弹层
        assertTrue(src.contains("endMinute = fastingMinuteOfDay(pendingHour, pendingMinute)"))
        assertTrue(src.contains("onDismiss = { showStartTimePicker = false }"))
        // - / + 微调保留
        assertTrue(src.contains("endMinute - 30"))
        assertTrue(src.contains("endMinute + 30"))
    }
}

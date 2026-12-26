package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 单位设置一期：设置里一个「单位」入口进列表，重量 kg/斤/磅 + 每周开始周一/周日。 */
class SettingsUnitsTest {
    private fun read(path: String) = File(path).readText()
    private val screen = read("src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt")

    @Test
    fun unitEntryOpensListWithWeightAndWeekStart() {
        assertTrue(screen.contains("DialogKind.UNIT_LIST"))
        assertTrue(screen.contains("DialogKind.WEEK_START"))
        val list = screen.indexOf("DialogKind.UNIT_LIST ->")
        val listBlock = screen.substring(list, screen.indexOf("DialogKind.UNIT ->"))
        assertTrue(listBlock.contains("重量"))
        assertTrue(listBlock.contains("每周开始"))
        // 重量三选项、每周开始两选项，选完回列表页
        assertTrue(screen.contains("OptionItem(\"lb\""))
        assertTrue(screen.contains("OptionItem(\"jin\""))
        assertTrue(screen.contains("setWeekStartDay"))
        // 旧的单行「体重单位」入口已收进单位列表，不再平铺
        assertFalse(screen.contains("EntryRow(s(\"体重单位\")"))
    }

    @Test
    fun weekStartWiredToHomeDiaryCalendarsAndWeeklyStats() {
        val home = read("src/main/java/com/qingji/app/ui/screen/HomeSheets.kt")
        assertTrue(home.contains("WeekStart.weekStart(state.date"))
        val today = read("src/main/java/com/qingji/app/ui/screen/home/HomeTodayDataSheet.kt")
        assertTrue(today.contains("WeekStart.weekStart("))
        assertFalse(today.contains("DayOfWeek.MONDAY"))
        // 周历已并入进展页运动日记，周起始接线随之移到 ProgressCardRenderer
        val diary = read(
            "src/main/java/com/qingji/app/ui/screen/progress/ProgressCardRenderer.kt"
        )
        assertTrue(diary.contains("WeekStart.weekStart("))
        val calendar = read(
            "src/main/java/com/qingji/app/ui/screen/training/TrainingComponents.kt"
        )
        assertTrue(calendar.contains("WeekStart.leadingOffset("))
        assertTrue(calendar.contains("WeekStart.weekdayLongLabels("))
    }

    @Test
    fun weightUnitWiredToTrainingAndProfile() {
        val diary = read(
            "src/main/java/com/qingji/app/ui/screen/training/TrainingDiaryContent.kt"
        )
        assertTrue(diary.contains("WeightUnit.toDisplay"))
        assertFalse(diary.contains("kgToLb"))
        val profile = read("src/main/java/com/qingji/app/ui/screen/ProfileScreen.kt")
        assertTrue(profile.contains("WeightUnit.format(p.startWeight, settings.unit)"))
        assertTrue(profile.contains("WeightUnit.toKg("))
        val settingsVm = read(
            "src/main/java/com/qingji/app/ui/viewmodel/SettingsViewModel.kt"
        )
        assertTrue(settingsVm.contains("WorkoutDraftStore(context).setUnit(normalized)"))
    }
}

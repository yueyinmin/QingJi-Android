package com.qingji.app.ui

import com.qingji.app.ui.screen.home.HomeDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * QJ-HOME-UX-V2：双模式与今日数据的接线回归。
 *
 * 沿用项目惯例做静态源码断言（Compose 真机交互由人工验收覆盖，不用静态测试冒充）。
 */
class HomeDualModeTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val home by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt") }
    private val cards by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt") }
    private val sheet by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/home/HomeTodayDataSheet.kt") }
    private val settings by lazy { sourceOf("app/src/main/java/com/qingji/app/data/prefs/SettingsStore.kt") }
    private val trainingComponents by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/TrainingComponents.kt")
    }
    private val progressWeekCards by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/ProgressWeekCards.kt")
    }

    // ---------- 设置 ----------

    @Test
    fun `模式枚举只认 FULL 与 SIMPLE 且非法值回落 FULL`() {
        assertEquals(HomeDisplayMode.FULL, HomeDisplayMode.fromKey(null))
        assertEquals(HomeDisplayMode.FULL, HomeDisplayMode.fromKey(""))
        assertEquals(HomeDisplayMode.FULL, HomeDisplayMode.fromKey("GARBAGE"))
        assertEquals(HomeDisplayMode.SIMPLE, HomeDisplayMode.fromKey("SIMPLE"))
        assertEquals(HomeDisplayMode.FULL, HomeDisplayMode.fromKey("FULL"))
        assertEquals("完整模式", HomeDisplayMode.FULL.label)
        assertEquals("简洁模式", HomeDisplayMode.SIMPLE.label)
    }

    @Test
    fun `设置沿用 DataStore 且新用户默认 FULL`() {
        assertTrue(settings.contains("val HOME_DISPLAY_MODE = stringPreferencesKey(\"home_display_mode\")"))
        assertTrue(settings.contains("val homeDisplayMode: String = \"FULL\""))
        assertTrue(settings.contains("homeDisplayMode = p[SettingsKeys.HOME_DISPLAY_MODE]"))
        assertTrue(settings.contains("?.takeIf { it == \"FULL\" || it == \"SIMPLE\" } ?: \"FULL\""))
        // 不为这个开关引入 Room 迁移
        assertFalse(settings.contains("MIGRATION_27_28"))
    }

    // ---------- 两个保护点 ----------

    @Test
    fun `日历与日期状态管理原样保留`() {
        assertTrue(home.contains("DateStrip(state = state, onSelect = vm::selectDate)"))
        assertTrue(home.contains("showDatePicker = true"))
        assertTrue(home.contains("vm.backToToday()"))
        // 日历不在任何模式分支里
        val dateIndex = home.indexOf("DateStrip(state = state")
        val modeIndex = home.indexOf("if (displayMode ==")
        assertTrue(dateIndex > 0 && modeIndex > 0)
        assertTrue("日历调用不能在模式分支里", dateIndex < modeIndex)
    }

    @Test
    fun `今日剩余卡片内部不改 只在外层加一个点击回调`() {
        assertTrue(cards.contains("onOpenTodayData: () -> Unit = {}"))
        assertTrue(cards.contains("SectionCard(modifier = Modifier.clickable { onOpenTodayData() })"))
        // 内部原有交互仍在
        assertTrue(cards.contains("onClick = onCupClick"))
        assertTrue(cards.contains(".clickable { onOpenFasting() }"))
        // 卡片原有的热量计算没有换实现
        assertTrue(cards.contains("ExerciseCompensation.remainingWithBonus("))
        assertTrue(cards.contains("ExerciseCompensation.bonusKcal("))
        // 外层点击只有一处，没有把内部按钮改成弹窗入口
        val count = cards.split("onOpenTodayData()").size - 1
        assertEquals(1, count)
    }

    // ---------- 双模式 ----------

    @Test
    fun `两种模式共用同一个日历同一张今日剩余同一个弹窗`() {
        assertEquals(1, home.split("DateStrip(state = state").size - 1)
        assertEquals(1, home.split("TodaySummaryCard(").size - 1)
        assertEquals(1, home.split("HomeTodayDataSheet(").size - 1)
        assertTrue(home.contains("onOpenTodayData = { showTodayData = true }"))
    }

    @Test
    fun `模式只控制次要组件显示 核心记录入口不受影响`() {
        assertTrue(home.contains("if (displayMode == com.qingji.app.ui.screen.home.HomeDisplayMode.FULL)"))
        // 四餐、AI 管家、悬浮按钮都在模式分支之外
        val modeIndex = home.indexOf("if (displayMode ==")
        assertTrue(home.indexOf("MealRules.ALL.forEachIndexed") < modeIndex)
        assertTrue(home.indexOf("settings.showAiAnalysis") < modeIndex)
        assertTrue(home.indexOf("QuickActionColumn(") > modeIndex) // 悬浮按钮在分支之后，仍无条件渲染
        // 收纳的组件只在 FULL 分支内
        assertTrue(home.indexOf("TodayTrainingContent(") > modeIndex)
        assertTrue(home.indexOf("SleepSummaryCard(") > modeIndex)
        assertTrue(home.indexOf("SelfDisciplineQuickCard(") > modeIndex)
    }

    @Test
    fun `完整模式今日训练与运动消耗合并一张卡 简洁模式不渲染`() {
        val modeIndex = home.indexOf("if (displayMode ==")
        val fullEnd = home.indexOf("\n        }", modeIndex)
        val todayIndex = home.indexOf("TodayTrainingContent(")
        val cardIndex = home.indexOf("ExerciseWeekContent(")
        // 合并卡只在 FULL 分支内：一张 SectionCard，上半今日汇总、下半消耗切换
        assertTrue(todayIndex > modeIndex)
        assertTrue(cardIndex > todayIndex)
        assertTrue(cardIndex < fullEnd)
        assertTrue(home.contains("embedded = true"))
        // 首页不再单独渲染两张旧卡
        assertFalse(home.contains("ExerciseWeekCard("))
        assertFalse(home.contains("TodayTrainingCard("))
        assertTrue(home.contains("list = exerciseMonth"))
        assertTrue(home.contains("ledger = exerciseLedger"))
        // SIMPLE 分支（模式判断之后、底部留白之前）没有合并卡
        val simpleBody = home.substring(fullEnd, home.indexOf("底部留白"))
        assertFalse(simpleBody.contains("ExerciseWeekContent("))
        assertFalse(simpleBody.contains("TodayTrainingContent("))
    }

    @Test
    fun `今日训练单卡单入口 汇总不重复`() {
        // 头部不再复述「今天已练 N 次 · M 分钟」，也不再折叠藏安排
        assertFalse(trainingComponents.contains("今天已练"))
        assertFalse(trainingComponents.contains("training_expand_arrow"))
        // 嵌入态不再给第二个「+ 记一次」入口，且默认落在今日与卡题一致
        assertTrue(progressWeekCards.contains("if (!embedded)"))
        assertTrue(progressWeekCards.contains("if (embedded) ExerciseRangeCalculator.RANGE_DAY"))
        // 首页卡内不再用分隔线把上下两半切成两个区块
        assertFalse(home.contains("background(DividerColor)"))
    }

    // ---------- 今日数据与日期一致性 ----------

    @Test
    fun `弹窗日期来自首页选中日期 不使用系统当天`() {
        assertTrue(home.contains("selectedDate = state.date"))
        assertFalse(sheet.contains("LocalDate.now()"))
        assertTrue(sheet.contains("fullDateLabel(selectedDate)"))
        assertTrue(sheet.contains("weekStart = selectedDate.with(java.time.DayOfWeek.MONDAY)"))
    }

    @Test
    fun `八组数据都在弹窗中且复用现有计算结果`() {
        listOf(
            "热量预算", "营养素", "饮水", "今日运动", "睡眠", "体重", "训练计划与完成", "本周统计"
        ).forEach { assertTrue("缺少分区 $it", sheet.contains(it)) }
        assertTrue(sheet.contains("ExerciseCompensation.remainingWithBonus("))
        assertTrue(sheet.contains("weightVm.latest()"))
        assertTrue(sheet.contains("DataRow(s(\"记录日期\"), w.date.toString()"))
        assertTrue(sheet.contains("所选日期没有体重记录，上方为最近一次"))
    }

    @Test
    fun `训练计划与实际完成明确区分 不重复统计运动`() {
        assertTrue(sheet.contains("计划不计入完成量"))
        assertTrue(sheet.contains("ExerciseThreeSourceDeduplicator.dedupe("))
        assertTrue(sheet.contains("三源去重：折叠"))
        assertTrue(sheet.contains("dedupedExercise.forEach"))
    }

    @Test
    fun `弹窗使用项目主题 Token 不写死白色容器`() {
        assertTrue(sheet.contains("AppBottomSheet("))
        assertTrue(sheet.contains("SectionCard {"))
        assertTrue(sheet.contains("ThinProgressBar("))
        assertFalse(sheet.contains("Color.White"))
        assertFalse(sheet.contains("background(Color("))
    }
}

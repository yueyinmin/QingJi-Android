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
        // v1.5.7 日期入口改点日期进月历照片墙页，不再开旧下拉选日面板
        assertTrue(home.contains(".pressable { onOpenFoodCalendar() }"))
        assertFalse(home.contains("showDatePicker = true"))
        assertTrue(home.contains("vm.backToToday()"))
        // 日历不在任何模式分支里
        val dateIndex = home.indexOf("DateStrip(state = state")
        val modeIndex = home.indexOf("if (displayMode ==")
        assertTrue(dateIndex > 0 && modeIndex > 0)
        assertTrue("日历调用不能在模式分支里", dateIndex < modeIndex)
    }

    @Test
    fun `三卡拆分后热量营养素卡外层点击开今日数据 计算不换实现`() {
        // 2026-12-21 首页重排第一版：热量/营养素/水杯分三卡，
        // 热量卡与营养素卡外层点击开今日数据，水杯卡点开喝水菜单
        assertTrue(cards.contains("onOpenTodayData: () -> Unit = {}"))
        assertTrue(cards.contains("SectionCard(modifier = Modifier.guideAnchor(\"home_remaining\"), contentPadding = com.qingji.app.ui.theme.Dimens.CardPadding, onClick = { onOpenTodayData() }, containerColor = HomeCardWhite)"))
        // 内部原有交互仍在
        assertTrue(cards.contains("onClick = { onCupClick() }"))
        // 轻断食条 2026-12-22 改走共用胶囊组件，入口仍是 onOpenFasting
        assertTrue(cards.contains("QingJiCapsuleButton("))
        assertTrue(cards.contains("onClick = onOpenFasting"))
        // 轻断食胶囊走共用件的卡内形态：底色直接用三态半透明语义色调
        // （断食中橙/进食中绿 alpha 0.12、未开始全透明），flatInCard 去投影、
        // 描边同色系，让卡面透出来；不再把底色 alpha 强改成卡片同档的
        // 近实心遮罩（旧 streakBg.copy(alpha = CardWhite.alpha) 已下线）
        assertTrue(cards.contains("backgroundColor = streakBg"))
        assertTrue(cards.contains("flatInCard = true"))
        assertTrue(cards.contains("WarnOrange.copy(alpha = 0.12f)"))
        assertTrue(cards.contains("QingJiGreen.copy(alpha = 0.12f)"))
        assertFalse(cards.contains("streakBg.copy(alpha = CardWhite.alpha)"))
        // 卡片原有的热量计算没有换实现
        assertTrue(cards.contains("ExerciseCompensation.remainingWithBonus("))
        assertTrue(cards.contains("ExerciseCompensation.bonusKcal("))
        // 今日数据入口两处（热量卡 + 营养素卡），没有把内部按钮改成弹窗入口
        val count = cards.split("onOpenTodayData()").size - 1
        assertEquals(2, count)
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
        assertTrue(home.indexOf("ExerciseWeekCard(") > modeIndex)
        assertTrue(home.indexOf("SleepSummaryCard(") > modeIndex)
        assertTrue(home.indexOf("SelfDisciplineQuickCard(") > modeIndex)
    }

    @Test
    fun `完整模式恢复合并前近7天运动消耗卡 简洁模式不渲染`() {
        val modeIndex = home.indexOf("if (displayMode ==")
        val fullEnd = home.indexOf("\n        }", modeIndex)
        val cardIndex = home.indexOf("ExerciseWeekCard(")
        // 独立运动消耗卡只在 FULL 分支内，默认近7天（非嵌入态）
        assertTrue(cardIndex > modeIndex)
        assertTrue(cardIndex < fullEnd)
        assertFalse(home.contains("embedded = true"))
        // 今日训练合并卡已去掉，首页不再渲染它
        assertFalse(home.contains("TodayTrainingContent("))
        assertFalse(home.contains("TodayTrainingCard("))
        assertTrue(home.contains("list = exerciseMonth"))
        assertTrue(home.contains("ledger = exerciseLedger"))
        // SIMPLE 分支（模式判断之后、底部留白之前）没有运动消耗卡
        val simpleBody = home.substring(fullEnd, home.indexOf("底部留白"))
        assertFalse(simpleBody.contains("ExerciseWeekCard("))
        assertFalse(simpleBody.contains("TodayTrainingContent("))
    }

    @Test
    fun `运动消耗卡默认近7天 明细图标染色可见`() {
        // 非嵌入态默认近7天、标题带范围名、保留「+ 记一次」入口
        assertTrue(progressWeekCards.contains("else ExerciseRangeCalculator.RANGE_WEEK"))
        assertTrue(progressWeekCards.contains("s(ledgerSummary.label)"))
        assertTrue(progressWeekCards.contains("s(\"+ 记一次\")"))
        // 白线透明底线稿必须染色，否则在白卡上看不见（深蹲行图标消失）
        assertTrue(progressWeekCards.contains(
            "colorFilter = ColorFilter.tint(QingJiGreenDark, BlendMode.SrcIn)"))
    }

    // ---------- 今日数据与日期一致性 ----------

    @Test
    fun `弹窗日期来自首页选中日期 不使用系统当天`() {
        assertTrue(home.contains("selectedDate = state.date"))
        assertFalse(sheet.contains("LocalDate.now()"))
        assertTrue(sheet.contains("fullDateLabel(selectedDate)"))
        assertTrue(sheet.contains("WeekStart.weekStart("))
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

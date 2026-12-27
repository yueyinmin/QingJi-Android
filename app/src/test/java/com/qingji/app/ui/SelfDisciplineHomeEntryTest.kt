package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首页「今日自律」入口：查看全部进全部目标列表（可暂停/删除任意目标，
 * 如管理个人行为），不进单目标 Dashboard；已暂停目标不在首页占位。
 */
class SelfDisciplineHomeEntryTest {

    private fun sourceOf(relative: String): String {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: throw AssertionError("找不到 $relative")
        }
        throw AssertionError("向上 6 层仍找不到 $relative")
    }

    @Test
    fun viewAllOpensGoalsListNotDashboard() {
        val root = sourceOf(
            "app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt"
        )
        val homeBlock = root
            .substringAfter("recentSleepNights = recentSleepNights,")
            .substringBefore("onSelfDisciplineCheckin")
        assertTrue(
            "首页查看全部应进目标列表",
            homeBlock.contains("onOpenSelfDiscipline = { navController.navigate(QingJiRoutes.SelfDisciplineGoals) }")
        )
    }

    @Test
    fun pausedGoalsHiddenOnHome() {
        val card = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/HomeSelfDisciplineCards.kt"
        )
        assertTrue("首页只展示启用中的目标", card.contains("goals.filter { it.isEnabled }"))
        assertTrue("渲染应走过滤后的列表", card.contains("enabledGoals.forEach"))
    }

    @Test
    fun goalsListSupportsPauseAndDelete() {
        val goals = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/selfdiscipline/SelfDisciplineGoalsScreen.kt"
        )
        // v1.5.8 Goal 状态机：暂停/恢复/完成/放弃统一走 transitionGoalState
        assertTrue("目标列表应可暂停/恢复", goals.contains("vm.transitionGoalState"))
        assertTrue("目标列表应可标记完成", goals.contains("GoalState.COMPLETED"))
        assertTrue("目标列表应可放弃", goals.contains("GoalState.ABANDONED"))
        assertTrue("目标列表应可删除", goals.contains("vm.deleteGoal"))
    }

    @Test
    fun regretKitUnifiedAndNoShortcutGrid() {
        val dashboard = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/selfdiscipline/SelfDisciplineDashboardScreen.kt"
        )
        assertFalse("详情页不应再堆快捷功能格", dashboard.contains("快捷功能"))
        assertTrue("详情页应有后悔药入口", dashboard.contains("后悔药"))
        val goals = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/selfdiscipline/SelfDisciplineGoalsScreen.kt"
        )
        assertTrue("每个目标应可单独进后悔药", goals.contains("onRegret"))
        assertTrue("每个目标应可单独打卡", goals.contains("onCheckin"))
    }

    @Test
    fun regretSheetCopingSectionOnlyOnce() {
        val urge = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/selfdiscipline/SelfDisciplineUrgeScreen.kt"
        )
        assertEquals(
            "应对方式区块只能出现一次",
            1,
            urge.split("采取的应对方式").size - 1
        )
        assertFalse(
            "后悔药表单不应再套高度上限内滚动（残影重复）",
            urge.contains("heightIn(max = 520.dp)")
        )
    }
}

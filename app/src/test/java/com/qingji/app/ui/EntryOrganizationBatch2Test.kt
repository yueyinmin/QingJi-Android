package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 入口整理批次 2 回归（2026-12-20，mulin 批准中档）：
 * 1. 「我的」训练管理 8 行收成一行「训练中心」二级页，8 入口全保留可达；
 * 2. 生理周期挪出工具页（工具页只留四个计算器），落「我的 → 健康」组，
 *    设置 → 饮食与健康留路标行、设置搜索「经期/月经」直达；
 * 3. 名字统一：记一笔与悬浮列除扫描食物/拍照识别（mulin 指定不动）外
 *    一一对应（以记一笔为准：记录喝水/记录体重），设置开关页同名；
 *    训练记录→训练日记、力训动作库→力量动作库；
 *    睡眠主名「睡眠记录」（页标题对齐入口），自律主名「自律管理」、
 *    食物库主名「食物库」入口页名已一致，查看类卡名（睡眠日记/昨晚睡眠/
 *    今日自律/标准食物库）是不同粒度保留。
 * 沿用项目惯例做静态源码断言，真机观感由人工验收覆盖。
 */
class EntryOrganizationBatch2Test {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val mine by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/MineScreen.kt") }
    private val center by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/TrainingCenterScreen.kt")
    }
    private val tools by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/ToolsScreen.kt") }
    private val root by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
    }
    private val dest by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/navigation/Destinations.kt")
    }
    private val settings by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt")
    }
    private val fab by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/components/QuickActionFab.kt")
    }
    private val sheet by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/AddRecordSheet.kt")
    }

    @Test
    fun `我的训练八行收成训练中心一行 八入口全保留`() {
        // 2026-12-22 改设置页同款就地展开下拉：我的页一行训练中心点开
        // 原地展开共用入口列表，不再跳二级页，旧 8 行不直接堆在我的页
        assertTrue(mine.contains("s(\"训练中心\")"))
        assertTrue(mine.contains("trainingExpanded"))
        assertTrue(mine.contains("TrainingCenterEntries"))
        assertFalse(mine.contains("onOpenTrainingCenter"))
        assertFalse(mine.contains("TrainingGroup"))
        assertFalse(mine.contains("s(\"训练记录\")"))
        assertFalse(mine.contains("s(\"力训动作库\")"))
        // 二级页 8 行齐全、名字统一后
        listOf(
            "训练日记", "开始训练", "我的训练计划", "力量动作库",
            "有氧动作库", "我的动作收藏", "我的自定义动作", "个人最佳"
        ).forEach { name ->
            assertTrue("训练中心缺 $name", center.contains("s(\"$name\")"))
        }
        assertEquals(8, center.split("SettingsRow(s(").size - 1)
        // 路由注册 + 全屏 + Root 接线 8 个去处不变
        assertTrue(dest.contains("const val TrainingCenter = \"training_center\""))
        assertTrue(dest.contains("TrainingCenter, TrainingActive"))
        assertTrue(root.contains("composable(QingJiRoutes.TrainingCenter)"))
        // 我的页展开的 8 个入口在 Root 各有去处（二级页路由保留可达）
        listOf(
            "onOpenTrainingHistory = { navController.navigate(QingJiRoutes.TrainingHistory) }",
            "onStartTraining = { navController.navigate(QingJiRoutes.TrainingActive) }",
            "onOpenPersonalBest = { navController.navigate(QingJiRoutes.PersonalBest) }"
        ).forEach { assertTrue("Root 缺接线 $it", root.contains(it)) }
    }

    @Test
    fun `生理周期挪出工具页 我的健康组与设置路标可达`() {
        // 工具页只留四个计算器
        assertFalse(tools.contains("title = \"生理周期\""))
        assertFalse(tools.contains("onOpenCycle"))
        listOf("卡路里换算", "1RM 计算器", "杠铃片计算器", "体脂率估算").forEach {
            assertTrue("工具页缺 $it", tools.contains(it))
        }
        // 我的 → 健康组一行生理周期
        assertTrue(mine.contains("GroupHeader(s(\"健康\"))"))
        assertTrue(mine.contains("s(\"生理周期\")"))
        assertTrue(root.contains("onOpenCycle = { navController.navigate(QingJiRoutes.Cycle) }"))
        // 设置路标行 + 搜索旧词直达
        assertTrue(settings.contains("EntryRow(s(\"生理周期\")"))
        assertTrue(settings.contains("PageRoute.CYCLE -> onOpenCycle()"))
        assertTrue(settings.contains("\"经期\""))
        assertTrue(settings.contains("\"月经\""))
    }

    @Test
    fun `记一笔与悬浮列名字一一对应 设置开关页同名`() {
        // 以记一笔为准的 12 项（扫描食物/拍照识别 mulin 指定不动，不在此列）
        val names = listOf(
            "语音输入", "文字录入", "扫条形码", "食物库", "记录喝水", "每日打卡",
            "睡眠记录", "AI 管家", "记录有氧", "开始训练", "记录体重", "记录心情"
        )
        names.forEach { name ->
            assertTrue("记一笔缺 $name", sheet.contains("s(\"$name\")"))
            assertTrue("悬浮列缺 $name", fab.contains("s(\"$name\")"))
            assertTrue("设置开关页缺 $name", settings.contains("s(\"$name\")"))
        }
        // 旧异名不再作为入口名出现（搜索关键词里的别名不算入口名）
        assertFalse(fab.contains("s(\"喝水\")"))
        assertFalse(fab.contains("s(\"记体重\")"))
        assertFalse(settings.contains("ToggleItem(s(\"喝水\")"))
        assertFalse(settings.contains("ToggleItem(s(\"记体重\")"))
        // 豁免项保持原样
        assertTrue(sheet.contains("s(\"扫描食物\")"))
        assertTrue(fab.contains("s(\"拍照识别\")"))
    }

    @Test
    fun `训练与睡眠页标题对齐入口名`() {
        val lib = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/training/TrainingLibraryScreens.kt"
        )
        assertTrue(lib.contains("s(\"力量动作库\")"))
        assertFalse(lib.contains("s(\"力训动作库\")"))
        val weight = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/record/WeightScreen.kt"
        )
        assertTrue(weight.contains("PageTopBar(title = s(\"记录体重\")"))
        val sleep = sourceOf("app/src/main/java/com/qingji/app/ui/screen/SleepScreen.kt")
        assertTrue(sleep.contains("title = s(\"睡眠记录\")"))
    }
}

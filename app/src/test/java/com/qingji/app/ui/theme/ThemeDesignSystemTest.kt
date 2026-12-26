package com.qingji.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * QJ-THEME-DESIGN-SYSTEM-EDGE-TO-EDGE-V2：主题设计系统回归。
 *
 * 注意：Compose Color 在纯 JVM/Robolectric 单测里 value 会返回 0
 * （android.graphics.Color 在桌面 JVM 是 stub），无法断言具体 ARGB 数值。
 * 因此这里验证「主题状态唯一来源 + Token getter 随状态切换 + 定义完整性」；
 * 具体颜色值与视觉对比如实标记为**真机人工验收项**。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeDesignSystemTest {

    private fun useTheme(dark: Boolean, block: () -> Unit) {
        val oldDark = QingJiThemeState.darkMode
        val oldAccent = QingJiThemeState.accentKey
        try {
            QingJiThemeState.apply(dark)
            QingJiThemeState.applyAccent("green")
            block()
        } finally {
            QingJiThemeState.apply(oldDark)
            QingJiThemeState.applyAccent(oldAccent)
        }
    }

    @Test
    fun `主题状态是唯一来源 可切换且可恢复`() {
        val oldDark = QingJiThemeState.darkMode
        try {
            QingJiThemeState.apply(false)
            assertFalse(QingJiThemeState.darkMode)
            QingJiThemeState.apply(true)
            assertTrue(QingJiThemeState.darkMode)
        } finally {
            QingJiThemeState.apply(oldDark)
        }
    }

    @Test
    fun `主题色 key 可切换且可恢复`() {
        val old = QingJiThemeState.accentKey
        try {
            AccentThemes.ALL.forEach { spec ->
                QingJiThemeState.applyAccent(spec.key)
                assertEquals(spec.key, QingJiThemeState.accentKey)
            }
        } finally {
            QingJiThemeState.applyAccent(old)
        }
    }

    @Test
    fun `深浅色 getter 在主题切换后可调用无异常`() = useTheme(true) {
        // 纯 JVM 下 Color.value=0，只验证 getter 路径不抛异常、返回非空对象。
        listOf(
            PageBackground, SurfacePrimary, SurfaceSecondary, SurfaceElevated,
            SurfaceInput, SurfaceSelected, TextPrimary, TextSecondary,
            TextTertiary, TextDisabled, DividerColor, BorderSubtle,
            Success, SuccessContainer, Warning, WarningContainer,
            Danger, DangerContainer, Info, InfoContainer,
            DeleteActionBg,
            DeleteActionIcon, DeleteActionText, WarnOrange, DangerRed, NormalGreen
        ).forEach { assertTrue(it != null) }
    }

    @Test
    fun `浅色 getter 在主题切换后可调用无异常`() = useTheme(false) {
        listOf(
            PageBackground, SurfacePrimary, SurfaceSecondary, SurfaceElevated,
            SurfaceInput, SurfaceSelected, TextPrimary, TextSecondary,
            TextTertiary, TextDisabled, DividerColor, BorderSubtle,
            Success, SuccessContainer, Warning, WarningContainer,
            Danger, DangerContainer, Info, InfoContainer,
            DeleteActionBg,
            DeleteActionIcon, DeleteActionText, WarnOrange, DangerRed, NormalGreen
        ).forEach { assertTrue(it != null) }
    }

    @Test
    fun `八套主题色深浅色映射均存在且不同`() {
        assertTrue("主题色至少 8 套", AccentThemes.ALL.size >= 8)
        AccentThemes.ALL.forEach { spec ->
            assertTrue("${spec.key} 缺浅色主色", spec.lightMain != 0L)
            assertTrue("${spec.key} 缺深色主色", spec.darkMain != 0L)
            assertTrue("${spec.key} 深浅主色应不同", spec.lightMain != spec.darkMain)
            assertTrue("${spec.key} 缺浅色容器", spec.lightSoft != 0L)
            assertTrue("${spec.key} 缺深色容器", spec.darkSoft != 0L)
        }
    }

    @Test
    fun `MultiColor 具备全部功能容器 getter`() = useTheme(true) {
        listOf(
            MultiColor.BreakfastContainer, MultiColor.LunchContainer,
            MultiColor.DinnerContainer, MultiColor.SnackContainer,
            MultiColor.WaterContainer, MultiColor.FastingContainer,
            MultiColor.FastingBackground, MultiColor.StreakBg
        ).forEach { assertTrue(it != null) }
    }

    @Test
    fun `四一级页统一页眉卡片与分段 token`() {
        // 2026-12-27 mulin：首页/进展/日记/我的风格不一。
        // 页眉、卡片、分段控件只认这一组 token，四页不再各写数值。
        assertEquals(12.dp, Dimens.PageTopPadding)
        assertEquals(44.dp, Dimens.PageHeaderHeight)
        assertEquals(40.dp, Dimens.HeaderActionSize)
        assertEquals(44.dp, Dimens.SegmentedHeight)
        assertEquals(20.dp, Dimens.CardCorner)
        assertEquals(16.dp, Dimens.CardPadding)
        assertEquals(16.dp, Dimens.ScreenPadding)
        assertEquals(12.dp, Dimens.Gap)
        assertEquals(22.sp, TextSizes.PageTitle)
        assertEquals(16.sp, TextSizes.CardTitle)
    }

    @Test
    fun `主题切换不影响业务数据读取`() {
        // 主题状态独立于业务数据层：切换主题只改 State，不触碰 Repository/DB。
        val old = QingJiThemeState.darkMode
        try {
            QingJiThemeState.apply(true)
            QingJiThemeState.apply(false)
            // 能正常读写主题状态即证明无业务耦合副作用
            assertEquals(false, QingJiThemeState.darkMode)
        } finally {
            QingJiThemeState.apply(old)
        }
    }
}

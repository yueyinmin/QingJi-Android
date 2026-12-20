package com.qingji.app.ui.theme

import androidx.compose.ui.graphics.Color
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自定义背景 + 纯黑 A 版（2026-12-20 mulin 选定）回归：
 * 深色画布纯黑、主字灰白不刺眼；设了背景图时全屏底透明、卡片半透明，
 * 局部芯片用的 PageBackground 仍不透明；设置入口与存储键齐全。
 */
class CustomBackgroundTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("app/src/main/java/$path"),
            File("src/main/java/$path")
        )
        return candidates.first { it.exists() }.readText()
    }

    @After
    fun reset() {
        QingJiThemeState.applyCardAlpha(0.92f)
        QingJiThemeState.applyCustomBackground(false)
        QingJiThemeState.apply(false)
        QingJiThemeState.applyAccent("green")
    }

    @Test
    fun `深色纯黑极暗卡片且主字主色压暗`() {
        val p = AccentThemes.palette("green", true)
        assertEquals(Color.Black, p.pageBackground)
        assertTrue(p.surface != Color.Black)
        assertTrue(
            maxOf(p.surface.red, p.surface.green, p.surface.blue) < 0.08f
        )
        assertTrue(
            maxOf(p.textPrimary.red, p.textPrimary.green, p.textPrimary.blue) in 0.80f..0.88f
        )
        // 松绿压暗到约 #4FA67F 一档，不再是亮绿 #4DBB9B。
        assertTrue(p.primary.green in 0.55f..0.70f)
        assertTrue(p.primary != Color(0xFF4DBB9B))
    }

    @Test
    fun `有自定义背景时全屏底透明卡片半透明局部底不透明`() {
        QingJiThemeState.apply(true)
        QingJiThemeState.applyAccent("green")
        QingJiThemeState.applyCustomBackground(false)
        assertEquals(1f, ScreenBackground.alpha, 0.001f)
        // 卡片透明度没设背景图也生效（默认 92），否则拖滑杆像没反应。
        assertEquals(0.92f, CardWhite.alpha, 0.01f)

        QingJiThemeState.applyCustomBackground(true)
        assertEquals(0f, ScreenBackground.alpha, 0.001f)
        assertEquals(0.92f, CardWhite.alpha, 0.01f) // Color alpha 按 8 位量化
        // 局部芯片/未选中底不能跟着透明，否则选中态看不出来。
        assertEquals(1f, PageBackground.alpha, 0.001f)
        // 首页顶部渐变有背景时整层去掉，不再压一条色带在图上。
        // 首页渐变 A 版：有背景图时留 32%→18%→透明，不一刀切全去掉。
        assertEquals(0.32f, GradientStart.alpha, 0.01f)
        assertEquals(0.18f, GradientMiddle.alpha, 0.01f)
        assertEquals(0f, GradientEnd.alpha, 0.001f)
    }

    @Test
    fun `卡片不透明度没设背景也生效且弹窗始终不透明`() {
        QingJiThemeState.apply(false)
        QingJiThemeState.applyAccent("green")
        QingJiThemeState.applyCardAlpha(0.6f)
        QingJiThemeState.applyCustomBackground(false)
        assertEquals(0.6f, CardWhite.alpha, 0.01f)
        QingJiThemeState.applyCustomBackground(true)
        assertEquals(0.6f, CardWhite.alpha, 0.01f)
        assertEquals(0.6f, SurfaceVariant.alpha, 0.01f)
        // 功能层不跟卡片透明度到底：浅色下限 88%，下层文字不透读。
        assertEquals(0.88f, SurfaceNavigation.alpha, 0.01f)
        assertEquals(0.88f, SurfaceFloating.alpha, 0.01f)
        // 弹窗/抽屉/菜单始终不透明，不透下面界面，卡片透明度不影响它们。
        assertEquals(1f, SurfaceDialog.alpha, 0.001f)
        assertEquals(1f, SurfaceSheet.alpha, 0.001f)
        assertEquals(1f, SurfaceElevated.alpha, 0.001f)
        QingJiThemeState.applyCardAlpha(0.4f)
        assertEquals(0.88f, SurfaceNavigation.alpha, 0.01f)
        QingJiThemeState.apply(true)
        assertEquals(0.92f, SurfaceNavigation.alpha, 0.01f)
        assertEquals(0.92f, SurfaceFloating.alpha, 0.01f)
        QingJiThemeState.apply(false)
        assertEquals(1f, SurfaceDialog.alpha, 0.001f)
        assertEquals(1f, SurfaceSheet.alpha, 0.001f)
        // 蒙版与背景深浅对齐：浅色 28%、深色纯黑 52%。
        QingJiThemeState.apply(false)
        assertEquals(0.28f, DialogScrim.alpha, 0.01f)
        QingJiThemeState.apply(true)
        assertEquals(0.52f, DialogScrim.alpha, 0.01f)
    }

    @Test
    fun `浅深双图双蒙版存储与设置入口齐全`() {
        val store = source("com/qingji/app/data/prefs/SettingsStore.kt")
        listOf(
            "background_light_file", "background_dark_file",
            "background_mask_light", "background_mask_dark"
        ).forEach { assertTrue("缺存储键 $it", store.contains(it)) }
        assertTrue(store.contains("backgroundMaskLight: Int = 58"))
        assertTrue(store.contains("backgroundMaskDark: Int = 78"))

        // 卡片不透明度浅/深各一份，默认 92 与原固定值一致。
        assertTrue(store.contains("background_card_light"))
        assertTrue(store.contains("background_card_dark"))
        assertTrue(store.contains("backgroundCardLight: Int = 92"))
        // 全局毛玻璃开关默认开，自定义背景页有开关行。
        assertTrue(store.contains("background_glass"))
        assertTrue(store.contains("backgroundGlass: Boolean = true"))
        assertTrue(store.contains("backgroundCardDark: Int = 92"))

        // 单独页复刻参考视频：大标题、浅/深 tab、预览卡、双滑杆、双钮。
        val page = source("com/qingji/app/ui/screen/settings/CustomBackgroundPage.kt")
        listOf(
            "浅色模式", "深色模式", "蒙版透明度", "卡片透明度",
            "移除图片", "更换图片", "Preview Text", "BACKGROUND_DIR"
        ).forEach { assertTrue("单独页缺 $it", page.contains(it)) }
        // 预览两卡全程不透明交叉换位（同参考视频）：半透明淡入会让后卡
        // 从前卡透出来，与日记页双 Tab 重叠残影同类，不许回来。
        assertTrue("预览卡不许半透明交叉", !page.contains("alpha = 0.55f"))
        // 参考视频动效：对角交叉飞（sin 弧线）+ 约 520ms + 预览区固定高。
        assertTrue("预览切换须对角弧线飞换位", page.contains("sin(PI * q)"))
        assertTrue("预览切换时长对标视频约 550ms", page.contains("tween(550"))
        assertTrue("预览区比例对标视频", page.contains(".height(412.dp)") && page.contains(".width(164.dp)"))
        assertTrue("自定义背景页须有全局毛玻璃开关", page.contains("全局毛玻璃"))
        // 我的页使用情况灰块跟卡片透明度，不许写死不透明 PageBackground。
        val mine = source("com/qingji/app/ui/screen/MineScreen.kt")
        assertTrue("我的页灰块须走 SurfaceVariant", mine.contains("background(SurfaceVariant)"))
        assertTrue("我的页灰块不许实心灰", !mine.contains("background(PageBackground)"))
        // 主题页只留入口行，不再内嵌选图卡和滑杆。
        val theme = source("com/qingji/app/ui/screen/SettingsReminderPages.kt")
        assertTrue(theme.contains("onOpenBackground"))
        assertTrue(!theme.contains("BackgroundPickCard"))

        // 搜索栏全 App 一个组件：八处入口都走 QingJiSearchBar，不自画。
        val searchBar = source("com/qingji/app/ui/components/QingJiSearchBar.kt")
        assertTrue(searchBar.contains("heightIn(min = 48.dp)"))
        assertTrue(searchBar.contains("SurfaceFloating"))
        listOf(
            "com/qingji/app/ui/screen/settings/SettingsDialogs.kt",
            "com/qingji/app/ui/screen/FoodLibrarySearchScreen.kt",
            "com/qingji/app/ui/screen/CustomFoodLibraryScreen.kt",
            "com/qingji/app/ui/screen/record/SearchFoodScreen.kt",
            "com/qingji/app/ui/screen/ExercisePickerScreen.kt",
            "com/qingji/app/ui/screen/training/TrainingLibraryScreens.kt",
            "com/qingji/app/ui/screen/training/AerobicLibraryScreen.kt",
            "com/qingji/app/ui/screen/training/CustomExerciseManageScreen.kt"
        ).forEach {
            assertTrue("$it 须用统一搜索栏", source(it).contains("QingJiSearchBar("))
        }
        // AI 输入栏走功能层底色，点空白收键盘回正。
        assertTrue(source("com/qingji/app/ui/screen/aichat/ChatComposer.kt").contains("background(SurfaceFloating)"))
        val aiChat = source("com/qingji/app/ui/screen/AiChatScreen.kt")
        assertTrue(aiChat.contains("focusManager.clearFocus()"))
        assertTrue(aiChat.contains("keyboardController?.hide()"))

        val layer = source("com/qingji/app/ui/components/CustomBackground.kt")
        assertTrue(layer.contains("CustomBackgroundLayer"))
        assertTrue(layer.contains("ContentScale.Crop"))

        val main = source("com/qingji/app/MainActivity.kt")
        assertTrue(main.contains("CustomBackgroundLayer(settings, bgDark)"))
    }

    @Test
    fun `全屏页面底统一走 ScreenBackground`() {
        val root = File("app/src/main/java").takeIf { it.exists() }
            ?: File("src/main/java")
        var screenCount = 0
        root.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            screenCount += text.split("background(ScreenBackground)").size - 1
            // fillMaxSize 直接铺 PageBackground 会把背景图整块盖住，不许回来；
            // 背景层本身铺 PageBackground 作底色是例外（图就画在它上面）。
            if (file.name == "CustomBackground.kt") return@forEach
            assertTrue(
                "${file.name} 全屏底仍用 PageBackground",
                !text.contains("fillMaxSize().background(PageBackground)") &&
                    !Regex("""fillMaxSize\(\)\s*\n\s*\.background\(PageBackground\)""")
                        .containsMatchIn(text)
            )
        }
        assertTrue("全屏底扫替换数量不足 $screenCount", screenCount >= 60)
    }
}

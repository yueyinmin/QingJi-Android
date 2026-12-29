package com.qingji.app.ui

import androidx.compose.ui.graphics.Color
import com.qingji.app.ui.components.iconTintForDark
import com.qingji.app.ui.theme.foodStickerSharedKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.pow

/**
 * v1.5.9 P2 界面/架构扫描断言：
 * 日级 morph 接线、箭头字符清零、Repository UI 层不直 new、
 * 全限定名 Color.White 背景绕过、图标深色提亮对比。
 */
class P2UiArchitectureTest {

    private fun mainRoot(): File = listOf(
        File("src/main/java/com/qingji/app"),
        File("app/src/main/java/com/qingji/app")
    ).firstOrNull { it.isDirectory }
        ?: throw AssertionError("找不到源码目录，扫描未执行")

    private fun read(rel: String): String = File(mainRoot(), rel).readText()

    @Test fun dayDetailMorphWiredWithDayNamespace() {
        // key 命名空间：day 与 home/calendar/receipt 互不串
        assertEquals("food-sticker-day-7", foodStickerSharedKey(7L, "day"))
        assertTrue(foodStickerSharedKey(7L, "day") != foodStickerSharedKey(7L, "home"))
        // 日级页 MealCard 挂 day 来源面
        assertTrue("sharedSource = \"day\"" in read("ui/screen/food/FoodDayDetailScreen.kt"))
        // MealCard 把 sharedSource 挂到贴纸缩略图
        assertTrue("foodStickerSharedElement(log.id, source = sharedSource)" in
            read("ui/screen/HomeCards.kt"))
        // 路由提供 AnimatedVisibilityScope（缺它 morph 挂不上、只剩 450ms 白等）
        val root = read("ui/navigation/QingJiAppRoot.kt")
        val dayRoute = root.substringAfter("route = QingJiRoutes.FoodDayDetail")
            .substringBefore("QingJiRoutes.FoodReceipt")
        assertTrue("LocalNavAnimatedVisibilityScope provides" in dayRoute)
        // 详情返回跟随当前选中（非固定 initial）
        assertTrue("foodStickerSharedElement(selected.id, source = sharedSource)" in
            read("ui/screen/MealDetailScreen.kt"))
    }

    @Test fun noArrowCharactersInUi() {
        val bad = mutableListOf<String>()
        mainRoot().walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                if (listOf("\"‹\"", "\"›\"", "\"◀\"", "\"▶\"").any { it in line }) {
                    bad.add("${f.name}:${i + 1}")
                }
            }
        }
        assertTrue("仍有字符箭头（应走 NavArrowButton/矢量 drawable）：$bad", bad.isEmpty())
        // 统一件触控区 44dp
        assertTrue(".size(44.dp)" in read("ui/components/NavArrowButton.kt"))
    }

    @Test fun uiLayerDoesNotInstantiateRepository() {
        val bad = mutableListOf<String>()
        listOf("ui/screen", "ui/navigation").forEach { dir ->
            File(mainRoot(), dir).walkTopDown().filter { it.extension == "kt" }.forEach { f ->
                f.readLines().forEachIndexed { i, line ->
                    if (Regex("""(QingJiRepository|DailyHealthRepository)\(""").containsMatchIn(line) &&
                        "getInstance" !in line
                    ) bad.add("${f.name}:${i + 1} ${line.trim()}")
                }
            }
        }
        assertTrue("UI 层直 new Repository（应走 getInstance 单例）：$bad", bad.isEmpty())
    }

    @Test fun noFullyQualifiedWhiteBackgroundBypass() {
        val bad = mutableListOf<String>()
        File(mainRoot(), "ui").walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                // 只拦白/黑容器绕过；Transparent 与语义色（如过敏原红）不在此列
                if ("background(androidx.compose.ui.graphics.Color.White" in line ||
                    "background(androidx.compose.ui.graphics.Color.Black" in line ||
                    "containerColor = androidx.compose.ui.graphics.Color.White" in line ||
                    "containerColor = androidx.compose.ui.graphics.Color.Black" in line
                ) bad.add("${f.name}:${i + 1}")
            }
        }
        assertTrue("全限定名 Color 背景绕过扫描：$bad", bad.isEmpty())
    }

    @Test fun progressPhotoDialogHasSystemBarsPadding() {
        assertTrue("systemBarsPadding()" in read("ui/components/ProgressPhotoGallery.kt"))
    }

    @Test fun iconTintBrightensInDarkAndImprovesContrast() {
        val blue = Color(0xFF528FE0)
        assertEquals(blue, iconTintForDark(blue, dark = false))
        val bright = iconTintForDark(blue, dark = true)
        // 深色卡底约 #0B0D0C：提亮后对比必须高于原色
        val bg = Color(0xFF0B0D0C)
        assertTrue(contrast(bright, bg) > contrast(blue, bg))
        assertTrue("提亮后对比 ${contrast(bright, bg)} 应 ≥3（图标）", contrast(bright, bg) >= 3.0)
        // FeatureIcon 走 onContainer、SettingIconBadge 走 iconTintForDark
        assertTrue("tint = tone.onContainer" in read("ui/components/UnifiedUi.kt"))
        assertTrue("iconTintForDark(color" in read("ui/screen/settings/SettingsDialogs.kt"))
    }

    private fun luminance(c: Color): Double {
        fun ch(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = maxOf(luminance(a), luminance(b)) to minOf(luminance(a), luminance(b))
        return (hi + 0.05) / (lo + 0.05)
    }
}

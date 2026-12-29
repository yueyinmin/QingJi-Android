package com.qingji.app.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * QJ-UI-THEME-VISUAL-REWORK-V1：固定白色背景回归扫描。
 *
 * 注意：不是禁止所有 Color.White —— 主色按钮上的白字属于允许的语义色。
 * 这里只拦「白色容器/背景」这一种会破坏深色模式的写法。
 */
class HardcodedWhiteBackgroundTest {

    private val forbidden = listOf(
        "background(Color.White",
        "background(android.graphics.Color.White",
        // v1.5.9 P2：全限定名绕过（BackupScreen 五处实证）
        "background(androidx.compose.ui.graphics.Color.White",
        "background(androidx.compose.ui.graphics.Color.Black",
        "containerColor = Color.White",
        "containerColor = androidx.compose.ui.graphics.Color.White",
        "focusedContainerColor = Color.White",
        "unfocusedContainerColor = Color.White",
        "disabledContainerColor = Color.White"
    )

    @Test
    fun `App 页面不得出现写死的白色容器`() {
        val root = listOf(
            File("src/main/java/com/qingji/app/ui"),
            File("app/src/main/java/com/qingji/app/ui")
        ).firstOrNull { it.exists() && it.isDirectory }
            ?: throw AssertionError("找不到 UI 源码目录，回归扫描未执行")

        val violations = mutableListOf<String>()
        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                file.readLines().forEachIndexed { index, line ->
                    if (forbidden.any { line.contains(it) }) {
                        violations.add("${file.name}:${index + 1} ${line.trim()}")
                    }
                }
            }

        assertTrue(
            "发现写死的白色容器，深色模式会出现突兀白块：\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `主题入口必须全部从 Palette 读取`() {
        val root = listOf(
            File("src/main/java/com/qingji/app/ui/theme/Color.kt"),
            File("app/src/main/java/com/qingji/app/ui/theme/Color.kt")
        ).firstOrNull { it.exists() }
            ?: throw AssertionError("找不到 Color.kt，回归扫描未执行")

        val text = root.readText()
        assertTrue("PageBackground 未走 Palette", "val PageBackground: Color get() = palette.pageBackground" in text)
        assertTrue("CardWhite 未走 Palette", "palette.surface" in text && "val CardWhite" in text)
        assertTrue("DividerColor 未走 Palette", "palette.divider.copy(alpha = dividerAlpha" in text)
        assertTrue("TextPrimary 未走 Palette", "val TextPrimary: Color get() = palette.textPrimary" in text)
    }
}

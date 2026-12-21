package com.qingji.app.ui.theme

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 弹窗实心回归（2026-12-21 mulin 定：弹窗不用玻璃材质，直接实心）。
 * 居中弹窗/底部弹窗/顶部下拉/下拉菜单容器不得用半透明色，
 * 裸 AlertDialog 必须显式传实心 containerColor，不靠主题默认。
 */
class DialogSolidSurfaceTest {

    private fun uiRoot(): File = listOf(
        File("src/main/java/com/qingji/app/ui"),
        File("app/src/main/java/com/qingji/app/ui")
    ).firstOrNull { it.exists() && it.isDirectory }
        ?: throw AssertionError("找不到 UI 源码目录，回归扫描未执行")

    @Test
    fun `弹窗容器不得用半透明卡片色`() {
        val forbidden = listOf(
            "containerColor = CardWhite",
            "containerColor = SurfaceVariant",
            "containerColor = SurfaceInput",
            "containerColor = SurfaceFloating",
            "containerColor = SurfaceNavigation"
        )
        val violations = mutableListOf<String>()
        // 只查弹窗类容器上下文（普通卡片 CardWhite 是内容层，不在此列）
        val openers = listOf("AlertDialog(", "ModalBottomSheet(", "DropdownMenu(", "AppDialog(", "AppBottomSheet(", "AppTopSheet(")
        uiRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val lines = file.readLines()
                lines.forEachIndexed { index, line ->
                    if (forbidden.any { line.contains(it) }) {
                        val context = lines.drop(maxOf(0, index - 14)).take(15).joinToString("\n")
                        if (openers.any { it in context }) {
                            violations.add("${file.name}:${index + 1} ${line.trim()}")
                        }
                    }
                }
            }
        assertTrue(
            "弹窗容器用了半透明色，弹窗须实心：\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `裸AlertDialog必须显式实心containerColor且实心token恒不透明`() {
        val violations = mutableListOf<String>()
        uiRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val lines = file.readLines()
                lines.forEachIndexed { index, line ->
                    if (Regex("""(?<!\w)AlertDialog\(""").containsMatchIn(line)) {
                        val block = lines.drop(index).take(14).joinToString("\n")
                        if ("containerColor" !in block) {
                            violations.add("${file.name}:${index + 1} 裸 AlertDialog 未传 containerColor")
                        }
                    }
                }
            }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())

        val color = listOf(
            File("src/main/java/com/qingji/app/ui/theme/Color.kt"),
            File("app/src/main/java/com/qingji/app/ui/theme/Color.kt")
        ).first { it.exists() }.readText()
        listOf("SurfaceElevated", "SurfaceDialog", "SurfaceSheet").forEach { token ->
            assertTrue(
                "$token 未强制 alpha=1",
                Regex("""val $token: Color get\(\) = palette\.\w+\.copy\(alpha = 1f\)""")
                    .containsMatchIn(color)
            )
        }
    }
}

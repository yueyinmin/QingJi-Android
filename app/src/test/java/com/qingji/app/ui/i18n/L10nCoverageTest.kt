package com.qingji.app.ui.i18n

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.9 界面 P1 防回潮：英文缺译与硬编码界面文案全仓扫描。
 *
 * 三条规则：
 * 1. 凡是传给 s()/sNow()/sStatic() 的中文 key（含 if/when 分支里的字面量），
 *    英文表必须有条目——缺了英文模式就会原样显示中文（本批实查曾缺 132 条）。
 * 2. UI 层不得直写中文 Text("…") / contentDescription = "…"，必须走 s()。
 * 3. 传键型参数（title/label/confirmText/hint 等，组件内部走 s(变量)）的
 *    中文 key 同样必须有英文条目，含 if/else 两分支。
 *
 * 白名单只允许明确例外并注明理由；用户输入、食物/动作库名不走这里
 * （双名展示见 FoodDisplayName/ExerciseDisplayName，自定义名原样）。
 */
class L10nCoverageTest {

    private fun mainJavaRoot(): File {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, "app/src/main/java")
            if (candidate.isDirectory) return candidate
            val direct = File(dir, "src/main/java")
            if (direct.isDirectory) return direct
            dir = dir.parentFile ?: error("找不到 app/src/main/java，user.dir=${System.getProperty("user.dir")}")
        }
        error("找不到 app/src/main/java")
    }

    private fun unescape(s: String): String =
        s.replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n")

    private fun enKeys(root: File): Set<String> {
        val l10n = File(root, "com/qingji/app/ui/i18n/L10n.kt").readText()
        return Regex(""""((?:[^"\\]|\\.)*)"\s+to\s+"""")
            .findAll(l10n).map { unescape(it.groupValues[1]) }.toSet()
    }

    private val cjk = Regex("[\\u4e00-\\u9fff]")
    private val literal = Regex(""""((?:[^"\\]|\\.)*)"""")

    @Test
    fun `s系列中文key必须有英文条目`() {
        val root = mainJavaRoot()
        val en = enKeys(root)
        val missing = sortedSetOf<String>()
        root.walkTopDown().filter { it.extension == "kt" && it.name != "L10n.kt" }.forEach { file ->
            val text = file.readText()
            Regex("""\b(?:s|sNow|sStatic)\s*\(""").findAll(text).forEach { m ->
                // 取平衡括号内的实参，覆盖 s(if (...) "甲" else "乙") 这类分支字面量
                var depth = 1
                var i = m.range.last + 1
                var inStr = false
                var esc = false
                while (i < text.length && depth > 0) {
                    val c = text[i]
                    if (inStr) {
                        if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
                    } else {
                        if (c == '"') inStr = true else if (c == '(') depth++ else if (c == ')') depth--
                    }
                    i++
                }
                val arg = text.substring(m.range.last + 1, (i - 1).coerceAtLeast(m.range.last + 1))
                literal.findAll(arg).forEach { lm ->
                    val key = unescape(lm.groupValues[1])
                    // 带 $ 插值的不是查表 key（拼装片段各自走 sNow），跳过
                    if (cjk.containsMatchIn(key) && '$' !in key && key !in en) {
                        missing += "${file.relativeTo(root).path}: $key"
                    }
                }
            }
        }
        assertTrue("英文表缺条目（英文模式会显示中文）:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    @Test
    fun `UI层不得直写中文Text与contentDescription`() {
        val root = mainJavaRoot()
        // 白名单（文件 -> 理由）：
        // ThemeGallery 是 DEBUG 主题画廊，不进正式界面文案口径；
        // ProfileScreen 昵称占位是示例昵称（用户数据示例），不翻译。
        val whitelist = setOf(
            "com/qingji/app/ui/debug/ThemeGallery.kt",
            "com/qingji/app/ui/screen/ProfileScreen.kt"
        )
        val direct = Regex("""(?:\bText\s*\(\s*(?:text\s*=\s*)?|contentDescription\s*=\s*)"((?:[^"\\]|\\.)*)"""")
        val violations = sortedSetOf<String>()
        File(root, "com/qingji/app/ui").walkTopDown()
            .filter { it.extension == "kt" && it.name != "L10n.kt" }
            .forEach { file ->
                val rel = file.relativeTo(root).path.replace(File.separatorChar, '/')
                if (rel in whitelist) return@forEach
                file.readLines().forEachIndexed { idx, line ->
                    if (line.trimStart().startsWith("//")) return@forEachIndexed
                    direct.findAll(line).forEach { m ->
                        val s = unescape(m.groupValues[1])
                        if (cjk.containsMatchIn(s)) violations += "$rel:${idx + 1}: $s"
                    }
                }
            }
        assertTrue("UI 直写中文文案（应走 s()）:\n" + violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun `传键型参数中文key必须有英文条目`() {
        val root = mainJavaRoot()
        val en = enKeys(root)
        // 组件内部 s(title)/s(label) 的传键模式：调用处写中文 key，表里必须有英文。
        val carrier = Regex(
            """\b(?:title|subtitle|label|confirmText|cancelText|message|hint|description|text|name)\s*=\s*(?:if\s*\([^)]*\)\s*)?"((?:[^"\\]|\\.)*)"(?:\s*else\s*"((?:[^"\\]|\\.)*)")?"""
        )
        val missing = sortedSetOf<String>()
        File(root, "com/qingji/app/ui").walkTopDown()
            .filter { it.extension == "kt" && it.name != "L10n.kt" }
            .forEach { file ->
                val rel = file.relativeTo(root).path.replace(File.separatorChar, '/')
                file.readLines().forEachIndexed { idx, line ->
                    if (line.trimStart().startsWith("//")) return@forEachIndexed
                    carrier.findAll(line).forEach { m ->
                        listOf(m.groupValues[1], m.groupValues[2]).forEach { raw ->
                            val key = unescape(raw)
                            if (key.isNotEmpty() && cjk.containsMatchIn(key) && '$' !in key && key !in en) {
                                missing += "$rel:${idx + 1}: $key"
                            }
                        }
                    }
                }
            }
        assertTrue("传键型参数缺英文条目:\n" + missing.joinToString("\n"), missing.isEmpty())
    }
}

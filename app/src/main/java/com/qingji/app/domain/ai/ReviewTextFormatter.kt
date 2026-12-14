package com.qingji.app.domain.ai

/** 复盘 AI 解读的一节：【标题】+ 正文行（要点已拆成独立行）。 */
data class ReviewSection(val title: String?, val lines: List<String>)

/**
 * 把模型输出的整段文本拆成可排版的节，供 AI 管家所有长文共用
 * （复盘、饮食解读、普通问答），不再只有饮食解读分节、其余一堵墙。
 *
 * 识别的标题：【综合评估】、Markdown 的 # 标题、独占一行的 **加粗标题**。
 * 识别的列表：①②③ 编号（行内也拆）、1. / 1、行首编号、- / • 项目符号。
 * 清理的噪音：--- 分隔线、Markdown 表格的竖线与分隔行、代码围栏。
 * 不改写任何数字与措辞，只做分段；行内 **加粗** 标记保留给 UI 渲染。
 * 无标题的普通文本原样一节返回。
 */
object ReviewTextFormatter {

    private val TITLE = Regex("【([^】]{1,20})】")
    private val NUMBERED = Regex("(?=[①②③④⑤⑥⑦⑧⑨⑩])")
    private val HEADING = Regex("^#{1,6}\\s+(.+)$")
    private val BOLD_TITLE = Regex("^\\*\\*([^*]{1,24})\\*\\*[:：]?$")
    private val BULLET = Regex("^[-*•·]\\s+(.+)$")
    // 点号编号必须带空格，避免把行首小数（如 85.0kg）误认成列表。
    private val ORDERED = Regex("^(\\d{1,2})(?:\\.\\s+|[、）)]\\s*)(.+)$")
    private val TABLE_SEP = Regex("^\\|?[\\s:|-]+\\|?$")

    fun parse(text: String): List<ReviewSection> {
        val trimmed = text.replace("\r\n", "\n").trim()
        if (trimmed.isEmpty()) return emptyList()
        val matches = TITLE.findAll(trimmed).toList()
        val raw = mutableListOf<ReviewSection>()
        if (matches.isEmpty()) {
            raw += ReviewSection(null, linesOf(trimmed))
        } else {
            val preamble = trimmed.substring(0, matches.first().range.first).trim()
            if (preamble.isNotEmpty()) raw += ReviewSection(null, linesOf(preamble))
            matches.forEachIndexed { i, m ->
                val start = m.range.last + 1
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else trimmed.length
                val body = trimmed.substring(start, end).trim()
                raw += ReviewSection(m.groupValues[1].trim(), linesOf(body))
            }
        }
        // 节内再按 Markdown / 加粗标题行切分，普通问答的长文也能分节。
        val sections = mutableListOf<ReviewSection>()
        raw.forEach { section ->
            var title = section.title
            var lines = mutableListOf<String>()
            fun flush() {
                if (title != null || lines.isNotEmpty()) {
                    sections += ReviewSection(title, lines.toList())
                }
                lines = mutableListOf()
            }
            section.lines.forEach { line ->
                val heading = headingOf(line)
                if (heading != null) {
                    flush()
                    title = heading
                } else {
                    lines += line
                }
            }
            flush()
        }
        return sections.filter { it.title != null || it.lines.isNotEmpty() }
    }

    private fun headingOf(line: String): String? {
        HEADING.matchEntire(line)?.let { return cleanInline(it.groupValues[1]) }
        BOLD_TITLE.matchEntire(line)?.let { return it.groupValues[1].trim().trimEnd('：', ':') }
        return null
    }

    private fun cleanInline(s: String): String =
        s.replace("**", "").replace("__", "").replace("`", "").trim().trimEnd('：', ':')

    private fun linesOf(body: String): List<String> =
        body.split('\n').flatMap { para ->
            val p = para.trim()
            when {
                p.isEmpty() -> emptyList()
                p.startsWith("```") -> emptyList()
                p in setOf("---", "***", "___") -> emptyList()
                // Markdown 表格：分隔行丢弃，数据行竖线改间隔点，不再满屏 |。
                p.startsWith("|") && TABLE_SEP.matches(p) -> emptyList()
                p.startsWith("|") -> listOf(
                    p.trim('|').split('|').map { it.trim() }
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                ).filter { it.isNotEmpty() }
                else -> p.split(NUMBERED).map { normalizeLine(it) }.filter { it.isNotEmpty() }
            }
        }

    private fun normalizeLine(raw: String): String {
        val line = raw.trim().trimEnd('；', ';').trim()
        if (line.isEmpty()) return line
        // 标题行原样保留，parse 的第二遍负责切节。
        if (headingOf(line) != null) return line
        BULLET.matchEntire(line)?.let { return "• " + it.groupValues[1].trim() }
        ORDERED.matchEntire(line)?.let {
            return "${it.groupValues[1]}. ${it.groupValues[2].trim()}"
        }
        return line
    }
}

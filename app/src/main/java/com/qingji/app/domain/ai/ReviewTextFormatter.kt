package com.qingji.app.domain.ai

/** 复盘 AI 解读的一节：【标题】+ 正文行（要点已拆成独立行）。 */
data class ReviewSection(val title: String?, val lines: List<String>)

/**
 * 把模型输出的整段解读拆成可排版的节：【综合评估】…【配餐】… 这类标题单独成节，
 * ①②③ 编号要点拆成独立行供 UI 渲染成列表。无标题的普通文本原样一节返回，
 * 不改写任何数字与措辞，只做分段。
 */
object ReviewTextFormatter {

    private val TITLE = Regex("【([^】]{1,20})】")
    private val NUMBERED = Regex("(?=[①②③④⑤⑥⑦⑧⑨⑩])")

    fun parse(text: String): List<ReviewSection> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        val matches = TITLE.findAll(trimmed).toList()
        if (matches.isEmpty()) return listOf(ReviewSection(null, linesOf(trimmed)))
        val sections = mutableListOf<ReviewSection>()
        val preamble = trimmed.substring(0, matches.first().range.first).trim()
        if (preamble.isNotEmpty()) sections += ReviewSection(null, linesOf(preamble))
        matches.forEachIndexed { i, m ->
            val start = m.range.last + 1
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else trimmed.length
            val body = trimmed.substring(start, end).trim()
            sections += ReviewSection(m.groupValues[1].trim(), linesOf(body))
        }
        return sections.filter { it.title != null || it.lines.isNotEmpty() }
    }

    private fun linesOf(body: String): List<String> =
        body.split('\n').flatMap { para ->
            val p = para.trim()
            if (p.isEmpty()) emptyList()
            else p.split(NUMBERED).map { it.trim().trimEnd('；', ';') }.filter { it.isNotEmpty() }
        }
}

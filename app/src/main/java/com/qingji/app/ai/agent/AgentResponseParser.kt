package com.qingji.app.ai.agent

import org.json.JSONArray
import org.json.JSONObject

/** 最终结果解析：只允许五类可信度标签，禁止把推断包装成事实。 */
class AgentResponseParser {

    fun parse(content: String, hasToolEvidence: Boolean): ParsedAgentReply {
        val warnings = mutableListOf<String>()
        val root = try {
            JSONObject(extractJsonBlock(content))
        } catch (e: Exception) {
            warnings.add("模型未按结构化 JSON 输出，已按普通文本展示")
            return ParsedAgentReply(
                answer = content.trim().ifBlank { "AI 没有给出内容" },
                conclusions = emptyList(),
                warnings = warnings,
                // W10：正文里带 proposals 却整体解析失败，提案是丢了不是没有，
                // 记原因供上层落可导出日志（只记原因码，不记正文/Key）。
                droppedProposalReasons = if (content.contains("\"proposals\""))
                    listOf("JSON_STRUCTURE_INVALID") else emptyList()
            )
        }

        val answer = root.optString("answer").trim()
        if (answer.isBlank()) warnings.add("模型未给出 answer")

        val conclusions = mutableListOf<AgentConclusion>()
        val array: JSONArray = root.optJSONArray("conclusions") ?: JSONArray()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val text = obj.optString("text").trim()
            if (text.isBlank()) continue

            val rawTrust = obj.optString("trust")
            var trust = TrustLabel.from(rawTrust)
            if (trust == null) {
                warnings.add("未知可信度标签：$rawTrust，已按 UNKNOWN 处理")
                trust = TrustLabel.UNKNOWN
            }

            if ((trust == TrustLabel.FACT || trust == TrustLabel.CALCULATED) && !hasToolEvidence) {
                warnings.add("没有工具证据，不能标为 $trust，已改为 UNKNOWN：$text")
                trust = TrustLabel.UNKNOWN
            }

            val dataRange = obj.optString("dataRange").trim().takeIf { it.isNotBlank() }
            if (dataRange == null) warnings.add("结论缺少数据时间范围：$text")

            conclusions.add(AgentConclusion(text, trust, dataRange))
        }

        val proposals = mutableListOf<StructuredProposal>()
        // W10：解析层丢弃逐条记原因码，此前 continue 静默吞掉，
        // 上层只看到 proposals=0，无从判断是模型没给还是被本地丢了。
        val dropped = mutableListOf<String>()
        val parr = root.optJSONArray("proposals") ?: JSONArray()
        for (i in 0 until parr.length()) {
            val o = parr.optJSONObject(i)
            if (o == null) { dropped += "NOT_OBJECT"; continue }
            val type = o.optString("type").trim()
            if (type != "FOOD_LOG_ADD") { dropped += "UNSUPPORTED_TYPE:" + type.filter { it.isLetterOrDigit() || it == '_' }.take(32); continue }
            val name = o.optString("foodName").trim()
            if (name.isBlank()) { dropped += "BLANK_FOOD_NAME"; continue }
            // 一菜一卡去重：同名同餐同份量同热量的完全重复只保留一张，防模型重复计入同一份食物；
            // 同名但份量不同视为两份，保留。
            val dup = proposals.any {
                it.foodName == name && it.mealType == o.optString("mealType").trim() &&
                    it.grams == o.optDouble("grams", 0.0) && it.kcal == o.optDouble("kcal", 0.0)
            }
            if (dup) { dropped += "EXACT_DUPLICATE"; continue }
            proposals.add(
                StructuredProposal(
                    type = type, foodName = name,
                    grams = o.optDouble("grams", 0.0),
                    kcal = o.optDouble("kcal", 0.0),
                    proteinG = o.optDouble("proteinG", 0.0),
                    carbG = o.optDouble("carbG", 0.0),
                    fatG = o.optDouble("fatG", 0.0),
                    mealType = o.optString("mealType").trim()
                )
            )
        }
        return ParsedAgentReply(
            answer = answer.ifBlank { content.trim().ifBlank { "AI 没有给出内容" } },
            conclusions = conclusions,
            warnings = warnings,
            proposals = proposals,
            droppedProposalReasons = dropped
        )
    }

    private fun extractJsonBlock(text: String): String {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw IllegalArgumentException("no json object")
        return text.substring(start, end + 1)
    }
}

data class ParsedAgentReply(
    val answer: String,
    val conclusions: List<AgentConclusion>,
    val warnings: List<String>,
    val proposals: List<StructuredProposal> = emptyList(),
    /** W10：解析层丢弃的结构化提案原因码（不含菜名/正文等用户内容）。 */
    val droppedProposalReasons: List<String> = emptyList()
)

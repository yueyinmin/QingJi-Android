package com.qingji.app.data.ai

import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.ai.rich.AiFoodAnalysisPayload
import com.qingji.app.data.ai.rich.AiFoodRecommendationItem
import com.qingji.app.data.ai.rich.AiFoodRecommendationPayload
import com.qingji.app.data.ai.rich.AiFoodGoalSnapshot
import com.qingji.app.data.ai.rich.AiFoodMealSnapshot
import com.qingji.app.data.ai.rich.AiFoodSnapshot
import com.qingji.app.data.ai.rich.AiFoodTotalsSnapshot
import com.qingji.app.data.ai.rich.AiRichMessageEncoder
import com.qingji.app.data.ai.rich.AiPlanProposalPayload
import com.qingji.app.data.ai.rich.AiRichMessageParser
import com.qingji.app.data.ai.rich.AiRichMessageType
import com.qingji.app.data.ai.rich.AiSystemPayload
import com.qingji.app.data.ai.rich.AiTextPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 阶段 C：解析器是纯 JVM 逻辑，用真实 org.json（见 app/build.gradle.kts 的 testImplementation）。 */
class AiRichMessageParserTest {

    @Test
    fun `TEXT envelope 解析成文本 payload`() {
        val parsed = AiRichMessageParser.parse(
            envelope("TEXT", """{"text":"今天热量稳定。"}""")
        )

        assertEquals(AiRichMessageParser.SCHEMA_VERSION, parsed.schemaVersion)
        assertEquals("m1", parsed.messageId)
        assertEquals(AiRichMessageType.TEXT, parsed.messageType)
        assertEquals(123L, parsed.createdAt)
        assertEquals(AiTextPayload("今天热量稳定。"), parsed.payload)
    }

    @Test
    fun `FOOD_ANALYSIS envelope 解析出标题和摘要`() {
        val parsed = AiRichMessageParser.parse(
            envelope(
                "FOOD_ANALYSIS",
                """{"title":"今日饮食复盘","summary":"热量约 1800 kcal，蛋白质达标。"}"""
            )
        )

        assertEquals(AiRichMessageType.FOOD_ANALYSIS, parsed.messageType)
        assertEquals(
            AiFoodAnalysisPayload("今日饮食复盘", "热量约 1800 kcal，蛋白质达标。"),
            parsed.payload
        )
    }

    @Test
    fun `PLAN_PROPOSAL envelope 解析出标题和摘要`() {
        val parsed = AiRichMessageParser.parse(
            envelope(
                "PLAN_PROPOSAL",
                """{"title":"下周训练计划","summary":"每周三次力量 + 两次有氧。"}"""
            )
        )

        assertEquals(AiRichMessageType.PLAN_PROPOSAL, parsed.messageType)
        assertEquals(
            AiPlanProposalPayload("下周训练计划", "每周三次力量 + 两次有氧。"),
            parsed.payload
        )
    }

    @Test
    fun `SYSTEM envelope 解析成系统提示 payload`() {
        val parsed = AiRichMessageParser.parse(
            envelope("SYSTEM", """{"text":"已根据今天的记录更新目标。"}""")
        )

        assertEquals(AiRichMessageType.SYSTEM, parsed.messageType)
        assertEquals(AiSystemPayload("已根据今天的记录更新目标。"), parsed.payload)
    }

    @Test
    fun `非法 JSON 降级为 TEXT 并保留原文`() {
        val raw = "{ 这不是 JSON"
        val parsed = AiRichMessageParser.parse(raw)

        assertEquals(AiRichMessageType.TEXT, parsed.messageType)
        assertEquals(AiTextPayload(raw), parsed.payload)
        assertEquals("", parsed.messageId)
    }

    @Test
    fun `JSON 数组也降级为 TEXT 不崩溃`() {
        val raw = "[1,2,3]"
        val parsed = AiRichMessageParser.parse(raw)

        assertEquals(AiRichMessageType.TEXT, parsed.messageType)
        assertEquals(AiTextPayload(raw), parsed.payload)
    }

    @Test
    fun `未知 messageType 降级为 TEXT 并保留原始 envelope`() {
        val raw = envelope("WEATHER_FORECAST", """{"text":"明天晴"}""")
        val parsed = AiRichMessageParser.parse(raw)

        assertEquals(AiRichMessageType.TEXT, parsed.messageType)
        assertEquals(AiTextPayload(raw), parsed.payload)
    }

    @Test
    fun `schemaVersion 不匹配降级为 TEXT 并保留原始 envelope`() {
        val raw = envelope("FOOD_ANALYSIS", """{"title":"标题","summary":"摘要"}""", version = 2)
        val parsed = AiRichMessageParser.parse(raw)

        assertEquals(AiRichMessageType.TEXT, parsed.messageType)
        assertEquals(AiTextPayload(raw), parsed.payload)
    }

    @Test
    fun `payload 缺失降级为 TEXT 并保留原始 envelope`() {
        val raw = """{"schemaVersion":1,"messageId":"m1","messageType":"SYSTEM","createdAt":123}"""
        val parsed = AiRichMessageParser.parse(raw)

        assertEquals(AiRichMessageType.TEXT, parsed.messageType)
        assertEquals(AiTextPayload(raw), parsed.payload)
    }

    @Test
    fun `旧 assistant_result 解析成 TEXT 富消息`() {
        val parsed = AiRichMessageParser.parse(
            """
            {"answer":"今天热量稳定。","conclusions":[{"text":"约 1800 kcal","trust":"FACT"}],"warnings":["数据来自本地"]}
            """.trimIndent()
        )

        assertEquals(AiRichMessageType.TEXT, parsed.messageType)
        assertEquals(AiTextPayload("今天热量稳定。"), parsed.payload)
        assertTrue(parsed.messageId.isEmpty())
    }

    @Test
    fun `messageType 大小写不同仍可识别`() {
        val parsed = AiRichMessageParser.parse(
            envelope("food_analysis", """{"title":"标题","summary":"摘要"}""")
        )

        assertEquals(AiRichMessageType.FOOD_ANALYSIS, parsed.messageType)
        assertEquals(AiFoodAnalysisPayload("标题", "摘要"), parsed.payload)
    }

    @Test
    fun `空字符串安全降级`() {
        val parsed = AiRichMessageParser.parse("")

        assertEquals(AiRichMessageType.TEXT, parsed.messageType)
        assertEquals(AiTextPayload(""), parsed.payload)
    }

    @Test
    fun `FOOD_ANALYSIS 完整卡片字段编码后往返一致`() {
        val payload = AiFoodAnalysisPayload(
            title = "2026-12-01 饮食复盘",
            summary = "共 3 道菜，合计 1500 千卡",
            dataDate = "2026-12-01",
            totals = AiFoodTotalsSnapshot(1500.0, 90.0, 180.0, 45.0, 3),
            goals = AiFoodGoalSnapshot(kcal = 1800.0, proteinG = 100.0),
            meals = listOf(
                AiFoodMealSnapshot(
                    mealType = "lunch",
                    label = "午餐",
                    kcal = 700.0,
                    itemCount = 2,
                    foods = listOf(AiFoodSnapshot("米饭", 150.0, 174.0, true))
                )
            ),
            localAdviceTitle = "蛋白质还差 10 g",
            localAdviceDetail = "可以补一份高蛋白食物",
            recommendedFoods = listOf("水煮鸡蛋", "鸡胸肉"),
            aiExplanation = "今天整体稳定。"
        )

        val parsed = AiRichMessageParser.parse(AiRichMessageEncoder.foodAnalysis("m2", 456L, payload))

        assertEquals(AiRichMessageType.FOOD_ANALYSIS, parsed.messageType)
        assertEquals("m2", parsed.messageId)
        assertEquals(456L, parsed.createdAt)
        assertEquals(payload, parsed.payload)
    }

    @Test
    fun `目标为 0 时解析成未设置而不是 0`() {
        val raw = envelope(
            "FOOD_ANALYSIS",
            """{"title":"复盘","summary":"","goals":{"kcal":0,"proteinG":0}}"""
        )

        val parsed = AiRichMessageParser.parse(raw)
        val payload = parsed.payload as AiFoodAnalysisPayload

        assertEquals(AiFoodGoalSnapshot(null, null, null, null), payload.goals)
    }

    private fun envelope(
        type: String,
        payload: String,
        id: String = "m1",
        createdAt: Long = 123L,
        version: Int = AiRichMessageParser.SCHEMA_VERSION
    ): String =
        """{"schemaVersion":$version,"messageId":"$id","messageType":"$type","createdAt":$createdAt,"payload":$payload}"""
    @Test
    fun `结构化食物推荐卡可编码并解析回真实条目`() {
        val payload = AiFoodRecommendationPayload(
            title = "按今天缺口推荐",
            dataDate = "2026-12-02",
            reason = "蛋白质略低",
            items = listOf(
                AiFoodRecommendationItem(
                    candidateId = "c1", name = "水煮鸡蛋", grams = 50.0,
                    kcal = 72.0, proteinG = 6.0, carbG = 1.0, fatG = 5.0,
                    reason = "补蛋白", suggestedMeal = "snack"
                )
            )
        )
        val encoded = AiRichMessageEncoder.foodRecommendation("m-rec", 456L, payload)
        val parsed = AiRichMessageParser.parse(encoded)
        assertEquals(AiRichMessageType.FOOD_RECOMMENDATION, parsed.messageType)
        val parsedPayload = parsed.payload as AiFoodRecommendationPayload
        assertEquals("2026-12-02", parsedPayload.dataDate)
        assertEquals(1, parsedPayload.items.size)
        assertEquals("水煮鸡蛋", parsedPayload.items[0].name)
        assertEquals(50.0, parsedPayload.items[0].grams, 0.01)
    }

    @Test
    fun `ACTION_CARD envelope round trip`() {
        val payload = AiActionCardPayload(
            actionType = "CUSTOM_FOOD_ADD", proposalId = "p1",
            title = "加入自定义食物库", summary = "虾仁滑蛋盖饭", status = "PENDING",
            payloadJson = """{"name":"虾仁滑蛋盖饭","kcalPer100g":160}"""
        )
        val parsed = AiRichMessageParser.parse(
            AiRichMessageEncoder.actionCard("m1", 1L, payload)
        )
        assertEquals(AiRichMessageType.ACTION_CARD, parsed.messageType)
        val card = parsed.payload as AiActionCardPayload
        assertEquals("CUSTOM_FOOD_ADD", card.actionType)
        assertEquals("p1", card.proposalId)
        assertTrue(card.payloadJson.contains("虾仁滑蛋盖饭"))
    }

}

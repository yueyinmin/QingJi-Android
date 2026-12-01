package com.qingji.app.data.ai

import com.qingji.app.data.ai.rich.AiFoodAnalysisPayload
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

    private fun envelope(
        type: String,
        payload: String,
        id: String = "m1",
        createdAt: Long = 123L,
        version: Int = AiRichMessageParser.SCHEMA_VERSION
    ): String =
        """{"schemaVersion":$version,"messageId":"$id","messageType":"$type","createdAt":$createdAt,"payload":$payload}"""
}

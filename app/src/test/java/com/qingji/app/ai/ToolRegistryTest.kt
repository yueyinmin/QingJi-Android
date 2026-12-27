package com.qingji.app.ai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** v1.5.8 工具注册表内部化：注册校验、目录、只读暴露与白名单。 */
class ToolRegistryTest {

    private fun tool(
        name: String,
        readOnly: Boolean = true,
        description: String = "$name 说明",
        schema: String = """{"type":"object","properties":{},"required":[]}"""
    ) = object : AiTool {
        override val name = name
        override val description = description
        override val parametersJson = schema
        override val readOnly = readOnly
        override suspend fun execute(argumentsJson: String) = """{"ok":true}"""
    }

    @Test
    fun registerAndCatalog_singleSourceOfTruth() {
        val registry = ToolRegistry().apply {
            register(tool("get_today_summary"))
            register(tool("get_weight_trend"))
        }
        val catalog = registry.catalog()
        assertEquals(listOf("get_today_summary", "get_weight_trend"), catalog.map { it.name })
        assertTrue(catalog.all { it.permission == ToolPermission.READ_ONLY })
        assertEquals(catalog.map { it.name }, registry.definitions().map { it.name })
    }

    @Test
    fun definitions_onlyReadOnlyAndWhitelistFiltered() {
        val registry = ToolRegistry().apply {
            register(tool("get_today_summary"))
            register(tool("write_food_log", readOnly = false))
        }
        // 写工具注册了也不暴露给模型
        assertEquals(listOf("get_today_summary"), registry.definitions().map { it.name })
        assertEquals(
            ToolPermission.WRITE_REQUIRES_CONFIRMATION,
            registry.catalog().first { it.name == "write_food_log" }.permission
        )
        // 白名单过滤
        assertTrue(registry.definitions(setOf("get_weight_trend")).isEmpty())
        assertEquals(
            listOf("get_today_summary"),
            registry.definitions(setOf("get_today_summary", "write_food_log"))
                .map { it.name }
        )
    }

    @Test
    fun register_rejectsDuplicateBadNameBlankDescriptionBadSchema() {
        val registry = ToolRegistry().apply { register(tool("get_today_summary")) }
        assertIllegalArgument { registry.register(tool("get_today_summary")) }
        assertIllegalArgument { ToolRegistry().register(tool("GetToday")) }
        assertIllegalArgument { ToolRegistry().register(tool("get-today")) }
        assertIllegalArgument {
            ToolRegistry().register(tool("get_x", description = "  "))
        }
        assertIllegalArgument {
            ToolRegistry().register(tool("get_x", schema = "not json"))
        }
        assertIllegalArgument {
            ToolRegistry().register(tool("get_x", schema = "[1,2]"))
        }
    }

    @Test
    fun register_rejectsPermissionMismatch() {
        val mismatched = object : AiTool {
            override val name = "write_food_log"
            override val description = "写饮食"
            override val parametersJson = "{}"
            override val readOnly = false
            override val permission = ToolPermission.READ_ONLY
            override suspend fun execute(argumentsJson: String) = "x"
        }
        assertIllegalArgument { ToolRegistry().register(mismatched) }
    }

    @Test
    fun executor_stillRejectsWriteToolByPermission() = runTest {
        val registry = ToolRegistry().apply {
            register(tool("write_food_log", readOnly = false))
        }
        val results = ToolExecutor(registry).execute(
            listOf(ToolRequest("a", "write_food_log", "{}"))
        )
        assertFalse(results[0].ok)
    }

    private fun assertIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }
}

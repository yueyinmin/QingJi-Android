package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** QJ-AI-FOOD-REFINE-V2：六类修订操作、字段保护、软追问与撤销索引。 */
class FoodRefinePatchV2Test {

    private fun item(
        id: String, name: String, grams: Double,
        kcal: Double = 200.0, protein: Double = 10.0, carb: Double = 20.0, fat: Double = 5.0,
        userEdited: Boolean = false, editedFields: Set<String> = emptySet()
    ) = RefineItem(id, name, grams, kcal, protein, carb, fat, userEdited, 0, 0.9,
        emptyList(), "", editedFields)

    private fun patch(json: String) = FoodRefinePatchParser.parse(json).getOrThrow()

    private fun apply(current: List<RefineItem>, json: String, overwrite: Boolean = false) =
        FoodRefinePatchApplier.apply(current, patch(json), 0, overwrite)

    private fun itemJson(id: String, name: String, grams: Double, kcal: Double? = null) = buildString {
        append("{\"clientId\":\"$id\",\"name\":\"$name\",\"grams\":$grams")
        if (kcal != null) append(",\"kcal\":$kcal,\"proteinG\":10,\"carbG\":12,\"fatG\":4,\"confidence\":0.65")
        append("}")
    }

    private fun envelope(patches: String, clarify: Boolean = false, advice: String = "") =
        """{"patchId":"v2","version":2,"baseRevision":0,"needClarify":$clarify,"clarification":"","advice":"$advice","patches":[$patches]}"""

    @Test
    fun `V2拆分一条成两条且各自独立`() {
        val source = item("c1", "酥肉蒸豆腐（配蘑菇）", 270.0, 320.0, 20.0, 30.0, 12.0)
        val json = envelope(
            """{"op":"SPLIT","sourceClientId":"c1","changeReason":"用户说上下是两道菜","items":[""" +
                itemJson("n1", "奥尔良烤鸡肉", 100.0, 165.0) + "," +
                itemJson("n2", "黑豆花煮蘑菇", 170.0, 120.0) + "]}"
        )
        val result = apply(listOf(source), json)
        assertTrue(result.applied)
        assertEquals(2, result.items.size)
        assertEquals("奥尔良烤鸡肉", result.items[0].name)
        assertEquals("黑豆花煮蘑菇", result.items[1].name)
        // 不采信 AI 营养：按来源密度本地重算（320/270×克数），总和守恒
        assertEquals(320.0 / 270.0 * 100.0, result.items[0].kcal, 1.0)
        assertEquals(320.0 / 270.0 * 170.0, result.items[1].kcal, 1.0)
        assertTrue(result.items.all { it.sourceClientIds.contains("c1") })
        assertTrue(result.items.none { it.clientId == "c1" })
        assertEquals("拆分", result.changes.first().kind)
        assertEquals(0, result.changes.first().operationIndex)
    }

    @Test
    fun `V2多条合并汇总营养并保留来源`() {
        val a = item("c1", "奥尔良鸡肉", 100.0, 165.0, 20.0, 5.0, 7.0)
        val b = item("c2", "鸡肉", 50.0, 82.5, 10.0, 2.5, 3.5)
        val json = envelope(
            """{"op":"MERGE","sourceClientIds":["c1","c2"],""" +
                """"items":[${itemJson("n1", "鸡肉", 150.0)}],"changeReason":"同一种鸡肉"}"""
        )
        val result = apply(listOf(a, b), json)
        assertTrue(result.applied)
        assertEquals(1, result.items.size)
        assertEquals(247.5, result.items[0].kcal, 0.05)
        assertEquals(30.0, result.items[0].proteinG, 0.05)
        assertEquals(listOf("c1", "c2"), result.items[0].sourceClientIds)
    }

    @Test
    fun `V2新增无本地依据跳过删除和改名可执行`() {
        // ADD 没有来源可本地重算、AI 营养不采信：跳过并明示，不编数落卡
        val eggJson = envelope(
            """{"op":"ADD","items":[{"clientId":"n1","name":"鸡蛋","grams":50,""" +
                """"kcal":72,"proteinG":6.3,"carbG":0.6,"fatG":5.0,"confidence":0.65}],"changeReason":"另外吃了鸡蛋"}"""
        )
        val added = apply(listOf(item("c1", "米饭", 150.0)), eggJson)
        assertEquals(1, added.items.size)
        assertTrue(added.skipped.isNotEmpty())

        val deleteJson = envelope("""{"clientId":"c1","op":"DELETE","changeReason":"删掉米饭"}""")
        val deleted = apply(
            listOf(item("c1", "米饭", 150.0), item("n1", "鸡蛋", 50.0, 72.0, 6.0, 1.0, 5.0)),
            deleteJson
        )
        assertEquals(listOf("n1"), deleted.items.map { it.clientId })
        assertTrue(deleted.changes.first().removed)

        val updateJson = envelope(
            """{"clientId":"n1","op":"UPDATE","targetField":"name","value":"水煮蛋","changeReason":"改名"}"""
        )
        val renamed = apply(deleted.items, updateJson)
        assertEquals("水煮蛋", renamed.items[0].name)
        assertEquals(72.0, renamed.items[0].kcal, 0.05)
    }

    @Test
    fun `精修补丁含肉菜低密度数值过护栏`() {
        // 精修此前直接采信模型数值：冬瓜炒鸭肉150g/18千卡也能落卡。
        val json = envelope(
            """{"op":"ADD","items":[{"clientId":"n1","name":"冬瓜炒鸭肉","grams":150,"kcal":18,"proteinG":0.6,"carbG":3.9,"fatG":0.3}],"changeReason":"鸭肉较多"}"""
        )
        val result = apply(listOf(item("c1", "米饭", 150.0)), json)
        // ADD 不采信 AI 低密度数值、无本地依据直接跳过，不落卡
        assertTrue(result.items.none { it.name == "冬瓜炒鸭肉" })
        assertTrue(result.skipped.isNotEmpty())
    }

    @Test
    fun `V2软追问不阻断明确补丁`() {
        val source = item("c1", "牛奶", 250.0)
        val json = envelope(
            """{"clientId":"c1","op":"SCALE","originalValue":"250","value":"0.5","changeReason":"半杯"}""",
            clarify = true,
            advice = "份量是估计的，请核对"
        )
        val result = apply(listOf(source), json)
        assertTrue(result.applied)
        assertFalse(result.needClarify)
        assertEquals(125.0, result.items[0].grams, 0.05)
        assertEquals("份量是估计的，请核对", result.advice)
    }

    @Test
    fun `字段级手动修改默认不被覆盖`() {
        val source = item("c1", "牛奶", 250.0, userEdited = true, editedFields = setOf("name"))
        val json = envelope(
            """{"clientId":"c1","op":"UPDATE","targetField":"name","value":"燕麦奶","changeReason":"改名"}"""
        )
        val blocked = apply(listOf(source), json)
        assertFalse(blocked.applied)
        assertEquals("牛奶", blocked.items[0].name)

        val confirmed = apply(listOf(source), json, overwrite = true)
        assertEquals("燕麦奶", confirmed.items[0].name)
    }

    @Test
    fun `重复clientId拒绝应用`() {
        val json = envelope(
            """{"op":"SPLIT","sourceClientId":"c1","items":[""" +
                itemJson("c1", "鸡肉", 100.0) + "," + itemJson("n2", "豆腐", 100.0) + "]}"
        )
        val result = apply(listOf(item("c1", "原菜", 200.0)), json)
        assertTrue(result.items.size == 1)
        assertTrue(result.changes.isEmpty())
        assertTrue(result.skipped.isNotEmpty())
    }

    @Test
    fun `非法营养值被拦截`() {
        val json = envelope(
            """{"op":"ADD","items":[{"clientId":"n1","name":"异常","grams":100,"kcal":99999,"proteinG":10,"carbG":10,"fatG":5}]}"""
        )
        val result = apply(listOf(item("c1", "米饭", 100.0)), json)
        assertFalse(result.applied)
        assertEquals(1, result.items.size)
    }

    @Test
    fun `连续修订基于最新列表且保留撤销索引`() {
        var current = listOf(item("c1", "牛奶", 250.0))
        val scale = envelope("""{"clientId":"c1","op":"SCALE","originalValue":"250","value":"0.5","changeReason":"半杯"}""")
        current = apply(current, scale).items
        val add = envelope("""{"op":"ADD","items":[${itemJson("n1", "鸡蛋", 50.0, 72.0)}],"changeReason":"加鸡蛋"}""")
        val second = apply(current, add)
        // ADD 无本地依据跳过，只保留缩放后的牛奶
        assertEquals(1, second.items.size)
        assertEquals(125.0, second.items[0].grams, 0.05)
        assertEquals("鸡蛋", second.items[1].name)
        assertEquals(0, second.changes.first().operationIndex)
    }
    @Test
    fun `修订协议读取taskId与revisionId`() {
        val json = """{"patchId":"p-old","taskId":"task-9","revisionId":"rev-9","baseRevision":0,"needClarify":false,"patches":[]}"""
        val parsed = FoodRefinePatchParser.parse(json).getOrThrow()
        assertEquals("task-9", parsed.taskId)
        assertEquals("rev-9", parsed.revisionId)
    }

}

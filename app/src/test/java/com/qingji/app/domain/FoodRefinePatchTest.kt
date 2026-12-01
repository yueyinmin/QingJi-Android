package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自然语言补充修正的补丁解析 / 应用（纯函数，无 Android 依赖）。
 *
 * 重点证明四件事：
 * 1. AI 只说「怎么改」，营养数值一律本地重算，AI 偷偷多给的营养字段也不采信；
 * 2. 安全策略挡得住歧义、版本过期、错误 clientId、非法比例、用户已手动改过的条目；
 * 3. 补丁只动被点名的条目，其余原样保留；
 * 4. 应用后保存闸门仍然按当前数值重新校验，不自洽的数据照样存不进去。
 */
class FoodRefinePatchTest {

    private fun item(
        id: String = "c1",
        name: String = "牛奶",
        grams: Double = 250.0,
        kcal: Double = 162.5,
        protein: Double = 7.5,
        carb: Double = 12.0,
        fat: Double = 8.5,
        userEdited: Boolean = false,
        revision: Int = 0
    ) = RefineItem(id, name, grams, kcal, protein, carb, fat, userEdited, revision)

    private fun opJson(
        clientId: String,
        op: String,
        field: String,
        original: String,
        value: String,
        reason: String,
        extra: String = ""
    ) = """{"clientId":"$clientId","op":"$op","targetField":"$field","originalValue":"$original","value":"$value","reason":"$reason"$extra}"""

    private fun patchJson(
        operations: String,
        baseRevision: Int = 0,
        needClarify: Boolean = false,
        clarification: String = ""
    ) = """{"patchId":"p1","baseRevision":$baseRevision,"needClarify":$needClarify,"clarification":"$clarification","patches":[$operations]}"""

    private fun applyJson(
        current: List<RefineItem>,
        json: String,
        expectedRevision: Int = 0,
        overwrite: Boolean = false
    ): FoodRefineApplyResult {
        val patch = FoodRefinePatchParser.parse(json).getOrThrow()
        return FoodRefinePatchApplier.apply(current, patch, expectedRevision, overwrite)
    }

    @Test
    fun `半杯牛奶按本地口径重算营养且不采信AI营养数值`() {
        val milk = item()
        // 第二个补丁故意带上 AI 不该返回的 kcal / protein_g：必须被无视。
        val json = patchJson(
            opJson("c1", "SCALE_QUANTITY", "grams", "250", "0.5", "用户说只喝了半杯牛奶") +
                "," + opJson(
                "c1", "RENAME", "name", "牛奶", "低脂牛奶", "用户说是低脂的",
                extra = ",\"kcal\":9999,\"protein_g\":999"
            )
        )

        val result = applyJson(listOf(milk), json)
        assertTrue(result.applied)
        assertEquals(125.0, result.items[0].grams, 0.05)
        assertEquals("低脂牛奶", result.items[0].name)
        // 热量按本地「每 100g 值 × 新克数」重算，不是 AI 写的 9999。
        assertEquals(milk.kcal * 0.5, result.items[0].kcal, 0.2)
        assertTrue(result.items[0].kcal < 200.0)
        assertEquals("用户说只喝了半杯牛奶", result.changes[0].reason)
    }

    @Test
    fun `明确减少某道菜只改被点名的条目`() {
        val rice = item("c1", "米饭", 150.0, 174.0, 3.9, 38.7, 0.3)
        val egg = item("c2", "番茄炒蛋", 250.0, 300.0, 18.0, 10.0, 20.0)
        val json = patchJson(
            opJson("c1", "SET_QUANTITY", "grams", "150", "80", "用户说米饭少吃点")
        )

        val result = applyJson(listOf(rice, egg), json)
        assertEquals(80.0, result.items[0].grams, 0.05)
        assertEquals(egg, result.items[1])
        assertEquals(1, result.changes.size)
        assertEquals(1, result.items[0].baseRevision)
        assertEquals(0, result.items[1].baseRevision)
    }

    @Test
    fun `多道菜歧义时原样退回不让AI猜`() {
        val current = listOf(item(), item("c2", "米饭", 150.0))
        val json = patchJson(
            operations = "",
            needClarify = true,
            clarification = "你刚才说的是牛奶还是米饭只吃了一半？"
        )

        val result = applyJson(current, json)
        assertTrue(result.needClarify)
        assertEquals("你刚才说的是牛奶还是米饭只吃了一半？", result.clarification)
        assertEquals(current, result.items)
        assertTrue(result.changes.isEmpty())
    }

    @Test
    fun `userEdited条目默认不覆盖明确确认后才应用`() {
        val edited = item(userEdited = true)
        val json = patchJson(
            opJson("c1", "SCALE_QUANTITY", "grams", "250", "0.5", "用户说只喝半杯")
        )

        val blocked = applyJson(listOf(edited), json)
        assertFalse(blocked.applied)
        assertEquals(edited, blocked.items[0])
        assertTrue(blocked.skipped[0].reason.contains("手动改过"))

        val confirmed = applyJson(listOf(edited), json, overwrite = true)
        assertTrue(confirmed.applied)
        assertEquals(125.0, confirmed.items[0].grams, 0.05)
        assertFalse(confirmed.items[0].userEdited)
        assertEquals(edited.baseRevision + 1, confirmed.items[0].baseRevision)
    }

    @Test
    fun `非法份量比例一律跳过`() {
        listOf("0", "-1", "20").forEach { bad ->
            val json = patchJson(
                opJson("c1", "SCALE_QUANTITY", "grams", "250", bad, "比例不合法")
            )
            val result = applyJson(listOf(item()), json)
            assertTrue("比例 $bad 应被跳过", result.changes.isEmpty())
            assertTrue(result.skipped.isNotEmpty())
            assertEquals(250.0, result.items[0].grams, 0.05)
        }
    }

    @Test
    fun `错误clientId被跳过且不影响其它条目`() {
        val json = patchJson(
            opJson("not-exist", "SET_QUANTITY", "grams", "150", "80", "改另一条")
        )
        val result = applyJson(listOf(item()), json)
        assertTrue(result.skipped[0].reason.contains("clientId"))
        assertTrue(result.changes.isEmpty())
        assertEquals(250.0, result.items[0].grams, 0.05)
    }

    @Test
    fun `baseRevision过期时整批拒绝`() {
        val json = patchJson(
            opJson("c1", "SCALE_QUANTITY", "grams", "250", "0.5", "半杯"),
            baseRevision = 0
        )
        val current = listOf(item(revision = 2))

        val result = applyJson(current, json, expectedRevision = 2)
        assertFalse(result.applied)
        assertTrue(result.rejectionReason.contains("版"))
        assertTrue(result.changes.isEmpty())
        assertEquals(current, result.items)
    }

    @Test
    fun `补丁应用后保存闸门仍按当前数值拦截不自洽数据`() {
        // 这条数据本来就对不上（20g / 180kcal，三宏量只反推 29kcal）。
        val suspect = RefineItem("c1", "饼干", 20.0, 180.0, 2.0, 3.0, 1.0)
        val result = applyJson(
            listOf(suspect),
            patchJson(opJson("c1", "RENAME", "name", "饼干", "苏打饼干", "用户说这是苏打饼干"))
        )
        val changed = result.items[0]
        val verdict = AiSaveGate.check(
            listOf(
                AiItemSnapshot(
                    changed.name, changed.grams, changed.kcal,
                    changed.proteinG, changed.carbG, changed.fatG
                )
            )
        )
        assertFalse(verdict.canSave)

        // 自洽的条目应用补丁后依旧放行，补丁本身不该误伤正常数据。
        val clean = item(name = "米饭", grams = 100.0, kcal = 200.0, protein = 10.0, carb = 20.0, fat = 5.0)
        val cleanResult = applyJson(
            listOf(clean),
            patchJson(opJson("c1", "RENAME", "name", "米饭", "白米饭", "改个叫法"))
        )
        val c = cleanResult.items[0]
        assertTrue(
            AiSaveGate.check(
                listOf(AiItemSnapshot(c.name, c.grams, c.kcal, c.proteinG, c.carbG, c.fatG))
            ).canSave
        )
    }
}

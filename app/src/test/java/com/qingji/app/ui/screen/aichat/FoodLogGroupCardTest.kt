package com.qingji.app.ui.screen.aichat

import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.ai.rich.AiRichMessageEnvelope
import com.qingji.app.data.ai.rich.AiRichMessageType
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.ui.screen.aichat.action.foodLogGroupTotals
import com.qingji.app.ui.screen.aichat.action.parseFoodLogGroupItem
import com.qingji.app.ui.viewmodel.ChatMessageUi
import com.qingji.app.ui.viewmodel.ChatRole
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class FoodLogGroupCardTest {

    private fun foodMessage(id: String, date: String, meal: String, kcal: Double): ChatMessageUi {
        val after = JSONObject()
            .put("date", date).put("mealType", meal).put("foodName", "菜$id")
            .put("grams", 100.0).put("kcal", kcal)
            .put("proteinG", 10.0).put("carbG", 20.0).put("fatG", 5.0)
        val proposal = AiProposalEntity(
            id = "p$id", proposalType = "FOOD_LOG_ADD", afterJson = after.toString(),
            status = "PENDING", createdAt = 0L, updatedAt = 0L
        )
        return ChatMessageUi(
            id = id, role = ChatRole.ASSISTANT, text = "",
            rich = AiRichMessageEnvelope(
                schemaVersion = 1, messageId = id,
                messageType = AiRichMessageType.ACTION_CARD, createdAt = 0L,
                payload = AiActionCardPayload(actionType = "FOOD_LOG_ADD", proposalId = "p$id")
            ),
            proposal = proposal
        )
    }

    @Test
    fun `同餐连续多菜合一组不同餐次不合`() {
        val messages = listOf(
            foodMessage("1", "2026-12-22", "dinner", 550.0),
            foodMessage("2", "2026-12-22", "dinner", 230.0),
            foodMessage("3", "2026-12-22", "lunch", 300.0),
            ChatMessageUi(id = "t", role = ChatRole.ASSISTANT, text = "好"),
            foodMessage("4", "2026-12-22", "dinner", 100.0)
        )
        val groups = groupFoodLogMessages(messages)
        assertEquals(listOf(2, 1, 1, 1), groups.map { it.size })
        assertEquals(listOf("1", "2"), groups[0].map { it.id })
    }

    @Test
    fun `已选合计只算勾中的`() {
        val a = parseFoodLogGroupItem(foodMessage("1", "2026-12-22", "dinner", 550.0).proposal!!)
        val b = parseFoodLogGroupItem(foodMessage("2", "2026-12-22", "dinner", 230.0).proposal!!)
        val both = foodLogGroupTotals(listOf(a, b))
        assertEquals(780.0, both[0], 0.001)
        assertEquals(20.0, both[1], 0.001)
        val onlyA = foodLogGroupTotals(listOf(a))
        assertEquals(550.0, onlyA[0], 0.001)
    }
}

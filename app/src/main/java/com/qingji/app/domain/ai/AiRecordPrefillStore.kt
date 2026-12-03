package com.qingji.app.domain.ai

import java.util.UUID

/** AI 推荐卡 → RecordConfirm 的结构化预填；只存内存，一次消费，不写 DB。 */
object AiRecordPrefillStore {
    data class Item(
        val name: String,
        val grams: Double,
        val kcal: Double,
        val proteinG: Double,
        val carbG: Double,
        val fatG: Double,
        val reason: String = ""
    )

    data class Prefill(
        val token: String,
        val date: String,
        val mealType: String,
        val items: List<Item>
    )

    private var pending: Prefill? = null

    fun put(date: String, mealType: String, items: List<Item>): String {
        val token = UUID.randomUUID().toString()
        pending = Prefill(token, date, mealType, items)
        return token
    }

    fun take(token: String): Prefill? =
        pending?.takeIf { it.token == token }.also { pending = null }
}

package com.qingji.app.ui

import com.qingji.app.ui.screen.training.weekTrainingLabels
import org.junit.Assert.assertEquals
import org.junit.Test

class TrainingWeekLabelsTest {
    @Test
    fun `标签限长截断最多2个超出加N`() {
        assertEquals(listOf("背部训练", "腹部训练"), weekTrainingLabels(listOf("背部训练", "腹部训练")))
        assertEquals(
            listOf("很长的训练名称…", "深蹲", "+2"),
            weekTrainingLabels(listOf("很长的训练名称啊啊", "深蹲", "卧推", "硬拉"))
        )
        assertEquals(emptyList<String>(), weekTrainingLabels(listOf(" ", "")))
    }
}

package com.qingji.app.data.repository

import com.qingji.app.domain.NutritionMatch
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.9 AI 边界核查（静态断言，防回退）：
 * 候选确认才写入、记忆先提议、包装表不被食物库覆盖、
 * NutritionMatch 阈值 75、FoodRefinePatch 字段级保护、
 * 护栏顺序 Sanitizer -> 食物库 -> 宏量全0回填 -> NutritionSanity。
 */
class AiBoundaryStaticTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun `NutritionMatch阈值保持75`() {
        assertEquals(75, NutritionMatch.DEFAULT_MIN_SCORE)
    }

    @Test
    fun `护栏顺序不回退且标签不被库覆盖`() {
        val repo = sourceOf(
            "app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt"
        )
        val start = repo.indexOf("private suspend fun correctWithLocalFood")
        assertTrue("找不到 correctWithLocalFood", start >= 0)
        val body = repo.substring(start)
        val sanitizer = body.indexOf("AiRecognitionSanitizer.sanitize")
        val match = body.indexOf("NutritionMatch.pickStateAware")
        val backfill = body.indexOf("val backfilled")
        val sanity = body.indexOf("val guarded =")
        assertTrue(
            "顺序须 Sanitizer($sanitizer) -> 库匹配($match) -> 回填($backfill) -> 护栏($sanity)",
            sanitizer in 0 until match && match < backfill && backfill < sanity
        )
        // 包装标签：库匹配与宏量回填都跳过 label
        assertTrue(body.contains("if (item.nutritionSource.equals(\"label\", true)) null"))
        val backfillBody = body.substring(backfill, sanity)
        assertTrue(
            "宏量回填须跳过 label",
            backfillBody.contains("nutritionSource.equals(\"label\", true)")
        )
    }

    @Test
    fun `FoodRefinePatch字段级保护仍在`() {
        val patch = sourceOf("app/src/main/java/com/qingji/app/domain/FoodRefinePatch.kt")
        assertTrue(patch.contains("field in source.editedFields"))
        assertTrue(patch.contains("overwriteUserEdited"))
    }

    @Test
    fun `提案确认才执行记忆先提议`() {
        val proposals = sourceOf(
            "app/src/main/java/com/qingji/app/ai/proposal/ProposalManager.kt"
        )
        assertTrue(proposals.contains("status = ProposalStatus.PENDING"))
        assertTrue(proposals.contains("suspend fun confirm"))
        assertTrue(
            "confirm 须守卫仅 PENDING 可执行",
            proposals.contains("proposal.status != ProposalStatus.PENDING")
        )
        val memory = sourceOf(
            "app/src/main/java/com/qingji/app/ai/memory/MemoryManager.kt"
        )
        assertTrue(memory.contains("captureConfirmedCandidate"))
        assertTrue(
            "推断记忆只能 INFERRED 且确认才升级",
            memory.contains("MemoryTruth.INFERRED") &&
                memory.contains("record.truthType != MemoryTruth.INFERRED")
        )
    }
}

package com.qingji.app.ai.proposal

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.repository.HealthRepository
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.ai.AiActionCardGenerator
import com.qingji.app.domain.ai.AiDomain
import com.qingji.app.domain.ai.AiIntentRouter
import com.qingji.app.data.local.entity.ExerciseEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** QJ-TRAINING-EXERCISE-LIFECYCLE-V2：AI 原卡补充 + MET Proposal 只经 ProposalManager 写入。 */
@RunWith(RobolectricTestRunner::class)
class CustomCardioMetProposalV2Test {

    private data class Fixture(
        val manager: ProposalManager,
        val main: AppDatabase,
        val ai: AiDatabase,
        val repo: TrainingRepository,
        val health: HealthRepository
    )

    private fun fixture(executors: List<ProposalExecutor>): Fixture {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val main = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val ai = Room.inMemoryDatabaseBuilder(app, AiDatabase::class.java).allowMainThreadQueries().build()
        val repo = TrainingRepository(app, dbOverride = main)
        val health = HealthRepository(app, dbOverride = main)
        return Fixture(ProposalManager(main, ai, executors, clock = { 10_000L }), main, ai, repo, health)
    }

    private fun cardioEntity(uuid: String, name: String, updatedAt: Long = 1_700_000_000_000L) =
        ExerciseEntity(
            uuid = uuid,
            name = name,
            recordType = ExerciseRecordType.CARDIO.key,
            defaultInputMode = "minutes",
            isBuiltIn = false,
            createdAt = 1L,
            updatedAt = updatedAt
        )

    @Test
    fun metUpdateProposalIsUuidBoundAndTimestampSafe() {
        val target = cardioEntity("user-cardio-met-1", "快走A")
        val generated = AiActionCardGenerator.forCustomCardioMetUpdate(
            "把快走A的MET改成5.5",
            listOf(target),
            mapOf(target.uuid to 4.3)
        )
        assertNotNull(generated)
        assertEquals("CUSTOM_CARDIO_MET_UPDATE", generated!!.proposalType)
        assertEquals(target.uuid, generated.targetRecordId)
        assertEquals(target.updatedAt / 1000L, generated.baseVersion)
        val after = JSONObject(generated.afterJson)
        assertEquals(target.uuid, after.optString("uuid"))
        assertEquals("5.5", after.optString("met"))
        assertFalse(after.optBoolean("clearMet"))
        assertTrue(generated.payload.summary.contains("历史记录不回算"))

        val cleared = AiActionCardGenerator.forCustomCardioMetUpdate(
            "清除快走A的MET",
            listOf(target),
            mapOf(target.uuid to 4.3)
        )!!
        val clearedAfter = JSONObject(cleared.afterJson)
        assertTrue(clearedAfter.optBoolean("clearMet"))
        assertEquals("", clearedAfter.optString("met"))

        assertNull(AiActionCardGenerator.forCustomCardioMetUpdate("MET 是什么", listOf(target)))
        assertNull(AiActionCardGenerator.forCustomCardioMetUpdate("新增一个快走A的MET", listOf(target)))
    }

    @Test
    fun metFollowUpRoutesToCurrentPendingCardWithoutGeneratingAnother() {
        val intent = AiIntentRouter.route("MET 应该填多少", "", true)
        assertEquals("ACTION_UPDATE", intent.type)
        assertTrue(AiDomain.CURRENT_PENDING_PROPOSAL in intent.domains)
        assertFalse(intent.requiresProposal)

        assertNotActionUpdate(AiIntentRouter.route("MET 是什么", "", true))

        val target = cardioEntity("user-cardio-met-2", "快走A")
        assertNull(
            AiActionCardGenerator.generateWithExercises(
                "MET 应该填多少", "建议 4.3", "", listOf(target), mapOf(target.uuid to 4.3)
            )
        )
    }

    private fun assertNotActionUpdate(intent: com.qingji.app.domain.ai.AiIntent) {
        assertFalse(intent.type == "ACTION_UPDATE")
    }

    @Test
    fun metFollowUpUpdatesOriginalAddProposalThenConfirmsOnce() = runBlocking {
        val f = fixture(emptyList())
        val manager = ProposalManager(
            f.main, f.ai,
            listOf(CustomCardioExerciseAddProposalExecutor(f.repo, f.main.aiProposalDao())),
            clock = { 10_000L }
        )
        try {
            val after = JSONObject().put("name", "椭圆机").put("mode", "minutes").put("met", "4.3").toString()
            manager.createProposal(
                id = "p-add-cardio",
                proposalType = CustomCardioExerciseAddProposalExecutor.TYPE_ADD,
                title = "新增自定义有氧运动",
                reason = "测试原卡补充",
                beforeJson = "{}",
                afterJson = after,
                targetTable = "exercise",
                targetRecordId = "custom-cardio-exercise",
                baseVersion = 0L
            )
            val revised = JSONObject(after).put("met", "5.5").toString()
            assertEquals(ProposalStatus.PENDING, manager.updatePending("p-add-cardio", "新增自定义有氧运动", revised).status)

            val proposals = f.ai.aiChatDao().allProposals()
            assertEquals(1, proposals.size)
            assertEquals("5.5", JSONObject(proposals.single().afterJson).optString("met"))

            assertEquals(ProposalStatus.EXECUTED, manager.confirm("p-add-cardio").status)
            val created = f.main.exerciseDao().findAll().single { it.name == "椭圆机" }
            assertEquals(ExerciseRecordType.CARDIO.key, created.recordType)
            assertEquals(5.5, f.health.actionMetValue(created.uuid)!!, 0.0001)
            assertEquals(ProposalStatus.EXECUTED, f.main.aiProposalDao().latestByProposal("p-add-cardio")!!.status)
        } finally {
            f.main.close(); f.ai.close()
        }
    }

    @Test
    fun metUpdateExecutorGoesThroughProposalManagerOnly() = runBlocking {
        val f = fixture(emptyList())
        val repo = f.repo
        val manager = ProposalManager(
            f.main, f.ai,
            listOf(CustomCardioMetUpdateProposalExecutor(repo, f.main.aiProposalDao())),
            clock = { 10_000L }
        )
        try {
            val action = repo.addCustomCardioExercise("快走A", "minutes", 4.3).getOrThrow()
            val generated = AiActionCardGenerator.forCustomCardioMetUpdate(
                "把快走A的MET改成5.5",
                listOf(action),
                mapOf(action.uuid to 4.3)
            )!!
            manager.createProposal(
                id = "p-met-update",
                proposalType = generated.proposalType,
                title = generated.payload.title,
                reason = generated.reason,
                beforeJson = "{}",
                afterJson = generated.afterJson,
                targetTable = generated.targetTable,
                targetRecordId = generated.targetRecordId,
                baseVersion = generated.baseVersion
            )

            // 候选阶段不写主库；对账也不应把版本匹配的提案标 STALE。
            assertEquals(4.3, f.health.actionMetValue(action.uuid)!!, 0.0001)
            manager.reconcile()
            assertEquals(ProposalStatus.PENDING, f.ai.aiChatDao().proposal("p-met-update")!!.status)

            assertEquals(ProposalStatus.EXECUTED, manager.confirm("p-met-update").status)
            assertEquals(action.uuid, f.main.exerciseDao().findByUuid(action.uuid)!!.uuid)
            assertEquals(5.5, f.health.actionMetValue(action.uuid)!!, 0.0001)
            assertEquals(1, f.main.exerciseCalorieConfigDao().findAllActionOverrides().size)
            assertEquals(ProposalStatus.EXECUTED, f.main.aiProposalDao().latestByProposal("p-met-update")!!.status)
        } finally {
            f.main.close(); f.ai.close()
        }
    }

    @Test
    fun clearMetProposalKeepsExerciseAndRemovesOnlyActionConfig() = runBlocking {
        val f = fixture(emptyList())
        val repo = f.repo
        val manager = ProposalManager(
            f.main, f.ai,
            listOf(CustomCardioMetUpdateProposalExecutor(repo, f.main.aiProposalDao())),
            clock = { 10_000L }
        )
        try {
            val action = repo.addCustomCardioExercise("椭圆机", "minutes", 6.0).getOrThrow()
            val other = repo.addCustomCardioExercise("跑步机快走", "minutes", 4.3).getOrThrow()
            val generated = AiActionCardGenerator.forCustomCardioMetUpdate(
                "清除椭圆机的MET",
                listOf(action, other),
                mapOf(action.uuid to 6.0, other.uuid to 4.3)
            )!!
            manager.createProposal(
                id = "p-met-clear",
                proposalType = generated.proposalType,
                title = generated.payload.title,
                reason = generated.reason,
                beforeJson = "{}",
                afterJson = generated.afterJson,
                targetTable = generated.targetTable,
                targetRecordId = generated.targetRecordId,
                baseVersion = generated.baseVersion
            )

            assertEquals(ProposalStatus.EXECUTED, manager.confirm("p-met-clear").status)
            assertNotNull(f.main.exerciseDao().findByUuid(action.uuid))
            assertNull(f.health.actionMetValue(action.uuid))
            assertEquals(4.3, f.health.actionMetValue(other.uuid)!!, 0.0001)
            assertEquals(1, f.main.exerciseCalorieConfigDao().findAllActionOverrides().size)
        } finally {
            f.main.close(); f.ai.close()
        }
    }
}

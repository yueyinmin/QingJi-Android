package com.qingji.app.training

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.TrainingTemplateData
import com.qingji.app.data.local.entity.ExerciseEntity
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.PlanDayBatchCopier
import com.qingji.app.domain.TargetConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** QJ-TRAINING-PLAN-UX-V1：真实 Room + Repository 的计划改名/批量复制/模板集成测试。 */
@RunWith(RobolectricTestRunner::class)
class TrainingPlanUxIntegrationTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: TrainingRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = TrainingRepository(context, refreshHook = { _, _ -> }, dbOverride = db)
        runBlocking {
            db.exerciseDao().insertAll(
                listOf(
                    ExerciseEntity(uuid = "ex-push", name = "俯卧撑", category = "chest"),
                    ExerciseEntity(uuid = "ex-run", name = "慢跑", category = "cardio",
                        exerciseType = "distance_duration", recordType = ExerciseRecordType.CARDIO.key)
                )
            )
        }
    }

    @After
    fun tearDown() { db.close() }

    private fun monday() = TrainingTemplateData.TemplateDay(
        weekday = 1, title = "胸",
        exerciseNames = listOf("俯卧撑", "慢跑"),
        exerciseUuids = listOf("ex-push", "ex-run"),
        targets = mapOf("俯卧撑" to Triple(3, 12, 0.0)),
        cardioTargets = mapOf("慢跑" to TargetConfig(type = ExerciseRecordType.CARDIO, durationSec = 1200))
    )

    @Test
    fun `rename keeps source and never touches sessions`() = runBlocking {
        val uuid = repo.activatePlan("原名", "custom", listOf(monday()))
        val before = db.trainingPlanDao().findByUuid(uuid)!!

        repo.renamePlan(uuid, "  居家增肌计划  ")

        val after = db.trainingPlanDao().findByUuid(uuid)!!
        assertEquals("居家增肌计划", after.name)
        assertEquals("custom", after.source)
        assertTrue(after.isActive)
        assertEquals(before.version + 1, after.version)
        assertEquals(0, db.workoutSessionDao().findAll().size)
    }

    @Test
    fun `copy creates independent rows and merge does not duplicate`() = runBlocking {
        val uuid = repo.activatePlan(" week ", "custom", listOf(monday()))
        val sourceDay = db.trainingPlanDayDao().findByPlan(uuid).first { it.weekday == 1 }
        val sourceIds = db.planExerciseDao().findByDay(sourceDay.id).map { it.id }
        assertEquals(2, sourceIds.size)

        repo.copyDayToWeekdays(uuid, 1, listOf(2, 3), PlanDayBatchCopier.Strategy.OVERWRITE)
        val days = db.trainingPlanDayDao().findByPlan(uuid)
        val tue = days.first { it.weekday == 2 }
        val wed = days.first { it.weekday == 3 }
        val tueItems = db.planExerciseDao().findByDay(tue.id)
        val wedItems = db.planExerciseDao().findByDay(wed.id)

        assertEquals("胸", tue.title)
        assertEquals("胸", wed.title)
        org.junit.Assert.assertFalse(tue.isRest)
        org.junit.Assert.assertFalse(wed.isRest)
        assertEquals(2, tueItems.size)
        assertEquals(2, wedItems.size)
        assertEquals(listOf("ex-push", "ex-run"), tueItems.map { it.exerciseUuid })
        assertEquals(1200L, com.qingji.app.domain.TargetConfigJson.decode(tueItems[1].targetConfigJson)?.durationSec)
        assertTrue((tueItems.map { it.id } + wedItems.map { it.id }).none { it in sourceIds })
        assertNotEquals(tueItems.first().id, wedItems.first().id)

        repo.copyDayToWeekdays(uuid, 1, listOf(2), PlanDayBatchCopier.Strategy.MERGE)
        assertEquals(2, db.planExerciseDao().findByDay(tue.id).size)
    }

    @Test
    fun `template apply creates brand new plan and leaves template untouched`() = runBlocking {
        val tplUuid = repo.saveTemplate("胸日模板", listOf(monday()))
        val planUuid = repo.applyTemplate(tplUuid)

        val plan = db.trainingPlanDao().findByUuid(planUuid)!!
        assertEquals("胸日模板", plan.name)
        assertEquals("user_template:$tplUuid", plan.source)
        assertTrue(plan.isActive)

        val day = db.trainingPlanDayDao().findByPlan(planUuid).first { it.weekday == 1 }
        assertEquals(2, db.planExerciseDao().findByDay(day.id).size)

        val template = db.trainingTemplateDao().findByUuid(tplUuid)!!
        assertTrue(template.snapshotJson.contains("ex-push"))
        assertEquals("胸日模板", template.name)
    }
}

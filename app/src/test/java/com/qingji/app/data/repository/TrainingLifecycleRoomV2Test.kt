package com.qingji.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.ExerciseEntity
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.domain.WorkoutItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** QJ-TRAINING-EXERCISE-LIFECYCLE-V2：真实 Room + Repository 事务/UUID/历史快照测试。 */
@RunWith(RobolectricTestRunner::class)
class TrainingLifecycleRoomV2Test {

    private fun newDb(): AppDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun createCardioWithAndWithoutMetUsesRealRoom() = runBlocking {
        val db = newDb()
        val repo = TrainingRepository(ApplicationProvider.getApplicationContext(), dbOverride = db)
        val health = HealthRepository(ApplicationProvider.getApplicationContext(), dbOverride = db)

        val withMet = repo.addCustomCardioExercise("跑步机快走", "minutes", 4.3).getOrThrow()
        val withoutMet = repo.addCustomCardioExercise("椭圆机", null, null).getOrThrow()

        assertEquals(com.qingji.app.domain.ExerciseRecordType.CARDIO.key, withMet.recordType)
        assertEquals("minutes", withMet.defaultInputMode)
        assertEquals(4.3, health.actionMetValue(withMet.uuid)!!, 0.0001)
        assertNull(health.actionMetValue(withoutMet.uuid))
        assertEquals(1, db.exerciseCalorieConfigDao().findAllActionOverrides().size)
        db.close()
    }

    @Test
    fun metWriteFailureRollsBackExerciseThenRetrySucceeds() = runBlocking {
        val db = newDb()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val failing = TrainingRepository(context, dbOverride = db, metHook = {
            throw IllegalStateException("forced MET write failure")
        })

        val failed = failing.addCustomCardioExercise("失败有氧", "minutes", 5.0)
        assertTrue(failed.isFailure)
        assertTrue(db.exerciseDao().findAll().none { it.name == "失败有氧" })
        assertTrue(db.exerciseCalorieConfigDao().findAllActionOverrides().isEmpty())

        val retry = TrainingRepository(context, dbOverride = db)
        val created = retry.addCustomCardioExercise("失败有氧", "minutes", 5.0).getOrThrow()
        assertEquals("失败有氧", db.exerciseDao().findByUuid(created.uuid)!!.name)
        assertEquals(5.0, HealthRepository(context, dbOverride = db).actionMetValue(created.uuid)!!, 0.0001)
        db.close()
    }

    @Test
    fun editPreservesUuidUpdatesMetAndKeepsOtherActionsIsolated() = runBlocking {
        val db = newDb()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = TrainingRepository(context, dbOverride = db)
        val health = HealthRepository(context, dbOverride = db)
        val a = repo.addCustomCardioExercise("快走A", "minutes", 4.3).getOrThrow()
        val b = repo.addCustomCardioExercise慢("慢跑B", 7.0)

        val updated = repo.updateCustomCardioExercise(
            uuid = a.uuid, name = "快走A训练", mode = "steps", description = "快走说明", met = 5.5
        ).getOrThrow()
        assertEquals(a.uuid, updated.uuid)
        assertEquals("快走A训练", updated.name)
        assertEquals("steps", updated.defaultInputMode)
        assertEquals("快走说明", updated.steps)
        assertEquals(5.5, health.actionMetValue(a.uuid)!!, 0.0001)
        assertEquals(7.0, health.actionMetValue(b.uuid)!!, 0.0001)
        assertEquals(2, db.exerciseCalorieConfigDao().findAllActionOverrides().size)

        repo.updateCustomCardioExercise(
            uuid = a.uuid, name = "快走A训练", mode = "steps", description = "快走说明", met = null, clearMet = true
        ).getOrThrow()
        assertNull(health.actionMetValue(a.uuid))
        assertEquals(7.0, health.actionMetValue(b.uuid)!!, 0.0001)
        db.close()
    }

    @Test
    fun deleteFailureRollsBackMetCleanupAndSuccessOnlyClearsTarget() = runBlocking {
        val db = newDb()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val okRepo = TrainingRepository(context, dbOverride = db)
        val health = HealthRepository(context, dbOverride = db)
        val a = okRepo.addCustomCardioExercise("删除A", "minutes", 4.3).getOrThrow()
        val b = okRepo.addCustomCardioExercise保留("保留B", 6.0)

        val failing = TrainingRepository(context, dbOverride = db, metHook = {
            throw IllegalStateException("forced MET delete failure")
        })
        assertTrue(failing.deleteCustomExerciseChecked(a.uuid).isFailure)
        assertNotEquals(null, db.exerciseDao().findByUuid(a.uuid))
        assertEquals(4.3, health.actionMetValue(a.uuid)!!, 0.0001)
        assertEquals(6.0, health.actionMetValue(b.uuid)!!, 0.0001)

        assertTrue(okRepo.deleteCustomExerciseChecked(a.uuid).isSuccess)
        assertNull(db.exerciseDao().findByUuid(a.uuid))
        assertNull(health.actionMetValue(a.uuid))
        assertEquals(6.0, health.actionMetValue(b.uuid)!!, 0.0001)
        db.close()
    }

    @Test
    fun legacyOtherActionCanBeEditedToStrengthWithoutChangingUuid() = runBlocking {
        val db = newDb()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = TrainingRepository(context, dbOverride = db)
        val legacy = ExerciseEntity(
            uuid = "user-legacy-tianlongren",
            name = "天龙人",
            category = "core",
            isBuiltIn = false,
            createdAt = 1L,
            updatedAt = 1L
        )
        db.exerciseDao().insertAll(listOf(legacy))

        val updated = repo.updateCustomStrengthExercise(
            uuid = legacy.uuid,
            name = "天龙人训练",
            category = "chest",
            primaryMuscles = "肩部",
            equipment = "哑铃",
            steps = "1. 侧平举"
        ).getOrThrow()

        assertEquals(legacy.uuid, updated.uuid)
        assertEquals("天龙人训练", updated.name)
        assertEquals(com.qingji.app.domain.ExerciseRecordType.STRENGTH.key, updated.recordType)
        assertEquals("肩部", updated.primaryMuscles)
        db.close()
    }

    @Test
    fun metUpdateDoesNotRewriteHistoricalKcalSnapshot() = runBlocking {
        val db = newDb()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = TrainingRepository(context, dbOverride = db)
        val action = repo.addCustomCardioExercise("历史快走", "minutes", 4.3).getOrThrow()
        val sessionUuid = "session-history-1"
        val session = WorkoutSession(
            uuid = sessionUuid,
            date = LocalDate.of(2026, 12, 5),
            durationMinutes = 30,
            note = "快照保护"
        )
        val cardio = WorkoutItem.Cardio(
            itemId = "item-history-1",
            exerciseUuid = action.uuid,
            name = action.name,
            order = 0,
            sessionUuid = sessionUuid,
            durationSec = 1800L,
            calculatedKcal = 100.0,
            calculationMethod = "test-snapshot",
            calculationVersion = "v1",
            weightSnapshot = 70.0
        )
        repo.saveUnifiedSession(session, emptyList(), listOf(cardio), 70.0)

        assertEquals(100.0, db.workoutCardioDetailDao().findBySession(sessionUuid).single().calculatedKcal, 0.0001)
        assertEquals(100.0, db.exerciseSessionCalorieDao().findBySource("CARDIO", sessionUuid)!!.caloriesGross, 0.0001)

        repo.updateCustomCardioExercise(
            uuid = action.uuid, name = action.name, mode = "minutes", description = "", met = 8.0
        ).getOrThrow()

        assertEquals(100.0, db.workoutCardioDetailDao().findBySession(sessionUuid).single().calculatedKcal, 0.0001)
        assertEquals(100.0, db.exerciseSessionCalorieDao().findBySource("CARDIO", sessionUuid)!!.caloriesGross, 0.0001)
        assertEquals(8.0, HealthRepository(context, dbOverride = db).actionMetValue(action.uuid)!!, 0.0001)
        db.close()
    }
}

/** 避免中文方法名在部分工具链下显示混乱；这里只做语义包装。 */
private suspend fun TrainingRepository.addCustomCardioExercise慢(name: String, met: Double) =
    addCustomCardioExercise(name, "minutes", met).getOrThrow()

private suspend fun TrainingRepository.addCustomCardioExercise保留(name: String, met: Double) =
    addCustomCardioExercise(name, "minutes", met).getOrThrow()

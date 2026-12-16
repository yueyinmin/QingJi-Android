package com.qingji.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Room 30→31：识别占位链路阶段 0 新增 recognition_task / recognition_candidate，
 * 旧表一列不动、旧数据不丢；结构与 schemas/31.json 逐项对账。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppDatabaseMigration30To31Test {

    @Test
    fun `30到31新增两表旧数据保留`() {
        val db = MigrationSchemaHarness.openReplayed(
            "migration_30_31_test.db",
            MigrationSchemaHarness.APP_DB_DIR,
            30
        )
        db.execSQL(
            "INSERT INTO food_log (date, mealType, foodName, grams, kcal, proteinG, carbG, fatG, source, createdAt) " +
                "VALUES ('2026-12-16', 'lunch', '旧餐食', 100.0, 200.0, 10.0, 20.0, 5.0, 'manual', 1)"
        )

        AppDatabase.MIGRATION_30_31.migrate(db)

        MigrationSchemaHarness.assertMatchesSchema(
            db, MigrationSchemaHarness.APP_DB_DIR, 31
        )
        assertEquals(
            "旧餐食",
            MigrationSchemaHarness.stringValue(db, "SELECT foodName FROM food_log")
        )
        assertEquals(
            0L,
            MigrationSchemaHarness.longValue(db, "SELECT COUNT(*) FROM recognition_task")
        )
        assertEquals(
            0L,
            MigrationSchemaHarness.longValue(db, "SELECT COUNT(*) FROM recognition_candidate")
        )
        // 候选唯一约束含 generation：同下标不同代次可共存，同代次重复被挡
        db.execSQL(
            "INSERT INTO recognition_task (id, requestId, kind, executionStatus, reviewStatus, " +
                "mealType, mealDate, createdAt, updatedAt, source) VALUES " +
                "('t1', 'r1', 'IMAGE', 'SUCCEEDED', 'PENDING', 'lunch', '2026-12-16', 1, 1, 'image')"
        )
        db.execSQL(
            "INSERT INTO recognition_candidate (id, taskId, candidateIndex, reviewStatus, " +
                "editableJson, generation, createdAt, updatedAt) VALUES " +
                "('c1', 't1', 0, 'PENDING', '{}', 1, 1, 1)"
        )
        db.execSQL(
            "INSERT INTO recognition_candidate (id, taskId, candidateIndex, reviewStatus, " +
                "editableJson, generation, createdAt, updatedAt) VALUES " +
                "('c2', 't1', 0, 'PENDING', '{}', 2, 1, 1)"
        )
        val duplicate = runCatching {
            db.execSQL(
                "INSERT INTO recognition_candidate (id, taskId, candidateIndex, reviewStatus, " +
                    "editableJson, generation, createdAt, updatedAt) VALUES " +
                    "('c3', 't1', 0, 'PENDING', '{}', 2, 1, 1)"
            )
        }
        assertTrue("同代次同下标必须被唯一索引挡住", duplicate.isFailure)
        db.close()
    }
}

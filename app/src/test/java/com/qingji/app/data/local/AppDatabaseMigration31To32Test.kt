package com.qingji.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Room 31→32：生理周期两表新增，旧数据保留，结构与 schemas/32.json 对账。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppDatabaseMigration31To32Test {

    @Test
    fun `31到32新增周期两表旧数据保留`() {
        val db = MigrationSchemaHarness.openReplayed(
            "migration_31_32_test.db",
            MigrationSchemaHarness.APP_DB_DIR,
            31
        )
        db.execSQL(
            "INSERT INTO food_log (date, mealType, foodName, grams, kcal, proteinG, carbG, fatG, source, createdAt) " +
                "VALUES ('2026-12-16', 'lunch', '旧餐食', 100.0, 200.0, 10.0, 20.0, 5.0, 'manual', 1)"
        )
        AppDatabase.MIGRATION_31_32.migrate(db)
        MigrationSchemaHarness.assertMatchesSchema(db, MigrationSchemaHarness.APP_DB_DIR, 32)
        assertEquals(
            "旧餐食",
            MigrationSchemaHarness.stringValue(db, "SELECT foodName FROM food_log")
        )
        assertEquals(
            0L,
            MigrationSchemaHarness.longValue(db, "SELECT COUNT(*) FROM cycle_period")
        )
        assertEquals(
            0L,
            MigrationSchemaHarness.longValue(db, "SELECT COUNT(*) FROM cycle_day_log")
        )
        db.close()
    }
}

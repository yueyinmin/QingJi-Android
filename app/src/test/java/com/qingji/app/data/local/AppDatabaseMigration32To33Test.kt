package com.qingji.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Room 32→33：ai_config 增加 speechModel，旧配置保留且默认空。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppDatabaseMigration32To33Test {

    @Test
    fun `32到33新增语音模型列旧配置保留`() {
        val db = MigrationSchemaHarness.openReplayed(
            "migration_32_33_test.db",
            MigrationSchemaHarness.APP_DB_DIR,
            32
        )
        db.execSQL(
            "INSERT INTO ai_config (id, displayName, provider, baseUrl, textModel, visionModel, " +
                "temperature, timeoutSec, dailyLimit, enabled, updatedAt) VALUES " +
                "(1, '智谱', 'glm', 'https://open.bigmodel.cn/api/paas/v4', " +
                "'glm-5.3-flash', 'glm-5.3-flash', 0.2, 30, 100, 1, 1)"
        )
        AppDatabase.MIGRATION_32_33.migrate(db)
        MigrationSchemaHarness.assertMatchesSchema(db, MigrationSchemaHarness.APP_DB_DIR, 33)
        assertEquals(
            "glm-5.3-flash",
            MigrationSchemaHarness.stringValue(db, "SELECT textModel FROM ai_config")
        )
        assertEquals(
            "",
            MigrationSchemaHarness.stringValue(db, "SELECT speechModel FROM ai_config")
        )
        db.close()
    }
}

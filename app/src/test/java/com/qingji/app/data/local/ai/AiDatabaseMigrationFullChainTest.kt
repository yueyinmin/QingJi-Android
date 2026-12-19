package com.qingji.app.data.local.ai

import com.qingji.app.data.local.MigrationSchemaHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * P1-18：AI 库迁移全链 1 → 7 CI 自动验证。
 *
 * 此前 AiDatabase 五步里 3→4 无测试、全链从未自动验证。
 * 本文件用 v1 schema 快照回放建库（见 MigrationSchemaHarness），
 * 塞 v1 时代的会话 / 消息 / Token 用量，五步连跑到当前版，
 * 终点结构与 6.json 全量比对，老数据逐项验活；
 * 同时断言迁移列表连续衔接到 SCHEMA_VERSION，升版漏写迁移当场失败。
 */
@RunWith(RobolectricTestRunner::class)
class AiDatabaseMigrationFullChainTest {

    private val harness = MigrationSchemaHarness

    private val allMigrations = listOf(
        AiDatabase.MIGRATION_1_2,
        AiDatabase.MIGRATION_2_3,
        AiDatabase.MIGRATION_3_4,
        AiDatabase.MIGRATION_4_5,
        AiDatabase.MIGRATION_5_6,
        AiDatabase.MIGRATION_6_7
    )

    @Test
    fun `迁移列表从1连续衔接到当前版本不缺步`() {
        val migrations = allMigrations.sortedBy { it.startVersion }
        assertEquals(AiDatabase.SCHEMA_VERSION - 1, migrations.size)
        assertEquals(1, migrations.first().startVersion)
        assertEquals(AiDatabase.SCHEMA_VERSION, migrations.last().endVersion)
        migrations.zipWithNext { current, next ->
            assertEquals(current.startVersion + 1, current.endVersion)
            assertEquals(current.endVersion, next.startVersion)
        }
    }

    @Test
    fun `全链1到7老数据逐项验活且终点结构与快照一致`() {
        val db = harness.openReplayed(
            "ai_migration_schema_chain_1_6_test.db",
            MigrationSchemaHarness.AI_DB_DIR,
            1
        )
        try {
            db.execSQL(
                "INSERT INTO ai_conversation VALUES ('c1','旧会话','home',100,100,0,1)"
            )
            db.execSQL(
                "INSERT INTO ai_message VALUES " +
                    "('m1','c1',1,'user','我昨天吃了什么','text','','','glm','glm-x','done',100)"
            )
            db.execSQL(
                "INSERT INTO ai_token_usage VALUES ('u1','c1','glm','glm-x',120,80,'chat',100)"
            )

            for (migration in allMigrations.sortedBy { it.startVersion }) {
                migration.migrate(db)
            }

            harness.assertMatchesSchema(
                db,
                MigrationSchemaHarness.AI_DB_DIR,
                AiDatabase.SCHEMA_VERSION
            )

            assertEquals(
                "旧会话",
                harness.stringValue(db, "SELECT title FROM ai_conversation WHERE id='c1'")
            )
            assertEquals(
                "我昨天吃了什么",
                harness.stringValue(db, "SELECT content FROM ai_message WHERE id='m1'")
            )
            assertNull(
                harness.stringValue(db, "SELECT clientMessageId FROM ai_message WHERE id='m1'")
            )
            assertEquals(
                "",
                harness.stringValue(db, "SELECT imagePath FROM ai_message WHERE id='m1'")
            )
            assertEquals(
                120L,
                harness.longValue(db, "SELECT inputTokens FROM ai_token_usage WHERE id='u1'")
            )
            // 后续版本新增的表全链后都在（结构比对已覆盖，这里确认可查）
            assertEquals(0L, harness.longValue(db, "SELECT COUNT(*) FROM ai_memory"))
            assertEquals(0L, harness.longValue(db, "SELECT COUNT(*) FROM ai_nudge"))
            assertEquals(0L, harness.longValue(db, "SELECT COUNT(*) FROM ai_agent_task"))
            assertEquals(
                0L,
                harness.longValue(db, "SELECT COUNT(*) FROM ai_agent_task_proposal")
            )
            // v1.5.4：旧会话人格快照为空串，读取层回退默认大肥鱼，不破坏历史
            assertEquals(
                "",
                harness.stringValue(db, "SELECT personaId FROM ai_conversation WHERE id='c1'")
            )
            assertEquals(
                "",
                harness.stringValue(db, "SELECT personaName FROM ai_message WHERE id='m1'")
            )
        } finally {
            db.close()
        }
    }
}

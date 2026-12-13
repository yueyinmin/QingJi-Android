package com.qingji.app.data.local.ai

import com.qingji.app.data.local.MigrationSchemaHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * P1-18：AI 库 3 → 4 迁移回归（此前五步里唯一无测试的一步）。
 *
 * 用 v3 schema 快照回放建旧库（见 MigrationSchemaHarness），塞老会话与老消息，
 * 跑生产迁移后与 v4 快照逐表逐列逐索引比对，并断言数据语义：
 *  1. ai_message 补 clientMessageId（可空）/ imagePath / imageMime 三列；
 *  2. 老消息原样保留，新列为 NULL / 空串；
 *  3. (conversationId, clientMessageId) 唯一索引真的挡重复幂等键，
 *     但多条 NULL（老消息）互不冲突。
 *
 * 注：AiDatabase.MIGRATION_3_4 注释写「旧消息用自身 id 回填 clientMessageId」，
 * 实际 SQL 并未回填，老消息 clientMessageId 为 NULL。本测试按实际行为断言，
 * 注释与实现不一致的问题单独上报，不在此批次改生产迁移。
 */
@RunWith(RobolectricTestRunner::class)
class AiDatabaseMigration3To4Test {

    private val harness = MigrationSchemaHarness

    @Test
    fun `3到4老消息保留新列为空且结构与v4快照一致`() {
        val db = harness.openReplayed(
            "ai_migration_schema_3_4_test.db",
            MigrationSchemaHarness.AI_DB_DIR,
            3
        )
        try {
            db.execSQL(
                "INSERT INTO ai_conversation VALUES ('c1','旧会话','home',100,100,0,1)"
            )
            db.execSQL(
                "INSERT INTO ai_message VALUES " +
                    "('m1','c1',1,'user','我昨天吃了什么','text','','','glm','glm-x','done',100)," +
                    "('m2','c1',2,'assistant','吃了米饭','text','','','glm','glm-x','done',200)"
            )

            AiDatabase.MIGRATION_3_4.migrate(db)

            harness.assertMatchesSchema(db, MigrationSchemaHarness.AI_DB_DIR, 4)
            assertEquals(2L, harness.longValue(db, "SELECT COUNT(*) FROM ai_message"))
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
                "",
                harness.stringValue(db, "SELECT imageMime FROM ai_message WHERE id='m1'")
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun `幂等键唯一索引挡重复但多条空值不冲突`() {
        val db = harness.openReplayed(
            "ai_migration_schema_3_4_unique_test.db",
            MigrationSchemaHarness.AI_DB_DIR,
            3
        )
        try {
            db.execSQL(
                "INSERT INTO ai_conversation VALUES ('c1','旧会话','home',100,100,0,1)"
            )
            db.execSQL(
                "INSERT INTO ai_message VALUES " +
                    "('m1','c1',1,'user','第一条','text','','','glm','glm-x','done',100)," +
                    "('m2','c1',2,'user','第二条','text','','','glm','glm-x','done',200)"
            )

            AiDatabase.MIGRATION_3_4.migrate(db)

            // 两条老消息 clientMessageId 都是 NULL，唯一索引不冲突（上面迁移已证明）
            db.execSQL("UPDATE ai_message SET clientMessageId='client-1' WHERE id='m1'")
            val duplicate = runCatching {
                db.execSQL("UPDATE ai_message SET clientMessageId='client-1' WHERE id='m2'")
            }
            assertTrue("同会话重复幂等键必须被唯一索引挡住", duplicate.isFailure)

            // 不同会话用同一个 clientMessageId 是合法的
            db.execSQL(
                "INSERT INTO ai_conversation VALUES ('c2','另一会话','home',100,100,0,1)"
            )
            db.execSQL(
                "INSERT INTO ai_message (id,conversationId,sequence,role,content,messageType," +
                    "toolCallsJson,tokenUsageJson,providerId,modelId,status,createdAt,clientMessageId) " +
                    "VALUES ('m3','c2',1,'user','你好','text','','','glm','glm-x','done',300,'client-1')"
            )
            assertEquals(3L, harness.longValue(db, "SELECT COUNT(*) FROM ai_message"))
        } finally {
            db.close()
        }
    }
}

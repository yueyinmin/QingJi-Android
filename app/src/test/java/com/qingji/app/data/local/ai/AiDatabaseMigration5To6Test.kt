package com.qingji.app.data.local.ai

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-HEALTH-AGENT-V6.1 · AI 库 5 → 6 迁移回归。
 *
 * 只 ADD COLUMN + CREATE TABLE，不重建 ai_agent_task。
 * 断言四件事：
 * 1. questionHash / questionLength 两列到位；
 * 2. 历史明文问题被清空（隐私）；
 * 3. 任务↔提案关联表与三个索引存在；
 * 4. (taskId, proposalId) 唯一索引真的能挡住重复关联。
 */
@RunWith(RobolectricTestRunner::class)
class AiDatabaseMigration5To6Test {

    private fun openV5(): SupportSQLiteDatabase {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_5_6_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `ai_agent_task` (" +
                            "`id` TEXT NOT NULL, " +
                            "`conversationId` TEXT NOT NULL, " +
                            "`userMessageId` TEXT NOT NULL, " +
                            "`question` TEXT NOT NULL, " +
                            "`status` TEXT NOT NULL, " +
                            "`domains` TEXT NOT NULL DEFAULT '', " +
                            "`toolsPlanned` INTEGER NOT NULL DEFAULT 0, " +
                            "`toolsExecuted` INTEGER NOT NULL DEFAULT 0, " +
                            "`lastStep` TEXT NOT NULL DEFAULT '', " +
                            "`proposalId` TEXT NOT NULL DEFAULT '', " +
                            "`errorCode` TEXT NOT NULL DEFAULT '', " +
                            "`createdAt` INTEGER NOT NULL, " +
                            "`updatedAt` INTEGER NOT NULL, " +
                            "PRIMARY KEY(`id`))"
                    )
                    db.execSQL("CREATE UNIQUE INDEX `index_ai_agent_task_userMessageId` ON `ai_agent_task` (`userMessageId`)")
                    db.execSQL("CREATE INDEX `index_ai_agent_task_conversationId` ON `ai_agent_task` (`conversationId`)")
                    db.execSQL("CREATE INDEX `index_ai_agent_task_status` ON `ai_agent_task` (`status`)")
                    db.execSQL(
                        "INSERT INTO `ai_agent_task` (`id`,`conversationId`,`userMessageId`,`question`,`status`," +
                            "`domains`,`toolsPlanned`,`toolsExecuted`,`lastStep`,`proposalId`,`errorCode`," +
                            "`createdAt`,`updatedAt`) VALUES " +
                            "('t1','c1','m1','我昨天吃了什么','COMPLETED','FOOD_LOG',2,1,'完成','','',1,1)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        return factory.create(config).writableDatabase
    }

    private fun SupportSQLiteDatabase.tableExists(name: String): Boolean =
        query("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use {
            it.moveToFirst()
        }

    private fun SupportSQLiteDatabase.indexExists(name: String): Boolean =
        query("SELECT name FROM sqlite_master WHERE type='index' AND name=?", arrayOf(name)).use {
            it.moveToFirst()
        }

    private fun SupportSQLiteDatabase.columns(table: String): Set<String> =
        query("PRAGMA table_info(`$table`)").use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(cursor.getString(1))
            }
        }

    @Test
    fun `迁移补上隐私列并清空历史明文问题`() {
        val db = openV5()
        AiDatabase.MIGRATION_5_6.migrate(db)

        val columns = db.columns("ai_agent_task")
        assertTrue("缺 questionHash", "questionHash" in columns)
        assertTrue("缺 questionLength", "questionLength" in columns)

        db.query("SELECT question, questionHash, questionLength FROM ai_agent_task WHERE id='t1'").use {
            assertTrue(it.moveToFirst())
            assertEquals("历史明文问题必须清空", "", it.getString(0))
            assertEquals("", it.getString(1))
            assertEquals(0, it.getInt(2))
        }
    }

    @Test
    fun `关联表与三个索引存在`() {
        val db = openV5()
        AiDatabase.MIGRATION_5_6.migrate(db)

        assertTrue(db.tableExists("ai_agent_task_proposal"))
        assertTrue(db.indexExists("index_ai_agent_task_proposal_taskId_proposalId"))
        assertTrue(db.indexExists("index_ai_agent_task_proposal_proposalId"))
        assertTrue(db.indexExists("index_ai_agent_task_proposal_taskId"))
    }

    @Test
    fun `同一任务同一提案不能重复关联`() {
        val db = openV5()
        AiDatabase.MIGRATION_5_6.migrate(db)

        fun insert(id: String) = db.execSQL(
            "INSERT INTO `ai_agent_task_proposal` " +
                "(`id`,`taskId`,`proposalId`,`conversationId`,`userMessageId`,`createdAt`,`updatedAt`) " +
                "VALUES ('$id','t1','p1','c1','m1',1,1)"
        )
        insert("l1")
        assertTrue("重复关联必须被唯一索引挡住", runCatching { insert("l2") }.isFailure)

        // 同一任务关联不同提案是合法的（一个任务可以出多张卡）
        db.execSQL(
            "INSERT INTO `ai_agent_task_proposal` " +
                "(`id`,`taskId`,`proposalId`,`conversationId`,`userMessageId`,`createdAt`,`updatedAt`) " +
                "VALUES ('l3','t1','p2','c1','m1',2,2)"
        )
        db.query("SELECT COUNT(*) FROM ai_agent_task_proposal WHERE taskId='t1'").use {
            it.moveToFirst()
            assertEquals(2, it.getInt(0))
        }
    }
}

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
 * QJ-HEALTH-AGENT-V6.0 · AI 库 4 → 5 迁移回归。
 *
 * 只加一张 ai_agent_task，4 版所有表一列不动。
 * 索引名必须与实体声明一致（Room 启动时会比对 identity，错了就是崩溃）。
 */
@RunWith(RobolectricTestRunner::class)
class AiDatabaseMigration4To5Test {

    private fun openV4(): SupportSQLiteDatabase {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_4_5_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    // 模拟 4 版真实存在的表（只建被断言用到的两张）
                    db.execSQL(
                        "CREATE TABLE `ai_message` (`id` TEXT NOT NULL, `conversationId` TEXT NOT NULL, " +
                            "`clientMessageId` TEXT, PRIMARY KEY(`id`))"
                    )
                    db.execSQL(
                        "CREATE TABLE `ai_proposal` (`id` TEXT NOT NULL, `status` TEXT NOT NULL, PRIMARY KEY(`id`))"
                    )
                    db.execSQL("INSERT INTO `ai_message` (`id`, `conversationId`) VALUES ('m1', 'c1')")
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

    @Test
    fun `迁移后新表与三个索引都存在`() {
        val db = openV4()
        AiDatabase.MIGRATION_4_5.migrate(db)

        assertTrue(db.tableExists("ai_agent_task"))
        assertTrue(db.indexExists("index_ai_agent_task_userMessageId"))
        assertTrue(db.indexExists("index_ai_agent_task_conversationId"))
        assertTrue(db.indexExists("index_ai_agent_task_status"))
        // 版本号由 Room 迁移后自行回写，这里只确认表结构到位
    }

    @Test
    fun `迁移不动老表与老数据`() {
        val db = openV4()
        AiDatabase.MIGRATION_4_5.migrate(db)

        db.query("SELECT id, conversationId FROM ai_message").use {
            assertTrue(it.moveToFirst())
            assertEquals("m1", it.getString(0))
            assertEquals("c1", it.getString(1))
        }
        assertTrue(db.tableExists("ai_proposal"))
    }

    @Test
    fun `新表可以插入并按 userMessageId 查回`() {
        val db = openV4()
        AiDatabase.MIGRATION_4_5.migrate(db)

        db.execSQL(
            "INSERT INTO ai_agent_task (`id`,`conversationId`,`userMessageId`,`question`,`status`," +
                "`domains`,`toolsPlanned`,`toolsExecuted`,`lastStep`,`proposalId`,`errorCode`,`createdAt`,`updatedAt`) " +
                "VALUES ('t1','c1','m1','问题','RUNNING','WEIGHT',2,0,'已收到','','',1,1)"
        )
        db.query("SELECT status, domains FROM ai_agent_task WHERE userMessageId = ?", arrayOf("m1")).use {
            assertTrue(it.moveToFirst())
            assertEquals("RUNNING", it.getString(0))
            assertEquals("WEIGHT", it.getString(1))
        }
    }

    @Test
    fun `userMessageId 唯一索引真的能挡住重复`() {
        val db = openV4()
        AiDatabase.MIGRATION_4_5.migrate(db)

        fun insert(id: String) = db.execSQL(
            "INSERT INTO ai_agent_task (`id`,`conversationId`,`userMessageId`,`question`,`status`," +
                "`domains`,`toolsPlanned`,`toolsExecuted`,`lastStep`,`proposalId`,`errorCode`,`createdAt`,`updatedAt`) " +
                "VALUES ('$id','c1','m1','问题','RUNNING','',0,0,'','','',1,1)"
        )
        insert("t1")
        val failed = runCatching { insert("t2") }.isFailure
        assertTrue("同一用户消息不允许两个任务", failed)
    }
}

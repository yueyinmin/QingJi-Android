package com.qingji.app.data.backup

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.ai.privacy.AiPrivacyCleaner
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.TableClearing
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.repository.HealthRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * P1-7 表数对账：主库 50 表 + AI 库 9 表逐表归类，防再漏。
 *
 * 三层验证：
 * 1. TableClearing 清单与 sqlite_master 实际表清单逐一对账
 *    （新增表没归类，这里先红）；
 * 2. 每张表塞一行，真跑清除记录 / 恢复出厂 / 备份覆盖恢复 /
 *    AI 备份恢复 / 清除全部 AI 数据，逐表断言清了还是留了
 *    （清单写了但清除调用漏了，这里红）；
 * 3. 各操作分类集合互斥且并集 = 50。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TableClearingReconciliationTest {

    private lateinit var app: Application
    private lateinit var mainDb: AppDatabase
    private lateinit var aiDb: AiDatabase

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        mainDb = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        aiDb = Room.inMemoryDatabaseBuilder(app, AiDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        mainDb.close()
        aiDb.close()
    }

    // ---------- 通用造数/计数（按 PRAGMA 列类型塞一行） ----------

    private fun sqlite(db: RoomDatabase): SupportSQLiteDatabase =
        db.openHelper.writableDatabase

    private fun actualTables(db: RoomDatabase): Set<String> {
        val out = mutableSetOf<String>()
        sqlite(db).query(
            "SELECT name FROM sqlite_master WHERE type='table' " +
                "AND name NOT LIKE 'sqlite_%' AND name != 'android_metadata' " +
                "AND name != 'room_master_table'"
        ).use { c -> while (c.moveToNext()) out += c.getString(0) }
        return out
    }

    private fun seedOneRow(db: RoomDatabase, table: String) {
        val cols = mutableListOf<Pair<String, String>>()
        sqlite(db).query("PRAGMA table_info(`$table`)").use { c ->
            while (c.moveToNext()) cols += c.getString(1) to (c.getString(2) ?: "TEXT")
        }
        val names = cols.joinToString(",") { "`${it.first}`" }
        val values = cols.joinToString(",") { (_, type) ->
            when {
                type.contains("INT") -> "1"
                type.contains("REAL") || type.contains("FLOA") || type.contains("DOUB") -> "1.0"
                else -> "'x'"
            }
        }
        sqlite(db).execSQL("INSERT INTO `$table` ($names) VALUES ($values)")
    }

    private fun seedAll(db: RoomDatabase, tables: Set<String>) =
        tables.forEach { seedOneRow(db, it) }

    private fun count(db: RoomDatabase, table: String): Int =
        sqlite(db).query("SELECT COUNT(*) FROM `$table`").use { c ->
            c.moveToFirst(); c.getInt(0)
        }

    private fun assertCounts(db: RoomDatabase, expected: Map<String, Int>, scene: String) {
        expected.forEach { (table, want) ->
            assertEquals("$scene：表 $table 行数应为 $want", want, count(db, table))
        }
    }

    // ---------- 1. 清单与实际表对账 ----------

    @Test
    fun `主库50表与AI库9表清单和实际库对账`() {
        assertEquals(50, TableClearing.MAIN_TABLES.size)
        assertEquals(9, TableClearing.AI_TABLES.size)
        assertEquals(
            "主库实际表与 TableClearing.MAIN_TABLES 不一致，新增表必须先归类",
            TableClearing.MAIN_TABLES, actualTables(mainDb)
        )
        assertEquals(
            "AI 库实际表与 TableClearing.AI_TABLES 不一致，新增表必须先归类",
            TableClearing.AI_TABLES, actualTables(aiDb)
        )
    }

    @Test
    fun `各操作分类互斥且并集为50`() {
        assertEquals(32, TableClearing.CLEAR_RECORDS_CLEARED.size)
        assertEquals(18, TableClearing.CLEAR_RECORDS_KEPT.size)
        assertTrue(
            TableClearing.CLEAR_RECORDS_CLEARED
                .intersect(TableClearing.CLEAR_RECORDS_KEPT).isEmpty()
        )
        val backupParts = listOf(
            TableClearing.BACKUP_REPLACE_CLEARED,
            TableClearing.BACKUP_REPLACE_CONDITIONAL,
            TableClearing.BACKUP_REPLACE_PARTIAL,
            TableClearing.BACKUP_REPLACE_KEPT
        )
        assertEquals(listOf(15, 30, 3, 2), backupParts.map { it.size })
        assertEquals(TableClearing.MAIN_TABLES, backupParts.fold(emptySet<String>()) { a, b -> a + b })
        assertEquals(50, backupParts.sumOf { it.size })
    }

    // ---------- 2. 逐表真跑清除 ----------

    @Test
    fun `清除记录清32表留18表`() = runBlocking {
        seedAll(mainDb, TableClearing.MAIN_TABLES)
        mainDb.withTransaction { TableClearing.clearRecordTables(mainDb) }
        assertCounts(
            mainDb,
            TableClearing.CLEAR_RECORDS_CLEARED.associateWith { 0 } +
                TableClearing.CLEAR_RECORDS_KEPT.associateWith { 1 },
            "清除记录"
        )
    }

    @Test
    fun `恢复出厂主库50表与AI库9表全清只留MET类型种子`() = runBlocking {
        seedAll(mainDb, TableClearing.MAIN_TABLES)
        seedAll(aiDb, TableClearing.AI_TABLES)
        // 类型级 MET 种子行（exerciseId=''）：App 自带参数，出厂也要留
        sqlite(mainDb).execSQL(
            "INSERT INTO exercise_calorie_config (exerciseId, activityType) " +
                "VALUES ('', 'strength_moderate')"
        )
        mainDb.withTransaction { TableClearing.factoryResetTables(mainDb) }
        aiDb.withTransaction { TableClearing.clearAiTables(aiDb) }
        assertCounts(
            mainDb,
            (TableClearing.MAIN_TABLES - "exercise_calorie_config").associateWith { 0 } +
                ("exercise_calorie_config" to 1),
            "恢复出厂主库"
        )
        assertCounts(aiDb, TableClearing.AI_TABLES.associateWith { 0 }, "恢复出厂AI库")
    }

    @Test
    fun `备份覆盖恢复全段齐全时逐表对齐且账本门闩重置`() = runBlocking {
        seedAll(mainDb, TableClearing.MAIN_TABLES)
        // 孤儿 MET 覆盖（动作不存在）应被清；通用行 exerciseId='x' 与
        // exercise 表 uuid='x' 配对，是有效覆盖，应保留
        sqlite(mainDb).execSQL(
            "INSERT INTO exercise_calorie_config (exerciseId, activityType) " +
                "VALUES ('orphan-uuid', 'custom_cardio')"
        )
        HealthRepository.backfillDone = true

        val manager = BackupManager(app, dbOverride = mainDb, aiDbOverride = aiDb)
        mainDb.withTransaction {
            manager.restoreInto(
                mainDb,
                ParsedBackup(
                    version = 12,
                    hasProfile = true, profile = null,
                    hasAiConfigs = true, aiConfigs = emptyList(),
                    hasUserBrands = true,
                    hasUserFoodGroups = true,
                    hasTraining = true, training = TrainingBackup(),
                    hasSelfDiscipline = true, selfDiscipline = SelfDisciplineBackup(),
                    hasSleep = true,
                    hasExternalHealthRecords = true,
                    hasRecognition = true,
                    hasCycle = true
                )
            )
        }

        assertCounts(
            mainDb,
            TableClearing.BACKUP_REPLACE_CLEARED.associateWith { 0 } +
                TableClearing.BACKUP_REPLACE_CONDITIONAL.associateWith { 0 } +
                TableClearing.BACKUP_REPLACE_PARTIAL.associateWith { 1 } +
                TableClearing.BACKUP_REPLACE_KEPT.associateWith { 1 },
            "备份覆盖恢复"
        )
        assertFalse("账本清掉后补算门闩必须重置", HealthRepository.backfillDone)
    }

    @Test
    fun `AI备份恢复与清除全部AI数据都清9表`() = runBlocking {
        seedAll(aiDb, TableClearing.AI_TABLES)
        aiDb.withTransaction { AiBackup().restoreInto(aiDb) }
        assertCounts(aiDb, TableClearing.AI_TABLES.associateWith { 0 }, "AI备份恢复")

        seedAll(aiDb, TableClearing.AI_TABLES)
        AiPrivacyCleaner.clearAll(aiDb, app)
        assertCounts(aiDb, TableClearing.AI_TABLES.associateWith { 0 }, "清除全部AI数据")
    }
}

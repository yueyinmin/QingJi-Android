package com.qingji.app.data.local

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
 * QJ-HEALTH-PLATFORM-V3 · 26 → 27 迁移回归。
 *
 * 只加一张表，26 版所有表和数据一列不动。
 * 列名、默认值必须与 schemas/27.json 里 Room 自己生成的 createSql 逐字一致，
 * 否则真机升级时 Room 会在打开数据库那一刻报 identity 不匹配。
 */
@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigration26To27Test {

    private fun openV26(): SupportSQLiteDatabase {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_26_27_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(26) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    // 模拟 26 版里已存在的表和数据
                    db.execSQL(
                        "CREATE TABLE `food_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`foodName` TEXT NOT NULL DEFAULT '', `kcal` REAL NOT NULL DEFAULT 0.0)"
                    )
                    db.execSQL("CREATE TABLE `health_connect_daily_snapshot` (`date` TEXT NOT NULL, `steps` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`date`))")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        return factory.create(config).writableDatabase
    }

    @Test
    fun `迁移后新表存在且列齐全`() {
        val db = openV26()
        AppDatabase.MIGRATION_26_27.migrate(db)

        val columns = mutableListOf<String>()
        db.query("PRAGMA table_info(`external_health_record`)").use { c ->
            while (c.moveToNext()) columns += c.getString(c.getColumnIndexOrThrow("name"))
        }
        assertEquals(
            listOf(
                "id", "recordType", "recordDate", "sourcePackage", "externalRecordId",
                "fingerprint", "startTime", "endTime", "primaryValue", "secondaryValue",
                "tertiaryValue", "unit", "extraJson", "lastModifiedTime", "deletedAt", "importedAt"
            ),
            columns
        )
        db.close()
    }

    @Test
    fun `迁移建了四个索引其中指纹唯一`() {
        val db = openV26()
        AppDatabase.MIGRATION_26_27.migrate(db)

        val unique = mutableListOf<String>()
        val all = mutableListOf<String>()
        db.query("PRAGMA index_list(`external_health_record`)").use { c ->
            val nameIdx = c.getColumnIndexOrThrow("name")
            val uniqueIdx = c.getColumnIndexOrThrow("unique")
            while (c.moveToNext()) {
                val name = c.getString(nameIdx)
                all += name
                if (c.getInt(uniqueIdx) == 1) unique += name
            }
        }
        assertTrue("指纹索引必须唯一", unique.contains("index_external_health_record_fingerprint"))
        assertTrue(all.contains("index_external_health_record_recordDate_recordType"))
        assertTrue(all.contains("index_external_health_record_recordType_sourcePackage_externalRecordId"))
        assertTrue(all.contains("index_external_health_record_deletedAt"))
        db.close()
    }

    @Test
    fun `迁移不动旧表数据`() {
        val db = openV26()
        db.execSQL("INSERT INTO food_log (foodName, kcal) VALUES ('米饭', 116.0)")
        db.execSQL("INSERT INTO health_connect_daily_snapshot (date, steps) VALUES ('2026-12-07', 8000)")

        AppDatabase.MIGRATION_26_27.migrate(db)

        db.query("SELECT foodName, kcal FROM food_log").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("米饭", c.getString(0))
            assertEquals(116.0, c.getDouble(1), 0.001)
        }
        db.query("SELECT steps FROM health_connect_daily_snapshot WHERE date='2026-12-07'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(8000L, c.getLong(0))
        }
        db.close()
    }

    @Test
    fun `新表默认值符合契约`() {
        val db = openV26()
        AppDatabase.MIGRATION_26_27.migrate(db)
        db.execSQL(
            "INSERT INTO external_health_record " +
                "(`recordType`,`recordDate`,`sourcePackage`,`externalRecordId`,`fingerprint`) " +
                "VALUES ('steps','2026-12-07','com.oplus.healthservice','r1','fp1')"
        )
        db.query("SELECT startTime,endTime,primaryValue,unit,extraJson,lastModifiedTime,importedAt,deletedAt FROM external_health_record").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(0L, c.getLong(0))
            assertEquals(0L, c.getLong(1))
            assertEquals(0.0, c.getDouble(2), 0.0)
            assertEquals("", c.getString(3))
            assertEquals("", c.getString(4))
            assertEquals(0L, c.getLong(5))
            assertEquals(0L, c.getLong(6))
            assertTrue(c.isNull(7))
        }
        db.close()
    }
}

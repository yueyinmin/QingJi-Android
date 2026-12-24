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

/** Room 33 → 34：food_log 加 foodNameEn，旧记录英文名为空、中文名不动。 */
@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigration33To34Test {

    @Test
    fun `33到34加英文名列旧记录回退中文名`() {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_33_34_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(33) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `food_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`date` TEXT NOT NULL, `mealType` TEXT NOT NULL, `foodName` TEXT NOT NULL, " +
                            "`grams` REAL NOT NULL, `kcal` REAL NOT NULL)"
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val db = factory.create(config).writableDatabase
        db.execSQL(
            "INSERT INTO `food_log` (date,mealType,foodName,grams,kcal) VALUES ('2026-12-24','lunch','馒头',100.0,223.0)"
        )
        AppDatabase.MIGRATION_33_34.migrate(db)
        val c = db.query("SELECT foodName,foodNameEn FROM `food_log`")
        assertTrue(c.moveToFirst())
        assertEquals("馒头", c.getString(c.getColumnIndex("foodName")))
        assertEquals("", c.getString(c.getColumnIndex("foodNameEn")))
        c.close()
    }
}

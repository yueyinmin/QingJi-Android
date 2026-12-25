package com.qingji.app.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Room 34 → 35：food_log 加 stickerPath，旧记录贴纸为空（历史餐不补生成）。 */
@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigration34To35Test {

    @Test
    fun `34到35加贴纸列旧记录为空`() {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_34_35_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(34) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `food_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`date` TEXT NOT NULL, `mealType` TEXT NOT NULL, `foodName` TEXT NOT NULL, " +
                            "`foodNameEn` TEXT NOT NULL DEFAULT '', `grams` REAL NOT NULL, " +
                            "`kcal` REAL NOT NULL, `imagePath` TEXT, `createdAt` INTEGER NOT NULL)"
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val db = factory.create(config).writableDatabase
        db.execSQL(
            "INSERT INTO `food_log` (date,mealType,foodName,grams,kcal,imagePath,createdAt) " +
                "VALUES ('2026-12-24','lunch','牛肉面',450.0,600.0,'/tmp/meal.jpg',100)"
        )
        AppDatabase.MIGRATION_34_35.migrate(db)
        val c = db.query("SELECT foodName,imagePath,stickerPath FROM `food_log`")
        assertTrue(c.moveToFirst())
        assertEquals("牛肉面", c.getString(c.getColumnIndex("foodName")))
        assertEquals("/tmp/meal.jpg", c.getString(c.getColumnIndex("imagePath")))
        assertNull(c.getString(c.getColumnIndex("stickerPath")))
        c.close()
        db.close()
    }
}

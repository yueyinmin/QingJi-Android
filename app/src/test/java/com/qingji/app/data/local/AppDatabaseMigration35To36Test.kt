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

/** Room 35 → 36：food_log 加 stickerRegion，旧记录区域为空（贴纸走连通域分件）。 */
@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigration35To36Test {

    @Test
    fun `35到36加分件区域列旧记录为空`() {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_35_36_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(35) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `food_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`date` TEXT NOT NULL, `mealType` TEXT NOT NULL, `foodName` TEXT NOT NULL, " +
                            "`foodNameEn` TEXT NOT NULL DEFAULT '', `grams` REAL NOT NULL, " +
                            "`kcal` REAL NOT NULL, `imagePath` TEXT, `stickerPath` TEXT, " +
                            "`createdAt` INTEGER NOT NULL)"
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val db = factory.create(config).writableDatabase
        db.execSQL(
            "INSERT INTO `food_log` (date,mealType,foodName,grams,kcal,imagePath,stickerPath,createdAt) " +
                "VALUES ('2026-12-25','lunch','番茄炒蛋',200.0,220.0,'/tmp/meal.jpg','/tmp/sticker.png',100)"
        )
        AppDatabase.MIGRATION_35_36.migrate(db)
        val c = db.query("SELECT foodName,stickerPath,stickerRegion FROM `food_log`")
        assertTrue(c.moveToFirst())
        assertEquals("番茄炒蛋", c.getString(c.getColumnIndex("foodName")))
        assertEquals("/tmp/sticker.png", c.getString(c.getColumnIndex("stickerPath")))
        assertNull(c.getString(c.getColumnIndex("stickerRegion")))
        c.close()
        db.close()
    }
}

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

/** Room 36 → 37：body_measure 加 neckCm（颈围，海军法需要），旧围度记录颈围为空。 */
@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigration36To37Test {

    @Test
    fun `36到37加颈围列旧记录为空`() {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_36_37_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(36) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `body_measure` (`date` TEXT NOT NULL, `waistCm` REAL, " +
                            "`chestCm` REAL, `hipCm` REAL, `thighCm` REAL, `armCm` REAL, " +
                            "`note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`date`))"
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val db = factory.create(config).writableDatabase
        db.execSQL(
            "INSERT INTO `body_measure` (date,waistCm,note,createdAt) " +
                "VALUES ('2026-12-25',85.0,'',100)"
        )
        AppDatabase.MIGRATION_36_37.migrate(db)
        val c = db.query("SELECT waistCm,neckCm FROM `body_measure`")
        assertTrue(c.moveToFirst())
        assertEquals(85.0, c.getDouble(c.getColumnIndex("waistCm")), 0.001)
        assertNull(c.getString(c.getColumnIndex("neckCm")))
        c.close()
        db.close()
    }
}

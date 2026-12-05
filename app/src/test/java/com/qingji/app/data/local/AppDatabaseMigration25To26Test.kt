package com.qingji.app.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigration25To26Test {
    @Test
    fun migrationAddsDefaultInputModeWithMinutesDefault() {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_25_26_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(25) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `exercise` (`uuid` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                            "`category` TEXT NOT NULL DEFAULT '', `recordType` TEXT NOT NULL DEFAULT '', " +
                            "PRIMARY KEY(`uuid`))"
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val db = factory.create(config).writableDatabase
        db.execSQL("INSERT INTO exercise (uuid,name) VALUES ('old-1','老动作')")

        AppDatabase.MIGRATION_25_26.migrate(db)

        val mode = db.query("SELECT defaultInputMode FROM exercise WHERE uuid='old-1'").use { c ->
            c.moveToFirst(); c.getString(0)
        }
        assertEquals("minutes", mode)
        db.close()
    }
}

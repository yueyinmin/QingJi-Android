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
class AppDatabaseMigration27To28Test {
    @Test
    fun migrationAddsDiaryMoodWithEmptyDefault() {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_27_28_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(27) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `diary` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`date` TEXT NOT NULL, `rating` INTEGER NOT NULL, `content` TEXT NOT NULL, " +
                            "`imagePaths` TEXT NOT NULL, `weightKg` REAL, `updatedAt` INTEGER NOT NULL)"
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val db = factory.create(config).writableDatabase
        db.execSQL("INSERT INTO diary (date,rating,content,imagePaths,updatedAt) VALUES ('2026-12-13',5,'旧日记','',1)")

        AppDatabase.MIGRATION_27_28.migrate(db)

        val mood = db.query("SELECT mood FROM diary").use { c -> c.moveToFirst(); c.getString(0) }
        assertEquals("", mood)
        db.close()
    }
}

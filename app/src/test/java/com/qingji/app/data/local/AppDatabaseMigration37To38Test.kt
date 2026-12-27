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

/**
 * Room 37 → 38：food_log 加 stickerKind/stickerAlgoVer，
 * 存量按旧文件名前缀回填 kind（含 part/shared），无标记保持 null。
 */
@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigration37To38Test {

    @Test
    fun `37到38加贴纸kind列并按文件名前缀回填`() {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("migration_37_38_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(37) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `food_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`date` TEXT NOT NULL, `mealType` TEXT NOT NULL, `foodName` TEXT NOT NULL, " +
                            "`foodNameEn` TEXT NOT NULL DEFAULT '', `grams` REAL NOT NULL, " +
                            "`kcal` REAL NOT NULL, `proteinG` REAL NOT NULL, `carbG` REAL NOT NULL, " +
                            "`fatG` REAL NOT NULL, `fiberG` REAL NOT NULL DEFAULT 0.0, " +
                            "`sodiumMg` REAL NOT NULL DEFAULT 0.0, " +
                            "`calciumMg` REAL NOT NULL DEFAULT 0.0, `source` TEXT NOT NULL, " +
                            "`aiConfidence` REAL, `imagePath` TEXT, `stickerPath` TEXT, " +
                            "`stickerRegion` TEXT, `createdAt` INTEGER NOT NULL)"
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val db = factory.create(config).writableDatabase
        fun insert(name: String, sticker: String?) {
            db.execSQL(
                "INSERT INTO `food_log` (date,mealType,foodName,grams,kcal,proteinG,carbG," +
                    "fatG,source,stickerPath,createdAt) VALUES " +
                    "('2026-12-27','lunch',?,100,100,0,0,0,'image',?,100)",
                arrayOf<Any?>(name, sticker)
            )
        }
        insert("方图", "/data/stickers/sticker_sq_aaa.png")
        insert("分件方图", "/data/stickers/sticker_sq_part_bbb.png")
        insert("共用ML", "/data/stickers/sticker_ml_shared_ccc.png")
        insert("U2", "/data/stickers/sticker_u2_ddd.png")
        insert("离线", "/data/stickers/sticker_off_eee.png")
        insert("无标记旧图", "/data/stickers/old_fff.png")
        insert("无贴纸", null)

        AppDatabase.MIGRATION_37_38.migrate(db)

        val kinds = mutableMapOf<String, String?>()
        val c = db.query("SELECT foodName,stickerKind,stickerAlgoVer FROM `food_log` ORDER BY id")
        while (c.moveToNext()) {
            kinds[c.getString(0)] = if (c.isNull(1)) null else c.getString(1)
            assertEquals(0, c.getInt(2))
        }
        c.close()
        assertEquals("FALLBACK_SQUARE", kinds["方图"])
        assertEquals("FALLBACK_SQUARE_PART", kinds["分件方图"])
        assertEquals("ML_KIT_SHARED", kinds["共用ML"])
        assertEquals("U2NETP", kinds["U2"])
        assertEquals("OFFLINE_CUTOUT", kinds["离线"])
        assertNull(kinds["无标记旧图"])
        assertNull(kinds["无贴纸"])
        assertTrue(AppDatabase.SCHEMA_VERSION == 38)
        db.close()
    }
}

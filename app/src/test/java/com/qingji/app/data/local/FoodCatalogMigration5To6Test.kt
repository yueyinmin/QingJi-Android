package com.qingji.app.data.local

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 英文名第二项：标准库 Room v5 → v6 加 name_en 列。
 * 迁移不丢旧行、新列默认空串；英文名可被 DAO 搜索命中（大小写不敏感），中文搜索不受影响。
 */
@RunWith(RobolectricTestRunner::class)
class FoodCatalogMigration5To6Test {

    @Test
    fun migrationAddsNameEnWithEmptyDefaultAndKeepsRows() {
        val factory = FrameworkSQLiteOpenHelperFactory()
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext()
        )
            .name("food_catalog_migration_5_6_test.db")
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `food_catalog` (`food_id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                            "`aliases` TEXT NOT NULL, `pinyin` TEXT NOT NULL, `pinyin_full` TEXT NOT NULL, " +
                            "`category` TEXT NOT NULL, `subcategory` TEXT NOT NULL, `energy_kcal` REAL NOT NULL, " +
                            "`protein` REAL NOT NULL, `fat` REAL NOT NULL, `carbs` REAL NOT NULL, `fiber` REAL, " +
                            "`sodium` REAL, `sugar` REAL, `calcium` REAL, `basis_grams` REAL NOT NULL, " +
                            "`default_grams` REAL NOT NULL, `portion_note` TEXT NOT NULL, `source_id` TEXT NOT NULL, " +
                            "`source_note` TEXT NOT NULL, `audit_status` INTEGER NOT NULL, " +
                            "`catalog_version` TEXT NOT NULL, PRIMARY KEY(`food_id`))"
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val db = factory.create(config).writableDatabase
        db.execSQL(
            "INSERT INTO food_catalog (food_id,name,aliases,pinyin,pinyin_full,category,subcategory," +
                "energy_kcal,protein,fat,carbs,basis_grams,default_grams,portion_note,source_id,source_note," +
                "audit_status,catalog_version) VALUES " +
                "(100001,'米饭（熟）','米饭','mf','mifan','主食','米饭',116,2.6,0.3,25.9,100,150,'','CNFCT-APPROX','',0,'0.9')"
        )

        FoodCatalogDatabase.MIGRATION_5_6.migrate(db)

        val row = db.query("SELECT name, name_en FROM food_catalog WHERE food_id=100001").use { c ->
            assertTrue(c.moveToFirst())
            c.getString(0) to c.getString(1)
        }
        assertEquals("米饭（熟）", row.first)
        assertEquals("", row.second)
        db.close()
    }

    @Test
    fun daoSearchMatchesEnglishNameCaseInsensitive() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            FoodCatalogDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val sql = db.openHelper.writableDatabase
            sql.execSQL(
                "INSERT INTO food_catalog (food_id,name,aliases,pinyin,pinyin_full,category,subcategory," +
                    "energy_kcal,protein,fat,carbs,basis_grams,default_grams,portion_note,source_id,source_note," +
                    "audit_status,catalog_version,name_en) VALUES " +
                    "(100171,'麻婆豆腐','','mpdf','mapodoufu','家常菜','豆制品',120,7.0,8.0,4.0,100,150,'','CNFCT-APPROX','',0,'0.9','Mapo tofu')," +
                    "(200241,'梅菜扣肉','','mckr','meicaikourou','蒸菜','蒸菜',300,10.0,28.0,3.0,100,100,'','laoxiangji','',0,'0.9','Pork belly with preserved mustard greens')"
            )
            val dao = db.catalogDao()
            // 英文名搜得到（仓库层会先转小写，DAO 的 LIKE 对 ASCII 也不分大小写）
            assertEquals(listOf("麻婆豆腐"), dao.search("mapo").map { it.name })
            assertEquals(listOf("麻婆豆腐"), dao.search("Mapo Tofu").map { it.name })
            assertEquals("Mapo tofu", dao.search("mapo").single().nameEn)
            // 中文名/拼音照常
            assertTrue(dao.search("豆腐").any { it.name == "麻婆豆腐" })
            assertTrue(dao.search("mpdf").any { it.name == "麻婆豆腐" })
            // 品牌维度英文搜索只在本品牌内命中
            assertEquals(
                listOf("梅菜扣肉"),
                dao.searchByBrand("laoxiangji", "pork belly").map { it.name }
            )
            assertTrue(dao.searchByBrand("kfc", "pork belly").isEmpty())
        } finally {
            db.close()
        }
    }
}

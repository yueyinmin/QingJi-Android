package com.qingji.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 英文名第二项：随包资产库 name_en 全量校验。
 * 1249 条一条不缺、一条不空（2026-12-26 去重后）；专有名词抽检；真实资产库上英文搜索能命中。
 */
@RunWith(RobolectricTestRunner::class)
class FoodCatalogNameEnTest {

    private fun openDb(name: String): FoodCatalogDatabase =
        Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            FoodCatalogDatabase::class.java,
            name
        )
            .createFromAsset("database/food_catalog.db")
            .addMigrations(FoodCatalogDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

    @Test
    fun `资产库1249条英文名全覆盖无空值`() = runBlocking<Unit> {
        openDb("name_en_coverage.db").use { db ->
            val total = db.openHelper.readableDatabase
                .query("SELECT COUNT(*) FROM food_catalog").use { c -> c.moveToFirst(); c.getInt(0) }
            val filled = db.openHelper.readableDatabase
                .query("SELECT COUNT(*) FROM food_catalog WHERE name_en <> ''")
                .use { c -> c.moveToFirst(); c.getInt(0) }
            assertEquals(1249, total)
            assertEquals(1249, filled)
        }
    }

    @Test
    fun `专有名词与品牌菜英文名抽检`() = runBlocking<Unit> {
        openDb("name_en_spot.db").use { db ->
            val dao = db.catalogDao()
            assertEquals("Cooked rice", dao.findById(100001)?.nameEn)
            assertEquals("Mapo tofu", dao.findById(100171)?.nameEn)
            assertEquals("Jianbing", dao.findById(100047)?.nameEn)
            assertEquals("Roujiamo", dao.findById(100629)?.nameEn)
            assertEquals("Feixi old hen soup", dao.findById(200086)?.nameEn)
            assertEquals("KFC · Zinger burger", dao.findById(210001)?.nameEn)
            // 2026-12-26 去重品牌前缀：麦当劳·巨无霸，中英文同步
            assertEquals("McDonald's · Big Mac", dao.findById(210026)?.nameEn)
            assertEquals("Häagen-Dazs vanilla ice cream", dao.findById(210160)?.nameEn)
        }
    }

    @Test
    fun `真实资产库英文搜索命中且中文不变`() = runBlocking<Unit> {
        openDb("name_en_search.db").use { db ->
            val dao = db.catalogDao()
            assertTrue(dao.search("mapo tofu").any { it.name == "麻婆豆腐" })
            assertTrue(dao.search("big mac").any { it.name == "麦当劳·巨无霸" })
            assertTrue(dao.search("麻婆豆腐").any { it.nameEn == "Mapo tofu" })
            assertTrue(
                dao.searchByBrand("laoxiangji", "feixi old hen")
                    .any { it.name == "肥西老母鸡汤" }
            )
        }
    }

    private inline fun <T> FoodCatalogDatabase.use(block: (FoodCatalogDatabase) -> T): T =
        try { block(this) } finally { close() }
}

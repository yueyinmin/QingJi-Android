package com.qingji.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 老乡鸡堂食入库回归测试（标准库 v0.6 / Room v4）。
 * 直接打开 assets 里的 food_catalog.db，验证：品牌动态数据、堂食 285 条
 * （2026-12-26 去重删 16 条真重复后）、
 * 溯源关联、旧数据（654 + OmniFood8K）一个不丢。
 */
@RunWith(RobolectricTestRunner::class)
class FoodCatalogLaoxiangjiTest {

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

    private fun FoodCatalogDatabase.queryCount(sql: String): Int =
        openHelper.readableDatabase.query(sql).use { c ->
            c.moveToFirst()
            c.getInt(0)
        }

    @Test
    fun `主表1249条 老乡鸡285条进主表且全部未审核`() = runBlocking<Unit> {
        openDb("lxj_main.db").use { db ->
            assertEquals(1249, db.queryCount("SELECT COUNT(*) FROM food_catalog"))
            assertEquals(
                285,
                db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE source_id='laoxiangji'")
            )
            // 无 LICENSE → 不标已核对（红线：机器结构化 ≠ 人工核对）
            assertEquals(
                285,
                db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE source_id='laoxiangji' AND audit_status=0")
            )
            // 旧数据不丢
            assertEquals(
                654,
                db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE source_id='CNFCT-APPROX'")
            )
            // 2026-12-26 去重：16 条数值接近的 OmniFood 同名条合并进通用主条，
            // 主表已核对 166 → 150（food_entity 细账仍 166，见 ReviewMarksTest）
            assertEquals(
                150,
                db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE source_id='OmniFood8K' AND audit_status=1")
            )
        }
    }

    @Test
    fun `0千卡整理 两轮回填去重后122道有出处 仅2道包装标示保持零`() = runBlocking<Unit> {
        openDb("lxj_zero_kcal.db").use { db ->
            // 第一轮 40 道 + 第二轮 94 道 = 136 道有出处（source_note 留痕）；
            // 2026-12-26 去重删掉其中 14 道真重复，剩 122 道。
            assertEquals(
                122,
                db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE source_id='laoxiangji' AND source_note LIKE '%热量估算%'")
            )
            // 283/285 有热量（去重删的 16 条都有热量）；剩 2 道是矿泉水/无糖可乐这类包装标示 0，保守留空。
            assertEquals(
                2,
                db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE source_id='laoxiangji' AND energy_kcal<=0")
            )
            assertEquals(
                283,
                db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE source_id='laoxiangji' AND energy_kcal>0")
            )
            fun kcalOf(name: String): Double = db.openHelper.readableDatabase.query(
                "SELECT energy_kcal FROM food_catalog WHERE name=? AND source_id='laoxiangji'",
                arrayOf(name)
            ).use { c -> assertTrue(c.moveToFirst()); c.getDouble(0) }
            // 番茄鸡蛋面老乡鸡条与通用条同名同值，2026-12-26 去重已删，
            // 只剩通用条 135 kcal/100g（kcalOf 查老乡鸡应查不到，用计数断言）
            assertEquals(
                0,
                db.queryCount(
                    "SELECT COUNT(*) FROM food_catalog " +
                        "WHERE name='番茄鸡蛋面' AND source_id='laoxiangji'"
                )
            )
            assertEquals(
                135.0,
                db.openHelper.readableDatabase.query(
                    "SELECT energy_kcal FROM food_catalog WHERE food_id=100071"
                ).use { c -> assertTrue(c.moveToFirst()); c.getDouble(0) },
                0.0
            )
            // 第二轮同类近似：大排面 = 排骨面锚点 160 kcal/100g（非官方值，note 有出处）
            assertEquals(160.0, kcalOf("大排面"), 0.0)
        }
    }

    @Test
    fun `品牌由数据库驱动 老乡鸡居首 六大快餐品牌在列`() = runBlocking<Unit> {
        openDb("lxj_brand.db").use { db ->
            val brands = db.brandCatalogDao().findEnabledBrands()
            // 0.8：老乡鸡 + 肯德基/麦当劳/华莱士/塔斯汀/必胜客/达美乐
            assertEquals(7, brands.size)
            assertEquals("laoxiangji", brands[0].brandId)
            assertEquals("老乡鸡", brands[0].name)
            val ids = brands.map { it.brandId }
            assertTrue(ids.containsAll(listOf("kfc", "mcdonalds", "hls", "tastien", "pizzahut", "dominos")))
        }
    }

    @Test
    fun `溯源卡入库 加工等级与报告页码在案`() = runBlocking<Unit> {
        openDb("lxj_trace.db").use { db ->
            assertEquals(176, db.brandCatalogDao().traceCount())
            // 抽查：梅菜扣肉 = 半预制，报告第 129 页，关联到主表行
            val trace = db.openHelper.readableDatabase.query(
                "SELECT t.dishFoodId, t.processingLevel, t.reportPage FROM brand_dish_trace t " +
                    "WHERE t.dishName='梅菜扣肉'"
            ).use { c ->
                assertTrue(c.moveToFirst())
                Triple(c.getString(0), c.getString(1), c.getInt(2))
            }
            assertEquals("SEMI_PREPARED", trace.second)
            assertEquals(129, trace.third)
            val foodName = db.openHelper.readableDatabase.query(
                "SELECT name FROM food_catalog WHERE food_id=?", arrayOf(trace.first)
            ).use { c ->
                assertTrue(c.moveToFirst()); c.getString(0)
            }
            assertTrue("溯源卡应关联到主表的梅菜扣肉，实际: $foodName", foodName.contains("梅菜扣肉"))
            // 原料来源带供应商
            val ings = db.brandCatalogDao().ingredientsForDish(trace.first)
            assertTrue(ings.size >= 2)
            assertTrue(ings.any { it.supplier.contains("公司") })
            // 中央厨房加工流程在案
            assertTrue(db.brandCatalogDao().processingForDish(trace.first).isNotEmpty())
        }
    }

    @Test
    fun `搜索能命中老乡鸡菜品 拼音别名可用`() = runBlocking<Unit> {
        openDb("lxj_search.db").use { db ->
            // 中文名
            assertTrue(db.catalogDao().search("梅菜扣肉").any { it.sourceId == "laoxiangji" })
            // 拼音首字母（dinein 数据自带 pinyin 字段：梅菜扣肉 = méi cài kòu ròu）
            assertTrue(db.catalogDao().search("mckr").any { it.sourceId == "laoxiangji" && it.name.contains("梅菜扣肉") })
        }
    }

    private inline fun <T> FoodCatalogDatabase.use(block: (FoodCatalogDatabase) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }
}

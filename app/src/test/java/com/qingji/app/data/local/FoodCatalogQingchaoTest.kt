package com.qingji.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.domain.NutritionMatch
import com.qingji.app.domain.Per100g
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 清炒校库防回潮（2026-12-29，CATALOG_VERSION 1.3-qingchao）：
 * 26 条纯素清炒异常高值已按同名锚点/生鲜基础值+吸油校每 100g，
 * 含肉蛋豆 4 条高值保留，总数仍 1249。
 * 逐组依据见 tools/food_import/calibrate_qingchao_2026_12_29.py。
 */
@RunWith(RobolectricTestRunner::class)
class FoodCatalogQingchaoTest {

    private lateinit var db: FoodCatalogDatabase

    @Before
    fun setUp() {
        db = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            FoodCatalogDatabase::class.java,
            "qingchao_test.db"
        )
            .createFromAsset("database/food_catalog.db")
            .addMigrations(FoodCatalogDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .fallbackToDestructiveMigration()
            .build()
    }

    @After
    fun tearDown() { db.close() }

    @Test
    fun `校库后纯素清炒无异常高值且总数不变`() = runBlocking {
        assertEquals(1249, db.catalogDao().count())
        val qingchao = db.catalogDao().findAll().filter { it.name.startsWith("清炒") }
        assertEquals(58, qingchao.size)
        val suspect = qingchao.filter {
            NutritionMatch.isSuspectLightEntry(
                it.name,
                Per100g(it.energyKcal, it.protein, it.carbs, it.fat)
            )
        }
        assertTrue("纯素清炒仍有异常条目：${suspect.map { it.name }}", suspect.isEmpty())
        // 英文别名同口径：校后条目英文名也不能命中异常判定
        val suspectEn = qingchao.filter {
            it.nameEn.isNotBlank() && NutritionMatch.isSuspectLightEntry(
                it.nameEn,
                Per100g(it.energyKcal, it.protein, it.carbs, it.fat)
            )
        }
        assertTrue("英文名仍命中异常判定：${suspectEn.map { it.name }}", suspectEn.isEmpty())
    }

    @Test
    fun `锚点组与代表条目数值已校`() = runBlocking {
        // A 组同名锚点：Omni 条与 CNFCT 主条同值
        assertEquals(55.0, db.catalogDao().findById(100741)!!.energyKcal, 0.01)
        assertEquals(58.0, db.catalogDao().findById(100670)!!.energyKcal, 0.01)
        assertEquals(82.0, db.catalogDao().findById(100679)!!.energyKcal, 0.01)
        // B 组代表：最高值白豆角、淀粉类玉米粒/毛豆
        assertEquals(72.0, db.catalogDao().findById(100771)!!.energyKcal, 0.01)
        assertEquals(139.0, db.catalogDao().findById(100676)!!.energyKcal, 0.01)
        assertEquals(150.0, db.catalogDao().findById(100703)!!.energyKcal, 0.01)
        // C 组含肉蛋豆高值保留不校
        assertTrue(db.catalogDao().findById(100752)!!.energyKcal > 200.0)
        assertTrue(db.catalogDao().findById(100774)!!.energyKcal > 200.0)
    }
}

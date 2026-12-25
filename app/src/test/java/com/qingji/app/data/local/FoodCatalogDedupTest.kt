package com.qingji.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.domain.FoodAliasPatchLoader
import com.qingji.app.domain.FoodCatalogDedup
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 食物库去重引用完整性（2026-12-26，1281 → 1249 条）。
 * 直接打开 assets 里的 food_catalog.db，固化四件事：
 *   1. 删除 id 一个不在、保留 id 一个不少（映射见 FoodCatalogDedup）；
 *   2. 45 条品牌改名中英文同步（name 带品牌前缀、name_en 带英文品牌前缀）；
 *   3. 按 id 引用的地方不断链：别名补丁候选、溯源三表 dishFoodId；
 *   4. 剩余同名只剩整份口径待校的 18 组，多一组少一组都要有人复核。
 * 收藏按名字迁移的纯逻辑也在此覆盖。
 */
@RunWith(RobolectricTestRunner::class)
class FoodCatalogDedupTest {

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

    private inline fun <T> FoodCatalogDatabase.use(block: (FoodCatalogDatabase) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }

    @Test
    fun `删除id不在库 保留id都在库`() = runBlocking<Unit> {
        openDb("dedup_ids.db").use { db ->
            assertEquals(1249, db.queryCount("SELECT COUNT(*) FROM food_catalog"))
            assertEquals(32, FoodCatalogDedup.DELETED_ID_TO_KEEPER.size)
            for ((deleted, keeper) in FoodCatalogDedup.DELETED_ID_TO_KEEPER) {
                assertEquals(
                    "删除 id $deleted 应不在库",
                    0, db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE food_id=$deleted")
                )
                assertEquals(
                    "保留 id $keeper 应在库",
                    1, db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE food_id=$keeper")
                )
            }
        }
    }

    @Test
    fun `品牌改名45条中英文同步`() = runBlocking<Unit> {
        openDb("dedup_rename.db").use { db ->
            assertEquals(45, FoodCatalogDedup.RENAMED_ID_TO_NEW_NAME.size)
            for ((id, newName) in FoodCatalogDedup.RENAMED_ID_TO_NEW_NAME) {
                val food = db.catalogDao().findById(id)
                assertTrue("改名 id $id 应在库", food != null)
                assertEquals(newName, food!!.name)
                assertTrue(
                    "$newName 的 name_en 应带英文品牌前缀，实际 ${food.nameEn}",
                    food.nameEn.contains(" · ")
                )
            }
            // 搜菜名仍能命中品牌条（名字包含匹配，不靠撞名别名）
            assertTrue(db.catalogDao().search("剁椒鱼头").any { it.name == "老乡鸡·剁椒鱼头" })
            assertTrue(db.catalogDao().search("薯条").any { it.name == "肯德基·薯条" })
        }
    }

    @Test
    fun `撞名别名18处已删`() = runBlocking<Unit> {
        val deletedAliases = listOf(
            210006L to "鸡肉卷",
            210009L to "奥尔良烤翅",
            210009L to "奥尔良鸡翅",
            210011L to "鸡米花",
            210012L to "炸薯条",
            210015L to "蛋挞",
            210017L to "圣代",
            210018L to "圣代",
            210061L to "鸡肉卷",
            210067L to "炸鸡腿",
            210072L to "炸薯条",
            210077L to "香辣鸡腿堡",
            210089L to "奥尔良鸡翅",
            210090L to "薯条",
            210093L to "上校鸡块",
            210094L to "鸡米花",
            210100L to "无糖可乐",
            210106L to "肉酱意面",
        )
        openDb("dedup_alias.db").use { db ->
            for ((id, alias) in deletedAliases) {
                val food = db.catalogDao().findById(id)!!
                assertTrue(
                    "${food.name} 不应再有撞名别名「$alias」，实际 ${food.aliases}",
                    alias !in food.aliases.split("|")
                )
            }
        }
    }

    @Test
    fun `按id引用不断链 别名补丁与溯源三表`() = runBlocking<Unit> {
        openDb("dedup_refs.db").use { db ->
            val patch = FoodAliasPatchLoader
                .load(ApplicationProvider.getApplicationContext()).getOrThrow()
            val referenced = patch.aliases.flatMap {
                it.candidateFoodIds + listOfNotNull(it.preferredFoodId)
            }.toSet()
            for (id in referenced) {
                assertEquals(
                    "别名补丁引用的 id $id 应在库",
                    1, db.queryCount("SELECT COUNT(*) FROM food_catalog WHERE food_id=$id")
                )
            }
            for (table in listOf(
                "brand_dish_trace", "brand_dish_ingredient", "brand_dish_processing"
            )) {
                assertEquals(
                    "$table 有 dishFoodId 指向已删食物",
                    0,
                    db.queryCount(
                        "SELECT COUNT(*) FROM $table WHERE dishFoodId <> '' AND " +
                            "CAST(dishFoodId AS INTEGER) NOT IN (SELECT food_id FROM food_catalog)"
                    )
                )
            }
        }
    }

    @Test
    fun `剩余同名只剩整份口径待校18组`() = runBlocking<Unit> {
        openDb("dedup_leftover.db").use { db ->
            val names = mutableSetOf<String>()
            db.openHelper.readableDatabase.query(
                "SELECT name FROM food_catalog GROUP BY name HAVING COUNT(*) > 1"
            ).use { c -> while (c.moveToNext()) names += c.getString(0) }
            assertEquals(
                setOf("凉拌海带丝", "宫保鸡丁", "干煸四季豆", "水煮玉米", "水煮花生", "洋葱炒蛋", "清炒生菜", "清炒空心菜", "清炒菠菜", "清炒藕片", "清炒豆角", "紫菜蛋花汤", "肉末茄子", "蒜苗炒肉", "蛋炒饭", "青椒土豆丝", "青椒炒蛋", "麻婆豆腐"),
                names
            )
        }
    }

    @Test
    fun `收藏名迁移 旧名展开到新名`() {
        val catalogNames = setOf("剁椒鱼头", "老乡鸡·剁椒鱼头", "肯德基·薯条", "华莱士·薯条", "老乡鸡·薯条", "米饭（熟）")
        // 通用主条还在：保留旧名并补品牌新名（去重前两条一起点亮）
        assertEquals(
            setOf("剁椒鱼头", "老乡鸡·剁椒鱼头"),
            FoodCatalogDedup.migrateFavoriteNames(setOf("剁椒鱼头"), catalogNames)
        )
        // 旧名已不存在（纯品牌同名组）：替换成全部新名
        assertEquals(
            setOf("肯德基·薯条", "华莱士·薯条", "老乡鸡·薯条"),
            FoodCatalogDedup.migrateFavoriteNames(setOf("薯条"), catalogNames)
        )
        // 与改名无关的收藏（自建食物等）原样保留
        assertEquals(
            setOf("我自建的菜"),
            FoodCatalogDedup.migrateFavoriteNames(setOf("我自建的菜"), catalogNames)
        )
    }
}

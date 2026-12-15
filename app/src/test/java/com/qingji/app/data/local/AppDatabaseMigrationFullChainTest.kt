package com.qingji.app.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * P1-18：主库迁移链 CI 自动验证。
 *
 * 此前状态：androidTest 的 DatabaseMigrationTest 只到 v25 且 CI 不跑
 * （CI 只跑 testDebugUnitTest）；Robolectric 单测覆盖 27 步中的 14 步，
 * 1→11 共 10 步、14→15、23→24、24→25 仅靠不跑的 androidTest；
 * 全链 1→28 从未自动验证。纯本地应用跨版本升级是最不可逆的风险面。
 *
 * 本文件补齐：
 *  1. 缺失的 13 步逐级单测——用目标版本前一版的 schema 快照 createSql 回放建旧库，
 *     塞哨兵老数据，跑生产迁移，再与目标版本快照逐表逐列逐索引比对
 *     （见 MigrationSchemaHarness），并断言该步的数据语义（回填/搬运/NULL 还原）；
 *  2. ALL_MIGRATIONS 连续性：1 起步、步步衔接、终点 == SCHEMA_VERSION，
 *     以后升版漏写迁移会在这里当场失败；
 *  3. 全链 1→28：v1 快照建库 + 真实老数据，27 步连跑到当前版，
 *     终点结构与 28.json 全量比对，老数据逐项验活。
 *
 * 已有专属单测的 14 步（11→12 … 22→23、25→26 … 27→28）不在此重复逐级断言，
 * 但全链会把它们全部实际执行一遍。
 */
@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigrationFullChainTest {

    private val harness = MigrationSchemaHarness

    /** 回放 [from] 版快照建库 → 塞老数据 → 跑该步迁移 → 与 [from]+1 快照比对 → 验数据语义。 */
    private fun stepTest(
        from: Int,
        seed: (SupportSQLiteDatabase) -> Unit = {},
        verify: (SupportSQLiteDatabase) -> Unit = {}
    ) {
        val db = harness.openReplayed(
            "migration_schema_${from}_${from + 1}_test.db",
            MigrationSchemaHarness.APP_DB_DIR,
            from
        )
        try {
            seed(db)
            val migration = AppDatabase.ALL_MIGRATIONS.first { it.startVersion == from }
            assertEquals(from + 1, migration.endVersion)
            migration.migrate(db)
            harness.assertMatchesSchema(db, MigrationSchemaHarness.APP_DB_DIR, from + 1)
            verify(db)
        } finally {
            db.close()
        }
    }

    @Test
    fun `迁移列表从1连续衔接到当前版本不缺步`() {
        val migrations = AppDatabase.ALL_MIGRATIONS.sortedBy { it.startVersion }
        assertEquals(AppDatabase.SCHEMA_VERSION - 1, migrations.size)
        assertEquals(1, migrations.first().startVersion)
        assertEquals(AppDatabase.SCHEMA_VERSION, migrations.last().endVersion)
        migrations.zipWithNext { current, next ->
            assertEquals(current.startVersion + 1, current.endVersion)
            assertEquals(current.endVersion, next.startVersion)
        }
    }

    @Test
    fun `1到2新增三张表且老体重记录原样`() = stepTest(
        from = 1,
        seed = { db ->
            db.execSQL(
                "INSERT INTO weight_log (date,weightKg,bodyFat,note,createdAt) " +
                    "VALUES ('2026-01-01',80.5,20.0,'起点',100)"
            )
        },
        verify = { db ->
            db.execSQL(
                "INSERT INTO body_measure (date,waistCm,note,createdAt) " +
                    "VALUES ('2026-01-01',90.0,'',100)"
            )
            db.execSQL(
                "INSERT INTO progress_photo (date,path,note,createdAt) " +
                    "VALUES ('2026-01-01','/tmp/a.jpg','',100)"
            )
            db.execSQL(
                "INSERT INTO exercise_log (date,type,minutes,kcal,createdAt) " +
                    "VALUES ('2026-01-01','走路',30,120.0,100)"
            )
            assertEquals(80.5, harness.stringValue(db, "SELECT weightKg FROM weight_log")!!.toDouble(), 0.001)
            assertEquals("起点", harness.stringValue(db, "SELECT note FROM weight_log"))
        }
    )

    @Test
    fun `2到3食物补分类品牌收藏列且断食表建立`() = stepTest(
        from = 2,
        seed = { db ->
            db.execSQL(
                "INSERT INTO food (name,pinyin,kcalPer100g,proteinPer100g,carbPer100g," +
                    "fatPer100g,defaultGrams,source,createdAt) " +
                    "VALUES ('米饭','mifan',116,2.6,25.9,0.3,200,'preset',100)"
            )
        },
        verify = { db ->
            assertEquals("其他", harness.stringValue(db, "SELECT category FROM food"))
            assertEquals("", harness.stringValue(db, "SELECT brand FROM food"))
            assertEquals(0L, harness.longValue(db, "SELECT favorite FROM food"))
            db.execSQL(
                "INSERT INTO fasting_log (date,planHours,eatStartMinute,eatEndMinute,completed,createdAt) " +
                    "VALUES ('2026-01-01',16,720,1200,1,100)"
            )
        }
    )

    @Test
    fun `3到4运动预置表建立可用`() = stepTest(
        from = 3,
        verify = { db ->
            db.execSQL(
                "INSERT INTO exercise_preset (name,met,category,favorite) " +
                    "VALUES ('跑步',8.3,'有氧',1)"
            )
            assertEquals(1L, harness.longValue(db, "SELECT COUNT(*) FROM exercise_preset"))
        }
    )

    @Test
    fun `4到5微量营养素列与目标默认值回填`() = stepTest(
        from = 4,
        seed = { db ->
            db.execSQL(
                "INSERT INTO user_profile VALUES " +
                    "(1,'male','1990-01-01',175.0,80.0,70.0,2,2000,120,250,60,2000,'metric',100)"
            )
            db.execSQL(
                "INSERT INTO food (name,pinyin,kcalPer100g,proteinPer100g,carbPer100g," +
                    "fatPer100g,defaultGrams,source,category,brand,favorite,createdAt) " +
                    "VALUES ('米饭','mifan',116,2.6,25.9,0.3,200,'preset','主食','',1,100)"
            )
            db.execSQL(
                "INSERT INTO food_log (date,mealType,foodName,grams,kcal,proteinG,carbG,fatG,source,createdAt) " +
                    "VALUES ('2026-01-01','lunch','米饭',200,232,5.2,51.8,0.6,'manual',100)"
            )
        },
        verify = { db ->
            assertEquals(25L, harness.longValue(db, "SELECT fiberGoalG FROM user_profile"))
            assertEquals(2000L, harness.longValue(db, "SELECT sodiumGoalMg FROM user_profile"))
            assertEquals(800L, harness.longValue(db, "SELECT calciumGoalMg FROM user_profile"))
            assertEquals(0.0, harness.doubleValue(db, "SELECT fiberPer100g FROM food"), 0.001)
            assertEquals(0.0, harness.doubleValue(db, "SELECT fiberG FROM food_log"), 0.001)
            assertEquals(1L, harness.longValue(db, "SELECT favorite FROM food"))
        }
    )

    @Test
    fun `5到6自建食物搬走收藏按名保留标准食物不搬`() = stepTest(
        from = 5,
        seed = { db ->
            // 标准食物（收藏）+ 标准食物（未收藏）+ 用户自建（收藏，带真实纤维值）
            db.execSQL(
                "INSERT INTO food (name,pinyin,kcalPer100g,proteinPer100g,carbPer100g,fatPer100g," +
                    "fiberPer100g,sodiumMgPer100g,calciumMgPer100g,defaultGrams,source,category,brand,favorite,createdAt) VALUES " +
                    "('米饭','mifan',116,2.6,25.9,0.3,0.3,2,10,200,'preset','主食','',1,100)," +
                    "('馒头','mantou',223,7,47,1.1,1.3,165,15,100,'preset','主食','',0,100)," +
                    "('妈妈牌红烧肉','hongshaorou',300,15,5,25,1.5,400,20,150,'custom','家常','',1,200)"
            )
        },
        verify = { db ->
            assertFalse("旧 food 表应已删除", harness.tableExists(db, "food"))
            assertEquals(1L, harness.longValue(db, "SELECT COUNT(*) FROM user_food"))
            assertEquals(
                "妈妈牌红烧肉",
                harness.stringValue(db, "SELECT name FROM user_food")
            )
            assertEquals(
                1.5,
                harness.stringValue(db, "SELECT fiberPer100g FROM user_food")!!.toDouble(),
                0.001
            )
            // 收藏按名字记：标准库的米饭和自建的红烧肉都在，未收藏的馒头不在
            assertEquals(2L, harness.longValue(db, "SELECT COUNT(*) FROM food_favorite"))
            assertEquals(
                1L,
                harness.longValue(db, "SELECT COUNT(*) FROM food_favorite WHERE name='米饭'")
            )
            assertEquals(
                0L,
                harness.longValue(db, "SELECT COUNT(*) FROM food_favorite WHERE name='馒头'")
            )
        }
    )

    @Test
    fun `6到7运动记录补步数公里老行补0`() = stepTest(
        from = 6,
        seed = { db ->
            db.execSQL(
                "INSERT INTO exercise_log (date,type,minutes,kcal,createdAt) " +
                    "VALUES ('2026-01-01','走路',40,160.0,100)"
            )
        },
        verify = { db ->
            assertEquals(0L, harness.longValue(db, "SELECT steps FROM exercise_log"))
            assertEquals(0.0, harness.doubleValue(db, "SELECT distanceKm FROM exercise_log"), 0.001)
            assertEquals(40L, harness.longValue(db, "SELECT minutes FROM exercise_log"))
        }
    )

    @Test
    fun `7到8微量营养素假0还原为未收录真值保留`() = stepTest(
        from = 7,
        seed = { db ->
            db.execSQL(
                "INSERT INTO user_food (name,pinyin,kcalPer100g,proteinPer100g,carbPer100g,fatPer100g," +
                    "fiberPer100g,sodiumMgPer100g,calciumMgPer100g,defaultGrams,source,category,brand,favorite,createdAt) " +
                    "VALUES ('自建菜','zijian',100,10,10,2,0.0,12.5,0.0,100,'custom','其他','',0,100)"
            )
        },
        verify = { db ->
            assertNull(harness.stringValue(db, "SELECT fiberPer100g FROM user_food"))
            assertEquals(
                12.5,
                harness.stringValue(db, "SELECT sodiumMgPer100g FROM user_food")!!.toDouble(),
                0.001
            )
            assertNull(harness.stringValue(db, "SELECT calciumMgPer100g FROM user_food"))
            assertNull(harness.stringValue(db, "SELECT sugarPer100g FROM user_food"))
            assertEquals("自建菜", harness.stringValue(db, "SELECT name FROM user_food"))
        }
    )

    @Test
    fun `8到9断食自由模式列老行补0`() = stepTest(
        from = 8,
        seed = { db ->
            db.execSQL(
                "INSERT INTO fasting_log (date,planHours,eatStartMinute,eatEndMinute,completed,createdAt) " +
                    "VALUES ('2026-01-01',16,720,1200,1,100)"
            )
        },
        verify = { db ->
            assertEquals(0L, harness.longValue(db, "SELECT freeMode FROM fasting_log"))
            assertEquals(0L, harness.longValue(db, "SELECT actualMinutes FROM fasting_log"))
            assertEquals(1L, harness.longValue(db, "SELECT completed FROM fasting_log"))
        }
    )

    @Test
    fun `9到10训练中心六表建立且老数据原样`() = stepTest(
        from = 9,
        seed = { db ->
            db.execSQL(
                "INSERT INTO weight_log (date,weightKg,bodyFat,note,createdAt) " +
                    "VALUES ('2026-01-01',80.5,NULL,'迁移前',100)"
            )
        },
        verify = { db ->
            db.execSQL("INSERT INTO exercise (uuid,name) VALUES ('ex-1','卧推')")
            db.execSQL("INSERT INTO training_plan (uuid,name) VALUES ('plan-1','增肌计划')")
            assertEquals("迁移前", harness.stringValue(db, "SELECT note FROM weight_log"))
        }
    )

    @Test
    fun `10到11自律七表建立可用`() = stepTest(
        from = 10,
        verify = { db ->
            db.execSQL(
                "INSERT INTO self_discipline_goals " +
                    "(title,goalType,isEnabled,startDate,targetDays,reminderEnabled,reminderMinute,note,createdAt) " +
                    "VALUES ('早睡','habit',1,'2026-01-01',30,0,0,'',100)"
            )
            assertEquals(
                1L,
                harness.longValue(db, "SELECT COUNT(*) FROM self_discipline_goals")
            )
        }
    )

    @Test
    fun `14到15每日健康汇总表建立且日期唯一`() = stepTest(
        from = 14,
        verify = { db ->
            db.execSQL("INSERT INTO daily_health_summary (date) VALUES ('2026-01-01')")
            assertEquals(
                0.0,
                harness.doubleValue(db, "SELECT calorieIntake FROM daily_health_summary"),
                0.001
            )
            val duplicate = runCatching {
                db.execSQL("INSERT INTO daily_health_summary (date) VALUES ('2026-01-01')")
            }
            assertTrue("同日汇总必须被唯一索引挡住", duplicate.isFailure)
        }
    )

    @Test
    fun `23到24训练日模板表建立可用`() = stepTest(
        from = 23,
        verify = { db ->
            db.execSQL(
                "INSERT INTO training_plan_template (uuid,name) VALUES ('tpl-1','推日模板')"
            )
            assertEquals(
                "",
                harness.stringValue(db, "SELECT snapshotJson FROM training_plan_template")
            )
        }
    )

    @Test
    fun `24到25健康同步四表建立可用`() = stepTest(
        from = 24,
        verify = { db ->
            db.execSQL(
                "INSERT INTO health_connect_daily_snapshot " +
                    "(date,steps,distanceMeters,activeKcal,exerciseSessions,sleepMinutes," +
                    "nutritionCount,hydrationMl,weightKg,sourcesCsv,syncedAt) " +
                    "VALUES ('2026-01-01',8000,5000.0,300.0,1,420,3,1500.0,80.5,'watch',100)"
            )
            db.execSQL(
                "INSERT INTO health_connect_sync_state VALUES " +
                    "('steps','',0,0,'idle','',0,0,0)"
            )
            assertEquals(
                8000L,
                harness.longValue(db, "SELECT steps FROM health_connect_daily_snapshot")
            )
        }
    )

    @Test
    fun `全链1到28老数据逐项验活且终点结构与快照一致`() {
        val db = harness.openReplayed(
            "migration_schema_chain_1_28_test.db",
            MigrationSchemaHarness.APP_DB_DIR,
            1
        )
        try {
            // v1 时代的真实老数据：档案 / 体重 / 标准+自建食物 / 餐食 / 饮水 / 日记 / AI 配置 / 用量
            db.execSQL(
                "INSERT INTO user_profile VALUES " +
                    "(1,'male','1990-01-01',175.0,80.0,70.0,2,2000,120,250,60,2000,'metric',100)"
            )
            db.execSQL(
                "INSERT INTO weight_log (date,weightKg,bodyFat,note,createdAt) " +
                    "VALUES ('2026-01-01',80.5,20.0,'起点',100)"
            )
            db.execSQL(
                "INSERT INTO food (name,pinyin,kcalPer100g,proteinPer100g,carbPer100g," +
                    "fatPer100g,defaultGrams,source,createdAt) VALUES " +
                    "('米饭','mifan',116,2.6,25.9,0.3,200,'preset',100)," +
                    "('妈妈牌红烧肉','hongshaorou',300,15,5,25,150,'custom',200)"
            )
            db.execSQL(
                "INSERT INTO food_log (date,mealType,foodName,grams,kcal,proteinG,carbG,fatG,source,createdAt) " +
                    "VALUES ('2026-01-01','lunch','米饭',200,232,5.2,51.8,0.6,'manual',100)"
            )
            db.execSQL("INSERT INTO water_log (date,ml,createdAt) VALUES ('2026-01-01',500,100)")
            db.execSQL(
                "INSERT INTO diary (date,rating,content,imagePaths,weightKg,updatedAt) " +
                    "VALUES ('2026-01-01',4,'第一天','',80.5,100)"
            )
            db.execSQL(
                "INSERT INTO ai_config VALUES " +
                    "(1,'glm','https://example.com','glm-x','',0.7,60,100,1,100)"
            )
            db.execSQL("INSERT INTO usage_stat VALUES ('2026-01-01','ai',3)")

            for (migration in AppDatabase.ALL_MIGRATIONS.sortedBy { it.startVersion }) {
                migration.migrate(db)
                // 模拟真实用户历史：v3 时收藏了米饭，v5 时给自建菜补了纤维值
                if (migration.endVersion == 3) {
                    db.execSQL("UPDATE food SET favorite=1 WHERE name='米饭'")
                }
                if (migration.endVersion == 5) {
                    db.execSQL("UPDATE food SET fiberPer100g=1.5 WHERE name='妈妈牌红烧肉'")
                }
            }

            harness.assertMatchesSchema(
                db,
                MigrationSchemaHarness.APP_DB_DIR,
                AppDatabase.SCHEMA_VERSION
            )

            // 老数据逐项验活
            assertEquals(25L, harness.longValue(db, "SELECT fiberGoalG FROM user_profile"))
            assertEquals(0L, harness.longValue(db, "SELECT goalVersion FROM user_profile"))
            assertEquals("起点", harness.stringValue(db, "SELECT note FROM weight_log"))
            assertEquals(1L, harness.longValue(db, "SELECT COUNT(*) FROM user_food"))
            assertEquals(
                1.5,
                harness.stringValue(db, "SELECT fiberPer100g FROM user_food")!!.toDouble(),
                0.001
            )
            assertNull(harness.stringValue(db, "SELECT sugarPer100g FROM user_food"))
            assertEquals(
                "PER_100G",
                harness.stringValue(db, "SELECT nutritionBasis FROM user_food")
            )
            assertEquals(
                1L,
                harness.longValue(db, "SELECT COUNT(*) FROM food_favorite WHERE name='米饭'")
            )
            assertEquals("米饭", harness.stringValue(db, "SELECT foodName FROM food_log"))
            assertEquals(0.0, harness.doubleValue(db, "SELECT fiberG FROM food_log"), 0.001)
            assertEquals(500L, harness.longValue(db, "SELECT ml FROM water_log"))
            assertEquals("第一天", harness.stringValue(db, "SELECT content FROM diary"))
            assertEquals("", harness.stringValue(db, "SELECT mood FROM diary"))
            assertEquals("glm", harness.stringValue(db, "SELECT provider FROM ai_config"))
            assertEquals("", harness.stringValue(db, "SELECT displayName FROM ai_config"))
            assertEquals(3L, harness.longValue(db, "SELECT count FROM usage_stat"))
            // 12→13 灌的 12 行 MET 种子全链后仍在
            assertEquals(
                12L,
                harness.longValue(db, "SELECT COUNT(*) FROM exercise_calorie_config")
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun `29到30饮水加餐食名与关联老记录原样`() = stepTest(
        from = 29,
        seed = { db ->
            db.execSQL("INSERT INTO water_log (date,ml,createdAt) VALUES ('2026-12-15',500,100)")
        },
        verify = { db ->
            assertEquals(500L, harness.longValue(db, "SELECT ml FROM water_log"))
            assertEquals("", harness.stringValue(db, "SELECT note FROM water_log"))
            assertNull(harness.stringValue(db, "SELECT foodLogId FROM water_log"))
            db.execSQL(
                "INSERT INTO water_log (date,ml,createdAt,note,foodLogId) " +
                    "VALUES ('2026-12-15',270,200,'汤面',42)"
            )
            assertEquals(
                "汤面",
                harness.stringValue(db, "SELECT note FROM water_log WHERE foodLogId=42")
            )
        }
    )

    @Test
    fun `28到29自律打卡加次数老记录默认1`() = stepTest(
        from = 28,
        seed = { db ->
            db.execSQL(
                "INSERT INTO self_discipline_checkins " +
                    "(goalId,localDate,status,mood,urgeLevel,triggers,copingMethods,note,createdAt,updatedAt) " +
                    "VALUES (1,'2026-12-13','on_target','',0,'','','',100,100)"
            )
        },
        verify = { db ->
            assertEquals(
                1L,
                harness.longValue(db, "SELECT count FROM self_discipline_checkins")
            )
        }
    )
}

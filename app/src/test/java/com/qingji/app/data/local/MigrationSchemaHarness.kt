package com.qingji.app.data.local

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertTrue

/**
 * P1-18：Robolectric 迁移测试的 schema 快照回放工具。
 *
 * 背景：androidTest 的 DatabaseMigrationTest 用 MigrationTestHelper 读 schema 资产，
 * 但 CI 只跑 testDebugUnitTest、且 AGP 不把 schema 资产合并进 Robolectric 单测，
 * 所以那条链在 CI 里从未自动验证过。这里改走等价路线：
 *  1. 直接读仓库里 Room 导出的 app/schemas/<库>/<版本>.json 快照；
 *  2. 用快照里的 createSql（含索引）原样回放建出旧版库——这正是 Room 当年在
 *     那个版本建库时执行的 SQL，不是手抄的近似表结构；
 *  3. 跑生产 Migration 后，把实际库结构与目标版本快照逐表逐列逐索引比对：
 *     列名 / 类型亲和 / NOT NULL / 主键位置 / 索引（名、唯一性、列序），
 *     以及 Entity 声明了 defaultValue 时的默认值字面量。
 *
 * 默认值比对口径与 Room 运行时校验一致：Entity 没声明 defaultValue 的列，
 * Room 生成代码会标记 ignoreDefaultValue，库里有 DEFAULT 也不判不一致
 * （历史上有两处：2→3 的 food 三列、22→23 的 ai_proposal_execution 三列，
 * 迁移写了 DEFAULT 而 Entity 未声明；生产打开库时 Room 同样放行）。
 * 反过来 Entity 声明了默认值而迁移漏写/写错，这里会当场报出来。
 *
 * 找不到快照文件直接抛错失败，绝不返回空串假绿。
 */
internal object MigrationSchemaHarness {

    const val APP_DB_DIR = "com.qingji.app.data.local.AppDatabase"
    const val AI_DB_DIR = "com.qingji.app.data.local.ai.AiDatabase"

    private data class ActualColumn(
        val affinity: String,
        val notNull: Boolean,
        val defaultValue: String?,
        val pkPosition: Int
    )

    /** 在 user.dir 及其上级目录里找 app/schemas 快照（单测工作目录可能是 app/ 或仓库根）。 */
    private fun schemaFile(schemaDir: String, version: Int): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(8) {
            val current = dir ?: return@repeat
            for (relative in listOf(
                "schemas/$schemaDir/$version.json",
                "app/schemas/$schemaDir/$version.json"
            )) {
                val candidate = File(current, relative)
                if (candidate.isFile) return candidate
            }
            dir = current.parentFile
        }
        throw AssertionError(
            "找不到 schema 快照 $schemaDir/$version.json" +
                "（user.dir=${System.getProperty("user.dir")}），迁移测试不能假绿"
        )
    }

    private fun schemaJson(schemaDir: String, version: Int): JSONObject =
        JSONObject(schemaFile(schemaDir, version).readText()).getJSONObject("database")

    /** 用 [version] 版快照的 createSql 回放建库，返回可写数据库。 */
    fun openReplayed(dbName: String, schemaDir: String, version: Int): SupportSQLiteDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(dbName)
        val entities = schemaJson(schemaDir, version).getJSONArray("entities")
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    for (i in 0 until entities.length()) {
                        val entity = entities.getJSONObject(i)
                        val table = entity.getString("tableName")
                        db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                        val indices = entity.optJSONArray("indices") ?: JSONArray()
                        for (j in 0 until indices.length()) {
                            db.execSQL(
                                indices.getJSONObject(j).getString("createSql")
                                    .replace("\${TABLE_NAME}", table)
                            )
                        }
                    }
                }

                override fun onUpgrade(
                    db: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) = Unit
            }).build()
        return FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase
    }

    /** 把实际库结构与 [version] 版快照逐项比对，不一致时一次性列出全部差异。 */
    fun assertMatchesSchema(db: SupportSQLiteDatabase, schemaDir: String, version: Int) {
        val entities = schemaJson(schemaDir, version).getJSONArray("entities")
        val expectedTables = linkedMapOf<String, JSONObject>()
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            expectedTables[entity.getString("tableName")] = entity
        }

        val actualTables = mutableSetOf<String>()
        db.query(
            // android_metadata 是 Android SQLiteOpenHelper 自建的框架表，Room 校验同样忽略
            "SELECT name FROM sqlite_master WHERE type='table' " +
                "AND name NOT LIKE 'sqlite_%' AND name <> 'room_master_table' " +
                "AND name <> 'android_metadata'"
        ).use { cursor ->
            while (cursor.moveToNext()) actualTables.add(cursor.getString(0))
        }

        val mismatches = mutableListOf<String>()
        for (table in expectedTables.keys - actualTables) mismatches.add("缺表: $table")
        for (table in actualTables - expectedTables.keys) mismatches.add("多表: $table")

        for ((table, entity) in expectedTables) {
            if (table !in actualTables) continue
            compareColumns(db, table, entity, mismatches)
            compareIndices(db, table, entity, mismatches)
        }

        assertTrue(
            "迁移后结构与 schema $schemaDir/$version.json 不一致:\n" +
                mismatches.joinToString("\n"),
            mismatches.isEmpty()
        )
    }

    private fun compareColumns(
        db: SupportSQLiteDatabase,
        table: String,
        entity: JSONObject,
        mismatches: MutableList<String>
    ) {
        // PRAGMA table_info 列序: cid, name, type, notnull, dflt_value, pk
        val actual = linkedMapOf<String, ActualColumn>()
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            while (cursor.moveToNext()) {
                actual[cursor.getString(1)] = ActualColumn(
                    affinity = affinityOf(cursor.getString(2) ?: ""),
                    notNull = cursor.getInt(3) != 0,
                    defaultValue = if (cursor.isNull(4)) null else cursor.getString(4),
                    pkPosition = cursor.getInt(5)
                )
            }
        }

        val pkColumns = entity.getJSONObject("primaryKey").getJSONArray("columnNames")
        val pkOrder = (0 until pkColumns.length()).map { pkColumns.getString(it) }
        val fields = entity.getJSONArray("fields")
        val expectedNames = mutableSetOf<String>()
        for (i in 0 until fields.length()) {
            val field = fields.getJSONObject(i)
            val name = field.getString("columnName")
            expectedNames.add(name)
            val column = actual[name]
            if (column == null) {
                mismatches.add("$table 缺列: $name")
                continue
            }
            val expectedAffinity = field.getString("affinity")
            if (column.affinity != expectedAffinity) {
                mismatches.add("$table.$name 亲和 ${column.affinity} != $expectedAffinity")
            }
            val expectedNotNull = field.getBoolean("notNull")
            if (column.notNull != expectedNotNull) {
                mismatches.add("$table.$name notNull ${column.notNull} != $expectedNotNull")
            }
            val expectedPk = pkOrder.indexOf(name) + 1
            if (column.pkPosition != expectedPk) {
                mismatches.add("$table.$name 主键位置 ${column.pkPosition} != $expectedPk")
            }
            // 与 Room 一致：Entity 未声明 defaultValue 时不比对库里的 DEFAULT
            if (field.has("defaultValue")) {
                val expectedDefault = normalizeDefault(field.getString("defaultValue"))
                val actualDefault = column.defaultValue?.let { normalizeDefault(it) }
                if (actualDefault != expectedDefault) {
                    mismatches.add("$table.$name 默认值 $actualDefault != $expectedDefault")
                }
            }
        }
        for (name in actual.keys - expectedNames) mismatches.add("$table 多列: $name")
    }

    private fun compareIndices(
        db: SupportSQLiteDatabase,
        table: String,
        entity: JSONObject,
        mismatches: MutableList<String>
    ) {
        // PRAGMA index_list 列序: seq, name, unique, origin, partial
        val actual = linkedMapOf<String, Pair<Boolean, List<String>>>()
        db.query("PRAGMA index_list(`$table`)").use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1)
                if (name.startsWith("sqlite_autoindex")) continue
                val unique = cursor.getInt(2) != 0
                val columns = mutableListOf<String>()
                db.query("PRAGMA index_info(`$name`)").use { info ->
                    while (info.moveToNext()) columns.add(info.getString(2))
                }
                actual[name] = unique to columns
            }
        }

        val expected = linkedMapOf<String, Pair<Boolean, List<String>>>()
        val indices = entity.optJSONArray("indices") ?: JSONArray()
        for (i in 0 until indices.length()) {
            val index = indices.getJSONObject(i)
            val columns = index.getJSONArray("columnNames")
            expected[index.getString("name")] =
                index.getBoolean("unique") to
                    (0 until columns.length()).map { columns.getString(it) }
        }

        if (actual != expected) {
            mismatches.add("$table 索引不一致: 实际 $actual != 快照 $expected")
        }
    }

    /** SQLite 类型亲和判定（与 Room 读 PRAGMA 时的归一化口径一致）。 */
    private fun affinityOf(declaredType: String): String {
        val type = declaredType.uppercase()
        return when {
            type.contains("INT") -> "INTEGER"
            type.contains("CHAR") || type.contains("CLOB") || type.contains("TEXT") -> "TEXT"
            type.contains("BLOB") || type.isEmpty() -> "BLOB"
            type.contains("REAL") || type.contains("FLOA") || type.contains("DOUB") -> "REAL"
            else -> "NUMERIC"
        }
    }

    private fun normalizeDefault(value: String): String {
        var result = value.trim()
        while (result.length >= 2 && result.startsWith("(") && result.endsWith(")")) {
            result = result.substring(1, result.length - 1).trim()
        }
        return result
    }

    fun longValue(db: SupportSQLiteDatabase, sql: String): Long =
        db.query(sql).use { cursor ->
            assertTrue("查询无结果: $sql", cursor.moveToFirst())
            cursor.getLong(0)
        }

    /** REAL 列用数值比对：Android Cursor.getString 把 0.0 读成 "0"，字符串比对会假失败。 */
    fun doubleValue(db: SupportSQLiteDatabase, sql: String): Double =
        db.query(sql).use { cursor ->
            assertTrue("查询无结果: $sql", cursor.moveToFirst())
            cursor.getDouble(0)
        }

    fun stringValue(db: SupportSQLiteDatabase, sql: String): String? =
        db.query(sql).use { cursor ->
            assertTrue("查询无结果: $sql", cursor.moveToFirst())
            if (cursor.isNull(0)) null else cursor.getString(0)
        }

    fun tableExists(db: SupportSQLiteDatabase, table: String): Boolean =
        longValue(
            db,
            "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='$table'"
        ) > 0
}

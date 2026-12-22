package com.barberflow.app.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.RoomCatalogRepository
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Banco 2 -> 3: as colunas `stockCount` e `stockSetAt` entram em `product_variants` (ambas NULL).
 * O banco de "antes" é montado a partir do `2.json` SELADO com variação existente: nada se perde e a
 * variação antiga continua com contagem desligada (NULL).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StockMigrationTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val name = "migration-stock-count.db"

    private fun schemaFile(version: Int): File {
        val relative = "schemas/com.barberflow.app.data.AppDatabase/$version.json"
        return File(relative).takeIf { it.isFile } ?: File("android-app/$relative")
    }

    @Before
    fun setUp() {
        context.deleteDatabase(name)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(name)
    }

    /** Cria o banco exatamente como a versão [version] o criava (SQL do esquema exportado). */
    private fun createVersion(version: Int): SupportSQLiteOpenHelper {
        val schema = JSONObject(schemaFile(version).readText(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(version, schema.getInt("version"))
        val statements = ArrayList<String>()
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            statements += entity.getString("createSql").replace("\${TABLE_NAME}", table)
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    statements += indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table)
                }
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) statements += setup.getString(i)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        statements.forEach(db::execSQL)
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        helper.writableDatabase
        return helper
    }

    private fun seedCatalogVariant(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT INTO categories (id, name, sortOrder, active) VALUES ('cat-cervejas', 'Cervejas', 1, 1)")
        db.execSQL(
            "INSERT INTO products (id, categoryId, name, description, isCombo, isAlcoholic, temperatureApplies, inStock, active, sortOrder) " +
                "VALUES ('p-hnk', 'cat-cervejas', 'Heineken', '', 0, 1, 1, 1, 1, 1)",
        )
        db.execSQL(
            "INSERT INTO product_variants (id, productId, label, naturalPriceCents, coldPriceCents, naturalInStock, coldInStock, " +
                "hasReturnableDeposit, depositPriceCents, active, sortOrder) " +
                "VALUES ('v-fardo', 'p-hnk', 'Fardo c/ 12', 5990, 6490, 1, 1, 0, 0, 1, 1)",
        )
    }

    private fun columns(db: SupportSQLiteDatabase, table: String): List<String> =
        db.query("PRAGMA table_info($table)").use { c ->
            val names = ArrayList<String>()
            while (c.moveToNext()) names += c.getString(c.getColumnIndexOrThrow("name"))
            names
        }

    @Test
    fun `v2 database migrates to v3 keeping existing variant with null stock fields`() {
        val v2 = createVersion(2)
        seedCatalogVariant(v2.writableDatabase)
        val colsBefore = columns(v2.writableDatabase, "product_variants")
        assertFalse("stockCount" in colsBefore)
        assertFalse("stockSetAt" in colsBefore)
        v2.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val variant = requireNotNull(runBlocking { RoomCatalogRepository(migrated).snapshot().variant("v-fardo") })
            assertEquals("p-hnk", variant.productId)
            assertEquals("Fardo c/ 12", variant.label)
            assertEquals(5990L, variant.naturalPriceCents)
            assertEquals(6490L, variant.coldPriceCents)
            assertNull("variação existente deve ficar com stockCount nulo", variant.stockCount)
            assertNull("variação existente deve ficar com stockSetAt nulo", variant.stockSetAt)
            assertFalse(variant.isSoldOut)

            val colsAfter = columns(migrated.openHelper.writableDatabase, "product_variants")
            assertTrue("stockCount" in colsAfter)
            assertTrue("stockSetAt" in colsAfter)
            assertEquals(4, migrated.openHelper.writableDatabase.version)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `after migrating from v2 stock count can be enabled zeroed and turned off`() {
        val v2 = createVersion(2)
        seedCatalogVariant(v2.writableDatabase)
        v2.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            var now = 1_797_500_000_000L
            val repo = RoomCatalogRepository(migrated, now = { now })

            val base = requireNotNull(runBlocking { repo.snapshot().variant("v-fardo") })
            assertTrue(runBlocking { repo.saveVariant(base.copy(stockCount = 12)) })
            val enabled = requireNotNull(runBlocking { repo.snapshot().variant("v-fardo") })
            assertEquals(12, enabled.stockCount)
            assertEquals(now, enabled.stockSetAt)

            now += 5_000L
            assertTrue(runBlocking { repo.saveVariant(enabled.copy(stockCount = 0)) })
            val zeroed = requireNotNull(runBlocking { repo.snapshot().variant("v-fardo") })
            assertEquals(0, zeroed.stockCount)
            assertEquals(now, zeroed.stockSetAt)
            assertTrue(zeroed.isSoldOut)

            now += 5_000L
            assertTrue(runBlocking { repo.saveVariant(zeroed.copy(stockCount = null)) })
            val disabled = requireNotNull(runBlocking { repo.snapshot().variant("v-fardo") })
            assertNull(disabled.stockCount)
            assertNull(disabled.stockSetAt)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `running migration 2 to 3 twice is idempotent and preserves values`() {
        val v2 = createVersion(2)
        val db = v2.writableDatabase
        seedCatalogVariant(db)

        AppMigrations.MIGRATION_2_3.migrate(db)
        db.execSQL("UPDATE product_variants SET stockCount = 7, stockSetAt = 123456 WHERE id = 'v-fardo'")
        AppMigrations.MIGRATION_2_3.migrate(db)

        db.query("SELECT stockCount, stockSetAt, label FROM product_variants WHERE id = 'v-fardo'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(7, c.getInt(0))
            assertEquals(123456L, c.getLong(1))
            assertEquals("Fardo c/ 12", c.getString(2))
        }
        val cols = columns(db, "product_variants")
        assertEquals(1, cols.count { it == "stockCount" })
        assertEquals(1, cols.count { it == "stockSetAt" })
        v2.close()
    }

    @Test
    fun `v1 database migrates cleanly through v2 to v3`() {
        val v1 = createVersion(1)
        seedCatalogVariant(v1.writableDatabase)
        v1.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(4, migrated.openHelper.writableDatabase.version)
            val variant = requireNotNull(runBlocking { RoomCatalogRepository(migrated).snapshot().variant("v-fardo") })
            assertNull(variant.stockCount)
            assertNull(variant.stockSetAt)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `fresh install creates product_variants matching 3 json columns`() {
        val schema = JSONObject(schemaFile(3).readText(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(3, schema.getInt("version"))
        val fresh = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val cols = columns(fresh.openHelper.writableDatabase, "product_variants")
            assertTrue("stockCount" in cols)
            assertTrue("stockSetAt" in cols)
            val entity = (0 until schema.getJSONArray("entities").length())
                .map { schema.getJSONArray("entities").getJSONObject(it) }
                .first { it.getString("tableName") == "product_variants" }
            val declared = (0 until entity.getJSONArray("fields").length())
                .map { entity.getJSONArray("fields").getJSONObject(it).getString("columnName") }
            assertEquals(declared.toSet(), cols.toSet())
        } finally {
            fresh.close()
        }
    }
}

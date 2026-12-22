package com.barberflow.app.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.StoreSettings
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
 * Banco 1 -> 2: a coluna `cityDeliveryFeeCents` (taxa do resto da cidade) entra em `store_settings`.
 * O banco de "antes" é montado a partir do `1.json` SELADO (as mesmas tabelas que o aparelho do cliente tem hoje),
 * com dados reais de loja dentro: nada pode se perder e o campo novo tem de ler como "em branco".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CityFeeMigrationTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val name = "migration-city-fee.db"

    private fun schemaFile(version: Int): File {
        val relative = "schemas/com.barberflow.app.data.AppDatabase/$version.json"
        return File(relative).takeIf { it.isFile } ?: File("android-app/$relative")
    }

    @Before fun setUp() {
        context.deleteDatabase(name)
    }

    @After fun tearDown() {
        context.deleteDatabase(name)
    }

    /** Cria o banco exatamente como a versão 1 o criava (SQL tirado do esquema exportado). */
    private fun createVersion1(): SupportSQLiteOpenHelper {
        val schema = JSONObject(schemaFile(1).readText(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(1, schema.getInt("version"))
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
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        statements.forEach(db::execSQL)
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        helper.writableDatabase // força o onCreate
        return helper
    }

    private fun seedVersion1(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO store_settings (singleton, storeName, isOpen, useSchedule, alcoholCutoffEnabled, " +
                "alcoholStartMinute, alcoholEndMinute, minOrderCents, estimatedDeliveryMinMinutes, " +
                "estimatedDeliveryMaxMinutes, acceptPix, acceptCardOnDelivery, acceptCash, pixKey, pixHolderName, " +
                "newNumberPixFirst, maxOpenOrdersPerClient, maxUnitsPerItem, inactiveClientRetentionDays, nextOrderNumber) " +
                "VALUES (1, 'Adega Teste', 1, 0, 0, 480, 1380, 3000, 30, 45, 1, 1, 1, 'adega@exemplo.com', 'Adega Teste LTDA', 0, 2, 50, 180, 42)",
        )
        db.execSQL("INSERT INTO neighborhoods (id, name, deliveryFeeCents, sortOrder, active) VALUES ('b-centro', 'Centro', 700, 1, 1)")
        db.execSQL(
            "INSERT INTO clients (id, name, phone, nameConfirmed, savedAddress, savedNeighborhoodId, createdAt) " +
                "VALUES ('cli-1', 'Cliente Teste', '34999990000', 1, 'Rua das Palmeiras, 123', 'b-centro', 10)",
        )
    }

    private fun columns(db: SupportSQLiteDatabase, table: String): List<String> =
        db.query("PRAGMA table_info($table)").use { c ->
            val names = ArrayList<String>()
            while (c.moveToNext()) names += c.getString(c.getColumnIndexOrThrow("name"))
            names
        }

    @Test
    fun `old database opens with the new column empty and every old row intact`() {
        val v1 = createVersion1()
        seedVersion1(v1.writableDatabase)
        assertFalse("cityDeliveryFeeCents" in columns(v1.writableDatabase, "store_settings"))
        v1.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val settings = runBlocking { RoomStoreRepository(migrated).settings() }
            assertNull("campo novo lê como em branco, não como zero", settings.cityDeliveryFeeCents)
            assertEquals("Adega Teste", settings.storeName)
            assertEquals(3000L, settings.minOrderCents)
            assertEquals("adega@exemplo.com", settings.pixKey)
            assertEquals(42, runBlocking { migrated.store().settings() }?.nextOrderNumber)
            assertEquals(listOf("b-centro"), runBlocking { migrated.store().neighborhoods() }.map { it.id })
            assertEquals("Rua das Palmeiras, 123", runBlocking { migrated.dao().client("cli-1") }?.savedAddress)
            assertTrue("cityDeliveryFeeCents" in columns(migrated.openHelper.writableDatabase, "store_settings"))
            assertEquals(4, migrated.openHelper.writableDatabase.version)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `after migrating the fee can be saved as zero and as blank`() {
        val v1 = createVersion1()
        seedVersion1(v1.writableDatabase)
        v1.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RoomStoreRepository(migrated)
            runBlocking { repo.saveSettings(repo.settings().copy(cityDeliveryFeeCents = 0L)) }
            assertEquals(0L, runBlocking { repo.settings() }.cityDeliveryFeeCents)
            runBlocking { repo.saveSettings(repo.settings().copy(cityDeliveryFeeCents = 1250L)) }
            assertEquals(1250L, runBlocking { repo.settings() }.cityDeliveryFeeCents)
            runBlocking { repo.saveSettings(repo.settings().copy(cityDeliveryFeeCents = null)) }
            assertNull(runBlocking { repo.settings() }.cityDeliveryFeeCents)
            // O contador de pedidos nunca anda para trás por causa disto.
            assertEquals(42, runBlocking { migrated.store().settings() }?.nextOrderNumber)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `database with no settings row yet migrates and opens`() {
        val v1 = createVersion1()
        v1.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            assertNull(runBlocking { migrated.store().settings() })
            assertNull(runBlocking { RoomStoreRepository(migrated).settings() }.cityDeliveryFeeCents)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun `running the migration twice does not fail and does not touch data`() {
        val v1 = createVersion1()
        val db = v1.writableDatabase
        seedVersion1(db)

        AppMigrations.MIGRATION_1_2.migrate(db)
        db.execSQL("UPDATE store_settings SET cityDeliveryFeeCents = 900 WHERE singleton = 1")
        AppMigrations.MIGRATION_1_2.migrate(db)

        db.query("SELECT cityDeliveryFeeCents, storeName FROM store_settings WHERE singleton = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(900L, c.getLong(0))
            assertEquals("Adega Teste", c.getString(1))
        }
        assertEquals(1, columns(db, "store_settings").count { it == "cityDeliveryFeeCents" })
        v1.close()
    }

    @Test
    fun `fresh install creates the same schema as the sealed 2 json`() {
        val schema = JSONObject(schemaFile(2).readText(Charsets.UTF_8)).getJSONObject("database")
        assertEquals(2, schema.getInt("version"))
        val fresh = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*AppMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val cols = columns(fresh.openHelper.writableDatabase, "store_settings")
            assertTrue("cityDeliveryFeeCents" in cols)
            val entity = (0 until schema.getJSONArray("entities").length())
                .map { schema.getJSONArray("entities").getJSONObject(it) }
                .first { it.getString("tableName") == "store_settings" }
            val declared = (0 until entity.getJSONArray("fields").length())
                .map { entity.getJSONArray("fields").getJSONObject(it).getString("columnName") }
            assertEquals(declared.toSet(), cols.toSet())
        } finally {
            fresh.close()
        }
    }
}

package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.BackupValidationError
import com.barberflow.app.BackupValidationException
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Contagem de estoque (`stockCount`/`stockSetAt`) atravessa exportar/restaurar; cópia antiga restaura como NULL. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StockBackupTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After
    fun close() = db.close()

    private var clock = 1_797_500_000_000L
    private val catalog = RoomCatalogRepository(db, now = { clock })
    private val transfer = LocalDataTransfer(db, now = { clock })

    private val cat = Category("cat-cervejas", "Cervejas", sortOrder = 1)
    private val heineken = Product("p-hnk", cat.id, "Heineken", isAlcoholic = true)
    private val fardo = ProductVariant("v-fardo", heineken.id, "Fardo c/ 12", naturalPriceCents = 5990L, coldPriceCents = 6490L)
    private val lata = ProductVariant("v-lata", heineken.id, "Lata 350 ml", naturalPriceCents = 550L, coldPriceCents = 600L)
    private val litrao = ProductVariant("v-litrao", heineken.id, "Litrão", naturalPriceCents = null, coldPriceCents = 1090L)

    private fun seedBase() = runBlocking {
        catalog.saveCategory(cat)
        assertTrue(catalog.saveProduct(heineken))
    }

    private fun backupJson(): JSONObject = JSONObject(runBlocking { transfer.exportJson() })

    private fun variantRow(root: JSONObject, id: String): JSONObject {
        val arr = root.getJSONObject("tables").getJSONArray("product_variants")
        for (i in 0 until arr.length()) {
            val row = arr.getJSONObject(i)
            if (row.getString("id") == id) return row
        }
        error("Variante $id não encontrada no JSON")
    }

    @Test
    fun `stock count positive zero max and null round trip cleanly`() = runBlocking {
        seedBase()
        assertTrue(catalog.saveVariant(fardo.copy(stockCount = 15)))
        val tFardo = clock
        clock += 5_000L
        assertTrue(catalog.saveVariant(lata.copy(stockCount = 0)))
        val tLata = clock
        assertTrue(catalog.saveVariant(litrao.copy(stockCount = null)))

        val exported = backupJson()
        assertEquals(15, variantRow(exported, fardo.id).getInt("stockCount"))
        assertEquals(tFardo, variantRow(exported, fardo.id).getLong("stockSetAt"))
        assertEquals(0, variantRow(exported, lata.id).getInt("stockCount"))
        assertEquals(tLata, variantRow(exported, lata.id).getLong("stockSetAt"))
        assertTrue(variantRow(exported, litrao.id).isNull("stockCount"))
        assertTrue(variantRow(exported, litrao.id).isNull("stockSetAt"))

        // Sobrescreve os dados atuais e restaura da cópia.
        assertTrue(catalog.saveVariant(fardo.copy(stockCount = null)))
        assertTrue(catalog.saveVariant(lata.copy(stockCount = 99)))
        assertTrue(catalog.saveVariant(litrao.copy(stockCount = 4)))

        transfer.restoreJson(exported.toString())

        val restored = catalog.snapshot()
        assertEquals(15, restored.variant(fardo.id)?.stockCount)
        assertEquals(tFardo, restored.variant(fardo.id)?.stockSetAt)
        assertEquals(0, restored.variant(lata.id)?.stockCount)
        assertEquals(tLata, restored.variant(lata.id)?.stockSetAt)
        assertNull(restored.variant(litrao.id)?.stockCount)
        assertNull(restored.variant(litrao.id)?.stockSetAt)

        // Valor máximo (MAX_STOCK_COUNT) também atravessa ida e volta.
        assertTrue(catalog.saveVariant(fardo.copy(stockCount = ProductVariant.MAX_STOCK_COUNT)))
        val maxExport = backupJson()
        assertTrue(catalog.saveVariant(fardo.copy(stockCount = 1)))
        transfer.restoreJson(maxExport.toString())
        assertEquals(ProductVariant.MAX_STOCK_COUNT, catalog.snapshot().variant(fardo.id)?.stockCount)
    }

    @Test
    fun `old backup without stockCount and stockSetAt restores with nulls`() = runBlocking {
        seedBase()
        assertTrue(catalog.saveVariant(fardo.copy(stockCount = 12)))

        val old = backupJson()
        val row = variantRow(old, fardo.id)
        row.remove("stockCount")
        row.remove("stockSetAt")

        transfer.restoreJson(old.toString())

        val restored = requireNotNull(catalog.snapshot().variant(fardo.id))
        assertEquals("Fardo c/ 12", restored.label)
        assertNull(restored.stockCount)
        assertNull(restored.stockSetAt)
    }

    @Test
    fun `backup with out of range stockCount or negative stockSetAt is rejected without changing db`() = runBlocking {
        seedBase()
        assertTrue(catalog.saveVariant(fardo.copy(stockCount = 8)))
        val base = backupJson()

        val negativeStock = JSONObject(base.toString())
        variantRow(negativeStock, fardo.id).put("stockCount", -1)
        val errNeg = runCatching { transfer.restoreJson(negativeStock.toString()) }.exceptionOrNull() as? BackupValidationException
        assertNotNull(errNeg)
        assertEquals(BackupValidationError.CORRUPTED_DATA, errNeg!!.error)

        val aboveMax = JSONObject(base.toString())
        variantRow(aboveMax, fardo.id).put("stockCount", ProductVariant.MAX_STOCK_COUNT + 1)
        val errMax = runCatching { transfer.restoreJson(aboveMax.toString()) }.exceptionOrNull() as? BackupValidationException
        assertNotNull(errMax)
        assertEquals(BackupValidationError.CORRUPTED_DATA, errMax!!.error)

        val negativeSetAt = JSONObject(base.toString())
        variantRow(negativeSetAt, fardo.id).put("stockSetAt", -10L)
        val errSetAt = runCatching { transfer.restoreJson(negativeSetAt.toString()) }.exceptionOrNull() as? BackupValidationException
        assertNotNull(errSetAt)
        assertEquals(BackupValidationError.CORRUPTED_DATA, errSetAt!!.error)

        // Nada mudou no banco após as rejeições.
        assertEquals(8, catalog.snapshot().variant(fardo.id)?.stockCount)
    }
}

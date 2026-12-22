package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.BackupValidationException
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A "Taxa para o resto da cidade" atravessa exportar e restaurar; cópia antiga (sem o campo) volta como "em branco". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CityFeeBackupTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After fun close() = db.close()

    private val repo = RoomStoreRepository(db)
    private val transfer = LocalDataTransfer(db)

    private fun cityFee(): Long? = runBlocking { repo.settings().cityDeliveryFeeCents }

    private fun backupJson(): JSONObject = JSONObject(runBlocking { transfer.exportJson() })

    private fun storeSettingsRow(root: JSONObject): JSONObject =
        root.getJSONObject("tables").getJSONArray("store_settings").getJSONObject(0)

    @Test
    fun `city fee goes out and comes back`() {
        runBlocking { repo.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 1250L)) }
        val exported = backupJson()
        assertEquals(1250L, storeSettingsRow(exported).getLong("cityDeliveryFeeCents"))

        runBlocking { repo.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = null)) }
        runBlocking { transfer.restoreJson(exported.toString()) }

        assertEquals(1250L, cityFee())
    }

    @Test
    fun `free city delivery is kept as zero and not turned into blank`() {
        runBlocking { repo.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 0L)) }
        val exported = backupJson()

        runBlocking { repo.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 700L)) }
        runBlocking { transfer.restoreJson(exported.toString()) }

        assertEquals(0L, cityFee())
    }

    @Test
    fun `blank city fee goes out as null and comes back blank`() {
        runBlocking { repo.saveSettings(StoreSettings(storeName = "Adega Teste")) }
        val exported = backupJson()
        assertEquals(true, storeSettingsRow(exported).isNull("cityDeliveryFeeCents"))

        runBlocking { repo.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 900L)) }
        runBlocking { transfer.restoreJson(exported.toString()) }

        assertNull(cityFee())
    }

    @Test
    fun `old backup without the field restores as blank`() {
        runBlocking { repo.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 1250L)) }
        val old = backupJson()
        storeSettingsRow(old).remove("cityDeliveryFeeCents")

        runBlocking { transfer.restoreJson(old.toString()) }

        assertNull(cityFee())
        assertEquals("Adega Teste", runBlocking { repo.settings().storeName })
    }

    @Test
    fun `backup with an invalid city fee is refused and changes nothing`() {
        runBlocking { repo.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 1250L)) }
        val bad = backupJson()
        storeSettingsRow(bad).put("cityDeliveryFeeCents", -5L)

        val error = runCatching { runBlocking { transfer.restoreJson(bad.toString()) } }.exceptionOrNull()
        assertNotNull("taxa negativa não pode ser restaurada", error)
        assertEquals(true, error is BackupValidationException)
        assertEquals(1250L, cityFee())
    }

    @Test
    fun `client saved at Outro bairro keeps that address after a restore`() {
        runBlocking {
            db.dao().saveClient(
                ClientEntity(
                    id = "cli-city",
                    name = "Cliente Teste",
                    phone = "34999990000",
                    savedAddress = "Rua das Palmeiras, 123",
                    savedNeighborhoodId = CITY_NEIGHBORHOOD_ID,
                ),
            )
            repo.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 900L))
        }
        val exported = backupJson()

        runBlocking { transfer.restoreJson(exported.toString()) }

        assertEquals(CITY_NEIGHBORHOOD_ID, runBlocking { db.dao().client("cli-city") }?.savedNeighborhoodId)
    }
}

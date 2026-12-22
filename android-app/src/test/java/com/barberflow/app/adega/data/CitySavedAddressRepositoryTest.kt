package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreRepository
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Quando o dono cadastra um bairro novo (ou reativa um pausado), quem tinha o endereço salvo como "Outro bairro"
 * esquece só o BAIRRO salvo (o endereço, a referência e a data do último pedido ficam). Mesma regra no Room
 * de verdade e na imitação em memória, e a restauração de cópia de segurança NÃO passa por aqui.
 * Clientes e endereços fictícios.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CitySavedAddressRepositoryTest {

    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After fun close() = db.close()

    private val room = RoomStoreRepository(db)
    private val jardim = Neighborhood("nb-jardim", "Jardim", 1_000L, sortOrder = 1)
    private val centro = Neighborhood("nb-centro", "Centro", 500L, sortOrder = 2)

    /** Um lado só da regra: o que cada implementação do repositório precisa fazer igual. */
    private interface Harness {
        val store: StoreRepository
        fun addClient(id: String, neighborhoodId: String?)
        fun savedNeighborhood(id: String): String?
        fun savedAddress(id: String): String?
        fun savedReference(id: String): String?
        fun lastOrderAt(id: String): Long?
    }

    private fun roomHarness() = object : Harness {
        override val store: StoreRepository = room
        override fun addClient(id: String, neighborhoodId: String?) = runBlocking {
            db.dao().saveClient(
                ClientEntity(
                    id = id,
                    name = "Cliente $id",
                    phone = phoneOf(id),
                    savedAddress = if (neighborhoodId == null && id == "sem") null else "Rua das Palmeiras, 123, Jardim",
                    savedReference = "portão azul",
                    savedNeighborhoodId = neighborhoodId,
                    lastOrderAt = 4_321L,
                ),
            )
        }
        override fun savedNeighborhood(id: String) = runBlocking { db.adegaCustomers().client(id)!!.savedNeighborhoodId }
        override fun savedAddress(id: String) = runBlocking { db.adegaCustomers().client(id)!!.savedAddress }
        override fun savedReference(id: String) = runBlocking { db.adegaCustomers().client(id)!!.savedReference }
        override fun lastOrderAt(id: String) = runBlocking { db.adegaCustomers().client(id)!!.lastOrderAt }
    }

    private fun memoryHarness(): Harness {
        val memory = InMemoryAdega()
        return object : Harness {
            override val store: StoreRepository = memory
            override fun addClient(id: String, neighborhoodId: String?) {
                memory.addCustomer(
                    clientId = id,
                    name = "Cliente $id",
                    phone = phoneOf(id),
                    savedAddress = if (neighborhoodId == null && id == "sem") null else "Rua das Palmeiras, 123, Jardim",
                    savedReference = "portão azul",
                    savedNeighborhoodId = neighborhoodId,
                    lastOrderAt = 4_321L,
                )
            }
            override fun savedNeighborhood(id: String) = runBlocking { memory.profile(id)!!.savedNeighborhoodId }
            override fun savedAddress(id: String) = runBlocking { memory.profile(id)!!.savedAddress }
            override fun savedReference(id: String) = runBlocking { memory.profile(id)!!.savedReference }
            override fun lastOrderAt(id: String) = runBlocking { memory.profile(id)!!.lastOrderAt }
        }
    }

    private fun phoneOf(id: String): String = "551190000" + (1000 + kotlin.math.abs(id.hashCode()) % 9000)

    private fun both(check: (Harness) -> Unit) {
        check(roomHarness())
        check(memoryHarness())
    }

    private fun Harness.threeCustomers() {
        addClient("cidade", CITY_NEIGHBORHOOD_ID)
        addClient("centro", "nb-centro")
        addClient("sem", null)
    }

    private fun Harness.save(n: Neighborhood) = runBlocking { store.saveNeighborhood(n) }

    private fun Harness.assertCityForgotten() {
        assertNull(savedNeighborhood("cidade"))
        assertEquals("Rua das Palmeiras, 123, Jardim", savedAddress("cidade"))
        assertEquals("portão azul", savedReference("cidade"))
        assertEquals(4_321L, lastOrderAt("cidade"))
        // Os outros clientes ficam exatamente como estavam.
        assertEquals("nb-centro", savedNeighborhood("centro"))
        assertEquals("Rua das Palmeiras, 123, Jardim", savedAddress("centro"))
        assertNull(savedNeighborhood("sem"))
    }

    private fun Harness.assertNothingChanged() {
        assertEquals(CITY_NEIGHBORHOOD_ID, savedNeighborhood("cidade"))
        assertEquals("Rua das Palmeiras, 123, Jardim", savedAddress("cidade"))
        assertEquals("nb-centro", savedNeighborhood("centro"))
        assertNull(savedNeighborhood("sem"))
    }

    @Test fun `registering a new active neighborhood clears only the city shortcut`() = both { h ->
        h.threeCustomers()
        h.save(jardim)
        h.assertCityForgotten()
    }

    @Test fun `reactivating a paused neighborhood clears the city shortcut`() = both { h ->
        h.save(jardim.copy(active = false))
        h.threeCustomers()
        h.save(jardim.copy(active = true))
        h.assertCityForgotten()
    }

    @Test fun `registering a neighborhood already paused does not clear anything and reactivating it does`() = both { h ->
        h.threeCustomers()
        h.save(jardim.copy(active = false))
        h.assertNothingChanged()
        h.save(jardim)
        h.assertCityForgotten()
    }

    @Test fun `editing fee name or order of an active neighborhood does not clear anything`() = both { h ->
        h.save(jardim)
        h.threeCustomers()
        h.save(jardim.copy(deliveryFeeCents = 1_500L))
        h.save(jardim.copy(deliveryFeeCents = 1_500L, name = "Jardim Novo"))
        h.save(jardim.copy(deliveryFeeCents = 1_500L, name = "Jardim Novo", sortOrder = 7))
        h.assertNothingChanged()
    }

    @Test fun `pausing an active neighborhood does not clear anything`() = both { h ->
        h.save(jardim)
        h.threeCustomers()
        h.save(jardim.copy(active = false))
        h.assertNothingChanged()
        // Salvar o pausado de novo (sem reativar) também não mexe.
        h.save(jardim.copy(active = false, deliveryFeeCents = 1_100L))
        h.assertNothingChanged()
    }

    @Test fun `saving an already active neighborhood twice only cleans on the first registration`() = both { h ->
        h.threeCustomers()
        h.save(jardim)
        h.assertCityForgotten()
        // O cliente escolhe "Outro bairro" de novo e o dono salva o Jardim outra vez (só editar): o atalho fica.
        h.addClient("cidade", CITY_NEIGHBORHOOD_ID)
        h.save(jardim.copy(deliveryFeeCents = 1_200L))
        assertEquals(CITY_NEIGHBORHOOD_ID, h.savedNeighborhood("cidade"))
    }

    @Test fun `changing the city fee does not clear the city shortcut`() {
        val h = roomHarness()
        h.threeCustomers()
        runBlocking {
            room.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 500L))
            room.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 900L))
            room.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = null))
        }
        h.assertNothingChanged()
    }

    @Test fun `restoring a backup that brings a new neighborhood does not clear the city shortcut`() {
        val h = roomHarness()
        runBlocking { room.saveSettings(StoreSettings(storeName = "Adega Teste", cityDeliveryFeeCents = 500L)) }
        h.addClient("cidade", CITY_NEIGHBORHOOD_ID)
        // O Jardim entra pelo DAO (sem passar pelo repositório) só para a cópia de segurança já tê-lo.
        runBlocking { db.store().upsertNeighborhood(jardim.toEntity()) }
        val exported = runBlocking { LocalDataTransfer(db).exportJson() }
        db.openHelper.writableDatabase.execSQL("DELETE FROM neighborhoods")

        runBlocking { LocalDataTransfer(db).restoreJson(exported) }

        assertEquals(listOf("nb-jardim"), runBlocking { room.neighborhoods() }.map { it.id })
        assertEquals(CITY_NEIGHBORHOOD_ID, h.savedNeighborhood("cidade"))
    }

    @Test fun `centro registered after a customer saved Centro leaves that customer alone`() = both { h ->
        h.addClient("centro", "nb-centro")
        h.save(centro)
        assertEquals("nb-centro", h.savedNeighborhood("centro"))
    }
}

package com.barberflow.app.messaging

import com.barberflow.app.adega.conversation.OrderInboundEngine
import com.barberflow.app.adega.conversation.OrderTurnRunner
import com.barberflow.app.adega.conversation.RoomOrderCustomerWrites
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.data.AppDatabase
import java.util.UUID
import org.junit.Assert.assertTrue

/**
 * Motor da adega de verdade (Room nas duas pontas) para os testes de infraestrutura do processador:
 * os guardas anti-banimento e de transação não dependem do cardápio, mas precisam de um motor real
 * que feche pedido no mesmo banco.
 */
internal fun adegaRoomEngine(): OrderInboundEngine = OrderInboundEngine { database -> adegaTurnRunner(database) }

/** O executor do motor antigo, sem a casa do restaurante: o `roomOrderTurnRunner` daqui já responde pelo cardápio dela. */
internal fun adegaTurnRunner(
    database: AppDatabase,
    newOrderKey: () -> String = { UUID.randomUUID().toString() },
): OrderTurnRunner = OrderTurnRunner(
    catalog = RoomCatalogRepository(database),
    store = RoomStoreRepository(database),
    orders = OrderStore(database),
    customers = RoomCustomerRepository(database),
    writes = RoomOrderCustomerWrites(database),
    sessions = RoomOrderSessionStore(database, newOrderKey = newOrderKey),
    newOrderKey = newOrderKey,
)

/** Cardápio da Adega do Zé no Room, loja sempre aberta (`useSchedule = false`). */
internal suspend fun seedAdegaCatalog(db: AppDatabase) {
    val sample = SampleCatalog.adegaDoZe()
    val catalog = RoomCatalogRepository(db)
    val store = RoomStoreRepository(db)
    store.saveSettings(sample.settings.copy(useSchedule = false))
    sample.neighborhoods.forEach { store.saveNeighborhood(it) }
    sample.categories.forEach { catalog.saveCategory(it) }
    sample.products.forEach { assertTrue("produto ${it.id}", catalog.saveProduct(it)) }
    sample.variants.forEach { assertTrue("variante ${it.id}", catalog.saveVariant(it)) }
}

/**
 * Roteiro de primeiro contato até o resumo do pedido (REVIEW): o mesmo exemplo (a) do roteiro da
 * Fase 3. O próximo "1" confirma o pedido.
 */
internal val ADEGA_UNTIL_REVIEW: List<String> = listOf(
    "Oi, boa noite", "Lucas", "1", "1", "1", "1", "1", "7", "1", "1", "1", "1",
    "Rua das Flores, 120, portão azul", "4", "100",
)

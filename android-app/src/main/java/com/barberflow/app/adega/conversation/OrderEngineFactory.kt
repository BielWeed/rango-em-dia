package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.InboundConversationEngine
import java.util.UUID

fun roomOrderTurnRunner(
    db: AppDatabase,
    storeStatus: StoreStatusProvider = DefaultStoreStatusProvider,
    newOrderKey: () -> String = { UUID.randomUUID().toString() },
): OrderTurnRunner = OrderTurnRunner(
    catalog = RoomCatalogRepository(db),
    store = RoomStoreRepository(db),
    orders = OrderStore(db),
    customers = RoomCustomerRepository(db),
    writes = RoomOrderCustomerWrites(db),
    sessions = RoomOrderSessionStore(db, newOrderKey = newOrderKey),
    storeStatus = storeStatus,
    newOrderKey = newOrderKey,
)

val ProductionOrderEngine: InboundConversationEngine = OrderInboundEngine { db ->
    roomOrderTurnRunner(db)
}

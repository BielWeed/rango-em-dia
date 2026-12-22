package com.barberflow.app.adega.conversation

import androidx.room.withTransaction
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ConversationSessionEntity
import java.util.UUID

/**
 * Persistência Room da sessão de conversa da adega:
 * o passo atual e o `orderKey` ficam em `conversation_sessions` (sem nunca gravar `step = "HUMAN"`),
 * e o estado completo serializado em JSON vai em `conversation_menus` com `kind = "ORDER_STATE"`.
 */
class RoomOrderSessionStore(
    private val db: AppDatabase,
    private val newOrderKey: () -> String = { UUID.randomUUID().toString() },
) : OrderSessionStore {

    override suspend fun load(conversationId: String): StoredOrderSession? {
        val session = db.dao().conversation(conversationId) ?: return null
        val menu = db.menus().get(conversationId)
        val state = if (menu != null && menu.kind == MENU_KIND_ORDER_STATE) {
            OrderStateCodec.decode(menu.itemsJson, newOrderKey)
        } else {
            OrderConversationState(orderKey = newOrderKey())
        }
        return StoredOrderSession(
            clientId = session.clientId,
            state = state,
            updatedAt = session.updatedAt,
        )
    }

    override suspend fun save(
        conversationId: String,
        clientId: String,
        state: OrderConversationState,
        now: Long,
    ) {
        require(conversationId.isNotBlank()) { "conversationId vazio" }
        require(clientId.isNotBlank()) { "clientId vazio" }
        check(state.step.name != FORBIDDEN_STEP_HUMAN) { "RoomOrderSessionStore nunca grava step HUMAN" }
        db.withTransaction {
            db.dao().saveConversation(
                ConversationSessionEntity(
                    conversationId = conversationId,
                    clientId = clientId,
                    step = state.step.name,
                    updatedAt = now,
                    orderKey = state.orderKey,
                ),
            )
            db.menus().save(
                ConversationMenuEntity(
                    conversationId = conversationId,
                    kind = MENU_KIND_ORDER_STATE,
                    itemsJson = OrderStateCodec.encode(state),
                    createdAt = now,
                ),
            )
        }
    }

    companion object {
        const val MENU_KIND_ORDER_STATE: String = "ORDER_STATE"
        private const val FORBIDDEN_STEP_HUMAN: String = "HUMAN"
    }
}

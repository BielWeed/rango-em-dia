package com.barberflow.app.adega.conversation

import androidx.room.withTransaction
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ConversationPreferencesEntity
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

        private suspend fun sessaoNoPrazo(
            db: AppDatabase,
            conversationId: String,
            expectedClientId: String?,
            now: Long,
        ): Pair<ConversationSessionEntity, OrderConversationState>? {
            val session = db.dao().conversation(conversationId) ?: return null
            val menu = db.menus().get(conversationId) ?: return null
            val timeoutMinutes = (db.dao().conversationPreferences() ?: ConversationPreferencesEntity()).timeoutMinutes
            if (expectedClientId == null ||
                session.clientId != expectedClientId ||
                (now - session.updatedAt) > timeoutMinutes.toLong() * 60_000L ||
                menu.kind != MENU_KIND_ORDER_STATE
            ) {
                return null
            }
            return session to OrderStateCodec.decode(menu.itemsJson) { UUID.randomUUID().toString() }
        }

        /** Sessão no prazo, do mesmo cliente, ainda aberta (não `COMPLETE`) e com itens no carrinho do restaurante. */
        internal suspend fun temCarrinhoAberto(
            db: AppDatabase,
            conversationId: String,
            expectedClientId: String?,
            now: Long,
        ): Boolean {
            val (session, state) = sessaoNoPrazo(db, conversationId, expectedClientId, now) ?: return false
            return session.step != OrderStep.COMPLETE.name &&
                state.step != OrderStep.COMPLETE &&
                state.pedido.montagem.carrinho.isNotEmpty()
        }

        /**
         * Na volta do atendimento humano, guarda o carrinho do restaurante dentro do prazo, esteja a conversa em `HANDOFF` ou
         * no meio do pedido (a casa respondeu pelo WhatsApp e o robô se calou),
         * com o `updatedAt` original (voltar não estica as 2 horas). Sem carrinho nem recado sobra só a marca de que a conversa já está nos números
         * da casa, no mesmo prazo, para ela não contar duas vezes. Vencido, ou sem nada disso, apaga a sessão.
         */
        internal suspend fun retomarOuApagar(
            db: AppDatabase,
            conversationId: String,
            expectedClientId: String?,
            now: Long,
        ) {
            val active = sessaoNoPrazo(db, conversationId, expectedClientId, now)
            // O recado sem item ainda (a alergia dita na primeira lista) também espera o "0".
            val guarda = active != null && active.second.pedido.let { it.montagem.carrinho.isNotEmpty() || it.observacao.isNotEmpty() }
            if (active != null && (guarda || active.second.naConta)) {
                val (session, state) = active
                val resumed = OrderConversationState(
                    step = OrderStep.START,
                    orderKey = UUID.randomUUID().toString(),
                    pedido = if (guarda) state.pedido.guardado() else Pedido(),
                    naConta = state.naConta,
                    comecouComFrase = state.comecouComFrase,
                )
                RoomOrderSessionStore(db).save(conversationId, session.clientId, resumed, session.updatedAt)
            } else {
                db.dao().deleteConversation(conversationId)
                db.menus().delete(conversationId)
            }
        }
    }
}

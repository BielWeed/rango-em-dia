package com.barberflow.app.data

import androidx.room.Dao
import androidx.room.Query
import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.adega.data.OrderEventEntity
import kotlinx.coroutines.flow.Flow

/**
 * Consultas da tela Clientes com conversas (cliente, pedidos, conversas e contatos do celular).
 *
 * NÃO cria entidade nem coluna: só lê e escreve nas tabelas que já existem. Por isso o banco continua na versão 4 e o
 * identity hash do Room não muda (DAO não entra nele). Está num arquivo à parte, copiado do Barber Flow, que tem outra
 * versão de banco.
 */
@Dao interface ClientesDao {
    /** Todas as linhas de pedido do cliente, de qualquer estado (aberto, entregue, cancelado). Quem tem alguma não pode ser removido. */
    @Query("SELECT COUNT(*) FROM orders WHERE clientId=:clientId") suspend fun orderRowCount(clientId: String): Int
    /** Os ids dos pedidos já gravados do cliente (para o desfazer distinguir pedidos feitos depois da importação). Apagado (LGPD): nenhum. */
    @Query("SELECT o.id FROM orders o JOIN clients c ON c.id = o.clientId WHERE o.clientId=:clientId AND c.anonymizedAt IS NULL")
    suspend fun orderIds(clientId: String): List<String>
    /** Os ids dos pedidos não cancelados do cliente. Apagado (LGPD): nenhum. */
    @Query(
        "SELECT o.id FROM orders o JOIN clients c ON c.id = o.clientId " +
            "WHERE o.clientId=:clientId AND o.status != 'CANCELLED' AND c.anonymizedAt IS NULL",
    )
    suspend fun activeOrderIds(clientId: String): List<String>
    /** A mesma conta de [orderRowCount], ao vivo: a folha de editar mostra "Remover cliente" ou a recusa sem esperar o banco e se atualiza quando um pedido entra. */
    @Query("SELECT COUNT(*) FROM orders WHERE clientId=:clientId") fun orderRowCountFlow(clientId: String): Flow<Int>
    /** Os pedidos do cliente feitos por esta conversa, do mais antigo para o mais novo. */
    @Query("SELECT * FROM orders WHERE clientId=:clientId AND conversationId=:conversa ORDER BY createdAt, id")
    suspend fun pedidosDaConversa(clientId: String, conversa: String): List<OrderEntity>
    /** Quantos pedidos não cancelados o cliente fez por conversas que não são esta. Pedido sem conversa (balcão) não conta. Apagado (LGPD): nenhum. */
    @Query(
        "SELECT COUNT(*) FROM orders o JOIN clients c ON c.id = o.clientId WHERE o.clientId=:clientId AND c.anonymizedAt IS NULL " +
            "AND o.conversationId IS NOT NULL AND o.conversationId != :conversa AND o.status != 'CANCELLED'",
    )
    suspend fun pedidosPorOutraConversa(clientId: String, conversa: String): Int
    /** As marcas de quem já teve outro dono (`PedidoMudouDeDono.kt`), dos pedidos do cliente feitos por esta conversa. */
    @Query(
        "SELECT * FROM order_events WHERE substr(id, 1, 14) = 'dono-anterior:' " +
            "AND orderId IN (SELECT id FROM orders WHERE clientId=:clientId AND conversationId=:conversa)",
    )
    suspend fun marcasDeDono(clientId: String, conversa: String): List<OrderEventEntity>
    /** Quem apagou os dados, por onde pediu, e os cadastros a conferir (`PedidoMudouDeDono.kt`). */
    @Query("SELECT * FROM order_events WHERE kind = 'CLIENT_ERASED' ORDER BY occurredAt, id")
    suspend fun eventosDeApagar(): List<OrderEventEntity>
    /** As marcas de todos os pedidos que hoje estão com o cliente. */
    @Query("SELECT * FROM order_events WHERE substr(id, 1, 14) = 'dono-anterior:' AND orderId IN (SELECT id FROM orders WHERE clientId=:clientId)")
    suspend fun marcasDosPedidosDe(clientId: String): List<OrderEventEntity>
    /** Os pedidos que saíram do cadastro [clientId] e estão em outro. */
    @Query(
        "SELECT * FROM orders WHERE id IN (SELECT e.orderId FROM order_events e JOIN orders o ON o.id = e.orderId " +
            "WHERE e.id = 'dono-anterior:' || o.id || '|de:' || :clientId || '|por:' || o.conversationId)",
    )
    suspend fun pedidosQueVieramDe(clientId: String): List<OrderEntity>
    @Query("UPDATE orders SET clientId=:para WHERE id=:pedido AND clientId=:de") suspend fun trocarDono(pedido: String, de: String, para: String): Int
    @Query("DELETE FROM order_events WHERE orderId=:pedido AND substr(id, 1, 14) = 'dono-anterior:'") suspend fun apagarMarcaDeDono(pedido: String): Int
    @Query("DELETE FROM order_events WHERE substr(id, 1, 14) = 'dono-anterior:' AND orderId IN (SELECT id FROM orders WHERE clientId=:clientId)")
    suspend fun apagarMarcasDosPedidosDe(clientId: String): Int
    @Query("DELETE FROM clients WHERE id=:id") suspend fun deleteClient(id: String): Int
    /** As conversas do cliente, INCLUSIVE as bloqueadas (`AppDao.bindingsForClient` esconde as bloqueadas). */
    @Query("SELECT * FROM messaging_bindings WHERE clientId=:clientId ORDER BY conversationId") suspend fun bindingsOfClientAll(clientId: String): List<MessagingBindingEntity>
    @Query("DELETE FROM conversation_sessions WHERE clientId=:clientId") suspend fun deleteSessionsOfClient(clientId: String): Int
    @Query("SELECT COUNT(*) FROM conversation_sessions WHERE clientId=:clientId") suspend fun sessionCountOfClient(clientId: String): Int
    @Query("DELETE FROM messaging_bindings WHERE conversationId=:id") suspend fun deleteMessagingBinding(id: String): Int
    /** Marcadores de "bloquear antes de escrever": bloqueados e com `lastSeenAt = 0` (conversa de verdade sempre tem hora). */
    @Query("SELECT * FROM messaging_bindings WHERE blocked=1 AND lastSeenAt=0 ORDER BY conversationId") suspend fun contactPreBlocks(): List<MessagingBindingEntity>
    /** Clientes trazidos dos contatos: `source` é exatamente "contatos" ou começa com "contatos" + separador invisível (U+2063). */
    @Query("SELECT * FROM clients WHERE source = 'contatos' OR substr(source, 1, 9) = 'contatos' || char(8291) ORDER BY name, id")
    suspend fun clientsFromContacts(): List<ClientEntity>
    /** Todos os clientes e todas as linhas de conversa (marcadores inclusive), para checar se um nome já é de outra pessoa. */
    @Query("SELECT * FROM clients") suspend fun allClients(): List<ClientEntity>
    @Query("SELECT * FROM messaging_bindings") suspend fun allMessagingBindings(): List<MessagingBindingEntity>
    /** Cliente apagado (LGPD) nunca volta a ter telefone: a linha dele não é alcançada (devolve 0). */
    @Query("UPDATE clients SET phone=:phone WHERE id=:id AND anonymizedAt IS NULL") suspend fun updateClientPhone(id: String, phone: String): Int
    @Query("UPDATE clients SET source=:source WHERE id=:id") suspend fun updateClientSource(id: String, source: String?): Int
}

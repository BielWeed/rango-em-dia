package com.barberflow.app.data

import androidx.room.Dao
import androidx.room.Query
import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.adega.data.OrderEventEntity
import kotlinx.coroutines.flow.Flow

/**
 * Projeção enxuta para [com.barberflow.app.messaging.readRobotStatus] calcular `(needsYou, blocked)` sem ler
 * `displayLabel`, `orderKey`, conversas ativas comuns nem sessões fora de `HUMAN`/`HANDOFF`.
 */
data class RobotStatusAttentionRow(
    val blocked: Boolean,
    val clientId: String?,
    val paused: Boolean,
    val invalidStreak: Int,
    val pausedAt: Long,
    val attentionReason: String?,
    val attentionAt: Long?,
    val sessionStep: String?,
    val rowCount: Int,
)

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
    /**
     * Apenas o `source` de clientes trazidos dos contatos que ainda têm `nomeNoWhatsApp` ou `apelido` preenchido
     * (exclui `'contatos'` puro e `'contatos\u2063\u2063\u2063...'`, sem filtrar por `messaging_bindings` para
     * preservar a detecção de ambiguidade entre homônimos).
     */
    @Query(
        "SELECT source FROM clients " +
            "WHERE source > 'contatos\u2063' AND source < 'contatos\u2064' " +
            "AND NOT (source >= 'contatos\u2063\u2063\u2063' AND source < 'contatos\u2063\u2063\u2064')",
    )
    suspend fun contactSourcesWithNames(): List<String>
    /** Busca clientes pelo `source` exato após localizar um candidato único. */
    @Query("SELECT * FROM clients WHERE source = :source")
    suspend fun clientsBySource(source: String): List<ClientEntity>
    /** Todos os clientes e todas as linhas de conversa (marcadores inclusive), para checar se um nome já é de outra pessoa. */
    @Query("SELECT * FROM clients") suspend fun allClients(): List<ClientEntity>
    @Query("SELECT * FROM messaging_bindings") suspend fun allMessagingBindings(): List<MessagingBindingEntity>
    /**
     * Vínculos bloqueados (`blocked != 0`), usando duas buscas disjuntas (`blocked < 0` e `blocked > 0`) com
     * `UNION ALL` (preserva valores crus não-1, como `2` e negativos).
     */
    @Query(
        "SELECT * FROM messaging_bindings WHERE blocked < 0 " +
            "UNION ALL " +
            "SELECT * FROM messaging_bindings WHERE blocked > 0",
    )
    suspend fun blockedMessagingBindings(): List<MessagingBindingEntity>
    /** Vínculos ativos (`blocked = 0`). */
    @Query("SELECT * FROM messaging_bindings WHERE blocked = 0")
    suspend fun activeMessagingBindings(): List<MessagingBindingEntity>
    /** Ids distintos de clientes com sessão aberta, usando o índice de cobertura `index_conversation_sessions_clientId`. */
    @Query("SELECT DISTINCT clientId FROM conversation_sessions")
    suspend fun sessionClientIds(): List<String>
    /** Vínculos pelos `conversationId` informados (quem chama checa `isEmpty()` e fatia em `chunked(500)`). */
    @Query("SELECT * FROM messaging_bindings WHERE conversationId IN (:ids)")
    suspend fun messagingBindingsByIds(ids: List<String>): List<MessagingBindingEntity>
    /** Ids distintos de clientes que possuem algum vínculo (ativo ou bloqueado) no lote informado (quem chama checa `isEmpty()` e fatia em `chunked(500)`). */
    @Query("SELECT DISTINCT clientId FROM messaging_bindings WHERE clientId IN (:clientIds)")
    suspend fun bindingClientIdsForClients(clientIds: List<String>): List<String>
    /** Vínculos ativos (`blocked = 0`) dos clientes no lote informado (quem chama checa `isEmpty()` e fatia em `chunked(500)`). */
    @Query("SELECT * FROM messaging_bindings WHERE clientId IN (:clientIds) AND blocked = 0")
    suspend fun bindingsForClients(clientIds: List<String>): List<MessagingBindingEntity>
    /**
     * Linhas enxutas para calcular `(needsYou, blocked)` sem ler `displayLabel`, `orderKey`,
     * conversas ativas comuns nem sessões fora de `HUMAN`/`HANDOFF`.
     *
     * Usa CTE + `UNION` (`dup_clients` e `matched_ids`) para eliminar a subconsulta correlacionada
     * `EXISTS` e o `LEFT JOIN` sobre todas as linhas ativas:
     * - Ramo 1 varre `blocked = 0` uma única vez para `paused != 0` ou `invalidStreak >= :loopBreakerLimit`.
     * - Ramo 2 dirige por `conversation_sessions.step IN ('HUMAN', 'HANDOFF')` com `CROSS JOIN` em
     *   `messaging_bindings` por chave primária.
     * - Ramo 3 calcula `dup_clients` usando o índice em `clientId` (`+blocked = 0` evita temp B-tree
     *   para `GROUP BY` sem `ANALYZE`) e busca apenas os duplicados.
     * - O `UNION ALL` soma duas buscas disjuntas (`blocked < 0` e `blocked > 0`) preservando valores
     *   crus não-zero (como `2` e negativos).
     */
    @Query(
        "WITH dup_clients AS (" +
            "SELECT clientId FROM messaging_bindings " +
            "WHERE clientId IS NOT NULL AND +blocked = 0 " +
            "GROUP BY clientId HAVING COUNT(*) > 1" +
            "), " +
            "matched_ids AS (" +
            "SELECT conversationId FROM messaging_bindings " +
            "WHERE blocked = 0 AND (paused != 0 OR invalidStreak >= :loopBreakerLimit) " +
            "UNION " +
            "SELECT b.conversationId FROM conversation_sessions s " +
            "CROSS JOIN messaging_bindings b " +
            "WHERE s.step IN ('HUMAN', 'HANDOFF') AND b.conversationId = s.conversationId AND b.blocked = 0 " +
            "UNION " +
            "SELECT b.conversationId FROM dup_clients d " +
            "CROSS JOIN messaging_bindings b " +
            "WHERE b.clientId = d.clientId AND b.blocked = 0" +
            ") " +
            "SELECT b.blocked AS blocked, b.clientId AS clientId, b.paused AS paused, b.invalidStreak AS invalidStreak, " +
            "b.pausedAt AS pausedAt, b.attentionReason AS attentionReason, b.attentionAt AS attentionAt, " +
            "s.step AS sessionStep, 1 AS rowCount " +
            "FROM matched_ids m " +
            "INNER JOIN messaging_bindings b ON b.conversationId = m.conversationId " +
            "LEFT JOIN conversation_sessions s ON s.conversationId = b.conversationId AND s.step IN ('HUMAN', 'HANDOFF') " +
            "UNION ALL " +
            "SELECT 1 AS blocked, CAST(NULL AS TEXT) AS clientId, 0 AS paused, 0 AS invalidStreak, " +
            "0 AS pausedAt, CAST(NULL AS TEXT) AS attentionReason, CAST(NULL AS INTEGER) AS attentionAt, " +
            "CAST(NULL AS TEXT) AS sessionStep, " +
            "(SELECT COUNT(*) FROM messaging_bindings WHERE blocked < 0) + " +
            "(SELECT COUNT(*) FROM messaging_bindings WHERE blocked > 0) AS rowCount",
    )
    suspend fun robotStatusAttentionRows(loopBreakerLimit: Int): List<RobotStatusAttentionRow>
    /** Cliente apagado (LGPD) nunca volta a ter telefone: a linha dele não é alcançada (devolve 0). */
    @Query("UPDATE clients SET phone=:phone WHERE id=:id AND anonymizedAt IS NULL") suspend fun updateClientPhone(id: String, phone: String): Int
    @Query("UPDATE clients SET source=:source WHERE id=:id") suspend fun updateClientSource(id: String, source: String?): Int
}

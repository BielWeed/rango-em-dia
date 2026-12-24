package com.barberflow.app.data

import androidx.room.Dao
import androidx.room.Query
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
    /** Pedidos do cliente que não vieram da [conversa]: feitos em outra, ou sem conversa nenhuma. */
    @Query("SELECT COUNT(*) FROM orders WHERE clientId=:clientId AND (conversationId IS NULL OR conversationId != :conversa)")
    suspend fun orderCountOutside(clientId: String, conversa: String): Int
    /** Pedidos do cliente gravados com outro nome: ele só confirma o nome uma vez, então quem o trocou depois foi a casa. */
    @Query("SELECT COUNT(*) FROM orders WHERE clientId=:clientId AND customerNameSnapshot != :nome")
    suspend fun orderCountWithOtherName(clientId: String, nome: String): Int
    /** Troca o dono dos pedidos da [conversa]. O retrato (nome, telefone e endereço gravados no pedido) não muda. */
    @Query("UPDATE orders SET clientId=:para WHERE clientId=:de AND conversationId=:conversa")
    suspend fun moveOrders(conversa: String, de: String, para: String): Int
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

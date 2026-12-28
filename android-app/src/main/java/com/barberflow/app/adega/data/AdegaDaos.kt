package com.barberflow.app.adega.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder, name, id")
    fun categoriesFlow(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder, name, id")
    suspend fun categories(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun category(id: String): CategoryEntity?

    @Upsert
    suspend fun upsertCategory(value: CategoryEntity)

    @Upsert
    suspend fun upsertCategories(values: List<CategoryEntity>)

    @Query("SELECT * FROM products ORDER BY sortOrder, name, id")
    fun productsFlow(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products ORDER BY sortOrder, name, id")
    suspend fun products(): List<ProductEntity>

    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun product(id: String): ProductEntity?

    @Upsert
    suspend fun upsertProduct(value: ProductEntity)

    @Upsert
    suspend fun upsertProducts(values: List<ProductEntity>)

    @Query("UPDATE products SET inStock = :inStock WHERE id = :id")
    suspend fun setProductInStock(id: String, inStock: Boolean): Int

    @Query("SELECT * FROM product_variants ORDER BY sortOrder, label, id")
    fun variantsFlow(): Flow<List<ProductVariantEntity>>

    @Query("SELECT * FROM product_variants ORDER BY sortOrder, label, id")
    suspend fun variants(): List<ProductVariantEntity>

    @Query("SELECT * FROM product_variants WHERE id = :id")
    suspend fun variant(id: String): ProductVariantEntity?

    @Upsert
    suspend fun upsertVariant(value: ProductVariantEntity)

    @Upsert
    suspend fun upsertVariants(values: List<ProductVariantEntity>)

    @Query("UPDATE product_variants SET naturalInStock = :inStock WHERE id = :id")
    suspend fun setVariantNaturalInStock(id: String, inStock: Boolean): Int

    @Query("UPDATE product_variants SET coldInStock = :inStock WHERE id = :id")
    suspend fun setVariantColdInStock(id: String, inStock: Boolean): Int

    /** Desconta do estoque contado sem nunca ficar negativo e sem alterar `stockSetAt`. */
    @Query(
        "UPDATE product_variants SET stockCount = stockCount - :quantity " +
            "WHERE id = :id AND stockCount IS NOT NULL AND stockCount >= :quantity",
    )
    suspend fun decrementStock(id: String, quantity: Int): Int

    /** Desfaz um desconto anterior dentro da mesma transação quando outra embalagem do pedido falha. */
    @Query(
        "UPDATE product_variants SET stockCount = stockCount + :quantity " +
            "WHERE id = :id AND stockCount IS NOT NULL",
    )
    suspend fun revertStockDecrement(id: String, quantity: Int): Int

    /**
     * Devolve o estoque no cancelamento apenas se a contagem continua ligada e o pedido foi criado
     * depois da última edição de contagem (`orderCreatedAt > stockSetAt`), respeitando o teto `maxStock`.
     */
    @Query(
        "UPDATE product_variants " +
            "SET stockCount = MIN(stockCount + :quantity, :maxStock) " +
            "WHERE id = :id AND stockCount IS NOT NULL AND stockSetAt IS NOT NULL AND :orderCreatedAt > stockSetAt",
    )
    suspend fun restoreStockOnCancel(
        id: String,
        quantity: Int,
        orderCreatedAt: Long,
        maxStock: Int,
    ): Int
}

@Dao
interface StoreDao {
    @Query("SELECT * FROM store_settings WHERE singleton = 1")
    suspend fun settings(): StoreSettingsEntity?

    @Query("SELECT * FROM store_settings WHERE singleton = 1")
    fun settingsFlow(): Flow<StoreSettingsEntity?>

    @Upsert
    suspend fun upsertSettings(value: StoreSettingsEntity)

    @Query("UPDATE store_settings SET isOpen = :open WHERE singleton = 1")
    suspend fun setOpen(open: Boolean): Int

    @Query("UPDATE store_settings SET nextOrderNumber = nextOrderNumber + 1 WHERE singleton = 1")
    suspend fun incrementOrderNumber(): Int

    @Query("SELECT * FROM store_hours ORDER BY dayOfWeek, openMinute, id")
    fun hoursFlow(): Flow<List<StoreHoursEntity>>

    @Query("SELECT * FROM store_hours ORDER BY dayOfWeek, openMinute, id")
    suspend fun hours(): List<StoreHoursEntity>

    @Query("SELECT * FROM store_hours WHERE id = :id")
    suspend fun hoursById(id: String): StoreHoursEntity?

    @Upsert
    suspend fun upsertHours(value: StoreHoursEntity)

    @Upsert
    suspend fun upsertHoursList(values: List<StoreHoursEntity>)

    @Query("DELETE FROM store_hours WHERE id = :id")
    suspend fun deleteHours(id: String): Int

    @Query("SELECT * FROM neighborhoods ORDER BY sortOrder, name, id")
    fun neighborhoodsFlow(): Flow<List<NeighborhoodEntity>>

    @Query("SELECT * FROM neighborhoods ORDER BY sortOrder, name, id")
    suspend fun neighborhoods(): List<NeighborhoodEntity>

    @Query("SELECT * FROM neighborhoods WHERE id = :id")
    suspend fun neighborhood(id: String): NeighborhoodEntity?

    @Upsert
    suspend fun upsertNeighborhood(value: NeighborhoodEntity)

    @Upsert
    suspend fun upsertNeighborhoods(values: List<NeighborhoodEntity>)

    @Query(
        "SELECT * FROM outbox " +
            "WHERE state IN ('PENDING', 'UNCERTAIN') " +
            "AND (deduplicationKey LIKE 'reply:%' OR deduplicationKey LIKE 'confirm:%') " +
            "AND length(:pixKey) > 0 " +
            "AND instr(body, :pixKey) > 0",
    )
    suspend fun activePixOutboxRows(pixKey: String): List<OutboxEntity>

    @Query("UPDATE outbox SET body = :body WHERE id = :id AND state IN ('PENDING', 'UNCERTAIN')")
    suspend fun updateActivePixOutboxBody(id: String, body: String): Int

    @Query(
        "UPDATE outbox SET state = 'CANCELLED' " +
            "WHERE state IN ('PENDING', 'UNCERTAIN') " +
            "AND deduplicationKey LIKE 'reply:%' " +
            "AND length(:oldKey) > 0 " +
            "AND instr(body, :oldKey) > 0",
    )
    suspend fun cancelPendingPixReplies(oldKey: String): Int

    @Query(
        "SELECT * FROM conversation_menus " +
            "WHERE kind = 'ORDER_STATE' " +
            "AND conversationId IN (" +
            "SELECT conversationId FROM outbox " +
            "WHERE state IN ('PENDING', 'UNCERTAIN') " +
            "AND deduplicationKey LIKE 'reply:%' " +
            "AND length(:pixKey) > 0 " +
            "AND instr(body, :pixKey) > 0" +
            ")",
    )
    suspend fun pendingPixReplyMenus(pixKey: String): List<ConversationMenuEntity>
}

@Dao
interface OrderDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOrder(value: OrderEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOrders(values: List<OrderEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertItems(values: List<OrderItemEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEvent(value: OrderEventEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEvents(values: List<OrderEventEntity>)

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun order(id: String): OrderEntity?

    @Query("SELECT * FROM order_items WHERE orderId = :orderId ORDER BY rowid")
    suspend fun items(orderId: String): List<OrderItemEntity>

    @Update
    suspend fun updateOrder(value: OrderEntity)

    /** Só no entregue: antes disso a forma ainda é a combinada com o cliente. Troca de forma não tem troco. */
    @Query("UPDATE orders SET paymentMethod = :forma, cashChangeForCents = NULL WHERE id = :id AND status = 'DELIVERED'")
    suspend fun trocarPagamento(id: String, forma: String): Int

    /** Marca o pino de localização só naquele pedido de entrega ainda aberto (nunca retirada nem encerrado). */
    @Query("UPDATE orders SET hasLocationPin = 1 WHERE id = :orderId AND recebimento = 'ENTREGA' AND status IN ('NEW', 'ACCEPTED', 'OUT_FOR_DELIVERY')")
    suspend fun markLocationPin(orderId: String): Int

    /** Feitos, aceitos ou encerrados desde [from]: o pedido da véspera encerrado hoje não some da tela. */
    @Query(
        // Com OR, o SQLite preferia ler a tabela inteira na ordem do createdAt: separada assim, cada data usa o índice dela.
        "SELECT * FROM orders WHERE id IN (" +
            "SELECT id FROM orders WHERE createdAt >= :from UNION SELECT id FROM orders WHERE acceptedAt >= :from " +
            "UNION SELECT id FROM orders WHERE deliveredAt >= :from UNION SELECT id FROM orders WHERE cancelledAt >= :from) " +
            "ORDER BY createdAt DESC, orderNumber DESC",
    )
    fun ordersSinceFlow(from: Long): Flow<List<OrderEntity>>

    /** Hora de caixa da última venda antes de [antes]. A mesma conta de `Order.horaDoCaixa`. */
    @Query(
        "SELECT MAX(MAX(createdAt, COALESCE(acceptedAt, createdAt))) FROM orders " +
            "WHERE status IN ('ACCEPTED', 'OUT_FOR_DELIVERY', 'DELIVERED') AND MAX(createdAt, COALESCE(acceptedAt, createdAt)) < :antes",
    )
    fun ultimaVendaFlow(antes: Long): Flow<Long?>

    /** Tudo o que pode ser do dia [from, until): quem fecha a conta é `diaDeVenda`. */
    @Query(
        "SELECT * FROM orders WHERE createdAt < :until AND id IN (" +
            "SELECT id FROM orders WHERE createdAt >= :from UNION SELECT id FROM orders WHERE acceptedAt >= :from)",
    )
    fun pedidosDoDiaFlow(from: Long, until: Long): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE status IN ('NEW', 'ACCEPTED', 'OUT_FOR_DELIVERY') ORDER BY createdAt ASC, orderNumber ASC")
    fun openOrdersFlow(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE createdAt >= :from AND createdAt < :until ORDER BY createdAt DESC, orderNumber DESC")
    suspend fun ordersBetween(from: Long, until: Long): List<OrderEntity>

    @Query("SELECT * FROM orders WHERE clientId = :clientId AND status IN ('NEW', 'ACCEPTED', 'OUT_FOR_DELIVERY') ORDER BY createdAt DESC, orderNumber DESC")
    suspend fun openOrdersForClient(clientId: String): List<OrderEntity>

    /** Outros pedidos do cliente criados em [from, until]: base da etiqueta "OUTRO PEDIDO ABERTO" (sem coluna nova). */
    @Query("SELECT * FROM orders WHERE clientId = :clientId AND id != :excludeId AND createdAt >= :from AND createdAt <= :until")
    suspend fun otherOrdersForClientBetween(clientId: String, excludeId: String, from: Long, until: Long): List<OrderEntity>

    @Query("SELECT * FROM orders WHERE clientId = :clientId AND status != 'CANCELLED' ORDER BY createdAt DESC, orderNumber DESC LIMIT 1")
    suspend fun lastNonCancelledOrderForClient(clientId: String): OrderEntity?

    /** Pedidos que a casa ainda não aceitou nem recusou, do mais antigo para o mais novo. */
    @Query("SELECT * FROM orders WHERE status = 'NEW' AND createdAt >= :from ORDER BY createdAt ASC, orderNumber ASC")
    suspend fun waitingOrdersSince(from: Long): List<OrderEntity>

    @Query("SELECT COUNT(*) FROM orders WHERE status = 'NEW'")
    fun observeWaitingCount(): Flow<Int>

    @Query("SELECT * FROM orders WHERE clientId = :clientId ORDER BY createdAt DESC, orderNumber DESC LIMIT 1")
    suspend fun newestOrderForClient(clientId: String): OrderEntity?

    @Query(
        "SELECT * FROM orders WHERE clientId = :clientId AND status = 'CANCELLED' AND cancelledAt >= :since " +
            "ORDER BY cancelledAt DESC, orderNumber DESC",
    )
    suspend fun cancelledOrdersForClient(clientId: String, since: Long): List<OrderEntity>

    @Query("SELECT COUNT(*) FROM orders WHERE clientId = :clientId AND status = 'DELIVERED'")
    suspend fun deliveredCountForClient(clientId: String): Int

    @Query(
        "UPDATE outbox SET state='CANCELLED' " +
            "WHERE state IN ('PENDING', 'UNCERTAIN') " +
            "AND deduplicationKey LIKE 'confirm:%' " +
            "AND ((instr(deduplicationKey, '|o:') = 0 AND instr(deduplicationKey, '|a:') = 0) " +
            "OR substr(deduplicationKey, -length('|o:' || :orderId)) = ('|o:' || :orderId)) " +
            "AND (conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId) " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId))",
    )
    suspend fun cancelConfirmationsForOrder(clientId: String, orderId: String): Int

    /**
     * Cancela respostas `reply:` ainda na fila (`PENDING`) das conversas deste cliente cujo texto traz a chave Pix
     * exata da casa (`instr`, sem coringas de `LIKE`). Nunca mexe em linha já enviada, incerta (`UNCERTAIN`),
     * `confirm:`, `handoff:` nem `wait:`.
     */
    @Query(
        "UPDATE outbox SET state='CANCELLED' " +
            "WHERE state = 'PENDING' " +
            "AND deduplicationKey LIKE 'reply:%' " +
            "AND length(:pixKey) > 0 " +
            "AND instr(body, :pixKey) > 0 " +
            "AND (conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId) " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId))",
    )
    suspend fun cancelPendingPixRepliesForClient(clientId: String, pixKey: String): Int

    @Query("SELECT * FROM order_events WHERE orderId = :orderId ORDER BY occurredAt, id")
    suspend fun eventsForOrder(orderId: String): List<OrderEventEntity>

    /** Remove o registro da etapa ao desfazer um encerramento, para o próximo "Entregue" gravar o novo horário sem conflito. */
    @Query("DELETE FROM order_events WHERE orderId = :orderId AND kind = :kind")
    suspend fun deleteEventsForOrderByKind(orderId: String, kind: String): Int

    @Query("SELECT * FROM order_events ORDER BY occurredAt DESC, id LIMIT 100")
    fun recentEventsFlow(): Flow<List<OrderEventEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEventIgnore(value: OrderEventEntity): Long

    @Query(
        "UPDATE orders SET " +
            "customerNameSnapshot = :removedName, " +
            "customerPhoneSnapshot = '', " +
            "deliveryAddress = '', " +
            "deliveryReference = '', " +
            "observacao = '', " +
            "hasLocationPin = 0, " +
            "clientId = NULL, " +
            "conversationId = NULL " +
            "WHERE clientId = :clientId AND status IN ('DELIVERED', 'CANCELLED')",
    )
    suspend fun anonymizeClosedOrdersForClient(clientId: String, removedName: String): Int
}

@Dao
interface AdegaCustomerDao {
    @Query("SELECT * FROM clients WHERE id = :id")
    suspend fun client(id: String): ClientEntity?

    /** Pedido para retirar: o endereço de entrega salvo continua como está. */
    @Query("UPDATE clients SET lastOrderAt = :at WHERE id = :clientId")
    suspend fun lembrarRetirada(clientId: String, at: Long): Int

    /** O pedido mais novo foi recusado ou cancelado: vale a data do último que ficou de pé, ou nenhuma. */
    @Query("UPDATE clients SET lastOrderAt = (SELECT MAX(createdAt) FROM orders WHERE clientId = :clientId AND status != 'CANCELLED') WHERE id = :clientId")
    suspend fun refazerUltimoPedido(clientId: String): Int

    @Query(
        "UPDATE clients SET savedAddress = :address, savedReference = :reference, " +
            "savedNeighborhoodId = :neighborhoodId, lastOrderAt = :at WHERE id = :clientId",
    )
    suspend fun rememberDelivery(
        clientId: String,
        address: String,
        reference: String?,
        neighborhoodId: String?,
        at: Long,
    ): Int

    /** Só o bairro salvo: o endereço, a referência e a data do último pedido ficam como estão. */
    @Query("UPDATE clients SET savedNeighborhoodId = NULL WHERE savedNeighborhoodId = :neighborhoodId")
    suspend fun forgetSavedNeighborhood(neighborhoodId: String): Int

    @Query("UPDATE clients SET age18ConfirmedAt = :at WHERE id = :id AND age18ConfirmedAt IS NULL")
    suspend fun confirmAge18(id: String, at: Long): Int

    @Query("UPDATE clients SET lgpdNoticeShownAt = :at WHERE id = :id")
    suspend fun markLgpdNotice(id: String, at: Long): Int

    @Query("UPDATE messaging_bindings SET detectedPhone = :phone WHERE conversationId = :conversationId")
    suspend fun setDetectedPhone(conversationId: String, phone: String?): Int

    /** O comprovante não cobre um áudio ou foto ainda por ouvir: o cartão do pedido acende por ele, e o Pix tem aviso próprio. */
    @Query(
        "UPDATE messaging_bindings SET attentionReason = :reason, attentionAt = :at WHERE conversationId = :conversationId " +
            "AND NOT (:reason = 'PIX_RECEIPT' AND IFNULL(attentionReason, '') = 'MEDIA')",
    )
    suspend fun markAttention(conversationId: String, reason: String, at: Long): Int

    @Query("UPDATE messaging_bindings SET attentionReason = NULL, attentionAt = NULL WHERE conversationId = :conversationId")
    suspend fun clearAttention(conversationId: String): Int

    @Query(
        "UPDATE clients SET " +
            "name = :removedName, " +
            "phone = '', " +
            "nameConfirmed = 0, " +
            "savedAddress = NULL, " +
            "savedReference = NULL, " +
            "savedNeighborhoodId = NULL, " +
            "age18ConfirmedAt = NULL, " +
            "lgpdNoticeShownAt = NULL, " +
            // A hora do último pedido ligaria esta conversa ao pedido já sem nome.
            "lastOrderAt = NULL, " +
            // A origem guarda o nome do contato, o apelido e a chave do contato (cliente trazido dos contatos): tudo é dado pessoal.
            "source = NULL, " +
            "anonymizedAt = :now " +
            "WHERE id = :clientId",
    )
    suspend fun anonymizeClient(clientId: String, removedName: String, now: Long): Int

    @Query(
        "UPDATE messaging_bindings SET displayLabel = :label, detectedPhone = NULL, attentionReason = NULL, attentionAt = NULL " +
            "WHERE clientId = :clientId " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId)",
    )
    suspend fun anonymizeBindingsForClient(clientId: String, label: String): Int

    /**
     * "Apagar dados" pela DONA: o que ainda está na fila (PENDING) ou reservado para sair (UNCERTAIN) não sai mais. Roda na
     * mesma transação do apagamento e ANTES de [clearFinishedOutboxBodiesForClient] (que então limpa o texto destas linhas) e
     * de [deleteSessionsForClient] (a sessão também diz quais conversas são do cliente). O APAGAR pedido pelo cliente no
     * WhatsApp não passa por aqui.
     */
    @Query(
        "UPDATE outbox SET state='CANCELLED' " +
            "WHERE state IN ('PENDING', 'UNCERTAIN') " +
            "AND (conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId) " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId))",
    )
    suspend fun cancelUnsentOutboxForClient(clientId: String): Int

    /**
     * APAGAR: texto das mensagens já encerradas (SENT/FAILED/CANCELLED) e dos avisos manuais
     * registrados pelo dono (MANUAL_NOTIFY) some; PENDING (a resposta do próprio APAGAR) e
     * UNCERTAIN (em envio) ficam. A chave da confirmação e a do comprovante terminam com o id do pedido, e ele
     * ligaria esta conversa ao pedido já sem nome: trocadas por uma chave própria da linha, com o mesmo começo.
     */
    @Query(
        "UPDATE outbox SET body = '', deduplicationKey = CASE " +
            "WHEN deduplicationKey LIKE 'confirm:%' AND instr(deduplicationKey, '|o:') > 0 THEN 'confirm:erased:' || id " +
            "WHEN substr(deduplicationKey, 1, length(id) + 3) = id || '|p:' THEN id " +
            "ELSE deduplicationKey END " +
            "WHERE state IN ('SENT', 'FAILED', 'CANCELLED', 'MANUAL_NOTIFY') " +
            "AND (body != '' OR instr(deduplicationKey, '|o:') > 0 OR instr(deduplicationKey, '|p:') > 0) " +
            "AND (conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId) " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId))",
    )
    suspend fun clearFinishedOutboxBodiesForClient(clientId: String): Int

    @Query(
        "DELETE FROM conversation_menus " +
            "WHERE conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId) " +
            "OR conversationId IN (SELECT conversationId FROM conversation_sessions WHERE clientId = :clientId)",
    )
    suspend fun deleteMenusForClient(clientId: String): Int

    @Query(
        "DELETE FROM conversation_sessions " +
            "WHERE clientId = :clientId " +
            "OR conversationId IN (SELECT conversationId FROM messaging_bindings WHERE clientId = :clientId)",
    )
    suspend fun deleteSessionsForClient(clientId: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertErasedClient(value: ErasedClientEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertErasedClients(values: List<ErasedClientEntity>)

    @Query("SELECT * FROM erased_clients ORDER BY erasedAt, clientId")
    suspend fun erasedClients(): List<ErasedClientEntity>
}

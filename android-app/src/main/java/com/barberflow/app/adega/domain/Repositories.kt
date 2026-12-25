package com.barberflow.app.adega.domain

import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

/** Cardápio. Implementação Room: `RoomCatalogRepository` (Tarefa 4). */
interface CatalogRepository {
    fun observeCatalog(): Flow<CatalogSnapshot>
    suspend fun snapshot(): CatalogSnapshot
    suspend fun saveCategory(category: Category)
    /** false se a categoria não existe. */
    suspend fun saveProduct(product: Product): Boolean
    /** false se o produto não existe. */
    suspend fun saveVariant(variant: ProductVariant): Boolean
    /**
     * Para a folha de edição: [stockCountSeen] é a contagem de "Estoque acabando" que a folha leu ao abrir. Se a dona
     * não mexeu nela (`variant.stockCount == stockCountSeen`), o que está gravado AGORA fica como está, com o
     * `stockSetAt`: o robô pode ter vendido enquanto a folha estava aberta, e salvar o preço não pode devolver essas
     * unidades. Se ela mexeu, vale o que digitou e `stockSetAt` passa a ser agora. Sem este método a implementação
     * compara só com o que está gravado.
     */
    suspend fun saveVariant(variant: ProductVariant, stockCountSeen: Int?): Boolean = saveVariant(variant)
    /** "Em falta" do produto inteiro num toque. false se não existe. */
    suspend fun setProductInStock(productId: String, inStock: Boolean): Boolean
    /** "Em falta" de uma embalagem numa temperatura. `NONE` mexe no estoque natural. false se não existe. */
    suspend fun setVariantInStock(variantId: String, temperature: Temperature, inStock: Boolean): Boolean
}

/** Regras da loja, turnos e bairros. Implementação Room: `RoomStoreRepository` (Tarefa 4). */
interface StoreRepository {
    /** Sem linha gravada, devolve `StoreSettings()` (padrões de fábrica). */
    fun observeSettings(): Flow<StoreSettings>
    suspend fun settings(): StoreSettings
    /** Grava as regras sem nunca mexer no contador de pedidos. */
    suspend fun saveSettings(settings: StoreSettings)
    suspend fun setOpen(open: Boolean)
    fun observeHours(): Flow<List<StoreHours>>
    suspend fun hours(): List<StoreHours>
    suspend fun saveHours(hours: StoreHours)
    suspend fun deleteHours(id: String)
    fun observeNeighborhoods(): Flow<List<Neighborhood>>
    suspend fun neighborhoods(): List<Neighborhood>
    suspend fun saveNeighborhood(neighborhood: Neighborhood)
    /** Fuso do robô (`bot_settings.timezone`, padrão America/Sao_Paulo; inválido cai no padrão). */
    suspend fun timeZone(): ZoneId
}

/** Pedidos. Implementação Room: `OrderStore` (Tarefa 4). */
interface OrderRepository {
    /**
     * Grava o pedido numa transação só: se a `orderKey` já existe, devolve o pedido gravado sem
     * revalidar nada (AlreadyCreated) ou OrderKeyConflict; senão revalida loja aberta, corte do
     * álcool, itens, preços, mínimo, pagamento e limites, congela valores, dá o próximo número,
     * atualiza o endereço salvo do cliente e registra o evento. Nada é gravado se recusar.
     */
    suspend fun createOrder(draft: OrderDraft, now: Long): CreateOrderResult
    /** Move na fila, marcando a data da etapa. Cancelar também cancela a confirmação ainda não enviada. */
    suspend fun moveStatus(orderId: String, to: OrderStatus, now: Long, cancelReason: String? = null): StatusChangeResult
    /** Marca o pino de localização só no pedido de entrega que ainda está aberto. */
    suspend fun markLocationPin(orderId: String): Boolean
    /** Pedidos criados, aceitos, entregues ou cancelados a partir de [fromEpochMs], mais novos primeiro por criação. */
    fun observeOrdersSince(fromEpochMs: Long): Flow<List<Order>>
    /** Pedidos com createdAt em [fromEpochMs, untilEpochMs). */
    suspend fun ordersBetween(fromEpochMs: Long, untilEpochMs: Long): List<Order>
    suspend fun order(orderId: String): OrderWithItems?
    /** Pedidos em andamento do cliente (NEW/ACCEPTED/OUT_FOR_DELIVERY), sem janela de dia, mais novos primeiro. */
    suspend fun openOrdersForClient(clientId: String): List<Order>
    /** Último pedido do cliente que não foi cancelado (base do "repetir pedido"). */
    suspend fun lastOrderForClient(clientId: String): OrderWithItems?
    /** O pedido mais novo do cliente, só se foi cancelado de [since] para cá. Com outro pedido depois dele, `null`. */
    suspend fun lastOrderIfCancelled(clientId: String, since: Long): Order?
    /** O último pedido no Pix que a casa cancelou de [since] para cá, mesmo com outro pedido depois dele: o dinheiro ainda é assunto. */
    suspend fun lastCancelledPixOrder(clientId: String, since: Long): Order?
    /** O último pedido que a casa cancelou de [since] para cá, em qualquer pagamento e mesmo com outro pedido depois dele. */
    suspend fun lastCancelledOrder(clientId: String, since: Long): Order?
    /** Os que a casa cancelou há pouco e o robô ainda não contou nesta conversa. O recado da casa não conta: ninguém sabe se ela o enviou. */
    suspend fun canceladosPorContar(clientId: String, conversationId: String, now: Long): List<Order> = emptyList()
}

/** Cadastro do cliente e os avisos da conversa. Implementação Room: `RoomCustomerRepository` (Tarefa 4). */
interface CustomerRepository {
    suspend fun profile(clientId: String): CustomerProfile?
    /** Cliente novo = nenhum pedido ENTREGUE (§8 do desenho). */
    suspend fun isNewCustomer(clientId: String): Boolean
    /** Grava a data do "tenho 18" só se ainda não havia. false se o cliente não existe. */
    suspend fun confirmAge18(clientId: String, at: Long): Boolean
    suspend fun markLgpdNoticeShown(clientId: String, at: Long): Boolean
    /** Telefone achado na notificação (Fase 1). null apaga. false se a conversa não existe. */
    suspend fun setDetectedPhone(conversationId: String, phone: String?): Boolean
    suspend fun markAttention(conversationId: String, reason: AttentionReason, at: Long): Boolean
    suspend fun clearAttention(conversationId: String): Boolean

    /**
     * Comando APAGAR (LGPD), numa transação só (spec §8: "a entrega atual segue e o cadastro é apagado"):
     * - cliente ANONIMIZADO, não apagado (a resposta "Seus dados foram apagados" precisa dele para sair):
     *   nome "Cliente removido", telefone "", endereço/referência/bairro salvos, 18+ e aviso LGPD nulos,
     *   `nameConfirmed = false`, `anonymizedAt = now`;
     * - pedidos FECHADOS (entregue/cancelado) do cliente: nome "Cliente removido", telefone, endereço e
     *   referência vazios, `clientId` e `conversationId` nulos — valores intactos (o caixa não muda);
     * - pedidos EM ANDAMENTO ficam com os dados até a entrega; `moveStatus` os anonimiza ao fechar;
     * - conversas do cliente: `displayLabel = "Conversa"`, `detectedPhone = null`, sessão e menu apagados;
     *   o `clientId` do binding NÃO é zerado (zerar no meio do lote dispara `StaleBatchException` e
     *   desfaz o próprio APAGAR);
     * - texto (`body`) das mensagens já encerradas dessas conversas no `outbox` (SENT/FAILED/CANCELLED)
     *   vira ""; PENDING (a própria resposta do APAGAR) e UNCERTAIN (em envio) ficam intactas;
     * - evento `CLIENT_ERASED` em `order_events`.
     * Depois disso o perfil fica com `anonymizedAt` gravado e `createOrder` recusa (UnknownClient). Quem
     * religa a conversa a um cliente NOVO é o processador da Fase 1, no início do lote seguinte:
     * ele pergunta ao motor (`InboundConversationEngine.clientRetired`), e o motor da adega
     * (`OrderInboundEngine`) responde `true` quando o cliente tem `anonymizedAt` gravado.
     *
     * [conversa]: por onde o cliente pediu. Pedido que mudou de cadastro por outra conversa não é apagado (`PedidoMudouDeDono.kt`).
     */
    suspend fun eraseClient(clientId: String, now: Long, conversa: String? = null): EraseResult
}

sealed interface EraseResult {
    data class Erased(val anonymizedOrders: Int, val openOrdersKept: Int) : EraseResult
    data object NotFound : EraseResult
}

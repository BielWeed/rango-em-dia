package com.barberflow.app.adega.data

import androidx.room.withTransaction
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.CatalogRepository
import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.CustomerRepository
import com.barberflow.app.adega.domain.DuplicateNeighborhoodException
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreRepository
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.adega.domain.hasActiveNeighborhoodWithSameName
import com.barberflow.app.adega.domain.neighborhoodBecomesAvailable
import com.barberflow.app.contatos.apagarMarcasDoMarcador
import com.barberflow.app.contatos.isContactPreBlock
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.time.DateTimeException
import java.time.ZoneId

internal const val ANONYMIZED_CLIENT_NAME = "Cliente removido"
internal const val ANONYMIZED_CONVERSATION_LABEL = "Conversa"
internal val DEFAULT_STORE_ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")

internal suspend fun resolveStoreTimeZone(db: AppDatabase): ZoneId {
    val raw = db.dao().settingsValue()?.timezone?.trim().orEmpty()
    if (raw.isEmpty()) return DEFAULT_STORE_ZONE
    return try {
        ZoneId.of(raw)
    } catch (_: DateTimeException) {
        DEFAULT_STORE_ZONE
    }
}

/**
 * A loja só conta como cadastrada quando existe a linha de `store_settings` e `storeName` não está
 * em branco. Compartilhada entre o coordenador do robô e a aba Adega.
 */
internal fun isStoreRegistered(settings: StoreSettingsEntity?): Boolean =
    settings != null && settings.storeName.isNotBlank()

/** Consulta `store_settings` no banco para saber se a loja já foi cadastrada. */
internal suspend fun storeRegistered(db: AppDatabase): Boolean =
    isStoreRegistered(db.store().settings())

class RoomCatalogRepository(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) : CatalogRepository {
    override fun observeCatalog(): Flow<CatalogSnapshot> {
        val dao = db.catalog()
        return combine(
            dao.categoriesFlow(),
            dao.productsFlow(),
            dao.variantsFlow(),
        ) { categories, products, variants ->
            CatalogSnapshot(
                categories = categories.map { it.toDomain() },
                products = products.map { it.toDomain() },
                variants = variants.map { it.toDomain() },
            )
        }
    }

    override suspend fun snapshot(): CatalogSnapshot = db.withTransaction {
        val dao = db.catalog()
        CatalogSnapshot(
            categories = dao.categories().map { it.toDomain() },
            products = dao.products().map { it.toDomain() },
            variants = dao.variants().map { it.toDomain() },
        )
    }

    override suspend fun saveCategory(category: Category) {
        db.catalog().upsertCategory(category.toEntity())
    }

    override suspend fun saveProduct(product: Product): Boolean = db.withTransaction {
        val dao = db.catalog()
        if (dao.category(product.categoryId) == null) return@withTransaction false
        dao.upsertProduct(product.toEntity())
        true
    }

    override suspend fun saveVariant(variant: ProductVariant): Boolean =
        save(variant, stockCountSeenKnown = false, stockCountSeen = null)

    override suspend fun saveVariant(variant: ProductVariant, stockCountSeen: Int?): Boolean =
        save(variant, stockCountSeenKnown = true, stockCountSeen = stockCountSeen)

    /**
     * "Estoque acabando": `stockSetAt` só anda quando a dona mudou a contagem. Desligar (`null`) zera os dois. Se a
     * contagem enviada é a que quem editou LEU (`stockCountSeen`), o gravado agora vence (ver [CatalogRepository]).
     * Sem `stockCountSeen`, "o que ele leu" é o que está gravado: diferente do gravado = a dona digitou.
     */
    private suspend fun save(variant: ProductVariant, stockCountSeenKnown: Boolean, stockCountSeen: Int?): Boolean =
        db.withTransaction {
            val dao = db.catalog()
            if (dao.product(variant.productId) == null) return@withTransaction false
            val existing = dao.variant(variant.id)
            val seen = if (stockCountSeenKnown) stockCountSeen else existing?.stockCount
            val sent = variant.stockCount
            val kept = existing?.stockCount
            val (count, setAt) = when {
                sent == null -> null to null
                kept != null && sent == seen -> kept to (existing?.stockSetAt ?: now().coerceAtLeast(0L))
                else -> sent to now().coerceAtLeast(0L)
            }
            dao.upsertVariant(variant.toEntity().copy(stockCount = count, stockSetAt = setAt))
            true
        }

    override suspend fun setProductInStock(productId: String, inStock: Boolean): Boolean =
        db.catalog().setProductInStock(productId, inStock) > 0

    override suspend fun setVariantInStock(
        variantId: String,
        temperature: Temperature,
        inStock: Boolean,
    ): Boolean {
        val dao = db.catalog()
        val updated = when (temperature) {
            Temperature.COLD -> dao.setVariantColdInStock(variantId, inStock)
            Temperature.NATURAL, Temperature.NONE -> dao.setVariantNaturalInStock(variantId, inStock)
        }
        return updated > 0
    }
}

class RoomStoreRepository(private val db: AppDatabase) : StoreRepository {
    override fun observeSettings(): Flow<StoreSettings> =
        db.store().settingsFlow().map { it?.toDomain() ?: StoreSettings() }

    override suspend fun settings(): StoreSettings =
        db.store().settings()?.toDomain() ?: StoreSettings()

    override suspend fun saveSettings(settings: StoreSettings) {
        db.withTransaction {
            val dao = db.store()
            val current = dao.settings()
            dao.upsertSettings(settings.toEntity(nextOrderNumber = current?.nextOrderNumber ?: 1))
            val oldKey = current?.pixKey?.trim().orEmpty()
            val newKey = settings.pixKey.trim()
            if (oldKey.isEmpty()) return@withTransaction
            if (newKey.isEmpty()) {
                dao.cancelPendingPixReplies(oldKey)
                return@withTransaction
            }
            val change = PixSettingsChange(
                oldKey = oldKey,
                newKey = newKey,
                oldHolder = current?.pixHolderName?.trim().orEmpty(),
                newHolder = settings.pixHolderName.trim(),
                oldStoreName = current?.storeName?.trim().orEmpty(),
                newStoreName = settings.storeName.trim(),
            )
            if (!change.requiresQueueUpdate()) return@withTransaction
            val rows = dao.activePixOutboxRows(oldKey)
            var hasReply = false
            for (row in rows) {
                if (row.deduplicationKey.startsWith("reply:")) hasReply = true
                val rewritten = rewritePixQueueText(row.body, change)
                if (rewritten != row.body) {
                    dao.updateActivePixOutboxBody(row.id, rewritten)
                }
            }
            if (hasReply) syncPendingPixNotice(change)
        }
    }

    private suspend fun syncPendingPixNotice(change: PixSettingsChange) {
        for (menu in db.store().pendingPixReplyMenus(change.newKey)) {
            val json = runCatching { JSONObject(menu.itemsJson) }.getOrNull() ?: continue
            val id = json.opt("avisoOutboxId") as? String ?: continue
            val notice = json.opt("avisoNaFila") as? String ?: continue
            val row = db.dao().outboxMessage(id)
            if (row != null && (row.state == "PENDING" || row.state == "UNCERTAIN") && row.deduplicationKey.startsWith("reply:")) {
                val updatedNotice = rewritePixQueueText(notice, change)
                if (updatedNotice != notice) {
                    db.menus().save(menu.copy(itemsJson = json.put("avisoNaFila", updatedNotice).toString()))
                }
            }
        }
    }

    override suspend fun setOpen(open: Boolean) {
        db.withTransaction {
            val dao = db.store()
            if (dao.setOpen(open) == 0) {
                dao.upsertSettings(StoreSettings(isOpen = open).toEntity(nextOrderNumber = 1))
            }
        }
    }

    override fun observeHours(): Flow<List<StoreHours>> =
        db.store().hoursFlow().map { list -> list.map { it.toDomain() } }

    override suspend fun hours(): List<StoreHours> =
        db.store().hours().map { it.toDomain() }

    override suspend fun saveHours(hours: StoreHours) {
        db.store().upsertHours(hours.toEntity())
    }

    override suspend fun deleteHours(id: String) {
        db.store().deleteHours(id)
    }

    override fun observeNeighborhoods(): Flow<List<Neighborhood>> =
        db.store().neighborhoodsFlow().map { list -> list.map { it.toDomain() } }

    override suspend fun neighborhoods(): List<Neighborhood> =
        db.store().neighborhoods().map { it.toDomain() }

    /**
     * Único caminho de gravação de bairro fora da restauração de cópia de segurança (que grava direto no DAO e não
     * passa por aqui). Cadastrar ou reativar um bairro faz quem estava salvo como "Outro bairro" escolher de novo,
     * na mesma transação da gravação: ou o bairro e o esquecimento entram juntos, ou nenhum dos dois.
     */
    override suspend fun saveNeighborhood(neighborhood: Neighborhood) {
        db.withTransaction {
            val store = db.store()
            val existing = store.neighborhoods().map { it.toDomain() }
            // Evita dois bairros ativos com o mesmo nome (sem contar maiúsculas, acentos nem espaços); editar o próprio pode.
            if (neighborhood.active && hasActiveNeighborhoodWithSameName(existing, neighborhood.name, excludeId = neighborhood.id)) {
                throw DuplicateNeighborhoodException()
            }
            val wasActive = existing.firstOrNull { it.id == neighborhood.id }?.active
            if (neighborhoodBecomesAvailable(wasActive, neighborhood.active)) {
                db.adegaCustomers().forgetSavedNeighborhood(CITY_NEIGHBORHOOD_ID)
            }
            store.upsertNeighborhood(neighborhood.toEntity())
        }
    }

    override suspend fun timeZone(): ZoneId = resolveStoreTimeZone(db)
}

class RoomCustomerRepository(private val db: AppDatabase) : CustomerRepository {
    override suspend fun profile(clientId: String): CustomerProfile? =
        db.adegaCustomers().client(clientId)?.toCustomerProfile()

    override suspend fun isNewCustomer(clientId: String): Boolean =
        db.orders().deliveredCountForClient(clientId) == 0

    override suspend fun confirmAge18(clientId: String, at: Long): Boolean = db.withTransaction {
        val dao = db.adegaCustomers()
        if (dao.client(clientId) == null) return@withTransaction false
        dao.confirmAge18(clientId, at)
        true
    }

    override suspend fun markLgpdNoticeShown(clientId: String, at: Long): Boolean =
        db.adegaCustomers().markLgpdNotice(clientId, at) > 0

    override suspend fun setDetectedPhone(conversationId: String, phone: String?): Boolean =
        db.adegaCustomers().setDetectedPhone(conversationId, phone?.trim()?.ifEmpty { null }) > 0

    override suspend fun markAttention(
        conversationId: String,
        reason: AttentionReason,
        at: Long,
    ): Boolean = db.adegaCustomers().markAttention(conversationId, reason.name, at) > 0

    override suspend fun clearAttention(conversationId: String): Boolean =
        db.adegaCustomers().clearAttention(conversationId) > 0

    /**
     * "Apagar dados" tocado pela dona (tela Clientes): além do apagamento de sempre, nenhuma resposta na fila ou reservada
     * deste cliente sai depois, e o texto dela não fica guardado. O APAGAR pedido pelo cliente no WhatsApp usa [eraseClient]:
     * a resposta que confirma o apagamento é dele e precisa sair.
     *
     * [vistos]: os pedidos em outro cadastro, ou de outro cadastro, que a confirmação mostrou. Se já são outros, lança [PedidosMudaram] e nada muda.
     */
    internal suspend fun eraseClientByOwner(clientId: String, now: Long, vistos: PedidosAoApagar? = null): EraseResult = db.withTransaction {
        // Conferido NESTA transação: o cliente pode ter pedido APAGAR depois de a tela ler o cadastro, e a confirmação que ele
        // está para receber não pode ser cancelada.
        val client = db.adegaCustomers().client(clientId) ?: return@withTransaction EraseResult.NotFound
        if (client.anonymizedAt != null) {
            return@withTransaction EraseResult.Erased(
                anonymizedOrders = 0,
                openOrdersKept = db.orders().openOrdersForClient(clientId).size,
            )
        }
        if (vistos != null && vistos != pedidosAoApagar(db, clientId)) throw PedidosMudaram()
        db.adegaCustomers().cancelUnsentOutboxForClient(clientId)
        eraseClient(clientId, now)
    }

    override suspend fun eraseClient(clientId: String, now: Long, conversa: String?): EraseResult = db.withTransaction {
        val customers = db.adegaCustomers()
        if (customers.client(clientId) == null) return@withTransaction EraseResult.NotFound

        val anonymizedOrders = applyErasureCore(db, clientId, now, conversa)
        val ordersDao = db.orders()
        val openOrdersKept = ordersDao.openOrdersForClient(clientId).size

        // Limpa outbox e remove menus ANTES de apagar conversation_sessions para preservar a união de conversas.
        customers.clearFinishedOutboxBodiesForClient(clientId)
        customers.deleteMenusForClient(clientId)
        customers.deleteSessionsForClient(clientId)

        customers.insertErasedClient(ErasedClientEntity(clientId = clientId, erasedAt = now))
        ordersDao.insertEventIgnore(eventoDeApagar(clientId, now, conversa))

        EraseResult.Erased(
            anonymizedOrders = anonymizedOrders,
            openOrdersKept = openOrdersKept,
        )
    }
}

/**
 * Reaplica a anonimização do APAGAR a um cliente (usada tanto pelo `eraseClient` quanto ao
 * restaurar uma cópia com lápide em `erased_clients`): anonimiza o cliente, os pedidos FECHADOS
 * e os bindings sem gravar novo evento e sem mexer em outbox/sessões. [conversa]: por onde o cliente pediu, se foi ele.
 */
internal suspend fun reapplyErasure(db: AppDatabase, clientId: String, now: Long, conversa: String?) {
    applyErasureCore(db, clientId, now, conversa)
}

private suspend fun applyErasureCore(db: AppDatabase, clientId: String, now: Long, conversa: String?): Int {
    val customers = db.adegaCustomers()
    devolverPedidosAntesDeApagar(db, clientId, conversa, now)
    customers.anonymizeClient(clientId, ANONYMIZED_CLIENT_NAME, now)
    val anonymizedOrders = db.orders().anonymizeClosedOrdersForClient(clientId, ANONYMIZED_CLIENT_NAME)
    // O bloqueio "antes de escrever" só existe pelo nome, que sai agora: sem isto sobraria em Bloqueados uma linha que não bloqueia ninguém.
    for (marcador in db.clientesDao().bindingsOfClientAll(clientId).filter { isContactPreBlock(it) }) {
        apagarMarcasDoMarcador(db.dao(), marcador.conversationId)
        db.clientesDao().deleteMessagingBinding(marcador.conversationId)
    }
    // Atualiza bindings ANTES de apagar conversation_sessions para preservar a união de conversas.
    customers.anonymizeBindingsForClient(clientId, ANONYMIZED_CONVERSATION_LABEL)
    return anonymizedOrders
}

package com.barberflow.app.data

import android.content.Context
import androidx.room.*
import com.barberflow.app.adega.data.AdegaCustomerDao
import com.barberflow.app.adega.data.CatalogDao
import com.barberflow.app.adega.data.CategoryEntity
import com.barberflow.app.adega.data.ErasedClientEntity
import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.data.OrderDao
import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.adega.data.OrderEventEntity
import com.barberflow.app.adega.data.OrderItemEntity
import com.barberflow.app.adega.data.ProductEntity
import com.barberflow.app.adega.data.ProductVariantEntity
import com.barberflow.app.adega.data.StoreDao
import com.barberflow.app.adega.data.StoreHoursEntity
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.data.RestauranteDao
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.conversation.ConversationMenuDao
import com.barberflow.app.conversation.ConversationMenuEntity
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "inbound_events")
data class InboundEventEntity(@PrimaryKey val eventKey: String, val receivedAt: Long)

/**
 * `nextAttemptAt` da linha que era UNCERTAIN quando a dona tocou "Já conferi" e virou FAILED: o envio pode ter chegado, e
 * o toque não muda isso. Falha de envio de verdade nunca tem valor negativo. Sem coluna nova.
 */
const val OUTBOX_ACKNOWLEDGED_UNCERTAIN: Long = -1L

@Entity(
    tableName = "outbox",
    indices = [
        Index(value = ["deduplicationKey"], unique = true),
        Index(value = ["conversationId", "state"]),
        Index(value = ["state"]),
    ],
)
data class OutboxEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val body: String,
    val deduplicationKey: String,
    val state: String = "PENDING",
    val attempts: Int = 0,
    @ColumnInfo(defaultValue = "0") val nextAttemptAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
)

/** A mensagem saiu ou pode ter saído: enviada, incerta, ou incerta que a dona já conferiu. */
internal fun OutboxEntity.mayHaveArrived(): Boolean =
    state == "SENT" || state == "UNCERTAIN" || (state == "FAILED" && nextAttemptAt == OUTBOX_ACKNOWLEDGED_UNCERTAIN)

/** Projeção só de leitura para localizar o `handoff:` mais novo dos pedidos abertos sem ler o corpo da mensagem. */
data class HandoffRow(val conversationId: String, val deduplicationKey: String)

@Entity(tableName = "bot_settings")
data class BotSettingsEntity(
    @PrimaryKey val singleton: Int = 1,
    val paused: Boolean = true,
    val timezone: String = "America/Sao_Paulo",
)

@Entity(tableName = "conversation_preferences")
data class ConversationPreferencesEntity(
    @PrimaryKey val singleton: Int = 1,
    /** Carrinho parado some depois de 2 horas (§5.1). */
    val timeoutMinutes: Int = 120,
    @ColumnInfo(defaultValue = "'PADRAO'") val stylePresetId: String = "PADRAO",
) {
    init {
        require(singleton == 1 && timeoutMinutes in 1..120)
        require(stylePresetId in setOf("PADRAO", "FORMAL", "DESCONTRAIDO", "ENXUTO", "PERSONALIZADO"))
    }
}

@Entity(tableName = "messaging_bindings", indices = [Index(value = ["clientId"])])
data class MessagingBindingEntity(
    @PrimaryKey val conversationId: String,
    val displayLabel: String,
    val clientId: String?,
    val paused: Boolean,
    val lastSeenAt: Long,
    val automationSince: Long = 0,
    val lastProcessedAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val blocked: Boolean = false,
    @ColumnInfo(defaultValue = "0") val invalidStreak: Int = 0,
    val detectedPhone: String? = null,
    val attentionReason: String? = null,
    val attentionAt: Long? = null,
    /**
     * Hora (ms) em que a pausa desta conversa começou ou foi renovada pela última fala do dono; a pausa acaba sozinha 1 hora
     * depois (ver `pauseExpired`). `0` = pausa que nunca acaba sozinha (ligar/desligar cliente, bloqueio, cliente ligado a
     * outra conversa, limite sobre pedido da loja ainda sem resposta) ou conversa não pausada.
     */
    @ColumnInfo(defaultValue = "0") val pausedAt: Long = 0,
)

@Entity(tableName = "clients")
data class ClientEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phone: String,
    val source: String? = null,
    @ColumnInfo(defaultValue = "1") val nameConfirmed: Boolean = true,
    val savedAddress: String? = null,
    val savedReference: String? = null,
    val savedNeighborhoodId: String? = null,
    val age18ConfirmedAt: Long? = null,
    val lgpdNoticeShownAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0L,
    val lastOrderAt: Long? = null,
    val anonymizedAt: Long? = null,
) {
    init { require(id.isNotBlank()); require(name.isNotBlank()) }
}

@Entity(tableName = "conversation_sessions", indices = [Index("clientId")])
data class ConversationSessionEntity(
    @PrimaryKey val conversationId: String,
    val clientId: String,
    val step: String,
    val updatedAt: Long,
    val orderKey: String,
)

@Dao
interface AppDao {
    @Query("SELECT * FROM conversation_preferences WHERE singleton=1") suspend fun conversationPreferences(): ConversationPreferencesEntity?
    @Query("SELECT * FROM conversation_preferences WHERE singleton=1") fun conversationPreferencesFlow(): Flow<ConversationPreferencesEntity?>
    @Upsert suspend fun saveConversationPreferences(value: ConversationPreferencesEntity)
    @Query("SELECT * FROM messaging_bindings WHERE conversationId=:id") suspend fun messagingBinding(id: String): MessagingBindingEntity?
    @Query("SELECT * FROM messaging_bindings WHERE clientId=:clientId AND blocked = 0") suspend fun bindingsForClient(clientId: String): List<MessagingBindingEntity>
    @Query("SELECT * FROM messaging_bindings ORDER BY lastSeenAt DESC") fun messagingBindings(): Flow<List<MessagingBindingEntity>>
    @Upsert suspend fun saveMessagingBinding(value: MessagingBindingEntity)
    @Upsert suspend fun saveMessagingBindings(values: List<MessagingBindingEntity>)
    @Query("DELETE FROM conversation_sessions WHERE conversationId=:id") suspend fun deleteConversation(id: String)
    @Query("DELETE FROM messaging_bindings WHERE clientId IS NULL AND blocked = 0 AND paused = 0 AND lastSeenAt<:before") suspend fun pruneUnknownBindings(before: Long)
    @Query("SELECT COUNT(*) FROM messaging_bindings WHERE clientId IS NULL AND blocked = 0 AND paused = 0") suspend fun unknownBindingCount(): Int
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertEvent(value: InboundEventEntity): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertEvents(values: List<InboundEventEntity>)
    @Query("SELECT COUNT(*) FROM inbound_events WHERE eventKey=:eventKey") suspend fun inboundEventCount(eventKey: String): Int
    @Query("SELECT receivedAt FROM inbound_events WHERE eventKey=:eventKey") suspend fun inboundEventAt(eventKey: String): Long?
    /** A maior hora entre as chaves de [de] (inclusive) até [ate] (exclusive): usa o índice da chave, não varre a tabela. */
    @Query("SELECT MAX(receivedAt) FROM inbound_events WHERE eventKey>=:de AND eventKey<:ate") suspend fun ultimaHoraDeEventos(de: String, ate: String): Long?
    @Query("DELETE FROM inbound_events WHERE eventKey=:eventKey") suspend fun deleteInboundEvent(eventKey: String)
    /** As chaves de [de] (inclusive) até [ate] (exclusive), pelo índice da chave. */
    @Query("SELECT eventKey FROM inbound_events WHERE eventKey>=:de AND eventKey<:ate") suspend fun chavesDeEventos(de: String, ate: String): List<String>
    /** As marcas de [de] (inclusive) até [ate] (exclusive), pelo índice da chave, para a tela acompanhar. */
    @Query("SELECT * FROM inbound_events WHERE eventKey>=:de AND eventKey<:ate") fun marcasEntre(de: String, ate: String): Flow<List<InboundEventEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun enqueue(value: OutboxEntity): Long
    @Query("SELECT * FROM bot_settings WHERE singleton=1") fun settings(): Flow<BotSettingsEntity?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveSettings(value: BotSettingsEntity)
    @Query("SELECT * FROM bot_settings WHERE singleton=1") suspend fun settingsValue(): BotSettingsEntity?
    /**
     * Há qualquer dado local da adega no banco? Exclui `bot_settings` (verificado à parte) e
     * `erased_clients` (lápide LGPD preservada pelo "Apagar dados").
     */
    @Query(
        "SELECT CASE WHEN " +
            "EXISTS(SELECT 1 FROM categories) OR " +
            "EXISTS(SELECT 1 FROM products) OR " +
            "EXISTS(SELECT 1 FROM product_variants) OR " +
            "EXISTS(SELECT 1 FROM neighborhoods) OR " +
            "EXISTS(SELECT 1 FROM store_settings) OR " +
            "EXISTS(SELECT 1 FROM store_hours) OR " +
            "EXISTS(SELECT 1 FROM orders) OR " +
            "EXISTS(SELECT 1 FROM order_items) OR " +
            "EXISTS(SELECT 1 FROM order_events) OR " +
            "EXISTS(SELECT 1 FROM clients) OR " +
            "EXISTS(SELECT 1 FROM messaging_bindings) OR " +
            "EXISTS(SELECT 1 FROM conversation_sessions) OR " +
            "EXISTS(SELECT 1 FROM conversation_preferences) OR " +
            "EXISTS(SELECT 1 FROM conversation_menus) OR " +
            "EXISTS(SELECT 1 FROM inbound_events WHERE eventKey NOT LIKE 'dano_recuperado:%' AND eventKey NOT LIKE 'copia_limpeza:%') OR " +
            "EXISTS(SELECT 1 FROM outbox) " +
            "THEN 1 ELSE 0 END",
    )
    suspend fun hasAnyBusinessData(): Int
    @Query("SELECT * FROM clients ORDER BY name") fun clients(): Flow<List<ClientEntity>>
    @Query("SELECT * FROM clients WHERE id=:id") suspend fun client(id: String): ClientEntity?
    @Upsert suspend fun saveClient(value: ClientEntity)
    @Upsert suspend fun saveClients(values: List<ClientEntity>)
    @Query("SELECT * FROM conversation_sessions WHERE conversationId=:id") suspend fun conversation(id: String): ConversationSessionEntity?
    @Query("SELECT * FROM conversation_sessions ORDER BY updatedAt DESC") fun conversations(): Flow<List<ConversationSessionEntity>>
    @Upsert suspend fun saveConversation(value: ConversationSessionEntity)
    @Upsert suspend fun saveConversations(values: List<ConversationSessionEntity>)
    @Query("SELECT * FROM outbox ORDER BY rowid") suspend fun outboxMessages(): List<OutboxEntity>
    @Query("SELECT * FROM outbox WHERE conversationId=:id ORDER BY rowid DESC LIMIT MIN(MAX(:limit,0),100)") suspend fun outboxForConversation(id: String, limit: Int): List<OutboxEntity>
    @Query("SELECT * FROM outbox WHERE conversationId=:id AND state='PENDING' ORDER BY rowid LIMIT 100") suspend fun pendingOutboxForConversation(id: String): List<OutboxEntity>
    @Query("SELECT * FROM outbox WHERE conversationId=:id AND state='PENDING' AND deduplicationKey LIKE 'confirm:%' ORDER BY rowid") suspend fun pendingConfirmations(id: String): List<OutboxEntity>
    @Query("SELECT DISTINCT conversationId FROM outbox WHERE state='PENDING' AND deduplicationKey LIKE 'confirm:%'") suspend fun conversationsWithPendingConfirmations(): List<String>
    /** Linhas que [cancelSupersededOutbox] vai cancelar neste turno (mesmas condições, antes de cancelar). */
    @Query("SELECT * FROM outbox WHERE conversationId=:id AND state='PENDING' AND deduplicationKey NOT LIKE 'confirm:%' ORDER BY rowid") suspend fun supersededOutboxForConversation(id: String): List<OutboxEntity>
    @Query("UPDATE outbox SET state='CANCELLED' WHERE conversationId=:id AND state='PENDING' AND deduplicationKey NOT LIKE 'confirm:%'") suspend fun cancelSupersededOutbox(id: String)
    /** Devolve à fila as linhas canceladas por este turno quando o turno calou de verdade, preservando tentativas e próxima hora. */
    @Query("UPDATE outbox SET state='PENDING' WHERE conversationId=:conversationId AND state='CANCELLED' AND id IN (:ids)") suspend fun restoreCancelledOutbox(conversationId: String, ids: List<String>): Int
    @Query("UPDATE outbox SET state='CANCELLED' WHERE id=:id AND state='PENDING'") suspend fun cancelOutboxById(id: String): Int
    /** Outra resposta ocupa a linha que ainda não saiu e acabou de ser cancelada na mesma transação: o id e o lugar na fila ficam. */
    @Query("UPDATE outbox SET state='PENDING', body=:body WHERE id=:id AND state='CANCELLED'") suspend fun replaceQueuedReply(id: String, body: String): Int
    /** O texto que de fato foi entregue ao WhatsApp numa linha reivindicada (o aviso que leva a confirmação do pedido junto). */
    @Query("UPDATE outbox SET body=:body WHERE id=:id AND state='UNCERTAIN'") suspend fun setClaimedOutboxBody(id: String, body: String): Int
    @Query("UPDATE outbox SET nextAttemptAt=0 WHERE id=:id AND state='PENDING'") suspend fun resetPendingOutboxBackoff(id: String): Int
    @Query("UPDATE outbox SET state='CANCELLED' WHERE conversationId=:id AND state='PENDING'") suspend fun cancelPendingOutbox(id: String)
    /** Avisos e lembretes do pedido de uma pessoa da loja (`handoff:`/`wait:`), do mais novo para o mais antigo. A hora vive na chave. */
    @Query("SELECT * FROM outbox WHERE conversationId=:id AND (deduplicationKey LIKE 'handoff:%' OR deduplicationKey LIKE 'wait:%') ORDER BY rowid DESC LIMIT 50") suspend fun humanNoticeRows(id: String): List<OutboxEntity>
    /** Linhas `handoff:` das conversas que têm pedido aberto, numa consulta só e sem mexer no esquema. */
    @Query(
        "SELECT conversationId, deduplicationKey FROM outbox " +
            "WHERE deduplicationKey LIKE 'handoff:%' " +
            "AND conversationId IN (SELECT DISTINCT conversationId FROM orders WHERE status IN ('NEW', 'ACCEPTED', 'OUT_FOR_DELIVERY') AND conversationId IS NOT NULL)",
    )
    fun openOrderHandoffs(): Flow<List<HandoffRow>>
    /**
     * Cancela o que está pendente, MENOS o aviso e o lembrete da espera pela loja (esses só se cancelam por decisão própria) e
     * a confirmação de PEDIDO JÁ GRAVADO (`confirm:...|o:<pedido>`): o cliente precisa saber que o pedido entrou, e ela sai NA
     * MESMA mensagem do aviso (ver `OutboxDispatcher.dispatch`). Quem decide o destino dela é o processador, que a confere
     * contra o lote (`eligiblePendingConfirmations`), e o dono que cancela o pedido a cancela (`cancelConfirmationsForOrder`).
     */
    @Query("UPDATE outbox SET state='CANCELLED' WHERE conversationId=:id AND state='PENDING' AND deduplicationKey NOT LIKE 'handoff:%' AND deduplicationKey NOT LIKE 'wait:%' AND NOT (deduplicationKey LIKE 'confirm:%' AND deduplicationKey LIKE '%|o:%')") suspend fun cancelPendingOutboxExceptHumanNotices(id: String)
    /** Cancela o que está pendente, MENOS a confirmação de pedido já gravado (o cliente que volta ao robô com "0" ainda precisa saber que o pedido entrou). */
    @Query("UPDATE outbox SET state='CANCELLED' WHERE conversationId=:id AND state='PENDING' AND NOT (deduplicationKey LIKE 'confirm:%' AND deduplicationKey LIKE '%|o:%')") suspend fun cancelPendingOutboxExceptCommittedConfirmations(id: String)
    @Query("UPDATE outbox SET state='CANCELLED' WHERE state='PENDING'") suspend fun cancelAllPendingOutbox()
    @Query("SELECT * FROM outbox WHERE id=:id") suspend fun outboxMessage(id: String): OutboxEntity?
    @Query("UPDATE outbox SET state='UNCERTAIN', attempts=attempts+1 WHERE id=:id AND state='PENDING' AND nextAttemptAt<=:now AND attempts<3") suspend fun claimOutbox(id: String, now: Long): Int
    @Query("UPDATE outbox SET state='PENDING', attempts=CASE WHEN attempts>0 THEN attempts-1 ELSE 0 END WHERE id=:id AND state='UNCERTAIN'") suspend fun unclaimOutbox(id: String): Int
    /** Como [unclaimOutbox] (devolve sem gastar a tentativa), marcando também quando a linha pode ser reivindicada de novo. */
    @Query("UPDATE outbox SET state='PENDING', attempts=CASE WHEN attempts>0 THEN attempts-1 ELSE 0 END, nextAttemptAt=:next WHERE id=:id AND state='UNCERTAIN'") suspend fun unclaimOutboxForRetry(id: String, next: Long): Int
    /** A hora de um aviso/lembrete do pedido da loja vive na chave; ao reivindicar a linha, ela passa a ser a hora do envio. */
    @Query("UPDATE outbox SET deduplicationKey=:key WHERE id=:id AND state='UNCERTAIN'") suspend fun rekeyClaimedOutbox(id: String, key: String): Int
    @Query("UPDATE outbox SET state='PENDING', nextAttemptAt=:next WHERE id=:id AND state='UNCERTAIN' AND attempts<3") suspend fun retryOutbox(id: String, next: Long): Int
    @Query("UPDATE outbox SET state=:state WHERE id=:id AND state='UNCERTAIN'") suspend fun finishOutbox(id: String, state: String)
    /**
     * Grava a entrega efetiva de uma linha já reivindicada (`attempts > 0`) com o texto exato que saiu ao
     * WhatsApp, mesmo se outra transação alterou ou cancelou a linha logo após o envio — preservando `CANCELLED`
     * em confirmações canceladas em voo, marcando `reply:` efetivamente entregue como `SENT` (quando não limpa
     * pela LGPD) para reconhecimento do eco, e sem nunca ressuscitar um corpo já limpo (`body = ''`) pela LGPD.
     */
    @Query(
        "UPDATE outbox SET state=CASE " +
            "WHEN state='UNCERTAIN' THEN 'SENT' " +
            "WHEN state='CANCELLED' AND deduplicationKey LIKE 'reply:%' AND body!='' THEN 'SENT' " +
            "ELSE state END, " +
            "body=CASE WHEN state IN ('SENT', 'CANCELLED') AND body='' THEN '' ELSE :body END, " +
            "nextAttemptAt=:sentAt " +
            "WHERE id=:id AND attempts>0 AND state IN ('UNCERTAIN', 'SENT', 'CANCELLED')",
    )
    suspend fun markOutboxDelivered(id: String, body: String, sentAt: Long): Int
    /** Confirma a entrega de uma confirmação parceira embutida numa mensagem já enviada ao WhatsApp, preservando `CANCELLED`. */
    @Query("UPDATE outbox SET state=CASE WHEN state='UNCERTAIN' THEN 'SENT' ELSE state END WHERE id=:id AND attempts>0 AND state IN ('UNCERTAIN', 'SENT', 'CANCELLED')")
    suspend fun markPartnerDelivered(id: String): Int
    /** Depois de enviada, a linha não tem próxima tentativa: a coluna guarda a hora em que a mensagem saiu. */
    @Query("UPDATE outbox SET nextAttemptAt=:at WHERE id=:id AND state='SENT'") suspend fun markOutboxSentAt(id: String, at: Long)
    @Query("UPDATE outbox SET state='FAILED', nextAttemptAt=$OUTBOX_ACKNOWLEDGED_UNCERTAIN WHERE state='UNCERTAIN'")
    suspend fun acknowledgeUncertainOutbox(): Int

    /** Alguma mensagem recebida ou enviada desde [cutoff]? */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM outbox WHERE createdAt >= :cutoff) " +
            "OR EXISTS(SELECT 1 FROM inbound_events WHERE receivedAt >= :cutoff AND instr(eventKey, ':') = 0)",
    )
    suspend fun hasMessagesSince(cutoff: Long): Boolean

    /** Poda chaves antigas de mensagem; preserva marcas permanentes da dona (todas têm prefixo com ':'). */
    @Query(
        "DELETE FROM inbound_events " +
            "WHERE receivedAt < :cutoff " +
            "AND instr(eventKey, ':') = 0",
    )
    suspend fun pruneOldInboundMessageEvents(cutoff: Long): Int

    /**
     * Poda linhas encerradas da fila de saída com mais de 30 dias (ou legadas sem data após [legacyMinNewer]
     * linhas mais novas na mesma conversa), preservando estados ativos/desconhecidos, falhas ainda mostradas
     * à dona, confirmações/Pix de pedidos abertos e avisos de espera em conversas ainda em HANDOFF.
     */
    @Query(
        "DELETE FROM outbox " +
            "WHERE state IN ('SENT', 'FAILED', 'CANCELLED', 'MANUAL_NOTIFY') " +
            "AND ((createdAt > 0 AND createdAt < :cutoff) " +
            "OR (createdAt = 0 AND (SELECT COUNT(*) FROM outbox newer WHERE newer.conversationId = outbox.conversationId AND newer.rowid > outbox.rowid) >= :legacyMinNewer)) " +
            "AND (:hasProtectedIds = 0 OR id NOT IN (:protectedIds)) " +
            "AND NOT (deduplicationKey LIKE 'confirm:%' AND (" +
            "(instr(deduplicationKey, '|o:') > 0 AND EXISTS (SELECT 1 FROM orders o WHERE o.id = substr(outbox.deduplicationKey, instr(outbox.deduplicationKey, '|o:') + 3) AND o.status NOT IN ('DELIVERED', 'CANCELLED'))) " +
            "OR (instr(deduplicationKey, '|o:') = 0 AND EXISTS (SELECT 1 FROM orders o WHERE o.conversationId = outbox.conversationId AND o.status NOT IN ('DELIVERED', 'CANCELLED'))))) " +
            "AND NOT (instr(deduplicationKey, '|pix:') > 0 AND EXISTS (SELECT 1 FROM orders o WHERE o.id = substr(outbox.deduplicationKey, instr(outbox.deduplicationKey, '|pix:') + 5) AND o.status NOT IN ('DELIVERED', 'CANCELLED'))) " +
            "AND NOT ((deduplicationKey LIKE 'handoff:%' OR deduplicationKey LIKE 'wait:%') AND EXISTS (SELECT 1 FROM conversation_sessions s WHERE s.conversationId = outbox.conversationId AND s.step IN ('HANDOFF', 'HUMAN')))",
    )
    suspend fun pruneOldOutbox(
        cutoff: Long,
        legacyMinNewer: Int,
        hasProtectedIds: Int,
        protectedIds: List<String>,
    ): Int
}

@Database(
    entities = [
        InboundEventEntity::class,
        OutboxEntity::class,
        BotSettingsEntity::class,
        ClientEntity::class,
        ConversationSessionEntity::class,
        MessagingBindingEntity::class,
        ConversationPreferencesEntity::class,
        ConversationMenuEntity::class,
        CategoryEntity::class,
        ProductEntity::class,
        ProductVariantEntity::class,
        NeighborhoodEntity::class,
        StoreSettingsEntity::class,
        StoreHoursEntity::class,
        OrderEntity::class,
        OrderItemEntity::class,
        OrderEventEntity::class,
        ErasedClientEntity::class,
        RestauranteEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao
    abstract fun menus(): ConversationMenuDao
    abstract fun catalog(): CatalogDao
    abstract fun store(): StoreDao
    abstract fun orders(): OrderDao
    abstract fun restaurante(): RestauranteDao
    abstract fun adegaCustomers(): AdegaCustomerDao
    abstract fun clientesDao(): ClientesDao

    companion object {
        internal const val DATABASE_NAME: String = "rango-em-dia.db"
        @Volatile private var instance: AppDatabase? = null
        @Volatile private var instanceAppContext: Context? = null
        internal fun appContextFor(db: AppDatabase): Context? =
            if (instance === db) instanceAppContext else null

        fun open(context: Context): AppDatabase = instance ?: synchronized(this) {
            val appContext = context.applicationContext ?: context
            instance ?: Room.databaseBuilder(appContext, AppDatabase::class.java, DATABASE_NAME)
                .openHelperFactory(BancoDanificado.fabrica)
                .addMigrations(*AppMigrations.ALL)
                .build().also {
                    instanceAppContext = appContext
                    instance = it
                }
        }

        internal fun openInstanceOrNull(): AppDatabase? = instance

        internal fun resetForTest() = synchronized(this) {
            instance?.close()
            instance = null
            instanceAppContext = null
        }

        internal fun closeForTest() = resetForTest()
    }
}

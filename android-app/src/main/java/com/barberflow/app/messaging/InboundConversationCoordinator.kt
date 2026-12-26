package com.barberflow.app.messaging

import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.data.AppDatabase

/**
 * Prefixo da chave de deduplicação das confirmações de pedido na caixa de saída (`confirm:<evento>...`).
 * O processador usa para saber que a confirmação não é "resposta do robô" comum.
 */
internal const val CONFIRMATION_DEDUP_PREFIX: String = "confirm:"

data class InboundTurn(
    val eventId: String,
    val conversationId: String,
    val clientId: String,
    val body: String,
    val mediaKind: MediaKind,
    val now: Long,
    val detectedPhone: String? = null,
    /** Quando a mensagem chegou neste aparelho. Com fila, [now] é bem depois. */
    val chegouEm: Long? = null,
    /** Quando o cliente escreveu. Com o robô fora do ar, [chegouEm] (quando ele viu) é bem depois. */
    val enviadoEm: Long? = null,
    /** true quando mais um erro seguido atinge o limite anti-laço: o restaurante já avisa a casa em vez de calar depois. */
    val ultimoErro: Boolean = false,
)

data class InboundTurnResult(
    val duplicate: Boolean,
    val reply: String?,
    val outboxId: String?,
    val unrecognizedInput: Boolean,
    /** O cliente pediu uma pessoa nesta rodada (a conversa foi para atendimento da loja). Só o robô de verdade avisa o dono. */
    val humanRequested: Boolean = false,
    /** A casa precisa olhar esta conversa, sem o cliente ter pedido uma pessoa. */
    val olharPor: com.barberflow.app.adega.domain.AttentionReason? = null,
    /** A mensagem ficou para a casa ler quando puder, sem som. */
    val naBandeja: Boolean = false,
    val apagou: Boolean = false,
    /** Id do pedido que ESTA rodada acabou de gravar (nunca de um pedido já existente). */
    val orderCreatedId: String? = null,
    /** O que esta rodada soma aos números da casa sobre o pedido escrito numa frase. */
    val contagem: com.barberflow.app.adega.conversation.ContagemDeConversas? = null,
    /** A resposta do cliente ainda pode vir em outro balão ("1", "3", "5"): espere mais antes de responder. */
    val podeContinuar: Boolean = false,
)

/**
 * Runs inside the processor's database transaction. Contract every engine must keep:
 * - claim the turn itself with `dao.insertEvent(InboundEventEntity(turn.eventId, turn.now))` and, when that
 *   returns -1 (already seen), change nothing and return `duplicate = true`;
 * - call `isBlocked(conversationId)` before any transition and stop when it is true;
 * - enqueue outbox rows only as `PENDING`: the reply as `reply:<eventId>` (order confirmations use the
 *   `confirm:` deduplication prefix); the processor decides what is dispatched and when.
 * The processor never claims the event for the engine.
 */
interface InboundConversationCoordinator {
    suspend fun process(turn: InboundTurn, preservePendingPrompt: Boolean): InboundTurnResult
}

interface InboundConversationEngine {
    /** false = o processador ignora esse tipo de mídia em silêncio, como hoje. */
    fun handlesMedia(kind: MediaKind): Boolean
    /**
     * Mensagem do cliente numa conversa em que o robô está calado. O motor só guarda o que não pode se perder (alergia no pedido em
     * montagem): não responde, não enfileira e não reivindica o evento.
     */
    suspend fun anotaSemResponder(db: AppDatabase, conversationId: String, clientId: String, body: String, mediaKind: MediaKind, now: Long) = Unit
    /** O que esta mensagem traz de grave o bastante para tocar o celular da casa com o robô calado. Só lê. [conversationId]: na espera, para saber se a frase continua a alergia que ele acabou de contar. */
    suspend fun assuntosGraves(db: AppDatabase, clientId: String?, body: String, mediaKind: MediaKind, now: Long, esperando: Boolean = false, conversationId: String? = null): List<AssuntoGrave> = emptyList()
    /**
     * true = o cliente do binding foi aposentado (ex.: APAGAR/LGPD anonimizou o cadastro). O processador,
     * no INÍCIO do lote seguinte, religa a conversa a um cliente provisório NOVO, como faz quando o binding
     * não tem cliente. Nunca troca o cliente no meio do lote (isso viraria StaleBatchException e desfaria o APAGAR).
     */
    suspend fun clientRetired(db: AppDatabase, clientId: String): Boolean = false
    /**
     * false = o robô não atende NENHUMA conversa agora (ex.: loja da adega sem cadastro). O processador
     * reivindica os eventos e fica calado ANTES de criar cliente provisório, mexer na cota ou responder.
     */
    suspend fun acceptsTurns(db: AppDatabase): Boolean = true
    /**
     * true = a mensagem [body], igual à anterior do cliente e sem fala do robô entre as duas, NÃO precisa ser processada de
     * novo: neste ponto da conversa repetir não muda nada, e processar só geraria uma segunda resposta. Na dúvida, false
     * (o robô responde normalmente): quem digita adiantado pode estar escolhendo DOIS passos seguidos com o mesmo número.
     * [priorReplyDedupKey] = null: a anterior veio neste mesmo lote e ainda não foi processada (o passo salvo é o passo em
     * que ELA será processada); senão é a chave de deduplicação da resposta dela, que ainda está na fila (o passo salvo é o
     * que ela deixou). Só leitura: nunca grava.
     */
    suspend fun isRedundantRepeat(
        db: AppDatabase,
        conversationId: String,
        body: String,
        priorReplyDedupKey: String?,
        now: Long,
    ): Boolean = false
    fun open(db: AppDatabase, isBlocked: suspend (conversationId: String) -> Boolean): InboundConversationCoordinator
}

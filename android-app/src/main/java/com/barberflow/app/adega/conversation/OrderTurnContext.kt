package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CatalogSnapshot
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.StoreStatus
import com.barberflow.app.adega.domain.UltimoPedido
import com.barberflow.app.cardapio.Habitual
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.messaging.MediaKind
import java.time.ZoneId

/** Entrada normalizada de um turno recebido na conversa do cliente. */
data class OrderInput(
    val text: String,
    val mediaKind: MediaKind = MediaKind.TEXT,
    /** Os balões que responderam juntos à mesma pergunta; quase sempre um só, igual a [text]. */
    val baloes: List<String> = listOf(text),
)

/**
 * Retrato somente leitura de tudo que a máquina de estados precisa para decidir um turno
 * sem acessar banco, relógio ou repositórios.
 */
data class OrderTurnContext(
    val catalog: CatalogSnapshot,
    val settings: StoreSettings,
    val storeStatus: StoreStatus,
    val hours: List<StoreHours>,
    val neighborhoods: List<Neighborhood>,
    val customer: CustomerProfile,
    val isNewCustomer: Boolean,
    val openOrders: List<Order>,
    val lastOrder: OrderWithItems?,
    val now: Long,
    val zone: ZoneId,
    val timedOut: Boolean = false,
    /**
     * true quando o passo é REVIEW e o resumo da chave atual (`reviewOutboxId`) NÃO consta como
     * SENT/UNCERTAIN na outbox (cancelado, falhou, ainda pendente ou estado antigo sem id). Aí o "1"
     * reabre o resumo em vez de gravar: o pedido só nasce de um resumo que saiu para o cliente.
     */
    val reviewUndelivered: Boolean = false,
    /**
     * true quando o aviso "loja fechada" da janela atual (`closedNoticeOutboxId`) consta como SENT/UNCERTAIN
     * na outbox. Sem isso a máquina não silencia: aviso cancelado pelo próprio turno seguinte (rajada) ou
     * falho deixaria o cliente sem nenhuma mensagem por 60 min.
     */
    val closedNoticeDelivered: Boolean = false,
    /**
     * true quando a tela do passo atual (`screenOutboxId`) NÃO chegou ao cliente (presa na fila desde um lote anterior,
     * cancelada, falha ou sumida). Aí a resposta dele não escolhe nada: a máquina reapresenta a tela de agora.
     */
    val screenUndelivered: Boolean = false,
    /** Restaurante: esta mensagem chegou antes de ele ler o último menu. "2" pode ser o prato 2 do status, e não "Repetir o último". */
    val menuPorLer: Boolean = false,
    /** O último resumo saiu há meia hora ou mais: a previsão que ele leu já passou, e confirmar mostra a de agora antes de fechar. */
    val resumoParado: Boolean = false,
    /** O resumo que ele leu veio com "para mudar, mande 4": o que ele pediu ainda não foi feito. */
    val mudancaPorFazer: Boolean = false,
    val withEmojis: Boolean = true,
    /** A casa e o cardápio do restaurante neste instante. `null` = conversa antiga, da adega (sai na fase 5). */
    val loja: LojaNoTurno? = null,
    /** O último pedido, para "Repetir o último" e "Igual à última vez?". */
    val ultimo: UltimoPedido? = null,
    /** O último pedido do cliente, se a casa o cancelou há menos de um dia. */
    val cancelado: Order? = null,
    /** O último Pix que a casa cancelou há menos de um dia, mesmo que ele já tenha feito outro pedido: pode haver dinheiro a devolver. */
    val pixCancelado: Order? = null,
    /** O último que a casa cancelou há menos de um dia, em qualquer pagamento e mesmo com outro pedido depois. */
    val ultimoCancelado: Order? = null,
    /** Cancelados que ele ainda não sabe: a notícia vai em cima da primeira resposta, uma vez. */
    val porContar: List<Order> = emptyList(),
    /** true quando mais um erro seguido fecha o limite anti-laço do processador: o restaurante já entrega à casa com DESISTI. */
    val ultimoErro: Boolean = false,
    /** Restaurante: há pouco ele leu [com.barberflow.app.cardapio.TextosDaCasa.DEIXEI]. Quem insiste quer ser lido. */
    val leuQueDeixei: Boolean = false,
    /** Restaurante: responde como se não houvesse a procura do prato escrito. Só a trava do recado usa. */
    val semBusca: Boolean = false,
) {
    val habitual: Habitual? get() = ultimo?.habitual
}

/** Efeitos colaterais declarados pela máquina pura para o executor aplicar fora dela. */
sealed interface OrderEffect {
    data class ConfirmName(val name: String) : OrderEffect
    data object ConfirmAge18 : OrderEffect
    data object MarkLgpdNoticeShown : OrderEffect
    data class MarkAttention(val reason: AttentionReason) : OrderEffect
    /** A casa lê quando puder: aviso sem som, sem marca no cartão do pedido, e a conversa segue com o robô. */
    data object DeixaNaBandeja : OrderEffect
    /** Marca o pino de localização no pedido de entrega ainda aberto, na mesma transação do turno. */
    data class MarkOrderLocationPin(val orderId: String) : OrderEffect
    data object EraseCustomer : OrderEffect
}

/** Resultado da máquina para um turno: responder diretamente ou gravar o pedido antes. */
sealed interface OrderDecision {
    data class Reply(
        val next: OrderConversationState,
        val reply: OrderReply?,
        val effects: List<OrderEffect> = emptyList(),
        val unrecognizedInput: Boolean = false,
        val isConfirmation: Boolean = false,
        val orderId: String? = null,
        /** true quando esta resposta é um aviso "loja fechada" novo: o coordenador grava o id da outbox dele. */
        val closedNoticeIssued: Boolean = false,
        /**
         * true quando esta resposta traz uma lista REFEITA do catálogo de agora (item mostrado deixou de valer) ou a tela
         * reapresentada porque a anterior não chegou: o coordenador a grava em `screenOutboxId` e ela só vale depois de
         * sair, nem como digitação adiantada no mesmo lote.
         */
        val menuRebuilt: Boolean = false,
        /** O que vai em cima da pergunta e o cliente precisa ler, mesmo que ele escreva antes de esta resposta sair (`avisoNaFila`). */
        val aviso: String? = null,
        /** Restaurante: repetiu exatamente a mesma tela sem nenhuma mudança, então a original já enviada (SENT) pode seguir valendo. */
        val mesmaTela: Boolean = false,
        /** Restaurante: o número não valeu porque o menu ainda não tinha sido lido. Se aquele menu ainda chega a ele, esta resposta não sai. */
        val antesDoMenu: Boolean = false,
        /** Restaurante: quem respondeu foi a procura do prato escrito. Só a trava do recado lê, e nunca sai da conversa. */
        val pelaBusca: Boolean = false,
    ) : OrderDecision

    data class PlaceOrder(
        val state: OrderConversationState,
        val draft: OrderDraft,
    ) : OrderDecision

    /** O cliente confirmou o resumo do restaurante: gravar [state].pedido com a chave de [state]. */
    data class GravarPedido(val state: OrderConversationState) : OrderDecision
}

package com.barberflow.app.adega.ui

import android.content.Context
import androidx.compose.runtime.Composable
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.CANCELADO_AINDA_EH_ASSUNTO_MS
import com.barberflow.app.adega.domain.CANCELADO_AINDA_EH_NOTICIA_MS
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.canceladoDesde
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.ui.FeedbackNotice

/** Por que a casa não vai fazer o pedido. [frase] é o que o cliente lê; a casa ainda confere e toca em enviar. */
internal enum class MotivoDaRecusa(val rotulo: String, val frase: String) {
    ACABOU("Acabou um item", "Um item do seu pedido acabou e não vamos conseguir preparar. Desculpe! Para escolher outra coisa, mande *0*."),
    CHEIA("Cozinha cheia", "A cozinha está cheia e não vamos conseguir preparar no prazo. Desculpe!"),
    LONGE("Não entregamos nesse endereço", "Não conseguimos entregar no seu endereço. Desculpe!"),
    CLIENTE("O cliente pediu", "Cancelamos como você pediu."),
    OUTRO("Outro motivo", "Não vamos conseguir atender esse pedido agora. Desculpe!"),
    ;

    companion object {
        fun para(pickup: Boolean): List<MotivoDaRecusa> = entries.filter { it != LONGE || !pickup }
    }
}

internal fun recadoDaRecusa(order: Order, motivo: MotivoDaRecusa): String = listOfNotNull(
    "*Seu pedido #${order.orderNumber} foi cancelado.*",
    motivo.frase,
    TextosDaCasa.PIX_A_DEVOLVER.takeIf { order.temParteNoPix },
).joinToString("\n\n")

/** Na folha do cancelado: o app não sabe se a casa tocou em enviar. */
internal const val RECADO_DA_RECUSA_POR_ENVIAR = "O WhatsApp abriu com o recado, mas quem envia é você. Se não enviou, toque em Avisar cliente."

/**
 * O mesmo recado da recusa, para a casa enviar depois. `null` quando ela escolheu não avisar, quando passou o prazo em que o robô ainda
 * contaria o cancelamento, ou quando o pedido não é mais de ninguém (dados apagados).
 */
internal fun recadoDaRecusaDeNovo(order: Order, now: Long): String? {
    val motivo = MotivoDaRecusa.entries.find { it.rotulo == order.cancelReason } ?: return null
    val aindaVale = order.canceladoDesde(now - if (order.temParteNoPix) CANCELADO_AINDA_EH_ASSUNTO_MS else CANCELADO_AINDA_EH_NOTICIA_MS)
    return if (aindaVale && (order.clientId != null || order.conversationId != null)) recadoDaRecusa(order, motivo) else null
}

/** Quem já está com o pedido na mão não fica sabendo pelo app. [antes] é o pedido como estava ANTES de cancelar. */
internal fun quemAvisarDoCancelamento(antes: Order, mandaParaCozinha: Boolean): String? = when {
    antes.status == OrderStatus.ACCEPTED && mandaParaCozinha -> "Avise a cozinha."
    antes.status == OrderStatus.OUT_FOR_DELIVERY && !antes.isPickup -> "Avise o entregador."
    else -> null
}

/**
 * Cancela primeiro e só depois abre o WhatsApp com o recado: se o WhatsApp faltar, o pedido já saiu da fila e a tela avisa.
 * Com a cozinha ou o entregador por avisar, o texto vai como [FeedbackNotice]: não some sozinho enquanto a casa está no WhatsApp.
 * [motivo] `null` = sem avisar. Roda dentro do `host.execute` de quem chama.
 */
internal suspend fun cancelarPedido(
    context: Context,
    db: AppDatabase,
    orderId: String,
    motivo: MotivoDaRecusa?,
    semMotivo: String?,
    aoCancelar: suspend () -> Unit = {},
): String {
    val store = OrderStore(db)
    // Lido antes: o cancelamento de quem pediu para apagar os dados solta o pedido do cliente e da conversa.
    val pedido = store.order(orderId) ?: throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
    when (store.moveStatus(orderId, OrderStatus.CANCELLED, pedidosNowEpochMs(), motivo?.rotulo ?: semMotivo)) {
        is StatusChangeResult.Moved -> aoCancelar()
        is StatusChangeResult.Unchanged -> {
            aoCancelar()
            return ""
        }
        StatusChangeResult.NotFound, is StatusChangeResult.NotAllowed -> throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
    }
    val quemAvisar = quemAvisarDoCancelamento(pedido.order, db.restaurante().casa()?.mandarParaCozinha == true)
    val feito = listOfNotNull(statusMovedMessage(pedido.order.orderNumber, OrderStatus.CANCELLED), quemAvisar).joinToString(" ")
    if (motivo == null) return if (quemAvisar == null) feito else throw FeedbackNotice(feito)
    val aviso = notifyCustomerDetailed(context, db, pedido, recadoDaRecusa(pedido.order, motivo), recusa = true)
    return when {
        aviso.outcome == NotifyOutcome.WHATSAPP_MISSING -> throw FeedbackNotice("$feito $WHATSAPP_BUSINESS_MISSING_MESSAGE")
        aviso.echoRecordFailed -> throw FeedbackNotice("$feito $ECHO_RECORD_FAILED_WARNING")
        quemAvisar != null -> throw FeedbackNotice(feito)
        else -> feito
    }
}

@Composable
internal fun DialogoDaRecusa(titulo: String, pickup: Boolean, habilitado: Boolean, onEscolher: (MotivoDaRecusa?) -> Unit, onVoltar: () -> Unit) {
    DialogoOpcoesCasa(
        titulo = titulo,
        descricao = "Ao escolher, o pedido é cancelado na hora e não volta. Se escolher um motivo, o WhatsApp abre com o recado pronto.",
        opcoes = MotivoDaRecusa.para(pickup).map { m -> OpcaoDialogoCasa(m.rotulo, preenchido = false) { onEscolher(m) } } +
            OpcaoDialogoCasa("Sem avisar o cliente", preenchido = false) { onEscolher(null) },
        habilitado = habilitado,
        onCancelar = onVoltar,
        voltar = "Voltar",
    )
}

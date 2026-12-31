package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CANCELADO_AINDA_EH_ASSUNTO_MS
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.adega.ui.AdegaMoney
import com.barberflow.app.conversas.safeConversationName
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.CancellationException

/**
 * O que o robô acabou de fazer e o dono precisa saber no celular. É recolhido DENTRO da transação do lote e só entregue
 * depois que ela gravou ([OperationalMessageProcessor]): lote desfeito não avisa, evento repetido não avisa.
 */
sealed interface OwnerNotice {
    /** O cliente desta conversa pediu uma pessoa (a conversa foi para o atendimento da loja). [assuntos]: do que falava a mensagem que chamou. */
    data class StoreRequested(val conversationId: String, val at: Long = System.currentTimeMillis(), val assuntos: List<AssuntoGrave> = emptyList()) : OwnerNotice

    /** A conversa já espera a casa e o cliente escreveu algo grave. [pedido]: só quando não há dúvida de qual é. */
    data class AssuntoNaEspera(val conversationId: String, val assuntos: List<AssuntoGrave>, val at: Long, val pedido: Int? = null) : OwnerNotice

    /**
     * A conversa deixou de esperar a loja (o cliente mandou "0" ou a pausa de 1 hora acabou sozinha): o aviso do pedido sai
     * da bandeja só depois da gravação. Com [resetThrottle] (volta automática depois de 1 hora) age igual ao "Devolver ao
     * robô" (`ownerReturned`), limpando também a janela de som de 30 min.
     */
    data class LeftWaiting(val conversationId: String, val resetThrottle: Boolean = false) : OwnerNotice

    /** O cliente apagou os dados: [nomes] (o do cadastro e o do contato) saem de tudo que o celular da casa guarda ou mostra. */
    data class DadosApagados(val conversationId: String, val nomes: List<String>) : OwnerNotice

    /** Chegou o que o robô não resolve (áudio, foto, comprovante de Pix) ou ele não entendeu: a casa precisa abrir a conversa. */
    data class PrecisaOlhar(
        val conversationId: String,
        val motivo: AttentionReason,
        val at: Long = System.currentTimeMillis(),
        /** Com [AttentionReason.HUMAN]: o pedido de quem deixou o recado. */
        val pedido: Int? = null,
        /** Ele escreveu agora ("já paguei", "é apto 32, quero outro pedido") e o robô segue com ele. `false`: foi foto, ou um recado que ficou para trás. */
        val escrito: Boolean = false,
    ) : OwnerNotice

    /** O robô não reconheceu a mensagem, e ela não tem marca de recado: a casa lê quando puder. Nunca toca. */
    data class DeixouMensagem(val conversationId: String, val at: Long) : OwnerNotice

    /**
     * O robô errou nesta conversa e a entregou à casa ([ErroNaConversa]). [deNovo]: segunda vez em 24 horas.
     * [lembrete]: o cliente voltou a escrever na mesma espera.
     */
    data class RoboParou(
        val conversationId: String,
        val comCarrinho: Boolean,
        val deNovo: Boolean,
        val at: Long,
        val lembrete: Boolean = false,
    ) : OwnerNotice

    /** O robô gravou um pedido novo (só quando o pedido foi criado de verdade nesta rodada). */
    data class OrderCreated(val orderId: String) : OwnerNotice

    /** Não avisa ninguém: soma os números do diário, depois que o turno gravou. */
    data class Contagem(val soma: com.barberflow.app.adega.conversation.ContagemDeConversas) : OwnerNotice

    /** Um pedido foi cancelado (ver [OrderStore], gancho `onOrderCancelled`). */
    data class OrderCancelled(val orderId: String) : OwnerNotice
}

internal enum class OrderNoticeKind { CREATED, CANCELLED }

/** Tudo que o aviso de pedido precisa para ser escrito. Separado do banco para o texto ser testado sozinho. */
internal data class OrderNotice(
    val kind: OrderNoticeKind,
    val orderId: String,
    val orderNumber: Int,
    val clientName: String,
    val totalCents: Long,
    val neighborhoodName: String,
    /** Embalagens cuja contagem chegou a 0 com este pedido (ex.: `"Heineken Lata 350 ml"`). */
    val soldOutItems: List<String> = emptyList(),
)

/** Lê o que falta no banco (já gravado) e entrega o aviso. Nunca lança, para nada daqui derrubar o robô. */
internal object OwnerNoticeDelivery {
    private const val TAG = "OwnerNoticeDelivery"

    suspend fun deliver(context: Context, db: AppDatabase, notice: OwnerNotice) {
        try {
            when (notice) {
                is OwnerNotice.StoreRequested -> deliverStoreRequest(context, db, notice.conversationId, notice.at, notice.assuntos)
                is OwnerNotice.AssuntoNaEspera -> deliverAssunto(context, db, notice)
                is OwnerNotice.LeftWaiting -> if (notice.resetThrottle) {
                    StoreRequestAlerts(context).ownerReturned(notice.conversationId)
                } else {
                    StoreRequestAlerts(context).clienteVoltou(notice.conversationId)
                }
                is OwnerNotice.DadosApagados -> {
                    BlindWindowNotice(context).esquecer(notice.conversationId)
                    MessagingSettings(context).esquecerNomes(notice.nomes)
                }
                is OwnerNotice.PrecisaOlhar -> deliverOlhar(context, db, notice)
                is OwnerNotice.DeixouMensagem -> deliverMensagem(context, db, notice)
                is OwnerNotice.RoboParou -> deliverRoboParou(context, db, notice)
                is OwnerNotice.Contagem -> RobotDiary(context).recordContagem(notice.soma)
                is OwnerNotice.OrderCreated -> deliverOrder(context, db, notice.orderId, OrderNoticeKind.CREATED)
                is OwnerNotice.OrderCancelled -> deliverOrder(context, db, notice.orderId, OrderNoticeKind.CANCELLED)
            }
            // Só depois de tentar. Banco que falhou acima deixa a marca, e a próxima conferência tenta de novo; aviso que o Android recusou, não.
            AvisoDeConversaPendente.entregue(context, db, notice)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "aviso ao dono não saiu: ${error.javaClass.simpleName}")
        }
    }

    private suspend fun deliverStoreRequest(context: Context, db: AppDatabase, conversationId: String, at: Long, assuntos: List<AssuntoGrave>) {
        val dao = db.dao()
        val binding = dao.messagingBinding(conversationId) ?: return
        // Devolvida ou bloqueada entre a gravação e agora: o aviso nasceria velho.
        if (!isWaitingForStore(binding, dao.conversation(conversationId))) return
        val client = binding.clientId?.let { dao.client(it) }
        // A mesma regra de nome da tela Conversas: nome confirmado do cadastro, senão o rótulo do contato (nunca o nome provisório).
        // Cliente que alterna "atendente" e "0" não faz o celular do dono tocar sem parar: o aviso TOCA no máximo 1 vez por
        // conversa a cada 30 min. Dentro da janela ele continua aparecendo na bandeja, só que sem som nem vibração.
        val throttle = StoreRequestThrottle(context)
        // O lembrete que vence junto com um assunto grave não toca por cima dele. E o limite de 30 min é do pedido genérico: quem voltou ao
        // robô com "0" e agora diz que é alérgico chama a casa de novo, com som.
        val generico = throttle.allows(conversationId, at) && throttle.semAssuntoHaPouco(conversationId, at)
        val mudo = celularMudo(context, StoreRequestAlerts.CHANNEL_ID)
        val rings = generico || assuntos.any { throttle.podeTocar(conversationId, it, at, mudo) }
        val store = OrderStore(db)
        val pedido = client?.let { OpenOrderPolicy.latestCounting(store.openOrdersForClient(it.id), at)?.orderNumber }
        val pixCancelados = client?.let { store.pixCancelados(it.id, at - CANCELADO_AINDA_EH_ASSUNTO_MS) }.orEmpty().map { it.orderNumber }
        val posted = StoreRequestAlerts(context).raise(
            conversationId = conversationId,
            displayName = safeConversationName(binding, client),
            silent = !rings,
            pedido = pedido,
            pixCancelados = pixCancelados,
            onPosted = {
                if (generico) throttle.record(conversationId, at)
            },
        )
        if (posted) StoreRequestAlerts(context).tirarMensagem(conversationId)
        if (posted && rings) {
            val channelMuted = !RobotAlerts.isChannelAudible(context, StoreRequestAlerts.CHANNEL_ID)
            // "Quero cancelar" que chamou a casa já é o toque de cancelar; com canal silenciado não gasta os 30 min.
            for (assunto in assuntos) throttle.tocou(conversationId, assunto, at, mudo || channelMuted)
        }
    }

    /**
     * Cada assunto toca uma vez a cada 30 minutos, e a conversa uma vez a cada 2, menos alergia e passar mal. Fora disso só atualiza a bandeja,
     * e o que ficou mudo, por regra ou porque o celular estava sem som, não conta como dado: se a pessoa escrever de novo, toca. Numa ligação o
     * Android troca o toque por um bipe, e aí vale só o limite de 2 minutos, até a ligação acabar.
     */
    private suspend fun deliverAssunto(context: Context, db: AppDatabase, notice: OwnerNotice.AssuntoNaEspera) {
        val binding = db.dao().messagingBinding(notice.conversationId) ?: return
        if (binding.blocked) return
        val nome = safeConversationName(binding, binding.clientId?.let { db.dao().client(it) })
        val throttle = StoreRequestThrottle(context)
        val mudo = celularMudo(context, StoreRequestAlerts.CHANNEL_ID)
        val toca = notice.assuntos.firstOrNull { throttle.podeTocar(notice.conversationId, it, notice.at, mudo) }
        val saiu = AvisoDeOlhar(context).avisarAssunto(notice.conversationId, nome, toca ?: notice.assuntos.first(), silencioso = toca == null, pedido = notice.pedido, eDinheiro = AssuntoGrave.DINHEIRO in notice.assuntos)
        if (saiu && toca != null) throttle.tocou(notice.conversationId, toca, notice.at, mudo)
    }

    private suspend fun deliverMensagem(context: Context, db: AppDatabase, notice: OwnerNotice.DeixouMensagem) {
        val binding = db.dao().messagingBinding(notice.conversationId) ?: return
        // O balão seguinte já chamou a casa, ou ela assumiu a conversa: o robô não continua atendendo.
        if (binding.blocked || binding.paused || isWaitingForStore(binding, db.dao().conversation(notice.conversationId))) return
        val nome = safeConversationName(binding, binding.clientId?.let { db.dao().client(it) })
        val abertos = binding.clientId?.let { OpenOrderPolicy.countingOpenOrders(OrderStore(db).openOrdersForClient(it), notice.at) }.orEmpty()
        // Com dois abertos o robô não sabe de qual ele fala, e não diz.
        val pedido = if (abertos.isEmpty()) binding.clientId?.let { db.orders().newestOrderForClient(it) }?.orderNumber else abertos.singleOrNull()?.orderNumber
        AvisoDeOlhar(context).avisarMensagem(notice.conversationId, nome, pedido)
    }

    private suspend fun deliverOlhar(context: Context, db: AppDatabase, notice: OwnerNotice.PrecisaOlhar) {
        val binding = db.dao().messagingBinding(notice.conversationId) ?: return
        if (binding.blocked) return
        val nome = safeConversationName(binding, binding.clientId?.let { db.dao().client(it) })
        // Cinco áudios seguidos tocam uma vez. Comprovante é dinheiro: volta a tocar depois de 2 min (cinco fotos juntas tocam uma vez).
        val throttle = StoreRequestThrottle(context)
        val pix = notice.motivo == AttentionReason.PIX_RECEIPT
        val chave = when {
            pix -> StoreRequestThrottle.pix(notice.conversationId)
            // É o mesmo chamado de "quer falar com a casa": se aquele já tocou, este só fica na bandeja.
            notice.motivo == AttentionReason.HUMAN -> notice.conversationId
            else -> StoreRequestThrottle.olhar(notice.conversationId)
        }
        val toca = notice.motivo == AttentionReason.LOOP || notice.motivo == AttentionReason.QUOTA || (throttle.allows(chave, notice.at, if (pix) StoreRequestThrottle.PIX_WINDOW_MS else StoreRequestThrottle.WINDOW_MS) &&
            // "Sou alérgica" e "0" juntos: o assunto acabou de tocar, e o recado dele só fica na bandeja.
            (notice.motivo != AttentionReason.HUMAN || throttle.semAssuntoHaPouco(notice.conversationId, notice.at)))
        val store = OrderStore(db)
        val noPix = if (pix) binding.clientId?.let { OpenOrderPolicy.countingOpenOrders(store.openOrdersForClient(it), notice.at) }.orEmpty().filter { it.temParteNoPix } else emptyList()
        // Com dois no Pix, ou um cancelado há pouco, a foto pode ser de qualquer um: sem número é melhor que o número errado.
        val pedido = if (!pix) notice.pedido
            else noPix.singleOrNull()?.orderNumber?.takeIf { binding.clientId?.let { id -> store.lastCancelledPixOrder(id, notice.at - CANCELADO_AINDA_EH_ASSUNTO_MS) } == null }
        val saiu = noPix.isNotEmpty() && noPix.all { it.status == OrderStatus.OUT_FOR_DELIVERY }
        val posto = AvisoDeOlhar(context).avisar(notice.conversationId, nome, notice.motivo, silencioso = !toca, pedido = pedido, saiu = saiu, escrito = notice.escrito)
        if (posto && toca) throttle.record(chave, notice.at)
        if (posto && (notice.motivo == AttentionReason.LOOP || notice.motivo == AttentionReason.QUOTA)) StoreRequestAlerts(context).tirarMensagem(notice.conversationId)
    }

    /** O erro sempre toca: o cliente acabou de ler que a casa vai continuar. O lembrete dele segue o limite de 30 min do "quer falar com a casa". */
    private suspend fun deliverRoboParou(context: Context, db: AppDatabase, notice: OwnerNotice.RoboParou) {
        val binding = db.dao().messagingBinding(notice.conversationId) ?: return
        if (binding.blocked) return
        // Devolvida entre a gravação e agora: o lembrete nasceria velho.
        if (notice.lembrete && !isWaitingForStore(binding, db.dao().conversation(notice.conversationId))) return
        val nome = safeConversationName(binding, binding.clientId?.let { db.dao().client(it) })
        val throttle = StoreRequestThrottle(context)
        val toca = !notice.lembrete || throttle.allows(notice.conversationId, notice.at)
        val posto = StoreRequestAlerts(context).raiseRoboParou(
            notice = notice,
            displayName = nome,
            silencioso = !toca,
            onPosted = { throttle.record(notice.conversationId, notice.at) },
        )
        if (posto) StoreRequestAlerts(context).tirarMensagem(notice.conversationId)
    }

    private suspend fun deliverOrder(context: Context, db: AppDatabase, orderId: String, kind: OrderNoticeKind) {
        val aviso = avisoDoPedido(db, orderId, kind) ?: return
        val alertas = OrderAlerts(context)
        val saiu = alertas.raise(aviso)
        if (kind == OrderNoticeKind.CREATED) {
            if (saiu) PedidoVisto.tocou(context, listOf(orderId), mudo = celularMudo(context, OrderAlerts.CHANNEL_ID))
            val pedido = db.orders().order(orderId)
            // Respondido ou visto enquanto o aviso saía: quem respondeu não achou o que tirar da bandeja, e ele ficaria tocando. Só este sai: outro pode estar tocando.
            if (saiu) if (pedido?.status != OrderStatus.NEW.name || PedidoVisto.foiVisto(context, orderId)) tirarAtendidos(context, { db }, setOf(orderId))
            pedido?.let { PedidoEsperando.agendar(context, db, agora = it.createdAt) }
            // Por último: riscado antes, o app que morresse aqui no meio deixava o pedido sem lembrete. Quem conferir no meio vê o aviso na bandeja e não toca.
            if (saiu) AvisoRecuperavel.resolvido(context, orderId)
        }
    }

    private suspend fun avisoDoPedido(db: AppDatabase, orderId: String, kind: OrderNoticeKind): OrderNotice? {
        val orderWithItems = OrderStore(db).order(orderId) ?: return null
        val order = orderWithItems.order
        // O pedido pode ter mudado de novo entre a gravação e agora: avisa só o estado que ainda é verdade.
        val expected = if (kind == OrderNoticeKind.CANCELLED) OrderStatus.CANCELLED else OrderStatus.NEW
        if (order.status != expected) return null
        val soldOutItems = if (kind == OrderNoticeKind.CREATED) {
            soldOutLabelsForOrder(db, orderWithItems.items)
        } else {
            emptyList()
        }
        return OrderNotice(
            kind = kind,
            orderId = order.id,
            orderNumber = order.orderNumber,
            clientName = sanitizeClientDisplayNameOrNull(order.customerNameSnapshot) ?: "Cliente",
            totalCents = order.totalCents,
            neighborhoodName = order.neighborhoodName.trim(),
            soldOutItems = soldOutItems,
        )
    }

    /** O toque deste pedido foi cortado ([ReligarPedido]). Só toca o que ainda é Novo; mudou enquanto religava, o aviso sai na hora. */
    suspend fun religar(context: Context, db: AppDatabase, orderId: String, geracao: Long): Boolean {
        val aviso = avisoDoPedido(db, orderId, OrderNoticeKind.CREATED) ?: return false
        val alertas = OrderAlerts(context)
        if (!alertas.religar(OrderAlerts.tagFor(aviso), geracao) { montarNovo(aviso) }) return false
        PedidoVisto.tocou(context, listOf(orderId), mudo = false)
        if (db.orders().order(orderId)?.status != OrderStatus.NEW.name) tirarAtendidos(context, { db }, setOf(orderId))
        return true
    }

    /** Tira da bandeja os avisos destes pedidos. Se era um deles que tocava, volta o pedido que tocava antes e ainda ninguém viu. Nunca lança. */
    fun tirarAtendidos(context: Context, banco: () -> AppDatabase, orderIds: Set<String>) {
        if (OrderAlerts(context).tirarAtendidos(orderIds)) ReligarPedido.tirouOQueTocava(context, banco)
    }

    private suspend fun soldOutLabelsForOrder(db: AppDatabase, items: List<OrderItem>): List<String> {
        val catalogDao = db.catalog()
        val seenVariants = HashSet<String>()
        val labels = ArrayList<String>()
        for (item in items) {
            val variantId = item.variantId ?: continue
            if (!seenVariants.add(variantId)) continue
            val variant = catalogDao.variant(variantId) ?: continue
            if (variant.stockCount == 0) {
                val product = item.productNameSnapshot.trim()
                val variantLabel = item.variantLabelSnapshot.trim()
                val fullLabel = when {
                    product.isNotEmpty() && variantLabel.isNotEmpty() -> "$product $variantLabel"
                    product.isNotEmpty() -> product
                    else -> variantLabel
                }
                if (fullLabel.isNotEmpty()) labels += fullLabel
            }
        }
        return labels
    }

    /** Apagar os dados ou restaurar uma cópia: nenhum aviso de cliente ou pedido pode ficar na bandeja. Nunca lança. */
    fun cancelAll(context: Context) {
        try {
            StoreRequestThrottle(context).clear()
            BlindWindowNotice(context).clear()
            RobotWatchState(context).clearBlindWindow()
            OrderAlerts.esquecerToques()
            PedidoVisto.esquecerTudo(context)
            PedidoEsperando.esquecerTudo(context)
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            for (active in manager.activeNotifications) {
                if (active.id == StoreRequestAlerts.NOTIFICATION_ID ||
                    active.id == AvisoDeOlhar.NOTIFICATION_ID ||
                    active.id == AvisoDeOlhar.RECADO_ID ||
                    active.id == AvisoDeOlhar.PIX_ID ||
                    active.id == AvisoDeOlhar.MENSAGEM_ID ||
                    active.id in AvisoDeOlhar.ASSUNTO_IDS ||
                    active.id == OrderAlerts.NOTIFICATION_ID ||
                    active.id == BlindWindowNotice.NOTIFICATION_ID
                ) {
                    manager.cancel(active.tag, active.id)
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "não consegui limpar os avisos de cliente: ${error.javaClass.simpleName}")
        }
    }
}

/**
 * Aviso no celular de pedido novo e de pedido cancelado (plano 18/12/2026).
 *
 * - Canal `pedidos_adega`, id 7106, uma notificação por TIPO de evento: `novo:<id>` e `cancelado:<id>` (um não apaga o
 *   outro; o mesmo evento repetido substitui a si mesmo e não toca de novo).
 * - Pedido novo toca SEM PARAR até alguém abrir a bandeja, abrir o app ou tocar na tela dele ([calar]): numa cozinha, um toque
 *   só não é ouvido. O volume e o "não perturbe" do celular continuam valendo.
 * - No Android 15+, com o "não perturbe" desligado, pedido novo e lembrete saem como alarme ([avisoDoRango]), para o segundo em
 *   menos de um minuto não tocar baixo. Com ele ligado, saem como evento e ficam calados como antes.
 * - Toque abre o app em Pedidos. Na tela bloqueada só aparece a versão genérica, sem nome e sem valor.
 * - Nunca lança: sem permissão ou com erro do sistema, não posta e segue.
 */
internal class OrderAlerts(
    context: Context,
    private val notifier: ((String?, Int, Notification) -> Unit)? = null,
) {
    private val context: Context = context.applicationContext ?: context

    fun raise(notice: OrderNotice): Boolean = try {
        if (!RobotAlerts.canPost(context)) {
            false
        } else {
            ensureChannel()
            // Canal desligado pelo dono: o Android descarta o aviso sem erro, então não é "avisei".
            if (RobotAlerts.isChannelBlocked(context, CHANNEL_ID)) {
                false
            } else {
                val tag = tagFor(notice)
                val notification = build(notice, tag)
                synchronized(porta) {
                    // O mesmo aviso de novo na bandeja só troca o texto: o toque é o que já estava.
                    if (notice.kind == OrderNoticeKind.CANCELLED) toques.acabou(NOVO + notice.orderId) else if (!naBandeja(notice.orderId)) toques.comecou(tag)
                    val send = notifier
                    if (send != null) {
                        send(tag, NOTIFICATION_ID, notification)
                    } else {
                        val manager = context.getSystemService(NotificationManager::class.java)
                            ?: throw IllegalStateException("NotificationManager unavailable")
                        manager.notify(tag, NOTIFICATION_ID, notification)
                    }
                }
                true
            }
        }
    } catch (error: Exception) {
        Log.w(TAG, "aviso de pedido não saiu: ${error.javaClass.simpleName}")
        false
    }

    /** O aviso deste pedido novo está na bandeja, tocando ou calado. */
    fun naBandeja(orderId: String): Boolean = estaNaBandeja(NOVO + orderId)

    fun lembreteNaBandeja(): Boolean = estaNaBandeja(PedidoEsperando.TAG_AVISO)

    private fun estaNaBandeja(etiqueta: String): Boolean = try {
        context.getSystemService(NotificationManager::class.java)?.activeNotifications.orEmpty().any { it.id == NOTIFICATION_ID && it.tag == etiqueta }
    } catch (_: RuntimeException) {
        false
    }

    /** Pedidos que ninguém aceitou: toca de novo, do mesmo jeito que o pedido novo. */
    fun lembrar(quantos: Int, minutos: Long): Boolean = chamarDeNovo(PedidoEsperando.TAG_AVISO) { montarLembrete(quantos, minutos) }

    /** Pedidos que alguém viu e não respondeu: toca uma vez só, sem insistir. */
    fun lembrarSemResposta(quantos: Int): Boolean = chamarDeNovo(PedidoEsperando.TAG_CURTO) { montarSemResposta(quantos) }

    private fun chamarDeNovo(etiqueta: String, montar: () -> Notification): Boolean = try {
        val manager = context.getSystemService(NotificationManager::class.java)
        ensureChannel()
        if (manager == null || !RobotAlerts.canPost(context) || RobotAlerts.isChannelBlocked(context, CHANNEL_ID)) {
            false
        } else {
            val aviso = montar()
            synchronized(porta) {
                if (ehToque(etiqueta, NOTIFICATION_ID)) toques.comecou(etiqueta)
                manager.cancel(etiqueta, NOTIFICATION_ID)
                manager.notify(etiqueta, NOTIFICATION_ID, aviso)
            }
            true
        }
    } catch (error: Exception) {
        Log.w(TAG, "lembrete de pedido não saiu: ${error.javaClass.simpleName}")
        false
    }

    /**
     * Outro aplicativo cortou o toque de [etiqueta]: toca de novo. Postar por cima não faz som (medido em 24/12): é preciso tirar e pôr, com o
     * aviso montado de novo, porque a cópia do que está na bandeja sai muda no Android 16.
     *
     * Tudo dentro da trava de [calar]: quem encostou depois de [geracao] ser lida ganha, e quem encostar no meio espera e cala o que acabou
     * de tocar. Também não toca se arrastaram o aviso, se alguém já viu ou se o celular ficou mudo. Nunca lança.
     */
    fun religar(etiqueta: String, geracao: Long, montar: OrderAlerts.() -> Notification): Boolean = try {
        synchronized(porta) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val vale = manager != null && geracao == toques.geracao && toques.tem(etiqueta) &&
                manager.activeNotifications.any { it.id == NOTIFICATION_ID && it.tag == etiqueta && it.notification.flags and Notification.FLAG_INSISTENT != 0 } &&
                pedidoNovoDe(etiqueta)?.let { PedidoVisto.foiVisto(context, it) } != true && !celularMudo(context, CHANNEL_ID)
            if (vale) {
                val aviso = montar()
                toques.religou(etiqueta)
                manager!!.cancel(etiqueta, NOTIFICATION_ID)
                manager.notify(etiqueta, NOTIFICATION_ID, aviso)
            }
            vale
        }
    } catch (error: Exception) {
        Log.w(TAG, "não consegui religar o aviso de pedido: ${error.javaClass.simpleName}")
        false
    }

    fun montarLembrete(quantos: Int, minutos: Long): Notification = montarParaPedidos(
        PedidoEsperando.TAG_AVISO,
        if (quantos == 1) "1 pedido esperando a casa" else "$quantos pedidos esperando a casa",
        "O primeiro chegou há $minutos min. Aceite ou recuse.",
    ).apply { flags = flags or Notification.FLAG_INSISTENT }

    private fun montarSemResposta(quantos: Int): Notification = montarParaPedidos(
        PedidoEsperando.TAG_CURTO,
        if (quantos == 1) "1 pedido sem resposta" else "$quantos pedidos sem resposta",
        "O cliente ainda espera. Toque em Aceitar ou Recusar no pedido.",
    )

    private fun montarParaPedidos(etiqueta: String, titulo: String, texto: String): Notification {
        val abrir = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID * 31 + etiqueta.hashCode(),
            MainActivity.openTabIntent(context, MainTab.PEDIDOS, Uri.Builder().scheme("rangoemdia").authority("pedido").appendPath(etiqueta).build()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return avisoDoRango(context, CHANNEL_ID, NotificationCompat.CATEGORY_EVENT, esperaACasa = true)
            .setSmallIcon(R.drawable.ic_stat_robo)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setContentIntent(abrir)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
    }

    fun montarNovo(notice: OrderNotice): Notification = build(notice, tagFor(notice))

    private fun build(notice: OrderNotice, tag: String): Notification {
        val title = title(notice.kind, notice.clientName, notice.totalCents)
        val text = text(notice)
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID * 31 + tag.hashCode(),
            MainActivity.openTabIntent(
                context,
                MainTab.PEDIDOS,
                Uri.Builder().scheme("rangoemdia").authority("pedido").appendPath(tag).build(),
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val generic = versaoDaTelaBloqueada(context, CHANNEL_ID, publicTitle(notice.kind))
        return avisoDoRango(context, CHANNEL_ID, NotificationCompat.CATEGORY_EVENT, esperaACasa = notice.kind == OrderNoticeKind.CREATED)
            .setSmallIcon(R.drawable.ic_stat_robo)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(generic)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
            .apply { if (notice.kind == OrderNoticeKind.CREATED) flags = flags or Notification.FLAG_INSISTENT }
    }

    /** Alguém está com o celular na mão: para o toque e deixa o aviso na bandeja. Devolve se havia algum tocando; na dúvida, sim. Nunca lança. */
    fun calar(): Boolean {
        var tocava = false
        try {
            synchronized(porta) {
                toques.calou()
                val manager = context.getSystemService(NotificationManager::class.java) ?: return true
                for (active in manager.activeNotifications) {
                    val notification = active.notification
                    if (active.id != NOTIFICATION_ID || notification.flags and Notification.FLAG_INSISTENT == 0) continue
                    tocava = true
                    // Só tirar o aviso corta o som que já está tocando: trocar por um mudo no lugar deixa tocar. Ele volta em seguida, sem som.
                    manager.cancel(active.tag, active.id)
                    val mudo = copiaCalada(context, notification)
                    mudo.flags = mudo.flags and Notification.FLAG_INSISTENT.inv()
                    manager.notify(active.tag, active.id, mudo)
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "não consegui calar o aviso de pedido: ${error.javaClass.simpleName}")
            return true
        }
        return tocava
    }

    /** A fila de Pedidos abriu e diz a mesma coisa que o lembrete e que o toque curto. Quem encostou em outra tela só cala o toque. Nunca lança. */
    fun tirarLembrete() {
        try {
            synchronized(porta) {
                toques.acabou(PedidoEsperando.TAG_AVISO)
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                for (etiqueta in listOf(PedidoEsperando.TAG_AVISO, PedidoEsperando.TAG_CURTO)) manager.cancel(etiqueta, NOTIFICATION_ID)
            }
        } catch (error: Exception) {
            Log.w(TAG, "não consegui tirar o lembrete de pedido: ${error.javaClass.simpleName}")
        }
    }

    /**
     * Pedido aceito, recusado ou cancelado já não é "Pedido novo": o aviso sai da bandeja para não esconder o próximo. Devolve se o som que
     * estava saindo era de um deles, e parou junto: quem chama é [OwnerNoticeDelivery.tirarAtendidos]. Nunca lança.
     */
    fun tirarAtendidos(orderIds: Set<String>): Boolean {
        var parou = false
        try {
            synchronized(porta) {
                val soando = toques.soando
                orderIds.forEach { toques.acabou(NOVO + it) }
                val manager = context.getSystemService(NotificationManager::class.java) ?: return false
                for (active in manager.activeNotifications) {
                    val tag = active.tag ?: continue
                    if (active.id != NOTIFICATION_ID || pedidoNovoDe(tag) !in orderIds) continue
                    manager.cancel(tag, active.id)
                    if (tag == soando) parou = true
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "não consegui tirar o aviso de pedido: ${error.javaClass.simpleName}")
        }
        return parou
    }

    internal fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                description = "Avisa quando o robô grava um pedido novo ou quando um pedido é cancelado."
                enableVibration(true)
            },
        )
    }

    companion object {
        private const val TAG = "OrderAlerts"
        private const val NOVO = "novo:"
        /** Pôr, tirar, calar e religar um aviso de pedido, um de cada vez. Quem segura não lê o banco: a tela espera aqui a cada toque. */
        private val porta = Any()
        val toques = ToquesDePedido { ReligarPedido.hora() }

        /** Apagou os dados: nenhum toque de antes pode voltar. */
        fun esquecerToques() = synchronized(porta) { toques.calou() }

        const val CHANNEL_ID = "pedidos_adega"
        const val CHANNEL_NAME = "Pedidos da casa"
        const val NOTIFICATION_ID = 7106

        /** Pedido novo ou lembrete: os que tocam sem parar. O de cancelamento toca uma vez só e corta os outros como qualquer aviso. */
        fun ehToque(etiqueta: String?, id: Int): Boolean = id == NOTIFICATION_ID && (etiqueta == PedidoEsperando.TAG_AVISO || pedidoNovoDe(etiqueta) != null)

        /** O pedido de que fala o aviso com esta etiqueta, se for o de pedido novo. */
        fun pedidoNovoDe(etiqueta: String?): String? = etiqueta?.takeIf { it.startsWith(NOVO) }?.removePrefix(NOVO)?.takeIf { it.isNotEmpty() }

        fun tagFor(notice: OrderNotice): String = when (notice.kind) {
            OrderNoticeKind.CREATED -> "$NOVO${notice.orderId}"
            OrderNoticeKind.CANCELLED -> "cancelado:${notice.orderId}"
        }

        /** Dinheiro sempre do mesmo jeito que o resto do app ([AdegaMoney]): centavos inteiros, "R$ 1.284,90". */
        fun title(kind: OrderNoticeKind, clientName: String, totalCents: Long): String {
            val safeName = sanitizeClientDisplayNameOrNull(clientName) ?: "Cliente"
            val total = AdegaMoney.format(totalCents.coerceAtLeast(0L))
            return when (kind) {
                OrderNoticeKind.CREATED -> "Pedido novo de $safeName — $total"
                OrderNoticeKind.CANCELLED -> "Pedido cancelado: $safeName — $total"
            }
        }

        fun publicTitle(kind: OrderNoticeKind): String = when (kind) {
            OrderNoticeKind.CREATED -> "Pedido novo no WhatsApp"
            OrderNoticeKind.CANCELLED -> "Pedido cancelado"
        }

        fun soldOutLine(itemLabel: String): String = "$itemLabel acabou — o robô parou de vender"

        fun text(notice: OrderNotice): String = when (notice.kind) {
            OrderNoticeKind.CREATED -> {
                val base = "Pedido #${notice.orderNumber}" +
                    notice.neighborhoodName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                if (notice.soldOutItems.isEmpty()) {
                    base
                } else {
                    buildString {
                        append(base)
                        for (item in notice.soldOutItems) {
                            append('\n')
                            append(soldOutLine(item))
                        }
                    }
                }
            }
            OrderNoticeKind.CANCELLED -> "Pedido #${notice.orderNumber} foi cancelado."
        }
    }
}

/**
 * Limite de 1 TOQUE do aviso "cliente quer falar com a casa" por conversa a cada 30 minutos (dentro da janela o aviso sai
 * silencioso, mas aparece).
 *
 * Fica em SharedPreferences (não em memória): sobrevive a reinício do serviço, e o app limpo/restaurado zera junto com os
 * dados (ver [OwnerNoticeDelivery.cancelAll]). A chave é o identificador da conversa, que já é um hash e não tem telefone.
 * Guarda a hora do toque e, nos assuntos graves, o número do assunto ([AssuntoGrave.numero]). Entradas com mais de 30 min são varridas a cada
 * gravação e ao abrir o aplicativo ([varrer]).
 */
internal class StoreRequestThrottle(context: Context) {
    private val preferences = (context.applicationContext ?: context).getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun allows(conversationId: String, at: Long, windowMs: Long = WINDOW_MS): Boolean {
        val last = preferences.getLong(KEY_PREFIX + conversationId, Long.MIN_VALUE)
        // Relógio recuado: o aviso ao dono vale mais que o limite, deixa tocar.
        return last == Long.MIN_VALUE || at < last || at - last >= windowMs
    }

    fun record(conversationId: String, at: Long) {
        semAsVencidas(at).putLong(KEY_PREFIX + conversationId, at).commit()
    }

    /** Sem aviso novo, ninguém tirava as vencidas: "passou mal" ficaria ligado à conversa por meses. */
    fun varrer(at: Long) = semAsVencidas(at).apply()

    private fun semAsVencidas(at: Long): SharedPreferences.Editor {
        val editor = preferences.edit()
        for ((key, value) in preferences.all) {
            if (key.startsWith(KEY_PREFIX) && value is Long && at - value >= WINDOW_MS) editor.remove(key)
        }
        return editor
    }

    /** O dono devolveu a conversa: o próximo pedido dela volta a tocar. */
    fun forget(conversationId: String) {
        val editor = preferences.edit()
        for (chave in chavesDa(conversationId) + noMudoDa(conversationId)) editor.remove(KEY_PREFIX + chave)
        editor.apply()
    }

    /** [mudo]: ninguém ouviria este toque agora. Só então valem as marcas de [tocou] feitas com o celular mudo. */
    fun podeTocar(conversationId: String, assunto: AssuntoGrave, at: Long, mudo: Boolean): Boolean {
        val deSaude = assunto == AssuntoGrave.ALERGIA || assunto == AssuntoGrave.PASSOU_MAL
        // O relato pode ser elogio: ele espera a queixa que já tocou, e nunca a cala.
        val livre = allows(assunto(conversationId, assunto), at) && (assunto != AssuntoGrave.RECADO || allows(assunto(conversationId, AssuntoGrave.QUEIXA), at))
        return livre && (deSaude || chavesDa(conversationId).all { allows(it, at, ENTRE_TOQUES_MS) }) &&
            (!mudo || (if (deSaude) listOf(noMudo(conversationId, assunto)) else noMudoDa(conversationId)).all { allows(it, at, ENTRE_TOQUES_MS) })
    }

    fun tocou(conversationId: String, assunto: AssuntoGrave, at: Long, mudo: Boolean) = record(if (mudo) noMudo(conversationId, assunto) else assunto(conversationId, assunto), at)

    fun semAssuntoHaPouco(conversationId: String, at: Long): Boolean = AssuntoGrave.entries.all { allows(assunto(conversationId, it), at, ENTRE_TOQUES_MS) }

    fun clear() {
        preferences.edit().clear().apply()
    }

    companion object {
        /** Quais conversas tocaram há mais de 30 min, e por quê, não precisam ficar no celular. Nunca impede o aplicativo de abrir. */
        fun aoAbrir(context: Context) {
            try {
                StoreRequestThrottle(context).varrer(System.currentTimeMillis())
            } catch (error: Exception) {
                Log.w("StoreRequestThrottle", "não varri os toques vencidos: ${error.javaClass.simpleName}")
            }
        }

        const val WINDOW_MS = 30 * 60_000L
        const val PIX_WINDOW_MS = 2 * 60_000L
        fun olhar(conversationId: String) = "olhar:$conversationId"
        /** Entre dois toques da mesma conversa: três balões seguidos são um toque. */
        const val ENTRE_TOQUES_MS = 2 * 60_000L
        fun pix(conversationId: String) = "pix:$conversationId"
        fun assunto(conversationId: String, assunto: AssuntoGrave) = "assunto:${assunto.numero}:$conversationId"
        /** O bipe que saiu com o celular mudo: não gasta os 30 minutos do assunto, e só segura o bipe seguinte. */
        private fun noMudo(conversationId: String, assunto: AssuntoGrave) = "mudo:${assunto.numero}:$conversationId"
        private fun noMudoDa(conversationId: String) = AssuntoGrave.entries.map { noMudo(conversationId, it) }
        private fun chavesDa(conversationId: String) = listOf(conversationId, olhar(conversationId), pix(conversationId)) + AssuntoGrave.entries.map { assunto(conversationId, it) }
        private const val FILE = "store_request_throttle"
        private const val KEY_PREFIX = "last_"
    }
}

package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.util.Log
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * No Android um som corta o outro, e a mensagem do WhatsApp cala o pedido que tocava sem parar (medido em 24/12). O toque volta
 * [ESPERA_MS] depois do som que cortou, durante os 2 primeiros minutos dele. Várias mensagens seguidas contam como um corte só, mas ele
 * não espera mais de [MAXIMO_MS]. Quem encostou, viu ou respondeu vence sempre ([OrderAlerts.religar]).
 *
 * Puxar a cortina também cala, e o app não fica sabendo: sem outro som depois, o pedido segue calado até o lembrete.
 *
 * O ouvinte recebe os avisos de todos os aplicativos do celular. Aqui só se lê de quem é, a etiqueta e a classificação que o Android deu,
 * nunca o que está escrito, e nada disso é guardado.
 */
internal object ReligarPedido {
    private const val TAG = "ReligarPedido"
    const val ESPERA_MS = 3_000L
    const val MAXIMO_MS = 10_000L

    /** Um corte à espera de religar: o primeiro e o último som que o fizeram. Só a linha da [agenda] mexe nele. */
    private class Corte(val primeiro: Long, val ultimo: Long, val somMs: Long, val etiquetas: List<String>, val geracao: Long)

    private var corte: Corte? = null
    private var trava: PowerManager.WakeLock? = null

    private val linha = Executors.newSingleThreadScheduledExecutor { tarefa -> Thread(tarefa, "religar-pedido").apply { isDaemon = true } }

    /** Costura de teste: roda depois de tantos milissegundos, um de cada vez. */
    @Volatile internal var agenda: (Long, () -> Unit) -> Unit = { espera, tarefa -> linha.schedule(tarefa, espera, TimeUnit.MILLISECONDS) }

    /** Costura de teste: a hora do celular. */
    @Volatile internal var hora: () -> Long = System::currentTimeMillis

    /** Chegou um aviso de qualquer aplicativo. Roda na linha do ouvinte: só lê a classificação e deixa o resto para depois. Nunca lança. */
    fun outroAviso(context: Context, aviso: StatusBarNotification, classificacao: RankingMap?, banco: () -> AppDatabase) {
        try {
            if (!OrderAlerts.toques.tocando) return
            if (aviso.packageName == context.packageName && OrderAlerts.ehToque(aviso.tag, aviso.id)) return
            val dele = Ranking()
            if (classificacao?.getRanking(aviso.key, dele) != true) return
            val somMs = quandoFezSom(
                sdk = Build.VERSION.SDK_INT,
                ultimoSomMs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) dele.lastAudiblyAlertedMillis else 0L,
                importancia = dele.importance,
                passaNoNaoPerturbe = dele.matchesInterruptionFilter(),
                caladoPeloGrupo = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && caladoPeloGrupo(aviso.notification),
                agora = hora(),
            ) ?: return
            agenda(0L) { cortou(context, somMs, banco) }
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir se o pedido parou de tocar: ${error.javaClass.simpleName}")
        }
    }

    /**
     * A hora em que o aviso de outro aplicativo fez som, ou `null` se saiu calado. Do Android 10 em diante é o próprio Android que diz; antes
     * disso, o que ele deixaria tocar conta como som.
     */
    internal fun quandoFezSom(sdk: Int, ultimoSomMs: Long, importancia: Int, passaNoNaoPerturbe: Boolean, caladoPeloGrupo: Boolean, agora: Long): Long? =
        if (sdk >= Build.VERSION_CODES.Q) ultimoSomMs.takeIf { it > 0L }
        else agora.takeIf { importancia >= NotificationManager.IMPORTANCE_DEFAULT && passaNoNaoPerturbe && !caladoPeloGrupo }

    private fun caladoPeloGrupo(aviso: Notification): Boolean {
        if (aviso.group == null) return false
        val resumo = aviso.flags and Notification.FLAG_GROUP_SUMMARY != 0
        return aviso.groupAlertBehavior == if (resumo) Notification.GROUP_ALERT_CHILDREN else Notification.GROUP_ALERT_SUMMARY
    }

    private fun cortou(context: Context, somMs: Long, banco: () -> AppDatabase) {
        val toques = OrderAlerts.toques
        val agora = SystemClock.elapsedRealtime()
        // O aviso pode ter esperado a vez: o que vale é a hora do som.
        val em = agora - (hora() - somMs).coerceAtLeast(0L)
        val geracao = toques.geracao
        val etiquetas = toques.cortadosPor(somMs, em).ifEmpty { return }
        val antes = corte?.takeIf { it.geracao == geracao }
        val novo = Corte(minOf(antes?.primeiro ?: em, em), maxOf(antes?.ultimo ?: em, em), maxOf(antes?.somMs ?: somMs, somMs), etiquetas, geracao)
        corte = novo
        acordado(context)
        val quando = minOf(novo.ultimo + ESPERA_MS, novo.primeiro + MAXIMO_MS)
        agenda((quando - agora).coerceAtLeast(0L)) { religar(context, novo, banco) }
    }

    private fun religar(context: Context, vez: Corte, banco: () -> AppDatabase) {
        // Outro som entrou no mesmo corte e remarcou.
        if (corte !== vez) return
        corte = null
        try {
            // Um pedido tocou depois do corte: já há quem chame a casa.
            if (OrderAlerts.toques.geracao != vez.geracao || OrderAlerts.toques.tocouDepoisDe(vez.somMs)) return
            runBlocking {
                withTimeout(5_000L) {
                    // Um som só: o do toque mais novo que ainda vale.
                    vez.etiquetas.any { etiqueta ->
                        val pedido = OrderAlerts.pedidoNovoDe(etiqueta)
                        if (pedido != null) OwnerNoticeDelivery.religar(context, banco(), pedido, vez.geracao) else PedidoEsperando.religar(context, banco(), vez.geracao)
                    }
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "não consegui religar o toque do pedido: ${error.javaClass.simpleName}")
        } finally {
            dormir()
        }
    }

    /** Com a tela apagada o celular dormiria no meio da espera, e o toque só voltaria quando alguém mexesse nele. */
    private fun acordado(context: Context) {
        try {
            val atual = trava ?: context.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RangoEmDia:religar")?.apply { setReferenceCounted(false) }?.also { trava = it }
            atual?.acquire(MAXIMO_MS + 5_000L)
        } catch (_: RuntimeException) {
        }
    }

    private fun dormir() {
        try {
            trava?.takeIf { it.isHeld }?.release()
        } catch (_: RuntimeException) {
        }
    }
}

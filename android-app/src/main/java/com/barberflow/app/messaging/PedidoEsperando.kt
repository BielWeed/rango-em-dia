package com.barberflow.app.messaging

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors

/**
 * O pedido novo toca até alguém encostar no celular. Se quem encostou não aceitou nem recusou, toca de novo [ESPERAS_MS] depois da
 * chegada, e só: casa que não usa o botão "Aceitar" não fica com o celular tocando a noite inteira. Um alarme por vez, para todos os
 * pedidos; o alarme é inexato, e o Android pode atrasar alguns minutos com o celular parado.
 */
internal object PedidoEsperando {
    private const val TAG = "PedidoEsperando"
    const val TAG_AVISO = "esperando"
    const val ACTION = "com.robopedidos.app.action.PEDIDO_ESPERANDO"
    private const val REQUEST_CODE = 7121
    val ESPERAS_MS = listOf(5 * 60_000L, 15 * 60_000L)
    /** O alarme pode chegar um instante antes da conta exata. */
    private const val FOLGA_MS = 30_000L
    private const val JANELA_MS = 12 * 3_600_000L
    private const val RECENTE_MS = 3_600_000L
    private const val ULTIMO = "ultimo_toque"

    /** Marca o próximo toque. Sem pedido esperando, tira o alarme. Nunca lança. */
    suspend fun agendar(context: Context, db: AppDatabase, agora: Long = System.currentTimeMillis()) {
        try {
            val app = context.applicationContext ?: context
            val alarmes = app.getSystemService(AlarmManager::class.java) ?: return
            val intencao = PendingIntent.getBroadcast(
                app, REQUEST_CODE, Intent(app, PedidoEsperandoReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val proximo = proximoToque(db.orders().waitingOrdersSince(agora - JANELA_MS).map { it.createdAt }, agora)
            if (proximo == null) alarmes.cancel(intencao)
            else alarmes.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + (proximo - agora), intencao)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui marcar o lembrete: ${error.javaClass.simpleName}")
        }
    }

    internal fun proximoToque(chegadas: List<Long>, agora: Long): Long? =
        chegadas.flatMap { c -> ESPERAS_MS.map { c + it } }.filter { it > agora + FOLGA_MS }.minOrNull()

    /**
     * O celular ligou ou o aplicativo foi atualizado: o Android apagou o alarme e o aviso. Pedido da última hora ainda sem resposta toca
     * já, porque pode ter chegado no minuto em que o celular desligou. Nunca lança.
     */
    suspend fun aoLigar(context: Context, db: AppDatabase, agora: Long = System.currentTimeMillis()) {
        try {
            // O recente decide se toca; o aviso conta todos os que esperam, com a espera do mais antigo.
            val parados = db.orders().waitingOrdersSince(agora - JANELA_MS)
            if (parados.any { it.createdAt >= agora - RECENTE_MS }) tocar(context, parados, agora)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os pedidos ao ligar: ${error.javaClass.simpleName}")
        }
        agendar(context, db, agora)
    }

    /**
     * O robô voltou a ler o WhatsApp. O alarme que já venceu e o Android ainda não entregou (ou que nunca chegou a existir, porque o app
     * morreu entre gravar o pedido e avisar) toca agora: remarcar por cima dele o apagaria. A marca do último toque impede que um robô
     * que cai e volta toque toda vez.
     */
    suspend fun aoVoltar(context: Context, db: AppDatabase, agora: Long = System.currentTimeMillis()) {
        try {
            val parados = db.orders().waitingOrdersSince(agora - JANELA_MS)
            val ultimo = marca(context).getLong(ULTIMO, 0L).takeIf { it <= agora } ?: 0L
            if (parados.filter { it.createdAt >= agora - RECENTE_MS }.any { p -> ESPERAS_MS.any { p.createdAt + it > ultimo && p.createdAt + it <= agora } }) tocar(context, parados, agora)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os pedidos na volta: ${error.javaClass.simpleName}")
        }
        agendar(context, db, agora)
    }

    private fun marca(context: Context) = (context.applicationContext ?: context).getSharedPreferences("pedido_esperando", Context.MODE_PRIVATE)

    private fun tocar(context: Context, parados: List<OrderEntity>, agora: Long) {
        if (!OrderAlerts(context).lembrar(parados.size, (agora - parados.first().createdAt) / 60_000L)) return
        marca(context).edit().putLong(ULTIMO, agora).apply()
        PedidoVisto.tocou(context, parados.map { it.id }, mudo = celularMudo(context, OrderAlerts.CHANNEL_ID), agora = agora)
    }

    /** O alarme tocou: avisa se ainda há pedido parado e marca o próximo. */
    suspend fun conferir(context: Context, db: AppDatabase, agora: Long = System.currentTimeMillis()) {
        val esperando = db.orders().waitingOrdersSince(agora - JANELA_MS)
        PedidoVisto.podar(context, esperando.mapTo(HashSet()) { it.id }, agora)
        val parados = esperando.filter { agora - it.createdAt >= ESPERAS_MS.first() - FOLGA_MS }
        if (parados.isNotEmpty()) tocar(context, parados, agora)
        agendar(context, db, agora)
    }
}

/** Só o alarme do próprio app chega aqui (não exportado). */
class PedidoEsperandoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PedidoEsperando.ACTION) return
        val app = context.applicationContext ?: context
        val pendente = goAsync()
        trabalho.execute {
            try {
                runBlocking { withTimeout(8_000L) { PedidoEsperando.conferir(app, AppDatabase.open(app)) } }
            } catch (error: Exception) {
                Log.w("PedidoEsperando", "lembrete não conferido: ${error.javaClass.simpleName}")
            } finally {
                pendente?.finish()
            }
        }
    }

    private companion object {
        val trabalho = Executors.newSingleThreadExecutor { tarefa -> Thread(tarefa, "pedido-esperando").apply { isDaemon = true } }
    }
}

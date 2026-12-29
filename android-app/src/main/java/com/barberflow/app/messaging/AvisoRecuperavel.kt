package com.barberflow.app.messaging

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * O pedido gravado cujo aviso não saiu, porque o Android matou o app entre uma coisa e outra. O código do pedido é anotado ANTES de a
 * gravação valer e riscado depois que o aviso sai: o que sobrou anotado é conferido por um alarme de [ESPERA_MS] e toda vez que o app
 * começa ou o robô volta a ler. Gravação desfeita deixa um código sem pedido, e nada toca. Na dúvida se o aviso saiu, toca.
 */
internal object AvisoRecuperavel {
    private const val TAG = "AvisoRecuperavel"
    const val ACTION = "com.robopedidos.app.action.AVISO_DE_PEDIDO"
    private const val REQUEST_CODE = 7125
    /** O Android soma até 75% ao que se pede: 35 segundos dão até 61. Com 60, tocou aos 105 no Android 14, 15 e 16 (medido em 25/12). */
    private const val ESPERA_MS = 35_000L
    /** Mais velho que isto não toca como pedido novo: fica devendo o toque. */
    private const val RECENTE_MS = 3_600_000L

    /** Costura de teste: o banco que o app abre quando começa. */
    @Volatile internal var banco: (Context) -> AppDatabase = AppDatabase::open

    /** Chamado dentro da gravação do pedido: anota e marca o alarme. Nunca lança, para não desfazer o pedido. */
    @Synchronized
    fun vaiGravar(context: Context, orderId: String, agora: Long) {
        try {
            PedidoVisto.vaiAvisar(context, orderId, agora)
            marcarAlarme(context)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui guardar o aviso de pedido: ${error.javaClass.simpleName}")
        }
    }

    /** O mesmo alarme serve ao pedido e ao aviso de conversa ([AvisoDeConversaPendente]): a conferência olha os dois. */
    @Synchronized
    fun marcarAlarme(context: Context) {
        val app = context.applicationContext ?: context
        app.getSystemService(AlarmManager::class.java)
            ?.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + ESPERA_MS, intencao(app))
    }

    @Synchronized
    fun soltarAlarmeSeNadaFalta(context: Context) {
        if (PedidoVisto.porAvisar(context).isNotEmpty() || AvisoDeConversaPendente.haPendente(context)) return
        val app = context.applicationContext ?: context
        app.getSystemService(AlarmManager::class.java)?.cancel(intencao(app))
    }

    /** O aviso saiu, ou já não faz falta. Sem mais nenhum anotado, o alarme sai: em repouso o Android dá poucos por hora. Nunca lança. */
    @Synchronized
    fun resolvido(context: Context, orderId: String) {
        try {
            PedidoVisto.avisado(context, orderId)
            soltarAlarmeSeNadaFalta(context)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui riscar o aviso de pedido: ${error.javaClass.simpleName}")
        }
    }

    private fun intencao(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, REQUEST_CODE, Intent(app, PedidoEsperandoReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Avisa, como pedido novo, o que ficou anotado, ainda é Novo, ninguém viu e tem até 1 hora. Devolve se algum tocou. Quem chama é
     * [PedidoEsperando], que segura uma conferência por vez e afasta o lembrete.
     */
    suspend fun conferir(context: Context, db: AppDatabase, agora: Long): Boolean {
        var tocou = false
        for ((id, anotadoEm) in PedidoVisto.porAvisar(context)) {
            val pedido = db.orders().order(id)
            when {
                // Pode estar sendo gravado neste instante: só esquece o que já não tem como virar pedido.
                pedido == null -> if (agora - anotadoEm !in -RECENTE_MS..RECENTE_MS) resolvido(context, id)
                pedido.status != "NEW" || PedidoVisto.foiVisto(context, id) || OrderAlerts(context).naBandeja(id) -> resolvido(context, id)
                agora - pedido.createdAt > RECENTE_MS -> {
                    PedidoVisto.tocou(context, listOf(id), mudo = true, agora = agora)
                    resolvido(context, id)
                }
                else -> {
                    OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated(id))
                    // Com os avisos do celular desligados nada saiu: continua anotado para a próxima conferência.
                    if (id !in PedidoVisto.porAvisar(context)) tocou = true
                }
            }
        }
        return tocou
    }

    /** O app começou, por qualquer motivo. Sem aviso anotado e sem lembrete por dar, nem abre o banco. Nunca lança nem segura quem chamou. */
    fun aoAbrirProcesso(context: Context) {
        val app = context.applicationContext ?: context
        Thread({
            try {
                if (PedidoVisto.porAvisar(app).isNotEmpty() || AvisoDeConversaPendente.haPendente(app) || PedidoEsperando.temLembrete(app)) runBlocking { withTimeout(8_000L) { PedidoEsperando.recuperarAvisos(app, banco(app)) } }
            } catch (error: Exception) {
                Log.w(TAG, "avisos de pedido não conferidos ao abrir: ${error.javaClass.simpleName}")
            }
        }, "aviso-recuperavel").apply { isDaemon = true }.start()
    }
}

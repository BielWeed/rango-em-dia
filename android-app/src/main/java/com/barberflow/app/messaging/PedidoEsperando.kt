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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors

/**
 * O pedido novo toca até alguém encostar no celular. Enquanto ninguém o viu ([PedidoVisto]), a casa é chamada de novo nas horas que
 * [ContaDosToques] diz, e só: o celular não fica tocando a noite inteira. Um alarme por vez, para todos os pedidos; o alarme é inexato, e o
 * Android pode atrasar alguns minutos com o celular parado.
 */
internal object PedidoEsperando {
    private const val TAG = "PedidoEsperando"
    const val TAG_AVISO = "esperando"
    const val ACTION = "com.robopedidos.app.action.PEDIDO_ESPERANDO"
    private const val REQUEST_CODE = 7121
    private const val JANELA_MS = 12 * 3_600_000L
    /** Hora do último lembrete que saiu. */
    private const val ULTIMO = "ultimo_toque"
    /** Hora do último aviso de pedido novo que só saiu na recuperação ([AvisoRecuperavel]). */
    private const val ATRASADO = "aviso_atrasado"
    /** Hora do alarme marcado, no relógio que não volta (o do próprio alarme); ou [GASTO]. Sem ela, não há lembrete a dar. */
    private const val MARCADO = "marcado"
    /** O alarme já foi, e a conta do seguinte ainda não foi feita. */
    private const val GASTO = -1L
    private const val LOGO_MS = 60_000L
    private const val ATRASO_MAXIMO_MS = 10 * 60_000L
    /**
     * O alarme e o robô que volta conferem ao mesmo tempo: um de cada vez, senão os dois tocam. A hora só é lida quando chega a vez.
     */
    private val umPorVez = Mutex()
    /** Ler os pedidos e marcar é uma coisa só: o pedido que chega enquanto o alarme toca não pode ficar de fora da conta. */
    private val marcando = Mutex()

    /**
     * Marca o próximo lembrete, ou tira o alarme se não há nenhum. Pedido novo pode adiantar o alarme que já está marcado, nunca atrasar: o
     * Android o entrega com minutos de atraso, e remarcar por cima apagava o lembrete vencido de um pedido mais antigo. O vencido que ficou sem
     * alarme sai em [LOGO_MS]; o que não pôde sair ([falhou]: os avisos do celular estão desligados) tenta de novo em 10 minutos. Nunca lança.
     */
    suspend fun agendar(context: Context, db: AppDatabase, agora: Long = System.currentTimeMillis(), falhou: Boolean = false): Unit = marcando.withLock {
        try {
            val app = context.applicationContext ?: context
            val alarmes = app.getSystemService(AlarmManager::class.java) ?: return@withLock
            val pendente = faltaParaOPendente(app)
            val proximo = proximo(app, esperando(db, agora), agora)
            if (proximo == null) {
                requireNotNull(intencao(app, PendingIntent.FLAG_UPDATE_CURRENT)).let { alarmes.cancel(it); it.cancel() }
                marca(app).edit().remove(MARCADO).apply()
                return@withLock
            }
            val falta = (proximo - agora).takeIf { it > 0 } ?: if (falhou) ContaDosToques.ENTRE_MS else LOGO_MS
            if (pendente != null && pendente <= falta) return@withLock
            val quando = SystemClock.elapsedRealtime() + falta
            alarmes.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, requireNotNull(intencao(app, PendingIntent.FLAG_UPDATE_CURRENT)))
            marca(app).edit().putLong(MARCADO, quando).apply()
        } catch (error: Exception) {
            Log.w(TAG, "não consegui marcar o lembrete: ${error.javaClass.simpleName}")
        }
    }

    private fun intencao(app: Context, marcas: Int): PendingIntent? =
        PendingIntent.getBroadcast(app, REQUEST_CODE, Intent(app, PedidoEsperandoReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_IMMUTABLE or marcas)

    /**
     * Quanto falta para o alarme já marcado; negativo, se venceu e o Android ainda não entregou. `null` se não há alarme: já foi gasto, o
     * celular reiniciou ou fecharam o app à força (a intenção some junto), ou o atraso passou do que o Android faz. Conta no relógio que não
     * volta, o mesmo do alarme: mexer na hora do celular não deixa um alarme velho valendo para sempre.
     */
    private fun faltaParaOPendente(app: Context): Long? {
        val quando = marca(app).getLong(MARCADO, GASTO)
        if (quando == GASTO || intencao(app, PendingIntent.FLAG_NO_CREATE) == null) return null
        return (quando - SystemClock.elapsedRealtime()).takeIf { it >= -ATRASO_MAXIMO_MS }
    }

    private suspend fun esperando(db: AppDatabase, agora: Long): List<OrderEntity> = db.orders().waitingOrdersSince(agora - JANELA_MS)

    private fun proximo(context: Context, esperando: List<OrderEntity>, agora: Long): Long? = ContaDosToques.lembrete(
        esperando.map { PedidoParado(it.createdAt, visto = PedidoVisto.foiVisto(context, it.id)) }, saiuEm(context, ULTIMO, agora), saiuEm(context, ATRASADO, agora), agora,
    )

    /**
     * Relógio que voltou para trás não prende o lembrete: vale como nunca ter saído. Até 1 minuto à frente é o pedido gravado um instante
     * antes de o lembrete sair, que faz a conta pela hora em que chegou.
     */
    private fun saiuEm(context: Context, chave: String, agora: Long): Long? = marca(context).getLong(chave, 0L).takeIf { it > 0L && it <= agora + 60_000L }

    /** Primeiro o pedido que nunca avisou, com o aviso dele. Sem conseguir conferir, o lembrete segue. */
    private suspend fun recuperar(context: Context, db: AppDatabase, agora: Long) {
        try {
            if (AvisoRecuperavel.conferir(context, db, agora)) marca(context).edit().putLong(ATRASADO, agora).putLong(MARCADO, GASTO).commit()
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os avisos que faltam: ${error.javaClass.simpleName}")
        }
    }

    /**
     * O alarme curto venceu, ou o app acabou de começar: dá o aviso que não saiu e refaz a conta, porque quem fechou o app à força apagou o
     * alarme. O lembrete vencido não toca aqui: quem está abrindo o app já está com o celular na mão, e ele sai no minuto seguinte.
     */
    suspend fun recuperarAvisos(context: Context, db: AppDatabase, hora: () -> Long = System::currentTimeMillis) = umPorVez.withLock {
        val agora = hora()
        recuperar(context, db, agora)
        agendar(context, db, agora)
    }

    /** Ficou lembrete marcado, ou por marcar, da última vez que o app esteve aberto. */
    fun temLembrete(context: Context): Boolean = marca(context).contains(MARCADO)

    /**
     * O celular ligou ou o aplicativo foi atualizado: o Android apagou o alarme e o aviso. Pedido da última hora que ninguém viu toca já,
     * porque pode ter chegado no minuto em que o celular desligou; menos se o aviso atrasado acabou de sair, ou se o último lembrete ainda está
     * na bandeja. Nunca lança.
     */
    suspend fun aoLigar(context: Context, db: AppDatabase, hora: () -> Long = System::currentTimeMillis) = umPorVez.withLock {
        val agora = hora()
        alarmeTocou(context)
        recuperar(context, db, agora)
        var falhou = false
        try {
            val esperando = esperando(db, agora)
            val avisou = saiuEm(context, ATRASADO, agora)?.let { agora - it < 60_000L } == true
            val lembrou = saiuEm(context, ULTIMO, agora)?.let { agora - it < ContaDosToques.ENTRE_MS } == true && OrderAlerts(context).lembreteNaBandeja()
            val recente = naoVistos(context, esperando).any { it.createdAt >= agora - ContaDosToques.RECENTE_MS }
            if (recente && !avisou && !lembrou) falhou = !tocar(context, esperando, agora)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os pedidos ao ligar: ${error.javaClass.simpleName}")
        }
        agendar(context, db, agora, falhou)
    }

    /**
     * O robô voltou a ler o WhatsApp. O alarme que já venceu e o Android ainda não entregou (ou que nunca chegou a existir, porque o app
     * morreu entre gravar o pedido e avisar) toca agora. A hora do último lembrete impede que um robô que cai e volta toque toda vez.
     */
    suspend fun aoVoltar(context: Context, db: AppDatabase, hora: () -> Long = System::currentTimeMillis) = umPorVez.withLock { darOVencido(context, db, hora()) }

    /** O alarme foi gasto. Anotado antes da conferência, que pode morrer no meio: senão o pedido seguinte esperaria por um alarme que não vem. */
    fun alarmeTocou(context: Context) = marca(context).edit().putLong(MARCADO, GASTO).apply()

    /** O alarme tocou: avisa se há lembrete vencido e marca o próximo. */
    suspend fun conferir(context: Context, db: AppDatabase, hora: () -> Long = System::currentTimeMillis) = umPorVez.withLock {
        alarmeTocou(context)
        darOVencido(context, db, hora())
    }

    private suspend fun darOVencido(context: Context, db: AppDatabase, agora: Long) {
        recuperar(context, db, agora)
        var falhou = false
        try {
            val esperando = esperando(db, agora)
            PedidoVisto.podar(context, esperando.mapTo(HashSet()) { it.id }, agora)
            val proximo = proximo(context, esperando, agora)
            if (proximo != null && proximo <= agora + ContaDosToques.FOLGA_MS) falhou = !tocar(context, esperando, agora)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os pedidos parados: ${error.javaClass.simpleName}")
        }
        agendar(context, db, agora, falhou)
    }

    private fun marca(context: Context) = (context.applicationContext ?: context).getSharedPreferences("pedido_esperando", Context.MODE_PRIVATE)

    private fun naoVistos(context: Context, esperando: List<OrderEntity>): List<OrderEntity> = esperando.filterNot { PedidoVisto.foiVisto(context, it.id) }

    /** O lembrete conta todos os que ninguém viu, com a espera do mais antigo. Devolve `false` se os avisos do celular estão desligados. */
    private fun tocar(context: Context, esperando: List<OrderEntity>, agora: Long): Boolean {
        val parados = naoVistos(context, esperando).ifEmpty { return true }
        if (!OrderAlerts(context).lembrar(parados.size, (agora - parados.first().createdAt) / 60_000L)) return false
        marca(context).edit().putLong(ULTIMO, agora).putLong(MARCADO, GASTO).apply()
        PedidoVisto.tocou(context, parados.map { it.id }, mudo = celularMudo(context, OrderAlerts.CHANNEL_ID), agora = agora)
        return true
    }

    /**
     * Outro aplicativo cortou o toque do lembrete ([ReligarPedido]). Só volta se ainda há pedido Novo que ninguém viu; o último deixou de
     * esperar enquanto religava, o aviso sai na hora.
     */
    suspend fun religar(context: Context, db: AppDatabase, geracao: Long, agora: Long = System.currentTimeMillis()): Boolean {
        val parados = naoVistos(context, esperando(db, agora)).ifEmpty { return false }
        val alertas = OrderAlerts(context)
        if (!alertas.religar(TAG_AVISO, geracao) { montarLembrete(parados.size, (agora - parados.first().createdAt) / 60_000L) }) return false
        PedidoVisto.tocou(context, parados.map { it.id }, mudo = false, agora = agora)
        if (naoVistos(context, esperando(db, agora)).isEmpty()) alertas.tirarLembrete()
        return true
    }
}

/** Só o alarme do próprio app chega aqui (não exportado). */
class PedidoEsperandoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val lembrete = intent.action == PedidoEsperando.ACTION
        if (!lembrete && intent.action != AvisoRecuperavel.ACTION) return
        val app = context.applicationContext ?: context
        if (lembrete) PedidoEsperando.alarmeTocou(app)
        val pendente = goAsync()
        trabalho.execute {
            try {
                runBlocking { withTimeout(8_000L) { AppDatabase.open(app).let { if (lembrete) PedidoEsperando.conferir(app, it) else PedidoEsperando.recuperarAvisos(app, it) } } }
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

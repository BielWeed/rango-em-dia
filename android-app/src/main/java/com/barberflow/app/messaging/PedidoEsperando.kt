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
    /** Aviso que saiu atrasado ([AvisoRecuperavel]) também conta: o lembrete espera completar este tempo dele, sem se perder. */
    private const val NAO_ANTES = "nao_antes"
    private const val ENTRE_TOQUES_MS = 10 * 60_000L
    /**
     * O app que abre, o alarme e o robô que volta conferem ao mesmo tempo: um de cada vez, senão o aviso atrasado e o lembrete se emendam. A
     * hora só é lida quando chega a vez.
     */
    private val umPorVez = Mutex()
    /** Hora do alarme marcado, no relógio que não volta (o do próprio alarme). */
    private const val MARCADO = "marcado"
    private const val LOGO_MS = 60_000L
    /** Dois lembretes em menos de 1 segundo saem mudos: o Android cala o segundo, e tirar o aviso já cortou o primeiro. */
    private const val JUNTOS_MS = 60_000L
    private const val ATRASO_MAXIMO_MS = 10 * 60_000L
    /** Ler os pedidos e marcar é uma coisa só: o pedido que chega enquanto o alarme toca não pode ficar de fora da conta. */
    private val marcando = Mutex()

    /**
     * Marca o próximo toque. Pedido novo pode adiantar o alarme que já está marcado, nunca atrasar: o Android entrega o alarme com minutos de
     * atraso, e remarcar por cima apagava o lembrete vencido de um pedido mais antigo. Se esse alarme não existe mais, o lembrete vencido sai
     * em [LOGO_MS]. [semAlarme]: quem chama sabe que não há nenhum (ele acabou de tocar, ou o celular acabou de ligar) e já deu o que venceu;
     * menos com [adiou], quando um lembrete acabara de sair: o de outro pedido, que venceu logo depois, sai em [LOGO_MS]. Sem nada a tocar, tira
     * o alarme. Nunca lança.
     */
    suspend fun agendar(context: Context, db: AppDatabase, agora: Long = System.currentTimeMillis(), semAlarme: Boolean = false, adiou: Boolean = false): Unit = marcando.withLock {
        try {
            val app = context.applicationContext ?: context
            val alarmes = app.getSystemService(AlarmManager::class.java) ?: return@withLock
            val pendente = if (semAlarme) null else faltaParaOPendente(app)
            val chegadas = db.orders().waitingOrdersSince(agora - JANELA_MS).map { it.createdAt }
            val ultimo = ultimoToque(app, agora)
            val naoAntes = naoAntes(app, agora)
            val vencido = (!semAlarme || adiou) && naoAntes == 0L && algumVenceu(chegadas, agora, ultimo)
            val falta = listOfNotNull(proximoToque(chegadas, agora, ultimo, naoAntes)?.let { it - agora }, LOGO_MS.takeIf { vencido && pendente == null }).minOrNull()
            if (pendente != null && (if (falta == null) vencido else pendente <= falta)) return@withLock
            val intencao = requireNotNull(intencao(app, PendingIntent.FLAG_UPDATE_CURRENT))
            if (falta == null) {
                alarmes.cancel(intencao)
                intencao.cancel()
                marca(app).edit().remove(MARCADO).apply()
            } else {
                val quando = SystemClock.elapsedRealtime() + falta
                alarmes.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, intencao)
                marca(app).edit().putLong(MARCADO, quando).apply()
            }
        } catch (error: Exception) {
            Log.w(TAG, "não consegui marcar o lembrete: ${error.javaClass.simpleName}")
        }
    }

    private fun intencao(app: Context, marcas: Int): PendingIntent? =
        PendingIntent.getBroadcast(app, REQUEST_CODE, Intent(app, PedidoEsperandoReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_IMMUTABLE or marcas)

    /**
     * Quanto falta para o alarme já marcado; negativo, se venceu e o Android ainda não entregou. `null` se não há alarme: nunca foi marcado, o
     * celular reiniciou ou fecharam o app à força (a intenção some junto), ou o atraso passou do que o Android faz. Conta no relógio que não
     * volta, o mesmo do alarme: mexer na hora do celular não deixa um alarme velho valendo para sempre.
     */
    private fun faltaParaOPendente(app: Context): Long? {
        val quando = marca(app).getLong(MARCADO, 0L)
        if (quando == 0L || intencao(app, PendingIntent.FLAG_NO_CREATE) == null) return null
        return (quando - SystemClock.elapsedRealtime()).takeIf { it >= -ATRASO_MAXIMO_MS }
    }

    /** Com [naoAntes], o lembrete que venceu e foi segurado entra na conta: é adiado, não some. */
    internal fun proximoToque(chegadas: List<Long>, agora: Long, ultimo: Long = 0L, naoAntes: Long = 0L): Long? {
        val porVir = chegadas.flatMap { c -> ESPERAS_MS.map { c + it } }.filter { it > agora + FOLGA_MS }
        val segurado = naoAntes > 0L && algumVenceu(chegadas, agora, ultimo)
        return if (segurado) naoAntes else porVir.minOrNull()?.let { maxOf(it, naoAntes) }
    }

    /** Há lembrete vencido e não dado, de pedido da última hora. */
    private fun algumVenceu(chegadas: List<Long>, agora: Long, ultimo: Long): Boolean = chegadas.any { it >= agora - RECENTE_MS && venceu(it, ultimo, agora + FOLGA_MS) }

    /** Algum toque deste pedido já venceu e não foi dado. O que venceria logo depois do último toque já foi contado nele. */
    private fun venceu(chegada: Long, ultimo: Long, ate: Long): Boolean =
        ESPERAS_MS.any { chegada + it > ultimo + (if (ultimo == 0L) 0L else FOLGA_MS) && chegada + it <= ate }

    /**
     * Relógio que voltou para trás não prende o toque: vale como nunca ter tocado. Até 1 minuto à frente é o pedido gravado um instante antes
     * de o lembrete sair, que faz a conta pela hora em que chegou.
     */
    private fun ultimoToque(context: Context, agora: Long): Long = marca(context).getLong(ULTIMO, 0L).takeIf { it <= agora + JUNTOS_MS } ?: 0L

    /** Até quando o lembrete espera; zero, se já pode sair. Relógio que voltou para trás não prende. */
    private fun naoAntes(context: Context, agora: Long): Long =
        marca(context).getLong(NAO_ANTES, 0L).takeIf { it > agora + FOLGA_MS && it <= agora + ENTRE_TOQUES_MS } ?: 0L

    /** O app que começou junto com o celular já deu o aviso atrasado neste minuto: o lembrete não vai por cima dele. */
    private fun acabouDeAvisar(context: Context, agora: Long): Boolean = naoAntes(context, agora) > agora + ENTRE_TOQUES_MS - 60_000L

    /** Saiu um lembrete há menos de 1 minuto. */
    private fun acabouDeLembrar(context: Context, agora: Long): Boolean = marca(context).getLong(ULTIMO, 0L).let { it > 0L && agora - it in -JUNTOS_MS..<JUNTOS_MS }

    /** Primeiro o pedido que nunca avisou, com o aviso dele. Devolve se algum tocou. Sem conseguir conferir, o lembrete segue. */
    private suspend fun recuperar(context: Context, db: AppDatabase, agora: Long): Boolean = try {
        AvisoRecuperavel.conferir(context, db, agora).also { if (it) marca(context).edit().putLong(NAO_ANTES, agora + ENTRE_TOQUES_MS).remove(MARCADO).commit() }
    } catch (error: Exception) {
        Log.w(TAG, "não consegui conferir os avisos que faltam: ${error.javaClass.simpleName}")
        false
    }

    /** O alarme curto venceu, ou o app acabou de começar: só o aviso que não saiu. Se nada tocou, não mexe no lembrete já marcado. */
    suspend fun recuperarAvisos(context: Context, db: AppDatabase, hora: () -> Long = System::currentTimeMillis) = umPorVez.withLock {
        val agora = hora()
        if (recuperar(context, db, agora)) agendar(context, db, agora)
    }

    /**
     * O celular ligou ou o aplicativo foi atualizado: o Android apagou o alarme e o aviso. Pedido da última hora ainda sem resposta toca
     * já, porque pode ter chegado no minuto em que o celular desligou. Nunca lança.
     */
    suspend fun aoLigar(context: Context, db: AppDatabase, hora: () -> Long = System::currentTimeMillis) = umPorVez.withLock {
        val agora = hora()
        recuperar(context, db, agora)
        // Só se ele ainda está na bandeja: ao reiniciar, o Android apagou, e ninguém ouviu.
        val juntos = acabouDeLembrar(context, agora) && OrderAlerts(context).lembreteNaBandeja()
        try {
            // O recente decide se toca; o aviso conta todos os que esperam, com a espera do mais antigo.
            val parados = db.orders().waitingOrdersSince(agora - JANELA_MS)
            if (parados.any { it.createdAt >= agora - RECENTE_MS } && !acabouDeAvisar(context, agora) && !juntos) tocar(context, parados, agora)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os pedidos ao ligar: ${error.javaClass.simpleName}")
        }
        agendar(context, db, agora, semAlarme = true, adiou = juntos)
    }

    /**
     * O robô voltou a ler o WhatsApp. O alarme que já venceu e o Android ainda não entregou (ou que nunca chegou a existir, porque o app
     * morreu entre gravar o pedido e avisar) toca agora: remarcar por cima dele o apagaria. A marca do último toque impede que um robô
     * que cai e volta toque toda vez.
     */
    suspend fun aoVoltar(context: Context, db: AppDatabase, hora: () -> Long = System::currentTimeMillis) = umPorVez.withLock {
        val agora = hora()
        recuperar(context, db, agora)
        try {
            val parados = db.orders().waitingOrdersSince(agora - JANELA_MS)
            val ultimo = marca(context).getLong(ULTIMO, 0L).takeIf { it <= agora } ?: 0L
            if (naoAntes(context, agora) == 0L && !acabouDeLembrar(context, agora) && parados.filter { it.createdAt >= agora - RECENTE_MS }.any { p -> ESPERAS_MS.any { p.createdAt + it > ultimo && p.createdAt + it <= agora } }) tocar(context, parados, agora)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os pedidos na volta: ${error.javaClass.simpleName}")
        }
        agendar(context, db, agora)
    }

    private fun marca(context: Context) = (context.applicationContext ?: context).getSharedPreferences("pedido_esperando", Context.MODE_PRIVATE)

    private fun tocar(context: Context, parados: List<OrderEntity>, agora: Long) {
        val espacando = marca(context).getLong(NAO_ANTES, 0L).let { it > 0L && agora - it < ENTRE_TOQUES_MS }
        if (!OrderAlerts(context).lembrar(parados.size, (agora - parados.first().createdAt) / 60_000L)) return
        // Lembrete que saiu adiado empurra o seguinte; os outros já vêm com 10 minutos entre si.
        marca(context).edit().putLong(ULTIMO, agora).putLong(NAO_ANTES, if (espacando) agora + ENTRE_TOQUES_MS else 0L).remove(MARCADO).apply()
        PedidoVisto.tocou(context, parados.map { it.id }, mudo = celularMudo(context, OrderAlerts.CHANNEL_ID), agora = agora)
    }

    /**
     * Outro aplicativo cortou o toque do lembrete ([ReligarPedido]). Só volta se ainda há pedido Novo que ninguém viu; o último deixou de
     * esperar enquanto religava, o aviso sai na hora.
     */
    suspend fun religar(context: Context, db: AppDatabase, geracao: Long, agora: Long = System.currentTimeMillis()): Boolean {
        val parados = db.orders().waitingOrdersSince(agora - JANELA_MS)
        if (parados.all { PedidoVisto.foiVisto(context, it.id) }) return false
        val alertas = OrderAlerts(context)
        if (!alertas.religar(TAG_AVISO, geracao) { montarLembrete(parados.size, (agora - parados.first().createdAt) / 60_000L) }) return false
        PedidoVisto.tocou(context, parados.map { it.id }, mudo = false, agora = agora)
        if (db.orders().waitingOrdersSince(agora - JANELA_MS).isEmpty()) alertas.tirarLembrete()
        return true
    }

    /** O alarme foi gasto. Anotado antes da conferência, que pode morrer no meio: senão o pedido seguinte esperaria por um alarme que não vem. */
    fun alarmeTocou(context: Context) = marca(context).edit().remove(MARCADO).apply()

    /** O alarme tocou: avisa se ainda há pedido parado e marca o próximo. */
    suspend fun conferir(context: Context, db: AppDatabase, hora: () -> Long = System::currentTimeMillis) = umPorVez.withLock {
        val agora = hora()
        recuperar(context, db, agora)
        val esperando = db.orders().waitingOrdersSince(agora - JANELA_MS)
        PedidoVisto.podar(context, esperando.mapTo(HashSet()) { it.id }, agora)
        val parados = esperando.filter { agora - it.createdAt >= ESPERAS_MS.first() - FOLGA_MS }
        val juntos = acabouDeLembrar(context, agora)
        if (parados.isNotEmpty() && naoAntes(context, agora) == 0L && !juntos) tocar(context, parados, agora)
        agendar(context, db, agora, semAlarme = true, adiou = juntos)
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

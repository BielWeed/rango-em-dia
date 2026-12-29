package com.barberflow.app.messaging

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.barberflow.app.adega.data.resolveStoreTimeZone
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.concurrent.Executors

/**
 * O pedido novo toca até alguém encostar no celular. Enquanto ninguém o viu ([PedidoVisto]), ou se quem viu não aceitou nem recusou, a casa é
 * chamada de novo nas horas que [ContaDosToques] diz, e só: o celular não fica tocando a noite inteira. Um alarme por vez, para todos os
 * pedidos. Ele sai na hora se o app está fora da economia de bateria, como a Instalação pede; senão o Android atrasa ([marcar]).
 */
internal object PedidoEsperando {
    private const val TAG = "PedidoEsperando"
    const val TAG_AVISO = "esperando"
    const val TAG_CURTO = "sem_resposta"
    const val ACTION = "com.robopedidos.app.action.PEDIDO_ESPERANDO"
    private const val REQUEST_CODE = 7121
    private const val JANELA_MS = 12 * 3_600_000L
    /** Hora do último lembrete que saiu. */
    private const val ULTIMO = "ultimo_toque"
    /** Hora do último aviso de pedido novo que só saiu na recuperação ([AvisoRecuperavel]). */
    private const val ATRASADO = "aviso_atrasado"
    /** Horas dos toques curtos das últimas 12 horas, separadas por vírgula. */
    private const val CURTOS = "curtos"
    /** Hora do alarme marcado, no relógio que não volta (o do próprio alarme); ou [GASTO]. Sem ela, não há lembrete a dar. */
    private const val MARCADO = "marcado"
    /** O alarme já foi, e a conta do seguinte ainda não foi feita. */
    private const val GASTO = -1L
    private const val LOGO_MS = 60_000L
    private const val ATRASO_MAXIMO_MS = 10 * 60_000L
    /** Só na memória: fechar o app à força apaga os alarmes, e quem começa de novo não sabe se o dele sobrou. */
    @Volatile private var marcadoNesteProcesso = false
    /**
     * O alarme e o robô que volta conferem ao mesmo tempo: um de cada vez, senão os dois tocam. A hora só é lida quando chega a vez.
     */
    private val umPorVez = Mutex()
    /** Ler os pedidos e marcar é uma coisa só: o pedido que chega enquanto o alarme toca não pode ficar de fora da conta. */
    private val marcando = Mutex()

    /**
     * Marca o próximo toque, ou tira o alarme se não há nenhum. Pedido novo pode adiantar o alarme que já está marcado, nunca atrasar: o
     * Android o entrega com minutos de atraso, e remarcar por cima apagava o lembrete vencido de um pedido mais antigo. O vencido que ficou sem
     * alarme sai em [LOGO_MS]; o que não pôde sair ([falhou]: os avisos do celular estão desligados) tenta de novo em 10 minutos. O que ainda não
     * venceu é marcado outra vez na mesma hora, que troca o alarme por ele mesmo ou repõe o que o Android apagou. Nunca lança.
     */
    suspend fun agendar(context: Context, db: AppDatabase, agora: Long = System.currentTimeMillis(), falhou: Boolean = false): Unit = marcando.withLock {
        try {
            val app = context.applicationContext ?: context
            val alarmes = app.getSystemService(AlarmManager::class.java) ?: return@withLock
            val pendente = horaDoPendente(app)
            val proximo = olhar(app, db, agora).run { listOfNotNull(lembrete, curto?.first).minOrNull() }
            if (proximo == null) {
                requireNotNull(intencao(app, PendingIntent.FLAG_UPDATE_CURRENT)).let { alarmes.cancel(it); it.cancel() }
                marca(app).edit().remove(MARCADO).apply()
                return@withLock
            }
            val falta = (proximo - agora).takeIf { it > 0 } ?: if (falhou) ContaDosToques.ENTRE_MS else LOGO_MS
            val pedida = SystemClock.elapsedRealtime() + falta
            val quando = if (pendente == null) pedida else minOf(pendente, pedida)
            if (marcadoNesteProcesso && quando <= SystemClock.elapsedRealtime()) return@withLock
            marcar(alarmes, quando, requireNotNull(intencao(app, PendingIntent.FLAG_UPDATE_CURRENT)))
            marcadoNesteProcesso = true
            marca(app).edit().putLong(MARCADO, quando).apply()
        } catch (error: Exception) {
            Log.w(TAG, "não consegui marcar o lembrete: ${error.javaClass.simpleName}")
        }
    }

    /**
     * Na hora exata, quando o Android deixa: até o 11 sempre, e do 12 em diante a quem está fora da economia de bateria, sem permissão nova. O
     * alarme comum atrasa até 75% do que falta: o lembrete dos 15 minutos tocou aos 26 (medido em 25/12). Sem poder, fica o comum.
     */
    @SuppressLint("ScheduleExactAlarm", "MissingPermission") // A isenção de bateria dispensa a permissão, e a recusa é tratada aqui.
    private fun marcar(alarmes: AlarmManager, quando: Long, intencao: PendingIntent) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmes.canScheduleExactAlarms()) {
                return alarmes.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, intencao)
            }
        } catch (error: RuntimeException) { // Há fabricante que recusa até a pergunta.
            Log.w(TAG, "sem hora exata, fica a aproximada: ${error.javaClass.simpleName}")
        }
        alarmes.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, quando, intencao)
    }

    private fun intencao(app: Context, marcas: Int): PendingIntent? =
        PendingIntent.getBroadcast(app, REQUEST_CODE, Intent(app, PedidoEsperandoReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_IMMUTABLE or marcas)

    /**
     * A hora do alarme já marcado, que pode ter passado sem o Android entregar. `null` se não há o que esperar: já foi gasto, o celular
     * reiniciou, ou o atraso passou do que o Android faz. Sem a intenção não há alarme, mas ela existir não prova nada: até o Android 14,
     * fechar o app à força apaga o alarme e deixa a intenção. Por isso o vencido só vale se foi marcado neste processo. Conta no relógio que
     * não volta, o mesmo do alarme: mexer na hora do celular não deixa um alarme velho valendo para sempre.
     */
    private fun horaDoPendente(app: Context): Long? {
        val quando = marca(app).getLong(MARCADO, GASTO)
        if (quando == GASTO || intencao(app, PendingIntent.FLAG_NO_CREATE) == null) return null
        val atraso = SystemClock.elapsedRealtime() - quando
        return quando.takeIf { atraso < 0 || (marcadoNesteProcesso && atraso <= ATRASO_MAXIMO_MS) }
    }

    /** Quem espera a casa agora, do mais antigo para o mais novo, e o que [ContaDosToques] diz disso. */
    private class Situacao(parados: List<PedidoParado>, noite: NoiteAteAgora, agora: Long) {
        val naoVistos = parados.filter { it.vistoEm == null }
        val vistos = parados.filter { it.vistoEm != null }
        val lembrete = ContaDosToques.lembrete(parados, noite, agora)
        val curto = ContaDosToques.curto(parados, noite, agora)
    }

    private suspend fun olhar(context: Context, db: AppDatabase, agora: Long): Situacao {
        val parados = db.orders().waitingOrdersSince(agora - JANELA_MS).map { PedidoParado(it.id, it.createdAt, PedidoVisto.vistoEm(context, it.id), PedidoVisto.curtoDado(context, it.id)) }
        // Só a casa cancela pedido, pela tela: cancelar também é responder.
        val respostas = db.orders().ordersSinceFlow(agora - JANELA_MS).first().flatMap { listOfNotNull(it.acceptedAt, it.cancelledAt) }
        val fuso = resolveStoreTimeZone(db)
        val noite = NoiteAteAgora(
            lembrete = saiuEm(context, ULTIMO, agora), avisoAtrasado = saiuEm(context, ATRASADO, agora),
            curtos = curtos(context).filter { jaPassou(it, agora) }, respostas = respostas.filter { jaPassou(it, agora) },
            virada = CashierDay.window(CashierDay.businessDate(agora, fuso), fuso).fromEpochMs,
        )
        return Situacao(parados, noite, agora)
    }

    /**
     * Relógio que voltou para trás não prende o toque seguinte: o que ficou no futuro vale como nunca ter acontecido. Até 1 minuto à frente é o
     * pedido gravado um instante antes de o lembrete sair, que faz a conta pela hora em que chegou.
     */
    private fun jaPassou(em: Long, agora: Long): Boolean = em <= agora + 60_000L

    private fun saiuEm(context: Context, chave: String, agora: Long): Long? = marca(context).getLong(chave, 0L).takeIf { it > 0L && jaPassou(it, agora) }

    private fun curtos(context: Context): List<Long> = marca(context).getString(CURTOS, null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }

    /** Apagou os dados ou restaurou uma cópia: o que tocou antes não conta para os pedidos de agora. */
    fun esquecerTudo(context: Context) {
        marca(context).edit().clear().commit()
    }

    /** Primeiro o pedido que nunca avisou, com o aviso dele. Sem conseguir conferir, o lembrete segue. */
    private suspend fun recuperar(context: Context, db: AppDatabase, agora: Long) {
        try {
            if (AvisoRecuperavel.conferir(context, db, agora)) marca(context).edit().putLong(ATRASADO, agora).putLong(MARCADO, GASTO).commit()
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os avisos que faltam: ${error.javaClass.simpleName}")
        }
        // Depois do pedido, e à parte: a falha de um não cala o outro.
        try {
            AvisoDeConversaPendente.conferir(context, db, agora)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os avisos de conversa que faltam: ${error.javaClass.simpleName}")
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
            val situacao = olhar(context, db, agora)
            val avisou = saiuEm(context, ATRASADO, agora)?.let { agora - it < 60_000L } == true
            val lembrou = saiuEm(context, ULTIMO, agora)?.let { agora - it < ContaDosToques.ENTRE_MS } == true && OrderAlerts(context).lembreteNaBandeja()
            val recente = situacao.naoVistos.any { it.chegou >= agora - ContaDosToques.RECENTE_MS }
            if (recente && !avisou && !lembrou) falhou = !lembrar(context, situacao, agora)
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

    /** O alarme tocou: dá o toque que venceu e marca o próximo. */
    suspend fun conferir(context: Context, db: AppDatabase, hora: () -> Long = System::currentTimeMillis) = umPorVez.withLock {
        alarmeTocou(context)
        darOVencido(context, db, hora())
    }

    private suspend fun darOVencido(context: Context, db: AppDatabase, agora: Long) {
        recuperar(context, db, agora)
        var falhou = false
        try {
            val situacao = olhar(context, db, agora)
            PedidoVisto.podar(context, (situacao.naoVistos + situacao.vistos).mapTo(HashSet()) { it.id }, agora)
            val ate = agora + ContaDosToques.FOLGA_MS
            // Vencidos os dois, toca o de quem ninguém viu; o curto espera 10 minutos dele.
            if (situacao.lembrete != null && situacao.lembrete <= ate) falhou = !lembrar(context, situacao, agora)
            else if (situacao.curto != null && situacao.curto.first <= ate) falhou = !tocarCurto(context, situacao.vistos.size, situacao.curto.second, agora)
        } catch (error: Exception) {
            Log.w(TAG, "não consegui conferir os pedidos parados: ${error.javaClass.simpleName}")
        }
        agendar(context, db, agora, falhou)
    }

    private fun marca(context: Context) = (context.applicationContext ?: context).getSharedPreferences("pedido_esperando", Context.MODE_PRIVATE)

    /** O lembrete conta todos os que ninguém viu, com a espera do mais antigo. Devolve `false` se os avisos do celular estão desligados. */
    private fun lembrar(context: Context, situacao: Situacao, agora: Long): Boolean {
        val parados = situacao.naoVistos.ifEmpty { return true }
        if (!OrderAlerts(context).lembrar(parados.size, (agora - parados.first().chegou) / 60_000L)) return false
        marca(context).edit().putLong(ULTIMO, agora).putLong(MARCADO, GASTO).apply()
        PedidoVisto.tocou(context, parados.map { it.id }, mudo = celularMudo(context, OrderAlerts.CHANNEL_ID), agora = agora)
        return true
    }

    /** O toque curto de quem viu e não respondeu. O aviso conta todos os vistos; só [provocou] gasta o dele. */
    private fun tocarCurto(context: Context, quantos: Int, provocou: PedidoParado, agora: Long): Boolean {
        if (!OrderAlerts(context).lembrarSemResposta(quantos)) return false
        PedidoVisto.deuCurto(context, provocou.id, agora)
        val dados = curtos(context).filter { agora - it in 0L..JANELA_MS } + agora
        marca(context).edit().putString(CURTOS, dados.joinToString(",")).putLong(MARCADO, GASTO).apply()
        PedidoVisto.tocou(context, listOf(provocou.id), mudo = celularMudo(context, OrderAlerts.CHANNEL_ID), agora = agora)
        return true
    }

    /**
     * Outro aplicativo cortou o toque do lembrete ([ReligarPedido]). Só volta se ainda há pedido Novo que ninguém viu; o último deixou de
     * esperar enquanto religava, o aviso sai na hora.
     */
    suspend fun religar(context: Context, db: AppDatabase, geracao: Long, agora: Long = System.currentTimeMillis()): Boolean {
        val parados = olhar(context, db, agora).naoVistos.ifEmpty { return false }
        val alertas = OrderAlerts(context)
        if (!alertas.religar(TAG_AVISO, geracao) { montarLembrete(parados.size, (agora - parados.first().chegou) / 60_000L) }) return false
        PedidoVisto.tocou(context, parados.map { it.id }, mudo = false, agora = agora)
        if (olhar(context, db, agora).naoVistos.isEmpty()) alertas.tirarLembrete()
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

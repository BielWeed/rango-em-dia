package com.barberflow.app.adega.ui

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.barberflow.app.BuildConfig
import com.barberflow.app.activation.TRIAL_STOPPED_BANNER
import com.barberflow.app.activation.paidBannerText
import com.barberflow.app.activation.clockDoubtText
import com.barberflow.app.activation.paidStoppedBanner
import com.barberflow.app.activation.shareDeviceCode
import com.barberflow.app.activation.trialBannerText
import com.barberflow.app.adega.data.DEFAULT_STORE_ZONE
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.resolveStoreTimeZone
import com.barberflow.app.adega.domain.CashierDay
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.messaging.CasaFechadaReminder
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.OwnerNoticeDelivery
import com.barberflow.app.messaging.PedidoEsperando
import com.barberflow.app.messaging.PedidoVisto
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.EstadoDaCasa
import com.barberflow.app.cardapio.EstadoNaTela
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.cardapio.SituacaoNaTela
import com.barberflow.app.cardapio.diaDaCasa
import com.barberflow.app.cardapio.diaEData
import com.barberflow.app.cardapio.diasParaVolta
import com.barberflow.app.cardapio.estadoCardapioEstragado
import com.barberflow.app.cardapio.estadoNaTela
import com.barberflow.app.cardapio.estadoSemCardapio
import com.barberflow.app.cardapio.hora
import com.barberflow.app.cardapio.momento
import com.barberflow.app.cardapio.vendeAlgoAgora
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.ALERTS_OFF_TEXT
import com.barberflow.app.instalacao.blockedAlertsText
import com.barberflow.app.messaging.BlindWindowNotice
import com.barberflow.app.messaging.RobotAlertsState
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.rememberEnableAlerts
import com.barberflow.app.messaging.rememberRobotStatus
import com.barberflow.app.safeDatabaseFlow
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.AoLadoOuEmbaixo
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.finishDespiteRotation
import com.barberflow.app.ui.tryAcquireTapWindow
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.ui.shell.TabHeader
import com.barberflow.app.ui.theme.BarberColors
import com.barberflow.app.update.UPDATE_BANNER_TITLE
import com.barberflow.app.update.rememberAvailableUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

private const val MINUTE_MS = 60_000L

internal fun calcularDelayProximoMinuto(agoraMs: Long): Long {
    val resto = Math.floorMod(agoraMs, MINUTE_MS)
    return (MINUTE_MS - resto).coerceIn(1L, MINUTE_MS)
}
/** O Android solta e religa o serviço sozinho: só vira faixa depois de solto por este tempo, seguido. */
private const val SERVICO_SOLTO_ESPERA_MS = 30_000L
/** Desligado pela dona há menos que isto é escolha dela (verde); depois disso, esquecimento (laranja). */
private const val DESLIGADO_PELA_DONA_MS = 12 * 60 * 60_000L
private val DarkCardDivider = Color(0xFF34373C)
private const val PESO_DOS_PEDIDOS = 0.9f
private const val PESO_DO_VENDIDO = 1.2f
private val SoftPinkBg = Color(0xFFF9E5E9)
private val SoftWarningBg = Color(0xFFFFF4D6)
private val SoftWarningText = Color(0xFF8A5A00)
private val PaymentChipBg = Color(0xFFF2EFEA)

internal const val ORDER_ALREADY_CHANGED_MESSAGE = "Este pedido já mudou. Veja a lista."
internal const val REJECT_CANCEL_REASON = "Recusado pela casa"
/** A partir desta letra o NewOrderCard passa "CLIENTE NOVO" para as etiquetas de baixo e empilha o rodapé; espelhado em fimDoTitulo. */
internal const val ESCALA_EMPILHAR_PEDIDO_NOVO = 1.3f

@Volatile
internal var pedidosNowEpochMs: () -> Long = System::currentTimeMillis

internal fun statusMovedMessage(orderNumber: Int, to: OrderStatus, pickup: Boolean = false): String = when (to) {
    OrderStatus.ACCEPTED -> "Pedido #$orderNumber aceito. Para avisar o cliente, toque no pedido."
    OrderStatus.OUT_FOR_DELIVERY -> if (pickup) "Pedido #$orderNumber pronto para retirar." else "Pedido #$orderNumber saiu para entrega."
    OrderStatus.DELIVERED -> if (pickup) "Pedido #$orderNumber retirado." else "Pedido #$orderNumber entregue."
    OrderStatus.CANCELLED -> "Pedido #$orderNumber cancelado."
    OrderStatus.NEW -> ""
}

private fun adegaGreetingFor(time: LocalTime): String = when (time.hour) {
    in 5..11 -> "Bom dia"
    in 12..17 -> "Boa tarde"
    else -> "Boa noite"
}

/**
 * Aba Pedidos (`01-pedidos.png`): cabeçalho com data/saudação, chips do robô e da loja,
 * cartão escuro do caixa do dia (virando às 06:00), fila de pedidos abertos e opção "Ver todos"
 * para exibir os encerrados do dia de caixa. Assinatura congelada.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun PedidosScreen(db: AppDatabase, data: AppData, host: ScreenHost) {
    val context = LocalContext.current
    val orderStore = remember(db) { OrderStore(db) }
    val storeRepo = remember(db) { RoomStoreRepository(db) }
    val casaRepo = remember(db) { RoomCasaRepository(db) }
    val robotStatus by rememberRobotStatus(db)
    val availableUpdate by rememberAvailableUpdate()
    val enableAlerts = rememberEnableAlerts()
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowEpochMs by remember { mutableLongStateOf(pedidosNowEpochMs()) }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var relogioCongelado = false
            while (true) {
                val antes = pedidosNowEpochMs()
                nowEpochMs = antes
                val delayMs = if (relogioCongelado) MINUTE_MS else calcularDelayProximoMinuto(antes)
                delay(delayMs)
                val depois = pedidosNowEpochMs()
                relogioCongelado = depois <= antes && delayMs < MINUTE_MS
            }
        }
    }

    // Mesmo fuso de RoomLojaRepository em tudo (cartões, cozinha, entregador): a casa não pode ler outra hora que a prometida ao cliente.
    val casaZone = remember(data.botSettings?.timezone) {
        val raw = data.botSettings?.timezone?.trim().orEmpty()
        if (raw.isEmpty()) DEFAULT_STORE_ZONE
        else runCatching { ZoneId.of(raw) }.getOrDefault(DEFAULT_STORE_ZONE)
    }
    val zone = casaZone
    // Antes de o fuso chegar do banco a tela não mostra data, estado da casa nem caixa calculados com o de Brasília.
    val zoneLoaded = data.botSettingsLoaded
    val businessDate = CashierDay.businessDate(nowEpochMs, zone)
    // Falha de leitura nunca vira "sem pedidos": mostra aviso com "Tentar de novo" (revisão Opus T3, I1).
    var readRetry by remember(orderStore) { mutableIntStateOf(0) }
    var readFailed by remember(orderStore, readRetry) { mutableStateOf(false) }
    val onReadFailure: () -> Unit = { readFailed = true }
    val ordersFlow = remember(orderStore, zoneLoaded, businessDate, zone, readRetry) {
        if (!zoneLoaded) {
            emptyFlow()
        } else {
            val fromEpochMs = ordersBoardFrom(nowEpochMs, zone)
            safeDatabaseFlow(
                {
                    combine(
                        orderStore.observeOpenOrders(),
                        orderStore.observeOrdersSince(fromEpochMs),
                    ) { openOrders, todayOrders ->
                        (openOrders + todayOrders).distinctBy { it.id }
                    }
                },
                onReadFailure,
            )
        }
    }
    val ordersOrNull: List<Order>? by ordersFlow.collectAsState(initial = null)
    val orders = ordersOrNull.orEmpty()
    val ordersReady = !readFailed && zoneLoaded && ordersOrNull != null

    // Leitura à parte: o dia que passou não pode entrar em `orders`, que também decide quais avisos já foram atendidos.
    val ultimoDia by remember(orderStore, businessDate, zone, readRetry) {
        safeDatabaseFlow({ orderStore.observarUltimoDiaDeVenda(ordersBoardFrom(nowEpochMs, zone), zone) })
    }.collectAsState(initial = null)

    // Uma única consulta para todos os cartões abertos; falha silenciosa não esconde a fila de pedidos.
    val handoffRows by remember(db, readRetry) { safeDatabaseFlow({ db.dao().openOrderHandoffs() }) }.collectAsState(initial = emptyList())

    val storeSettingsOrNull: StoreSettings? by remember(storeRepo, readRetry) {
        safeDatabaseFlow({ storeRepo.observeSettings() }, onReadFailure)
    }.collectAsState(initial = null)

    val casaOrNull: RestauranteEntity? by remember(casaRepo, readRetry) {
        safeDatabaseFlow({ casaRepo.observarCasa() }, onReadFailure)
    }.collectAsState(initial = null)

    val mandarAoAceitar = casaOrNull?.mandarParaCozinha == true
    val faltaNaCasa = lembrarOQueFaltaNaCasa(db)

    val guardadoOrNull: Guardado? by remember(casaRepo, readRetry) {
        safeDatabaseFlow({ casaRepo.observarCardapio() }, onReadFailure)
    }.collectAsState(initial = null)

    // Só diz aberta ou fechada depois de ler fuso e configuração: antes disso a tela não pode piscar estado errado.
    val estadoCasa: EstadoNaTela? = remember(zoneLoaded, casaOrNull, guardadoOrNull, storeSettingsOrNull, nowEpochMs, casaZone, readFailed) {
        if (readFailed || !zoneLoaded) return@remember null
        val casa = casaOrNull ?: return@remember null
        val guardado = guardadoOrNull ?: return@remember null
        val configuracao = storeSettingsOrNull ?: return@remember null
        val atraso = casa.atrasoEm(Instant.ofEpochMilli(nowEpochMs))
        val entrega = Prazo(
            configuracao.estimatedDeliveryMinMinutes,
            configuracao.estimatedDeliveryMaxMinutes,
        ).comAtraso(atraso).takeIf { casa.entregaAtiva }
        val retirada = Prazo(
            casa.retiradaMinMinutes,
            casa.retiradaMaxMinutes,
        ).comAtraso(atraso).takeIf { casa.retiradaAtiva }
        when (guardado) {
            Guardado.Nenhum -> estadoSemCardapio(entrega, retirada)
            Guardado.Estragado -> estadoCardapioEstragado(entrega, retirada)
            is Guardado.Pronto -> {
                val agora = Instant.ofEpochMilli(nowEpochMs)
                val casaAgora = casa.casaAgora()
                val m = momento(guardado.cardapio.cardapios, guardado.turnos, casaAgora, agora, casaZone)
                estadoNaTela(
                    momento = m,
                    cardapios = guardado.cardapio.cardapios,
                    casa = casaAgora,
                    entrega = entrega,
                    retirada = retirada,
                    agora = agora,
                    fuso = casaZone,
                    vendeAlgo = vendeAlgoAgora(guardado.cardapio, m),
                )
            }
        }
    }

    val board = remember(orders, nowEpochMs, zone) {
        buildOrdersBoard(
            rawOrders = orders.map { OrderWithItems(it, emptyList()) },
            nowEpochMs = nowEpochMs,
            zone = zone,
        )
    }

    val outrosAbertos = remember(orders) { OpenOrderPolicy.outrosAbertos(orders) }
    val pedidosComRecado = remember(orders, data.messagingBindings, handoffRows) { pedidosComRecadoSemResposta(orders, data.messagingBindings, handoffRows) }
    val atendidos = remember(orders) { orders.filter { it.status != OrderStatus.NEW }.mapTo(HashSet()) { it.id } }
    LaunchedEffect(atendidos) { OwnerNoticeDelivery.tirarAtendidos(context, { db }, atendidos) }
    // Pedido visto troca os lembretes por um toque curto, e não sobra alarme nenhum para lembrar dele.
    val vistos by PedidoVisto.vistos.collectAsState()
    LaunchedEffect(vistos) { PedidoEsperando.agendar(context, db) }
    val esperandoResposta = remember(orders) { orders.any { it.status == OrderStatus.NEW } }
    // Também quando o celular é desbloqueado com esta tela já aberta.
    LaunchedEffect(lifecycleOwner, esperandoResposta) { lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { OrderAlerts(context).tirarLembrete() } }

    val zonedNow = remember(nowEpochMs, zone) { Instant.ofEpochMilli(nowEpochMs).atZone(zone) }
    val dateHeader = remember(zoneLoaded, businessDate) { if (zoneLoaded) formatTodayDateHeader(businessDate) else "" }
    val greeting = remember(zoneLoaded, zonedNow.hour) { if (zoneLoaded) adegaGreetingFor(zonedNow.toLocalTime()) else "" }

    var showClosedToday by rememberSaveable { mutableStateOf(false) }
    var aceitouEm by remember { mutableStateOf<Long?>(null) }
    // Pedido que chegou com a tela aberta -> a hora em que apareceu. Os que já estavam na primeira leitura ficam sem hora.
    val apareceuEm = remember { mutableMapOf<String, Long?>() }
    var filaLida by remember { mutableStateOf(false) }
    SideEffect {
        if (ordersReady) {
            val agora = SystemClock.elapsedRealtime()
            for (entry in board.queue) if (entry.order.id !in apareceuEm) apareceuEm[entry.order.id] = agora.takeIf { filaLida }
            filaLida = true
        }
    }
    // Guarda QUAL dia está aberto: se ele sair da linha, o próximo dia não abre sozinho.
    var diaAberto by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedOrderId by rememberSaveable { mutableStateOf<String?>(null) }
    var rejectCandidateId by rememberSaveable { mutableStateOf<String?>(null) }
    var rejectCandidateNumber by rememberSaveable { mutableIntStateOf(0) }
    var showCloseDialog by rememberSaveable { mutableStateOf(false) }
    var showReturnDayDialog by rememberSaveable { mutableStateOf(false) }
    var janelaDaPausa by rememberSaveable { mutableStateOf(false) }
    var encerrarAntigos by rememberSaveable { mutableStateOf(false) }
    var showPauseDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(estadoCasa?.situacao) {
        val situacao = estadoCasa?.situacao
        if (showCloseDialog &&
            situacao != SituacaoNaTela.ABERTA &&
            situacao != SituacaoNaTela.PAUSADA &&
            situacao != SituacaoNaTela.FORA_DO_HORARIO
        ) {
            showCloseDialog = false
        }
        if (showReturnDayDialog &&
            situacao != SituacaoNaTela.ABERTA &&
            situacao != SituacaoNaTela.PAUSADA &&
            situacao != SituacaoNaTela.FORA_DO_HORARIO
        ) {
            showReturnDayDialog = false
        }
        if (janelaDaPausa != (situacao == SituacaoNaTela.PAUSADA)) showCloseDialog = false
        if (showPauseDialog && situacao != SituacaoNaTela.ABERTA) {
            showPauseDialog = false
        }
    }

    fun abrirCasa() {
        if (!host.busy) host.execute {
            finishDespiteRotation {
                casaRepo.abrir()
                // A dona acabou de abrir pela tela: tira o aviso de casa fechada na hora sem esperar o vigia.
                CasaFechadaReminder(context).cancel()
                val guardado = casaRepo.cardapio() as? Guardado.Pronto
                val agora = Instant.ofEpochMilli(pedidosNowEpochMs())
                val fuso = resolveStoreTimeZone(db)
                val abertaAgora = guardado != null &&
                    momento(
                        guardado.cardapio.cardapios,
                        guardado.turnos,
                        CasaAgora(),
                        agora,
                        fuso,
                    ).estado == EstadoDaCasa.ABERTA
                if (abertaAgora) "Casa aberta." else "Casa liberada. Abre no próximo horário."
            }
        }
    }

    fun abrirCardapio(id: String, nome: String) {
        if (!host.busy) host.execute {
            finishDespiteRotation {
                val res = casaRepo.mudar { atual, turnos ->
                    atual.copy(cardapios = atual.cardapios.map { if (it.id == id) it.copy(fechado = null) else it }) to turnos
                }
                if (res != ResultadoDaMudanca.Gravada) throw FeedbackNotice("Não consegui abrir $nome. Tente de novo.")
                "Aberto de novo: $nome."
            }
        }
    }

    // Um cardápio fechado: reabre direto; dois ou mais: leva a Horários para escolher qual abrir.
    val acaoCardapioFechado: () -> Unit = {
        val id = estadoCasa?.cardapioFechadoId
        val nome = estadoCasa?.cardapioFechadoNome
        if (id != null && nome != null) abrirCardapio(id, nome) else host.openHorarios()
    }

    fun voltarAReceber() {
        if (!host.busy) host.execute {
            finishDespiteRotation {
                casaRepo.voltarDaPausa()
                "Pedidos liberados."
            }
        }
    }

    fun fecharCasa(soHoje: Boolean) {
        // Zera antes de gravar: segundo toque no mesmo quadro não dispara outra gravação.
        if (!showCloseDialog || host.busy) return
        showCloseDialog = false
        host.execute {
            finishDespiteRotation { casaRepo.fechar(soHoje = soHoje, agora = Instant.ofEpochMilli(pedidosNowEpochMs())) }
            if (soHoje) "Casa fechada só hoje, volta às 6h." else "Casa fechada até você abrir."
        }
    }

    fun fecharCasaComVolta(diaDaVolta: LocalDate) {
        if (!showReturnDayDialog || host.busy) return
        showReturnDayDialog = false
        host.execute {
            finishDespiteRotation { casaRepo.fecharComVolta(diaDaVolta) }
            "Casa fechada. Volta ${diaEData(diaDaVolta)}."
        }
    }

    fun pausarPedidos(minutos: Int?) {
        if (!showPauseDialog || host.busy) return
        showPauseDialog = false
        host.execute {
            val ate = minutos?.let { Instant.ofEpochMilli(pedidosNowEpochMs()).plusSeconds(it * 60L) }
            finishDespiteRotation { casaRepo.pausar(ate) }
            when (minutos) {
                30 -> "Pedidos pausados por 30 minutos."
                60 -> "Pedidos pausados por 1 hora."
                else -> "Pedidos pausados até você voltar."
            }
        }
    }

    // Leitura que falha mantém a última faixa; antes da primeira não há nenhuma.
    val ultimaLeitura = remember(db) { arrayOfNulls<RobotStatus>(1) }
    robotStatus?.let { ultimaLeitura[0] = it }
    val statusDaFaixa = robotStatus ?: ultimaLeitura[0]
    val soltoAgora = statusDaFaixa?.let(::servicoSolto)
    LaunchedEffect(lifecycleOwner, soltoAgora) {
        when (soltoAgora) {
            null -> Unit // Ainda sem leitura: não se sabe se voltou.
            false -> contaDoServicoSolto.voltou()
            true -> lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    delay(contaDoServicoSolto.falta(SystemClock.elapsedRealtime()))
                    contaDoServicoSolto.completar()
                } finally {
                    contaDoServicoSolto.saiu()
                }
            }
        }
    }
    // Hora lida de novo a cada leitura nova: com a do relógio de 30 s, o desligar recém-feito pareceria no futuro.
    val agoraDaFaixa = remember(statusDaFaixa, nowEpochMs) { pedidosNowEpochMs() }
    val faixaDoTopo = if (zoneLoaded) buildFaixaDoTopo(statusDaFaixa, agoraDaFaixa, faltaNaCasa, contaDoServicoSolto.soltoHaMs, data.zone) else null

    // Teste grátis em andamento: faixa com o dia em que termina. Nos 2 últimos dias fica em cima, porque esquecer ali para o robô;
    // com o lugar de cima ocupado, desce para junto da faixa calma.
    val trial = if (zoneLoaded) buildTrialBanner(statusDaFaixa, data.zone) else null
    fun LazyListScope.faixaDoTeste() {
        if (trial == null) return
        item(key = "trial-banner") {
            PedidosActionBanner(
                text = trial.text,
                actionLabel = trial.actionLabel,
                highlighted = trial.highlighted,
                onClick = { host.navigate(Destination.InstalacaoItem(InstallItem.ATIVACAO)) },
            )
        }
    }

    val lista = rememberLazyListState()
    val shareTapGuard = remember { AtomicLong(-1L) }
    ContarCartoesAVista(lista, novos = remember(orders) { orders.filter { it.status == OrderStatus.NEW }.mapTo(HashSet()) { it.id } })

    // A ordem é fixa (quem está com pressa toca de memória): o que impede de vender, o dinheiro do dia, a casa e os pedidos.
    LazyColumn(
        state = lista,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            TabHeader(
                overline = dateHeader,
                title = greeting,
                onOpenInstalacao = host::openInstalacao,
            )
        }

        item(key = "status-chips") {
            StatusChipsRow(
                robotStatus = robotStatus,
                estadoCasa = estadoCasa,
                zone = casaZone,
                nowEpochMs = nowEpochMs,
                busy = host.busy,
                onRobotClick = { host.navigate(Destination.RoboGuia) },
                onHouseClick = {
                    if (host.busy) return@StatusChipsRow
                    when (estadoCasa?.situacao) {
                        SituacaoNaTela.ABERTA,
                        SituacaoNaTela.PAUSADA,
                        SituacaoNaTela.FORA_DO_HORARIO -> {
                            janelaDaPausa = estadoCasa?.situacao == SituacaoNaTela.PAUSADA
                            showCloseDialog = true
                        }
                        SituacaoNaTela.FECHADA_PELA_CASA -> abrirCasa()
                        SituacaoNaTela.CARDAPIO_FECHADO -> acaoCardapioFechado()
                        SituacaoNaTela.SEM_CARDAPIO,
                        SituacaoNaTela.CARDAPIO_ESTRAGADO,
                        null -> Unit
                    }
                },
            )
        }

        // Um lugar só: a primeira coisa que impede o robô de responder, ou o que mais importa depois disso.
        faixaDoTopo?.let { faixa ->
            item(key = "faixa-do-topo") {
                PedidosActionBanner(
                    text = faixa.text,
                    actionLabel = faixa.actionLabel,
                    highlighted = faixa.laranja,
                    onClick = {
                        val code = statusDaFaixa?.deviceCode
                        // Sem aplicativo para enviar, cai na tela de Ativação, que tem o botão Copiar.
                        if (faixa.sharesDeviceCode && code != null) {
                            if (tryAcquireTapWindow(shareTapGuard, SystemClock.elapsedRealtime()) &&
                                !shareDeviceCode(context, code)
                            ) {
                                host.navigate(faixa.destino)
                            }
                        } else {
                            host.navigate(faixa.destino)
                        }
                    },
                )
            }
        }

        // O robô responde, mas o celular não avisa: um toque religa os avisos (mesma frase do Funcionamento).
        buildAlertsOffLine(robotStatus)?.let { line ->
            item(key = "alerts-off") {
                PedidosActionBanner(
                    text = line.text,
                    actionLabel = line.actionLabel,
                    highlighted = true,
                    onClick = enableAlerts,
                )
            }
        }

        // Acima dos pedidos, como nos outros apps: embaixo, cada pedido novo empurrava o quadro para mais longe.
        // Caixa só aparece com leitura boa: R$ 0 durante falha/carregamento pareceria dinheiro real.
        if (ordersReady) {
            item(key = "cashier") {
                CashierDarkCard(model = board.cashier)
            }
        }

        if (estadoCasa != null) {
            item(key = "casa-status") {
                CasaStatusCard(
                    estado = estadoCasa,
                    busy = host.busy,
                    onPausar = { if (!host.busy) showPauseDialog = true },
                    atraso = casaOrNull?.atrasoEm(Instant.ofEpochMilli(nowEpochMs)) ?: 0,
                    onAtrasar = { minutos ->
                        if (!host.busy) host.execute {
                            finishDespiteRotation {
                                val ficou = casaRepo.atrasar(minutos, Instant.ofEpochMilli(pedidosNowEpochMs())) ?: throw FeedbackNotice("O horário acabou agora: o prazo não mudou.")
                                "Pedidos novos com $ficou min a mais até o fim deste horário." + if (orders.any { it.status.isOpen }) " Quem já pediu continua com a hora que recebeu." else ""
                            }
                        }
                    },
                    onPrazoNormal = {
                        if (!host.busy) host.execute { finishDespiteRotation { casaRepo.voltarAoPrazoNormal(); "Prazo de volta ao normal." } }
                    },
                    onAbrir = { abrirCasa() },
                    onCardapioFechado = acaoCardapioFechado,
                    onVoltar = { voltarAReceber() },
                )
            }
        }

        // Carregando ou com falha, "Novos · 0" diria que não há pedido esperando.
        if (ordersReady) {
            item(key = "queue-header") {
                OrdersSectionHeader(
                    newCount = board.newCount,
                    showClosedToday = showClosedToday,
                    onToggleClosedToday = { showClosedToday = !showClosedToday },
                )
            }
        }

        if (board.forgotten.isNotEmpty() && ordersReady) {
            item(key = "forgotten") {
                val quantos = board.forgotten.size
                PedidosActionBanner(
                    text = if (quantos == 1) "1 pedido de outro dia continua aberto." else "$quantos pedidos de outro dia continuam abertos.",
                    actionLabel = textoDosEsquecidos(board.forgotten),
                    onClick = { if (!host.busy) encerrarAntigos = true },
                )
            }
        }

        if (readFailed) {
            item(key = "read-error") {
                OrdersReadErrorCard(
                    onRetry = {
                        readFailed = false
                        readRetry += 1
                    },
                )
            }
        } else if (!ordersReady) {
            // Carregando: nada a mostrar ainda (não confundir com "nenhum pedido").
        } else if (board.queue.isEmpty()) {
            item(key = "empty-queue") {
                EmptyOrdersCard()
            }
        } else {
            items(
                items = board.queue,
                key = { it.order.id },
                contentType = { it.order.status.name },
            ) { entry ->
                val order = entry.order
                OrderCardItem(
                    order = order,
                    orderStore = orderStore,
                    nowEpochMs = nowEpochMs,
                    zone = zone,
                    busy = host.busy,
                    mandarAoAceitar = mandarAoAceitar,
                    outroAberto = outrosAbertos[order.id],
                    temRecado = order.id in pedidosComRecado,
                    onOpenSheet = { selectedOrderId = order.id },
                    onAccept = {
                        // O pedido aceito desce e o seguinte sobe para o mesmo lugar: o segundo toque da pressa não pode aceitar quem ninguém leu.
                        // E o que acabou de chegar empurra a fila: o dedo que descia em outro cartão cairia no "Aceitar" dele.
                        val agora = SystemClock.elapsedRealtime()
                        if (!toqueRepetido(agora, aceitouEm) && !toqueRepetido(agora, apareceuEm[order.id])) host.execute {
                            // Girar no meio não pode deixar o pedido aceito sem a cozinha receber: grava e manda até o fim.
                            val result = finishDespiteRotation {
                                val moved = orderStore.moveStatus(
                                    orderId = order.id,
                                    to = OrderStatus.ACCEPTED,
                                    now = pedidosNowEpochMs(),
                                    cancelReason = null,
                                )
                                if (moved is StatusChangeResult.Moved && mandarAoAceitar) mandarParaCozinha(context, db, orderStore, order.id, zone)
                                moved
                            }
                            when (result) {
                                is StatusChangeResult.Moved -> {
                                    aceitouEm = SystemClock.elapsedRealtime()
                                    statusMovedMessage(result.order.orderNumber, OrderStatus.ACCEPTED)
                                }
                                is StatusChangeResult.Unchanged -> ""
                                StatusChangeResult.NotFound,
                                is StatusChangeResult.NotAllowed ->
                                    throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
                            }
                        }
                    },
                    onReject = {
                        rejectCandidateId = order.id
                        rejectCandidateNumber = order.orderNumber
                    },
                    onNotifyCustomer = {
                        host.execute {
                            val full = orderStore.order(order.id)
                                ?: throw FeedbackNotice(ORDER_ALREADY_CHANGED_MESSAGE)
                            val withEmojis = readOrderMessagesUseEmojis(db)
                            val result = notifyCustomerDetailed(
                                context = context,
                                db = db,
                                order = full,
                                withEmojis = withEmojis,
                            )
                            when {
                                result.outcome == NotifyOutcome.WHATSAPP_MISSING ->
                                    throw FeedbackNotice(WHATSAPP_BUSINESS_MISSING_MESSAGE)
                                result.echoRecordFailed ->
                                    throw FeedbackNotice(ECHO_RECORD_FAILED_WARNING)
                                else -> ""
                            }
                        }
                    },
                )
            }
        }

        if (faixaDoTopo?.doPrazo != true) faixaDoTeste()

        if (availableUpdate != null) {
            item(key = "update-available") {
                PedidosActionBanner(
                    text = UPDATE_BANNER_TITLE,
                    actionLabel = "Ver",
                    onClick = { host.navigate(Destination.InstalacaoItem(InstallItem.ATUALIZACOES)) },
                )
            }
        }

        if (showClosedToday && ordersReady) {
            item(key = "closed-header") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Encerrados hoje · ${board.closedToday.size}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .semantics { heading() },
                    )
                    board.taxas?.let { Text("Hoje: $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            if (board.closedToday.isEmpty()) {
                item(key = "empty-closed") {
                    Text(
                        text = "Nenhum pedido encerrado hoje.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(
                    items = board.closedToday,
                    key = { "closed-${it.order.id}" },
                    contentType = { it.order.status.name },
                ) { entry ->
                    val order = entry.order
                    OrderCardItem(
                        order = order,
                        orderStore = orderStore,
                        nowEpochMs = nowEpochMs,
                        zone = zone,
                        busy = host.busy,
                        mandarAoAceitar = false,
                        outroAberto = null,
                        onOpenSheet = { selectedOrderId = order.id },
                        onAccept = {},
                        onReject = {},
                        onNotifyCustomer = {},
                    )
                }
            }
        }

        val passado = ultimoDia
        if (passado != null && ordersReady) {
            item(key = "ultimo-dia") {
                LinhaDoUltimoDia(ultimoDiaModel(passado, nowEpochMs, zone), onVer = { diaAberto = passado.dia.toString() })
            }
        }
    }

    val diaNaFolha = ultimoDia
    if (diaNaFolha != null && diaNaFolha.dia.toString() == diaAberto) {
        FolhaDoUltimoDia(
            model = ultimoDiaModel(diaNaFolha, nowEpochMs, zone),
            pedidos = diaNaFolha.pedidos,
            onFechar = { diaAberto = null },
        ) { order ->
            OrderCardItem(
                order = order,
                orderStore = orderStore,
                nowEpochMs = nowEpochMs,
                zone = zone,
                busy = host.busy,
                mandarAoAceitar = false,
                outroAberto = null,
                onOpenSheet = { selectedOrderId = order.id },
                onAccept = {},
                onReject = {},
                onNotifyCustomer = null,
            )
        }
    }

    if (zoneLoaded) selectedOrderId?.let { orderId ->
        LaunchedEffect(orderId) { PedidoVisto.ver(context, orderId) }
        val liveOrder = remember(orders, orderId) { orders.find { it.id == orderId } }
        OrderDetailSheet(
            db = db,
            host = host,
            orderId = orderId,
            liveOrder = liveOrder,
            nowEpochMs = nowEpochMs,
            zone = zone,
            mandarAoAceitar = mandarAoAceitar,
            onDismiss = { selectedOrderId = null },
            outroAberto = outrosAbertos[orderId],
            temRecadoInicial = orderId in pedidosComRecado,
        )
    }

    rejectCandidateId?.let { candidateId ->
        DialogoDaRecusa(
            titulo = "Recusar o pedido #$rejectCandidateNumber?",
            pickup = orders.firstOrNull { it.id == candidateId }?.isPickup == true,
            habilitado = !host.busy,
            onEscolher = { motivo ->
                if (rejectCandidateId != null && !host.busy) {
                    rejectCandidateId = null
                    host.execute { finishDespiteRotation { cancelarPedido(context, db, candidateId, motivo, semMotivo = REJECT_CANCEL_REASON) } }
                }
            },
            onVoltar = { rejectCandidateId = null },
        )
    }

    if (encerrarAntigos && board.forgotten.isNotEmpty()) {
        val antigos = board.forgotten
        DialogoOpcoesCasa(
            titulo = (if (antigos.size == 1) "O pedido #${antigos.single().orderNumber}" else "Os ${antigos.size} pedidos") + " ${textoDosEsquecidos(antigos).replaceFirstChar { it.lowercase() }}?",
            descricao = "A venda já está no dia em que você aceitou. Se algum não saiu, cancele no próprio pedido.",
            opcoes = listOf(
                OpcaoDialogoCasa(if (antigos.size == 1) "Sim, ${textoDosEsquecidos(antigos).replaceFirstChar { it.lowercase() }}" else "Sim, todos", preenchido = true) {
                    encerrarAntigos = false
                    if (!host.busy) host.execute {
                        val ficaram = finishDespiteRotation { antigos.filterNot { encerrarComoEntregue(orderStore, it.id) } }
                        when {
                            ficaram.isNotEmpty() -> throw FeedbackNotice("Não deu para encerrar ${ficaram.joinToString { "#${it.orderNumber}" }}. Abra o pedido para ver.")
                            antigos.size == 1 -> "Pedido antigo encerrado."
                            else -> "${antigos.size} pedidos antigos encerrados."
                        }
                    }
                },
            ),
            habilitado = !host.busy,
            onCancelar = { encerrarAntigos = false },
            voltar = "Voltar",
        )
    }

    // A pausa que vence com a janela aberta a fecha: trocar os botões no lugar faria "Voltar a receber" virar "Só hoje, até as 6h".
    val janelaValida = showCloseDialog && janelaDaPausa == (estadoCasa?.situacao == SituacaoNaTela.PAUSADA)
    if (janelaValida && janelaDaPausa) {
        DialogoOpcoesCasa(
            titulo = "Pedidos pausados",
            descricao = "O robô não está recebendo pedidos.",
            opcoes = listOf(
                OpcaoDialogoCasa("Voltar a receber", preenchido = true) {
                    showCloseDialog = false
                    voltarAReceber()
                },
                OpcaoDialogoCasa("Fechar só hoje, até as 6h", preenchido = false) { fecharCasa(soHoje = true) },
                OpcaoDialogoCasa("Fechar até eu abrir", preenchido = false) { fecharCasa(soHoje = false) },
                OpcaoDialogoCasa("Escolher o dia da volta", preenchido = false) {
                    showCloseDialog = false
                    showReturnDayDialog = true
                },
            ),
            habilitado = !host.busy,
            onCancelar = { showCloseDialog = false },
        )
    } else if (janelaValida) {
        DialogoOpcoesCasa(
            titulo = "Fechar a casa?",
            descricao = "O robô para de receber pedidos.",
            opcoes = listOf(
                OpcaoDialogoCasa("Só hoje, até as 6h", preenchido = true) { fecharCasa(soHoje = true) },
                OpcaoDialogoCasa("Até eu abrir", preenchido = false) { fecharCasa(soHoje = false) },
                OpcaoDialogoCasa("Escolher o dia da volta", preenchido = false) {
                    showCloseDialog = false
                    showReturnDayDialog = true
                },
            ),
            habilitado = !host.busy,
            onCancelar = { showCloseDialog = false },
        )
    }

    if (showReturnDayDialog) {
        val pronto = guardadoOrNull as? Guardado.Pronto
        val hojeCasa = diaDaCasa(Instant.ofEpochMilli(nowEpochMs), casaZone)
        val dias = if (pronto != null) diasParaVolta(pronto.cardapio.cardapios, pronto.turnos, hojeCasa) else emptyList()
        DialogoDiaDaVolta(
            dias = dias,
            habilitado = !host.busy,
            onEscolher = ::fecharCasaComVolta,
            onCancelar = { showReturnDayDialog = false },
        )
    }

    if (showPauseDialog) {
        DialogoOpcoesCasa(
            titulo = "Pausar pedidos",
            descricao = "Quem já está montando recebe o aviso ao confirmar.",
            opcoes = listOf(
                OpcaoDialogoCasa("30 minutos", preenchido = true) { pausarPedidos(30) },
                OpcaoDialogoCasa("1 hora", preenchido = false) { pausarPedidos(60) },
                OpcaoDialogoCasa("Até eu voltar", preenchido = false) { pausarPedidos(null) },
            ),
            habilitado = !host.busy,
            onCancelar = { showPauseDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusChipsRow(
    robotStatus: RobotStatus?,
    estadoCasa: EstadoNaTela?,
    zone: ZoneId,
    nowEpochMs: Long,
    busy: Boolean,
    onRobotClick: () -> Unit,
    onHouseClick: () -> Unit,
) {
    val robotActive = robotStatus?.isActive == true
    val hourlyResumeAt = if (robotActive) null else robotStatus?.activeHourlyLimitResumeAt(nowEpochMs)
    val robotLabel = when {
        robotActive -> "Robô atendendo"
        hourlyResumeAt != null -> "Robô volta às ${hora(Instant.ofEpochMilli(hourlyResumeAt), zone)}"
        else -> "Robô parado"
    }
    val robotDotColor = when {
        robotActive -> BarberColors.Ok
        hourlyResumeAt != null -> BarberColors.WaitingDot
        else -> MaterialTheme.colorScheme.error
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            onClick = onRobotClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(robotDotColor),
                )
                Text(
                    text = robotLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        if (estadoCasa != null) {
            val (houseBg, houseDot, houseTextColor) = when (estadoCasa.situacao) {
                SituacaoNaTela.ABERTA -> Triple(
                    MaterialTheme.colorScheme.tertiaryContainer,
                    BarberColors.OkText,
                    BarberColors.OkText,
                )
                SituacaoNaTela.PAUSADA -> Triple(
                    BarberColors.WaitingCard,
                    BarberColors.WaitingDot,
                    BarberColors.WaitingTitle,
                )
                SituacaoNaTela.FECHADA_PELA_CASA,
                SituacaoNaTela.CARDAPIO_FECHADO,
                SituacaoNaTela.CARDAPIO_ESTRAGADO -> Triple(
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.error,
                    MaterialTheme.colorScheme.onErrorContainer,
                )
                SituacaoNaTela.FORA_DO_HORARIO,
                SituacaoNaTela.SEM_CARDAPIO -> Triple(
                    MaterialTheme.colorScheme.surfaceVariant,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val podeTocar = estadoCasa.situacao != SituacaoNaTela.SEM_CARDAPIO &&
                estadoCasa.situacao != SituacaoNaTela.CARDAPIO_ESTRAGADO
            val acaoLeitor = when (estadoCasa.situacao) {
                SituacaoNaTela.ABERTA,
                SituacaoNaTela.FORA_DO_HORARIO -> "Toque para fechar a casa"
                SituacaoNaTela.PAUSADA -> "Toque para voltar a receber ou fechar a casa"
                SituacaoNaTela.FECHADA_PELA_CASA -> "Toque para abrir a casa"
                SituacaoNaTela.CARDAPIO_FECHADO -> estadoCasa.cardapioFechadoNome?.let { "Toque para abrir $it" }
                    ?: "Toque para escolher qual cardápio abrir"
                SituacaoNaTela.SEM_CARDAPIO,
                SituacaoNaTela.CARDAPIO_ESTRAGADO -> null
            }

            Surface(
                onClick = onHouseClick,
                enabled = !busy && podeTocar,
                shape = CircleShape,
                color = houseBg,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .then(
                        if (acaoLeitor != null) {
                            Modifier.semantics { stateDescription = acaoLeitor }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(houseDot),
                    )
                    Text(
                        text = estadoCasa.botao,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = houseTextColor,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CasaStatusCard(
    estado: EstadoNaTela,
    busy: Boolean,
    onPausar: () -> Unit,
    atraso: Int,
    onAtrasar: (Int) -> Unit,
    onPrazoNormal: () -> Unit,
    onVoltar: () -> Unit,
    onAbrir: () -> Unit,
    onCardapioFechado: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    val empilhar = LocalDensity.current.fontScale > 1.5f
    val containerColor = when (estado.situacao) {
        SituacaoNaTela.PAUSADA -> BarberColors.WaitingCard
        SituacaoNaTela.CARDAPIO_ESTRAGADO -> cores.errorContainer
        else -> cores.surface
    }
    val borderColor = when (estado.situacao) {
        SituacaoNaTela.PAUSADA -> BarberColors.WaitingBorder
        SituacaoNaTela.CARDAPIO_ESTRAGADO -> cores.error
        else -> cores.outlineVariant
    }
    val titleColor = when (estado.situacao) {
        SituacaoNaTela.PAUSADA -> BarberColors.WaitingTitle
        SituacaoNaTela.CARDAPIO_ESTRAGADO -> cores.onErrorContainer
        else -> cores.onSurface
    }
    val semRecebimento = estado.prazos.startsWith("Nem entrega")
    val detailColor = when {
        estado.situacao == SituacaoNaTela.CARDAPIO_ESTRAGADO -> cores.onErrorContainer
        estado.situacao == SituacaoNaTela.PAUSADA -> BarberColors.WaitingHelp
        semRecebimento -> cores.error
        else -> cores.onSurfaceVariant
    }
    val temAcao = estado.situacao in setOf(
        SituacaoNaTela.ABERTA,
        SituacaoNaTela.PAUSADA,
        SituacaoNaTela.FECHADA_PELA_CASA,
        SituacaoNaTela.CARDAPIO_FECHADO,
    )

    val blocoTexto: @Composable () -> Unit = {
        Column(
            modifier = if (estado.situacao != SituacaoNaTela.ABERTA && temAcao && !empilhar) Modifier.padding(end = 12.dp) else Modifier,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = estado.titulo,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = titleColor,
            )
            Text(
                text = estado.prazos,
                style = MaterialTheme.typography.bodySmall,
                color = detailColor,
            )
        }
    }

    val botaoAcao: @Composable () -> Unit = {
        when (estado.situacao) {
            SituacaoNaTela.ABERTA -> OutlinedButton(
                onClick = onPausar,
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, cores.outline),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = cores.onSurface),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .then(if (empilhar) Modifier.fillMaxWidth() else Modifier),
            ) {
                Text(
                    text = "Pausar",
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                )
            }
            SituacaoNaTela.PAUSADA,
            SituacaoNaTela.FECHADA_PELA_CASA,
            SituacaoNaTela.CARDAPIO_FECHADO -> Button(
                onClick = when (estado.situacao) {
                    SituacaoNaTela.PAUSADA -> onVoltar
                    SituacaoNaTela.CARDAPIO_FECHADO -> onCardapioFechado
                    else -> onAbrir
                },
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = cores.primary,
                    contentColor = cores.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .then(if (empilhar) Modifier.fillMaxWidth() else Modifier),
            ) {
                Text(
                    text = when (estado.situacao) {
                        SituacaoNaTela.PAUSADA -> "Voltar a receber"
                        SituacaoNaTela.CARDAPIO_FECHADO -> estado.cardapioFechadoNome?.let { "Abrir $it" }
                            ?: "Escolher qual abrir"
                        else -> "Abrir a casa"
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    textAlign = TextAlign.Center,
                )
            }
            else -> Unit
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
        // Aberta: o texto usa a largura toda e "Pausar" fica na linha dos minutos. O cartão mais baixo deixa o "Aceitar" do pedido novo à vista.
        val aberta = estado.situacao == SituacaoNaTela.ABERTA && !empilhar
        if (!temAcao || aberta) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                blocoTexto()
            }
        } else if (empilhar) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                blocoTexto()
                botaoAcao()
            }
        } else {
            AoLadoOuEmbaixo(
                principal = blocoTexto,
                lateral = botaoAcao,
                vaoEmbaixo = 10.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        if (aberta || (estado.situacao == SituacaoNaTela.ABERTA && !semRecebimento)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!semRecebimento && atraso < RestauranteEntity.ATRASO_MAXIMO) {
                    BotaoDePrazo("+15 min", busy) { onAtrasar(15) }
                    BotaoDePrazo("+30 min", busy) { onAtrasar(30) }
                }
                if (aberta) botaoAcao()
                if (!semRecebimento && atraso > 0) BotaoDePrazo("Tirar os $atraso min a mais", busy, onPrazoNormal)
            }
        }
        }
    }
}

@Composable
private fun BotaoDePrazo(texto: String, busy: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = !busy,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        modifier = Modifier.heightIn(min = 48.dp),
    ) { Text(texto, style = MaterialTheme.typography.labelLarge) }
}

internal data class OpcaoDialogoCasa(
    val rotulo: String,
    val preenchido: Boolean,
    val onClick: () -> Unit,
)

/** Passa por "saiu" quando ainda não saiu. `false`: o pedido mudou por outro caminho e não ficou entregue. */
private suspend fun encerrarComoEntregue(orderStore: OrderStore, id: String): Boolean {
    orderStore.moveStatus(id, OrderStatus.OUT_FOR_DELIVERY, pedidosNowEpochMs(), null)
    return when (orderStore.moveStatus(id, OrderStatus.DELIVERED, pedidosNowEpochMs(), null)) {
        is StatusChangeResult.Moved, is StatusChangeResult.Unchanged -> true
        StatusChangeResult.NotFound, is StatusChangeResult.NotAllowed -> false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DialogoOpcoesCasa(
    titulo: String,
    descricao: String,
    opcoes: List<OpcaoDialogoCasa>,
    habilitado: Boolean,
    onCancelar: () -> Unit,
    voltar: String = "Cancelar",
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = { if (habilitado) onCancelar() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = habilitado,
            dismissOnClickOutside = habilitado,
        ),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = cores.surface,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
            ) {
                Text(
                    text = titulo,
                    style = MaterialTheme.typography.titleLarge,
                    color = cores.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = descricao,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cores.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    opcoes.forEach { opcao ->
                        BotaoDialogoCasa(
                            rotulo = opcao.rotulo,
                            preenchido = opcao.preenchido,
                            comBorda = !opcao.preenchido,
                            habilitado = habilitado,
                            onClick = opcao.onClick,
                        )
                    }
                    BotaoDialogoCasa(
                        rotulo = voltar,
                        preenchido = false,
                        comBorda = false,
                        habilitado = habilitado,
                        onClick = onCancelar,
                    )
                }
            }
        }
    }
}

/** Lista rolável dos dias com horário para fechar a casa já marcando a volta; um toque fecha sem confirmar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DialogoDiaDaVolta(
    dias: List<LocalDate>,
    habilitado: Boolean,
    onEscolher: (LocalDate) -> Unit,
    onCancelar: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    BasicAlertDialog(
        onDismissRequest = { if (habilitado) onCancelar() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = habilitado,
            dismissOnClickOutside = habilitado,
        ),
    ) {
        Surface(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).widthIn(max = 560.dp).fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = cores.surface,
            shadowElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp)) {
                Text("Quando a casa volta?", style = MaterialTheme.typography.titleLarge, color = cores.onSurface, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(16.dp))
                if (dias.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    ) {
                        Text("Coloque os horários de atendimento para escolher o dia da volta.", style = MaterialTheme.typography.bodyMedium, color = cores.onSurfaceVariant)
                    }
                } else {
                    // weight(1f, fill = false) mantém título e Cancelar visíveis mesmo com 30 dias e letra grande.
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        dias.forEach { dia ->
                            BotaoDialogoCasa(diaEData(dia), preenchido = false, comBorda = true, habilitado = habilitado) { onEscolher(dia) }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                BotaoDialogoCasa("Cancelar", preenchido = false, comBorda = false, habilitado = habilitado, onClick = onCancelar)
            }
        }
    }
}

@Composable
private fun BotaoDialogoCasa(
    rotulo: String,
    preenchido: Boolean,
    comBorda: Boolean,
    habilitado: Boolean,
    onClick: () -> Unit,
) {
    val cores = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = habilitado,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        shape = CircleShape,
        color = when {
            !habilitado && preenchido -> cores.surfaceVariant
            preenchido -> cores.primary
            else -> cores.surface
        },
        contentColor = when {
            !habilitado -> cores.onSurfaceVariant
            preenchido -> cores.onPrimary
            comBorda -> cores.onSurface
            else -> cores.onSurfaceVariant
        },
        border = if (comBorda) BorderStroke(1.dp, cores.outlineVariant) else null,
        shadowElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = rotulo,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Aviso "ative o aparelho" da tela de Pedidos: quando o Android suporta o robô mas o aparelho ainda não foi ativado. */
internal data class ActivationBannerModel(
    val text: String,
    val actionLabel: String,
    /** O toque abre o "Enviar pelo WhatsApp" do código do aparelho (teste vencido) em vez de só abrir a Ativação. */
    val sharesDeviceCode: Boolean = false,
)

/** A faixa única do topo de Pedidos. [laranja] pede atenção; [doPrazo]: é a do teste ou plano terminando. */
internal data class FaixaDoTopo(
    val text: String,
    val actionLabel: String,
    val destino: Destination,
    val laranja: Boolean,
    val sharesDeviceCode: Boolean = false,
    val doPrazo: Boolean = false,
)

/**
 * A conta dos 30 s do serviço solto. Antes de completar, sair da tela recomeça (ninguém olhou); completa, só o
 * serviço de volta a desfaz.
 */
internal class ContaDoServicoSolto {
    private var desde: Long? = null
    private var completa by mutableStateOf(false)

    val soltoHaMs: Long get() = if (completa) SERVICO_SOLTO_ESPERA_MS else 0L

    /** A tela está olhando o serviço solto: quanto ainda falta esperar. */
    fun falta(agoraMs: Long): Long {
        if (completa) return 0L
        val inicio = desde ?: agoraMs.also { desde = it }
        return (inicio + SERVICO_SOLTO_ESPERA_MS - agoraMs).coerceAtLeast(0L)
    }

    fun completar() { completa = true }

    fun saiu() { if (!completa) desde = null }

    fun voltou() {
        desde = null
        completa = false
    }
}

/** Do processo, não da tela: trocar de aba não pode apagar uma faixa que já apareceu. */
private val contaDoServicoSolto = ContaDoServicoSolto()

/** Ligado pela dona (ou na pausa da hora, que volta sozinha) e com tudo no lugar, mas o celular soltou o serviço. */
internal fun servicoSolto(status: RobotStatus): Boolean =
    status.androidSupported && status.licensed && status.whatsappBusinessInstalled && status.operationalConsent &&
        status.notificationPermission && status.storeRegistered && !status.listenerConnected &&
        (!status.paused || status.hourlyLimitResumeAt != null)

/** Vale a primeira linha verdadeira, só ela. [soltoHaMs]: há quanto tempo, seguido, a tela vê o serviço solto. */
internal fun buildFaixaDoTopo(
    status: RobotStatus?,
    agoraMs: Long,
    faltaNaCasa: FaltaNaCasa?,
    soltoHaMs: Long,
    zone: ZoneId,
    playDistribution: Boolean = BuildConfig.PLAY_DISTRIBUTION,
): FaixaDoTopo? {
    if (status == null) return null
    val ativacao = Destination.InstalacaoItem(InstallItem.ATIVACAO)
    buildActivationBanner(status, zone, playDistribution)?.let {
        val acabou = status.trialExpired || status.paidExpired || status.expiredByUnconfirmedClock
        return FaixaDoTopo(it.text, it.actionLabel, ativacao, laranja = acabou, sharesDeviceCode = it.sharesDeviceCode)
    }
    faixaDoRoboParado(status, agoraMs, soltoHaMs)?.let { return it }
    if (faltaNaCasa != null && status.isActive) {
        return FaixaDoTopo(faltaNaCasa.aviso, "Resolver", faltaNaCasa.onde, laranja = false)
    }
    return buildTrialBanner(status, zone)?.takeIf { it.highlighted }
        ?.let { FaixaDoTopo(it.text, it.actionLabel, ativacao, laranja = true, doPrazo = true) }
}

private fun faixaDoRoboParado(status: RobotStatus, agoraMs: Long, soltoHaMs: Long): FaixaDoTopo? {
    if (!status.androidSupported || !status.licensed) return null
    fun parado(texto: String, botao: String = "Ligar", destino: Destination = Destination.RoboGuia, laranja: Boolean = true) =
        FaixaDoTopo(texto, botao, destino, laranja)
    val desligado = "O robô está desligado e não responde ninguém."
    // A pausa do limite da hora volta sozinha: a bolinha já diz a que horas.
    val desligadoMesmo = status.paused && status.hourlyLimitResumeAt == null
    return when {
        !status.whatsappBusinessInstalled ->
            parado("Falta o WhatsApp Business neste celular. O robô não responde ninguém.", "Resolver")
        !status.operationalConsent -> parado(desligado)
        !status.notificationPermission -> parado("O robô parou: falta liberar as notificações.", "Liberar")
        !status.storeRegistered ->
            parado("Falta o nome da casa. O robô não responde ninguém.", "Resolver", Destination.Tab(MainTab.ADEGA))
        desligadoMesmo && status.pausedForFailures ->
            parado("O robô parou por segurança. Confira as conversas e ligue de novo.")
        desligadoMesmo -> {
            val haQuanto = status.ownerTurnedOffAt?.let { agoraMs - it }
            parado(desligado, laranja = haQuanto == null || haQuanto !in 0 until DESLIGADO_PELA_DONA_MS)
        }
        servicoSolto(status) && soltoHaMs >= SERVICO_SOLTO_ESPERA_MS ->
            parado("O celular desligou o robô. Ele não responde ninguém.")
        else -> null
    }
}

/** Faixa de plano com prazo ATIVO na tela de Pedidos (teste sempre; plano pago só nos últimos 5 dias, em destaque). */
internal data class TrialBannerModel(val text: String, val actionLabel: String, val highlighted: Boolean)

internal fun buildTrialBanner(status: RobotStatus?, zone: ZoneId): TrialBannerModel? {
    if (status == null) return null
    val trialEnd = status.trialEndsAt
    if (trialEnd != null && !status.trialExpired) {
        return TrialBannerModel(
            text = trialBannerText(trialEnd, zone),
            actionLabel = "Ver",
            highlighted = status.trialEndingSoon,
        )
    }
    val paidEnd = status.paidEndsAt
    if (paidEnd != null && status.paidEndingSoon && !status.paidExpired) {
        return TrialBannerModel(
            text = paidBannerText(paidEnd, zone),
            actionLabel = "Ver",
            highlighted = true,
        )
    }
    return null
}

internal fun buildActivationBanner(
    status: RobotStatus?,
    zone: ZoneId = DEFAULT_STORE_ZONE,
    // Versão Play (app só de consumo): o banner não abre o "Enviar pelo WhatsApp"; leva à tela de Ativação.
    playDistribution: Boolean = BuildConfig.PLAY_DISTRIBUTION,
): ActivationBannerModel? =
    if (status != null && status.androidSupported && !status.licensed) {
        when {
            // Data em dúvida: "Ver" leva à Ativação, que tem o código do aparelho para copiar ou enviar.
            status.expiredByUnconfirmedClock -> ActivationBannerModel(
                text = clockDoubtText(status.trialExpired),
                actionLabel = "Ver",
            )
            status.trialExpired -> {
                // Teste vencido: nada foi apagado, só o robô parou. O botão é o que já existe, de enviar o código do aparelho.
                val canShare = status.deviceCode != null && !playDistribution
                ActivationBannerModel(
                    text = TRIAL_STOPPED_BANNER,
                    actionLabel = if (canShare) "Enviar meu código" else "Ativar",
                    sharesDeviceCode = canShare,
                )
            }
            status.paidExpired -> {
                // Plano pago vencido: mesma estrutura do fim do teste, com o dia em que terminou no fuso do negócio.
                val canShare = status.deviceCode != null && !playDistribution
                ActivationBannerModel(
                    text = paidStoppedBanner(status.paidEndsAt, zone),
                    actionLabel = if (canShare) "Enviar meu código" else "Ativar",
                    sharesDeviceCode = canShare,
                )
            }
            else -> ActivationBannerModel(
                text = "Ative o aparelho para o robô responder",
                actionLabel = "Ativar",
            )
        }
    } else {
        null
    }

@Composable
private fun PedidosActionBanner(
    text: String,
    actionLabel: String,
    onClick: () -> Unit,
    /** Em destaque (teste grátis terminando, avisos desligados): mesma paleta de "atenção" do resto do app. */
    highlighted: Boolean = false,
) {
    // Letra grande: lado a lado a frase fica tão estreita que parte palavra no meio e empurra os pedidos para baixo.
    val empilhar = LocalDensity.current.fontScale >= 1.3f
    val acao: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            text = actionLabel,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = if (highlighted) BarberColors.WaitingTitle else MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = modifier,
        )
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = if (highlighted) BarberColors.WaitingCard else MaterialTheme.colorScheme.primaryContainer,
        border = if (highlighted) BorderStroke(1.5.dp, BarberColors.WaitingBorder) else null,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            // Cor sozinha não basta para quem não a enxerga: o leitor de tela também diz que está em destaque.
            .semantics { if (highlighted) stateDescription = "Em destaque" },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (highlighted) BarberColors.WaitingDot else MaterialTheme.colorScheme.primary),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (highlighted) BarberColors.WaitingTitle else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (!empilhar) {
                    Spacer(Modifier.width(12.dp))
                    acao(Modifier)
                }
            }
            if (empilhar) acao(Modifier.fillMaxWidth())
        }
    }
}

/** Linha "avisos desligados" da tela de Pedidos: só com o robô atendendo e o aviso de pedido, de robô parado ou de cliente pedindo a casa desligado. */
internal data class AlertsOffLine(val text: String, val actionLabel: String)

internal fun buildAlertsOffLine(status: RobotStatus?): AlertsOffLine? {
    if (status == null || !status.isActive) return null
    return when (val alerts = status.effectiveAlertsState) {
        RobotAlertsState.Enabled -> null
        RobotAlertsState.StopAlertsOff -> AlertsOffLine(ALERTS_OFF_TEXT, "Ligar avisos")
        is RobotAlertsState.ChannelsOff ->
            alerts.channelNames.filter { it != BlindWindowNotice.CHANNEL_NAME }.takeIf { it.isNotEmpty() }
                ?.let { AlertsOffLine(blockedAlertsText(it), "Ligar avisos") }
    }
}

@Composable
private fun NumeroDoCaixa(rotulo: String, valor: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = rotulo, style = MaterialTheme.typography.labelSmall, color = BarberColors.DarkCardLabel)
        Text(text = valor, style = estiloDoNumeroDoCaixa(), color = Color.White)
    }
}

@Composable
private fun estiloDoNumeroDoCaixa() = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, lineHeight = 26.sp)

/** Faixa baixa de propósito: ela mora acima dos pedidos e não pode empurrar o pedido novo para fora do celular pequeno. */
@Composable
private fun CashierDarkCard(model: CashierCardModel) {
    var aberto by rememberSaveable { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BarberColors.DarkCard,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .clickable(role = Role.Button, onClickLabel = if (aberto) "Esconder como foi pago" else "Ver como foi pago") { aberto = !aberto }
                .fillMaxWidth()
                .semantics { stateDescription = if (aberto) "Aberto" else "Fechado" }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Lado a lado, letra grande cortava os últimos dígitos do que a casa vendeu.
                if (LocalDensity.current.fontScale > 1.15f) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        NumeroDoCaixa("PEDIDOS HOJE", model.orderCount.toString())
                        NumeroDoCaixa("VENDIDO", model.totalText)
                    }
                } else {
                    NumeroDoCaixa("PEDIDOS HOJE", model.orderCount.toString(), Modifier.weight(PESO_DOS_PEDIDOS))
                    Spacer(Modifier.width(12.dp))
                    NumeroDoCaixa("VENDIDO", model.totalText, Modifier.weight(PESO_DO_VENDIDO))
                }
                Spacer(Modifier.width(12.dp))
                SetaDoCaixa(paraCima = aberto)
            }
            if (aberto) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(DarkCardDivider),
                )
                Text(text = model.breakdown, style = MaterialTheme.typography.bodySmall, color = BarberColors.DarkCardLabel)
            }
        }
    }
}

@Composable
private fun SetaDoCaixa(paraCima: Boolean) {
    Box(
        Modifier
            .size(16.dp)
            .drawBehind {
                val ponta = size.height * if (paraCima) 0.3f else 0.7f
                val base = size.height - ponta
                val meio = Offset(size.width / 2f, ponta)
                drawLine(BarberColors.DarkCardLabel, Offset(1.dp.toPx(), base), meio, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(BarberColors.DarkCardLabel, meio, Offset(size.width - 1.dp.toPx(), base), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            },
    )
}

@Composable
private fun OrdersSectionHeader(
    newCount: Int,
    showClosedToday: Boolean,
    onToggleClosedToday: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Novos · $newCount",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .widthIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClick = onToggleClosedToday)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (showClosedToday) "Só em andamento" else "Ver todos",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun OrdersReadErrorCard(onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = ORDERS_READ_FAILED_MESSAGE,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("Tentar de novo")
            }
        }
    }
}

internal const val ORDERS_READ_FAILED_MESSAGE = "Não foi possível carregar os pedidos."

@Composable
private fun EmptyOrdersCard() {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Nenhum pedido em andamento",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Quando chegar um pedido novo no WhatsApp, ele aparece aqui.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OrderCardItem(
    order: Order,
    orderStore: OrderStore,
    nowEpochMs: Long,
    zone: ZoneId,
    busy: Boolean,
    mandarAoAceitar: Boolean,
    outroAberto: Int?,
    temRecado: Boolean = false,
    onOpenSheet: () -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    /** `null` = cartão só para consulta, sem o botão de avisar. */
    onNotifyCustomer: (() -> Unit)?,
) {
    var loadedItems by remember(order.id) { mutableStateOf<List<OrderItem>>(emptyList()) }
    LaunchedEffect(order.id, order.status) {
        val full = withContext(Dispatchers.IO) {
            try {
                orderStore.order(order.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        if (full != null) {
            loadedItems = full.items
        }
    }
    val orderWithItems = remember(order, loadedItems) { OrderWithItems(order, loadedItems) }
    val card = remember(orderWithItems, nowEpochMs, zone, outroAberto) { orderCardModel(orderWithItems, nowEpochMs, zone, outroAberto) }

    if (order.status == OrderStatus.NEW) {
        NewOrderCard(
            card = card,
            busy = busy,
            mandarAoAceitar = mandarAoAceitar,
            temRecado = temRecado,
            onOpenSheet = onOpenSheet,
            onAccept = onAccept,
            onReject = onReject,
        )
    } else {
        CompactOrderCard(
            order = order,
            card = card,
            busy = busy,
            temRecado = temRecado,
            onOpenSheet = onOpenSheet,
            onNotifyCustomer = onNotifyCustomer,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewOrderCard(
    card: OrderCardModel,
    busy: Boolean,
    mandarAoAceitar: Boolean,
    temRecado: Boolean,
    onOpenSheet: () -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    val isNewCustomer = OrderBadge.NEW_CUSTOMER in card.badges
    val detailBadges = card.badges.filter { it != OrderBadge.NEW_CUSTOMER }
    val empilhar = LocalDensity.current.fontScale >= ESCALA_EMPILHAR_PEDIDO_NOVO

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Área clicável separada dos botões para não aninhar alvos de toque/semântica.
            // A altura daqui até o nome do cliente está copiada em fimDoTitulo (VistoPorEncosto): mudou aqui, mude lá.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onOpenSheet)
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = card.header,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = if (isNewCustomer && !empilhar) 8.dp else 0.dp),
                    )
                    if (isNewCustomer && !empilhar) {
                        SmallPillChip(
                            text = OrderBadge.NEW_CUSTOMER.text,
                            containerColor = SoftPinkBg,
                            contentColor = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Text(
                    text = card.customerName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (card.itemLines.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        card.itemLines.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                card.note?.let { CustomerNote(it) }
                card.promise?.let { OrderPromise(it, card.late) }

                if (card.addressLine.isNotBlank()) {
                    Text(
                        text = card.addressLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isNewCustomer && empilhar) {
                        SmallPillChip(
                            text = OrderBadge.NEW_CUSTOMER.text,
                            containerColor = SoftPinkBg,
                            contentColor = MaterialTheme.colorScheme.primary,
                        )
                    }
                    detailBadges.forEach { badge ->
                        val (bg, fg) = when (badge) {
                            OrderBadge.PICKUP -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary
                            OrderBadge.CHECK_ID,
                            OrderBadge.BOTTLE_EXCHANGE,
                            OrderBadge.OTHER_OPEN_ORDER,
                            OrderBadge.PIX_CHECK -> SoftWarningBg to SoftWarningText
                            OrderBadge.LOCATION -> PaymentChipBg to MaterialTheme.colorScheme.onSurfaceVariant
                            OrderBadge.NEW_CUSTOMER -> SoftPinkBg to MaterialTheme.colorScheme.primary
                        }
                        SmallPillChip(text = card.badgeText(badge), containerColor = bg, contentColor = fg)
                    }
                    if (card.paymentChip.isNotBlank()) {
                        SmallPillChip(
                            text = card.paymentChip,
                            containerColor = PaymentChipBg,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (temRecado) OrderMessageNotice(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))

            val density = LocalDensity.current
            val botaoRecusar: @Composable (Modifier) -> Unit = { mod ->
                OutlinedButton(
                    onClick = onReject,
                    enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = mod.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Recusar",
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        maxLines = if (empilhar) Int.MAX_VALUE else 1,
                        softWrap = empilhar,
                    )
                }
            }
            val botaoAceitar: @Composable (Modifier) -> Unit = { mod ->
                Button(
                    onClick = onAccept,
                    enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = mod.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = rotuloDeAceitar(mandarAoAceitar),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        textAlign = TextAlign.Center,
                        maxLines = if (empilhar || mandarAoAceitar) Int.MAX_VALUE else 1,
                        softWrap = empilhar || mandarAoAceitar,
                    )
                }
            }

            val measurer = rememberTextMeasurer()
            val estiloTotal = MaterialTheme.typography.titleLarge
            val estiloRecusar = MaterialTheme.typography.labelLarge
            val estiloAceitar = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
            val rotuloAceitar = rotuloDeAceitar(mandarAoAceitar)

            if (empilhar) {
                // Letra grande: total na linha de cima e botões abaixo. Até 1,5x ficam lado a lado se couberem; acima disso empilham sempre.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = card.totalText,
                        style = estiloTotal,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val meiaLargura = (maxWidth - 8.dp) / 2
                        val precisaRecusar = with(density) { measurer.measure("Recusar", estiloRecusar).size.width.toDp() } + 30.dp
                        val precisaAceitar = with(density) { measurer.measure(rotuloAceitar, estiloAceitar).size.width.toDp() } + 34.dp
                        if (density.fontScale > 1.5f || precisaRecusar > meiaLargura || precisaAceitar > meiaLargura) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                botaoAceitar(Modifier.fillMaxWidth())
                                botaoRecusar(Modifier.fillMaxWidth())
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                botaoRecusar(Modifier.weight(1f))
                                botaoAceitar(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else if (mandarAoAceitar) {
                // Como na tela aprovada: o total em cima e os dois botões embaixo, que o nome comprido não cabe ao lado do preço.
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(card.totalText, style = estiloTotal, color = MaterialTheme.colorScheme.onSurface)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        botaoRecusar(Modifier)
                        botaoAceitar(Modifier.weight(1f))
                    }
                }
            } else {
                // Tela estreita ou total alto: se os três não couberem inteiros lado a lado, o total sobe e os botões dividem a largura.
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                ) {
                    val precisaTotal = with(density) { measurer.measure(card.totalText, estiloTotal).size.width.toDp() }
                    val precisaRecusar = with(density) { measurer.measure("Recusar", estiloRecusar).size.width.toDp() } + 30.dp
                    val precisaAceitar = with(density) { measurer.measure(rotuloAceitar, estiloAceitar).size.width.toDp() } + 34.dp
                    if (precisaTotal + 8.dp + precisaRecusar + 8.dp + precisaAceitar <= maxWidth) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = card.totalText,
                                style = estiloTotal,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Spacer(Modifier.width(8.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                botaoRecusar(Modifier)
                                botaoAceitar(Modifier)
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = card.totalText,
                                style = estiloTotal,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                botaoRecusar(Modifier.weight(1f))
                                botaoAceitar(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactOrderCard(
    order: Order,
    card: OrderCardModel,
    busy: Boolean,
    temRecado: Boolean,
    onOpenSheet: () -> Unit,
    onNotifyCustomer: (() -> Unit)?,
) {
    val showNotifyButton = onNotifyCustomer != null && OrderAction.NOTIFY_CUSTOMER in card.actions
    val headerColor = when (order.status) {
        OrderStatus.ACCEPTED -> MaterialTheme.colorScheme.primary
        OrderStatus.OUT_FOR_DELIVERY -> BarberColors.Ok
        OrderStatus.DELIVERED -> BarberColors.OkText
        OrderStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
        OrderStatus.NEW -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusHeader = "${card.header.substringBefore(" · há ")} · ${card.statusLabel}"
    // Separado dos itens: uma marmita bem montada ocupa as duas linhas, e a casa não pode perder de vista a retirada nem o pagamento.
    val itens = remember(card.itemLines) { card.itemLines.joinToString(" · ") }
    val comoSai = listOfNotNull("Retirada na casa".takeIf { order.isPickup }, card.paymentChip.takeIf { it.isNotBlank() }).joinToString(" · ")
    val conferir = if (order.status.isOpen) card.badges.filter { it == OrderBadge.CHECK_ID || it == OrderBadge.PIX_CHECK || it == OrderBadge.OTHER_OPEN_ORDER || (it == OrderBadge.LOCATION && !order.isPickup) } else emptyList()

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onOpenSheet)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = 16.dp,
                        bottom = if (showNotifyButton || temRecado) 12.dp else 16.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = statusHeader,
                    style = MaterialTheme.typography.labelMedium.copy(
                        letterSpacing = 0.4.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = headerColor,
                )
                AoLadoOuEmbaixo(
                    principal = {
                        Text(
                            text = card.customerName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    },
                    lateral = {
                        Text(
                            text = card.totalText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    vaoEmbaixo = 2.dp,
                )
                if (itens.isNotBlank()) {
                    Text(
                        text = itens,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // O que o cliente mandou tirar fica fora da linha resumida de duas linhas para nunca sumir no corte.
                if (order.status.isOpen && card.trocas.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        card.trocas.forEach { troca ->
                            SmallPillChip(text = troca, containerColor = SoftWarningBg, contentColor = SoftWarningText)
                        }
                    }
                }
                if (comoSai.isNotBlank()) {
                    Text(text = comoSai, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                }
                if (conferir.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        conferir.forEach {
                            val (bg, fg) = if (it == OrderBadge.LOCATION) PaymentChipBg to MaterialTheme.colorScheme.onSurfaceVariant else SoftWarningBg to SoftWarningText
                            SmallPillChip(text = card.badgeText(it), containerColor = bg, contentColor = fg)
                        }
                    }
                }
                if (order.status.isOpen) card.note?.let { CustomerNote(it) }
                card.promise?.let { OrderPromise(it, card.late) }
            }

            if (temRecado) OrderMessageNotice(Modifier.padding(start = 16.dp, end = 16.dp, bottom = if (showNotifyButton) 10.dp else 14.dp))

            if (showNotifyButton) {
                Button(
                    onClick = { onNotifyCustomer?.invoke() },
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SoftPinkBg,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = "Avisar cliente no WhatsApp",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** O que o cliente escreveu, no verde da casa, do jeito da tela aprovada. */
@Composable
internal fun CustomerNote(note: String) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("Observação do cliente", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(note, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

/** Aviso de recado sem resposta no pedido: usa a paleta de atenção do tema e quebra linha em tela estreita. */
@Composable
internal fun OrderMessageNotice(modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(12.dp), color = BarberColors.WaitingCard, border = BorderStroke(1.dp, BarberColors.WaitingBorder), modifier = modifier.fillMaxWidth()) {
        Text(ORDER_MESSAGE_NOTICE, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = BarberColors.WaitingTitle, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
    }
}

@Composable
internal fun OrderPromise(text: String, late: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(fontWeight = if (late) FontWeight.Bold else FontWeight.Medium),
        color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SmallPillChip(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 0.4.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

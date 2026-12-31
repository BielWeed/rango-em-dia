package com.barberflow.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import com.barberflow.app.LocalStoreZoneLoaded
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.contatos.ContatosFonte
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.ClientesTela
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.shell.Destination
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Before
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * O que a tela Clientes inteira precisa para ser montada em teste: o banco de verdade, os dados relidos depois de cada
 * gravação como o aplicativo faz, o elenco inventado do desenho e a hora fixa (09:10 de 20/12/2026 em São Paulo).
 */
abstract class ClientesTelaHarness : ClientesSheetHarness() {
    internal var dados by mutableStateOf<AppData?>(null)
    protected var robo by mutableStateOf<RobotStatus?>(robotLigado())
    protected val avisosDoTopo = CopyOnWriteArrayList<String>()
    protected val destinos = CopyOnWriteArrayList<Destination>()
    protected var escopoTela = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Liga o que o host de verdade faz quando já há outra gravação em andamento: o bloco é jogado fora em silêncio. */
    protected var descartaBlocos = false

    /** Usa o [operationalExecute] do aplicativo no lugar do host de mentira: vale a trava de verdade contra o segundo toque. */
    protected var hostDeVerdade = false
    private val gravacaoEmAndamento = AtomicBoolean(false)

    /** O pedido "abrir em Com você" que a navegação guarda ([com.barberflow.app.ui.shell.AppNavigationState.clientesComVoce]). A tela o atende UMA vez e avisa; o aplicativo então apaga o pedido, como aqui. */
    protected var pedidoComVoce by mutableStateOf(false)
    protected val pedidosAtendidos = AtomicInteger()

    /** Cada aviso do celular tocado soma um: a tela fecha o que estiver aberto por cima da lista. */
    protected var avisosTocados by mutableStateOf(0)

    /** A agenda do celular de mentira (T11 a T14). Nula: a tela usa a de verdade, que sem permissão nada lê. */
    internal var fonteDeContatos: ContatosFonte? = null
    internal var aoTentarDeNovo: () -> Unit = {}

    /** A leitura das conversas falhou (02d): o app passa `conversationsFailed` e a tela mostra só o erro com "Tentar de novo". */
    protected var conversasFalharam = false

    /** Quantas vezes alguém pediu ao host para abrir Clientes em "Com você". */
    protected var pedidosAoHost = 0

    /** Tirar e pôr a tela de volta é o que a troca de aba faz: a tela sai da composição e entra de novo (uma "volta à tela"). */
    protected var telaVisivel by mutableStateOf(true)

    /** Se o fuso horário da loja já foi lido do banco (`LocalStoreZoneLoaded`). Falso: sem hora nem dia local. */
    protected var fusoCarregado by mutableStateOf(true)

    /** O relógio da faixa Desfazer: o `delay` de verdade não anda com o Looper do Robolectric, então o teste que precisa do tempo troca por um portão. */
    protected var relogioDaFaixa: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }

    @Before
    fun abreTela() {
        escopoTela = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        robo = robotLigado()
        dados = null
        descartaBlocos = false
        pedidoComVoce = false
        pedidosAtendidos.set(0)
        avisosTocados = 0
        fonteDeContatos = null
        aoTentarDeNovo = {}
        conversasFalharam = false
        pedidosAoHost = 0
        telaVisivel = true
        fusoCarregado = true
        relogioDaFaixa = { kotlinx.coroutines.delay(it) }
    }

    @After
    fun fechaTela() {
        escopoTela.cancel()
    }

    protected fun robotLigado() = RobotStatus(
        licensed = true, notificationPermission = true, listenerConnected = true, operationalConsent = true, paused = false,
    )

    internal fun lerDados(carregado: Boolean = true) = runBlocking {
        AppData(
            clients = db.dao().clients().first(),
            messagingBindings = db.dao().messagingBindings().first(),
            botSettings = null,
            zone = zone,
            clientsLoaded = carregado,
            messagingBindingsLoaded = carregado,
            conversations = db.dao().conversations().first(),
            conversationsFailed = conversasFalharam,
        )
    }

    internal fun hostTela() = ScreenHost(
        busy = ocupado,
        execute = { bloco ->
            if (hostDeVerdade) {
                operationalExecute(
                    scope = CoroutineScope(escopoTela.coroutineContext + Dispatchers.Main),
                    onBusyChange = { ocupado = it },
                    onFeedback = { texto, tipo ->
                        if (tipo == FeedbackKind.SUCCESS) mensagens += texto else avisosDoTopo += texto
                        dados = lerDados()
                    },
                    inFlight = gravacaoEmAndamento,
                )(bloco)
            } else if (!descartaBlocos) {
                val assumiuOcupado = !ocupado
                if (assumiuOcupado) ocupado = true
                escopoTela.launch {
                    try {
                        runCatching { bloco() }
                            .onSuccess { mensagens += it }
                            .onFailure { avisosDoTopo += it.message.orEmpty() }
                        val novos = lerDados()
                        withContext(Dispatchers.Main) { dados = novos }
                    } finally {
                        if (assumiuOcupado) withContext(NonCancellable + Dispatchers.Main) { ocupado = false }
                    }
                }
            }
        },
        navigate = { destinos += it },
        openClientesComVoce = { pedidosAoHost += 1 },
    )

    protected fun abrirTela(escala: Float? = null, carregado: Boolean = true) {
        dados = lerDados(carregado)
        mostrar(fontScale = escala) {
            val atuais = dados
            CompositionLocalProvider(LocalStoreZoneLoaded provides fusoCarregado) {
                if (atuais != null && telaVisivel) {
                    ClientesTela(
                        db = db, data = atuais, host = hostTela(), robot = robo, esperarAviso = { relogioDaFaixa(it) },
                        abrirComVoce = pedidoComVoce, dismissOverlaysSeq = avisosTocados,
                        onComVoceAtendido = { pedidosAtendidos.incrementAndGet(); pedidoComVoce = false },
                        fonteDeContatos = fonteDeContatos,
                        onTentarDeNovo = { aoTentarDeNovo() },
                    )
                }
            }
        }
    }

    // ---- O elenco do desenho (tela 01), em escala menor ------------------------------------------------------------------

    // A data "Pedido 28 nov" da lista é o `lastOrderAt` que o robô grava no cliente (e semearElenco grava também a linha do pedido).
    protected val andre = cliente("André Souza", "(34) 99811-2020", ultimoPedido = at("10:00", "2026-11-28"))
    protected val bruno = cliente("Bruno Lima", "(34) 99702-3344", ultimoPedido = at("10:00", "2026-12-03"))
    protected val renato = cliente("Renato Dias", "(34) 99671-4402")
    protected val rodrigo = cliente("Rodrigo Alves", "(34) 99258-6610", ultimoPedido = at("10:00", "2026-10-14"))

    protected val conversaAndre = conversa("a1", "André Souza", andre, lastSeenAt = at("09:00"))
    protected val conversaBruno = conversa("b1", "Bruno Lima", bruno, paused = true, pausedAt = at("08:58"), lastSeenAt = at("08:58"))
    protected val conversaRenato = conversa("r1", "Renato Dias", renato, paused = true, pausedAt = 0L, lastSeenAt = at("08:20"))
    protected val conversaRodrigo = conversa("g1", "Rodrigo Alves", rodrigo, paused = true, blocked = true, lastSeenAt = at("08:00"))
    protected val estranho = conversa("e1", "+55 34 99877-1203", null, lastSeenAt = at("09:05"))
    protected val estranhoDeOntem = conversa("e2", "+55 34 99102-7744", null, lastSeenAt = at("08:00", "2026-12-19"))
    protected val thiago = conversa("t1", "Thiago", null, paused = true, pausedAt = at("08:40"), lastSeenAt = at("08:40"))
    protected val estranhoBloqueado = conversa("e3", "+55 34 98811-0022", null, paused = true, blocked = true, lastSeenAt = at("08:00", "2026-12-19"))

    protected fun semearElenco() = semear(
        clientes = listOf(andre, bruno, renato, rodrigo),
        conversas = listOf(conversaAndre, conversaBruno, conversaRenato, conversaRodrigo, estranho, estranhoDeOntem, thiago, estranhoBloqueado),
        pedidos = listOf(
            pedidoDe(andre.id, "10:00", "2026-11-28"), pedidoDe(bruno.id, "10:00", "2026-12-03"), pedidoDe(rodrigo.id, "10:00", "2026-10-14"),
        ),
    )

    /** Toca no cartão e espera passar a trava contra o segundo toque de um toque duplo. */
    protected fun abrirSemCadastro() {
        clicar(ClientesTextos.SEM_CADASTRO_TITULO)
        settle()
        assertNotNull("a página abriu", nodeWithDescriptionOrNull("Voltar"))
    }

    protected fun topo(texto: String): Float = nodeWithText(texto).boundsInRoot.top

    protected fun topoDaDescricao(descricao: String): Float = nodeWithDescription(descricao).boundsInRoot.top

    protected fun campoDeBusca(): SemanticsNode = allNodes().first {
        it.config.contains(SemanticsActions.SetText) &&
            it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(ClientesTextos.DESCRICAO_BUSCA)
    }

    protected fun buscar(valor: String) {
        check(campoDeBusca().config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(valor))) { "a busca recusou o texto" }
        settle()
    }

    protected fun filtroSelecionado(descricao: String): Boolean? =
        nodeWithDescription(descricao).config.getOrNull(SemanticsProperties.Selected)

    protected fun marcadoresNoBanco() = runBlocking { db.clientesDao().contactPreBlocks() }
}

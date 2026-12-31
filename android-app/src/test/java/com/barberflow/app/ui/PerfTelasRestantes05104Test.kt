package com.barberflow.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.HealthPanel
import com.barberflow.app.clientesconversas.BlocoWhatsApp
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.clientesconversas.CorrigirConversaConteudo
import com.barberflow.app.clientesconversas.EscolherClienteConteudo
import com.barberflow.app.contatos.ContatoCelular
import com.barberflow.app.contatos.ContatosListaTela
import com.barberflow.app.contatos.ContatosTextos
import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.NumeroContato
import com.barberflow.app.contatos.rememberContatosListaEstado
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.diagnostics.DiagnosticReport
import com.barberflow.app.screens.AppData
import com.barberflow.app.screens.ClientesTela
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Regressões de performance (`remember` sem staleness) e acessibilidade (`heading()`, `liveRegion`,
 * `contentDescription`) do Lote 9 no Rango em Dia:
 * - [ClientesTela] (atualizações vivas em `AppData` e remoção via `orders`)
 * - [CorrigirConversaConteudo] & [EscolherClienteConteudo] (`confirmarHabilitado` sem staleness)
 * - [ContatosListaTela] (`podeMarcarTodos` e contagens sem staleness)
 * - [HealthPanel] (`LinearProgressIndicator` em carregamento com `LiveRegionMode.Polite`)
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-xhdpi")
class PerfTelasRestantes05104Test : ClientesTelaHarness() {
    private val queueLock = Any()
    private var pauseQueries = false
    private val pendingQueries = ConcurrentLinkedQueue<Runnable>()
    private var extraExecutor: ExecutorService? = null
    private var extraDb: AppDatabase? = null
    private var panelMounted by mutableStateOf(true)

    @Before
    fun preparaEstadoPausavel() {
        synchronized(queueLock) {
            pauseQueries = false
            pendingQueries.clear()
        }
        panelMounted = true
    }

    private fun drainPendingQueries(executor: ExecutorService?) {
        val drained = synchronized(queueLock) {
            pauseQueries = false
            buildList {
                while (true) {
                    add(pendingQueries.poll() ?: break)
                }
            }
        }
        if (executor != null && !executor.isShutdown) {
            drained.forEach { task -> runCatching { executor.execute(task) } }
        }
    }

    @After
    fun fechaBancoPausavel() {
        panelMounted = false
        DiagnosticReport.beforeSnapshotQueryForTest = null
        if (extraDb != null) {
            runCatching { settle() }
        }
        drainPendingQueries(extraExecutor)
        extraDb?.let { runCatching { it.close() } }
        extraDb = null
        extraExecutor?.let { runCatching { it.shutdownNow() } }
        extraExecutor = null
    }

    private fun appDataVazio() = AppData(
        clients = emptyList(),
        messagingBindings = emptyList(),
        botSettings = null,
        zone = zone,
    )

    private fun unmergedExact(texto: String, nodes: List<SemanticsNode> = allUnmergedNodes()): SemanticsNode =
        nodes.firstOrNull {
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == texto
        } ?: error("nenhum nó de texto '$texto'; textos=${texts()}")

    private fun unmergedTexts(): List<String> =
        allUnmergedNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    private fun mostraUnmerged(vararg esperados: String) {
        val on = unmergedTexts()
        for (texto in esperados) assertTrue("esperava '$texto' na árvore sem mesclar; tem: $on", on.any { it == texto })
    }

    private fun naoMostraUnmerged(vararg inesperados: String) {
        val on = unmergedTexts()
        for (texto in inesperados) assertFalse("não esperava '$texto' na árvore sem mesclar; tem: $on", on.any { it == texto })
    }

    private fun clicarLinha(nome: String) {
        val linha = allNodes().firstOrNull { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    .any { it == nome || it.startsWith("$nome, ") }
        } ?: error("linha '$nome' não encontrada; descrições: ${descriptions()}")
        check(linha.config[SemanticsActions.OnClick].action!!.invoke()) { "linha '$nome' recusou o toque" }
        settle()
    }

    // ---- 1. ClientesTela ----

    @Test(timeout = 30_000)
    fun `clientesTela atualiza itensCartao clienteEmEdicao e remocao sem staleness quando dados mudam`() {
        val andreRenomeado = andre.copy(name = "André Renomeado")
        var state by mutableStateOf(
            appDataVazio().copy(
                clients = listOf(andre),
                messagingBindings = listOf(estranho),
            ),
        )
        runBlocking { db.dao().saveClient(andreRenomeado) }
        mostrar {
            ClientesTela(
                db = db,
                data = state,
                host = hostTela(),
                robot = robo,
                esperarAviso = { relogioDaFaixa(it) },
            )
        }

        mostraUnmerged("André Souza")
        mostra(ClientesTextos.SEM_CADASTRO_TITULO, ClientesTextos.escreveramNoWhatsApp(1))
        naoMostraUnmerged("Bruno Lima", "+55 34 99877-1203")

        // itensCartao acompanha inclusão e renomeação em AppData sem staleness.
        state = state.copy(clients = listOf(andreRenomeado, bruno))
        settle()
        mostraUnmerged("André Renomeado", "Bruno Lima")
        naoMostraUnmerged("André Souza")

        // Abre detalhe -> editar: clienteEmEdicao e remocao acompanham mudanças vivas.
        clicarLinha("André Renomeado")
        esperar("esperava abrir detalhe com '${ClientesTextos.BOTAO_EDITAR}'") {
            texts().any { it == ClientesTextos.BOTAO_EDITAR }
        }
        clicar(ClientesTextos.BOTAO_EDITAR)
        esperar("esperava abrir '${ClientesTextos.EDITAR_TITULO}' e '${ClientesTextos.REMOVER_CLIENTE}'") {
            val on = texts()
            on.any { it == ClientesTextos.EDITAR_TITULO } && on.any { it == ClientesTextos.REMOVER_CLIENTE }
        }

        // Muda nome e inclui conversa do cliente em AppData: nomeNoWhatsApp acompanha sem staleness.
        val andreFinal = andre.copy(name = "André Final")
        state = state.copy(
            clients = listOf(andreFinal, bruno),
            messagingBindings = listOf(estranho, conversaAndre.copy(displayLabel = "André Zap")),
        )
        settle()
        mostra(ClientesTextos.noWhatsAppApareceComo("André Zap"))

        // Confirma que clienteEmEdicao dentro da folha recebeu o nome novo.
        clicar(ClientesTextos.REMOVER_CLIENTE)
        mostra(ClientesTextos.removerTitulo("André Final"))
        clicar(ClientesTextos.CANCELAR)
        naoMostra(ClientesTextos.removerTitulo("André Final"))

        // Inclui pedido para André no banco: remocaoAoVivo acompanha e troca o link pelo aviso de recusa.
        runBlocking {
            db.orders().insertOrder(pedidoDe(andre.id, "10:00", "2026-11-28"))
        }
        esperar("esperava recusa de remoção após inserir pedido") {
            texts().any { it == ClientesTextos.REMOVER_RECUSADO_PEDIDOS }
        }
        naoMostra(ClientesTextos.REMOVER_CLIENTE)
    }

    // ---- 2. CorrigirConversaSheet ----

    @Test(timeout = 30_000)
    fun `corrigirConversaConteudo marca titulo da conversa com heading e EscolherClienteConteudo atualiza confirmarHabilitado`() {
        var candidatos by mutableStateOf(listOf(andre, bruno))
        var escolhido by mutableStateOf<String?>(bruno.id)
        var ocupadoSheet by mutableStateOf(false)
        var etapaCorrigir by mutableStateOf(true)

        mostrar {
            Column {
                if (etapaCorrigir) {
                    CorrigirConversaConteudo(
                        nomeDoCliente = "André Souza",
                        item = BlocoWhatsApp.Item(id = "wa:1", nomeNoWhatsApp = "André Zap", bloqueada = false),
                        duasConversas = false,
                        ocupado = false,
                        erro = null,
                        onVoltar = {},
                        onOutroCliente = {},
                        onSeparar = {},
                    )
                } else {
                    EscolherClienteConteudo(
                        titulo = ClientesTextos.OUTRO_CLIENTE,
                        candidatos = candidatos,
                        escolhido = escolhido,
                        ocupado = ocupadoSheet,
                        aviso = null,
                        erro = null,
                        onEscolher = { escolhido = it },
                        onVoltar = {},
                        onConfirmar = {},
                    )
                }
            }
        }

        val tituloConversa = ClientesTextos.corrigirEstaConversa("André Zap")
        assertTrue(
            "'$tituloConversa' deve expor semantics heading()",
            unmergedExact(tituloConversa).config.contains(SemanticsProperties.Heading),
        )

        etapaCorrigir = false
        settle()
        assertFalse(desligado(ClientesTextos.CONFIRMAR))

        // Remove o cliente selecionado da lista: confirmarHabilitado deve desligar sem staleness.
        candidatos = listOf(andre)
        settle()
        assertTrue(desligado(ClientesTextos.CONFIRMAR))

        // Seleciona o cliente restante: confirmarHabilitado volta a ligar.
        escolhido = andre.id
        settle()
        assertFalse(desligado(ClientesTextos.CONFIRMAR))

        // Marca ocupado = true: confirmarHabilitado desliga.
        ocupadoSheet = true
        settle()
        assertTrue(desligado(ClientesTextos.CONFIRMAR))
    }

    // ---- 3. ContatosListaTela ----

    @Test(timeout = 30_000)
    fun `contatosListaTela atualiza podeMarcarTodos sem staleness quando clientes mudam`() {
        val c1 = ContatoCelular(1L, "k-1", "Carlos Silva", listOf(NumeroContato("(34) 99111-1111", null, 2, null)))
        val c2 = ContatoCelular(2L, "k-2", "Daniel Costa", listOf(NumeroContato("(34) 99222-2222", null, 2, null)))
        val leitura = LeituraContatos.Lidos(listOf(c1, c2), truncado = false)
        val conv1 = conversa("c1", "Carlos Silva", null)
        val conv2 = conversa("c2", "Daniel Costa", null)
        var clientesLista by mutableStateOf(emptyList<ClientEntity>())

        mostrar {
            val estado = rememberContatosListaEstado()
            ContatosListaTela(
                estado = estado,
                leitura = leitura,
                clientes = clientesLista,
                conversas = listOf(conv1, conv2),
                onSalvar = {},
                onFechar = {},
            )
        }

        // Muda para filtro Já conversaram: mostra "Marcar os 2 como cliente".
        val abaJaConversaram = allNodes().firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.Role) == Role.Tab &&
                no.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    .any { it == "Já conversaram" || it.startsWith("Já conversaram, ") }
        } ?: error("aba 'Já conversaram' não encontrada")
        check(abaJaConversaram.config[SemanticsActions.OnClick].action!!.invoke()) { "aba 'Já conversaram' recusou toque" }
        settle()
        mostra(ContatosTextos.marcarOsN(2))

        // Quando ambos os contatos passam a ser clientes em `clientes`, podeMarcarTodos vira false e remove o cartão.
        clientesLista = listOf(
            andre.copy(id = "c-carlos", name = "Carlos Silva", phone = "34991111111"),
            bruno.copy(id = "c-daniel", name = "Daniel Costa", phone = "34992222222"),
        )
        settle()
        naoMostra(ContatosTextos.marcarOsN(2))
    }

    // ---- 4. HealthPanel ----

    @Test(timeout = 30_000)
    fun `healthPanel LinearProgressIndicator em carregamento expoe LiveRegionMode Polite e contentDescription`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val openedDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .build()
        extraDb = openedDb
        openedDb.openHelper.writableDatabase
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        DiagnosticReport.beforeSnapshotQueryForTest = {
            if (entered.complete(Unit)) {
                release.await()
            }
        }

        try {
            mostrar {
                if (panelMounted) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        HealthPanel(db = openedDb)
                    }
                }
            }

            esperar("esperava entrada em DiagnosticReport.capture antes da query") {
                entered.isCompleted
            }
            val progressNode = allUnmergedNodes().firstOrNull { node ->
                node.config.contains(SemanticsProperties.ProgressBarRangeInfo) &&
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                        .contains("Carregando diagnóstico…")
            }
            assertNotNull(
                "LinearProgressIndicator do HealthPanel deve expor contentDescription = 'Carregando diagnóstico…'",
                progressNode,
            )
            assertEquals(
                LiveRegionMode.Polite,
                progressNode!!.config.getOrNull(SemanticsProperties.LiveRegion),
            )

            release.complete(Unit)
            esperar("HealthPanel deve concluir carregamento após liberar queries") {
                texts().any { it.contains("Banco v") }
            }
        } finally {
            DiagnosticReport.beforeSnapshotQueryForTest = null
            release.complete(Unit)
        }
    }
}

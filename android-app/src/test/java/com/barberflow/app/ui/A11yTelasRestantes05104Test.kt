package com.barberflow.app.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.DadosDanificadosTela
import com.barberflow.app.HealthPanel
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationPanel
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.clientesconversas.BlocoWhatsApp
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.clientesconversas.ConfirmacaoPilula
import com.barberflow.app.clientesconversas.CorrigirConversaConteudo
import com.barberflow.app.clientesconversas.RoboGeralCard
import com.barberflow.app.clientesconversas.RoboGeralEstado
import com.barberflow.app.contatos.ConfirmacaoDialogo
import com.barberflow.app.contatos.ContatosListaTela
import com.barberflow.app.contatos.ContatosTextos
import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.rememberContatosListaEstado
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.DanoNoBanco
import com.barberflow.app.diagnostics.DiagnosticReport
import com.barberflow.app.instalacao.CopiaPanel
import com.barberflow.app.instalacao.EstadoPasso
import com.barberflow.app.instalacao.FuncionamentoPanel
import com.barberflow.app.instalacao.GuiaProgressHeader
import com.barberflow.app.instalacao.RoboGuiaScreen
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.screens.CopiaActions
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Cobertura de acessibilidade do Lote 9 nas telas e peças do Rango em Dia:
 * - heading() nos títulos de diálogo e seção ([CopiaPanel], [DadosDanificadosTela], [FuncionamentoPanel],
 *   [CorrigirConversaConteudo], [ConfirmacaoPilula], [ConfirmacaoDialogo]).
 * - LiveRegionMode.Polite / Assertive nos estados de verificação e carregamento, e ausência ao concluir
 *   ([RoboGeralCard], [ActivationPanel], [RoboGuiaScreen], [GuiaProgressHeader], [ContatosListaTela], [HealthPanel]).
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp-xhdpi")
class A11yTelasRestantes05104Test : ClientesTelaHarness() {
    private val queueLock = Any()
    private var pauseQueries = false
    private val pendingQueries = ConcurrentLinkedQueue<Runnable>()
    private var extraExecutor: ExecutorService? = null
    private var extraDb: AppDatabase? = null
    private var panelMounted by mutableStateOf(true)
    private val keysDirs = mutableListOf<File>()

    @Before
    fun preparaEstado05104() {
        synchronized(queueLock) {
            pauseQueries = false
            pendingQueries.clear()
        }
        panelMounted = true
        ActivationRuntime.resetForTest()
    }

    @After
    fun limpaEstado05104() {
        panelMounted = false
        DiagnosticReport.beforeSnapshotQueryForTest = null
        if (extraDb != null) {
            runCatching { settle() }
        }
        val executor = extraExecutor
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
        extraDb?.let { runCatching { it.close() } }
        extraDb = null
        extraExecutor?.let { runCatching { it.shutdownNow() } }
        extraExecutor = null
        ActivationRuntime.resetForTest()
        val context = ApplicationProvider.getApplicationContext<Context>()
        MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
        }
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", null)
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        keysDirs.forEach { it.deleteRecursively() }
        keysDirs.clear()
    }

    private fun unmergedExact(text: String, nodes: List<SemanticsNode> = allUnmergedNodes()): SemanticsNode =
        nodes.firstOrNull {
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == text
        } ?: error("esperava texto exato '$text'; textos=${nodes.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }}")

    // ---- 1. Headings em diálogos e seções ----

    @Test(timeout = 30_000)
    fun `copia dialog title e secoes expoem heading`() {
        mostrar {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CopiaPanel(
                    busy = false,
                    actions = CopiaActions(
                        restoreUri = null,
                        onExport = {},
                        onPickBackup = {},
                        onRestoreDismiss = {},
                        onRestoreConfirm = {},
                        onEraseConfirmed = {},
                    ),
                )
            }
        }
        clicar("Mandar a loja para outra pessoa")
        assertTrue(unmergedExact("Mandar a loja pronta").config.contains(SemanticsProperties.Heading))
        assertTrue(unmergedExact("NÃO VAI").config.contains(SemanticsProperties.Heading))
        clicar("Escolher para quem mandar")
        assertTrue(unmergedExact("Apagar dados deste celular").config.contains(SemanticsProperties.Heading))

        clicar("Apagar dados do aparelho")
        val eraseTitle = unmergedExact("Apagar dados deste aparelho?")
        assertTrue("DialogoConfirmarApagar deve expor heading()", eraseTitle.config.contains(SemanticsProperties.Heading))
        clicar("Cancelar")
        naoMostra("Apagar dados deste aparelho?")
    }

    @Test(timeout = 30_000)
    fun `dados danificados dialog title expoe heading`() {
        mostrar {
            DadosDanificadosTela(
                db = db,
                dano = DanoNoBanco(hora = 1234L, arquivo = "barber-flow.db.danificado-1234"),
            )
        }
        clicar("Começar do zero")
        val titleNode = unmergedExact("Começar do zero?")
        assertTrue("DadosDanificadosTela dialog title deve ter heading()", titleNode.config.contains(SemanticsProperties.Heading))
    }

    @Test(timeout = 30_000)
    fun `funcionamento panel expoe headings nas secoes`() {
        mostrar {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FuncionamentoPanel(
                    db = db,
                    zone = zone,
                    busy = false,
                    execute = { block -> escopoTela.launch { block() } },
                )
            }
        }
        assertTrue(unmergedExact("Como está o robô").config.contains(SemanticsProperties.Heading))
        assertTrue(unmergedExact("Último aviso do robô").config.contains(SemanticsProperties.Heading))
        assertTrue(unmergedExact("Horário da casa").config.contains(SemanticsProperties.Heading))
        assertTrue(unmergedExact("Ferramentas de suporte").config.contains(SemanticsProperties.Heading))
    }

    @Test(timeout = 30_000)
    fun `corrigir conversa, ConfirmacaoPilula e ConfirmacaoDialogo expoem heading`() {
        mostrar {
            Column {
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
            }
        }
        assertTrue(unmergedExact(ClientesTextos.CORRIGIR_TITULO).config.contains(SemanticsProperties.Heading))
        assertTrue(
            unmergedExact(ClientesTextos.corrigirEstaConversa("André Zap")).config.contains(SemanticsProperties.Heading),
        )

        fechaHarness()
        abreHarness()
        val pilulaTitulo = ClientesTextos.desbloquearTitulo("Bruno Lima")
        mostrar {
            ConfirmacaoPilula(
                titulo = pilulaTitulo,
                mensagem = ClientesTextos.DESBLOQUEAR_AVISO,
                confirmar = ClientesTextos.BOTAO_DESBLOQUEAR,
                destrutiva = false,
                ocupado = false,
                onConfirmar = {},
                onCancelar = {},
            )
        }
        assertTrue(unmergedExact(pilulaTitulo).config.contains(SemanticsProperties.Heading))

        fechaHarness()
        abreHarness()
        val dialogoTitulo = ContatosTextos.marcarTitulo(3)
        mostrar {
            ConfirmacaoDialogo(
                titulo = dialogoTitulo,
                texto = ContatosTextos.MARCAR_TEXTO,
                textoExtra = null,
                cancelar = ContatosTextos.CANCELAR,
                confirmar = ContatosTextos.MARCAR,
                perigoso = false,
                sempreEmpilhado = false,
                onCancelar = {},
                onConfirmar = {},
            )
        }
        assertTrue(unmergedExact(dialogoTitulo).config.contains(SemanticsProperties.Heading))
    }

    // ---- 2. LiveRegionMode em RoboGeralCard, ActivationPanel, RoboGuiaScreen, GuiaProgressHeader, ContatosListaTela e HealthPanel ----

    @Test(timeout = 30_000)
    fun `robo geral card expoe polite liveRegion apenas em Conferindo e remove em Ligado`() {
        var estado by mutableStateOf<RoboGeralEstado>(RoboGeralEstado.Conferindo)
        mostrar {
            RoboGeralCard(
                estado = estado,
                onLigar = {},
                onDesligar = {},
                onResolver = {},
            )
        }

        val conferindoNode = unmergedExact(ClientesTextos.ROBO_CONFERINDO)
        assertEquals(
            LiveRegionMode.Polite,
            conferindoNode.config.getOrNull(SemanticsProperties.LiveRegion),
        )

        estado = RoboGeralEstado.Ligado(atendendoAgora = 2)
        Snapshot.sendApplyNotifications()
        settle()

        val ligadoNode = unmergedExact(ClientesTextos.roboLigadoAtendendo(2))
        assertNull(
            "RoboGeralEstado.Ligado nao deve ter liveRegion",
            ligadoNode.config.getOrNull(SemanticsProperties.LiveRegion),
        )
    }

    @Test(timeout = 30_000)
    fun `activation panel expoe polite liveRegion enquanto le ativacao`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val keysDir = File(context.cacheDir, "act-a11y-keys-${System.nanoTime()}").apply { mkdirs() }
        keysDirs += keysDir
        val keys = TestKeys(keysDir)
        val clockGate = CountDownLatch(1)
        val controller = ActivationController(
            store = MemoryActivationStore(),
            verifier = keys.verifier,
            deviceId = { DeviceCode.deviceIdFor("0123456789abcdef", context.packageName) },
            clockStore = MemoryClockStore(),
            clock = {
                clockGate.await(5, TimeUnit.SECONDS)
                Instant.parse("2026-12-20T12:00:00Z")
            },
        )
        ActivationRuntime.setForTest(controller)

        try {
            mostrar {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ActivationPanel()
                }
            }

            val loadingNode = unmergedExact("Lendo a ativação deste aparelho…")
            assertEquals(
                LiveRegionMode.Polite,
                loadingNode.config.getOrNull(SemanticsProperties.LiveRegion),
            )
        } finally {
            clockGate.countDown()
        }
    }

    @Test(timeout = 30_000)
    fun `robo guia screen expoe polite liveRegion em Conferindo a conexao e Conferindo a ativacao`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        runBlocking {
            db.store().upsertSettings(StoreSettingsEntity(storeName = "Rango Teste"))
        }
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val keysDir = File(context.cacheDir, "roboguia-a11y-keys-${System.nanoTime()}").apply { mkdirs() }
        keysDirs += keysDir
        val keys = TestKeys(keysDir)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)

        val clockGate1 = CountDownLatch(1)
        val clockGate2 = CountDownLatch(1)
        val controller1 = ActivationController(
            store = MemoryActivationStore(),
            verifier = keys.verifier,
            deviceId = { deviceId },
            clockStore = MemoryClockStore(),
            clock = {
                clockGate1.await(5, TimeUnit.SECONDS)
                Instant.now()
            },
        )
        val controller2 = ActivationController(
            store = MemoryActivationStore(),
            verifier = keys.verifier,
            deviceId = { deviceId },
            clockStore = MemoryClockStore(),
            clock = {
                clockGate2.await(5, TimeUnit.SECONDS)
                Instant.now()
            },
        )

        val waInfo = PackageInfo().apply {
            packageName = WHATSAPP_BUSINESS_PACKAGE
            applicationInfo = ApplicationInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                enabled = true
            }
        }
        shadowOf(context.packageManager).installPackage(waInfo)
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
        )
        settings.operationalEnabled = true
        settings.paused = true
        settings.setListenerConnected(false)

        try {
            ActivationRuntime.setForTest(controller1)
            mostrar { RoboGuiaScreen(db = db, onBack = {}, onCadastrarLoja = {}) }

            val conexaoNode = unmergedExact("Conferindo a conexão…")
            assertEquals(
                LiveRegionMode.Polite,
                conexaoNode.config.getOrNull(SemanticsProperties.LiveRegion),
            )
            clockGate1.countDown()

            fechaHarness()
            abreHarness()
            settings.setListenerConnected(true)
            ActivationRuntime.setForTest(controller2)
            mostrar { RoboGuiaScreen(db = db, onBack = {}, onCadastrarLoja = {}) }

            val ativacaoNode = unmergedExact("Conferindo a ativação do aparelho…")
            assertEquals(
                LiveRegionMode.Polite,
                ativacaoNode.config.getOrNull(SemanticsProperties.LiveRegion),
            )
        } finally {
            clockGate1.countDown()
            clockGate2.countDown()
        }
    }

    @Test(timeout = 30_000)
    fun `guia progress header expoe polite liveRegion condicional e remove quando nulo`() {
        var headerLive by mutableStateOf<LiveRegionMode?>(LiveRegionMode.Polite)
        var headerLabel by mutableStateOf("Carregando…")
        mostrar {
            GuiaProgressHeader(
                states = List(5) { EstadoPasso.FUTURO },
                currentStep = null,
                label = headerLabel,
                liveRegion = headerLive,
            )
        }

        assertEquals(
            LiveRegionMode.Polite,
            unmergedExact("Carregando…").config.getOrNull(SemanticsProperties.LiveRegion),
        )
        headerLive = null
        headerLabel = "0 de 5 prontos"
        Snapshot.sendApplyNotifications()
        settle()
        assertNull(
            "GuiaProgressHeader com liveRegion = null nao deve anunciar liveRegion",
            unmergedExact("0 de 5 prontos").config.getOrNull(SemanticsProperties.LiveRegion),
        )
    }

    @Test(timeout = 30_000)
    fun `contatos lista tela expoe polite em SemPermissao e assertive em Falhou e omite em vazio normal`() {
        var leitura by mutableStateOf<LeituraContatos>(LeituraContatos.SemPermissao)
        mostrar {
            ContatosListaTela(
                estado = rememberContatosListaEstado(),
                leitura = leitura,
                clientes = emptyList(),
                conversas = emptyList(),
                onSalvar = {},
                onFechar = {},
            )
        }

        val semPermissaoNode = unmergedExact(ContatosTextos.SEM_ACESSO_TITULO)
        assertTrue(semPermissaoNode.config.contains(SemanticsProperties.Heading))
        assertEquals(LiveRegionMode.Polite, semPermissaoNode.config.getOrNull(SemanticsProperties.LiveRegion))

        leitura = LeituraContatos.Falhou
        Snapshot.sendApplyNotifications()
        settle()
        val falhouNode = unmergedExact(ContatosTextos.ERRO_LEITURA_TITULO)
        assertTrue(falhouNode.config.contains(SemanticsProperties.Heading))
        assertEquals(LiveRegionMode.Assertive, falhouNode.config.getOrNull(SemanticsProperties.LiveRegion))

        leitura = LeituraContatos.Lidos(emptyList(), truncado = false)
        Snapshot.sendApplyNotifications()
        settle()
        val vazioNormalNode = unmergedExact(ContatosTextos.VAZIO_TODOS_TITULO)
        assertTrue(vazioNormalNode.config.contains(SemanticsProperties.Heading))
        assertNull(vazioNormalNode.config.getOrNull(SemanticsProperties.LiveRegion))
    }

    @Test(timeout = 30_000)
    fun `health panel expoe polite liveRegion e contentDescription durante carregamento`() {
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
            assertEquals(
                LiveRegionMode.Polite,
                progressNode?.config?.getOrNull(SemanticsProperties.LiveRegion),
            )
            release.complete(Unit)
        } finally {
            DiagnosticReport.beforeSnapshotQueryForTest = null
            release.complete(Unit)
        }
    }
}

package com.barberflow.app.ui

import com.barberflow.app.ui.shell.AjusteItem
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.database.sqlite.SQLiteException
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.AppEntry
import com.barberflow.app.CONVERSATIONS_RETRY_MIN_MS
import com.barberflow.app.OperationalApp
import com.barberflow.app.OperationalDataFlows
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.ui.pedidosNowEpochMs
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.safeDatabaseFlow
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.ui.theme.BarberTheme
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class DatabaseFailureTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = requireNotNull(contentProvider)
        setContent { BarberTheme { content() } }
    }

    companion object {
        var contentProvider: (@Composable () -> Unit)? = null
    }
}

/**
 * Testes de tela em Robolectric/Compose para falhas de leitura do banco:
 * - D1: erro SQLite nos Flows principais mostra tela de recuperação sem derrubar o app e volta ao normal no retry;
 *   InstalacaoScreen também sobrevive a falha em conversations() e safeDatabaseFlow preserva CancellationException.
 * - D2: OperationsHistoryPanel com leitura falhada esconde os cartões de conteúdo (não diz "Nenhum registro ainda")
 *   e volta a exibi-los quando o retry tem sucesso.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class DatabaseReadFailureDefectsTest {
    private lateinit var db: AppDatabase
    private var controller: ActivityController<DatabaseFailureTestActivity>? = null

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        db.openHelper.writableDatabase
        context.getSharedPreferences("onboarding", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("completed", true)
            .commit()
    }

    @After
    fun tearDown() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        shadowOf(Looper.getMainLooper()).idle()
        controller = null
        DatabaseFailureTestActivity.contentProvider = null
        db.close()
    }

    private fun launch(content: @Composable () -> Unit): DatabaseFailureTestActivity {
        DatabaseFailureTestActivity.contentProvider = content
        val started = Robolectric.buildActivity(DatabaseFailureTestActivity::class.java).setup()
        controller = started
        settle()
        return started.get()
    }

    private fun settle() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            flushPendingLayout()
        }
    }

    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun flushPendingLayout() {
        val activity = controller?.get() ?: return
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        windows.filter { it.isAttachedToWindow }.mapNotNull { findRoot(it) }.forEach { it.measureAndLayoutForTest() }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun findRoot(view: View): RootForTest? {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findRoot(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    @OptIn(InternalComposeUiApi::class)
    private fun roots(activity: DatabaseFailureTestActivity): List<SemanticsNode> {
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.mapNotNull { findRoot(it)?.semanticsOwner?.rootSemanticsNode }
            .also { check(it.isNotEmpty()) { "Compose não montou" } }
    }

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequence {
        yield(this@walk)
        children.forEach { yieldAll(it.walk()) }
    }

    private fun texts(activity: DatabaseFailureTestActivity): List<String> =
        roots(activity).flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    @OptIn(InternalComposeUiApi::class)
    private fun unmergedTexts(activity: DatabaseFailureTestActivity): List<String> {
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.mapNotNull { findRoot(it)?.semanticsOwner?.unmergedRootSemanticsNode }
            .also { check(it.isNotEmpty()) { "Compose não montou" } }
            .flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
    }

    private fun DatabaseFailureTestActivity.showsUnmerged(vararg expected: String) {
        var on = unmergedTexts(this)
        var tries = 0
        while (expected.any { text -> on.none { it.contains(text) } } && tries++ < 40) {
            Thread.sleep(25)
            settle()
            on = unmergedTexts(this)
        }
        for (text in expected) {
            assertTrue("esperava '$text' na árvore sem mesclar; tem: $on", on.any { it.contains(text) })
        }
    }

    private fun DatabaseFailureTestActivity.shows(vararg expected: String) {
        var on = texts(this)
        var tries = 0
        while (expected.any { text -> on.none { it.contains(text) } } && tries++ < 40) {
            Thread.sleep(25)
            settle()
            on = texts(this)
        }
        for (text in expected) {
            assertTrue("esperava '$text' na tela; tem: $on", on.any { it.contains(text) })
        }
    }

    /** O nó com este texto anuncia mudanças em liveRegion Polite (aviso calmo, sem interromper o leitor de tela)? */
    private fun DatabaseFailureTestActivity.assertPolite(text: String) {
        val node = roots(this).flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
        } ?: error("nenhum nó com o texto '$text'; tem: ${texts(this)}")
        assertEquals(LiveRegionMode.Polite, node.config.getOrNull(SemanticsProperties.LiveRegion))
    }

    private fun DatabaseFailureTestActivity.doesNotShow(vararg unexpected: String) {
        val on = texts(this)
        for (text in unexpected) {
            assertFalse("não esperava '$text' na tela; tem: $on", on.any { it == text })
        }
    }

    private fun DatabaseFailureTestActivity.click(label: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        } ?: error("nenhum botão '$label' na tela; tem: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$label' recusou o toque" }
        settle()
    }

    private fun DatabaseFailureTestActivity.clickByDesc(prefix: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith(prefix) }
        } ?: error("nenhum botão com descrição '$prefix' na tela")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$prefix' recusou o toque" }
        settle()
    }

    private fun awaitCondition(condition: () -> Boolean) {
        var tries = 0
        while (!condition() && tries++ < 40) {
            Thread.sleep(25)
            settle()
        }
        assertTrue("condição não foi atingida dentro do tempo limite", condition())
    }

    @Test
    fun `D1 InstalacaoScreen survives conversations SQLiteException and safeDatabaseFlow rethrows CancellationException`() {
        var failures = 0
        runBlocking {
            safeDatabaseFlow<List<String>>(
                create = { flow { throw SQLiteException("database disk image is malformed") } },
                onFailure = { failures += 1 },
            ).collect {}
        }
        assertEquals(1, failures)

        runBlocking {
            safeDatabaseFlow<List<String>>(
                create = { flow { throw IllegalArgumentException("entidade inválida") } },
                onFailure = { failures += 1 },
            ).collect {}
        }
        assertEquals(2, failures)

        var cancelledRethrown = false
        try {
            runBlocking {
                safeDatabaseFlow<List<String>>(
                    create = { flow { throw CancellationException("cancelled") } },
                    onFailure = { failures += 1 },
                ).collect {}
            }
        } catch (_: CancellationException) {
            cancelledRethrown = true
        }
        assertTrue("safeDatabaseFlow nunca pode engolir CancellationException", cancelledRethrown)
        assertEquals("CancellationException não deve disparar falha de leitura", 2, failures)

        // Simula falha real do SQLite na tabela de conversas. A Instalação deixou de lê-la (a linha Conversas saiu na T17 F3), mas o
        // app ainda a lê em OperationalApp (leitura opcional): a Instalação tem de continuar de pé e sem texto de erro de conversas.
        db.openHelper.writableDatabase.execSQL("DROP TABLE conversation_sessions")
        val activity = launch {
            OperationalApp(db = db, initialState = AppNavigationState().navigate(Destination.Instalacao))
        }

        assertFalse("falha em db.dao().conversations() na Instalação não pode derrubar o app", activity.isFinishing)
        activity.shows("Não está respondendo?", "Para o robô funcionar")
        activity.doesNotShow("Não foi possível conferir as conversas", "Nenhuma conversa ainda")

        // Em Clientes, a falha só das conversas vira o cartão 02d, anunciado com calma (Polite), e a lista continua inteira.
        controller?.let { runCatching { it.pause().stop().destroy() } }
        runBlocking { db.dao().saveClient(ClientEntity("c-lista", "André Souza", "(34) 99811-2020")) }
        val clientes = launch {
            OperationalApp(db = db, initialState = AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        }
        clientes.shows(
            ClientesTextos.ERRO_TITULO, ClientesTextos.ERRO_TEXTO, ClientesTextos.ERRO_TENTAR_DE_NOVO,
            "Clientes", "Novo cliente",
        )
        clientes.showsUnmerged("André Souza")
        clientes.assertPolite(ClientesTextos.ERRO_TITULO)
    }

    @Test
    fun `D1 database SQLiteException shows recovery screen without crashing and retry with healthy database returns to app`() {
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Maria Recuperada", "34991234567"))
        }
        val shouldFail = AtomicBoolean(true)
        val attempts = AtomicInteger(0)
        val flows = OperationalDataFlows(
            clients = {
                attempts.incrementAndGet()
                if (shouldFail.get()) {
                    flow { throw SQLiteException("file is not a database") }
                } else {
                    db.dao().clients()
                }
            },
            messagingBindings = { db.dao().messagingBindings() },
            settings = { db.dao().settings() },
        )

        val activity = launch {
            OperationalApp(db = db, initialState = AppNavigationState(), dataFlows = flows)
        }

        assertFalse("erro do SQLite não pode fechar o app", activity.isFinishing)
        activity.shows(
            "Não deu para abrir seus dados",
            "Nada foi apagado. Feche outros apps e tente de novo. Se continuar, reinicie o celular.",
            "Tentar novamente",
        )
        activity.doesNotShow(*MainTab.entries.map { it.label }.toTypedArray())
        assertEquals(1, attempts.get())

        // Tentar novamente enquanto o banco ainda falha recria a coleta e mantém a tela de recuperação sem cair.
        activity.click("Tentar novamente")
        awaitCondition { attempts.get() >= 2 }
        assertFalse(activity.isFinishing)
        activity.shows("Não deu para abrir seus dados", "Tentar novamente")

        // Quando o banco volta a responder, "Tentar novamente" retorna ao app normal com os dados reais.
        shouldFail.set(false)
        activity.click("Tentar novamente")
        awaitCondition { attempts.get() >= 3 }
        assertFalse(activity.isFinishing)
        activity.shows(*MainTab.entries.map { it.label }.toTypedArray())
        activity.doesNotShow("Não deu para abrir seus dados", "Tentar novamente")

        activity.click("Clientes")
        activity.showsUnmerged("Maria Recuperada")
    }

    @Test
    fun `ClientesScreen keeps the robot switch enabled and pauses the robot when conversation_sessions is dropped`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        var keysDir: File? = null
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            keysDir = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
            val keys = TestKeys(keysDir)
            val token = keys.issuer().issue(deviceId)
            ActivationRuntime.setForTest(
                ActivationController(MemoryActivationStore(token), keys.verifier, { deviceId }, MemoryClockStore()),
            )
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            val info = PackageInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                applicationInfo = ApplicationInfo().apply { packageName = WHATSAPP_BUSINESS_PACKAGE }
            }
            shadowOf(context.packageManager).installPackage(info)
            context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
            context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
            settings.operationalEnabled = true
            settings.paused = false
            settings.setListenerConnected(true)
            runBlocking {
                db.store().upsertSettings(com.barberflow.app.adega.data.StoreSettingsEntity(storeName = "Adega Teste"))
            }

            db.openHelper.writableDatabase.execSQL("DROP TABLE conversation_sessions")

            val activity = launch {
                OperationalApp(
                    db = db,
                    initialState = AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)),
                )
            }

            activity.shows("Robô ligado", "Não deu para carregar agora")
            activity.doesNotShow("Conferindo…")
            val switchNode = roots(activity).flatMap { it.walk().toList() }
                .first { it.config.contains(SemanticsProperties.ToggleableState) }
            assertEquals(ToggleableState.On, switchNode.config[SemanticsProperties.ToggleableState])
            assertFalse("a chave do robô não pode travar desabilitada", switchNode.config.contains(SemanticsProperties.Disabled))

            check(switchNode.config[SemanticsActions.OnClick].action!!.invoke()) { "a chave do robô recusou o toque" }
            settle()
            activity.shows("Desligar o robô para todos?", "Desligar")
            activity.click("Desligar")

            awaitCondition { settings.paused }
            assertTrue("desligar pela chave deve gravar paused = true", settings.paused)
        } finally {
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
            context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
            keysDir?.deleteRecursively()
        }
    }

    @Test
    fun `conversations retry keeps the 02d card and hides stale Devolver until the new read succeeds`() {
        val chatId = "wa:" + "4".repeat(56) + "feedface"
        val now = System.currentTimeMillis()
        val binding = MessagingBindingEntity(chatId, "Carlos Zap", null, paused = false, lastSeenAt = now - 60_000L)
        val staleSession = ConversationSessionEntity(chatId, "x", "HUMAN", now - 60_000L, "k-stale")
        runBlocking {
            db.dao().saveMessagingBinding(binding)
        }

        val attempts = AtomicInteger(0)
        val secondReadStarted = CompletableDeferred<Unit>()
        val releaseSecondRead = CompletableDeferred<Unit>()
        val flows = OperationalDataFlows(
            clients = { db.dao().clients() },
            messagingBindings = { db.dao().messagingBindings() },
            settings = { db.dao().settings() },
            conversations = {
                if (attempts.incrementAndGet() == 1) {
                    flow {
                        emit(listOf(staleSession))
                        throw SQLiteException("database disk image is malformed")
                    }
                } else {
                    flow {
                        secondReadStarted.complete(Unit)
                        releaseSecondRead.await()
                        emit(emptyList())
                    }
                }
            },
        )

        try {
            val activity = launch {
                OperationalApp(
                    db = db,
                    initialState = AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)),
                    dataFlows = flows,
                )
            }

            activity.shows("Não deu para carregar agora", "Tentar de novo")
            activity.doesNotShow("Devolver ao robô")
            assertEquals(1, attempts.get())

            // Com 0 cadastrados, o filtro escolhido também não pode se perder enquanto a releitura não responde.
            activity.clickByDesc("Com você")
            awaitCondition {
                roots(activity).flatMap { it.walk().toList() }.any { node ->
                    node.config.getOrNull(SemanticsProperties.Selected) == true &&
                        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Com você") }
                }
            }

            activity.click("Tentar de novo")
            awaitCondition { attempts.get() >= 2 && secondReadStarted.isCompleted }
            settle()

            // Bem depois do mínimo de 600 ms: enquanto a leitura não responde, o botão continua dizendo que está tentando.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CONVERSATIONS_RETRY_MIN_MS * 3))
            settle()
            activity.shows("Não deu para carregar agora", "Tentando…")
            activity.doesNotShow("Tentar de novo", "Devolver ao robô", "Ninguém esperando você")
            activity.assertPolite("Tentando…")
            val tentandoNode = roots(activity).flatMap { it.walk().toList() }.first { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Tentando…" }
            }
            assertTrue("o botão Tentando… fica desligado", tentandoNode.config.contains(SemanticsProperties.Disabled))
            assertTrue(
                "o filtro escolhido não pode se perder enquanto a nova leitura não responde",
                roots(activity).flatMap { it.walk().toList() }.any { node ->
                    node.config.getOrNull(SemanticsProperties.Selected) == true &&
                        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Com você") }
                },
            )

            releaseSecondRead.complete(Unit)
            awaitCondition { texts(activity).none { it == "Não deu para carregar agora" } }
            activity.doesNotShow("Não deu para carregar agora", "Tentar de novo", "Tentando…", "Devolver ao robô")
        } finally {
            releaseSecondRead.complete(Unit)
        }
    }

    @Test
    fun `conversations retry failing immediately holds Tentando for at least 600ms without hiding card or losing filter`() {
        val chatId = "wa:" + "5".repeat(56) + "cafebabe"
        val now = System.currentTimeMillis()
        runBlocking {
            db.dao().saveMessagingBinding(MessagingBindingEntity(chatId, "Carlos Zap", null, paused = false, lastSeenAt = now - 60_000L))
        }

        val attempts = AtomicInteger(0)
        val flows = OperationalDataFlows(
            clients = { db.dao().clients() },
            messagingBindings = { db.dao().messagingBindings() },
            settings = { db.dao().settings() },
            conversations = {
                attempts.incrementAndGet()
                flow { throw SQLiteException("database disk image is malformed") }
            },
        )

        val activity = launch {
            OperationalApp(
                db = db,
                initialState = AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)),
                dataFlows = flows,
            )
        }

        activity.shows("Não deu para carregar agora", "Tentar de novo")
        assertEquals(1, attempts.get())

        activity.clickByDesc("Com você")
        awaitCondition {
            roots(activity).flatMap { it.walk().toList() }.any { node ->
                node.config.getOrNull(SemanticsProperties.Selected) == true &&
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Com você") }
            }
        }

        val retryButton = roots(activity).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Tentar de novo" } }
        } ?: error("nenhum botão 'Tentar de novo' na tela; tem: ${texts(activity)}")
        val clicked = retryButton.config[SemanticsActions.OnClick].action!!.invoke()
        check(clicked) { "o botão 'Tentar de novo' recusou o toque" }

        var virtualElapsedMs = 0L
        fun advanceMain(ms: Long) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
            flushPendingLayout()
            virtualElapsedMs += ms
        }

        // Avança em passos curtos sem passar do piso de 600 ms para observar recomposição e delay em Main.immediate.
        while (
            (attempts.get() < 2 || texts(activity).none { it == "Tentando…" }) &&
            virtualElapsedMs < CONVERSATIONS_RETRY_MIN_MS / 2
        ) {
            advanceMain(20L)
        }
        assertEquals("nova tentativa deve ter sido disparada", 2, attempts.get())
        assertTrue(
            "deve exibir 'Não deu para carregar agora'; tem: ${texts(activity)}",
            texts(activity).any { it == "Não deu para carregar agora" },
        )
        assertTrue("deve exibir 'Tentando…'; tem: ${texts(activity)}", texts(activity).any { it == "Tentando…" })
        activity.doesNotShow("Tentar de novo")
        activity.assertPolite("Tentando…")

        // A segunda leitura já falhou imediatamente, mas "Tentando…" segue visível até 600 ms no Looper principal.
        val beforeDeadlineStep = CONVERSATIONS_RETRY_MIN_MS - 100L - virtualElapsedMs
        if (beforeDeadlineStep > 0L) advanceMain(beforeDeadlineStep)
        assertTrue(
            "Tentando… deve seguir visível antes de ${CONVERSATIONS_RETRY_MIN_MS}ms (em ${virtualElapsedMs}ms)",
            texts(activity).any { it == "Tentando…" },
        )
        activity.doesNotShow("Tentar de novo")
        val tentandoNode = roots(activity).flatMap { it.walk().toList() }.first { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Tentando…" }
        }
        assertTrue("o botão Tentando… fica desligado", tentandoNode.config.contains(SemanticsProperties.Disabled))
        tentandoNode.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        advanceMain(50L)
        assertEquals("segundo toque durante Tentando… é ignorado", 2, attempts.get())
        assertTrue(
            "Tentando… segue visível em ${virtualElapsedMs}ms (< ${CONVERSATIONS_RETRY_MIN_MS}ms)",
            texts(activity).any { it == "Tentando…" },
        )

        // Depois do piso de 600 ms (com folga de frame), volta para "Tentar de novo" sem esconder o cartão nem trocar o filtro.
        advanceMain(CONVERSATIONS_RETRY_MIN_MS - virtualElapsedMs + 200L)
        activity.doesNotShow("Tentando…")
        assertTrue(
            "deve exibir 'Não deu para carregar agora'; tem: ${texts(activity)}",
            texts(activity).any { it == "Não deu para carregar agora" },
        )
        assertTrue(
            "deve voltar a exibir 'Tentar de novo'; tem: ${texts(activity)}",
            texts(activity).any { it == "Tentar de novo" },
        )
        val retryNode = roots(activity).flatMap { it.walk().toList() }.first { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Tentar de novo" }
        }
        assertFalse("o botão Tentar de novo volta ligado", retryNode.config.contains(SemanticsProperties.Disabled))
        assertTrue(
            "o filtro Com você continua selecionado após a falha",
            roots(activity).flatMap { it.walk().toList() }.any { node ->
                node.config.getOrNull(SemanticsProperties.Selected) == true &&
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Com você") }
            },
        )
    }

    @Test
    fun `PedidosScreen and InstalacaoScreen do not flicker wrong timezone state before bot_settings loads`() {
        val previousTimeZone = TimeZone.getDefault()
        val manaus = ZoneId.of("America/Manaus")
        // Quinta 17/12/2026 às 21:30 em Manaus (= 22:30 em SP). Turno 18:00–22:00: aberto em Manaus, fechado em SP.
        val nowAt2130Manaus = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(21, 30), manaus).toInstant().toEpochMilli()
        val createdAt2115Manaus = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(21, 15), manaus).toInstant().toEpochMilli()
        val mismatchText = "O celular e a adega estão em horários diferentes. Toque aqui para conferir."
        val pedidosSettingsGate = CompletableDeferred<BotSettingsEntity?>()
        val instalacaoMatchGate = CompletableDeferred<BotSettingsEntity?>()
        val instalacaoMismatchGate = CompletableDeferred<BotSettingsEntity?>()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"))
            pedidosNowEpochMs = { nowAt2130Manaus }

            runBlocking {
                val storeRepo = RoomStoreRepository(db)
                storeRepo.saveHours(StoreHours("h-qui", dayOfWeek = 4, openMinute = 18 * 60, closeMinute = 22 * 60))
                storeRepo.saveSettings(StoreSettings(storeName = "Adega Teste", isOpen = true, useSchedule = true))
                db.orders().insertOrder(
                    testOrderEntity("ord-1", orderNumber = 1, status = "ACCEPTED", createdAt = createdAt2115Manaus),
                )
            }

            // 1) PedidosScreen antes de bot_settings responder: não pisca "Fora do horário", caixa nem hora de SP (22:15).
            val pedidosFlows = OperationalDataFlows(
                clients = { db.dao().clients() },
                messagingBindings = { db.dao().messagingBindings() },
                settings = { flow { emit(pedidosSettingsGate.await()) } },
                conversations = { db.dao().conversations() },
            )
            val pedidosActivity = launch {
                OperationalApp(
                    db = db,
                    initialState = AppNavigationState().navigate(Destination.Tab(MainTab.PEDIDOS)),
                    dataFlows = pedidosFlows,
                )
            }
            pedidosActivity.shows("Ajustes")
            pedidosActivity.doesNotShow("Fora do horário", "Loja fechada", "Loja aberta", "PEDIDOS HOJE", "Nenhum pedido em andamento")
            assertTrue(
                "antes do fuso carregar, Pedidos não pode mostrar hora de SP (22:15) nem cartão; tem: ${texts(pedidosActivity)}",
                texts(pedidosActivity).none { it.contains("22:15") || it.contains("#1") },
            )

            pedidosSettingsGate.complete(BotSettingsEntity(paused = true, timezone = manaus.id))
            pedidosActivity.shows("PEDIDOS HOJE", "#1 · 21:15 · EM PREPARO")
            assertTrue(
                "após carregar Manaus, não pode aparecer 22:15; tem: ${texts(pedidosActivity)}",
                texts(pedidosActivity).none { it.contains("22:15") },
            )

            // 2) InstalacaoScreen em Manaus antes de bot_settings carregar: não pisca aviso falso contra fallback SP.
            controller?.let { runCatching { it.pause().stop().destroy() } }
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))
            val instalacaoMatchFlows = OperationalDataFlows(
                clients = { db.dao().clients() },
                messagingBindings = { db.dao().messagingBindings() },
                settings = { flow { emit(instalacaoMatchGate.await()) } },
                conversations = { db.dao().conversations() },
            )
            val instalacaoMatch = launch {
                OperationalApp(
                    db = db,
                    initialState = AppNavigationState().navigate(Destination.Instalacao),
                    dataFlows = instalacaoMatchFlows,
                )
            }
            instalacaoMatch.shows("Funcionamento", "Diagnóstico e fuso horário")
            instalacaoMatch.doesNotShow(mismatchText)

            instalacaoMatchGate.complete(BotSettingsEntity(paused = true, timezone = manaus.id))
            settle()
            instalacaoMatch.shows("Funcionamento", "Diagnóstico e fuso horário")
            instalacaoMatch.doesNotShow(mismatchText)

            // Nem quando bot_settings carrega São Paulo em aparelho de Manaus: a frase não foi aprovada para este aplicativo.
            controller?.let { runCatching { it.pause().stop().destroy() } }
            val instalacaoMismatchFlows = OperationalDataFlows(
                clients = { db.dao().clients() },
                messagingBindings = { db.dao().messagingBindings() },
                settings = { flow { emit(instalacaoMismatchGate.await()) } },
                conversations = { db.dao().conversations() },
            )
            val instalacaoMismatch = launch {
                OperationalApp(
                    db = db,
                    initialState = AppNavigationState().navigate(Destination.Instalacao),
                    dataFlows = instalacaoMismatchFlows,
                )
            }
            instalacaoMismatch.doesNotShow(mismatchText)

            instalacaoMismatchGate.complete(BotSettingsEntity(paused = true, timezone = "America/Sao_Paulo"))
            instalacaoMismatch.shows("Funcionamento")
            instalacaoMismatch.doesNotShow(mismatchText)
        } finally {
            pedidosSettingsGate.complete(null)
            instalacaoMatchGate.complete(null)
            instalacaoMismatchGate.complete(null)
            pedidosNowEpochMs = System::currentTimeMillis
            TimeZone.setDefault(previousTimeZone)
        }
    }

    @Test
    fun `Salvar horario waits for bot_settings so the default zone cannot replace the saved one`() {
        val gate = CompletableDeferred<BotSettingsEntity?>()
        try {
            val flows = OperationalDataFlows(
                clients = { db.dao().clients() },
                messagingBindings = { db.dao().messagingBindings() },
                settings = { flow { emit(gate.await()) } },
                conversations = { db.dao().conversations() },
            )
            val activity = launch {
                OperationalApp(
                    db = db,
                    initialState = AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)),
                    dataFlows = flows,
                )
            }
            fun salvarDesligado(): Boolean = roots(activity).flatMap { it.walk().toList() }.first { node ->
                node.config.contains(SemanticsActions.OnClick) && node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Salvar horário" }
                }
            }.config.contains(SemanticsProperties.Disabled)

            activity.shows("Salvar horário")
            assertTrue("antes de ler o fuso salvo, o botão não pode gravar o padrão", salvarDesligado())

            gate.complete(BotSettingsEntity(paused = true, timezone = "America/Manaus"))
            activity.shows("Atual: Amazonas, Rondônia e Roraima")
            assertFalse("com o fuso lido, o botão volta a valer", salvarDesligado())
        } finally {
            gate.complete(null)
        }
    }

    @Test
    fun `AppEntry adopts Brazilian timezone on fresh device and in-app erase resets timezone without re-enabling robot`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val messaging = MessagingSettings(context)
        val previousTimeZone = TimeZone.getDefault()
        try {
            messaging.clearLocalData()
            TimeZone.setDefault(TimeZone.getTimeZone("America/Manaus"))

            // 1) Aparelho novo aberto via AppEntry: grava o fuso do Brasil do celular sem ligar o robô.
            val freshActivity = launch { AppEntry(db = db) }
            assertFalse(freshActivity.isFinishing)
            awaitCondition { runBlocking { db.dao().settingsValue()?.timezone == "America/Manaus" } }
            assertEquals(BotSettingsEntity(paused = true, timezone = "America/Manaus"), runBlocking { db.dao().settingsValue() })
            assertFalse("aparelho novo não liga o robô", messaging.operationalEnabled)
            assertTrue("aparelho novo mantém o robô pausado", messaging.paused)

            // 2) Apagar dados dentro do app (com lápide em erased_clients e robô ligado): volta ao fuso do celular sem religar o robô.
            controller?.let { runCatching { it.pause().stop().destroy() } }
            runBlocking {
                db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Sao_Paulo"))
                RoomStoreRepository(db).saveSettings(StoreSettings(storeName = "Adega Teste", isOpen = true))
                db.dao().saveClient(ClientEntity("cli-1", "Lucas Teste", "34999990000"))
                assertTrue(RoomCustomerRepository(db).eraseClient("cli-1", 1_797_500_000_000L) is EraseResult.Erased)
            }
            messaging.operationalEnabled = true
            messaging.paused = false

            val copiaActivity = launch {
                OperationalApp(
                    db = db,
                    initialState = AppNavigationState().navigate(Destination.Ajuste(AjusteItem.APLICATIVO)),
                )
            }
            copiaActivity.shows("Apagar dados do aplicativo")
            copiaActivity.click("Apagar dados do aplicativo")
            copiaActivity.shows("Apagar dados deste aparelho?", "Apagar dados")
            copiaActivity.click("Apagar dados")
            copiaActivity.shows("Dados excluídos.")

            awaitCondition { runBlocking { db.dao().settingsValue()?.timezone == "America/Manaus" } }
            assertEquals("lápide LGPD preservada", 1, runBlocking { db.adegaCustomers().erasedClients().size })
            assertEquals(BotSettingsEntity(paused = true, timezone = "America/Manaus"), runBlocking { db.dao().settingsValue() })
            assertFalse("apagar dados não pode religar o robô", messaging.operationalEnabled)
            assertTrue("apagar dados mantém o robô pausado", messaging.paused)
        } finally {
            messaging.clearLocalData()
            TimeZone.setDefault(previousTimeZone)
        }
    }
}

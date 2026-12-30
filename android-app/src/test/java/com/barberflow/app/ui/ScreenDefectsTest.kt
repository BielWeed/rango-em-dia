package com.barberflow.app.ui

import android.content.Context
import android.os.Looper
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.acknowledgeUncertainAndWarnings
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.diagnostics.DiagnosticReport
import com.barberflow.app.diagnostics.DiagnosticSafetySnapshot
import com.barberflow.app.instalacao.settingsActivityLauncher
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.respostaNaoEnviada
import com.barberflow.app.ui.FeedbackNotice
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.writeDiagnosticJsonToUri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Testes de regressão em Robolectric/Compose para rotação, validação de telefone e acessibilidade.
 * Cada método usa [FreshSandboxRunner] porque lê dados do Room e realiza `recreate()`.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class ScreenDefectsTest : ShellHarness() {

    private class QueryGate {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
    }

    private class GatedOutboxDb(context: Context) {
        private val activeGate = AtomicReference<QueryGate?>()
        private val allReleases = ConcurrentLinkedQueue<CountDownLatch>()
        val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .setQueryCallback(
                RoomDatabase.QueryCallback { sql, _ ->
                    if (Looper.myLooper() == Looper.getMainLooper()) return@QueryCallback
                    val normalized = sql.trimStart()
                    val isOutboxUpdate = normalized.startsWith("UPDATE", ignoreCase = true) &&
                        normalized.contains("outbox", ignoreCase = true)
                    if (!isOutboxUpdate) return@QueryCallback
                    val gate = activeGate.get() ?: return@QueryCallback
                    if (activeGate.compareAndSet(gate, null)) {
                        gate.entered.countDown()
                        gate.release.segura()
                    }
                },
                Executor { it.run() },
            )
            .build()
            .also { it.openHelper.writableDatabase }

        fun armOutboxUpdate(): QueryGate = QueryGate().also {
            allReleases.add(it.release)
            activeGate.set(it)
        }

        fun release(gate: QueryGate) {
            activeGate.compareAndSet(gate, null)
            gate.release.countDown()
        }

        fun releaseAll() {
            activeGate.getAndSet(null)?.release?.countDown()
            allReleases.forEach { it.countDown() }
            allReleases.clear()
        }
    }

    private fun closeLocalDb(session: GatedOutboxDb) {
        session.releaseAll()
        controller?.let { runCatching { it.pause().stop().destroy() } }
        shadowOf(Looper.getMainLooper()).idle()
        controller = null
        ShellTestActivity.database = db
        session.db.close()
    }

    private fun recreateActivity(): ShellTestActivity {
        ShellTestActivity.initial = null
        val active = requireNotNull(controller)
        active.recreate()
        settle()
        return active.get()
    }

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    private fun ShellTestActivity.clickByContentDescription(description: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                        .any { desc -> desc == description || desc.startsWith("$description, ") }
                }
        } ?: error("nenhum botão com descrição '$description' na tela; textos: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$description' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.clickPrefix(prefix: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.startsWith(prefix) }
                }
        } ?: error("nenhum botão começando com '$prefix' na tela; textos: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$prefix' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.findVerticalScrollable(): SemanticsNode =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsProperties.VerticalScrollAxisRange) &&
                node.config.contains(SemanticsActions.ScrollBy)
        } ?: error("nenhum contêiner rolável vertical na tela; textos: ${texts(this)}")

    private fun ShellTestActivity.verticalScrollValue(): Float =
        findVerticalScrollable().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun ShellTestActivity.awaitVerticalScroll(predicate: (Float) -> Boolean): Float {
        var value = verticalScrollValue()
        var tries = 0
        while (!predicate(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = verticalScrollValue()
        }
        return value
    }

    private fun ShellTestActivity.scrollVerticallyBy(deltaY: Float) {
        val node = findVerticalScrollable()
        val ok = node.config[SemanticsActions.ScrollBy].action!!.invoke(0f, deltaY)
        check(ok) { "rolagem vertical recusada ($deltaY)" }
        repeat(4) { settle() }
    }

    private fun ShellTestActivity.findTextField(label: String): SemanticsNode =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts(this)}")

    private fun ShellTestActivity.setText(label: String, value: String) {
        val node = findTextField(label)
        val ok = node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$label' recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.editableText(label: String): String =
        findTextField(label).config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun ShellTestActivity.isSelected(label: String): Boolean =
        roots(this).asReversed().flatMap { it.walk().toList() }.any { node ->
            node.config.getOrNull(SemanticsProperties.Selected) == true &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    private fun ShellTestActivity.assertLabeledSwitch(expectedLabel: String) {
        val switches = roots(this).flatMap { it.walk().toList() }
            .filter { it.config.contains(SemanticsProperties.ToggleableState) }
        assertTrue("esperava ao menos um Switch na tela; textos: ${texts(this)}", switches.isNotEmpty())
        val matching = switches.firstOrNull { node ->
            val role = node.config.getOrNull(SemanticsProperties.Role)
            val nodeTexts = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            val descriptions = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            role == Role.Switch && (
                nodeTexts.any { it.contains(expectedLabel) } ||
                    descriptions.any { it.contains(expectedLabel) }
                )
        }
        assertNotNull(
            "esperava Switch com Role.Switch e rótulo '$expectedLabel'; encontrados: ${
                switches.map {
                    Triple(
                        it.config.getOrNull(SemanticsProperties.Role),
                        it.config.getOrNull(SemanticsProperties.Text)?.map { t -> t.text },
                        it.config.getOrNull(SemanticsProperties.ContentDescription),
                    )
                }
            }",
            matching,
        )
    }

    @Config(sdk = [34], qualifiers = "w360dp-h400dp")
    @Test
    fun `navigating between Instalacao items starts the next item at the top`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("conversas_ui", Context.MODE_PRIVATE).edit().clear().commit()

        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        activity.click("Ferramentas de suporte")
        activity.shows("Saúde do sistema")

        activity.scrollVerticallyBy(600f)
        val scrollInFuncionamento = activity.awaitVerticalScroll { it > 0f }
        assertTrue(
            "Funcionamento precisa estar rolado antes de trocar para outro item; scroll=$scrollInFuncionamento",
            scrollInFuncionamento > 0f,
        )

        activity.clickByContentDescription("Voltar")
        // O item seguinte (Ajuda) também tem de abrir no topo.
        activity.click("Ajuda")
        activity.shows("Primeiros passos da casa")
        assertEquals(
            "novo item da Instalação deve abrir no topo sem herdar rolagem do item anterior",
            0f,
            activity.verticalScrollValue(),
            0.01f,
        )
    }

    @Test
    fun `rotation preserves unsaved timezone selection in Hora da cidade when saved zone is not Brasilia`() {
        runBlocking {
            db.dao().saveSettings(BotSettingsEntity(timezone = "America/Manaus"))
        }

        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.HORA)))
        activity.shows("Atual: Amazonas, Rondônia e Roraima", "Acre", "Salvar horário")
        settle()
        assertTrue(
            "o fuso salvo (Manaus) deve começar selecionado antes de o barbeiro tocar",
            activity.isSelected("Amazonas, Rondônia e Roraima"),
        )

        // Escolhe Acre sem salvar e gira a tela: a emissão assíncrona de Manaus não pode descartar a escolha.
        activity.click("Acre")
        assertTrue(activity.isSelected("Acre"))
        assertFalse(activity.isSelected("Amazonas, Rondônia e Roraima"))

        val rotated = recreateActivity()
        rotated.shows("Atual: Amazonas, Rondônia e Roraima", "Acre")
        Thread.sleep(50)
        settle()
        assertTrue("a escolha não salva (Acre) precisa sobreviver à rotação", rotated.isSelected("Acre"))
        assertFalse(rotated.isSelected("Amazonas, Rondônia e Roraima"))
        assertEquals("America/Manaus", runBlocking { db.dao().settingsValue()?.timezone })

        // Também funciona ao escolher Horário de Brasília sem salvar e girar.
        rotated.click("Horário de Brasília")
        assertTrue(rotated.isSelected("Horário de Brasília"))
        val rotatedBrasilia = recreateActivity()
        rotatedBrasilia.shows("Atual: Amazonas, Rondônia e Roraima", "Horário de Brasília")
        Thread.sleep(50)
        settle()
        assertTrue(
            "a escolha não salva (Horário de Brasília) precisa sobreviver à rotação",
            rotatedBrasilia.isSelected("Horário de Brasília"),
        )
        assertFalse(rotatedBrasilia.isSelected("Amazonas, Rondônia e Roraima"))

        // Salvar finalmente grava o novo fuso e libera a sincronização com o banco.
        rotatedBrasilia.click("Acre")
        rotatedBrasilia.click("Salvar horário")
        rotatedBrasilia.shows("Atual: Acre")
        val saved = awaitDb({ db.dao().settingsValue() }, { it?.timezone == "America/Rio_Branco" })
        assertEquals("America/Rio_Branco", saved?.timezone)
    }

    @Test
    fun `rotation keeps client edit and the client conversation sheet open`() {
        val chatId = "wa:" + "8".repeat(56) + "12345678"
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Maria", "34991234567"))
            db.dao().saveMessagingBinding(MessagingBindingEntity(chatId, "Lucas Zap", "c1", paused = true, lastSeenAt = 500))
        }

        // 1) ClientesScreen: edição de cliente sobrevive à rotação
        val clientes = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        clientes.showsUnmerged("Maria")
        clientes.clickLinha("Maria")
        clientes.click("Editar")
        clientes.shows("Editar cliente", "Salvar cliente")
        val clientesRotated = recreateActivity()
        clientesRotated.shows("Editar cliente", "Salvar cliente")

        // 2) Folha de uma pessoa em Clientes (era o menu ⋮ da Conversas): aberta, sobrevive à rotação
        val conversas = relaunch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        conversas.showsUnmerged("Maria")
        conversas.clickLinha("Maria")
        conversas.shows("Corrigir", "Lucas Zap")
        val conversasRotated = recreateActivity()
        conversasRotated.shows("Corrigir", "Lucas Zap")
    }

    @Test
    fun `client phone validation rejects invalid phones and accepts empty or valid ones in Clientes`() {
        val phoneErrorText = "Informe de 8 a 15 dígitos, sem letras, ou deixe em branco."

        val clientes = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        // Sem nenhum cliente, o botão flutuante some e o cadastro fica no meio da tela ("Cadastrar à mão").
        clientes.click("Cadastrar à mão")
        clientes.shows("Adicionar cliente")
        clientes.setText("Nome", "João")

        for (invalid in listOf("abc", "1", "---")) {
            clientes.setText("Telefone", invalid)
            clientes.click("Adicionar cliente")
            clientes.shows(phoneErrorText)
            Thread.sleep(100)
            settle()
            assertTrue("telefone inválido '$invalid' não pode salvar cliente", runBlocking { db.dao().clients().first() }.isEmpty())
        }

        // Vazio continua permitido
        clientes.setText("Telefone", "")
        clientes.click("Adicionar cliente")
        clientes.shows("Cliente salvo.")
        val savedEmpty = awaitDb({ db.dao().clients().first() }, { it.size == 1 })
        assertEquals("João", savedEmpty.single().name)
        assertEquals("", savedEmpty.single().phone)

        clientes.click("Novo cliente")
        clientes.setText("Nome", "Pedro")
        clientes.setText("Telefone", "(34) 99123-4567")
        clientes.click("Adicionar cliente")
        val allClients = awaitDb({ db.dao().clients().first() }, { it.size == 2 })
        assertEquals("(34) 99123-4567", allClients.first { it.name == "Pedro" }.phone)
    }

    @Test(timeout = 30_000)
    fun `rotating while acknowledging uncertain outbox in Funcionamento finishes clearing warnings and keeps notice`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        preparaTrava(context, semAnimacao = true)
        val settings = MessagingSettings(context)
        val session = GatedOutboxDb(context)
        val dbLocal = session.db
        ShellTestActivity.database = dbLocal
        try {
            runBlocking {
                dbLocal.dao().enqueue(
                    OutboxEntity(
                        id = "out-func-rot",
                        conversationId = "chat-func-rot",
                        body = "Pedido confirmado para terça.",
                        deduplicationKey = "dedup-func-rot",
                        state = "UNCERTAIN",
                    ),
                )
            }
            settings.recordDismissedConfirmationWarning("Confirmação pode não ter chegado ao cliente.")

            val dest = AppNavigationState()
                .navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO))
            val activity = launch(dest)
            activity.shows("Último aviso do robô", "Já conferi")

            val rotated: ShellTestActivity
            val gate = session.armOutboxUpdate()
            try {
                activity.click("Já conferi")
                assertTrue(
                    "esperava a confirmação atualizar a outbox",
                    gate.entered.await(10, TimeUnit.SECONDS),
                )
                rotated = recreateActivity()
            } finally {
                session.release(gate)
            }

            assertEquals(
                "resposta incerta precisa ficar marcada como conferida apesar do giro",
                "FAILED",
                awaitDb({ dbLocal.dao().outboxMessage("out-func-rot")?.state }, { it == "FAILED" }),
            )
            rotated.shows(
                "Respostas incertas e avisos de confirmação marcados como conferidos. " +
                    "Nada foi reenviado.",
            )
            assertTrue(
                "avisos de confirmação descartados precisam ser limpos apesar do giro",
                settings.dismissedConfirmationWarnings.isEmpty(),
            )
        } finally {
            closeLocalDb(session)
            settings.clearDismissedConfirmationWarnings()
        }
    }

    @Test(timeout = 30_000)
    fun `rotating while acknowledging uncertain outbox in HealthPanel finishes clearing warnings and keeps notice`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        preparaTrava(context, semAnimacao = true)
        val settings = MessagingSettings(context)
        val session = GatedOutboxDb(context)
        val dbLocal = session.db
        ShellTestActivity.database = dbLocal
        try {
            runBlocking {
                dbLocal.dao().enqueue(
                    OutboxEntity(
                        id = "out-health-rot",
                        conversationId = "chat-health-rot",
                        body = "Pedido confirmado para quarta.",
                        deduplicationKey = "dedup-health-rot",
                        state = "UNCERTAIN",
                    ),
                )
            }
            settings.recordDismissedConfirmationWarning("Confirmação pendente no suporte.")

            val dest = AppNavigationState()
                .navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO))
            val activity = launch(dest)
            activity.shows("Ferramentas de suporte")
            activity.click("Ferramentas de suporte")
            activity.shows(
                "Saúde do sistema",
                "Estado atualizado localmente.",
                "Confira as conversas com resultado incerto.",
            )

            val ackButtons = roots(activity).asReversed().flatMap { it.walk().toList() }
                .filter { node ->
                    node.config.contains(SemanticsActions.OnClick) &&
                        node.walk().any { child ->
                            child.config.getOrNull(SemanticsProperties.Text).orEmpty()
                                .any { it.text == "Já conferi" }
                        }
                }
            assertEquals(
                "esperava o botão Já conferi em Funcionamento e em Saúde do sistema",
                2,
                ackButtons.size,
            )
            val healthAckNode = ackButtons.last()

            val rotated: ShellTestActivity
            val gate = session.armOutboxUpdate()
            try {
                check(healthAckNode.config[SemanticsActions.OnClick].action!!.invoke()) {
                    "botão 'Já conferi' recusou o toque"
                }
                settle()
                assertTrue(
                    "esperava a confirmação atualizar a outbox",
                    gate.entered.await(10, TimeUnit.SECONDS),
                )
                rotated = recreateActivity()
            } finally {
                session.release(gate)
            }

            assertEquals(
                "resposta incerta precisa ficar marcada como conferida apesar do giro",
                "FAILED",
                awaitDb(
                    { dbLocal.dao().outboxMessage("out-health-rot")?.state },
                    { it == "FAILED" },
                ),
            )
            rotated.shows(
                "Respostas incertas e avisos de confirmação marcados como conferidos. " +
                    "Nada foi reenviado.",
            )
            assertTrue(
                "avisos de confirmação descartados precisam ser limpos apesar do giro",
                settings.dismissedConfirmationWarnings.isEmpty(),
            )
        } finally {
            closeLocalDb(session)
            settings.clearDismissedConfirmationWarnings()
        }
    }

    @Test(timeout = 30_000)
    fun `acknowledgeUncertainAndWarnings holds processingMutex while clearing warnings and skips clearing during maintenance`() {
        runBlocking {
            db.dao().enqueue(
                OutboxEntity(
                    id = "out-mutex-1",
                    conversationId = "chat-mutex-1",
                    body = "Pedido confirmado.",
                    deduplicationKey = "dedup-mutex-1",
                    state = "UNCERTAIN",
                ),
            )
        }

        val clearCalledInMaintenance = AtomicBoolean(false)
        val enteredMaintenance = CompletableDeferred<Unit>()
        val releaseMaintenance = CompletableDeferred<Unit>()
        val maintenanceJob = CoroutineScope(Dispatchers.IO).launch {
            DataMaintenanceLock.withMaintenance {
                enteredMaintenance.complete(Unit)
                releaseMaintenance.await()
            }
        }
        try {
            runBlocking { withTimeout(5_000L) { enteredMaintenance.await() } }
            val refused = runCatching {
                runBlocking {
                    withTimeout(5_000L) {
                        acknowledgeUncertainAndWarnings(db) {
                            clearCalledInMaintenance.set(true)
                            1 to Unit
                        }
                    }
                }
            }.exceptionOrNull()
            assertTrue("esperava FeedbackNotice durante manutenção; veio $refused", refused is FeedbackNotice)
            assertEquals("Não foi possível marcar como conferido agora. Tente novamente.", refused?.message)
            assertFalse("não pode limpar avisos durante manutenção", clearCalledInMaintenance.get())
            assertEquals("UNCERTAIN", runBlocking { db.dao().outboxMessage("out-mutex-1")?.state })
        } finally {
            releaseMaintenance.complete(Unit)
            val joined = runCatching { runBlocking { withTimeout(5_000L) { maintenanceJob.join() } } }.isSuccess
            if (!joined && maintenanceJob.isActive) maintenanceJob.cancel()
        }

        var mutexLockedDuringClear = false
        var tryLockSucceededDuringClear = true
        val (counts, _) = runBlocking {
            withTimeout(5_000L) {
                acknowledgeUncertainAndWarnings(db) {
                    mutexLockedDuringClear = DataMaintenanceLock.processingMutex.isLocked
                    tryLockSucceededDuringClear = DataMaintenanceLock.processingMutex.tryLock()
                    if (tryLockSucceededDuringClear) {
                        DataMaintenanceLock.processingMutex.unlock()
                    }
                    1 to Unit
                }
            }
        }
        assertTrue("limpeza de avisos precisa rodar sob processingMutex", mutexLockedDuringClear)
        assertFalse("outro lote não pode adquirir processingMutex antes da limpeza terminar", tryLockSucceededDuringClear)
        assertEquals(1 to 1, counts)
        assertEquals("FAILED", runBlocking { db.dao().outboxMessage("out-mutex-1")?.state })
    }

    @Test(timeout = 30_000)
    fun `writeDiagnosticJsonToUri builds payload before opening destination and finishes despite cancellation`() {
        val expected = runBlocking {
            DiagnosticReport.capture(db, DiagnosticSafetySnapshot(true, false, false, true, true, false, 34, 1))
        }

        val openedOnFailure = AtomicBoolean(false)
        val failure = runCatching {
            runBlocking {
                writeDiagnosticJsonToUri(
                    captureReport = { throw IllegalStateException("falha simulada") },
                    openOutput = {
                        openedOnFailure.set(true)
                        ByteArrayOutputStream()
                    },
                )
            }
        }.exceptionOrNull()
        assertTrue("esperava propagar a falha da captura; veio $failure", failure is IllegalStateException)
        assertFalse("não pode abrir/truncar destino antes da captura concluir", openedOnFailure.get())

        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val out = ByteArrayOutputStream()
        val job = CoroutineScope(Dispatchers.IO).launch {
            writeDiagnosticJsonToUri(
                captureReport = {
                    entered.complete(Unit)
                    release.await()
                    expected
                },
                openOutput = { out },
            )
        }
        try {
            runBlocking { withTimeout(5_000L) { entered.await() } }
            job.cancel()
        } finally {
            release.complete(Unit)
            val joined = runCatching { runBlocking { withTimeout(5_000L) { job.join() } } }.isSuccess
            if (!joined && job.isActive) job.cancel()
        }
        assertEquals(expected.toJson(), out.toString(Charsets.UTF_8.name()))
    }

    @Test(timeout = 30_000)
    fun `Funcionamento opens without blocking on operationalLock and loads diagnostic and dismissed warning on IO`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        preparaTrava(context, semAnimacao = true)
        val settings = MessagingSettings(context)
        val warning = "Confirmação gravada para Ana não foi enviada."
        val holdLock = CountDownLatch(1)
        val lockAcquired = CountDownLatch(1)
        var locker: Thread? = null
        try {
            settings.clearLocalData()
            settings.recordDismissedConfirmationWarning(warning, System.currentTimeMillis() - 60_000L)
            settings.recordOperationalResult(com.barberflow.app.messaging.SendResult.Sent)

            locker = thread(start = true) {
                settings.underOperationalLock {
                    lockAcquired.countDown()
                    holdLock.segura()
                }
            }
            assertTrue("thread de fundo deve segurar operationalLock", lockAcquired.await(10, TimeUnit.SECONDS))

            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
            activity.shows("Como está o robô", "Último aviso do robô", "Conferindo avisos…")
            activity.doesNotShow(warning, "Nenhum aviso até agora.")
            confereTrava()

            holdLock.countDown()
            locker.join(10_000)
            locker = null

            activity.shows(warning, "O robô respondeu a última mensagem.")
            confereTrava()
        } finally {
            holdLock.countDown()
            locker?.join(10_000)
            settings.clearLocalData()
        }
    }

    @Test(timeout = 30_000)
    fun `Funcionamento hides generic unsent confirmation diagnostic while warning is visible and clears both on Ja conferi`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        preparaTrava(context, semAnimacao = true)
        val settings = MessagingSettings(context)
        val warning = respostaNaoEnviada("Ana Paula")
        try {
            settings.clearLocalData()
            assertTrue(settings.recordUnsentConfirmationWarningIfNew("Ana Paula", listOf("reply:func-lgpd-1")))
            assertEquals(warning, settings.lastDiagnostic)

            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
            activity.shows(
                "1 confirmação de pedido não foi enviada — confira no WhatsApp",
                "Último aviso do robô",
                warning,
                "Já conferi",
            )
            activity.doesNotShow("Nenhum aviso até agora.")
            confereTrava()

            activity.click("Já conferi")
            activity.shows(
                "Avisos de confirmação marcados como conferidos. Nada foi reenviado.",
                "Nenhum aviso até agora.",
            )
            activity.doesNotShow(warning, "Já conferi")
            assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
            assertEquals("Nenhum evento", settings.lastDiagnostic)
            assertEquals(0L, settings.lastDiagnosticAt)
            confereTrava()
        } finally {
            settings.clearLocalData()
        }
    }

    @Test(timeout = 30_000)
    fun `rotating HealthPanel preserves battery error feedback until explicit refresh`() {
        val previousLauncher = settingsActivityLauncher
        val batteryError =
            "Não foi possível abrir as configurações de bateria. Abra Configurações › Apps › Rango em Dia."
        fun hasLiveRegion(activity: ShellTestActivity, text: String, expected: LiveRegionMode): Boolean =
            roots(activity).asReversed().flatMap { it.walk().toList() }.any { node ->
                node.config.getOrNull(SemanticsProperties.LiveRegion) == expected &&
                    node.walk().any { child ->
                        child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
                    }
            }
        try {
            settingsActivityLauncher = { _, _ -> throw SecurityException("bloqueado pela ROM") }
            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
            activity.shows("Ferramentas de suporte")
            activity.click("Ferramentas de suporte")
            activity.shows("Saúde do sistema", "Banco v", "Estado atualizado localmente.")

            activity.click("Conferir configurações de bateria")
            activity.shows(batteryError)
            assertTrue(
                "erro ao abrir bateria deve anunciar como Assertive",
                hasLiveRegion(activity, batteryError, LiveRegionMode.Assertive),
            )

            val rotated = recreateActivity()
            rotated.shows("Saúde do sistema", "Banco v", batteryError)
            fun hasLoadingBar(target: ShellTestActivity): Boolean =
                roots(target).asReversed().flatMap { it.walk().toList() }
                    .any { it.config.contains(SemanticsProperties.ProgressBarRangeInfo) }
            var tries = 0
            while (hasLoadingBar(rotated) && tries++ < 200) {
                Thread.sleep(25)
                settle()
            }
            assertFalse(
                "esperava o fim da recarga do HealthPanel após rotação (LinearProgressIndicator ainda visível)",
                hasLoadingBar(rotated),
            )
            settle()
            rotated.shows(batteryError)
            rotated.doesNotShow("Estado atualizado localmente.")
            assertTrue(
                "erro preservado após rotação deve continuar Assertive",
                hasLiveRegion(rotated, batteryError, LiveRegionMode.Assertive),
            )

            rotated.click("Atualizar diagnóstico")
            rotated.shows("Estado atualizado localmente.")
            rotated.doesNotShow(batteryError)
            assertTrue(
                "atualização manual deve voltar a anunciar como Polite",
                hasLiveRegion(rotated, "Estado atualizado localmente.", LiveRegionMode.Polite),
            )
        } finally {
            settingsActivityLauncher = previousLauncher
        }
    }
}

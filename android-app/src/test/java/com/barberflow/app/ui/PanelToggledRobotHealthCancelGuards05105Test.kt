package com.barberflow.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.HealthPanel
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.instalacao.FuncionamentoPanel
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.screens.InstalacaoScreen
import com.barberflow.app.screens.ScreenHost
import com.barberflow.app.ui.shell.ScreenColumn
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Supplier

private const val ACK_SUCCESS_05105 =
    "Respostas incertas marcadas como conferidas. Nada foi reenviado."
private const val ACK_LOCK_ERROR_05105 =
    "Não foi possível marcar como conferido agora. Tente novamente."
private const val EXPORT_SUCCESS_05105 =
    "Diagnóstico salvo no destino escolhido. Nenhum arquivo foi enviado ao suporte."
private const val EXPORT_ERROR_05105 =
    "Arquivo não concluído. Escolha outro destino e tente novamente."
private const val SAVE_DIAGNOSTIC_BUTTON_05105 = "Salvar diagnóstico sem dados pessoais"

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class PanelToggledRobotHealthCancelGuards05105Test : ClientesHarness() {

    private val openDbs = mutableListOf<AppDatabase>()
    private var keysDir: File? = null

    @After
    fun tearDown() {
        ActivationRuntime.resetForTest()
        openDbs.forEach { runCatching { it.close() } }
        openDbs.clear()
        keysDir?.deleteRecursively()
        keysDir = null
    }

    private fun openInMemoryDb(): AppDatabase =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs += it }

    private fun awaitCondition(description: String, timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            settle()
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20L)
        }
        settle()
        assertTrue("tempo esgotado ($description); textos=${texts()}", condition())
    }

    private fun awaitHealthLoaded() {
        awaitCondition("HealthPanel concluiu leitura") {
            texts().contains("Estado atualizado localmente.") &&
                descriptions().none { it == "Carregando diagnóstico…" }
        }
    }

    private fun seedUncertainOutbox(database: AppDatabase, id: String) = runBlocking {
        database.dao().enqueue(
            OutboxEntity(
                id = id,
                conversationId = "chat-$id",
                body = "Mensagem de teste",
                deduplicationKey = "dedupe-$id",
                state = "UNCERTAIN",
                attempts = 1,
                createdAt = 1_700_000_000_000L,
            ),
        )
    }

    private fun robotSwitchNode(): SemanticsNode =
        allNodes().firstOrNull { it.config.contains(SemanticsProperties.ToggleableState) }
            ?: error("switch do robô não encontrado; textos=${texts()}")

    private fun prepareReadyRobot(context: Context, db: AppDatabase) {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val now = Instant.parse("2026-12-20T12:00:00Z")
        val expiresAt = Instant.parse("2027-12-20T12:00:00Z")
        val tempKeysDir = File(context.cacheDir, "test-keys-05105-${System.nanoTime()}").apply { mkdirs() }
        keysDir = tempKeysDir
        val keys = TestKeys(tempKeysDir)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val controller = ActivationController(
            MemoryActivationStore(),
            keys.verifier,
            { deviceId },
            MemoryClockStore(),
            clock = { now },
        )
        runBlocking {
            controller.initialize()
            assertEquals(ActivationResult.ACTIVATED, controller.activate(keys.paidToken(deviceId, now, expiresAt)))
            db.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste"))
        }
        ActivationRuntime.setForTest(controller)
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
        )
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                applicationInfo = ApplicationInfo().apply {
                    packageName = WHATSAPP_BUSINESS_PACKAGE
                    enabled = true
                }
            },
        )
        MessagingSettings(context).apply {
            operationalEnabled = true
            setListenerConnected(true)
            paused = false
        }
    }

    @Test(timeout = 30_000)
    fun `InstalacaoScreen clears toggledRobot on next poll when real status returns to previous polledRobot`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = openInMemoryDb()
        prepareReadyRobot(context, database)

        mostrar {
            val scope = rememberCoroutineScope()
            InstalacaoScreen(
                db = database,
                data = fakeAppData(),
                host = ScreenHost(
                    busy = false,
                    execute = { block -> scope.launch { block() } },
                    navigate = {},
                ),
                onBack = {},
                onOpen = {},
            )
        }

        awaitCondition("switch do robô deve iniciar ligado") {
            robotSwitchNode().config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.On
        }

        tocar(robotSwitchNode(), "switch do robô")
        awaitCondition("toggledRobot deve refletir desligado após toque") {
            robotSwitchNode().config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.Off
        }

        // O estado real volta para o mesmo estado anterior (ligado) antes do próximo poll de 1,5 s:
        // polledRobot é igual ao de antes do toggle, então só clearAfterPollSeq destrava toggledRobot.
        MessagingSettings(context).paused = false
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_600L))
        awaitCondition("próximo poll deve limpar toggledRobot e voltar a exibir ligado") {
            robotSwitchNode().config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.On
        }
    }

    @Test(timeout = 30_000)
    fun `HealthPanel unmounted in flight during Ja conferi returns success message to hostExecute`() {
        val database = openInMemoryDb()
        seedUncertainOutbox(database, "out-05105-ack-ok")

        val showPanel = mutableStateOf(true)
        val actionStarted = CountDownLatch(1)
        val releaseAction = CompletableDeferred<Unit>()
        val actionDone = CountDownLatch(1)
        val returnedMessage = AtomicReference<String?>(null)
        val thrownError = AtomicReference<Throwable?>(null)
        val acknowledgedCallbacks = AtomicInteger(0)

        try {
            mostrar {
                val hostScope = rememberCoroutineScope()
                val hostExecute: (suspend () -> String) -> Unit = { block ->
                    hostScope.launch(Dispatchers.IO) {
                        actionStarted.countDown()
                        releaseAction.await()
                        try {
                            returnedMessage.set(block())
                        } catch (error: Throwable) {
                            thrownError.set(error)
                        } finally {
                            actionDone.countDown()
                        }
                    }
                }
                ScreenColumn {
                    if (showPanel.value) {
                        HealthPanel(
                            db = database,
                            onAcknowledged = { acknowledgedCallbacks.incrementAndGet() },
                            hostExecute = hostExecute,
                        )
                    }
                }
            }
            awaitHealthLoaded()
            mostra("Já conferi")

            clicar("Já conferi")
            awaitCondition("hostExecute iniciou ação de Já conferi") { actionStarted.count == 0L }

            showPanel.value = false
            settle()
            naoMostra("Saúde do sistema")

            releaseAction.complete(Unit)
            awaitCondition("ação de Já conferi concluiu após desmonte") { actionDone.count == 0L }

            assertNull("não esperava erro no sucesso de Já conferi", thrownError.get())
            assertEquals(
                "HealthPanel desmontado deve devolver o texto de sucesso ao hostExecute em vez de vazio",
                ACK_SUCCESS_05105,
                returnedMessage.get(),
            )
            assertEquals(
                "onAcknowledged não deve ser chamado após o HealthPanel desmontar",
                0,
                acknowledgedCallbacks.get(),
            )
            assertEquals(
                "resposta incerta precisa ficar marcada como conferida",
                "FAILED",
                runBlocking { database.dao().outboxMessage("out-05105-ack-ok")?.state },
            )
        } finally {
            releaseAction.complete(Unit)
        }
    }

    @Test(timeout = 30_000)
    fun `HealthPanel unmounted in flight during Ja conferi rethrows FeedbackNotice to hostExecute`() {
        val database = openInMemoryDb()
        seedUncertainOutbox(database, "out-05105-ack-err")

        val showPanel = mutableStateOf(true)
        val actionStarted = CountDownLatch(1)
        val releaseAction = CompletableDeferred<Unit>()
        val actionDone = CountDownLatch(1)
        val returnedMessage = AtomicReference<String?>(null)
        val thrownError = AtomicReference<Throwable?>(null)
        val maintenanceEntered = CountDownLatch(1)
        val releaseMaintenance = CompletableDeferred<Unit>()
        val maintenanceDone = CountDownLatch(1)
        var maintenanceRunner: Thread? = null

        try {
            mostrar {
                val hostScope = rememberCoroutineScope()
                val hostExecute: (suspend () -> String) -> Unit = { block ->
                    hostScope.launch(Dispatchers.IO) {
                        actionStarted.countDown()
                        releaseAction.await()
                        try {
                            returnedMessage.set(block())
                        } catch (error: Throwable) {
                            thrownError.set(error)
                        } finally {
                            actionDone.countDown()
                        }
                    }
                }
                ScreenColumn {
                    if (showPanel.value) {
                        HealthPanel(
                            db = database,
                            hostExecute = hostExecute,
                        )
                    }
                }
            }
            awaitHealthLoaded()
            mostra("Já conferi")

            clicar("Já conferi")
            awaitCondition("hostExecute iniciou ação de Já conferi") { actionStarted.count == 0L }

            showPanel.value = false
            settle()
            naoMostra("Saúde do sistema")

            val runner = Thread {
                runBlocking {
                    DataMaintenanceLock.withMaintenance {
                        maintenanceEntered.countDown()
                        releaseMaintenance.await()
                    }
                }
                maintenanceDone.countDown()
            }
            maintenanceRunner = runner
            runner.start()
            awaitCondition("manutenção adquiriu trava do DataMaintenanceLock") {
                maintenanceEntered.count == 0L && DataMaintenanceLock.isMaintenanceActive
            }

            releaseAction.complete(Unit)
            awaitCondition("ação de Já conferi terminou com FeedbackNotice") { actionDone.count == 0L }

            assertNull("erro em HealthPanel desmontado não deve retornar mensagem de sucesso", returnedMessage.get())
            val failure = thrownError.get()
            assertTrue(
                "HealthPanel desmontado deve relançar FeedbackNotice ao hostExecute; veio: $failure",
                failure is FeedbackNotice,
            )
            assertEquals(ACK_LOCK_ERROR_05105, failure?.message)
        } finally {
            releaseAction.complete(Unit)
            releaseMaintenance.complete(Unit)
            maintenanceRunner?.join(10_000)
            awaitCondition("manutenção encerrou limpo") {
                !DataMaintenanceLock.isMaintenanceActive &&
                    (maintenanceEntered.count > 0L || maintenanceDone.count == 0L)
            }
        }
    }

    @Test(timeout = 30_000)
    fun `HealthPanel unmounted in flight during diagnostic export returns success message to hostExecute`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = openInMemoryDb()
        val uri = Uri.parse("content://teste/diagnostico-05105-ok.json")
        val capturedOutput = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStreamSupplier(
            uri,
            Supplier<OutputStream> { capturedOutput },
        )

        val showPanel = mutableStateOf(true)
        val actionStarted = CountDownLatch(1)
        val releaseAction = CompletableDeferred<Unit>()
        val actionDone = CountDownLatch(1)
        val returnedMessage = AtomicReference<String?>(null)
        val thrownError = AtomicReference<Throwable?>(null)

        try {
            mostrar {
                val hostScope = rememberCoroutineScope()
                val hostExecute: (suspend () -> String) -> Unit = { block ->
                    hostScope.launch(Dispatchers.IO) {
                        actionStarted.countDown()
                        releaseAction.await()
                        try {
                            returnedMessage.set(block())
                        } catch (error: Throwable) {
                            thrownError.set(error)
                        } finally {
                            actionDone.countDown()
                        }
                    }
                }
                ScreenColumn {
                    if (showPanel.value) {
                        HealthPanel(
                            db = database,
                            hostExecute = hostExecute,
                        )
                    }
                }
            }
            awaitHealthLoaded()

            clicar(SAVE_DIAGNOSTIC_BUTTON_05105)
            val pickerRequest = shadowOf(activity).nextStartedActivityForResult
            assertNotNull("esperava abertura do seletor de destino para o diagnóstico", pickerRequest)
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, pickerRequest.intent.action)

            shadowOf(activity).receiveResult(
                pickerRequest.intent,
                Activity.RESULT_OK,
                Intent().setData(uri),
            )
            settle()
            awaitCondition("hostExecute iniciou export de diagnóstico") { actionStarted.count == 0L }

            showPanel.value = false
            settle()
            naoMostra("Saúde do sistema")

            releaseAction.complete(Unit)
            awaitCondition("export de diagnóstico concluiu após desmonte") { actionDone.count == 0L }

            assertNull("não esperava erro no sucesso do export", thrownError.get())
            assertEquals(
                "HealthPanel desmontado deve devolver a mensagem de exportação ao hostExecute em vez de vazio",
                EXPORT_SUCCESS_05105,
                returnedMessage.get(),
            )
            assertTrue(
                "diagnóstico JSON precisa ter sido gravado no destino",
                capturedOutput.toString(Charsets.UTF_8.name()).contains("schemaVersion"),
            )
        } finally {
            releaseAction.complete(Unit)
        }
    }

    @Test(timeout = 30_000)
    fun `HealthPanel unmounted in flight during diagnostic export rethrows FeedbackNotice to hostExecute`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = openInMemoryDb()
        val uri = Uri.parse("content://teste/diagnostico-05105-err.json")
        shadowOf(context.contentResolver).registerOutputStreamSupplier(
            uri,
            Supplier<OutputStream> { throw IOException("falha simulada ao abrir destino") },
        )

        val showPanel = mutableStateOf(true)
        val actionStarted = CountDownLatch(1)
        val releaseAction = CompletableDeferred<Unit>()
        val actionDone = CountDownLatch(1)
        val returnedMessage = AtomicReference<String?>(null)
        val thrownError = AtomicReference<Throwable?>(null)

        try {
            mostrar {
                val hostScope = rememberCoroutineScope()
                val hostExecute: (suspend () -> String) -> Unit = { block ->
                    hostScope.launch(Dispatchers.IO) {
                        actionStarted.countDown()
                        releaseAction.await()
                        try {
                            returnedMessage.set(block())
                        } catch (error: Throwable) {
                            thrownError.set(error)
                        } finally {
                            actionDone.countDown()
                        }
                    }
                }
                ScreenColumn {
                    if (showPanel.value) {
                        HealthPanel(
                            db = database,
                            hostExecute = hostExecute,
                        )
                    }
                }
            }
            awaitHealthLoaded()

            clicar(SAVE_DIAGNOSTIC_BUTTON_05105)
            val pickerRequest = shadowOf(activity).nextStartedActivityForResult
            assertNotNull("esperava abertura do seletor de destino para o diagnóstico", pickerRequest)

            shadowOf(activity).receiveResult(
                pickerRequest.intent,
                Activity.RESULT_OK,
                Intent().setData(uri),
            )
            settle()
            awaitCondition("hostExecute iniciou export de diagnóstico") { actionStarted.count == 0L }

            showPanel.value = false
            settle()
            naoMostra("Saúde do sistema")

            releaseAction.complete(Unit)
            awaitCondition("export de diagnóstico falhou após desmonte") { actionDone.count == 0L }

            assertNull("falha no export desmontado não deve retornar sucesso", returnedMessage.get())
            val failure = thrownError.get()
            assertTrue(
                "HealthPanel desmontado deve relançar FeedbackNotice no erro do export; veio: $failure",
                failure is FeedbackNotice,
            )
            assertEquals(EXPORT_ERROR_05105, failure?.message)
        } finally {
            releaseAction.complete(Unit)
        }
    }

    @Test(timeout = 30_000)
    fun `FuncionamentoPanel disables Ferramentas de suporte toggle while busy is true`() {
        val database = openInMemoryDb()
        val busyState = mutableStateOf(false)

        mostrar {
            ScreenColumn {
                FuncionamentoPanel(
                    db = database,
                    zone = ZoneId.of("America/Sao_Paulo"),
                    busy = busyState.value,
                    execute = {},
                )
            }
        }

        awaitCondition("Ferramentas de suporte renderizou recolhido") {
            nodeWithTextOrNull("Ferramentas de suporte") != null
        }
        val initialNode = clickableWithText("Ferramentas de suporte")
        assertTrue("toggle deve iniciar habilitado com busy=false", initialNode.isEnabled())
        assertEquals("Recolhido", initialNode.config.getOrNull(SemanticsProperties.StateDescription))

        busyState.value = true
        settle()

        val disabledWhileCollapsed = clickableWithText("Ferramentas de suporte")
        assertFalse(
            "Ferramentas de suporte deve ficar desabilitado enquanto busy=true",
            disabledWhileCollapsed.isEnabled(),
        )
        assertEquals("Recolhido", disabledWhileCollapsed.config.getOrNull(SemanticsProperties.StateDescription))
        naoMostra("Saúde do sistema")

        busyState.value = false
        settle()
        clicar("Ferramentas de suporte")
        awaitCondition("Ferramentas de suporte abriu após busy=false") {
            texts().contains("Saúde do sistema")
        }

        busyState.value = true
        settle()
        val disabledWhileExpanded = clickableWithText("Ferramentas de suporte")
        assertFalse(
            "Ferramentas de suporte expandido deve ficar desabilitado enquanto busy=true",
            disabledWhileExpanded.isEnabled(),
        )
        assertEquals("Expandido", disabledWhileExpanded.config.getOrNull(SemanticsProperties.StateDescription))
        mostra("Saúde do sistema")
    }
}

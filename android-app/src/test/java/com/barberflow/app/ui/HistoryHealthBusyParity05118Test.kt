package com.barberflow.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.HEALTH_FEEDBACK_ERROR_TAG
import com.barberflow.app.HealthPanel
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.OperationalExecutionState
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.instalacao.settingsActivityLauncher
import com.barberflow.app.ui.shell.ScreenColumn
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Supplier

private const val HEALTH_UPDATED_05118 = "Estado atualizado localmente."
private const val HEALTH_ACK_LABEL_05118 = "Já conferi"
private const val HEALTH_REFRESH_LABEL_05118 = "Atualizar diagnóstico"
private const val HEALTH_BATTERY_LABEL_05118 = "Conferir configurações de bateria"
private const val HEALTH_SAVE_LABEL_05118 = "Salvar diagnóstico sem dados pessoais"
private const val HEALTH_BUSY_EXPORT_05118 =
    "Aguarde a ação atual terminar e salve o diagnóstico novamente."

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class HistoryHealthBusyParity05118Test : ClientesHarness() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val openDbs = mutableListOf<AppDatabase>()
    private var previousLauncher: ((Context, Intent) -> Unit)? = null

    @Before
    fun saveLauncher() {
        previousLauncher = settingsActivityLauncher
    }

    @After
    fun restoreLauncherAndCloseDbs() {
        previousLauncher?.let { settingsActivityLauncher = it }
        openDbs.forEach { runCatching { it.close() } }
        openDbs.clear()
    }

    private fun openInMemoryDb(): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { openDbs += it }

    private fun seedOutbox(db: AppDatabase, id: String, state: String = "UNCERTAIN") = runBlocking {
        db.dao().enqueue(
            OutboxEntity(
                id = id,
                conversationId = "chat-$id",
                body = "Mensagem de teste",
                deduplicationKey = "dedupe-$id",
                state = state,
                attempts = 1,
                createdAt = 1_700_000_000_000L,
            ),
        )
    }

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
        awaitCondition("HealthPanel terminou carregamento") {
            texts().contains(HEALTH_UPDATED_05118) && descriptions().none { it == "Carregando diagnóstico…" }
        }
    }

    private fun invokeOnClickDirectly(node: SemanticsNode) {
        node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        settle()
    }

    private fun hasAnyHealthErrorTag(): Boolean =
        allNodes().any { it.config.getOrNull(SemanticsProperties.TestTag) == HEALTH_FEEDBACK_ERROR_TAG }

    @Test(timeout = 30_000)
    fun `HealthPanel buttons block inFlight and disable during executionState busy`() {
        val database = openInMemoryDb()
        seedOutbox(database, "out-05118", state = "UNCERTAIN")
        val exec = OperationalExecutionState()
        val hostExecuteCalls = AtomicInteger(0)
        val launcherCalls = AtomicInteger(0)
        settingsActivityLauncher = { _, _ -> launcherCalls.incrementAndGet() }

        mostrar {
            CompositionLocalProvider(LocalOperationalExecutionState provides exec) {
                ScreenColumn {
                    HealthPanel(
                        db = database,
                        hostBusy = false,
                        hostExecute = { hostExecuteCalls.incrementAndGet() },
                    )
                }
            }
        }
        awaitHealthLoaded()
        mostra(HEALTH_UPDATED_05118)
        assertTrue(texts().any { it.contains("1 incerta") && it.contains("0 falhas") })

        seedOutbox(database, "out-05118-fail", state = "FAILED")

        exec.inFlight.set(true)
        assertFalse(exec.busy)
        invokeOnClickDirectly(clickableWithText(HEALTH_ACK_LABEL_05118))
        invokeOnClickDirectly(clickableWithText(HEALTH_REFRESH_LABEL_05118))
        invokeOnClickDirectly(clickableWithText(HEALTH_BATTERY_LABEL_05118))
        invokeOnClickDirectly(clickableWithText(HEALTH_SAVE_LABEL_05118))
        assertEquals(0, hostExecuteCalls.get())
        assertTrue(texts().any { it.contains("0 falhas") })
        assertEquals(0, launcherCalls.get())
        assertNull(shadowOf(activity).nextStartedActivityForResult)
        mostra(HEALTH_UPDATED_05118)

        exec.inFlight.set(false)
        exec.onBusyChange(true)
        Snapshot.sendApplyNotifications()
        settle()

        val ackBusy = clickableWithText(HEALTH_ACK_LABEL_05118)
        val refreshBusy = clickableWithText(HEALTH_REFRESH_LABEL_05118)
        val batteryBusy = clickableWithText(HEALTH_BATTERY_LABEL_05118)
        val saveBusy = clickableWithText(HEALTH_SAVE_LABEL_05118)
        assertFalse(ackBusy.isEnabled())
        assertFalse(refreshBusy.isEnabled())
        assertFalse(batteryBusy.isEnabled())
        assertFalse(saveBusy.isEnabled())
        invokeOnClickDirectly(ackBusy)
        invokeOnClickDirectly(refreshBusy)
        invokeOnClickDirectly(batteryBusy)
        invokeOnClickDirectly(saveBusy)
        assertEquals(0, hostExecuteCalls.get())
        assertTrue(texts().any { it.contains("0 falhas") })
        assertEquals(0, launcherCalls.get())
        assertNull(shadowOf(activity).nextStartedActivityForResult)
        mostra(HEALTH_UPDATED_05118)

        exec.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()

        assertTrue(clickableWithText(HEALTH_ACK_LABEL_05118).isEnabled())
        assertTrue(clickableWithText(HEALTH_REFRESH_LABEL_05118).isEnabled())
        assertTrue(clickableWithText(HEALTH_BATTERY_LABEL_05118).isEnabled())
        assertTrue(clickableWithText(HEALTH_SAVE_LABEL_05118).isEnabled())

        clicar(HEALTH_REFRESH_LABEL_05118)
        awaitCondition("Atualizar diagnóstico deve recarregar após liberar busy") {
            texts().any { it.contains("1 falha") }
        }
        awaitHealthLoaded()

        clicar(HEALTH_BATTERY_LABEL_05118)
        assertEquals(1, launcherCalls.get())
        naoMostra(HEALTH_UPDATED_05118)
    }

    @Test(timeout = 30_000)
    fun `HealthPanel export callback rejects result during executionState inFlight and busy`() {
        val database = openInMemoryDb()
        val exec = OperationalExecutionState()
        val hostExecuteCalls = AtomicInteger(0)
        val uri = Uri.parse("content://teste/diagnostico-05118.json")
        val capturedOutput = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStreamSupplier(
            uri,
            Supplier<OutputStream> { capturedOutput },
        )

        mostrar {
            CompositionLocalProvider(LocalOperationalExecutionState provides exec) {
                ScreenColumn {
                    HealthPanel(
                        db = database,
                        hostBusy = false,
                        hostExecute = { hostExecuteCalls.incrementAndGet() },
                    )
                }
            }
        }
        awaitHealthLoaded()
        mostra(HEALTH_UPDATED_05118)

        clicar(HEALTH_SAVE_LABEL_05118)
        val firstRequest = shadowOf(activity).nextStartedActivityForResult
        assertNotNull("esperava abertura do seletor de destino", firstRequest)
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, firstRequest.intent.action)

        exec.inFlight.set(true)
        assertFalse(exec.busy)
        shadowOf(activity).receiveResult(firstRequest.intent, Activity.RESULT_OK, Intent().setData(uri))
        settle()
        assertEquals(0, hostExecuteCalls.get())
        assertEquals(0, capturedOutput.size())
        mostra(HEALTH_BUSY_EXPORT_05118)
        assertTrue(hasAnyHealthErrorTag())

        exec.inFlight.set(false)
        clicar(HEALTH_REFRESH_LABEL_05118)
        awaitCondition("Atualizar diagnóstico limpa aviso de busy antes da segunda tentativa") {
            texts().contains(HEALTH_UPDATED_05118) && !hasAnyHealthErrorTag()
        }

        clicar(HEALTH_SAVE_LABEL_05118)
        val secondRequest = shadowOf(activity).nextStartedActivityForResult
        assertNotNull("esperava segunda abertura do seletor de destino", secondRequest)

        exec.onBusyChange(true)
        Snapshot.sendApplyNotifications()
        settle()
        shadowOf(activity).receiveResult(secondRequest.intent, Activity.RESULT_OK, Intent().setData(uri))
        settle()
        assertEquals(0, hostExecuteCalls.get())
        assertEquals(0, capturedOutput.size())
        mostra(HEALTH_BUSY_EXPORT_05118)
        assertTrue(hasAnyHealthErrorTag())

        exec.onBusyChange(false)
        Snapshot.sendApplyNotifications()
        settle()
        assertTrue(clickableWithText(HEALTH_SAVE_LABEL_05118).isEnabled())
    }
}

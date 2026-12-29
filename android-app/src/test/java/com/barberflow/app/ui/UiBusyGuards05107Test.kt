package com.barberflow.app.ui

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.HEALTH_FEEDBACK_ERROR_TAG
import com.barberflow.app.HealthPanel
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.settingsActivityLauncher
import com.barberflow.app.ui.shell.ScreenColumn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val DOUBLE_TAP_GUARD_MS = 800L
private const val BATTERY_SETTINGS_ERROR_05107 =
    "Não foi possível abrir as configurações de bateria. Abra Configurações › Apps › Rango em Dia."

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class UiBusyGuards05107Test : ClientesHarness() {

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

    private fun isHealthPanelLoaded(): Boolean =
        texts().contains("Estado atualizado localmente.") &&
            descriptions().none { it == "Carregando diagnóstico…" }

    private fun awaitHealthLoaded() {
        awaitCondition("esperava HealthPanel concluir leitura") { isHealthPanelLoaded() }
    }

    private fun hasAnyHealthErrorTag(): Boolean =
        allNodes().any { it.config.getOrNull(SemanticsProperties.TestTag) == HEALTH_FEEDBACK_ERROR_TAG }

    private fun invokeOnClickDirectly(node: SemanticsNode) {
        node.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        settle()
    }

    @Test(timeout = 30_000)
    fun `HealthPanel disables battery settings button during hostBusy without clearing feedback or opening settings`() {
        val database = openInMemoryDb()
        val launcherCalls = AtomicInteger(0)
        settingsActivityLauncher = { _, _ -> throw SecurityException("bloqueado pela ROM") }
        var hostBusy by mutableStateOf(false)

        mostrar {
            ScreenColumn {
                HealthPanel(db = database, hostBusy = hostBusy)
            }
        }
        awaitHealthLoaded()
        mostra("Estado atualizado localmente.")

        clicar("Conferir configurações de bateria")
        mostra(BATTERY_SETTINGS_ERROR_05107)
        assertTrue("erro de bateria deve aparecer no banner de erro", hasAnyHealthErrorTag())

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DOUBLE_TAP_GUARD_MS))
        settingsActivityLauncher = { _, _ -> launcherCalls.incrementAndGet() }

        hostBusy = true
        Snapshot.sendApplyNotifications()
        settle()

        val buttonBusy = clickableWithText("Conferir configurações de bateria")
        assertFalse("botão de bateria deve ficar desabilitado enquanto hostBusy=true", buttonBusy.isEnabled())
        invokeOnClickDirectly(buttonBusy)

        assertEquals("clique com hostBusy=true não pode abrir ajustes de bateria", 0, launcherCalls.get())
        mostra(BATTERY_SETTINGS_ERROR_05107)
        assertTrue("clique com hostBusy=true não pode limpar feedback de erro", hasAnyHealthErrorTag())

        hostBusy = false
        Snapshot.sendApplyNotifications()
        settle()
        awaitCondition("esperava HealthPanel concluir leitura com erro preservado") {
            descriptions().none { it == "Carregando diagnóstico…" } &&
                texts().any { it.contains("Banco v") }
        }

        mostra(BATTERY_SETTINGS_ERROR_05107)
        val buttonIdle = clickableWithText("Conferir configurações de bateria")
        assertTrue("botão de bateria deve reabilitar quando hostBusy=false", buttonIdle.isEnabled())
        tocar(buttonIdle, "Conferir configurações de bateria")

        assertEquals("clique após hostBusy=false deve abrir ajustes de bateria", 1, launcherCalls.get())
        naoMostra(BATTERY_SETTINGS_ERROR_05107)
        assertFalse("abrir ajustes com sucesso deve limpar o feedback anterior", hasAnyHealthErrorTag())
    }

    @Test(timeout = 30_000)
    fun `HealthPanel disables battery settings button during loading without clearing feedback or opening settings`() {
        val gateArmed = AtomicBoolean(false)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val openedDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .setQueryCallback(
                RoomDatabase.QueryCallback { sql, _ ->
                    if (Looper.myLooper() == Looper.getMainLooper()) return@QueryCallback
                    if (sql.contains("FROM clients", ignoreCase = true) && gateArmed.compareAndSet(true, false)) {
                        entered.countDown()
                        release.await(15, TimeUnit.SECONDS)
                    }
                },
                Executor { it.run() },
            )
            .build()
            .also {
                it.openHelper.writableDatabase
                openDbs += it
            }

        val launcherCalls = AtomicInteger(0)
        settingsActivityLauncher = { _, _ -> launcherCalls.incrementAndGet() }

        try {
            mostrar {
                ScreenColumn {
                    HealthPanel(db = openedDb, hostBusy = false)
                }
            }
            awaitHealthLoaded()
            mostra("Estado atualizado localmente.")

            gateArmed.set(true)
            clicar("Atualizar diagnóstico")
            awaitCondition("esperava entrada na consulta do diagnóstico") {
                entered.count == 0L
            }
            awaitCondition("esperava LinearProgressIndicator visível durante recarga (loading=true)") {
                allNodes().any { it.config.contains(SemanticsProperties.ProgressBarRangeInfo) }
            }
            mostra("Estado atualizado localmente.")

            val buttonLoading = clickableWithText("Conferir configurações de bateria")
            assertFalse("botão de bateria deve ficar desabilitado enquanto loading=true", buttonLoading.isEnabled())
            invokeOnClickDirectly(buttonLoading)

            assertEquals("clique com loading=true não pode abrir ajustes de bateria", 0, launcherCalls.get())
            mostra("Estado atualizado localmente.")

            release.countDown()
            awaitHealthLoaded()

            val buttonIdle = clickableWithText("Conferir configurações de bateria")
            assertTrue("botão de bateria deve reabilitar quando loading=false", buttonIdle.isEnabled())
            tocar(buttonIdle, "Conferir configurações de bateria")

            assertEquals("clique após loading=false deve abrir ajustes de bateria", 1, launcherCalls.get())
            naoMostra("Estado atualizado localmente.")
        } finally {
            gateArmed.set(false)
            release.countDown()
        }
    }
}

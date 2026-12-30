package com.barberflow.app.ui

import com.barberflow.app.instalacao.HoraDaCidadePanel
import android.content.Context
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.HEALTH_FEEDBACK_ERROR_TAG
import com.barberflow.app.HealthPanel
import com.barberflow.app.LocalStoreZoneLoaded
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationPanel
import com.barberflow.app.activation.ActivationProblem
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.ActivationUiAttemptState
import com.barberflow.app.activation.ActivationView
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.activation.activationProblemMessage
import com.barberflow.app.activation.activationStatusLine
import com.barberflow.app.activation.activationSuccessMessage
import com.barberflow.app.adega.data.DEFAULT_STORE_ZONE
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.instalacao.FuncionamentoPanel
import com.barberflow.app.instalacao.settingsActivityLauncher
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.RobotDiary
import com.barberflow.app.ui.shell.ScreenColumn
import com.barberflow.app.activation.ActivationPlan
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val DEVICE_COPIED_FEEDBACK_05113 = "Código do aparelho copiado."
private const val HEALTH_UPDATED_LOCALLY_05113 = "Estado atualizado localmente."
private const val HEALTH_BATTERY_ERROR_05113 =
    "Não foi possível abrir as configurações de bateria. Abra Configurações › Apps › Rango em Dia."

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class ActivationHealthFuncionamentoGuards05113Test : ClientesHarness() {

    private val rioBranco: ZoneId = ZoneId.of("America/Rio_Branco")
    private val saoPaulo: ZoneId = DEFAULT_STORE_ZONE
    private val noronha: ZoneId = ZoneId.of("America/Noronha")
    private val openDbs = mutableListOf<AppDatabase>()
    private var keysDir: File? = null

    @Before
    fun setUpAndroidId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
    }

    @After
    fun tearDown() {
        ActivationUiAttemptState.resetForTest()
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

    private fun hasLoadingBar(): Boolean =
        allNodes().any { it.config.contains(SemanticsProperties.ProgressBarRangeInfo) }

    private fun hasHealthErrorTag(): Boolean =
        allNodes().any { it.config.getOrNull(SemanticsProperties.TestTag) == HEALTH_FEEDBACK_ERROR_TAG }

    private fun anyRadioSelected(): Boolean =
        allNodes().any { it.config.getOrNull(SemanticsProperties.Selected) == true }

    // ---- 1) ActivationPanel ----

    @Test(timeout = 30_000)
    fun `ActivationPanel preserves device code copied feedback across unloaded rotation`() {
        var storeZoneLoadedState by mutableStateOf(true)
        var zoneState by mutableStateOf(rioBranco)

        mostrar {
            ScreenColumn {
                CompositionLocalProvider(LocalStoreZoneLoaded provides storeZoneLoadedState) {
                    ActivationPanel(zone = zoneState)
                }
            }
        }

        awaitCondition("ActivationPanel carregou") {
            texts().contains("Código deste aparelho") && nodeWithTextOrNull("Copiar") != null
        }
        clicar("Copiar")
        mostra(DEVICE_COPIED_FEEDBACK_05113)

        // Simula giro antes do fuso carregado: cai no fallback São Paulo, mas storeZoneLoaded=false preserva o feedback.
        storeZoneLoadedState = false
        zoneState = saoPaulo
        Snapshot.sendApplyNotifications()
        settle()
        mostra(DEVICE_COPIED_FEEDBACK_05113)

        recriar()
        mostra(DEVICE_COPIED_FEEDBACK_05113)

        // Fuso real de Rio Branco volta carregado: lastFeedbackZoneId não foi sobrescrito pelo fallback.
        zoneState = rioBranco
        storeZoneLoadedState = true
        Snapshot.sendApplyNotifications()
        settle()
        mostra(DEVICE_COPIED_FEEDBACK_05113)

        // Controle negativo: troca real de fuso já carregado continua limpando feedback informativo.
        zoneState = noronha
        Snapshot.sendApplyNotifications()
        settle()
        awaitCondition("troca real de fuso deve limpar feedback informativo") {
            texts().none { it == DEVICE_COPIED_FEEDBACK_05113 }
        }
    }

    @Test(timeout = 30_000)
    fun `ActivationPanel hides fallback expiration date while storeZoneLoaded is false`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val now = Instant.parse("2026-12-20T12:00:00Z")
        val expiresAt = Instant.parse("2026-12-30T02:30:00Z") // 30/12 em UTC; 29/12 em SP e Rio Branco.
        val tempKeysDir = File(context.cacheDir, "test-keys-05113-${System.nanoTime()}").apply { mkdirs() }
        keysDir = tempKeysDir
        val keys = TestKeys(tempKeysDir)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val activation = ActivationController(
            MemoryActivationStore(),
            keys.verifier,
            { deviceId },
            MemoryClockStore(),
            clock = { now },
        )
        runBlocking {
            activation.initialize()
            assertEquals(ActivationResult.ACTIVATED, activation.activate(keys.paidToken(deviceId, now, expiresAt)))
        }
        ActivationRuntime.setForTest(activation)

        val paidView = ActivationView(
            initialized = true,
            deviceCode = "ABCD",
            activated = true,
            problem = null,
            plan = ActivationPlan.PAID,
            expiresAt = expiresAt,
        )
        val trialView = paidView.copy(plan = ActivationPlan.TRIAL)
        assertFalse(activationStatusLine(paidView, ZoneOffset.UTC, storeZoneLoaded = false).contains("30/12"))
        assertFalse(activationStatusLine(paidView, ZoneOffset.UTC, storeZoneLoaded = false).contains("29/12"))
        assertEquals("Plano pago até quarta-feira, 30/12 às 2h30", activationStatusLine(paidView, ZoneOffset.UTC, storeZoneLoaded = true))
        assertFalse(activationStatusLine(trialView, ZoneOffset.UTC, storeZoneLoaded = false).contains("30/12"))
        assertEquals("Teste grátis até quarta-feira, 30/12 às 2h30", activationStatusLine(trialView, ZoneOffset.UTC, storeZoneLoaded = true))
        assertEquals(
            "Seu plano terminou. Seus dados estão salvos. O atendimento automático parou. Para continuar, fale com a gente.",
            activationProblemMessage(ActivationProblem.PAID_EXPIRED, expiresAt, ZoneOffset.UTC, storeZoneLoaded = false),
        )
        assertTrue(
            activationProblemMessage(ActivationProblem.PAID_EXPIRED, expiresAt, ZoneOffset.UTC, storeZoneLoaded = true)
                .contains("30/12"),
        )
        assertEquals("Pronto! Plano pago ativado.", activationSuccessMessage(paidView, ZoneOffset.UTC, storeZoneLoaded = false))
        assertEquals("Pronto! Teste grátis ativado.", activationSuccessMessage(trialView, ZoneOffset.UTC, storeZoneLoaded = false))
        assertEquals(
            "Pronto! Plano pago ativado até quarta-feira, 30/12 às 2h30.",
            activationSuccessMessage(paidView, ZoneOffset.UTC, storeZoneLoaded = true),
        )

        var storeZoneLoadedState by mutableStateOf(false)
        var zoneState by mutableStateOf<ZoneId>(ZoneOffset.UTC)

        mostrar {
            ScreenColumn {
                CompositionLocalProvider(LocalStoreZoneLoaded provides storeZoneLoadedState) {
                    ActivationPanel(zone = zoneState)
                }
            }
        }

        awaitCondition("ActivationPanel carregou") { texts().contains("Código deste aparelho") }
        assertTrue("não pode exibir '30/12' enquanto !storeZoneLoaded; textos: ${texts()}", texts().none { it.contains("30/12") })
        assertTrue("não pode exibir '29/12' enquanto !storeZoneLoaded; textos: ${texts()}", texts().none { it.contains("29/12") })
        mostra("Plano pago ativo — conferindo data…")

        storeZoneLoadedState = true
        Snapshot.sendApplyNotifications()
        settle()
        awaitCondition("esperava data real após storeZoneLoaded = true") {
            texts().contains("Plano pago até quarta-feira, 30/12 às 2h30")
        }
    }

    // ---- 2) HealthPanel ----

    @Test(timeout = 30_000)
    fun `HealthPanel keeps saved error and hides fallback diary and warning times across unloaded rotation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val previousLauncher = settingsActivityLauncher
        settingsActivityLauncher = { _, _ -> throw SecurityException("bloqueado pela ROM") }
        val warning = "A resposta para João já foi gravada nos pedidos, mas não foi enviada. Confira a conversa no WhatsApp."
        val utcDate = LocalDate.now(ZoneOffset.UTC).minusDays(4)
        val recordedAt = utcDate.atTime(2, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val ddMm = DateTimeFormatter.ofPattern("dd/MM", Locale.ROOT)
        val utcDay = utcDate.format(ddMm)
        val brazilDay = utcDate.minusDays(1).format(ddMm)
        try {
            settings.recordDismissedConfirmationWarning(warning, recordedAt)
            RobotDiary(context, now = { recordedAt }).recordDisconnected()
            val database = openInMemoryDb()
            var storeZoneLoadedState by mutableStateOf(true)
            var zoneState by mutableStateOf(rioBranco)

            mostrar {
                ScreenColumn {
                    CompositionLocalProvider(LocalStoreZoneLoaded provides storeZoneLoadedState) {
                        HealthPanel(db = database, zone = zoneState)
                    }
                }
            }

            awaitCondition("HealthPanel carregou em Rio Branco") {
                !hasLoadingBar() &&
                    texts().contains(HEALTH_UPDATED_LOCALLY_05113) &&
                    texts().contains("$brazilDay 21:30:00 Android desligou o ouvinte") &&
                    texts().contains("$brazilDay às 21:30")
            }

            clicar("Conferir configurações de bateria")
            mostra(HEALTH_BATTERY_ERROR_05113)
            assertTrue("erro de bateria deve estar no banner de erro", hasHealthErrorTag())

            storeZoneLoadedState = false
            zoneState = saoPaulo
            Snapshot.sendApplyNotifications()
            settle()
            mostra(HEALTH_BATTERY_ERROR_05113, "Diário do robô", "Conferindo…")
            assertTrue("erro salvo deve continuar visível enquanto !storeZoneLoaded", hasHealthErrorTag())
            naoMostra(
                HEALTH_UPDATED_LOCALLY_05113,
                "$brazilDay 23:30:00 Android desligou o ouvinte",
                "$brazilDay às 23:30",
                "$utcDay 02:30:00 Android desligou o ouvinte",
                "$utcDay às 02:30",
            )

            recriar()
            mostra(HEALTH_BATTERY_ERROR_05113, "Conferindo…")
            assertTrue("erro salvo deve sobreviver à rotação enquanto !storeZoneLoaded", hasHealthErrorTag())
            naoMostra(
                HEALTH_UPDATED_LOCALLY_05113,
                "$brazilDay 23:30:00 Android desligou o ouvinte",
                "$brazilDay às 23:30",
            )

            zoneState = rioBranco
            storeZoneLoadedState = true
            Snapshot.sendApplyNotifications()
            settle()
            awaitCondition("HealthPanel recarregou diário em Rio Branco após rotação") {
                !hasLoadingBar() &&
                    texts().contains("$brazilDay 21:30:00 Android desligou o ouvinte") &&
                    texts().contains("$brazilDay às 21:30")
            }
            mostra(HEALTH_BATTERY_ERROR_05113)
            assertTrue("erro salvo não pode virar sucesso quando o mesmo fuso real volta carregado", hasHealthErrorTag())
            naoMostra(HEALTH_UPDATED_LOCALLY_05113)
        } finally {
            settingsActivityLauncher = previousLauncher
        }
    }

    // ---- 3) FuncionamentoPanel ----

    @Test(timeout = 30_000)
    fun `FuncionamentoPanel shows carregando and Conferindo avisos while zone and diagnostic are unloaded`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val database = openInMemoryDb()
        val lockAcquired = CountDownLatch(1)
        val holdLock = CountDownLatch(1)
        var locker: Thread? = null
        try {
            locker = thread(start = true) {
                settings.underOperationalLock {
                    lockAcquired.countDown()
                    holdLock.await(15, TimeUnit.SECONDS)
                }
            }
            assertTrue("thread auxiliar deve segurar operationalLock", lockAcquired.await(10, TimeUnit.SECONDS))

            var storeZoneLoadedState by mutableStateOf(false)
            var zoneState by mutableStateOf(saoPaulo)

            mostrar {
                ScreenColumn {
                    CompositionLocalProvider(LocalStoreZoneLoaded provides storeZoneLoadedState) {
                        HoraDaCidadePanel(
                        db = database,
                        zone = zoneState,
                        busy = false,
                        execute = {},
                    )
                    FuncionamentoPanel(
                            db = database,
                            zone = zoneState,
                            busy = false,
                            execute = {},
                        )
                    }
                }
            }

            mostra("Atual: carregando…", "Último aviso do robô", "Conferindo avisos…")
            naoMostra("Atual: Horário de Brasília", "Nenhum aviso até agora.")
            assertFalse("nenhum rádio pode começar pré-selecionado antes de storeZoneLoaded", anyRadioSelected())
            assertFalse("Salvar horário deve ficar desabilitado enquanto !storeZoneLoaded", clickableWithText("Salvar horário").isEnabled())

            holdLock.countDown()
            locker.join(10_000)
            locker = null
            awaitCondition("esperava 'Nenhum aviso até agora.' após concluir leitura") {
                texts().contains("Nenhum aviso até agora.")
            }
            naoMostra("Conferindo avisos…")

            mostra("Atual: carregando…")
            naoMostra("Atual: Horário de Brasília")
            assertFalse("nenhum rádio pode ficar pré-selecionado antes do fuso real", anyRadioSelected())

            zoneState = rioBranco
            storeZoneLoadedState = true
            Snapshot.sendApplyNotifications()
            settle()
            awaitCondition("esperava fuso real Acre carregado") {
                texts().contains("Atual: Acre") &&
                    clickableWithText("Acre").config.getOrNull(SemanticsProperties.Selected) == true &&
                    clickableWithText("Salvar horário").isEnabled()
            }
        } finally {
            holdLock.countDown()
            locker?.join(10_000)
        }
    }

    @Test(timeout = 30_000)
    fun `FuncionamentoPanel preserves user timezone touch and hides warning time while storeZoneLoaded is false`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val database = openInMemoryDb()
        val warning = "A resposta para Carla já foi gravada nos pedidos, mas não foi enviada. Confira a conversa no WhatsApp."
        val utcDate = LocalDate.now(ZoneOffset.UTC).minusDays(4)
        val recordedAt = utcDate.atTime(2, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val ddMm = DateTimeFormatter.ofPattern("dd/MM", Locale.ROOT)
        val utcDay = utcDate.format(ddMm)
        val brazilDay = utcDate.minusDays(1).format(ddMm)
        settings.recordDismissedConfirmationWarning(warning, recordedAt)

        var storeZoneLoadedState by mutableStateOf(false)
        var zoneState by mutableStateOf(saoPaulo)

        mostrar {
            ScreenColumn {
                CompositionLocalProvider(LocalStoreZoneLoaded provides storeZoneLoadedState) {
                    HoraDaCidadePanel(
                        db = database,
                        zone = zoneState,
                        busy = false,
                        execute = {},
                    )
                    FuncionamentoPanel(
                        db = database,
                        zone = zoneState,
                        busy = false,
                        execute = {},
                    )
                }
            }
        }

        awaitCondition("esperava aviso de confirmação carregado") { texts().contains(warning) }
        naoMostra(
            "Atual: Horário de Brasília",
            "$brazilDay às 23:30",
            "$utcDay às 02:30",
            "$brazilDay às 21:30",
        )
        assertFalse("nenhum rádio deve iniciar selecionado antes do usuário tocar", anyRadioSelected())

        clicar("Fernando de Noronha")
        assertEquals(true, clickableWithText("Fernando de Noronha").config.getOrNull(SemanticsProperties.Selected))

        zoneState = rioBranco
        storeZoneLoadedState = true
        Snapshot.sendApplyNotifications()
        settle()
        awaitCondition("esperava horário do aviso em Rio Branco") {
            texts().contains("Atual: Acre") && texts().contains("$brazilDay às 21:30")
        }
        assertEquals(
            "toque prévio do usuário (timezoneTouched) deve ser preservado após fuso carregar",
            true,
            clickableWithText("Fernando de Noronha").config.getOrNull(SemanticsProperties.Selected),
        )
        assertFalse(
            "fuso salvo (Acre) não deve sobrescrever seleção manual",
            clickableWithText("Acre").config.getOrNull(SemanticsProperties.Selected) == true,
        )
    }
}

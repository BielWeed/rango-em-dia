package com.barberflow.app.activation

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.ui.ClientesHarness
import com.barberflow.app.ui.DOUBLE_TAP_GUARD_MS
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.licensing.DeviceCode
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class Lote4ActivationAttemptGuardTest : ClientesHarness() {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var keysDir: File? = null

    @Before
    fun setUp() {
        ActivationRuntime.resetForTest()
        ActivationUiAttemptState.resetForTest()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
    }

    @After
    fun tearDown() {
        fechaHarness()
        ActivationUiAttemptState.resetForTest()
        ActivationRuntime.resetForTest()
        keysDir?.deleteRecursively()
        keysDir = null
    }

    @Test(timeout = 30_000)
    fun `launchActivationAttempt clears attemptId on pre-NonCancellable cancellation and preserves Completed snapshot after NonCancellable`() {
        runBlocking {
            // 1) Cancelamento antes de entrar em NonCancellable (CoroutineStart.LAZY cancelado antes de iniciar).
            val preId = ActivationUiAttemptState.start()
            val scope1 = CoroutineScope(SupervisorJob())
            val job1 = launchActivationAttempt(
                scope = scope1,
                attemptId = preId,
                start = CoroutineStart.LAZY,
                runAttempt = { ActivationResult.ACTIVATED to null },
            )
            job1.cancel(CancellationException("rotacao antes de NonCancellable"))
            job1.join()
            assertTrue(job1.isCancelled && job1.isCompleted)
            assertEquals(ActivationAttemptPollResult.Missing, ActivationUiAttemptState.poll(preId))
            scope1.cancel()

            // 2) Cancelamento apos entrar em NonCancellable preserva resultado Completed para a nova Activity.
            val postId = ActivationUiAttemptState.start()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val scope2 = CoroutineScope(SupervisorJob())
            val job2 = launchActivationAttempt(
                scope = scope2,
                attemptId = postId,
                runAttempt = {
                    entered.complete(Unit)
                    release.await()
                    ActivationResult.INVALID_CODE to null
                },
            )
            entered.await()
            scope2.cancel()
            release.complete(Unit)
            job2.join()

            val polled = ActivationUiAttemptState.poll(postId)
            assertTrue("resultado apos NonCancellable deve sobreviver para poll()", polled is ActivationAttemptPollResult.Completed)
            assertEquals(ActivationResult.INVALID_CODE, (polled as ActivationAttemptPollResult.Completed).snapshot.result)
        }
    }

    @Test(timeout = 30_000)
    fun `ActivationPanel enforces 48dp buttons debounces shareDeviceCode and exposes Polite liveRegion on progress`() {
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val dir = context.cacheDir.resolve("lote4-act-${System.nanoTime()}").apply { mkdirs() }
        keysDir = dir
        val keys = TestKeys(dir)
        val readEntered = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val blockingStore = object : ActivationStore {
            @Volatile
            var value: String? = null
            override fun read(): String? {
                readEntered.countDown()
                releaseRead.await(25, TimeUnit.SECONDS)
                return value
            }
            override fun write(value: String) {
                this.value = value
            }
            override fun clear() {
                value = null
            }
        }
        val controller = ActivationController(
            blockingStore,
            keys.verifier,
            { deviceId },
            MemoryClockStore(),
        )
        ActivationRuntime.setForTest(controller)

        val sharedIntents = CopyOnWriteArrayList<Intent>()
        val wrapper = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent?) {
                if (intent != null) sharedIntents += intent
            }
        }

        // Primeiro testa o LinearProgressIndicator inicial com LiveRegionMode.Polite antes de concluir initialize().
        try {
            mostrar {
                CompositionLocalProvider(
                    LocalContext provides wrapper,
                ) {
                    ActivationPanel(playDistribution = false)
                }
            }
            assertTrue("store.read() deve bloquear initialize()", readEntered.await(5, TimeUnit.SECONDS))
            settle()
            // O estado de leitura aparece (texto ou descrição) e a barra de progresso é uma região viva educada (Polite).
            val mostraLeitura = texts().any { it.contains("Lendo a ativação") } ||
                descriptions().any { it.contains("Lendo a ativação") }
            assertTrue("a tela deve mostrar 'Lendo a ativação' enquanto initialize() está bloqueado", mostraLeitura)
            val politeLiveRegion = (allNodes() + allUnmergedNodes()).any {
                it.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Polite
            }
            assertTrue("LinearProgressIndicator inicial deve ter LiveRegionMode.Polite", politeLiveRegion)
        } finally {
            releaseRead.countDown()
        }
        var tries = 0
        while (texts().none { it == "Código deste aparelho" } && tries++ < 80) {
            Thread.sleep(25)
            settle()
        }
        assertTrue("Copiar >= 48dp", clickableWithText("Copiar").heightDp() >= 47.5f)
        assertTrue("Enviar pelo WhatsApp >= 48dp", clickableWithText("Enviar pelo WhatsApp").heightDp() >= 47.5f)
        assertTrue("Colar >= 48dp", clickableWithText("Colar").heightDp() >= 47.5f)
        assertTrue("Ativar >= 48dp", clickableWithText("Ativar").heightDp() >= 47.5f)

        // Debounce em Enviar pelo WhatsApp (shareDeviceCode): dois toques rapidos disparam apenas 1 Intent.
        clicar("Enviar pelo WhatsApp")
        clicar("Enviar pelo WhatsApp")
        assertEquals("duplo-toque em shareDeviceCode deve ser bloqueado", 1, sharedIntents.size)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DOUBLE_TAP_GUARD_MS))
        clicar("Enviar pelo WhatsApp")
        assertEquals("apos 800ms deve liberar novo envio", 2, sharedIntents.size)
    }
}

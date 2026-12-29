package com.barberflow.app

import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import com.barberflow.app.ui.FilePickerGuard
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.rememberFilePickerGuard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

class FilePickerGuardRotation05115TestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = requireNotNull(contentProvider)
        setContent { content() }
    }

    companion object {
        var contentProvider: (@Composable () -> Unit)? = null
    }
}

/**
 * Cobre [FilePickerGuard] e [rememberFilePickerGuard] em duplo toque, falha síncrona,
 * sobrevivência via `rememberSaveable` após rotação/morte de processo no quadro 0 (antes de
 * `ON_RESUME`) e liberação automática ao retomar (`ON_RESUME`).
 *
 * Adaptado ao Rango (sem helpers Salão-only como `ServiceEntity`/`MainTab.HOJE`).
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class FilePickerGuardRotation05115Test {
    private var controller: ActivityController<FilePickerGuardRotation05115TestActivity>? = null

    @After
    fun tearDown() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        shadowOf(Looper.getMainLooper()).idle()
        controller = null
        FilePickerGuardRotation05115TestActivity.contentProvider = null
    }

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
    }

    @Test(timeout = 15_000)
    fun `FilePickerGuard honors initialInFlight true and notifies release once`() {
        val changes = mutableListOf<Boolean>()
        var reads = 0
        val guard = FilePickerGuard(
            onInFlightChange = { changes += it },
            onReadState = { reads++ },
            initialInFlight = true,
        )
        assertTrue(guard.isInFlight)
        assertEquals(1, reads)
        var calls = 0
        assertFalse(guard.launch { calls++ })
        assertEquals(0, calls)

        guard.release()
        guard.release()
        assertFalse(guard.isInFlight)
        assertEquals(listOf(false), changes)

        assertTrue(guard.launch { calls++ })
        assertEquals(1, calls)
        assertEquals(listOf(false, true), changes)
    }

    @Test(timeout = 15_000)
    fun `FilePickerGuard releases on synchronous Exception and rethrows Error`() {
        val guard = FilePickerGuard()
        val captured = AtomicReference<Exception?>(null)
        val boom = IllegalStateException("seletor indisponível")
        val launched = guard.launch(onFailure = { captured.set(it) }) { throw boom }

        assertFalse(launched)
        assertSame(boom, captured.get())
        assertFalse("falha síncrona deve liberar a guarda", guard.isInFlight)

        val oom = OutOfMemoryError("oom no seletor")
        var caughtOom: OutOfMemoryError? = null
        try {
            guard.launch { throw oom }
        } catch (error: OutOfMemoryError) {
            caughtOom = error
        }
        assertSame(oom, caughtOom)
        assertFalse("Error também deve liberar a guarda", guard.isInFlight)
    }

    @Composable
    private fun SharedGuardSlot(target: AtomicReference<FilePickerGuard?>) {
        target.set(rememberFilePickerGuard())
    }

    @Test(timeout = 30_000)
    fun `rememberFilePickerGuard survives recreation on frame 0 and releases on ON_RESUME`() {
        val activeGuardRef = AtomicReference<AtomicReference<FilePickerGuard?>>()
        val firstGuardRef = AtomicReference<FilePickerGuard?>(null)
        activeGuardRef.set(firstGuardRef)
        val sharedContent: @Composable () -> Unit = {
            SharedGuardSlot(requireNotNull(activeGuardRef.get()))
        }
        FilePickerGuardRotation05115TestActivity.contentProvider = sharedContent
        val first = Robolectric.buildActivity(FilePickerGuardRotation05115TestActivity::class.java).setup()
        controller = first
        settle()

        val firstGuard = requireNotNull(firstGuardRef.get())
        assertFalse(firstGuard.isInFlight)
        var launches = 0
        assertTrue(firstGuard.launch { launches++ })
        assertFalse("duplo toque síncrono deve ser bloqueado", firstGuard.launch { launches++ })
        assertEquals(1, launches)
        assertTrue(firstGuard.isInFlight)
        settle()

        val savedState = Bundle()
        first.pause().stop().saveInstanceState(savedState)
        first.destroy()
        controller = null

        val secondGuardRef = AtomicReference<FilePickerGuard?>(null)
        activeGuardRef.set(secondGuardRef)
        FilePickerGuardRotation05115TestActivity.contentProvider = sharedContent
        val second = Robolectric.buildActivity(FilePickerGuardRotation05115TestActivity::class.java)
            .create(savedState)
            .start()
            .visible()
        controller = second
        settle()

        val secondGuard = requireNotNull(secondGuardRef.get())
        assertEquals(Lifecycle.State.STARTED, second.get().lifecycle.currentState)
        assertTrue("estado inFlight deve sobreviver via rememberSaveable no frame 0", secondGuard.isInFlight)
        assertFalse("não deve permitir novo lançamento antes de ON_RESUME", secondGuard.launch { launches++ })
        assertEquals(1, launches)

        second.resume()
        settle()
        assertEquals(Lifecycle.State.RESUMED, second.get().lifecycle.currentState)
        assertFalse("ON_RESUME deve liberar a guarda automaticamente", secondGuard.isInFlight)
        assertTrue("depois de ON_RESUME deve permitir novo lançamento", secondGuard.launch { launches++ })
        assertEquals(2, launches)
    }
}

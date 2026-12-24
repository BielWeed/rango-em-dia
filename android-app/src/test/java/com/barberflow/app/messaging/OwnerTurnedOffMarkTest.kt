package com.barberflow.app.messaging

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A hora em que a DONA desligou o robô: só ela grava, e qualquer outra gravação de `paused` apaga. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OwnerTurnedOffMarkTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val hora = 1_000_000L
    private val settings = MessagingSettings(context, now = { hora })

    @Before fun ligado() {
        settings.clearLocalData()
        settings.operationalEnabled = true
        settings.paused = false
    }

    @After fun limpa() = settings.clearLocalData()

    @Test fun `a marca nasce quando a dona desliga e some quando ela liga`() {
        assertNull(settings.ownerTurnedOffAt)
        settings.setPausedFromOwner(true)
        assertEquals(1_000_000L, settings.ownerTurnedOffAt)
        settings.setPausedFromOwner(false)
        assertNull(settings.ownerTurnedOffAt)
    }

    @Test fun `pausa que nao e da dona nao marca`() {
        settings.paused = true
        assertNull(settings.ownerTurnedOffAt)
    }

    @Test fun `qualquer outra gravacao de paused apaga a marca`() {
        val gravacoes = mapOf<String, () -> Unit>(
            "setter" to { settings.paused = true },
            "parada de seguranca" to { settings.pauseForSafety() },
            "respostas de teste" to { settings.testRepliesEnabled = true },
            "termo" to { settings.operationalEnabled = true },
            "tres falhas de teste" to { repeat(3) { settings.recordResult(SendResult.Unavailable("x")) } },
            "tres falhas" to { repeat(3) { settings.recordOperationalResult(SendResult.Failed("x")) } },
        )
        for ((nome, gravar) in gravacoes) {
            settings.clearLocalData()
            settings.operationalEnabled = true
            settings.setPausedFromOwner(true)
            gravar()
            assertNull(nome, settings.ownerTurnedOffAt)
        }
    }
}

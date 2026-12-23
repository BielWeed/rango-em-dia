package com.barberflow.app

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.update.UpdateBackgroundCheck
import com.barberflow.app.update.UpdateConfiguration
import com.barberflow.app.update.UpdateRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MainActivityTest {
    @Test fun `operational activity starts without external credentials`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        try { assertFalse(activity.get().isFinishing) } finally { activity.fecharSemSobra() }
    }
    @Config(sdk = [34])
    @Test fun activityStartsWithInjectedSharedDatabase() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create()
        try {
            val activity = controller.get()
            assertSame(AppDatabase.open(activity), activity.database)
        } finally { controller.fecharSemSobra() }
    }

    @Test fun `openRoboGuiaIntent targets MainActivity with EXTRA_OPEN_ROBO_GUIA and standard flags`() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val intent = MainActivity.openRoboGuiaIntent(app)
        assertEquals("com.robopedidos.app.EXTRA_OPEN_ROBO_GUIA", MainActivity.EXTRA_OPEN_ROBO_GUIA)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertTrue(intent.getBooleanExtra(MainActivity.EXTRA_OPEN_ROBO_GUIA, false))
        assertTrue(MainActivity.wantsOpenRoboGuia(intent))
        assertFalse(MainActivity.wantsOpenActivation(intent))
        assertFalse(MainActivity.wantsOpenUpdates(intent))
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        assertFalse(MainActivity.wantsOpenRoboGuia(null))
        assertFalse(MainActivity.wantsOpenRoboGuia(Intent()))
    }

    @Config(sdk = [34])
    @Test fun `play build drops the inherited update alarm right at app open, even before the Pedidos screen`() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        try {
            // Sobra do APK de venda: alarme de ~4 h armado pelo atualizador próprio.
            val key = java.security.KeyPairGenerator.getInstance("EC")
                .apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }
                .generateKeyPair().public.encoded
            val config = UpdateConfiguration(
                "https://updates.example.test/manifest.json",
                java.util.Base64.getEncoder().encodeToString(key),
            )
            UpdateRuntime.configProvider = { config }
            UpdateRuntime.selfUpdateEnabled = { true }
            UpdateBackgroundCheck.armAlarm(app)
            assertTrue("pré-condição: alarme herdado", alarms.scheduledAlarms.isNotEmpty())

            UpdateRuntime.selfUpdateEnabled = { false }
            // Abre fora da aba Pedidos para provar que a limpeza acontece já no AppEntry, sem depender da aba Pedidos.
            val tela = Robolectric.buildActivity(MainActivity::class.java, MainActivity.openActivationIntent(app)).setup()
            try {
                val deadline = System.currentTimeMillis() + 10_000
                while (alarms.scheduledAlarms.isNotEmpty() && System.currentTimeMillis() < deadline) {
                    ShadowLooper.idleMainLooper()
                    Thread.sleep(20)
                }
                assertTrue("alarme herdado cancelado na abertura", alarms.scheduledAlarms.isEmpty())
            } finally {
                tela.fecharSemSobra()
            }
        } finally {
            UpdateRuntime.resetForTest()
        }
    }
}

package com.barberflow.app.update

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlarmManager

/** Faz o sistema recusar o alarme (limite do fabricante, recusa passageira no boot) uma vez, quando mandado. */
@Implements(AlarmManager::class)
class RefusingAlarmManagerShadow : ShadowAlarmManager() {
    @Implementation
    override fun setInexactRepeating(type: Int, triggerAtMillis: Long, intervalMillis: Long, operation: PendingIntent?) {
        if (refuseNext) {
            refuseNext = false
            throw SecurityException("limite de alarmes do aparelho")
        }
        super.setInexactRepeating(type, triggerAtMillis, intervalMillis, operation)
    }

    companion object {
        @Volatile var refuseNext = false
    }
}

/**
 * O alarme de 4 horas que a primeira recusa do sistema, ou uma "forçar parada", deixava sem agendar para sempre (o
 * PendingIntent ficava vivo e `ensureAlarmArmed` achava que estava armado).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [RefusingAlarmManagerShadow::class])
class UpdateAlarmRefusedTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val alarmManager: AlarmManager get() = context.getSystemService(AlarmManager::class.java)
    private var clock = 1_800_000_000_000L
    private val installed = 34
    private val config = UpdateConfiguration(
        manifestUrl = "https://updates.example.test/manifest.json",
        publicKey = java.util.Base64.getEncoder().encodeToString(
            java.security.KeyPairGenerator.getInstance("EC")
                .apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }
                .generateKeyPair().public.encoded,
        ),
    )

    @Before fun setUp() {
        UpdateRuntime.resetForTest()
        UpdateBackgroundCheck.resetForTest()
        UpdateBackgroundCheck.cancelAlarm(context)
        UpdateBackgroundCheck.alarmBackground = { it.run() }
        context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        shadowOf(alarmManager).scheduledAlarms.clear()
        RefusingAlarmManagerShadow.refuseNext = false
        UpdateRuntime.selfUpdateEnabled = { true }
        UpdateRuntime.configProvider = { config }
        UpdateRuntime.clockMillis = { clock }
        UpdateRuntime.installedVersionCodeProvider = { installed }
    }

    @After fun tearDown() {
        RefusingAlarmManagerShadow.refuseNext = false
        UpdateBackgroundCheck.cancelAlarm(context)
        UpdateRuntime.resetForTest()
        context.getSharedPreferences(SharedPrefsUpdateCheckStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun `alarm refused once is armed again the next time the app is opened`() {
        RefusingAlarmManagerShadow.refuseNext = true
        UpdateBackgroundCheck.armAlarm(context)
        assertTrue("o sistema recusou: nada agendado", shadowOf(alarmManager).scheduledAlarms.isEmpty())

        UpdateBackgroundCheck.ensureAlarmArmed(context)
        assertEquals(
            "a recusa passageira não pode deixar o alarme de 4 horas desligado até o celular reiniciar",
            1,
            shadowOf(alarmManager).scheduledAlarms.size,
        )
    }

    /** Até o Android 14, "forçar parada" apaga o alarme e deixa o PendingIntent. */
    private fun forceStop() {
        val pending = requireNotNull(shadowOf(alarmManager).scheduledAlarms.single().operation)
        alarmManager.cancel(pending)
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
        assertFalse("o PendingIntent ficou", shadowOf(pending).isCanceled)
    }
    private fun dueAt() = shadowOf(alarmManager).scheduledAlarms.single().triggerAtTime

    @Test fun `after a force stop the alarm comes back for the time it already had`() {
        UpdateBackgroundCheck.armAlarm(context)
        val first = dueAt()
        repeat(3) {
            SystemClock.sleep(60 * 60_000L)
            forceStop()
            UpdateBackgroundCheck.ensureAlarmArmed(context)
            assertEquals("fechar o app toda hora não adia a checagem para sempre", first, dueAt())
        }
    }

    @Test fun `an alarm that came due while force stopped goes out at once and then follows its rhythm`() {
        UpdateBackgroundCheck.armAlarm(context)
        val first = dueAt()
        SystemClock.sleep(UpdateBackgroundCheck.ALARM_INTERVAL_MS + 60 * 60_000L)
        forceStop()
        UpdateBackgroundCheck.ensureAlarmArmed(context)
        assertTrue("hora passada: o Android entrega assim que puder", dueAt() <= SystemClock.elapsedRealtime())

        UpdateBackgroundCheck.manifestFetcher = { _, _, _ -> null }
        try {
            UpdateCheckReceiver().onReceive(context, Intent(UpdateBackgroundCheck.ACTION_CHECK))
        } finally {
            UpdateBackgroundCheck.manifestFetcher = null
        }
        UpdateBackgroundCheck.ensureAlarmArmed(context)
        assertEquals("já chegou: o próximo é o da repetição", first + UpdateBackgroundCheck.ALARM_INTERVAL_MS, dueAt())
    }

    @Test fun `a time kept from before the phone restarted is not waited for`() {
        SharedPrefsUpdateCheckStore(context).writeNextAlarmAt(SystemClock.elapsedRealtime() + 30L * 24 * 60 * 60_000L)
        UpdateBackgroundCheck.ensureAlarmArmed(context)
        assertEquals(SystemClock.elapsedRealtime() + UpdateBackgroundCheck.ALARM_INTERVAL_MS, dueAt())
    }

    @Test fun `ensureAlarmArmed still does not duplicate an alarm that is really armed`() {
        UpdateBackgroundCheck.armAlarm(context)
        UpdateBackgroundCheck.ensureAlarmArmed(context)
        UpdateBackgroundCheck.ensureAlarmArmed(context)
        assertEquals(1, shadowOf(alarmManager).scheduledAlarms.size)
    }
}

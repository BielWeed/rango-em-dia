package com.barberflow.app.messaging

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BatteryReminderTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private var clock = 1_700_000_000_000L

    private fun reminder(notifier: ((Int, Notification) -> Unit)? = null) =
        BatteryReminder(context, now = { clock }, notifier = notifier)

    private fun posted(): Notification? = shadowOf(manager).getNotification(BatteryReminder.NOTIFICATION_ID)

    @Before
    fun setUp() {
        context.getSharedPreferences(BatteryReminder.PREFS_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        manager.cancelAll()
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
        clock = 1_700_000_000_000L
    }

    @Test
    fun `false posts one silent low-importance reminder on its own channel and id`() {
        reminder().check(false)

        val notification = requireNotNull(posted())
        assertEquals(BatteryReminder.CHANNEL_ID, notification.channelId)
        assertEquals("robo_lembrete", BatteryReminder.CHANNEL_ID)
        assertEquals(7113, BatteryReminder.NOTIFICATION_ID)
        assertEquals(BatteryReminder.TITLE, notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(BatteryReminder.TEXT, notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals(R.drawable.ic_stat_robo, notification.icon)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)

        val channel = requireNotNull(manager.getNotificationChannel(BatteryReminder.CHANNEL_ID))
        assertEquals(BatteryReminder.CHANNEL_NAME, channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull("canal silencioso não tem som", channel.sound)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
    }

    @Test
    fun `false again within 24 hours does not repost`() {
        var posts = 0
        val r = reminder { _, _ -> posts++ }

        r.check(false)
        assertEquals(1, posts)

        clock += BatteryReminder.INTERVAL_MS - 1L
        r.check(false)
        assertEquals("antes de 24 h não repete", 1, posts)
    }

    @Test
    fun `false after 24 hours reposts`() {
        var posts = 0
        val r = reminder { _, _ -> posts++ }

        r.check(false)
        assertEquals(1, posts)

        clock += BatteryReminder.INTERVAL_MS
        r.check(false)
        assertEquals("depois de 24 h volta a lembrar", 2, posts)
    }

    @Test
    fun `clock moving backwards reposts and updates stored timestamp`() {
        var posts = 0
        val r = reminder { _, _ -> posts++ }

        r.check(false)
        assertEquals(1, posts)

        // Relógio andou para trás: não pode ficar preso esperando alcançar o futuro.
        clock -= 2 * 60 * 60 * 1000L
        r.check(false)
        assertEquals(2, posts)

        // 1 hora depois do novo carimbo: ainda dentro das 24 h, não repete.
        clock += 60 * 60 * 1000L
        r.check(false)
        assertEquals(2, posts)

        // 24 horas depois do novo carimbo: repete.
        clock += BatteryReminder.INTERVAL_MS - 60 * 60 * 1000L
        r.check(false)
        assertEquals(3, posts)
    }

    @Test
    fun `true cancels the reminder without touching other alerts`() {
        MessagingSettings(context).apply { operationalEnabled = true; paused = false }
        assertTrue(RobotAlerts(context, now = { clock }).raise(RobotAlertKind.DESCONECTADO))
        reminder().check(false)
        assertNotNull(shadowOf(manager).getNotification(RobotAlerts.NOTIFICATION_ID))
        assertNotNull(posted())

        reminder().check(true)

        assertNull("bateria liberada cancela o lembrete", posted())
        assertNotNull("outro aviso do robô continua intacto", shadowOf(manager).getNotification(RobotAlerts.NOTIFICATION_ID))
    }

    @Test
    fun `null does nothing`() {
        reminder().check(false)
        assertNotNull(posted())

        reminder().check(null)
        assertNotNull("null não cancela nem reposta", posted())

        manager.cancelAll()
        context.getSharedPreferences(BatteryReminder.PREFS_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        reminder().check(null)
        assertNull("null nunca posta", posted())
    }

    @Test
    fun `without permission, notifications off, or SecurityException it does not throw and does not post`() {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        reminder().check(false)
        assertNull(posted())

        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(false)
        reminder().check(false)
        assertNull(posted())

        shadowOf(manager).setNotificationsEnabled(true)
        var attempts = 0
        reminder { _, _ ->
            attempts++
            throw SecurityException("sem permissão")
        }.check(false)
        assertEquals(1, attempts)
        assertNull(posted())

        // Nenhuma das tentativas falhas gravou last_reminded_at: assim que tudo libera, o lembrete sai na hora.
        reminder().check(false)
        assertNotNull(posted())

        // Canal bloqueado pelo dono nas configurações do celular: não posta.
        manager.cancelAll()
        context.getSharedPreferences(BatteryReminder.PREFS_FILE, Context.MODE_PRIVATE).edit().clear().commit()
        manager.createNotificationChannel(
            NotificationChannel(BatteryReminder.CHANNEL_ID, BatteryReminder.CHANNEL_NAME, NotificationManager.IMPORTANCE_NONE),
        )
        reminder().check(false)
        assertNull("canal bloqueado pelo dono não posta", posted())
    }

    @Test
    fun `PendingIntent targets MainActivity with EXTRA_OPEN_BATERIA and request code 7114`() {
        reminder().check(false)
        val pending = requireNotNull(requireNotNull(posted()).contentIntent)
        val shadow = shadowOf(pending)

        assertTrue(shadow.isActivityIntent)
        assertEquals(7114, shadow.requestCode)
        assertEquals(BatteryReminder.REQUEST_OPEN_BATERIA, shadow.requestCode)
        assertTrue("FLAG_IMMUTABLE", shadow.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertEquals("com.robopedidos.app.EXTRA_OPEN_BATERIA", MainActivity.EXTRA_OPEN_BATERIA)
        assertEquals(MainActivity::class.java.name, shadow.savedIntent.component?.className)
        assertTrue(MainActivity.wantsOpenBateria(shadow.savedIntent))
        assertFalse(MainActivity.wantsOpenRoboGuia(shadow.savedIntent))
        assertFalse(MainActivity.wantsOpenActivation(shadow.savedIntent))
        assertFalse(MainActivity.wantsOpenUpdates(shadow.savedIntent))
        assertTrue(shadow.savedIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(shadow.savedIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
        assertTrue(shadow.savedIntent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        assertFalse(MainActivity.wantsOpenBateria(null))
        assertFalse(MainActivity.wantsOpenBateria(Intent()))
    }
}

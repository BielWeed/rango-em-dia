package com.barberflow.app.messaging

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.DeadObjectException
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import androidx.room.Room
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowPendingIntent

/** Shadow de PendingIntent para simular falhas transitórias de IPC em `creatorPackage` / `creatorUserHandle`. */
@Implements(PendingIntent::class)
class IpcGuardPendingIntentShadow05101 : ShadowPendingIntent() {
    var creatorUser: UserHandle? = Process.myUserHandle()
    var creatorPackageError: Throwable? = null
    var creatorUserHandleError: Throwable? = null

    @Implementation
    public override fun getCreatorPackage(): String? {
        creatorPackageError?.let { throw it }
        return super.getCreatorPackage()
    }

    @Implementation
    fun getCreatorUserHandle(): UserHandle? {
        creatorUserHandleError?.let { throw it }
        return creatorUser
    }
}

/**
 * Testes de regressão de proteção IPC transitório, `ConversationBindings.pauseIfCurrent` sob corrida de cota
 * e guarda de som em [StoreRequestAlerts] / [RobotAlerts] com canal silenciado (`IMPORTANCE_LOW`/`MIN`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [IpcGuardPendingIntentShadow05101::class])
class IpcAndMutedAlertsGuard05101Test {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val context: Context get() = app
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val safetyPrefs get() = context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE)
    private val watchPrefs get() = context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)

    private val chat = "wa:" + "a".repeat(64)
    private val baseClock = Instant.parse("2026-10-15T12:00:00Z").toEpochMilli()
    private var requestSeq = 400
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        safetyPrefs.edit().clear().commit()
        watchPrefs.edit().clear().commit()
        StoreRequestThrottle(context).clear()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
    }

    @After
    fun tearDown() {
        MessagingSettings(context).setListenerConnected(false)
        StoreRequestThrottle(context).clear()
        manager.cancelAll()
        db.close()
    }

    private fun replyNotification(
        body: String = "Oi, quero pedir",
        at: Long = baseClock - 1_000L,
        configurePending: (IpcGuardPendingIntentShadow05101) -> Unit = {},
    ): StatusBarNotification {
        val reqCode = ++requestSeq
        val pending = PendingIntent.getBroadcast(
            context,
            reqCode,
            Intent("local.test.ipc05101.$reqCode").setPackage("com.whatsapp.w4b"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val shadowPending = Shadow.extract<IpcGuardPendingIntentShadow05101>(pending)
        shadowPending.setCreatorPackage("com.whatsapp.w4b")
        shadowPending.creatorUser = Process.myUserHandle()
        configurePending(shadowPending)
        val input = RemoteInput.Builder("reply_key").setAllowFreeFormInput(true).build()
        val action = Notification.Action.Builder(null, "Responder", pending)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .addRemoteInput(input)
            .build()
        val self = Person.Builder().setName("Loja").setKey("self").build()
        val peer = Person.Builder().setName("Maria Teste").setKey("peer-1").build()
        val style = Notification.MessagingStyle(self)
            .setGroupConversation(false)
            .addMessage(Notification.MessagingStyle.Message(body, at, peer))
        val notification = Notification.Builder(context, "wa_ch")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId("shortcut-ipc-1")
            .setStyle(style)
            .addAction(action)
            .build()
        return StatusBarNotification(
            "com.whatsapp.w4b",
            "com.whatsapp.w4b",
            reqCode,
            null,
            0,
            0,
            0,
            notification,
            Process.myUserHandle(),
            at,
        )
    }

    @Test
    fun `OperationalNotificationParser classifica serial negativo e falhas de IPC como TransientIpcFailure e propaga CancellationException`() {
        val sbn = replyNotification()

        assertEquals(
            OperationalReplyActionOutcome.TransientIpcFailure,
            OperationalNotificationParser.replyActionOutcome("com.whatsapp.w4b", -1L, sbn.notification) { 7L },
        )
        assertEquals(
            OperationalReplyActionOutcome.TransientIpcFailure,
            OperationalNotificationParser.replyActionOutcome("com.whatsapp.w4b", 7L, sbn.notification) { -1L },
        )
        assertEquals(
            OperationalReplyActionOutcome.TransientIpcFailure,
            OperationalNotificationParser.replyActionOutcome("com.whatsapp.w4b", 7L, sbn.notification) {
                throw DeadObjectException("binder died")
            },
        )

        val sbnCreatorErr = replyNotification { it.creatorPackageError = DeadObjectException("ipc") }
        assertEquals(
            OperationalReplyActionOutcome.TransientIpcFailure,
            OperationalNotificationParser.replyActionOutcome("com.whatsapp.w4b", 7L, sbnCreatorErr.notification) { 7L },
        )

        val sbnCancelled = replyNotification { it.creatorUserHandleError = CancellationException("cancelado") }
        assertThrows(CancellationException::class.java) {
            OperationalNotificationParser.replyActionOutcome("com.whatsapp.w4b", 7L, sbnCancelled.notification) { 7L }
        }
    }

    @Test
    fun `OperationalAndroidAdapter trata serial negativo e RemoteException como corrida transitoria sem queimar op_failures`() = runBlocking {
        val sbn = replyNotification()
        val batch = requireNotNull(OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, sbn.notification))
        val settings = MessagingSettings(context, now = { baseClock }).apply {
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }

        val adapterNegativeSerial = OperationalAndroidAdapter(
            context = context,
            expected = batch,
            notificationKey = sbn.key,
            currentNotification = { sbn },
            profileSerial = { -1L },
            authorized = { true },
            deliver = { it() },
            now = { baseClock },
        )
        val adapterRemoteException = OperationalAndroidAdapter(
            context = context,
            expected = batch,
            notificationKey = sbn.key,
            currentNotification = { throw DeadObjectException("binder died") },
            profileSerial = { 7L },
            authorized = { true },
            deliver = { it() },
            now = { baseClock },
        )

        repeat(4) {
            val r1 = adapterNegativeSerial.send(batch.identityHash, "ok")
            assertEquals(SendResult.Unavailable("Notificação indisponível"), r1)
            settings.recordOperationalResult(r1)

            val r2 = adapterRemoteException.send(batch.identityHash, "ok")
            assertEquals(SendResult.Unavailable("Notificação indisponível"), r2)
            settings.recordOperationalResult(r2)
        }

        assertFalse("falhas transitórias de IPC não devem pausar o robô", settings.paused)
        assertEquals(0, safetyPrefs.getInt("op_failures", 0))
    }

    @Test
    fun `lookupTrayNotification converte RemoteException em Unreadable e propaga CancellationException`() {
        val unreadableCalled = AtomicBoolean(false)
        val lookup = lookupTrayNotification(
            notificationKey = "k1",
            readActiveNotifications = { throw DeadObjectException("dead") },
            onUnreadable = { unreadableCalled.set(true) },
        )
        assertEquals(TrayNotificationLookup.Unreadable, lookup)
        assertTrue(unreadableCalled.get())

        assertThrows(CancellationException::class.java) {
            lookupTrayNotification(
                notificationKey = "k1",
                readActiveNotifications = { throw CancellationException("cancelled") },
            )
        }
    }

    @Test
    fun `ConversationBindings pauseIfCurrent e deliverOperationalReply nao sobrescrevem block, resume ou relink concorrente`() = runBlocking {
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        db.dao().saveClient(ClientEntity("c1", "Ana Teste", ""))
        db.dao().saveClient(ClientEntity("c2", "Bruno Teste", ""))
        val bindings = ConversationBindings(db)
        bindings.observe(chat, "Ana Teste", baseClock)
        assertTrue(bindings.link(chat, "c1"))
        assertTrue(bindings.resume(chat, baseClock))
        val observed = requireNotNull(bindings.get(chat))

        // 1) Se outra ação já bloqueou a conversa, pauseIfCurrent recusa e não rebaixa o bloqueio
        assertTrue(bindings.block(chat))
        assertFalse(bindings.pauseIfCurrent(observed, needsAttention = true, now = baseClock + 1_000L))
        assertTrue(requireNotNull(bindings.get(chat)).blocked)

        // 2) Se outra ação trocou o cliente (relink), pauseIfCurrent com o vínculo antigo recusa
        assertTrue(bindings.unblock(chat, baseClock + 2_000L))
        val afterUnblock = requireNotNull(bindings.get(chat))
        assertTrue(bindings.relink(chat, "c2", baseClock + 3_000L))
        assertFalse(bindings.pauseIfCurrent(afterUnblock, needsAttention = true, now = baseClock + 4_000L))
        val afterRelink = requireNotNull(bindings.get(chat))
        assertEquals("c2", afterRelink.clientId)
        assertFalse("relink ativo não foi pausado por geração obsoleta", afterRelink.paused)

        // 3) Quando a geração e o cliente ainda batem, deliverOperationalReply pausa no estouro da cota de minuto
        val settings = MessagingSettings(context, now = { baseClock + 5_000L }).apply {
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        repeat(MessagingSettings.MAX_CONVERSATION_MINUTE_REPLIES) {
            assertEquals(
                OperationalQuotaResult.ALLOWED,
                settings.claimOperationalReplyOutcome(chat, baseClock + 5_000L, afterRelink.automationSince),
            )
        }
        val quotaNotices = AtomicInteger(0)
        val result = deliverOperationalReply(
            bindings = bindings,
            settings = settings,
            expected = afterRelink,
            conversationId = chat,
            now = { baseClock + 5_000L },
            extraPermitted = { true },
            onQuotaPaused = { quotaNotices.incrementAndGet() },
        ) { SendResult.Sent }
        assertEquals(SendResult.Unavailable(MessagingSettings.CONVERSATION_MINUTE_PAUSE_REASON), result)
        assertTrue(requireNotNull(bindings.get(chat)).paused)
        assertEquals(1, quotaNotices.get())
    }

    @Test
    fun `StoreRequestAlerts e RobotAlerts nao queimam throttle quando canal esta silenciado com IMPORTANCE_LOW ou MIN`() {
        manager.createNotificationChannel(
            NotificationChannel(StoreRequestAlerts.CHANNEL_ID, StoreRequestAlerts.CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW),
        )
        assertFalse(RobotAlerts.isChannelAudible(context, StoreRequestAlerts.CHANNEL_ID))
        assertFalse(RobotAlerts.isChannelBlocked(context, StoreRequestAlerts.CHANNEL_ID))

        val posted = AtomicInteger(0)
        val onPostedCalls = AtomicInteger(0)
        val alerts = StoreRequestAlerts(context) { _, _, _ -> posted.incrementAndGet() }

        assertTrue(
            alerts.raise(
                conversationId = chat,
                displayName = "Cliente Teste",
                silent = false,
                onPosted = { onPostedCalls.incrementAndGet() },
            ),
        )
        assertEquals("notificação visual sai na bandeja", 1, posted.get())
        assertEquals("canal silenciado não dispara onPosted / throttle", 0, onPostedCalls.get())

        // Mesmo comportamento em raiseRoboParou
        assertTrue(
            alerts.raiseRoboParou(
                notice = OwnerNotice.RoboParou(chat, comCarrinho = false, deNovo = false, at = baseClock),
                displayName = "Cliente Teste",
                silencioso = false,
                onPosted = { onPostedCalls.incrementAndGet() },
            ),
        )
        assertEquals(2, posted.get())
        assertEquals(0, onPostedCalls.get())

        // RobotAlerts também não queima lastSoundAt quando canal robo_parado está em IMPORTANCE_LOW
        manager.createNotificationChannel(
            NotificationChannel(RobotAlerts.CHANNEL_PARADO, "Robô parou", NotificationManager.IMPORTANCE_LOW),
        )
        MessagingSettings(context, now = { baseClock }).apply {
            operationalEnabled = true
            paused = true
        }
        val robotPosted = AtomicInteger(0)
        assertTrue(
            RobotAlerts(context, now = { baseClock }) { _, _ -> robotPosted.incrementAndGet() }
                .raise(RobotAlertKind.FALHAS),
        )
        assertEquals(1, robotPosted.get())
        assertEquals("canal robo_parado mudo não gasta lastSoundAt", 0L, RobotWatchState(context).lastSoundAt)
    }

    @Test
    fun `StoreRequestAlerts dispara onPosted quando canal e audivel e respeita silent`() {
        manager.createNotificationChannel(
            NotificationChannel(StoreRequestAlerts.CHANNEL_ID, StoreRequestAlerts.CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH),
        )
        val posted = AtomicInteger(0)
        val onPostedCalls = AtomicInteger(0)
        val alerts = StoreRequestAlerts(context) { _, _, _ -> posted.incrementAndGet() }

        assertTrue(RobotAlerts.isChannelAudible(context, StoreRequestAlerts.CHANNEL_ID))
        assertTrue(alerts.raise(chat, "Cliente Teste", silent = true, onPosted = { onPostedCalls.incrementAndGet() }))
        assertEquals("aviso silent=true não dispara onPosted", 0, onPostedCalls.get())

        assertTrue(alerts.raise(chat, "Cliente Teste", silent = false, onPosted = { onPostedCalls.incrementAndGet() }))
        assertEquals("canal audível + !silent dispara onPosted", 1, onPostedCalls.get())
    }

    @Test
    fun `OwnerNoticeDelivery deliverStoreRequest preserva throttle livre quando canal pedido_loja esta em IMPORTANCE_MIN`() = runBlocking {
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        db.dao().saveClient(ClientEntity("c1", "Lucas Teste", "", nameConfirmed = true))
        val bindings = ConversationBindings(db)
        bindings.observe(chat, "Lucas Teste", baseClock)
        assertTrue(bindings.link(chat, "c1"))
        db.dao().saveMessagingBinding(
            requireNotNull(bindings.get(chat)).copy(
                paused = false,
                attentionReason = AttentionReason.HUMAN.name,
                attentionAt = baseClock,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(chat, "c1", "HANDOFF", baseClock, "ord-1"))

        manager.createNotificationChannel(
            NotificationChannel(StoreRequestAlerts.CHANNEL_ID, StoreRequestAlerts.CHANNEL_NAME, NotificationManager.IMPORTANCE_MIN),
        )

        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.StoreRequested(chat, at = baseClock))
        assertNotNull(shadowOf(manager).getNotification(chat, StoreRequestAlerts.NOTIFICATION_ID))
        assertTrue(
            "throttle de 30 min não deve ser consumido quando o canal está silenciado",
            StoreRequestThrottle(context).allows(chat, baseClock + 1_000L),
        )
    }
}

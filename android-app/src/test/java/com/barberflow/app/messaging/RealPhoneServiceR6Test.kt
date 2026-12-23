package com.barberflow.app.messaging

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Intent
import android.os.Process
import android.provider.Settings
import android.service.notification.StatusBarNotification
import androidx.room.Room
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.validateAndRestoreWithCompletion
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Condições reais de aparelho no serviço de notificações (r6): reconexão rápida com destruição da instância
 * anterior (J4) e limpeza do estado em memória do dispatcher ao restaurar/apagar dados (I1).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [OperationalPendingIntentShadow::class])
class RealPhoneServiceR6Test {
    private val context get() = RuntimeEnvironment.getApplication()

    // ---------- J4: reconexão rápida entre duas instâncias do serviço ----------

    @Test(timeout = 30_000)
    fun `J4 - instance A connects, instance B connects, A is destroyed keeps listenerConnected true`() {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        val controllerA = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        val controllerB = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        var destroyedA = false
        var destroyedB = false
        try {
            val serviceA = controllerA.get().apply { activeNotificationsProvider = { emptyArray() } }
            val serviceB = controllerB.get().apply { activeNotificationsProvider = { emptyArray() } }

            serviceA.onListenerConnected()
            assertTrue(settings.listenerConnected)

            serviceB.onListenerConnected()
            assertTrue(settings.listenerConnected)

            destroyedA = true
            controllerA.destroy()
            assertTrue(
                "onDestroy da instância anterior não pode derrubar listenerConnected da instância atual",
                settings.listenerConnected,
            )

            destroyedB = true
            controllerB.destroy()
            assertFalse(
                "onDestroy da instância atual deve marcar listenerConnected como false",
                settings.listenerConnected,
            )
        } finally {
            if (!destroyedA) controllerA.destroy()
            if (!destroyedB) controllerB.destroy()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test(timeout = 30_000)
    fun `J4 - stale onListenerDisconnected on old instance does not clear listenerConnected or request rebind`() {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        val controllerA = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        val controllerB = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        var destroyedA = false
        var destroyedB = false
        try {
            val serviceA = controllerA.get().apply { activeNotificationsProvider = { emptyArray() } }
            val serviceB = controllerB.get().apply { activeNotificationsProvider = { emptyArray() } }
            var rebinds = 0
            serviceA.rebindRequester = { rebinds++ }
            serviceA.listenerAccessReader = { true }

            serviceA.onListenerConnected()
            serviceB.onListenerConnected()
            settings.diagnostic("Conectado")

            serviceA.onListenerDisconnected()

            assertTrue(settings.listenerConnected)
            assertEquals(0, rebinds)
            assertEquals("Conectado", settings.lastDiagnostic)
        } finally {
            if (!destroyedA) {
                destroyedA = true
                controllerA.destroy()
            }
            if (!destroyedB) {
                destroyedB = true
                controllerB.destroy()
            }
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test(timeout = 30_000)
    fun `J4 - destroying an instance that never connected while another is connected keeps listenerConnected true`() {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        val active = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        val never = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        var activeDestroyed = false
        try {
            active.get().apply { activeNotificationsProvider = { emptyArray() } }.onListenerConnected()
            assertTrue(settings.listenerConnected)

            never.destroy()
            assertTrue("instância que nunca conectou não derruba a marca da ativa", settings.listenerConnected)

            activeDestroyed = true
            active.destroy()
            assertFalse(settings.listenerConnected)
        } finally {
            if (!activeDestroyed) active.destroy()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test(timeout = 30_000)
    fun `J4 - after the only active instance is destroyed a new instance connecting turns listenerConnected back on`() {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        val first = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        val second = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        var firstDestroyed = false
        var secondDestroyed = false
        try {
            first.get().apply { activeNotificationsProvider = { emptyArray() } }.onListenerConnected()
            firstDestroyed = true
            first.destroy()
            assertFalse(settings.listenerConnected)

            second.get().apply { activeNotificationsProvider = { emptyArray() } }.onListenerConnected()
            assertTrue("a instância nova liga o robô de novo", settings.listenerConnected)
            secondDestroyed = true
            second.destroy()
            assertFalse(settings.listenerConnected)
        } finally {
            if (!firstDestroyed) first.destroy()
            if (!secondDestroyed) second.destroy()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    // ---------- I1: limpeza da memória do dispatcher ao restaurar/apagar dados ----------

    @Test(timeout = 30_000)
    fun `I1 - dispatcher resetState forgets own events in memory and clears waiting receipts and retries`() = runBlocking {
        val fakeClock = AtomicLong(5_000_000L)
        val chatA = "wa:" + "1".repeat(64)
        val chatB = "wa:" + "2".repeat(64)
        val taken = Channel<QueuedOperationalWork>(Channel.UNLIMITED)
        val retryScheduled = CompletableDeferred<Unit>()
        val retried = AtomicBoolean(false)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val dispatcher = OperationalEventDispatcher(
            scope = scope,
            now = { fakeClock.get() },
            processAttempt = { work ->
                taken.send(work)
                if (work.batch.identityHash == chatB && work.attempt == 0) {
                    retryScheduled.complete(Unit)
                    RetryDirective(fakeClock.get() + 400L)
                } else {
                    if (work.batch.identityHash == chatB && work.attempt > 0) retried.set(true)
                    null
                }
            },
        )
        try {
            val m1 = OperationalEvent("i1-m1", "oi", fakeClock.get(), own = false)
            val echo = OperationalEvent("i1-echo", "Olá! Como posso ajudar?", fakeClock.get() + 5, own = true)
            dispatcher.enqueue(
                OperationalBatch(chatA, OperationalIdentitySource.SHORTCUT, "Cliente", listOf(m1, echo)),
                "k-a1",
            )
            withTimeout(10_000) { taken.receive() }

            dispatcher.enqueue(
                OperationalBatch(
                    chatB,
                    OperationalIdentitySource.SHORTCUT,
                    "Outro",
                    listOf(OperationalEvent("i1-b1", "oi", fakeClock.get(), own = false)),
                ),
                "k-b1",
            )
            withTimeout(10_000) { taken.receive() }
            withTimeout(10_000) { retryScheduled.await() }
            delay(50)
            assertTrue(dispatcher.trackedReceipts > 0)

            dispatcher.resetState()

            assertEquals(0, dispatcher.pendingConversations)
            assertEquals(0, dispatcher.trackedReceipts)

            delay(500)
            assertFalse("retry pendente de antes do reset não pode voltar para a fila", retried.get())

            fakeClock.addAndGet(60_000L)
            val m2 = OperationalEvent("i1-m2", "quero pedir", fakeClock.get(), own = false)
            assertTrue(
                dispatcher.enqueue(
                    OperationalBatch(chatA, OperationalIdentitySource.SHORTCUT, "Cliente", listOf(m2)),
                    "k-a2",
                ),
            )
            val nextWork = withTimeout(10_000) { taken.receive() }
            assertEquals(chatA, nextWork.batch.identityHash)
            assertEquals(listOf(m2), nextWork.batch.events)
            assertTrue(
                "novo lote após reset não pode carregar evento próprio antigo: ${nextWork.carriedOwnEvents}",
                nextWork.carriedOwnEvents.isEmpty(),
            )
        } finally {
            dispatcher.stopAndJoin()
            scope.cancel()
        }
    }

    @Test(timeout = 30_000)
    fun `I1 - DataMaintenanceLock withMaintenance resets live service dispatcher ownMemory`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        // O handler devolve null e o servico segue para o processamento real (`?:`): a fala do dono da 1a notificacao chega
        // ao banco. Banco proprio, valido neste teste; o singleton AppDatabase.open pode ter ficado de outro teste, com a
        // conexao do Robolectric ja invalida ("Illegal connection pointer"), e isso pausava o robo no meio do teste.
        val memoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
        val controller = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            val service = controller.get()
            service.databaseProvider = { memoryDb }
            service.profileSerialProvider = { 7L }
            service.activeNotificationsProvider = { emptyArray() }
            val handled = Channel<QueuedOperationalWork>(Channel.UNLIMITED)
            service.operationalAttemptHandler = { work ->
                handled.send(work)
                null
            }
            service.onListenerConnected()

            val now = System.currentTimeMillis()
            val self = Person.Builder().setName("Loja").setKey("self").build()
            val peer = Person.Builder().setName("Cliente").setKey("peer-1").build()
            val sbnWithOwn = StatusBarNotification(
                "com.whatsapp.w4b",
                "com.whatsapp.w4b",
                1,
                null,
                0,
                0,
                0,
                Notification.Builder(context, "test")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setShortcutId("chat-restore-1")
                    .setStyle(
                        Notification.MessagingStyle(self)
                            .setGroupConversation(false)
                            .addMessage(Notification.MessagingStyle.Message("oi", now - 2_000L, peer))
                            .addMessage(Notification.MessagingStyle.Message("Resposta do robô", now - 1_000L, self)),
                    )
                    .build(),
                Process.myUserHandle(),
                now - 1_000L,
            )
            service.onNotificationPosted(sbnWithOwn)
            val first = withTimeout(10_000) { handled.receive() }
            assertTrue(first.batch.events.any { it.own })
            delay(50)

            DataMaintenanceLock.withMaintenance { }

            val sbnAfterRestore = StatusBarNotification(
                "com.whatsapp.w4b",
                "com.whatsapp.w4b",
                1,
                null,
                0,
                0,
                0,
                Notification.Builder(context, "test")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setShortcutId("chat-restore-1")
                    .setStyle(
                        Notification.MessagingStyle(self)
                            .setGroupConversation(false)
                            .addMessage(Notification.MessagingStyle.Message("quero pedir", now, peer)),
                    )
                    .build(),
                Process.myUserHandle(),
                now,
            )
            service.onNotificationPosted(sbnAfterRestore)
            val second = withTimeout(10_000) { handled.receive() }
            assertEquals(first.batch.identityHash, second.batch.identityHash)
            assertTrue(
                "manutenção de dados deve limpar ownMemory do serviço vivo: ${second.carriedOwnEvents}",
                second.carriedOwnEvents.isEmpty(),
            )
        } finally {
            controller.destroy()
            memoryDb.close()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test(timeout = 30_000)
    fun `I1 - stopping the robot extras after erase or restore notifies the maintenance hooks once more`() {
        var resets = 0
        val hook: () -> Unit = { resets++ }
        DataMaintenanceLock.addMaintenanceHook(hook)
        try {
            stopRobotExtras(context)
            assertEquals("depois de limpar as preferências, o robô esquece a memória outra vez", 1, resets)
        } finally {
            DataMaintenanceLock.removeMaintenanceHook(hook)
        }
        stopRobotExtras(context)
        assertEquals("gancho removido não é chamado", 1, resets)
    }

    // ---------- caca G5 / G3 (servico): a memoria do robo e a fala da dona com o ouvinte caido ----------

    @Test(timeout = 30_000)
    fun `caca G5 - restore that fails before writing does not reset live service dispatcher ownMemory`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        // O handler devolve null e o servico segue para o processamento real (`?:`): a fala do dono da 1a notificacao chega
        // ao banco. Banco proprio, valido neste teste; o singleton AppDatabase.open pode ter ficado de outro teste, com a
        // conexao do Robolectric ja invalida ("Illegal connection pointer"), e isso pausava o robo no meio do teste.
        val memoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
        val controller = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            val service = controller.get()
            service.databaseProvider = { memoryDb }
            service.profileSerialProvider = { 7L }
            service.activeNotificationsProvider = { emptyArray() }
            val handled = Channel<QueuedOperationalWork>(Channel.UNLIMITED)
            service.operationalAttemptHandler = { work ->
                handled.send(work)
                null
            }
            service.onListenerConnected()

            val now = System.currentTimeMillis()
            val self = Person.Builder().setName("Loja").setKey("self").build()
            val peer = Person.Builder().setName("Cliente").setKey("peer-1").build()
            val sbnWithOwn = StatusBarNotification(
                "com.whatsapp.w4b",
                "com.whatsapp.w4b",
                1,
                null,
                0,
                0,
                0,
                Notification.Builder(context, "test")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setShortcutId("chat-restore-1")
                    .setStyle(
                        Notification.MessagingStyle(self)
                            .setGroupConversation(false)
                            .addMessage(Notification.MessagingStyle.Message("oi", now - 2_000L, peer))
                            .addMessage(Notification.MessagingStyle.Message("Resposta do robô", now - 1_000L, self)),
                    )
                    .build(),
                Process.myUserHandle(),
                now - 1_000L,
            )
            service.onNotificationPosted(sbnWithOwn)
            val first = withTimeout(10_000) { handled.receive() }
            assertTrue(first.batch.events.any { it.own })
            delay(50)

            // A troca de dados falha ANTES de gravar: o banco segue o mesmo, e a fala da dona que o robo lembra continua valendo.
            runCatching {
                validateAndRestoreWithCompletion(
                    prepare = { "validada" },
                    pauseBeforeWrite = {},
                    restore = { throw IllegalStateException("disco cheio") },
                    clearPreferences = {},
                )
            }

            val sbnAfterRestore = StatusBarNotification(
                "com.whatsapp.w4b",
                "com.whatsapp.w4b",
                1,
                null,
                0,
                0,
                0,
                Notification.Builder(context, "test")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setShortcutId("chat-restore-1")
                    .setStyle(
                        Notification.MessagingStyle(self)
                            .setGroupConversation(false)
                            .addMessage(Notification.MessagingStyle.Message("quero pedir", now, peer)),
                    )
                    .build(),
                Process.myUserHandle(),
                now,
            )
            service.onNotificationPosted(sbnAfterRestore)
            val second = withTimeout(10_000) { handled.receive() }
            assertEquals(first.batch.identityHash, second.batch.identityHash)
            assertTrue(
                "troca que falhou antes de gravar nao pode apagar a fala da dona que o servico lembra: ${second.carriedOwnEvents}",
                second.carriedOwnEvents.any { it.own },
            )
        } finally {
            controller.destroy()
            memoryDb.close()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test(timeout = 30_000)
    fun `caca G3 - service - listener drops with the dismissed owner speech queued - pauses the chat from the speech and sends nothing`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        val memoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
        val controller = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            val service = controller.get()
            service.databaseProvider = { memoryDb }
            service.profileSerialProvider = { 7L }
            // Bandeja vazia: a notificacao ja foi dispensada.
            service.activeNotificationsProvider = { emptyArray() }
            val handled = Channel<QueuedOperationalWork>(Channel.UNLIMITED)
            service.operationalAttemptHandler = { work ->
                // O ouvinte cai com o item ainda na fila: o servico segue para o processamento real (`?:`) com ele caido.
                ConversationBindings(memoryDb).observe(work.batch.identityHash, "Cliente", System.currentTimeMillis())
                settings.setListenerConnected(false)
                handled.send(work)
                null
            }
            service.onListenerConnected()

            val now = System.currentTimeMillis()
            val self = Person.Builder().setName("Loja").setKey("self").build()
            val peer = Person.Builder().setName("Cliente").setKey("peer-1").build()
            val ownAt = now - 1_000L
            service.onNotificationPosted(
                StatusBarNotification(
                    "com.whatsapp.w4b", "com.whatsapp.w4b", 1, null, 0, 0, 0,
                    Notification.Builder(context, "test")
                        .setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setShortcutId("chat-g3-1")
                        .setStyle(
                            Notification.MessagingStyle(self)
                                .setGroupConversation(false)
                                .addMessage(Notification.MessagingStyle.Message("oi", now - 2_000L, peer))
                                .addMessage(Notification.MessagingStyle.Message("Pode deixar que eu atendo", ownAt, self)),
                        )
                        .build(),
                    Process.myUserHandle(),
                    now - 1_000L,
                ),
            )
            val work = withTimeout(10_000) { handled.receive() }
            assertTrue(work.batch.events.any { it.own })
            val id = work.batch.identityHash

            var pausedAt = 0L
            repeat(100) {
                val binding = memoryDb.dao().messagingBinding(id)
                if (binding != null && binding.paused) pausedAt = binding.pausedAt
                if (pausedAt != 0L) return@repeat
                delay(100)
            }
            assertEquals("a fala da dona precisa pausar a conversa mesmo com o ouvinte caido", ownAt, pausedAt)
            assertTrue("so a fala da dona e gravada, nunca a mensagem do cliente", work.batch.events.filter { !it.own }.none {
                memoryDb.openHelper.writableDatabase.query(
                    androidx.sqlite.db.SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ?", arrayOf<Any>(it.eventKey)),
                ).use { c -> c.moveToFirst() }
            })
            assertTrue("nada e enviado", memoryDb.dao().pendingOutboxForConversation(id).isEmpty())
        } finally {
            controller.destroy()
            memoryDb.close()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    // ---------- B6: bandeja ilegível não pode virar aviso falso de confirmação dispensada ----------

    @Test(timeout = 30_000)
    fun `unreadable tray does not record dismissed confirmation warning`() = runBlocking {
        File(context.noBackupFilesDir, "activation.v1").delete()
        File(context.noBackupFilesDir, ActivationRuntime.CLOCK_FILE_NAME).delete()
        ActivationRuntime.resetForTest()
        val keysDir = File(context.cacheDir, "b6-keys-${System.nanoTime()}").apply { mkdirs() }
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val keys = TestKeys(keysDir)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val activation = ActivationRuntime.newController(context, keys.verifier)
        activation.initialize()
        assertEquals(ActivationResult.ACTIVATED, activation.activate(keys.issuer().issue(deviceId)))
        ActivationRuntime.setForTest(activation)

        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        val memoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
        val controller = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            val dao = memoryDb.dao()
            dao.saveSettings(BotSettingsEntity(paused = true))
            val cardapio = SampleRestaurante.cardapio("marmita")
            val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
                .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
            RoomStoreRepository(memoryDb).saveSettings(
                StoreSettings(storeName = "Cantina da Vila", isOpen = true, pixKey = "pix@cantinadavila.exemplo"),
            )
            RoomStoreRepository(memoryDb).saveNeighborhood(Neighborhood("centro", "Centro", 500L))
            assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(memoryDb).mudar { _, _ -> cardapio to turnos })

            val now = System.currentTimeMillis()
            val registeredAt = now - 86_400_000L
            dao.saveClient(
                ClientEntity(
                    id = "client-b6",
                    name = "João Silva",
                    phone = "",
                    source = "whatsapp",
                    nameConfirmed = true,
                    age18ConfirmedAt = registeredAt,
                    lgpdNoticeShownAt = registeredAt,
                    createdAt = registeredAt,
                ),
            )

            val self = Person.Builder().setName("Loja").setKey("self").build()
            val peer = Person.Builder().setName("João Silva").setKey("peer-b6").build()
            fun makeSbn(id: Int, shortcut: String, body: String, at: Long): StatusBarNotification =
                StatusBarNotification(
                    "com.whatsapp.w4b",
                    "com.whatsapp.w4b",
                    id,
                    null,
                    0,
                    0,
                    0,
                    Notification.Builder(context, "test")
                        .setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setShortcutId(shortcut)
                        .setStyle(
                            Notification.MessagingStyle(self)
                                .setGroupConversation(false)
                                .addMessage(Notification.MessagingStyle.Message(body, at, peer)),
                        )
                        .build(),
                    Process.myUserHandle(),
                    at,
                )

            val confirmSbn = makeSbn(1, "chat-b6", "1", now - 1_000L)
            val confirmBatch = requireNotNull(
                OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, confirmSbn.notification),
            )
            val chatId = confirmBatch.identityHash
            val confirmEventKey = confirmBatch.events.single().eventKey

            val bindings = ConversationBindings(memoryDb)
            bindings.observe(chatId, "João Silva", now - 60_000L)
            assertTrue(bindings.link(chatId, "client-b6"))
            assertTrue(bindings.resume(chatId, 0L))

            val setupAdapter = FakeMessagingAdapter()
            val preSteps = listOf(
                "Oi", "1", "1", "2", "1", "1", "pronto", "1", "1",
                "Rua das Flores, 120, portão azul", "1", "1",
            )
            preSteps.forEachIndexed { idx, body ->
                val at = now - 60_000L + idx * 3_000L
                val res = OperationalMessageProcessor(
                    db = memoryDb,
                    adapter = setupAdapter,
                    enabled = { true },
                    now = { at },
                ).process(
                    OperationalBatch(
                        chatId,
                        OperationalIdentitySource.SHORTCUT,
                        "João Silva",
                        listOf(OperationalEvent("b6-pre-$idx", body, at, own = false)),
                    ),
                )
                assertEquals("Passo $idx ($body) deve responder", SendResult.Sent, res)
            }
            assertEquals("PEDIDO", dao.conversation(chatId)?.step)
            assertEquals(Parte.RESUMO, RoomOrderSessionStore(memoryDb).load(chatId)?.state?.pedido?.parte)

            val failTray = AtomicBoolean(false)
            val trayErrors = AtomicInteger(0)
            val twoErrorsSeen = CompletableDeferred<Unit>()
            val sentinel = makeSbn(2, "chat-b6-sentinel", "oi", now)
            val sentinelReached = CompletableDeferred<Unit>()

            val service = controller.get()
            service.databaseProvider = { memoryDb }
            service.profileSerialProvider = { 7L }
            service.activeNotificationsProvider = { emptyArray() }
            service.onListenerConnected()

            service.replyPacing = ReplyPacing {
                // A bandeja passa a falhar exatamente durante o ritmo de envio (depois da transação gravar o pedido).
                failTray.set(true)
            }
            service.activeNotificationsProvider = {
                if (failTray.get()) {
                    if (trayErrors.incrementAndGet() >= 2) twoErrorsSeen.complete(Unit)
                    throw SecurityException("bandeja indisponível")
                }
                arrayOf(confirmSbn)
            }
            service.onNotificationPosted(confirmSbn)

            withTimeout(10_000) { twoErrorsSeen.await() }
            failTray.set(false)
            service.activeNotificationsProvider = {
                sentinelReached.complete(Unit)
                emptyArray()
            }
            service.onNotificationPosted(sentinel)
            withTimeout(10_000) { sentinelReached.await() }

            assertEquals(1, OrderStore(memoryDb).ordersBetween(0L, Long.MAX_VALUE).size)
            assertEquals("PENDING", dao.outboxMessage("reply:$confirmEventKey")?.state)
            assertTrue(
                "bandeja ilegível (exceção) não pode gravar aviso falso de confirmação dispensada",
                settings.dismissedConfirmationWarnings.isEmpty(),
            )

            // Caminho puro: null e exceção viram Unreadable; lista sem a chave vira Missing; lista com a chave vira Found.
            var unreadableCallbacks = 0
            assertEquals(
                TrayNotificationLookup.Unreadable,
                lookupTrayNotification("k1", readActiveNotifications = { null }, onUnreadable = { unreadableCallbacks++ }),
            )
            assertEquals(0, unreadableCallbacks)
            assertEquals(
                TrayNotificationLookup.Unreadable,
                lookupTrayNotification(
                    "k1",
                    readActiveNotifications = { throw SecurityException("sem acesso") },
                    onUnreadable = { unreadableCallbacks++ },
                ),
            )
            assertEquals(1, unreadableCallbacks)
            assertEquals(
                TrayNotificationLookup.Missing,
                lookupTrayNotification("k1", readActiveNotifications = { emptyArray() }),
            )
            assertEquals(
                TrayNotificationLookup.Found(confirmSbn),
                lookupTrayNotification(confirmSbn.key, readActiveNotifications = { arrayOf(confirmSbn) }),
            )
        } finally {
            controller.destroy()
            memoryDb.close()
            settings.setListenerConnected(false)
            settings.clearLocalData()
            ActivationRuntime.resetForTest()
            File(context.noBackupFilesDir, "activation.v1").delete()
            File(context.noBackupFilesDir, ActivationRuntime.CLOCK_FILE_NAME).delete()
            keysDir.deleteRecursively()
        }
    }

    // ---------- Relógio adiantado: nova tentativa no despachante (porte do Barber Flow 4b9ff24) ----------

    @Test(timeout = 30_000)
    fun `future skew retry in dispatcher reprocesses after delay and newer snapshot supersedes pending retry`() = runBlocking {
        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
            setListenerConnected(true)
        }
        val prefs = context.getSharedPreferences("messaging_safety", android.content.Context.MODE_PRIVATE)
        val memoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val dao = memoryDb.dao()
            dao.saveSettings(BotSettingsEntity(paused = true))
            // Loja cadastrada: sem ela o robô fica calado.
            memoryDb.store().upsertSettings(StoreSettingsEntity(storeName = "Adega Teste"))
            val chatA = "wa:" + "a".repeat(64)
            val chatB = "wa:" + "b".repeat(64)
            dao.saveClient(ClientEntity("client-skew", "Cliente", ""))
            dao.saveClient(ClientEntity("client-skew-b", "Outro", ""))
            val bindings = ConversationBindings(memoryDb)
            val baseNow = System.currentTimeMillis()
            bindings.observe(chatA, "Cliente", baseNow - 60_000L)
            assertTrue(bindings.link(chatA, "client-skew"))
            assertTrue(bindings.resume(chatA, 0))
            bindings.observe(chatB, "Outro", baseNow - 60_000L)
            assertTrue(bindings.link(chatB, "client-skew-b"))
            assertTrue(bindings.resume(chatB, 0))

            val fake = FakeMessagingAdapter()
            val chatAAttempts = AtomicInteger(0)
            val chatADone = CompletableDeferred<SendResult?>()
            val chatBFirstDone = CompletableDeferred<Unit>()
            val chatBDone = CompletableDeferred<QueuedOperationalWork>()
            val chatBAttempts = AtomicInteger(0)

            val dispatcher = OperationalEventDispatcher(
                scope = scope,
                now = System::currentTimeMillis,
                processAttempt = { work ->
                    val processor = OperationalMessageProcessor(
                        db = memoryDb,
                        adapter = fake,
                        enabled = { true },
                        now = System::currentTimeMillis,
                        settings = settings,
                    )
                    val result = processor.process(work.batch, work.receivedAt, work.carriedOwnEvents)
                    val directive = finalizeOperationalAttempt(
                        result = result,
                        work = work,
                        settings = settings,
                        canRetry = { true },
                        findPendingRetryAt = { findOperationalPendingRetryAt(memoryDb, work.batch, carriedOutboxId = processor.lastCarriedOutboxId) },
                        futureSkewRetryAt = processor.futureSkewRetryAt,
                        onFutureSkewExhausted = { processor.recordFutureSkewSilence(work.batch) },
                    )
                    if (work.batch.identityHash == chatA) {
                        chatAAttempts.incrementAndGet()
                        if (result == SendResult.Sent) chatADone.complete(result)
                    } else if (work.batch.identityHash == chatB) {
                        if (chatBAttempts.incrementAndGet() == 1) {
                            chatBFirstDone.complete(Unit)
                        } else if (result == SendResult.Sent) {
                            chatBDone.complete(work)
                        }
                    }
                    directive
                },
            )
            try {
                // Parte 1: evento 500 ms no futuro em chatA -> a tentativa 0 agenda a nova tentativa e a tentativa 1 responde.
                val skewedAt = System.currentTimeMillis() + 500L
                val batchA = OperationalBatch(
                    identityHash = chatA,
                    identitySource = OperationalIdentitySource.SHORTCUT,
                    displayLabel = "Cliente",
                    events = listOf(OperationalEvent("skew-svc-a1", "oi", skewedAt, own = false)),
                )
                assertTrue(dispatcher.enqueue(batchA, "k-skew-a"))
                val finalA = withTimeout(10_000) { chatADone.await() }
                assertEquals(SendResult.Sent, finalA)
                assertTrue("deve ter precisado de nova tentativa apos o atraso: ${chatAAttempts.get()}", chatAAttempts.get() >= 2)
                assertEquals(1, fake.sent.count { it.first == chatA })
                assertEquals(0, prefs.getInt("op_failures", 0))
                assertFalse(settings.paused)

                // Parte 2: a nova tentativa por adiantamento em chatB é substituída se chegar um retrato mais novo antes do timer.
                val delayedAt = System.currentTimeMillis() + 3_500L
                val oldBatchB = OperationalBatch(
                    identityHash = chatB,
                    identitySource = OperationalIdentitySource.SHORTCUT,
                    displayLabel = "Outro",
                    events = listOf(OperationalEvent("skew-svc-b-old", "oi", delayedAt, own = false)),
                )
                assertTrue(dispatcher.enqueue(oldBatchB, "k-skew-b-old"))
                withTimeout(10_000) { chatBFirstDone.await() }
                delay(50)

                val freshBatchB = OperationalBatch(
                    identityHash = chatB,
                    identitySource = OperationalIdentitySource.SHORTCUT,
                    displayLabel = "Outro",
                    events = listOf(OperationalEvent("skew-svc-b-fresh", "oi", System.currentTimeMillis() - 10L, own = false)),
                )
                assertTrue(dispatcher.enqueue(freshBatchB, "k-skew-b-fresh"))
                val handledB = withTimeout(10_000) { chatBDone.await() }
                assertEquals("retrato mais novo deve vencer com attempt 0", 0, handledB.attempt)
                assertEquals(freshBatchB, handledB.batch)
                assertEquals(1, fake.sent.count { it.first == chatB })
            } finally {
                dispatcher.stopAndJoin()
            }
        } finally {
            scope.cancel()
            memoryDb.close()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    private fun skewTestSettings() = MessagingSettings(context).apply {
        setListenerConnected(false)
        clearLocalData()
        operationalEnabled = true
        paused = false
        setListenerConnected(true)
    }

    private fun skewTestBatch(key: String, at: Long) = OperationalBatch(
        identityHash = "wa:" + "c".repeat(64),
        identitySource = OperationalIdentitySource.SHORTCUT,
        displayLabel = "Cliente",
        events = listOf(OperationalEvent(key, "1", at, own = false)),
    )

    @Test(timeout = 30_000)
    fun `a clock-skew retry does not spend the send budget, so the reply keeps its three send attempts`() = runBlocking {
        val settings = skewTestSettings()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val attempts = java.util.concurrent.CopyOnWriteArrayList<Int>()
            val finished = CompletableDeferred<Unit>()
            val dispatcher = OperationalEventDispatcher(
                scope = scope,
                now = System::currentTimeMillis,
                processAttempt = { work ->
                    attempts += work.attempt
                    val first = attempts.size == 1
                    // 1ª passada: lote recusado por relógio adiantado. Depois: o pedido já está gravado, mas o envio da
                    // confirmação dá Unavailable todas as vezes.
                    val directive = finalizeOperationalAttempt(
                        result = if (first) null else SendResult.Unavailable("sem ação de resposta"),
                        work = work,
                        settings = settings,
                        canRetry = { true },
                        findPendingRetryAt = { System.currentTimeMillis() + 20L },
                        futureSkewRetryAt = if (first) System.currentTimeMillis() + 20L else null,
                    )
                    if (directive == null) finished.complete(Unit)
                    directive
                },
            )
            try {
                assertTrue(dispatcher.enqueue(skewTestBatch("budget-1", System.currentTimeMillis()), "k-budget"))
                withTimeout(10_000) { finished.await() }
                delay(300)
                assertEquals(
                    "1 passada de relógio + as 3 tentativas de envio (0, 1 e 2), nenhuma a menos e nenhuma a mais",
                    listOf(0, 0, 1, 2),
                    attempts.toList(),
                )
            } finally {
                dispatcher.stopAndJoin()
            }
        } finally {
            scope.cancel()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test(timeout = 30_000)
    fun `a clock-skew retry for an event almost 5 s ahead only runs after the event instant`() = runBlocking {
        val settings = skewTestSettings()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val calls = AtomicInteger(0)
            val secondRunAt = AtomicLong(0L)
            val finished = CompletableDeferred<Unit>()
            // A mensagem vem 4,99 s à frente: o instante da nova tentativa (+50 ms de folga) passa do teto de 5 s do atraso.
            val eventAt = System.currentTimeMillis() + 4_990L
            val dispatcher = OperationalEventDispatcher(
                scope = scope,
                now = System::currentTimeMillis,
                processAttempt = { work ->
                    if (calls.incrementAndGet() == 1) {
                        finalizeOperationalAttempt(
                            result = null,
                            work = work,
                            settings = settings,
                            canRetry = { true },
                            findPendingRetryAt = { null },
                            futureSkewRetryAt = eventAt + OperationalMessageProcessor.FUTURE_SKEW_BUFFER_MS,
                        )
                    } else {
                        secondRunAt.set(System.currentTimeMillis())
                        finished.complete(Unit)
                        null
                    }
                },
            )
            try {
                assertTrue(dispatcher.enqueue(skewTestBatch("edge-1", eventAt), "k-edge"))
                withTimeout(15_000) { finished.await() }
                assertTrue(
                    "a nova tentativa rodou ${eventAt - secondRunAt.get()} ms ANTES do horário da mensagem",
                    secondRunAt.get() >= eventAt,
                )
            } finally {
                dispatcher.stopAndJoin()
            }
        } finally {
            scope.cancel()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    // ---------- Porte da caca A, achado 2: bandeja ilegivel por um instante nao pode deixar a resposta parada ----------

    @Test(timeout = 60_000)
    fun `caca A2 - tray unreadable for a moment after the wait is retried and the confirmation is sent`() = runBlocking {
        File(context.noBackupFilesDir, "activation.v1").delete()
        File(context.noBackupFilesDir, ActivationRuntime.CLOCK_FILE_NAME).delete()
        ActivationRuntime.resetForTest()
        val keysDir = File(context.cacheDir, "a2-keys-${System.nanoTime()}").apply { mkdirs() }
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val keys = TestKeys(keysDir)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val activation = ActivationRuntime.newController(context, keys.verifier)
        activation.initialize()
        assertEquals(ActivationResult.ACTIVATED, activation.activate(keys.issuer().issue(deviceId)))
        ActivationRuntime.setForTest(activation)

        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        val memoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
        val controller = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            val dao = memoryDb.dao()
            dao.saveSettings(BotSettingsEntity(paused = true))
            val cardapio = SampleRestaurante.cardapio("marmita")
            val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
                .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
            RoomStoreRepository(memoryDb).saveSettings(
                StoreSettings(storeName = "Cantina da Vila", isOpen = true, pixKey = "pix@cantinadavila.exemplo"),
            )
            RoomStoreRepository(memoryDb).saveNeighborhood(Neighborhood("centro", "Centro", 500L))
            assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(memoryDb).mudar { _, _ -> cardapio to turnos })

            val now = System.currentTimeMillis()
            val registeredAt = now - 86_400_000L
            dao.saveClient(
                ClientEntity(
                    id = "client-a2",
                    name = "João Silva",
                    phone = "",
                    source = "whatsapp",
                    nameConfirmed = true,
                    age18ConfirmedAt = registeredAt,
                    lgpdNoticeShownAt = registeredAt,
                    createdAt = registeredAt,
                ),
            )

            val self = Person.Builder().setName("Loja").setKey("self").build()
            val peer = Person.Builder().setName("João Silva").setKey("peer-a2").build()
            val pending = PendingIntent.getBroadcast(context, 0, Intent("local.test.reply.a2"), PendingIntent.FLAG_UPDATE_CURRENT)
            shadowOf(pending).setCreatorPackage("com.whatsapp.w4b")
            val replyAction = Notification.Action.Builder(null, "Responder", pending)
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                .addRemoteInput(RemoteInput.Builder("reply").build())
                .build()
            val confirmSbn = StatusBarNotification(
                "com.whatsapp.w4b", "com.whatsapp.w4b", 1, null, 0, 0, 0,
                Notification.Builder(context, "test")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setShortcutId("chat-a2")
                    .addAction(replyAction)
                    .setStyle(
                        Notification.MessagingStyle(self)
                            .setGroupConversation(false)
                            .addMessage(Notification.MessagingStyle.Message("1", now - 1_000L, peer)),
                    )
                    .build(),
                Process.myUserHandle(),
                now - 1_000L,
            )
            val confirmBatch = requireNotNull(
                OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, confirmSbn.notification),
            )
            val chatId = confirmBatch.identityHash
            val confirmEventKey = confirmBatch.events.single().eventKey

            val bindings = ConversationBindings(memoryDb)
            bindings.observe(chatId, "João Silva", now - 60_000L)
            assertTrue(bindings.link(chatId, "client-a2"))
            assertTrue(bindings.resume(chatId, 0L))

            val setupAdapter = FakeMessagingAdapter()
            val preSteps = listOf(
                "Oi", "1", "1", "2", "1", "1", "pronto", "1", "1",
                "Rua das Flores, 120, portão azul", "1", "1",
            )
            preSteps.forEachIndexed { idx, body ->
                val at = now - 60_000L + idx * 3_000L
                val res = OperationalMessageProcessor(
                    db = memoryDb,
                    adapter = setupAdapter,
                    enabled = { true },
                    now = { at },
                ).process(
                    OperationalBatch(
                        chatId,
                        OperationalIdentitySource.SHORTCUT,
                        "João Silva",
                        listOf(OperationalEvent("a2-pre-$idx", body, at, own = false)),
                    ),
                )
                assertEquals("Passo $idx ($body) deve responder", SendResult.Sent, res)
            }
            assertEquals("PEDIDO", dao.conversation(chatId)?.step)
            assertEquals(Parte.RESUMO, RoomOrderSessionStore(memoryDb).load(chatId)?.state?.pedido?.parte)

            val service = controller.get()
            service.databaseProvider = { memoryDb }
            service.profileSerialProvider = { 7L }
            service.activeNotificationsProvider = { emptyArray() }
            service.onListenerConnected()

            // A bandeja falha 2 leituras logo depois da espera (HyperOS religando o ouvinte) e volta ao normal, sem o
            // ouvinte cair e sem nenhuma notificacao nova do cliente.
            val failTray = AtomicBoolean(false)
            val failedReads = AtomicInteger(0)
            val firstPacing = AtomicBoolean(true)
            service.replyPacing = ReplyPacing { if (firstPacing.getAndSet(false)) failTray.set(true) }
            service.activeNotificationsProvider = {
                if (failTray.get()) {
                    if (failedReads.incrementAndGet() >= 2) failTray.set(false)
                    throw SecurityException("ouvinte indisponível")
                }
                arrayOf(confirmSbn)
            }

            service.onNotificationPosted(confirmSbn)
            withTimeout(30_000) {
                while (shadowOf(context).broadcastIntents.isEmpty()) delay(50)
            }
            delay(300)

            assertEquals("a resposta sai uma unica vez", 1, shadowOf(context).broadcastIntents.size)
            assertEquals("SENT", dao.outboxMessage("reply:$confirmEventKey")?.state)
            assertEquals(1, OrderStore(memoryDb).ordersBetween(0L, Long.MAX_VALUE).size)
            assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
        } finally {
            controller.destroy()
            memoryDb.close()
            settings.setListenerConnected(false)
            settings.clearLocalData()
            ActivationRuntime.resetForTest()
            File(context.noBackupFilesDir, "activation.v1").delete()
            File(context.noBackupFilesDir, ActivationRuntime.CLOCK_FILE_NAME).delete()
            keysDir.deleteRecursively()
        }
    }

    // ---------- Caca A, achado 3 (servico): fala do dono em notificacao dispensada fica gravada no banco ----------

    @Test(timeout = 60_000)
    fun `caca A3 - owner reply in a notification dismissed before the worker arrived pauses the chat in the database`() = runBlocking {
        File(context.noBackupFilesDir, "activation.v1").delete()
        ActivationRuntime.resetForTest()
        val keysDir = File(context.cacheDir, "a3-keys-${System.nanoTime()}").apply { mkdirs() }
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val keys = TestKeys(keysDir)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val activation = ActivationRuntime.newController(context, keys.verifier)
        activation.initialize()
        assertEquals(ActivationResult.ACTIVATED, activation.activate(keys.issuer().issue(deviceId)))
        ActivationRuntime.setForTest(activation)

        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        val memoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
        val controller = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            val dao = memoryDb.dao()
            dao.saveSettings(BotSettingsEntity(paused = true))
            dao.saveClient(ClientEntity("client-a3", "João Silva", ""))
            val now = System.currentTimeMillis()
            val self = Person.Builder().setName("Loja").setKey("self").build()
            val peer = Person.Builder().setName("João Silva").setKey("peer-a3").build()
            val sbn = StatusBarNotification(
                "com.whatsapp.w4b", "com.whatsapp.w4b", 1, null, 0, 0, 0,
                Notification.Builder(context, "test")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setShortcutId("chat-a3")
                    .setStyle(
                        Notification.MessagingStyle(self)
                            .setGroupConversation(false)
                            .addMessage(Notification.MessagingStyle.Message("oi", now - 6_000L, peer))
                            .addMessage(Notification.MessagingStyle.Message("Pode deixar que eu atendo", now - 4_000L, self)),
                    )
                    .build(),
                Process.myUserHandle(),
                now - 4_000L,
            )
            val batch = requireNotNull(OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, sbn.notification))
            val chatId = batch.identityHash
            val bindings = ConversationBindings(memoryDb)
            bindings.observe(chatId, "João Silva", now - 30_000L)
            assertTrue(bindings.link(chatId, "client-a3"))
            assertTrue(bindings.resume(chatId, 0))

            val service = controller.get()
            service.databaseProvider = { memoryDb }
            service.profileSerialProvider = { 7L }
            service.activeNotificationsProvider = { emptyArray() }
            service.onListenerConnected()

            // O dono respondeu pela notificacao e ela saiu da bandeja (dispensada) antes de o robo chegar nela.
            val tray = AtomicBoolean(true)
            service.activeNotificationsProvider = { if (tray.get()) arrayOf(sbn) else emptyArray() }
            service.operationalAttemptHandler = null
            tray.set(false)
            service.onNotificationPosted(sbn)
            withTimeout(20_000) {
                while (bindings.get(chatId)?.paused != true) delay(50)
            }
            assertTrue(bindings.get(chatId)!!.paused)
            assertTrue(shadowOf(context).broadcastIntents.isEmpty())
        } finally {
            controller.destroy()
            memoryDb.close()
            settings.setListenerConnected(false)
            settings.clearLocalData()
            ActivationRuntime.resetForTest()
            File(context.noBackupFilesDir, "activation.v1").delete()
            keysDir.deleteRecursively()
        }
    }

    // ---------- Caca E, achado 6: bandeja ilegivel nas 3 passadas nao pode engolir a fala do dono ----------

    @Test(timeout = 60_000)
    fun `caca E6 - tray unreadable on every attempt still records the owner speech on the last one`() = runBlocking {
        File(context.noBackupFilesDir, "activation.v1").delete()
        ActivationRuntime.resetForTest()
        val keysDir = File(context.cacheDir, "e6-keys-${System.nanoTime()}").apply { mkdirs() }
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        val keys = TestKeys(keysDir)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val activation = ActivationRuntime.newController(context, keys.verifier)
        activation.initialize()
        assertEquals(ActivationResult.ACTIVATED, activation.activate(keys.issuer().issue(deviceId)))
        ActivationRuntime.setForTest(activation)

        val settings = MessagingSettings(context).apply {
            setListenerConnected(false)
            clearLocalData()
            operationalEnabled = true
            paused = false
        }
        val memoryDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().also {
            it.openHelper.writableDatabase
        }
        val controller = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            val dao = memoryDb.dao()
            dao.saveSettings(BotSettingsEntity(paused = true))
            dao.saveClient(ClientEntity("client-e6", "João Silva", ""))
            val now = System.currentTimeMillis()
            val self = Person.Builder().setName("Loja").setKey("self").build()
            val peer = Person.Builder().setName("João Silva").setKey("peer-e6").build()
            val sbn = StatusBarNotification(
                "com.whatsapp.w4b", "com.whatsapp.w4b", 1, null, 0, 0, 0,
                Notification.Builder(context, "test")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setShortcutId("chat-e6")
                    .setStyle(
                        Notification.MessagingStyle(self)
                            .setGroupConversation(false)
                            .addMessage(Notification.MessagingStyle.Message("oi", now - 6_000L, peer))
                            .addMessage(Notification.MessagingStyle.Message("Pode deixar que eu atendo", now - 4_000L, self)),
                    )
                    .build(),
                Process.myUserHandle(),
                now - 4_000L,
            )
            val batch = requireNotNull(OperationalNotificationParser.parse("com.whatsapp.w4b", 7L, sbn.notification))
            val chatId = batch.identityHash
            val bindings = ConversationBindings(memoryDb)
            bindings.observe(chatId, "João Silva", now - 30_000L)
            assertTrue(bindings.link(chatId, "client-e6"))
            assertTrue(bindings.resume(chatId, 0))

            val service = controller.get()
            service.databaseProvider = { memoryDb }
            service.profileSerialProvider = { 7L }
            service.activeNotificationsProvider = { emptyArray() }
            service.onListenerConnected()

            // A bandeja fica ilegivel (HyperOS religando o ouvinte) nas 3 passadas: o despachante descarta o pedido de
            // nova leitura da ultima, e a fala do dono precisa ter ido ao banco ali.
            val reads = AtomicInteger(0)
            service.activeNotificationsProvider = {
                reads.incrementAndGet()
                throw SecurityException("ouvinte indisponível")
            }
            service.onNotificationPosted(sbn)
            withTimeout(30_000) {
                while (bindings.get(chatId)?.paused != true) delay(50)
            }
            assertTrue(bindings.get(chatId)!!.paused)
            assertTrue("as 3 passadas leram a bandeja: ${reads.get()}", reads.get() >= 3)
        } finally {
            controller.destroy()
            memoryDb.close()
            settings.setListenerConnected(false)
            settings.clearLocalData()
            ActivationRuntime.resetForTest()
            File(context.noBackupFilesDir, "activation.v1").delete()
            keysDir.deleteRecursively()
        }
    }
}

package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.data.DataMaintenanceLock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * O aviso no celular "<nome> quer falar com a casa" (plano 18/12): só no robô de verdade, uma vez por pedido, depois da
 * gravação, e o botão "Já atendi" nunca desfaz uma pausa do dono, um bloqueio nem uma manutenção em andamento.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoreRequestAlertsTest : OwnerNoticeHarness() {

    private suspend fun step(chatId: String = chat): OrderStep? = RoomOrderSessionStore(db).load(chatId)?.state?.step

    // ---------- o aviso em si ----------

    @Test fun `asking for the store posts one notification with the approved words, channel and actions`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        assertEquals(OrderStep.HANDOFF, step())

        val notification = requireNotNull(storeRequestPosted())
        assertEquals("Lucas Teste quer falar com a casa", notification.title())
        assertEquals(
            "Até você devolver, o robô só avisa Lucas que a casa vai responder. Responda no WhatsApp e, quando terminar, devolva ao robô na tela Clientes.",
            notification.bigText(),
        )
        assertEquals("pedido_loja", notification.channelId)
        assertEquals(R.drawable.ic_stat_robo, notification.icon)
        val channel = requireNotNull(manager.getNotificationChannel("pedido_loja"))
        assertEquals("Cliente pediu a casa", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)

        val open = shadowOf(requireNotNull(notification.contentIntent))
        assertTrue(open.isActivityIntent)
        assertEquals(MainActivity::class.java.name, open.savedIntent.component!!.className)
        assertEquals("CLIENTES", open.savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
        assertTrue("FLAG_IMMUTABLE", open.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertEquals(listOf("Ver em Clientes", "Já atendi, devolver ao robô"), notification.actions.map { it.title.toString() })
        val viewChat = shadowOf(notification.actions[0].actionIntent)
        assertTrue(viewChat.isActivityIntent)
        assertEquals("CLIENTES", viewChat.savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
        val giveBack = shadowOf(notification.actions[1].actionIntent)
        assertTrue(giveBack.isBroadcastIntent)
        assertEquals(ReturnToRobotReceiver::class.java.name, giveBack.savedIntent.component!!.className)
        assertEquals(chat, giveBack.savedIntent.getStringExtra(ReturnToRobotReceiver.EXTRA_CONVERSATION_ID))
        assertTrue("FLAG_IMMUTABLE", giveBack.flags and PendingIntent.FLAG_IMMUTABLE != 0)
    }

    @Test fun `the ids stay clear of the ones already in use`() {
        val used = listOf(RobotAlerts.NOTIFICATION_ID, RoboLigadoService.NOTIFICATION_ID, 7103, com.barberflow.app.update.UpdateNotification.NOTIFICATION_ID)
        assertEquals(listOf(7101, 7102, 7103, 7104), used)
        assertEquals(7105, StoreRequestAlerts.NOTIFICATION_ID)
        assertEquals(7106, OrderAlerts.NOTIFICATION_ID)
        assertEquals(used.size + 2, (used + StoreRequestAlerts.NOTIFICATION_ID + OrderAlerts.NOTIFICATION_ID).toSet().size)
    }

    @Test fun `typing atendente or choosing option 4 in the menu posts the notice too`() = runBlocking {
        processor().process(batch(chat, event("ask-text", "atendente")))
        assertNotNull(storeRequestPosted(chat))

        say(otherChat, "Oi")
        assertNull(storeRequestPosted(otherChat))
        say(otherChat, "4")
        assertEquals(OrderStep.HANDOFF, step(otherChat))
        assertNotNull(storeRequestPosted(otherChat))
    }

    @Test fun `each conversation gets its own PendingIntents, so one never acts on another`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        processor().process(batch(otherChat, event("ask-b", "loja")))
        val first = requireNotNull(storeRequestPosted(chat))
        val second = requireNotNull(storeRequestPosted(otherChat))
        fun Notification.intents() = listOf(
            shadowOf(contentIntent).savedIntent,
            shadowOf(actions[0].actionIntent).savedIntent,
            shadowOf(actions[1].actionIntent).savedIntent,
        )
        val a = first.intents()
        val b = second.intents()
        for (i in a.indices) {
            assertFalse("intent $i colidiria entre conversas", a[i].filterEquals(b[i]))
            assertNotNull("intent $i sem data única", a[i].data)
        }
        assertEquals(otherChat, shadowOf(second.actions[1].actionIntent).savedIntent.getStringExtra(ReturnToRobotReceiver.EXTRA_CONVERSATION_ID))
    }

    @Test fun `the lock screen only shows a generic version without the customer name`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        val notification = requireNotNull(storeRequestPosted())
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        val publicVersion = requireNotNull(notification.publicVersion)
        val publicTitle = publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        assertEquals("Um cliente quer falar com a casa", publicTitle)
        assertFalse(publicTitle.contains("Lucas"))
        assertNull(publicVersion.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        assertEquals(
            Notification.VISIBILITY_PRIVATE,
            requireNotNull(manager.getNotificationChannel("pedido_loja")).lockscreenVisibility,
        )
    }

    @Test fun `the give back action asks to unlock the phone on Android 12 and newer`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        val actions = requireNotNull(storeRequestPosted()).actions
        assertFalse(actions[0].isAuthenticationRequired)
        assertTrue(actions[1].isAuthenticationRequired)
    }

    @Test fun `the name follows the confirmed name rule, never the provisional one`() = runBlocking {
        // Cliente ainda sem nome confirmado: vale o nome do contato do WhatsApp, nunca o provisório.
        db.dao().saveClient(com.barberflow.app.data.ClientEntity("client2", "Cliente WhatsApp", "", nameConfirmed = false))
        bindings.observe(otherChat, "Marcos Teste", clock + 1)
        processor().process(batch(otherChat, event("ask2", "loja")))
        val notification = requireNotNull(storeRequestPosted(otherChat))
        assertEquals("Marcos Teste quer falar com a casa", notification.title())
        assertTrue(notification.bigText().startsWith("Até você devolver, o robô só avisa Marcos que a casa vai responder."))
    }

    // ---------- uma vez só ----------

    @Test fun `the same event arriving again never posts a second notice`() = runBlocking {
        val same = batch(chat, event("ask", "loja"))
        processor().process(same)
        processor().process(same)
        assertEquals(1, delivered)
        assertEquals(1, shadowOf(manager).allNotifications.size)
    }

    @Test fun `two asks in one batch notify once`() = runBlocking {
        processor().process(batch(chat, event("a1", "loja", clock - 1), event("a2", "loja", clock)))
        assertEquals(1, delivered)
        assertEquals(1, shadowOf(manager).allNotifications.size)
    }

    @Test fun `raising the same conversation twice replaces the first notification`() {
        val alerts = StoreRequestAlerts(context)
        assertTrue(alerts.raise(chat, "Lucas Teste"))
        assertTrue(alerts.raise(chat, "Lucas Teste"))
        assertEquals(1, shadowOf(manager).allNotifications.size)
        assertTrue(alerts.raise(otherChat, "Marina Teste"))
        assertEquals(2, shadowOf(manager).allNotifications.size)
    }

    @Test fun `a message that arrives while the conversation is already waiting posts nothing new`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja", clock - 5)))
        assertEquals(1, delivered)
        processor().process(batch(chat, event("more", "oi", clock - 4), event("more2", "atendente", clock - 3)))
        assertEquals(1, delivered)
    }

    @Test fun `when the farewell cannot be sent the owner still hears about the request`() = runBlocking {
        processor(adapter = FakeMessagingAdapter(fail = true)).process(batch(chat, event("ask", "loja")))
        assertEquals(1, delivered)
        assertNotNull(storeRequestPosted())
    }

    @Test fun `the time of the request is recorded once and later messages do not move it`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja", clock - 5)))
        val binding = requireNotNull(bindings.get(chat))
        assertEquals(AttentionReason.HUMAN.name, binding.attentionReason)
        assertEquals(clock, binding.attentionAt)
        // Uma hora depois o cliente insiste: a hora do pedido (que o cartão "Pediu há X" lê) não anda.
        val later = clock + 3_600_000L
        processor(now = { later }).process(batch(chat, event("late1", "oi", later - 1_000L), event("late2", "tem alguém aí?", later)))
        assertEquals(clock, requireNotNull(bindings.get(chat)).attentionAt)
        assertEquals("o pedido e o lembrete: o robô disse de novo que a casa já foi avisada", 2, delivered)
    }

    // ---------- só os pedidos de pessoa avisam ----------

    @Test fun `a loop breaker handoff is not a request to talk to the store and stickers alone never ring`() = runBlocking {
        for (i in 1..3) {
            processor(now = { clock + i * 1_000L }).process(
                batch(chat, event("stk$i", "💟 Figurinha", clock + i * 1_000L, mediaKind = MediaKind.STICKER)),
            )
        }
        assertEquals(OrderStep.HANDOFF, step())
        assertEquals(AttentionReason.LOOP.name, requireNotNull(bindings.get(chat)).attentionReason)
        assertEquals("só o aviso de que o robô parou nesta conversa", 1, delivered)
        assertNull(storeRequestPosted())
        // E a rota segura recusa: não é um pedido de atendente.
        assertEquals(ReturnToRobotResult.NOT_WAITING, bindings.returnToRobot(chat, requireWaitingForStore = true))
    }

    @Test fun `an ordinary conversation never notifies`() = runBlocking {
        say(chat, "Oi", "1", "1")
        assertEquals(0, delivered)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    // ---------- só depois de gravar, só no robô de verdade ----------

    @Test fun `a batch that rolls back after the transition never notifies`() = runBlocking {
        val snapshotCurrent: suspend () -> Boolean = { db.dao().conversation(chat)?.step != "HANDOFF" }
        processor(snapshotCurrent = snapshotCurrent).process(batch(chat, event("ask", "loja")))
        assertNull("a transição foi desfeita", db.dao().conversation(chat))
        assertEquals(0, delivered)
        assertNull(storeRequestPosted())
    }

    @Test fun `the notice is delivered after the data is committed, never inside the transaction`() = runBlocking {
        var stepWhenDelivered: String? = null
        var inTransaction = true
        processor(
            sink = { _ ->
                stepWhenDelivered = db.dao().conversation(chat)?.step
                inTransaction = db.inTransaction()
            },
        ).process(batch(chat, event("ask", "loja")))
        assertEquals("HANDOFF", stepWhenDelivered)
        assertFalse("o aviso não pode sair de dentro da transação", inTransaction)
    }

    @Test fun `the simulator never raises the owner notice`() = runBlocking {
        // O "Testar o robô" roda o motor sem o processador: nada de aviso, mesmo pedindo a loja.
        val runner = com.barberflow.app.adega.conversation.roomOrderTurnRunner(db)
        val outcome = runner.run(
            conversationId = "sim-chat", clientId = "client",
            input = com.barberflow.app.adega.conversation.OrderInput(text = "loja", mediaKind = MediaKind.TEXT),
            now = clock, withEmojis = false, timeoutMinutes = 30,
        )
        assertEquals(OrderStep.HANDOFF, outcome.step)
        assertTrue("o motor sinaliza o pedido; só o processador entrega o aviso", outcome.humanRequested)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `a failing sink or a denied permission never breaks the robot`() = runBlocking {
        val result = processor(sink = { throw IllegalStateException("sistema falhou") }).process(batch(chat, event("ask", "loja")))
        assertEquals(SendResult.Sent, result)
        assertEquals(OrderStep.HANDOFF, step())

        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(StoreRequestAlerts(context).raise(otherChat, "Marina Teste"))
        assertNull(storeRequestPosted(otherChat))
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        var attempted = false
        val withSecurityError = StoreRequestAlerts(context) { _, _, _ -> attempted = true; throw SecurityException("negado") }
        assertFalse(withSecurityError.raise(otherChat, "Marina Teste"))
        assertTrue(attempted)
    }

    @Test fun `an unexpected error while resolving the notice is swallowed by the delivery`() = runBlocking {
        // Conversa que não existe mais: nada a avisar, e nada pode lançar para dentro do robô.
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.StoreRequested("wa:" + "9".repeat(64)))
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `the alerts-enabled check also sees a blocked store request channel`() {
        StoreRequestAlerts(context).raise(chat, "Lucas Teste")
        assertTrue(RobotAlerts.areAlertsEnabled(context))
        manager.deleteNotificationChannel(StoreRequestAlerts.CHANNEL_ID)
        manager.createNotificationChannel(NotificationChannel(StoreRequestAlerts.CHANNEL_ID, "x", NotificationManager.IMPORTANCE_NONE))
        assertFalse(RobotAlerts.areAlertsEnabled(context))
    }

    // ---------- devolver ao robô: a rota única e segura ----------

    @Test fun `giving back a waiting conversation returns it, clears the cart and cancels only its notice`() = runBlocking {
        // Carrinho cheio antes do pedido de atendente: o item precisa sumir na devolução, como sempre sumiu.
        say(chat, "Oi", "1", "1", "1", "1", "1")
        assertEquals(OrderStep.CART, step())
        assertNotNull(db.menus().get(chat))
        processor(now = { clock + 10_000L }).process(batch(chat, event("ask", "loja", clock + 10_000L)))
        processor().process(batch(otherChat, event("ask-b", "loja")))
        assertEquals(OrderStep.HANDOFF, step())

        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = true))
        assertNull("o aviso desta conversa some", storeRequestPosted(chat))
        assertNotNull("o aviso da outra conversa fica", storeRequestPosted(otherChat))
        val binding = requireNotNull(bindings.get(chat))
        assertFalse(binding.paused)
        assertNull(binding.attentionReason)
        assertNull(binding.attentionAt)
        assertNull("a sessão e o carrinho foram apagados", db.dao().conversation(chat))
        assertNull(db.menus().get(chat))
        assertEquals(OrderStep.HANDOFF, step(otherChat))
    }

    @Test fun `after the owner answers in WhatsApp the conversation is still waiting and can be given back`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja", clock - 10)))
        // O dono responde no WhatsApp: o robô pausa a conversa, mas o pedido continua esperando a devolução.
        processor().process(batch(chat, event("mine", "Oi, é a loja", clock - 5, own = true)))
        assertTrue(requireNotNull(bindings.get(chat)).paused)
        assertEquals(OrderStep.HANDOFF, step())
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = true))
        assertFalse(requireNotNull(bindings.get(chat)).paused)
        assertNull(db.dao().conversation(chat))
    }

    @Test fun `the safe path does nothing when the conversation is not a request anymore`() = runBlocking {
        // Pausada pelo dono, sem pedido de atendente.
        assertTrue(bindings.pause(chat))
        assertEquals(ReturnToRobotResult.NOT_WAITING, bindings.returnToRobot(chat, requireWaitingForStore = true))
        assertTrue(requireNotNull(bindings.get(chat)).paused)
        // Desconhecida.
        assertEquals(ReturnToRobotResult.NOT_WAITING, bindings.returnToRobot("wa:" + "c".repeat(64), requireWaitingForStore = true))
        // Já devolvida.
        processor().process(batch(otherChat, event("ask", "loja")))
        assertTrue(bindings.resume(otherChat))
        val before = requireNotNull(bindings.get(otherChat))
        assertEquals(ReturnToRobotResult.NOT_WAITING, bindings.returnToRobot(otherChat, requireWaitingForStore = true))
        assertEquals(before, bindings.get(otherChat))
    }

    @Test fun `the safe path never unblocks`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        // Bloqueio gravado por cima de uma conversa ainda em atendimento (ordem rara, mas possível).
        db.dao().saveMessagingBinding(requireNotNull(bindings.get(chat)).copy(blocked = true, paused = true))
        assertEquals(ReturnToRobotResult.NOT_WAITING, bindings.returnToRobot(chat, requireWaitingForStore = true))
        assertTrue(requireNotNull(bindings.get(chat)).blocked)
        assertEquals(OrderStep.HANDOFF, step())
    }

    @Test fun `the safe path does nothing while a restore or erase is running`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        val result = DataMaintenanceLock.withMaintenance { bindings.returnToRobot(chat, requireWaitingForStore = true) }
        assertEquals(ReturnToRobotResult.MAINTENANCE, result)
        assertEquals(OrderStep.HANDOFF, step())
        assertNotNull(storeRequestPosted())
    }

    @Test fun `a client shared with another conversation is not handed back and the notice stays`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        db.dao().saveMessagingBinding(requireNotNull(bindings.get(otherChat)).copy(clientId = "client"))
        assertEquals(ReturnToRobotResult.CLIENT_LINKED_ELSEWHERE, bindings.returnToRobot(chat, requireWaitingForStore = true))
        assertEquals(OrderStep.HANDOFF, step())
        assertNotNull("continua esperando a loja: o aviso continua", storeRequestPosted())
    }

    @Test fun `the conversations screen path keeps handing back a conversation the owner paused`() = runBlocking {
        assertTrue(bindings.pause(chat))
        assertEquals(ReturnToRobotResult.RETURNED, bindings.returnToRobot(chat, requireWaitingForStore = false))
        assertFalse(requireNotNull(bindings.get(chat)).paused)
    }

    // ---------- o receptor do botão da notificação ----------

    @Test fun `the receiver gives the conversation back, cancels the notice and the robot answers again`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja", clock - 10)))
        val sentBefore = fake.sent.size
        receive()
        assertNull(storeRequestPosted())
        assertFalse(requireNotNull(bindings.get(chat)).paused)
        assertNull(db.dao().conversation(chat))
        // Devolver recomeça a "geração" da conversa no relógio de verdade: a próxima mensagem tem de ser de agora.
        val real = System.currentTimeMillis()
        val later = processor(now = { real + 2_000L })
        assertEquals(SendResult.Sent, later.process(batch(chat, event("again", "oi", real + 1_000L))))
        assertEquals(sentBefore + 1, fake.sent.size)
    }

    @Test fun `the receiver never lifts the owner global pause`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        val settings = MessagingSettings(context)
        settings.paused = true
        receive()
        assertTrue("a pausa geral do dono continua", settings.paused)
        assertNull(db.dao().conversation(chat))
    }

    @Test fun `the receiver never unblocks, and clears the stale notice`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        assertTrue(bindings.block(chat))
        receive()
        val binding = requireNotNull(bindings.get(chat))
        assertTrue(binding.blocked)
        assertTrue(binding.paused)
        assertNull(storeRequestPosted())
    }

    @Test fun `the receiver does nothing when someone already gave the conversation back`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        assertTrue(bindings.resume(chat))
        val before = requireNotNull(bindings.get(chat))
        receive()
        assertEquals(before, bindings.get(chat))
        assertNull(storeRequestPosted())
    }

    @Test fun `the receiver does not touch a conversation the owner paused without a request`() = runBlocking {
        assertTrue(bindings.pause(chat))
        receive()
        assertTrue(requireNotNull(bindings.get(chat)).paused)
    }

    @Test fun `the receiver ignores a malformed id, a wrong action and an empty intent before touching the database`() = runBlocking {
        var opened = 0
        ReturnToRobotReceiver.databaseProvider = { opened++; db }
        receive("nao-e-uma-conversa")
        receive("wa:" + "A".repeat(64))
        ReturnToRobotReceiver().onReceive(context, Intent(ReturnToRobotReceiver.ACTION_RETURN_TO_ROBOT))
        ReturnToRobotReceiver().onReceive(
            context,
            Intent("com.outro.ACTION").putExtra(ReturnToRobotReceiver.EXTRA_CONVERSATION_ID, chat),
        )
        ReturnToRobotReceiver().onReceive(context, Intent())
        assertEquals(0, opened)
        assertFalse(requireNotNull(bindings.get(chat)).paused)
    }

    @Test fun `the receiver does nothing while a restore or erase is running`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        DataMaintenanceLock.withMaintenance { receive() }
        assertEquals(OrderStep.HANDOFF, step())
        assertNotNull(storeRequestPosted())
    }

    @Test fun `the receiver is private, declared in the manifest, and speaks the adega identity`() {
        val info = context.packageManager.getReceiverInfo(ComponentName(context, ReturnToRobotReceiver::class.java), 0)
        assertFalse("o receptor não pode ser exportado", info.exported)
        assertTrue(ReturnToRobotReceiver.ACTION_RETURN_TO_ROBOT.startsWith("com.robopedidos.app."))
        assertTrue(MainActivity.EXTRA_OPEN_TAB.startsWith("com.robopedidos.app."))
    }

    // ---------- o aviso sai da bandeja quando a conversa deixa de esperar ----------

    private fun noticeLeavesWhen(action: suspend (String) -> Unit) = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        assertNotNull(storeRequestPosted())
        action(chat)
        assertNull("o aviso devia sair da bandeja", storeRequestPosted())
    }

    @Test fun `blocking the conversation takes the notice away`() = noticeLeavesWhen { assertTrue(bindings.block(it)) }

    @Test fun `separating the conversation takes the notice away`() = noticeLeavesWhen { assertTrue(bindings.separate(it)) }

    @Test fun `relinking the conversation to another client takes the notice away`() = noticeLeavesWhen {
        db.dao().saveClient(com.barberflow.app.data.ClientEntity("client3", "Paulo Teste", ""))
        assertTrue(bindings.relink(it, "client3"))
    }

    @Test fun `unlinking the conversation takes the notice away`() = noticeLeavesWhen { assertTrue(bindings.unlink(it)) }

    @Test fun `erasing or restoring data clears every pending owner notice`() = runBlocking {
        processor().process(batch(chat, event("ask", "loja")))
        assertTrue(OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, "o1", 14, "Lucas Teste", 6990L, "Centro")))
        assertEquals(2, shadowOf(manager).allNotifications.size)
        stopRobotExtras(context)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }
}

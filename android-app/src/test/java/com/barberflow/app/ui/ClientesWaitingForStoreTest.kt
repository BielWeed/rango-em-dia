package com.barberflow.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.clientesconversas.ClientesTextos
import com.barberflow.app.clientesconversas.horaCurta
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.PAUSE_AUTO_RESUME_MS
import com.barberflow.app.screens.clientesNowEpochMs
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Plano 18/12: a tela Clientes mostra quem pediu a loja, em um cartão no topo e na linha de cada cliente, com o botão
 * "Devolver ao robô" que usa o mesmo caminho seguro do botão da notificação. Só nomes inventados.
 * T17 F3: a linha de quem espera agora diz "Pediu atendimento" (o estado da conversa), no lugar da linha âmbar antiga
 * "Pediu atendimento", que saiu junto com a tela antiga.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class ClientesWaitingForStoreTest : ShellHarness() {
    private val now = 1_800_000_000_000L
    private val chatMaria = "wa:" + "a".repeat(64)
    private val chatJose = "wa:" + "b".repeat(64)
    private val chatPaula = "wa:" + "c".repeat(64)

    private val maria = ClientEntity("c1", "Maria Teste", "34999990001", nameConfirmed = true)
    private val jose = ClientEntity("c2", "José Teste", "34999990002", nameConfirmed = true)
    private val paula = ClientEntity("c3", "Paula Teste", "34999990003", nameConfirmed = true)

    @Before fun seedClock() {
        clientesNowEpochMs = { now }
        runBlocking { db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = "America/Sao_Paulo")) }
    }

    @After fun resetClock() {
        clientesNowEpochMs = System::currentTimeMillis
    }

    /** Conversa ligada ao cliente; [step] é o passo da sessão e [reason] o motivo gravado no vínculo (null = nenhum). */
    private fun seedConversation(
        chat: String,
        client: ClientEntity,
        step: String? = "HANDOFF",
        reason: AttentionReason? = AttentionReason.HUMAN,
        askedAt: Long = now - 12 * 60_000L,
        blocked: Boolean = false,
    ) = runBlocking {
        db.dao().saveClient(client)
        val bindings = ConversationBindings(db)
        bindings.observe(chat, client.name, now)
        check(bindings.link(chat, client.id))
        check(bindings.resume(chat, 0))
        if (step != null) db.dao().saveConversation(ConversationSessionEntity(chat, client.id, step, askedAt, "k-$chat"))
        if (reason != null) check(RoomCustomerRepository(db).markAttention(chat, reason, askedAt))
        if (blocked) check(bindings.block(chat))
    }

    private fun clientes(): ShellTestActivity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))

    private fun ShellTestActivity.count(text: String) = allTexts(this).count { it == text }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun unmergedRoots(activity: ShellTestActivity): List<SemanticsNode> {
        val windows = listOf(activity.window.decorView) +
            org.robolectric.shadows.ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.mapNotNull { findRoot(it)?.semanticsOwner?.unmergedRootSemanticsNode }
    }

    private fun allTexts(activity: ShellTestActivity): List<String> =
        unmergedRoots(activity).flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }

    private fun ShellTestActivity.showsUnmerged(vararg expected: String) {
        var on = allTexts(this)
        var tries = 0
        while (expected.any { text -> on.none { it.contains(text) } } && tries++ < 200) {
            Thread.sleep(25)
            settle()
            on = allTexts(this)
        }
        for (text in expected) assertTrue("esperava '$text' na tela; tem: $on", on.any { it.contains(text) })
    }

    private fun ShellTestActivity.doesNotShowUnmerged(vararg unexpected: String) {
        val on = allTexts(this)
        for (text in unexpected) assertFalse("não esperava '$text' na tela; tem: $on", on.any { it == text })
    }

    private fun ShellTestActivity.clickByDesc(prefix: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith(prefix) }
        } ?: error("nenhum botão com descrição '$prefix' na tela")
        assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
        settle()
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun ShellTestActivity.returnButtons(): List<SemanticsNode> =
        listOfNotNull(findRoot(window.decorView)?.semanticsOwner?.unmergedRootSemanticsNode).flatMap { it.walk().toList() }.filter { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("Devolver ao robô") }
        }

    private fun ShellTestActivity.clickReturn(name: String) {
        val node = returnButtons().firstOrNull { it.config[SemanticsProperties.ContentDescription].any { d -> d.contains(name) } }
            ?: error("nenhum botão 'Devolver ao robô: $name'; botões: ${returnButtons().map { it.config[SemanticsProperties.ContentDescription] }}")
        assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
        settle()
    }

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    @Test fun `without anyone waiting there is no card and nobody is shown as pediu atendimento`() {
        seedConversation(chatMaria, maria, step = null, reason = null)
        val activity = clientes()
        activity.showsUnmerged("Maria Teste")
        assertTrue(allTexts(activity).none { it.startsWith("Esperando atendimento") })
        assertEquals("sem pedido, ninguém aparece como 'Pediu atendimento'", 0, activity.count("Pediu atendimento"))
        assertTrue(activity.returnButtons().isEmpty())
    }

    // Tela alta: as linhas da lista são preguiçosas e, em 900 dp, o cartão do robô, o de quem espera, a busca e os filtros deixam só a primeira composta.
    @Test @Config(qualifiers = "w360dp-h1800dp") fun `the card lists everyone waiting with the time, the help line and one button each`() {
        seedConversation(chatMaria, maria, askedAt = now - 12 * 60_000L)
        seedConversation(chatJose, jose, askedAt = now - 3 * 3_600_000L)
        val activity = clientes()
        activity.shows("Esperando atendimento (2)")
        val on = allTexts(activity)
        assertTrue(ClientesTextos.ESPERANDO_AJUDA in on)
        assertTrue("Pediu há 12 min" in on)
        assertTrue("Pediu há 3 h" in on)
        assertEquals(2, activity.returnButtons().size)
        // Linha na lista: o estado da conversa de cada um é "Pediu atendimento", nos dois clientes.
        assertEquals(2, activity.count("Pediu atendimento"))
        // Quem espera há mais tempo aparece primeiro no cartão.
        assertEquals("José Teste", on.first { it == "José Teste" || it == "Maria Teste" })
    }

    @Test fun `only waiting clients are shown as pediu atendimento, blocked and loop handoffs are not`() {
        seedConversation(chatMaria, maria)
        seedConversation(chatJose, jose, blocked = true)
        seedConversation(chatPaula, paula, reason = AttentionReason.LOOP)
        val activity = clientes()
        activity.shows("Esperando atendimento (1)")
        assertEquals(1, activity.count("Pediu atendimento"))
        assertEquals(1, activity.returnButtons().size)
    }

    @Test fun `the button hands the conversation back through the shared safe path and clears the cart`() {
        seedConversation(chatMaria, maria)
        seedConversation(chatJose, jose)
        runBlocking {
            db.menus().save(com.barberflow.app.conversation.ConversationMenuEntity(chatMaria, "ORDER_STATE", "{}", now))
        }
        val activity = clientes()
        activity.shows("Esperando atendimento (2)")
        activity.clickReturn("Maria Teste")
        assertNull("a sessão foi apagada", awaitDb({ db.dao().conversation(chatMaria) }, { it == null }))
        runBlocking {
            assertNull("o carrinho foi apagado", db.menus().get(chatMaria))
            val binding = requireNotNull(db.dao().messagingBinding(chatMaria))
            assertFalse(binding.paused)
            assertNull(binding.attentionReason)
            assertEquals("a outra continua esperando", "HANDOFF", db.dao().conversation(chatJose)?.step)
            assertNotNull(db.dao().messagingBinding(chatJose)?.attentionReason)
        }
        activity.shows("Esperando atendimento (1)")
        assertEquals(1, activity.returnButtons().size)
    }

    @Test fun `on a 360dp phone the return button goes below the name so the name is never squeezed`() {
        seedConversation(chatMaria, maria)
        val activity = clientes()
        activity.shows("Esperando atendimento (1)")
        val button = activity.returnButtons().single()
        val density = activity.resources.displayMetrics.density
        // Empilhado = botão na largura toda da linha (360 - 2x24 - 2x16 = 280dp), e o nome fica com a linha inteira acima.
        assertTrue("botão com ${button.size.width / density}dp: ainda divide a linha com o nome", button.size.width >= 270 * density)
    }

    @Test @Config(qualifiers = "w360dp-h3000dp") fun `with the biggest font the buttons stay at least 48dp tall`() {
        seedConversation(chatMaria, maria)
        seedConversation(chatJose, jose, askedAt = now - 60_000L)
        com.barberflow.app.ui.ShellTestActivity.fontScale = 2f
        val activity = clientes()
        activity.shows("Esperando atendimento (2)")
        val buttons = activity.returnButtons()
        assertEquals("botões: ${buttons.size}; textos: ${texts(activity)}", 2, buttons.size)
        val density = activity.resources.displayMetrics.density
        for (button in buttons) assertTrue("botão com ${button.size.height}px (< 48dp)", button.size.height >= 48 * density - 1)
        // As linhas da lista são preguiçosas: com a letra no máximo o cartão empurra parte delas para fora da tela (por isso a tela alta).
        assertTrue(activity.count("Pediu atendimento") >= 1)
    }

    @Test fun `recent loop handoff shows return hour in list and sheet and expired loop handoff returns to robot`() {
        val zone = ZoneId.of("America/Sao_Paulo")
        val marina = ClientEntity("c-marina", "Marina Teste", "34999990004", nameConfirmed = true)
        val carlos = ClientEntity("c-carlos", "Carlos Teste", "34999990005", nameConfirmed = true)
        val chatMarina = "wa:" + "d".repeat(64)
        val chatCarlos = "wa:" + "e".repeat(64)
        val recentAt = now - 12 * 60_000L
        val expiredAt = now - 61 * 60_000L
        val expectedHour = horaCurta(recentAt + PAUSE_AUTO_RESUME_MS, zone)

        seedConversation(chatMarina, marina, reason = AttentionReason.LOOP, askedAt = recentAt)
        seedConversation(chatCarlos, carlos, reason = AttentionReason.LOOP, askedAt = expiredAt)

        val activity = clientes()
        activity.showsUnmerged("Marina Teste", "Carlos Teste")
        activity.clickByDesc("Com você")
        activity.showsUnmerged("Marina Teste", ClientesTextos.ROBO_NAO_ENTENDEU, ClientesTextos.voltaSozinho(expectedHour))
        activity.doesNotShowUnmerged("Carlos Teste", ClientesTextos.SO_VOLTA_QUANDO_DEVOLVER)

        // Na ficha de quem parou por LOOP recente aparece a hora da volta (não "até você devolver").
        activity.clickByDesc("Marina Teste")
        activity.shows("Marina Teste", ClientesTextos.BOTAO_DEVOLVER, expectedHour)
        val sheetTexts = roots(activity).last().walk().toList()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        assertTrue(
            "esperava a hora da volta ($expectedHour) na ficha; textos: $sheetTexts",
            sheetTexts.any {
                it == ClientesTextos.statusNaoEntendeuTexto(expectedHour) ||
                    it.contains("Marina continua com você até $expectedHour")
            },
        )
        assertTrue(
            "LOOP recente não pode aparecer sem prazo; textos: $sheetTexts",
            sheetTexts.none { it.contains("Só volta quando você devolver") || it.contains("até você devolver") },
        )
    }
}

package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.AttentionReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Porte da caça G do Barber Flow (b192b50) para a adega: "Atendente!" (com pontuação, negrito ou emoji) chama a loja em
 * vez de virar nome, comando do próprio robô nunca é gravado como nome, e nome com acento decomposto ou hífen/apóstrofo
 * nas bordas sai limpo. Só nomes fictícios.
 */
class NameAndHumanCommandTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "nm-${++keyCounter}" }

    private val newCtx = AdegaTestFixture.context(customer = AdegaTestFixture.newCustomer(), isNewCustomer = true)

    private fun askingName() = OrderConversationState(step = OrderStep.ASK_NAME, orderKey = "nm-0", firstContact = true)

    private fun answer(text: String): OrderDecision.Reply = machine.handle(askingName(), OrderInput(text), newCtx) as OrderDecision.Reply

    private fun assertCallsTheStore(text: String) {
        val d = answer(text)
        assertEquals("'$text' chama a loja", OrderStep.HANDOFF, d.next.step)
        assertTrue("'$text' avisa a loja", d.effects.contains(OrderEffect.MarkAttention(AttentionReason.HUMAN)))
        assertTrue("'$text' não vira nome", d.effects.none { it is OrderEffect.ConfirmName })
    }

    private fun assertNotAName(text: String) {
        val d = answer(text)
        assertTrue("'$text' não vira nome: ${d.effects}", d.effects.none { it is OrderEffect.ConfirmName })
        assertEquals("'$text' segue pedindo o nome", OrderStep.ASK_NAME, d.next.step)
    }

    @Test
    fun `atendente and loja with punctuation, bold, emoji or the long phrases call the store in the name question`() {
        listOf(
            "Atendente!", "LOJA!!", "Atendente?", "atendente.", "  Atendente  ", "*atendente*", "_loja_", "atendente 🙏",
            "¡Atendente!", "Falar com o atendente", "falar com a atendente?", "Falar com um atendente!", "falar com a loja.",
            "Falar com atendente",
        ).forEach(::assertCallsTheStore)
    }

    @Test
    fun `human command helper is the same for every step`() {
        listOf("atendente!", "loja!", "*loja*", "falar com o atendente", "falar com a atendente", "falar com um atendente").forEach {
            assertTrue(it, isHumanCommand(normalizeCommand(it)))
        }
        listOf("atendentes", "lojas", "loja virtual", "o atendente é ótimo", "atendente 2").forEach {
            assertFalse(it, isHumanCommand(normalizeCommand(it)))
        }
    }

    @Test
    fun `status command takes the whole sentence only`() {
        listOf("Status", "Meu pedido!", "Oi! Meu pedido", "bom dia, meu pedido por favor", "_meu pedido_", "quero ver o meu pedido").forEach {
            assertTrue(it, isStatusCommand(normalizeCommand(it)))
        }
        // Mudança, cancelamento, queixa e texto riscado não são consulta: seguem para quem já cuidava deles.
        listOf(
            "manda meu pedido sem cebola", "mande meu pedido sem cebola", "meu pedido veio errado", "cancela meu pedido", "ver meu pedido e pedir outro",
            "~meu pedido~", "oi", "mande", "oi, cadê meu pedido",
        ).forEach {
            assertFalse(it, isStatusCommand(normalizeCommand(it)))
        }
    }

    @Test
    fun `the robot's own commands and menu words are never saved as the name`() {
        listOf(
            "Reiniciar", "Voltar", "Menu", "Fazer pedido", "Repetir último pedido", "Meu pedido", "Acompanhar pedido",
            "Ver mais", "Anteriores", "Confirmar pedido", "Falar com o dono", "Falar", "Status",
        ).forEach(::assertNotAName)
    }

    @Test
    fun `a real name is still confirmed`() {
        val d = answer("Lucas")
        assertEquals(listOf(OrderEffect.ConfirmName("Lucas")), d.effects)
    }

    @Test
    fun `name with decomposed accent is saved composed and edge hyphens or apostrophes are dropped`() {
        assertEquals("José", parseOrderClientName("José"))
        assertEquals("José", parseOrderClientName("José"))
        assertEquals("Lucas", parseOrderClientName("-Lucas-"))
        assertEquals("Lucas", parseOrderClientName("'Lucas'"))
        assertEquals("Ana Maria", parseOrderClientName("Ana- Maria"))
        assertEquals("D'ávila", parseOrderClientName("D'ávila"))
        assertNull(parseOrderClientName("---"))
        assertNull(parseOrderClientName("'-'"))
        val d = answer("José")
        assertEquals(listOf(OrderEffect.ConfirmName("José")), d.effects)
    }
}

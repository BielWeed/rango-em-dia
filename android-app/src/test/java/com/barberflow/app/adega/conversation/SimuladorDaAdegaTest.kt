package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.RobotSimulator
import com.barberflow.app.adega.conversation.sample.SimBubble
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RobotSimulatorTest {

    private fun advancingClock(
        startMs: Long = BASE_NOW_MS,
        stepMs: Long = 60_000L,
    ): () -> Long {
        var current = startMs - stepMs
        return {
            current += stepMs
            current
        }
    }

    @Test
    fun `hello gets name question`() = runBlocking {
        val simulator = RobotSimulator(clock = advancingClock())

        simulator.send("Oi")

        val bubbles = simulator.bubbles.value
        assertEquals(2, bubbles.size)
        assertEquals(SimBubble(fromClient = true, text = "Oi"), bubbles[0])
        assertFalse(bubbles[1].fromClient)
        assertTrue(
            "Primeira resposta deveria perguntar o nome; veio: ${bubbles[1].text}",
            bubbles[1].text.contains("qual é o seu *nome*?"),
        )
        assertTrue(
            "Primeira resposta deveria citar a Adega do Zé; veio: ${bubbles[1].text}",
            bubbles[1].text.contains("Adega do Zé"),
        )
    }

    @Test
    fun `full example a runs in the simulator`() = runBlocking {
        val simulator = RobotSimulator(clock = advancingClock())
        val clientMessages = listOf(
            "Oi, boa noite",
            "Lucas",
            "1",
            "1",
            "1",
            "1",
            "1",
            "7",
            "1",
            "1",
            "1",
            "1",
            "Rua das Flores, 120, portão azul",
            "4",
            "100",
            "1",
        )

        for (message in clientMessages) {
            simulator.send(message)
        }

        val bubbles = simulator.bubbles.value
        assertEquals(clientMessages.size * 2, bubbles.size)
        val last = bubbles.last()
        assertFalse(last.fromClient)
        assertTrue(
            "Última bolha deveria confirmar o Pedido #1 para Lucas; veio: ${last.text}",
            last.text.startsWith("✅ *Pedido #1 recebido, Lucas!*"),
        )
    }

    @Test
    fun `location button feeds location kind`() = runBlocking {
        val simulator = RobotSimulator(clock = advancingClock())
        // Leva a conversa até ADDRESS_TEXT (cadastro -> 18+ -> Cervejas -> Heineken -> Gelada -> 1x -> fechar -> Centro)
        val stepsToAddressText = listOf("Oi, boa noite", "Lucas", "1", "1", "1", "1", "1", "1", "1")
        for (message in stepsToAddressText) {
            simulator.send(message)
        }

        simulator.sendLocation()

        val bubbles = simulator.bubbles.value
        val clientBubble = bubbles[bubbles.size - 2]
        val botBubble = bubbles.last()
        assertEquals(SimBubble(fromClient = true, text = "📍 Localização"), clientBubble)
        assertFalse(botBubble.fromClient)
        assertTrue(
            "Resposta à localização deveria começar com *Localização recebida!* 📍; veio: ${botBubble.text}",
            botBubble.text.startsWith("*Localização recebida!* 📍"),
        )
        assertTrue(
            "Em ADDRESS_TEXT, deveria pedir complemento; veio: ${botBubble.text}",
            botBubble.text.contains("número da casa/prédio"),
        )
    }

    @Test
    fun `restart clears bubbles and customer`() = runBlocking {
        val simulator = RobotSimulator(clock = advancingClock())
        simulator.send("Oi")
        simulator.send("Lucas")
        assertTrue(simulator.bubbles.value.isNotEmpty())

        simulator.restart()
        assertTrue("restart() deveria limpar todas as bolhas", simulator.bubbles.value.isEmpty())

        simulator.send("Oi")
        val bubbles = simulator.bubbles.value
        assertEquals(2, bubbles.size)
        assertFalse(bubbles[1].fromClient)
        assertTrue(
            "Depois de restart(), 'Oi' deve voltar a perguntar o nome; veio: ${bubbles[1].text}",
            bubbles[1].text.contains("qual é o seu *nome*?"),
        )
    }

    @Test
    fun `emoji switch changes next reply`() = runBlocking {
        val simulator = RobotSimulator(clock = advancingClock())

        simulator.send("Oi")
        val firstBotReply = simulator.bubbles.value.last().text
        assertTrue("Com emojis ligados por padrão, deveria conter 🍻; veio: $firstBotReply", firstBotReply.contains("🍻"))

        simulator.withEmojis = false
        simulator.send("Lucas")
        val secondBotReply = simulator.bubbles.value.last().text
        assertFalse(
            "Com withEmojis = false, a próxima resposta não deveria conter 🍻; veio: $secondBotReply",
            secondBotReply.contains("🍻"),
        )
        assertTrue(
            "Teclas numeradas devem permanecer mesmo sem emojis; veio: $secondBotReply",
            secondBotReply.contains("1️⃣"),
        )
    }

    @Test
    fun `handoff note appears once`() = runBlocking {
        val simulator = RobotSimulator(clock = advancingClock())

        simulator.send("loja")
        val afterFirst = simulator.bubbles.value
        assertEquals(3, afterFirst.size)
        assertEquals(SimBubble(fromClient = true, text = "loja"), afterFirst[0])
        assertFalse(afterFirst[1].fromClient)
        assertTrue(
            "Despedida de handoff deveria citar a Adega do Zé; veio: ${afterFirst[1].text}",
            afterFirst[1].text.contains("Adega do Zé"),
        )
        assertEquals(
            SimBubble(fromClient = false, text = RobotSimulator.HANDOFF_NOTE),
            afterFirst[2],
        )

        simulator.send("tem alguém aí?")
        val afterSecond = simulator.bubbles.value
        assertEquals(4, afterSecond.size)
        assertEquals(SimBubble(fromClient = true, text = "tem alguém aí?"), afterSecond[3])
        assertEquals(
            1,
            afterSecond.count { !it.fromClient && it.text == RobotSimulator.HANDOFF_NOTE },
        )

        simulator.restart()
        simulator.send("loja")
        assertEquals(
            1,
            simulator.bubbles.value.count { !it.fromClient && it.text == RobotSimulator.HANDOFF_NOTE },
        )
    }

    @Test
    fun `blank text is ignored`() = runBlocking {
        var calls = 0
        val baseClock = advancingClock()
        val simulator = RobotSimulator(clock = {
            calls++
            baseClock()
        })

        simulator.send("")
        simulator.send("   \n\t  ")

        assertTrue(simulator.bubbles.value.isEmpty())
        assertEquals(0, calls)
    }

    @Test
    fun `audio and photo buttons feed media kinds`() = runBlocking {
        val simulator = RobotSimulator(clock = advancingClock())

        simulator.sendAudio()
        val afterAudio = simulator.bubbles.value
        assertEquals(2, afterAudio.size)
        assertEquals(SimBubble(fromClient = true, text = "🎤 Mensagem de voz"), afterAudio[0])
        assertTrue(afterAudio[1].text.contains("não consigo ouvir áudio"))

        simulator.sendPhoto()
        val afterPhoto = simulator.bubbles.value
        assertEquals(4, afterPhoto.size)
        assertEquals(SimBubble(fromClient = true, text = "📷 Foto"), afterPhoto[2])
        assertTrue(afterPhoto[3].text.contains("não consigo ouvir áudio"))
    }

    companion object {
        private val BASE_NOW_MS: Long = LocalDate.of(2026, 12, 17)
            .atTime(21, 10)
            .atZone(ZoneId.of("America/Sao_Paulo"))
            .toInstant()
            .toEpochMilli()
    }
}

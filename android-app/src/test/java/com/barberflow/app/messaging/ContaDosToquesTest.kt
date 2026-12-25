package com.barberflow.app.messaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A noite inteira contada sem celular: quando o lembrete toca, com quantos pedidos forem e com o alarme do Android atrasando. */
class ContaDosToquesTest {
    private val min = 60_000L
    private class Pedido(val chegou: Long, val visto: Long? = null, val respondido: Long? = null)

    private class Noite(val lembretes: List<Long>, val curtos: List<Long>)

    /**
     * Uma noite contada em milissegundos. Como no app: a conta é refeita quando chega um pedido, quando alguém o vê, quando a casa responde e
     * quando o alarme toca, e um alarme já marcado só é trocado por outro mais cedo. [atraso]: quanto o Android soma ao tempo pedido (chega a 0,75).
     */
    private fun passar(pedidos: List<Pedido>, atraso: Double = 0.0, virada: Long = -min, ate: Long = pedidos.maxOf { it.chegou } + 120 * min): Noite {
        val lembretes = mutableListOf<Long>(); val curtos = mutableListOf<Long>(); val dados = mutableSetOf<Pedido>(); var marcado: Long? = null; var toca = Long.MAX_VALUE
        for (t in 0L..ate step 15_000L) {
            val alarme = t >= toca
            if (!alarme && pedidos.none { it.chegou == t || it.visto == t || it.respondido == t }) continue
            fun parados() = pedidos.filter { it.chegou <= t && (it.respondido == null || t < it.respondido) }.map { p -> PedidoParado(pedidos.indexOf(p).toString(), p.chegou, p.visto?.takeIf { it <= t }, p in dados) }
            fun noite() = NoiteAteAgora(lembretes.lastOrNull(), null, curtos, pedidos.mapNotNull { it.respondido }.filter { it <= t }, if (t >= virada) virada else -min)
            if (alarme) {
                marcado = null; toca = Long.MAX_VALUE
                val curto = ContaDosToques.curto(parados(), noite(), t)
                if ((ContaDosToques.lembrete(parados(), noite(), t) ?: Long.MAX_VALUE) <= t) lembretes += t else if (curto != null && curto.first <= t) { curtos += t; dados += pedidos[curto.second.id.toInt()] }
            }
            val proximo = listOfNotNull(ContaDosToques.lembrete(parados(), noite(), t), ContaDosToques.curto(parados(), noite(), t)?.first).minOrNull()?.coerceAtLeast(t + 15_000L) ?: continue
            if (proximo < (marcado ?: Long.MAX_VALUE)) { marcado = proximo; toca = t + ((proximo - t) * (1 + atraso)).toLong() }
        }
        return Noite(lembretes, curtos)
    }
    private fun noite(pedidos: List<Pedido>, atraso: Double = 0.0) = passar(pedidos, atraso).lembretes
    private fun List<Long>.minutos() = map { it / min }
    private fun List<Long>.menorEspaco() = zipWithNext { a, b -> b - a }.minOrNull() ?: Long.MAX_VALUE

    @Test fun `one order nobody saw rings at 5, 15 and 30 minutes and then stops`() {
        assertEquals(listOf(5L, 15L, 30L), noite(listOf(Pedido(0))).minutos())
    }

    @Test fun `a second order four minutes later does not add a ring in between`() {
        assertEquals("não aos 9", listOf(5L, 15L, 25L, 35L), noite(listOf(Pedido(0), Pedido(4 * min))).minutos())
    }

    /** O que venceu junto ou logo depois de um lembrete é adiado e sai uma vez por todos. */
    @Test fun `orders due close together share one ring and none is lost`() {
        assertEquals(listOf(5L, 15L, 30L), noite(listOf(Pedido(0), Pedido(0))).minutos())
        assertEquals("vencem com 45 segundos de diferença", listOf(5L, 15L, 25L, 35L), noite(listOf(Pedido(0), Pedido(45_000L))).minutos())
    }

    @Test fun `ten orders never ring less than ten minutes apart and each has its last ring within forty minutes`() {
        for (espaco in listOf(0L, 1L, 2L, 3L, 7L)) {
            val pedidos = List(10) { Pedido(it * espaco * min) }; val toques = noite(pedidos)
            assertTrue("$espaco: ${toques.minutos()}", toques.menorEspaco() >= 10 * min)
            for (p in pedidos) for (espera in ContaDosToques.ESPERAS_MS) {
                val vence = p.chegou + espera
                assertTrue("pedido de ${p.chegou / min} min, o de ${espera / min}: ${toques.minutos()}", toques.any { it in vence - ContaDosToques.FOLGA_MS..vence + 10 * min })
            }
            assertTrue("e acaba", toques.last() <= pedidos.last().chegou + 40 * min)
        }
    }

    /** O Android entrega o alarme até 75% depois: nenhum pedido fica sem lembrete, e dois nunca se emendam. */
    @Test fun `late alarms lose no order and never bring two rings together`() {
        for (espaco in listOf(1L, 3L, 6L, 11L)) {
            val pedidos = List(10) { Pedido(it * espaco * min) }; val toques = noite(pedidos, atraso = 0.75)
            assertTrue("$espaco: ${toques.minutos()}", toques.menorEspaco() >= 10 * min)
            for (p in pedidos) assertTrue("pedido de ${p.chegou / min} min: ${toques.minutos()}", toques.count { it in p.chegou + 5 * min - ContaDosToques.FOLGA_MS..p.chegou + 60 * min } >= 2)
        }
    }

    @Test fun `whoever was seen or answered asks for nothing`() {
        assertEquals(emptyList<Long>(), noite(listOf(Pedido(0, visto = 3 * min))))
        assertEquals("visto depois do primeiro", listOf(5L), noite(listOf(Pedido(0, visto = 7 * min))).minutos())
        assertEquals("respondido depois do segundo", listOf(5L, 15L), noite(listOf(Pedido(0, respondido = 20 * min))).minutos())
        assertEquals("o de B não segue o de A", listOf(15L, 25L, 40L), noite(listOf(Pedido(0, visto = 1 * min), Pedido(10 * min))).minutos())
    }

    @Test fun `a late warning pushes the reminder ten minutes away`() {
        fun proximo(ultimo: Long?, agora: Long) = ContaDosToques.lembrete(listOf(PedidoParado("a", 0)), NoiteAteAgora(ultimo, avisoAtrasado = 4 * min), agora)
        assertEquals("o de 5 espera", 14 * min, proximo(null, 4 * min)); assertEquals("o de 15 espera o de 14", 24 * min, proximo(14 * min, 14 * min))
        assertEquals(34 * min, proximo(24 * min, 24 * min)); assertNull(proximo(34 * min, 34 * min))
    }

    @Test fun `what came due while the phone was off still rings within the hour`() {
        fun proximo(agora: Long) = ContaDosToques.lembrete(listOf(PedidoParado("a", 0)), NoiteAteAgora(), agora)
        assertEquals("venceu e não saiu", 5 * min, proximo(50 * min)); assertNull(proximo(61 * min))
        assertNull(ContaDosToques.lembrete(emptyList(), NoiteAteAgora(), 0))
    }

    /** O alarme que chega segundos antes ou depois da hora não faz tocar duas vezes pelo mesmo. */
    @Test fun `a ring seconds early counts as the one that was due`() {
        fun proximo(ultimo: Long) = ContaDosToques.lembrete(listOf(PedidoParado("a", 0)), NoiteAteAgora(ultimo), ultimo)
        assertEquals(15 * min, proximo(5 * min - 20_000L)); assertNull(proximo(30 * min - 20_000L))
    }

    private fun curtos(vararg pedidos: Pedido, virada: Long = -min, ate: Long = 600 * min) = passar(pedidos.toList(), virada = virada, ate = ate).curtos.minutos()

    /** Visto é visto: os lembretes acabam, e fica um toque só, curto, para quem viu e esqueceu. */
    @Test fun `an order seen and not answered gets one short ring`() {
        assertEquals("aos 15 da chegada", listOf(15L), curtos(Pedido(0, visto = 3 * min)))
        assertEquals("10 depois de visto", listOf(30L), curtos(Pedido(0, visto = 20 * min)))
        assertEquals("visto depois do último lembrete", listOf(52L), curtos(Pedido(0, visto = 42 * min)))
        assertEquals("respondido antes", emptyList<Long>(), curtos(Pedido(0, visto = 3 * min, respondido = 14 * min)))
        assertEquals("ninguém viu: só os lembretes", emptyList<Long>(), curtos(Pedido(0)))
        assertEquals("os de 5 e 15 já tinham saído", listOf(5L, 15L), passar(listOf(Pedido(0, visto = 20 * min))).lembretes.minutos())
    }

    /** O curto espera 10 minutos de qualquer toque, também o do pedido que chegou e ninguém viu; o lembrete não espera o curto. */
    @Test fun `a short ring waits for the others and never holds a reminder`() {
        val antes = passar(listOf(Pedido(0), Pedido(2 * min, visto = 3 * min)))
        assertEquals(listOf(5L, 15L, 30L), antes.lembretes.minutos()); assertEquals("venceu aos 17, esperou o lembrete dos 15, e o dos 30 não esperou por ele", listOf(25L), antes.curtos.minutos())
        assertEquals("10 minutos entre dois curtos", listOf(15L, 25L), curtos(Pedido(0, visto = min), Pedido(min, visto = 2 * min)))
    }

    /** O pedido novo toca sem parar, e o curto por cima o calaria: passados 2 minutos ele não religa. */
    @Test fun `a short ring never cuts an order that arrived and nobody saw`() {
        val noite = passar(listOf(Pedido(0, visto = 3 * min), Pedido(12 * min)))
        assertEquals("o lembrete não muda de hora", listOf(17L, 27L, 42L), noite.lembretes.minutos()); assertEquals("venceu aos 15 e esperou a vez", listOf(37L), noite.curtos.minutos())
        assertEquals("visto aos 14: não há o que calar", listOf(15L), passar(listOf(Pedido(0, visto = 3 * min), Pedido(12 * min, visto = 14 * min, respondido = 16 * min))).curtos.minutos())
        val futuro = listOf(PedidoParado("a", 0, vistoEm = min), PedidoParado("b", 180 * min))
        assertEquals("o relógio voltou para trás: a hora no futuro não prende o curto", 15 * min, ContaDosToques.curto(futuro, NoiteAteAgora(), 20 * min)?.first)
    }

    /** A casa que só usa o WhatsApp e nunca aperta "Aceitar". */
    @Test fun `a house that never answers hears two short rings a night`() {
        val noite = List(10) { Pedido(it * 24 * min, visto = (it * 24 + 2) * min) }.toTypedArray()
        assertEquals(listOf(15L, 39L), curtos(*noite))
        assertEquals("virou o dia do caixa: mais dois, e nada do que ficou para trás", listOf(15L, 39L, 135L, 159L), curtos(*noite, virada = 125 * min))
    }

    /** Aceitar ou recusar zera a conta. Quem o limite calou não some: pode ser um cliente esperando com o Pix pago. */
    @Test fun `answering an order frees the ones the limit silenced ten minutes later`() {
        val dois = arrayOf(Pedido(0, visto = min), Pedido(20 * min, visto = 21 * min))
        assertEquals("o terceiro calou", listOf(15L, 35L), curtos(*dois, Pedido(40 * min, visto = 41 * min)))
        assertEquals("não na hora, com o celular na mão", listOf(15L, 35L, 100L), curtos(*dois, Pedido(40 * min, visto = 41 * min), Pedido(80 * min, visto = 81 * min, respondido = 90 * min)))
        assertEquals("respondido antes", listOf(15L, 35L), curtos(*dois, Pedido(40 * min, visto = 41 * min, respondido = 95 * min), Pedido(80 * min, visto = 81 * min, respondido = 90 * min)))
    }

    @Test fun `the silenced ones come back oldest first and still two at a time`() {
        val noite = passar(List(6) { Pedido(it * 10 * min, visto = (it * 10 + 1) * min) } + Pedido(80 * min, visto = 81 * min, respondido = 90 * min), ate = 400 * min)
        assertEquals(listOf(15L, 25L, 100L, 110L), noite.curtos.minutos())
        val parados = listOf(PedidoParado("novo", 40 * min, vistoEm = 41 * min), PedidoParado("velho", 20 * min, vistoEm = 21 * min))
        assertEquals("velho", requireNotNull(ContaDosToques.curto(parados, NoiteAteAgora(curtos = listOf(15 * min, 25 * min), respostas = listOf(90 * min)), 100 * min)).second.id)
    }

    /** Quem aceita um pedido a cada poucos minutos não pode empurrar o esquecido para sempre. */
    @Test fun `answering again and again does not push the silenced one away`() {
        val respondidos = List(12) { Pedido((60 + it * 4) * min, visto = (60 + it * 4) * min, respondido = (62 + it * 4) * min) }.toTypedArray()
        assertEquals(72L, curtos(Pedido(0, visto = min), Pedido(20 * min, visto = 21 * min), Pedido(40 * min, visto = 41 * min), *respondidos)[2])
    }

    /** Mexeram na hora do celular depois de alguém ver o pedido: o curto pode sair antes, mas sai, e não fica preso por horas. */
    @Test fun `a changed clock neither loses nor holds the short ring`() {
        val hora = 60 * min; val agora = 10 * hora
        fun quando(chegou: Long, visto: Long) = ContaDosToques.curto(listOf(PedidoParado("a", chegou, visto)), NoiteAteAgora(), agora)?.first
        assertEquals("adiantaram 3 horas", agora - 3 * hora + 15 * min, quando(agora - 3 * hora, agora - 3 * hora + min))
        assertEquals("atrasaram 3 horas: as duas ficaram no futuro", agora, quando(agora + 3 * hora - 5 * min, agora + 3 * hora))
        assertEquals("só o visto ficou no futuro", agora + 5 * min, quando(agora - 10 * min, agora + 3 * hora))
        assertEquals("poucos segundos são acerto do relógio", agora + 10 * min + 5_000L, quando(agora - 20 * min, agora + 5_000L))
    }
}

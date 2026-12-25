package com.barberflow.app.messaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A noite inteira contada sem celular: quando o lembrete toca, com quantos pedidos forem e com o alarme do Android atrasando. */
class ContaDosToquesTest {
    private val min = 60_000L
    private class Pedido(val chegou: Long, val visto: Long? = null, val respondido: Long? = null)

    /**
     * Os lembretes de uma noite, em milissegundos. Como no app: a conta é refeita quando chega um pedido e quando o alarme toca, e um alarme já
     * marcado só é trocado por outro mais cedo. [atraso]: quanto o Android soma ao tempo pedido (ele chega a 0,75).
     */
    private fun noite(pedidos: List<Pedido>, atraso: Double = 0.0): List<Long> {
        val toques = mutableListOf<Long>(); var pedido: Long? = null; var toca = Long.MAX_VALUE
        for (t in 0L..pedidos.maxOf { it.chegou } + 120 * min step 15_000L) {
            val alarme = t >= toca
            if (!alarme && pedidos.none { it.chegou == t }) continue
            val parados = pedidos.filter { it.chegou <= t }.filter { it.respondido == null || t < it.respondido }.map { PedidoParado(it.chegou, it.visto != null && it.visto <= t) }
            if (alarme) {
                pedido = null; toca = Long.MAX_VALUE
                if ((ContaDosToques.lembrete(parados, toques.lastOrNull(), null, t) ?: Long.MAX_VALUE) <= t) toques += t
            }
            val proximo = ContaDosToques.lembrete(parados, toques.lastOrNull(), null, t) ?: continue
            if (proximo < (pedido ?: Long.MAX_VALUE)) { pedido = proximo; toca = t + ((proximo - t) * (1 + atraso)).toLong() }
        }
        return toques
    }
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
        fun proximo(ultimo: Long?, agora: Long) = ContaDosToques.lembrete(listOf(PedidoParado(0, visto = false)), ultimo, 4 * min, agora)
        assertEquals("o de 5 espera", 14 * min, proximo(null, 4 * min)); assertEquals("o de 15 espera o de 14", 24 * min, proximo(14 * min, 14 * min))
        assertEquals(34 * min, proximo(24 * min, 24 * min)); assertNull(proximo(34 * min, 34 * min))
    }

    @Test fun `what came due while the phone was off still rings within the hour`() {
        fun proximo(agora: Long) = ContaDosToques.lembrete(listOf(PedidoParado(0, visto = false)), null, null, agora)
        assertEquals("venceu e não saiu", 5 * min, proximo(50 * min)); assertNull(proximo(61 * min))
        assertNull(ContaDosToques.lembrete(emptyList(), null, null, 0))
    }

    /** O alarme que chega segundos antes ou depois da hora não faz tocar duas vezes pelo mesmo. */
    @Test fun `a ring seconds early counts as the one that was due`() {
        fun proximo(ultimo: Long) = ContaDosToques.lembrete(listOf(PedidoParado(0, visto = false)), ultimo, null, ultimo)
        assertEquals(15 * min, proximo(5 * min - 20_000L)); assertNull(proximo(30 * min - 20_000L))
    }
}

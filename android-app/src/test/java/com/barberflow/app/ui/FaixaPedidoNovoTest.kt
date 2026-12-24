package com.barberflow.app.ui

import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.shell.contarPedidosNovosApos
import com.barberflow.app.ui.shell.textoFaixaPedidoNovo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Regras puras da faixa "Chegou pedido novo": fronteira de milissegundo, status e singular/plural. */
class FaixaPedidoNovoTest {

    @Test
    fun `conta so pedidos NEW criados depois da ultima vista`() {
        val ultimaVista = 10_000L
        val antes = testOrderEntity("p-antes", orderNumber = 1, status = "NEW", createdAt = ultimaVista - 1L)
        val igual = testOrderEntity("p-igual", orderNumber = 2, status = "NEW", createdAt = ultimaVista)
        val depois = testOrderEntity("p-depois", orderNumber = 3, status = "NEW", createdAt = ultimaVista + 1L)

        assertEquals(0, contarPedidosNovosApos(listOf(antes), ultimaVista))
        assertEquals(0, contarPedidosNovosApos(listOf(igual), ultimaVista))
        assertEquals(1, contarPedidosNovosApos(listOf(depois), ultimaVista))
        assertEquals(1, contarPedidosNovosApos(listOf(antes, igual, depois), ultimaVista))
    }

    @Test
    fun `pedido aceito ou em outra etapa sai da conta mesmo depois da ultima vista`() {
        val ultimaVista = 10_000L
        val novo = testOrderEntity("p-novo", orderNumber = 1, status = "NEW", createdAt = ultimaVista + 1L)
        val aceito = testOrderEntity("p-aceito", orderNumber = 2, status = "ACCEPTED", createdAt = ultimaVista + 2L)
        val saiu = testOrderEntity("p-saiu", orderNumber = 3, status = "OUT_FOR_DELIVERY", createdAt = ultimaVista + 3L)
        val entregue = testOrderEntity("p-entregue", orderNumber = 4, status = "DELIVERED", createdAt = ultimaVista + 4L)
        val cancelado = testOrderEntity("p-cancelado", orderNumber = 5, status = "CANCELLED", createdAt = ultimaVista + 5L)

        assertEquals(1, contarPedidosNovosApos(listOf(novo, aceito, saiu, entregue, cancelado), ultimaVista))
        assertEquals(0, contarPedidosNovosApos(listOf(novo.copy(status = "ACCEPTED"), aceito), ultimaVista))
    }

    @Test
    fun `texto usa singular, plural e fica nulo sem pedido novo`() {
        assertNull(textoFaixaPedidoNovo(0))
        assertNull(textoFaixaPedidoNovo(-1))
        assertEquals("Chegou pedido novo", textoFaixaPedidoNovo(1))
        assertEquals("Chegaram 2 pedidos novos", textoFaixaPedidoNovo(2))
        assertEquals("Chegaram 3 pedidos novos", textoFaixaPedidoNovo(3))
    }
}

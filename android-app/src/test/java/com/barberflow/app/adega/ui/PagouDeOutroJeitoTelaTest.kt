package com.barberflow.app.adega.ui

import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "Pagou de outro jeito" pela aba Pedidos: o pedido de hoje e o do último dia, com o VENDIDO parado no lugar. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp")
class PagouDeOutroJeitoTelaTest : ShellHarness() {
    private val zone: ZoneId = ZoneId.systemDefault()
    private val agora = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(21, 40), zone).toInstant().toEpochMilli()
    private val ontem = agora - 86_400_000L

    @Before
    fun doisEntregues() = runBlocking<Unit> {
        pedidosNowEpochMs = { agora }
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = zone.id))
        cadastrarLoja()
        db.dao().saveClient(ClientEntity(id = "cli", name = "Marcos Silva", phone = "", nameConfirmed = true, createdAt = ontem))
        fun entregue(id: String, numero: Int, em: Long, nome: String, total: Long) = testOrderEntity(id, numero, clientId = "cli", status = "DELIVERED", createdAt = em)
            .copy(acceptedAt = em, deliveredAt = em + 60_000L, subtotalCents = total, totalCents = total, customerNameSnapshot = nome)
        db.orders().insertOrder(entregue("ontem", 1, ontem, "Ana Paula", 8_990L).copy(paymentMethod = "CASH", cashChangeForCents = 10_000L))
        db.orders().insertOrder(entregue("hoje", 2, agora - 600_000L, "Marcos Silva", 6_500L))
    }

    @After
    fun soltarRelogio() {
        pedidosNowEpochMs = System::currentTimeMillis
    }

    private fun pedidoCom(id: String, forma: PaymentMethod): Order? {
        var pedido: Order? = null
        repeat(40) {
            pedido = runBlocking { OrderStore(db).order(id) }?.order
            if (pedido?.paymentMethod == forma) return pedido
            Thread.sleep(25); settle()
        }
        return pedido
    }

    @Test
    fun `payment of a delivered order is corrected from its sheet and the day total stays`() {
        val activity = launch(null)
        activity.shows("VENDIDO", "R$ 65", "Ver todos"); activity.click("Ver todos"); activity.click("Marcos Silva")
        activity.shows("Pagou de outro jeito"); activity.click("Pagou de outro jeito")
        activity.shows("Como o cliente pagou?", "No pedido está: Pix."); activity.click("Cancelar"); activity.doesNotShow("Como o cliente pagou?")
        activity.click("Pagou de outro jeito"); activity.click("Dinheiro")
        assertEquals(PaymentMethod.CASH, pedidoCom("hoje", PaymentMethod.CASH)?.paymentMethod)
        activity.shows("Pronto: ficou em Dinheiro. O total do dia não muda.", "Voltar para a fila"); activity.click("Fechar")
        activity.click("VENDIDO"); activity.shows("VENDIDO", "R$ 65", "Dinheiro R$ 65")
        assertNull("nada vai para o cliente", shadowOf(activity).peekNextStartedActivity())
    }

    @Test
    fun `order of the last day is corrected too and loses the change`() {
        val activity = launch(null)
        activity.shows("Ver"); activity.click("Ver"); activity.shows("Dinheiro R$ 89,90"); activity.click("Ana Paula")
        activity.shows("Pagou de outro jeito"); activity.click("Pagou de outro jeito"); activity.click("Cartão")
        val ana = pedidoCom("ontem", PaymentMethod.CARD)
        assertEquals(PaymentMethod.CARD, ana?.paymentMethod); assertNull("sem troco", ana?.cashChangeForCents)
        activity.shows("Pronto: ficou em Cartão. O total do dia não muda.", "Cartão na maquininha")
    }
}

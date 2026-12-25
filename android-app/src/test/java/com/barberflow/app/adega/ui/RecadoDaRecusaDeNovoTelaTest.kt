package com.barberflow.app.adega.ui

import android.content.Intent
import android.net.Uri
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.ManualNotifyEcho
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** O WhatsApp abriu na recusa, mas quem envia é a casa: a folha do cancelado abre o mesmo recado de novo. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp")
class RecadoDaRecusaDeNovoTelaTest : ShellHarness() {
    private val zone: ZoneId = ZoneId.systemDefault()
    private val agora = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(12, 10), zone).toInstant().toEpochMilli()

    @After
    fun soltarRelogio() {
        pedidosNowEpochMs = System::currentTimeMillis
    }

    private suspend fun cancelado(numero: Int, nome: String, telefone: String, motivo: String) {
        db.dao().saveClient(ClientEntity(id = "c$numero", name = nome, phone = telefone, nameConfirmed = true, createdAt = agora - 900_000L))
        db.orders().insertOrder(
            testOrderEntity("p$numero", numero, clientId = "c$numero", status = "CANCELLED", createdAt = agora - 600_000L)
                .copy(conversationId = "wa:" + "$numero".repeat(32), customerNameSnapshot = nome, cancelledAt = agora - 60_000L * numero, cancelReason = motivo),
        )
    }

    @Test
    fun `cancelled order opens the same refusal message again and says nothing when the house chose not to warn`() {
        val porEnviar = "O WhatsApp abriu com o recado, mas quem envia é você. Se não enviou, toque em Avisar cliente."
        runBlocking {
            pedidosNowEpochMs = { agora }
            db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = zone.id)); cadastrarLoja()
            cancelado(12, "Carla Teste", "34999990000", REJECT_CANCEL_REASON); cancelado(13, "Marina Teste", "34988880000", "Cozinha cheia")
        }
        val activity = launch(null)
        activity.shows("Ver todos"); activity.click("Ver todos"); activity.shows("Carla Teste", "Marina Teste")
        activity.click("Carla Teste"); activity.shows("Pedido cancelado · Recusado pela casa", "Fechar"); activity.doesNotShow(porEnviar, "Avisar cliente"); activity.click("Fechar")
        activity.click("Marina Teste"); activity.shows("Pedido cancelado · Cozinha cheia", porEnviar, "Avisar cliente")
        activity.click("Avisar cliente")
        var abriu: Intent? = null
        repeat(40) { if (abriu == null) { abriu = shadowOf(activity).nextStartedActivity; if (abriu == null) { Thread.sleep(25); settle() } } }
        val recado = "*Seu pedido #13 foi cancelado.*\n\n${MotivoDaRecusa.CHEIA.frase}\n\nSe você já fez o Pix, responda aqui para a casa devolver o valor."
        assertEquals(recado, Uri.parse(requireNotNull(abriu).dataString).getQueryParameter("text"))
        assertEquals(listOf(recado), runBlocking { db.dao().outboxMessages().filter { it.state == ManualNotifyEcho.STATE }.map { it.body } })
    }
}

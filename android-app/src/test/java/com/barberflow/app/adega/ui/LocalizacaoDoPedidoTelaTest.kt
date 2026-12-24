package com.barberflow.app.adega.ui

import android.content.Intent
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** O ponto do mapa está na conversa da casa, e quem precisa dele está na moto: o cartão e a folha lembram a casa de encaminhar. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp")
class LocalizacaoDoPedidoTelaTest : ShellHarness() {
    private val zone: ZoneId = ZoneId.systemDefault()
    private val agora = ZonedDateTime.of(LocalDate.of(2026, 12, 17), LocalTime.of(12, 10), zone).toInstant().toEpochMilli()
    private val lembrete = "O cliente mandou a localização. Encaminhe também ao entregador: ela está na conversa dele."
    private val selo = "LOCALIZAÇÃO NA CONVERSA"

    @Before
    fun preparar() = runBlocking<Unit> {
        pedidosNowEpochMs = { agora }
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = zone.id))
        cadastrarLoja()
    }

    @After
    fun soltarRelogio() {
        pedidosNowEpochMs = System::currentTimeMillis
    }

    private fun gravar(status: String, localizacao: Boolean = true, retirada: Boolean = false) = runBlocking {
        db.orders().insertOrder(
            testOrderEntity("p1", 12, status = status, createdAt = agora - 600_000L).copy(
                acceptedAt = agora - 500_000L, dispatchedAt = if (status == "OUT_FOR_DELIVERY") agora - 100_000L else null, customerNameSnapshot = "Carla Teste", deliveryAddress = "120",
                hasLocationPin = localizacao, recebimento = if (retirada) "RETIRADA" else "ENTREGA",
            ),
        )
    }

    private fun ShellTestActivity.lembreteVemAntesDoBotao() {
        val textos = texts(this)
        assertTrue("$textos", textos.indexOf(lembrete) in 0 until textos.indexOf("Mandar ao entregador"))
    }

    private fun seloELembreteAntesEDepoisDoToque(status: String) {
        gravar(status)
        val activity = launch(null)
        activity.shows("Carla Teste", selo); activity.click("Carla Teste")
        activity.shows(lembrete); activity.lembreteVemAntesDoBotao()
        activity.click("Mandar ao entregador")
        var enviado: Intent? = null
        repeat(40) { if (enviado == null) { enviado = shadowOf(activity).nextStartedActivity; if (enviado == null) { Thread.sleep(25); settle() } } }
        assertTrue("o texto saiu para o entregador", enviado != null)
        repeat(4) { settle() }
        activity.shows(lembrete); activity.lembreteVemAntesDoBotao()
    }

    @Test fun `accepted order keeps the badge and the reminder before and after sending to the courier`() = seloELembreteAntesEDepoisDoToque("ACCEPTED")

    @Test fun `order on the road keeps the badge and the reminder before and after sending to the courier`() = seloELembreteAntesEDepoisDoToque("OUT_FOR_DELIVERY")

    @Test fun `delivery without a location shows neither the badge nor the reminder`() = nadaDeLocalizacao(localizacao = false, retirada = false)

    @Test fun `pickup shows neither the badge nor the reminder`() = nadaDeLocalizacao(localizacao = true, retirada = true)

    private fun nadaDeLocalizacao(localizacao: Boolean, retirada: Boolean) {
        gravar("ACCEPTED", localizacao, retirada)
        val activity = launch(null)
        activity.shows("Carla Teste"); activity.doesNotShow(selo)
        activity.click("Carla Teste"); activity.shows("Avisar cliente"); activity.doesNotShow(lembrete)
        assertFalse(texts(activity).any { "Encaminhe" in it })
    }
}

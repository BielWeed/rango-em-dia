package com.barberflow.app.adega.ui

import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.montar
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import java.time.Instant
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
import org.robolectric.annotation.Config

/** P74 item 7: "Escolher o dia da volta" também com pedidos pausados, com relógio fixo em 31/12 às 13h45. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class P74PedidosPausaVoltaTest : ShellHarness() {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")
    private val agora1345: Long = ZonedDateTime.of(
        LocalDate.of(2026, 12, 31),
        LocalTime.of(13, 45),
        zone,
    ).toInstant().toEpochMilli()
    private val pausaAte1400: Instant = ZonedDateTime.of(
        LocalDate.of(2026, 12, 31),
        LocalTime.of(14, 0),
        zone,
    ).toInstant()

    @Before
    fun seedMarmitaria() = runBlocking<Unit> {
        pedidosNowEpochMs = { agora1345 }
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = zone.id))
        val storeRepo = RoomStoreRepository(db)
        storeRepo.saveSettings(
            StoreSettings(
                storeName = "Marmitaria da Vila",
                isOpen = true,
                pixKey = "marmitaria@teste.exemplo",
            ),
        )
        storeRepo.saveNeighborhood(Neighborhood(id = "b-centro", name = "Centro", deliveryFeeCents = 500L, sortOrder = 1))
        var seq = 0
        val seeded = RoomCasaRepository(db).mudar { _, _ ->
            val cardapio = montar(setOf("marmita")) { "m${++seq}" }
            val principalId = cardapio.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }.id
            // Turno seg-sex 11h às 14h: em quinta 31/12, sábado e domingo são pulados e a primeira volta é segunda, 04/01.
            val turnos = (1..5).map { dia ->
                Turno("tm-$dia", principalId, diaIso = dia, aceitaDe = 660, entregaDe = 660, aceitaAte = 840)
            }
            val catId = cardapio.categorias.first { it.cardapioId == principalId && it.ativa }.id
            cardapio.copy(itens = cardapio.itens + Item("marmita-m", catId, "Marmita M", precoCents = 2_200L)) to turnos
        }
        assertEquals(ResultadoDaMudanca.Gravada, seeded)
    }

    @After
    fun resetClock() {
        pedidosNowEpochMs = System::currentTimeMillis
    }

    private fun <T> awaitDb(read: suspend () -> T, ready: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ready(value) && tries++ < 80) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    // Caso que quebrava hoje: pausada até 14h, toca em "Pedidos pausados" -> "Escolher o dia da volta" -> "segunda, 04/01"
    @Test
    fun item7PausadaMostraEscolherDiaDaVoltaEFechaMarcando0401LimpandoPausa() {
        runBlocking { RoomCasaRepository(db).pausar(pausaAte1400) }

        val activity = launch(null)
        activity.shows("Pedidos pausados", "Pausado, volta amanhã às 11h")

        activity.click("Pedidos pausados")
        activity.shows(
            "O robô não está recebendo pedidos.",
            "Voltar a receber",
            "Fechar só hoje, até as 6h",
            "Fechar até eu abrir",
            "Escolher o dia da volta",
            "Cancelar",
        )

        activity.click("Escolher o dia da volta")
        activity.shows("Quando a casa volta?", "segunda, 04/01", "Cancelar")
        activity.doesNotShow("quinta, 31/12", "sexta, 01/01", "sábado, 02/01", "domingo, 03/01")

        activity.click("segunda, 04/01")
        val fechada = awaitDb({ db.restaurante().casa()?.fechadaPelaCasa }) { it == "2027-01-03" }
        assertEquals("2027-01-03", fechada)
        assertNull(runBlocking { db.restaurante().casa()?.pausadaAte })
        activity.shows("Casa fechada. Volta segunda, 04/01.", "Casa fechada", "Fechada, volta segunda, 04/01", "Abrir a casa")
        activity.doesNotShow("Quando a casa volta?")
    }

    // Caso parecido 1 que NÃO pode mudar: "Voltar a receber" no diálogo da pausa continua despausando
    @Test
    fun item7PausadaVoltarAReceberContinuaDespausando() {
        runBlocking { RoomCasaRepository(db).pausar(pausaAte1400) }

        val activity = launch(null)
        activity.shows("Pedidos pausados")
        activity.click("Pedidos pausados")
        activity.shows("O robô não está recebendo pedidos.", "Voltar a receber")
        activity.click("Voltar a receber")

        val pausa = awaitDb({ db.restaurante().casa()?.pausadaAte }) { it == null }
        assertNull(pausa)
        assertNull(runBlocking { db.restaurante().casa()?.fechadaPelaCasa })
        activity.shows("Casa aberta")
    }

    // Casos parecidos 2 e 3 que NÃO podem mudar: "Fechar só hoje, até as 6h" e "Fechar até eu abrir" continuam iguais
    @Test
    fun item7PausadaFecharSoHojeEFecharAteAbrirContinuamIguais() {
        runBlocking { RoomCasaRepository(db).pausar(pausaAte1400) }

        val activity = launch(null)
        activity.shows("Pedidos pausados")
        activity.click("Pedidos pausados")
        activity.click("Fechar só hoje, até as 6h")
        assertEquals("2026-12-31", awaitDb({ db.restaurante().casa()?.fechadaPelaCasa }) { it == "2026-12-31" })
        assertNull(runBlocking { db.restaurante().casa()?.pausadaAte })

        runBlocking {
            RoomCasaRepository(db).abrir()
            RoomCasaRepository(db).pausar(pausaAte1400)
        }
        val pausadaDeNovo = relaunch(null)
        pausadaDeNovo.shows("Pedidos pausados")
        pausadaDeNovo.click("Pedidos pausados")
        pausadaDeNovo.click("Fechar até eu abrir")
        assertEquals(RestauranteEntity.SEMPRE, awaitDb({ db.restaurante().casa()?.fechadaPelaCasa }) { it == RestauranteEntity.SEMPRE })
        assertNull(runBlocking { db.restaurante().casa()?.pausadaAte })
    }

    // Caso parecido 4 que NÃO pode mudar: casa aberta (sem pausa) continua mostrando o diálogo "Fechar a casa?" com o mesmo botão
    @Test
    fun item7CasaAbertaSemPausaContinuaComDialogoDeFechar() {
        val activity = launch(null)
        activity.shows("Casa aberta")
        activity.click("Casa aberta")
        activity.shows("Fechar a casa?", "Só hoje, até as 6h", "Até eu abrir", "Escolher o dia da volta", "Cancelar")
        activity.doesNotShow("Voltar a receber")
    }
}

package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.EstadoDaCasa
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Pausa
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.montar
import com.barberflow.app.cardapio.recebendo
import com.barberflow.app.cardapio.semCardapio
import com.barberflow.app.data.AppDatabase
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A casa e o cardápio no banco de verdade. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CasaDoRestauranteTest {
    private lateinit var db: AppDatabase
    private lateinit var casa: RoomCasaRepository
    private lateinit var loja: RoomLojaRepository

    /** Sexta, 25/12/2026, meio-dia em Brasília. */
    private val meioDia = Instant.parse("2026-12-25T15:00:00Z")

    @Before fun setUp() { db = novoBanco(); casa = RoomCasaRepository(db); loja = RoomLojaRepository(db) }
    @After fun tearDown() = db.close()

    private fun novoBanco() = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).allowMainThreadQueries().build()

    private var n = 0
    private fun CardapioDaCasa.oDiaTodo() = cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 600, 660, 1_380) } }
    private suspend fun monta(vararg modelos: String) =
        casa.mudar { _, _ -> montar(modelos.toSet()) { "i${n++}" }.let { it to it.oDiaTodo() } }.also { assertEquals(ResultadoDaMudanca.Gravada, it) }

    private suspend fun pronto() = casa.cardapio() as Guardado.Pronto
    private suspend fun naLoja(quando: Instant = meioDia) = loja.loja("ana", quando.toEpochMilli())
    private suspend fun troca(id: String, f: (Item) -> Item) = casa.mudar { c, t -> c.copy(itens = c.itens.map { if (it.id == id) f(it) else it }) to t }

    @Test fun semCardapioNadaEstaAVenda() = runBlocking {
        assertEquals(Guardado.Nenhum, casa.cardapio()); assertFalse(naLoja().recebendo)
        monta("marmita", "bebidas")
        assertTrue(naLoja().recebendo); assertEquals(pronto(), casa.observarCardapio().first())
        assertEquals(EstadoDaCasa.FORA_DO_HORARIO, naLoja(Instant.parse("2026-12-25T10:00:00Z")).casa.momento.estado)
    }

    @Test fun duasTelasAoMesmoTempoNaoSeApagam() = runBlocking {
        monta("salgados")
        // O "cento" tem o preço no tamanho: preço no item seria recusado, e com razão.
        val ids = pronto().cardapio.itens.filter { it.ondeFicaOPreco == OndeFicaOPreco.ITEM }.map { it.id }
        ids.map { id -> async(Dispatchers.IO) { troca(id) { it.copy(precoCents = 700) } } }.awaitAll()
        assertEquals(4, ids.size)
        assertEquals(ids.map { 700L }, pronto().cardapio.itens.filter { it.id in ids }.map { it.precoCents })
    }

    @Test fun problemaNovoRecusaEProblemaAntigoNaoAtrapalha() = runBlocking {
        monta("salgados"); val (um, dois) = pronto().cardapio.itens.map { it.id }; val antes = pronto()
        val recusada = troca(um) { it.copy(nome = " ") } as ResultadoDaMudanca.Recusada
        assertEquals(1, recusada.problemas.size); assertEquals(antes, pronto())
        // Um defeito que já estava gravado, de uma versão antiga do aplicativo.
        val torto = antes.cardapio.copy(itens = antes.cardapio.itens.map { if (it.id == um) it.copy(nome = " ") else it })
        db.restaurante().salvar(RestauranteEntity(cardapioJson = CardapioCodec.encode(torto, antes.turnos)))
        assertEquals(ResultadoDaMudanca.Gravada, troca(dois) { it.copy(acabou = Acabou(null)) })
    }

    /** A conferência não olha preço de item desligado, e o texto gravado com ele não abriria nunca mais. */
    @Test fun oQueNaoAbririaDeVoltaNaoEGravado() = runBlocking {
        monta("salgados"); val antes = pronto(); val um = antes.cardapio.itens.first().id
        assertTrue(troca(um) { it.copy(ativo = false, precoCents = -1) } is ResultadoDaMudanca.Recusada)
        assertEquals(antes, pronto())
    }

    @Test fun turnoErradoRecusaETurnoDeCardapioApagadoSai() = runBlocking {
        monta("marmita", "pizza"); val g = pronto(); val fica = g.cardapio.cardapios.first().id
        val ruim = casa.mudar { c, t -> c to t.map { if (it.id == t[0].id) it.copy(aceitaAte = it.aceitaDe) else it } }
        assertEquals(listOf(g.turnos[0].id), (ruim as ResultadoDaMudanca.Recusada).turnos); assertEquals(g, pronto())
        casa.mudar { c, t -> c.cardapios.drop(1).fold(c) { a, x -> a.semCardapio(x.id) } to t }
        assertEquals(setOf(fica), pronto().turnos.map { it.cardapioId }.toSet())
    }

    @Test fun cardapioEstragadoNuncaETrocadoPorOutro() = runBlocking {
        db.restaurante().salvar(RestauranteEntity(cardapioJson = "{estragado"))
        assertEquals(Guardado.Estragado, casa.cardapio()); assertFalse(naLoja().recebendo)
        assertEquals(ResultadoDaMudanca.Estragado, casa.mudar { _, _ -> CardapioDaCasa() to emptyList() })
        casa.mudarCasa { it.copy(cardapioJson = null, retiradaAtiva = true) }; casa.fechar(soHoje = false, meioDia)
        assertEquals("{estragado", db.restaurante().casa()!!.cardapioJson)
    }

    @Test fun fecharSoHojeValeAteAsSeisDaManha() = runBlocking {
        monta("marmita"); casa.fechar(soHoje = true, Instant.parse("2026-12-26T05:00:00Z")) // 2h da manhã: ainda é sexta na casa
        assertEquals(Acabou(LocalDate.of(2026, 12, 25)), db.restaurante().casa()!!.casaAgora().fechada)
        assertFalse(naLoja(meioDia).recebendo); assertTrue(naLoja(Instant.parse("2026-12-26T15:00:00Z")).recebendo)
        casa.fechar(soHoje = false, meioDia); assertFalse(naLoja(Instant.parse("2027-01-10T15:00:00Z")).recebendo)
        casa.abrir(); assertTrue(naLoja().recebendo)
    }

    @Test fun pausaVenceSozinhaEAteEuVoltarNao() = runBlocking {
        monta("marmita"); val volta = meioDia.plusSeconds(1_800); casa.pausar(volta)
        assertFalse(naLoja().recebendo); assertEquals(volta, naLoja().voltaAs); assertTrue(naLoja(volta.plusSeconds(1)).recebendo)
        casa.pausar(null); assertEquals(Pausa.AteEuVoltar, db.restaurante().casa()!!.casaAgora().pausa)
        assertFalse(naLoja(meioDia.plusSeconds(86_400)).recebendo); assertNull(naLoja().voltaAs)
        casa.voltarDaPausa(); assertTrue(naLoja().recebendo)
    }

    /** O motivo de a tabela ser separada: salvar os ajustes da loja não pode mexer na casa. */
    @Test fun salvarAjustesDaLojaNaoApagaACasa() = runBlocking {
        monta("marmita"); casa.mudarCasa { it.copy(retiradaAtiva = true, enderecoDaCasa = "Rua do Mercado, 10") }
        val antes = db.restaurante().casa()
        RoomStoreRepository(db).saveSettings(StoreSettings(storeName = "Cantina", acceptPix = true, acceptCash = false, minOrderCents = 2_000, cityDeliveryFeeCents = 900))
        assertEquals(antes, db.restaurante().casa())
        val l = naLoja()
        assertEquals("Cantina", l.nome); assertEquals(2_000L, l.minimoCents); assertEquals(Prazo(20, 30), l.retirada); assertEquals("Rua do Mercado, 10", l.enderecoDaCasa)
        assertEquals("Pix sem chave não é oferecido", setOf(Pagamento.CARTAO), l.pagamentos)
        assertEquals(listOf(CITY_NEIGHBORHOOD_ID to 900L), l.bairros.map { it.id to it.taxaCents })
    }

    @Test fun copiaDeSegurancaLevaETraz() = runBlocking {
        monta("marmita", "pizza", "bebidas"); casa.mudarCasa { it.copy(entregaAtiva = false, retiradaAtiva = true, enderecoDaCasa = "Rua do Mercado, 10") }; casa.pausar(null)
        val copia = LocalDataTransfer(db).exportJson(); val antes = db.restaurante().casa()
        val outro = novoBanco()
        try {
            RoomCasaRepository(outro).mudar { _, _ -> montar(setOf("acai")) { "x${n++}" } to emptyList() }
            LocalDataTransfer(outro).restoreJson(copia)
            assertEquals(antes, outro.restaurante().casa())
        } finally { outro.close() }
    }
}

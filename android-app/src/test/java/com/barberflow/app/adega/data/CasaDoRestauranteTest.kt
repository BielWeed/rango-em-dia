package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.conversation.sample.RobotSimulator
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.Neighborhood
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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

    @Test fun meioEmojiNoNomeNaoEstragaOCardapio() = runBlocking {
        monta("salgados"); val (um, dois) = pronto().cardapio.itens.map { it.id }
        assertEquals(ResultadoDaMudanca.Gravada, troca(um) { it.copy(nome = "Coxinha \ud83c") })
        assertEquals("Coxinha ", pronto().cardapio.itens.first { it.id == um }.nome)
        assertEquals(ResultadoDaMudanca.Gravada, troca(dois) { it.copy(nome = "Kibe \ud83c\udf55") })
        assertEquals("o emoji inteiro fica", "Kibe \ud83c\udf55", pronto().cardapio.itens.first { it.id == dois }.nome)
    }

    /** O texto como o banco do Android o devolvia: a metade do emoji e a aspa viraram um caractere só. */
    @Test fun cardapioEstragadoPorMeioEmojiVoltaAAbrir() = runBlocking {
        monta("salgados"); val id = pronto().cardapio.itens.first().id
        troca(id) { it.copy(nome = "Coxinha") }
        val linha = requireNotNull(db.restaurante().casa())
        val estragado = requireNotNull(linha.cardapioJson).replaceFirst("Coxinha\"", "Coxinha" + String(Character.toChars(0x1F022)))
        assertNotEquals(linha.cardapioJson, estragado)
        db.restaurante().salvar(linha.copy(cardapioJson = estragado))
        assertEquals("Coxinha", pronto().cardapio.itens.first { it.id == id }.nome)
        assertEquals(ResultadoDaMudanca.Gravada, troca(id) { it.copy(nome = "Coxinha grande") })
        assertEquals("Coxinha grande", pronto().cardapio.itens.first { it.id == id }.nome)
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

    @Test fun fecharSoHojeDepoisDePausarReabreNoDiaSeguinte() = runBlocking {
        monta("marmita"); casa.pausar(null); casa.fechar(soHoje = true, meioDia)
        assertFalse(naLoja().recebendo); assertTrue("amanhã abre sozinha", naLoja(meioDia.plusSeconds(86_400)).recebendo)
    }

    /** O turno vai até as 23h; quem confirma às 23h05, na tolerância, ainda ouve o prazo com o atraso. */
    @Test fun atrasoValeParaQuemConfirmaNaTolerancia() = runBlocking {
        monta("marmita"); val quaseFim = Instant.parse("2026-12-26T01:50:00Z"); assertEquals(30, casa.atrasar(30, quaseFim))
        val com = naLoja(quaseFim).entrega
        assertEquals(com, naLoja(Instant.parse("2026-12-26T02:05:00Z")).entrega)
        assertNotEquals("depois da tolerância o prazo volta", com, naLoja(Instant.parse("2026-12-26T02:16:00Z")).entrega)
    }

    @Test fun pausaVenceSozinhaEAteEuVoltarNao() = runBlocking {
        monta("marmita"); val volta = meioDia.plusSeconds(1_800); casa.pausar(volta)
        assertFalse(naLoja().recebendo); assertEquals(volta, naLoja().voltaAs); assertTrue(naLoja(volta.plusSeconds(1)).recebendo)
        casa.pausar(null); assertEquals(Pausa.AteEuVoltar, db.restaurante().casa()!!.casaAgora().pausa)
        assertFalse(naLoja(meioDia.plusSeconds(86_400)).recebendo); assertNull(naLoja().voltaAs)
        casa.voltarDaPausa(); assertTrue(naLoja().recebendo)
    }

    @Test fun pausarSemEncurtarSoEstica() = runBlocking {
        monta("marmita"); fun pausa() = runBlocking { db.restaurante().casa()!!.pausadaAte }
        val uma = meioDia.plusSeconds(3_600); val tres = meioDia.plusSeconds(10_800)
        assertTrue("sem pausa", casa.pausarSemEncurtar(uma)); assertEquals(uma.toEpochMilli(), pausa())
        assertTrue("pausa menor", casa.pausarSemEncurtar(tres)); assertEquals(tres.toEpochMilli(), pausa())
        assertFalse("pausa maior", casa.pausarSemEncurtar(uma)); assertEquals(tres.toEpochMilli(), pausa())
        casa.pausar(null)
        assertFalse("até eu voltar", casa.pausarSemEncurtar(tres)); assertEquals(RestauranteEntity.ATE_EU_VOLTAR, pausa())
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

    @Test fun copiaDeSegurancaLevaETraz() = runBlocking<Unit> {
        monta("marmita", "pizza", "bebidas"); casa.mudarCasa { it.copy(entregaAtiva = false, retiradaAtiva = true, enderecoDaCasa = "Rua do Mercado, 10", mandarParaCozinha = false, atrasoMinutes = 30, atrasoAte = 1_800_000_000_000L) }; casa.pausar(null)
        val copia = LocalDataTransfer(db).exportJson(); val antes = db.restaurante().casa()
        val outro = novoBanco()
        try {
            RoomCasaRepository(outro).mudar { _, _ -> montar(setOf("acai")) { "x${n++}" } to emptyList() }
            LocalDataTransfer(outro).restoreJson(copia)
            assertEquals(antes, outro.restaurante().casa())
        } finally { outro.close() }
    }

    @Test fun fecharComVoltaReabreSozinhaESegueNaCopiaDeSeguranca() = runBlocking<Unit> {
        monta("marmita")
        casa.pausar(null)
        // Fecha em 24/12 às 22h com volta marcada para 26/12: guarda o último dia fechado (25/12) e limpa a pausa.
        casa.fecharComVolta(LocalDate.of(2026, 12, 26))
        val salva = db.restaurante().casa()!!
        assertEquals("2026-12-25", salva.fechadaPelaCasa)
        assertNull(salva.pausadaAte)

        // 24/12 22h BRT, 25/12 12h BRT e 26/12 02h BRT (ainda dia 25 da casa): fechada.
        assertFalse(naLoja(Instant.parse("2026-12-25T01:00:00Z")).recebendo)
        assertFalse(naLoja(Instant.parse("2026-12-25T15:00:00Z")).recebendo)
        assertFalse(naLoja(Instant.parse("2026-12-26T05:00:00Z")).recebendo)
        // 26/12 12h BRT: reabre sozinha no horário.
        assertTrue(naLoja(Instant.parse("2026-12-26T15:00:00Z")).recebendo)
        // "Testar o robô" durante o fechamento avisa que a casa está fechada na mão.
        assertEquals(listOf("a casa"), casa.paraTestar(agora = Instant.parse("2026-12-25T01:00:00Z"))!!.fechadoNaMao)

        // Cópia de segurança leva e traz o fechamento com volta marcada sem perda.
        val copia = LocalDataTransfer(db).exportJson()
        val outro = novoBanco()
        try {
            LocalDataTransfer(outro).restoreJson(copia)
            assertEquals("2026-12-25", outro.restaurante().casa()!!.fechadaPelaCasa)
            val lojaRestaurada = RoomLojaRepository(outro)
            assertFalse(lojaRestaurada.loja("bia", Instant.parse("2026-12-25T15:00:00Z").toEpochMilli()).recebendo)
            assertTrue(lojaRestaurada.loja("bia", Instant.parse("2026-12-26T15:00:00Z").toEpochMilli()).recebendo)
        } finally { outro.close() }
    }

    @Test fun copiaDeAntesDosCamposNovosAbreComOValorDeSempre() = runBlocking {
        monta("marmita"); casa.mudarCasa { it.copy(mandarParaCozinha = false, telefoneDaCozinha = "34 98888-0000", atrasoMinutes = 15, atrasoAte = 1_800_000_000_000L) }
        val copia = org.json.JSONObject(LocalDataTransfer(db).exportJson())
        val linha = copia.getJSONObject("tables").getJSONArray("restaurante").getJSONObject(0)
        novoBanco().let { inteiro -> try { LocalDataTransfer(inteiro).restoreJson(copia.toString()); assertEquals(db.restaurante().casa(), inteiro.restaurante().casa()) } finally { inteiro.close() } }
        for (campo in listOf("telefoneDaCozinha", "mandarParaCozinha", "atrasoMinutes", "atrasoAte")) { assertTrue(campo, linha.has(campo)); linha.remove(campo) }
        val outro = novoBanco()
        try {
            LocalDataTransfer(outro).restoreJson(copia.toString())
            assertEquals(db.restaurante().casa()!!.copy(mandarParaCozinha = true, telefoneDaCozinha = "", atrasoMinutes = 0, atrasoAte = null), outro.restaurante().casa())
        } finally { outro.close() }
    }

    @Test fun paraTestarFotografaCasaERascunhoVenceGravado() = runBlocking {
        val avulso = montar(setOf("prato")) { "r${n++}" }
        assertNull(casa.paraTestar(agora = meioDia))
        assertNull(casa.paraTestar(rascunho = avulso, agora = meioDia))

        monta("prato")
        val fileId = pronto().cardapio.itens.first { it.nome == "Filé de frango com fritas" }.id
        assertEquals(ResultadoDaMudanca.Gravada, troca(fileId) { it.copy(precoCents = 2_500L) })
        val lojaRepo = RoomStoreRepository(db)
        lojaRepo.saveSettings(
            StoreSettings(
                storeName = "Casa da Praça",
                acceptPix = true,
                pixKey = "pix@casadapraca.exemplo",
                acceptCardOnDelivery = true,
                acceptCash = false,
            ),
        )
        lojaRepo.saveNeighborhood(Neighborhood(id = "b-centro", name = "Centro", deliveryFeeCents = 700L, active = true))
        lojaRepo.saveNeighborhood(Neighborhood(id = "b-pausado", name = "Pausado", deliveryFeeCents = 900L, active = false))

        val foto = casa.paraTestar(agora = meioDia)
        assertNotNull(foto)
        assertEquals("Casa da Praça", foto!!.nome)
        assertNull(foto.fingeQueE)
        val noTurno = foto.loja(meioDia)
        assertTrue(noTurno.recebendo)
        assertEquals("Casa da Praça", noTurno.nome)
        assertEquals(listOf("b-centro" to 700L), noTurno.bairros.map { it.id to it.taxaCents })
        assertEquals(2_500L, noTurno.casa.cardapio.itens.first { it.id == fileId }.precoCents)

        val rascunho = pronto().cardapio.let { c ->
            c.copy(itens = c.itens.map { if (it.id == fileId) it.copy(precoCents = 3_100L) else it })
        }
        val fotoRascunho = casa.paraTestar(rascunho = rascunho, agora = meioDia)!!
        assertEquals(3_100L, fotoRascunho.loja(meioDia).casa.cardapio.itens.first { it.id == fileId }.precoCents)
        assertEquals(2_500L, pronto().cardapio.itens.first { it.id == fileId }.precoCents)

        db.restaurante().salvar(RestauranteEntity(cardapioJson = "{estragado"))
        assertNull(casa.paraTestar(agora = meioDia))
        assertNull(casa.paraTestar(rascunho = rascunho, agora = meioDia))
    }

    @Test fun paraTestarIgnoraFechadaEPausaFingeProximaAberturaEFechaSemTurno() = runBlocking {
        // Turno só sexta das 11:00 às 14:00 (Brasília): meioDia = 12:00, cedo = 08:00.
        val gravado = casa.mudar { _, _ ->
            val cardapio = montar(setOf("prato")) { "p${n++}" }
            val principalId = cardapio.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }.id
            cardapio to listOf(Turno("t-sex", principalId, diaIso = 5, aceitaDe = 660, entregaDe = 690, aceitaAte = 840))
        }
        assertEquals(ResultadoDaMudanca.Gravada, gravado)

        casa.fechar(soHoje = true, meioDia)
        casa.pausar(null)
        assertFalse(naLoja(meioDia).recebendo)
        val fotoFechadaHoje = casa.paraTestar(agora = meioDia)!!
        assertNull(fotoFechadaHoje.fingeQueE)
        assertTrue(fotoFechadaHoje.loja(meioDia).recebendo)
        assertEquals(listOf("a casa"), fotoFechadaHoje.fechadoNaMao); assertTrue(fotoFechadaHoje.pausada)
        // Depois do turno, o teste finge a sexta seguinte: o "só hoje" já não vale lá.
        assertTrue(casa.paraTestar(agora = meioDia.plusSeconds(3 * 3_600L))!!.fechadoNaMao.isEmpty())

        casa.fechar(soHoje = false, meioDia)
        assertTrue(casa.paraTestar(agora = meioDia)!!.loja(meioDia).recebendo)

        casa.abrir()
        casa.pausar(meioDia.plusSeconds(1_800))
        assertTrue(casa.paraTestar(agora = meioDia)!!.loja(meioDia).recebendo)
        assertTrue(casa.paraTestar(agora = meioDia)!!.pausada); assertFalse(casa.paraTestar(agora = meioDia.plusSeconds(1_801))!!.pausada)

        val cedo = Instant.parse("2026-12-25T11:00:00Z")
        val abertura = Instant.parse("2026-12-25T14:00:00Z")
        val fotoFora = casa.paraTestar(agora = cedo)!!
        assertEquals(abertura, fotoFora.fingeQueE)
        assertEquals(abertura, fotoFora.loja(cedo).agora)
        assertTrue(fotoFora.loja(cedo).recebendo)
        assertEquals(abertura.plusSeconds(300), fotoFora.loja(cedo.plusSeconds(300)).agora)
        assertTrue(fotoFora.loja(cedo.plusSeconds(300)).recebendo)

        assertEquals(ResultadoDaMudanca.Gravada, casa.mudar { c, _ -> c to emptyList() })
        val semTurno = casa.paraTestar(agora = meioDia)!!
        assertNull(semTurno.fingeQueE)
        assertTrue(semTurno.semHorario.isNotEmpty()); assertTrue(fotoFora.semHorario.isEmpty())
        // Às 3h da manhã também: quem está cadastrando de madrugada quer ver o robô vender, não "estamos fechados".
        for (hora in listOf(meioDia, meioDia.plusSeconds(15 * 3_600L))) assertTrue(casa.paraTestar(agora = hora)!!.loja(hora).recebendo)
        val robo = RobotSimulator(clock = { meioDia.toEpochMilli() }, casa = semTurno)
        robo.send("oi")
        robo.send("Bia")
        assertFalse(robo.bubbles.value.last { !it.fromClient }.text.contains("🕐 Estamos fechados agora"))
        assertTrue("o teste não grava horário", pronto().turnos.isEmpty())
    }

    @Test fun testeComACasaFechadaAvisaUmaVezSo() = runBlocking {
        casa.mudar { _, _ ->
            val c = montar(setOf("prato")) { "f${n++}" }; val id = c.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }.id
            c to listOf(Turno("t-sex", id, diaIso = 5, aceitaDe = 660, entregaDe = 690, aceitaAte = 840))
        }.also { assertEquals(ResultadoDaMudanca.Gravada, it) }
        var agora = Instant.parse("2026-12-25T16:59:00Z") // sexta, 13:59
        val robo = RobotSimulator(clock = { agora.toEpochMilli() }, casa = casa.paraTestar(agora = agora)!!)
        robo.send("oi"); robo.send("Bia"); agora = agora.plusSeconds(1_800)
        fun doRobo() = robo.bubbles.value.count { !it.fromClient }
        val antes = doRobo(); robo.send("oi"); assertEquals("avisa que fechou", antes + 1, doRobo())
        robo.send("oi"); assertEquals("não repete", antes + 1, doRobo())
    }

    @Test fun testarComUmCardapioSemHorarioOuFechadoNaMao() = runBlocking {
        // Marmita das 10h às 14h e fechada na mão; pizza ainda sem horário. Sexta, 20h.
        casa.mudar { _, _ ->
            val c = montar(setOf("marmita", "pizza")) { "s${n++}" }
            val marmita = c.cardapios.first { it.nome == "Marmitas" }.id
            c.copy(cardapios = c.cardapios.map { if (it.id == marmita) it.copy(fechado = Acabou(null)) else it }) to (1..7).map { Turno("t$it", marmita, it, 600, 660, 840) }
        }.also { assertEquals(ResultadoDaMudanca.Gravada, it) }
        val noite = Instant.parse("2026-12-25T23:00:00Z")
        val foto = casa.paraTestar(agora = noite)!!
        assertEquals(listOf("Pizzas"), foto.semHorario)
        assertEquals(listOf("Marmitas"), foto.fechadoNaMao)
        assertEquals("finge a abertura da marmita, com a pizza junto", Instant.parse("2026-12-26T13:00:00Z"), foto.fingeQueE)
        assertEquals(2, foto.loja(noite).casa.momento.valendo.size)
        assertTrue("fechar na mão continua gravado", pronto().cardapio.cardapios.any { it.fechado != null })
    }

    @Test fun testarUmItemFingeAHoraDoCardapioDele() = runBlocking {
        // Sexta: marmita das 10h às 14h, pizza das 18h às 23h.
        casa.mudar { _, _ ->
            val c = montar(setOf("marmita", "pizza")) { "h${n++}" }
            fun id(nome: String) = c.cardapios.first { it.nome == nome }.id
            c to listOf(Turno("t-m", id("Marmitas"), 5, 600, 660, 840), Turno("t-p", id("Pizzas"), 5, 1_080, 1_110, 1_380))
        }.also { assertEquals(ResultadoDaMudanca.Gravada, it) }
        val c = pronto().cardapio
        val marmita = c.itens.first { i -> c.cardapios.first { it.nome == "Marmitas" }.id == c.categorias.first { it.id == i.categoriaId }.cardapioId }
        val vinteHoras = Instant.parse("2026-12-25T23:00:00Z")
        assertNull("a casa está aberta, com pizza", casa.paraTestar(agora = vinteHoras)!!.fingeQueE)
        assertEquals("a próxima marmita é sexta que vem", Instant.parse("2027-01-01T13:00:00Z"), casa.paraTestar(itemId = marmita.id, agora = vinteHoras)!!.fingeQueE)
        assertNull("ao meio-dia a marmita já vale", casa.paraTestar(itemId = marmita.id, agora = meioDia)!!.fingeQueE)
    }

    @Test fun simuladorComACasaFechaPedidoComPrecoDoRascunhoSemTocarOBanco() = runBlocking {
        val gravado = casa.mudar { _, _ ->
            val cardapio = montar(setOf("prato")) { "s${n++}" }
            val principalId = cardapio.cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }.id
            val comPreco = cardapio.copy(
                itens = cardapio.itens.map {
                    if (it.nome == "Filé de frango com fritas") it.copy(precoCents = 2_500L) else it
                },
            )
            comPreco to listOf(Turno("t-sex", principalId, diaIso = 5, aceitaDe = 660, entregaDe = 690, aceitaAte = 840))
        }
        assertEquals(ResultadoDaMudanca.Gravada, gravado)
        val lojaRepo = RoomStoreRepository(db)
        lojaRepo.saveSettings(
            StoreSettings(
                storeName = "Casa da Praça",
                acceptPix = true,
                pixKey = "pix@casadapraca.exemplo",
                acceptCardOnDelivery = true,
                acceptCash = false,
            ),
        )
        lojaRepo.saveNeighborhood(Neighborhood(id = "b-centro", name = "Centro", deliveryFeeCents = 700L, active = true))

        val rascunho = pronto().cardapio.let { c ->
            c.copy(itens = c.itens.map { if (it.nome == "Filé de frango com fritas") it.copy(precoCents = 3_100L) else it })
        }
        // Fotografa fora do horário (08:00 BRT) para exercitar também o relógio fingido (11:00 BRT).
        val cedo = Instant.parse("2026-12-25T11:00:00Z")
        val foto = casa.paraTestar(rascunho = rascunho, agora = cedo)!!
        var relogio = cedo.toEpochMilli()
        val robo = RobotSimulator(clock = { relogio }, casa = foto)
        suspend fun dizer(texto: String): String {
            robo.send(texto)
            relogio += 10_000
            return robo.bubbles.value.last { !it.fromClient }.text
        }

        val boasVindas = dizer("oi")
        assertTrue(boasVindas, boasVindas.contains("Casa da Praça"))
        val bolhasAntes = robo.bubbles.value.size
        robo.trocarModelo("pizza")
        assertEquals("trocarModelo não faz nada no modo casa", bolhasAntes, robo.bubbles.value.size)

        dizer("Bia")
        dizer("1") // Filé de frango com fritas (R$ 31,00 do rascunho)
        dizer("1") // Fechar pedido
        dizer("1") // Centro (R$ 7,00)
        dizer("Rua do Mercado, 10")
        dizer("1") // Está certo
        val resumo = dizer("1") // Pix
        assertTrue(resumo, resumo.contains("*Total: R$ 38,00*\n_com a entrega de "))

        val confirmado = dizer("1") // Confirmar
        assertTrue(confirmado, confirmado.startsWith("✅ *Recebemos seu pedido #1.*"))
        assertTrue(confirmado, confirmado.contains("Casa da Praça, R$ 38,00"))
        assertTrue(confirmado, confirmado.contains("pix@casadapraca.exemplo"))

        // Sessão usa o mesmo relógio do teste: 2 horas parado dentro do turno fingido zera o carrinho.
        dizer("oi")
        dizer("1")
        dizer("1")
        relogio += 121 * 60_000L
        val depoisDoPrazo = dizer("1")
        assertTrue(depoisDoPrazo, depoisDoPrazo.startsWith("👋 Olá, *Bia*!"))

        assertTrue(db.orders().ordersBetween(0L, Long.MAX_VALUE).isEmpty())
        assertTrue(db.dao().clients().first().isEmpty())
        assertTrue(db.dao().conversations().first().isEmpty())
        assertTrue(db.dao().outboxMessages().isEmpty())
        assertEquals(2_500L, pronto().cardapio.itens.first { it.nome == "Filé de frango com fritas" }.precoCents)
    }
}

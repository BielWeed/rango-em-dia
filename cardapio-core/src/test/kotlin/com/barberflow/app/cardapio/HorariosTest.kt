package com.barberflow.app.cardapio

import com.barberflow.app.cardapio.Confirmacao.NAO
import com.barberflow.app.cardapio.Confirmacao.PODE
import com.barberflow.app.cardapio.Confirmacao.SO_O_QUE_JA_ESTA
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Marmita das 9h às 14h, com entrega a partir das 11h. Pizza das 18h à 0h30, com entrega a partir das 18h30. Todo dia. */
class HorariosTest {
    private val marmita = Cardapio("marmita", "Marmitas", ordem = 0)
    private val pizza = Cardapio("pizza", "Pizzas", ordem = 1)
    private val bebidas = Cardapio("bebidas", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 2)
    private val todos = listOf(marmita, pizza, bebidas)
    private val turnos = (1..7).flatMap { listOf(Turno("m$it", "marmita", it, 540, 660, 840), Turno("p$it", "pizza", it, 1080, 1110, 1470)) }

    private fun em(texto: String, casa: CasaAgora = CasaAgora(), cardapios: List<Cardapio> = todos, turnos: List<Turno> = this.turnos) =
        momento(cardapios, turnos, casa, hora(texto), SP)
    private fun confirma(id: String, texto: String, casa: CasaAgora = CasaAgora(), cardapios: List<Cardapio> = todos, turnos: List<Turno> = this.turnos) =
        podeConfirmar(id, cardapios, turnos, casa, hora(texto), SP).pode
    private fun List<Janela>.ids() = map { it.cardapioId }

    @Test fun meioDiaMostraMarmitaEDizQuandoAPizzaAbre() {
        val m = em("2026-12-25T12:00:00")
        assertEquals(EstadoDaCasa.ABERTA, m.estado)
        assertEquals(listOf("marmita"), m.valendo.ids()); assertEquals(listOf("bebidas"), m.acompanhantes)
        assertEquals(listOf("pizza"), m.aindaHoje.ids()); assertEquals(hora("2026-12-25T18:00:00"), m.aindaHoje[0].aceitaDe)
        assertNull(m.voltaAs)
    }

    @Test fun pizzaDeSextaDepoisDaMeiaNoiteAindaEhSexta() {
        val soSexta = listOf(Turno("p", "pizza", 5, 1080, 1110, 1470))
        val m = em("2026-12-26T00:10:00", turnos = soSexta)
        assertEquals(SEXTA, m.dia); assertEquals(listOf("pizza"), m.valendo.ids())
        assertEquals(EstadoDaCasa.FORA_DO_HORARIO, em("2026-12-26T00:30:00", turnos = soSexta).estado)
        assertEquals("sábado à noite não é sexta", EstadoDaCasa.FORA_DO_HORARIO, em("2026-12-26T19:00:00", turnos = soSexta).estado)
        assertEquals(hora("2027-01-01T18:00:00"), em("2026-12-26T19:00:00", turnos = soSexta).proxima?.aceitaDe)
    }

    @Test fun tudoFechadoDizOQueAbrePrimeiro() {
        val m = em("2026-12-25T15:00:00")
        assertEquals(EstadoDaCasa.FORA_DO_HORARIO, m.estado)
        assertEquals(emptyList<String>(), m.valendo.ids() + m.acompanhantes)
        assertEquals("pizza", m.proxima?.cardapioId); assertEquals(hora("2026-12-25T18:00:00"), m.voltaAs)
        assertEquals("depois da virada, a próxima é a marmita", hora("2026-12-26T09:00:00"), em("2026-12-26T07:00:00").voltaAs)
        assertNull(em("2026-12-25T12:00:00", turnos = emptyList()).proxima)
    }

    @Test fun doisPrincipaisJuntos() {
        val juntos = turnos + Turno("m5b", "marmita", 5, 1050, 1140, 1260)
        val m = em("2026-12-25T18:30:00", turnos = juntos)
        assertEquals(listOf("marmita", "pizza"), m.valendo.ids())
        assertEquals("quem já está valendo não aparece em ainda hoje", emptyList<String>(), m.aindaHoje.ids())
        assertEquals("a entrega começa no mais tarde", hora("2026-12-25T19:00:00"), previsao(setOf("marmita", "pizza"), m, 20, hora("2026-12-25T18:05:00")))
    }

    @Test fun toleranciaDeQuinzeMinutos() {
        assertEquals(PODE, confirma("marmita", "2026-12-25T13:59:59"))
        assertEquals(SO_O_QUE_JA_ESTA, confirma("marmita", "2026-12-25T14:00:00"))
        assertEquals(SO_O_QUE_JA_ESTA, confirma("marmita", "2026-12-25T14:14:59"))
        assertEquals(NAO, confirma("marmita", "2026-12-25T14:15:00"))
        assertEquals(NAO, confirma("marmita", "2026-12-25T08:59:59")); assertEquals(NAO, confirma("nao-existe", "2026-12-25T12:00:00"))
    }

    @Test fun toleranciaAtravessaAViradaDasSeis() {
        val madrugada = listOf(Turno("p5", "pizza", 5, 1080, 1110, 1800))
        assertEquals(PODE, confirma("pizza", "2026-12-26T05:59:00", turnos = madrugada))
        assertEquals(SO_O_QUE_JA_ESTA, confirma("pizza", "2026-12-26T06:05:00", turnos = madrugada))
        assertEquals(NAO, confirma("pizza", "2026-12-26T06:15:00", turnos = madrugada))
        val fechouOntem = CasaAgora(fechada = Acabou(SEXTA))
        assertEquals("ficou fechada a noite toda", NAO, confirma("pizza", "2026-12-26T06:05:00", fechouOntem, turnos = madrugada))
        assertEquals(emptyList<Janela>(), em("2026-12-26T06:05:00", fechouOntem, turnos = madrugada).emTolerancia)
    }

    @Test fun naToleranciaOCarrinhoSeConferePeloDiaDoTurno() {
        val madrugada = listOf(Turno("p5", "pizza", 5, 1080, 1110, 1800))
        fun conferencia(texto: String, turnos: List<Turno>) = podeConfirmar("pizza", todos, turnos, CasaAgora(), hora(texto), SP)
        val naVirada = conferencia("2026-12-26T06:05:00", madrugada)
        assertEquals(Conferencia(SO_O_QUE_JA_ESTA, SEXTA), naVirada)
        // Às 5h50 a casa marcou "acabou, só hoje": às 6h05 o robô não pode vender de novo.
        val acabou = pizza().acabou("calabresa", "frangoc", "portuguesa", "dacasa")
        assertEquals(Situacao.Sumiu(MotivoSumiu.SEM_OPCAO, "sabores"), situacao(acabou, "pizza", naVirada.dia))
        val sabadoCedo = madrugada + Turno("p6", "pizza", 6, 360, 360, 720)
        assertEquals("turno aberto vence a tolerância", Conferencia(PODE, SEXTA.plusDays(1)), conferencia("2026-12-26T06:05:00", sabadoCedo))
        assertEquals(Conferencia(NAO, SEXTA.plusDays(1)), conferencia("2026-12-26T07:00:00", madrugada))
    }

    @Test fun fechadaEPausadaNaoPrometeHora() {
        val hoje = Acabou(SEXTA)
        assertNull(em("2026-12-25T12:00:00", CasaAgora(hoje, Pausa.AteEuVoltar)).voltaAs)
        val ateSabadoAsDez = CasaAgora(hoje, Pausa.Ate(hora("2026-12-26T10:00:00")))
        assertEquals(hora("2026-12-26T10:00:00"), em("2026-12-25T12:00:00", ateSabadoAsDez).voltaAs)
        val pausaVencida = CasaAgora(hoje, Pausa.Ate(hora("2026-12-25T11:00:00")))
        assertEquals(hora("2026-12-26T09:00:00"), em("2026-12-25T12:00:00", pausaVencida).voltaAs)
    }

    @Test fun bebidaSegueOPrincipal() {
        assertEquals(PODE, confirma("bebidas", "2026-12-25T12:00:00"))
        assertEquals(SO_O_QUE_JA_ESTA, confirma("bebidas", "2026-12-25T14:10:00"))
        assertEquals(NAO, confirma("bebidas", "2026-12-25T15:00:00"))
        val semBebida = listOf(marmita, pizza, bebidas.copy(fechado = Acabou(SEXTA)))
        assertEquals(NAO, confirma("bebidas", "2026-12-25T12:00:00", cardapios = semBebida))
        assertEquals(emptyList<String>(), em("2026-12-25T12:00:00", cardapios = semBebida).acompanhantes)
    }

    @Test fun fecharAgoraMandaENaoTemTolerancia() {
        val hoje = CasaAgora(fechada = Acabou(SEXTA))
        val m = em("2026-12-25T12:00:00", hoje)
        assertEquals(EstadoDaCasa.FECHADA_PELA_CASA, m.estado); assertEquals(emptyList<Janela>(), m.valendo + m.aindaHoje)
        assertEquals(hora("2026-12-26T09:00:00"), m.voltaAs); assertEquals(NAO, confirma("marmita", "2026-12-25T12:00:00", hoje))
        assertEquals(EstadoDaCasa.ABERTA, em("2026-12-26T12:00:00", hoje).estado)
        val ateAbrir = em("2026-12-25T12:00:00", CasaAgora(fechada = Acabou(null)))
        assertNull(ateAbrir.proxima); assertNull(ateAbrir.voltaAs)
    }

    @Test fun fecharSoUmCardapio() {
        val semMarmitaHoje = listOf(marmita.copy(fechado = Acabou(SEXTA)), pizza, bebidas)
        val m = em("2026-12-25T12:00:00", cardapios = semMarmitaHoje)
        assertEquals(EstadoDaCasa.FORA_DO_HORARIO, m.estado); assertEquals("pizza", m.proxima?.cardapioId)
        assertEquals(NAO, confirma("marmita", "2026-12-25T14:05:00", cardapios = semMarmitaHoje))
    }

    @Test fun pausa() {
        fun ate(texto: String) = CasaAgora(pausa = Pausa.Ate(hora(texto)))
        val curta = em("2026-12-25T12:00:00", ate("2026-12-25T12:30:00"))
        assertEquals(EstadoDaCasa.PAUSADA, curta.estado); assertEquals(hora("2026-12-25T12:30:00"), curta.voltaAs)
        assertEquals(NAO, confirma("marmita", "2026-12-25T12:00:00", ate("2026-12-25T12:30:00")))
        assertEquals("pausa vencida não pausa", EstadoDaCasa.ABERTA, em("2026-12-25T12:30:00", ate("2026-12-25T12:30:00")).estado)
        assertEquals("a pausa passa do fim do turno", hora("2026-12-25T18:00:00"), em("2026-12-25T13:45:00", ate("2026-12-25T14:30:00")).voltaAs)
        assertEquals("acaba bem na abertura", hora("2026-12-25T18:00:00"), em("2026-12-25T13:45:00", ate("2026-12-25T18:00:00")).voltaAs)
        val semMarmita = listOf(marmita.copy(fechado = Acabou(SEXTA)), pizza)
        assertEquals("cardápio fechado não conta como volta", hora("2026-12-25T18:00:00"), em("2026-12-25T11:00:00", ate("2026-12-25T12:00:00"), semMarmita).voltaAs)
        val sem = em("2026-12-25T12:00:00", CasaAgora(pausa = Pausa.AteEuVoltar))
        assertEquals(EstadoDaCasa.PAUSADA, sem.estado); assertNull(sem.voltaAs)
    }

    @Test fun quemVendeMarmitaComecaPeloAlmoco() {
        for (n in listOf("Marmitas", "Almoço da Lu", "Pratos", "Quentinhas")) assertTrue(n, vendeNoAlmoco(n))
        for (n in listOf("Pizzas", "Lanches", "Açaí", "Japonesa")) assertFalse(n, vendeNoAlmoco(n))
    }

    @Test fun previsaoDeEntrega() {
        val marmitaEPizza = listOf(Turno("a", "marmita", 5, 600, 660, 840), Turno("b", "pizza", 5, 840, 1_080, 1_380))
        assertEquals("só bebida às 14h05: vale a pizza aberta, não a marmita que acabou", hora("2026-12-25T18:00:00"),
            previsao(setOf("bebidas"), em("2026-12-25T14:05:00", turnos = marmitaEPizza), 40, hora("2026-12-25T14:05:00")))
        fun prev(texto: String, vararg ids: String): Instant = previsao(ids.toSet(), em(texto), 40, hora(texto))
        assertEquals(hora("2026-12-25T11:00:00"), prev("2026-12-25T09:00:00", "marmita", "bebidas"))
        assertEquals(hora("2026-12-25T12:40:00"), prev("2026-12-25T12:00:00", "marmita"))
        assertEquals("só bebida também espera a entrega começar", hora("2026-12-25T11:00:00"), prev("2026-12-25T09:00:00", "bebidas"))
        assertEquals(hora("2026-12-25T14:50:00"), prev("2026-12-25T14:10:00", "marmita"))
        val cedo = listOf(Turno("m5", "marmita", 5, 540, 720, 660)); val as11h05 = "2026-12-25T11:05:00"
        for (id in listOf("marmita", "bebidas")) assertEquals("na tolerância a entrega ainda não começou", hora("2026-12-25T12:00:00"),
            previsao(setOf(id), em(as11h05, turnos = cedo), 40, hora(as11h05)))
    }

    @Test fun turnosQueNaoSePodeSalvar() {
        fun t(id: String, de: Int, ate: Int, entrega: Int = de, dia: Int = 5, cardapio: String = "pizza") = Turno(id, cardapio, dia, de, entrega, ate)
        assertEquals(emptyList<String>(), conferirTurnos(turnos))
        assertEquals(emptyList<String>(), conferirTurnos(listOf(t("a", 360, 600), t("b", 600, 1800), t("c", 360, 1800, dia = 6), t("d", 360, 1800, cardapio = "marmita"))))
        assertEquals(listOf("cedo", "tarde", "avesso", "entrega", "dia"), conferirTurnos(listOf(
            t("cedo", 300, 600, cardapio = "1"), t("tarde", 1080, 1830, cardapio = "2"), t("avesso", 900, 900, cardapio = "3"),
            t("entrega", 600, 900, entrega = 540, cardapio = "4"), t("dia", 600, 900, dia = 8, cardapio = "5"))))
        assertEquals(listOf("b"), conferirTurnos(listOf(t("a", 600, 900), t("b", 840, 1000))))
        assertEquals(listOf("c"), conferirTurnos(listOf(t("a", 400, 500), t("b", 600, 700), t("c", 800, 900))))
    }
}

package com.barberflow.app.cardapio

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class EstadoNaTelaTest {
    private val marmitas = Cardapio("marmitas", "Marmitas", ordem = 0)
    private val pizzas = Cardapio("pizzas", "Pizzas", ordem = 1)
    private val lanches = Cardapio("lanches", "Lanches", ordem = 2)
    private val churrasco = Cardapio("churrasco", "Churrasco", ordem = 3)
    private val bebidas = Cardapio("bebidas", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 4)

    private val entregaPadrao = Prazo(40, 60)
    private val retiradaPadrao = Prazo(20, 30)

    private fun estadoEm(
        textoHora: String,
        cardapios: List<Cardapio>,
        turnos: List<Turno>,
        casa: CasaAgora = CasaAgora(),
        entrega: Prazo? = entregaPadrao,
        retirada: Prazo? = retiradaPadrao,
    ): EstadoNaTela {
        val agora: Instant = hora(textoHora)
        val m = momento(cardapios, turnos, casa, agora, SP)
        return estadoNaTela(m, cardapios, casa, entrega, retirada, agora, SP)
    }

    @Test
    fun abertaSemNadaAVendaDizIssoADona() {
        val agora = hora("2026-12-25T12:00:00"); val c = marmita(); val turnos = oDiaTodo(c)
        fun titulo(c: CardapioDaCasa) = momento(c.cardapios, turnos, CasaAgora(), agora, SP).let { estadoNaTela(it, c.cardapios, CasaAgora(), entregaPadrao, null, agora, SP, vendeAlgoAgora(c, it)).titulo }
        assertEquals("Marmitas valendo até 6h", titulo(c)); assertEquals("Nenhum produto à venda agora. Veja a aba Cardápio.", titulo(c.acabou("frango", "bife")))
    }

    @Test
    fun abertaUmDoisETresCardapiosComHoraQueAcabaPrimeiroEPrazos() {
        val um = listOf(Turno("m5", "marmitas", 5, 600, 660, 840))
        assertEquals(
            EstadoNaTela(
                situacao = SituacaoNaTela.ABERTA,
                botao = "Casa aberta",
                titulo = "Marmitas valendo até 14h",
                prazos = "Entrega 40 a 60 min · retirada 20 a 30 min",
            ),
            estadoEm("2026-12-25T12:00:00", listOf(marmitas, bebidas), um),
        )

        // Dois cardápios: mostra o que acaba primeiro, mesmo que pertença ao segundo.
        val dois = listOf(
            Turno("m5", "marmitas", 5, 600, 660, 900), // até 15h
            Turno("p5", "pizzas", 5, 660, 690, 810), // até 13h30
        )
        assertEquals(
            "Marmitas e Pizzas valendo até 13h30",
            estadoEm("2026-12-25T12:00:00", listOf(marmitas, pizzas), dois).titulo,
        )

        // Mais de dois cardápios: resume com a contagem e a hora que acaba primeiro.
        val tres = listOf(
            Turno("m5", "marmitas", 5, 600, 660, 840), // até 14h
            Turno("p5", "pizzas", 5, 600, 660, 1380), // até 23h
            Turno("l5", "lanches", 5, 600, 660, 1080), // até 18h
        )
        assertEquals(
            "3 cardápios valendo até 14h",
            estadoEm("2026-12-25T12:00:00", listOf(marmitas, pizzas, lanches, bebidas), tres).titulo,
        )

        // Combinações da segunda linha de prazos.
        assertEquals("Entrega 40 a 60 min", estadoEm("2026-12-25T12:00:00", listOf(marmitas), um, entrega = entregaPadrao, retirada = null).prazos)
        assertEquals("Retirada 20 a 30 min", estadoEm("2026-12-25T12:00:00", listOf(marmitas), um, entrega = null, retirada = retiradaPadrao).prazos)
        assertEquals(
            "Entrega 30 min · retirada 15 min",
            estadoEm("2026-12-25T12:00:00", listOf(marmitas), um, entrega = Prazo(30, 30), retirada = Prazo(15, 15)).prazos,
        )
        assertEquals(
            "Nem entrega nem retirada: o robô não fecha pedido",
            estadoEm("2026-12-25T12:00:00", listOf(marmitas), um, entrega = null, retirada = null).prazos,
        )
    }

    @Test
    fun pausadaComHoraExataEAteVoltar() {
        val turnos = listOf(Turno("m5", "marmitas", 5, 600, 660, 840))
        val pausaComHora = CasaAgora(pausa = Pausa.Ate(hora("2026-12-25T13:30:00")))
        assertEquals(
            EstadoNaTela(
                situacao = SituacaoNaTela.PAUSADA,
                botao = "Pedidos pausados",
                titulo = "Pausado até 13h30",
                prazos = "Entrega 40 a 60 min · retirada 20 a 30 min",
            ),
            estadoEm("2026-12-25T13:00:00", listOf(marmitas), turnos, casa = pausaComHora),
        )

        assertEquals(
            "pausa que passa do fim do turno só volta na abertura seguinte",
            "Pausado, volta amanhã às 10h",
            estadoEm("2026-12-25T13:00:00", listOf(marmitas), turnos + Turno("m6", "marmitas", 6, 600, 660, 840), casa = CasaAgora(pausa = Pausa.Ate(hora("2026-12-25T14:00:00")))).titulo,
        )

        assertEquals(
            EstadoNaTela(
                situacao = SituacaoNaTela.PAUSADA,
                botao = "Pedidos pausados",
                titulo = "Pausado até você voltar",
                prazos = "Entrega 40 a 60 min",
            ),
            estadoEm("2026-12-25T13:00:00", listOf(marmitas), turnos, casa = CasaAgora(pausa = Pausa.AteEuVoltar), retirada = null),
        )

        // No minuto exato em que a pausa vence, já volta a ficar aberta.
        assertEquals(
            SituacaoNaTela.ABERTA,
            estadoEm("2026-12-25T13:30:00", listOf(marmitas), turnos, casa = pausaComHora).situacao,
        )
    }

    @Test
    fun fechadaPelaCasaEViradaDasSeis() {
        val turnos = (1..7).map { Turno("m$it", "marmitas", it, 600, 660, 840) }
        val soHoje = CasaAgora(fechada = Acabou(SEXTA))

        val as22h = estadoEm("2026-12-25T22:00:00", listOf(marmitas), turnos, casa = soHoje)
        assertEquals(SituacaoNaTela.FECHADA_PELA_CASA, as22h.situacao)
        assertEquals("Casa fechada", as22h.botao)
        assertEquals("Fechada só hoje, volta às 6h", as22h.titulo)

        // Às 5h59 de sábado ainda pertence ao dia da casa de sexta: segue fechada.
        val as5h59 = estadoEm("2026-12-26T05:59:59", listOf(marmitas), turnos, casa = soHoje)
        assertEquals(SituacaoNaTela.FECHADA_PELA_CASA, as5h59.situacao)
        assertEquals("Fechada só hoje, volta às 6h", as5h59.titulo)

        // Às 6h em ponto o dia da casa vira para sábado: deixa de estar fechada só hoje.
        val as6h = estadoEm("2026-12-26T06:00:00", listOf(marmitas), turnos, casa = soHoje)
        assertEquals(SituacaoNaTela.FORA_DO_HORARIO, as6h.situacao)
        assertEquals("Fora do horário", as6h.botao)
        assertEquals("Marmitas abrem hoje às 10h", as6h.titulo)

        // Se houver turno começando às 6h de sábado, às 6h em ponto já abre direto.
        val cedoSabado = listOf(Turno("m6", "marmitas", 6, 360, 360, 840))
        val abreAs6h = estadoEm("2026-12-26T06:00:00", listOf(marmitas), cedoSabado, casa = soHoje)
        assertEquals(SituacaoNaTela.ABERTA, abreAs6h.situacao)
        assertEquals("Marmitas valendo até 14h", abreAs6h.titulo)

        // Fechada "até você abrir" continua fechada depois das 6h.
        val ateAbrir = CasaAgora(fechada = Acabou(null))
        val depoisDaVirada = estadoEm("2026-12-26T06:00:00", listOf(marmitas), cedoSabado, casa = ateAbrir)
        assertEquals(SituacaoNaTela.FECHADA_PELA_CASA, depoisDaVirada.situacao)
        assertEquals("Casa fechada", depoisDaVirada.botao)
        assertEquals("Fechada até você abrir", depoisDaVirada.titulo)
    }

    @Test
    fun fechadaComDiaDaVoltaMostraDataAteChegarNoUltimoDia() {
        val turnos = (1..7).map { Turno("p$it", "pizzas", it, 1080, 1110, 1470) }
        val volta26 = CasaAgora(fechada = Acabou(LocalDate.of(2026, 12, 25)))

        val vespera = estadoEm("2026-12-24T22:00:00", listOf(pizzas), turnos, casa = volta26)
        assertEquals(SituacaoNaTela.FECHADA_PELA_CASA, vespera.situacao)
        assertEquals("Fechada, volta sábado, 26/12", vespera.titulo)

        // No último dia fechado (25/12) e na madrugada de 26/12 antes das 6h, o texto volta a "só hoje, volta às 6h".
        assertEquals("Fechada só hoje, volta às 6h", estadoEm("2026-12-25T12:00:00", listOf(pizzas), turnos, casa = volta26).titulo)
        assertEquals("Fechada só hoje, volta às 6h", estadoEm("2026-12-26T02:00:00", listOf(pizzas), turnos, casa = volta26).titulo)

        // Volta de ano novo (02/01): mostra a data certa.
        val voltaAnoNovo = CasaAgora(fechada = Acabou(LocalDate.of(2027, 1, 1)))
        assertEquals("Fechada, volta sábado, 02/01", estadoEm("2026-12-24T22:00:00", listOf(pizzas), turnos, casa = voltaAnoNovo).titulo)
    }

    @Test
    fun foraDoHorarioHojeAmanhaOutroDiaESemHorario() {
        val todoDia = (1..7).map { Turno("m$it", "marmitas", it, 600, 660, 840) }
        val hoje = estadoEm("2026-12-25T08:00:00", listOf(marmitas), todoDia)
        assertEquals(SituacaoNaTela.FORA_DO_HORARIO, hoje.situacao)
        assertEquals("Fora do horário", hoje.botao)
        assertEquals("Marmitas abrem hoje às 10h", hoje.titulo)

        val amanha = estadoEm("2026-12-25T15:00:00", listOf(marmitas), todoDia)
        assertEquals("Marmitas abrem amanhã às 10h", amanha.titulo)

        // Segunda 21/12 olhando turno que só abre quinta 24/12 às 10h.
        val soQuinta = listOf(Turno("m4", "marmitas", 4, 600, 660, 840))
        val quinta = estadoEm("2026-12-21T15:00:00", listOf(marmitas), soQuinta)
        assertEquals("Marmitas abrem quinta às 10h", quinta.titulo)

        // Nome no singular concorda com "abre".
        val churrascoNoite = listOf(Turno("c5", "churrasco", 5, 1110, 1140, 1380))
        assertEquals(
            "Churrasco abre hoje às 18h30",
            estadoEm("2026-12-25T12:00:00", listOf(churrasco), churrascoNoite).titulo,
        )

        val semHorario = estadoEm("2026-12-25T12:00:00", listOf(marmitas), emptyList())
        assertEquals("Fora do horário", semHorario.botao)
        assertEquals("Nenhum horário cadastrado", semHorario.titulo)
        val fechadas = listOf(marmitas.copy(fechado = Acabou(null)))
        val estadoFechadas = estadoEm("2026-12-25T12:00:00", fechadas, listOf(Turno("m5", "marmitas", 5, 600, 660, 840)))
        assertEquals(SituacaoNaTela.CARDAPIO_FECHADO, estadoFechadas.situacao)
        assertEquals("Cardápio fechado", estadoFechadas.botao)
        assertEquals("Você fechou Marmitas até abrir", estadoFechadas.titulo)
        assertEquals("marmitas", estadoFechadas.cardapioFechadoId)
        assertEquals("Marmitas", estadoFechadas.cardapioFechadoNome)

        // Quinta 24/12 com próxima abertura em quinta 31/12 (7 dias): ganha a data; quarta 30/12 (6 dias): sem data.
        val soQuintaNaSemana = listOf(Turno("m4", "marmitas", 4, 600, 660, 840))
        assertEquals("Marmitas abrem quinta, 31/12 às 10h", estadoEm("2026-12-24T15:00:00", listOf(marmitas), soQuintaNaSemana).titulo)
        val soQuarta = listOf(Turno("m3", "marmitas", 3, 600, 660, 840))
        assertEquals("Marmitas abrem quarta às 10h", estadoEm("2026-12-24T15:00:00", listOf(marmitas), soQuarta).titulo)
    }

    @Test
    fun semCardapioEEstragado() {
        assertEquals(
            EstadoNaTela(
                situacao = SituacaoNaTela.SEM_CARDAPIO,
                botao = "Sem cardápio",
                titulo = "Monte o cardápio para o robô vender",
                prazos = "Entrega 40 a 60 min · retirada 20 a 30 min",
            ),
            estadoSemCardapio(entregaPadrao, retiradaPadrao),
        )
        assertEquals(
            EstadoNaTela(
                situacao = SituacaoNaTela.CARDAPIO_ESTRAGADO,
                botao = "Cardápio com problema",
                titulo = "O cardápio não abriu. Veja a aba Cardápio.",
                prazos = "Nem entrega nem retirada: o robô não fecha pedido",
            ),
            estadoCardapioEstragado(null, null),
        )
    }

    @Test
    fun cardapioFechadoPelaDona() {
        val turnos = listOf(
            Turno("m5", "marmitas", 5, 600, 660, 840),
            Turno("p5", "pizzas", 5, 1080, 1140, 1380),
            Turno("p6", "pizzas", 6, 1080, 1140, 1380),
        )
        val bebidas = Cardapio("bebidas", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 3)

        // Um cardápio principal fechado até abrir (mesmo com acompanhante aberto).
        val soPizzasAteAbrir = estadoEm(
            "2026-12-25T19:00:00",
            listOf(pizzas.copy(fechado = Acabou(null)), bebidas),
            turnos,
        )
        assertEquals(SituacaoNaTela.CARDAPIO_FECHADO, soPizzasAteAbrir.situacao)
        assertEquals("Cardápio fechado", soPizzasAteAbrir.botao)
        assertEquals("Você fechou Pizzas até abrir", soPizzasAteAbrir.titulo)
        assertEquals("pizzas", soPizzasAteAbrir.cardapioFechadoId)
        assertEquals("Pizzas", soPizzasAteAbrir.cardapioFechadoNome)

        // Um cardápio principal fechado só hoje.
        val soPizzasHoje = estadoEm(
            "2026-12-25T19:00:00",
            listOf(pizzas.copy(fechado = Acabou(LocalDate.of(2026, 12, 25)))),
            turnos,
        )
        assertEquals(SituacaoNaTela.CARDAPIO_FECHADO, soPizzasHoje.situacao)
        assertEquals("Cardápio fechado", soPizzasHoje.botao)
        assertEquals("Você fechou Pizzas só hoje, volta às 6h", soPizzasHoje.titulo)
        assertEquals("pizzas", soPizzasHoje.cardapioFechadoId)
        assertEquals("Pizzas", soPizzasHoje.cardapioFechadoNome)

        // Dois cardápios principais fechados pela dona.
        val doisFechados = estadoEm(
            "2026-12-25T12:00:00",
            listOf(marmitas.copy(fechado = Acabou(null)), pizzas.copy(fechado = Acabou(LocalDate.of(2026, 12, 25)))),
            turnos,
        )
        assertEquals(SituacaoNaTela.CARDAPIO_FECHADO, doisFechados.situacao)
        assertEquals("Cardápio fechado", doisFechados.botao)
        assertEquals("Você fechou todos os cardápios", doisFechados.titulo)
        assertEquals(null, doisFechados.cardapioFechadoId)
        assertEquals(null, doisFechados.cardapioFechadoNome)

        // Contraexemplo: um fechado e outro que abre às 18h -> igual a hoje (Fora do horário).
        val umFechadoOutroAbre = estadoEm(
            "2026-12-25T12:00:00",
            listOf(marmitas.copy(fechado = Acabou(null)), pizzas),
            turnos,
        )
        assertEquals(SituacaoNaTela.FORA_DO_HORARIO, umFechadoOutroAbre.situacao)
        assertEquals("Fora do horário", umFechadoOutroAbre.botao)
        assertEquals("Pizzas abrem hoje às 18h", umFechadoOutroAbre.titulo)
        assertEquals(null, umFechadoOutroAbre.cardapioFechadoId)

        // Contraexemplo: casa fechada prevalece sobre cardápio fechado.
        val casaFechada = estadoEm(
            "2026-12-25T19:00:00",
            listOf(pizzas.copy(fechado = Acabou(null))),
            turnos,
            casa = CasaAgora(fechada = Acabou(null)),
        )
        assertEquals(SituacaoNaTela.FECHADA_PELA_CASA, casaFechada.situacao)
        assertEquals("Casa fechada", casaFechada.botao)
    }
}

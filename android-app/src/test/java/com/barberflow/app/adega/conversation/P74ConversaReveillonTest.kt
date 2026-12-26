package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Bairro
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.cardapio.momento
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P74 (a noite de 31/12): itens 3, 4, 6 e 8 em ConversaDoRestaurante, com relógio fixo e checagem de alergia/saúde. */
class P74ConversaReveillonTest {

    private fun cardapioPizzaria(comPratoCeia: Boolean = false): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("pizzas", "Pizzas", TipoCardapio.PRINCIPAL)),
        categorias = listOf(Categoria("cat", "pizzas", "Pizzas")),
        itens = listOfNotNull(
            Item("calabresa", "cat", "Pizza Calabresa", precoCents = 4_800L),
            Item("ceia", "cat", "Ceia", precoCents = 8_500L).takeIf { comPratoCeia },
        ),
    )

    private fun cardapioMarmitaria(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(Cardapio("marmitas", "Marmitas", TipoCardapio.PRINCIPAL)),
        categorias = listOf(Categoria("cat", "marmitas", "Marmitas")),
        itens = listOf(Item("marmita", "cat", "Marmita M", precoCents = 2_200L)),
    )

    private fun turnosPizza18a02(c: CardapioDaCasa): List<Turno> =
        (1..7).map { Turno("p-$it", c.cardapios.first().id, it, 1080, 1080, 1560) }

    private fun turnosMarmitaSegASex(c: CardapioDaCasa): List<Turno> =
        (1..5).map { Turno("m-$it", c.cardapios.first().id, it, 660, 660, 840) }

    private class Papo(
        var instante: String,
        val cardapio: CardapioDaCasa,
        val turnos: List<Turno>,
        var cliente: CustomerProfile = AdegaTestFixture.confirmedCustomer(),
        var casa: CasaAgora = CasaAgora(),
    ) {
        var avisoSaiu: Boolean = true
        var abertos: List<Order> = emptyList()
        var chaves = 0
        val conversa = ConversaDoRestaurante { "k${++chaves}" }
        var s = OrderConversationState(orderKey = "k0")
        lateinit var d: OrderDecision.Reply
        val fala: String? get() = (d.reply as OrderReply.Texto?)?.corpo

        private fun ctx(): OrderTurnContext {
            val agora = Instant.parse(instante)
            val loja = LojaNoTurno(
                casa = casaNoTurno(cardapio, turnos, casa, agora, SampleRestaurante.FUSO),
                agora = agora,
                voltaAs = momento(cardapio.cardapios, turnos, casa, agora, SampleRestaurante.FUSO).voltaAs,
                nome = "Cantina da Vila",
                entrega = Prazo(30, 45),
                retirada = Prazo(20, 30),
                enderecoDaCasa = "Rua do Mercado, 10",
                bairros = listOf(Bairro("centro", "Centro", 500)),
                pagamentos = Pagamento.entries.toSet(),
                pixChave = "pix@cantina.exemplo",
            )
            return AdegaTestFixture.context(customer = cliente, openOrders = abertos, now = agora.toEpochMilli()).copy(
                loja = loja,
                closedNoticeDelivered = avisoSaiu,
            )
        }

        fun diz(vararg falas: String): Papo {
            for (f in falas) {
                d = conversa.responder(s, OrderInput(f, MediaKind.TEXT), ctx()) as OrderDecision.Reply
                s = d.next
            }
            return this
        }

        fun ateObservacao(): Papo {
            diz("oi", "1", "1")
            var passos = 0
            while (s.pedido.parte != Parte.ENDERECO) { assertTrue(fala, passos++ < 8); diz("1") }
            diz("Rua das Flores, 120, portão azul")
            while (s.pedido.parte != Parte.RESUMO) { assertTrue(fala, passos++ < 14); diz("1") }
            diz("2")
            assertEquals(Parte.OBSERVACAO, s.pedido.parte)
            return this
        }
    }

    // Item 3: "quero pra ceia", "é pro réveillon" e "virada do ano" no menu e na observação
    @Test fun item3QueroPraCeiaEEProReveillonAvisamNoMenuENaObservacao() {
        val c = cardapioPizzaria()
        val turnos = turnosPizza18a02(c)

        val menuCeia = Papo("2026-12-31T20:00:00-03:00", c, turnos).diz("oi", "quero pra ceia")
        assertTrue(menuCeia.fala!!, TextosDaCasa.OUTRA_HORA in menuCeia.fala!!)

        val menuReveillon = Papo("2026-12-31T20:00:00-03:00", c, turnos).diz("oi", "é pro réveillon")
        assertTrue(menuReveillon.fala!!, TextosDaCasa.OUTRA_HORA in menuReveillon.fala!!)
        assertEquals(0, menuReveillon.s.invalidCount)

        val menuVirada = Papo("2026-12-31T20:00:00-03:00", c, turnos).diz("oi", "quero pra virada do ano")
        assertTrue(menuVirada.fala!!, TextosDaCasa.OUTRA_HORA in menuVirada.fala!!)

        val obsReveillon = Papo("2026-12-31T20:05:00-03:00", c, turnos).ateObservacao().diz("é pro réveillon")
        assertTrue(obsReveillon.fala!!, TextosDaCasa.OUTRA_HORA in obsReveillon.fala!!)
        assertEquals("", obsReveillon.s.pedido.observacao)

        val obsCeia = Papo("2026-12-31T20:05:00-03:00", c, turnos).ateObservacao().diz("quero pra ceia")
        assertTrue(obsCeia.fala!!, TextosDaCasa.ANOTEI_SEM_HORA in obsCeia.fala!!)
        assertEquals("quero pra ceia", obsCeia.s.pedido.observacao)
    }

    @Test fun item3CasosParecidosDeCeiaEReveillonNaoMudam() {
        // 1) Prato chamado "Ceia" no cardápio não dispara aviso de outra hora
        val comCeia = cardapioPizzaria(comPratoCeia = true)
        val pCeia = Papo("2026-12-31T20:00:00-03:00", comCeia, turnosPizza18a02(comCeia)).diz("oi", "quero pra ceia")
        assertFalse(pCeia.fala!!, TextosDaCasa.OUTRA_HORA in pCeia.fala!!)

        val c = cardapioPizzaria()
        val turnos = turnosPizza18a02(c)

        // 2) Pedido comum de pizza no menu abre sem aviso de outra hora
        val pPizza = Papo("2026-12-31T20:00:00-03:00", c, turnos).diz("oi", "quero uma pizza")
        assertFalse(pPizza.fala!!, TextosDaCasa.OUTRA_HORA in pPizza.fala!!)

        // 3) Observação normal ("sem cebola") entra sem aviso de hora
        val pObs = Papo("2026-12-31T20:05:00-03:00", c, turnos).ateObservacao().diz("sem cebola")
        assertEquals("sem cebola", pObs.s.pedido.observacao)
        assertFalse(pObs.fala!!, TextosDaCasa.ANOTEI_SEM_HORA in pObs.fala!! || TextosDaCasa.OUTRA_HORA in pObs.fala!!)

        // 4) Voto ("Feliz réveillon!") após pedido confirmado continua calado
        val aberto = Order(
            id = "o1", orderNumber = 1, clientId = "c-rafael", conversationId = null, status = OrderStatus.NEW,
            subtotalCents = 4_800L, depositTotalCents = 0L, deliveryFeeCents = 500L, totalCents = 5_300L,
            paymentMethod = PaymentMethod.PIX, cashChangeForCents = null, pixPrepayRequired = false,
            neighborhoodId = "centro", neighborhoodName = "Centro", deliveryAddress = "Rua das Flores, 120",
            deliveryReference = "", hasLocationPin = false,
            customerNameSnapshot = "Rafael", customerPhoneSnapshot = "", isNewCustomer = false,
            containsAlcohol = false, age18ConfirmedAt = null, needsBottleExchange = false,
            estimatedDeliveryLabel = "30 a 45 min", createdAt = Instant.parse("2026-12-31T20:00:00-03:00").toEpochMilli(),
        )
        val pVoto = Papo("2026-12-31T20:02:00-03:00", c, turnos).apply {
            abertos = listOf(aberto)
            s = s.copy(step = OrderStep.COMPLETE)
        }.diz("Feliz réveillon!")
        assertNull(pVoto.fala)
    }

    // Item 4: "entrega depois da meia-noite?" traz "até as 2h" e OUTRA_HORA; observação traz ANOTEI_SEM_HORA
    @Test fun item4EntregaDepoisDaMeiaNoiteRespondeAteQueHorasAtendeEOutraHora() {
        val c = cardapioPizzaria()
        val turnos = turnosPizza18a02(c)

        val pMenu = Papo("2026-12-31T21:00:00-03:00", c, turnos).diz("oi", "entrega depois da meia-noite?")
        assertNotNull(pMenu.fala)
        assertTrue("esperava 'até as 2h' em:\n${pMenu.fala}", "até as 2h" in pMenu.fala!!)
        assertTrue("esperava OUTRA_HORA em:\n${pMenu.fala}", TextosDaCasa.OUTRA_HORA in pMenu.fala!!)

        val pObs = Papo("2026-12-31T21:10:00-03:00", c, turnos).ateObservacao().diz("entregar depois da meia-noite")
        assertTrue(pObs.fala!!, TextosDaCasa.ANOTEI_SEM_HORA in pObs.fala!!)
        assertEquals("entregar depois da meia-noite", pObs.s.pedido.observacao)
    }

    @Test fun item4EntregarAteOPortaoEOutrasPerguntasDeEntregaNaoMudam() {
        val c = cardapioPizzaria()
        val turnos = turnosPizza18a02(c)

        // 1) "entregar até o portão" na observação não dispara aviso de hora
        val pPortao = Papo("2026-12-31T21:10:00-03:00", c, turnos).ateObservacao().diz("entregar até o portão")
        assertEquals("entregar até o portão", pPortao.s.pedido.observacao)
        assertFalse(pPortao.fala!!, TextosDaCasa.ANOTEI_SEM_HORA in pPortao.fala!! || TextosDaCasa.OUTRA_HORA in pPortao.fala!!)

        // 2) Pergunta só de entrega no bairro responde taxa/prazo sem horário nem OUTRA_HORA
        val pBairro = Papo("2026-12-31T21:00:00-03:00", c, turnos).diz("oi", "vocês entregam no Centro?")
        assertTrue(pBairro.fala!!, "Centro" in pBairro.fala!!)
        assertFalse(pBairro.fala!!, "até as 2h" in pBairro.fala!! || TextosDaCasa.OUTRA_HORA in pBairro.fala!!)

        // 3) Pergunta comum de horário responde até as 2h sem OUTRA_HORA
        val pHora = Papo("2026-12-31T21:00:00-03:00", c, turnos).diz("oi", "que horas vocês fecham?")
        assertTrue(pHora.fala!!, "até as 2h" in pHora.fala!!)
        assertFalse(pHora.fala!!, TextosDaCasa.OUTRA_HORA in pHora.fala!!)

        // 4) "entregar depois da ponte" na observação não dispara aviso de hora
        val pPonte = Papo("2026-12-31T21:10:00-03:00", c, turnos).ateObservacao().diz("entregar depois da ponte")
        assertEquals("entregar depois da ponte", pPonte.s.pedido.observacao)
        assertFalse(pPonte.fala!!, TextosDaCasa.ANOTEI_SEM_HORA in pPonte.fala!!)
    }

    // Item 6: fechada com volta marcada responde a volta na repetição (< 1h) e sem duplicar na 1ª mensagem
    @Test fun item6FechadaComVoltaMarcadaRespondeVoltaAposOiESemDuplicarNaPrimeira() {
        val c = cardapioMarmitaria()
        val turnos = turnosMarmitaSegASex(c)
        val fechada = CasaAgora(fechada = Acabou(LocalDate.of(2027, 1, 3)))

        // Caso que quebrava hoje: "oi" às 10h00 e "vocês abrem amanhã?" às 10h02 (dentro dos 60 min de avisoFechadaCalado)
        val p = Papo("2027-01-01T10:00:00-03:00", c, turnos, casa = fechada).diz("oi")
        assertTrue(p.fala!!, "segunda-feira, 04/01, a partir das 11h" in p.fala!!)

        p.instante = "2027-01-01T10:02:00-03:00"
        p.diz("vocês abrem amanhã?")
        assertTrue("deveria informar a volta marcada em:\n${p.fala}", "segunda-feira, 04/01, a partir das 11h" in p.fala!!)
        assertFalse("não deveria mandar falar com a casa em:\n${p.fala}", TextosDaCasa.OUTRO_DIA in p.fala!!)

        // 1ª mensagem direta perguntando "vocês abrem amanhã?": informa a volta marcada UMA única vez (sem duplicar)
        val primeira = Papo("2027-01-01T10:00:00-03:00", c, turnos, casa = fechada).diz("vocês abrem amanhã?")
        assertTrue(primeira.fala!!, "segunda-feira, 04/01, a partir das 11h" in primeira.fala!!)
        assertFalse(primeira.fala!!, TextosDaCasa.OUTRO_DIA in primeira.fala!!)
        assertEquals(
            "não pode duplicar a linha de volta marcada na mesma mensagem:\n${primeira.fala}",
            1,
            Regex("segunda-feira, 04/01").findAll(primeira.fala!!).count(),
        )
    }

    @Test fun item6FechadaDepoisDoPeriodoESemVoltaMarcadaNaoMudam() {
        val c = cardapioMarmitaria()
        val turnos = turnosMarmitaSegASex(c)
        val fechadaComVolta = CasaAgora(fechada = Acabou(LocalDate.of(2027, 1, 3)))

        // 1) Pergunta sobre data depois da volta ("dia 10") mantém OUTRO_DIA
        val p1 = Papo("2027-01-01T10:00:00-03:00", c, turnos, casa = fechadaComVolta).diz("oi")
        p1.instante = "2027-01-01T10:02:00-03:00"
        p1.diz("vocês abrem dia 10?")
        assertEquals(TextosDaCasa.OUTRO_DIA, p1.fala)

        // 2) Pergunta com data barra depois da volta ("10/01") mantém OUTRO_DIA
        p1.instante = "2027-01-01T10:03:00-03:00"
        p1.diz("vocês abrem 10/01?")
        assertEquals(TextosDaCasa.OUTRO_DIA, p1.fala)

        // 3) Casa fechada "até eu abrir" (sem volta marcada) mantém OUTRO_DIA
        val fechadaSemVolta = CasaAgora(fechada = Acabou(null))
        val p2 = Papo("2027-01-01T10:00:00-03:00", c, turnos, casa = fechadaSemVolta).diz("oi")
        p2.instante = "2027-01-01T10:02:00-03:00"
        p2.diz("vocês abrem amanhã?")
        assertEquals(TextosDaCasa.OUTRO_DIA, p2.fala)

        // 4) Casa aberta normalmente responde horário de hoje + OUTRO_DIA
        val p3 = Papo("2026-12-31T12:00:00-03:00", c, turnos).diz("oi", "vocês abrem amanhã?")
        assertTrue(p3.fala!!, "até as 14h" in p3.fala!! && TextosDaCasa.OUTRO_DIA in p3.fala!!)
    }

    // Item 8: "Feliz ano novo!" em ASK_NAME repete a pergunta do nome sem contar erro e sem ConfirmName
    @Test fun item8FelizAnoNovoEmAskNameNaoViraNomeESemContarErro() {
        val c = cardapioPizzaria()
        val turnos = turnosPizza18a02(c)
        val p = Papo("2026-12-31T23:50:00-03:00", c, turnos, cliente = AdegaTestFixture.newCustomer()).diz("oi")
        assertEquals(OrderStep.ASK_NAME, p.s.step)

        p.instante = "2026-12-31T23:51:00-03:00"
        p.diz("Feliz ano novo!")
        assertEquals(OrderStep.ASK_NAME, p.s.step)
        assertEquals(0, p.s.invalidCount)
        assertTrue("não pode emitir ConfirmName para voto", p.d.effects.none { it is OrderEffect.ConfirmName })
        assertEquals(TextosDaCasa.QUAL_NOME, p.fala)

        // Também protege "Feliz réveillon!" e "É pro réveillon" em ASK_NAME
        p.diz("Feliz réveillon!")
        assertEquals(OrderStep.ASK_NAME, p.s.step)
        assertEquals(0, p.s.invalidCount)
        assertTrue(p.d.effects.none { it is OrderEffect.ConfirmName })

        for (voto in listOf("Boas entradas!", "Boa virada de ano pra vocês", "Feliz aniversário", "Boa passagem de ano")) {
            val outro = Papo("2026-12-31T23:51:00-03:00", c, turnos, cliente = AdegaTestFixture.newCustomer()).diz("oi", voto)
            assertEquals(voto, OrderStep.ASK_NAME, outro.s.step)
            assertTrue(voto, outro.d.effects.none { it is OrderEffect.ConfirmName })
        }

        p.diz("É pro réveillon")
        assertEquals(OrderStep.ASK_NAME, p.s.step)
        assertTrue(p.d.effects.none { it is OrderEffect.ConfirmName })
        assertTrue(p.fala!!, TextosDaCasa.OUTRA_HORA in p.fala!! && TextosDaCasa.QUAL_NOME in p.fala!!)

        // Mesmo repetindo votos além do teto de dúvidas, nunca cadastra "Feliz Ano Novo" como nome
        repeat(4) { p.diz("Feliz ano novo!") }
        assertTrue(p.d.effects.none { it is OrderEffect.ConfirmName })
    }

    // Item 8 (casos parecidos que NÃO podem mudar) + Regra suprema de alergia/saúde
    @Test fun item8FelizSozinhoENomesNormaisContinuamAceitosEAlergiaSempreChamaACasa() {
        val c = cardapioPizzaria()
        val turnos = turnosPizza18a02(c)

        // 1) "Feliz" sozinho NUNCA pode ser barrado
        val pFeliz = Papo("2026-12-31T23:51:00-03:00", c, turnos, cliente = AdegaTestFixture.newCustomer()).diz("oi", "Feliz")
        assertTrue(pFeliz.d.effects.any { it == OrderEffect.ConfirmName("Feliz") })

        // 2) Nome composto com "Feliz" continua aceito
        val pMariaFeliz = Papo("2026-12-31T23:51:00-03:00", c, turnos, cliente = AdegaTestFixture.newCustomer()).diz("oi", "Maria Feliz")
        assertTrue(pMariaFeliz.d.effects.any { it == OrderEffect.ConfirmName("Maria Feliz") })

        // 3) Nome comum continua aceito
        val pAna = Papo("2026-12-31T23:51:00-03:00", c, turnos, cliente = AdegaTestFixture.newCustomer()).diz("oi", "Ana Paula")
        assertTrue(pAna.d.effects.any { it == OrderEffect.ConfirmName("Ana Paula") })

        // 4) Regra acima de todas: alergia/saúde com votos, ceia, meia-noite ou 01/01 SEMPRE chama a casa e vai ao papel
        val alergiaAskName = Papo("2026-12-31T23:51:00-03:00", c, turnos, cliente = AdegaTestFixture.newCustomer())
            .diz("oi", "Sou alérgico a amendoim, feliz ano novo!")
        assertEquals(OrderStep.HANDOFF, alergiaAskName.s.step)
        assertTrue(OrderEffect.MarkAttention(AttentionReason.HUMAN) in alergiaAskName.d.effects)
        assertTrue("amendoim" in alergiaAskName.s.pedido.observacao.lowercase())

        val alergiaCeia = Papo("2026-12-31T20:00:00-03:00", c, turnos).diz("oi", "tenho alergia a camarão, quero pra ceia")
        assertEquals(OrderStep.HANDOFF, alergiaCeia.s.step)
        assertTrue(OrderEffect.MarkAttention(AttentionReason.HUMAN) in alergiaCeia.d.effects)
        assertTrue("camar" in alergiaCeia.s.pedido.observacao.lowercase())

        val alergiaMeiaNoite = Papo("2026-12-31T21:00:00-03:00", c, turnos).diz("oi", "sou celíaco, entrega depois da meia-noite?")
        assertEquals(OrderStep.HANDOFF, alergiaMeiaNoite.s.step)
        assertTrue(OrderEffect.MarkAttention(AttentionReason.HUMAN) in alergiaMeiaNoite.d.effects)
        assertTrue("cel" in alergiaMeiaNoite.s.pedido.observacao.lowercase())

        val alergiaData = Papo("2026-12-31T21:10:00-03:00", c, turnos).ateObservacao().diz("alergia a leite, entregar 01/01")
        assertEquals(OrderStep.HANDOFF, alergiaData.s.step)
        assertTrue(OrderEffect.MarkAttention(AttentionReason.HUMAN) in alergiaData.d.effects)
        assertTrue("leite" in alergiaData.s.pedido.observacao.lowercase())
    }
}

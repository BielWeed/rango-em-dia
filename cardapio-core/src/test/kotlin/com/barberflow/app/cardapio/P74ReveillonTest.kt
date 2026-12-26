package com.barberflow.app.cardapio

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P74 (a noite de 31/12): itens 2, 3, 4, 5 e 6 no cardapio-core, todos com relógio fixo. */
class P74ReveillonTest {

    private fun loja(
        cardapio: CardapioDaCasa,
        turnos: List<Turno>,
        quando: String,
        casaAgora: CasaAgora = CasaAgora(),
    ): LojaNoTurno {
        val agora: Instant = hora(quando)
        return LojaNoTurno(
            casa = casaNoTurno(cardapio, turnos, casaAgora, agora, SP),
            agora = agora,
            voltaAs = momento(cardapio.cardapios, turnos, casaAgora, agora, SP).voltaAs,
            nome = "Cantina da Vila",
            entrega = Prazo(30, 45),
            retirada = Prazo(20, 30),
            enderecoDaCasa = "Rua do Mercado, 10",
            bairros = listOf(Bairro("centro", "Centro", 500), Bairro("jardim", "Jardim América", 600)),
            pagamentos = Pagamento.entries.toSet(),
            pixChave = "pix@cantina.exemplo",
        )
    }

    private fun turnosMarmitaSegASex(c: CardapioDaCasa): List<Turno> =
        (1..5).map { dia -> Turno("m-$dia", c.cardapios.first().id, dia, 660, 660, 840) }

    private fun turnosPizzaMadrugada(c: CardapioDaCasa): List<Turno> =
        (1..7).map { dia -> Turno("p-$dia", c.cardapios.first().id, dia, 1080, 1080, 1560) }

    // Item 2: "01/01" a "04/01" sem ano em HoraDoRecado e Duvidas
    @Test fun item2DatasSemAnoDe0101A0401ReconhecidasSemPegarFracaoNemApto() {
        val c = marmita()
        val aberta = loja(c, turnosMarmitaSegASex(c), "2026-12-31T12:00:00")

        // Casos que quebravam hoje
        for (frase in listOf("para 01/01", "entregar em 04/01", "entregar 02/01", "ate 03/01", "em 1/1", "para 4/1")) {
            assertTrue("esperava data em '$frase'", falaDeOutroDia(frase, aberta))
        }
        val resp0101 = respostaDaCasa("voces abrem 01/01?", aberta)
        assertNotNull(resp0101)
        assertTrue(resp0101!!, TextosDaCasa.OUTRO_DIA in resp0101)
        val resp0401 = respostaDaCasa("abrem em 04/01?", aberta)
        assertNotNull(resp0401)
        assertTrue(resp0401!!, TextosDaCasa.OUTRO_DIA in resp0401)

        val naObs = noResumo(c).apply { quando = "2026-12-31T12:05:00" }.faz("Escrever uma observação")
        assertEquals(Parte.OBSERVACAO, naObs.parte)
        naObs.diz("entregar em 01/01")
        assertTrue(naObs.avisos, TextosDaCasa.OUTRA_HORA in naObs.avisos)
        assertEquals("", naObs.p.observacao)

        naObs.diz("para 04/01")
        assertTrue(naObs.avisos, TextosDaCasa.OUTRA_HORA in naObs.avisos)
        assertEquals("", naObs.p.observacao)

        // Pelo menos 3 casos parecidos que NÃO podem mudar
        for (naoData in listOf("1/2 frango", "para 1/2 calabresa", "apto 01/02", "entregar no apto 01/02", "pra 1/2 mussarela")) {
            assertFalse("não é data: '$naoData'", falaDeOutroDia(naoData, aberta))
        }
        val hoje = respostaDaCasa("voces abrem hoje?", aberta)
        assertNotNull(hoje)
        assertFalse(hoje!!, TextosDaCasa.OUTRO_DIA in hoje)

        naObs.diz("1/2 frango, para 1/2 calabresa, apto 01/02")
        assertEquals("1/2 frango, para 1/2 calabresa, apto 01/02", naObs.p.observacao)
        assertFalse(naObs.avisos, TextosDaCasa.OUTRA_HORA in naObs.avisos)
    }

    // Item 3: Ceia, réveillon e virada do ano (protegendo prato chamado "Ceia")
    @Test fun item3CeiaEReveillonContamComoOutraHoraExcetoPratoCeiaNoCardapio() {
        val c = pizza()
        val pizzaria = loja(c, turnosPizzaMadrugada(c), "2026-12-31T20:00:00")

        // Casos que quebravam hoje
        for (frase in listOf("quero pra ceia", "quero para a ceia", "e pro reveillon", "quero pro reveillon", "quero para a virada do ano")) {
            assertTrue("esperava outra hora em '$frase'", falaDeOutraHora(frase, pizzaria))
        }
        assertTrue(falaDeOutroDia("é pro réveillon", pizzaria))
        assertTrue(falaDeOutroDia("pra virada do ano", pizzaria))
        assertTrue(falaDeHora("quero pra ceia", pizzaria))

        val obsReveillon = noResumo(marmita()).apply { quando = "2026-12-31T20:05:00" }.faz("Escrever uma observação")
        obsReveillon.diz("é pro réveillon")
        assertTrue(obsReveillon.avisos, TextosDaCasa.OUTRA_HORA in obsReveillon.avisos)
        assertEquals("", obsReveillon.p.observacao)

        val obsCeia = noResumo(marmita()).apply { quando = "2026-12-31T20:05:00" }.faz("Escrever uma observação")
        obsCeia.diz("quero pra ceia")
        assertTrue(obsCeia.avisos, TextosDaCasa.ANOTEI_SEM_HORA in obsCeia.avisos)
        assertEquals("quero pra ceia", obsCeia.p.observacao)

        // Pelo menos 3 casos parecidos que NÃO podem mudar:
        // 1) Prato chamado "Ceia" no cardápio não dispara
        val cardapioComCeia = c.copy(itens = c.itens + Item("ceia", c.categorias.first().id, "Ceia", precoCents = 8_000L))
        val casaComCeia = loja(cardapioComCeia, turnosPizzaMadrugada(cardapioComCeia), "2026-12-31T20:00:00")
        assertFalse(falaDeOutraHora("quero pra ceia", casaComCeia))
        assertFalse(falaDeHora("molho extra pra ceia", casaComCeia))

        // 2) Cumprimentos de fim de ano não disparam
        assertFalse(falaDeOutroDia("feliz reveillon", pizzaria))
        assertFalse(falaDeOutraHora("feliz reveillon", pizzaria))

        // 3) "ceia" sem pra/para/pro não dispara
        assertFalse(falaDeOutraHora("tem ceia?", pizzaria))
        assertFalse(falaDeOutroDia("ceia de natal", pizzaria))
        assertFalse(falaDeHora("ceia de natal", pizzaria))

        // 4) Pedido normal de pizza não dispara
        assertFalse(falaDeOutraHora("quero uma pizza", pizzaria))
    }

    // Item 4: "Meia-noite" em HORA_DITA, OUTRA_HORA e pergunta de horário de entrega
    @Test fun item4MeiaNoiteEntraEmHoraDitaOutraHoraEEntregaComHorarioSemPegarPortao() {
        val c = pizza()
        val pizzaria = loja(c, turnosPizzaMadrugada(c), "2026-12-31T21:00:00")

        // Casos que quebravam hoje
        assertTrue(falaDeHora("entregar depois da meia-noite", pizzaria))
        assertTrue(falaDeHora("entregar à meia-noite", pizzaria))
        assertTrue(falaDeOutraHora("entrega depois da meia-noite?", pizzaria))
        assertTrue(perguntaDeHorario("entrega depois da meia-noite?", pizzaria))
        val resp = respostaDaCasa("entrega depois da meia-noite?", pizzaria)
        assertNotNull(resp)
        assertTrue("esperava 'até as 2h' em:\n$resp", "até as 2h" in resp!!)

        val naObs = noResumo(marmita()).apply { quando = "2026-12-31T21:10:00" }.faz("Escrever uma observação")
        naObs.diz("entregar depois da meia-noite")
        assertTrue(naObs.avisos, TextosDaCasa.ANOTEI_SEM_HORA in naObs.avisos)
        assertEquals("entregar depois da meia-noite", naObs.p.observacao)

        // Pelo menos 3 casos parecidos que NÃO podem mudar
        // 1) "Entregar até o portão" não é hora nem horário da casa
        assertFalse(falaDeHora("entregar até o portão", pizzaria))
        assertFalse(falaDeOutraHora("entregar ate o portao", pizzaria))
        assertFalse(perguntaDeHorario("entregar ate o portao", pizzaria))
        val obsPortao = noResumo(marmita()).apply { quando = "2026-12-31T21:10:00" }.faz("Escrever uma observação")
        obsPortao.diz("entregar até o portão")
        assertEquals("entregar até o portão", obsPortao.p.observacao)
        assertFalse(obsPortao.avisos, TextosDaCasa.ANOTEI_SEM_HORA in obsPortao.avisos)

        // 2) "Entregar depois da ponte" (lugar, não tempo) não vira horário
        assertFalse(perguntaDeHorario("entregar depois da ponte", pizzaria))
        assertFalse(falaDeOutraHora("entregar depois da ponte", pizzaria))

        // 3) Pergunta comum de horário continua sem OUTRA_HORA
        assertFalse(falaDeOutraHora("que horas abre amanha?", pizzaria))
        assertFalse(falaDeOutraHora("voces abrem amanha?", pizzaria))

        // 4) Pergunta de bairro não vira horário
        assertFalse(perguntaDeHorario("voces entregam no Centro?", pizzaria))
    }

    /** Fração é quantidade: só vira data sozinha ou seguida de hora. */
    @Test fun fracaoDepoisDeParaNaoEData() {
        for (frase in listOf(
            "talher para 2/3 pessoas", "sem pimenta para 2/3 crianças", "vou buscar em 1/2 hora", "entregar em 1/2 hora", "quero que corte em 2/3 partes",
            "para 1/2 pantaneira e 1/2 calabresa", "pra 1/2 quatro queijos", "para 1/2 e 1/2", "para 1/2 bem assada", "entregar na torre 01/02",
            "bom dia 1/2 calabresa e 1/2 frango", "bom dia, 2/3 marmitas", "entregar ao meio-dia 1/2 calabresa",
        )) assertFalse(frase, falaDeOutroDia(frase))
        for (frase in listOf(
            "entregar dia 4/1 no almoço", "entregar dia 2/2 no almoço", "quero pro dia 3/4 na hora do almoço", "entregar dia 4/1 ao meio-dia", "entregar dia 4/1",
            "para 4/1 no almoço", "entregar em 2/1 no jantar",
        )) assertTrue(frase, falaDeOutroDia(frase))
        for (frase in listOf("para 4/1", "para 4/1 as 12h", "entregar em 2/1 de manhã", "entregar em 1/1 por favor", "para 04/01")) assertTrue(frase, falaDeOutroDia(frase))
    }

    @Test fun diaPrimeiroEOutroDiaECostumeNaoRecebeAVolta() {
        val c = marmita()
        assertTrue(TextosDaCasa.OUTRO_DIA in respostaDaCasa("voces abrem dia primeiro?", loja(c, turnosMarmitaSegASex(c), "2026-12-31T12:00:00"))!!)
    }

    /** A hora da entrega dentro de uma compra ou do pedido já feito não é pergunta do horário da casa. */
    @Test fun horaDaEntregaNaoTiraACompraNemRespondePeloPedidoDele() {
        val c = marmita()
        val aberta = loja(c, turnosMarmitaSegASex(c), "2026-12-31T11:30:00")
        for (frase in listOf("quero 2 marmitas, entregar ate 12h", "quero uma marmita entregue depois das 12h", "quero 2 marmitas, entregar ate meio dia")) {
            assertTrue("devia comprar: '$frase'", pedidoEmFrase(frase, aberta))
        }
        for (frase in listOf("vao entregar ate as 13h?", "entrega ate 12h30?")) {
            assertFalse("com o pedido feito, é da casa: '$frase'", respondidaPorInteiro(frase, aberta))
        }
    }

    // Item 5: Pausa antes da meia-noite voltando no mesmo dia da casa sai sem "amanhã"
    @Test fun item5PausaAntesDaMeiaNoiteNoMesmoDiaDaCasaSaiSemAmanha() {
        val c = pizza()
        val turnos = turnosPizzaMadrugada(c)

        // Caso que quebrava hoje: 23h45 -> volta às 0h10 (mesmo diaDaCasa = 2026-12-31)
        val pausada = loja(c, turnos, "2026-12-31T23:45:00", CasaAgora(pausa = Pausa.Ate(hora("2027-01-01T00:10:00"))))
        assertEquals(
            "Demos uma pausa nos pedidos. Voltamos às 0h10.",
            Estilo.semEnfeite(TextosDaCasa.fechada(pausada, guardado = false)),
        )

        // Pelo menos 3 casos parecidos que NÃO podem mudar:
        // 1) Pausa antes da meia-noite voltando antes da meia-noite (mesmo dia civil)
        val pausaMesmaNoite = loja(c, turnos, "2026-12-31T20:00:00", CasaAgora(pausa = Pausa.Ate(hora("2026-12-31T20:30:00"))))
        assertEquals(
            "Demos uma pausa nos pedidos. Voltamos às 20h30.",
            Estilo.semEnfeite(TextosDaCasa.fechada(pausaMesmaNoite, guardado = false)),
        )

        // 2) Pausa depois da meia-noite no mesmo turno da madrugada (0h30 -> 1h)
        val pausaMadrugada = loja(c, turnos, "2027-01-01T00:30:00", CasaAgora(pausa = Pausa.Ate(hora("2027-01-01T01:00:00"))))
        assertEquals(
            "Demos uma pausa nos pedidos. Voltamos às 1h.",
            Estilo.semEnfeite(TextosDaCasa.fechada(pausaMadrugada, guardado = false)),
        )

        // 3) Pausa que ultrapassa o fim do turno (2h) e só volta amanhã às 18h (outro diaDaCasa) mantém "amanhã"
        val pausaProOutroDia = loja(c, turnos, "2026-12-31T23:45:00", CasaAgora(pausa = Pausa.Ate(hora("2027-01-01T03:00:00"))))
        assertEquals(
            "Demos uma pausa nos pedidos. Voltamos amanhã às 18h.",
            Estilo.semEnfeite(TextosDaCasa.fechada(pausaProOutroDia, guardado = false)),
        )

        // 4) Pausa sem hora marcada continua "Voltamos em breve."
        val pausaIndefinida = loja(c, turnos, "2026-12-31T23:45:00", CasaAgora(pausa = Pausa.AteEuVoltar))
        assertEquals(
            "Demos uma pausa nos pedidos. Voltamos em breve.",
            Estilo.semEnfeite(TextosDaCasa.fechada(pausaIndefinida, guardado = false)),
        )
    }

    // Item 6: Fechada com volta marcada responde a volta dentro do período fechado e OUTRO_DIA depois dele
    @Test fun item6FechadaComVoltaMarcadaRespondeVoltaDentroDoPeriodoEDepoisOutroDia() {
        val c = marmita()
        val turnos = turnosMarmitaSegASex(c)
        val fechadaAteDia3 = loja(c, turnos, "2027-01-01T10:00:00", CasaAgora(fechada = Acabou(LocalDate.of(2027, 1, 3))))

        // Casos que quebravam hoje: perguntas dentro do período fechado (02/01 e 03/01)
        for (pergunta in listOf("voces abrem amanha?", "voces abrem 02/01?", "voces abrem sabado?", "voces abrem dia 3?")) {
            val resp = respostaDaCasa(pergunta, fechadaAteDia3)
            assertNotNull("esperava resposta para '$pergunta'", resp)
            assertTrue("'$pergunta' deveria informar volta em 04/01: $resp", "segunda-feira, 04/01, a partir das 11h" in resp!!)
            assertFalse("'$pergunta' não deveria mandar falar com a casa: $resp", TextosDaCasa.OUTRO_DIA in resp)
        }

        // Pelo menos 3 casos parecidos que NÃO podem mudar:
        // 1) Depois do período fechado continua OUTRO_DIA
        for (depois in listOf("voces abrem dia 10?", "voces abrem 10/01?", "voces abrem quinta?", "voces abrem segunda?")) {
            val resp = respostaDaCasa(depois, fechadaAteDia3)
            assertEquals("esperava OUTRO_DIA para '$depois'", TextosDaCasa.OUTRO_DIA, resp)
        }

        // 2) Feriado sem data continua OUTRO_DIA
        assertEquals(TextosDaCasa.OUTRO_DIA, respostaDaCasa("voces abrem no feriado?", fechadaAteDia3))

        // 3) Casa fechada "até eu abrir" (sem volta marcada) continua OUTRO_DIA
        val fechadaSemVolta = loja(c, turnos, "2027-01-01T10:00:00", CasaAgora(fechada = Acabou(null)))
        assertEquals(TextosDaCasa.OUTRO_DIA, respostaDaCasa("voces abrem amanha?", fechadaSemVolta))

        // 4) Casa aberta normalmente continua horário de hoje + OUTRO_DIA
        val aberta = loja(c, turnos, "2026-12-31T12:00:00")
        val respAberta = respostaDaCasa("voces abrem amanha?", aberta)
        assertNotNull(respAberta)
        assertTrue(respAberta!!, "até as 14h" in respAberta && TextosDaCasa.OUTRO_DIA in respAberta)
    }

    @Test fun item6ViradaDeAnoEm31DeDezembroCalculaDatasDeJaneiroCorretamente() {
        val c = marmita()
        val turnos = turnosMarmitaSegASex(c)
        val fechada31 = loja(c, turnos, "2026-12-31T15:00:00", CasaAgora(fechada = Acabou(LocalDate.of(2027, 1, 3))))

        for (dentro in listOf("voces abrem amanha?", "voces abrem 01/01?", "voces abrem dia 2?")) {
            val resp = respostaDaCasa(dentro, fechada31)
            assertNotNull(resp)
            assertTrue("'$dentro' deveria trazer volta em 04/01: $resp", "segunda-feira, 04/01, a partir das 11h" in resp!!)
            assertFalse(TextosDaCasa.OUTRO_DIA in resp)
        }
        for (fora in listOf("voces abrem 04/01?", "voces abrem 10/01?", "voces abrem dia 10?")) {
            assertEquals(TextosDaCasa.OUTRO_DIA, respostaDaCasa(fora, fechada31))
        }
    }

    // Regra acima de todas: alergia, saúde e restrição preservadas com as novas regras
    @Test fun alergiaESaudePreservadasComDatasCeiaReveillonEMeiaNoite() {
        val c = pizza()
        assertTrue(ALERGIA_DITA.containsMatchIn("sou alergico a camarao, entrega 01/01?"))
        assertTrue(ALERGIA_DITA.containsMatchIn("tenho intolerancia a lactose, quero pra ceia"))
        assertTrue(falaDeRestricao("nao posso comer amendoim, entregar depois da meia-noite", c))
        assertTrue(passouMal("passei mal com queijo, e pro reveillon"))
    }
}

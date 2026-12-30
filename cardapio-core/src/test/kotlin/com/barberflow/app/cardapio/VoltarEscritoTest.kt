package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "voltar" escrito nas telas digitadas (com instrução exata) e nas três telas que passam a aceitá-lo sem texto novo. */
class VoltarEscritoTest {

    // ---- Textos exatos nas telas de resposta digitada

    @Test fun textosDasTelasDigitadasEnsinamVoltar() {
        // Quantas unidades (1 item sem contagem de peças)
        val um = Conversa(esfirras()).comeca().escolhe("Carne")
        assertEquals(Tela.QUANTAS, um.m.tela)
        assertEquals("🥟 *Carne: quantas unidades?*\n\nMande um número de 1 a $QUANTIDADE_MAXIMA, ou *voltar*.\n\n*0*  Menu principal", um.texto)

        // Quantas vezes (1 item cujo nome já conta peças)
        val sushi = esfirras().item("carne") { it.copy(nome = "Sushi, 4 unidades", precoCents = 1_800) }
        val porcao = Conversa(sushi).comeca().escolhe("Sushi")
        assertEquals(Tela.QUANTAS, porcao.m.tela)
        assertEquals(
            "🥟 *Sushi, 4 unidades: quantas vezes?*\n\nCada vez é: *Sushi, 4 unidades*, R$ 18,00.\nMande um número de 1 a $QUANTIDADE_MAXIMA, ou *voltar*.\n\n*0*  Menu principal",
            porcao.texto,
        )

        // Mudar quantidade pelo carrinho (usa a mesma função quantasDe)
        val mudar = Conversa(marmita()).comeca().escolhe("Marmita").escolhe("M,").escolhe("Frango").diz("1 2 4").escolhe("Mudar quantidade")
        assertEquals(Tela.QUANTIDADE, mudar.m.tela)
        assertEquals("🍱 *Marmita M: quantas unidades?*\n\nMande um número de 1 a $QUANTIDADE_MAXIMA, ou *voltar*.\n\n*0*  Menu principal", mudar.texto)

        // Quantas de cada (2+ itens)
        val varios = Conversa(esfirras()).comeca().escolhe("Carne", "Queijo")
        assertEquals(Tela.QUANTAS, varios.m.tela)
        assertEquals("🥟 *Quantas de cada, nesta ordem?*\n\nCarne, Queijo\n\nExemplo: 3 2. Ou mande *voltar*.\n\n*0*  Menu principal", varios.texto)

        // Troco
        val troco = marmitaPronta().faz("Finalizar", "Retirar", "Dinheiro, com")
        assertEquals(Parte.TROCO, troco.parte)
        assertEquals("💵 *Troco para quanto?*\n\n*Total: R$ 22,00*\n\nExemplo: 100. Ou mande *voltar*.", troco.texto)

        // Endereço (normal, com localização, outro bairro e outro bairro com localização)
        val end = marmitaPronta().faz("Finalizar", "Entregar", "Centro")
        assertEquals(Parte.ENDERECO, end.parte)
        assertEquals("🏠 *Rua, número e um ponto de referência?*\n\nOu mande *voltar*.", end.texto)

        val loc = marmitaPronta().localiza().faz("Finalizar", "Entregar", "Centro")
        assertEquals(Parte.ENDERECO, loc.parte)
        assertEquals("🏠 *Qual é o número e um ponto de referência?*\n\nOu mande *voltar*.", loc.texto)

        val outro = marmitaPronta().casa { it.copy(bairros = listOf(Bairro(OUTRO_BAIRRO, "Outro bairro", 900))) }.faz("Finalizar", "Entregar", "Outro bairro")
        assertEquals(Parte.ENDERECO, outro.parte)
        assertEquals("🏠 *Rua, número, bairro e um ponto de referência?*\n\nOu mande *voltar*.", outro.texto)

        val outroLoc = marmitaPronta().casa { it.copy(bairros = listOf(Bairro(OUTRO_BAIRRO, "Outro bairro", 900))) }.localiza().faz("Finalizar", "Entregar", "Outro bairro")
        assertEquals(Parte.ENDERECO, outroLoc.parte)
        assertEquals("🏠 *Qual é o bairro, o número e um ponto de referência?*\n\nOu mande *voltar*.", outroLoc.texto)

        // As três telas que só passam a aceitar a palavra não ganham texto novo, e tela sem volta não ensina voltar.
        assertFalse("carrinho não escreve voltar", marmitaPronta().texto.contains("voltar", ignoreCase = true))
        assertFalse("confira o endereço não escreve voltar", end.diz("Rua das Flores, 120").texto.contains("voltar", ignoreCase = true))
        assertFalse("resumo não escreve voltar", noResumo().texto.contains("voltar", ignoreCase = true))
        assertFalse("lista única sem volta não ensina voltar", Conversa(esfirras()).comeca().texto.contains("voltar", ignoreCase = true))
    }

    // ---- Carrinho, Confira o endereço e Resumo aceitando "voltar" / "volta"

    @Test fun voltarNoCarrinhoAbreOCardapioTrataCheioENuncaTiraItem() {
        for (palavra in listOf("voltar", "volta", "Voltar!")) {
            val c = marmitaPronta()
            val antes = c.p.montagem.carrinho
            c.diz(palavra)
            assertEquals(palavra, Parte.MONTANDO, c.parte)
            assertEquals(palavra, Tela.ITENS, c.p.montagem.tela)
            assertEquals(palavra, "O que mais?", c.falar.fala.titulo)
            assertTrue("$palavra: tela nova sai refeita", c.falar.refeita)
            assertTrue("$palavra: não conta como erro", c.falar.entendeu)
            assertEquals("$palavra: carrinho intacto", antes, c.p.montagem.carrinho)
        }

        // Carrinho cheio segue o mesmo caminho de "Pedir mais": avisa limite e não perde linha.
        val c = marmitaPronta()
        val linha = c.p.montagem.carrinho.single()
        c.p = c.p.copy(montagem = c.p.montagem.copy(carrinho = List(MAX_LINHAS) { linha }))
        val cheio = c.p.montagem.carrinho
        c.diz("voltar")
        assertEquals(Tela.CARRINHO, c.p.montagem.tela)
        assertEquals(Avisos.CHEIO, c.avisos)
        assertTrue(c.falar.refeita)
        assertTrue(c.falar.entendeu)
        assertEquals(cheio, c.p.montagem.carrinho)
    }

    @Test fun voltarNoConfiraOEnderecoVoltaADigitarORua() {
        for (palavra in listOf("voltar", "volta", "Voltar!")) {
            val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120")
            val carrinhoAntes = c.p.montagem.carrinho
            assertEquals(Parte.CONFERE_ENDERECO, c.parte)

            c.diz(palavra)
            assertEquals(palavra, Parte.ENDERECO, c.parte)
            assertNull(palavra, c.p.endereco)
            assertEquals(palavra, "centro", c.p.bairroId)
            assertTrue("$palavra: tela nova sai refeita", c.falar.refeita)
            assertTrue("$palavra: não conta como erro", c.falar.entendeu)
            assertEquals(palavra, carrinhoAntes, c.p.montagem.carrinho)

            // Digita o endereço corrigido e conclui o pedido.
            val f = c.diz("Rua Nova, 45").faz("Está certo", "Pix", "Confirmar").fechado
            assertEquals("Rua Nova, 45", f.endereco)
            assertEquals(carrinhoAntes, f.linhas)
        }
    }

    @Test fun voltarNoResumoVaiAoPagamentoMantendoObservacaoECarrinho() {
        for (palavra in listOf("voltar", "volta")) {
            val c = noResumo().faz("Escrever").diz("sem talher")
            val carrinhoAntes = c.p.montagem.carrinho
            assertEquals(Parte.RESUMO, c.parte)
            assertEquals("sem talher", c.p.observacao)

            c.diz(palavra)
            assertEquals(palavra, Parte.PAGAMENTO, c.parte)
            assertEquals(palavra, "Como vai pagar?", c.falar.fala.titulo)
            assertTrue("$palavra: tela nova sai refeita", c.falar.refeita)
            assertTrue("$palavra: não conta como erro", c.falar.entendeu)
            assertEquals(palavra, "sem talher", c.p.observacao)
            assertEquals(palavra, carrinhoAntes, c.p.montagem.carrinho)

            val f = c.faz("Cartão", "Confirmar").fechado
            assertEquals(Pagamento.CARTAO, f.pagamento)
            assertEquals("sem talher", f.observacao)
            assertEquals(carrinhoAntes, f.linhas)
        }

        // Casa só com dinheiro ainda tem pergunta de pagamento (com ou sem troco).
        val soDinheiro = marmitaPronta().casa { it.copy(pagamentos = setOf(Pagamento.DINHEIRO)) }.faz("Finalizar", "Retirar", "Dinheiro, sem")
        assertEquals(Parte.RESUMO, soDinheiro.parte)
        soDinheiro.diz("voltar")
        assertEquals(Parte.PAGAMENTO, soDinheiro.parte)
        assertTrue(soDinheiro.falar.refeita)
        assertTrue(soDinheiro.falar.entendeu)
    }

    // ---- Casa com um pagamento só

    @Test fun casaComUmPagamentoSoVoltaAPerguntaAnteriorQueExistir() {
        for (unico in listOf(Pagamento.PIX, Pagamento.CARTAO)) {
            // 1) Entrega: pula pagamento e vai a "Confira o endereço"
            val entrega = marmitaPronta().casa { it.copy(pagamentos = setOf(unico)) }
                .faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Escrever").diz("portão azul")
            val carrinhoEnt = entrega.p.montagem.carrinho
            assertEquals("$unico entrega", Parte.RESUMO, entrega.parte)
            entrega.diz("voltar")
            assertEquals("$unico entrega", Parte.CONFERE_ENDERECO, entrega.parte)
            assertTrue("$unico entrega refeita", entrega.falar.refeita)
            assertTrue("$unico entrega entendeu", entrega.falar.entendeu)
            assertEquals("portão azul", entrega.p.observacao)
            assertEquals(carrinhoEnt, entrega.p.montagem.carrinho)

            // 2) Retirada (casa com entrega e retirada): vai a "Como quer receber?"
            val retirada = marmitaPronta().casa { it.copy(pagamentos = setOf(unico)) }
                .faz("Finalizar", "Retirar", "Escrever").diz("sem talher")
            val carrinhoRet = retirada.p.montagem.carrinho
            assertEquals("$unico retirada", Parte.RESUMO, retirada.parte)
            retirada.diz("voltar")
            assertEquals("$unico retirada", Parte.RECEBER, retirada.parte)
            assertTrue("$unico retirada refeita", retirada.falar.refeita)
            assertTrue("$unico retirada entendeu", retirada.falar.entendeu)
            assertEquals("sem talher", retirada.p.observacao)
            assertEquals(carrinhoRet, retirada.p.montagem.carrinho)

            // 3) Só retirada (sem nenhuma pergunta anterior): vai ao carrinho mantendo observação e itens
            val soRetira = marmitaPronta().casa { it.copy(entrega = null, pagamentos = setOf(unico)) }
                .faz("Finalizar", "Escrever").diz("embalar separado")
            val carrinhoSo = soRetira.p.montagem.carrinho
            assertEquals("$unico só retirada", Parte.RESUMO, soRetira.parte)
            soRetira.diz("voltar")
            assertEquals("$unico só retirada", Parte.MONTANDO, soRetira.parte)
            assertEquals("$unico só retirada", Tela.CARRINHO, soRetira.p.montagem.tela)
            assertTrue("$unico só retirada refeita", soRetira.falar.refeita)
            assertTrue("$unico só retirada entendeu", soRetira.falar.entendeu)
            assertEquals("embalar separado", soRetira.p.observacao)
            assertEquals(carrinhoSo, soRetira.p.montagem.carrinho)
            soRetira.faz("Finalizar")
            assertEquals(Parte.RESUMO, soRetira.parte)
            assertEquals("embalar separado", soRetira.p.observacao)
        }
    }

    // ---- Casa com um bairro só: volta do resumo até "Como quer receber?", troca por retirada e refaz o total

    @Test fun casaComUmBairroSoVoltaAteComoQuerReceberETrocaPorRetiradaRefazendoOTotal() {
        val c = marmitaPronta().casa { it.copy(bairros = it.bairros.take(1)) }
            .faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Pix", "Escrever").diz("mandar talher")
        val carrinhoAntes = c.p.montagem.carrinho
        assertEquals(Parte.RESUMO, c.parte)
        assertEquals(Visto(500L, 2_700L), c.p.visto)

        // Volta degrau por degrau só escrevendo "voltar" / "volta"
        c.diz("voltar"); assertEquals(Parte.PAGAMENTO, c.parte); assertTrue(c.falar.refeita); assertTrue(c.falar.entendeu)
        c.diz("volta"); assertEquals(Parte.CONFERE_ENDERECO, c.parte); assertTrue(c.falar.refeita); assertTrue(c.falar.entendeu)
        c.diz("voltar"); assertEquals(Parte.ENDERECO, c.parte); assertTrue(c.falar.refeita); assertTrue(c.falar.entendeu)
        c.diz("voltar"); assertEquals(Parte.RECEBER, c.parte); assertEquals("Como quer receber?", c.falar.fala.titulo); assertTrue(c.falar.refeita); assertTrue(c.falar.entendeu)

        // Troca por retirada e conclui: taxa some, total cai de R$ 27,00 para R$ 22,00, observação e carrinho intactos.
        c.faz("Retirar", "Pix")
        assertEquals(Parte.RESUMO, c.parte)
        assertEquals(Visto(0L, 2_200L), c.p.visto)
        assertTrue(c.texto, "*Total: R$ 22,00*" in c.texto)
        assertFalse(c.texto, "R$ 27,00" in c.texto)
        assertTrue(c.texto, "Observação: mandar talher" in c.texto)
        assertEquals(carrinhoAntes, c.p.montagem.carrinho)

        val f = c.diz("1").fechado
        assertEquals(Recebimento.RETIRADA, f.recebimento)
        assertEquals(0L, f.taxaCents)
        assertEquals(2_200L, f.totalCents)
        assertNull(f.bairro)
        assertNull(f.endereco)
        assertEquals("mandar talher", f.observacao)
        assertEquals(carrinhoAntes, f.linhas)

        // Mesmo caminho com 1 bairro só E 1 pagamento só (Pix): pula pagamento na ida e na volta.
        val soPix = marmitaPronta().casa { it.copy(bairros = it.bairros.take(1), pagamentos = setOf(Pagamento.PIX)) }
            .faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Escrever").diz("sem guardanapo")
        assertEquals(Visto(500L, 2_700L), soPix.p.visto)
        soPix.diz("voltar"); assertEquals(Parte.CONFERE_ENDERECO, soPix.parte); assertTrue(soPix.falar.refeita)
        soPix.diz("voltar"); assertEquals(Parte.ENDERECO, soPix.parte); assertTrue(soPix.falar.refeita)
        soPix.diz("voltar"); assertEquals(Parte.RECEBER, soPix.parte); assertTrue(soPix.falar.refeita)
        soPix.faz("Retirar")
        assertEquals(Parte.RESUMO, soPix.parte)
        assertEquals(Visto(0L, 2_200L), soPix.p.visto)
        assertEquals("", soPix.avisos)
        assertEquals("sem guardanapo", soPix.p.observacao)
        assertEquals(2_200L, soPix.diz("1").fechado.totalCents)
    }

    // ---- Segurança: "voltar" + "1" no resumo nunca confirma, e 3 "voltar" seguidos no carrinho não chamam a casa

    @Test fun voltarELogoUmNoResumoNaoConfirmaOPedido() {
        val cenarios = listOf(
            "vários pagamentos" to noResumo(),
            "só Pix com entrega" to marmitaPronta().casa { it.copy(pagamentos = setOf(Pagamento.PIX)) }
                .faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo"),
            "só Pix com retirada" to marmitaPronta().casa { it.copy(pagamentos = setOf(Pagamento.PIX)) }
                .faz("Finalizar", "Retirar"),
            "só Pix e só retirada" to marmitaPronta().casa { it.copy(entrega = null, pagamentos = setOf(Pagamento.PIX)) }
                .faz("Finalizar"),
        )
        for ((nome, c) in cenarios) {
            assertEquals(nome, Parte.RESUMO, c.parte)
            assertFalse("$nome: antes de lido nada responde ao resumo", entende(c.p, "voltar"))

            c.diz("voltar")
            assertTrue("$nome: voltar sai como Falar", c.a is Andamento.Falar)
            assertTrue("$nome: refeita impede 1 a caminho de escolher", c.falar.refeita)
            assertTrue("$nome: não conta como erro", c.falar.entendeu)
            assertFalse("$nome: saiu do resumo", c.parte == Parte.RESUMO)

            c.diz("1")
            assertFalse("$nome: voltar + 1 nunca confirma o pedido", c.a is Andamento.Confirmado)
        }

        // No mesmo lote ("voltar" e "1" juntos no resumo) também não confirma.
        val rajada = noResumo().diz("voltar", "1")
        assertFalse(rajada.a is Andamento.Confirmado)
        assertEquals(Parte.RESUMO, rajada.parte)
    }

    @Test fun tresVoltarSeguidosNoCarrinhoNaoViramPedidoDeAjuda() {
        // 1) Carrinho cheio: três "voltar" seguidos permanecem no carrinho sem nenhum erro (0 de 3 para chamar a casa).
        val cheio = marmitaPronta()
        val linha = cheio.p.montagem.carrinho.single()
        cheio.p = cheio.p.copy(montagem = cheio.p.montagem.copy(carrinho = List(MAX_LINHAS) { linha }))
        repeat(3) { i ->
            cheio.diz("voltar")
            assertEquals("volta ${i + 1}", Tela.CARRINHO, cheio.p.montagem.tela)
            assertTrue("volta ${i + 1}: não é erro", cheio.falar.entendeu)
            assertTrue("volta ${i + 1}: sai refeita", cheio.falar.refeita)
            assertEquals("volta ${i + 1}: mantém os itens", MAX_LINHAS, cheio.p.montagem.carrinho.size)
        }

        // 2) Turno encerrado (sem nada novo à venda): três "voltar" seguidos no carrinho não geram erro.
        val encerrado = Fechando(marmita(), turnos = listOf(Turno("a", "c", 5, 540, 660, 840)))
            .comeca().faz("Marmita", "M,", "Frango", "1 2 4")
        encerrado.quando = "2026-12-25T14:05:00"
        repeat(3) { i ->
            encerrado.diz("voltar")
            assertEquals("encerrado ${i + 1}", Tela.CARRINHO, encerrado.p.montagem.tela)
            assertTrue("encerrado ${i + 1}: não é erro", encerrado.falar.entendeu)
            assertTrue("encerrado ${i + 1}: sai refeita", encerrado.falar.refeita)
            assertEquals(1, encerrado.p.montagem.carrinho.size)
        }

        // 3) Carrinho normal: o 1º "voltar" é aceito (zera erros), então três "voltar" seguidos nunca chegam a 3 erros.
        val normal = marmitaPronta()
        var errosSeguidos = 0
        repeat(3) {
            normal.diz("voltar")
            errosSeguidos = if (normal.falar.entendeu) 0 else errosSeguidos + 1
            assertTrue("nunca atinge 3 erros seguidos: $errosSeguidos", errosSeguidos < 3)
        }
        assertEquals("carrinho intacto", 1, normal.p.montagem.carrinho.size)
    }

    /** Quatro "voltar" seguidos na primeira lista contavam erro e chamavam a casa. */
    @Test fun voltarNaPrimeiraListaNuncaEErro() {
        for (cardapio in listOf(marmita(), esfirras())) {
            val vazio = Conversa(cardapio).comeca(); val primeira = vazio.m.tela
            repeat(5) { vazio.diz("voltar"); assertTrue("$primeira", vazio.passo is Passo.Mostrar); assertEquals(primeira, vazio.m.tela) }
        }
        val c = marmitaPronta(); repeat(6) { c.diz("voltar"); assertTrue((c.a as Andamento.Falar).entendeu); assertEquals(1, c.p.montagem.carrinho.size) }
    }
}

package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Respostas comuns no fechamento do pedido (P82) no núcleo de cardápio. */
class RespostasComunsNoFechamentoTest {
    private val habitualEntrega = Habitual(Recebimento.ENTREGA, Pagamento.PIX, comTroco = false, bairroId = "centro", endereco = "Rua das Flores, 120")

    private fun noConfereEndereco() = marmitaPronta().faz("Fechar", "Entregar", "Centro", "Rua das Flores, 120").also {
        assertEquals(Parte.CONFERE_ENDERECO, it.parte)
    }

    private fun noPagamento(total35: Boolean = false): Fechando {
        val cardapio = if (total35) marmita().opcao("tam.m") { it.copy(precoCents = 3_000) } else marmita()
        return marmitaPronta(cardapio).faz("Fechar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo").also {
            assertEquals(Parte.PAGAMENTO, it.parte)
        }
    }

    private fun noEndereco(ajuste: (LojaNoTurno) -> LojaNoTurno = { it }): Fechando {
        val c = marmitaPronta().casa(ajuste).faz("Fechar")
        return (if (c.parte == Parte.RECEBER) c.faz("Entregar", "Centro") else c.faz("Centro")).also { assertEquals(Parte.ENDERECO, it.parte) }
    }

    private fun noIgual(veioDoRepetir: Boolean, ajuste: (LojaNoTurno) -> LojaNoTurno = { it }): Fechando {
        val linhas = marmitaPronta().p.montagem.carrinho
        val c = Fechando(marmita()).casa(ajuste).apply { habitual = habitualEntrega }
        return (if (veioDoRepetir) c.repete(linhas) else marmitaPronta().casa(ajuste).apply { habitual = habitualEntrega }.faz("Fechar")).also {
            assertEquals(Parte.IGUAL, it.parte)
        }
    }

    // ---- 1. "ok", "blz", "fechou" no resumo

    @Test fun resumoBlzOkBelezaPodeSerFechouEnsinamOUmComoDuvidaENuncaConfirmam() {
        for (fala in listOf("ok", "blz", "beleza", "pode ser", "fechou", "fechado", "tá certo", "tudo certo", "certinho")) {
            assertFalse(fala, confirmaOResumo(fala))
            val c = noResumo().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertEquals(fala, "Para confirmar, mande 1.", c.avisos)
            assertTrue(fala, c.falar.duvida)
            assertFalse(fala, c.falar.entendeu)
            assertEquals(fala, "", c.p.observacao)
        }
        val seq = noResumo().diz("blz").diz("ok").diz("fechou")
        assertEquals(Parte.RESUMO, seq.parte)
        assertTrue(seq.falar.duvida)
        assertEquals("Para confirmar, mande 1.", seq.avisos)
        assertEquals(2_700L, seq.diz("1").fechado.totalCents)
    }

    @Test fun resumoOkComRecadoContinuaSendoRecado() {
        val antes = noResumo()
        val c = antes.diz("ok, sem cebola")
        assertEquals(Parte.RESUMO, c.parte)
        assertFalse(c.falar.duvida)
        assertFalse(c.avisos, "Para confirmar, mande 1." in c.avisos)
        val guardado = guardarAFrase(antes.p, c.falar, listOf("ok, sem cebola"), antes.habitual, antes.loja)
        assertEquals("ok, sem cebola", guardado.pedido.observacao)
    }

    // ---- 2. Conferir o endereço

    @Test fun confereEnderecoAceitaFormasComunsDeConfirmacao() {
        for (fala in listOf("ta certo", "tá certo", "tá certo!", "tudo certo", "ta tudo certo", "tá tudo certo", "está tudo certo", "ok", "Ok.", "blz", "beleza", "isso mesmo", "certinho")) {
            val c = noConfereEndereco().diz(fala)
            assertEquals(fala, Parte.PAGAMENTO, c.parte)
            assertTrue(fala, c.p.enderecoConferido)
            assertTrue(fala, c.falar.entendeu)
        }
    }

    /** "Faltou o número da casa? Mande 2 para corrigir." e ele responde "ok": é "tá, vou corrigir". */
    @Test fun comOEnderecoEmDuvidaOkNaoConfirma() {
        for (rua in listOf("Rua das Flores", "perto da praça")) {
            val tela = marmitaPronta().faz("Fechar", "Entregar", "Centro", rua)
            assertEquals(rua, Parte.CONFERE_ENDERECO, tela.parte)
            for (fala in listOf("ok", "Ok.", "blz", "beleza")) {
                val c = marmitaPronta().faz("Fechar", "Entregar", "Centro", rua).diz(fala)
                assertEquals("$rua | $fala", Parte.CONFERE_ENDERECO, c.parte)
                assertFalse("$rua | $fala", c.p.enderecoConferido)
            }
            for (fala in listOf("1", "sim", "tá certo", "tudo certo")) assertEquals("$rua | $fala", Parte.PAGAMENTO, marmitaPronta().faz("Fechar", "Entregar", "Centro", rua).diz(fala).parte)
        }
    }

    @Test fun confereEnderecoNaoAceitaNegacaoOuCorrecaoComOk() {
        for (fala in listOf("ta certo nao", "tá certo não", "ok mas e o 45", "ok mas é o 45", "certo, casa 45", "ok?", "~ok~")) {
            val c = noConfereEndereco().diz(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertFalse(fala, c.p.enderecoConferido)
            assertFalse(fala, c.falar.entendeu)
        }
    }

    // ---- 3. "nao" em "Igual à última vez?"

    @Test fun naoNoIgualComVoltarVoltaParaOCarrinho() {
        for (fala in listOf("não", "nao", "nao quero", "não quero", "nao, obrigado", "não, obrigada")) {
            val c = noIgual(veioDoRepetir = false).diz(fala)
            assertEquals(fala, Parte.MONTANDO, c.parte)
            assertEquals(fala, Tela.CARRINHO, c.p.montagem.tela)
            assertEquals(fala, 1, c.p.montagem.carrinho.size)
            assertTrue(fala, c.falar.entendeu)
        }
    }

    @Test fun naoNoIgualSemVoltarEnsinaOsNumerosSemContarErro() {
        for (fala in listOf("não", "nao", "nao quero", "não quero", "nao, obrigado", "não, obrigada")) {
            val c = noIgual(veioDoRepetir = true).diz(fala)
            assertEquals(fala, Parte.IGUAL, c.parte)
            assertTrue(fala, c.falar.duvida)
            assertFalse(fala, c.falar.entendeu)
            assertEquals(fala, "Para mudar, mande 2 para entrega, 3 para pagamento ou 4 para o pedido.", c.avisos)
            assertEquals(fala, 1, c.p.montagem.carrinho.size)
        }
        val rRetira = Fechando(marmita()).casa { it.copy(entrega = null) }.apply {
            habitual = Habitual(Recebimento.RETIRADA, Pagamento.PIX, comTroco = false, bairroId = null, endereco = null)
        }.repete(marmitaPronta().p.montagem.carrinho).diz("não")
        assertEquals(Parte.IGUAL, rRetira.parte)
        assertTrue(rRetira.falar.duvida)
        assertEquals("Para mudar, mande 2 para pagamento ou 3 para o pedido.", rRetira.avisos)

        val soPix = Fechando(marmita()).casa { it.copy(pagamentos = setOf(Pagamento.PIX)) }.apply {
            habitual = habitualEntrega
        }.repete(marmitaPronta().p.montagem.carrinho).diz("não quero")
        assertEquals(Parte.IGUAL, soPix.parte)
        assertTrue(soPix.falar.duvida)
        assertEquals("Para mudar, mande 2 para entrega ou 3 para o pedido.", soPix.avisos)
    }

    @Test fun simNoIgualContinuaEscolhendoAOpcaoUm() {
        val c = noIgual(veioDoRepetir = true).diz("sim")
        assertEquals(Parte.RESUMO, c.parte)
        assertEquals(Pagamento.PIX, c.p.pagamento)
    }

    // ---- 4. Pagamento falado (Pix e troco)

    @Test fun pagamentoFaladoNoPixEscolhePix() {
        for (fala in listOf("vou pagar no pix", "vai ser no pix", "vai ser pix", "pago no pix", "quero pagar no pix", "pode ser no pix")) {
            val c = noPagamento().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertEquals(fala, Pagamento.PIX, c.p.pagamento)
            assertTrue(fala, c.falar.entendeu)
        }
    }

    @Test fun pagamentoFaladoNoPixNaoAceitaNegacaoPerguntaOuDivisao() {
        for (fala in listOf("pix nao", "pix não", "aceita pix?", "pode ser no pix?", "metade no pix", "vou pagar no pix e dinheiro", "vou pagar no pix, sem cebola", "~vou pagar no pix~")) {
            val c = noPagamento().diz(fala)
            assertEquals(fala, Parte.PAGAMENTO, c.parte)
            assertNull(fala, c.p.pagamento)
            assertFalse(fala, c.falar.entendeu)
        }
    }

    @Test fun trocoFaladoNoPagamentoVaiAoResumoComValorValidado() {
        val base = noPagamento(total35 = true)
        assertTrue(entende(base.p, "troco pra 50", base.loja))
        for ((fala, esperado) in listOf("troco pra 50" to 5_000L, "dinheiro troco pra 50" to 5_000L, "dinheiro, troco para 100" to 10_000L)) {
            val c = noPagamento(total35 = true).diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertEquals(fala, Pagamento.DINHEIRO, c.p.pagamento)
            assertTrue(fala, c.p.comTroco)
            assertEquals(fala, esperado, c.p.trocoCents)
            assertTrue(fala, c.falar.entendeu)
        }
        val exato = noPagamento(total35 = true).diz("troco pra 35")
        assertEquals(Parte.RESUMO, exato.parte)
        assertEquals(Pagamento.DINHEIRO, exato.p.pagamento)
        assertFalse(exato.p.comTroco)
        assertNull(exato.p.trocoCents)
    }

    @Test fun trocoFaladoNoPagamentoPassaPelasRegrasDeValorInvalidoEAlto() {
        val menor = noPagamento(total35 = true).diz("troco pra 20")
        assertEquals(Parte.TROCO, menor.parte)
        assertFalse(menor.falar.entendeu)
        assertNull(menor.p.trocoCents)
        assertEquals("O total é R$ 35,00, e R$ 20,00 não cobre.", menor.avisos)

        val alto = noPagamento(total35 = true).diz("troco pra 5000")
        assertEquals(Parte.TROCO, alto.parte)
        assertFalse(alto.falar.entendeu)
        assertNull(alto.p.trocoCents)
        assertEquals("Para R$ 5.000,00, o troco seria de R$ 4.965,00. Confira o valor e mande de novo.", alto.avisos)
    }

    @Test fun trocoFaladoNaoAceitaDivisaoOutraFormaRecadoOuCasaSemDinheiro() {
        for (fala in listOf("metade no pix e troco pra 50", "pix e troco pra 50", "troco pra 50, sem cebola", "troco pra 50 e 100", "troco pra 50?", "~troco pra 50~", "com troco para 100")) {
            val c = noPagamento(total35 = true).diz(fala)
            assertEquals(fala, Parte.PAGAMENTO, c.parte)
            assertNull(fala, c.p.pagamento)
            assertNull(fala, c.p.trocoCents)
            assertFalse(fala, c.falar.entendeu)
        }
        val semDinheiro = marmitaPronta().casa { it.copy(pagamentos = setOf(Pagamento.PIX, Pagamento.CARTAO)) }
            .faz("Fechar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo").diz("troco pra 50")
        assertEquals(Parte.PAGAMENTO, semDinheiro.parte)
        assertNull(semDinheiro.p.pagamento)
        assertNull(semDinheiro.p.trocoCents)
    }

    // ---- 5. Pergunta sem "?" no fechamento

    @Test fun ehPerguntaReconheceAsSeisPerguntasSemInterrogacaoComGentileza() {
        for (fala in listOf(
            "quanto tempo demora", "demora muito", "onde voces ficam", "onde fica", "qual o endereco de voces", "voces estao abertos",
            "oi, quanto tempo demora por favor", "bom dia, voces estao abertos hoje", "moca, onde vcs ficam", "qual e o endereco de vcs, obrigado",
        )) assertTrue(fala, ehPergunta(fala))
    }

    @Test fun ehPerguntaNaoRoubaEnderecoNemRecado() {
        for (fala in listOf("onde fica a padaria do ze, casa 3", "demora pra tocar a campainha", "onde era o bar do joao", "uma marmita, demora muito", "moro onde fica a igreja"))
            assertFalse(fala, ehPergunta(fala))
    }

    @Test fun noEnderecoPerguntaSemRespostaProntaNuncaViraEnderecoEEnderecoComMesmasPalavrasContinuaAceito() {
        for (fala in listOf("quanto tempo demora", "demora muito", "onde vocês ficam", "onde fica", "qual o endereço de vocês", "vocês estão abertos", "tem estacionamento?", "a carne é macia?")) {
            val c = noEndereco { it.copy(enderecoDaCasa = "", retirada = null) }.diz(fala)
            assertEquals(fala, Parte.ENDERECO, c.parte)
            assertNull(fala, c.p.endereco)
            assertEquals(fala, TextosDaCasa.NAO_SEI_ENDERECO, c.avisos)
            assertFalse(fala, c.falar.entendeu)
        }
        for (rua in listOf("onde fica a padaria do Zé, casa 3", "demora pra tocar a campainha", "onde era o bar do João", "Rua das Flores, sem número, ok?")) {
            val c = noEndereco().diz(rua)
            assertEquals(rua, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(rua, rua, c.p.endereco)
            assertTrue(rua, c.falar.entendeu)
        }
    }

    // ---- 6. "troca pra dinheiro" no resumo

    @Test fun noResumoTrocarPagamentoOuEnderecoRespondeParaMudarComoDuvidaSemTrocarSozinho() {
        for (fala in listOf("troca pra dinheiro", "muda pra pix", "vou pagar no cartão", "troca o endereço", "errei o endereço")) {
            val antes = noResumo()
            val c = antes.diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertEquals(fala, Pagamento.PIX, c.p.pagamento)
            assertTrue(fala, c.falar.duvida)
            assertFalse(fala, c.falar.entendeu)
            assertEquals(fala, "Para mudar o endereço ou o pagamento, mande 4 no resumo.", c.avisos)
            val depois = guardarAFrase(antes.p, c.falar, listOf(fala), antes.habitual, antes.loja)
            assertEquals(fala, "", depois.pedido.observacao)
            assertTrue(fala, depois.duvida)
        }
        val soRetira = marmitaPronta().casa { it.copy(entrega = null) }.faz("Fechar", "Pix").diz("troca pra dinheiro")
        assertEquals(Parte.RESUMO, soRetira.parte)
        assertTrue(soRetira.falar.duvida)
        assertEquals("Para mudar o pagamento, mande 4 no resumo.", soRetira.avisos)
    }

    @Test fun noResumoMudarPagamentoComSaudeOuComidaContinuaIndoParaOPapel() {
        for (fala in listOf("troca pra dinheiro, sem cebola", "muda pra pix, tenho gastrite", "troca pra dinheiro, bife bem passado", "muda pra pix, minha sogra tem crohn")) {
            val antes = noResumo()
            val c = antes.diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertFalse(fala, c.falar.duvida)
            val guardado = guardarAFrase(antes.p, c.falar, listOf(fala), antes.habitual, antes.loja)
            assertTrue("$fala -> ${guardado.pedido.observacao}", fala in guardado.pedido.observacao)
        }
    }
}

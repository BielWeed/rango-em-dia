package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regras de risco alto anotadas no teste-26: saúde/nome, restrição com troco/data, endereço+troco, resumo reconferido e falsos positivos. */
class SaudeAnotados26Test {

    // ---- 1. Saúde/alergia: CONDICAO, fermento, ALGUEM_TEM e nome

    @Test fun condicoesReaisAnotadasEFermentoSobRestricao() {
        for (fala in listOf(
            "minha sogra tem crohn",
            "tenho crohn, nada de verdura crua",
            "tenho gastrite",
            "minha esposa ta com gota",
            "crise de gota",
            "tenho colesterol alto",
            "meu neto tem refluxo",
            "nao posso comer fermento",
            "nao posso fermento",
            "fermento me faz mal",
            "passo mal com fermento",
            "o medico proibiu fermento",
            "fermento me incha",
        )) {
            assertTrue("deve disparar falaDeRestricao: $fala", falaDeRestricao(fala))
        }
        // Sem palavra de restrição, fermento e "gota" de líquido nunca geram falso positivo.
        for (normal in listOf(
            "pao com fermento",
            "quero pao com fermento",
            "bolo com fermento",
            "uma gota de pimenta",
            "nem uma gota de molho",
            "sem gota de oleo",
            "duas gotas de limao",
            "gota de azeite",
        )) {
            assertFalse("não deve disparar falaDeRestricao: $normal", falaDeRestricao(normal))
        }
    }

    @Test fun alguemTemAceitaTaComEEstaCom() {
        for (fala in listOf(
            "minha esposa ta com gota",
            "minha esposa esta com gota",
            "meu filho tava com alergia",
            "minha mae estava com refluxo",
            "minha mae ta com anemia",
            "meu pai estava com enxaqueca",
        )) {
            assertTrue("contaSaudeOuRestricao: $fala", contaSaudeOuRestricao(nomeSimples(fala)))
            assertTrue("contaAlgoAlem: $fala", contaAlgoAlem(fala, marmitaPronta().loja))
        }
        for (naoSaude in listOf(
            "meu pedido ta com erro",
            "meu endereco esta com erro",
            "meu cartao tava com problema",
            "minha rua ta com obra, entrega amanha",
            "meu celular ta com problema, troco pra 50",
            "minha entrega ta com atraso",
        )) {
            assertFalse("não é saúde de alguém: $naoSaude", contaSaudeOuRestricao(nomeSimples(naoSaude)))
        }
    }

    @Test fun objetosComunsComTaComNaoFuramOutroDiaNemTroco() {
        val obra = escrevendo("Pix").diz("minha rua ta com obra, entrega amanha")
        assertEquals(Parte.OBSERVACAO, obra.parte)
        assertEquals("", obra.p.observacao)
        assertTrue(obra.avisos, TextosDaCasa.OUTRA_HORA in obra.avisos)

        val celular = escrevendo("Pix").diz("meu celular ta com problema, troco pra 50")
        assertEquals(Parte.RESUMO, celular.parte)
        assertEquals("", celular.p.observacao)
        assertTrue(celular.avisos, "não tem troco" in celular.avisos)
        assertTrue(celular.avisos, "recado não foi anotado" in celular.avisos)
    }

    @Test fun frasesDeSaudeNuncaPassamPorNome() {
        for (frase in listOf(
            "minha sogra tem crohn",
            "sou alergica a camarao",
            "minha esposa ta com gota",
            "minha esposa tem gota",
            "to no hospital, quero marmita sem sal",
            "to no hospital",
            "tenho gastrite",
            "tenho colesterol alto",
            "meu neto tem refluxo",
            "minha mae ta com anemia",
            "sou vegana",
            "sem fermento",
            "estou gravida",
            "to internado",
            "estou de dieta",
        )) {
            assertTrue("não pode ser nome: $frase", ehPedidoNoLugarDoNome(frase))
        }
        for (nome in listOf("Ana Paula", "Pedro Leite", "João Pimenta", "Mel", "Sem Hung", "Maria das Dores", "Clara Dias", "Socorro Silva", "Tó")) {
            assertFalse("nome real continua aceito: $nome", ehPedidoNoLugarDoNome(nome))
        }
    }

    // ---- 2. Restrição + troco ou data na observação

    private fun escrevendo(pagar: String = "Pix") = marmitaPronta()
        .faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", pagar)
        .also { if (it.parte == Parte.TROCO) it.diz("50") }
        .faz("Escrever")

    @Test fun restricaoComTrocoNoPixOuCartaoGuardaRestricaoEAvisaTroco() {
        for (pagar in listOf("Pix", "Cartão")) {
            for (fala in listOf(
                "tira a cebola que me da azia, troco pra 50",
                "sem lactose, troco pra 50",
                "tenho gastrite, troco pra 100",
            )) {
                val c = escrevendo(pagar).diz(fala)
                assertEquals("$pagar | $fala", Parte.RESUMO, c.parte)
                assertEquals("$pagar | $fala", "$fala $PAGAMENTO_A_CONFERIR", c.p.observacao)
                assertNull("$pagar | $fala", c.p.trocoCents)
                assertTrue("$pagar | $fala | ${c.avisos}", "não tem troco" in c.avisos)
                assertFalse("$pagar | $fala | ${c.avisos}", "recado não foi anotado" in c.avisos)
            }
        }
    }

    @Test fun restricaoComTrocoAmbiguoOuMenorEmDinheiroGuardaRestricao() {
        val amb = escrevendo("Dinheiro, sem").diz("tira a cebola que me da azia, preciso de troco")
        assertEquals(Parte.RESUMO, amb.parte)
        assertEquals("tira a cebola que me da azia, preciso de troco $PAGAMENTO_A_CONFERIR", amb.p.observacao)
        assertNull(amb.p.trocoCents)
        assertTrue(amb.avisos, "troco" in amb.avisos.lowercase())

        val menor = escrevendo("Dinheiro, sem").diz("tira a cebola que me da azia, troco pra 10")
        assertTrue(menor.p.observacao, "tira a cebola que me da azia" in menor.p.observacao)
        assertNull(menor.p.trocoCents)
        assertTrue(menor.avisos, "não cobre" in menor.avisos)
    }

    @Test fun restricaoComOutroDiaNaObservacaoGuardaRestricaoEAvisaData() {
        for (fala in listOf(
            "tira a cebola que me da azia, entrega amanha",
            "sem lactose, entregar amanha",
            "tenho crohn, entregar na sexta",
        )) {
            val c = escrevendo("Pix").diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertTrue("$fala | ${c.avisos}", TextosDaCasa.OUTRA_HORA in c.avisos)
        }
        // Restrição + outro dia + dinheiro ganha também a marca de pagamento.
        val comPix = escrevendo("Pix").diz("tira a cebola que me da azia, entrega amanha, pago no cartao")
        assertEquals(Parte.RESUMO, comPix.parte)
        assertEquals("tira a cebola que me da azia, entrega amanha, pago no cartao $PAGAMENTO_A_CONFERIR", comPix.p.observacao)
        assertTrue(comPix.avisos, TextosDaCasa.OUTRA_HORA in comPix.avisos)
    }

    // ---- 3. Endereço + troco juntos

    @Test fun enderecoComTrocoAvisaQueTrocoAindaNaoFoiAnotado() {
        fun noEndereco() = marmitaPronta().faz("Finalizar", "Entregar", "Centro")
        for (fala in listOf(
            "Rua das Flores 120, troco pra 50",
            "Rua das Flores, 120, troco para R$ 100",
            "Sete de Setembro, 45, troco pra 100",
            "Rua das Flores 120, preciso de troco",
        )) {
            assertTrue("pareceEndereco: $fala", TelasDoFechamento.pareceEndereco(fala))
            val c = noEndereco().diz(fala)
            assertEquals(fala, Parte.CONFERE_ENDERECO, c.parte)
            assertEquals(fala, fala, c.p.endereco)
            assertEquals(fala, "", c.p.observacao)
            assertTrue("$fala | ${c.texto}", TelasDoFechamento.TROCO_NAO_ANOTADO in c.texto)
            assertEquals(fala, Parte.PAGAMENTO, c.faz("Está certo").parte)
        }
        for (ruaSemTroco in listOf(
            "Rua do Troco, 50",
            "Rua das Flores, 120",
            "Rua das Flores, 120, sem troco",
            "Rua das Flores, 120, não preciso de troco",
            "Rua das Flores, 120, não precisa levar troco",
            "Rua das Flores, 120, nem precisa de troco",
            "Rua das Flores, 120, n preciso de troco",
        )) {
            val c = noEndereco().diz(ruaSemTroco)
            assertEquals(ruaSemTroco, Parte.CONFERE_ENDERECO, c.parte)
            assertFalse("$ruaSemTroco | ${c.texto}", TelasDoFechamento.TROCO_NAO_ANOTADO in c.texto)
        }
    }

    // ---- 4. Resumo repetido reconferido

    @Test fun reexibirNoResumoReconferindoMostraPrecoEDisponibilidadeNovos() {
        // Preço subiu de R$ 22 para R$ 25 (total de R$ 27 para R$ 30): reexibir atualiza na hora.
        val subiu = noResumo().muda { it.opcao("tam.m") { o -> o.copy(precoCents = 2_500) } }.deNovo()
        assertEquals(Parte.RESUMO, subiu.parte)
        assertEquals(3_000L, subiu.p.visto?.totalCents)
        assertTrue(subiu.falar.refeita)
        assertTrue(subiu.avisos, "Marmita M mudou de R$ 22,00 para R$ 25,00." in subiu.avisos)
        assertTrue(subiu.texto, "R$ 30,00" in subiu.texto)
        assertEquals(3_000L, subiu.diz("1").fechado.totalCents)

        // Mistura acabou: reexibir já leva para a troca da mistura.
        val acabou = noResumo().muda { it.acabou("frango") }.deNovo()
        assertEquals(Parte.MONTANDO, acabou.parte)
        assertEquals(Tela.ETAPA, acabou.p.montagem.tela)
        assertTrue(acabou.falar.refeita)
        assertTrue(acabou.avisos, "Frango grelhado" in acabou.avisos)

        // Preço subiu e troco já não cobre: reexibir abre a tela do troco.
        val semTroco = marmitaPronta()
            .faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com", "30")
            .muda { it.opcao("tam.m") { o -> o.copy(precoCents = 2_600) } }
            .deNovo()
        assertEquals(Parte.TROCO, semTroco.parte)
        assertTrue(semTroco.avisos, "não cobre" in semTroco.avisos)

        // Casa em pausa: reexibir mantém o resumo (pausa só para ao confirmar, §4.5).
        val pausada = noResumo().apply { casaAgora = CasaAgora(pausa = Pausa.AteEuVoltar) }.deNovo()
        assertEquals(Parte.RESUMO, pausada.parte)
    }

    @Test fun reexibirComTaxaEPrecoOuEntregaDesligadaEItemAcabadoNaoPerdeTrocoNemAviso() {
        // Taxa sobe R$ 5 -> R$ 8 (22 + 8 = 30 == troco velho!) e item cai R$ 22 -> R$ 20 (total novo = 28 < 30):
        // reconferir ANTES da checagem de troco preserva o troco para R$ 30,00.
        val c = marmitaPronta()
            .faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com", "30")
            .casa { l -> l.copy(bairros = l.bairros.map { if (it.id == "centro") it.copy(taxaCents = 800) else it }) }
            .muda { it.opcao("tam.m") { o -> o.copy(precoCents = 2_000) } }
            .deNovo()
        assertEquals(Parte.RESUMO, c.parte)
        assertEquals(2_800L, c.p.visto?.totalCents)
        assertEquals(3_000L, c.p.trocoCents)
        assertTrue(c.avisos, "Marmita M mudou de R$ 22,00 para R$ 20,00." in c.avisos)
        assertTrue(c.avisos, "Entrega para Centro: R$ 8,00." in c.avisos)

        // Entrega desligada + mistura acabou juntos: ao voltar da troca da mistura, o aviso de entrega desligada não some.
        val d = noResumo()
            .casa { it.copy(entrega = null) }
            .muda { it.acabou("frango") }
            .deNovo()
        assertEquals(Parte.MONTANDO, d.parte)
        assertEquals(Tela.ETAPA, d.p.montagem.tela)
        d.faz("Bife")
        assertEquals(Parte.RESUMO, d.parte)
        assertTrue(d.avisos, "A casa não está entregando agora." in d.avisos)
    }

    // ---- 5. Dois falsos positivos reais

    @Test fun talherParaDoisBarraTresNaoViraData() {
        for (fala in listOf(
            "talher para 2/3",
            "talheres pra 2/3",
            "garfo para 2/3",
            "garfos pra 3/4",
            "colher para 2/3",
            "colheres pra 2/3",
            "prato para 2/3",
            "pratos pra 2/3",
            "copo para 2/3",
            "copos pra 4/5",
            "guardanapo para 2/3",
            "guardanapos pra 2/3",
            "hashi para 2/3",
            "hashis pra 2/3",
            "pessoa para 2/3",
            "pessoas pra 2/3",
            "manda talher para 2/3 por favor",
        )) {
            assertFalse("não é data: $fala", falaDeOutroDia(fala))
            val c = escrevendo("Pix").diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertEquals(fala, fala, c.p.observacao)
            assertEquals(fala, "", c.avisos)
        }
        // Datas reais continuam sendo reconhecidas.
        for (data in listOf("entregar dia 2/3", "entrega para 2/3", "para 2/3 no almoco", "pratos para 28/12", "talher para 02/03")) {
            assertTrue("é data: $data", falaDeOutroDia(data))
        }
    }

    @Test fun metadeComidaECartaoDePresenteNaoGanhamMarcaDePagamento() {
        for (fala in listOf(
            "metade arroz metade feijao",
            "escreve um cartao de feliz aniversario",
            "cartao de presente",
            "manda um cartao de feliz aniversario",
            "escreve no cartao feliz aniversario",
            "coloca um cartao de presente",
        )) {
            assertEquals("não deve marcar pagamento: $fala", fala, paraOPapel(fala))
        }
        for (paga in listOf(
            "metade no pix e metade no dinheiro",
            "pago no cartao",
            "passa o cartao",
            "coloca no cartao",
            "metade agora e metade na entrega",
            "escreve um cartao de aniversario, pago no cartao",
        )) {
            assertEquals("deve marcar pagamento: $paga", "$paga $PAGAMENTO_A_CONFERIR", paraOPapel(paga))
        }
    }

    @Test fun cartaoDeAniversarioERecadoNaObservacaoNaoDivideContaNemZeraTroco() {
        for (fala in listOf(
            "manda um cartao de feliz aniversario",
            "coloca um cartao de recado",
            "escreve um cartao de feliz aniversario",
            "escreve no cartao feliz aniversario",
            "cartao de presente",
            "cartao com mensagem",
            "cartao pra presente",
        )) {
            val noPix = escrevendo("Pix").diz(fala)
            assertEquals(fala, Parte.RESUMO, noPix.parte)
            assertEquals(fala, fala, noPix.p.observacao)
            assertFalse("não divide no Pix: $fala", divideAConta(noPix.p))
            assertFalse("resumo sem pagamento dividido: $fala", "Pagamento dividido" in noPix.texto)

            val noDinheiro = escrevendo("Dinheiro, com").diz(fala)
            assertEquals(fala, Parte.RESUMO, noDinheiro.parte)
            assertEquals(fala, fala, noDinheiro.p.observacao)
            assertFalse("não divide no dinheiro: $fala", divideAConta(noDinheiro.p))
            assertEquals("troco preservado: $fala", 5_000L, noDinheiro.p.trocoDoPedido)
            assertFalse("resumo sem pagamento dividido: $fala", "Pagamento dividido" in noDinheiro.texto)
        }
        val pagaNoCartao = escrevendo("Pix").diz("escreve um cartao de aniversario, pago no cartao")
        assertTrue("segundo cartão é pagamento e divide no Pix", divideAConta(pagaNoCartao.p))
    }
}

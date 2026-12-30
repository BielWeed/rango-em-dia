package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Testes da Caça 77 no núcleo do fechamento: dinheiro na observação, ações em rajada, correção de troco e recados fora do endereço. */
class RajadaEObservacaoFechamentoTest {
    private fun escrevendo(pagar: String = "Pix"): Fechando {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", pagar)
        if (c.parte == Parte.TROCO) c.diz("50")
        return c.faz("Escrever").also { assertEquals(Parte.OBSERVACAO, it.parte) }
    }

    private fun noConfereEndereco(rua: String = "Rua das Flores, 120") =
        marmitaPronta().faz("Finalizar", "Entregar", "Centro", rua).also { assertEquals(Parte.CONFERE_ENDERECO, it.parte) }

    private fun Fechando.guarda(vararg baloes: String): Fechando {
        val antes = p
        diz(*baloes)
        a = guardarAFrase(antes, falar, baloes.toList(), habitual, loja)
        p = a.pedido
        return this
    }

    // ---- 1. "vou pagar no dinheiro" / "em espécie" na Parte.OBSERVACAO e no Parte.RESUMO

    @Test fun vouPagarNoDinheiroOuEspecieNaObservacaoEnsinaAMudarSemVirarRecadoNemDividido() {
        val falas = listOf(
            "vou pagar no dinheiro",
            "vou pagar em dinheiro",
            "pago em dinheiro",
            "quero pagar no dinheiro",
            "eu vou pagar com dinheiro por favor",
            "vou pagar em espécie",
            "pago em especie",
        )
        for (pagar in listOf("Pix", "Cartão")) {
            val esperado = if (pagar == "Pix") Pagamento.PIX else Pagamento.CARTAO
            for (fala in falas) {
                val c = escrevendo(pagar).diz(fala)
                assertEquals("$pagar | $fala", Parte.RESUMO, c.parte)
                assertEquals("$pagar | $fala", esperado, c.p.pagamento)
                assertEquals("$pagar | $fala", "", c.p.observacao)
                assertEquals("$pagar | $fala", "Para mudar o endereço ou o pagamento, mande 4 no resumo.", c.avisos)
                assertFalse("$pagar | $fala", "Pagamento dividido" in c.texto)
            }
        }
        // Quando já está em dinheiro, apenas volta ao resumo sem gravar nem avisar.
        for (fala in listOf("vou pagar no dinheiro", "pago em dinheiro", "vou pagar em espécie")) {
            val c = escrevendo("Dinheiro, sem").diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertEquals(fala, Pagamento.DINHEIRO, c.p.pagamento)
            assertEquals(fala, "", c.p.observacao)
            assertEquals(fala, "", c.avisos)
        }
        // No resumo também orienta como dúvida sem gravar observação.
        for (fala in listOf("vou pagar no dinheiro", "vou pagar em espécie")) {
            val c = noResumo().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte)
            assertTrue(fala, c.falar.duvida)
            assertEquals(fala, "", c.p.observacao)
            assertEquals(fala, "Para mudar o endereço ou o pagamento, mande 4 no resumo.", c.avisos)
        }
    }

    @Test fun contraexemplosComDinheiroContinuamComoDivisaoTrocoOuObservacao() {
        val dividido = escrevendo("Pix").diz("metade no pix e metade no dinheiro")
        assertEquals(Parte.RESUMO, dividido.parte)
        assertEquals("metade no pix e metade no dinheiro", dividido.p.observacao)
        assertTrue(dividido.texto, "Pagamento dividido" in dividido.texto)

        val troco = escrevendo("Dinheiro, sem").diz("troco pra 50")
        assertEquals(Parte.RESUMO, troco.parte)
        assertEquals("", troco.p.observacao)
        assertEquals(5_000L, troco.p.trocoCents)

        val restricao = escrevendo("Pix").diz("sou alérgica, pago em dinheiro")
        assertEquals(Parte.RESUMO, restricao.parte)
        assertEquals("sou alérgica, pago em dinheiro", restricao.p.observacao)

        val recadoComDinheiro = escrevendo("Pix").diz("sem cebola vou pagar em dinheiro")
        assertEquals(Parte.RESUMO, recadoComDinheiro.parte)
        assertEquals("sem cebola vou pagar em dinheiro", recadoComDinheiro.p.observacao)
    }

    // ---- 2. acaoNaObservacao separa ações de pedido, pagamento e troco de continuação do recado

    @Test fun acaoNaObservacaoReconheceAcoesEPreservaContinuacoesEDivisao() {
        val noPix = noResumo().faz("Escrever").diz("sem cebola")
        val noDinheiro = escrevendo("Dinheiro, sem").diz("sem cebola")
        val cardapioComCoca = marmita().comBebidas().let { c ->
            c.copy(itens = c.itens + Item("coca", "bebidas", "Coca-Cola lata", precoCents = 600, ordem = 3))
        }
        val comCoca = marmitaPronta(cardapioComCoca)
            .faz("Pedir mais", "Bebidas", "Coca-Cola", "1", "Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Pix", "Escrever")
            .diz("sem cebola")

        for (fala in listOf(
            "quero mais uma marmita",
            "e quero mais uma marmita",
            "tira a marmita",
            "mudar o pedido",
            "vou pagar no cartão",
            "vou pagar no dinheiro",
            "vou pagar em espécie",
            "muda pra pix",
            "troca pra dinheiro",
            "errei o endereço",
            "troco pra 100",
        )) {
            assertTrue("Pix | $fala", acaoNaObservacao(noPix.p, fala, noPix.loja))
        }
        assertTrue("tira a coca no carrinho", acaoNaObservacao(comCoca.p, "tira a coca", comCoca.loja))
        assertTrue("e tira a coca no carrinho", acaoNaObservacao(comCoca.p, "e tira a coca", comCoca.loja))
        assertTrue("sem troco em dinheiro", acaoNaObservacao(noDinheiro.p, "sem troco", noDinheiro.loja))
        assertTrue("e sem troco em dinheiro", acaoNaObservacao(noDinheiro.p, "e sem troco", noDinheiro.loja))
        assertTrue("troco pra 50 em dinheiro", acaoNaObservacao(noDinheiro.p, "troco pra 50", noDinheiro.loja))

        // Contraexemplos: continuam sendo recado/continuação/divisão.
        for (fala in listOf(
            "e manda talher",
            "sem alface",
            "tira o feijão",
            "tira a coca",
            "entregar às 19h",
            "metade no pix e metade em dinheiro, troco pra 50",
            "muda o pagamento, metade no pix e metade em dinheiro",
            "sem troco",
            "1",
            "sim",
        )) {
            assertFalse("Pix | $fala", acaoNaObservacao(noPix.p, fala, noPix.loja))
        }
        val dividido = escrevendo("Dinheiro, sem").diz("2 no pix e 2 em dinheiro")
        assertFalse("troco depois de dividir continua recado", acaoNaObservacao(dividido.p, "troco pra 100", dividido.loja))
    }

    // ---- 3. Corrigir ou cancelar troco em rajada na Parte.OBSERVACAO

    @Test fun observacaoComSubstituiOuCancelaTrocoPreservandoRecadoDeComida() {
        assertEquals("troco pra 50", observacaoCom("troco pra 100", "troco pra 50"))
        assertEquals("sem troco", observacaoCom("troco pra 100", "sem troco"))
        assertEquals("sem troco", observacaoCom("troco pra 100", "e sem troco"))
        assertEquals("troco pra 50", observacaoCom("sem troco", "troco pra 50"))
        assertEquals("sem cebola, troco pra 50", observacaoCom("sem cebola, troco pra 100", "troco pra 50"))
        assertEquals("sem cebola, sem troco", observacaoCom("sem cebola, troco pra 100", "sem troco"))
        assertEquals("sem cebola, troco pra 50", observacaoCom("sem cebola, sem troco", "troco pra 50"))
        assertEquals("sem cebola, sem troco", observacaoCom("troco pra 100, sem cebola", "sem troco"))
        assertEquals("sem cebola, troco pra 50", observacaoCom("troco pra 100, sem cebola", "troco pra 50"))
        assertEquals("nota de 50", observacaoCom("troco pra 100", "nota de 50"))

        // Recado após troco continua juntando normalmente.
        assertEquals("troco pra 100, sem cebola", observacaoCom("troco pra 100", "sem cebola"))

        // Aplicando o resultado no fechamento em dinheiro: troco correto e recado intacto.
        val trocado = escrevendo("Dinheiro, sem").diz(observacaoCom("sem cebola, troco pra 100", "troco pra 50")!!)
        assertEquals(Parte.RESUMO, trocado.parte)
        assertEquals("sem cebola", trocado.p.observacao)
        assertEquals(5_000L, trocado.p.trocoCents)

        val cancelado = escrevendo("Dinheiro, com").diz(observacaoCom("sem cebola, troco pra 100", "sem troco")!!)
        assertEquals(Parte.RESUMO, cancelado.parte)
        assertEquals("sem cebola", cancelado.p.observacao)
        assertFalse(cancelado.p.comTroco)
        assertNull(cancelado.p.trocoCents)
    }

    // ---- 4. foraDoEndereco e CONFERE_ENDERECO

    @Test fun foraDoEnderecoSeparaRecadoTrocoPagamentoEItemSemQuebrarComplementosReais() {
        val conf = noConfereEndereco("Rua das Flores, 120")
        for (fala in listOf(
            "sem bacon",
            "sem cebola",
            "manda talher",
            "manda 2 garfos",
            "capricha no molho",
            "bife bem passado",
            "troco pra 100",
            "sem troco",
            "muda pra pix",
            "troca pra dinheiro",
            "vou pagar no cartão",
            "vou pagar no dinheiro",
            "metade no pix e metade em dinheiro",
            "quero mais uma marmita",
            "tira a marmita",
            "mudar o pedido",
        )) {
            assertTrue("deveria ser fora do endereço: $fala", foraDoEndereco(conf.p, fala, conf.loja))
        }

        // Complementos reais de endereço NUNCA são barrados.
        for (complemento in listOf(
            "apto 302",
            "ap 302",
            "bloco B",
            "perto da padaria",
            "perto da igreja",
            "casa azul",
            "casa amarela",
            "portão verde",
            "portão azul",
            "fundos",
            "lado da farmácia",
            "CEP 12345-000",
            "38400-000",
            "Centro",
            "pode deixar na portaria?",
            "sem interfone",
            "sem campainha",
            "sem número",
            "3º andar",
            "sobrado branco",
            "120",
            "Camarão",
            "Peixe 12",
        )) {
            assertFalse("complemento real não pode ser barrado: $complemento", foraDoEndereco(conf.p, complemento, conf.loja))
        }

        // Endereço ainda sem número continua aceitando o segundo balão normalmente.
        val semNumero = noConfereEndereco("Rua das Flores")
        assertFalse(foraDoEndereco(semNumero.p, "120", semNumero.loja))
        assertFalse(foraDoEndereco(semNumero.p, "sem bacon", semNumero.loja))
    }

    @Test fun confereEnderecoAvisaTrocoEPagamentoEGuardaRecadoSemSujarEndereco() {
        val troco = noConfereEndereco().guarda("troco pra 100")
        assertEquals(Parte.CONFERE_ENDERECO, troco.parte)
        assertEquals("Rua das Flores, 120", troco.p.endereco)
        assertEquals("", troco.p.observacao)
        assertEquals(TelasDoFechamento.TROCO_NAO_ANOTADO, troco.avisos)
        assertTrue(troco.falar.duvida)
        assertTrue(TextosDaCasa.avisoDaConferencia(troco.falar.fala.avisos))

        val pagamento = noConfereEndereco().guarda("muda pra pix")
        assertEquals(Parte.CONFERE_ENDERECO, pagamento.parte)
        assertEquals("Rua das Flores, 120", pagamento.p.endereco)
        assertEquals("", pagamento.p.observacao)
        assertEquals(TelasDoFechamento.PAGAMENTO_DEPOIS_DO_ENDERECO, pagamento.avisos)
        assertTrue(pagamento.falar.duvida)
        assertTrue(TextosDaCasa.avisoDaConferencia(pagamento.falar.fala.avisos))
        assertTrue(TextosDaCasa.avisoDaConferencia(listOf(TelasDoFechamento.MUDE_PAGAMENTO_NO_RESUMO)))
        assertFalse(TextosDaCasa.avisoDaConferencia(listOf(TextosDaCasa.RECADO_OU_ALERGIA)))
        assertFalse(TextosDaCasa.avisoDaConferencia(emptyList()))

        val cozinha = noConfereEndereco().guarda("sem bacon")
        assertEquals(Parte.CONFERE_ENDERECO, cozinha.parte)
        assertEquals("Rua das Flores, 120", cozinha.p.endereco)
        assertEquals("sem bacon", cozinha.p.observacao)

        val talher = noConfereEndereco().guarda("manda talher")
        assertEquals(Parte.CONFERE_ENDERECO, talher.parte)
        assertEquals("Rua das Flores, 120", talher.p.endereco)
        assertEquals("manda talher", talher.p.observacao)

        val item = noConfereEndereco().guarda("quero mais uma marmita")
        assertEquals(Parte.CONFERE_ENDERECO, item.parte)
        assertEquals("Rua das Flores, 120", item.p.endereco)
        assertEquals("", item.p.observacao)
        assertTrue(item.avisos, TelasDoFechamento.MUDE_NO_RESUMO in item.avisos)
    }
}

package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quem pede a chave antes de confirmar precisa saber que ela vem depois, e o pedido dela nunca vira recado para a cozinha. */
class ChavePixTest {
    private val vemDepois = "A chave Pix vai na próxima mensagem, assim que você confirmar."
    private fun Fechando.pede() = apply { a = chavePix(p, habitual, loja); p = a.pedido }

    @Test fun reconheceOPedidoDaChave() {
        for (fala in PEDEM) assertTrue(fala, pedeAChavePix(fala))
    }

    /** Aqui a frase diz outra coisa, ou outra coisa também: responder só a chave engoliria o resto. */
    @Test fun naoConfundeComOutraChaveNemComOutroAssunto() {
        for (fala in listOf(
            "a chave do portão está com o porteiro", "a chave do portão", "pega a chave na portaria", "deixa a chave com o vizinho", "a chave está embaixo do tapete", "chave do apartamento 12",
            "pix", "no pix", "vou pagar no pix", "quero pagar no pix", "aceita pix?", "tem pix?", "pode ser no pix", "paguei no pix", "já fiz o pix", "mandei o pix", "vou mandar o pix", "posso mandar o pix?",
            "manda a chave pix e tira a cebola", "sem cebola, qual a chave pix?", "a chave tá dando erro", "a chave pix não funciona", "recebi a chave", "a chave chegou",
            "manda meu pix de volta", "manda uma coca", "copia", "", "?", "1", "obrigada", "manda", "qual o valor?",
        )) assertFalse(fala, pedeAChavePix(fala))
    }

    @Test fun noResumoDizComoConfirmarOuComoPassarParaOPix() {
        val pix = noResumo(); val antes = pix.p; pix.pede()
        assertEquals("$vemDepois Para confirmar, mande 1.", pix.avisos); assertEquals(antes, pix.p); assertTrue(pix.falar.entendeu)
        assertTrue("o número é o da tela", pix.texto.contains("\n*1*  ✅ Confirmar pedido\n"))
        for ((opcao, dito) in listOf("Cartão" to "no cartão", "Dinheiro, sem" to "em dinheiro")) {
            val c = marmitaPronta().faz("Finalizar", "Retirar", opcao).pede()
            assertEquals("Este pedido está $dito. Para pagar no Pix, mande 4 e mude o pagamento. $vemDepois", c.avisos)
            assertEquals("Mudar entrega ou pagamento", c.opcoes[3]); assertEquals(Parte.RESUMO, c.parte)
        }
        val soRetira = marmitaPronta().casa { it.copy(entrega = null) }.faz("Finalizar", "Cartão").pede()
        assertEquals("Mudar pagamento", soRetira.opcoes[3]); assertTrue(soRetira.avisos, "mande 4 e mude o pagamento" in soRetira.avisos)
    }

    @Test fun noPagamentoRepeteAPerguntaSemEscolher() {
        val c = marmitaPronta().faz("Finalizar", "Retirar"); val antes = c.p; c.pede()
        assertEquals("A chave Pix vai na próxima mensagem, assim que você confirmar o pedido.", c.avisos); assertEquals(antes, c.p); assertTrue(c.texto, "💳 *Como vai pagar?*" in c.texto)
    }

    @Test fun naObservacaoVoltaAoResumoComORecadoDeAntes() {
        val c = noResumo().faz("Escrever", "sem cebola", "Escrever"); assertEquals(Parte.OBSERVACAO, c.parte); c.pede()
        assertEquals(Parte.RESUMO, c.parte); assertEquals("sem cebola", c.p.observacao); assertEquals("$vemDepois Para confirmar, mande 1.", c.avisos)
    }

    /** Quem tem outro pedido aberto no Pix pede a chave dele: ela vai na linha do pedido dela, e a pergunta de agora volta inteira. */
    @Test fun aChaveDoOutroPedidoVaiJuntoDaPerguntaDeAgora() {
        assertEquals("💳 *Chave Pix do pedido #14:*\n\n12345678901", TextosDaCasa.chaveDoPedido(listOf(14), " 12345678901 "))
        assertEquals("💳 *Chave Pix dos pedidos #14, #15 e #16:*\n\ncasa@exemplo.com", TextosDaCasa.chaveDoPedido(listOf(14, 15, 16), "casa@exemplo.com"))
        val aviso = TextosDaCasa.chaveDoPedido(listOf(14), "12345678901")
        for (partida in listOf(marmitaPronta().faz("Finalizar", "Retirar", "Cartão"), marmitaPronta().faz("Finalizar", "Retirar", "Dinheiro, sem"), marmitaPronta().faz("Finalizar", "Retirar", "Dinheiro, com"))) {
            val parte = partida.parte; val antes = partida.p; val a = chavePix(partida.p, partida.habitual, partida.loja, aviso) as Andamento.Falar
            assertEquals(listOf(aviso), a.fala.avisos); assertEquals(parte, a.pedido.parte); assertEquals("$parte", antes, a.pedido); assertTrue(a.entendeu)
        }
    }

    /** Dois pedidos no Pix: a do outro se pede, porque a mensagem de confirmação dele pode ter uma chave que a casa já trocou. */
    @Test fun aChaveDoPedidoNovoEnsinaAPedirADoOutro() {
        val doNovo = "A chave deste pedido novo vai na próxima mensagem, assim que você confirmar."
        assertEquals("$doNovo Para a chave do pedido #14, mande 0 e depois *chave*.", TextosDaCasa.chaveDoNovo(listOf(14)))
        for (numeros in listOf(listOf(14, 15), listOf(14, 15, 16))) assertEquals("$doNovo Para a chave dos outros pedidos, mande 0 e depois *chave*.", TextosDaCasa.chaveDoNovo(numeros))
    }

    /** "Manda o pix" pode ser "me devolva o Pix": só estas palavras dizem que é a chave da casa. */
    @Test fun sabeQuandoElaFoiDita() {
        for (fala in listOf("chave", "manda a chave", "as chaves pix", "manda o qr code", "manda o qrcode", "tem copia e cola?")) assertTrue(fala, dizChavePix(fala))
        for (fala in listOf("manda o pix", "pode mandar o pix", "qual o pix?", "", "copia")) assertFalse(fala, dizChavePix(fala))
    }

    @Test fun casaSemPixDizQueNaoAceita() {
        val semPix = { l: LojaNoTurno -> l.copy(pagamentos = setOf(Pagamento.CARTAO, Pagamento.DINHEIRO)) }
        for (c in listOf(marmitaPronta().casa(semPix).faz("Finalizar", "Retirar"), marmitaPronta().casa(semPix).faz("Finalizar", "Retirar", "Cartão"))) {
            val parte = c.parte; c.pede(); assertEquals("A casa não está aceitando Pix agora.", c.avisos); assertEquals(parte, c.parte)
        }
        // A casa desligou o Pix com o resumo na mão dele: o aviso sai uma vez, e o pagamento volta a ser perguntado.
        val desligou = noResumo().casa(semPix).pede(); assertEquals("A casa não está aceitando Pix agora.", desligou.avisos); assertEquals(Parte.PAGAMENTO, desligou.parte)
    }

    private companion object {
        val PEDEM = listOf(
            "qual a chave pix?", "manda a chave pix", "qual a chave pra pagar?", "manda a chave", "manda o qr code", "tem pix copia e cola?",
            "chave", "Chave.", "a chave", "chave pix", "qual é a chave?", "me passa a chave por favor", "oi, me manda a chave pix de vocês", "cadê a chave?", "não recebi a chave", "a chave não chegou",
            "qual o pix?", "qual o pix de vocês?", "manda o pix", "me manda o pix pra eu pagar", "passa o pix", "manda a chave pix de novo", "qual a chave do pix da loja", "pix copia e cola", "qrcode",
            "vou pagar agora, qual a chave?", "qual a chave pix pra eu já fazer o pagamento?", "quero a chave pix", "preciso da chave pix", "tem qr code?", "MANDA A CHAVE!!",
        )
    }
}

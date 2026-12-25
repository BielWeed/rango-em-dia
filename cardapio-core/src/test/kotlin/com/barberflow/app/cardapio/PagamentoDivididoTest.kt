package com.barberflow.app.cardapio

import com.barberflow.app.cardapio.Pagamento.CARTAO
import com.barberflow.app.cardapio.Pagamento.DINHEIRO
import com.barberflow.app.cardapio.Pagamento.PIX
import org.junit.Assert.assertEquals
import org.junit.Test

/** Quando o recado divide a conta. As frases são de quem pede para a firma, e a segunda lista é do que NÃO pode virar divisão. */
class PagamentoDivididoTest {
    @Test fun oQueDivideAConta() {
        val ditas = listOf(
            "2 no pix e 2 em dinheiro, troco pra 100" to setOf(PIX, DINHEIRO), "9 no pix e 3 em dinheiro" to setOf(PIX, DINHEIRO), "9 no pix, o resto em dinheiro" to setOf(PIX, DINHEIRO),
            "metade no pix e metade em dinheiro, troco pra 20" to setOf(PIX, DINHEIRO), "Metade eu quero pagar no Pix, metade no cartão" to setOf(PIX, CARTAO),
            "João: pix; Maria: dinheiro, troco pra 50; Pedro: pix" to setOf(PIX, DINHEIRO), "João paga no pix\nMaria paga em dinheiro" to setOf(PIX, DINHEIRO),
            "o Carlos vai passar o dele no débito e eu pago em dinheiro" to setOf(CARTAO, DINHEIRO), "50 reais no pix e o restante no cartao" to setOf(PIX, CARTAO),
            "cada um paga o seu no cartão" to setOf(CARTAO, DINHEIRO), "cada um vai pagar em dinheiro" to setOf(DINHEIRO), "2 no crédito e 1 no débito" to setOf(CARTAO, DINHEIRO),
            "João precisa de troco pra 50" to setOf(DINHEIRO), "a Maria vai querer troco pra 20" to setOf(DINHEIRO), "troco pra 50 pro João" to setOf(DINHEIRO), "sem cebola; o João da Silva precisa de troco" to setOf(DINHEIRO),
            "2 no pix e 2 no cartão ou dinheiro" to setOf(PIX, CARTAO, DINHEIRO), "uma parte no pix" to setOf(PIX, DINHEIRO), "vou pagar 3 marmitas no cartão" to setOf(CARTAO, DINHEIRO),
            "R$ 50,00 no pix e R$ 43,00 em dinheiro" to setOf(PIX, DINHEIRO), "sem cebola na do João, 2 pix 2 dinheiro" to setOf(PIX, DINHEIRO),
        )
        for ((dito, formas) in ditas) assertEquals(dito, formas, pagamentoDividido(dito, DINHEIRO))
        // No Pix, "2 em dinheiro" é outra parte; em dinheiro, não.
        assertEquals(setOf(PIX, DINHEIRO), pagamentoDividido("2 em dinheiro", PIX)); assertEquals(emptySet<Pagamento>(), pagamentoDividido("2 em dinheiro", DINHEIRO))
    }

    @Test fun oQueNaoDivide() {
        for (dito in listOf(
            "sem cebola, troco pra 100", "troco pra 100, sem cebola", "pix ou dinheiro?", "pix ou dinheiro", "no pix ou se não der em dinheiro", "crédito ou débito", "vou pagar no pix", "vou pagar no pix, por favor",
            "metade frango metade carne", "metade frango metade carne, vou pagar no pix", "metade frango metade carne pago no pix", "o resto normal", "o resto normal, pago no pix", "pago no pix e o resto normal",
            "sem cebola e precisa de troco pra 100", "a gente precisa de troco pra 100", "eu preciso de troco", "não precisa de troco", "obrigada precisa de troco pra 100", "bem passado e quero troco pra 50",
            "troco pra 100 pra facilitar", "troco pra 100 em dinheiro", "nota de 50 em dinheiro", "nota de refeição no nome da firma", "cartão de crédito", "vou passar no cartão, no débito",
            "não vou pagar em dinheiro, vai ser no pix", "não tenho dinheiro, pago no cartão", "em vez de pix vou pagar em dinheiro", "muda do pix pro dinheiro", "troca o pix por cartão", "se o pix não cair eu pago em dinheiro",
            "o pix não funcionou, vou pagar em dinheiro", "pago em dinheiro e o troco pode mandar no pix", "escreve no cartão feliz aniversário, já paguei no pix", "mandar cartão de aniversário, paguei no pix",
            "cada um com seu talher, pago no pix", "2 garfos e 2 facas", "João frango, Maria bife", "sou alérgica a camarão", "",
        )) assertEquals(dito, emptySet<Pagamento>(), pagamentoDividido(dito, PIX))
    }

    @Test fun textoEnormeRespondeLogo() {
        val inicio = System.nanoTime()
        for (pedaco in listOf("no pix ", "metade ", "a o de no ", "precisa de troco ", "e ", "2 no pix, ", "pix dinheiro ")) pagamentoDividido(pedaco.repeat(4_000), PIX)
        val ms = (System.nanoTime() - inicio) / 1_000_000; assertEquals("$ms ms", true, ms < 2_000)
    }
}

package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** A hora dita no recado: a de hoje fica anotada com o aviso de que o robô não marca; a de outro dia não fica, porque a cozinha faria hoje. */
class HoraDoRecadoTest {
    private val aviso = "Anotei o recado, mas não marco hora: vale a previsão abaixo. Para combinar, mande *falar com a casa*."
    private val outroDia = "Não anotei esse recado. Por aqui o pedido é para hoje, na hora que aparecer na previsão. Para combinar outra hora ou outro dia, mande *falar com a casa*."
    private fun escreve(fala: String) = noResumo().faz("Escrever").diz(fala)
    private fun anota(fala: String, avisos: String) = escreve(fala).let { assertEquals(fala, Parte.RESUMO, it.parte); assertEquals(fala, fala, it.p.observacao); assertEquals(fala, avisos, it.avisos) }

    @Test fun horaDeHojeFicaInteiraComOAviso() {
        for (fala in listOf(
            "João frango, Maria bife, chegar 12h em ponto", "às 12h", "tem que chegar 12h em ponto", "chegar até 12h", "entregar 12 horas em ponto", "sem cebola e entrega às 20h",
            "pra 12h30, é o horário do almoço da firma", "se der, chega antes das 11:45", "precisa chegar ao meio-dia", "chegar até as 12", "entregar às 12 na portaria", "o portão fecha 12h",
            "pode entregar mais tarde, saio do banho agora", "manda mais tarde um pouco", "chegar 12 em ponto", "traz às 7 da noite", "agendar para as 13h", "são 12 nomes: Ana, Bia, Caio. Almoço às 12hs",
        )) anota(fala, aviso)
    }

    @Test fun outroDiaContinuaRecusado() {
        for (fala in listOf(
            "entregar amanhã às 19h", "é pra amanhã", "quero pra amanhã no almoço", "manda só amanhã", "amanhã às 12h", "amanhã", "amanhã de manhã", "sem cebola, entregar amanhã", "pode trazer depois de amanhã",
            "pra depois de amanhã", "entregar no escritório, amanhã 12h", "entregar amanhã pago no pix", "entregar na segunda às 12h", "entregar sexta-feira 11h30", "chegar no sábado 12h", "entregar dia 28 às 12h",
        )) escreve(fala).let { assertEquals(fala, Parte.OBSERVACAO, it.parte); assertEquals(fala, "", it.p.observacao); assertEquals(fala, outroDia, it.avisos) }
        val c = noResumo().faz("Escrever").diz("sem cebola").faz("Escrever").diz("entregar amanhã às 19h"); assertEquals("o que já havia fica", "sem cebola", c.p.observacao)
    }

    @Test fun oQueNaoEHoraNemOutroDiaFicaSemAviso() {
        for (fala in listOf(
            "entregar no setor de encomendas", "deixar na sala de encomenda", "entregar no portão, a firma paga amanhã", "entregar no portão e a firma paga amanhã", "amanhã eu acerto o resto com vocês", "a firma paga no fim do mês", "bota na conta da firma", "o pagamento fica pra amanhã",
            "vou comer mais tarde, manda bem quente", "entregar as 2 juntas", "a segunda marmita sem cebola", "apto 12, bloco 3", "tira a cebola de todas as 12", "entregar na rua 7 de setembro", "bem passado", "2 com feijão, 3 sem",
        )) anota(fala, "")
    }

    @Test fun oBalaoSeguinteComHoraEntraEOComOutroDiaNao() {
        assertEquals("sem cebola, chegar 12h", observacaoCom("sem cebola", "chegar 12h")); assertNull(observacaoCom("sem cebola", "entregar amanhã")); assertNull(observacaoCom("sem cebola", "é pra amanhã"))
        val c = noResumo().faz("Escrever").diz("sem cebola").faz("Escrever").diz("chegar 12h"); assertEquals("sem cebola; chegar 12h", c.p.observacao); assertEquals(aviso, c.avisos)
        assertFalse("o aviso é da hora em que ele escreve", aviso in c.faz("Escrever").diz("sem talher").avisos)
    }

    /** Dividido, com hora e com nomes: a mensagem de verdade de quem pede para a firma. */
    @Test fun aMensagemDaFirmaInteira() {
        val fala = "João frango, Maria bife sem cebola, 1 no pix e 1 em dinheiro, troco pra 50, chegar 12h em ponto"; val c = escreve(fala)
        assertEquals(fala, c.p.observacao); assertEquals(aviso, c.avisos); assertNull(c.p.trocoCents)
    }
}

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
            "pode entregar mais tarde, saio do banho agora", "manda mais tarde um pouco", "chegar 12 em ponto", "traz às 7 da noite", "às 12", "sem cebola, pras 12", "até as doze", "sete e meia da noite", "uma hora da tarde", "pra mais tarde", "quero mais tarde", "vou buscar mais tarde", "agendar para as 13h", "são 12 nomes: Ana, Bia, Caio. Almoço às 12hs",
        )) anota(fala, aviso)
    }

    @Test fun outroDiaContinuaRecusado() {
        for (fala in listOf(
            // Retirada, pedido direto, frase curta, hora sem "h", com pagamento junto, frase comprida.
            "vou buscar amanhã", "passo aí amanhã pra pegar", "amanhã eu busco", "retiro amanhã", "quero amanhã", "quero receber amanhã", "faz amanhã", "preciso amanhã", "faz pra amanhã por favor", "amanhã por favor", "só amanhã", "hoje não, amanhã",
            "amanhã às 12", "amanhã meio dia", "amanhã no almoço", "pago no pix e quero pra amanhã", "quero pra amanhã e pago no pix", "pago no pix pra amanhã", "amanhã eu busco e pago", "amanhã a firma toda vai almoçar",
            "entregar para a equipe que vai trabalhar no plantão amanhã", "João frango, Maria bife, tudo pra amanhã",
            // Diz como paga, e não quando: o "amanhã" é da comida.
            "amanhã no almoço pago em dinheiro", "deixa pronto amanhã pago no pix", "prepara amanhã que eu pago no pix", "o almoço é amanhã e a firma paga", "é amanhã e já tá pago", "separa amanhã, a firma paga", "amanhã, já tá pago", "deixa pronto amanhã que a firma paga",
            "entregar segunda agora", "entregar na sexta me avisa antes", "entregar segunda bem cedinho", "entregar 28/12", "é pra 28/12/2026", "entregar dia primeiro", "entregar dia 1/2", "entregar no fim de semana", "entregar no natal", "bom dia entregar no natal", "entregar na véspera de natal", "véspera de natal", "pro ano novo", "entregar para o natal", "pago no pix amanhã às 12h", "pago no pix amanhã às 12", "entregar no ano novo", "é pro natal", "entregar depois do ano novo", "deixa pronto, pago no pix e entrega amanhã", "pago no pix e quero amanhã", "deixa pronto que a firma paga no pix amanhã", "pro final de semana", "entregar depois do feriado", "deixa pronto sexta", "prepara sexta",
            // Outro dia sem dizer "amanhã", e sem hora.
            "entregar na sexta", "é pro sábado", "pra segunda-feira no almoço", "entregar dia 28", "semana que vem", "quero pra semana que vem", "entregar semana que vem", "vou buscar domingo", "manda na quinta", "sexta-feira", "é pra próxima terça", "pode ser na sexta?", "pode ser sexta", "pra dia 30",
            "entregar amanhã às 19h", "é pra amanhã", "quero pra amanhã no almoço", "manda só amanhã", "amanhã às 12h", "amanhã", "amanhã de manhã", "sem cebola, entregar amanhã", "pode trazer depois de amanhã",
            "pra depois de amanhã", "entregar no escritório, amanhã 12h", "entregar amanhã pago no pix", "entregar na segunda às 12h", "entregar sexta-feira 11h30", "chegar no sábado 12h", "entregar dia 28 às 12h",
        )) escreve(fala).let { assertEquals(fala, Parte.OBSERVACAO, it.parte); assertEquals(fala, "", it.p.observacao); assertEquals(fala, outroDia, it.avisos) }
        val c = noResumo().faz("Escrever").diz("sem cebola").faz("Escrever").diz("entregar amanhã às 19h"); assertEquals("o que já havia fica", "sem cebola", c.p.observacao)
    }

    @Test fun oQueNaoEHoraNemOutroDiaFicaSemAviso() {
        for (fala in listOf(
            "a de sexta veio fria", "igual sábado passado", "hoje é sexta", "a firma paga sexta", "quero igual de sábado", "manda a mesma de sexta", "entregar hoje, sexta não abrimos", "a firma paga amanhã", "a firma paga amanhã quando entregar", "deixa o pagamento pra amanhã", "a firma paga amanhã no pix", "a firma paga no pix amanhã", "a firma paga no cartão dia 28", "feliz natal pra vocês", "Um ótimo natal, e que o ano novo traga muita paz", "vou passar o natal sozinha, capricha", "manda bem caprichada que é o natal das crianças", "boas festas pro ano novo", "tudo de bom pro ano novo", "segunda sem cebola",
            "quero 1/2 frango e 1/2 carne", "entregar no apto 10/12", "a firma paga no fim de semana", "a firma paga dia 28/12", "entregar hoje que é feriado", "entregar na segunda porta",
            "entregar na segunda casa", "na segunda porta à esquerda", "entregar na segunda à esquerda", "dia 28 é aniversário dela", "entregar no portão e a firma paga sexta", "a quarta e a quinta marmita sem feijão",
            "entregar no setor de encomendas", "deixar na sala de encomenda", "entregar no portão, a firma paga amanhã", "entregar no portão e a firma paga amanhã", "amanhã eu acerto o resto com vocês", "a firma paga no fim do mês", "bota na conta da firma", "o pagamento fica pra amanhã",
            "vou comer mais tarde, manda bem quente", "entregar as 2 juntas", "a segunda marmita sem cebola", "apto 12, bloco 3", "tira a cebola de todas as 12", "entregar na rua 7 de setembro", "bem passado", "2 com feijão, 3 sem",
        )) anota(fala, "")
    }

    /** A dúvida cai do lado que avisa: "amanhã" nunca entra calado, dito de qualquer jeito, sem alguém pagando. */
    @Test fun amanhaNuncaEntraCalado() {
        for (jeito in listOf("%s", "é %s", "%s cedo", "quero %s", "%s sem falta", "todo mundo almoça %s", "o pedido é %s", "bem quente %s", "Maria bife %s", "%s a mesma coisa", "separa %s", "deixa pronto %s"))
            for (dia in listOf("amanhã", "pra amanhã", "depois de amanhã", "AMANHA")) jeito.format(dia).let { assertEquals(it, outroDia, escreve(it).avisos) }
    }

    @Test fun textoEnormeRespondeLogo() {
        val inicio = System.nanoTime()
        for (pedaco in listOf("sabado foi ", "sexta ", "paga amanha ", "pago no pix amanha ", "12h de ", "28/12 ", "fim de semana ")) { falaDeOutroDia(pedaco.repeat(400)); falaDeHora(pedaco.repeat(400)); falaDePagarDepois(pedaco.repeat(400)) }
        val ms = (System.nanoTime() - inicio) / 1_000_000; assertEquals("$ms ms", true, ms < 2_000)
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

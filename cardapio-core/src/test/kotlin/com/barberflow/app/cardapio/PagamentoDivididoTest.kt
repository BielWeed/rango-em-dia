package com.barberflow.app.cardapio

import com.barberflow.app.cardapio.Pagamento.CARTAO
import com.barberflow.app.cardapio.Pagamento.DINHEIRO
import com.barberflow.app.cardapio.Pagamento.PIX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        for ((dito, formas) in ditas) assertEquals(dito, formas + DINHEIRO, pagamentoDividido(dito, DINHEIRO))
        // No Pix, "2 em dinheiro" é outra parte; em dinheiro, não.
        assertEquals(setOf(PIX, DINHEIRO), pagamentoDividido("2 em dinheiro", PIX)); assertEquals(emptySet<Pagamento>(), pagamentoDividido("2 em dinheiro", DINHEIRO))
    }

    /** Citou outra forma que não a escolhida: divide, dita de qualquer jeito. Errar para este lado custa uma ligação. */
    @Test fun outraFormaDivideDitaDeQualquerJeito() {
        for (escolhida in Pagamento.entries) for ((forma, comoSeDiz) in FORMAS) if (forma != escolhida) for (f in comoSeDiz) for (jeito in JEITOS) for (fim in listOf("", ", troco pra 50")) {
            val dito = jeito.replace("{F}", f) + fim; assertEquals("$escolhida: $dito", true, pagamentoDividido(dito, escolhida).containsAll(setOf(forma, escolhida)))
        }
    }

    @Test fun outrosNomesDaMesmaForma() {
        for ((dito, escolhida) in listOf(
            "a Ana transfere 20" to DINHEIRO, "20 de transferência" to DINHEIRO, "leva a maquininha" to DINHEIRO, "2 no vr e 2 em dinheiro, troco pra 50" to DINHEIRO, "a Bia vai pagar no alelo" to PIX, "leva a maquininha pra Bia" to PIX,
            "no pix ou se não der em dinheiro" to PIX, "se o pix não cair eu pago em dinheiro" to PIX, "em vez de pix vou pagar em dinheiro" to PIX, "não tenho dinheiro, pago no cartão" to PIX, "sem troco eu pago no pix" to DINHEIRO,
            "a Maria paga no cartão ou pix" to DINHEIRO, "João não tem pix, paga em dinheiro" to PIX, "eu não, a Maria em dinheiro" to PIX, "metade no cartão e metade em dinheiro" to PIX, "troco pra 100 em dinheiro" to PIX,
            "cada um paga a sua, troco pra 100" to DINHEIRO, "cada um paga a sua" to PIX, "o que faltar em dinheiro" to DINHEIRO,
            "dessa vez em dinheiro" to PIX, "dessa vez no cartão" to PIX, "dessa vez dá pra pagar em dinheiro" to PIX, "passa uma vez no cartão e uma vez no pix" to PIX, "uma vez no pix e uma vez no cartão, troco pra 50" to DINHEIRO, "primeira vez no cartão" to DINHEIRO,
            "vou pagar em dinheiro ou cartão" to PIX, "pode ser em dinheiro ou cartão" to PIX, "pix ou dinheiro" to CARTAO, "pode ser no pix ou no cartão" to DINHEIRO,
            "a Maria paga na entrega" to PIX, "o resto na entrega" to PIX, "metade agora metade na entrega" to PIX, "o resto quando chegar" to PIX, "a Maria paga quando o motoboy chegar" to PIX, "a outra parte é na entrega" to PIX, "o João acerta na entrega" to PIX,
            "a Maria paga na porta" to PIX, "a Maria paga ao receber" to PIX, "a Maria paga na hora da entrega" to PIX, "a Maria paga pro motoboy" to PIX, "a Maria paga pro entregador" to PIX, "a Maria paga para o motoboy" to PIX, "posso pagar metade agora e metade na entrega?" to PIX,
            "o resto depois na entrega" to PIX, "o resto eu dou na entrega" to PIX, "o resto te dou na entrega" to PIX, "o resto a Maria na entrega" to PIX, "a parte da Maria na entrega" to PIX, "a outra metade lá na entrega" to PIX,
            "metade depois quando chegar" to PIX, "paguei metade e o resto depois na entrega" to PIX, "paguei a minha e a Maria na entrega" to PIX,
            "o resto com o motoboy" to PIX, "a Maria acerta com o motoboy" to PIX, "a Maria acerta com o entregador" to PIX, "20 na entrega" to PIX, "mandei 20 no pix, 20 na entrega" to PIX, "falta 20 na entrega" to PIX, "faltam 20 reais na entrega" to PIX, "vinte com o motoboy" to PIX,
            "cobra a Maria na porta" to PIX, "pode cobrar na entrega" to PIX, "a Maria paga no portão" to PIX, "a Maria paga na portaria" to PIX, "a Maria paga na hora" to PIX, "a Maria paga na chegada" to PIX, "a Maria paga no ato" to PIX, "o resto assim que chegar" to PIX,
            "já fiz o pix da outra metade" to DINHEIRO, "já fiz o pix do outro valor" to DINHEIRO, "já fiz o pix, sou alérgica a camarão" to DINHEIRO,
            "o pagamento da Maria não foi, é na entrega" to PIX, "o pagamento da Maria não foi é na entrega" to PIX, "o pagamento ainda não foi feito, vai ser na entrega" to PIX, "o pagamento ainda não foi feito vai ser na entrega" to PIX, "já fiz o meu pagamento e o pagamento da Maria é na entrega" to PIX, "já fiz o meu pagamento, e o pagamento da Maria é na entrega" to PIX, "não fiz o pagamento ainda é na entrega" to PIX,
            "não consegui fazer o pagamento, vai ser na entrega" to PIX, "o pagamento não deu certo, vai ser na entrega" to PIX, "o pagamento não passou, é na entrega" to PIX, "não consegui fazer o pix, vai ser na entrega" to PIX,
            "o pix não deu certo, vai ser na entrega" to PIX, "não consegui mandar o pix vai ser na entrega" to PIX, "paguei o pix da outra metade" to DINHEIRO,
            "não consegui pagar, vai ser na entrega" to PIX, "o pix deu erro, vai ser na entrega" to PIX, "o pix ainda não foi, vai na entrega" to PIX, "não estou conseguindo fazer o pix, vai ser na entrega" to PIX,
            "paguei o pix do outro, o resto na entrega" to DINHEIRO, "já paguei o pix do outro, metade em dinheiro" to DINHEIRO,
            "a Maria paga assim que o motoboy chegar" to PIX, "o resto assim que vocês chegarem" to PIX, "o resto assim que o motoboy chegar" to PIX,
            "vinte e cinco na entrega" to PIX, "trinta e dois reais na porta" to PIX, "cinco reais na entrega" to PIX, "duzentos na entrega" to PIX, "cento e vinte e cinco na entrega" to PIX, "doze reais na entrega" to PIX, "um real na entrega" to PIX,
            "o pagamento é na entrega" to PIX, "metade agora e o resto ao receber" to PIX, "metade no portão, o resto eu acerto na porta" to PIX,
            "a Maria paga com nota de 50" to PIX, "vou pagar com espécie" to PIX, "sem cebola vou pagar em dinheiro" to PIX,
        )) assertEquals("$escolhida: $dito", true, escolhida in pagamentoDividido(dito, escolhida))
    }

    /** Lista curta e fechada: a mesma forma, a dúvida inteira, a forma negada, o troco e o cartão de papel. */
    @Test fun oQueNaoDivide() {
        for (dito in listOf(
            "sem cebola, troco pra 100", "troco pra 100, sem cebola", "metade frango metade carne", "o resto normal",
            "sem cebola e precisa de troco pra 100", "a gente precisa de troco pra 100", "eu preciso de troco", "não precisa de troco", "obrigada precisa de troco pra 100", "bem passado e quero troco pra 50",
            "troco pra 100 pra facilitar", "nota de refeição no nome da firma", "cada um com seu talher", "2 garfos e 2 facas", "João frango, Maria bife", "sou alérgica a camarão", "alergia a uma espécie de camarão", "",
            "a firma paga amanhã", "20 reais de desconto", "2 marmitex bem quentes",
        )) for (escolhida in Pagamento.entries) assertEquals("$escolhida: $dito", emptySet<Pagamento>(), pagamentoDividido(dito, escolhida))
        for ((dito, escolhida) in listOf(
            "pix ou dinheiro?" to PIX, "pix ou dinheiro" to PIX, "pix ou dinheiro" to DINHEIRO, "pode ser no pix ou no cartão" to PIX, "pode ser no pix ou no cartão" to CARTAO, "vou pagar em dinheiro ou cartão" to DINHEIRO,
            "em vez de dinheiro vai no pix" to PIX, "no lugar do cartão, pix" to PIX, "ao invés de dinheiro pago no pix" to PIX,
            "posso pagar depois, na entrega?" to PIX, "posso pagar depois na entrega?" to PIX, "pago no pix e me liga quando chegar" to PIX, "já paguei, avisa quando chegar" to PIX, "metade frango metade carne e me liga quando chegar" to PIX, "deixar na portaria na entrega" to PIX,
            "já fiz o pix do outro sou alérgica a camarão" to DINHEIRO, "já fiz o pix do outro pedido e sou alérgica a camarão" to DINHEIRO,
            "paguei o pix do outro, sou alérgica a camarão" to DINHEIRO, "pagamos o pix do outro" to DINHEIRO, "transferi o pix do outro" to DINHEIRO, "enviei o pix do outro" to DINHEIRO, "passei o pix do outro" to DINHEIRO, "já fiz o pix do outro sem cebola nesse" to DINHEIRO,
            "paguei no pix não toca o interfone deixa na portaria" to PIX, "já fiz o pix, não toca o interfone, deixa na portaria" to PIX,
            "já fiz o pix do outro, sem a parte de cima da salada" to DINHEIRO, "não precisa pagar nada, deixa na portaria" to PIX, "não consegui abrir o portão, deixa na portaria" to PIX,
            "pagamento feito me avisa quando chegar" to PIX, "o pagamento já foi feito deixa na portaria" to PIX, "me liga assim que o motoboy chegar" to PIX, "me avisem assim que vocês chegarem" to PIX,
            "apto vinte e cinco na portaria" to PIX, "casa cento e vinte e cinco no portão" to PIX, "entregar às doze e trinta na portaria" to PIX, "deixa um na portaria" to PIX,
            "apto 20 na entrega principal" to PIX, "casa 20 na portaria" to PIX, "bloco 3 no portão" to PIX, "número 20 na porta azul" to PIX, "sala 20 na chegada" to PIX, "torre 2 na portaria" to PIX, "entregar às 12 na portaria" to PIX,
            "deixa com o porteiro no portão" to PIX, "me liga na chegada" to PIX, "entrega com o motoboy de sempre" to PIX, "chama na portaria" to PIX, "me liga assim que chegar" to PIX, "me avisa na hora" to PIX, "pago no pix e deixa na portaria" to PIX,
            "o resto da comida na entrega de baixo" to PIX, "metade da salada na entrega" to PIX, "na parte de cima quando chegar me liga" to PIX, "paguei me liga quando chegar" to PIX, "já fiz o pagamento me liga quando chegar" to PIX, "deixa na porta" to PIX, "entrega pro porteiro" to PIX, "avisa ao chegar" to PIX, "pago no pix e deixa na porta" to PIX,
            "a Maria paga na entrega" to DINHEIRO, "com nota de 50" to DINHEIRO, "vou pagar no pix" to PIX, "vou pagar no pix, por favor" to PIX, "metade frango metade carne, vou pagar no pix" to PIX, "metade frango metade carne pago no pix" to PIX, "o resto normal, pago no pix" to PIX, "pago no pix e o resto normal" to PIX,
            "cada um com seu talher, pago no pix" to PIX, "não vou pagar em dinheiro, vai ser no pix" to PIX, "escreve no cartão feliz aniversário, já paguei no pix" to PIX, "mandar cartão de aniversário, paguei no pix" to PIX, "não precisa de maquininha" to PIX, "sem dinheiro aqui, pago no pix" to PIX,
            "não tenho dinheiro, pago no cartão" to CARTAO, "cartão de crédito" to CARTAO, "vou passar no cartão, no débito" to CARTAO, "crédito ou débito" to CARTAO, "vou usar o cartão alelo" to CARTAO, "leva a maquininha" to CARTAO,
            "em vez de pix vou pagar em dinheiro" to DINHEIRO, "o pix não funcionou, vou pagar em dinheiro" to DINHEIRO, "não consegui fazer o pix, pago em dinheiro" to DINHEIRO, "pago em dinheiro e o troco pode mandar no pix" to DINHEIRO,
            "troco pra 100 em dinheiro" to DINHEIRO, "troco pra 50 reais em dinheiro" to DINHEIRO, "nota de 50 em dinheiro" to DINHEIRO, "2 em dinheiro" to DINHEIRO,
        )) assertEquals("$escolhida: $dito", emptySet<Pagamento>(), pagamentoDividido(dito, escolhida))
    }

    /** "Já paguei" com outro pedido no Pix: o que é do outro fica fora do papel, e o que diz como este se paga entra. */
    @Test fun soDivideEstePedidoOQueFalaDele() {
        for ((dito, escolhida) in listOf(
            "já paguei metade, a Maria paga o resto na entrega" to PIX, "já paguei metade, a Maria paga em dinheiro" to PIX, "já paguei o outro, a Maria paga em dinheiro" to PIX, "já paguei o outro, esse eu pago na entrega" to PIX,
            "já paguei o outro esse eu pago na entrega" to PIX, "já fiz metade no pix, o resto em dinheiro" to DINHEIRO,
        )) assertEquals("$escolhida: $dito", true, divideEstePedido(dito, escolhida))
        for ((dito, escolhida) in listOf(
            "já paguei o outro" to PIX, "já paguei" to DINHEIRO, "já paguei no pix o outro" to DINHEIRO, "já paguei no pix o outro, esse é em dinheiro" to DINHEIRO, "já fiz o pix do outro, sem cebola" to DINHEIRO,
            "já paguei o outro, sem cebola nesse" to PIX, "já paguei metade frango metade carne" to PIX, "já paguei o outro no pix, sem parte de cima da salada" to DINHEIRO, "já paguei metade, a Maria paga o resto na entrega" to null,
        )) assertEquals("$escolhida: $dito", false, divideEstePedido(dito, escolhida))
    }

    @Test fun textoEnormeRespondeLogo() {
        val inicio = System.nanoTime()
        for (pedaco in listOf("no pix ", "metade ", "a o de no ", "precisa de troco ", "e ", "2 no pix, ", "pix dinheiro ", "nao vou pagar no dinheiro ", "ou ", "cada um ", "metade e na entrega ", "na porta ", "e e e na entrega ")) for (escolhida in Pagamento.entries) pagamentoDividido(pedaco.repeat(4_000), escolhida)
        val ms = (System.nanoTime() - inicio) / 1_000_000; assertEquals("$ms ms", true, ms < 4_000)
    }

    private companion object {
        val FORMAS = listOf(PIX to listOf("no pix", "pelo pix"), CARTAO to listOf("no cartão", "no débito", "no crédito"), DINHEIRO to listOf("em dinheiro", "com dinheiro"))
        val JEITOS = listOf(
            "a Maria paga {F}", "20 reais {F}", "2 marmitex {F}", "a minha mãe vai pagar a dela {F}", "os outros pagam {F}", "já mandei 20 reais {F}", "sem cebola vou pagar {F}", "uma {F}", "o João quer {F}", "pago 30 {F}",
            "a de frango é {F}", "Maria {F}", "o pessoal da firma acerta {F}", "eu pago a minha {F} e o resto normal", "só a última {F}", "pode cobrar 15 {F}", "combinei com vocês 20 {F}", "{F} a do João", "a segunda marmita {F}", "R$ 43,50 {F}",
        )
    }

    /** O dinheiro que volta para ele não é jeito de pagar este pedido. Com a devolução na frase, o que ele diz de pagar continua valendo. */
    @Test fun devolucaoNaoEFormaDePagar() {
        val devolucao = listOf(
            "quero meu dinheiro de volta", "passei mal com a de ontem, quero meu dinheiro de volta", "devolve meu dinheiro", "devolve o dinheiro do pix", "devolve meu pix", "quero o pix de volta", "quero a devolução do pix",
            "quero reembolso em dinheiro", "quero ser ressarcida do dinheiro", "faz o estorno do pix", "me devolve a grana", "quero meu dinheiro todo de volta no pix", "devolve o valor que eu paguei no pix", "quero de volta o dinheiro da marmita", "quero meu pix de volta", "estorna meu cartão", "me devolve no pix",
        )
        assertEquals("", devolucao.flatMap { fala -> Pagamento.entries.filter { pagamentoDividido(fala, it).isNotEmpty() }.map { "$it: $fala" } }.joinToString("\n"))
        val paga = listOf(
            "metade em dinheiro e metade no pix" to PIX, "pago em dinheiro" to PIX, "vou pagar no pix" to DINHEIRO, "leva a maquininha" to PIX, "a Maria paga em dinheiro" to CARTAO, "o resto em dinheiro" to PIX, "20 no pix e o resto em dinheiro" to CARTAO,
            "pago com grana" to PIX, "devolve a marmita errada e pago em dinheiro" to PIX, "me devolve o troco e pago no pix" to DINHEIRO, "pago em dinheiro quando estiver de volta" to PIX, "quero meu dinheiro de volta, hoje pago no cartão" to PIX,
            "quero o pix de volta e pago em dinheiro" to PIX, "pago em dinheiro, me traz 50 de volta" to PIX, "20 em dinheiro e quero o troco de volta" to PIX, "quero meu dinheiro de volta e a Maria paga em dinheiro" to PIX,
            "da outra vez pedi meu dinheiro de volta, agora metade no pix metade em dinheiro" to PIX,
            // Voltar para aquela forma, ou a chave de volta, ainda é pagar com ela.
            "quero pagar em dinheiro de volta" to PIX, "coloca no pix de volta" to DINHEIRO, "passa pro pix de volta" to DINHEIRO, "manda a chave pix de volta que eu pago metade" to DINHEIRO,
        )
        assertEquals("", paga.filter { (fala, escolhido) -> pagamentoDividido(fala, escolhido).isEmpty() }.joinToString("\n"))
    }

    /** A chave só vai sozinha para quem põe uma parte no Pix. Citar o Pix divide na dúvida, e quem quiser a chave pede. */
    @Test fun soQuemPoeParteNoPixRecebeAChave() {
        for (fala in listOf("metade no pix", "metade em dinheiro e a outra no pix", "o resto da Maria no pix", "20 no pix", "vinte reais no pix, o resto em dinheiro", "2 vão no pix e 2 em dinheiro", "pix 20 e o resto em dinheiro", "cada um paga no pix", "metade por transferência"))
            for (escolhido in listOf(DINHEIRO, CARTAO)) { assertTrue("$escolhido: $fala", poeParteNoPix(fala, escolhido)); assertFalse("quem escolheu Pix já a recebe: $fala", poeParteNoPix(fala, PIX)) }
        for (fala in listOf("", "sem cebola", "era pra ser no pix mas vai em dinheiro", "da outra vez paguei no pix", "minha chave pix é 34999990000, para o troco", "minha chave pix 34 99999 0000", "manda o troco de 20 no pix", "metade da salada sem tomate",
            "já fiz o pix do outro", "não tenho pix, metade em dinheiro e metade no cartão")) assertFalse(fala, poeParteNoPix(fala, DINHEIRO))
    }

    /** Vai pagar tudo em dinheiro, e a chave o chamaria para o Pix: o que já foi pago, o troco e o Pix que não foi. */
    @Test fun pixPassadoTrocoEPixQueFalhouNaoTrazemAChave() {
        val semChave = listOf(
            "da outra vez paguei 20 no pix", "ontem paguei 35 no pix", "ontem paguei 35 no pix, hoje vai em dinheiro", "vou pagar com 50, me devolve o resto no pix", "levo 100, manda o resto no pix",
            "se faltar troco manda o resto no pix", "o pix de 40 não foi, vai em dinheiro", "nota de 100, o resto vocês fazem pix", "pago com 100, o resto me manda no pix", "tenho 100, o resto vocês me mandam no pix",
            "da última vez foi metade no pix", "semana passada foi 20 no pix", "nota de 100, volta o resto no pix", "não consegui mandar os 40 no pix, vai em dinheiro", "metade no cartão pq o pix não passou",
            "40 no pix não passou vai no cartão", "o pix de 40 não passou vai no cartão", "metade no pix não passou então no cartão", "20 no pix não consegui vai no cartão",
            "nota de 100, o resto no meu pix", "nota de 100, o resto joga no meu pix", "nota de 100, o resto vai pro meu pix",
            "outro dia foi metade no pix", "anteontem foi 20 no pix", "mês passado foi 20 no pix",
            "não consegui sacar nem fazer o pix de 40 vai no cartão", "não consegui sacar o pix de 40 vai no cartão",
        )
        val comChave = listOf("metade no pix", "20 no pix", "metade no pix, me manda a chave", "me manda a chave que pago metade no pix", "20 no pix, não esquece o talher",
            "me passa o pix que eu pago metade", "metade no pix pq o cartão não passou", "20 no pix pq o cartão deu erro",
            "metade no pix, não passou no cartão", "metade no pix pq não passou no meu cartão", "metade no pix pq não consegui sacar",
            "metade no pix pq não consegui passar o cartão", "metade no pix pq não consegui passar no meu cartão", "metade no pix pq não consegui usar o cartão", "metade no pix pq não passou nenhum cartão")
        val saiu = listOf(DINHEIRO, CARTAO).flatMap { e -> semChave.filter { poeParteNoPix(it, e) }.map { "$e, a chave saiu: $it" } }
        val faltou = comChave.filterNot { poeParteNoPix(it, DINHEIRO) }.map { "a chave faltou: $it" }
        assertEquals("", (saiu + faltou).joinToString("\n"))
    }

    @Test fun deVoltaEDinheiroDeleENaoPagamento() {
        for (fala in listOf("quero os 20 no cartão de volta", "os 20 em espécie de volta", "manda meu dinheiro no pix de volta", "os 15 reais no pix de volta", "quero o valor no cartão de volta")) for (forma in Pagamento.entries) assertTrue("$fala | $forma", pagamentoDividido(fala, forma).isEmpty())
        for (fala in listOf("coloca no pix de volta", "muda pro cartão de volta", "passa no cartão de volta")) assertTrue(fala, pagamentoDividido(fala, Pagamento.DINHEIRO).isNotEmpty())
    }

    @Test fun oTrechoQueACasaConfereNaoDivideAConta() {
        for (marca in listOf("(pagamento: a casa confere)", "(pagamento: era do outro pedido)")) for (forma in Pagamento.entries) {
            for (dito in listOf("sem cebola traz a maquininha", "sou vegana, já transferi", "sem cebola, pago no cartão")) for (depois in listOf("", ", amendoim", "; bem passado")) assertTrue("$dito $marca$depois | $forma", pagamentoDividido("$dito $marca$depois", forma).isEmpty())
            for (dito in listOf("sem cebola, a gente paga no cartão", "sem cebola, a marmita já tá paga no cartão")) assertTrue("$dito $marca | $forma", pagamentoDividido("$dito $marca", forma).isEmpty())
            // Quem diz como divide continua dividido, com e sem a marca. "Na entrega" só é outra forma para quem escolheu Pix.
            for (dito in listOf("metade no pix e metade em dinheiro", "a minha no pix e a da Maria em dinheiro", "uma no pix e a outra em dinheiro", "20 no pix e o resto na entrega", "metade agora e o resto na entrega", "cada um paga a sua"))
                assertEquals("$dito $marca | $forma", pagamentoDividido("sem cebola, $dito", forma), pagamentoDividido("sem cebola, $dito $marca", forma))
            for (dito in listOf("metade no pix e metade em dinheiro", "a minha no pix e a da Maria em dinheiro", "20 no pix e o resto na entrega", "metade agora e o resto na entrega", "cada um paga a sua")) assertTrue(dito, pagamentoDividido("sem cebola, $dito $marca", Pagamento.PIX).isNotEmpty())
        }
        // Outra pessoa paga: divide como sem a alergia, e o entregador leva a maquininha. O do pedido passado não vale para este.
        for ((dito, formas) in listOf("a Maria paga em dinheiro" to listOf(Pagamento.PIX, Pagamento.CARTAO), "a Maria paga no cartão" to listOf(Pagamento.PIX, Pagamento.DINHEIRO), "a Maria paga a dela no pix" to listOf(Pagamento.CARTAO, Pagamento.DINHEIRO),
            "minha mãe paga a dela no cartão" to listOf(Pagamento.PIX, Pagamento.DINHEIRO), "os outros pagam em dinheiro" to listOf(Pagamento.PIX, Pagamento.CARTAO), "meu colega paga a dele na porta" to listOf(Pagamento.PIX),
            "quero meu dinheiro de volta e a Maria paga em dinheiro" to listOf(Pagamento.PIX))) for (forma in formas) {
            assertTrue("$dito | $forma", pagamentoDividido("tenho alergia a ovo, $dito (pagamento: a casa confere)", forma).isNotEmpty())
            assertTrue("do outro: $dito | $forma", pagamentoDividido("tenho alergia a ovo, $dito (pagamento: era do outro pedido)", forma).isEmpty())
        }
        assertTrue(pagamentoDividido("tenho alergia a ovo, a Maria paga no cartão (pagamento: a casa confere)", Pagamento.CARTAO).isEmpty())
        for (quem in listOf("Maria", "minha mãe", "meu marido", "a firma", "o porteiro")) assertTrue(quem, pagamentoDividido("sem cebola, $quem paga no cartão (pagamento: a casa confere)", Pagamento.DINHEIRO).isNotEmpty())
        // Com alergia a casa já é chamada: a conta sai como sairia sem a marca. A lista de jeitos de dividir não tem fim, e errar aqui cobra errado.
        for (antes in listOf(
            "tenho alergia a ovo", "não posso com lactose", "passei mal com o ovo", "meu filho passou mal de comer camarão", "passei mal com a maionese deliciosa", "o camarão me deu enjoo", "tive intoxicação com o ovo", "o frango me deu dor de barriga", "engasguei com o peixe",
        )) for (forma in Pagamento.entries) for (dito in listOf(
            "10 em dinheiro e 17 na maquininha", "20 no picpay e 7 em dinheiro", "10 em dinheiro e 17 por transferência", "10 em dinheiro e o resto no alelo", "10 em dinheiro e 17 no vr", "o resto no vale refeição",
            "uma na maquininha e a outra em dinheiro", "a minha em dinheiro e a da Maria na maquininha", "dinheiro e maquininha", "17 na maquininha", "traz a maquininha pro resto", "traz a maquininha que a Maria vai passar o dela",
            "a Maria também paga no cartão", "a Maria só paga no cartão", "a Maria acerta no cartão", "minha mãe passa o cartão", "minha mãe é quem paga no cartão", "a dela é no cartão", "a da Maria é no pix", "o dono da casa paga no cartão",
            "pago no cartão", "a gente paga no cartão", "já paguei", "pago em dinheiro, me traz 50 de volta",
        )) {
            val sem = pagamentoDividido("$antes, $dito", forma)
            assertEquals("$antes, $dito | $forma", sem, pagamentoDividido("$antes, $dito (pagamento: a casa confere)", forma))
            if (forma == Pagamento.DINHEIRO && dito == "10 em dinheiro e 17 na maquininha") assertTrue(antes, sem.isNotEmpty())
        }
        for (dito in listOf("10 em dinheiro e 17 na maquininha", "a Maria também paga no cartão", "pago no cartão")) assertTrue(dito, pagamentoDividido("tenho alergia a ovo, $dito (pagamento: era do outro pedido)", Pagamento.DINHEIRO).isEmpty())
        assertTrue(pagamentoDividido("sem cebola, a Maria também paga no cartão (pagamento: a casa confere)", Pagamento.PIX).isNotEmpty())
        // Comida, hora e taxa não são gente: a conta é inteira, e o troco continua valendo.
        for (dito in listOf("sem cebola paga no cartão", "sem cebola vai pagar no cartão", "sem frango paga no cartão", "sem sal, frango paga no cartão", "sem cebola, quentinha paga no cartão", "sem cebola, hoje paga no cartão", "sem cebola, depois paga no cartão",
            "sem cebola, sempre paga no cartão", "sem cebola, aqui paga no cartão", "sem cebola, o almoço paga no cartão", "sem cebola, a taxa paga no cartão", "sou vegana paga no cartão", "metade sem cebola, traz a maquininha", "metade sem cebola traz a maquininha"))
            assertTrue(dito, pagamentoDividido("$dito (pagamento: a casa confere)", Pagamento.DINHEIRO).isEmpty())
        // "O resto na maquininha" é uma parte da conta, com alergia ou com "sem cebola".
        for (antes in listOf("tenho alergia a ovo", "sem cebola")) for (dito in listOf("10 em dinheiro e o resto na maquininha", "metade na maquininha", "10 em dinheiro e o resto passa na maquininha"))
            assertTrue("$antes, $dito", pagamentoDividido("$antes, $dito (pagamento: a casa confere)", Pagamento.DINHEIRO).isNotEmpty())
        // O outro trecho continua valendo.
        assertTrue(pagamentoDividido("sem cebola traz a maquininha (pagamento: a casa confere); metade no pix e metade em dinheiro", Pagamento.DINHEIRO).isNotEmpty())
    }
}

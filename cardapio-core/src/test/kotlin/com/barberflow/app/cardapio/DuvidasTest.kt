package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dúvida fixa se responde com o cadastro da casa. O que não está cadastrado não se inventa. */
class DuvidasTest {
    private val loja = Fechando(marmita()).loja

    @Test fun comoPaga() {
        for (d in listOf("aceita cartao?", "tem pix?", "quais as formas de pagamento", "tem troco pra 100?")) assertEquals(d, "💳 Aceitamos Pix, cartão e dinheiro.", respostaDaCasa(d, loja))
        assertEquals("💳 Aceitamos Pix.", respostaDaCasa("aceita cartao?", loja.copy(pagamentos = setOf(Pagamento.PIX))))
        assertNull(respostaDaCasa("aceita cartao?", loja.copy(pagamentos = emptySet())))
    }

    private val vale = "Sobre vale-refeição, mande *falar com a casa*."

    /** O cadastro não diz se a casa aceita vale: "💳 Aceitamos cartão" para quem perguntou do Alelo é um sim que ninguém deu. */
    @Test fun valeRefeicaoNuncaRecebeAceitamos() {
        for (d in listOf(
            "aceita cartao alelo?", "passa cartao refeicao?", "posso pagar no vr?", "aceita vr?", "aceita va?", "aceita vale refeicao?", "aceita vale-refeicao?",
            "voces aceitam vale-alimentacao", "aceita cartao alimentacao?", "aceita sodexo ou pluxee?", "vr passa ai?", "aceita pix ou alelo?", "da pra pagar com alelo?",
            "aceita ticket?", "aceita cartao ticket restaurante?", "passa ben?", "aceita cartao ben?", "aceita vale?", "pode pagar no flash?", "aceita cartao flash?", "aceita caju?",
            "aceita pix dinheiro vale?", "voces aceitam cartao e dinheiro vale?", "posso pagar com o caju?", "aceita cartao caju?", "ticket voces aceitam?", "aceita credito, debito e vr?", "aceita pix, cartao ou ticket?", "voces trabalham com vale refeicao?", "aceita pix, cartao, caju?",
        )) assertEquals(d, vale, respostaDaCasa(d, loja))
        assertEquals("nem com o cadastro vazio", vale, respostaDaCasa("aceita vr?", loja.copy(pagamentos = emptySet())))
    }

    @Test(timeout = 5_000) fun textoRepetidoNaoPrendeORobo() {
        for (d in listOf("pix ", "aceita ", "vale ", "aceita pix, ", "ticket ai ", "cartao de ")) falaDeVale(d.repeat(5_000))
    }

    /** A outra pergunta da mesma mensagem continua respondida. */
    @Test fun valeRefeicaoNaoTiraARespostaDaTaxa() {
        val so = loja.copy(bairros = loja.bairros.take(2))
        val taxa = respostaDaCasa("qual a taxa de entrega?", so)!!
        assertEquals("$vale\n$taxa", respostaDaCasa("aceita alelo? e qual a taxa de entrega?", so))
    }

    @Test fun conversaComumNaoFalaEmValeRefeicao() {
        for (d in listOf(
            "vale a pena a g?", "quero suco de caju", "pode va sem cebola", "ben", "aqui e o ben", "o ben vai pagar no pix", "suco de caju, aceita cartao?", "tem suco de caju? aceita cartao?",
            "quero um suco de caju e pagar no cartao", "pagar no pix vale a pena?", "no cartao vale o mesmo preco?", "pode pagar, va com calma", "qual o valor?", "vale", "ticket", "pago quando o ben chegar",
            "aceita cartao?", "tem pix?", "va la", "rua vale do sol, 10", "aceito um caju", "passa um caju", "pago no pix, caju mesmo", "vou no pix vale?", "pago no dinheiro vale?", "dinheiro vale", "aceita pix vale o mesmo preco?",
        )) assertFalse(d, vale in respostaDaCasa(d, loja).orEmpty())
        for (d in listOf("aceita cartao?", "suco de caju, aceita cartao?", "tem suco de caju? aceita cartao?", "pagar no pix vale a pena?", "o ben vai pagar no pix")) assertEquals(d, "💳 Aceitamos Pix, cartão e dinheiro.", respostaDaCasa(d, loja))
    }

    /** Só a frase que é a compra inteira. Uma palavra a mais pode ser a queixa de quem foi recusado. */
    @Test fun compraInteiraNaoTemPalavraSobrando() {
        val compras = listOf(
            "quero uma marmita", "queria 2 marmitas de frango sem cebola", "me ve 3 marmitas", "manda uma marmita de carne", "2 marmitas", "oi, boa noite, quero uma marmita, por favor", "quero 2 marmitas grandes",
            "quero 1 marmita e uma coca", "2 marmitas, 1 de frango e 1 de carne", "quero comprar uma marmita!", "eu quero uma marmita", "eu queria 2 marmitas", "quero uma marmita pra hoje", "quero uma marmita pra viagem",
            "quero uma marmita pra entrega", "quero 2 marmitas de frango pra retirar", "me ve uma marmita ai", "2 marmitas com arroz e feijao, sem tomate",
        )
        val outras = listOf(
            "", "marmita", "quero", "2", "quero minhas 2 marmitas", "quero as 2 marmitas", "quero 2 marmitas ou 40 reais", "quero 2 marmitas e 40 reais", "quero 2 marmitas de volta", "quero 2 marmitas, ja acertei",
            "quero mais uma marmita", "quero outra marmita", "eu quero as 2 marmitas", "eu pedi 2 marmitas", "quero 2 marmitas ja", "comprei 2 marmitas", "eram 2 marmitas", "quero 2 marmitas?", "entao 1 marmita", "manda 2 marmitas de carne no lugar", "quero 2 marmitas sem demora",
            "quero uma marmita agora", "quero 2 marmitas pra entregar na rua das flores 10", "quero 2 marmitas pra compensar",
            // As cobranças da revisão.
            "quero 2 marmitas que ja tao pagas", "manda as duas quentinhas que eu to com fome", "cade as 2 marmitas que voces prometeram", "faz pelo menos a de frango",
            "quero uma marmita e metade do valor", "me ve 1 marmita e segura o resto pra amanha", "entao quero so a coca de volta", "quero 2 marmitas sem cobrar de novo",
            "separa 1 marmita e me passa a diferenca", "quero 1 marmita e 20 reais", "preciso de 2 marmitas, a conta ja foi", "gostaria de 2 marmitas ou uma explicacao",
            "anota 2 marmitas e abate do que eu dei", "quero duas marmitas, to esperando desde 11h", "manda uma marmita pra compensar", "me manda 2 marmitas de graca", "quero 2 marmitas com urgencia",
            "quero 2 marmitas com desconto", "quero 2 marmitas sem pagar", "quero 2 marmitas com credito", "quero 2 marmitas de volta", "manda 2 marmitas de cortesia",
            "faz 2 marmitas com o que sobrou", "2 marmitas e nada", "eram 2 marmitas de frango", "fiquei sem as 2 marmitas", "voces cancelaram 2 marmitas minhas", "como assim, 2 marmitas canceladas",
            "minha marmita de frango vem ou nao", "2 marmitas perdidas, e ai", "quero a marmita de carne que eu escolhi", "se nao tem frango faz de carne", "troca o frango por carne",
            "pode ser carne entao", "tem outra mistura no lugar", "prefiro bife no lugar do frango", "carne serve", "entao bife", "quero marmita mas sem frango entao", "e a coca?",
        )
        assertEquals("", (compras.filterNot { compraInteira(it, loja) }.map { "é compra: $it" } + outras.filter { compraInteira(it, loja) }.map { "não é só compra: $it" }).joinToString("\n"))
    }

    @Test(timeout = 5_000) fun compraEnormeNaoPrendeORobo() {
        for (d in listOf("2 marmitas ", "arroz ", "e frango ", ", ", "de ", "quero ")) for (n in listOf(10, 20, 5_000)) assertFalse(d, compraInteira("quero 2 marmitas " + d.repeat(n) + "ja", loja))
    }

    private val depois = "Sobre pagar depois, mande *falar com a casa*."

    /** Fiado e conta da firma: "💳 Aceitamos dinheiro" e "o pedido é para hoje" respondem outra coisa. */
    @Test fun pagarDepoisQuemSabeEACasa() {
        for (d in listOf(
            "vende fiado?", "faz fiado?", "bota na conta", "poe na conta da firma", "marca ai na minha conta", "anota na conta pra mim", "pode por na conta?", "e na conta da empresa", "posso pagar no fim do mes?",
            "a firma paga so no final do mes, pode?", "posso pagar depois?", "posso pagar amanha?", "da pra pagar dia 5?", "posso pagar na sexta?", "pago semana que vem, pode ser?", "sexta eu te pago", "amanha eu acerto com voces",
            "posso pagar no pix amanha?", "posso pagar no cartao dia 10?", "depois eu pago, pode?", "posso pagar mais tarde?", "pagar depois de amanha, pode?",
            "posso pagar sexta quando eu receber?", "pago dia 5 quando receber", "posso pagar amanha quando receber?", "pago semana que vem quando receber", "posso pagar depois de amanha, quando receber?", "pago mes que vem, quando eu receber",
            "posso pagar depois quando eu receber o salario?", "posso pagar depois, quando eu receber o salario?", "posso pagar? so quando cair o salario", "pago segunda sem falta", "posso pagar quando cair meu salario?", "posso pagar outro dia?", "posso pagar no quinto dia util?", "posso pagar no fim de semana?", "no fim de semana eu pago", "outro dia eu acerto",
        )) {
            assertTrue(d, falaDePagarDepois(d)); assertEquals(d, depois, respostaDaCasa(d, loja)); assertFalse(d, falaDeOutraHora(d, loja)); assertTrue(d, dizAlgoDoMenu(d)); assertFalse(d, respondidaPorInteiro(d, loja))
        }
        val taxa = respostaDaCasa("qual a taxa de entrega?", loja)!!; assertEquals("a outra pergunta também é respondida", "$depois\n$taxa", respostaDaCasa("vende fiado? e qual a taxa de entrega?", loja))
    }

    @Test fun pagarNaHoraNaoEPagarDepois() {
        for (d in listOf(
            "posso pagar depois na entrega?", "pagar so depois quando o motoboy chegar", "posso pagar depois, quando receber?", "pago agora ou depois?", "posso pagar depois que chegar?", "posso pagar na entrega?", "qual a conta para o pix?", "qual a conta da empresa pra fazer o pix?", "posso pagar no cartao?", "pago depois da entrega", "quero pra amanha e pago no pix",
            "ja paguei", "vou pagar no pix", "poe mais uma coca na conta", "fecha a conta", "quanto deu a conta?", "voces entregam ate o fim do mes?", "entregam no fim de semana?", "quanto voces pagam de salario?", "segunda sem cebola", "pagar a segunda marmita", "pagar a segunda marmita no pix", "pago no pix, chega depois de que horas?", "marca o endereco",
            "e depois?", "sexta voces abrem?", "metade no pix e metade em dinheiro", "depois de pagar quanto demora?",
        )) assertFalse(d, falaDePagarDepois(d))
        assertEquals("💳 Aceitamos Pix, cartão e dinheiro.", respostaDaCasa("posso pagar no cartao?", loja)); assertTrue(falaDeOutraHora("quero pra amanha e pago sexta", loja))
    }

    /** Com o pedido na casa, quem responde sobre vale é ela, como antes. */
    @Test fun valeRefeicaoComPedidoFeitoContinuaComACasa() {
        for (d in listOf("aceita vr?", "aceita va?", "aceita vale?", "posso pagar no vr?", "aceita cartao alelo?")) { assertFalse(d, respondidaPorInteiro(d, loja)); assertTrue(d, dizAlgoDoMenu(d)) }
        assertTrue(respondidaPorInteiro("aceita cartao?", loja))
    }

    @Test fun ondeEntregaEPorQuanto() {
        val so = loja.copy(bairros = loja.bairros.take(2))
        assertEquals("🛵 Entregamos em Centro (R$ 5,00) e Jardim América (R$ 6,00). Leva de 40 a 60 min.", respostaDaCasa("qual a taxa de entrega?", so))
        assertEquals("🛵 Entregamos em Jardim América (R$ 6,00). Leva de 40 a 60 min.", respostaDaCasa("entrega no jardim america?", so))
        val cidade = so.copy(bairros = so.bairros + Bairro(OUTRO_BAIRRO, "Outro bairro", 900), minimoCents = 2000)
        assertEquals("🛵 Entregamos em Centro (R$ 5,00), Jardim América (R$ 6,00) e outros bairros, com taxa de R$ 9,00. Leva de 40 a 60 min. Pedido mínimo para entrega: R$ 20,00.", respostaDaCasa("voces entregam?", cidade))
        assertEquals("🛵 Entregamos na cidade toda, sem taxa. Leva de 40 a 60 min.", respostaDaCasa("tem frete?", so.copy(bairros = listOf(Bairro(OUTRO_BAIRRO, "Outro bairro", 0)))))
        val muitos = so.copy(bairros = (1..9).map { Bairro("b$it", "Vila $it", 100L * it) })
        assertEquals("🛵 Entregamos em 9 bairros, com taxa de R$ 1,00 a R$ 9,00. Você escolhe o seu ao fechar o pedido. Leva de 40 a 60 min.", respostaDaCasa("entrega em quais bairros", muitos))
        assertEquals("🏠 Não fazemos entrega. Dá para retirar na casa.", respostaDaCasa("faz entrega?", so.copy(entrega = null)))
        assertNull("casa sem bairro cadastrado", respostaDaCasa("faz entrega?", so.copy(bairros = emptyList())))
    }

    @Test fun ondeFicaEAteQueHoras() {
        assertEquals("🏠 Ficamos em Rua do Mercado, 10. Para retirar, fica pronto em 20 a 30 min.", respostaDaCasa("onde fica?", loja))
        assertEquals("🏠 Para retirar, fica pronto em 20 a 30 min.", respostaDaCasa("onde fica?", loja.copy(enderecoDaCasa = "")))
        assertNull(respostaDaCasa("onde fica?", loja.copy(enderecoDaCasa = "", retirada = null)))
        assertTrue(respostaDaCasa("ate que horas voces atendem?", loja)!!.contains(": agora, até as "))
    }

    @Test fun antesDeAEntregaComecarOPrazoNaoEhODeSempre() {
        val m = marmita(); val cedo = Fechando(m, "2026-12-25T08:05:00", oDiaTodo(m).map { it.copy(aceitaDe = 480, entregaDe = 660, aceitaAte = 840) }).loja
        val entrega = respostaDaCasa("quanto tempo demora?", cedo)!!
        // Sem escolha feita, o prazo da retirada vem na linha de baixo.
        assertTrue(entrega, entrega.lines().first().endsWith(" Hoje a entrega começa às 11h."))
        assertEquals("🏠 Para retirar, hoje fica pronto a partir das 11h.", entrega.lines().last())
        assertEquals("🏠 Ficamos em Rua do Mercado, 10. Para retirar, hoje fica pronto a partir das 11h.", respostaDaCasa("onde fica?", cedo))
    }

    @Test fun emPausaNaoDizQueEstaAberta() {
        val pausada = loja.copy(casa = loja.casa.copy(parada = true))
        assertEquals("Agora não estamos recebendo pedidos.", respostaDaCasa("estao abertos?", pausada))
    }

    @Test fun recadoDeQuemJaPediuNaoAbreOutroPedido() {
        for (d in listOf("manda talher por favor", "quero sem cebola", "tem como tirar a cebola?", "tira a cebola da marmita", "uma marmita sem salada, por favor")) assertEquals(d, EmPalavras.RECADO, menuEmPalavras(d, loja, temPedido = true))
        for (d in listOf("quero mais uma marmita", "quero fazer outro pedido, quero pedir")) assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja, temPedido = true))
    }

    /** "Não" na frase não esconde o recado, e "esqueci uma coca" não abre um segundo pedido, com outra taxa de entrega. */
    @Test fun corrigirOuAcrescentarComPedidoAbertoVaiParaACasa() {
        for (d in listOf("nao e na rua ipe, muda pra rua nova", "esqueci uma marmita", "acrescenta mais uma marmita", "coloca um refri junto", "nao, tira a cebola")) assertEquals(d, EmPalavras.RECADO, menuEmPalavras(d, loja, temPedido = true))
        for (d in listOf("nao e na rua ipe, muda pra rua nova", "nao quero mais")) assertNull(d, menuEmPalavras(d, loja))
        assertEquals(EmPalavras.PEDIR, menuEmPalavras("coloca uma marmita pra mim", loja))
        assertEquals("o mesmo de sempre, com troca, ainda é repetir", EmPalavras.REPETIR, menuEmPalavras("o mesmo de sempre sem cebola", loja, temPedido = true))
    }

    @Test fun recadoComACasaFechadaSoOQueEhDoPedidoDele() {
        for (d in listOf("pode deixar na portaria", "entrega na portaria, por favor", "esqueci uma marmita", "manda talher", "muda pra rua nova", "quando chegar eu desco para abrir", "vou descer pra abrir o portao", "meu filho vai abrir o portao")) assertTrue(d, recadoDoPedido(d, loja))
        for (d in listOf("voces abrem amanha?", "ainda estao abertos?", "o mesmo de sempre", "aceita cartao?", "esqueci de perguntar, aceita cartao?", "quero pedir uma marmita", "uma marmita")) assertFalse(d, recadoDoPedido(d, loja))
        for (d in listOf("pode trocar o pagamento pra cartao?", "da pra mudar pra pix?", "pode mudar o endereco de entrega?", "esqueci uma coca, posso pagar no cartao?", "esqueci de confirmar o troco, e pra 100", "esqueci de ver o troco, leva pra 50")) {
            assertEquals(d, EmPalavras.RECADO, menuEmPalavras(d, loja, temPedido = true)); assertTrue("casa fechada: $d", recadoDoPedido(d, loja))
        }
        assertNull("tem resposta pronta", menuEmPalavras("esqueci de perguntar, aceita cartao?", loja, temPedido = true))
        assertEquals(EmPalavras.RECADO, menuEmPalavras("entrega na portaria, por favor", loja, temPedido = true))
        assertTrue("em rajada, antes de o menu sair", dizAlgoDoMenu("esqueci uma coca"))
    }

    /** "Quero pedir" e "retirar" enganavam: um abria outro pedido, o outro respondia onde a casa fica. */
    @Test fun pedidoDeMudancaComPalavraDeOutraCoisa() {
        for (d in listOf("quero pedir pra tirar a cebola", "pode retirar a cebola?", "da pra retirar o tomate da marmita?", "leva troco pra 100", "pode levar troco pra 100?", "vou pagar no cartao", "traz a maquininha", "ja saiu? leva troco pra 100", "queria pedir pra voces trocarem o endereco")) {
            assertEquals(d, EmPalavras.RECADO, menuEmPalavras(d, loja, temPedido = true)); assertTrue("casa fechada: $d", recadoDoPedido(d, loja))
        }
        for (d in listOf("quero fazer outro pedido", "quero outro pedido", "fazer um novo pedido sem cebola", "quero pedir uma marmita sem salada", "boa noite, gostaria de pedir", "queria pedir", "posso pedir?", "queria outro pedido sem cebola", "quero pedir para amanha uma marmita sem salada")) assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja, temPedido = true))
        for (d in listOf("posso retirar o pedido?", "posso retirar a marmita ai?", "posso retirar a partir das 19h?", "posso retirar a noite?", "posso retirar a quentinha ai?", "tem troco pra 100?", "posso pagar no cartao?", "aceita cartao")) assertTrue(d, menuEmPalavras(d, loja, temPedido = true) != EmPalavras.RECADO)
        assertNull("tirar a cebola não é perguntar onde fica", respostaDaCasa("pode retirar a cebola?", loja))
        for (d in listOf("posso retirar o pedido?", "posso retirar a partir das 19h?", "posso retirar a noite?", "posso retirar a quentinha ai?")) assertTrue(d, respostaDaCasa(d, loja)!!.startsWith("🏠 Ficamos em "))
        assertTrue(pedeParaMandar("manda talher por favor", loja)); for (d in listOf("manda uma marmita", "manda o cardapio", "gostaria de pedir", "tem refrigerante?")) assertFalse(d, pedeParaMandar(d, loja))
    }

    @Test fun observacaoEmDoisBaloes() {
        assertEquals("sem cebola, e manda talher", observacaoCom("sem cebola", "e manda talher")); assertEquals("sem cebola, pode mandar talher", observacaoCom("sem cebola", "pode mandar talher?"))
        for (d in listOf("1", "sim", "Confirmar", "nada", "👍", "e entrega amanhã", "pode ser na sexta?")) assertNull(d, observacaoCom("sem cebola", d))
        // A hora de hoje entra, e o robô avisa que não marca (HoraDoRecadoTest).
        assertEquals("sem cebola, e entrega mais tarde", observacaoCom("sem cebola", "e entrega mais tarde"))
        assertNull("não corta pela metade", observacaoCom("a".repeat(MAX_RECADO - 3), "talher"))
    }

    /** Apertou "Entregar" sem querer: as palavras de retirada valem também na lista de bairros. */
    @Test fun vouBuscarNaListaDeBairrosTrocaParaRetirada() {
        val f = marmitaPronta().faz("Finalizar", "Entrega"); assertEquals(Parte.BAIRRO, f.parte)
        f.diz("vou buscar"); assertEquals(Recebimento.RETIRADA, f.p.recebimento); assertEquals(Parte.PAGAMENTO, f.parte)
    }

    @Test fun bairroMaisCompridoVence() {
        val dois = loja.copy(bairros = listOf(Bairro("a", "São José", 500), Bairro("b", "São José Operário", 900)))
        assertTrue(respostaDaCasa("entrega no sao jose operario?", dois)!!.startsWith("🛵 Entregamos em São José Operário (R$ 9,00)."))
        // Dois bairros já gravados com o mesmo nome não se anulam: só nome mais comprido descarta o mais curto.
        val repetidos = loja.copy(bairros = listOf(Bairro("a", "Centro", 500), Bairro("b", "centro", 700), Bairro("c", "Jardim América", 600)))
        val resposta = respostaDaCasa("entrega no centro?", repetidos)!!
        assertTrue(resposta, "Centro (R$ 5,00)" in resposta && "centro (R$ 7,00)" in resposta && "Jardim América" !in resposta)
        assertEquals(Parte.ENDERECO, marmitaPronta().faz("Finalizar", "Entrega").diz("no bairro Centro").parte)
    }

    @Test fun nomeDeGenteNaoViraDuvida() {
        for (n in listOf("joao abreu", "debora", "ana paula entler", "maria das dores", "tadeu frettes", "amanda", "jose pagano", "clara dias")) {
            assertNull(n, respostaDaCasa(n, loja)); assertTrue(n, !falaDeOutraHora(n))
        }
    }

    @Test fun horaMarcada() {
        for (d in listOf("quero uma marmita para meio dia", "pra 12h30", "marmita pras 12h", "e pra amanha", "quero encomendar um cento", "12:30")) assertTrue(d, falaDeOutraHora(d))
        for (d in listOf("troco para 100", "rua 12, 340", "quero 2 marmitas", "voces abrem amanha?", "ate que horas?", "oi")) assertTrue(d, !falaDeOutraHora(d))
    }

    @Test fun mesmaOpcaoComOutraPalavra() {
        val e = marmitaPronta().faz("Finalizar").diz("é pra entrega"); assertEquals(Parte.BAIRRO, e.parte)
        val r = marmitaPronta().faz("Finalizar").diz("vou buscar"); assertEquals(Parte.PAGAMENTO, r.parte)
        assertEquals(Pagamento.CARTAO, r.diz("no débito").p.pagamento)
    }

    @Test fun naoQueroMaisNaListaTerminaAEscolha() {
        for (d in listOf("não quero mais", "só isso")) {
            val x = Fechando(hamburguer()).comeca().faz("X-salada", "Tirar ingrediente").diz("1"); assertEquals(Tela.INGREDIENTES, x.p.montagem.tela)
            x.diz(d); assertEquals(d, Tela.COMO_QUER, x.p.montagem.tela); assertEquals(1, x.p.montagem.rascunho!!.escolhas.semIngredientes.size)
        }
    }

    @Test fun repetirOIngredienteJaTiradoNaoFechaATela() {
        val x = Fechando(hamburguer().item("xis") { it.copy(retiraveis = it.retiraveis.take(1)) }).comeca().faz("X-salada", "Tirar ingrediente").diz("1")
        x.faz("Mudar"); if (x.p.montagem.tela != Tela.INGREDIENTES) x.diz("${x.opcoes.indexOfFirst { "ingrediente" in it } + 1}")
        assertEquals(x.texto, Tela.INGREDIENTES, x.p.montagem.tela); assertTrue(x.texto, "Está certo assim?" in x.texto)
        x.diz("1"); assertEquals(Tela.INGREDIENTES, x.p.montagem.tela); assertTrue(x.avisos, "Já tirei: " in x.avisos)
    }

    @Test fun trocarOTamanhoNaoMostraMarcadoOQueNaoCabe() {
        val c = marmita(); val m = c.copy(etapas = c.etapas.map { if (it.id == "aco") it.copy(limitePorTamanho = mapOf("tam.p" to Limite(0, 2))) else it })
        val x = Fechando(m).comeca().faz("Marmita", "G,", "Frango", "1 2 4", "Repetir com mudança", "Tamanho", "P,")
        assertEquals(x.texto, "aco", x.p.montagem.etapaId); assertFalse(x.texto, "✓ Feijão" in x.texto); assertTrue(x.texto, "✓ Frango" in x.texto)
        x.diz("1"); assertTrue(x.texto, "✓ Arroz" in x.texto); assertFalse(x.texto, "✓ Salada" in x.texto)
    }

    @Test fun queroCalabresaEscolheACalabresa() {
        val c = Fechando(marmita()).comeca()
        c.diz("quero marmita"); val tamanho = c.opcoes.size; assertTrue(c.texto, tamanho >= 3)
        c.diz("me vê a G"); assertTrue(c.texto, c.p.montagem.rascunho!!.escolhas.porEtapa.isNotEmpty())
        val antes = c.p.montagem.rascunho!!.escolhas; c.diz("quero camarão"); assertEquals("o que não tem não escolhe nada", antes, c.p.montagem.rascunho!!.escolhas)
        val x = Fechando(hamburguer()).comeca().faz("X-salada", "Tirar ingrediente"); assertEquals(Tela.INGREDIENTES, x.p.montagem.tela)
        val tirando = x.p.montagem; x.diz("quero cebola"); assertEquals("querer cebola não é tirar cebola", tirando.marcados, x.p.montagem.marcados)
        assertNull("fechar o pedido não é pergunta de horário", respostaDaCasa("quero fechar", loja))
    }

    @Test fun opcaoDoMenuEmPalavras() {
        for (d in listOf("vou querer outra igual", "quero ver o cardapio", "fazer pedido", "quero uma marmita", "marmita", "quanto e a marmita?", "tem de frango?", "me ve duas marmitas")) assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja))
        for (d in listOf("repetir", "o mesmo de sempre", "quero repetir o ultimo")) assertEquals(d, EmPalavras.REPETIR, menuEmPalavras(d, loja))
        for (d in listOf("quero falar com alguem", "atendente por favor", "tem algum humano ai")) assertEquals(d, EmPalavras.PESSOA, menuEmPalavras(d, loja))
        for (d in listOf("nao quero mais", "cancelar pedido", "aceita cartao?", "qual a taxa pro centro", "banana", "7", "")) assertNull(d, menuEmPalavras(d, loja))
    }

    /** Casa sem receber não pode prometer prazo de entrega nem de retirada; aberta continua informando o prazo. */
    @Test fun semPrazoQuandoACasaNaoEstaRecebendo() {
        val m = marmita()
        val fechada = Fechando(m, "2026-12-25T22:00:00", oDiaTodo(m).map { it.copy(aceitaDe = 660, entregaDe = 660, aceitaAte = 840) }).loja
        val pausada = loja.copy(casa = loja.casa.copy(parada = true))
        for (semReceber in listOf(fechada, pausada)) {
            assertFalse(semReceber.recebendo)
            val taxa = respostaDaCasa("entrega no centro?", semReceber)!!
            assertEquals("🛵 Entregamos em Centro (R$ 5,00).", taxa)
            assertFalse(taxa, "Leva de" in taxa || "min." in taxa)
            val minimo = respostaDaCasa("entrega no centro?", semReceber.copy(minimoCents = 2000))!!
            assertEquals("🛵 Entregamos em Centro (R$ 5,00). Pedido mínimo para entrega: R$ 20,00.", minimo)
            val local = respostaDaCasa("onde fica?", semReceber)!!
            assertEquals("🏠 Ficamos em Rua do Mercado, 10. Dá para retirar na casa.", local)
            assertFalse(local, "min." in local || "fica pronto" in local)
        }
        // Contraexemplo: com a casa recebendo, o prazo continua saindo normalmente.
        assertTrue(respostaDaCasa("entrega no centro?", loja)!!.contains("Leva de 40 a 60 min."))
        assertTrue(respostaDaCasa("onde fica?", loja)!!.contains("fica pronto em 20 a 30 min."))
    }

    /** Vaga de emprego, currículo, fiscal e fornecedor chamam a casa com ou sem pedido aberto; perguntas de comida seguem iguais. */
    @Test fun vagaEmpregoFiscalEComercialChamamPessoaSemQuebrarPedidos() {
        val assuntosDaCasa = listOf(
            "tem vaga de emprego?",
            "tem vaga pra motoboy?",
            "bom dia, voces estao contratando?",
            "voces contratam cozinheiro?",
            "ta precisando de motoboy?",
            "procuro emprego",
            "posso mandar meu curriculo?",
            "quero trabalhar com voces",
            "estou procurando trabalho",
            "voces emitem nota fiscal?",
            "manda o boleto",
            "sou fornecedor de verduras",
            "sou representante comercial",
        )
        for (d in assuntosDaCasa) {
            assertEquals("sem pedido: $d", EmPalavras.PESSOA, menuEmPalavras(d, loja, temPedido = false))
            assertEquals("com pedido: $d", EmPalavras.PESSOA, menuEmPalavras(d, loja, temPedido = true))
            assertTrue("rajada no menu: $d", dizAlgoDoMenu(d))
        }
        // Contraexemplos: PEDIR_TALVEZ intacto, "vaga" sozinha/estacionar e "trabalham com" seguem como antes.
        assertEquals(EmPalavras.PEDIR, menuEmPalavras("tem marmita?", loja))
        assertEquals(EmPalavras.PEDIR, menuEmPalavras("qual o valor?", loja))
        assertEquals(EmPalavras.PEDIR, menuEmPalavras("tem vaga pra estacionar?", loja))
        assertNull("vaga sozinha não conta", menuEmPalavras("vaga", loja))
        assertEquals(EmPalavras.PEDIR, menuEmPalavras("quero fazer um pedido com nota fiscal", loja))
        for (d in listOf("manda no meu trabalho", "quero pro trabalho", "vou trabalhar, manda logo", "quero uma marmita pra levar pro trabalho")) {
            assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja))
        }
        assertEquals(EmPalavras.PEDIR, menuEmPalavras("voces trabalham com marmita?", loja))
        assertNull("trabalham com cartão cai na dúvida pronta", menuEmPalavras("voces trabalham com cartao?", loja))
    }

    /** Turno da madrugada às 20h da véspera sai como "amanhã" e só quando há item à venda, igual a Listas.aindaHoje. */
    @Test fun madrugadaAs20hDizAmanhaESoComItemAVenda() {
        fun cardapioMadrugada(comItem: Boolean) = CardapioDaCasa(
            cardapios = listOf(Cardapio("mad", "Madrugada", TipoCardapio.PRINCIPAL)),
            categorias = listOf(Categoria("cat-mad", "mad", "Lanches")),
            itens = if (comItem) listOf(Item("lanche", "cat-mad", "X-tudo", precoCents = 2_400)) else emptyList(),
        )
        // 31/12/2026 é quinta-feira (diaIso = 4); 00h30..04h00 da madrugada seguinte = 1470..1680.
        val turnos = listOf(Turno("mad-4", "mad", 4, 1_470, 1_470, 1_680))
        fun lojaEm(quando: String, comItem: Boolean = true, listaTurnos: List<Turno> = turnos): LojaNoTurno {
            val agora = hora(quando)
            return LojaNoTurno(casa = casaNoTurno(cardapioMadrugada(comItem), listaTurnos, CasaAgora(), agora, SP), agora = agora)
        }
        val as20h = lojaEm("2026-12-31T20:00:00", comItem = true)
        assertEquals("🕐 Madrugada: amanhã a partir das 0h30.", horarioDaCasa(as20h))
        assertEquals("🕐 Madrugada: amanhã a partir das 0h30.", respostaDaCasa("que horas abre?", as20h))
        assertEquals(listOf("Madrugada: amanhã a partir das 0h30"), Listas(as20h.casa).aindaHoje())
        assertNull("cardápio sem item à venda não é prometido", horarioDaCasa(lojaEm("2026-12-31T20:00:00", comItem = false)))
        // Contraexemplos: depois da meia-noite (00h10 de 01/01) já é "hoje"; turno no mesmo dia às 18h também é "hoje".
        assertEquals("🕐 Madrugada: hoje a partir das 0h30.", horarioDaCasa(lojaEm("2027-01-01T00:10:00")))
        assertEquals("🕐 Madrugada: hoje a partir das 18h.", horarioDaCasa(lojaEm("2026-12-31T15:00:00", listaTurnos = listOf(Turno("noite-4", "mad", 4, 1_080, 1_080, 1_380)))))
    }

    /** Pergunta de funcionamento sobre outro dia nunca responde sim nem não; antecipa hoje se aberta ou se ainda abre hoje. */
    @Test fun perguntaSobreOutroDiaMandaFalarComACasa() {
        val c = marmita()
        val id = c.cardapios.single().id
        val turnoAlmoco = listOf(Turno("m4", id, 4, 600, 660, 840))
        val turnoJantar = listOf(Turno("m4-j", id, 4, 1_080, 1_110, 1_320))
        fun lojaEm(quando: String, turnos: List<Turno>, casa: CasaAgora = CasaAgora(), cardapio: CardapioDaCasa = c): LojaNoTurno {
            val agora = hora(quando)
            return LojaNoTurno(casa = casaNoTurno(cardapio, turnos, casa, agora, SP), agora = agora)
        }
        val aberta = lojaEm("2026-12-24T12:00:00", turnoAlmoco)
        val abreHoje = lojaEm("2026-12-24T15:00:00", turnoJantar)
        val fechada = lojaEm("2026-12-24T22:30:00", turnoJantar)
        val pausada = lojaEm("2026-12-24T12:00:00", turnoAlmoco, CasaAgora(pausa = Pausa.AteEuVoltar))
        val perguntas = listOf(
            "vao abrir amanha?",
            "vai abrir no natal?",
            "abre no natal?",
            "que horas abre dia 31?",
            "abrem no feriado?",
            "funciona domingo?",
            "abre no ano novo?",
            "vai abrir na vespera?",
        )
        val simOuNao = Regex("\\b(sim|n[aã]o)\\b", RegexOption.IGNORE_CASE)
        for (p in perguntas) {
            assertFalse("não deve cair em OUTRA_HORA: $p", falaDeOutraHora(p))
            val rAberta = respostaDaCasa(p, aberta)!!
            assertEquals(p, "🕐 Marmitas: agora, até as 14h.\n${TextosDaCasa.OUTRO_DIA}", rAberta)
            assertFalse(p, simOuNao.containsMatchIn(rAberta))
            assertEquals(p, "🕐 Marmitas: hoje a partir das 18h.\n${TextosDaCasa.OUTRO_DIA}", respostaDaCasa(p, abreHoje))
            val rFechada = respostaDaCasa(p, fechada)!!
            assertEquals(p, TextosDaCasa.OUTRO_DIA, rFechada)
            assertFalse(p, simOuNao.containsMatchIn(rFechada))
            assertEquals("pausada não promete hoje: $p", TextosDaCasa.OUTRO_DIA, respostaDaCasa(p, pausada))
        }
        // Contraexemplos: pergunta sem outro dia fica igual; pedido pra outro dia segue em OUTRA_HORA.
        assertEquals("🕐 Marmitas: agora, até as 14h.", respostaDaCasa("que horas abre?", aberta))
        assertEquals("🕐 Marmitas: agora, até as 14h.", respostaDaCasa("bom dia, que horas abre?", aberta))
        assertNull(respostaDaCasa("que horas abre?", fechada))
        for (outraHora in listOf("quero pra amanha", "encomendar pra ceia")) {
            assertNull(outraHora, respostaDaCasa(outraHora, aberta))
            assertTrue(outraHora, falaDeOutraHora(outraHora))
        }
        // Dia da semana no nome de um item do cardápio não conta; o mesmo dia fora do nome do item continua contando.
        val comFeijoadaDeDomingo = c.copy(itens = c.itens + Item("feijoada-dom", "cat", "Feijoada de domingo", precoCents = 2_800))
        val lojaDomingo = lojaEm("2026-12-24T12:00:00", turnoAlmoco, cardapio = comFeijoadaDeDomingo)
        assertEquals("🕐 Marmitas: agora, até as 14h.", respostaDaCasa("que horas abre? quero feijoada de domingo", lojaDomingo))
        assertEquals("🕐 Marmitas: agora, até as 14h.\n${TextosDaCasa.OUTRO_DIA}", respostaDaCasa("funciona domingo?", lojaDomingo))
    }

    /** Pedido inteiro numa mensagem não vira dúvida só por citar "pix"; perguntas e recados seguem iguais. */
    @Test fun pedidoInteiroNumaMensagemAbreOCardapioSemVirarDuvida() {
        val frase = "quero 2 marmitas de frango, rua das flores 120, pix"
        assertTrue(pedidoEmFrase(frase, loja))
        assertTrue("quem avisa como vai pagar está pedindo", pedidoEmFrase("quero 2 marmitas, vou pagar no pix", loja))
        assertTrue(pedidoEmFrase("quero 2 marmitas pra pagar no pix", loja))
        // O número é do pix, do pedido ou da informação, e não da marmita: continua dúvida.
        for (fala in listOf(
            "me manda um pix pra eu pagar a marmita", "manda o pix do pedido 12 pra eu pagar a marmita",
            "quero uma informacao pra pagar a marmita no pix", "quero pagar 2 marmitas no pix",
        )) assertFalse(fala, pedidoEmFrase(fala, loja))
        assertTrue(pedidoEmFrase("quero uma marmita, quero pagar no cartao", loja))
        assertEquals(EmPalavras.PEDIR, menuEmPalavras(frase, loja))

        // Contraexemplos: dúvidas reais continuam retornando null no menu e mantendo a resposta pronta.
        for (duvida in listOf("aceita pix?", "quero saber se aceita cartao", "qual a taxa de entrega", "entrega no centro?", "quero saber a taxa de entrega da marmita", "quero marmita, aceita pix? sou do centro",
            "queria ver a taxa de entrega da marmita", "valor da entrega da marmita", "manda o pix pra eu pagar a marmita", "quero pagar a marmita no pix")) {
            assertFalse("não é pedido inteiro: $duvida", pedidoEmFrase(duvida, loja))
            assertNull("deve cair na resposta pronta: $duvida", menuEmPalavras(duvida, loja))
            assertTrue("resposta pronta continua: $duvida", respostaDaCasa(duvida, loja) != null)
        }

        // Ordem preservada: recado de pedido aberto, negação e pessoa continuam vencendo antes.
        assertEquals(EmPalavras.RECADO, menuEmPalavras("quero sem cebola", loja, temPedido = true))
        assertEquals(EmPalavras.RECADO, menuEmPalavras("quero 2 marmitas sem cebola, pix", loja, temPedido = true))
        assertNull(menuEmPalavras("nao quero marmita, pix", loja))
        assertEquals(EmPalavras.PESSOA, menuEmPalavras("quero falar com atendente sobre a marmita, pix", loja))
    }

    @Test fun jeitoDeReceberFaladoDepoisDoPedido() {
        val busca = setOf(Recebimento.RETIRADA); val leva = setOf(Recebimento.ENTREGA)
        for (d in listOf("vou buscar ai", "posso retirar?", "vou passar ai pra pegar", "prefiro buscar", "ja posso ir buscar?", "posso buscar?", "vou buscar", "passo ai pra pegar",
            "eu mesmo busco", "vou buscar a minha marmita", "vou buscar o pedido", "to indo ai buscar", "e pra retirar", "retirada", "nao precisa entregar, vou buscar",
            "meu marido vai passar ai pra pegar", "vou querer retirar", "vou ter que buscar", "vou dar um pulo ai pra pegar", "nao vou querer entrega")) assertEquals(d, busca, recebimentoFalado(d, loja))
        for (d in listOf("pode entregar aqui em casa?", "manda entregar", "da pra entregar?", "manda aqui em casa", "pode trazer aqui?", "prefiro entrega", "pode ser entrega?",
            "quero que entreguem", "manda o motoboy", "manda pelo motoboy", "tem como ser entregue?", "quero receber em casa", "nao vou poder buscar",
            "nao da pra buscar", "nao da pra eu buscar hoje", "nao tem como ir buscar",
            "nao vou poder passar ai pra pegar", "nao da pra buscar. tem motoboy?", "nao da pra buscar, podem entregar?")) assertEquals(d, leva, recebimentoFalado(d, loja))
        for (d in listOf("nao da pra buscar?", "nao tem como ir buscar?", "nao da pra buscar hoje?")) assertEquals("com ? é pergunta: $d", busca, recebimentoFalado(d, loja))
        for (d in listOf("nao tem jeito vou buscar ai", "nao tem como vou ter que buscar", "nao da vou buscar ai", "nao tem jeito vou passar ai pra pegar", "nao, vou buscar"))
            assertEquals("o vou começa outra ideia: $d", busca, recebimentoFalado(d, loja))
        assertEquals(leva, recebimentoFalado("nao da pra entregar", loja))
        for (d in listOf("qual a taxa de entrega?", "entrega no centro?", "onde fica?", "voces entregam?", "tem entrega?", "faz entrega?", "onde posso retirar?", "onde e pra buscar?",
            "tem taxa pra retirar?", "quero fazer um pedido pra retirar", "quero 2 marmitas pra buscar", "vou querer uma marmita, vou buscar", "me ve 2 marmitas que eu vou buscar",
            "pode retirar a cebola?", "vou buscar o troco", "vou buscar meu filho na escola", "manda o pix aqui", "manda aqui a chave pix", "quanto tempo demora?"))
            assertEquals(d, emptySet<Recebimento>(), recebimentoFalado(d, loja))
        assertEquals("na dúvida entre os dois", busca + leva, recebimentoFalado("posso buscar ou voces podem entregar?", loja))
    }

    @Test fun soAvisaQueVaiBuscar() {
        for (d in listOf("vou buscar", "ja posso ir buscar?", "posso buscar?", "oi, vou passar ai pra pegar", "vou buscar o meu pedido daqui a pouco", "vou buscar, ja ta pronto?",
            "vou buscar as 2 marmitas as 19h", "posso buscar um pouco mais tarde?"))
            assertTrue(d, soVaiBuscar(d))
        for (d in listOf("vou buscar, separa talher", "posso buscar? me manda a chave pix", "vou buscar, poe mais uma coca")) assertFalse(d, soVaiBuscar(d))
    }

    /** Em rajada, antes de a resposta anterior sair, a troca do jeito de receber não pode ser engolida. */
    @Test fun trocaDoJeitoDeReceberNaoSomeNaRajada() {
        for (d in listOf("vou passar ai pra pegar", "manda o motoboy", "pode trazer aqui?")) { assertTrue(d, falaDeMudanca(d)); assertTrue(d, dizAlgoDoMenu(d)) }
    }

    @Test fun casaSemRetiradaDizQueNaoTem() {
        val so = loja.copy(retirada = null)
        for (d in listOf("posso retirar ai?", "da pra buscar?", "tem retirada?")) assertEquals(d, "Não temos retirada, só entrega.", respostaDaCasa(d, so))
        assertEquals("Não temos retirada, só entrega.\n🏠 Ficamos em Rua do Mercado, 10.", respostaDaCasa("onde posso retirar?", so))
        assertEquals("🏠 Ficamos em Rua do Mercado, 10.", respostaDaCasa("onde fica?", so))
        // Sem entrega também, não se promete "só entrega".
        assertEquals("🏠 Ficamos em Rua do Mercado, 10.", respostaDaCasa("posso retirar ai?", so.copy(entrega = null)))
        assertEquals("🏠 Ficamos em Rua do Mercado, 10.", respostaDaCasa("posso retirar ai?", so.copy(bairros = emptyList())))
    }

    @Test fun quantoTempoPraFicarPronto() {
        val q = "quanto tempo pra ficar pronto?"
        val dois = loja.copy(bairros = loja.bairros.take(2))
        val daEntrega = "🛵 Entregamos em Centro (R$ 5,00) e Jardim América (R$ 6,00). Leva de 40 a 60 min."
        val daRetirada = "🏠 Para retirar, fica pronto em 20 a 30 min."
        for (soBusca in listOf(dois.copy(entrega = null), dois.copy(bairros = emptyList()))) assertEquals(daRetirada, respostaDaCasa(q, soBusca))
        assertEquals("🏠 Não fazemos entrega. Dá para retirar na casa.", respostaDaCasa("voces entregam?", dois.copy(entrega = null)))
        assertEquals("$daEntrega\n$daRetirada", respostaDaCasa(q, dois))
        assertEquals(daRetirada, respostaDaCasa(q, dois, Recebimento.RETIRADA))
        assertEquals(daEntrega, respostaDaCasa(q, dois, Recebimento.ENTREGA))
        assertEquals("quem pergunta da entrega recebe a entrega", daEntrega, respostaDaCasa("qual a taxa de entrega?", dois, Recebimento.RETIRADA))
        assertEquals("quem pergunta de buscar não lê o prazo duas vezes", 1, respostaDaCasa("quanto tempo pra retirar?", dois)!!.split("fica pronto").size - 1)
        val pausada = dois.copy(casa = dois.casa.copy(parada = true))
        assertEquals("🏠 Dá para retirar na casa.", respostaDaCasa(q, pausada.copy(entrega = null)))
        assertEquals("🏠 Dá para retirar na casa.", respostaDaCasa(q, pausada, Recebimento.RETIRADA))
        assertFalse(respostaDaCasa(q, pausada)!!, "min." in respostaDaCasa(q, pausada)!!)
    }

    @Test fun perguntarSeEOMesmoNaoRefazOUltimoPedido() {
        for (d in listOf(
            "a mistura e a mesma de ontem?", "o preco ainda e o mesmo?", "o tamanho e o mesmo?", "e a mesma massa?", "vcs repetem a mistura?",
            "o cardapio e o mesmo de ontem?", "o preco e o mesmo", "a mistura e a mesma",
            "a carne e a mesma de ontem", "o feijao e o mesmo", "o almoco e o mesmo de ontem", "o mesmo endereco", "quero o mesmo endereco",
        )) for (temPedido in listOf(false, true)) assertEquals("$d $temPedido", EmPalavras.PEDIR, menuEmPalavras(d, loja, temPedido))
        for (d in listOf(
            "repetir", "o mesmo de sempre", "quero o mesmo", "manda o mesmo de ontem", "o mesmo de ontem", "igual ao ultimo", "pode repetir?",
            "da pra repetir o ultimo pedido?", "quero a mesma de ontem", "e o mesmo de sempre",
            "vou querer o mesmo", "manda o mesmo de sempre no mesmo endereco", "o pedido e o mesmo de sempre", "quero talher e o mesmo de sempre",
            "oi e o mesmo de sempre",
            "hoje e o mesmo de sempre", "hj e o mesmo de ontem", "o meu e o mesmo", "o meu e o mesmo de sempre", "a minha e a mesma",
            "almoco e o mesmo de sempre", "aqui e o mesmo de sempre", "tudo e o mesmo de sempre", "sim e o mesmo de sempre", "isso e o mesmo de sempre",
            "opa e o mesmo de sempre", "sexta e o mesmo de sempre", "obrigada e o mesmo", "obrigado e o mesmo", "coca e o mesmo de sempre",
        )) assertEquals(d, EmPalavras.REPETIR, menuEmPalavras(d, loja))
        // "De sempre" não faz do preço, do endereço nem da pergunta um pedido.
        for (d in listOf(
            "o preco e o mesmo de sempre", "o endereco e o mesmo de sempre", "o horario e o mesmo de sempre", "a taxa e a mesma de sempre", "almoco e o mesmo de sempre?",
        )) assertNotEquals(d, EmPalavras.REPETIR, menuEmPalavras(d, loja))
    }

    @Test fun naoPrecisaDeTalherNaoDesfazOPedido() {
        for (d in listOf(
            "quero uma marmita m de frango, nao precisa de talher", "boa noite, quero uma marmita m. nao precisa de troco", "quero uma marmita, nao quero salada",
            "quero uma marmita, nao coloca cebola", "nao esquece: quero 2 marmitas", "quero 2 marmitas, nao esquece o talher", "2 marmitas, nao precisa mandar sacola nem guardanapo",
            "quero uma marmita sem cebola, pix, nao precisa de troco",
        )) assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja))
        assertEquals(EmPalavras.PESSOA, menuEmPalavras("uma marmita, quero falar com alguem, nao precisa de talher", loja))
        for (d in listOf(
            "nao quero marmita", "nao quero mais a marmita", "nao vou querer a marmita", "quero cancelar a marmita", "desisti da marmita", "quero reclamar da marmita",
            "nao quero salada na marmita", "nao precisa de talher", "nao precisa de troco", "quero uma marmita, nao quero mais o refri", "quero uma marmita, nao precisa de troco, cancela a outra",
            "nao precisa mais, quero cancelar a marmita", "era uma marmita de frango, nao de bife",
        )) assertNull(d, menuEmPalavras(d, loja))
        // Com pedido na casa, a regra é a de antes.
        assertNull(menuEmPalavras("quero uma marmita m, nao precisa de talher", loja, temPedido = true))
        assertEquals(EmPalavras.RECADO, menuEmPalavras("quero uma marmita, nao coloca cebola", loja, temPedido = true))
    }

    @Test fun quantidadeComPratoOuSaborEhPedido() {
        for (d in listOf("2 marmitas g, pix", "2x marmita g no pix", "uma marmita m pra entregar no centro", "uma marmita m pra retirar", "uma marmita, vou pagar no dinheiro")) {
            assertTrue(d, pedidoEmFrase(d, loja)); assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja))
        }
        for (d in listOf(
            "aceita pix?", "quanto a entrega no centro?", "aceita pix pra 2 marmitas", "voces entregam 2 marmitas no centro", "uma marmita, voces entregam no centro", "quanto a entrega de 2 marmitas no centro",
            "quanto fica 2 marmitas no pix", "posso pagar 2 marmitas no pix", "boa tarde, entrega de marmita no centro", "pagamento da marmita no pix", "uma marmita, demora muito", "uma marmita, onde fica", "2 marmitas g, aceita pix?", "troco pra 100",
        )) { assertFalse(d, pedidoEmFrase(d, loja)); assertNull(d, menuEmPalavras(d, loja)); assertNotNull(d, respostaDaCasa(d, loja)) }
        val pizzaria = Fechando(pizza()).loja
        for (d in listOf("uma calabresa grande e um guarana 2l, troco pra 100", "manda uma calabresa grande, troco pra 100", "2 de calabresa, pix", "uma calabresa", "uma portuguesa e uma calabresa pra entregar no centro"))
            assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, pizzaria))
        for (d in listOf("aceita pix na calabresa?", "nao quero calabresa", "tem calabresa, aceita pix?")) assertNull(d, menuEmPalavras(d, pizzaria))
        // Sabor desligado não é da casa. Com pedido nela, o sabor continua sendo recado.
        assertNull(menuEmPalavras("uma calabresa", Fechando(pizza().opcao("sab.calabresa") { it.copy(ativa = false) }).loja))
        assertEquals(EmPalavras.RECADO, menuEmPalavras("manda uma calabresa", pizzaria, temPedido = true))
        assertNull(menuEmPalavras("uma calabresa", pizzaria, temPedido = true)); assertNull(menuEmPalavras("2 marmitas g, pix", loja, temPedido = true))
    }

    @Test fun fraseComOPedidoInteiroSeReconhece() {
        val pizzaria = Fechando(pizza()).loja
        for (d in listOf(
            "quero 2 marmitas", "marmita sem salada", "marmita com frango", "uma marmita", "marmita grande de frango", "boa noite, marmita com frango", "marmita g, frango, arroz. cartao na entrega", "as 2 marmitas, pix", "marmita com frango, troco pra 20", "quero uma marmita, nao precisa de talher",
        )) { assertTrue(d, escreveOPedido(d, loja)); assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja)) }
        for (d in listOf("calabresa sem cebola", "calabresa com borda", "uma calabresa", "quero calabresa e portuguesa")) { assertTrue(d, escreveOPedido(d, pizzaria)); assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, pizzaria)) }
        // Mensagem enorme: a saudação nem é procurada. A busca dela levava quase meio segundo com vírgulas e estourava a pilha com "oi".
        for (longo in listOf("oi ".repeat(1_360), "x" + " pf".repeat(1_360))) assertFalse(escreveOPedido(longo, loja))
        val antes = System.nanoTime(); repeat(10) { assertFalse(escreveOPedido("sim" + ",".repeat(3_990), loja)) }
        assertTrue("linear", System.nanoTime() - antes < 1_500_000_000L)
        for (d in listOf(
            "marmita", "boa noite, marmita", "oi, marmita, por favor", "marmita, obrigada", "quero marmita", "cardapio", "quero pedir", "tem marmita?", "quero fazer um pedido", "sem cebola", "quanto fica 2 marmitas", "voces fazem marmita com bife", "2 marmitas, aceita pix?",
            "quero saber o valor da marmita", "rua das flores, 120",
        )) assertFalse(d, escreveOPedido(d, loja))
        assertFalse(escreveOPedido("calabresa", pizzaria)); assertFalse(escreveOPedido("tem calabresa com borda?", pizzaria))
        // Com pedido na casa, "calabresa sem cebola" é recado, e não compra.
        assertNull(menuEmPalavras("calabresa com borda", pizzaria, temPedido = true))
    }

    /** O aviso promete que o recado vai no fim: o resumo sempre oferece a observação, na entrega e na retirada. */
    @Test fun oResumoSempreOfereceAObservacao() {
        for (jeito in listOf("Entregar", "Retirar")) {
            val c = marmitaPronta().faz("Finalizar", jeito); if (jeito == "Entregar") c.faz("Centro", "Rua das Flores, 120", "Está certo"); c.faz("Pix")
            assertEquals(Parte.RESUMO, c.parte); assertTrue(c.texto, "Escrever uma observação" in c.texto)
        }
        val soRetira = marmitaPronta().casa { it.copy(entrega = null, pagamentos = setOf(Pagamento.PIX)) }.faz("Finalizar")
        assertEquals(Parte.RESUMO, soRetira.parte); assertTrue(soRetira.texto, "Escrever uma observação" in soRetira.texto)
    }

    @Test fun aMesmaMisturaNaoRefazOUltimoPedido() {
        for (d in listOf(
            "quero 2 marmitas, a mesma mistura nas duas", "quero 2 marmitas de frango com o mesmo acompanhamento", "2 marmitas, coloca a mesma salada", "coloca a mesma salada",
            "quero 3 marmitas, tudo igual a outra", "2 pizzas, a mesma borda", "queria 2 marmitas, uma de frango e outra igual a outra", "quero o mesmo, uma marmita m",
            "quero uma marmita m, a mesma coisa nas duas",
        )) for (temPedido in listOf(false, true)) assertEquals("$d $temPedido", EmPalavras.PEDIR, menuEmPalavras(d, loja, temPedido))
        for (d in listOf(
            "quero o mesmo", "o mesmo de sempre", "igual ao ultimo", "quero 2 marmitas, o mesmo de sempre", "o mesmo de sempre com a mesma salada", "quero uma marmita igual a ultima",
            "repete as 2 marmitas do ultimo pedido", "quero as mesmas 2 marmitas, repete", "a mesma marmita do ultimo pedido", "o mesmo do ultimo pedido, com a mesma borda",
        )) assertEquals(d, EmPalavras.REPETIR, menuEmPalavras(d, loja))
        // Nunca repetiu: abre o cardápio e, com pedido na casa, segue como recado.
        assertEquals(EmPalavras.PEDIR, menuEmPalavras("manda 1 igual ao de ontem", loja)); assertEquals(EmPalavras.RECADO, menuEmPalavras("manda 1 igual ao de ontem", loja, temPedido = true))
    }

    @Test fun repeteAMisturaComQuantidadeNaoRefazOUltimoPedido() {
        for (d in listOf(
            "quero 2 marmitas, repete a mistura nas duas", "quero 2 marmitas repetindo a carne", "2 marmitas, repete a mesma salada", "quero 2 marmitas, pode repetir a mistura",
            "quero 2 marmitas no endereco de sempre", "2 marmitas m, no lugar de sempre", "quero uma marmita m, pagamento de sempre", "quero 2 marmitas, o mesmo endereco de sempre", "2 marmitas, no pix de sempre",
        )) assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja))
        for (d in listOf("quero 2 marmitas, o mesmo de sempre", "quero 2 marmitas no pix, o mesmo de sempre", "2 marmitas, repete o ultimo", "repete a mistura", "de sempre"))
            assertEquals(d, EmPalavras.REPETIR, menuEmPalavras(d, loja))
    }

    @Test fun eraOuEramJuntoDoPratoEhCorrecao() {
        for (d in listOf("era marmita g", "a marmita era g", "eram 2 marmitas", "era pra ser marmita m")) assertTrue(d, corrigeOPrato(d, loja))
        for (d in listOf("marmita g", "era so isso", "quanto era a marmita?", "ja era", "quero 2 marmitas", "era so isso, quero marmita", "era so isso quero marmita", "ja era hora, quero marmita", "queria uma marmita, era pra levar", "queria uma marmita era pra levar"))
            assertFalse(d, corrigeOPrato(d, loja))
        val lanches = Fechando(hamburguer()).loja
        for (d in listOf("era x salada", "era x-salada", "o x-salada era sem bacon", "x salada, era sem bacon")) assertTrue(d, corrigeOPrato(d, lanches))
    }

    @Test fun cobrarOuNegarOPratoEhSobreOPedidoFeito() {
        for (d in listOf("e a marmita?", "e a marmita", "e a minha marmita g?", "e minha marmita?", "marmita nao e", "a marmita nao e essa", "nao e marmita", "nao e a marmita m, e a g", "marmita g nao e com feijao")) assertTrue(d, corrigeOPrato(d, loja))
        for (d in listOf("e a marmita, quanto e?", "e a marmita custa quanto", "e minha marmita, quanto ficou?", "e marmita?", "e a taxa?", "a marmita nao e picante?", "nao e dia de marmita", "quero a marmita, nao e pra entregar", "quero marmita e a coca")) assertFalse(d, corrigeOPrato(d, loja))
        val lanches = Fechando(hamburguer()).loja
        for (nome in listOf("x salada", "x-salada", "xsalada")) for (d in listOf("e o $nome", "e o $nome?", "e meu $nome?", "$nome nao e", "nao e $nome")) assertTrue(d, corrigeOPrato(d, lanches))
    }

    @Test fun oPixEOMesmoDeSempreNaoRefazOUltimoPedido() {
        for (coisa in listOf("pagamento", "pix", "troco", "rua", "bairro", "telefone", "local", "lugar", "motoboy", "dono")) {
            val d = "o $coisa e o mesmo de sempre"; assertNotEquals(d, EmPalavras.REPETIR, menuEmPalavras(d, loja))
        }
        for (d in listOf("almoco e o mesmo de sempre", "manda o mesmo de sempre no pix", "vou pagar no pix, e o mesmo de sempre")) assertEquals(d, EmPalavras.REPETIR, menuEmPalavras(d, loja))
    }

    @Test fun esfirraAbertaNaoEHorario() {
        var n = 0
        val cardapio = montar(setOf("esfirra")) { "id${n++}" }.comTodosOsPrecos()
        val e = Fechando(cardapio).loja
        // Nome de prato com a palavra sai da frase antes de procurar o horário.
        val sanduiche = cardapio.copy(itens = cardapio.itens + cardapio.itens.first().copy(id = "s", nome = "Sanduíche aberto"))
        assertNull(respostaDaCasa("tem sanduiche aberto?", Fechando(sanduiche).loja))
        for (d in listOf("quero 3 esfirras abertas de carne", "tem esfirra aberta?", "quais as esfirras fechadas?")) {
            assertNull(d, respostaDaCasa(d, e)); assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, e))
        }
        assertTrue(pedidoEmFrase("quero 3 esfirras abertas de carne", e))
        assertTrue(falaDeOutraHora("quero esfirras abertas pra amanha", e))
        for (d in listOf("voces estao abertos?", "ta aberto?", "aberta?", "que horas fecham?", "estao fechados hoje?")) assertTrue(d, respostaDaCasa(d, e)!!.contains("agora, até as "))
        assertNull(respostaDaCasa("como funciona a marmita?", loja)); assertEquals(EmPalavras.PEDIR, menuEmPalavras("como funciona a marmita?", loja))
        for (d in listOf("funciona ate que horas?", "voces funcionam domingo?", "como funciona o horario de voces?")) assertTrue(d, respostaDaCasa(d, loja) != null)
    }

    @Test fun retirarIngredienteSemArtigoETirarDaComida() {
        for (d in listOf("da pra retirar cebola?", "pode retirar tomate?")) {
            assertTrue(d, mexeNoPedido(d, loja)); assertNull(d, respostaDaCasa(d, loja)); assertTrue(d, recebimentoFalado(d, loja).isEmpty())
        }
        for (d in listOf("da pra retirar hoje?", "posso retirar agora?", "posso retirar ai?")) {
            assertFalse(d, mexeNoPedido(d, loja)); assertTrue(d, respostaDaCasa(d, loja) != null)
        }
        assertEquals(setOf(Recebimento.RETIRADA), recebimentoFalado("vou retirar ai", loja))
    }

    @Test fun glutenELactoseSaoComAPessoaMenosNoNomeDoPrato() {
        val pizza = pizza().let { it.copy(itens = it.itens + it.itens.first().copy(id = "sg", nome = "Pizza sem glúten")) }
        val sorvete = pizza().let { it.copy(itens = listOf(it.itens.first().copy(id = "so", nome = "Sorvete"))) }
        for (d in listOf("pizza sem gluten", "tem pizza sem gluten?", "quero 2 pizza sem gluten")) assertFalse(d, falaDeRestricao(d, pizza))
        for (d in listOf("a pizza sem gluten tem lactose?", "isso tem gluten?", "nao posso comer cebola", "meu filho nao pode comer isso", "tem glutem?")) {
            assertTrue(d, falaDeRestricao(d, pizza))
        }
        assertTrue(falaDeRestricao("tem sorvete sem lactose?", sorvete))
        // Sem a casa para olhar, o robô prefere chamar a pessoa.
        assertTrue(falaDeRestricao("tem pizza sem gluten?"))
        for (d in listOf(
            "nao posso comer ai, entregam?", "nao posso comer aqui", "nao posso comer agora", "nao pode comer hoje", "tem leite?", "tem acucar?",
            "tem opcao vegana?", "quero sem carne", "nao posso ir buscar", "o que da pra comer?",
        )) assertFalse(d, falaDeRestricao(d, pizza))
    }

    /** Prato ou categoria que diz a condição continua à venda, e "sou diabético" continua com a pessoa. */
    @Test fun pratoParaDiabeticoNaoParaAVendaENaoCalaQuemEDiabetico() {
        val bolo = pizza().let { it.copy(itens = it.itens + it.itens.first().copy(id = "bd", nome = "Bolo para diabéticos"), categorias = it.categorias.map { c -> c.copy(nome = "Diabético") }) }
        for (d in listOf("quero o bolo para diabeticos", "diabetico")) assertFalse(d, falaDeRestricao(d, bolo))
        for (d in listOf("sou diabetico", "minha mae e diabetica", "quero o bolo para diabeticos, tenho pressao alta")) assertTrue(d, falaDeRestricao(d, bolo))
        // O plural do nome continua sendo o nome, e não solta a frase inteira.
        val um = pizza().let { it.copy(itens = it.itens + it.itens.first().copy(id = "bd", nome = "Bolo para diabético") + it.itens.first().copy(id = "ms", nome = "Marmita sem glúten")) }
        for (d in listOf("quero 2 bolos para diabeticos", "1 bolo para diabetico", "2 marmitas sem gluten")) assertFalse(d, falaDeRestricao(d, um))
        for (d in listOf("2 bolos para diabeticos e minha mae e diabetica", "somos diabeticos", "2 marmitas sem gluten nem lactose", "2 bolos sem gluten")) assertTrue(d, falaDeRestricao(d, um))
    }

    /** "A dona" é quem atende. "A dona Maria" pode ser a vizinha que recebe. */
    @Test fun aDonaSoComNomeNaoEQuemAtende() {
        for (sinal in listOf(",", ".", ";", "!", "?", " ,")) assertTrue(sinal, querFalarComGente("quero falar com a dona$sinal o motoboy me xingou") && pedeGente("quero falar com a dona$sinal o motoboy me xingou"))
        for (fora in listOf("quero falar com a dona maria, o motoboy me xingou", "falar com a dona maria no portao", "chama a dona maria", "chama a dona rita, ela recebe")) assertFalse(fora, querFalarComGente(fora) || pedeGente(fora))
    }

    /** Cada nome do cardápio vira uma regra na hora: duzentos nomes compridos e quase iguais, e a maior mensagem, não podem parar o robô. */
    @Test fun cardapioEnormeEMensagemEnormeNaoParamORobo() {
        fun cardapio(nome: (Int) -> String) = pizza().let { it.copy(itens = it.itens + (0 until 200).map { n -> it.itens.first().copy(id = "n$n", nome = nome(n)) }) }
        val comprido = "bolo ".repeat(15)
        for ((qual, casa) in listOf("quase iguais" to cardapio { "$comprido${1000 + it}" }, "iguais" to cardapio { comprido + "fim" }, "uma letra" to cardapio { "a ".repeat(38) + (1000 + it) })) {
            for (repete in listOf("bolo ", "bolos ", "a ", "es ")) for (fim in listOf("sou diabetico", (1000 until 1200).joinToString(" ") + " fim sou diabetico")) {
                val texto = repete.repeat((4_000 - fim.length) / repete.length) + fim
                val menor = (1..2).minOf { val inicio = System.nanoTime(); assertTrue(qual, falaDeRestricao(texto, casa)); (System.nanoTime() - inicio) / 1_000_000 }
                assertTrue("$qual, '$repete': $menor ms", menor < 2_000)
            }
        }
        // "Pede comida?" monta a regra com os mesmos nomes. A frase para em 160 letras, e o fim que não casa obriga a tentar tudo.
        for ((qual, casa) in listOf("quase iguais" to cardapio { "$comprido${1000 + it}" }, "uma letra" to cardapio { "a ".repeat(38) + (1000 + it) })) {
            val naCasa = Fechando(casa).loja
            for (repete in listOf("2 bolo ", "quero a ", "a ", "bolo de ", "1 pequena de ")) {
                val texto = repete.repeat(150 / repete.length) + "xyz"
                val menor = (1..2).minOf { val inicio = System.nanoTime(); pedeComida(texto, naCasa); (System.nanoTime() - inicio) / 1_000_000 }
                assertTrue("pedeComida, $qual, '$repete': $menor ms", menor < 1_000)
            }
        }
        assertFalse("o nome repetido no cardápio ainda sai da frase", falaDeRestricao("2 bolos para diabeticos", cardapio { "Bolo para diabético" }))
    }

    @Test fun oQueAComidaCausaSoValeComAComidaOuComComer() {
        for (d in listOf(
            "se eu comer isso eu incho", "leite me embrulha o estomago", "minha filha ja quase morreu com amendoim", "nao posso chegar perto de amendoim", "nao posso nem sentir cheiro de peixe",
            "n posso com camarao", "se eu comer camarao vou parar no hospital", "fico sem ar quando como castanha", "o doutor cortou meu sal",
        )) assertTrue(d, contaOQueFazMal(d))
        for (d in listOf(
            "meu dente ta inchado", "lingua ao molho hoje tem?", "quero bolinha de queijo", "carne vermelha nao, quero frango", "nao pode manda sem o queijo", "nao pode vim com ovo mole",
            "nao posso ficar sem esse peixe", "nao posso gastar muito tem ovo?", "to com dor de garganta, manda uma canja de frango", "a crise ta feia, tem frango mais barato?",
            "vou pro hospital trabalhar, manda o frango la", "o frango fica mal passado?", "morro de vontade de comer camarao", "to empolgada pra provar o camarao", "tem gluten?",
        )) assertFalse(d, contaOQueFazMal(d))
    }

    @Test fun opcaoQueSoSeChamaSemGlutenNaoDesligaOAvisoDeSaude() {
        val casa = marmita().let { c -> c.copy(lista = c.lista + OpcaoDaCasa("sg", "Sem glúten"), opcoes = c.opcoes + OpcaoDaEtapa("mis.sg", "mis", "sg")) }
        for (d in listOf("minha filha so come sem gluten", "o molho e sem gluten?", "preciso de tudo sem gluten", "sem gluten?", "quero sem gluten")) {
            assertTrue(d, falaDeRestricao(d, casa))
        }
        assertFalse(falaDeRestricao("sem gluten", casa)); assertFalse(falaDeRestricao("sem gluten.", casa))
        assertTrue(falaDeRestricao("tem contaminacao cruzada?", casa)); assertTrue(falaDeRestricao("o oleo e contaminado?"))
    }

    @Test fun promocaoEDescontoPerguntadosEnsinamAChamarACasa() {
        val linha = "Sobre promoção e desconto, mande *falar com a casa*."
        for (d in listOf(
            "tem promocao?", "tem promocoes hoje", "faz desconto?", "tem cupom?", "faz um descontinho", "vi no status a 20 reais",
            "no ifood ta mais barato", "vi no insta por r$ 15,90", "qual a promocao de hoje?", "queria saber se tem promocao", "tem algum desconto?", "quero um desconto",
        )) {
            assertEquals(d, linha, respostaDaCasa(d, loja))
            assertNull(d, menuEmPalavras(d, loja))
        }
        val pix = respostaDaCasa("tem desconto no pix?", loja)!!
        assertTrue(pix, pix.startsWith("💳 Aceitamos ") && pix.endsWith("\n$linha"))
        for (d in listOf("quero uma marmita", "tem combo?", "quero sem cebola", "o preco e o mesmo")) assertFalse(d, linha in respostaDaCasa(d, loja).orEmpty())
        // Com pedido junto, a linha acompanha o cardápio em vez de tomar o lugar dele.
        for (d in listOf(
            "qual a marmita mais barata?", "qual e a mais barata?", "manda a mais barata", "quanto custa a mais barata?", "tem marmita em promocao?", "marmita com desconto",
            "quero uma marmita com desconto", "vi no insta a marmita a 20 reais", "vi no status marmita 20",
        )) {
            assertTrue(d, falaDePromocao(d, loja))
            assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja))
        }
        assertNull("pergunta de pagamento continua respondida", menuEmPalavras("tem desconto no pix?", loja))
        // Dizer onde viu a casa não pergunta preço.
        for (d in listOf("oi, vi no instagram, queria fazer um pedido", "boa noite, vi voces no instagram", "vi no insta, tem marmita?", "vi no instagram, qual o valor da marmita?", "vi no insta, quero 2 marmitas")) {
            assertFalse(d, falaDePromocao(d, loja)); assertNull(d, respostaDaCasa(d, loja))
        }
        assertFalse(dizAlgoDoMenu("vi voces no instagram"))
        assertEquals(EmPalavras.PEDIR, menuEmPalavras("vi no insta, tem marmita?", loja)); assertNull(menuEmPalavras("boa noite, vi voces no instagram", loja))
        // Com pedido na casa, o menu segue como era: quem responde é a casa.
        assertEquals(EmPalavras.RECADO, menuEmPalavras("oi, tem promocao?", loja, temPedido = true))
        assertTrue(dizAlgoDoMenu("faz desconto?")); assertTrue(dizAlgoDoMenu("tem cupom"))
        // A casa que tem a categoria com o nome mostra o cardápio, como antes.
        val casa = marmita().let { c -> c.copy(categorias = c.categorias.map { it.copy(nome = "Promoção") }) }
        val comPromocao = Fechando(casa).loja
        assertNull(respostaDaCasa("tem promocao?", comPromocao)); assertNull(respostaDaCasa("tem promocoes?", comPromocao))
        assertEquals(EmPalavras.PEDIR, menuEmPalavras("tem promocao?", comPromocao))
        assertEquals(linha, respostaDaCasa("faz desconto?", comPromocao))
    }

    /** Embalagem aberta é queixa, e não pergunta de horário: na espera, a casa precisa saber. */
    @Test fun embalagemAbertaNaoPerguntaOHorario() {
        val loja = Fechando(marmita()).loja
        for (d in listOf("a embalagem tava aberta", "me liga, a embalagem tava aberta", "a marmita veio aberta", "a sacola chegou toda aberta", "as tampas estavam abertas", "o pote de feijao chegou aberto", "a tampa do molho veio aberta",
            "o copo de suco chegou aberto", "a caixa da pizza tava aberta", "a garrafa chegou aberta", "o refri veio aberto", "a sacola tava rasgada e aberta", "a marmita ta toda aberta", "a embalagem ta aberta")) { assertFalse(d, perguntaDeHorario(d, loja)); assertNull(d, respostaDaCasa(d, loja)) }
        for (d in listOf("voces estao abertos?", "a loja ta aberta", "ta aberto?", "tem marmita, ta aberto ai?", "marmitex ta aberto?", "a loja da marmita ta aberta?", "a quentinha ta aberta hoje?", "a casa da marmita esta aberta?", "marmitex esta aberto", "a loja da marmita tava aberta ontem?")) assertTrue(d, perguntaDeHorario(d, loja))
    }

    @Test fun socorroQueENomeNaoChamaACasa() {
        for (d in listOf("entrega pra socorro", "socorro silva", "socorro de oliveira", "socorro batista ramos", "fala com socorro na portaria", "e para socorro")) assertFalse(d, pedeSocorro(d))
        for (d in listOf("socorro", "socorro!", "socorro me ajuda", "socorro minha vo desmaiou", "socorro deu tudo errado", "socorro ta queimando", "socorro ele engasgou", "socorro emergencia", "socorro medico", "socorro incendio", "socorro vizinha", "socorro acidente na porta", "cara, socorro, minha mae caiu", "socorro, manda um medico", "gente socorro meu irmao desmaiou aqui", "socorro manda a ambulancia")) assertTrue(d, pedeSocorro(d))
    }
    @Test fun socorroEPedidoDeGente() {
        for (d in listOf("socorro", "socorro!!!", "socorroooo", "socorro moca", "gente socorro", "me acode", "me acode aqui", "ajuda urgente", "socorro minha mae caiu", "socorro, alguem", "me socorre", "socorro, ta pegando fogo")) assertTrue(d, pedeGente(d))
        for (d in listOf(
            "socorro que delicia", "socorro que fome", "socorro kkkkk", "socorro quero comer tudo isso", "socorro amei a marmita", "gente socorro que coisa boa", "to morrendo de fome socorro", "rua nossa senhora do socorro",
            "bairro do socorro", "sou a socorro", "aqui e a maria do socorro", "fica perto do pronto socorro", "socorro essa farofa e perfeita", "socorro manda uma marmita",
        )) assertFalse(d, pedeGente(d))
    }
}

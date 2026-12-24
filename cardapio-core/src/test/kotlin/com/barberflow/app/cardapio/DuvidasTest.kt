package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dúvida fixa se responde com o cadastro da casa. O que não está cadastrado não se inventa. */
class DuvidasTest {
    private val loja = Fechando(marmita()).loja

    @Test fun comoPaga() {
        for (d in listOf("aceita cartao?", "tem pix?", "quais as formas de pagamento", "tem troco pra 100?")) assertEquals(d, "Aceitamos Pix, cartão e dinheiro.", respostaDaCasa(d, loja))
        assertEquals("Aceitamos Pix.", respostaDaCasa("aceita cartao?", loja.copy(pagamentos = setOf(Pagamento.PIX))))
        assertNull("vale não está no cadastro", respostaDaCasa("aceita vale refeicao?", loja))
        assertNull(respostaDaCasa("aceita cartao?", loja.copy(pagamentos = emptySet())))
    }

    @Test fun ondeEntregaEPorQuanto() {
        val so = loja.copy(bairros = loja.bairros.take(2))
        assertEquals("Entregamos em Centro (R$ 5,00) e Jardim América (R$ 6,00). Leva de 40 a 60 min.", respostaDaCasa("qual a taxa de entrega?", so))
        assertEquals("Entregamos em Jardim América (R$ 6,00). Leva de 40 a 60 min.", respostaDaCasa("entrega no jardim america?", so))
        val cidade = so.copy(bairros = so.bairros + Bairro(OUTRO_BAIRRO, "Outro bairro", 900), minimoCents = 2000)
        assertEquals("Entregamos em Centro (R$ 5,00), Jardim América (R$ 6,00) e outros bairros, com taxa de R$ 9,00. Leva de 40 a 60 min. Pedido mínimo para entrega: R$ 20,00.", respostaDaCasa("voces entregam?", cidade))
        assertEquals("Entregamos na cidade toda, sem taxa. Leva de 40 a 60 min.", respostaDaCasa("tem frete?", so.copy(bairros = listOf(Bairro(OUTRO_BAIRRO, "Outro bairro", 0)))))
        val muitos = so.copy(bairros = (1..9).map { Bairro("b$it", "Vila $it", 100L * it) })
        assertEquals("Entregamos em 9 bairros, com taxa de R$ 1,00 a R$ 9,00. Você escolhe o seu ao fechar o pedido. Leva de 40 a 60 min.", respostaDaCasa("entrega em quais bairros", muitos))
        assertEquals("Não fazemos entrega. Dá para retirar na casa.", respostaDaCasa("faz entrega?", so.copy(entrega = null)))
        assertNull("casa sem bairro cadastrado", respostaDaCasa("faz entrega?", so.copy(bairros = emptyList())))
    }

    @Test fun ondeFicaEAteQueHoras() {
        assertEquals("Ficamos em Rua do Mercado, 10. Para retirar, fica pronto em 20 a 30 min.", respostaDaCasa("onde fica?", loja))
        assertNull(respostaDaCasa("onde fica?", loja.copy(enderecoDaCasa = "", retirada = null)))
        assertTrue(respostaDaCasa("ate que horas voces atendem?", loja)!!.contains(": agora, até as "))
    }

    @Test fun antesDeAEntregaComecarOPrazoNaoEhODeSempre() {
        val m = marmita(); val cedo = Fechando(m, "2026-12-25T08:05:00", oDiaTodo(m).map { it.copy(aceitaDe = 480, entregaDe = 660, aceitaAte = 840) }).loja
        val entrega = respostaDaCasa("quanto tempo demora?", cedo)!!; assertTrue(entrega, entrega.endsWith(" Hoje a entrega começa às 11h."))
        assertEquals("Ficamos em Rua do Mercado, 10. Para retirar, hoje fica pronto a partir das 11h.", respostaDaCasa("onde fica?", cedo))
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
        for (d in listOf("pode deixar na portaria", "entrega na portaria, por favor", "esqueci uma marmita", "manda talher", "muda pra rua nova")) assertTrue(d, recadoDoPedido(d, loja))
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
        for (d in listOf("posso retirar o pedido?", "posso retirar a partir das 19h?", "posso retirar a noite?", "posso retirar a quentinha ai?")) assertTrue(d, respostaDaCasa(d, loja)!!.startsWith("Ficamos em "))
        assertTrue(pedeParaMandar("manda talher por favor", loja)); for (d in listOf("manda uma marmita", "manda o cardapio", "gostaria de pedir", "tem refrigerante?")) assertFalse(d, pedeParaMandar(d, loja))
    }

    @Test fun observacaoEmDoisBaloes() {
        assertEquals("sem cebola, e manda talher", observacaoCom("sem cebola", "e manda talher")); assertEquals("sem cebola, pode mandar talher", observacaoCom("sem cebola", "pode mandar talher?"))
        for (d in listOf("1", "sim", "Confirmar", "nada", "👍", "e entrega mais tarde", "pode ser pras 19h?")) assertNull(d, observacaoCom("sem cebola", d))
        assertNull("não corta pela metade", observacaoCom("a".repeat(MAX_TEXTO - 3), "talher"))
    }

    /** Apertou "Entregar" sem querer: as palavras de retirada valem também na lista de bairros. */
    @Test fun vouBuscarNaListaDeBairrosTrocaParaRetirada() {
        val f = marmitaPronta().faz("Fechar", "Entrega"); assertEquals(Parte.BAIRRO, f.parte)
        f.diz("vou buscar"); assertEquals(Recebimento.RETIRADA, f.p.recebimento); assertEquals(Parte.PAGAMENTO, f.parte)
    }

    @Test fun bairroMaisCompridoVence() {
        val dois = loja.copy(bairros = listOf(Bairro("a", "São José", 500), Bairro("b", "São José Operário", 900)))
        assertTrue(respostaDaCasa("entrega no sao jose operario?", dois)!!.startsWith("Entregamos em São José Operário (R$ 9,00)."))
        assertEquals(Parte.ENDERECO, marmitaPronta().faz("Fechar", "Entrega").diz("no bairro Centro").parte)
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
        val e = marmitaPronta().faz("Fechar").diz("é pra entrega"); assertEquals(Parte.BAIRRO, e.parte)
        val r = marmitaPronta().faz("Fechar").diz("vou buscar"); assertEquals(Parte.PAGAMENTO, r.parte)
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
        for (d in listOf("quero ver o cardapio", "fazer pedido", "quero uma marmita", "marmita", "quanto e a marmita?", "tem de frango?", "me ve duas marmitas")) assertEquals(d, EmPalavras.PEDIR, menuEmPalavras(d, loja))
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
            assertEquals("Entregamos em Centro (R$ 5,00).", taxa)
            assertFalse(taxa, "Leva de" in taxa || "min." in taxa)
            val minimo = respostaDaCasa("entrega no centro?", semReceber.copy(minimoCents = 2000))!!
            assertEquals("Entregamos em Centro (R$ 5,00). Pedido mínimo para entrega: R$ 20,00.", minimo)
            val local = respostaDaCasa("onde fica?", semReceber)!!
            assertEquals("Ficamos em Rua do Mercado, 10. Dá para retirar na casa.", local)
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
}

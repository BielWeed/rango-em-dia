package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "10 mini coxinhas: 10 vezes mesmo?": em nome que já conta peças, o número que pode ser de peças é confirmado antes de cobrar. */
class QuantasVezesTest {
    /** Lista de vários de uma vez, que é a que pergunta a quantidade. */
    private fun casa(vararg itens: Pair<String, Long>) = CardapioDaCasa(
        listOf(Cardapio("c", "Lanches")), listOf(Categoria("cat", "c", "Lanches", variosDeUmaVez = true)),
        itens.mapIndexed { i, (nome, preco) -> Item("i$i", "cat", nome, precoCents = preco, ordem = i) },
    )
    private val coxinhas = "10 mini coxinhas" to 1_200L
    private val lata = "Refrigerante lata" to 600L

    /** Na pergunta "quantas" do primeiro item. */
    private fun quantas(nome: String) = Conversa(casa(nome to 1_200L, lata)).comeca().diz("1").also { assertEquals(Tela.QUANTAS, it.m.tela) }
    private fun Conversa.levou() = carrinho.map { it.quantidade }
    /** A primeira linha do "vezes mesmo?": só o nome em negrito. */
    private val Conversa.pergunta get() = fala.corpo.single()
    private fun Conversa.perguntou() = carrinho.isEmpty() && m.aConfirmar.isNotEmpty()

    @Test fun dezEmDezMiniCoxinhasPerguntaAntesDeLevar() {
        val c = quantas("10 mini coxinhas").diz("10")
        assertEquals(Tela.QUANTAS, c.m.tela); assertTrue(c.carrinho.isEmpty()); assertEquals(listOf(10), c.m.aConfirmar)
        assertTrue("a pergunta não é \"não entendi\"", c.passo is Passo.Mostrar); assertTrue("o 10 de antes não confirma", c.refeita)
        assertEquals(emptyList<String>(), c.m.mostrados)
        assertEquals(
            "*10 mini coxinhas*: 10 vezes mesmo?\n\nDá R$ 120,00.\nCada vez é: *10 mini coxinhas*, R$ 12,00.\n" +
                "Se é isso, mande *10* de novo. Se não, mande quantas vezes você quer, ou *voltar*.\n0 Menu principal",
            c.texto,
        )
        for (dito in listOf("10", "sim", "Sim!", "sim, 10", "10 vezes", "sim 10x")) {
            val d = quantas("10 mini coxinhas").diz("10").diz(dito); assertEquals(dito, listOf(10), d.levou()); assertEquals(Tela.CARRINHO, d.m.tela)
            assertEquals(dito, emptyList<Int>(), d.m.aConfirmar)
        }
        // "1" é uma vez, e não "Fechar pedido"; outro número alto entra direto.
        for ((dito, n) in listOf("1" to 1, "opção 1" to 1, "2" to 2, "20" to 20, "sim, 20" to 20)) {
            val d = quantas("10 mini coxinhas").diz("10").diz(dito); assertEquals(dito, listOf(n), d.levou()); assertEquals(Tela.CARRINHO, d.m.tela); assertTrue(d.passo is Passo.Mostrar)
        }
    }

    @Test fun recadoNaPerguntaDeVezesDizQueNaoAnotou() {
        for (dito in listOf("sem cebola", "capricha no molho", "não quero cebola", "ok, sem cebola")) {
            val c = quantas("10 mini coxinhas").diz("10").diz(dito)
            assertTrue(dito, "Não anotei esse recado. Mande só o número de vezes." in c.texto); assertEquals(dito, listOf(10), c.m.aConfirmar); assertTrue(c.carrinho.isEmpty())
        }
        // Uma palavra, pergunta ou só "sim" e "não" juntos não são recado.
        for (dito in listOf("abc", "sem cebola?", "não quero", "não, sim", "não, isso mesmo")) assertFalse(dito, "Não anotei" in quantas("10 mini coxinhas").diz("10").diz(dito).texto)
    }

    @Test fun quandoPergunta() {
        for ((nome, numeros) in listOf(
            "Hot roll, 8 unidades" to listOf(8, 16), "Combinado 30 pçs" to listOf(10, 30), "10 mini coxinhas" to listOf(10, 99),
            "5 fatias de bolo" to listOf(5, 9), "Cento de coxinha" to listOf(10), "Dúzia de brigadeiro" to listOf(12), "20 brigadeiros" to listOf(10, 20),
            "2 pastéis + coca" to listOf(10), "Kit 4 pessoas, 30 pçs" to listOf(30),
        )) for (n in numeros) {
            val c = quantas(nome).diz("$n"); assertTrue("$nome, $n", c.perguntou()); assertEquals("*$nome*: $n vezes mesmo?", c.pergunta)
        }
        for ((nome, numeros) in listOf(
            "Hot roll, 8 unidades" to listOf(1, 2, 3, 7), "5 fatias de bolo" to listOf(4), "2 pastéis + coca" to listOf(2, 4, 9),
            "Cento de coxinha" to listOf(1, 9), "20 brigadeiros" to listOf(2, 9), "4 queijos" to listOf(4, 10, 50), "Refrigerante 350 ml" to listOf(30),
            "3 carnes" to listOf(3, 12),
        )) for (n in numeros) {
            val c = quantas(nome).diz("$n"); assertEquals("$nome, $n", listOf(n), c.levou())
        }
    }

    @Test fun escreveuUnidadesPerguntaNoLugarDoNaoEntendi() {
        for ((nome, dito, n) in listOf(Triple("10 mini coxinhas", "10 unidades", 10), Triple("2 pastéis + coca", "2 unidades", 2), Triple("Cento de coxinha", "50un", 50))) {
            val c = quantas(nome).diz(dito); assertTrue(dito, c.perguntou()); assertEquals(listOf(n), c.m.aConfirmar); assertTrue(c.passo is Passo.Mostrar); assertTrue(c.refeita)
        }
        assertEquals("*10 mini coxinhas*: 1 vez mesmo?", quantas("10 mini coxinhas").diz("1 unidade").pergunta)
        assertTrue(quantas("10 mini coxinhas").diz("1 unidade").texto.contains("\nDá R$ 12,00.\n"))
        val c = quantas("10 mini coxinhas").diz("10 unidades").diz("10 unidades")
        assertTrue(c.perguntou()); assertTrue(c.passo is Passo.NaoEntendi); assertEquals("Mande só o número de vezes.", c.avisos); assertEquals("*10 mini coxinhas*: 10 vezes mesmo?", c.pergunta)
        assertEquals(listOf(1), c.diz("1").levou())
        // Onde o nome não conta peças, "2 unidades" continua sendo 2.
        assertEquals(listOf(2), quantas("4 queijos").diz("2 unidades").levou())
    }

    @Test fun respostaQueNaoServeContinuaNaMesmaPergunta() {
        for (dito in listOf("o 10", "dez", "3 5", "150", "sim não", "só", "quero", "sim, só")) {
            val c = quantas("10 mini coxinhas").diz("10").diz(dito)
            assertTrue(dito, c.passo is Passo.NaoEntendi); assertEquals(listOf(10), c.m.aConfirmar); assertEquals("*10 mini coxinhas*: 10 vezes mesmo?", c.pergunta)
            assertTrue(c.carrinho.isEmpty())
        }
        // Sem a pergunta na tela, "sim" não quer dizer quantidade.
        assertTrue(quantas("10 mini coxinhas").diz("sim, 10").passo is Passo.NaoEntendi)
        assertTrue(quantas("10 mini coxinhas").diz("sim").passo is Passo.NaoEntendi)
    }

    @Test fun voltarEZeroLargamAPergunta() {
        for (dito in listOf("voltar", "0")) {
            val c = quantas("10 mini coxinhas").diz("10").diz(dito)
            assertEquals(dito, emptyList<Int>(), c.m.aConfirmar); assertTrue(c.carrinho.isEmpty())
        }
        val c = quantas("10 mini coxinhas").diz("10").diz("voltar"); assertEquals(Tela.VARIOS, c.m.tela)
        c.diz("1"); assertEquals("10 mini coxinhas: quantas vezes?", c.fala.titulo); assertEquals("*10 mini coxinhas*: 10 vezes mesmo?", c.diz("10").pergunta)
    }

    @Test fun duvidaNoMeioVoltaParaAPergunta() {
        val c = quantas("10 mini coxinhas").diz("10"); val antes = c.m; val texto = c.texto
        c.deNovo(); assertEquals(antes, c.m); assertEquals(texto, c.texto); assertTrue("foto, áudio ou envio que falhou: não vale o que veio antes", c.refeita)
        assertEquals(listOf(10), c.diz("10").levou())
    }

    @Test fun variosItensMostramCadaUm() {
        fun dois() = Conversa(casa(coxinhas, lata)).comeca().diz("1 2").also { assertEquals(Tela.QUANTAS, it.m.tela) }
        val c = dois().diz("10 3")
        assertTrue(c.perguntou()); assertEquals(listOf(10, 3), c.m.aConfirmar); assertTrue(c.refeita)
        assertEquals(
            "*São essas quantidades mesmo?*\n\n*10 mini coxinhas*: 10 vezes, R$ 120,00\n*Refrigerante lata*: 3 vezes, R$ 18,00\nCada vez é a porção inteira.\n" +
                "Se é isso, mande *10 3* de novo. Se não, mande as quantidades certas, na mesma ordem, ou *voltar*.\n0 Menu principal",
            c.texto,
        )
        for (dito in listOf("10 3", "sim", "sim, 10 3")) assertEquals(dito, listOf(10, 3), dois().diz("10 3").diz(dito).levou())
        assertEquals(listOf(1, 3), dois().diz("10 3").diz("1 3").levou())
        dois().diz("10 3").diz("10").let { assertEquals(MotivoRuim.QUANTIDADES_DIFERENTES, it.motivo); assertEquals(listOf(10, 3), it.m.aConfirmar) }
        // Só o item sem contagem passou de 10: ninguém pergunta nada.
        assertEquals(listOf(2, 30), dois().diz("2 30").levou())
        assertEquals(listOf(9, 3), dois().diz("9 3").levou())
        // Unidades em um dos dois também vira pergunta.
        assertEquals(listOf(2, 3), dois().diz("2 unidades 3").m.aConfirmar)
    }

    @Test fun itemQueAcabouNoMeioNaoRecebeAQuantidadeDoOutro() {
        val c = Conversa(casa(coxinhas, lata)).comeca().diz("1 2").diz("10 3")
        c.muda { it.item("i0") { i -> i.copy(acabou = Acabou(null)) } }.diz("sim")
        assertTrue(c.carrinho.isEmpty()); assertEquals(emptyList<Int>(), c.m.aConfirmar); assertEquals(Tela.QUANTAS, c.m.tela)
        assertEquals("Refrigerante lata: quantas unidades?", c.fala.titulo)
        assertEquals(listOf(2), c.diz("2").levou())
    }

    @Test fun mudarQuantidadeSoPerguntaParaAumentar() {
        fun naQuantidade(vezes: String) = quantas("10 mini coxinhas").diz(vezes).also { c -> c.diz(c.numero("Mudar quantidade")); assertEquals(Tela.QUANTIDADE, c.m.tela) }
        val c = naQuantidade("2").diz("10")
        assertEquals(listOf(2), c.levou()); assertEquals(listOf(10), c.m.aConfirmar); assertTrue(c.refeita)
        assertEquals(
            "*10 mini coxinhas*: 10 vezes mesmo?\n\nDá R$ 120,00.\nCada vez é: *10 mini coxinhas*, R$ 12,00.\n" +
                "Se é isso, mande *10* de novo. Se não, mande quantas vezes você quer, ou *voltar*.\n0 Menu principal",
            c.texto,
        )
        assertEquals(listOf(10), c.diz("10").levou()); assertEquals(Tela.CARRINHO, c.m.tela)
        assertEquals(listOf(1), naQuantidade("2").diz("10").diz("1").levou())
        naQuantidade("2").diz("10").diz("voltar").let { assertEquals(listOf(2), it.levou()); assertEquals(Tela.CARRINHO, it.m.tela); assertEquals(emptyList<Int>(), it.m.aConfirmar) }
        assertEquals(listOf(3), naQuantidade("2").diz("3").levou())
        // Para baixo entra direto, mesmo alto.
        val alto = quantas("10 mini coxinhas").diz("15").diz("15"); alto.diz(alto.numero("Mudar quantidade"))
        assertEquals(listOf(11), alto.diz("11").levou())
        // "8 unidades" sem aumentar continua não entendido, como era.
        naQuantidade("9").diz("8 unidades").let { assertTrue(it.passo is Passo.NaoEntendi); assertEquals(listOf(9), it.levou()); assertEquals(emptyList<Int>(), it.m.aConfirmar) }
        naQuantidade("2").diz("8 unidades").let { assertEquals(listOf(8), it.m.aConfirmar); assertEquals(listOf(2), it.levou()) }
    }

    @Test fun oPrecoDaPerguntaEODoCarrinho() {
        val c = Conversa(hamburguer().item("xis") { it.copy(nome = "10 mini burgers") }).comeca().escolhe("10 mini")
        c.diz(c.numero("Colocar adicionais")).escolhe("Bacon,"); c.diz(c.numero("Pronto, pode seguir"))
        assertEquals(3_000L, c.carrinho.single().unidadeCents)
        c.diz(c.numero("Mudar quantidade")).diz("10")
        assertTrue(c.texto, c.texto.contains("\nDá R$ 300,00.\nCada vez é: *10 mini burgers*, R$ 30,00.\n"))
        assertEquals(30_000L, c.diz("10").total)
    }

    @Test fun vezesEPorcoesEscritas() {
        for ((dito, n) in listOf("2 vezes" to 2, "1 vez" to 1, "2 porções" to 2, "2 porcoes" to 2, "1 porção" to 1, "duas vezes" to 2, "uma vez" to 1, "três vezes" to 3, "2vezes" to 2)) {
            assertEquals(dito, listOf(n), quantas("Coxinha").diz(dito).levou())
            val c = quantas("Coxinha").diz("5"); c.diz(c.numero("Mudar quantidade")); assertEquals(dito, listOf(n), c.diz(dito).levou())
        }
        // Escrito por extenso também é quantidade para a regra de perguntar.
        assertEquals(listOf(10), quantas("10 mini coxinhas").diz("dez vezes").m.aConfirmar)
        assertEquals(listOf(12), quantas("10 mini coxinhas").diz("12 porções").m.aConfirmar)
        for (dito in listOf("duas", "vezes", "2 vezes mais", "umas vezes")) assertTrue(dito, quantas("Coxinha").diz(dito).passo is Passo.NaoEntendi)
    }

    /** Os dois lados, nome a nome. Na dúvida é "quantas unidades?": prometer peças que não existem é pior. */
    @Test fun quemContaPecasEQuemNaoConta() {
        val contam = listOf(
            "10 mini coxinhas", "8 hot rolls", "12 esfihas", "20 brigadeiros", "2 pastéis + coca", "Combinado 30 pçs", "10 mini-coxinhas", "2 marmitas", "12 mini pães",
            "Combo 10 mini coxinhas", "Porção 10 pastéis", "Porção de 10 coxinhas", "Porção com 8 kibes", "Kit 20 mini pizzas", "Combo 6 esfihas", "Combo 2 burgers + refri",
            "Bandeja 12 kibes", "Fardo 12 latas", "Balde com 6 Heineken", "Pack c/ 6 long neck", "Caixa com 12", "Barca de 40 peças",
            "Coxinha (10)", "Mini coxinha c/ 10", "Mini coxinha com 25", "Coxinha x10", "Coxinha x 10",
            "Copo 10 mini coxinhas", "Box 12 nuggets", "Combo família 10 esfihas", "Tábua 10 pastéis", "Caixinha 10 coxinhas", "Mini coxinha 10", "Caixinha com 6 coxinhas",
        )
        val naoContam = listOf(
            "12 Calabresa", "51 Pirassununga", "7 Belo", "31 Rump", "15 Frango catupiry", "12 anos whisky", "3 Corações", "1000 folhas", "5 cereais", "2 molhos",
            "5 estrelas", "90 graus", "2 Amores", "3 Porquinhos", "4 queijos", "3 carnes", "2 sabores", "3 em 1", "12 - Calabresa", "2 a 3 pessoas", "Serve 2 pessoas",
            "Combo 1", "Combo 2", "Combo 2 calabresa", "Kit 2 pessoas", "Porção de 500 g", "Porção 300g", "Porção 1,5 kg", "Porção de 2,5 kg", "Porção de 4 queijos",
            "Caixa com 2 litros", "Balde 5 litros", "Fardo 2 L", "Refrigerante 2 litros", "Açaí 500 ml", "Pizza 30 cm", "Pizza (35 cm)", "X-Tudo", "X 10", "Coca 2L",
            "Marmita que serve 2 pessoas", "Pizza grande 2 sabores", "Suco natural 500 ml", "Guaraná lata 350 ml", "Marmita de 15 reais", "Lanche 1 hambúrguer",
        )
        for (nome in contam) {
            val c = quantas(nome); assertEquals("$nome: quantas vezes?", c.fala.titulo)
            assertTrue(nome, c.diz("2 unidades").perguntou())
        }
        for (nome in naoContam) {
            val c = quantas(nome); assertEquals("$nome: quantas unidades?", c.fala.titulo)
            assertEquals(nome, listOf(2), c.diz("2 unidades").levou())
        }
    }

    /** "O número 1 já leva 15 Quatro queijos" mentiria: a frase nova é verdade com número de cardápio no começo do nome. */
    @Test fun aFraseNaoPrometePecasQueONomeNaoTem() {
        for (nome in listOf("15 Quatro queijos", "18 Brócolis", "Calabresa (12)", "10 mini coxinhas")) {
            val c = quantas(nome)
            assertEquals("$nome: quantas vezes?", c.fala.titulo); assertEquals(nome, "Cada vez é: *$nome*, R$ 12,00.", c.fala.extra.first())
            assertFalse(c.texto, "já leva" in c.texto)
            c.diz("20"); if (c.perguntou()) { assertTrue(c.texto, "\nCada vez é: *$nome*, R$ 12,00.\n" in c.texto); assertFalse(c.texto, "já leva" in c.texto) }
            val varios = Conversa(casa(nome to 1_200L, lata)).comeca().diz("1 2")
            assertTrue(varios.texto, "Cada vez é a porção inteira." in varios.fala.extra); assertFalse(varios.texto, "já leva" in varios.texto)
        }
        assertEquals(listOf(10), quantas("10 mini coxinhas").diz("10").m.aConfirmar)
    }

    /** Neste robô, número no começo da linha é opção da lista: nestas telas, só o rodapé "0 Menu principal" pode. */
    @Test fun nenhumaLinhaDessasTelasComecaComNumero() {
        var vistas = 0
        fun confere(c: Conversa) {
            // O carrinho tem opções numeradas de verdade; só as telas de quantidade não têm nenhuma.
            if (c.m.tela != Tela.QUANTAS && c.m.tela != Tela.QUANTIDADE) return
            vistas++
            assertEquals(c.texto, emptyList<String>(), c.texto.lines().filter { it != "0 Menu principal" && it.firstOrNull()?.isDigit() == true })
        }
        for (nome in listOf("10 mini coxinhas", "15 Quatro queijos", "12 Calabresa", "Hot roll, 8 unidades")) {
            for (ditos in listOf(listOf(), listOf("99"), listOf("99", "hein"), listOf("99", "não"), listOf("99", "150"), listOf("99", "1 2"), listOf("hein"), listOf("150"))) {
                confere(quantas(nome).also { c -> ditos.forEach { c.diz(it) } })
            }
            confere(precoNovo(quantas(nome).diz("99"), "i0", 1_500).diz("sim"))
            for (ditos in listOf(listOf(), listOf("99"), listOf("99", "hein"), listOf("99", "não"))) {
                confere(quantas(nome).diz("1").also { c -> c.diz(c.numero("Mudar quantidade")); ditos.forEach { c.diz(it) } })
            }
            for (ditos in listOf(listOf(), listOf("99 1"), listOf("99 1", "hein"), listOf("99 1", "não"), listOf("hein"), listOf("1 2 3"))) {
                confere(Conversa(casa(nome to 2_400L, lata)).comeca().diz("1 2").also { c -> ditos.forEach { c.diz(it) } })
            }
        }
        assertTrue("$vistas", vistas >= 60)
    }

    private fun precoNovo(c: Conversa, item: String, preco: Long) = c.muda { it.item(item) { i -> i.copy(precoCents = preco) } }

    @Test fun precoQueMudouComAPerguntaNaTelaPerguntaDeNovo() {
        for (dito in listOf("10", "sim", "ok")) for (preco in listOf(1_500L, 900L)) {
            val c = precoNovo(quantas("10 mini coxinhas").diz("10"), "i0", preco).diz(dito)
            assertTrue("$dito $preco não grava", c.carrinho.isEmpty()); assertEquals(listOf(10), c.m.aConfirmar)
            assertTrue(c.passo is Passo.Mostrar); assertTrue("o que veio antes não confirma o preço novo", c.refeita)
            assertTrue(c.texto, "\nDá ${reais(preco * 10)}.\nCada vez é: *10 mini coxinhas*, ${reais(preco)}.\n" in c.texto)
            c.diz(dito); assertEquals(listOf(10), c.levou()); assertEquals(preco * 10, c.total)
        }
        // Outro número é pedido novo, e não confirmação do que estava na tela: entra direto, como sempre.
        precoNovo(quantas("10 mini coxinhas").diz("10"), "i0", 1_500).diz("2").let { assertEquals(listOf(2), it.levou()); assertEquals(3_000L, it.total) }
        // A tela refeita por foto ou envio que falhou, ou pelo "não entendi", já é a do preço novo: o "sim" seguinte vale.
        precoNovo(quantas("10 mini coxinhas").diz("10"), "i0", 1_500).deNovo().let { assertEquals(listOf(15_000L), listOf(it.diz("sim").total)) }
        precoNovo(quantas("10 mini coxinhas").diz("10"), "i0", 1_500).diz("hein").let {
            assertTrue(it.passo is Passo.NaoEntendi); assertEquals(15_000L, it.diz("sim").total)
        }
        // Vários: basta um item mudar, mesmo o que não conta peças.
        val dois = precoNovo(Conversa(casa(coxinhas, lata)).comeca().diz("1 2").diz("10 3"), "i1", 700).diz("sim")
        assertTrue(dois.carrinho.isEmpty()); assertTrue(dois.texto, "\n*Refrigerante lata*: 3 vezes, R$ 21,00\n" in dois.texto)
        assertEquals(listOf(10, 3), dois.diz("10 3").levou()); assertEquals(14_100L, dois.total)
        // Conversa guardada sem o total mostrado: não dá para saber o que ele leu, então pergunta de novo.
        val velha = quantas("10 mini coxinhas").diz("10"); velha.m = velha.m.copy(totaisPerguntados = emptyList()); velha.diz("sim")
        assertTrue(velha.perguntou()); assertEquals(listOf(10), velha.diz("sim").levou())
    }

    @Test fun precoDaLinhaQueMudouNoMudarQuantidadePerguntaDeNovo() {
        val c = quantas("10 mini coxinhas").diz("2"); c.diz(c.numero("Mudar quantidade")).diz("10")
        assertEquals(listOf(12_000L), c.m.totaisPerguntados)
        c.m = c.m.copy(carrinho = c.m.carrinho.map { it.copy(unidadeCents = 1_500) })
        c.diz("sim"); assertEquals(listOf(2), c.levou()); assertEquals(listOf(10), c.m.aConfirmar); assertTrue(c.texto, "\nDá R$ 150,00.\n" in c.texto)
        assertEquals(listOf(10), c.diz("sim").levou()); assertEquals(15_000L, c.total); assertEquals(emptyList<Long>(), c.m.totaisPerguntados)
    }

    @Test fun issoCertoEOkConfirmamComoSim() {
        for (dito in listOf("isso", "Isso!", "isso mesmo", "certo", "Certo.", "ok", "OK", "ok, 10", "isso, 10", "certo 10")) {
            assertEquals(dito, listOf(10), quantas("10 mini coxinhas").diz("10").diz(dito).levou())
        }
        assertEquals(listOf(3), quantas("10 mini coxinhas").diz("10").diz("ok, 3").levou())
        assertEquals(listOf(10, 3), Conversa(casa(coxinhas, lata)).comeca().diz("1 2").diz("10 3").diz("isso mesmo").levou())
        // Sem a pergunta na tela, essas palavras não querem dizer quantidade.
        for (dito in listOf("isso", "certo", "ok")) assertTrue(dito, quantas("10 mini coxinhas").diz(dito).passo is Passo.NaoEntendi)
    }

    @Test fun doisSimNaMesmaMensagemValemComoUm() {
        for ((dito, n) in listOf(
            "sim, isso mesmo" to 10, "ok, isso mesmo" to 10, "isso, certo" to 10, "ok ok" to 10, "Sim, sim!" to 10, "certo, ok, 10" to 10,
            "ok, só 1" to 1, "sim, só 1" to 1, "isso, quero 1" to 1,
        )) assertEquals(dito, listOf(n), quantas("10 mini coxinhas").diz("10").diz(dito).levou())
        // Mensagem enorme de "ok" não derruba a leitura: grupo repetido sem teto estoura a pilha no Java.
        for (longo in listOf("ok ".repeat(1_360), "sim, ".repeat(816), "isso mesmo ".repeat(370))) {
            val c = quantas("10 mini coxinhas").diz("10").diz(longo); assertTrue(c.passo is Passo.NaoEntendi); assertTrue(c.carrinho.isEmpty())
        }
    }

    @Test fun naoComNumeroValeONumeroMasNuncaOQueFoiPerguntado() {
        for ((dito, n) in listOf("não, 1" to 1, "não, só 1" to 1, "nao 1" to 1, "Não, quero 1" to 1, "não, 3" to 3, "não. 20" to 20))
            assertEquals(dito, listOf(n), quantas("10 mini coxinhas").diz("10").diz(dito).levou())
        assertEquals(listOf(1), quantas("10 mini coxinhas").diz("10").diz("não", "1").levou())
        for (dito in listOf("não, 10", "não, só 10", "Não 10 vezes")) {
            val c = quantas("10 mini coxinhas").diz("10").diz(dito)
            assertTrue(dito, c.carrinho.isEmpty()); assertEquals(listOf(10), c.m.aConfirmar); assertTrue("não é erro", c.passo is Passo.Mostrar); assertTrue(c.refeita)
            assertEquals("*10 mini coxinhas*: 10 vezes mesmo?", c.pergunta); assertEquals(listOf(10), c.diz("sim").levou())
        }
        // "Não" seguido de "sim" não vira sim.
        for (dito in listOf("não, sim", "não, ok", "não, isso mesmo", "não quero")) {
            val c = quantas("10 mini coxinhas").diz("10").diz(dito); assertTrue(dito, c.passo is Passo.NaoEntendi); assertTrue(dito, c.carrinho.isEmpty())
        }
        fun dois() = Conversa(casa(coxinhas, lata)).comeca().diz("1 2").diz("10 3")
        assertTrue(dois().diz("não, 10 3").let { it.carrinho.isEmpty() && it.m.aConfirmar == listOf(10, 3) }); assertEquals(listOf(1, 3), dois().diz("não, 1 3").levou())
        // Fora da pergunta, "não, 1" continua não entendido.
        assertTrue(quantas("10 mini coxinhas").diz("não, 1").passo is Passo.NaoEntendi)
    }

    @Test fun soUmEQueroUmValemONumero() {
        for ((dito, n) in listOf(
            "só 1" to 1, "so 1" to 1, "1 só" to 1, "1 so!" to 1, "quero 1" to 1, "só uma" to 1, "só um" to 1, "Só 1." to 1, "quero só 1" to 1,
            "eu quero 1" to 1, "só 2" to 2, "só duas" to 2, "uma só" to 1, "só 1 vez" to 1, "1 vez só" to 1, "quero 20" to 20, "só 10" to 10,
        )) assertEquals(dito, listOf(n), quantas("10 mini coxinhas").diz("10").diz(dito).levou())
        // Para dois itens, um número só continua sendo pouco; e fora da pergunta nada muda.
        Conversa(casa(coxinhas, lata)).comeca().diz("1 2").diz("10 3").diz("só 1").let { assertEquals(MotivoRuim.QUANTIDADES_DIFERENTES, it.motivo); assertTrue(it.carrinho.isEmpty()) }
        assertTrue(quantas("10 mini coxinhas").diz("só 1").passo is Passo.NaoEntendi)
        assertTrue(quantas("10 mini coxinhas").diz("10").diz("só 0").carrinho.isEmpty())
    }

    @Test fun naoRepeteAPerguntaDeQuantasVezesSemContarErro() {
        for (dito in listOf("não", "Não!", "nao", "Não.")) {
            val c = quantas("10 mini coxinhas").diz("10").diz(dito)
            assertTrue(dito, c.passo is Passo.Mostrar); assertTrue(c.refeita); assertEquals(emptyList<Int>(), c.m.aConfirmar); assertTrue(c.carrinho.isEmpty())
            assertEquals(Tela.QUANTAS, c.m.tela); assertEquals("10 mini coxinhas: quantas vezes?", c.fala.titulo); assertEquals("", c.avisos)
            // Depois do "não", nem "sim" nem outro "não" valem; o número alto volta a ser perguntado.
            assertTrue(c.diz("sim").passo is Passo.NaoEntendi); assertTrue(c.diz("não").passo is Passo.NaoEntendi); assertTrue(c.carrinho.isEmpty())
            assertEquals(listOf(10), c.diz("10").m.aConfirmar); assertEquals(listOf(3), c.diz("3").levou())
        }
        val dois = Conversa(casa(coxinhas, lata)).comeca().diz("1 2").diz("10 3").diz("não")
        assertEquals("Quantas de cada, nesta ordem?", dois.fala.titulo); assertEquals(listOf(1, 3), dois.diz("1 3").levou())
        val c = quantas("10 mini coxinhas").diz("2"); c.diz(c.numero("Mudar quantidade")).diz("10").diz("não")
        assertEquals("10 mini coxinhas: quantas vezes?", c.fala.titulo); assertEquals(listOf(2), c.levou()); assertEquals(listOf(3), c.diz("3").levou())
    }

    /** Um item de preço por tamanho, já no carrinho, na pergunta de "Mudar quantidade". */
    private fun comTamanho(tamanho: String, item: String = "Salgados de festa") = CardapioDaCasa(
        listOf(Cardapio("c", "Festa")), listOf(Categoria("cat", "c", "Festa")),
        listOf(Item("i", "cat", item, ondeFicaOPreco = OndeFicaOPreco.TAMANHO)),
        listOf(Etapa("t", "i", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1))),
        listOf(OpcaoDaEtapa("o1", "t", "d1", 4_000L), OpcaoDaEtapa("o2", "t", "d2", 9_000L, ordem = 1)),
        listOf(OpcaoDaCasa("d1", tamanho), OpcaoDaCasa("d2", "Outro tamanho")),
    ).let { casa ->
        val c = Conversa(casa).comeca().escolhe(item); c.diz("1")
        // Item com tamanho não pergunta a quantidade: entra uma vez no carrinho.
        assertEquals(Tela.CARRINHO, c.m.tela); assertEquals(listOf(1), c.levou()); c.diz(c.numero("Mudar quantidade")); assertEquals(Tela.QUANTIDADE, c.m.tela); c
    }

    @Test fun oTamanhoTambemContaPecas() {
        val c = comTamanho("100 unidades")
        assertEquals("Salgados de festa 100 unidades: quantas vezes?", c.fala.titulo)
        assertEquals("Cada vez é: *Salgados de festa 100 unidades*, R$ 40,00.", c.fala.extra.first())
        assertEquals(listOf(1), c.diz("100").levou()); assertEquals(MotivoRuim.QUANTIDADE_INVALIDA, c.motivo)
        c.diz("100 unidades").let { assertEquals(MotivoRuim.NAO_ENTENDI, it.motivo); assertEquals(listOf(1), it.levou()) }
        assertEquals("*Salgados de festa 100 unidades*: 50 vezes mesmo?", c.diz("50 unidades").pergunta); assertEquals(listOf(1), c.levou())
        assertEquals(listOf(50), c.diz("sim").levou())
        // O número do tamanho vale para a regra, e o que começa o tamanho também.
        for (tamanho in listOf("8 unidades", "8 mini coxinhas", "Caixa com 8", "Festa (8)")) {
            assertEquals(tamanho, listOf(8), comTamanho(tamanho).diz("8").m.aConfirmar)
            assertEquals(tamanho, listOf(7), comTamanho(tamanho).diz("7").levou())
        }
        assertEquals(listOf(50), comTamanho("50 coxinhas").diz("50").m.aConfirmar)
    }

    /** "Grande, 8 fatias" é uma pizza: a tela diz o que o 1 leva, mas "8" são oito pizzas sem pergunta. Dez ou mais, confirma. */
    @Test fun fatiaNoTamanhoNaoFazDeOitoPizzasUmaSuspeita() {
        for (tamanho in listOf("Grande, 8 fatias", "8 fatias", "Grande (8 pedaços)")) {
            assertTrue(tamanho, comTamanho(tamanho, "Pizza").fala.titulo!!.endsWith(": quantas vezes?"))
            assertEquals(tamanho, listOf(8), comTamanho(tamanho, "Pizza").diz("8").levou())
            assertEquals(tamanho, listOf(10), comTamanho(tamanho, "Pizza").diz("10").m.aConfirmar)
        }
        // A contagem do nome do item continua valendo com qualquer tamanho.
        assertEquals(listOf(4), comTamanho("Grande, 8 fatias", "Kit 4 salgados").diz("4").m.aConfirmar)
    }

    @Test fun medidaNoTamanhoNaoEContagem() {
        for (tamanho in listOf("500 ml", "2 litros", "30 cm", "1 kg", "300 g", "Serve 2 pessoas", "2 pessoas", "2 a 3 pessoas", "Grande", "M", "2 sabores", "15 Rump")) {
            val c = comTamanho(tamanho, "Porção"); assertTrue("$tamanho: ${c.fala.titulo}", c.fala.titulo!!.endsWith(": quantas unidades?"))
            assertEquals(tamanho, listOf(12), c.diz("12").levou())
        }
    }
}

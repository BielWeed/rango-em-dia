package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Carne" em Pastéis e em Esfirras: fora da lista da categoria, o nome diz de qual das duas é. */
class CategoriaNoNomeTest {
    private fun casa(categoria: String = "Pastéis", outra: String = "Esfirras", outroItem: String = "Carne") = CardapioDaCasa(
        listOf(Cardapio("c", "Salgados")),
        listOf(Categoria("pas", "c", categoria, ordem = 0), Categoria("esf", "c", outra, ordem = 1)),
        listOf(
            Item("pc", "pas", "Carne", precoCents = 900, ordem = 0), Item("pq", "pas", "Queijo", precoCents = 1_000, ordem = 1),
            Item("ec", "esf", outroItem, precoCents = 700, ordem = 0), Item("ef", "esf", "Frango", precoCents = 750, ordem = 1),
        ),
    )

    private fun Fechando.ateOResumo() = faz("Finalizar", "Retirar", "Pix").also { assertEquals(texto, Parte.RESUMO, parte) }
    private fun soOPastel(c: CardapioDaCasa) = Fechando(c).comeca().faz("Pastéis", "Carne")
    private fun Fechando.linhas() = p.montagem.carrinho

    @Test fun umDeCadaSaiComACategoriaNoCarrinhoENoResumo() {
        val c = Fechando(casa()).comeca().faz("Pastéis")
        assertTrue("na lista da categoria o título já diz: ${c.texto}", "*1*  Carne · R$ 9,00" in c.texto && "(" !in c.texto)
        c.faz("Carne"); assertTrue(c.texto, "🛒 *Seu pedido até agora*\n\n*1x Carne (Pastéis)* · R$ 9,00" in c.texto)
        c.faz("Pedir mais", "Esfirras", "Carne", "Mudar quantidade")
        assertEquals(listOf("Carne (Pastéis), R$ 9,00", "Carne (Esfirras), R$ 7,00"), c.opcoes.take(2))
        c.diz("2").diz("3").ateOResumo()
        assertTrue(c.texto, "*1x Carne (Pastéis)*\n*3x Carne (Esfirras)*\n" in c.texto)
        assertEquals("o nome guardado não muda", listOf("Carne", "Carne"), c.diz("1").fechado.linhas.map { it.retrato.nome })
    }

    @Test fun umSoDosDoisTambemDizACategoria() {
        assertTrue(soOPastel(casa()).ateOResumo().texto.contains("*1x Carne (Pastéis)*\n"))
    }

    @Test fun semNomeRepetidoTudoSaiComoAntes() {
        val outraCasa = listOf(
            "nome diferente" to casa(outroItem = "Calabresa"),
            "a mesma categoria em dois cardápios" to casa(outra = "PASTEIS"),
            "o outro está desligado" to casa().item("ec") { it.copy(ativo = false) },
            "a categoria do outro está desligada" to casa().let { c -> c.copy(categorias = c.categorias.map { if (it.id == "esf") it.copy(ativa = false) else it }) },
            "o cardápio do outro está desligado" to casa().let { c ->
                c.copy(cardapios = c.cardapios + Cardapio("n", "Noite", ordem = 1, ativo = false), categorias = c.categorias.map { if (it.id == "esf") it.copy(cardapioId = "n") else it })
            },
            "repetido só dentro da própria categoria" to casa(outroItem = "Calabresa").item("pq") { it.copy(nome = "Carne") },
        )
        for ((porque, c) in outraCasa) {
            val f = Fechando(c); f.p = f.p.copy(montagem = Montagem(tela = Tela.CARRINHO, carrinho = listOf(montarLinha(c.vende("pc"), "c", Escolhas())!!)))
            val t = f.comeca().ateOResumo().texto
            assertTrue("$porque: $t", "*1x Carne*\n" in t)
        }
    }

    @Test fun acentoMaiusculaDiaEOutroCardapioNaoEscondemARepeticao() {
        val noite = casa(outroItem = "CÁRNE ").let { c ->
            c.copy(cardapios = c.cardapios + Cardapio("n", "Bebidas e mais", TipoCardapio.ACOMPANHANTE, ordem = 1), categorias = c.categorias.map { if (it.id == "esf") it.copy(cardapioId = "n") else it })
        }
        assertTrue(soOPastel(casa(outroItem = "CÁRNE ")).ateOResumo().texto.contains("Carne (Pastéis)"))
        assertTrue(soOPastel(casa().item("ec") { it.copy(acabou = Acabou(null)) }).ateOResumo().texto.contains("Carne (Pastéis)"))
        val c = Fechando(noite).comeca(); if (c.opcoes.any { it.startsWith("Pastéis") }) c.faz("Pastéis")
        assertTrue(c.faz("Carne").ateOResumo().texto.contains("Carne (Pastéis)"))
    }

    /** A categoria vai por último: "Marmita M" continua inteiro, e é dele que o robô tira o tamanho. */
    @Test fun comTamanhoACategoriaVemDepoisDele() {
        val c = marmita().let { it.copy(categorias = it.categorias + Categoria("fit", "c", "Linha leve", ordem = 1), itens = it.itens + Item("fit", "fit", "Marmita", precoCents = 2_000)) }
        val f = Fechando(c).comeca().faz("Marmitas", "M,", "Frango", "1 2 4")
        assertTrue(f.texto, "🛒 *Seu pedido até agora*\n\n*1x Marmita M (Marmitas)* · R$ 22,00" in f.texto)
        assertTrue(f.ateOResumo().texto.contains("*1x Marmita M (Marmitas)*\n_Frango grelhado, arroz, feijão, salada_\n"))
    }

    /** Com as duas no carrinho, a pergunta diz de qual é. "10 un" é da categoria, e não do item: continua "quantas unidades?", e 10 não pede confirmação. */
    @Test fun numeroNoNomeDaCategoriaNaoMudaAPerguntaDeQuantidade() {
        val c = Fechando(casa(categoria = "Salgados 10 un")).comeca().faz("Salgados", "Carne", "Mudar quantidade")
        assertTrue(c.texto, "*Carne (Salgados 10 un): quantas unidades?*" in c.texto); assertFalse(c.texto, "vezes" in c.texto)
        c.diz("10"); assertTrue(c.texto, "🛒 *Seu pedido até agora*\n\n*10x Carne (Salgados 10 un)* · R$ 90,00" in c.texto)
    }

    @Test fun nomeQueContaPecasTambemDizACategoriaNaPerguntaENaConfirmacao() {
        val nome = "10 mini coxinhas"; val casa = casa(outroItem = nome).item("pc") { it.copy(nome = nome) }
        val c = Fechando(casa).comeca().faz("Pastéis", nome, "Pedir mais", "Esfirras", nome, "Mudar quantidade").diz("2")
        assertTrue(c.texto, "*$nome (Esfirras): quantas vezes?*" in c.texto); assertTrue(c.texto, "Cada vez é: *$nome (Esfirras)*, R$ 7,00." in c.texto)
        c.diz("10"); assertTrue(c.texto, "*$nome (Esfirras)*: 10 vezes mesmo?" in c.texto); assertTrue(c.texto, "Cada vez é: *$nome (Esfirras)*, R$ 7,00." in c.texto)
        assertEquals("só o nome muda", listOf(1, 10), c.diz("10").linhas().map { it.quantidade })
    }

    /** Pedido gravado antes de existir a categoria, ou antes de a casa repetir o nome: repetir não diz que algo mudou. */
    @Test fun repetirPedidoAntigoNaoAnunciaMudanca() {
        val antigo = soOPastel(casa(outroItem = "Calabresa")).linhas()
        val c = Fechando(casa()).repete(antigo)
        assertEquals("", c.avisos); assertEquals(Parte.RECEBER, c.parte)
        c.faz("Retirar", "Pix"); assertEquals("", c.avisos); assertTrue(c.texto, "*1x Carne (Pastéis)*\n" in c.texto)
        // E ao contrário: a casa desligou a outra, e o nome volta a sair sozinho, também sem aviso.
        val volta = Fechando(casa(outroItem = "Calabresa")).repete(soOPastel(casa()).linhas())
        assertEquals("", volta.avisos); assertTrue(volta.faz("Retirar", "Pix").texto.contains("*1x Carne*\n"))
    }

    private fun List<LinhaDoCarrinho>.antigas() = map { it.copy(retrato = it.retrato.copy(categoria = null)) }

    /** Pedido gravado antes de existir a categoria: o aviso vai ao cardápio de agora para dizer qual dos dois saiu. */
    @Test fun repetirPedidoAntigoDizQualDosDoisSaiu() {
        val osDois = soOPastel(casa()).faz("Pedir mais", "Esfirras", "Carne").linhas().antigas()
        for ((porque, agora) in listOf("esgotou" to casa().item("ec") { it.copy(acabou = Acabou(null)) }, "a casa desligou" to casa().item("ec") { it.copy(ativo = false) },
            "a casa desligou a categoria" to casa().let { c -> c.copy(categorias = c.categorias.map { if (it.id == "esf") it.copy(ativa = false) else it }) })) {
            val c = Fechando(agora).repete(osDois)
            assertEquals(porque, "Carne (Esfirras) saiu do pedido: não está mais à venda agora.", c.avisos); assertEquals(porque, listOf("pc"), c.linhas().map { it.itemId })
        }
        val apagou = casa().let { c -> c.copy(itens = c.itens.filter { it.id != "ec" }) }
        assertEquals("sem o item não há de onde tirar", "Carne saiu do pedido: não está mais à venda agora.", Fechando(apagou).repete(osDois).avisos)
        val unico = soOPastel(casa(outroItem = "Calabresa")).linhas()
        assertEquals("nome que não se repete sai sozinho", "Carne saiu do pedido: não está mais à venda agora.", Fechando(casa(outroItem = "Calabresa").item("pc") { it.copy(ativo = false) }).repete(unico).avisos)
        assertEquals("o do pedido saiu, o outro ficou", "Carne (Pastéis) saiu do pedido: não está mais à venda agora.", Fechando(casa().item("pc") { it.copy(ativo = false) }).repete(unico).avisos)
    }

    /** Linha antiga e linha nova dão os mesmos avisos, nem um a mais, em tudo o que a casa pode ter mudado. */
    @Test fun repetirPedidoAntigoAvisaIgualAoNovo() {
        val base = marmita().let { it.copy(categorias = it.categorias + Categoria("fit", "c", "Linha leve", ordem = 1), itens = it.itens + Item("fit", "fit", "Marmita", precoCents = 2_000)) }
        val escolhas = Escolhas(mapOf("tam" to listOf("tam.m"), "mis" to listOf("mis.bife"), "aco" to listOf("aco.arroz", "aco.feijao")), setOf("mis.bife/cebola"))
        val nova = listOf(montarLinha(base.vende("marmita"), "c", escolhas, categoria = "Marmitas")!!)
        for ((aviso, agora) in listOf(
            "Marmita M (Marmitas) saiu do pedido: não está mais à venda agora." to base.item("marmita") { it.copy(acabou = Acabou(null)) },
            "Marmita M (Marmitas): acabou Bife acebolado." to base.acabou("bife"),
            "Marmita M (Marmitas): a casa mudou as opções deste item." to base.etapa("aco") { it.copy(limitePorTamanho = emptyMap(), limite = Limite(1, 1)) },
            "Marmita M (Marmitas): não dá mais para tirar Cebola." to base.daCasa("bife") { it.copy(retiraveis = emptyList()) },
            "Marmita M (Marmitas) mudou de R$ 22,00 para R$ 25,00." to base.opcao("tam.m") { it.copy(precoCents = 2_500) },
        )) {
            val (a, n) = listOf(nova.antigas(), nova).map { Fechando(agora).repete(it) }
            assertEquals(aviso, n.avisos); assertEquals(aviso, a.avisos)
            // Até a conferência acabar: responder o que ela pergunta não pode anunciar outra mudança.
            for (f in listOf(a, n)) if (f.p.montagem.conferencia != null) f.diz("1").let { if (it.p.montagem.conferencia != null) it.faz("Pronto") }
            assertEquals(aviso, n.texto, a.texto); assertEquals(aviso, n.p.montagem.conferencia, a.p.montagem.conferencia)
        }
    }

    /** A casa cria a esfirra de carne com o resumo do pastel na tela: o "1" fecha, sem resumo novo, e a cozinha já lê a categoria. */
    @Test fun repetirONomeDepoisDoResumoNaoSeguraOPedido() {
        val c = soOPastel(casa(outroItem = "Calabresa")).ateOResumo().muda { casa() }
        assertEquals("1x Carne (Pastéis)", resumoSimples(c.diz("1").fechado.linhas).single())
    }

    @Test fun avisoDizQualDosDoisSaiuOuMudou() {
        fun osDois() = soOPastel(casa()).faz("Pedir mais", "Esfirras", "Carne")
        assertTrue(osDois().muda { c -> c.item("ec") { it.copy(acabou = Acabou(null)) } }.faz("Finalizar").avisos.contains("Carne (Esfirras) saiu do pedido"))
        assertTrue(osDois().muda { c -> c.item("pc") { it.copy(precoCents = 950) } }.faz("Finalizar").avisos.contains("Carne (Pastéis) mudou de R$ 9,00 para R$ 9,50."))
        val tirou = osDois().faz("Tirar um item").diz("1"); assertTrue(tirou.avisos, "Tirei do pedido: Carne (Pastéis)." in tirou.avisos)
    }

    /** Nome no limite do cadastro: corta o nome, nunca a categoria nem o preço. */
    @Test fun nomeCompridoNaoCortaACategoria() {
        val nome = "Carne moída com queijo ".padEnd(80, 'x')
        val c = Fechando(casa(outroItem = nome).item("pc") { it.copy(nome = nome) }).comeca().faz("Pastéis", "Carne")
        val linha = c.linhas().single().copy(quantidade = 99)
        for (texto in listOf(resumoSimples(listOf(linha)).single(), carrinhoSimples(listOf(linha)).single())) {
            assertTrue(texto, "(Pastéis)" in texto); assertTrue("${texto.length}", texto.length <= 110)
        }
        assertTrue(carrinhoSimples(listOf(linha)).single().endsWith("R$ 891,00"))
    }

    /** Quem repete lê as duas "Carne" separadas, em "Igual à última vez?" e na primeira pergunta quando ela não vale mais. */
    @Test fun oRepetirDizDeQualCategoriaEhCadaUm() {
        val linhas = listOf("pc", "ec").map { montarLinha(casa().vende(it), "c", Escolhas())!! }
        val igual = Fechando(casa()).also { it.habitual = Habitual(Recebimento.RETIRADA, Pagamento.PIX) }.repete(linhas); assertEquals(Parte.IGUAL, igual.parte)
        assertTrue(igual.texto, "🔁 *Igual à última vez?*\n\n*1x Carne (Pastéis)*\n*1x Carne (Esfirras)*\n" in igual.texto)
        val nova = Fechando(casa()).repete(linhas); assertEquals(Parte.RECEBER, nova.parte)
        assertTrue(nova.texto, "pedido:*\n\n*1x Carne (Pastéis)*\n*1x Carne (Esfirras)*\n\n" in nova.texto)
    }

    /** Sobrando pouco espaço, o nome e a categoria encolhem juntos: nada estoura e a linha não some. */
    @Test fun linhaMuitoCurtaNaoEstoura() {
        val base = montarLinha(casa(categoria = "Pastéis assados especiais da casa inteira").vende("pc"), "c", Escolhas())!!
        for (nome in listOf("Carne", "Carne seca com catupiry e cebola roxa caramelizada".padEnd(90, 'x'))) for (n in listOf(1, 30)) for (teto in 300..3_000 step 7) {
            val linhas = List(n) { base.copy(quantidade = 99, retrato = base.retrato.copy(nome = nome, categoria = "Pastéis assados especiais da casa inteira")) }
            val saem = resumoSimples(linhas, teto); assertEquals(n, saem.size)
            assertTrue("$n linhas em $teto: ${saem.sumOf { it.length + 1 }}", saem.sumOf { it.length + 1 } <= teto); assertTrue(saem.all { it.startsWith("99x C") })
        }
    }
}

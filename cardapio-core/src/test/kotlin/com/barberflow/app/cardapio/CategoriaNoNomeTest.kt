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

    private fun Fechando.ateOResumo() = faz("Fechar", "Retirar", "Pix").also { assertEquals(texto, Parte.RESUMO, parte) }
    private fun soOPastel(c: CardapioDaCasa) = Fechando(c).comeca().faz("Pastéis", "Carne")
    private fun Fechando.linhas() = p.montagem.carrinho

    @Test fun umDeCadaSaiComACategoriaNoCarrinhoENoResumo() {
        val c = Fechando(casa()).comeca().faz("Pastéis")
        assertTrue("na lista da categoria o título já diz: ${c.texto}", "1 Carne, R$ 9,00" in c.texto && "(" !in c.texto)
        c.faz("Carne"); assertTrue(c.texto, "*Carne (Pastéis), R$ 9,00*" in c.texto)
        c.faz("Pedir mais", "Esfirras", "Carne", "Mudar quantidade")
        assertEquals(listOf("Carne (Pastéis), R$ 9,00", "Carne (Esfirras), R$ 7,00"), c.opcoes.take(2))
        c.diz("2").diz("3").ateOResumo()
        assertTrue(c.texto, "1x Carne (Pastéis)\n3x Carne (Esfirras)\n" in c.texto)
        assertEquals("o nome guardado não muda", listOf("Carne", "Carne"), c.diz("1").fechado.linhas.map { it.retrato.nome })
    }

    @Test fun umSoDosDoisTambemDizACategoria() {
        assertTrue(soOPastel(casa()).ateOResumo().texto.contains("1x Carne (Pastéis)\n"))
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
            assertTrue("$porque: $t", "1x Carne\n" in t)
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
        assertTrue(f.texto, "*Marmita M (Marmitas), R$ 22,00*" in f.texto)
        assertTrue(f.ateOResumo().texto.contains("1x Marmita M (Marmitas): frango grelhado, arroz, feijão, salada\n"))
    }

    /** "10 un" é da categoria, e não do item: a pergunta continua "quantas unidades?", e 10 não pede confirmação. */
    @Test fun numeroNoNomeDaCategoriaNaoMudaAPerguntaDeQuantidade() {
        val c = Fechando(casa(categoria = "Salgados 10 un")).comeca().faz("Salgados", "Carne", "Mudar quantidade")
        assertTrue(c.texto, "Carne: quantas unidades?" in c.texto); assertFalse(c.texto, "vezes" in c.texto)
        c.diz("10"); assertTrue(c.texto, "*10x Carne (Salgados 10 un), R$ 90,00*" in c.texto)
    }

    /** Pedido gravado antes de existir a categoria, ou antes de a casa repetir o nome: repetir não diz que algo mudou. */
    @Test fun repetirPedidoAntigoNaoAnunciaMudanca() {
        val antigo = soOPastel(casa(outroItem = "Calabresa")).linhas()
        val c = Fechando(casa()).repete(antigo)
        assertEquals("", c.avisos); assertEquals(Parte.RECEBER, c.parte)
        c.faz("Retirar", "Pix"); assertEquals("", c.avisos); assertTrue(c.texto, "1x Carne (Pastéis)\n" in c.texto)
        // E ao contrário: a casa desligou a outra, e o nome volta a sair sozinho, também sem aviso.
        val volta = Fechando(casa(outroItem = "Calabresa")).repete(soOPastel(casa()).linhas())
        assertEquals("", volta.avisos); assertTrue(volta.faz("Retirar", "Pix").texto.contains("1x Carne\n"))
    }

    /** A casa cria a esfirra de carne com o resumo do pastel na tela: o "1" fecha, sem resumo novo, e a cozinha já lê a categoria. */
    @Test fun repetirONomeDepoisDoResumoNaoSeguraOPedido() {
        val c = soOPastel(casa(outroItem = "Calabresa")).ateOResumo().muda { casa() }
        assertEquals("1x Carne (Pastéis)", linhasDoResumo(c.diz("1").fechado.linhas).single())
    }

    @Test fun avisoDizQualDosDoisSaiuOuMudou() {
        fun osDois() = soOPastel(casa()).faz("Pedir mais", "Esfirras", "Carne")
        assertTrue(osDois().muda { c -> c.item("ec") { it.copy(acabou = Acabou(null)) } }.faz("Fechar").avisos.contains("Carne (Esfirras) saiu do pedido"))
        assertTrue(osDois().muda { c -> c.item("pc") { it.copy(precoCents = 950) } }.faz("Fechar").avisos.contains("Carne (Pastéis) mudou de R$ 9,00 para R$ 9,50."))
        val tirou = osDois().faz("Tirar um item").diz("1"); assertTrue(tirou.avisos, "Tirei do pedido: Carne (Pastéis)." in tirou.avisos)
    }

    /** Nome no limite do cadastro: corta o nome, nunca a categoria nem o preço. */
    @Test fun nomeCompridoNaoCortaACategoria() {
        val nome = "Carne moída com queijo ".padEnd(80, 'x')
        val c = Fechando(casa(outroItem = nome).item("pc") { it.copy(nome = nome) }).comeca().faz("Pastéis", "Carne")
        val linha = c.linhas().single().copy(quantidade = 99)
        for (texto in listOf(linhasDoResumo(listOf(linha)).single(), linhasDoCarrinho(listOf(linha)).single())) {
            assertTrue(texto, "(Pastéis)" in texto); assertTrue("${texto.length}", texto.length <= 110)
        }
        assertTrue(linhasDoCarrinho(listOf(linha)).single().endsWith("R$ 891,00"))
    }
}

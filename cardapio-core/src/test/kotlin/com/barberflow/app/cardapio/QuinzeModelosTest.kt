package com.barberflow.app.cardapio

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os 15 modelos do começo ao fim, e conversas ao acaso com a casa mudando no meio. */
class QuinzeModelosTest {
    private fun modelo(vararg ids: String): CardapioDaCasa { var n = 0; return montar(ids.toSet()) { "id${n++}" }.comTodosOsPrecos() }

    /** Compra UM item, por todos os caminhos pedidos: [cheio] escolhe o máximo de cada etapa; senão, o mínimo. */
    private fun compra(c: CardapioDaCasa, item: Item, tamanho: Int?, cheio: Boolean): Pair<Conversa, Int> {
        val conversa = Conversa(c).comeca(); var mensagens = 1
        fun vai(resposta: String) { conversa.diz(resposta); mensagens++ }
        val categoria = c.categorias.first { it.id == item.categoriaId }
        if (conversa.m.tela == Tela.INICIO) vai(conversa.numero(categoria.nome))
        if (item.alcool) { vai(conversa.numero(item.nome)); assertEquals(Tela.IDADE, conversa.m.tela); vai("1") }
        else if (conversa.m.tela == Tela.ITENS || conversa.m.tela == Tela.VARIOS) vai(conversa.numero(item.nome))
        while (conversa.m.tela != Tela.CARRINHO) {
            when (conversa.m.tela) {
                Tela.QUANTAS -> vai("2")
                Tela.COMO_QUER -> vai(conversa.opcoes.indexOfFirst { cheio && it.startsWith("Colocar") }.let { if (it < 0) "1" else "${it + 1}" })
                Tela.ETAPA -> {
                    val etapa = c.etapas.first { it.id == conversa.m.etapaId }
                    val limite = conversa.m.limite
                    val quantos = if (cheio) limite.max else limite.min
                    vai(when {
                        etapa.tipo == TipoEtapa.TAMANHO -> "${tamanho!! + 1}"
                        quantos == 0 -> "${conversa.m.mostrados.indexOf(NENHUM) + 1}"
                        else -> (1..quantos).joinToString(" ")
                    })
                    if (conversa.m.marcados.isNotEmpty()) vai(conversa.numero("Pronto"))
                }
                else -> error("${item.nome}: tela ${conversa.m.tela}, ${conversa.passo}")
            }
            check(mensagens < 20) { "${item.nome} não termina" }
        }
        return conversa to mensagens
    }

    @Test fun todoItemDeTodoModeloChegaAoCarrinhoComOPrecoCerto() {
        for (modelo in MODELOS) {
            val c = modelo(modelo.id)
            assertEquals(modelo.nome, emptyList<Problema>(), conferir(c))
            if (c.itens.isEmpty()) { assertTrue(modelo.nome, Conversa(c).comeca().passo is Passo.NadaAVenda); continue }
            var maior = 0
            for (item in c.itens) for (tamanho in c.vende(item.id).tamanho?.opcoes?.indices?.toList() ?: listOf(null)) for (cheio in listOf(false, true)) {
                val (conversa, mensagens) = compra(c, item, tamanho, cheio)
                val linha = conversa.carrinho.single()
                val preco = (calcular(c.vende(item.id), linha.escolhas) as ResultadoDaConta.Ok).preco
                assertEquals(item.nome, preco.unidadeCents, linha.unidadeCents); assertEquals(item.nome, linha.totalCents, conversa.total)
                assertEquals(item.nome, item.alcool, linha.retrato.alcool)
                assertEquals(item.nome, emptyList<Mudanca>(), conversa.confere().conferido.mudancas)
                maior = maxOf(maior, mensagens)
            }
            println("MENSAGENS ate o carrinho, ${modelo.nome}: no maximo $maior")
        }
    }

    @Test fun marmitaSaoCincoMensagens() {
        val c = modelo("marmita"); assertEquals(5, compra(c, c.itens[0], 1, true).second)
    }

    @Test fun osQuinzeJuntos() {
        val c = Conversa(modelo(*MODELOS.map { it.id }.toTypedArray())).comeca()
        assertEquals("em páginas de 10, com Ver mais", 11, c.opcoes.size); assertEquals("sem o Outro, que nasce vazio", listOf("Doces e bolos", "Bebidas"), c.escolhe("Ver mais").opcoes.dropLast(1).takeLast(2))
    }

    /** Muda uma peça qualquer: acabou, voltou, trocou de preço, desligou, tamanho com outro limite, virou bebida alcoólica. */
    private fun mexe(c: CardapioDaCasa, r: Random): CardapioDaCasa = when (r.nextInt(11)) {
        0 -> c.item(c.itens.random(r).id) { it.copy(acabou = if (it.acabou == null) Acabou(null) else null) }
        1, 2 -> c.daCasa(c.lista.random(r).id) { it.copy(acabou = if (it.acabou == null) Acabou(null) else null) }
        3 -> c.item(c.itens.random(r).id) { if (it.precoCents == null) it else it.copy(precoCents = r.nextLong(100, 9_000)) }
        4 -> c.opcao(c.opcoes.random(r).id) { if (it.precoCents == null) it else it.copy(precoCents = r.nextLong(0, 9_000)) }
        5 -> c.etapa(c.etapas.random(r).id) { if (it.tipo == TipoEtapa.ESCOLHA) it.copy(ativa = !it.ativa) else it }
        6 -> c.etapa(c.etapas.random(r).id) { if (it.tipo == TipoEtapa.ESCOLHA) it.copy(limite = Limite(r.nextInt(0, 3), 3)) else it }
        7, 8 -> c.item(c.itens.random(r).id) { it.copy(alcool = !it.alcool) }
        9 -> c.opcao(c.opcoes.filter { it.precoPorTamanho.isNotEmpty() }.random(r).id) { o -> o.copy(precoPorTamanho = o.precoPorTamanho.mapValues { r.nextLong(100, 9_000) }, naoMistura = r.nextInt(4) == 0) }
        else -> c.daCasa(c.lista.random(r).id) { it.copy(alcool = !it.alcool, retiraveis = if (r.nextBoolean()) emptyList() else listOf(Ingrediente("x", "Cebola"))) }
    }

    private fun resposta(c: Conversa, r: Random): List<String> {
        val n = c.m.mostrados.size.coerceAtLeast(1)
        return when (r.nextInt(12)) {
            0 -> listOf("0"); 1 -> listOf("quero dois"); 2 -> listOf("${n + 1}"); 3 -> listOf("${r.nextInt(1, n + 1)}", "${r.nextInt(1, n + 1)}")
            4, 5 -> listOf((1..c.m.limite.max.coerceIn(1, n)).joinToString(" "))
            6 -> listOf(c.m.escolhidos.ifEmpty { listOf("") }.joinToString(" ") { "${r.nextInt(1, 5)}" })
            else -> listOf("${r.nextInt(1, n + 1)}")
        }
    }

    @Test fun passeioAoAcaso() {
        val base = modelo("marmita", "pizza", "hamburguer", "salgados", "acai", "bebidas")
        var fechados = 0; var conferidos = 0; var comAlcool = 0; var mudaram = 0; var subiram = 0
        repeat(2_000) { semente ->
            val r = Random(semente); val c = Conversa(base, umPorVez = semente % 2 == 0).comeca()
            repeat(40) { passo ->
                val onde = "semente $semente, passo $passo, tela ${c.m.tela}"
                if (r.nextInt(5) == 0) c.muda { mexe(it, r) }
                val antes = c.m
                when {
                    c.passo is Passo.Fechar -> { fechados++; c.confere() }
                    c.passo is Passo.Conferido && r.nextBoolean() -> c.repete(c.carrinho)
                    c.passo is Passo.MenuPrincipal || c.passo is Passo.NadaAVenda || c.passo is Passo.Conferido -> c.comeca()
                    r.nextInt(15) == 0 -> c.deNovo()
                    else -> c.diz(*resposta(c, r).toTypedArray())
                }
                val p = c.passo
                if (p is Passo.Mostrar || p is Passo.NaoEntendi) {
                    assertEquals(onde, c.m.mostrados.size, c.opcoes.size); assertTrue(onde, c.texto.length <= MAX_MENSAGEM)
                    val digita = c.m.tela == Tela.QUANTAS || c.m.tela == Tela.QUANTIDADE
                    assertTrue(onde, digita || c.opcoes.isNotEmpty()); assertTrue(onde, c.fala.titulo != null || c.m.tela == Tela.CARRINHO)
                }
                assertTrue(onde, c.carrinho.size <= MAX_LINHAS)
                for (l in c.carrinho) if (l.retrato.alcool) { comAlcool++; if (c.m.conferencia == null && antes.conferencia == null) assertEquals("$onde: álcool sem idade", true, c.m.maiorDeIdade) }
                // Quem acabou de entrar no carrinho tem o preço da conta naquele momento.
                // Tirar um ingrediente destaca a linha que já estava lá, com o preço que o cliente viu: não é item novo.
                if (p is Passo.Mostrar) for (i in c.m.destaque) {
                    val l = c.carrinho[i]
                    val agora = (situacao(c.cardapio, l.itemId, SEXTA) as? Situacao.AVenda)?.item
                    if (antes.carrinho.none { it.itemId == l.itemId && it.escolhas.porEtapa == l.escolhas.porEtapa }) {
                        val conta = agora?.let { calcular(it, l.escolhas) }
                        assertEquals("$onde: ${l.retrato.nome}, $conta, antes ${antes.tela}", (conta as? ResultadoDaConta.Ok)?.preco?.unidadeCents, l.unidadeCents)
                    }
                }
                if (p is Passo.Conferido) {
                    conferidos++; if (p.mudancas.isNotEmpty()) mudaram++
                    // Conferência de várias mensagens: a casa pode mexer numa linha já conferida. O "1" do resumo confere tudo de novo, e é ele que fecha.
                    if (antes.conferencia == null) for (l in c.carrinho) {
                        val item = c.cardapio.vende(l.itemId)
                        assertEquals(onde, l.unidadeCents, (calcular(item, l.escolhas) as ResultadoDaConta.Ok).preco.unidadeCents)
                        assertTrue(onde, !temAlcool(item, l.escolhas) || c.m.maiorDeIdade == true)
                    }
                    // Também quando a conferência levou várias mensagens: comparado com o carrinho de antes dela.
                    val originais = antes.conferencia?.originais ?: antes.carrinho
                    fun essencia(ls: List<LinhaDoCarrinho>) = ls.map { listOf(it.itemId, it.quantidade, it.unidadeCents, it.escolhas.porEtapa.values.flatten().toSet()) }
                    if (p.mudancas.isEmpty()) assertEquals("$onde: mudou em silêncio", essencia(originais), essencia(c.carrinho))
                    if (originais.size == c.carrinho.size) for ((a, d) in originais.zip(c.carrinho)) {
                        if (d.unidadeCents > a.unidadeCents) { subiram++; assertTrue("$onde: ${d.retrato.nome} subiu calado, ${p.mudancas}", p.mudancas.any { it is Mudanca.Preco && it.agoraCents == d.unidadeCents }) }
                    }
                }
            }
        }
        println("PASSEIO fechados=$fechados conferidos=$conferidos mudaram=$mudaram linhasComAlcool=$comAlcool subiram=$subiram")
        assertTrue("o passeio precisa passar por tudo", fechados > 300 && conferidos > 300 && mudaram > 100 && comAlcool > 100 && subiram > 50)
    }
}

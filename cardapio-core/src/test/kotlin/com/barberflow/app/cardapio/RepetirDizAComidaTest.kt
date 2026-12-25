package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quem vem de "Repetir o último" lê a comida antes de dizer "sim". Quem acabou de ver o carrinho lê a tela curta. */
class RepetirDizAComidaTest {
    private val ipe = Habitual(Recebimento.ENTREGA, Pagamento.PIX, bairroId = "centro", endereco = "Rua Ipê, 45")
    private val casa = marmita().comBebidas()
    private val bife = montarLinha(casa.vende("marmita"), "c", Escolhas(mapOf("tam" to listOf("tam.m"), "mis" to listOf("mis.bife"), "aco" to emptyList())))!!
    private val onde = "Entregar: Rua Ipê, 45, Centro, R$ 5,00\nPagar: Pix\n\n1 Sim\n2 Mudar entrega\n3 Mudar pagamento\n"
    private val curta = "*Igual à última vez?*\n${onde}4 Voltar\n0 Menu principal"

    private fun nova(c: CardapioDaCasa = casa) = Fechando(c).also { it.habitual = ipe }
    private fun repetido(vararg linhas: LinhaDoCarrinho) = nova().repete(linhas.toList()).also { assertEquals(Parte.IGUAL, it.parte) }
    private fun comida(c: Fechando) = c.texto.lines().drop(1).takeWhile { !it.startsWith("Entregar: ") }

    @Test fun aTelaMostraOPedidoEOfereceMudar() {
        val c = repetido(bife, bife.copy(quantidade = 2))
        assertEquals("*Igual à última vez?*\n1x Marmita M: bife acebolado\n2x Marmita M: bife acebolado\n${onde}4 Mudar o pedido\n0 Menu principal", c.texto)
        assertEquals("mandada de novo, continua inteira", c.texto, c.deNovo().texto)
        assertEquals("quem não foi entendido lê a comida de novo", listOf("1x Marmita M: bife acebolado"), comida(repetido(bife).diz("abacaxi")).filter { "Marmita" in it })
        val resumo = repetido(bife).diz("1"); assertEquals(Parte.RESUMO, resumo.parte); assertTrue(resumo.texto, "\n1x Marmita M: bife acebolado\n" in resumo.texto)
    }

    @Test fun seisLinhasCabemESeteViramCinco() {
        fun linhas(n: Int) = (1..n).map { bife.copy(quantidade = it) }.toTypedArray()
        fun nomes(n: Int) = (1..n).map { "${it}x Marmita M: bife acebolado" }
        for (n in 1..6) assertEquals(nomes(n), comida(repetido(*linhas(n))))
        assertEquals(nomes(5) + "e mais 2 itens, que aparecem no resumo.", comida(repetido(*linhas(7))))
        assertEquals(nomes(5) + "e mais 3 itens, que aparecem no resumo.", comida(repetido(*linhas(8))))
        assertEquals("e aparecem mesmo", 8, repetido(*linhas(8)).diz("1").texto.lines().count { "Marmita M" in it })
    }

    /** O corte de uma linha comprida nunca leva o "SEM": ele vem na frente. */
    @Test fun linhaCompridaECortadaComOSemNaFrente() {
        fun com(nome: String, letras: Int): Fechando {
            val c = CardapioDaCasa(
                listOf(Cardapio("c", "Pratos")), listOf(Categoria("cat", "c", "Pratos")), listOf(Item("i", "cat", nome, precoCents = 3_000L, retiraveis = listOf(CEBOLA))),
                listOf(Etapa("e", "i", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(5, 5))),
                (1..5).map { OpcaoDaEtapa("e.o$it", "e", "o$it", 0L, ordem = it) }, (1..5).map { OpcaoDaCasa("o$it", "Escolha $it ".padEnd(letras, 'b')) },
            )
            val linha = montarLinha(c.vende("i"), "c", Escolhas(mapOf("e" to (1..5).map { "e.o$it" }), setOf("item/cebola")))!!
            return nova(c).repete(List(30) { linha.copy(quantidade = it + 1) })
        }
        for (nome in listOf("Prato da casa", "Prato especial da casa ".padEnd(80, 'a'))) {
            val c = com(nome, 55); assertEquals(Parte.IGUAL, c.parte)
            val linhas = comida(c); assertEquals(6, linhas.size); assertEquals("e mais 25 itens, que aparecem no resumo.", linhas.last())
            for (l in linhas.dropLast(1)) { assertTrue(l, l.length in 100..120); assertTrue(l, "SEM cebola" in l); assertTrue(l, l.endsWith("…")) }
            assertTrue("${c.texto.length}", c.texto.length < 1_200)
        }
        val inteira = comida(com("Prato", 10)).first(); assertTrue(inteira, inteira.length <= 120 && !inteira.endsWith("…") && inteira.endsWith("SEM cebola"))
    }

    @Test fun oQueMudouApareceNoCarrinhoEDepoisATelaCurta() {
        val maisCaro = casa.opcao("tam.m") { it.copy(precoCents = 2_500) }
        for (c in listOf(nova(maisCaro).repete(listOf(bife)), nova().repete(listOf(bife), listOf("Pastel")))) {
            assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertEquals(Parte.MONTANDO, c.parte); assertTrue(c.avisos.isNotEmpty())
            assertEquals(curta, c.faz("Fechar").texto)
        }
    }

    @Test fun quemPassaPeloCarrinhoLeATelaDeSempre() {
        assertEquals("1 Fazer pedido", curta, marmitaPronta(casa).also { it.habitual = ipe }.faz("Fechar").texto)
        for (volta in listOf("4", "voltar", "Voltar", "mudar o pedido")) {
            val c = repetido(bife).diz(volta); assertEquals(volta, Parte.MONTANDO to Tela.CARRINHO, c.parte to c.p.montagem.tela)
            assertEquals(volta, curta, c.faz("Fechar").texto)
        }
        // Voltou ao menu e entrou por "1 Fazer pedido", que abre o carrinho.
        val c = repetido(bife).diz("0"); assertTrue(c.a is Andamento.Menu); assertEquals(curta, c.comeca().faz("Fechar").texto)
        assertTrue("e repetir de novo mostra outra vez", "1x Marmita M: bife acebolado" in comida(c.repete(listOf(bife))))
    }

    @Test fun aPerguntaDeIdadeNoMeioNaoTiraAComida() {
        val cerveja = marmitaPronta(casa).faz("Pedir mais", "Bebidas", "Cerveja", "Tenho 18", "1").p.montagem.carrinho
        val c = nova().repete(cerveja); assertEquals(Tela.IDADE, c.p.montagem.tela); c.faz("Tenho 18")
        assertEquals(Parte.IGUAL, c.parte); assertEquals(cerveja.size, comida(c).size); assertTrue(c.texto, comida(c).any { "Cerveja" in it })
    }

    /** A observação e a alergia do último pedido continuam no resumo, com o aviso em cima. */
    @Test fun oRecadoTrazidoSegueParaOResumo() {
        val c = nova().repete(listOf(bife), recado = "sou alérgica a camarão"); assertEquals(listOf("1x Marmita M: bife acebolado"), comida(c)); assertFalse(c.texto, "camarão" in c.texto)
        c.diz("1"); assertTrue(c.texto, c.texto.startsWith("Trouxe também a observação do último pedido.")); assertTrue(c.texto, "\nObservação: sou alérgica a camarão\n" in c.texto)
    }
}

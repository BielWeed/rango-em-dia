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
    private val onde = "📍 Entregar: Rua Ipê, 45, Centro · R$ 5,00\n💳 Pagar: Pix\n\n*1*  Sim\n*2*  Mudar entrega\n*3*  Mudar pagamento\n"
    private val curta = "🔁 *Igual à última vez?*\n\n${onde}\n*4*  Voltar\n*0*  Menu principal"

    private fun nova(c: CardapioDaCasa = casa) = Fechando(c).also { it.habitual = ipe }
    private fun repetido(vararg linhas: LinhaDoCarrinho) = nova().repete(linhas.toList()).also { assertEquals(Parte.IGUAL, it.parte) }
    private fun comida(c: Fechando) = c.texto.lines().drop(2).takeWhile { it.isNotEmpty() }

    @Test fun aTelaMostraOPedidoEOfereceMudar() {
        val c = repetido(bife, bife.copy(quantidade = 2))
        assertEquals("🔁 *Igual à última vez?*\n\n*1x Marmita M*: bife acebolado\n*2x Marmita M*: bife acebolado\n\n${onde}*4*  Mudar o pedido\n\n*0*  Menu principal", c.texto)
        assertEquals("mandada de novo, continua inteira", c.texto, c.deNovo().texto)
        assertEquals("quem não foi entendido lê a comida de novo", listOf("*1x Marmita M*: bife acebolado"), repetido(bife).diz("abacaxi").texto.lines().filter { "Marmita" in it })
        val resumo = repetido(bife).diz("1"); assertEquals(Parte.RESUMO, resumo.parte); assertTrue(resumo.texto, "\n*1x Marmita M*\n_Bife acebolado_\n" in resumo.texto)
    }

    @Test fun seisLinhasCabemESeteViramCinco() {
        fun linhas(n: Int) = (1..n).map { bife.copy(quantidade = it) }.toTypedArray()
        fun nomes(n: Int) = (1..n).map { "*${it}x Marmita M*: bife acebolado" }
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
            for (l in linhas.dropLast(1)) { assertTrue(l, l.length in 100..122); assertTrue(l, "SEM cebola" in l); assertTrue(l, l.endsWith("…")) }
            assertTrue("${c.texto.length}", c.texto.length < 1_200)
        }
        val inteira = comida(com("Prato", 10)).first(); assertTrue(inteira, inteira.length <= 120 && !inteira.endsWith("…") && inteira.endsWith("SEM cebola"))
    }

    @Test fun oQueMudouApareceNoCarrinhoEDepoisATelaCurta() {
        val maisCaro = casa.opcao("tam.m") { it.copy(precoCents = 2_500) }
        for (c in listOf(nova(maisCaro).repete(listOf(bife)), nova().repete(listOf(bife), listOf("Pastel")))) {
            assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertEquals(Parte.MONTANDO, c.parte); assertTrue(c.avisos.isNotEmpty())
            assertEquals(curta, c.faz("Finalizar").texto)
        }
    }

    @Test fun quemPassaPeloCarrinhoLeATelaDeSempre() {
        assertEquals("1 Fazer pedido", curta, marmitaPronta(casa).also { it.habitual = ipe }.faz("Finalizar").texto)
        for (volta in listOf("4", "voltar", "Voltar", "mudar o pedido")) {
            val c = repetido(bife).diz(volta); assertEquals(volta, Parte.MONTANDO to Tela.CARRINHO, c.parte to c.p.montagem.tela)
            assertEquals(volta, curta, c.faz("Finalizar").texto)
        }
        // Voltou ao menu e entrou por "1 Fazer pedido", que abre o carrinho.
        val c = repetido(bife).diz("0"); assertTrue(c.a is Andamento.Menu); assertEquals(curta, c.comeca().faz("Finalizar").texto)
        assertTrue("e repetir de novo mostra outra vez", "*1x Marmita M*: bife acebolado" in comida(c.repete(listOf(bife))))
    }

    private val cerveja by lazy { marmitaPronta(casa).faz("Pedir mais", "Bebidas", "Cerveja", "Tenho 18", "1").p.montagem.carrinho }

    @Test fun aPerguntaDeIdadeNoMeioNaoTiraAComida() {
        val c = nova().repete(cerveja); assertEquals(Tela.IDADE, c.p.montagem.tela); c.faz("Tenho 18")
        assertEquals(Parte.IGUAL, c.parte); assertEquals(cerveja.size, comida(c).size); assertTrue(c.texto, comida(c).any { "Cerveja" in it })
        assertTrue(c.texto, "\n*4*  Mudar o pedido\n" in c.texto); assertEquals("mandada de novo, continua inteira", c.texto, c.deNovo().texto)
    }

    /** O bairro saiu: a primeira pergunta depois da idade também diz a comida, e só ela. */
    @Test fun aPrimeiraPerguntaDepoisDaIdadeDizAComida() {
        val outra = repetidoEm(::semBairro, *cerveja.toTypedArray()); assertEquals(Tela.IDADE, outra.p.montagem.tela); assertFalse(outra.texto, titulo in outra.texto); outra.faz("Tenho 18")
        assertEquals(Parte.RECEBER, outra.parte); assertTrue(outra.texto, outra.texto.startsWith("$titulo\n\n*1x Marmita M*: ")); assertTrue(outra.texto, "Cerveja" in outra.texto.substringBefore("🛵 *Como quer receber?*"))
        assertEquals(outra.texto, outra.deNovo().texto); assertFalse(titulo in outra.diz("1").texto); assertFalse(titulo in outra.diz("voltar").texto)
    }

    /** Sem 18 anos a bebida sai: ele lê no carrinho o que sobrou, com o motivo, e as perguntas seguintes não repetem a comida. */
    @Test fun semDezoitoAnosALeituraEDoQueSobrou() {
        for (muda in listOf({ l: LojaNoTurno -> l }, ::semBairro)) {
            val c = repetidoEm(muda, *cerveja.toTypedArray()).faz("Tenho menos"); assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertEquals(1, c.p.montagem.carrinho.size)
            assertTrue(c.texto, c.texto.startsWith("Cerveja 600 ml não pode entrar no pedido: é só para maiores de 18.\n\n🛒 *Seu pedido até agora*\n\n*1x Marmita M* · R$ 22,00\n_Frango grelhado. Arroz, feijão, salada._\n\n*Subtotal: R$ 22,00*\n\n*1*  ✅ Finalizar pedido\n"))
            assertFalse(titulo in c.texto); c.faz("Finalizar"); assertFalse(c.parte == Parte.MONTANDO); assertFalse(c.texto, "Marmita" in c.texto || "Cerveja" in c.texto)
        }
    }

    /** A observação e a alergia do último pedido continuam no resumo, com o aviso em cima. */
    @Test fun oRecadoTrazidoSegueParaOResumo() {
        val c = nova().repete(listOf(bife), recado = "sou alérgica a camarão"); assertEquals(listOf("*1x Marmita M*: bife acebolado"), comida(c)); assertFalse(c.texto, "camarão" in c.texto)
        c.diz("1"); assertTrue(c.texto, c.texto.startsWith("Trouxe também a observação do último pedido.")); assertTrue(c.texto, "\nObservação: sou alérgica a camarão\n" in c.texto)
    }

    // ---- Quando "Igual à última vez?" não vale mais, a primeira pergunta diz a comida

    private val titulo = "🔁 *Repetindo seu último pedido:*"
    private fun semBairro(l: LojaNoTurno) = l.copy(bairros = l.bairros.filter { it.id != "centro" })
    private fun repetidoEm(muda: (LojaNoTurno) -> LojaNoTurno, vararg linhas: LinhaDoCarrinho) = nova().casa(muda).repete(linhas.toList())

    @Test fun aPrimeiraPerguntaDizAComidaQuandoAUltimaVezNaoValeMais() {
        for (muda in listOf(::semBairro, { l: LojaNoTurno -> l.copy(pagamentos = setOf(Pagamento.CARTAO, Pagamento.DINHEIRO)) })) {
            val c = repetidoEm(muda, bife); assertEquals(Parte.RECEBER, c.parte)
            assertEquals("$titulo\n\n*1x Marmita M*: bife acebolado\n\n🛵 *Como quer receber?*\n\n*1*  Entregar\n*2*  Retirar no local\n\n*3*  Voltar\n*0*  Menu principal", c.texto)
            assertEquals("mandada de novo, continua inteira", c.texto, c.deNovo().texto); assertTrue("quem não foi entendido lê de novo", titulo in c.diz("abacaxi").texto)
        }
        val soRetira = repetidoEm({ it.copy(entrega = null) }, bife); assertEquals(Parte.PAGAMENTO, soRetira.parte); assertTrue(soRetira.texto, soRetira.texto.startsWith("$titulo\n\n*1x Marmita M*: bife acebolado\n\n💳 *Como vai pagar?*\n"))
        val soEntrega = repetidoEm({ semBairro(it).copy(retirada = null) }, bife); assertEquals(Parte.BAIRRO, soEntrega.parte); assertTrue(soEntrega.texto, soEntrega.texto.startsWith("$titulo\n\n*1x Marmita M*: bife acebolado\n\n🏠 *Qual é o seu bairro?*\n"))
        assertTrue("sete linhas viram cinco", "e mais 2 itens, que aparecem no resumo.\n\n🛵 *Como quer" in repetidoEm(::semBairro, *(1..7).map { bife.copy(quantidade = it) }.toTypedArray()).texto)
    }

    @Test fun soNaPrimeiraTelaENuncaDepoisDoCarrinho() {
        for (resposta in listOf("1", "2", "entregar", "vou buscar", "3", "voltar")) { val c = repetidoEm(::semBairro, bife).diz(resposta); assertFalse(resposta, c.parte == Parte.RECEBER); assertFalse("$resposta: ${c.texto}", titulo in c.texto) }
        val volta = repetidoEm(::semBairro, bife).diz("1").diz("voltar"); assertEquals(Parte.RECEBER, volta.parte); assertFalse(volta.texto, titulo in volta.texto)
        // Já leu a comida em "Igual à última vez?".
        for (c in listOf(repetido(bife).diz("2"), repetido(bife).diz("3"), repetido(bife).localiza(), repetido(bife).casa(::semBairro).diz("1"))) { assertFalse("${c.parte}", c.parte == Parte.IGUAL); assertFalse(c.texto, titulo in c.texto) }
        val mudou = nova(casa.opcao("tam.m") { it.copy(precoCents = 2_500) }).casa(::semBairro).repete(listOf(bife)); assertEquals(Tela.CARRINHO, mudou.p.montagem.tela)
        assertFalse(titulo in mudou.texto); assertFalse(titulo in mudou.faz("Finalizar").texto)
        assertFalse("1 Fazer pedido", titulo in marmitaPronta(casa).faz("Finalizar").texto)
        // Um jeito só de receber e de pagar: a primeira tela já é o resumo, com os itens.
        val direto = repetidoEm({ it.copy(entrega = null, pagamentos = setOf(Pagamento.PIX)) }, bife); direto.habitual = null; direto.repete(listOf(bife))
        assertEquals(Parte.RESUMO, direto.parte); assertFalse(titulo in direto.texto); assertEquals(1, direto.texto.lines().count { "Marmita M" in it })
    }

    /** O pior caso: a lista de bairros cheia de nomes compridos, embaixo de um pedido enorme e de um aviso. */
    @Test fun aComidaCabeEmCimaDaListaDeBairros() {
        val muitos = (1..40).map { Bairro("b$it", "Residencial Parque das Nações Unidas quadra $it ".padEnd(90, 'q'), 500L + it) }
        val comprida = bife.copy(retrato = bife.retrato.copy(nome = "Prato especial da casa ".padEnd(80, 'a')))
        for (nomes in listOf(muitos, muitos.map { it.copy(nome = it.nome.padEnd(400, 'z')) })) {
            val c = nova().casa { it.copy(retirada = null, bairros = nomes) }.repete(List(30) { bife.copy(quantidade = it + 1) }); assertEquals(Parte.BAIRRO, c.parte)
            c.p = c.p.copy(montagem = c.p.montagem.copy(carrinho = List(30) { comprida.copy(quantidade = it + 1) })); c.deNovo()
            val cheia = texto(c.falar.fala.copy(avisos = listOf("Você já tem o pedido #1 em andamento. Este será outro pedido, separado. Para acrescentar algo no #1, mande *falar com a casa*.")))
            for (t in listOf(c.texto, cheia)) {
                assertTrue("${t.length}", t.length <= MAX_MENSAGEM); assertTrue(t, "$titulo\n\n*1x Prato especial da casa" in t); assertTrue(t, "\ne mais 25 itens, que aparecem no resumo.\n\n🏠 *Qual é o seu bairro?*\n\n*1*  Residencial" in t)
                for (n in 1..10) assertTrue("bairro $n", t.lines().any { it.startsWith("*$n*  Residencial") && it.endsWith(" · R$ 5,${"%02d".format(n)}") })
                assertTrue(t, t.endsWith("\n*11*  Ver mais\n*12*  Voltar\n*0*  Menu principal"))
            }
            c.diz("11"); assertEquals(1, c.p.pagina); assertFalse("na segunda página ele já leu", titulo in c.texto)
        }
    }
}

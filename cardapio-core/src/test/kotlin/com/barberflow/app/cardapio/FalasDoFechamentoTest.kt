package com.barberflow.app.cardapio

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Letra por letra, contra as telas aprovadas 06 e 07. */
class FalasDoFechamentoTest {
    @Test fun aNoticiaDoCanceladoNaoVaiDuasVezesNaMesmaMensagem() {
        val comPix = "O pedido #14 foi cancelado.\n${TextosDaCasa.PIX_A_DEVOLVER}"
        assertEquals(null, TextosDaCasa.semNoticiaRepetida(comPix, "O pedido #14 foi cancelado. O pedido #15 continua com a casa.\n${TextosDaCasa.PIX_A_DEVOLVER}\n\nmenu"))
        // A oferta do dinheiro só sai do aviso quando a resposta também a traz.
        assertEquals(TextosDaCasa.PIX_A_DEVOLVER, TextosDaCasa.semNoticiaRepetida(comPix, "O pedido #14 foi cancelado.\n\nmenu"))
        for (aviso in listOf(comPix, "Pronto, cancelei.", "*Pedido #15*\nRecebido.\n\n$comPix")) assertEquals(aviso, TextosDaCasa.semNoticiaRepetida(aviso, "O pedido #1 foi cancelado.\n\nmenu"))
        assertEquals("*Pedido #15*\nRecebido.", TextosDaCasa.semNoticiaRepetida("*Pedido #15*\nRecebido.\n\n$comPix", "$comPix\n\nmenu"))
        assertTrue(TextosDaCasa.citaOPedido("*Pedido #1*", 1)); assertFalse(TextosDaCasa.citaOPedido("*Pedido #14*", 1))
    }

    private val opcoesDoResumo = "*1*  ✅ Confirmar pedido\n*2*  📝 Escrever uma observação\n*3*  ✏️ Mudar o pedido\n*4*  🔁 Mudar entrega ou pagamento\n\n*0*  Menu principal"

    @Test fun marmitaClienteNovo() {
        val c = marmitaPronta()
        assertEquals("🛵 *Como quer receber?*\n\n*1*  Entregar\n*2*  Retirar no local\n\n*3*  Voltar\n*0*  Menu principal", c.faz("Finalizar").texto)
        assertEquals("🏠 *Qual é o seu bairro?*\n\n*1*  Centro · R$ 5,00\n*2*  Jardim América · R$ 6,00\n*3*  Outro bairro · R$ 9,00\n\n*4*  Voltar\n*0*  Menu principal", c.diz("1").texto)
        assertEquals("🏠 *Rua, número e um ponto de referência?*\n\nOu mande *voltar*.", c.diz("1").texto)
        assertEquals(
            "🏠 *Confira o endereço. Está certo?*\n\nRua das Flores, 120, portão azul\nCentro · R$ 5,00\n\n*1*  Está certo\n*2*  Corrigir o endereço\n*3*  Mudar o bairro\n\n*0*  Menu principal",
            c.diz("Rua das Flores, 120, portão azul").texto,
        )
        assertEquals("💳 *Como vai pagar?*\n\n*Total: R$ 27,00*\n_com a entrega_\n\n*1*  Pix\n*2*  Cartão na entrega\n*3*  Dinheiro, sem troco\n*4*  Dinheiro, com troco\n\n*5*  Voltar\n*0*  Menu principal", c.diz("1").texto)
        assertEquals(
            "📋 *Confira seu pedido*\n\n*1x Marmita M*\n_Frango grelhado, arroz, feijão, salada_\n\n📍 Entrega: Rua das Flores, 120, portão azul, Centro\n💳 Pix\n🕐 Previsão: 40 a 60 min\n\n" +
                "*Total: R$ 27,00*\n_com a entrega de R$ 5,00_\n\n$opcoesDoResumo",
            c.diz("1").texto,
        )
        assertEquals(
            "🎉 *Recebemos seu pedido #20!*\nA casa vai conferir. Para saber como está, mande *meu pedido*.\n🕐 Previsão: entre 12h40 e 13h.\n\n💳 *Chave Pix*\n\npix@cantinadavila.exemplo\n\nPara copiar só a chave, mande *chave*.\nCantina da Vila, R$ 27,00\nMande o comprovante nesta conversa.\n\nNÃO É DOCUMENTO FISCAL",
            textoRecebido(20, c.diz("1").fechado, c.loja),
        )
    }

    @Test fun pizzaComCervejaClienteConhecido() {
        val c = Fechando(pizza().comBebidas()).comeca()
        c.habitual = Habitual(Recebimento.ENTREGA, Pagamento.DINHEIRO, comTroco = true, bairroId = "jardim", endereco = "Rua Ipê, 45, casa 2")
        c.faz("Pizza", "Grande", "1 3", "Sem borda", "Tirar ingrediente", "Cebola", "Pedir mais", "Bebidas", "Cerveja", "Tenho 18", "1")
        assertEquals(
            "🔁 *Igual à última vez?*\n\n📍 Entregar: Rua Ipê, 45, casa 2, Jardim América · R$ 6,00\n💵 Pagar: dinheiro, com troco\n\n*1*  Sim\n*2*  Mudar entrega\n*3*  Mudar pagamento\n\n*4*  Voltar\n*0*  Menu principal",
            c.faz("Finalizar").texto,
        )
        assertEquals("💵 *Troco para quanto?*\n\n*Total: R$ 73,00*\n_com a entrega_\n\nExemplo: 100. Ou mande *voltar*.", c.diz("1").texto)
        val resumo = c.diz("100").texto
        assertTrue(resumo, resumo.startsWith("📋 *Confira seu pedido*\n\n*1x Pizza grande*\n_Metade calabresa SEM cebola, metade frango com catupiry_"))
        assertTrue(resumo, resumo.endsWith("*1x Cerveja 600 ml*\n\n📍 Entrega: Rua Ipê, 45, casa 2, Jardim América\n💵 Dinheiro, troco para R$ 100,00\n🕐 Previsão: 40 a 60 min\n\n*Total: R$ 73,00*\n_com a entrega de R$ 6,00_\n\n$opcoesDoResumo"))
        assertEquals("📝 *Escreva sua observação.*\n\nEla não muda o preço. Mudou de ideia? Mande *voltar*.", c.diz("2").texto)
        assertTrue(c.diz("cortar em 12 pedaços").texto.contains("\nObservação: cortar em 12 pedaços\n\n*Total: R$ 73,00*"))
        assertEquals(
            "🎉 *Recebemos seu pedido #31!*\nDeu tudo certo! A casa vai conferir. Para saber como está, mande *meu pedido*.\n🕐 Previsão: entre 12h40 e 13h.\nTenha um documento com foto na entrega.\n\nNÃO É DOCUMENTO FISCAL",
            textoRecebido(31, c.diz("1").fechado, c.loja),
        )
    }

    @Test fun retirada() {
        val c = marmitaPronta().faz("Finalizar", "Retirar", "Dinheiro, sem")
        assertEquals("📋 *Confira seu pedido*\n\n*1x Marmita M*\n_Frango grelhado, arroz, feijão, salada_\n\n📍 Retirar em: Rua do Mercado, 10\n💵 Dinheiro, sem troco\n🕐 Previsão: 20 a 30 min\n\n*Total: R$ 22,00*\n\n$opcoesDoResumo", c.texto)
    }

    @Test fun entregaQueAindaNaoComecou() {
        val turnos = listOf(Turno("t", marmita().cardapios.single().id, 5, 480, 690, 900))
        val c = Fechando(marmita(), "2026-12-25T09:00:00", turnos).comeca().faz("Marmita", "M,", "Frango", "1 2 4", "Finalizar", "Retirar", "Pix")
        assertTrue(c.texto, c.texto.contains("\n🕐 Previsão: entre 11h30 e 12h\n"))
        val f = c.diz("1").fechado
        assertEquals("a promessa gravada é a mesma do resumo", hora("2026-12-25T11:30:00") to hora("2026-12-25T12:00:00"), f.previsaoDe to f.previsaoAte)
        assertTrue(textoRecebido(1, f, c.loja).contains("\n🕐 Previsão: entre 11h30 e 12h.\n"))
    }

    @Test fun entregaGratis() {
        val c = marmitaPronta().casa { l -> l.copy(bairros = listOf(Bairro("centro", "Centro", 0))) }.faz("Finalizar", "Entregar")
        assertEquals(listOf("Centro, entrega grátis", "Voltar"), c.opcoes)
        assertTrue(c.faz("Centro", "Rua das Flores, 120", "Está certo", "Pix").texto.contains("*Total: R$ 22,00*\n_com entrega grátis_"))
    }

    @Test fun muitosBairrosEmPaginas() {
        val c = marmitaPronta().casa { l -> l.copy(bairros = (1..23).map { Bairro("b$it", "Bairro $it", 100L * it) }) }.faz("Finalizar", "Entregar")
        assertEquals(12, c.opcoes.size); assertEquals(listOf("Ver mais", "Voltar"), c.opcoes.takeLast(2))
        c.faz("Ver mais", "Ver mais"); assertEquals(listOf("Bairro 21, R$ 21,00", "Bairro 22, R$ 22,00", "Bairro 23, R$ 23,00", "Ver os anteriores", "Voltar"), c.opcoes)
        assertEquals("b23", c.diz("3").p.bairroId)
    }

    @Test fun textoDoClienteNaoViraFormatacao() {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro").diz("Rua *Total: R$ 1,00* 5").faz("Está certo", "Pix")
        assertFalse(c.texto, c.texto.contains("*Total: R$ 1,00*"))
    }

    @Test fun pedidoEnormeCabeNaMensagem() {
        val c = marmitaPronta()
        val linha = c.p.montagem.carrinho.single()
        val nomes = linha.retrato.copy(nome = "Marmita com um nome bem comprido mesmo, daquelas de quem escreve tudo no nome do prato")
        c.p = c.p.copy(montagem = c.p.montagem.copy(carrinho = List(MAX_LINHAS) { linha.copy(quantidade = it + 1, retrato = nomes) }))
        c.faz("Finalizar", "Entregar", "Centro").diz("R".repeat(200)).faz("Está certo", "Pix", "Escrever").diz("o".repeat(200))
        assertEquals(Parte.RESUMO, c.parte); assertTrue("${c.texto.length}", c.texto.length <= MAX_MENSAGEM)
        assertEquals("nenhuma linha some", MAX_LINHAS, c.texto.lines().count { it.contains("x Marmita") })
    }

    // ---- Passeio

    private fun mexe(c: Fechando, r: Random) {
        when (r.nextInt(11)) {
            0 -> c.muda { it.acabou(listOf("frango", "bife", "arroz", "feijao").random(r)) }
            1 -> c.muda { it.copy(lista = it.lista.map { o -> o.copy(acabou = null) }) }
            2 -> c.muda { it.opcao("tam.m") { o -> o.copy(precoCents = r.nextLong(1_000, 6_000)) } }
            3 -> c.muda { it.item("cerveja") { i -> i.copy(precoCents = r.nextLong(500, 3_000)) } }
            4 -> c.casa { l -> l.copy(bairros = listOf("centro", "jardim", "outro").filter { r.nextInt(4) > 0 }.map { Bairro(it, it, r.nextLong(0, 1_500)) }) }
            5 -> c.casa { l -> l.copy(pagamentos = Pagamento.entries.filter { r.nextInt(4) > 0 }.toSet()) }
            6 -> c.casa { it.copy(minimoCents = r.nextLong(0, 4_000)) }
            7 -> c.casa { it.copy(entrega = if (r.nextInt(4) > 0) Prazo(40, 60) else null, retirada = if (r.nextInt(4) > 0) Prazo(20, 30) else null) }
            // Tira o bairro e a retirada de uma vez: a entrega vira o único jeito de quem já tinha escolhido um bairro que sumiu.
            8 -> c.casa { l -> l.copy(bairros = l.bairros.filter { it.id != "centro" }.ifEmpty { listOf(Bairro("jardim", "Jardim América", 600)) }, retirada = null) }
            // Nomes como a dona escreve: vírgula, hífen, número na frente e espaço que ninguém vê.
            9 -> c.muda {
                it.copy(
                    itens = it.itens.map { i -> if (i.id == "agua") i.copy(nome = listOf("Água, com gás", "Água-com gás", "10 mini águas", "Água\u00A0mineral\u200B", "Água", "Água, 6 unidades", "Cento de água").random(r)) else i },
                    lista = it.lista.map { o -> if (o.id == "frango") o.copy(nome = listOf("Frango, com milho", "Frango-xadrez", "Frango\u00A0grelhado", "2 carnes", "Bife").random(r)) else o },
                )
            }
            else -> { c.casaAgora = if (r.nextBoolean()) CasaAgora(pausa = Pausa.AteEuVoltar) else CasaAgora(); c.vendeAlcool = r.nextInt(4) > 0 }
        }
    }

    private fun resposta(c: Fechando, r: Random): String {
        val n = c.falar.fala.opcoes.size
        if (r.nextInt(12) == 0) return listOf("0", "quero dois", "${n + 1}", "?").random(r)
        // Às vezes escreve o nome, ou um pedaço dele, no lugar do número.
        if (c.parte == Parte.MONTANDO && n > 0 && r.nextInt(6) == 0) {
            val nome = c.falar.fala.opcoes.random(r).texto.substringBefore('\n').substringBefore(", R$")
            return listOf(nome, nome.substringBefore(' '), nome.substringBefore(',').replace('-', ' '), "o ${r.nextInt(1, n + 1)}").random(r)
        }
        return when {
            c.parte == Parte.ENDERECO -> "Rua ${r.nextInt(900)}, casa"
            c.parte == Parte.TROCO -> "${r.nextInt(5, 200)}"
            c.parte == Parte.OBSERVACAO -> listOf("mandar talher", "1").random(r)
            // Na quantidade: números altos, "unidades", "vezes" e o "sim" da pergunta "10 vezes mesmo?".
            n == 0 && r.nextInt(5) == 0 -> if (c.p.montagem.aConfirmar.isNotEmpty()) listOf("sim", "sim, 2", "voltar", "10 unidades").random(r) else listOf("${r.nextInt(4, 30)}", "${r.nextInt(1, 30)} unidades", "duas vezes").random(r)
            n == 0 -> List(c.p.montagem.escolhidos.size.coerceAtLeast(1)) { "${r.nextInt(1, 4)}" }.joinToString(" ")
            // Puxa para a frente: fechar e confirmar são a opção 1.
            (c.parte == Parte.RESUMO || c.p.montagem.tela == Tela.CARRINHO) && r.nextInt(3) > 0 -> "1"
            else -> "${r.nextInt(1, n + 1)}"
        }
    }

    @Test fun passeioAoAcasoAteConfirmar() {
        var confirmados = 0; var entregas = 0; var comTroco = 0; var comAlcool = 0; var resumosNovos = 0; var paradas = 0; var conferidas = 0
        repeat(3_000) { semente ->
            val r = Random(semente)
            // Um terço das conversas já começa com bebidas cujo nome conta peças.
            val bebidas = marmita().comBebidas().let { if (semente % 3 != 0) it else it.item("agua") { i -> i.copy(nome = "Água, 6 unidades") }.item("refri") { i -> i.copy(nome = "10 mini refris") } }
            val c = Fechando(bebidas).comeca()
            if (r.nextBoolean()) c.habitual = Habitual(Recebimento.entries.random(r), Pagamento.entries.random(r), r.nextBoolean(), "centro", "Rua Ipê, 45")
            for (passo in 1..60) {
                val onde = "semente $semente, passo $passo, ${c.parte}, ${c.p.montagem.tela}"
                val mexeu = r.nextInt(6) == 0; if (mexeu) mexe(c, r)
                val antes = c.p; val eraResumo = (c.a as? Andamento.Falar)?.takeIf { c.parte == Parte.RESUMO }?.let { c.texto }
                val disse = if (c.a is Andamento.Falar) resposta(c, r) else null
                when {
                    disse == null -> c.comeca()
                    r.nextInt(20) == 0 -> { c.deNovo(); if (!mexeu) assertEquals(onde, antes, c.p); continue }
                    r.nextInt(40) == 0 -> { c.localiza(); continue }
                    else -> c.diz(disse)
                }
                val agora = c.p.montagem
                if (agora.aConfirmar.isNotEmpty()) { conferidas++; assertTrue("$onde: pergunta fora da tela", agora.tela == Tela.QUANTAS || agora.tela == Tela.QUANTIDADE) }
                // Dez vezes ou mais de um nome que conta peças só entra depois de o cliente ter lido a pergunta.
                if (antes.montagem.aConfirmar.isEmpty() && (antes.montagem.tela == Tela.QUANTAS || antes.montagem.tela == Tela.QUANTIDADE)) {
                    fun dosQueContam(x: Montagem) = x.carrinho.filter { "unidades" in it.retrato.nome || "Cento" in it.retrato.nome || it.retrato.nome.startsWith("10 mini") }.sumOf { it.quantidade }
                    assertTrue("$onde: $disse levou sem perguntar", dosQueContam(agora) - dosQueContam(antes.montagem) < 10)
                }
                when (val a = c.a) {
                    is Andamento.Falar -> {
                        assertTrue("$onde: ${c.texto.length}", c.texto.length <= MAX_MENSAGEM); assertTrue(onde, a.fala.avisos.none { it.isEmpty() })
                        if (c.parte == Parte.RESUMO) {
                            assertEquals("$onde: total", subtotal(c.p.montagem.carrinho)!! + c.p.visto!!.taxaCents, c.p.visto!!.totalCents)
                            assertTrue(onde, c.texto.contains(reais(c.p.visto!!.totalCents)))
                            if (eraResumo != null && disse == "1") { resumosNovos++; assertTrue("$onde: resumo novo sem dizer o que mudou", a.refeita) }
                        }
                    }
                    is Andamento.Parada -> { paradas++; assertEquals(onde, antes.montagem.carrinho, c.p.montagem.carrinho) }
                    is Andamento.Confirmado -> {
                        confirmados++; val f = a.fechado; val visto = antes.visto!!
                        assertEquals("$onde: só o 1 no resumo confirma", "1", disse)
                        assertTrue("$onde: o cliente viu este total", eraResumo!!.contains("*Total: ${reais(f.totalCents)}"))
                        assertEquals(onde, visto, Visto(f.taxaCents, f.totalCents)); assertEquals(onde, f.subtotalCents + f.taxaCents, f.totalCents)
                        assertEquals(onde, f.linhas.sumOf { it.totalCents }, f.subtotalCents)
                        for (l in f.linhas) assertEquals(onde, l.unidadeCents, (calcular(c.loja.casa.cardapio.vende(l.itemId), l.escolhas) as ResultadoDaConta.Ok).preco.unidadeCents)
                        assertTrue(onde, f.pagamento in c.base.pagamentos); assertTrue(onde, f.recebimento == Recebimento.RETIRADA || f.subtotalCents >= c.base.minimoCents)
                        if (f.recebimento == Recebimento.RETIRADA) { assertEquals(onde, 0L, f.taxaCents); assertEquals(onde, null, f.endereco) } else {
                            entregas++; assertEquals(onde, c.base.bairros.first { it.id == f.bairro!!.id }.taxaCents, f.taxaCents); assertTrue(onde, f.endereco!!.isNotEmpty())
                        }
                        f.trocoCents?.let { comTroco++; assertTrue(onde, it > f.totalCents); assertEquals(onde, Pagamento.DINHEIRO, f.pagamento) }
                        assertEquals(onde, f.linhas.any { it.itemId == "cerveja" }, f.conferirIdade)
                        if (f.conferirIdade) { comAlcool++; assertEquals("$onde: álcool sem idade", true, c.p.montagem.maiorDeIdade); assertTrue(onde, c.vendeAlcool) }
                        assertEquals(onde, f, conferirParaGravar(c.p, c.loja)); assertTrue(onde, c.casaAgora.pausa == null)
                        break
                    }
                    else -> {}
                }
            }
        }
        println("PASSEIO confirmados=$confirmados entregas=$entregas comTroco=$comTroco comAlcool=$comAlcool resumosNovos=$resumosNovos paradas=$paradas conferidas=$conferidas")
        assertTrue("o passeio precisa passar por tudo", confirmados > 500 && entregas > 200 && comTroco > 50 && comAlcool > 100 && resumosNovos > 50 && paradas > 50 && conferidas > 100)
    }
}

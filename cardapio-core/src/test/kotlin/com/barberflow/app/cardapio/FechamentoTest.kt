package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FechamentoTest {
    private val ipe = Habitual(Recebimento.ENTREGA, Pagamento.DINHEIRO, comTroco = true, bairroId = "jardim", endereco = "Rua Ipê, 45, casa 2")

    // ---- O caminho comum

    @Test fun entregaNoPix() {
        val f = noResumo().diz("1").fechado
        assertEquals(listOf(2_200L, 500L, 2_700L), listOf(f.subtotalCents, f.taxaCents, f.totalCents))
        assertEquals("Centro", f.bairro?.nome); assertEquals("Rua das Flores, 120, portão azul", f.endereco)
        assertEquals(Pagamento.PIX, f.pagamento); assertNull(f.trocoCents); assertFalse(f.conferirIdade)
        assertEquals(hora("2026-12-25T12:40:00"), f.previsaoDe); assertEquals(hora("2026-12-25T13:00:00"), f.previsaoAte)
    }

    @Test fun retiradaPulaBairroEnderecoETaxa() {
        val c = marmitaPronta().faz("Finalizar", "Retirar")
        assertEquals(Parte.PAGAMENTO, c.parte); assertEquals("Cartão na retirada", c.opcoes[1])
        val f = c.faz("Cartão", "Confirmar").fechado
        assertEquals(0L, f.taxaCents); assertEquals(2_200L, f.totalCents); assertNull(f.bairro); assertNull(f.endereco)
        assertEquals(hora("2026-12-25T12:20:00"), f.previsaoDe)
    }

    @Test fun umJeitoSoNaoEPerguntado() {
        assertEquals(Parte.BAIRRO, marmitaPronta().casa { it.copy(retirada = null) }.faz("Finalizar").parte)
        assertEquals(Parte.PAGAMENTO, marmitaPronta().casa { it.copy(entrega = null) }.faz("Finalizar").parte)
        val soPix = marmitaPronta().casa { it.copy(entrega = null, pagamentos = setOf(Pagamento.PIX)) }.faz("Finalizar")
        assertEquals("um pagamento só também não", Parte.RESUMO, soPix.parte)
        assertEquals("dinheiro ainda pergunta do troco", Parte.PAGAMENTO, marmitaPronta().casa { it.copy(entrega = null, pagamentos = setOf(Pagamento.DINHEIRO)) }.faz("Finalizar").parte)
    }

    @Test fun semComoReceberOuCobrarChamaUmaPessoa() {
        assertTrue(marmitaPronta().casa { it.copy(entrega = null, retirada = null) }.faz("Finalizar").a is Andamento.ChamarPessoa)
        assertTrue(marmitaPronta().casa { it.copy(bairros = emptyList(), retirada = null) }.faz("Finalizar").a is Andamento.ChamarPessoa)
        val c = marmitaPronta().casa { it.copy(pagamentos = emptySet()) }.faz("Finalizar")
        assertTrue(c.a is Andamento.ChamarPessoa); assertEquals("o carrinho fica", 1, c.p.montagem.carrinho.size)
    }

    // ---- Pedido mínimo

    @Test fun abaixoDoMinimoFicaNoCarrinho() {
        val c = marmitaPronta().casa { it.copy(minimoCents = 3_000, retirada = null) }.faz("Finalizar")
        assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertEquals("Faltam R$ 8,00 para o pedido mínimo de R$ 30,00.", c.avisos)
        assertEquals("a taxa não conta para o mínimo", Parte.MONTANDO, c.parte)
        assertEquals(Parte.BAIRRO, c.faz("Mudar quantidade", "2", "Finalizar").parte)
    }

    @Test fun quemRetiraNaoTemMinimo() {
        val c = marmitaPronta().casa { it.copy(minimoCents = 3_000) }.faz("Finalizar", "Entregar")
        assertEquals(Tela.CARRINHO, c.p.montagem.tela)
        assertEquals("Faltam R$ 8,00 para o pedido mínimo de R$ 30,00 na entrega. Para retirar na casa, não tem mínimo.", c.avisos)
        assertEquals("pode trocar de ideia", Parte.RECEBER, c.faz("Finalizar").parte)
        assertEquals(Parte.PAGAMENTO, c.faz("Retirar").parte)
        assertEquals(2_200L, c.faz("Pix", "Confirmar").fechado.subtotalCents)
    }

    @Test fun bairroDeOutraPaginaPeloNome() {
        val muitos = (1..30).map { Bairro("b$it", "Bairro ${it}º", 500L + it) } + Bairro("ze", "São José", 900L)
        val c = marmitaPronta().casa { it.copy(bairros = muitos) }.faz("Finalizar", "Entregar"); assertFalse("São José" in c.texto)
        assertEquals(Parte.ENDERECO, c.diz("sao jose").parte); assertEquals("ze", c.p.bairroId)
    }

    @Test fun bairroComARuaJuntoEscolheOBairroEPedeOEndereco() {
        fun naLista(f: (LojaNoTurno) -> LojaNoTurno = { it }) = marmitaPronta().casa(f).faz("Finalizar", "Entregar")
        for ((dito, id) in listOf(
            "Centro, rua das flores 120" to "centro", "no jardim america, rua ipe 45" to "jardim", "moro no centro" to "centro", "é no centro, pix" to "centro",
            "Jardim America obrigado" to "jardim", "bairro centro por favor" to "centro", "Fica no Jardim América" to "jardim", "centro, não tem campainha" to "centro",
        )) {
            val c = naLista().diz(dito); assertEquals(dito, Parte.ENDERECO, c.parte); assertEquals(dito, id, c.p.bairroId)
            assertNull("a rua ainda é perguntada: $dito", c.p.endereco)
        }
        for (dito in listOf(
            "não é no centro", "centro não", "centro, não, jardim américa", "centro, jardim américa", "centro ou jardim américa", "moro no centro, perto do jardim américa",
            "entrega no centro?", "centro, aceita pix?", "centro, quanto fica a entrega", "perto do centro", "moro perto do centro", "rua do centro, 10", "centro, vou buscar", "Vila Longe, rua 10",
        )) { val c = naLista().diz(dito); assertEquals(dito, Parte.BAIRRO, c.parte); assertNull(dito, c.p.bairroId); assertFalse(dito, c.falar.entendeu) }
        // Com "Centro Norte" na lista, só o nome sozinho escolhe o Centro.
        val dois = { l: LojaNoTurno -> l.copy(bairros = listOf(Bairro("c", "Centro", 500), Bairro("n", "Centro Norte", 900), Bairro("retiro", "Retiro", 700))) }
        for (dito in listOf("Centro, rua das flores 120", "moro no centro")) assertEquals(dito, Parte.BAIRRO, naLista(dois).diz(dito).parte)
        assertEquals("c", naLista(dois).diz("centro").p.bairroId); assertEquals("n", naLista(dois).diz("Centro Norte, rua 3").p.bairroId)
        assertEquals("retiro", naLista { dois(it).copy(retirada = null) }.diz("moro no retiro").p.bairroId)
        val pagina = marmitaPronta().casa { l -> l.copy(bairros = (1..30).map { Bairro("b$it", "Vila ${it}a", 500L) } + Bairro("ze", "São José", 900L)) }.faz("Finalizar", "Entregar")
        assertEquals("em outra página", "ze", pagina.diz("moro no são josé, rua 2").p.bairroId)
    }

    /** Trocou de bairro na mesma frase, com um que a casa não tem na lista: a taxa seria a do bairro errado. */
    @Test fun bairroCorrigidoNaMesmaFrasePergunta() {
        for (dito in listOf(
            "centro, mas entrega na vila nova", "centro, na verdade vila nova", "centro, digo, vila nova", "centro, quer dizer, vila nova", "centro, errei, vila nova", "centro, não, vila nova", "Centro, rua do Bairro Novo 10", "centro, rua a, bairro vila nova",
        )) { val c = marmitaPronta().faz("Finalizar", "Entregar").diz(dito); assertEquals(dito, Parte.BAIRRO, c.parte); assertNull(dito, c.p.bairroId); assertFalse(dito, c.falar.entendeu) }
        for (dito in listOf("centro, rua das masmorras 3", "centro, não tem campainha")) assertEquals(dito, "centro", marmitaPronta().faz("Finalizar", "Entregar").diz(dito).p.bairroId)
    }

    /** O bairro existe: a pergunta volta sem dizer que não achou. */
    @Test fun bairroDaListaComOutraConversaSoPerguntaDeNovo() {
        val antes = marmitaPronta().faz("Finalizar", "Entregar")
        for (dito in listOf("centro, mas o portão é azul", "moro no centro, mas o portão é azul", "centro, digo, vila nova")) {
            val c = marmitaPronta().faz("Finalizar", "Entregar").diz(dito)
            assertEquals(dito, Parte.BAIRRO, c.parte); assertEquals(dito, "", c.avisos); assertEquals(dito, antes.falar.fala.titulo, c.falar.fala.titulo); assertFalse(dito, c.falar.entendeu)
        }
        assertTrue(marmitaPronta().faz("Finalizar", "Entregar").diz("vila longe, mas o portão é azul").avisos.startsWith("Não achei esse bairro"))
    }

    @Test fun comecoDoNomeNaoEscolheBairro() {
        val c = marmitaPronta().casa { it.copy(bairros = listOf(Bairro("op", "São José Operário", 1_200L), Bairro("c", "Centro", 500L))) }.faz("Finalizar", "Entregar")
        c.diz("São José"); assertEquals("a taxa seria outra", Parte.BAIRRO, c.parte); assertFalse(c.falar.entendeu)
        assertEquals(Parte.ENDERECO, c.diz("sao jose operario").parte); assertEquals("op", c.p.bairroId)
        val d = marmitaPronta().casa { it.copy(bairros = listOf(Bairro("c", "Centro", 500L), Bairro(OUTRO_BAIRRO, "Outro bairro", 900L))) }.faz("Finalizar", "Entregar").diz("Vila Longe")
        assertEquals("Não achei esse bairro. Se ele não aparece na lista, escolha \"Outro bairro\". Se for alergia, mande *falar com a casa*.", d.avisos)
        assertEquals(OUTRO_BAIRRO, d.diz("outro bairro").p.bairroId)
        assertTrue("só ele sabe o nome: ${d.texto}", "Rua, número, bairro e" in d.texto)
    }

    @Test fun abaixoDoMinimoNaoPerdeOQueOClienteJaDisse() {
        val c = marmitaPronta().casa { it.copy(minimoCents = 3_000) }; c.habitual = ipe
        assertEquals(Tela.CARRINHO, c.faz("Finalizar", "Sim").p.montagem.tela)
        assertEquals("completou: a mesma pergunta volta", Parte.IGUAL, c.faz("Mudar quantidade", "2", "Finalizar").parte)
        val d = noResumo().casa { it.copy(minimoCents = 3_000) }.diz("1"); assertEquals(Tela.CARRINHO, d.p.montagem.tela)
        d.faz("Mudar quantidade", "2", "Finalizar", "Entregar"); assertEquals("não escreve o endereço de novo", Parte.RESUMO, d.parte)
        assertEquals("Rua das Flores, 120, portão azul", d.p.endereco); assertEquals(4_900L, d.faz("Confirmar").fechado.totalCents)
    }

    // ---- Igual à última vez

    @Test fun igualAUltimaVez() {
        val c = marmitaPronta(); c.habitual = ipe
        assertEquals(Parte.IGUAL, c.faz("Finalizar").parte)
        assertEquals("com troco, ainda pergunta o valor", Parte.TROCO, c.faz("Sim").parte)
        val f = c.faz("50", "Confirmar").fechado
        assertEquals(600L, f.taxaCents); assertEquals(5_000L, f.trocoCents); assertEquals("Rua Ipê, 45, casa 2", f.endereco)
    }

    @Test fun trocoSoExisteEmDinheiro() {
        val c = marmitaPronta(); c.habitual = ipe.copy(pagamento = Pagamento.CARTAO)
        val f = c.faz("Finalizar", "Sim", "Confirmar").fechado
        assertEquals(Pagamento.CARTAO, f.pagamento); assertNull(f.trocoCents)
    }

    @Test fun igualMudandoUmaParte() {
        val entrega = marmitaPronta(); entrega.habitual = ipe.copy(pagamento = Pagamento.CARTAO, comTroco = false)
        val f = entrega.faz("Finalizar", "Mudar entrega", "Retirar", "Confirmar").fechado
        assertEquals(Recebimento.RETIRADA, f.recebimento); assertEquals(Pagamento.CARTAO, f.pagamento)
        val pagar = marmitaPronta(); pagar.habitual = ipe
        val g = pagar.faz("Finalizar", "Mudar pagamento", "Pix", "Confirmar").fechado
        assertEquals("Rua Ipê, 45, casa 2", g.endereco); assertEquals(Pagamento.PIX, g.pagamento); assertNull(g.trocoCents)
    }

    @Test fun igualSoSeTudoAindaVale() {
        fun parte(h: Habitual, casa: (LojaNoTurno) -> LojaNoTurno = { it }): Parte { val c = marmitaPronta().casa(casa); c.habitual = h; return c.faz("Finalizar").parte }
        assertEquals(Parte.IGUAL, parte(ipe))
        assertEquals("bairro saiu", Parte.RECEBER, parte(ipe) { l -> l.copy(bairros = l.bairros.filter { it.id != "jardim" }) })
        assertEquals("dinheiro não", Parte.RECEBER, parte(ipe) { it.copy(pagamentos = setOf(Pagamento.PIX)) })
        assertEquals("sem entrega", Parte.PAGAMENTO, parte(ipe) { it.copy(entrega = null) })
        assertEquals("sem endereço", Parte.RECEBER, parte(ipe.copy(endereco = null)))
        assertEquals("quem retirou", Parte.IGUAL, parte(Habitual(Recebimento.RETIRADA, Pagamento.PIX)))
    }

    @Test fun igualDeixaDeValerEntreAPerguntaEAResposta() {
        val c = marmitaPronta(); c.habitual = ipe
        c.faz("Finalizar").casa { l -> l.copy(bairros = l.bairros.filter { it.id != "jardim" }) }.faz("Sim")
        assertEquals(Parte.RECEBER, c.parte); assertTrue(c.falar.refeita)
    }

    // ---- Endereço, troco e observação

    @Test fun endereco() {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro")
        for (ruim in listOf("120", "Rua", "12345", "😀😀😀😀😀", "R".repeat(201))) {
            c.diz(ruim); assertEquals(ruim, Parte.ENDERECO, c.parte); assertFalse(c.falar.entendeu); assertTrue(c.avisos.isNotEmpty())
        }
        c.diz("Rua das Flores,", "120", "portão\nazul")
        assertEquals("Rua das Flores, 120 portão azul", c.p.endereco); assertFalse("Não vi o número" in c.texto)
        c.faz("Corrigir").diz("Rua das Flores, portão azul"); assertTrue(c.texto, "Não vi o número da casa. Mande 2 para corrigir." in c.texto)
        assertEquals("sem número também vale: chácara não tem", Parte.PAGAMENTO, c.faz("Está certo").parte)
    }

    /** Sem o "_" o link abre outro lugar, e o cliente confere um endereço que ele não mandou. */
    @Test fun linkNoEnderecoApareceInteiro() {
        val link = "https://maps.app.goo.gl/aB_cD_9"
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro").diz("*Casa* _azul_ 12, $link"); assertEquals(Parte.CONFERE_ENDERECO, c.parte)
        assertTrue(c.texto, "Casa azul 12, $link" in c.texto); assertEquals("*Casa* _azul_ 12, $link", c.p.endereco)
        c.faz("Está certo", "Pix"); assertEquals(Parte.RESUMO, c.parte); assertTrue(c.texto, "Entrega: Casa azul 12, $link, Centro" in c.texto)
        assertEquals("fora do link nada muda", "Frango com queijo", limpo(" *Frango* _com_ ~queijo~` "))
        assertEquals("Peça em $link hoje", limpo("*Peça* em $link _hoje_"))
    }

    @Test fun zeroNoEnderecoVoltaAoMenuSemPerderNada() {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro").diz("0")
        assertTrue(c.a is Andamento.Menu)
        assertEquals("volta ao carrinho", Tela.CARRINHO, c.comeca().p.montagem.tela)
        assertEquals("e o bairro continua respondido", Parte.ENDERECO, c.faz("Finalizar").parte)
    }

    @Test fun localizacaoPedeSoNumeroEReferencia() {
        val c = marmitaPronta().localiza()
        assertEquals("no meio da montagem, a lista continua", Tela.CARRINHO, c.p.montagem.tela); assertEquals("Recebi sua localização. Ela vai junto com o endereço.", c.avisos)
        c.faz("Finalizar", "Entregar", "Centro")
        assertTrue(c.texto.startsWith("🏠 *Qual é o número e um ponto de referência?*"))
        assertEquals("120", c.diz("120").p.endereco); assertTrue(c.faz("Está certo", "Pix", "Confirmar").fechado.temLocalizacao)
    }

    @Test fun trocarOEnderecoLargaALocalizacaoAntiga() {
        val c = marmitaPronta().localiza(); c.faz("Finalizar", "Entregar", "Centro").diz("120"); c.faz("Está certo", "Pix")
        assertEquals(Parte.RESUMO, c.parte); assertTrue(c.p.temLocalizacao)
        c.faz("Mudar entrega ou pagamento", "Entrega ou retirada", "Entregar", "Centro").diz("Rua Nova, 45")
        val f = c.faz("Está certo", "Confirmar").fechado
        assertEquals("Rua Nova, 45", f.endereco); assertFalse("o pino era do endereço de antes", f.temLocalizacao)
    }

    /** "Voltar" do resumo até os bairros: a pergunta curta deixava o pedido sem rua e com o pino do endereço antigo. */
    @Test fun voltarDoResumoParaOutroEnderecoLargaALocalizacao() {
        fun noResumoComPino() = marmitaPronta().localiza().also { it.faz("Finalizar", "Entregar", "Centro").diz("120"); it.faz("Está certo", "Pix"); assertEquals(Parte.RESUMO, it.parte); assertTrue(it.p.temLocalizacao) }
        val v = noResumoComPino().diz("voltar"); assertEquals(Parte.PAGAMENTO, v.parte); v.diz("voltar"); assertEquals(Parte.CONFERE_ENDERECO, v.parte)
        assertTrue("só conferir não perde o pino", v.p.temLocalizacao)
        v.diz("voltar"); assertEquals(Parte.ENDERECO, v.parte); assertTrue(v.texto, v.texto.startsWith("🏠 *Rua, número"))
        v.diz("voltar"); assertEquals(Parte.BAIRRO, v.parte); v.faz("Centro").diz("Rua Nova, 45")
        assertFalse("o pino era do endereço de antes", v.faz("Está certo", "Pix", "Confirmar").fechado.temLocalizacao)
        for (opcao in listOf("Corrigir", "Mudar o bairro")) assertFalse(opcao, noResumoComPino().diz("voltar").diz("voltar").faz(opcao).p.temLocalizacao)
        // Tocou no bairro errado: sem o pino, "120" sozinho não pode seguir como endereço.
        val bairro = noResumoComPino().diz("voltar").diz("voltar").faz("Mudar o bairro", "Centro")
        assertEquals(Parte.ENDERECO, bairro.parte); assertTrue(bairro.texto, bairro.texto.startsWith("🏠 *Rua, número"))
        val semPino = noResumo().diz("voltar").diz("voltar").faz("Mudar o bairro", "Centro"); assertEquals("quem escreveu a rua não escreve de novo", Parte.CONFERE_ENDERECO, semPino.parte)
        val antes = marmitaPronta().localiza().faz("Finalizar", "Entregar", "Centro").diz("120").faz("Corrigir")
        assertTrue("antes do resumo é só acerto de digitação", antes.p.temLocalizacao)
    }

    private fun comPinoNoResumo() = marmitaPronta().localiza().also { it.faz("Finalizar", "Entregar", "Centro").diz("120"); it.faz("Está certo", "Pix"); assertEquals(Parte.RESUMO, it.parte) }

    /** A casa tirou o bairro (ou a entrega) com o cliente no resumo: "45" ia sem rua para outro bairro, com o pino do antigo. */
    @Test fun bairroQueSaiuLevaALocalizacaoJunto() {
        val c = comPinoNoResumo().casa { l -> l.copy(bairros = l.bairros.filter { it.id != "centro" }) }.faz("Confirmar")
        assertEquals(Parte.BAIRRO, c.parte); assertFalse(c.p.temLocalizacao)
        c.faz("Jardim"); assertTrue(c.texto, c.texto.startsWith("🏠 *Rua, número")); c.diz("45"); assertEquals("45 não diz a rua", Parte.ENDERECO, c.parte)
        c.diz("Rua Nova, 45").faz("Está certo"); assertEquals(Parte.RESUMO, c.parte); assertEquals("a taxa ele leu na lista", "", c.avisos)
        val semEntrega = comPinoNoResumo().casa { it.copy(entrega = null) }.faz("Confirmar"); assertFalse(semEntrega.p.temLocalizacao)
    }

    /** Endereço começado, "0" e "repetir o último": o pino era do pedido que ele largou. Sem endereço escrito, o pino continua. */
    @Test fun repetirLargaALocalizacaoDoPedidoAbandonado() {
        val c = marmitaPronta(); val linhas = c.p.montagem.carrinho; c.localiza().faz("Finalizar", "Entregar", "Centro").diz("120"); c.repete(linhas)
        assertFalse(c.p.temLocalizacao); c.faz("Entregar", "Centro"); assertTrue(c.texto, c.texto.startsWith("🏠 *Rua, número"))
        assertTrue("mandou só a localização", marmitaPronta().localiza().repete(linhas).p.temLocalizacao)
    }

    /** "Rua das Flores, 120" foi escrita para o Centro: em "Outro bairro" ninguém saberia qual é. */
    @Test fun mudarParaOutroBairroPedeONomeDele() {
        val c = marmitaPronta().casa { it.copy(bairros = listOf(Bairro("c", "Centro", 500L), Bairro("j", "Jardim", 600L), Bairro(OUTRO_BAIRRO, "Outro bairro", 900L))) }
        c.faz("Finalizar", "Entregar", "Centro").diz("Rua das Flores, 120"); c.faz("Mudar o bairro", "Jardim"); assertEquals("bairro da lista não pede a rua de novo", Parte.CONFERE_ENDERECO, c.parte)
        c.faz("Mudar o bairro", "Outro bairro"); assertEquals(Parte.ENDERECO, c.parte); assertTrue(c.texto, c.texto.startsWith("🏠 *Rua, número, bairro"))
    }

    /** Voltou do resumo, trocou a rua e mandou a localização nova: corrigir a digitação não pode apagar a nova. */
    @Test fun localizacaoNovaDepoisDeVoltarDoResumoFica() {
        val c = noResumo().diz("voltar").diz("voltar").faz("Corrigir"); assertEquals(Parte.ENDERECO, c.parte)
        c.localiza().diz("120").faz("Corrigir"); assertTrue(c.p.temLocalizacao); c.diz("125"); assertEquals("125", c.p.endereco); assertEquals(Parte.CONFERE_ENDERECO, c.parte)
        val taxa = noResumo().diz("voltar").diz("voltar").faz("Mudar o bairro", "Jardim", "Está certo", "Pix")
        assertEquals(Parte.RESUMO, taxa.parte); assertEquals("foi ele que mudou o bairro, não a casa", "", taxa.avisos)
    }

    /** Do resumo de retirada para entrega: a localização é nova, e a taxa ele leu na lista. */
    @Test fun daRetiradaParaAEntregaALocalizacaoNovaFica() {
        fun trocou() = marmitaPronta().faz("Finalizar", "Retirar", "Pix").diz("voltar").diz("voltar").also { assertEquals(Parte.RECEBER, it.parte) }.faz("Entregar", "Centro")
        assertTrue(trocou().localiza().diz("120").faz("Corrigir").p.temLocalizacao)
        val c = trocou().diz("Rua das Flores, 120").faz("Está certo", "Pix"); assertEquals(Parte.RESUMO, c.parte); assertEquals("", c.avisos)
    }

    /** Aceitou o igual, mandou a localização e ficou abaixo do mínimo: ao completar, a mesma pergunta volta, como prometido. */
    @Test fun igualComLocalizacaoVoltaAPerguntarDepoisDoMinimo() {
        val c = marmitaPronta(); c.habitual = Habitual(Recebimento.ENTREGA, Pagamento.PIX, bairroId = "jardim", endereco = "Rua Ipê, 45")
        c.faz("Finalizar", "Sim").localiza(); assertEquals(Parte.CONFERE_ENDERECO, c.parte)
        c.faz("Está certo"); assertEquals(Parte.RESUMO, c.parte)
        c.casa { it.copy(minimoCents = 3_000) }.faz("Confirmar"); assertEquals(Parte.MONTANDO, c.parte)
        c.casa { it.copy(minimoCents = 0) }.faz("Finalizar"); assertEquals(Parte.IGUAL, c.parte)
    }

    @Test fun localizacaoNaRetiradaNaoGuardaPinoEAvisaNaTelaAtual() {
        val c = marmitaPronta().faz("Finalizar", "Retirar", "Pix").localiza()
        assertEquals(Parte.RESUMO, c.parte)
        assertFalse("retirada não guarda pino", c.p.temLocalizacao)
        assertTrue(c.avisos, TelasDoFechamento.LOCALIZACAO_RETIRADA in c.avisos)
        assertFalse(c.avisos, TelasDoFechamento.LOCALIZACAO in c.avisos)
        // Contraexemplo: se depois trocar para entrega e mandar a localização, aí sim guarda.
        c.faz("Mudar entrega ou pagamento", "Entrega ou retirada", "Entregar", "Centro").localiza().diz("120")
        assertTrue(c.p.temLocalizacao)
    }

    /** Pino em pagamento, troco ou resumo de entrega volta a conferir o endereço sem perder pagamento nem troco. */
    @Test fun localizacaoDepoisDeConferirEnderecoVoltaAConferirSemPerderPagamentoNemTroco() {
        fun noPagamento() = marmitaPronta().faz("Finalizar", "Entregar", "Centro").diz("Rua das Flores, 120").faz("Está certo")

        val pag = noPagamento().also { assertEquals(Parte.PAGAMENTO, it.parte) }.localiza()
        assertEquals(Parte.CONFERE_ENDERECO, pag.parte)
        assertTrue(pag.p.temLocalizacao)
        assertTrue(pag.avisos, TelasDoFechamento.LOCALIZACAO in pag.avisos)
        assertTrue("tela nova precisa ser lida antes de aceitar 1", pag.falar.refeita)
        assertFalse("resposta velha 1 nunca confirma o endereço", entende(pag.p, "1", pag.loja))
        assertEquals(Parte.PAGAMENTO, pag.faz("Está certo").parte)

        val troco = noPagamento().faz("Dinheiro, com troco").also { assertEquals(Parte.TROCO, it.parte) }.localiza()
        assertEquals(Parte.CONFERE_ENDERECO, troco.parte)
        assertTrue(troco.p.temLocalizacao)
        assertEquals(Parte.TROCO, troco.faz("Está certo").parte)
        assertEquals(Pagamento.DINHEIRO, troco.p.pagamento)
        assertTrue(troco.p.comTroco)

        val resumo = noPagamento().faz("Dinheiro, com troco").diz("100").also { assertEquals(Parte.RESUMO, it.parte) }.localiza()
        assertEquals(Parte.CONFERE_ENDERECO, resumo.parte)
        assertTrue(resumo.p.temLocalizacao)
        assertTrue(resumo.falar.refeita)
        resumo.faz("Está certo")
        assertEquals(Parte.RESUMO, resumo.parte)
        assertEquals(Pagamento.DINHEIRO, resumo.p.pagamento)
        assertEquals(10_000L, resumo.p.trocoCents)
        assertTrue(resumo.p.temLocalizacao)

        // Trocar o endereço depois do pino no resumo mantém o pino recém-enviado.
        val corrige = noPagamento().faz("Pix").localiza().faz("Corrigir")
        assertEquals(Parte.ENDERECO, corrige.parte)
        assertTrue(corrige.p.temLocalizacao)

        // Contraexemplo: antes de conferir o endereço (ex.: em ENDERECO), segue na mesma tela com o pino guardado.
        val noEnd = marmitaPronta().faz("Finalizar", "Entregar", "Centro").localiza()
        assertEquals(Parte.ENDERECO, noEnd.parte)
        assertTrue(noEnd.p.temLocalizacao)
        assertTrue(noEnd.avisos, TelasDoFechamento.LOCALIZACAO in noEnd.avisos)
    }

    @Test fun naoQueroMaisNaObservacaoENoTrocoSoDesisteDaquilo() {
        val obs = noResumo().faz("Escrever").diz("não quero mais")
        assertEquals(Parte.RESUMO, obs.parte); assertEquals("", obs.p.observacao); assertEquals(1, obs.p.montagem.carrinho.size)
        val troco = marmitaPronta().faz("Finalizar", "Retirar", "Dinheiro, com troco"); assertEquals(Parte.TROCO, troco.parte)
        troco.diz("não quero mais"); assertEquals(Parte.RESUMO, troco.parte); assertFalse(troco.p.comTroco)
    }

    @Test fun voltarNoEnderecoNaoViraNomeDeRua() {
        fun noEndereco() = marmitaPronta().faz("Finalizar", "Entregar", "Centro").also { assertEquals(Parte.ENDERECO, it.parte) }
        assertEquals(Parte.BAIRRO, noEndereco().diz("voltar").parte)
        val busca = noEndereco().diz("vou buscar"); assertEquals(Recebimento.RETIRADA, busca.p.recebimento); assertEquals(Parte.PAGAMENTO, busca.parte)
        val um = marmitaPronta().casa { it.copy(bairros = it.bairros.take(1)) }.faz("Finalizar", "Entregar", "Centro").diz("voltar"); assertEquals(Parte.RECEBER, um.parte)
        assertEquals("rua de verdade continua valendo", "Rua Volta Redonda, 12", noEndereco().diz("Rua Volta Redonda, 12").p.endereco)
    }

    @Test fun semRetiradaVouBuscarNaoViraBairroNemRua() {
        val c = marmitaPronta().casa { it.copy(retirada = null) }.faz("Finalizar"); assertEquals(Parte.BAIRRO, c.parte)
        assertTrue("em rajada também é lido", entende(c.p, "vou buscar", c.loja))
        c.diz("vou buscar"); assertEquals(Parte.BAIRRO, c.parte); assertFalse(c.falar.entendeu); assertEquals(TextosDaCasa.SEM_RETIRADA, c.avisos)
        c.faz("Centro").diz("vou buscar ai"); assertEquals(Parte.ENDERECO, c.parte); assertNull(c.p.endereco); assertFalse(c.falar.entendeu)
        assertEquals(TextosDaCasa.SEM_RETIRADA, c.avisos); assertTrue(ordemNoEndereco("vou buscar", c.loja))
        // "Retiro" sozinho é bairro onde não se retira, e jeito de receber onde se retira.
        assertFalse(ordemNoEndereco("Retiro", c.loja)); assertTrue(ordemNoEndereco("retiro", marmitaPronta().loja))
        // Sem entrega nem retirada, nada muda.
        assertFalse(ordemNoEndereco("vou buscar", c.loja.copy(entrega = null)))
    }

    /** Retirada desligada com o resumo na tela: a falta do mínimo aparece junto do motivo, sem o pedido seguir como retirada. */
    @Test fun retiradaDesligadaAbaixoDoMinimoDizOsDois() {
        val c = marmitaPronta().faz("Finalizar", "Retirar", "Pix"); assertEquals(Parte.RESUMO, c.parte)
        c.casa { it.copy(retirada = null, minimoCents = 3_000) }.diz("1")
        assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertNull(c.p.recebimento)
        assertEquals("A casa não está com retirada agora. Faltam R$ 8,00 para o pedido mínimo de R$ 30,00.", c.avisos)
    }

    @Test fun correcaoPeloNomeContaComoResposta() {
        val bairro = marmitaPronta().faz("Finalizar", "Entregar"); assertEquals(Parte.BAIRRO, bairro.parte)
        for (d in listOf("Centro", "vou buscar", "no jardim américa")) assertTrue(d, entende(bairro.p, d, bairro.loja))
        for (d in listOf("Centroo", "pic")) assertFalse(d, entende(bairro.p, d, bairro.loja))
        val pagar = marmitaPronta().faz("Finalizar", "Retirar"); assertTrue(entende(pagar.p, "pix", pagar.loja)); assertFalse(entende(pagar.p, "pic", pagar.loja))
        val mistura = Fechando(marmita()).comeca().faz("Marmita", "M,"); assertTrue(entende(mistura.p, "frango grelhado", mistura.loja))
        assertFalse("o resumo só vale depois de lido", noResumo().let { entende(it.p, "sim", it.loja) })
    }

    /** Escrito no carrinho, vai para a entrega; no resumo, a mesma palavra não confirma. */
    @Test fun fecharEscritoLevaAEntregaENuncaConfirma() {
        for (f in listOf("fechar", "Fechar pedido", "finalizar", "Finalizar pedido", "✅ Finalizar pedido", "concluir", "só isso", "só isso mesmo", "pode fechar", "quero finalizar a compra", "mais nada", "ok, só isso"))
            assertEquals(f, Parte.RECEBER, marmitaPronta().diz(f).parte)
        for (f in listOf("fechar?", "só isso sem cebola", "não quero fechar", "~fechar~", "que horas fecha")) assertEquals(f, Parte.MONTANDO, marmitaPronta().diz(f).parte)
        for (f in listOf("fechar", "fechar pedido", "finalizar", "concluir", "só isso")) assertFalse(f, noResumo().diz(f).a is Andamento.Confirmado)
    }

    @Test fun quemEscreveONomeDaOpcaoEscolhe() {
        val c = marmitaPronta().diz("fechar pedido"); assertEquals(Parte.RECEBER, c.parte)
        assertEquals(Parte.BAIRRO, c.diz("Entregar").parte)
        c.diz("Vila Longe"); assertEquals(Parte.BAIRRO, c.parte); assertFalse(c.falar.entendeu)
        assertEquals("Não achei esse bairro na lista. Se o seu não aparece, mande 0 e depois 4 para falar com a casa. Se for alergia, mande *falar com a casa*.", c.avisos)
        assertEquals(Parte.ENDERECO, c.diz("centro!").parte)
        c.diz("Rua das Flores, 120").diz("sim"); assertEquals(Parte.PAGAMENTO, c.parte)
        c.diz("dinheiro"); assertEquals("com ou sem troco: na dúvida, pergunta", Parte.PAGAMENTO, c.parte); assertFalse(c.falar.entendeu)
        assertEquals(Pagamento.CARTAO, c.diz("cartao").p.pagamento)
    }

    @Test fun nomeDaOpcaoNaMontagem() {
        val c = marmitaPronta().diz("pedir mais").diz("marmita").diz("m").diz("frango")
        assertTrue(c.texto, c.texto.startsWith("🍱 *Montando: Marmita M*\n✓ Frango grelhado"))
        c.diz("feijao"); assertTrue(c.texto, "✓ Feijão" in c.texto)
        c.diz("arroz e mandioca"); assertFalse("nome fora da lista não se adivinha", c.falar.entendeu)
        assertEquals(2, c.diz("arroz e salada").p.montagem.carrinho.size)
    }

    @Test fun simConfirmaOResumo() {
        fun noResumo() = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Pix")
        for (fala in listOf("sim", "Confirmo", "confirmar", "ok", "pode seguir", "confima", "👍🏽", "sim, pode confirmar")) assertTrue(fala, noResumo().diz(fala).a is Andamento.Confirmado)
        for (fala in listOf("não", "sim, mas sem cebola", "certo?", "sim?", "pode ser", "acho que sim", "ok, mas troca a coca", "não confirma", "sin", "👎")) { val c = noResumo().diz(fala); assertEquals(fala, Parte.RESUMO, c.parte); assertFalse(fala, c.falar.entendeu) }
    }

    @Test fun troco() {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com")
        assertEquals("O total é R$ 27,00, e R$ 20,00 não cobre.", c.diz("20").avisos); assertEquals(Parte.TROCO, c.parte)
        assertEquals("Não entendi o valor. Mande só o número. Exemplo: 100", c.diz("uma nota grande").avisos)
        assertEquals("exato vira sem troco", "💵 Dinheiro, sem troco", c.diz("27").texto.lines()[6]); assertNull(c.p.trocoCents)
        assertEquals(10_000L, c.faz("Mudar entrega ou", "Pagamento", "Dinheiro, com", "R$ 100,00").p.trocoCents)
        for (fala in listOf("não precisa", "Não", "sem troco")) assertEquals(fala, Parte.RESUMO, c.faz("Mudar entrega ou", "Pagamento", "Dinheiro, com", fala).parte)
        assertNull(c.p.trocoCents)
    }

    @Test fun lerValores() {
        val certos = mapOf("100" to 10_000L, "100,00" to 10_000L, "R$ 100" to 10_000L, "r$100" to 10_000L, "1.200" to 120_000L, "50.50" to 5_050L, "nota de 50" to 5_000L, "troco para 100 reais" to 10_000L, "100." to 10_000L)
        for ((escrito, valor) in certos) assertEquals(escrito, valor, lerDinheiro(escrito))
        for (ruim in listOf("", "0", "cem", "100 200", "-50", "50,5", "1.20.0", "100,000", "99999999", "50 e pouco", "2x50")) assertNull(ruim, lerDinheiro(ruim))
    }

    @Test fun observacao() {
        val c = noResumo().faz("Escrever"); assertEquals(Parte.OBSERVACAO, c.parte)
        assertEquals("um número solto não é observação", Parte.OBSERVACAO, c.diz("1").parte); assertFalse(c.falar.entendeu)
        assertEquals(Parte.OBSERVACAO, c.diz("a".repeat(MAX_RECADO + 1)).parte)
        assertEquals("cortar em 12 pedaços", c.diz("cortar em 12 pedaços").p.observacao); assertEquals(Parte.RESUMO, c.parte)
        assertEquals("mandar 1 tira", "", c.faz("Escrever").diz("1").p.observacao); assertEquals(Parte.RESUMO, c.parte)
        for (desistiu in listOf("não", "Voltar", "nenhuma")) { val v = noResumo().faz("Escrever").diz(desistiu); assertEquals(desistiu, Parte.RESUMO to "", v.parte to v.p.observacao) }
        assertEquals("a que já estava fica", "sem talher", noResumo().faz("Escrever").diz("sem talher").faz("Escrever").diz("voltar").p.observacao)
        assertEquals("sem talher", c.faz("Escrever").diz("sem talher").diz("1").fechado.observacao)
    }

    // ---- Mudar no resumo

    @Test fun mudarSoOPagamentoGuardaAEntrega() {
        val c = noResumo().faz("Mudar entrega ou", "Pagamento", "Cartão")
        assertEquals(Parte.RESUMO, c.parte); assertEquals("Rua das Flores, 120, portão azul", c.p.endereco); assertEquals(Pagamento.CARTAO, c.p.pagamento)
    }

    @Test fun mudarSoAEntregaGuardaOPagamento() {
        val c = noResumo().faz("Mudar entrega ou", "Entrega", "Entregar", "Jardim", "Rua Ipê, 45", "Está certo")
        assertEquals(Parte.RESUMO, c.parte); assertEquals("quem escolheu já viu a taxa", "", c.avisos); assertEquals(2_800L, c.faz("Confirmar").fechado.totalCents)
    }

    @Test fun mudarOPedidoVoltaAoCarrinhoEDepoisAoResumo() {
        val c = noResumo().faz("Mudar o pedido"); assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertTrue(c.falar.refeita)
        assertEquals("sem perguntar entrega nem pagamento", Parte.RESUMO, c.faz("Mudar quantidade", "2", "Finalizar").parte)
        assertEquals(4_900L, c.faz("Confirmar").fechado.totalCents)
    }

    // ---- A conferência do "1"

    @Test fun misturaAcabouEntreOResumoEOUm() {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com", "50").muda { it.acabou("frango") }.diz("1")
        assertEquals(Tela.ETAPA, c.p.montagem.tela); assertTrue("precisa ser lida", c.falar.refeita)
        c.faz("Bife"); assertEquals(Parte.RESUMO, c.parte); assertEquals(5_000L, c.p.trocoCents); assertEquals("Rua das Flores, 120", c.p.endereco)
        assertTrue(c.falar.refeita); assertEquals(2_700L, c.diz("1").fechado.totalCents)
    }

    @Test fun precoSubiuMostraResumoNovo() {
        val c = noResumo().muda { it.opcao("tam.m") { o -> o.copy(precoCents = 2_500) } }.diz("1")
        assertEquals(Parte.RESUMO, c.parte); assertEquals("Marmita M mudou de R$ 22,00 para R$ 25,00.", c.avisos); assertEquals(3_000L, c.diz("1").fechado.totalCents)
    }

    @Test fun trocoQueNaoCobreMaisSoEleEPerguntado() {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com", "30").muda { it.opcao("tam.m") { o -> o.copy(precoCents = 2_600) } }.diz("1")
        assertEquals(Parte.TROCO, c.parte); assertEquals("Marmita M mudou de R$ 22,00 para R$ 26,00. O total é R$ 31,00, e R$ 30,00 não cobre.", c.avisos)
        val f = c.diz("50").diz("1").fechado; assertEquals(3_100L, f.totalCents); assertEquals(5_000L, f.trocoCents)
    }

    @Test fun trocoQueFicouExatoViraSemTroco() {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com", "30").muda { it.opcao("tam.m") { o -> o.copy(precoCents = 2_500) } }.diz("1")
        assertEquals(Parte.RESUMO, c.parte); assertNull(c.diz("1").fechado.trocoCents)
    }

    /** A casa mexeu no cardápio enquanto ele montava: o mínimo se mede com o preço de agora, e o que acabou se diz antes do endereço. */
    @Test fun fecharConfereOCarrinhoAntesDePerguntarOResto() {
        val subiu = marmitaPronta().casa { it.copy(minimoCents = 2_500, retirada = null) }.muda { it.opcao("tam.m") { o -> o.copy(precoCents = 2_500) } }.faz("Finalizar")
        assertEquals(subiu.texto, Parte.BAIRRO, subiu.parte); assertEquals("Marmita M mudou de R$ 22,00 para R$ 25,00.", subiu.avisos)
        val desceu = marmitaPronta().casa { it.copy(minimoCents = 2_200, retirada = null) }.muda { it.opcao("tam.m") { o -> o.copy(precoCents = 2_000) } }.faz("Finalizar")
        assertEquals(desceu.texto, Parte.MONTANDO, desceu.parte); assertTrue(desceu.avisos, "Faltam R$ 2,00" in desceu.avisos)
        val acabou = marmitaPronta().muda { it.acabou("frango") }.faz("Finalizar")
        assertEquals(acabou.texto, Parte.MONTANDO, acabou.parte); assertTrue(acabou.avisos, "acabou Frango grelhado" in acabou.avisos)
        val igual = marmitaPronta().faz("Finalizar"); assertEquals("", igual.avisos); assertFalse(igual.falar.refeita)
    }

    /** O bairro foi lido a R$ 5,00 e a casa subiu a taxa antes do resumo: o valor da entrega aparece no total. */
    @Test fun resumoDizQuantoEAEntrega() {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo").casa { it.copy(bairros = it.bairros.map { b -> b.copy(taxaCents = 1_000) }) }.faz("Pix")
        assertTrue(c.texto, "*Total: R$ 32,00*\n_com a entrega de R$ 10,00_" in c.texto)
    }

    @Test fun taxaMudou() {
        val c = noResumo().casa { l -> l.copy(bairros = l.bairros.map { if (it.id == "centro") it.copy(taxaCents = 800) else it }) }.diz("1")
        assertEquals(Parte.RESUMO, c.parte); assertEquals("Entrega para Centro: R$ 8,00.", c.avisos); assertEquals(3_000L, c.diz("1").fechado.totalCents)
    }

    @Test fun bairroSaiuPedeBairroEEnderecoDeNovo() {
        val c = noResumo().casa { l -> l.copy(bairros = l.bairros.drop(1)) }.diz("1")
        assertEquals(Parte.BAIRRO, c.parte); assertEquals("A casa não está mais entregando nesse bairro.", c.avisos); assertTrue(c.falar.refeita)
        assertEquals("endereço do outro bairro não serve", Parte.ENDERECO, c.faz("Jardim").parte)
    }

    @Test fun pagamentoEJeitoQueACasaDesligou() {
        val pix = noResumo().casa { it.copy(pagamentos = setOf(Pagamento.CARTAO, Pagamento.DINHEIRO)) }.diz("1")
        assertEquals(Parte.PAGAMENTO, pix.parte); assertEquals("A casa não está aceitando Pix agora.", pix.avisos)
        val soRetira = noResumo().casa { it.copy(entrega = null) }.diz("1")
        assertEquals(Parte.RESUMO, soRetira.parte); assertTrue(soRetira.avisos.contains("A casa não está entregando agora.")); assertEquals(2_200L, soRetira.diz("1").fechado.totalCents)
    }

    /** "Mudar entrega" numa casa que só tem retirada devolvia a mesma tela. */
    @Test fun casaSoComRetiradaNaoOfereceMudarEntrega() {
        val c = Fechando(marmita()).casa { it.copy(entrega = null) }.comeca(); c.habitual = Habitual(Recebimento.RETIRADA, Pagamento.PIX)
        c.faz("Marmita", "M", "Frango", "Arroz", "Finalizar")
        assertEquals(Parte.IGUAL, c.parte); assertEquals(listOf("Sim", "Mudar pagamento", "Voltar"), c.opcoes)
        c.faz("Sim"); assertEquals(Parte.RESUMO, c.parte); assertEquals("Mudar pagamento", c.opcoes.last())
        assertEquals(Parte.PAGAMENTO, c.faz("Mudar pagamento").parte); assertEquals(Pagamento.CARTAO, c.faz("Cartão").p.pagamento)
    }

    @Test fun casaComUmPagamentoSoNaoOfereceMudarPagamento() {
        fun fim(f: (LojaNoTurno) -> LojaNoTurno) = noResumo().casa { f(it).copy(pagamentos = setOf(Pagamento.PIX)) }.deNovo()
        val entrega = fim { it }; assertEquals("Mudar entrega", entrega.opcoes.last())
        val nova = entrega.faz("Mudar entrega"); assertEquals(Parte.RECEBER, nova.parte); assertTrue("número mandado sem ler não escolhe", nova.falar.refeita)
        assertEquals("Mudar o pedido", fim { it.copy(entrega = null) }.opcoes.last())
    }

    @Test fun minimoSubiuVoltaAoCarrinho() {
        val c = noResumo().casa { it.copy(minimoCents = 5_000) }.diz("1")
        assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertTrue(c.falar.refeita); assertEquals("Rua das Flores, 120, portão azul", c.p.endereco)
    }

    @Test fun pausaNoResumoGuardaTudo() {
        val c = noResumo(); c.casaAgora = CasaAgora(pausa = Pausa.AteEuVoltar)
        assertTrue(c.diz("1").a is Andamento.Parada); assertEquals(1, c.p.montagem.carrinho.size); assertEquals(Pagamento.PIX, c.p.pagamento)
        c.casaAgora = CasaAgora()
        assertEquals(2_700L, c.comeca().faz("Finalizar", "Confirmar").fechado.totalCents)
    }

    @Test fun turnoAcabouHaDezMinutosAindaEntra() {
        val turnos = listOf(Turno("t", "marmitas", 5, 600, 660, 720))
        fun ate(quando: String): Fechando {
            val c = Fechando(marmita(), "2026-12-25T11:50:00", turnos.map { it.copy(cardapioId = marmita().cardapios.single().id) })
            c.comeca().faz("Marmita", "M,", "Frango", "1 2 4", "Finalizar", "Retirar", "Pix"); c.quando = quando; return c.diz("1")
        }
        assertEquals(2_200L, ate("2026-12-25T12:10:00").fechado.totalCents)
        assertTrue("depois da tolerância, não", ate("2026-12-25T12:16:00").a is Andamento.NadaAVenda)
    }

    @Test fun gravarConfereMaisUmaVez() {
        val c = noResumo().diz("1")
        assertEquals(c.fechado.copy(), conferirParaGravar(c.p, c.loja))
        c.muda { it.acabou("frango") }; assertNull(conferirParaGravar(c.p, c.loja))
        val d = noResumo().diz("1"); d.casaAgora = CasaAgora(pausa = Pausa.AteEuVoltar); assertNull(conferirParaGravar(d.p, d.loja))
        val e = noResumo().diz("1").casa { l -> l.copy(bairros = l.bairros.map { it.copy(taxaCents = 1) }) }; assertNull(conferirParaGravar(e.p, e.loja))
    }

    // ---- Idade

    @Test fun cervejaLevaAMarcaDoDocumento() {
        val c = marmitaPronta(marmita().comBebidas()).faz("Pedir mais", "Bebidas", "Cerveja")
        assertEquals(Tela.IDADE, c.p.montagem.tela); assertFalse("nada mandado antes confirma a idade", entende(c.p, "1"))
        c.faz("Tenho 18", "1", "Finalizar", "Retirar", "Pix")
        assertTrue(c.diz("1").fechado.conferirIdade)
        val sem = noResumo(marmita().comBebidas()).diz("1").fechado; assertFalse(sem.conferirIdade)
    }

    // ---- Repetir

    @Test fun repetirSemMudancaVaiDiretoParaIgual() {
        val linhas = marmitaPronta().p.montagem.carrinho
        val c = Fechando(marmita()); c.habitual = ipe.copy(comTroco = false)
        assertEquals(Parte.IGUAL, c.repete(linhas).parte); assertEquals(2_800L, c.faz("Sim", "Confirmar").fechado.totalCents)
    }

    @Test fun repetirComMudancaMostraOCarrinhoAntes() {
        val linhas = marmitaPronta().p.montagem.carrinho
        val caro = Fechando(marmita().opcao("tam.m") { it.copy(precoCents = 2_500) }).repete(linhas)
        assertEquals(Tela.CARRINHO, caro.p.montagem.tela); assertEquals("Marmita M mudou de R$ 22,00 para R$ 25,00.", caro.avisos)
        assertEquals("Pastel saiu do pedido: não está mais à venda agora.", Fechando(marmita()).repete(linhas, listOf("Pastel")).avisos)
    }

    // ---- Rajada

    @Test fun entendeSoOQueRespondeATela() {
        val c = marmitaPronta().faz("Finalizar")
        assertTrue(entende(c.p, "2")); assertTrue(entende(c.p, "3")); assertFalse(entende(c.p, "4")); assertFalse(entende(c.p, "Rua das Flores"))
        c.faz("Entregar", "Centro"); assertTrue(entende(c.p, "Rua das Flores")); assertFalse(entende(c.p, "?"))
        assertFalse("o resumo precisa ser lido", entende(noResumo().p, "1"))
    }

    @Test fun reexibirNaoMudaNada() {
        for (passos in 0..5) {
            val c = marmitaPronta(); listOf("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Pix").take(passos).forEach { c.faz(it) }
            val antes = c.p; val fala = c.texto
            c.deNovo(); assertEquals(antes, c.p); assertEquals(fala, c.texto); assertFalse(c.falar.refeita)
        }
        assertNotNull(noResumo().faz("Mudar entrega ou").deNovo().falar)
    }

    @Test fun telaNovaVindaDoResumoSoValeDepoisDeLida() {
        for (opcao in listOf("Escrever", "Mudar")) { val c = noResumo().faz(opcao); assertTrue("$opcao, ${c.parte}", c.falar.refeita) }
    }

    @Test fun listaQueMudouDeNumeroSoValeDepoisDeLida() {
        val semPix: (LojaNoTurno) -> LojaNoTurno = { it.copy(pagamentos = setOf(Pagamento.CARTAO, Pagamento.DINHEIRO)) }
        val c = marmitaPronta().faz("Finalizar", "Retirar"); assertFalse("andar normal não segura", c.falar.refeita)
        c.casa(semPix).diz("1"); assertEquals(Parte.PAGAMENTO, c.parte); assertTrue(c.falar.refeita); assertTrue(c.avisos.isNotEmpty())
        val d = marmitaPronta().faz("Finalizar", "Entregar").casa { l -> l.copy(bairros = l.bairros.filter { it.id != "centro" }) }.diz("1")
        assertEquals(Parte.BAIRRO, d.parte); assertTrue(d.falar.refeita)
    }

    @Test fun desistirDeRepetirNaoPerdeNada() {
        val chope = marmitaPronta(marmita().comBebidas()).faz("Pedir mais", "Bebidas", "Cerveja", "Tenho 18", "1").p.montagem.carrinho
        val c = noResumo(marmita().comBebidas()).diz("0"); val antes = c.p
        c.repete(chope); assertEquals("pergunta a idade", Tela.IDADE, c.p.montagem.tela)
        c.diz("0"); assertEquals(antes.montagem.carrinho, c.p.montagem.carrinho); assertEquals(antes.endereco, c.p.endereco); assertEquals(antes.pagamento, c.p.pagamento)
        c.repete(chope).diz("1"); assertEquals("repetido vale por inteiro", 2, c.p.montagem.carrinho.size); assertEquals(null, c.p.endereco); assertEquals(null, c.p.pagamento)
    }

    @Test fun dinheiroGrandeDemaisNaoViraOutroValor() {
        assertEquals(null, lerDinheiro("184.467.440.737.095.567")); assertEquals(100_000_000L, lerDinheiro("1.000.000")); assertEquals(null, lerDinheiro("1.000.001"))
    }

    @Test fun pausaQuePassaDoTurnoDizODia() {
        val c = marmitaPronta(); val amanha = c.loja.agora.plusSeconds(23 * 3_600)
        fun aviso(volta: java.time.Instant) = c.loja.let { l -> TextosDaCasa.fechada(l.copy(casa = l.casa.copy(parada = true), voltaAs = volta), guardado = false) }
        assertEquals("🕐 Demos uma pausa nos pedidos. Voltamos amanhã às 11h.", aviso(amanha)); assertEquals("🕐 Demos uma pausa nos pedidos. Voltamos às 13h.", aviso(c.loja.agora.plusSeconds(3_600)))
    }

    /** Pausa fora do turno nunca promete a abertura normal; sem volta cala a hora, com volta promete a mais tarde. */
    @Test fun pausaForaDoTurnoNaoPrometeProximoTurno() {
        val cardapio = CardapioDaCasa(
            cardapios = listOf(Cardapio("alm", "Almoço", ordem = 0), Cardapio("caf", "Café", ordem = 1), Cardapio("jan", "Jantar", ordem = 2)),
            categorias = listOf(Categoria("c-alm", "alm", "Almoço"), Categoria("c-caf", "caf", "Café"), Categoria("c-jan", "jan", "Jantar")),
            itens = listOf(
                Item("i-alm", "c-alm", "Prato feito", precoCents = 2_200),
                Item("i-caf", "c-caf", "Salgado", precoCents = 800),
                Item("i-jan", "c-jan", "Lanche da noite", precoCents = 2_500),
            ),
        )
        fun lojaEm(quando: String, turnos: List<Turno>, casa: CasaAgora): LojaNoTurno {
            val agora = hora(quando)
            return LojaNoTurno(
                casa = casaNoTurno(cardapio, turnos, casa, agora, SP),
                agora = agora,
                voltaAs = momento(cardapio.cardapios, turnos, casa, agora, SP).voltaAs,
            )
        }
        val vespera14h05 = "2026-12-24T14:05:00"
        val almocoEJantar = listOf(Turno("t-a", "alm", 4, 600, 660, 840), Turno("t-j", "jan", 4, 1_080, 1_110, 1_320))
        // Pausa sem volta após o almoço (14h05) com jantar às 18h: não promete horário nenhum.
        assertEquals(
            "🕐 Estamos fechados agora. Quando abrirmos, é só mandar uma mensagem.",
            TextosDaCasa.fechada(lojaEm(vespera14h05, almocoEJantar, CasaAgora(pausa = Pausa.AteEuVoltar)), guardado = false),
        )
        // Pausa até 14h50 com turno abrindo às 14h30: volta cai dentro do turno, então promete 14h50 (não 14h30).
        val abreAs14h30 = listOf(Turno("t-a", "alm", 4, 600, 660, 840), Turno("t-j", "jan", 4, 870, 870, 1_320))
        assertEquals(
            "🕐 Estamos fechados agora.\nJantar: hoje a partir das 14h50",
            TextosDaCasa.fechada(lojaEm(vespera14h05, abreAs14h30, CasaAgora(pausa = Pausa.Ate(hora("2026-12-24T14:50:00")))), guardado = false),
        )
        // Pausa até 14h50 passando de um turno curto (14h30..14h40): volta cai fora de qualquer turno e promete a abertura seguinte (18h).
        val cafeCurtoEJantar = listOf(Turno("t-c", "caf", 4, 870, 870, 880), Turno("t-j", "jan", 4, 1_080, 1_110, 1_320))
        assertEquals(
            "🕐 Estamos fechados agora.\nJantar: hoje a partir das 18h",
            TextosDaCasa.fechada(lojaEm(vespera14h05, cafeCurtoEJantar, CasaAgora(pausa = Pausa.Ate(hora("2026-12-24T14:50:00")))), guardado = false),
        )
        // Contraexemplos: pausa durante o turno aberto continua igual, e fora do horário sem pausa promete 18h.
        assertEquals(
            "🕐 Demos uma pausa nos pedidos. Voltamos em breve.",
            TextosDaCasa.fechada(lojaEm("2026-12-24T12:00:00", almocoEJantar, CasaAgora(pausa = Pausa.AteEuVoltar)), guardado = false),
        )
        assertEquals(
            "🕐 Estamos fechados agora.\nJantar: hoje a partir das 18h",
            TextosDaCasa.fechada(lojaEm(vespera14h05, almocoEJantar, CasaAgora()), guardado = false),
        )
        // Com pedido na casa, o aviso diz que ele continua e ainda conta quando ela volta.
        val continua = "Seu pedido continua valendo. Só não estamos recebendo pedido novo agora."
        val meioDia = "2026-12-24T12:00:00"
        fun comPedido(loja: LojaNoTurno, guardado: Boolean = false) = TextosDaCasa.fechada(loja, guardado = guardado, pedidoNaCasa = true)
        assertEquals("🕐 $continua Voltamos em breve.", comPedido(lojaEm(meioDia, almocoEJantar, CasaAgora(pausa = Pausa.AteEuVoltar))))
        assertEquals("🕐 $continua Quando abrirmos, é só mandar uma mensagem.", comPedido(lojaEm(vespera14h05, almocoEJantar, CasaAgora(pausa = Pausa.AteEuVoltar))))
        assertEquals(
            "🕐 $continua\nJantar: hoje a partir das 18h\nO pedido que você estava montando está guardado por 2 horas.",
            comPedido(lojaEm(vespera14h05, almocoEJantar, CasaAgora()), guardado = true),
        )
        // Pronto para retirar: na pausa há gente na casa; fechada, o robô não sabe.
        val buscar = "$continua\nPara saber até que horas dá para buscar, mande *falar com a casa*."
        assertEquals(continua, TextosDaCasa.pedidoContinua(lojaEm(meioDia, almocoEJantar, CasaAgora(pausa = Pausa.AteEuVoltar)), paraRetirar = true))
        assertEquals(buscar, TextosDaCasa.pedidoContinua(lojaEm(vespera14h05, almocoEJantar, CasaAgora()), paraRetirar = true))
        assertEquals(buscar, TextosDaCasa.pedidoContinua(lojaEm(meioDia, almocoEJantar, CasaAgora(fechada = Acabou(null))), paraRetirar = true))
        assertEquals(continua, TextosDaCasa.pedidoContinua(lojaEm(vespera14h05, almocoEJantar, CasaAgora()), paraRetirar = false))
    }

    /** Abertura a 7 dias ou mais ganha a data ("quinta-feira, 31/12"); até 6 dias fica só o dia da semana. */
    @Test fun proximaAberturaDaquiAUmaSemanaGanhaData() {
        val c = marmita()
        val id = c.cardapios.single().id
        fun textoEm(turnos: List<Turno>): String {
            val agora = hora("2026-12-24T15:00:00")
            val loja = LojaNoTurno(casa = casaNoTurno(c, turnos, CasaAgora(), agora, SP), agora = agora)
            return TextosDaCasa.fechada(loja, guardado = false)
        }
        // Quinta 24/12 olhando quinta 31/12 (7 dias): inclui a data.
        assertEquals(
            "🕐 Estamos fechados agora.\nMarmitas: quinta-feira, 31/12 a partir das 10h",
            textoEm(listOf(Turno("q4", id, 4, 600, 660, 840))),
        )
        // Contraexemplo: quinta 24/12 olhando quarta 30/12 (6 dias): sem data.
        assertEquals(
            "🕐 Estamos fechados agora.\nMarmitas: quarta-feira a partir das 10h",
            textoEm(listOf(Turno("q3", id, 3, 600, 660, 840))),
        )
    }

    /** Fechada com dia da volta marcado: diz a data ao cliente a partir de 2 dias, inclusive na virada do ano. */
    @Test fun fechadaComDiaDaVoltaDizADataCertaAoCliente() {
        val pizzaria = CardapioDaCasa(cardapios = listOf(Cardapio("piz", "Pizzas", ordem = 0)))
        val turnos = (1..7).map { Turno("p$it", "piz", it, 1_080, 1_110, 1_470) }
        fun textoEm(quando: String, casa: CasaAgora): String {
            val agora = hora(quando)
            val loja = LojaNoTurno(
                casa = casaNoTurno(pizzaria, turnos, casa, agora, SP),
                agora = agora,
                voltaAs = momento(pizzaria.cardapios, turnos, casa, agora, SP).voltaAs,
            )
            return TextosDaCasa.fechada(loja, guardado = false)
        }
        val volta26 = CasaAgora(fechada = Acabou(SEXTA))
        assertEquals(
            "🕐 Estamos fechados agora.\nPizzas: sábado, 26/12, a partir das 18h",
            textoEm("2026-12-24T22:00:00", volta26),
        )
        // Na véspera da volta (1 dia) e na madrugada de 26/12 às 2h (hoje), segue como hoje sem repetir a data.
        assertEquals(
            "🕐 Estamos fechados agora.\nPizzas: amanhã a partir das 18h",
            textoEm("2026-12-25T12:00:00", volta26),
        )
        assertEquals(
            "🕐 Estamos fechados agora.\nPizzas: hoje a partir das 18h",
            textoEm("2026-12-26T02:00:00", volta26),
        )
        // 10 dias na virada do ano (volta em 02/01): encontra a data certa além dos 8 dias.
        val voltaAnoNovo = CasaAgora(fechada = Acabou(SEXTA.plusDays(7)))
        assertEquals(
            "🕐 Estamos fechados agora.\nPizzas: sábado, 02/01, a partir das 18h",
            textoEm("2026-12-24T22:00:00", voltaAnoNovo),
        )
    }

    /** A casa mexeu no bife enquanto ele escrevia "frango": o nome vale na primeira vez, igual ao número. Se mexeu no frango, ele vê antes. */
    @Test fun mudarOutroItemNaoAtrapalhaQuemEscreveONome() {
        fun naMistura() = Fechando(marmita()).comeca().faz("Marmita", "M,")
        val outro = naMistura().muda { it.daCasa("bife") { o -> o.copy(nome = "Bife a cavalo") } }.diz("frango")
        assertTrue(outro.falar.entendeu); assertTrue("mis.frango" in outro.p.montagem.rascunho!!.escolhas.porEtapa.values.flatten() + outro.p.montagem.marcados)
        val mesmo = naMistura().muda { it.daCasa("frango") { o -> o.copy(nome = "Frango assado") } }.diz("frango")
        assertTrue(mesmo.avisos, "Frango assado" in mesmo.avisos)
    }

    /** Mesmo id e mesmo preço, outro nome: a casa trocou a comida, e o cliente precisa ver antes de confirmar. */
    @Test fun oQueTrocouDeNomePedeResumoNovo() {
        val mistura = noResumo().muda { it.daCasa("frango") { o -> o.copy(nome = "Carne de porco") } }.diz("1")
        assertTrue(mistura.texto, mistura.texto.contains("carne de porco", ignoreCase = true)); assertEquals(Parte.RESUMO, mistura.parte); assertTrue(mistura.avisos.isNotEmpty())
        assertEquals(2_700, mistura.diz("1").fechado.totalCents)
        val item = noResumo().muda { c -> c.item(c.itens.first { it.nome == "Marmita" }.id) { it.copy(nome = "Prato feito") } }.diz("1")
        assertTrue(item.texto, item.texto.contains("Prato feito")); assertEquals(Parte.RESUMO, item.parte)
        // Trocar o nome do que ele não escolheu não incomoda ninguém.
        assertEquals(2_700, noResumo().muda { it.daCasa("bife") { o -> o.copy(nome = "Bife a cavalo") } }.diz("1").fechado.totalCents)
    }

    @Test fun abertasEFechadasEscolhemACategoria() {
        var n = 0
        val casa = montar(setOf("esfirra")) { "id${n++}" }.comTodosOsPrecos()
        for ((dito, categoria) in listOf("abertas" to "Esfirras abertas", "Aberta" to "Esfirras abertas", "fechadas" to "Esfirras fechadas")) {
            val c = Fechando(casa).comeca()
            c.diz(dito)
            assertEquals(dito, categoria, c.cardapio.categorias.first { it.id == c.p.montagem.categoriaId }.nome)
        }
        // Com "?", é pergunta de horário: a tela não anda.
        val c = Fechando(casa).comeca(); val tela = c.p.montagem.tela
        c.diz("abertas?"); assertEquals(tela, c.p.montagem.tela); assertNull(c.p.montagem.categoriaId)
    }

    private fun avisoDoNumero(c: Fechando, nome: String) = "$nome é o número ${c.opcoes.indexOfFirst { it.startsWith(nome) } + 1}. Para escolher, mande o número."

    @Test fun nomeComInterrogacaoNaoMarcaNemSoma() {
        for (dito in listOf("frango grelhado?", "tem frango grelhado?", "tem mistura de frango grelhado?", "Frango grelhado?!", "frango grelhado? \uD83D\uDE4F", "frango grelhado?.", "frango grelhado? ")) {
            val c = Fechando(marmita()).comeca().faz("Marmita", "M,")
            val antes = c.p.montagem
            val esperado = avisoDoNumero(c, "Frango grelhado")
            c.diz(dito)
            assertEquals(dito, esperado, c.avisos); assertEquals(dito, antes.rascunho, c.p.montagem.rascunho); assertEquals(dito, antes.tela, c.p.montagem.tela)
            assertTrue(dito, c.falar.entendeu); assertTrue(dito, c.falar.duvida)
        }
        // Sem "?" escolhe; número com "?" fica como antes.
        val c = Fechando(marmita()).comeca().faz("Marmita", "M,")
        c.diz("1?"); assertEquals("Não entendi. Responda só com o número.", c.avisos); assertFalse(c.falar.duvida)
        c.diz("frango grelhado"); assertEquals("aco", c.p.montagem.etapaId)
        // Item com perguntas continua abrindo a tela dele.
        val item = Fechando(marmita()).comeca(); val tela = item.p.montagem.tela
        item.diz("marmita?"); assertNotNull(item.p.montagem.rascunho); assertFalse(item.p.montagem.tela == tela)
        // Item que iria direto ao carrinho só é apontado.
        val direto = Fechando(esfirras()).comeca(); direto.diz("carne?")
        assertEquals(avisoDoNumero(direto, "Carne"), direto.avisos); assertTrue(direto.p.montagem.carrinho.isEmpty()); assertTrue(direto.p.montagem.escolhidos.isEmpty())
        // Borda, que soma preço.
        val borda = Fechando(pizza()).comeca().faz("Pizza", "Grande", "Calabresa")
        for (dito in listOf("cheddar?", "tem borda de cheddar?", "cheddar?!")) {
            val antes = borda.p.montagem.rascunho; borda.diz(dito)
            assertEquals(dito, avisoDoNumero(borda, "Cheddar"), borda.avisos); assertEquals(dito, antes, borda.p.montagem.rascunho)
        }
    }

    @Test fun perguntaQueORoboNaoSabeEnsinaAChamarACasa() {
        val sabe = "Essa eu não sei responder. Para perguntar à casa, mande *falar com a casa*. Para seguir, mande o número."
        for (dito in listOf("serve quantas pessoas", "vem com talher?", "qual e o tamanho", "quantos pedacos", "o que vem", "e apimentado?", "e apimentado?!")) {
            val c = Fechando(marmita()).comeca().faz("Marmita")
            c.diz(dito); assertEquals(dito, sabe, c.avisos); assertFalse(dito, c.falar.entendeu)
        }
        for (dito in listOf("2?", "abacaxi")) {
            val c = Fechando(marmita()).comeca().faz("Marmita")
            c.diz(dito); assertEquals(dito, "Não entendi. Responda só com o número.", c.avisos)
        }
        // Nas escolhas do fechamento também.
        val c = marmitaPronta().faz("Finalizar"); c.diz("serve quantas pessoas?"); assertEquals(sabe, c.avisos); assertFalse(c.falar.entendeu)
    }

    @Test fun perguntaNoEnderecoNaoViraARua() {
        val aviso = "Essa eu não sei responder. Para perguntar à casa, mande *falar com a casa*. Para seguir, mande o endereço."
        for (dito in listOf("serve quantas pessoas?", "vem com talher", "quantos pedacos", "qual e o tamanho", "o que vem", "vem talher?", "vem talher?!", "vem talher? \uD83D\uDE4F")) {
            val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro"); c.diz(dito)
            assertEquals(dito, aviso, c.avisos); assertEquals(dito, Parte.ENDERECO, c.parte); assertEquals(dito, "", c.p.endereco.orEmpty()); assertFalse(dito, c.falar.entendeu)
        }
        for (dito in listOf("Rua das Flores, sem número, ok?", "Vem Viver, bloco B", "Leva e Traz, casa amarela", "Qualidade de Vida, casa azul", "Serve quantas, 10")) {
            val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro"); c.diz(dito)
            assertEquals(dito, dito, c.p.endereco)
        }
    }

    @Test fun bairroQueSumiuNaoDerrubaQuandoAEntregaViraOUnicoJeito() {
        val aviso = "A casa não está mais entregando nesse bairro."
        // O mínimo subiu na hora de confirmar: volta ao carrinho sem o "entregar", guardando o bairro e a rua.
        val c = noResumo().casa { it.copy(minimoCents = 3_000) }.diz("1")
        assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertNull(c.p.recebimento); assertEquals("centro", c.p.bairroId)
        c.casa { l -> l.copy(minimoCents = 0, retirada = null, bairros = l.bairros.filter { it.id != "centro" }) }.faz("Finalizar")
        assertEquals(Parte.BAIRRO, c.parte); assertTrue(c.avisos, aviso in c.avisos); assertNull(c.p.bairroId); assertNull(c.p.endereco)
        assertEquals(Parte.RESUMO, c.faz("Jardim América", "Rua das Acácias, 10", "Está certo").parte)
        // Com retirada ainda de pé, a pergunta de como receber continua como antes.
        val outro = noResumo().casa { it.copy(minimoCents = 3_000) }.diz("1")
        outro.casa { l -> l.copy(minimoCents = 0, bairros = l.bairros.filter { it.id != "centro" }) }.faz("Finalizar")
        assertEquals(Parte.RECEBER, outro.parte); assertFalse(outro.avisos, aviso in outro.avisos)
        outro.faz("Entregar"); assertEquals(Parte.BAIRRO, outro.parte); assertTrue(outro.avisos, aviso in outro.avisos)
    }

    @Test fun opcaoChamadaSemGlutenSozinhaEscolhe() {
        val casa = marmita().let { c -> c.copy(lista = c.lista + OpcaoDaCasa("sg", "Sem glúten"), opcoes = c.opcoes + OpcaoDaEtapa("mis.sg", "mis", "sg", 0, ordem = 9)) }
        val c = Fechando(casa).comeca().faz("Marmita", "M,"); c.diz("sem glúten")
        assertEquals("aco", c.p.montagem.etapaId)
    }

    @Test fun nomeDaLinhaComInterrogacaoNaoTiraOItem() {
        val c = marmitaPronta(marmita().comBebidas()).faz("Pedir mais", "Bebidas", "Água", "1", "Tirar um item")
        assertEquals(Tela.QUAL_LINHA, c.p.montagem.tela)
        val nome = c.opcoes.first().substringBefore(", R$")
        for (dito in listOf("$nome?", "$nome?!", "tem $nome?")) {
            c.diz(dito); assertEquals(dito, "$nome é o número 1. Para escolher, mande o número.", c.avisos); assertEquals(dito, 2, c.p.montagem.carrinho.size)
        }
        c.diz(nome); assertEquals(1, c.p.montagem.carrinho.size)
    }

    @Test fun perguntaDeDescontoNoEnderecoNaoViraARua() {
        val aviso = "Essa eu não sei responder. Para perguntar à casa, mande *falar com a casa*. Para seguir, mande o endereço."
        for (dito in listOf(
            "tem promoção?", "faz desconto?", "tem desconto?", "a partir de quanto a entrega é grátis", "tem como fazer mais barato", "fazem combo?!", "tem cupom",
        )) {
            val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro"); c.diz(dito)
            assertEquals(dito, aviso, c.avisos); assertEquals(dito, "", c.p.endereco.orEmpty()); assertFalse(dito, c.falar.entendeu)
        }
        for (dito in listOf("Rua das Flores, sem número, ok?", "Fazenda Boa Vista, casa azul", "Tem Tem, rua da feira", "Travessa Desconto, casa verde")) {
            val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro"); c.diz(dito)
            assertEquals(dito, dito, c.p.endereco)
        }
    }

    @Test fun perguntaNaListaDeBairrosNaoViraBairroNaoEncontrado() {
        val aviso = "Essa eu não sei responder. Para perguntar à casa, mande *falar com a casa*. Para seguir, mande o número."
        fun naLista() = marmitaPronta().faz("Finalizar", "Entregar").also { assertEquals(Parte.BAIRRO, it.parte) }
        for (dito in listOf("tem promoção?", "faz desconto?", "tem promoção", "qual o desconto", "o que vem?", "tem entrega aí?")) {
            val c = naLista(); c.diz(dito); assertEquals(dito, aviso, c.avisos); assertEquals(dito, Parte.BAIRRO, c.parte); assertFalse(dito, c.falar.entendeu)
        }
        for (dito in listOf("Centro?", "jardim américa?")) { val c = naLista(); c.diz(dito); assertEquals(dito, Parte.ENDERECO, c.parte) }
        for (dito in listOf("Vila Nova?", "Temperança", "Tem Tem")) { val c = naLista(); c.diz(dito); assertTrue(dito, c.avisos.startsWith(TelasDoFechamento.BAIRRO_FORA)) }
    }

    /** Quem contou uma alergia que o robô não reconheceu precisa saber como falar dela, em qualquer pergunta. A frase continua contando como não entendida. */
    @Test fun fraseQueORoboNaoLeEnsinaAFalarComACasa() {
        val linha = "Não entendi. Se é um recado ou alergia, mande *falar com a casa*."; val seFor = "Se for alergia, mande *falar com a casa*."
        val ateOPagamento = arrayOf("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo")
        for (fala in listOf("tenho crohn, nada de verdura crua", "quero aquele")) {
            for ((onde, c) in listOf(
                "lista" to Fechando(marmita()).comeca().faz("Marmita"), "carrinho" to marmitaPronta(), "receber" to marmitaPronta().faz("Finalizar"),
                "pagamento" to marmitaPronta().faz(*ateOPagamento),
            )) { val parte = c.parte; c.diz(fala); assertEquals("$onde $fala", linha, c.avisos); assertFalse("$onde $fala", c.falar.entendeu); assertEquals(parte, c.parte); assertFalse(c.texto, "Responda só com o número" in c.texto) }
            val bairro = marmitaPronta().faz("Finalizar", "Entregar").diz(fala); assertEquals("${TelasDoFechamento.BAIRRO_FORA} $seFor", bairro.avisos); assertFalse(bairro.falar.entendeu)
            val troco = marmitaPronta().faz(*ateOPagamento, "Dinheiro, com").diz(fala); assertEquals("${TelasDoFechamento.TROCO_RUIM} $seFor", troco.avisos); assertFalse(troco.falar.entendeu)
            val resumo = noResumo().diz(fala); assertEquals("Para mandar um recado para a casa, mande 2 e escreva. $seFor", resumo.avisos); assertFalse(resumo.falar.entendeu)
        }
        // Uma palavra só é escolha mal digitada, e quem fala da nota quer o exemplo do número.
        assertEquals("Não entendi. Responda só com o número.", marmitaPronta().diz("abacaxi").avisos); assertEquals(TelasDoFechamento.BAIRRO_FORA, marmitaPronta().faz("Finalizar", "Entregar").diz("Temperança").avisos)
        assertEquals("Para mandar um recado para a casa, mande 2 e escreva.", noResumo().diz("talher").avisos)
        for (fala in listOf("uma nota grande", "cem reais", "abacaxi")) assertEquals(fala, TelasDoFechamento.TROCO_RUIM, marmitaPronta().faz(*ateOPagamento, "Dinheiro, com").diz(fala).avisos)
    }

    /** O endereço nunca é recusado. O que não parece endereço ganha uma linha na conferência. */
    @Test fun oQueNaoPareceEnderecoGanhaALinhaNaConferencia() {
        val linha = "Se isto é um recado ou alergia, mande *falar com a casa*."
        fun confere(dito: String) = marmitaPronta().faz("Finalizar", "Entregar", "Centro").diz(dito).also { assertEquals(dito, Parte.CONFERE_ENDERECO, it.parte); assertEquals(dito, it.p.endereco) }
        assertEquals(
            "🏠 *Confira o endereço. Está certo?*\n\ntenho crohn, nada de verdura crua\nCentro · R$ 5,00\nNão vi o número da casa. Mande 2 para corrigir.\n$linha\n\n*1*  Está certo\n*2*  Corrigir o endereço\n*3*  Mudar o bairro\n\n*0*  Menu principal",
            confere("tenho crohn, nada de verdura crua").texto,
        )
        for (dito in listOf("cebola me ataca a enxaqueca forte, tira de tudo", "dona Rita do bar")) assertTrue(dito, linha in confere(dito).texto)
        for (dito in listOf(
            "jardim das acácias, porta verde", "Rua das Flores, 120", "Av. Brasil, 45", "Travessa do Ipê sem número", "subindo a ladeira, muro branco", "condomínio Boa Vista", "Sítio Boa Esperança", "perto da padaria", "centro", "Centro!",
            "João Pinheiro, 120", "Getúlio Vargas 45", "Alameda das Rosas", "beco do João", "edifício Aurora", "Fazenda Boa Vista", "conjunto Primavera", "hospital municipal", "escola Dom Bosco", "salão da Rita",
        )) assertFalse(dito, linha in confere(dito).texto)
        // Está certo é está certo: a linha não prende ninguém.
        assertEquals(Parte.PAGAMENTO, confere("dona Rita do bar").diz("1").parte)
    }

    /** Alergia com número, "hospital" ou "escola" não passa por endereço em silêncio: vai à casa ou ganha a linha. Endereço de verdade fica limpo. */
    @Test fun alergiaComNumeroOuLugarGanhaALinhaEEnderecoNao() {
        val erradas = ALERGIAS_COM_LUGAR.filter { TelasDoFechamento.pareceEndereco(it) && !falaDeRestricao(it) }.map { "sem a linha | $it" } + ENDERECOS_DE_VERDADE.filterNot { TelasDoFechamento.pareceEndereco(it) }.map { "linha à toa | $it" }
        assertEquals("", erradas.joinToString("\n"))
        assertTrue(falaDeRestricao("minha glote fecha, rua X 120"))
        for (dito in listOf("o hospital me proibiu de comer camarão", "tenho crohn, já parei 2 vezes no hospital")) {
            val p = marmitaPronta().faz("Finalizar", "Entregar", "Centro").diz(dito); assertEquals(dito, Parte.CONFERE_ENDERECO, p.parte); assertEquals(dito, p.p.endereco)
            assertTrue(p.texto, "Se isto é um recado ou alergia, mande *falar com a casa*." in p.texto); assertEquals(dito, Parte.PAGAMENTO, p.diz("1").parte)
        }
    }

    private val ALERGIAS_COM_LUGAR = listOf(
        "ovo dá choque nele, já foi 3 vezes pro hospital", "o hospital me proibiu de comer camarão", "não pode vir com amendoim de jeito nenhum, 1 grama mata",
        "meu filho de 5 anos não se dá com ovo", "tenho crohn, já parei 2 vezes no hospital", "minha glote fecha, rua X 120",
        "meu sobrinho parou na emergência 2 vezes por causa de amendoim", "abacaxi queima minha boca toda, já precisei de injeção 1 vez",
        "o hospital deu uma lista: leite e ovo proibidos", "a professora da escola disse que ele fica roxo com kiwi",
        "tenho 58 anos e triglicérides altíssimo, sem fritura", "meu marido infartou faz 20 dias, comida sem sal",
        "ela tem síndrome do intestino irritável, cebola não, já sofreu 1 mês", "camarão pra mim é veneno, 1 só já basta",
        "glúten 0 por favor, é doença mesmo", "tomo varfarina, 5 mg, couve não posso", "minha neta de 6 anos sufoca com castanha",
        "saí da cirurgia ontem, dieta pastosa por 7 dias", "da última vez o mel fechou minha garganta, fui pro hospital",
        "tenho enxaqueca forte com queijo, fico 2 dias de cama", "a clínica de alergia mandou evitar trigo",
        "qualquer pedacinho de peixe e eu desmaio, 3 vezes já", "sou renal, faço hemodiálise 3x por semana, sem potássio",
        "a criança tem 11 meses, sem mel por causa do botulismo", "lúpus, 15 anos já, alho me ataca",
        "não coloca gergelim, da outra vez levei 2 injeções", "meu amigo aqui da frente não come porco, passa muito mal",
        "intoxiquei com maionese, 3 dias de soro, não manda", "leite de vaca me dá falta de ar, uso bombinha desde os 9",
        "meu filho é autista e engasga com pedaço grande, 7 anos", "tenho 1 epipen aqui mas não quero usar, nada de nozes",
    )
    private val ENDERECOS_DE_VERDADE = listOf(
        "Rua do Peixe, 40", "Rua Camarão, 12", "Rua Pimenta Bueno, 250, apto 3", "casa da minha filha", "São Benedito, rua 8, quadra 3", "Quinze de Novembro, 340",
        "fui eu que pedi ontem, mesmo endereço, casa 4", "fui eu que pedi semana passada, Rua Acre 12", "clínica médica Vida, Rua Sergipe 55", "farmácia Bom Remédio, Av Central 70",
        "Rua Mandioca Brava, 21", "Rua do Arroz, 300, casa B", "Travessa Limoeiro, 8", "Rua Manoel Carneiro, 412",
        "Rua Figueira, 17, portão de ferro", "Praça da Uva, 3, sobrado", "Rua Nossa Senhora das Dores, 90", "bairro Santa Luzia, rua 14, casa 2",
        "Rua Sexta-feira Santa, 5", "Avenida Primeiro de Janeiro, 1800", "Rua Treze de Maio, 77, sobreloja",
        "casa da minha avó, a azul da esquina", "casa do meu filho, Rua Tocantins 44", "é na casa da minha filha hoje, Rua Amapá 6",
        "minha esposa recebe, Rua Roraima, 53", "a rua não tem placa, casa 10, muro branco", "sem complemento, Rua Belém 88",
        "número 45 sem portão, perto do campo", "fui eu que pedi agora há pouco, é casa 7", "foi o mesmo da semana passada, Rua Alagoas 19",
        "mesmo lugar de ontem, sala 4", "eu fico na recepção do hospital Santa Clara", "escola técnica, bloco D, falar com o Rui",
        "creche Pequeno Príncipe, Rua Rondônia 2", "em frente à clínica veterinária, 210", "do lado da farmácia Santana, casa 5",
        "em cima do restaurante Sabor, apto 1", "padaria Pão Quente, Rua Ipê 10", "açougue Boi Gordo, Av Norte 71",
        "estou no ponto de ônibus da rua 9", "sou eu de novo, Rua Amazonas 14", "tenho cachorro bravo, casa 52, não entra",
        "não pode parar na frente, estaciona na rua 6", "apto 804, torre Sul, Condomínio das Mangueiras", "loja 12 do shopping, segundo piso",
        "chácara Recanto, 2 km depois do trevo", "Rua Engenheiro Farias, 640, ap 31, interfone 31",
    )

    @Test fun avisoRepetidoDePrecoVemUmaVez() {
        fun tres() = marmitaPronta().faz("Pedir mais", "Marmita", "M,", "Bife", "1", "Pedir mais", "Marmita", "M,", "Frango", "2").also { assertEquals(3, it.p.montagem.carrinho.size) }
        fun CardapioDaCasa.maisCara(vararg tamanhos: String) = tamanhos.fold(this) { c, t -> c.opcao(t) { it.copy(precoCents = it.precoCents!! + 200) } }
        fun vezes(c: Fechando) = c.avisos.split("mudou de").size - 1
        val aoFechar = tres().muda { it.maisCara("tam.m") }.faz("Finalizar")
        assertEquals(aoFechar.avisos, 1, vezes(aoFechar))
        val aoConfirmar = tres().faz("Finalizar", "Retirar", "Pix").muda { it.maisCara("tam.m") }.diz("1")
        assertEquals(aoConfirmar.avisos, 1, vezes(aoConfirmar))
        // Tamanhos diferentes continuam com um aviso cada.
        val dois = tres().faz("Pedir mais", "Marmita", "G,", "Frango", "1").muda { it.maisCara("tam.m", "tam.g") }.faz("Finalizar")
        assertEquals(dois.avisos, 2, vezes(dois))
    }

    /** Um cardápio de itens sem pergunta, com os nomes como a dona escreveu. */
    private fun lanches(vararg nomes: String, varios: Boolean = false) = CardapioDaCasa(
        listOf(Cardapio("c", "Lanches")), listOf(Categoria("cat", "c", "Lanches", variosDeUmaVez = varios)),
        nomes.mapIndexed { i, n -> Item("i$i", "cat", n, precoCents = 1_000L + i * 100, ordem = i) },
    )

    /** O que [dito] escolhe na primeira lista: o nome do item, ou `null` se o robô não escolheu nada. */
    private fun escolhido(c: CardapioDaCasa, dito: String): String? {
        val f = Fechando(c).comeca(); f.diz(dito)
        val m = f.p.montagem
        return (m.carrinho.map { it.itemId } + m.escolhidos).singleOrNull()?.let { id -> c.itens.first { it.id == id }.nome }
    }

    // Item 2
    @Test fun nomeComVirgulaValeInteiro() {
        for (varios in listOf(false, true)) {
            val duas = lanches("Calabresa com catupiry", "Calabresa, cebola e azeitona", varios = varios)
            for (dito in listOf("calabresa", "quero calabresa")) assertNull(dito, escolhido(duas, dito))
            for (dito in listOf("calabresa cebola e azeitona", "Calabresa, cebola e azeitona")) assertEquals(dito, "Calabresa, cebola e azeitona", escolhido(duas, dito))
            assertEquals("Calabresa com catupiry", escolhido(duas, "calabresa com catupiry"))
            assertEquals("Frango, catupiry e milho", escolhido(lanches("Frango, catupiry e milho", "Portuguesa", varios = varios), "frango"))
            assertNull(escolhido(lanches("Oi, frango!", "Portuguesa", varios = varios), "oi"))
            assertNull(escolhido(lanches("Carne, queijo e ovo", "Carne com cheddar", "Queijo", varios = varios), "carne"))
        }
        // Sabor e adicional de pizza.
        val pizza = pizza().let { c ->
            c.copy(lista = c.lista.map { o -> when (o.id) { "calabresa" -> o.copy(nome = "Calabresa com catupiry"); "portuguesa" -> o.copy(nome = "Calabresa, cebola e azeitona"); "cheddar" -> o.copy(nome = "Cheddar, o cremoso"); else -> o } })
        }
        val c = Fechando(pizza).comeca().faz("Pizza", "Broto"); val antes = c.p.montagem.rascunho
        c.diz("calabresa"); assertEquals(antes, c.p.montagem.rascunho)
        c.diz("calabresa cebola e azeitona"); assertEquals(listOf("sab.portuguesa"), c.p.montagem.rascunho!!.escolhas.porEtapa["sab"])
        c.diz("cheddar"); assertEquals(listOf("bor.cheddar"), c.p.montagem.carrinho.single().escolhas.porEtapa["bor"])
        // Na lista do que tirar, dois que começam igual pedem o número.
        val molhos = lanches("Lanche", "Suco").let { it.copy(itens = it.itens.map { i -> if (i.id == "i0") i.copy(retiraveis = listOf(Ingrediente("a", "Molho, da casa"), Ingrediente("b", "Molho verde"))) else i }) }
        val t = Fechando(molhos).comeca().faz("Lanche", "Tirar ingrediente"); assertEquals(Tela.INGREDIENTES, t.p.montagem.tela)
        t.diz("molho"); assertEquals(emptyList<String>(), t.p.montagem.marcados)
        t.diz("molho da casa"); assertEquals(listOf("item/a"), t.p.montagem.marcados.ifEmpty { t.p.montagem.rascunho?.escolhas?.semIngredientes?.toList().orEmpty() })
        // Na lista de linhas do carrinho também: "calabresa" não tira a errada.
        val linhas = Fechando(lanches("Calabresa com catupiry", "Calabresa, cebola e azeitona", varios = true)).comeca().faz("1 2", "1 1", "Tirar um item")
        assertEquals(Tela.QUAL_LINHA, linhas.p.montagem.tela)
        linhas.diz("calabresa"); assertEquals(2, linhas.p.montagem.carrinho.size)
        linhas.diz("calabresa cebola e azeitona"); assertEquals(listOf("i0"), linhas.p.montagem.carrinho.map { it.itemId })
    }


    // Item 3
    @Test fun hifenNaoAtrapalhaQuemEscreveSeparadoOuJunto() {
        for (varios in listOf(false, true)) {
            val c = lanches("X-Tudo", "X-Salada", "Cachorro-quente", "Coca-Cola", varios = varios)
            for ((dito, nome) in listOf(
                "x tudo" to "X-Tudo", "xtudo" to "X-Tudo", "X-tudo" to "X-Tudo", "quero x tudo" to "X-Tudo", "x salada" to "X-Salada", "xsalada" to "X-Salada",
                "cachorro quente" to "Cachorro-quente", "cachorroquente" to "Cachorro-quente", "coca" to "Coca-Cola", "cocacola" to "Coca-Cola",
            )) assertEquals(dito, nome, escolhido(c, dito))
            assertNull("duas combinam", escolhido(lanches("X-Tudo", "Xtu Do", varios = varios), "xtudo"))
            assertNull("curto demais para juntar", escolhido(lanches("X-is", "Suco", varios = varios), "xis"))
            assertNull(escolhido(c, "x"))
        }
        val loja = Fechando(lanches("X-Tudo", "Cachorro-quente")).loja
        for (dito in listOf("quero um x tudo", "quero um xtudo", "me ve 2 cachorro quente", "quero cachorroquente", "quero um x-tudo")) assertTrue(dito, pedidoEmFrase(dito, loja))
        assertFalse(pedidoEmFrase("quero um xis", loja))
    }

    // Item 4
    @Test fun oDoisEOMesmoQueDois() {
        fun um(t: String) = lerEscolhas(listOf(t), 3, Limite(1, 1))
        for (t in listOf("o número 2", "o numero 2", "o 2", "a 2", "n 2", "a opção 2", "quero o 2", "quero a opção 2", "eu quero o número 2", "O 2.", "opção 2", "2")) {
            assertEquals(t, Resposta.Numeros(listOf(2)), um(t)); assertEquals(t, 2, numeroSozinho(t))
        }
        for (t in listOf("quero 2", "2 marmitas", "o 2 e o 3", "o 2 marmitas", "quero o 2 e o 3", "e 2 sim")) assertTrue(t, um(t) is Resposta.Ruim)
        assertEquals(Resposta.Menu, um("o 0"))
        // No resumo o 1 é "Confirmar": escrito assim também fecha o pedido; "quero 1" continua sem fechar.
        for (t in listOf("o 1", "quero o 1", "a opção 1")) assertTrue(t, confirmaOResumo(t))
        assertFalse(confirmaOResumo("quero 1"))
        // No "quantas unidades?" nada mudou.
        for (t in listOf("o 2", "a 2", "quero o 2", "quero 2")) assertTrue(t, lerQuantidades(listOf(t), 1) is Resposta.Ruim)
        assertEquals(Resposta.Numeros(listOf(2)), lerQuantidades(listOf("opção 2"), 1))
    }

    // Item 5
    @Test fun espacoEspecialELetraInvisivelNaoEscondemONome() {
        assertEquals("coca cola", nomeSimples("Coca\u00A0Cola")); assertEquals("coca cola", nomeSimples("Coca\u202FCola"))
        assertEquals("guarana antarctica", nomeSimples("Guaraná\u200B Antarctica")); assertEquals("x-tudo", nomeSimples("\uFEFFX\u2060-Tu\u200Ddo"))
        val c = lanches("Coca\u00A0Cola", "Guaraná\u200B Antarctica", "Su\u2060co")
        assertEquals("Coca\u00A0Cola", escolhido(c, "coca cola")); assertEquals("Guaraná\u200B Antarctica", escolhido(c, "guarana antarctica")); assertEquals("Su\u2060co", escolhido(c, "suco"))
    }
}

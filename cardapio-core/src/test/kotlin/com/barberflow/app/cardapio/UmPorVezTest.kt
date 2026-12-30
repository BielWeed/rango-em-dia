package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Um número por vez, o produto que já vem pronto e o endereço conferido: pedidos do dono depois de testar, em 22/12/2026. */
class UmPorVezTest {
    private fun naG() = Conversa(marmita()).comeca().escolhe("Marmita").diz("3")
    private fun acompanhamentos() = Conversa(marmita()).comeca().escolhe("Marmita").diz("2").diz("2")
    private fun xis(c: CardapioDaCasa = hamburguer()) = Conversa(c).comeca().escolhe("X-salada")

    // ---- Um por vez

    /** O caso que ele viu: a marmita G leva duas misturas, e quem manda um número só não pode perder a segunda. */
    @Test fun aPrimeiraMisturaNaoFechaAPergunta() {
        val c = naG().diz("1")
        assertEquals("mis", c.m.etapaId); assertTrue(c.carrinho.isEmpty())
        assertEquals(
            "🍱 *Montando: Marmita G*\n✓ Bife acebolado\n\n*Pode escolher mais 1 mistura*\n\n*1*  Bife acebolado ✓\n*2*  Frango grelhado\n*3*  Pronto, pode seguir\n*4*  Escolher de novo\n\nMande um número por vez.\n\n*5*  Voltar\n*0*  Menu principal",
            c.texto,
        )
        c.diz("2"); assertEquals("encheu: segue sozinho", "aco", c.m.etapaId); assertEquals(listOf("mis.bife", "mis.frango"), c.m.rascunho!!.escolhas.porEtapa["mis"])
        assertTrue("o número que já vinha a caminho não responde à pergunta nova", c.refeita)
        assertTrue(c.texto, c.texto.startsWith("🍱 *Montando: Marmita G*\n✓ Bife acebolado\n✓ Frango grelhado\n\n*Escolha até 3 acompanhamentos*\n"))
    }

    // ---- Mudar o que já estava escolhido (caça dos pedidos difíceis, 23/12)

    @Test fun voltarAosAdicionaisComTudoMarcadoNaoApagaNada() {
        val c = xis(); c.diz(c.numero("Colocar"))
        val quantos = c.m.limite.max; assertTrue("precisa caber mais de um", quantos > 1)
        (1..quantos).forEach { c.diz("$it") }; assertEquals(Tela.COMO_QUER, c.m.tela)
        val antes = c.m.rascunho!!.escolhas.porEtapa.values.flatten(); assertEquals(quantos, antes.size)
        c.diz(c.numero("Mudar"))
        assertEquals(antes, c.m.marcados); assertTrue(c.texto, "*Está certo assim?*" in c.texto); for (l in c.texto.lines()) Regex("^\\*(\\d+)\\*  ").find(l)?.let { assertEquals("copiou \"$l\"", it.groupValues[1].toInt(), copiaDaTela(Pedido(montagem = c.m), l, null, Fechando(hamburguer()).loja)) }; assertEquals(quantos, c.opcoes.count { it.endsWith(" ✓") })
        c.pronto(); assertEquals(antes, c.m.rascunho!!.escolhas.porEtapa.values.flatten())
    }

    @Test fun repetirUmJaMarcadoComTudoCheioNaoFechaCalado() {
        val c = xis(); c.diz(c.numero("Colocar")); val quantos = c.m.limite.max
        (1..quantos).forEach { c.diz("$it") }; c.diz(c.numero("Mudar")); val antes = c.m.marcados
        c.diz("1")
        assertEquals(Tela.ETAPA, c.m.tela); assertEquals(antes, c.m.marcados); assertTrue(c.avisos, c.avisos.startsWith("Já está na lista")); assertTrue(c.opcoes.any { "Escolher de novo" in it })
        c.diz(c.numero("Escolher de novo")).diz("1"); assertEquals("recomeça e fica só com o que ele quer", listOf(antes.first()), c.m.marcados)
    }

    @Test fun tudoJuntoRepetirUmJaMarcadoTambemPergunta() {
        val c = juntos(hamburguer()).escolhe("X-salada"); c.diz(c.numero("Colocar")).diz("1"); assertEquals(Tela.COMO_QUER, c.m.tela)
        c.diz(c.numero("Mudar")).diz("1")
        assertEquals(Tela.ETAPA, c.m.tela); assertTrue(c.avisos, c.avisos.startsWith("Já está na lista"))
        c.pronto(); assertEquals(Tela.COMO_QUER, c.m.tela); assertEquals(listOf("adi.bacon"), c.m.rascunho!!.escolhas.porEtapa["adi"])
    }

    /** Trocar o tamanho não é trocar o pedido: a mesma calabresa, na broto, continua sem cebola. */
    @Test fun trocarOTamanhoGuardaOSemCebola() {
        val c = duasMetades().escolhe("Tirar ingrediente"); c.diz(c.numero("Cebola, na calabresa")); c.pronto()
        c.escolhe("Repetir com mudança").escolhe("Tamanho").escolhe("Broto").escolhe("Calabresa")
        while (c.m.tela == Tela.ETAPA) c.escolhe("Sem borda")
        assertEquals(1, c.carrinho[1].escolhas.semIngredientes.size)
    }

    private fun duasMetades() = Conversa(pizza()).comeca().escolhe("Pizza").escolhe("Grande").escolhe("Calabresa", "Portuguesa").escolhe("Sem borda")

    @Test fun comCebolaNasDuasMetadesDizDeQualSaiu() {
        val c = duasMetades().escolhe("Tirar ingrediente"); c.diz(c.numero("Cebola, na calabresa"))
        assertTrue(c.texto, "SEM cebola, na calabresa" in c.texto)
    }

    @Test fun oSemCebolaDaPrimeiraPizzaNaoPassaParaASegunda() {
        val c = duasMetades().escolhe("Tirar ingrediente"); c.diz(c.numero("Cebola, na calabresa")); c.pronto()
        assertEquals(1, c.carrinho.single().escolhas.semIngredientes.size)
        c.escolhe("Repetir com mudança").escolhe("Sabores").escolhe("Calabresa", "Frango")
        assertEquals("a primeira continua sem", 1, c.carrinho[0].escolhas.semIngredientes.size); assertEquals("a segunda vem inteira", emptySet<String>(), c.carrinho[1].escolhas.semIngredientes)
    }

    @Test fun tirarIngredienteDeTresDizQueValeParaOsTres() {
        val c = duasMetades().escolhe("Mudar quantidade").diz("3").escolhe("Tirar ingrediente")
        assertTrue(c.texto, "Vale para os 3." in c.texto)
    }

    @Test fun prontoSegueComOQueTem() {
        assertEquals("aco", naG().diz("1").diz("3").m.etapaId)
        for (palavra in listOf("pronto", "Pronto!")) assertEquals(palavra, listOf("mis.bife"), naG().diz("1").diz(palavra).m.rascunho!!.escolhas.porEtapa["mis"])
    }

    @Test fun osNumerosNaoMudamEnquantoEleEscolhe() {
        val junto = acompanhamentos().diz("1", "2", "4"); val separado = acompanhamentos().diz("1").diz("2").diz("4")
        for (c in listOf(junto, separado, acompanhamentos().diz("1 2 4"))) {
            assertEquals(Tela.CARRINHO, c.m.tela); assertEquals(listOf("aco.arroz", "aco.feijao", "aco.salada"), c.carrinho.single().escolhas.porEtapa["aco"])
        }
        assertEquals("o último e o Pronto juntos", listOf("aco.arroz", "aco.feijao"), acompanhamentos().diz("1").diz("2", "5").carrinho.single().escolhas.porEtapa["aco"])
    }

    @Test fun repetirONumeroNaoSomaNemTira() {
        val c = acompanhamentos().diz("1").diz("1")
        assertEquals("Já está na lista: Arroz.", c.avisos); assertEquals(listOf("aco.arroz"), c.m.marcados)
    }

    @Test fun errouUmaEscolhaComecaAPerguntaDeNovo() {
        val c = acompanhamentos().diz("1").diz("6")
        assertTrue(c.m.marcados.isEmpty()); assertEquals(listOf("Nenhum", "Voltar"), c.opcoes.takeLast(2)); assertTrue(c.refeita); assertTrue("a mistura fica", c.texto.contains("✓ Frango grelhado"))
        val dois = acompanhamentos().diz("1").diz("2 6"); assertEquals("junto de outro número ninguém sabe", MotivoRuim.FORA_DA_LISTA, dois.motivo); assertEquals(listOf("aco.arroz"), dois.m.marcados)
    }

    @Test fun oQueAcabouSaiDosMarcados() {
        val c = acompanhamentos().diz("1").muda { it.acabou("arroz") }.diz("2")
        assertEquals("Acabou agora: Arroz.", c.avisos); assertTrue(c.refeita); assertTrue(c.m.marcados.isEmpty())
        val d = acompanhamentos().diz("1").muda { it.acabou("arroz") }.deNovo(); assertEquals("Acabou agora: Arroz.", d.avisos); assertTrue(d.m.marcados.isEmpty())
    }

    @Test fun minimoDeDoisSoTemProntoDepoisDosDois() {
        val c = Conversa(marmita().etapa("aco") { it.copy(limite = Limite(2, 3)) }).comeca().escolhe("Marmita").diz("2").diz("2").diz("1")
        assertFalse("${c.opcoes}", c.opcoes.any { it.startsWith("Pronto") }); assertEquals("Escolha mais 1 acompanhamento", c.fala.titulo)
        c.diz("2"); assertEquals("Pronto, pode seguir", c.opcoes[4]); assertEquals("Pode escolher mais 1 acompanhamento", c.fala.titulo)
    }

    /** Errou a primeira de duas obrigatórias: antes, só jogando a marmita fora. */
    @Test fun daParaRecomecarAntesDoMinimo() {
        val c = Conversa(marmita().etapa("aco") { it.copy(limite = Limite(2, 3)) }).comeca().escolhe("Marmita").diz("2").diz("2").diz("1")
        assertEquals(listOf("Escolher de novo", "Voltar"), c.opcoes.takeLast(2))
        for (palavra in listOf("nenhum", "pronto")) { c.diz(palavra); assertEquals("$palavra não escolhe nada", listOf("aco.arroz"), c.m.marcados) }
        c.escolhe("Escolher de novo"); assertTrue(c.m.marcados.isEmpty()); assertEquals("aco", c.m.etapaId)
    }

    @Test fun saborQueSoVaiSozinho() {
        val sozinho = Conversa(pizza()).comeca().dizTudo("1", "2", "2"); assertEquals("não oferece outro", "bor", sozinho.m.etapaId)
        val c = Conversa(pizza()).comeca().dizTudo("1", "2", "1", "2"); assertEquals(MotivoRuim.NAO_MISTURA, c.motivo); assertEquals(listOf("sab.calabresa"), c.m.marcados)
        assertEquals(listOf("sab.calabresa", "sab.portuguesa"), c.diz("4").m.rascunho!!.escolhas.porEtapa["sab"])
    }

    @Test fun zeroEsqueceOsMarcados() {
        val c = acompanhamentos().diz("1").diz("0"); assertTrue(c.passo is Passo.MenuPrincipal); assertTrue(c.m.marcados.isEmpty()); assertNull(c.m.rascunho)
    }

    /** Achado pelo passeio ao acaso: antes ele só saberia no fim, depois de escolher tudo. */
    @Test fun aMisturaQueAcabouEnquantoEleEscolheOsAcompanhamentos() {
        val c = acompanhamentos().diz("1").muda { it.acabou("frango") }.diz("2")
        assertEquals("mis", c.m.etapaId); assertTrue(c.opcoes.none { it.startsWith("Frango") }); assertTrue(c.m.marcados.isEmpty())
    }

    // ---- Tudo junto, quando a casa prefere

    private fun juntos(c: CardapioDaCasa) = Conversa(c, umPorVez = false).comeca()

    @Test fun tudoJuntoSegueNaPrimeiraResposta() {
        val c = juntos(marmita()).escolhe("Marmita").diz("2").diz("2")
        assertTrue(c.texto, c.texto.endsWith("*5*  Nenhum\n\nMande os números juntos, com espaço. Exemplo: 1 2 4\n\n*6*  Voltar\n*0*  Menu principal"))
        c.diz("1 2"); assertEquals(Tela.CARRINHO, c.m.tela); assertEquals(listOf("aco.arroz", "aco.feijao"), c.carrinho.single().escolhas.porEtapa["aco"])
        val g = juntos(marmita()).escolhe("Marmita").diz("3").diz("1"); assertEquals("uma mistura só também vale", "aco", g.m.etapaId)
    }

    @Test fun tudoJuntoContinuaSemAdivinhar() {
        val c = juntos(marmita().etapa("aco") { it.copy(limite = Limite(2, 3)) }).escolhe("Marmita").diz("2").diz("2")
        assertEquals(MotivoRuim.FALTOU, c.diz("1").motivo); assertTrue("nada é aproveitado", c.m.marcados.isEmpty())
        assertEquals(MotivoRuim.FORA_DA_LISTA, c.diz("12").motivo); assertEquals(MotivoRuim.PASSOU, c.diz("1 2 3 4").motivo)
        assertEquals(Tela.CARRINHO, c.diz("1 2").m.tela)
    }

    @Test fun tudoJuntoNoProdutoProntoENasEsfirras() {
        val c = juntos(hamburguer()).escolhe("X-salada").escolhe("Colocar adicionais").diz("1 3"); assertEquals(Tela.COMO_QUER, c.m.tela)
        c.escolhe("Tirar ingrediente"); assertTrue(c.texto, c.texto.contains("Pode mandar mais de um, com espaço. Exemplo: 1 2"))
        c.diz("1 2").diz("1"); assertEquals("Com bacon e ovo a mais. SEM tomate, SEM cebola.", detalheDaLinha(c.carrinho.single()))
        val e = juntos(esfirras()); assertTrue(e.texto, e.texto.startsWith("🥟 *Esfirras: escolha uma ou mais*")); assertTrue(e.texto, e.texto.contains("Exemplo: 1 3"))
    }

    /** Achado da revisão: quem tirava o tomate pelo carrinho recebia a cebola de volta. */
    @Test fun tirarMaisUmPeloCarrinhoNaoDevolveOPrimeiro() {
        for (umPorVez in listOf(true, false)) {
            val c = Conversa(hamburguer(), umPorVez = umPorVez).comeca().escolhe("X-salada").escolhe("Tirar ingrediente").escolhe("Cebola").diz("1")
            assertEquals("SEM cebola.", detalheDaLinha(c.carrinho.single()))
            c.escolhe("Tirar ingrediente"); assertTrue(c.texto, c.opcoes.contains("Cebola ✓"))
            c.escolhe("Tomate"); assertEquals("um por vez: $umPorVez", 2, c.carrinho.single().sem.size)
        }
    }

    /** "1" e logo "3" era carne e frango, e não três de carne. */
    @Test fun numeroQueVinhaACaminhoNaoRespondeAProxima() {
        assertTrue(Conversa(esfirras()).comeca().diz("1").refeita); assertTrue(Conversa(esfirras()).comeca().diz("1 3").refeita)
        assertTrue("tudo junto também", juntos(marmita()).escolhe("Marmita").diz("3").diz("1").refeita)
        assertFalse("ele disse que terminou", naG().diz("1").diz("3").refeita)
        assertTrue(juntos(hamburguer()).escolhe("X-salada").escolhe("Tirar ingrediente").diz("1").refeita)
    }

    @Test fun osAdicionaisAcabaramAntesDoToque() {
        val c = xis().muda { it.acabou("bacon").acabou("ovo") }
        val nenhum = c.muda { k -> k.copy(lista = k.lista.map { it.copy(acabou = Acabou(null)) }) }.diz("2"); assertTrue(nenhum.avisos, nenhum.avisos.startsWith("Acabou agora: ")); assertTrue(nenhum.refeita)
    }

    @Test fun trocarOJeitoNoMeioNaoPerdeOQueJaEntrou() {
        val c = acompanhamentos().diz("1"); c.umPorVez = false
        assertEquals(listOf("aco.arroz", "aco.feijao"), c.diz("2").carrinho.single().escolhas.porEtapa["aco"])
    }

    // ---- O produto que já vem pronto

    @Test fun assimMesmoVaiDiretoParaOCarrinho() {
        val c = xis().diz("1"); assertEquals(2_500, c.total); assertTrue(c.carrinho.single().sem.isEmpty())
    }

    @Test fun comAdicionalESemIngrediente() {
        val c = xis().escolhe("Colocar adicionais").diz("1").diz("4"); assertEquals(Tela.COMO_QUER, c.m.tela)
        c.escolhe("Tirar ingrediente").diz("1").diz("3").diz("1")
        assertEquals(3_000, c.total); assertEquals("Com bacon a mais. SEM tomate.", detalheDaLinha(c.carrinho.single()))
    }

    @Test fun mudarOAdicionalJaPosto() {
        val c = xis().escolhe("Colocar adicionais").diz("1").diz("4").escolhe("Mudar adicionais")
        assertEquals("volta marcado", listOf("adi.bacon"), c.m.marcados)
        c.diz("5").diz("4"); assertEquals("Colocar", c.opcoes[1].substringBefore(' ')); assertEquals(2_500, c.diz("1").total)
    }

    @Test fun obrigatoriaContinuaPerguntada() {
        val c = xis(hamburguer().etapa("ponto") { it.copy(ativa = true) }); assertEquals("ponto", c.m.etapaId)
        assertEquals(Tela.COMO_QUER, c.diz("1").m.tela); assertEquals(listOf("ponto.mal"), c.diz("1").carrinho.single().escolhas.porEtapa["ponto"])
    }

    @Test fun pratoSemNadaParaMudarNaoPergunta() {
        val c = xis(hamburguer().item("xis") { it.copy(retiraveis = emptyList()) }.let { it.copy(etapas = emptyList(), opcoes = emptyList()) }); assertEquals(Tela.CARRINHO, c.m.tela)
        val soTira = xis(hamburguer().let { it.copy(etapas = emptyList(), opcoes = emptyList()) }); assertEquals(listOf("Quero assim mesmo", "Tirar ingrediente\nTomate, Cebola", "Voltar"), soTira.opcoes)
    }

    @Test fun adicionalQueAcabouDepoisDePosto() {
        for (c in listOf(xis().escolhe("Colocar adicionais").diz("1").diz("4").muda { it.acabou("bacon") }.diz("1"), xis().escolhe("Colocar adicionais").diz("1").diz("4").muda { it.acabou("bacon") }.deNovo())) {
            assertEquals("Acabou agora: Bacon.", c.avisos); assertEquals(Tela.COMO_QUER, c.m.tela); assertTrue(c.refeita); assertEquals("X-salada, R$ 25,00. Como você quer?", c.fala.titulo)
        }
    }

    // ---- O endereço conferido

    private fun noEndereco() = marmitaPronta().faz("Finalizar", "Entregar", "Centro")

    @Test fun enderecoSoValeDepoisDeConferido() {
        val c = noEndereco().diz("Rua das Flores, 120"); assertEquals(Parte.CONFERE_ENDERECO, c.parte); assertFalse(entende(c.p, "1"))
        assertEquals(Parte.PAGAMENTO, c.diz("1").parte)
        for (sim in listOf("sim", "Certo!")) assertEquals(sim, Parte.PAGAMENTO, noEndereco().diz("Rua das Flores, 120").diz(sim).parte)
        val outro = noEndereco().diz("Rua das Flores, 120").diz("sim, mas é casa 2"); assertEquals("não adivinha", Parte.CONFERE_ENDERECO, outro.parte); assertFalse(outro.falar.entendeu)
    }

    @Test fun corrigirOEndereco() {
        for (nao in listOf("2", "não")) {
            val c = noEndereco().diz("Rua das Flres, 12").diz(nao); assertEquals(Parte.ENDERECO, c.parte)
            c.diz("Rua das Flores, 120"); assertEquals("confere de novo", Parte.CONFERE_ENDERECO, c.parte)
            assertEquals("Rua das Flores, 120", c.faz("Está certo", "Pix", "Confirmar").fechado.endereco)
        }
    }

    @Test fun trocarSoOBairroGuardaARua() {
        val c = noEndereco().diz("Rua das Flores, 120").diz("3"); assertEquals(Parte.BAIRRO, c.parte)
        c.faz("Jardim"); assertEquals(Parte.CONFERE_ENDERECO, c.parte); assertTrue(c.texto, c.texto.contains("Rua das Flores, 120\nJardim América · R$ 6,00"))
        val f = c.faz("Está certo", "Pix", "Confirmar").fechado; assertEquals(2_800L, f.totalCents); assertEquals("Jardim América", f.bairro?.nome)
        assertEquals("um bairro só não oferece trocar", 2, marmitaPronta().casa { l -> l.copy(bairros = l.bairros.take(1)) }.faz("Finalizar", "Entregar", "Centro").diz("Rua das Flores, 120").opcoes.size)
    }
}

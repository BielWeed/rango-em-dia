package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VemTudoTest {
    @Test fun comVemTudoLigaDesligaEIgnoraOutrosTipos() {
        val base = marmita()
        val ligada = base.comVemTudo("aco", true)
        val etapaLigada = ligada.etapas.first { it.id == "aco" }
        assertFalse(etapaLigada.ativa)
        assertTrue(etapaLigada.vemTudo)
        assertEquals(emptyList<Problema>(), conferir(ligada))

        val desligada = ligada.comVemTudo("aco", false)
        assertEquals(base, desligada)

        assertEquals(base, base.comVemTudo("nao-existe", true))
        assertEquals(base, base.comVemTudo("tam", true))
        val p = pizza()
        assertEquals(p, p.comVemTudo("sab", true))

        var n = 0
        val copiada = ligada.comCopiaDoItem("marmita", "Marmita fit") { "c${++n}" }
        val novoItem = copiada.itens.single { it.nome == "Marmita fit" }
        val etapaCopia = copiada.etapas.single { it.itemId == novoItem.id && it.nome == "acompanhamentos" }
        assertFalse(etapaCopia.ativa)
        assertTrue(etapaCopia.vemTudo)
        assertEquals(emptyList<Problema>(), conferir(copiada))
    }

    @Test fun roboNaoPerguntaAcompanhamentoEMostraVemComNaDescricao() {
        val base = marmita().comVemTudo("aco", true)
        val aVenda = base.vende("marmita")
        assertEquals(listOf("tam", "mis"), aVenda.etapas.map { it.etapa.id })
        assertEquals("Vem com arroz, feijão, macarrão e salada", aVenda.item.descricao)
        assertEquals(
            listOf(
                Ingrediente("aco.arroz", "Arroz"),
                Ingrediente("aco.feijao", "Feijão"),
                Ingrediente("aco.macarrao", "Macarrão"),
                Ingrediente("aco.salada", "Salada"),
            ),
            aVenda.item.retiraveis,
        )
        // Nada da descrição nem dos retiráveis virtuais é gravado no cardápio.
        assertEquals("", base.itens.single().descricao)
        assertEquals(emptyList<Ingrediente>(), base.itens.single().retiraveis)

        val c = Conversa(base).comeca()
        assertEquals(
            "🍽️ *O que vai ser hoje?*\n\n*1*  Marmita\n_Vem com arroz, feijão, macarrão e salada_\n\n*0*  Menu principal",
            c.texto,
        )
        c.escolhe("Marmita")
        assertEquals("tam", c.m.etapaId)
        c.escolhe("M")
        assertEquals("mis", c.m.etapaId)
        c.escolhe("Frango")
        assertEquals(Tela.CARRINHO, c.m.tela)
        assertEquals(2_200L, c.total)
        assertEquals("Frango grelhado.", detalheDaLinha(c.carrinho.single()))
        assertEquals(
            listOf("Fechar pedido", "Pedir mais", "Mudar quantidade", "Tirar um item", "Tirar ingrediente", "Repetir com mudança"),
            c.opcoes,
        )
    }

    @Test fun descricaoSemOQueAcabouForaDoDiaDesligadoEComDescricaoPropria() {
        val semFeijao = marmita().comVemTudo("aco", true).daCasa("feijao") { it.copy(acabou = Acabou(SEXTA)) }
        assertEquals("Vem com arroz, macarrão e salada", semFeijao.vende("marmita").item.descricao)
        assertEquals(listOf("Arroz", "Macarrão", "Salada"), semFeijao.vende("marmita").item.retiraveis.map { it.nome })
        assertEquals(
            "🍽️ *O que vai ser hoje?*\n\n*1*  Marmita\n_Vem com arroz, macarrão e salada_\n\n*0*  Menu principal",
            Conversa(semFeijao).comeca().texto,
        )
        val sabado = (situacao(semFeijao, "marmita", SEXTA.plusDays(1)) as Situacao.AVenda).item
        assertEquals("Vem com arroz, feijão, macarrão e salada", sabado.item.descricao)

        val restrita = marmita().comVemTudo("aco", true)
            .daCasa("macarrao") { it.copy(dias = Dias(setOf(3))) }
            .opcao("aco.salada") { it.copy(ativa = false) }
        assertEquals("Vem com arroz e feijão", restrita.vende("marmita").item.descricao)
        assertEquals(listOf("Arroz", "Feijão"), restrita.vende("marmita").item.retiraveis.map { it.nome })

        val comDesc = marmita().comVemTudo("aco", true).acabou("macarrao")
            .item("marmita") { it.copy(descricao = "Serve bem uma pessoa") }
        assertEquals("Serve bem uma pessoa. Vem com arroz, feijão e salada", comDesc.vende("marmita").item.descricao)

        val comPonto = marmita().comVemTudo("aco", true).acabou("macarrao")
            .item("marmita") { it.copy(descricao = "Feita na hora.") }
        assertEquals("Feita na hora. Vem com arroz, feijão e salada", comPonto.vende("marmita").item.descricao)
    }

    @Test fun todosAcabaramFicaSemVemCom() {
        val semNada = marmita().comVemTudo("aco", true).acabou("arroz", "feijao", "macarrao", "salada")
        val aVenda = semNada.vende("marmita")
        assertEquals("", aVenda.item.descricao)
        assertEquals(emptyList<Ingrediente>(), aVenda.item.retiraveis)
        assertEquals(
            "🍽️ *O que vai ser hoje?*\n\n*1*  Marmita\n\n*0*  Menu principal",
            Conversa(semNada).comeca().texto,
        )

        val comDesc = semNada.item("marmita") { it.copy(descricao = "Caseira") }
        assertEquals("Caseira", comDesc.vende("marmita").item.descricao)
    }

    @Test fun clienteTiraFeijaoECozinhaRecebeSemFeijao() {
        val c = Conversa(marmita().comVemTudo("aco", true)).comeca().escolhe("Marmita").escolhe("M").escolhe("Frango")
        assertEquals(Tela.CARRINHO, c.m.tela)

        c.escolhe("Tirar ingrediente")
        assertEquals(Tela.INGREDIENTES, c.m.tela)
        assertEquals(listOf("Arroz", "Feijão", "Macarrão", "Salada", "Não tirar nada", "Voltar"), c.opcoes)

        c.escolhe("Feijão")
        assertEquals(Tela.CARRINHO, c.m.tela)
        val linha = c.carrinho.single()
        assertEquals(setOf("item/aco.feijao"), linha.escolhas.semIngredientes)
        assertEquals("Frango grelhado. SEM feijão.", detalheDaLinha(linha))
        assertEquals(
            listOf(ParteDoPreparo("Frango grelhado"), ParteDoPreparo("SEM feijão", troca = true)),
            preparoDaLinha(linha),
        )
        assertEquals(listOf("SEM feijão"), trocasDaLinha(linha))
        assertEquals(2_200L, c.total)
        assertEquals(emptyList<Mudanca>(), c.confere().conferido.mudancas)
    }

    @Test fun naoRepeteNomeJaExistenteNosRetiraveis() {
        val base = marmita()
            .item("marmita") { it.copy(retiraveis = listOf(Ingrediente("ing-feijao", "feijão"))) }
            .comVemTudo("aco", true)
        val aVenda = base.vende("marmita")
        assertEquals("Vem com arroz, feijão, macarrão e salada", aVenda.item.descricao)
        assertEquals(
            listOf(
                Ingrediente("ing-feijao", "feijão"),
                Ingrediente("aco.arroz", "Arroz"),
                Ingrediente("aco.macarrao", "Macarrão"),
                Ingrediente("aco.salada", "Salada"),
            ),
            aVenda.item.retiraveis,
        )
    }

    @Test fun opcaoPagaOuSemPrecoNaoEntraEmVemCom() {
        val base = marmita().comVemTudo("aco", true)
            .opcao("aco.feijao") { it.copy(precoCents = 400L) }
            .opcao("aco.macarrao") { it.copy(precoPorTamanho = mapOf("tam.g" to 300L)) }
            .opcao("aco.salada") { it.copy(precoCents = null) }
        val aVenda = base.vende("marmita")
        assertEquals("Vem com arroz", aVenda.item.descricao)
        assertEquals(listOf(Ingrediente("aco.arroz", "Arroz")), aVenda.item.retiraveis)

        val alcoolPago = base.daCasa("feijao") { it.copy(alcool = true) }
        assertFalse(alcoolPago.vende("marmita").item.alcool)
    }

    @Test fun opcaoComAlcoolEmVemTudoMarcaItemEPerguntaIdade() {
        val comAlcool = marmita().comVemTudo("aco", true)
            .daCasa("salada") { it.copy(nome = "Vinho da casa", alcool = true) }
        assertTrue(comAlcool.vende("marmita").item.alcool)
        assertFalse(comAlcool.itens.single().alcool)

        val c = Conversa(comAlcool).comeca().escolhe("Marmita")
        assertEquals(Tela.IDADE, c.m.tela)
        assertEquals("Para incluir Marmita, confirme: você tem 18 anos ou mais?", c.fala.titulo)

        val menor = Conversa(comAlcool).comeca().escolhe("Marmita").diz("2")
        assertEquals(Tela.ITENS, menor.m.tela)
        assertEquals("Marmita não pode entrar no pedido: é só para maiores de 18.", menor.avisos)
        assertTrue(menor.carrinho.isEmpty())

        c.diz("1").escolhe("M").escolhe("Frango")
        assertEquals(Tela.CARRINHO, c.m.tela)
        assertTrue(c.carrinho.single().retrato.alcool)

        assertFalse(comAlcool.acabou("salada").vende("marmita").item.alcool)
    }

    @Test fun oQueTemHojeEConferirCobremEtapaVemTudo() {
        val base = marmita().comVemTudo("aco", true)
        val hoje = oQueTemHoje(base.daCasa("feijao") { it.copy(acabou = Acabou(SEXTA)) }, "c", SEXTA)
        assertEquals(
            listOf(
                LinhaDaOpcao("bife", "Bife acebolado", "Mistura", null, true),
                LinhaDaOpcao("frango", "Frango grelhado", "Mistura", null, true),
                LinhaDaOpcao("arroz", "Arroz", "Acompanhamentos", null, true),
                LinhaDaOpcao("feijao", "Feijão", "Acompanhamentos", "ACABOU · só hoje, volta às 6h", false),
                LinhaDaOpcao("macarrao", "Macarrão", "Acompanhamentos", null, true),
                LinhaDaOpcao("salada", "Salada", "Acompanhamentos", null, true),
            ),
            hoje,
        )

        assertEquals(emptyList<Problema>(), conferir(base))
        assertEquals(listOf(Problema(Defeito.NOME_INVALIDO, "")), conferir(base.etapa("aco") { it.copy(nome = "") }))
        assertEquals(
            listOf(Problema(Defeito.LIMITE_INVALIDO, "acompanhamentos")),
            conferir(base.etapa("aco") { it.copy(limite = Limite(2, 1)) }),
        )
        assertEquals(
            listOf(Problema(Defeito.PRECO_INVALIDO, "acompanhamentos")),
            conferir(base.opcao("aco.arroz") { it.copy(precoCents = -1L) }),
        )
        val cheia = base.copy(
            opcoes = base.opcoes.filter { it.etapaId != "aco" } + (1..MAX_OPCOES + 1).map { OpcaoDaEtapa("aco.x$it", "aco", "x$it", 0L) },
            lista = base.lista + (1..MAX_OPCOES + 1).map { OpcaoDaCasa("x$it", "Acomp $it") },
        )
        assertEquals(listOf(Problema(Defeito.OPCOES_DEMAIS, "acompanhamentos")), conferir(cheia))

        // Etapa desligada sem vemTudo não entra em oQueTemHoje nem na descrição.
        val xis = hamburguer()
        assertEquals("", xis.vende("xis").item.descricao)
        assertFalse(oQueTemHoje(xis, "c", SEXTA).any { it.opcaoDaCasaId == "mal" })

        // Etapa com ativa = true e vemTudo = true não vale como vemTudo: segue como pergunta normal.
        val ativaComFlag = marmita().etapa("aco") { it.copy(vemTudo = true) }
        assertEquals("", ativaComFlag.vende("marmita").item.descricao)
        assertEquals(listOf("tam", "mis", "aco"), ativaComFlag.vende("marmita").etapas.map { it.etapa.id })
    }

    @Test fun novoProdutoMarmitaNasceComVemTudoSemMudarMontarNemComModelos() {
        var n = 0
        fun id() = "id${++n}"

        val doMontar = montar(setOf("marmita"), ::id)
        val acoMontar = doMontar.etapas.single { it.nome == "acompanhamentos" }
        assertTrue(acoMontar.ativa)
        assertFalse(acoMontar.vemTudo)

        val doComModelos = CardapioDaCasa().comModelos(setOf("marmita"), ::id)
        val acoComModelos = doComModelos.etapas.single { it.nome == "acompanhamentos" }
        assertTrue(acoComModelos.ativa)
        assertFalse(acoComModelos.vemTudo)

        val (comNova, itemId) = novoProduto(doMontar, doMontar.cardapios.single().id, TipoDeProduto.MARMITA, ::id)
        val acoNova = comNova.etapas.single { it.itemId == itemId && it.nome == "acompanhamentos" }
        assertFalse(acoNova.ativa)
        assertTrue(acoNova.vemTudo)
        assertEquals(emptyList<Problema>(), conferir(comNova))

        val pronta = comNova.comTodosOsPrecos()
        val aVenda = pronta.vende(itemId)
        assertEquals("Vem com arroz, feijão, macarrão, salada e farofa", aVenda.item.descricao)
        assertEquals(listOf("tamanho", "mistura"), aVenda.etapas.map { it.etapa.nome })
    }

    @Test fun feijaoAcabadoOuDesligadoEmVemTudoNaoAvisaNaoDaParaTirar() {
        val base = marmita().comVemTudo("aco", true)
        fun marmitaSemFeijao() = Conversa(base).comeca()
            .escolhe("Marmita").escolhe("M").escolhe("Frango")
            .escolhe("Tirar ingrediente").escolhe("Feijão")

        // Acabou hoje: já não vem, então confirmar não avisa "não dá mais para tirar".
        val acabado = marmitaSemFeijao().muda { it.acabou("feijao") }.confere()
        assertEquals(emptyList<Mudanca>(), acabado.conferido.mudancas)
        assertTrue(acabado.carrinho.single().sem.isEmpty())
        assertEquals(2_200L, acabado.total)

        // Desligou a opção na etapa vem tudo: também não avisa.
        val desligado = marmitaSemFeijao().muda { it.opcao("aco.feijao") { o -> o.copy(ativa = false) } }.confere()
        assertEquals(emptyList<Mudanca>(), desligado.conferido.mudancas)
        assertTrue(desligado.carrinho.single().sem.isEmpty())

        // Apagou a opção de vez: não dá para saber se o feijão ainda vem de outro jeito, então o cliente fica sabendo.
        val removido = marmitaSemFeijao().muda { it.semOpcao("aco.feijao") }.confere()
        assertEquals(listOf(Mudanca.NaoDaParaTirar("Marmita M", "Feijão")), removido.conferido.mudancas)
        assertTrue(removido.carrinho.single().sem.isEmpty())

        // A casa escreveu "Feijão" no item: ele continua vindo, com outra chave, e o "sem feijão" não pode sumir calado.
        val aindaVem = marmitaSemFeijao()
            .muda { it.item("marmita") { i -> i.copy(retiraveis = listOf(Ingrediente("ing-feijao", " feijão "))) } }
            .confere()
        assertEquals(listOf(Mudanca.NaoDaParaTirar("Marmita M", "Feijão")), aindaVem.conferido.mudancas)

        // O feijão acabou e a casa pôs outro no lugar, com nome parecido: na dúvida, avisa.
        for (nome in listOf("Feijão preto", "Feijao")) {
            val trocado = marmitaSemFeijao()
                .muda { it.acabou("feijao").item("marmita") { i -> i.copy(retiraveis = listOf(Ingrediente("ing-novo", nome))) } }
                .confere()
            assertEquals(nome, listOf(Mudanca.NaoDaParaTirar("Marmita M", "Feijão")), trocado.conferido.mudancas)
        }
        // Os dois têm sobrenome, ou o novo veio com hífen ou no plural.
        for (nome in listOf("Feijão preto", "Feijão-preto", "Feijões pretos")) {
            val trocado = Conversa(base.daCasa("feijao") { it.copy(nome = "Feijão carioca") }).comeca()
                .escolhe("Marmita").escolhe("M").escolhe("Frango").escolhe("Tirar ingrediente").escolhe("Feijão carioca")
                .muda { it.acabou("feijao").item("marmita") { i -> i.copy(retiraveis = listOf(Ingrediente("ing-novo", nome))) } }
                .confere()
            assertEquals(nome, listOf(Mudanca.NaoDaParaTirar("Marmita M", "Feijão carioca")), trocado.conferido.mudancas)
        }
        // Só a palavra de ligação igual não é a mesma comida: segue sem aviso.
        val outraComida = Conversa(base.daCasa("feijao") { it.copy(nome = "Feijão de corda") }).comeca()
            .escolhe("Marmita").escolhe("M").escolhe("Frango").escolhe("Tirar ingrediente").escolhe("Feijão de corda")
            .muda { it.acabou("feijao").item("marmita") { i -> i.copy(retiraveis = listOf(Ingrediente("ing-novo", "Salada de repolho"))) } }
            .confere()
        assertEquals(emptyList<Mudanca>(), outraComida.conferido.mudancas)

        // Outros avisos de "não dá para tirar" continuam intactos: cebola do bife e ingrediente próprio do item.
        val cebolaDoBife = Conversa(base).comeca()
            .escolhe("Marmita").escolhe("M").escolhe("Bife")
            .escolhe("Tirar ingrediente").escolhe("Cebola")
            .muda { it.daCasa("bife") { o -> o.copy(retiraveis = emptyList()) } }
            .confere()
        assertEquals(listOf(Mudanca.NaoDaParaTirar("Marmita M", "Cebola")), cebolaDoBife.conferido.mudancas)

        val comTomate = base.item("marmita") { it.copy(retiraveis = listOf(Ingrediente("ing-tomate", "Tomate"))) }
        val tomateDoItem = Conversa(comTomate).comeca()
            .escolhe("Marmita").escolhe("M").escolhe("Frango")
            .escolhe("Tirar ingrediente").escolhe("Tomate")
            .muda { it.item("marmita") { i -> i.copy(retiraveis = emptyList()) } }
            .confere()
        assertEquals(listOf(Mudanca.NaoDaParaTirar("Marmita M", "Tomate")), tomateDoItem.conferido.mudancas)
    }
}

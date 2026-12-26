package com.barberflow.app.cardapio

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelaDoItemTest {
    private fun ids(prefixo: String = "n"): () -> String {
        var i = 0
        return { "$prefixo${++i}" }
    }

    private fun semReferenciaQuebrada(c: CardapioDaCasa, onde: String = "") {
        val quebradas = conferir(c).filter { it.defeito == Defeito.REFERENCIA_QUEBRADA }
        assertEquals(onde, emptyList<Problema>(), quebradas)
    }

    // ---- 1. Linhas das etapas

    @Test fun linhasDasEtapasOrdenamTamanhoPrimeiroEOmitemInativas() {
        val c = hamburguer()
        val linhas = linhasDasEtapas(c, "xis")
        assertEquals(listOf("adi", "beb"), linhas.map { it.etapaId })
        assertEquals(listOf(1, 2), linhas.map { it.numero })
        assertEquals(listOf("Adicionais", "Bebida do combo"), linhas.map { it.nome })

        // Mesmo se Tamanho tiver ordem maior que as outras, vem sempre em primeiro.
        val invertida = marmita().etapa("tam") { it.copy(ordem = 9) }
        val linhasMarmita = linhasDasEtapas(invertida, "marmita")
        assertEquals(listOf("tam", "mis", "aco"), linhasMarmita.map { it.etapaId })
        assertEquals(listOf(1, 2, 3), linhasMarmita.map { it.numero })

        assertEquals(emptyList<LinhaDaEtapa>(), linhasDasEtapas(c, "nao-existe"))
    }

    @Test fun resumoDasOpcoesCobreVaziaCurtaLongaEAcrescimoIgual() {
        // Sem opção ativa.
        val vazia = pizza().semOpcao("bor.cheddar")
        assertEquals("Nenhuma opção ainda", linhasDasEtapas(vazia, "pizza").last().opcoes)

        // 1, 2, 3 e 4 opções.
        assertEquals("Cheddar", linhasDasEtapas(pizza(), "pizza")[2].opcoes)
        assertEquals("Broto e Grande", linhasDasEtapas(pizza(), "pizza")[0].opcoes)
        assertEquals("P, M e G", linhasDasEtapas(marmita(), "marmita")[0].opcoes)
        assertEquals("Arroz, Feijão, Macarrão e Salada", linhasDasEtapas(marmita(), "marmita")[2].opcoes)

        // Mais de 4 opções: 3 nomes + "e mais N".
        var p = pizza()
        for (nome in listOf("Atum", "Bacon", "Marguerita", "Napolitana")) {
            p = p.comOpcao("sab", nome, ids("s$nome"))
        }
        // Em ordem alfabética (todos ordem = 0, exceto os novos com ordem 1..4):
        // Calabresa, Da casa, Frango com catupiry, Portuguesa, Atum, Bacon, Marguerita, Napolitana (8 sabores).
        assertEquals("Calabresa, Da casa, Frango com catupiry e mais 5", linhasDasEtapas(p, "pizza")[1].opcoes)

        // Todas as opções de ESCOLHA com o mesmo acréscimo maior que zero: ", + R$ 8,00".
        val bordaIgual = pizza().opcao("bor.cheddar") { it.copy(precoPorTamanho = mapOf("tam.broto" to 800L, "tam.grande" to 800L)) }
        assertEquals("Cheddar, + R$ 8,00", linhasDasEtapas(bordaIgual, "pizza")[2].opcoes)

        val adicionaisIguais = hamburguer()
            .opcao("adi.bacon") { it.copy(precoCents = 400L) }
            .opcao("adi.ovofrito") { it.copy(precoCents = 400L) }
            .opcao("adi.bacon2") { it.copy(precoCents = 400L) }
        assertEquals("Bacon, Bacon em dobro e Ovo, + R$ 4,00", linhasDasEtapas(adicionaisIguais, "xis")[0].opcoes)

        // Acréscimos diferentes ou zero não ganham o sufixo.
        assertEquals("Bacon, Bacon em dobro e Ovo", linhasDasEtapas(hamburguer(), "xis")[0].opcoes)
        assertEquals("Bife acebolado e Frango grelhado", linhasDasEtapas(marmita(), "marmita")[1].opcoes)
    }

    @Test fun regraDaEtapaCobreLimitesGeneroEMedia() {
        val lm = linhasDasEtapas(marmita(), "marmita")
        assertEquals("Escolhe 1", lm[0].regra)
        assertEquals("Escolhe 1 · até 2 na G", lm[1].regra)
        assertEquals("Opcional, até 3", lm[2].regra)

        val lh = linhasDasEtapas(hamburguer(), "xis")
        assertEquals("Opcional, até 5", lh[0].regra)
        assertEquals("Opcional", lh[1].regra)

        // Fixos e faixas gerais.
        val escolheDois = hamburguer().etapa("adi") { it.copy(limite = Limite(2, 2)) }
        assertEquals("Escolhe 2", linhasDasEtapas(escolheDois, "xis")[0].regra)
        val umATres = hamburguer().etapa("adi") { it.copy(limite = Limite(1, 3)) }
        assertEquals("De 1 a 3", linhasDasEtapas(umATres, "xis")[0].regra)

        // Pizza da fixture (só Grande tem limite próprio) e do modelo (todos os tamanhos têm limite próprio).
        assertEquals("Escolhe 1 · até 2 na grande · preço pela média", linhasDasEtapas(pizza(), "pizza")[1].regra)
        val pizzaModelo = montar(setOf("pizza"), ids("pz"))
        assertEquals("Escolhe 1 no broto, até 2 na grande · preço pela média", linhasDasEtapas(pizzaModelo, pizzaModelo.itens.single().id)[1].regra)

        // Gênero dos tamanhos: termina em "a" ou "grande"/"G" -> "na"; senão "no".
        val generos = pizza()
            .daCasa("broto") { it.copy(nome = "P") }
            .daCasa("grande") { it.copy(nome = "Família") }
            .etapa("sab") { it.copy(limitePorTamanho = mapOf("tam.broto" to Limite(1, 1), "tam.grande" to Limite(1, 3))) }
        assertEquals("Escolhe 1 no P, até 3 na família · preço pela média", linhasDasEtapas(generos, "pizza")[1].regra)

        // SABORES com preço no tamanho (ou máximo 1) não mostra "preço pela média".
        val precoNoTamanho = pizza().precoEm("pizza", OndeFicaOPreco.TAMANHO)
        assertEquals("Escolhe 1 · até 2 na grande", linhasDasEtapas(precoNoTamanho, "pizza")[1].regra)
        val soUmSabor = pizza().etapa("sab") { it.copy(limite = Limite(1, 1), limitePorTamanho = emptyMap()) }
        assertEquals("Escolhe 1", linhasDasEtapas(soUmSabor, "pizza")[1].regra)
    }

    @Test fun alertaDaEtapaApontaPrecoPrincipalAcrescimoEMinimo() {
        // Tudo preenchido: sem alertas.
        assertTrue(linhasDasEtapas(marmita(), "marmita").all { it.alerta == null })
        assertTrue(linhasDasEtapas(pizza(), "pizza").all { it.alerta == null })

        // Preço principal faltando em 1 sabor (num tamanho) e em 3 sabores.
        val semPortuguesa = pizza().opcao("sab.portuguesa") { it.copy(precoPorTamanho = mapOf("tam.broto" to 3_200L)) }
        assertEquals("Falta o preço de Portuguesa", linhasDasEtapas(semPortuguesa, "pizza")[1].alerta)

        val semTresSabores = pizza()
            .opcao("sab.calabresa") { it.copy(precoPorTamanho = emptyMap()) }
            .opcao("sab.frangoc") { it.copy(precoPorTamanho = mapOf("tam.broto" to 3_000L)) }
            .opcao("sab.portuguesa") { it.copy(precoPorTamanho = emptyMap()) }
        assertEquals("Falta o preço de 3 opções", linhasDasEtapas(semTresSabores, "pizza")[1].alerta)

        // Preço principal faltando no tamanho.
        val semPrecoP = marmita().opcao("tam.p") { it.copy(precoCents = null) }
        assertEquals("Falta o preço de P", linhasDasEtapas(semPrecoP, "marmita")[0].alerta)

        // Acréscimo null em 1 e em 2 opções de ESCOLHA.
        val bordaSemPreco = pizza().opcao("bor.cheddar") { it.copy(precoPorTamanho = emptyMap()) }
        assertEquals("Cheddar está sem preço e não aparece", linhasDasEtapas(bordaSemPreco, "pizza")[2].alerta)

        val doisAdicionaisSemPreco = hamburguer()
            .opcao("adi.bacon") { it.copy(precoCents = null) }
            .opcao("adi.ovofrito") { it.copy(precoCents = null) }
        assertEquals("2 opções estão sem preço e não aparecem", linhasDasEtapas(doisAdicionaisSemPreco, "xis")[0].alerta)

        // Sem opções que cumpram o mínimo.
        val semMistura = marmita().semOpcao("mis.frango").semOpcao("mis.bife")
        assertEquals("Coloque pelo menos 1 opção", linhasDasEtapas(semMistura, "marmita")[1].alerta)

        val exigeDuasMisturas = marmita().etapa("mis") { it.copy(limite = Limite(2, 2)) }.semOpcao("mis.bife")
        assertEquals("Coloque pelo menos 2 opções", linhasDasEtapas(exigeDuasMisturas, "marmita")[1].alerta)
    }

    // ---- 2. Onde fica o preço

    @Test fun ondeFicaOPrecoELugaresPossiveis() {
        assertEquals("No item, R$ 25,00", ondeFicaOPreco(hamburguer(), "xis"))
        assertEquals("No item, falta colocar", ondeFicaOPreco(hamburguer().item("xis") { it.copy(precoCents = null) }, "xis"))
        assertEquals("No tamanho", ondeFicaOPreco(marmita(), "marmita"))
        assertEquals("Nos sabores, por tamanho", ondeFicaOPreco(pizza(), "pizza"))
        assertEquals("Nos sabores", ondeFicaOPreco(pizza().semEtapa("tam"), "pizza"))
        assertEquals("", ondeFicaOPreco(pizza(), "nao-existe"))

        assertEquals(listOf(OndeFicaOPreco.ITEM), lugaresDoPreco(esfirras(), "carne"))
        assertEquals(listOf(OndeFicaOPreco.ITEM), lugaresDoPreco(hamburguer(), "xis"))
        assertEquals(listOf(OndeFicaOPreco.ITEM, OndeFicaOPreco.TAMANHO), lugaresDoPreco(marmita(), "marmita"))
        assertEquals(listOf(OndeFicaOPreco.ITEM, OndeFicaOPreco.TAMANHO, OndeFicaOPreco.SABORES), lugaresDoPreco(pizza(), "pizza"))
        assertEquals(
            listOf(OndeFicaOPreco.ITEM, OndeFicaOPreco.SABORES),
            lugaresDoPreco(pizza().etapa("tam") { it.copy(ativa = false) }, "pizza"),
        )
        assertEquals(emptyList<OndeFicaOPreco>(), lugaresDoPreco(pizza(), "nao-existe"))
    }

    // ---- 3. O que pode tirar e o que contém

    @Test fun oQuePodeTirarEOQueContem() {
        assertEquals("Tomate, cebola", oQuePodeTirar(hamburguer(), "xis"))
        assertEquals("O que cada sabor permite", oQuePodeTirar(pizza(), "pizza"))
        assertEquals("O que cada opção permite", oQuePodeTirar(marmita(), "marmita"))
        assertEquals("Nada", oQuePodeTirar(esfirras(), "carne"))
        assertEquals("Nada", oQuePodeTirar(esfirras(), "nao-existe"))

        assertEquals("Não informado", oQueContem(hamburguer().itens.single()))
        assertEquals(
            "Glúten, leite",
            oQueContem(hamburguer().itens.single().copy(contem = setOf(Contem.LEITE, Contem.GLUTEN))),
        )
        assertEquals(
            "Glúten, ovo, crustáceos",
            oQueContem(hamburguer().itens.single().copy(contem = setOf(Contem.CRUSTACEOS, Contem.OVO, Contem.GLUTEN))),
        )
    }

    // ---- 4. Exemplo da conta

    @Test fun exemploDaContaUsaCalcularParaSaboresTamanhoEItem() {
        // Pizza: dois sabores de preço diferente na grande.
        val exPizza = exemploDaConta(pizza(), "pizza", SEXTA)
        assertEquals(
            ExemploDaConta("Exemplo: metade calabresa, metade frango com catupiry", "(48,00 + 54,00) ÷ 2 = R$ 51,00"),
            exPizza,
        )
        val contaPizza = (calcular(
            pizza().vende("pizza"),
            Escolhas(mapOf("tam" to listOf("tam.grande"), "sab" to listOf("sab.calabresa", "sab.frangoc"))),
        ) as ResultadoDaConta.Ok).preco
        assertTrue(exPizza!!.conta.endsWith(reais(contaPizza.unidadeCents)))

        // Prefere dois sabores de preço diferente mesmo quando os dois primeiros têm o mesmo preço.
        val iguaisNoComeco = pizza().opcao("sab.frangoc") { it.copy(precoPorTamanho = mapOf("tam.broto" to 2_800L, "tam.grande" to 4_800L)) }
        assertEquals(
            ExemploDaConta("Exemplo: metade calabresa, metade portuguesa", "(48,00 + 56,00) ÷ 2 = R$ 52,00"),
            exemploDaConta(iguaisNoComeco, "pizza", SEXTA),
        )

        // Centavo quebrado da média arredonda para baixo, vindo de calcular.
        val quebrado = pizza().opcao("sab.calabresa") { it.copy(precoPorTamanho = mapOf("tam.broto" to 2_801L, "tam.grande" to 4_801L)) }
        assertEquals(
            ExemploDaConta("Exemplo: metade calabresa, metade frango com catupiry", "(48,01 + 54,00) ÷ 2 = R$ 51,00"),
            exemploDaConta(quebrado, "pizza", SEXTA),
        )

        // Marmita sem acréscimo: só o valor final.
        assertEquals(
            ExemploDaConta("Exemplo: marmita G com bife acebolado", "R$ 27,00"),
            exemploDaConta(marmita(), "marmita", SEXTA),
        )

        // Marmita com adicional pago (ovo, + R$ 3,00).
        val marmitaComOvo = marmita()
            .comEtapa("marmita", TipoEtapa.ESCOLHA, "adicionais", Limite(0, 3), ids("et"))
            .let { c ->
                val etId = c.etapas.last().id
                val comOvo = c.comOpcao(etId, "Ovo", ids("ov"))
                val ovoId = comOvo.opcoes.last().id
                comOvo.comPreco("marmita", ovoId, null, 300L)
            }
        assertEquals(
            ExemploDaConta("Exemplo: marmita G com bife acebolado e ovo", "27,00 + 3,00 = R$ 30,00"),
            exemploDaConta(marmitaComOvo, "marmita", SEXTA),
        )

        // Hambúrguer (preço no item com acréscimo).
        assertEquals(
            ExemploDaConta("Exemplo: X-salada com bacon", "25,00 + 5,00 = R$ 30,00"),
            exemploDaConta(hamburguer(), "xis", SEXTA),
        )

        // Esfirra (item simples sem etapa).
        assertEquals(
            ExemploDaConta("Exemplo: carne", "R$ 7,00"),
            exemploDaConta(esfirras(), "carne", SEXTA),
        )
    }

    @Test fun exemploDaContaDevolveNullQuandoFaltaAlgoEUsaProximoDiaQuandoForaDoDia() {
        assertNull(exemploDaConta(marmita().opcao("tam.g") { it.copy(precoCents = null) }, "marmita", SEXTA))
        assertNull(exemploDaConta(marmita().acabou("frango", "bife"), "marmita", SEXTA))
        assertNull(exemploDaConta(marmita().item("marmita") { it.copy(ativo = false) }, "marmita", SEXTA))
        assertNull(exemploDaConta(marmita().item("marmita") { it.copy(acabou = Acabou(SEXTA)) }, "marmita", SEXTA))
        assertNull(exemploDaConta(marmita(), "nao-existe", SEXTA))

        // Item só de quarta e sábado, olhado na sexta: usa o sábado seguinte.
        val feijoada = marmita().item("marmita") { it.copy(dias = Dias(setOf(3, 6))) }
        assertEquals(
            ExemploDaConta("Exemplo: marmita G com bife acebolado", "R$ 27,00"),
            exemploDaConta(feijoada, "marmita", SEXTA),
        )

        // Item só de sábado e sem preço também no sábado: continua null.
        val feijoadaSemPreco = feijoada.opcao("tam.p") { it.copy(precoCents = null) }
        assertNull(exemploDaConta(feijoadaSemPreco, "marmita", SEXTA))
    }

    // ---- 5. Os 15 modelos crus e com preço em tudo

    @Test fun quinzeModelosCrusEComPrecoNaoEstouramEExemploBateComCalcular() {
        val cru = montar(MODELOS.map { it.id }.toSet(), ids("m"))

        // Crus: nenhuma função estoura e nenhum item tem exemplo (falta preço).
        for (item in cru.itens) {
            assertTrue(item.nome, lugaresDoPreco(cru, item.id).contains(OndeFicaOPreco.ITEM))
            assertTrue(item.nome, ondeFicaOPreco(cru, item.id).isNotEmpty())
            assertTrue(item.nome, oQuePodeTirar(cru, item.id).isNotEmpty())
            assertEquals(item.nome, "Não informado", oQueContem(item))
            linhasDasEtapas(cru, item.id)
            assertNull(item.nome, exemploDaConta(cru, item.id, SEXTA))
        }

        // Com preço em tudo (valores diferentes por sabor e por tamanho).
        val cheio = preencherPrecosDeTeste(cru)
        assertEquals(emptyList<Problema>(), conferir(cheio))

        for (item in cheio.itens) {
            val linhas = linhasDasEtapas(cheio, item.id)
            assertTrue(item.nome, linhas.all { it.alerta == null })
            assertTrue(item.nome, ondeFicaOPreco(cheio, item.id).isNotEmpty())
            assertTrue(item.nome, lugaresDoPreco(cheio, item.id).isNotEmpty())
            assertTrue(item.nome, oQuePodeTirar(cheio, item.id).isNotEmpty())
            assertEquals(item.nome, "Não informado", oQueContem(item))

            val ex = exemploDaConta(cheio, item.id, SEXTA)
            assertNotNull(item.nome, ex)
            val valorDoExemplo = lerDinheiro(ex!!.conta.substringAfterLast("R$ "))
            assertNotNull(item.nome, valorDoExemplo)

            // Confere que o valor do exemplo é exatamente o devolvido por calcular.
            val aVenda = cheio.vende(item.id)
            val escolhas = escolhasDoExemploParaConferencia(aVenda)
            val precoCalcular = (calcular(aVenda, escolhas) as ResultadoDaConta.Ok).preco
            assertEquals(item.nome, precoCalcular.unidadeCents, valorDoExemplo)
        }

        // Pizza do modelo cheio deve mostrar a média de dois sabores de preço diferente.
        val itemPizza = cheio.itens.single { it.nome == "Pizza" }
        val exPizza = exemploDaConta(cheio, itemPizza.id, SEXTA)!!
        assertTrue(exPizza.escolha, exPizza.escolha.startsWith("Exemplo: metade "))
        assertTrue(exPizza.conta, "÷ 2 = R$" in exPizza.conta)
    }

    private fun preencherPrecosDeTeste(c: CardapioDaCasa): CardapioDaCasa {
        var atual = c
        for (item in c.itens) {
            val etapas = c.etapas.filter { it.itemId == item.id }
            val tamEtapa = etapas.firstOrNull { it.tipo == TipoEtapa.TAMANHO }
            val tamanhos = tamEtapa?.let { t -> c.opcoes.filter { it.etapaId == t.id }.sortedBy { it.ordem } }.orEmpty()
            when (item.ondeFicaOPreco) {
                OndeFicaOPreco.ITEM -> atual = atual.comPreco(item.id, null, null, 2_000L)
                OndeFicaOPreco.TAMANHO -> tamanhos.forEachIndexed { idx, op ->
                    atual = atual.comPreco(item.id, op.id, null, 1_500L + idx * 500L)
                }
                OndeFicaOPreco.SABORES -> {
                    val sab = etapas.first { it.tipo == TipoEtapa.SABORES }
                    c.opcoes.filter { it.etapaId == sab.id }.sortedBy { it.ordem }.forEachIndexed { sIdx, op ->
                        tamanhos.forEachIndexed { tIdx, tam ->
                            atual = atual.comPreco(item.id, op.id, tam.id, 2_500L + tIdx * 1_500L + sIdx * 400L)
                        }
                    }
                }
            }
            for (etapa in etapas.filter { it.tipo == TipoEtapa.ESCOLHA }) {
                for (op in c.opcoes.filter { it.etapaId == etapa.id && it.precoCents == null && it.precoPorTamanho.isEmpty() }) {
                    atual = atual.comPreco(item.id, op.id, null, 300L)
                }
            }
        }
        return atual
    }

    private fun escolhasDoExemploParaConferencia(aVenda: ItemAVenda): Escolhas {
        val tamanho = aVenda.tamanho?.opcoes?.lastOrNull()
        val tamanhoId = tamanho?.id
        val porEtapa = LinkedHashMap<String, List<String>>()
        if (aVenda.tamanho != null && tamanhoId != null) porEtapa[aVenda.tamanho!!.etapa.id] = listOf(tamanhoId)
        val media = aVenda.item.ondeFicaOPreco == OndeFicaOPreco.SABORES &&
            aVenda.etapas.any { it.etapa.tipo == TipoEtapa.SABORES && it.limitePara(tamanhoId).max >= 2 }
        var pegouOpcional = false
        for (e in aVenda.etapas) {
            if (e.etapa.tipo == TipoEtapa.TAMANHO) continue
            val possiveis = e.opcoesPara(tamanhoId)
            val lim = e.limitePara(tamanhoId)
            val escolhidas = when (e.etapa.tipo) {
                TipoEtapa.TAMANHO -> emptyList()
                TipoEtapa.SABORES -> if (media) {
                    val m = possiveis.filter { !it.opcao.naoMistura }
                    val a = m.first()
                    val b = m.drop(1).firstOrNull { it.opcao.principalEm(tamanhoId) != a.opcao.principalEm(tamanhoId) } ?: m[1]
                    listOf(a, b)
                } else {
                    possiveis.take(maxOf(lim.min, 1))
                }
                TipoEtapa.ESCOLHA -> if (lim.min > 0) {
                    possiveis.take(lim.min)
                } else if (!media && !pegouOpcional) {
                    possiveis.firstOrNull { (it.opcao.acrescimoEm(tamanhoId) ?: 0L) > 0L }?.also { pegouOpcional = true }?.let(::listOf).orEmpty()
                } else {
                    emptyList()
                }
            }
            if (escolhidas.isNotEmpty()) porEtapa[e.etapa.id] = escolhidas.map { it.id }
        }
        return Escolhas(porEtapa)
    }

    // ---- 6. Montagem no rascunho

    @Test fun idDesconhecidoNasFuncoesDeMontagemDevolveOMesmoCardapio() {
        val c = pizza()
        var chamou = false
        val id: () -> String = { chamou = true; "x" }

        assertEquals(c, c.comEtapa("nao-existe", TipoEtapa.ESCOLHA, "extra", Limite(0, 2), id))
        assertEquals(c, c.comOpcao("nao-existe", "Bacon", id))
        assertEquals(c, c.etapaParaCima("nao-existe"))
        assertEquals(c, c.etapaParaBaixo("nao-existe"))
        assertEquals(c, c.comPreco("nao-existe", null, null, 1_000L))
        assertEquals(c, c.comPreco("pizza", "nao-existe", null, 1_000L))
        assertEquals(c, c.comPreco("pizza", "sab.calabresa", "nao-existe", 1_000L))
        assertEquals(c, c.comPreco("pizza", null, "tam.grande", 1_000L))
        assertEquals(c, c.comPreco("pizza", "tam.grande", "tam.broto", 1_000L))
        assertEquals(c to "", novoItem(c, "nao-existe", "Novo", id))
        assertFalse(chamou)
    }

    @Test fun comEtapaRespeitaOrdemTamanhoUnicoESaboresUnicos() {
        val gerador = ids("e")
        val comTam = hamburguer().comEtapa("xis", TipoEtapa.TAMANHO, "tamanho", Limite(0, 3), gerador)
        val tam = comTam.etapas.single { it.tipo == TipoEtapa.TAMANHO }
        assertEquals(Limite(1, 1), tam.limite)
        assertEquals(3, tam.ordem)
        semReferenciaQuebrada(comTam, "comEtapa tamanho")

        // Não cria segundo TAMANHO nem segundo SABORES.
        var chamou = false
        assertEquals(comTam, comTam.comEtapa("xis", TipoEtapa.TAMANHO, "outro tamanho", Limite(1, 1)) { chamou = true; "x" })
        assertFalse(chamou)

        val comSab = comTam.comEtapa("xis", TipoEtapa.SABORES, "sabores", Limite(1, 2), gerador)
        semReferenciaQuebrada(comSab, "comEtapa sabores")
        assertEquals(comSab, comSab.comEtapa("xis", TipoEtapa.SABORES, "outros", Limite(1, 2)) { chamou = true; "x" })
        assertFalse(chamou)

        // Permite novas etapas de ESCOLHA no fim da ordem.
        val comExtra = comSab.comEtapa("xis", TipoEtapa.ESCOLHA, "molho", Limite(0, 2), gerador)
        assertEquals(5, comExtra.etapas.last().ordem)
        assertEquals(emptyList<Problema>(), conferir(comExtra))
    }

    @Test fun comOpcaoReaproveitaDaListaNaoRepeteENasceSemPreco() {
        val gerador = ids("o")
        // Cria opção nova na lista e nasce com precoCents = null.
        val comNova = hamburguer().comOpcao("adi", "  Cebola crispy  ", gerador)
        val novaDaCasa = comNova.lista.single { it.nome == "Cebola crispy" }
        val novaNaEtapa = comNova.opcoes.single { it.opcaoDaCasaId == novaDaCasa.id }
        assertNull(novaNaEtapa.precoCents)
        assertEquals(1, novaNaEtapa.ordem)
        assertEquals(emptyList<Problema>(), conferir(comNova))

        // Não repete na mesma etapa (ignorando maiúscula e espaço).
        var chamou = false
        assertEquals(comNova, comNova.comOpcao("adi", "  BACON  ") { chamou = true; "x" })
        assertEquals(comNova, comNova.comOpcao("adi", "cebola crispy") { chamou = true; "x" })
        assertFalse(chamou)

        // Reaproveita opção que já existe na lista da casa em outra etapa.
        val listaAntes = comNova.lista.size
        val reaproveitada = comNova.comOpcao("beb", "  bacon  ", gerador)
        assertEquals(listaAntes, reaproveitada.lista.size)
        assertTrue(reaproveitada.opcoes.any { it.etapaId == "beb" && it.opcaoDaCasaId == "bacon" && it.precoCents == null })
        assertEquals(emptyList<Problema>(), conferir(reaproveitada))
    }

    @Test fun etapaParaCimaEParaBaixoTrocamOrdemEMantemTamanhoPrimeiro() {
        val base = marmita()
        // Tamanho não desce e a primeira etapa após o Tamanho não sobe.
        assertEquals(base, base.etapaParaBaixo("tam"))
        assertEquals(base, base.etapaParaCima("tam"))
        assertEquals(base, base.etapaParaCima("mis"))
        assertEquals(base, base.etapaParaBaixo("aco"))

        // Sobe acompanhamentos e volta para baixo.
        val subiu = base.etapaParaCima("aco")
        assertEquals(listOf("tam", "aco", "mis"), linhasDasEtapas(subiu, "marmita").map { it.etapaId })
        assertEquals(emptyList<Problema>(), conferir(subiu))

        val desceu = subiu.etapaParaBaixo("aco")
        assertEquals(listOf("tam", "mis", "aco"), linhasDasEtapas(desceu, "marmita").map { it.etapaId })
        assertEquals(emptyList<Problema>(), conferir(desceu))

        // Mesmo com ordens empatadas em 0, trocar funciona.
        val empatadas = hamburguer().etapa("adi") { it.copy(ordem = 0) }.etapa("beb") { it.copy(ordem = 0) }
        val trocada = empatadas.etapaParaCima("beb")
        assertEquals(listOf("beb", "adi"), linhasDasEtapas(trocada, "xis").map { it.etapaId })
        assertEquals(emptyList<Problema>(), conferir(trocada))
    }

    @Test fun comPrecoGravaEApagaNoItemNaOpcaoENoTamanho() {
        // No item.
        val itemAlterado = hamburguer().comPreco("xis", null, null, 2_900L)
        assertEquals(2_900L, itemAlterado.itens.single().precoCents)
        assertEquals(emptyList<Problema>(), conferir(itemAlterado))
        val itemApagado = itemAlterado.comPreco("xis", null, null, null)
        assertNull(itemApagado.itens.single().precoCents)
        assertEquals(emptyList<Problema>(), conferir(itemApagado))

        // Na opção (tamanho e escolha).
        val tamAlterado = marmita().comPreco("marmita", "tam.p", null, 1_950L)
        assertEquals(1_950L, tamAlterado.opcoes.first { it.id == "tam.p" }.precoCents)
        assertEquals(emptyList<Problema>(), conferir(tamAlterado))
        val tamApagado = tamAlterado.comPreco("marmita", "tam.p", null, null)
        assertNull(tamApagado.opcoes.first { it.id == "tam.p" }.precoCents)
        semReferenciaQuebrada(tamApagado, "tamanho apagado")

        // Na opção por tamanho (sabores e borda).
        val saborAlterado = pizza().comPreco("pizza", "sab.calabresa", "tam.grande", 5_100L)
        assertEquals(5_100L, saborAlterado.opcoes.first { it.id == "sab.calabresa" }.precoPorTamanho["tam.grande"])
        assertEquals(emptyList<Problema>(), conferir(saborAlterado))
        val saborApagado = saborAlterado.comPreco("pizza", "sab.calabresa", "tam.grande", null)
        assertNull(saborApagado.opcoes.first { it.id == "sab.calabresa" }.precoPorTamanho["tam.grande"])
        assertEquals(2_800L, saborApagado.opcoes.first { it.id == "sab.calabresa" }.precoPorTamanho["tam.broto"])
        semReferenciaQuebrada(saborApagado, "sabor apagado no tamanho")

        // Opção ou tamanho de outro item não mexe em nada.
        val dois = marmita().juntar(montar(setOf("pizza"), ids("p")))
        val pizzaId = dois.itens.single { it.nome == "Pizza" }.id
        val saborId = dois.opcoes.first { o -> dois.etapas.first { it.id == o.etapaId }.tipo == TipoEtapa.SABORES }.id
        assertEquals(dois, dois.comPreco("marmita", saborId, null, 1_000L))
        assertEquals(dois, dois.comPreco(pizzaId, saborId, "tam.g", 1_000L))
    }

    @Test fun novoItemCriaNoFimDaCategoriaEFluxoCompletoFicaValido() {
        val gerador = ids("i")
        val (comNovo, id) = esfirras().let { novoItem(it, "cat", "Calabresa", gerador) }
        val criado = comNovo.itens.single { it.id == id }
        assertEquals("Calabresa", criado.nome)
        assertEquals(OndeFicaOPreco.ITEM, criado.ondeFicaOPreco)
        assertNull(criado.precoCents)
        assertEquals(1, criado.ordem)
        assertTrue(comNovo.etapas.none { it.itemId == id })
        assertEquals(emptyList<Problema>(), conferir(comNovo))

        // Monta um item completo do zero usando só as funções de rascunho.
        val (base, itemId) = novoItem(hamburguer(), "cat", "Combo", gerador)
        val montado = base
            .comEtapa(itemId, TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), gerador)
            .let { c ->
                val tamEtapa = c.etapas.last().id
                c.comOpcao(tamEtapa, "Médio", gerador)
                    .comOpcao(tamEtapa, "Grande", gerador)
                    .precoEm(itemId, OndeFicaOPreco.TAMANHO)
            }
            .let { c ->
                val tamOps = c.opcoes.filter { it.etapaId == c.etapas.last().id }
                c.comPreco(itemId, tamOps[0].id, null, 2_000L)
                    .comPreco(itemId, tamOps[1].id, null, 2_800L)
            }
        assertEquals(emptyList<Problema>(), conferir(montado))
        assertEquals(
            ExemploDaConta("Exemplo: combo grande", "R$ 28,00"),
            exemploDaConta(montado, itemId, SEXTA),
        )
    }

    // ---- 7. Mensagens de validação

    @Test fun mensagemDoProblemaCobreTodosOsDefeitosComFrasesClaras() {
        for (defeito in Defeito.entries) {
            val comOnde = mensagemDoProblema(Problema(defeito, "Pizza"))
            val semOnde = mensagemDoProblema(Problema(defeito, ""))
            assertTrue("com onde: $defeito", comOnde.isNotBlank())
            assertTrue("sem onde: $defeito", semOnde.isNotBlank())
        }

        assertEquals(
            "O preço está em dois lugares em Pizza. Escolha um só.",
            mensagemDoProblema(Problema(Defeito.PRECO_EM_DOIS_LUGARES, "Pizza")),
        )
        assertTrue(mensagemDoProblema(Problema(Defeito.NOME_INVALIDO, "")).startsWith("Coloque um nome"))

        // Confere com defeitos reais gerados por conferir().
        val problemas = conferir(pizza().item("pizza") { it.copy(precoCents = 4_000) })
        assertEquals(listOf("O preço está em dois lugares em Pizza. Escolha um só."), problemas.map(::mensagemDoProblema))
    }

    @Test fun exemploUsaDataPassadaSemDependerDoRelogio() {
        val quarta = LocalDate.parse("2026-12-23")
        val feijoada = marmita().item("marmita") { it.copy(dias = Dias(setOf(3))) }
        assertNotNull(exemploDaConta(feijoada, "marmita", quarta))
        assertNotNull(exemploDaConta(feijoada, "marmita", quarta.plusDays(1)))
    }

    @Test fun itemFixoAZeroDizFaltaColocarEnquantoAdicionalAZeroSegueSemAlerta() {
        val xisZero = hamburguer().item("xis") { it.copy(precoCents = 0L) }
        assertEquals("No item, falta colocar", ondeFicaOPreco(xisZero, "xis"))
        assertNull(exemploDaConta(xisZero, "xis", SEXTA))

        val baconGratis = hamburguer().opcao("adi.bacon") { it.copy(precoCents = 0L) }
        assertEquals("No item, R$ 25,00", ondeFicaOPreco(baconGratis, "xis"))
        assertNull(linhasDasEtapas(baconGratis, "xis").first { it.etapaId == "adi" }.alerta)
        assertNotNull(exemploDaConta(baconGratis, "xis", SEXTA))
    }
}

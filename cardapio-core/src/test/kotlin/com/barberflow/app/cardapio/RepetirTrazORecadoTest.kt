package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Repetir o último" traz a observação do pedido passado inteira, à vista no resumo. Quem não leu o resumo não pode perder a alergia. */
class RepetirTrazORecadoTest {
    private val aviso = "Trouxe também a observação do último pedido. Se mudou, mande *2* para completar ou apagar."
    private val mantive = "Mantive a observação que você já tinha escrito. Se mudou, mande *2* para completar ou apagar."
    private val cortou = "Trouxe também a observação do último pedido, mas não coube tudo. Confira e, se faltar algo, mande *2* para apagar e escrever de novo."
    private val camarao = "sou alérgica a camarão, tocar no 12"
    /** O robô não reconhece esta como saúde, e é por isso que a observação vem inteira. */
    private val naoReconhecida = "Tenho lúpus, nada de verdura crua pra mim"
    private val linhas = marmitaPronta().p.montagem.carrinho
    private val ateOResumo = arrayOf("Entregar", "Centro", "Rua das Flores, 120, portão azul", "Está certo", "Pix")

    private fun repetido(recado: String, agora: String = "") = Fechando(marmita()).also { it.p = Pedido(observacao = agora) }.repete(linhas, recado = recado)
    private fun noResumoCom(recado: String, agora: String = "") = repetido(recado, agora).faz(*ateOResumo).also { assertEquals(Parte.RESUMO, it.parte) }

    @Test fun oRecadoVemInteiroComOAvisoEmCimaEVaiParaACasa() {
        assertFalse("esta o robô não reconhece", ALERGIA_DITA.containsMatchIn(nomeSimples(naoReconhecida)) || falaDeRestricao(nomeSimples(naoReconhecida)))
        for (recado in listOf(camarao, naoReconhecida, "É aniversário hoje", "sem talher; tenho alergia; amendoim $ALERGIA_INCOMPLETA")) {
            val c = noResumoCom(recado)
            assertTrue(c.texto, c.texto.startsWith("$aviso\n\n📋 *Confira seu pedido*")); assertTrue(c.texto, "\nObservação: ${limpo(recado)}\n" in c.texto)
            assertEquals("o número é o da opção", "Escrever uma observação", c.opcoes[aviso.substringAfter("mande *").substringBefore('*').toInt() - 1])
            assertEquals("o aviso não segura o 1", recado, c.diz("1").fechado.observacao)
        }
    }

    @Test fun ultimoPedidoSemObservacaoNaoMudaNada() {
        for (vazio in listOf("", "  ")) assertEquals(noResumo().texto, noResumoCom(vazio).texto)
    }

    /** O carrinho largado sai, e o que ele escreveu nesta conversa fica, reconheça o robô a alergia ou não. */
    @Test fun semObservacaoNoUltimoADeAgoraFicaComOAvisoDela() {
        for (recado in listOf(naoReconhecida, "sem talher", camarao, "tenho alergia; amendoim $ALERGIA_INCOMPLETA")) for (vazio in listOf("", "  ")) {
            val c = noResumoCom(vazio, recado)
            assertTrue(c.texto, c.texto.startsWith("$mantive\n\n📋 *Confira seu pedido*")); assertTrue(c.texto, "\nObservação: ${limpo(recado)}\n" in c.texto)
            assertEquals("o número é o da opção", "Escrever uma observação", c.opcoes[mantive.substringAfter("mande *").substringBefore('*').toInt() - 1])
            assertEquals("o aviso não segura o 1", recado, c.diz("1").fechado.observacao)
        }
        // Some pela mesma regra do outro.
        val apagou = noResumoCom("", naoReconhecida).diz("2").diz("1"); assertEquals(noResumo().texto, apagou.texto)
        val somou = noResumoCom("", naoReconhecida).diz("2").diz("sem cebola"); assertEquals("$naoReconhecida; sem cebola", somou.p.observacao); assertFalse(somou.texto, mantive in somou.texto)
        assertTrue(mantive in noResumoCom("", naoReconhecida).diz("2").diz("voltar").texto); assertTrue(mantive in noResumoCom("", naoReconhecida).faz("Mudar entrega ou", "Pagamento", "Cartão").texto)
    }

    @Test fun repetirDeNovoNaoTrocaUmAvisoPeloOutro() {
        val dela = noResumoCom("", naoReconhecida).repete(linhas).faz(*ateOResumo); assertEquals(naoReconhecida, dela.p.observacao); assertTrue(dela.texto, dela.texto.startsWith(mantive))
        // Veio do último, e o último já não a tem: continua sendo a que veio de lá.
        val doUltimo = noResumoCom(camarao).repete(linhas).faz(*ateOResumo); assertEquals(camarao, doUltimo.p.observacao); assertTrue(doUltimo.texto, doUltimo.texto.startsWith(aviso))
        val asDuas = noResumoCom("", naoReconhecida).repete(linhas, recado = camarao).faz(*ateOResumo); assertEquals("$naoReconhecida; $camarao", asDuas.p.observacao); assertTrue(asDuas.texto, asDuas.texto.startsWith(aviso))
    }

    /** O aviso manda completar: 190 letras sem palavra de saúde não podem responder "Ficou longo demais" a "sem cebola". */
    @Test fun oRecadoTrazidoPodeSerCompletadoAte600Letras() {
        val longo = "$naoReconhecida, ".padEnd(190, 'x')
        for (c in listOf(noResumoCom(longo), noResumoCom("", longo))) {
            c.diz("2").diz("sem cebola"); assertEquals("$longo; sem cebola", c.p.observacao); assertEquals(Parte.RESUMO, c.parte); assertTrue(c.texto, "\nObservação: $longo; sem cebola\n" in c.texto)
            // Completar não tira o espaço que o recado do último pedido tinha: continua cabendo até 600.
            c.diz("2").diz("mandar talher"); assertEquals("$longo; sem cebola; mandar talher", c.p.observacao)
            c.diz("2").diz("y".repeat(200)); c.diz("2").diz("z".repeat(200)); assertTrue(c.avisos, "cabem mais ${600 - c.p.observacao.length - 2} letras" in c.avisos)
            assertEquals("o que não coube não apaga nada", "$longo; sem cebola; mandar talher; ${"y".repeat(200)}", c.p.observacao)
        }
        val deUmaVez = noResumoCom(longo).diz("2").diz("y".repeat(409)); assertTrue(deUmaVez.avisos, "cabem mais 408 letras" in deUmaVez.avisos); assertEquals(longo, deUmaVez.p.observacao); assertEquals(600, deUmaVez.diz("y".repeat(408)).p.observacao.length)
        val digitado = noResumo().diz("2").diz(longo).diz("2").diz("w".repeat(209)); assertTrue("sem Repetir, o limite é o de sempre", "cabem mais 208 letras" in digitado.avisos)
        val comTroco = repetido(longo).faz(*ateOResumo.dropLast(1).toTypedArray(), "Dinheiro, sem").diz("2").diz("sem cebola, troco para 100")
        assertEquals("$longo; sem cebola" to 10_000L, comTroco.p.observacao to comTroco.p.trocoCents)
    }

    @Test fun quandoAJuncaoCortaOAvisoDizQueNaoCoubeTudo() {
        val antigo = "tenho alergia a amendoim; " + (1..25).joinToString("; ") { "recado bem antigo $it" }
        val c = noResumoCom(antigo, (1..12).joinToString("; ") { "recado de agora $it" })
        assertTrue(c.p.observacao, c.p.observacao.length <= MAX_SAUDE && c.p.observacao.endsWith(ALERGIA_INCOMPLETA)); assertTrue(c.texto, c.texto.startsWith("$cortou\n\n📋 *Confira seu pedido*"))
        assertEquals("o número é o da opção", "Escrever uma observação", c.opcoes[cortou.substringAfter("mande *").substringBefore('*').toInt() - 1])
        val obs = c.p.observacao; c.repete(linhas, recado = antigo).faz(*ateOResumo); assertTrue("repetir de novo ainda diz que faltou: ${c.texto}", c.texto.startsWith(cortou))
        assertEquals("e não muda o recado", obs, c.p.observacao); assertEquals("o aviso não segura o 1", obs, c.diz("1").fechado.observacao)
        // O antigo já marcado como cortado não passa na frente do que ele escreveu agora.
        for (marcado in listOf(obs, "tenho alergia; camarão; leite; " + "portão azul ".repeat(43).trim() + " $ALERGIA_INCOMPLETA")) {
            val deAgora = (1..8).map { "novo recado de agora $it" }; val nova = noResumoCom(marcado, deAgora.joinToString("; "))
            assertTrue("${marcado.length}", marcado.length <= MAX_SAUDE); assertTrue(nova.texto, nova.texto.startsWith(cortou)); assertTrue("${nova.p.observacao.length}", nova.p.observacao.length <= MAX_SAUDE)
            for (r in deAgora + marcado.split("; ").first()) assertTrue("$r: ${nova.p.observacao}", r in nova.p.observacao)
            assertEquals(nova.p.observacao, 2, nova.p.observacao.split(ALERGIA_INCOMPLETA).size); assertFalse(nova.p.observacao, ";;" in nova.p.observacao)
        }
        // Já veio cortado do pedido passado, e agora coube: nada se perdeu desta vez.
        assertTrue(noResumoCom("tenho alergia; amendoim $ALERGIA_INCOMPLETA", "sem talher").texto.startsWith(aviso))
    }

    /** Depois do corte a observação está cheia: o caminho que o aviso ensina tem de chegar ao fim. */
    @Test fun depoisDoCorteOAvisoEnsinaUmCaminhoQueFunciona() {
        val antigo = "tenho alergia a amendoim; " + (1..25).joinToString("; ") { "recado bem antigo $it" }; val nova = "tenho alergia a amendoim e a camarão; sem talher"
        val c = noResumoCom(antigo, (1..12).joinToString("; ") { "recado de agora $it" }); assertTrue(c.texto, c.texto.startsWith("$cortou\n\n")); val cheia = c.p.observacao
        c.diz("2").diz(nova); assertTrue("acrescentar não cabe: ${c.avisos}", TelasDoFechamento.pedacoNaoCoube(0) in c.avisos); assertEquals(cheia, c.p.observacao)
        assertTrue(c.texto, "Para apagar, mande 1." in c.texto); c.diz("1"); assertEquals(Parte.RESUMO, c.parte); assertEquals("", c.p.observacao)
        c.diz("2").diz(nova); assertEquals(Parte.RESUMO, c.parte); assertEquals(nova, c.p.observacao)
        assertTrue(c.texto, "\nObservação: $nova\n" in c.texto); assertFalse(c.texto, "não coube tudo" in c.texto); assertEquals(nova, c.diz("1").fechado.observacao)
    }

    /** O envio corta em 4.000 letras: o que sobra para as linhas é o que o aviso, o endereço e a observação deixam. */
    @Test fun oPiorResumoCabeComTotalObservacaoInteiraEConfirmar() {
        fun casa(quantos: Int, letras: Int) = CardapioDaCasa(
            listOf(Cardapio("c", "Pratos")), listOf(Categoria("cat", "c", "Pratos")),
            (1..quantos).map { Item("i$it", "cat", "Prato especial da casa número $it ".padEnd(80, 'a' + it % 20), precoCents = 3_000L + it, ordem = it, retiraveis = listOf(CEBOLA)) },
            (1..quantos).map { Etapa("e$it", "i$it", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(5, 5)) },
            (1..quantos).flatMap { i -> (1..5).map { OpcaoDaEtapa("e$i.o$it", "e$i", "o$i-$it", 0L, ordem = it) } },
            (1..quantos).flatMap { i -> (1..5).map { OpcaoDaCasa("o$i-$it", "Escolha $it do prato $i ".padEnd(letras, 'b' + it)) } },
        )
        val obs = "$naoReconhecida; ".padEnd(MAX_SAUDE, 'o'); val rua = "Rua das Flores, 120, ".padEnd(MAX_TEXTO, 'r')
        for ((quantos, letras) in listOf(15 to 55, MAX_LINHAS to 55, 9 to 60, MAX_LINHAS to 20)) {
            val casa = casa(quantos, letras)
            val muitas = (1..quantos).map { i -> montarLinha(casa.vende("i$i"), "c", Escolhas(mapOf("e$i" to (1..5).map { "e$i.o$it" }), setOf("item/cebola")), quantidade = QUANTIDADE_MAXIMA)!! }
            val trouxe = Fechando(casa).repete(muitas, recado = obs); val manteve = Fechando(casa).also { it.p = Pedido(observacao = obs) }.repete(muitas)
            val digitou = Fechando(casa).repete(muitas).also { it.p = it.p.copy(observacao = obs) }
            for ((c, topo) in listOf(trouxe to aviso, manteve to mantive, digitou to "📋 *Confira seu pedido*")) {
                c.faz("Entregar", "Centro", rua, "Está certo", "Pix"); assertEquals(Parte.RESUMO, c.parte)
                val cheios = c.falar.fala.copy(avisos = (1..12).map { "Prato especial $it mudou de R$ 22,00 para R$ 25,00 agora, e este aviso é bem comprido." })
                for (t in listOf(c.texto, texto(cheios))) {
                    val onde = "$quantos linhas de $letras, ${t.length}: $t"
                    assertTrue(onde, t.length <= MAX_MENSAGEM); assertTrue(onde, topo in t); assertTrue(onde, "\nObservação: $obs\n" in t)
                    assertTrue(onde, "\n*Total: " in t); assertTrue(onde, "\n*1*  ✅ Confirmar pedido\n" in t); assertTrue(onde, t.endsWith("\n*0*  Menu principal")); assertTrue(onde, rua in t)
                    assertEquals(onde, quantos, t.lines().count { it.startsWith("*${QUANTIDADE_MAXIMA}x Prato especial") })
                }
                if (quantos == 15) assertEquals("o SEM vem antes do corte", quantos, c.texto.lines().count { "SEM cebola" in it })
            }
        }
    }

    @Test fun mexerNoRecadoTiraOAvisoDeVez() {
        val apagou = noResumoCom(camarao).diz("2"); assertTrue(apagou.texto, "Para apagar, mande 1." in apagou.texto)
        apagou.diz("1"); assertEquals(Parte.RESUMO, apagou.parte); assertEquals(noResumo().texto, apagou.texto)
        // Escrever de novo a mesma coisa é recado dele, e não trazido.
        apagou.faz("Escrever").diz(camarao); assertEquals(camarao, apagou.p.observacao); assertFalse(apagou.texto, aviso in apagou.texto)
        for (escrito in listOf("sem cebola", camarao)) {
            val c = noResumoCom(camarao).diz("2").diz(escrito)
            assertTrue(c.p.observacao, camarao in c.p.observacao && escrito in c.p.observacao); assertFalse(c.texto, aviso in c.texto)
            c.faz("Mudar entrega ou", "Pagamento", "Cartão"); assertEquals(Parte.RESUMO, c.parte); assertFalse("voltou ao resumo", aviso in c.texto)
        }
        // Só olhou, ou mudou outra coisa: o recado continua sendo o trazido.
        assertTrue(aviso in noResumoCom(camarao).diz("2").diz("voltar").texto); assertTrue(aviso in noResumoCom(camarao).faz("Mudar entrega ou", "Pagamento", "Cartão").texto)
        assertTrue(aviso in noResumoCom(camarao).deNovo().texto)
    }

    @Test fun recadoDestaConversaEOAntigoSomamSemRepetir() {
        for ((agora, antigo, junto) in listOf(
            Triple("não posso glúten", camarao, "não posso glúten; $camarao"),
            Triple("tocar a campainha", naoReconhecida, "tocar a campainha; $naoReconhecida"),
            Triple("Sou alérgica a camarão!", "sou alérgica a camarão; sem talher", "Sou alérgica a camarão!; sem talher"),
            Triple("tenho alergia $ALERGIA_INCOMPLETA", "sem talher", "tenho alergia; sem talher $ALERGIA_INCOMPLETA"),
            Triple("tenho alergia", "tenho alergia $ALERGIA_INCOMPLETA", "tenho alergia $ALERGIA_INCOMPLETA"),
        )) {
            val c = noResumoCom(antigo, agora); assertEquals(junto, c.p.observacao); assertTrue(c.texto, c.texto.startsWith(aviso))
            c.repete(linhas, recado = antigo); assertEquals("repetir de novo não dobra", junto, c.p.observacao)
        }
        // O que ele escreveu depois de repetir já está à vista, e não veio de outro lugar.
        val igual = noResumoCom(camarao, camarao); assertEquals(camarao, igual.p.observacao); assertFalse("nada veio do último", aviso in igual.texto)
    }

    @Test fun noLimiteOQueFalaDeSaudeEDeAgoraFicaEOCorteEMarcado() {
        val agora = "sou alérgica a camarão. " + "tocar a campainha ".repeat(9).trim()
        val antigo = "portão azul ".repeat(25).trim() + "; tenho alergia a amendoim; " + "deixar na portaria ".repeat(14).trim()
        assertTrue("${antigo.length}", antigo.length <= MAX_SAUDE && agora.length + antigo.length > MAX_SAUDE)
        val obs = noResumoCom(antigo, agora).p.observacao
        assertTrue("${obs.length}", obs.length <= MAX_SAUDE); assertTrue(obs, obs.endsWith(ALERGIA_INCOMPLETA))
        assertTrue(obs, obs.startsWith("sou alérgica a camarão.")); assertTrue(obs, "tenho alergia a amendoim" in obs)
        assertTrue("o de agora vem antes do comum antigo: $obs", obs.indexOf("tocar a campainha") in 0 until obs.indexOf("portão azul"))
        // Já cortado, com outro recado de agora: continua no limite, com uma marca só.
        val cheio = noResumoCom("tenho alergia a leite " + "a".repeat(500) + " $ALERGIA_INCOMPLETA", "não posso ovo; " + "b".repeat(150)).p.observacao
        assertTrue(cheio, cheio.length <= MAX_SAUDE && cheio.startsWith("não posso ovo") && "tenho alergia a leite" in cheio); assertEquals(cheio, 2, cheio.split(ALERGIA_INCOMPLETA).size)
    }

    @Test fun comItemQueMudouOCarrinhoVemAntesEORecadoEspera() {
        val c = Fechando(marmita().opcao("tam.m") { it.copy(precoCents = 2_500) }).repete(linhas, listOf("Pastel"), camarao)
        assertEquals(Tela.CARRINHO, c.p.montagem.tela); assertFalse("o aviso é do resumo", aviso in c.texto); assertEquals(camarao, c.p.observacao)
        c.faz("Finalizar", *ateOResumo); assertTrue(c.texto, c.texto.startsWith(aviso)); assertEquals(camarao, c.diz("1").fechado.observacao)
        val nada = Fechando(marmita()).repete(emptyList(), listOf("Pastel"), camarao)
        assertEquals("nada foi repetido", "" to Tela.ITENS, nada.p.observacao to nada.p.montagem.tela)
    }

    @Test fun oRecadoAtravessaAPerguntaNoMeioESomeSeEleDesiste() {
        val chope = marmitaPronta(marmita().comBebidas()).faz("Pedir mais", "Bebidas", "Cerveja", "Tenho 18", "1").p.montagem.carrinho
        val c = marmitaPronta(marmita().comBebidas()).also { it.p = it.p.copy(observacao = "não posso ovo") }.repete(chope, recado = camarao)
        assertEquals(Tela.IDADE, c.p.montagem.tela); assertEquals("ainda não trocou de pedido", "não posso ovo", c.p.observacao)
        val desistiu = c.p; c.diz("1").faz(*ateOResumo)
        assertEquals("não posso ovo; $camarao", c.p.observacao); assertTrue(c.texto, c.texto.startsWith(aviso))
        c.p = desistiu; c.diz("0"); assertEquals("não posso ovo", c.p.observacao)
        c.comeca().faz("Ver carrinho", "Finalizar", *ateOResumo); assertFalse(c.texto, aviso in c.texto); assertFalse(c.texto, "camarão" in c.texto)
    }

    /** O lembrete da frase sai quando a mensagem enche; este aviso não: é por ele que o cliente sabe que há recado antigo. */
    @Test fun oAvisoFicaNoPedidoGrandeEJuntoDaFraseDoComeco() {
        val c = noResumoCom("tenho alergia a leite " + "a".repeat(570))
        c.p = c.p.copy(fraseDoComeco = "2 marmitas sem cebola", montagem = c.p.montagem.copy(carrinho = List(MAX_LINHAS) { linhas.single().copy(quantidade = it + 1) }))
        c.deNovo(); val t = texto(c.falar.fala.copy(avisos = (1..12).map { "Marmita executiva especial $it mudou de R$ 22,00 para R$ 25,00 agora." }, corpo = c.falar.fala.corpo + "c".repeat(MAX_MENSAGEM - c.texto.length)))
        assertTrue("${t.length}", t.length <= MAX_MENSAGEM); assertTrue(t, aviso in t); assertFalse(t, "Você escreveu no começo" in t); assertTrue(t, "*Total" in t)
        val curto = noResumoCom(camarao); curto.p = curto.p.copy(fraseDoComeco = "2 marmitas sem cebola"); curto.deNovo()
        assertTrue(curto.texto, curto.texto.startsWith("$aviso\n\n📋 *Confira seu pedido*\n\nVocê escreveu no começo: "))
    }

    /** O "já paguei" do pedido passado não é deste, e a mesma frase não entra duas vezes. */
    @Test fun aMarcaDoPagamentoDoPedidoPassadoDizQueEraDoOutro() {
        val antigo = "sem cebola e já paguei (pagamento: a casa confere)"; val era = "sem cebola e já paguei (pagamento: era do outro pedido)"
        assertEquals(era, repetido(antigo).p.observacao); assertEquals("repetir de novo não dobra", era, repetido(antigo).repete(linhas, recado = antigo).p.observacao)
        assertEquals("a de agora fica", antigo, repetido(antigo, agora = antigo).p.observacao)
    }
    /** Recado comprido é cortado, e a marca do dinheiro nunca é o que fica de fora. */
    @Test fun oCorteNaoLevaAMarcaDoPagamento() {
        val marca = "(pagamento: a casa confere)"; val alergia = "tenho alergia a " + (1..80).joinToString(", ") { "fruta$it" }
        for (p in listOf(comAlergia(Pedido(observacao = "sem cebola e já paguei $marca"), alergia, { "alergia" in it }), comAlergia(Pedido(observacao = "bem passado"), "$alergia, já paguei $marca", { "alergia" in it }))) {
            val obs = p.first.observacao; assertTrue(obs, marca in obs && obs.length <= MAX_SAUDE && obs.endsWith(ALERGIA_INCOMPLETA) && "fruta1," in obs); assertEquals(obs, 1, Regex(Regex.escape(marca)).findAll(obs).count())
        }
    }

    /** A marca conta no tamanho, mas não esconde que faltou alergia. */
    @Test fun alergiaCortadaPelaMarcaEAvisadaComoAlergia() {
        val marca = "(pagamento: a casa confere)"; val dita = "tenho alergia a " + "a".repeat(539)
        val (p, corte) = comAlergia(Pedido(observacao = "x".repeat(200) + " $marca"), dita, { "alergia" in it })
        assertFalse(p.observacao, dita in p.observacao); assertEquals(Corte.ALERGIA, corte)
    }
}

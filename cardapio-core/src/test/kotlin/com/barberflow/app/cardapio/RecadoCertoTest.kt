package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** O recado da observação chega certo: o que é ordem vira ordem, e o que é recado não se perde. */
class RecadoCertoTest {
    private fun escrevendo() = noResumo().faz("Escrever")
    private fun Fechando.recado(vararg falas: String): Fechando { for (f in falas) faz("Escrever").diz(f); return this }

    // ---- "Vou buscar" na observação

    @Test fun vouBuscarNaObservacaoTrocaParaRetirada() {
        for (fala in listOf("vou buscar", "Vou retirar", "retirar", "vou buscar ai!")) {
            val c = noResumo().recado("sem talher").faz("Escrever").diz(fala)
            assertEquals(fala, Recebimento.RETIRADA, c.p.recebimento); assertEquals(fala, Parte.RESUMO, c.parte)
            assertEquals(fala, "sem talher", c.p.observacao); assertNull(fala, c.p.endereco)
            val f = c.diz("1").fechado
            assertEquals(fala, 0L to 2_200L, f.taxaCents to f.totalCents); assertEquals(fala, "sem talher", f.observacao)
        }
    }

    @Test fun vouBuscarComOutraCoisaERecado() {
        for (fala in listOf("vou buscar meu filho, deixa na portaria", "deixa na portaria que eu vou buscar", "vou buscar as 2 cocas na esquina")) {
            val c = escrevendo().diz(fala)
            assertEquals(fala, Recebimento.ENTREGA, c.p.recebimento); assertEquals(fala, fala, c.p.observacao)
        }
    }

    @Test fun casaSemRetiradaExplicaENaoGrava() {
        val c = marmitaPronta().casa { it.copy(retirada = null) }.faz("Finalizar", "Centro", "Rua das Flores, 120", "Está certo", "Pix", "Escrever").diz("vou buscar")
        assertEquals(Parte.OBSERVACAO, c.parte); assertEquals("", c.p.observacao); assertFalse(c.falar.entendeu)
        assertTrue(c.avisos, TextosDaCasa.SEM_RETIRADA in c.avisos)
    }

    // ---- O segundo recado soma

    @Test fun segundoRecadoSoma() {
        val c = noResumo().recado("sem cebola", "manda talher")
        assertEquals("sem cebola; manda talher", c.p.observacao)
        assertTrue(c.texto, "Observação: sem cebola; manda talher" in c.texto)
        assertEquals("repetido não entra duas vezes", "sem cebola; manda talher", c.recado("Sem cebola!", "manda talher").p.observacao)
        assertEquals("sem cebola; manda talher", c.diz("1").fechado.observacao)
    }

    @Test fun aTelaMostraORecadoDeAgora() {
        assertEquals("📝 *Escreva sua observação.*\n\nEla não muda o preço. Mudou de ideia? Mande *voltar*.", escrevendo().texto)
        val c = noResumo().recado("sem cebola").faz("Escrever")
        assertEquals(
            "📝 *Escreva sua observação.*\n\nEla não muda o preço. Mudou de ideia? Mande *voltar*.\nRecado de agora: \"sem cebola\". O que você escrever entra junto. Para apagar, mande 1.",
            c.texto,
        )
        assertEquals("", c.diz("1").p.observacao)
    }

    @Test fun passouDoLimiteMantemOAnterior() {
        val c = noResumo().recado("a".repeat(323)).faz("Escrever").diz("b".repeat(80))
        assertEquals(Parte.OBSERVACAO, c.parte); assertFalse(c.falar.entendeu); assertEquals("a".repeat(323), c.p.observacao)
        assertEquals("Esse pedaço não coube. O que você já escreveu continua guardado, e cabem mais 75 letras.", c.avisos)
        assertEquals("a".repeat(323) + "; " + "b".repeat(75), c.diz("b".repeat(75)).p.observacao)
    }

    // ---- A lista da firma em duas partes

    private val nomes = listOf("João: frango", "Maria: bife sem cebola", "Pedro: frango, sem feijão", "Ana: bife", "Carlos: peixe", "Bia: frango sem salada", "Léo: bife bem passado", "Rita: frango", "Davi: peixe sem arroz", "Lia: bife", "Caio: frango", "Nina: peixe com limão")

    @Test fun dozeNomesEntramDeUmaVezEEmDuasPartes() {
        val deUmaVez = noResumo().recado(nomes.joinToString("\n")); assertEquals(Parte.RESUMO, deUmaVez.parte); assertEquals(nomes.joinToString("; "), deUmaVez.p.observacao)
        assertTrue("a lista passa de 200", deUmaVez.p.observacao.length > 200)
        val emDuas = noResumo().recado(nomes.take(6).joinToString("\n"), nomes.drop(6).joinToString("\n")); assertEquals(nomes.joinToString("; "), emDuas.p.observacao); assertEquals("", emDuas.avisos)
    }

    /** O número dito é promessa: com ele cabe, e com uma letra a mais não. */
    @Test fun oNumeroDeLetrasQueCabemEExato() {
        for (tem in listOf(1, 150, 200, 323, 387, 388)) {
            fun c() = noResumo().recado("a".repeat(tem)).faz("Escrever").diz("b".repeat(400))
            val n = Regex("cabem mais ([0-9]+) letras").find(c().avisos)!!.groupValues[1].toInt(); assertEquals(400 - tem - 2, n)
            c().diz("c".repeat(n)).let { assertEquals("$tem", Parte.RESUMO, it.parte); assertEquals(400, it.p.observacao.length) }
            c().diz("c".repeat(n + 1)).let { assertEquals("$tem", Parte.OBSERVACAO, it.parte); assertEquals("a".repeat(tem), it.p.observacao) }
        }
        val cheio = "O recado está cheio, e o que você já escreveu continua guardado. Para o resto, mande *falar com a casa*."
        for (tem in listOf(389, 395, 398, 400)) noResumo().recado("a".repeat(tem)).faz("Escrever").diz("sem cebola na do João").let { assertEquals("$tem", cheio, it.avisos); assertEquals("a".repeat(tem), it.p.observacao) }
        val longa = noResumo().faz("Escrever").diz("a".repeat(401)); assertEquals("Ficou longo demais. Escreva em até 400 letras.", longa.avisos); assertEquals("", longa.p.observacao)
        assertEquals(400, longa.diz("a".repeat(400)).p.observacao.length)
        // Em linhas, cada quebra ocupa duas letras: o número dito cabe também assim.
        val linhas = noResumo().recado("a".repeat(300)).faz("Escrever").diz(List(5) { "b".repeat(30) }.joinToString("\n")); val n = Regex("cabem mais ([0-9]+) letras").find(linhas.avisos)!!.groupValues[1].toInt()
        val dito = List(5) { "c".repeat(20) }.joinToString("\n").take(n); assertEquals(n, dito.length); assertEquals(Parte.RESUMO, linhas.diz(dito).parte)
        // Com o troco junto, a conta é só do recado: o troco não ocupa lugar.
        val troco = emDinheiro().diz("a".repeat(380)).faz("Escrever").diz("${"b".repeat(30)}, troco pra 100"); assertTrue(troco.avisos, "cabem mais 18 letras" in troco.avisos)
        troco.diz("${"b".repeat(18)}, troco pra 100").let { assertEquals(400, it.p.observacao.length); assertEquals(10_000L, it.p.trocoCents) }
    }

    @Test fun alergiaDitaDepoisDeQuatrocentasLetrasDeNomesEntraInteira() {
        val lista = "Ana frango, ".repeat(40).take(400).trimEnd(',', ' ').padEnd(400, 'o')
        val c = noResumo().recado(lista); assertEquals(lista, c.p.observacao)
        val (p, corte) = comAlergia(c.p, "alergia a camarão", { "alergia" in it }); assertEquals(Corte.NADA, corte); assertTrue(p.observacao, "alergia a camarão" in p.observacao && lista in p.observacao)
        val escrita = c.faz("Escrever").diz("alergia a camarão"); assertEquals("$lista; alergia a camarão", escrita.p.observacao)
    }

    // ---- Troco escrito na observação

    private fun emDinheiro(pagar: String = "Dinheiro, sem") = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", pagar)
        .also { if (it.parte == Parte.TROCO) it.diz("50") }.faz("Escrever")

    @Test fun trocoNaObservacaoERespostaDoTroco() {
        for ((fala, valor) in listOf("troco pra 100" to 10_000L, "Troco para R$ 100,00 por favor" to 10_000L, "preciso de troco para 100 reais" to 10_000L, "nota de 50" to 5_000L, "troco pra 30!" to 3_000L)) {
            val c = emDinheiro().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "", c.p.observacao)
            assertTrue(fala, c.p.comTroco); assertEquals(fala, valor, c.p.trocoCents)
            assertEquals(fala, valor, c.diz("1").fechado.trocoCents)
        }
    }

    @Test fun trocoIgualAoTotalESemTrocoEMenorExplica() {
        val igual = emDinheiro("Dinheiro, com").diz("troco pra 27")
        assertEquals(Parte.RESUMO, igual.parte); assertFalse(igual.p.comTroco); assertNull(igual.p.trocoCents)
        val sem = emDinheiro("Dinheiro, com").diz("sem troco")
        assertEquals("" to false, sem.p.observacao to sem.p.comTroco)
        val pouco = emDinheiro().diz("troco pra 20")
        assertEquals(Parte.OBSERVACAO, pouco.parte); assertFalse(pouco.falar.entendeu); assertEquals("", pouco.p.observacao); assertFalse(pouco.p.comTroco)
        assertTrue(pouco.avisos, "não cobre" in pouco.avisos)
    }

    @Test fun trocoJuntoDeRecadoSeparaQuandoDaCerteza() {
        for (fala in listOf("sem cebola e troco pra 100", "sem cebola, troco pra 100", "troco pra 100, sem cebola", "sem cebola. E troco para 100", "troco pra 100 e sem cebola")) {
            val c = emDinheiro().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "sem cebola", c.p.observacao); assertEquals(fala, 10_000L, c.p.trocoCents)
        }
        // Balão seguinte: o coordenador junta com vírgula, e o motor separa.
        assertEquals("sem cebola", emDinheiro().diz(observacaoCom("troco pra 100", "sem cebola")!!).p.observacao)
    }

    @Test fun trocoSemSepararNaoGravaNada() {
        for (fala in listOf("troco pra 100 que a nota é grande", "traz troco", "tem troco pra 100?", "troco pra 100 sem cebola")) {
            val c = emDinheiro().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "", c.p.observacao); assertNull(fala, c.p.trocoCents)
            assertTrue(c.avisos, "Para o troco, mande 4 no resumo." in c.avisos)
        }
    }

    /** Troco de R$ 200,00 ou mais é zero a mais no dedo, ou golpe: a conta do cliente volta para ele conferir, nos dois lugares em que ele escreve o valor. */
    @Test fun trocoDeDuzentosOuMaisPedeParaConferir() {
        val total = 2_700L; fun reaisDe(c: Long) = "R$ " + "%,d".format(java.util.Locale.ROOT, c / 100).replace(',', '.') + ",00"
        for (valor in listOf(227L, 235L, 1_000L)) {
            val aviso = "Para ${reaisDe(valor * 100)}, o troco seria de ${reaisDe(valor * 100 - total)}. Confira o valor e mande de novo."
            val tela = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com").diz("$valor")
            assertEquals("$valor", Parte.TROCO, tela.parte); assertEquals(aviso, tela.avisos); assertNull(tela.p.trocoCents); assertEquals("corrigiu", 5_000L, tela.diz("50").p.trocoCents)
            // Na observação, abre a pergunta do troco: ali "50" é entendido, e o recado que veio junto não se perde.
            for ((fala, recado) in listOf("troco pra $valor" to "", "sem cebola, troco pra $valor" to "sem cebola", "vou pagar com $valor" to "")) {
                val c = emDinheiro().diz(fala); assertEquals(fala, Parte.TROCO, c.parte); assertEquals(fala, aviso, c.avisos); assertNull(fala, c.p.trocoCents); assertEquals(fala, recado, c.p.observacao)
                val certo = c.diz("50"); assertEquals(fala, Parte.RESUMO, certo.parte); assertEquals(fala, recado, certo.p.observacao); assertEquals(fala, 5_000L, certo.p.trocoCents)
            }
            assertNull("junto da alergia", emDinheiro().let { trocoJuntoDe(it.p, "tenho alergia a ovo, troco pra $valor", it.loja) })
        }
        for (valor in listOf(226L, 200L, 50L)) {
            assertEquals("$valor", valor * 100, marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com").diz("$valor").p.trocoCents)
            assertEquals("$valor", valor * 100, emDinheiro().diz("troco pra $valor").p.trocoCents)
        }
        // Dividido vai para a casa como ele escreveu: ali o robô não faz conta nenhuma.
        val c = emDinheiro().diz("metade no pix e metade em dinheiro, troco pra 1000"); assertEquals(Parte.RESUMO, c.parte); assertEquals("metade no pix e metade em dinheiro, troco pra 1000", c.p.observacao)
    }

    /** Tirou um item depois de dizer o troco: a sobra cresceu, e a conta volta para ele conferir. */
    @Test fun trocoQueFicouAltoDepoisDeTirarUmItemPedeDeNovo() {
        val c = marmitaPronta(marmita().comBebidas()).faz("Pedir mais", "Bebidas", "Água", "1", "Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, com")
        val total = 2_700L + c.p.montagem.carrinho.last().let { subtotal(listOf(it))!! }; val nota = total + 19_900L
        c.diz("${nota / 100},${"%02d".format(nota % 100)}"); assertEquals(c.avisos, Parte.RESUMO, c.parte); assertEquals(nota, c.p.trocoCents)
        c.faz("Mudar o pedido", "Tirar um item", "Água", "Finalizar"); assertEquals(Parte.TROCO, c.parte); assertNull(c.p.trocoCents); assertTrue(c.avisos, "Confira o valor e mande de novo." in c.avisos)
    }

    // ---- Pagamento dividido: o recado inteiro vai para a casa, e o robô não faz conta de troco

    private val dividido = "💳 Pagamento dividido, como está na observação."

    @Test fun pagamentoDivididoVaiInteiroNoRecadoESemTroco() {
        for (pagar in listOf("Dinheiro, sem", "Pix", "Cartão")) for (fala in listOf("metade no pix e metade em dinheiro, troco pra 20", "metade no pix e metade em dinheiro, troco pra 50", "2 no pix e 2 em dinheiro, troco pra 100",
            "João precisa de troco pra 50", "muda o pagamento, metade no pix e metade em dinheiro", "sem cebola, 9 no pix, o resto em dinheiro com troco pra 100")) {
            val c = emDinheiro(pagar).diz(fala); val nome = "$pagar: $fala"
            assertEquals(nome, Parte.RESUMO, c.parte); assertEquals(nome, fala, c.p.observacao); assertNull(nome, c.p.trocoCents); assertEquals(nome, "", c.avisos)
            assertTrue(c.texto, "\n$dividido\n🕐 Previsão: 40 a 60 min\nObservação: $fala\n" in c.texto)
            val f = c.diz("1").fechado; assertEquals(nome, fala, f.observacao); assertNull(nome, f.trocoCents)
        }
    }

    /** O robô ensina "escreva quem paga como": o que vier não pode virar total no Pix nem troco sobre o total. */
    @Test fun quemPagaComoOutraFormaFicaNoRecadoSemConta() {
        for ((pagar, falas) in listOf(
            "Pix" to listOf("a Maria paga em dinheiro", "20 reais em dinheiro", "2 marmitex em dinheiro", "minha mãe vai pagar a dela no cartão", "sem cebola vou pagar em dinheiro", "os outros pagam em dinheiro", "dessa vez em dinheiro", "a Maria paga na entrega", "o resto na entrega"),
            "Dinheiro, com" to listOf("20 reais no pix, troco pra 50", "já mandei 20 reais no pix, troco pra 50", "a Ana paga no cartão, troco pra 50", "uma vez no pix e uma vez no cartão, troco pra 50", "cada um paga a sua, troco pra 100"),
        )) for (fala in falas) {
            val c = emDinheiro(pagar).diz(fala); val nome = "$pagar: $fala"; assertEquals(nome, Parte.RESUMO, c.parte); assertEquals(nome, fala, c.p.observacao); assertTrue(c.texto, "\n$dividido\n" in c.texto)
            val f = c.diz("1").fechado; assertNull(nome, f.trocoCents)
            if (pagar == "Pix") textoRecebido(20, f, c.loja).let { assertTrue(it, "Pagamento dividido: mande no Pix só a parte combinada." in it); assertFalse(it, "Cantina da Vila, R$" in it) }
        }
        val muda = emDinheiro("Pix").diz("muda o pagamento pra dinheiro"); assertEquals("trocar a forma do pedido inteiro é no resumo", "", muda.p.observacao); assertTrue(muda.avisos, "mande 4" in muda.avisos)
    }

    @Test fun oTrocoQueJaExistiaEsperaEVoltaSeORecadoForApagado() {
        val c = emDinheiro("Dinheiro, com").diz("2 no pix e 2 em dinheiro"); assertTrue(c.texto, "\n$dividido\n" in c.texto); assertFalse(c.texto, "troco para" in c.texto)
        val apagou = c.faz("Escrever").diz("1"); assertEquals("", apagou.p.observacao); assertTrue(apagou.texto, "\n💵 Dinheiro, troco para R$ 50,00\n" in apagou.texto)
        assertEquals(5_000L, apagou.diz("1").fechado.trocoCents)
        assertNull(emDinheiro("Dinheiro, com").diz("2 no pix e 2 em dinheiro").diz("1").fechado.trocoCents)
    }

    /** O troco dito depois é da mesma conta: sozinho, ele viraria o troco do total. E "com troco" não pergunta um valor que não cobriria. */
    @Test fun trocoDitoDepoisDeDividirTambemVaiNoRecado() {
        val c = emDinheiro().diz("2 no pix e 2 em dinheiro").faz("Escrever").diz("troco pra 100")
        assertEquals("2 no pix e 2 em dinheiro; troco pra 100", c.p.observacao); assertNull(c.p.trocoCents)
        val mudou = emDinheiro("Pix").diz("2 no pix e 2 em dinheiro").faz("Mudar entrega", "Pagamento", "Dinheiro, com"); assertEquals(Parte.RESUMO, mudou.parte); assertTrue(mudou.texto, "\n$dividido\n" in mudou.texto)
        assertEquals("sem o recado, a pergunta do troco volta", Parte.TROCO, mudou.faz("Escrever").diz("1").parte)
    }

    @Test fun comoVaiPagarEnsinaADividir() {
        val pix = "Para dividir, escolha *Pix* aqui: a chave vai depois de confirmar. No resumo, mande *2* e escreva quem paga como."
        val outra = "Para dividir, escolha uma das formas aqui. No resumo, mande *2* e escreva quem paga como."
        fun pagando() = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo").also { assertEquals(Parte.PAGAMENTO, it.parte) }
        for ((fala, ensina) in listOf("9 no pix e 3 em dinheiro" to pix, "1 no pix e 2 no cartão" to pix, "metade no pix" to pix, "metade no pix e metade em dinheiro?" to pix, "metade no cartão e o resto em dinheiro" to outra)) {
            val c = pagando().diz(fala); assertEquals(fala, Parte.PAGAMENTO, c.parte); assertEquals(fala, ensina, c.avisos); assertNull(fala, c.p.pagamento)
        }
        assertEquals("casa sem Pix", outra, pagando().casa { it.copy(pagamentos = setOf(Pagamento.CARTAO, Pagamento.DINHEIRO)) }.diz("2 no pix e 2 no cartão").avisos)
        for (fala in listOf("dinheiro", "pix ou dinheiro", "vocês aceitam pix e cartão?")) assertFalse(fala, "dividir" in pagando().diz(fala).avisos)
        assertEquals(Parte.RESUMO, pagando().diz("pix").parte)
    }

    @Test fun noResumoQuemDivideAprendeOndeEscrever() {
        val c = noResumo().diz("2 no pix e 2 em dinheiro"); assertEquals(Parte.RESUMO, c.parte); assertEquals("Para mandar um recado para a casa, mande 2 e escreva. Se for alergia, mande *falar com a casa*.", c.avisos)
        assertFalse("mande 2 e escreva" in noResumo().diz("muda pra dinheiro").avisos)
    }

    /** A chave vai para quem confirmou no Pix: com a conta dividida, o total não pode parecer o valor do Pix. */
    @Test fun aChavePixNaoCobraOTotalDeQuemDividiu() {
        val c = noResumo().faz("Escrever").diz("2 no pix e 2 em dinheiro"); val t = textoRecebido(20, c.diz("1").fechado, c.loja)
        assertFalse(t, "Cantina da Vila, R$ 27,00" in t); assertTrue(t, "\nCantina da Vila\nPagamento dividido: mande no Pix só a parte combinada. Total do pedido: R$ 27,00\nMande o comprovante nesta conversa.\n" in t)
        val inteiro = noResumo(); assertTrue("\nCantina da Vila, R$ 27,00\n" in textoRecebido(20, inteiro.diz("1").fechado, inteiro.loja))
    }

    /** Em dinheiro com parte no Pix, a chave vai junto da confirmação. O total não aparece ali: pareceria o valor do Pix. */
    @Test fun quemPoeParteNoPixRecebeAChaveAoConfirmar() {
        fun recebido(pagar: String, fala: String, casa: (LojaNoTurno) -> LojaNoTurno = { it }) = emDinheiro(pagar).diz(fala).let { textoRecebido(20, it.diz("1").fechado, casa(it.loja)) }
        val bloco = "\n💳 *Chave Pix*\n\npix@cantinadavila.exemplo\n\nPara copiar só a chave, mande *chave*.\nCantina da Vila\nPagamento dividido: mande no Pix só a parte combinada.\nMande o comprovante nesta conversa.\n"
        for (fala in listOf("metade no pix", "2 no pix e 2 em dinheiro", "20 reais no pix, troco pra 50")) { val t = recebido("Dinheiro, sem", fala); assertTrue("$fala: $t", bloco in t); assertFalse(t, "R$" in t) }
        for (fala in listOf("era pra ser no pix mas vai em dinheiro", "sem cebola")) { val t = recebido("Dinheiro, sem", fala); assertFalse("$fala: $t", "Pix" in t || "pix@" in t) }
        for (semPix in listOf<(LojaNoTurno) -> LojaNoTurno>({ it.copy(pagamentos = setOf(Pagamento.CARTAO, Pagamento.DINHEIRO)) }, { it.copy(pixChave = " ") })) assertFalse("Pix" in recebido("Dinheiro, sem", "metade no pix", semPix))
    }

    @Test fun notaDeRefeicaoNaoETroco() {
        for (pagar in listOf("Pix", "Dinheiro, sem")) for (fala in listOf("nota de refeição no nome da firma", "Nota de restaurante pra firma Silva"))
            assertEquals("$pagar: $fala", fala, emDinheiro(pagar).diz(fala).p.observacao)
        for (fala in listOf("nota de 50", "nota de R$ 50", "nota de r$50")) emDinheiro().diz(fala).let { assertEquals(fala, "" to 5_000L, it.p.observacao to it.p.trocoCents) }
    }

    @Test fun pixECartaoNaoTemTroco() {
        for ((pagar, nome) in listOf("Pix" to "Pix", "Cartão" to "cartão")) for (fala in listOf("troco pra 100", "sem cebola e troco pra 100")) {
            val c = emDinheiro(pagar).diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "", c.p.observacao); assertNull(fala, c.p.trocoCents)
            assertEquals("O pagamento escolhido ($nome) não tem troco, e o recado não foi anotado. Para mudar o pagamento, mande 4 no resumo.", c.avisos)
        }
    }

    @Test fun quemEscreveComQuantoVaiPagarRespondeOTroco() {
        for (fala in listOf("vou pagar com 100", "Vou pagar com 100 reais.", "pago com nota de 100", "levo 100", "eu vou pagar com R$ 100,00")) {
            val c = emDinheiro().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "", c.p.observacao); assertEquals(fala, 10_000L, c.p.trocoCents)
        }
        // Só quando a frase é só isso, e só em dinheiro.
        for (fala in listOf("levo 100 balões para a festa", "sem cebola, vou pagar com 100")) assertEquals(fala, fala, emDinheiro().diz(fala).p.observacao)
        assertEquals("levo 100", emDinheiro("Pix").diz("levo 100").p.observacao)
    }

    @Test fun vouPagarComOutroJeitoSegueARegraDeMudarOPagamento() {
        for (fala in listOf("vou pagar com pix", "pago com cartão", "vou pagar no cartão")) {
            val c = emDinheiro().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "", c.p.observacao)
            assertEquals(fala, "Para mudar o endereço ou o pagamento, mande 4 no resumo.", c.avisos)
        }
        val mesmo = noResumo().faz("Escrever").diz("vou pagar com pix")
        assertEquals("" to "", mesmo.p.observacao to mesmo.avisos)
    }

    @Test fun trocoJuntoDeOutraFraseSoQuandoDaParaSeparar() {
        val c = marmitaPronta().faz("Finalizar", "Entregar", "Centro", "Rua das Flores, 120", "Está certo", "Dinheiro, sem")
        val (p, resto) = trocoJuntoDe(c.p, "tenho alergia a ovo e troco pra 100", c.loja)!!
        assertEquals("tenho alergia a ovo" to 10_000L, resto to p.trocoCents); assertTrue(p.comTroco)
        for (fala in listOf("tenho alergia a ovo troco pra 100", "tenho alergia a ovo e troco pra 2")) assertNull(fala, trocoJuntoDe(c.p, fala, c.loja))
        assertNull(trocoJuntoDe(noResumo().p, "tenho alergia a ovo e troco pra 100", c.loja))
    }

    // ---- Ordem sobre o pedido não é recado

    @Test fun mudarEnderecoOuPagamentoVoltaAoResumo() {
        for (fala in listOf("errei o endereço", "Errei o endereço!", "quero mudar o endereço", "meu endereço está errado", "o endereço tá errado", "quero trocar o pagamento", "muda pra pix")) {
            val c = noResumo().recado("sem talher").faz("Escrever").diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "sem talher", c.p.observacao)
            assertEquals(fala, "Não anotei esse recado. Para mudar o endereço ou o pagamento, mande 4 no resumo.", c.avisos)
        }
    }

    @Test fun oNumeroDaVoltaValeNaCasaQueSoEntregaOuSoRetira() {
        val soEntrega = marmitaPronta().casa { it.copy(retirada = null, pagamentos = setOf(Pagamento.PIX)) }
            .faz("Finalizar", "Centro", "Rua das Flores, 120", "Está certo", "Escrever").diz("errei o endereço")
        assertEquals("Não anotei esse recado. Para mudar o endereço, mande 4 no resumo.", soEntrega.avisos); assertTrue(soEntrega.opcoes[3], soEntrega.opcoes[3].startsWith("Mudar entrega"))
        val soRetira = marmitaPronta().casa { it.copy(entrega = null) }.faz("Finalizar", "Pix", "Escrever").diz("errei o endereço")
        assertEquals("Não anotei esse recado. Para mudar o pagamento, mande 4 no resumo.", soRetira.avisos); assertTrue(soRetira.opcoes[3], soRetira.opcoes[3].startsWith("Mudar pagamento"))
        val nada = marmitaPronta().casa { it.copy(entrega = null, pagamentos = setOf(Pagamento.PIX)) }.faz("Finalizar", "Escrever").diz("errei o endereço")
        assertEquals("Não anotei esse recado. Neste pedido não há endereço nem pagamento para mudar.", nada.avisos); assertEquals(3, nada.opcoes.size)
    }

    @Test fun querDesistirNaObservacaoEnsinaACancelar() {
        for (fala in listOf("quero cancelar", "quero desistir", "Quero cancelar o pedido", "desistir do pedido", "cancela tudo")) {
            val c = escrevendo().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "", c.p.observacao)
            assertEquals(fala, "Para desistir, mande cancelar.", c.avisos)
        }
    }

    @Test fun oQueSoParecePedidoDeMudancaContinuaRecado() {
        for (fala in listOf("É na casa dos fundos", "o portão é azul", "número 120, fundos", "quero cancelar a cebola", "troca a coca por guaraná", "o número do ap é 12", "manda a maquininha"))
            assertEquals(fala, fala, escrevendo().diz(fala).p.observacao)
    }

    // ---- No resumo, texto que é recado ensina o caminho

    @Test fun recadoEscritoNoResumoEnsinaONumeroDaObservacao() {
        for (fala in listOf("sem cebola", "manda talher", "não toca a campainha", "talher")) {
            val c = noResumo().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertFalse(fala, c.falar.entendeu); assertEquals(fala, "", c.p.observacao)
            assertEquals(fala, "Para mandar um recado para a casa, mande 2 e escreva." + (if (' ' in fala) " Se for alergia, mande *falar com a casa*." else ""), c.avisos)
        }
        for (fala in listOf("não", "oi", "obrigado", "dinheiro")) assertEquals(fala, "Não entendi. Responda só com o número.", noResumo().diz(fala).avisos)
        for (fala in listOf("bom dia", "quero cancelar", "quanto tempo demora"))
            assertEquals(fala, "Não entendi. Se é um recado ou alergia, mande *falar com a casa*.", noResumo().diz(fala).avisos)
        noResumo().diz("muda pra pix").let { c ->
            assertEquals("Para mudar o endereço ou o pagamento, mande 4 no resumo.", c.avisos); assertTrue(c.falar.duvida)
        }
    }

    // ---- Alergia: fica no recado, na frente quando não cabe

    private val saude = { trecho: String -> "alergi" in nomeSimples(trecho) || "alergica" in nomeSimples(trecho) }

    @Test fun alergiaSomaAoRecado() {
        val p = noResumo().recado("sem cebola").p
        val (com, cortado) = comAlergia(p, "  Sou alérgica a   camarão ", saude)
        assertEquals("sem cebola; Sou alérgica a camarão", com.observacao); assertEquals(Corte.NADA, cortado)
        assertEquals("repetir não soma", com.observacao, comAlergia(com, "sou alérgica a camarão!", saude).first.observacao)
        assertEquals("tenho alergia a leite", comAlergia(Pedido(), "tenho alergia a leite", saude).first.observacao)
    }

    /** Uma mensagem de [tamanho] letras com camarão no meio e leite no fim. */
    private fun mensagem(tamanho: Int): String {
        val meio = ", sou alérgica a camarão, "; val fim = ", e meu filho tem alergia a leite"
        val resto = tamanho - meio.length - fim.length
        return "capricha ".repeat(40).take(resto / 2) + meio + "obrigada ".repeat(40).take(resto - resto / 2) + fim
    }

    @Test fun recadoComSaudeEntraInteiroEAcimaDos600SaudeVaiNaFrente() {
        for (tamanho in listOf(238, 318, 399, 600)) {
            val texto = mensagem(tamanho); assertEquals(tamanho, texto.length)
            val (p, corte) = comAlergia(Pedido(), texto, saude)
            assertEquals(Corte.NADA, corte); assertEquals(texto, p.observacao)
        }
        val (grande, corte) = comAlergia(Pedido(), mensagem(900), saude)
        assertEquals(Corte.RECADO, corte); assertTrue(grande.observacao, grande.observacao.length <= 600)
        assertTrue(grande.observacao, grande.observacao.startsWith("sou alérgica a camarão, e meu filho tem alergia a leite; capricha"))
        // Sem passar de 600, nada muda de lugar; passando, o que já falava de saúde também não se corta.
        assertEquals("a".repeat(190) + "; tenho alergia a leite", comAlergia(Pedido(observacao = "a".repeat(190)), "tenho alergia a leite", saude).first.observacao)
        val (duas, _) = comAlergia(Pedido(observacao = "a".repeat(560) + "; alergia a ovo"), "tenho alergia a leite e a castanha de caju", saude)
        assertTrue(duas.observacao, duas.observacao.startsWith("tenho alergia a leite e a castanha de caju; alergia a ovo; aaa")); assertEquals(600, duas.observacao.length)
        for (texto in listOf("x".repeat(700) + ", sou alérgica a camarão, muito", "quero que capriche " + "muito ".repeat(120) + "e sou alérgica a camarão")) {
            val (p, c) = comAlergia(Pedido(), texto, saude)
            assertEquals(Corte.RECADO, c); assertTrue(p.observacao, "alérgica a camarão" in p.observacao); assertTrue(p.observacao.length <= 600)
        }
        val (longa, corta) = comAlergia(Pedido(), "tenho alergia a " + "x".repeat(700), saude)
        assertEquals(Corte.ALERGIA, corta); assertTrue(longa.observacao.length <= 600); assertTrue(longa.observacao, longa.observacao.endsWith(ALERGIA_INCOMPLETA))
    }

    @Test fun duasAlergiasQueNaoCabemSaoDitas() {
        val (um, _) = comAlergia(Pedido(), "tenho alergia a camarão " + "e ostra ".repeat(40), saude)
        val (dois, corte) = comAlergia(um, "meu filho tem alergia a leite " + "e nata ".repeat(40), saude)
        assertEquals(Corte.ALERGIA, corte); assertTrue(dois.observacao.length <= 600)
        assertTrue(dois.observacao, "leite" in dois.observacao && "camarão" in dois.observacao && dois.observacao.endsWith(ALERGIA_INCOMPLETA))
    }

    @Test fun recadoComumQuePareciaMudarOPedidoContinuaSendoRecado() {
        for (fala in listOf(
            "manda uma mensagem quando chegar", "coloca um pouco de pimenta", "quero uma sem cebola e a outra normal", "manda um limão",
            "manda 2 molhos", "me vê uma maionese", "manda um bilhete de feliz aniversário", "coloca uma vela", "tira o suco da geladeira antes",
        )) assertEquals(fala, fala, escrevendo().diz(fala).p.observacao)
        assertEquals("sem refri no carrinho", "tira o refri", escrevendo().diz("tira o refri").p.observacao)
        for (fala in listOf("quero mais 2 marmitas", "manda um refrigerante", "quero uma pizza", "coloca mais uma coca", "tira a marmita")) {
            val c = escrevendo().diz(fala)
            assertEquals(fala, "", c.p.observacao); assertEquals(fala, "Não anotei esse recado. Para mudar o pedido, mande 3.", c.avisos)
        }
    }

    /** O nome do cardápio vale inteiro: ter "Cebola frita" à venda não faz de "tira a cebola" uma mudança de pedido. */
    @Test fun soONomeInteiroDoItemDaCasaMudaOPedido() {
        fun comItem(nome: String) = escrevendo().also { f ->
            val c = f.cardapio
            f.cardapio = c.copy(itens = c.itens + c.itens.first().copy(id = "extra", nome = nome, ordem = 99))
        }
        assertEquals("tira a cebola", comItem("Cebola frita").diz("tira a cebola").p.observacao)
        assertEquals("", comItem("Cebola frita").diz("manda uma cebola frita").p.observacao)
        assertEquals("fora do carrinho é recado", "tira a cebola frita", comItem("Cebola frita").diz("tira a cebola frita").p.observacao)
        assertEquals("", comItem("Limão").diz("manda 2 limões").p.observacao)
        assertEquals("", comItem("Limão").diz("manda um limão").p.observacao)
    }

    @Test fun passarMalSoEhSaudeComComidaNaFrase() {
        for (fala in listOf("se demorar eu passo mal de fome", "passo mal de tao bom", "esse calor me faz mal")) assertFalse(fala, falaDeRestricao(fala))
        for (fala in listOf("cebola me faz mal", "passo mal com frutos do mar", "se eu comer isso passo mal, nao posso")) assertTrue(fala, falaDeRestricao(fala))
    }

    @Test fun restricaoDitaDeOutroJeitoTambemEhSaude() {
        for (fala in listOf("nao como camarao, passo mal", "camarao me faz mal", "nao posso leite", "nao posso comer camarao", "leite faz mal pra mim", "nao posso gluten"))
            assertTrue(fala, falaDeRestricao(fala))
        for (fala in listOf("nao como cebola", "nao posso ir buscar", "a marmita me fez mal", "passei mal ontem")) assertFalse(fala, falaDeRestricao(fala))
    }

    // ---- Revisão: mudar o pedido e confirmar, escritos no resumo

    @Test fun querMudarOPedidoNoResumoEnsinaO3() {
        for (fala in listOf("quero mais uma coca", "adiciona uma coca", "tira a marmita", "quero 2 marmitas", "quero mudar o pedido")) {
            val c = noResumo().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "Para mudar o pedido, mande 3. Se for alergia, mande *falar com a casa*.", c.avisos); assertEquals(fala, 1, c.p.montagem.carrinho.size)
        }
        for (fala in listOf("quero mais uma coca", "adiciona uma coca")) {
            val c = escrevendo().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "", c.p.observacao); assertEquals(fala, "Não anotei esse recado. Para mudar o pedido, mande 3.", c.avisos)
        }
        for (fala in listOf("capricha no molho", "manda mais molho", "tira a cebola", "manda um guardanapo")) assertEquals(fala, fala, escrevendo().diz(fala).p.observacao)
    }

    @Test fun querFecharEscritoEnsinaO1SemConfirmar() {
        for (fala in listOf("pode mandar", "pode fechar", "isso mesmo", "tudo certo", "perfeito", "sim, pode mandar", "confirma aí", "correto", "finaliza",
            "certinho", "tá certo", "pode fazer", "manda ver", "bora", "é isso", "show", "ok, pode mandar")) {
            val c = noResumo().diz(fala)
            assertEquals(fala, Parte.RESUMO, c.parte); assertEquals(fala, "Para confirmar, mande 1.", c.avisos); assertFalse(fala, c.a is Andamento.Confirmado)
        }
        for (fala in listOf("ok, sem cebola", "manda ver se tem coca", "certinho, mas tira a salada")) assertFalse(fala, "Para confirmar" in noResumo().diz(fala).avisos)
    }

    // ---- Revisão: outras formas de dizer que vem buscar, e o troco junto

    @Test fun outrasFormasDeVirBuscar() {
        for (fala in listOf("eu vou buscar", "vou pegar aí", "eu busco", "quero retirar", "prefiro buscar", "vou buscar o pedido", "vou buscar aí na loja", "vou passar aí pra buscar")) {
            val c = escrevendo().diz(fala)
            assertEquals(fala, Recebimento.RETIRADA, c.p.recebimento); assertEquals(fala, "", c.p.observacao)
        }
        for (fala in listOf("vou pegar um refri", "quero retirar a cebola")) assertEquals(fala, Recebimento.ENTREGA, escrevendo().diz(fala).p.recebimento)
        val c = escrevendo().diz("sem cebola", "vou buscar")
        assertEquals(Recebimento.RETIRADA to "sem cebola", c.p.recebimento to c.p.observacao); assertEquals(Parte.RESUMO, c.parte)
    }

    @Test fun recadoESemTrocoOuTrocoEmOutraLinha() {
        for (fala in listOf("sem cebola, sem troco", "sem cebola e não precisa de troco")) {
            val c = emDinheiro("Dinheiro, com").diz(fala)
            assertEquals(fala, "sem cebola" to false, c.p.observacao to c.p.comTroco); assertEquals(fala, Parte.RESUMO, c.parte)
        }
        val c = emDinheiro().diz("sem cebola\ntroco pra 100")
        assertEquals("sem cebola" to 10_000L, c.p.observacao to c.p.trocoCents)
        val junto = emDinheiro().diz("troco pra 100 que a nota é grande")
        assertTrue(junto.avisos, junto.avisos.startsWith("Não anotei esse recado."))
        assertEquals("sem cebola, sem troco", noResumo().faz("Escrever").diz("sem cebola, sem troco").p.observacao)
    }

    @Test fun enderecoNovoContadoNaoEhPedidoDeMudanca() {
        for (fala in listOf("é um endereço novo, prédio sem placa", "endereço novo no GPS, o portão é azul")) assertEquals(fala, fala, escrevendo().diz(fala).p.observacao)
        assertEquals("", escrevendo().diz("meu endereço novo é Rua Azul, 4").p.observacao)
    }

    @Test fun repetirOUltimoLevaASaudeDitaNesteaConversa() {
        val antes = noResumo().recado("sem talher")
        val linhas = antes.p.montagem.carrinho
        val c = marmitaPronta()
        c.p = c.p.copy(observacao = "sem talher; sou alérgica a camarão; não posso glúten")
        c.repete(linhas)
        assertEquals("o recado desta conversa vai inteiro", "sem talher; sou alérgica a camarão; não posso glúten", c.p.observacao)
        for (recado in listOf("sou alérgica a camarão; amendoim; leite", "tenho alergia; camarão; amendoim; leite", "tenho alergia, camarão, amendoim $ALERGIA_INCOMPLETA")) {
            val outra = marmitaPronta(); outra.p = outra.p.copy(observacao = recado); outra.repete(linhas)
            assertEquals(recado, outra.p.observacao)
        }
        val semSaude = marmitaPronta(); semSaude.p = semSaude.p.copy(observacao = "sem talher"); semSaude.repete(linhas)
        assertEquals("o que não fala de saúde também é dele", "sem talher", semSaude.p.observacao)
    }

    @Test fun respostaDeQuemNaoTemRecadoNaoViraObservacao() {
        for (fala in listOf("não obrigado", "Não obrigada", "nao, obrigado", "Não, obrigada.", "só isso", "ok", "nada não", "tá bom", "beleza", "sim", "pode ser", "OK 👍")) {
            assertEquals(fala, "", escrevendo().diz(fala).p.observacao)
            val c = noResumo().recado("sem cebola").faz("Escrever").diz(fala)
            assertEquals(fala, "sem cebola" to Parte.RESUMO, c.p.observacao to c.parte)
            assertNull(fala, observacaoCom("sem cebola", fala))
        }
        assertEquals("ok, mas sem cebola", escrevendo().diz("ok, mas sem cebola").p.observacao)
    }

    // ---- Retirada dita com "ok" na frente, ou junto do pedido

    private fun telas() = linkedMapOf<String, () -> Fechando>(
        "receber" to { marmitaPronta().faz("Finalizar") },
        "bairro" to { marmitaPronta().faz("Finalizar", "Entregar") },
        "endereco" to { marmitaPronta().faz("Finalizar", "Entregar", "Centro") },
        "resumo" to { noResumo() },
        "observacao" to { escrevendo() },
    )

    @Test fun vouBuscarComOkNaFrenteVaiComoVouBuscarSozinho() {
        for ((tela, abre) in telas()) {
            val so = abre().diz("vou buscar")
            for (fala in listOf("ok, vou buscar", "Tá, vou buscar", "sim, vou retirar", "então vou buscar", "beleza, vou buscar aí", "pode ser retirada", "ok sim, vou buscar")) {
                val c = abre().diz(fala)
                assertEquals("$tela: $fala", so.p.recebimento to so.parte, c.p.recebimento to c.parte)
                assertEquals("$tela: $fala", so.avisos, c.avisos); assertEquals("$tela: $fala", so.p.endereco to so.p.observacao, c.p.endereco to c.p.observacao)
            }
            if (tela != "resumo") assertEquals(tela, Recebimento.RETIRADA, so.p.recebimento)
        }
    }

    @Test fun vouBuscarComQuantidadeEItemTrocaEDizComoMudarOPedido() {
        for ((tela, abre) in telas()) for (fala in listOf("vou buscar, 2 marmitas", "ok, vou buscar, 1 marmita e 2 cocas", "vou retirar. duas marmitas")) {
            val c = abre().diz(fala)
            assertEquals("$tela: $fala", Recebimento.RETIRADA, c.p.recebimento); assertNull("$tela: $fala", c.p.endereco); assertEquals("$tela: $fala", "", c.p.observacao)
            assertEquals("$tela: $fala", listOf(1), c.p.montagem.carrinho.map { it.quantidade })
            val como = if (c.parte == Parte.RESUMO) "Para mudar o pedido, mande 3." else "Para mudar o pedido, faça isso no resumo."
            assertTrue("$tela: $fala: ${c.avisos}", "Os itens não mudaram. $como" in c.avisos)
            if (c.parte == Parte.PAGAMENTO) c.faz("Pix")
            val f = c.diz("1").fechado
            assertEquals("$tela: $fala", 0L to 2_200L, f.taxaCents to f.totalCents)
        }
    }

    @Test fun oQueNaoEhSoRetiradaContinuaRecadoOuEndereco() {
        val falas = listOf("vou buscar meu filho, deixa na portaria", "vou buscar lá embaixo", "ok, deixa na portaria", "sim, casa 2", "Rua A 10, vou buscar no portão", "vou buscar, 2 minutos")
        for (fala in falas) {
            val obs = escrevendo().diz(fala)
            assertEquals(fala, Recebimento.ENTREGA to fala, obs.p.recebimento to obs.p.observacao)
            assertEquals(fala, Recebimento.ENTREGA, telas().getValue("endereco")().diz(fala).p.recebimento)
        }
        assertEquals("sim, casa 2", telas().getValue("endereco")().diz("sim, casa 2").p.endereco)
    }

    @Test fun casaSemRetiradaNaoTrocaNemPromete() {
        for ((tela, abre) in telas()) {
            if (tela == "receber") continue
            for (fala in listOf("ok, vou buscar", "vou buscar, 2 marmitas")) {
                val c = abre().casa { it.copy(retirada = null) }.diz(fala)
                assertTrue("$tela: $fala", c.p.recebimento != Recebimento.RETIRADA)
                assertFalse("$tela: $fala: ${c.avisos}", "itens não mudaram" in c.avisos || "retirar" in c.avisos.lowercase() && "Não temos retirada" !in c.avisos)
            }
        }
        // Bairro chamado Retiro numa casa sem retirada continua sendo bairro, com ou sem "ok".
        assertFalse(TextosDaCasa.SEM_RETIRADA in telas().getValue("bairro")().casa { it.copy(retirada = null) }.diz("ok, retiro").avisos)
    }

    @Test fun tirarSeComparaComOCarrinhoEColocarComOCardapio() {
        fun comFeijao() = escrevendo().also { f -> f.cardapio = f.cardapio.copy(itens = f.cardapio.itens + f.cardapio.itens.first().copy(id = "feijao", nome = "Feijão", ordem = 99)) }
        assertEquals("tira o feijão", comFeijao().diz("tira o feijão").p.observacao)
        assertEquals("", comFeijao().diz("manda um feijão").p.observacao)
        assertEquals("", comFeijao().diz("tira a marmita").p.observacao)
    }

    @Test fun tudoQueSeCortaDeUmRecadoComSaudeEhMarcado() {
        val lista = "sou alérgica a camarão, amendoim, leite, ovo"
        for (tamanho in listOf(601, 900, 4000)) {
            val texto = "capricha ".repeat(500).take(tamanho - lista.length - 2) + ", " + lista
            assertEquals(tamanho, texto.length)
            val (p, _) = comAlergia(Pedido(), texto, saude)
            assertTrue(p.observacao, p.observacao.startsWith(lista)); assertTrue(p.observacao, p.observacao.endsWith(ALERGIA_INCOMPLETA)); assertTrue(p.observacao.length <= 600)
        }
        val mensagem = "tenho alergia a leite, " + "obrigada ".repeat(80).take(640 - 23)
        assertEquals(640, mensagem.length)
        val (soma, _) = comAlergia(Pedido(observacao = "tenho alergia, camarão, amendoim"), mensagem, saude)
        for (dito in listOf("leite", "camarão", "amendoim")) assertTrue(soma.observacao, dito in soma.observacao)
        assertTrue(soma.observacao, soma.observacao.endsWith(ALERGIA_INCOMPLETA)); assertTrue(soma.observacao.length <= 600)
        // A marca não se repete nem some quando outra alergia chega depois.
        val (outra, _) = comAlergia(soma, "alergia a soja " + "e nata ".repeat(10), saude)
        assertEquals(outra.observacao, 1, outra.observacao.split(ALERGIA_INCOMPLETA).size - 1); assertTrue(outra.observacao.endsWith(ALERGIA_INCOMPLETA))
    }

    @Test fun passarMalComQualquerCoisaEhSaude() {
        for (fala in listOf("passo mal com pequi", "passo mal se comer jiló", "passo mal se eu comer quiabo", "coentro me faz mal", "linguica me faz mal",
            "berinjela me faz mal", "salsicha me faz mal", "azeitona me faz mal", "camarao seco me faz mal")) assertTrue(fala, falaDeRestricao(fala))
        for (fala in listOf("passo mal de fome", "passo mal de tao bom", "se demorar eu passo mal de fome")) assertFalse(fala, falaDeRestricao(fala))
    }

    /** A marca de corte é do recado, e não um trecho dele: sai antes de qualquer conta e volta uma vez só, no fim. */
    @Test fun aMarcaDeCorteFicaNoFimEmQualquerSoma() {
        fun cortado() = escrevendo().also { it.p = it.p.copy(observacao = "sou alérgica a camarão; capricha $ALERGIA_INCOMPLETA") }
        val c = cortado().diz("sem talher")
        assertEquals("sou alérgica a camarão; capricha; sem talher $ALERGIA_INCOMPLETA", c.p.observacao)
        val (soma, _) = comAlergia(Pedido(observacao = "sou alérgica a camarão $ALERGIA_INCOMPLETA"), "sou alérgica a ovo", saude)
        assertEquals("sou alérgica a camarão; sou alérgica a ovo $ALERGIA_INCOMPLETA", soma.observacao)
        val cheio = "sou alérgica a camarão; " + "a".repeat(540) + " $ALERGIA_INCOMPLETA"
        val (nova, _) = comAlergia(Pedido(observacao = cheio), "sou alérgica a ovo", saude)
        assertTrue(nova.observacao, "camarão" in nova.observacao && "ovo" in nova.observacao && nova.observacao.endsWith(ALERGIA_INCOMPLETA))
        assertEquals(1, nova.observacao.split(ALERGIA_INCOMPLETA).size - 1); assertTrue(nova.observacao.length <= 600)
    }
}

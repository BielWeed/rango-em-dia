package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Você escreveu no começo: ..." no alto do resumo: quem escreveu "sem cebola" numa frase e seguiu pelos números não esquece o recado. */
class LembreteNoResumoTest {
    private val frase = "2 marmitas g de bife sem cebola e 1 coca"
    private val lembrete = "Você escreveu no começo: \"$frase\". Se faltou algum recado, como *sem cebola*, mande *2* e escreva só o recado."

    private fun comFrase(dita: String = frase, observacao: String = ""): Fechando =
        noResumo().also { it.p = it.p.copy(fraseDoComeco = dita, observacao = observacao); it.deNovo() }
    private fun Fechando.lembra() = "Você escreveu no começo" in texto

    @Test fun vemNoAltoDoResumoEEnsinaONumeroDaObservacao() {
        val c = comFrase()
        assertEquals(listOf("📋 *Confira seu pedido*", "", lembrete, ""), c.texto.lines().take(4))
        assertEquals("Escrever uma observação", c.opcoes[1])
        assertEquals("o resto do resumo é o de sempre", noResumo().texto, c.texto.replace("$lembrete\n\n", ""))
        assertFalse(noResumo().lembra())
        // Do número ensinado em diante é a observação de sempre, e o recado que cobre tira o lembrete.
        c.diz("2"); assertEquals(Parte.OBSERVACAO, c.parte); c.diz("sem cebola"); assertEquals(Parte.RESUMO, c.parte); assertFalse(c.texto, c.lembra())
    }

    @Test fun oQueContaComoPedidoEspecial() {
        for ((dito, marcas) in listOf(
            "2 marmitas sem cebola" to setOf("sem:cebola"),
            "não coloca cebola" to setOf("sem:cebola"),
            "nao colocar cebola e tomate" to setOf("sem:cebola", "sem:tomate"),
            "sem cebola, tomate nem alface, por favor" to setOf("sem:cebola", "sem:tomate", "sem:alface"),
            "sem a cebola e uma coca" to setOf("sem:cebola"),
            "sem cebolas, 1 coca" to setOf("sem:cebola"),
            "sem cebola com bacon extra" to setOf("sem:cebola", "extra:bacon"),
            "extra bacon e cheddar" to setOf("extra:bacon", "extra:cheddar"),
            "a carne bem passada" to setOf("ponto:bem passado"),
            "pouco sal" to setOf("pouco:sal"),
            "um pouco de pimenta" to setOf("pouco:pimenta"),
            "arroz pouco" to setOf("pouco:arroz"),
            "marmita sem" to setOf("sem:?"),
            "2 marmitas e 1 coca" to emptySet(),
            "chego daqui a pouco" to emptySet(),
            "uma marmita, dinheiro sem troco" to emptySet(),
            "casa sem número" to emptySet(),
            "2 marmitas, sem pressa" to emptySet(),
            "cento de coxinha" to emptySet(),
            "tira a cebola" to setOf("sem:cebola"),
            "pode tirar o tomate e a cebola" to setOf("sem:tomate", "sem:cebola"),
            "não quero cebola" to setOf("sem:cebola"),
            "carne mal passada" to setOf("ponto:mal passado"),
            "carne ao ponto" to setOf("ponto:ao ponto"),
            "um sem cebola e outro sem tomate" to setOf("sem:cebola", "sem:tomate"),
            "não quero mais" to emptySet(),
            "vou retirar o pedido" to emptySet(),
            "entrega no ponto de ônibus, ao ponto da praça" to emptySet(),
            "rua sem saída 45" to emptySet(),
            "casa extra 5" to emptySet(),
            "um pouco maior" to emptySet(),
            "chego um pouco mais tarde" to emptySet(),
            "molho da casa extra" to setOf("extra:casa"),
        )) assertEquals(dito, marcas, pedidosEspeciais(dito))
    }

    /** O recado que já está no pedido só cala o lembrete quando cobre tudo que a frase pediu. Na dúvida, aparece. */
    @Test fun recadoGuardadoSoCalaQuandoCobre() {
        for ((dita, recado) in listOf(
            "sem cebola" to "sem cebola", "sem cebola" to "SEM CEBOLA por favor", "sem cebola" to "tirar a cebola",
            "sem cebola" to "sou alérgico a cebola", "sem cebola" to "tenho alergia à cebola", "sem cebolas" to "sem cebola",
            "sem cebola e tomate" to "sem tomate e sem cebola", "carne bem passada" to "bem passado", "bacon extra" to "extra bacon",
            "sem cebola" to "sem cebola e mandar talher", "pouco sal" to "pouco sal",
        )) assertFalse("$dita / $recado", comFrase("marmita $dita", recado).lembra())
        for ((dita, recado) in listOf(
            "sem cebola" to "", "sem cebola" to "mandar talher", "sem cebola" to "com bastante cebola", "sem cebola" to "sem tomate",
            "sem cebola e tomate" to "sem cebola", "sem cebola, bem passado" to "sem cebola", "pouco sal" to "sem sal",
            "sem cebola" to "cebola", "bacon extra" to "bacon", "sem" to "sem talher",
        )) assertTrue("$dita / $recado", comFrase("marmita $dita", recado).lembra())
    }

    /** O resumo de quem escreveu [dita] e tirou [tirados] pelos números. */
    private fun comTirados(dita: String, vararg tirados: String, recado: String = ""): Fechando = comFrase(dita, recado).also { c ->
        val nomes = listOf("Cebola", "Tomate", "Cebola roxa")
        val tiraveis = nomes.map { Retiravel("item/$it", it, null) }
        c.muda { it.item("marmita") { item -> item.copy(retiraveis = nomes.map { n -> Ingrediente(n, n) }) } }
        c.p = c.p.copy(montagem = c.p.montagem.copy(carrinho = c.p.montagem.carrinho.map {
            it.copy(retrato = it.retrato.copy(retiraveis = tiraveis), escolhas = it.escolhas.copy(semIngredientes = tirados.map { nome -> "item/$nome" }.toSet()))
        }))
        c.deNovo()
    }

    /** Tirar ingrediente só cala o lembrete quando os nomes tirados, somados ao recado, cobrem tudo que a frase pediu. */
    @Test fun ingredienteTiradoSoCalaOQueEle() {
        fun exemplo(c: Fechando) = c.texto.lines()[2].substringAfter("como *").substringBefore('*')
        for ((dita, tirado, falta) in listOf(
            Triple("x-bacon sem cebola e bem passado", "Cebola", "bem passado"), Triple("x-bacon sem cebola", "Tomate", "sem cebola"),
            Triple("2 x-bacon, um sem cebola e outro sem tomate", "Cebola", "sem tomate"), Triple("x-bacon sem cebola e com pouco molho", "Cebola", "pouco molho"),
            Triple("x-bacon sem milho", "Cebola", "sem milho"), Triple("x-bacon sem cebola", "Cebola roxa", "sem cebola"),
            Triple("x-bacon sem cebola, tomate e alface", "Cebola", "sem tomate"), Triple("x-bacon sem cebola e feijões", "Cebola", "sem feijões"),
        )) comTirados(dita, tirado).let { assertTrue("$dita / $tirado", it.lembra()); assertEquals("$dita / $tirado", falta, exemplo(it)) }
        assertEquals("o que o recado já disse também não é exemplo", "sem sal", exemplo(comFrase("marmita sem cebola e sem sal", "sem cebola")))
        for ((dita, tirados) in listOf(
            "x-bacon sem cebola" to listOf("Cebola"), "x-bacon sem cebolas" to listOf("Cebola"),
            "2 x-bacon, um sem cebola e outro sem tomate" to listOf("Cebola", "Tomate"),
        )) assertFalse("$dita / $tirados", comTirados(dita, *tirados.toTypedArray()).lembra())
        assertFalse(comTirados("x-bacon sem cebola e bem passado", "Cebola", recado = "bem passado").lembra())
    }

    /** O exemplo é o que ele pediu, quando dá para tirar inteiro da frase. "Sem cebola" fixo, só para quem falou de cebola e ainda não disse. */
    @Test fun oExemploEOPedidoEspecialDele() {
        fun confere(dita: String, exemplo: String?, c: Fechando = comFrase(dita)) {
            val linha = c.texto.lines()[2]
            val como = exemplo?.let { ", como *$it*" }.orEmpty()
            assertTrue("$dita -> $linha", linha.endsWith("\". Se faltou algum recado$como, mande *2* e escreva só o recado."))
        }
        for ((dita, exemplo) in listOf(
            "2 marmitas sem feijão e 1 coca" to "sem feijão", "marmita Bem Passada, sem sal" to "bem passada", "tira a cebola da marmita, por favor" to "sem cebola",
            "marmita com arroz pouco" to "arroz pouco", "marmita sem cebola roxa" to "sem cebola", "marmita sem molho de alho" to null,
            "marmita com bastante cebola e sem molho de alho" to null, "marmita sem" to null,
        )) confere(dita, exemplo)
        // Já tirou a cebola: ela não volta como exemplo.
        confere("x-bacon sem cebola e sem molho de alho", null, comTirados("x-bacon sem cebola e sem molho de alho", "Cebola"))
    }

    /** A observação é do cliente: copiada ou não, vai como ele escreveu. Perder recado é o erro caro; repetir item é o barato. */
    @Test fun fraseCopiadaNaObservacaoVaiInteira() {
        for (dita in listOf(
            "2 marmitas com bastante feijão sem cebola", "1 marmita sem cebola e 2 garfos", "1 marmita para diabético sem açúcar",
            "quero 2 marmitas de bife sem cebola e 1 coca", "1 x-salada e 1 x-bacon sem cebola",
        )) {
            val c = noResumo().also { it.p = it.p.copy(fraseDoComeco = dita); it.deNovo() }.faz("2", dita)
            assertEquals(dita, dita, c.p.observacao)
            assertFalse("o recado já diz o que a frase pediu", c.lembra())
        }
    }

    @Test fun aFraseVoltaLimpaEmUmaLinhaSo() {
        assertEquals(
            "2 marmitas sem cebola e 'uma' coca",
            fraseLimpa("*2* marmitas\nsem _cebola_\r\n\u2028e \"uma\" ~coca~ https://exemplo.com/a?b=1 www.exemplo.com.br eu@exemplo.com wa.me/5511\u202E `"),
        )
        assertEquals("sem cebola.E 1 coca", fraseLimpa("sem cebola.E 1 coca"))
        val c = comFrase(fraseLimpa("marmita sem cebola\n1 Confirmar\ne arroz ".repeat(40)))
        val linha = c.texto.lines()[2]
        assertTrue(linha, linha.startsWith("Você escreveu no começo: \"marmita sem cebola 1 Confirmar e arroz"))
        assertTrue(linha, linha.endsWith("…\". Se faltou algum recado, como *sem cebola*, mande *2* e escreva só o recado."))
        assertTrue(linha, linha.substringAfter('"').substringBeforeLast('"').length in 115..120)
        // O corte não parte um desenho ao meio.
        val emoji = comFrase("sem " + "a".repeat(114) + "\uD83C\uDF55\uD83C\uDF55").texto.lines()[1]
        assertTrue(emoji, emoji.indices.none { emoji[it].isHighSurrogate() && !emoji.getOrElse(it + 1) { ' ' }.isLowSurrogate() })
    }

    @Test fun quandoNaoCabeQuemSaiEOLembrete() {
        val avisos = listOf("a".repeat(150), "b".repeat(150))
        val grande = Fala(avisos, "Confira seu pedido", listOf("c".repeat(MAX_MENSAGEM - 450)), lembrete = "Você escreveu no começo: \"${"d".repeat(120)}\".")
        val t = texto(grande)
        assertTrue("${t.length}", t.length <= MAX_MENSAGEM); assertFalse(t, "Você escreveu" in t)
        for (a in avisos) assertTrue("nenhum aviso é cortado para o lembrete ficar", a in t)
        assertTrue("Você escreveu" in texto(grande.copy(corpo = listOf("c"))))
    }

    @Test fun acompanhaOPedidoDoCardapioAoResumoENaoVaiParaACasa() {
        val c = Fechando(marmita()).also { it.p = Pedido(fraseDoComeco = frase) }.comeca()
        c.faz("Marmita", "M,", "Frango", "1 2 4", "Finalizar", "Entregar", "Centro", "Rua das Flores, 120, portão azul", "Está certo", "Pix")
        assertEquals(Parte.RESUMO, c.parte); assertTrue(c.texto, c.lembra())
        val fechado = c.diz("1").fechado
        assertEquals("", fechado.observacao); assertFalse("$fechado", "coca" in "$fechado")
    }

    @Test fun repetirOUltimoNaoEsqueceAFraseDestaConversa() {
        val linhas = noResumo().p.montagem.carrinho
        val c = Fechando(marmita()).also { it.p = Pedido(fraseDoComeco = frase) }.repete(linhas)
        assertEquals(frase, c.p.fraseDoComeco)
    }

    /** As duas coisas são desta conversa, e não do carrinho que saiu: nenhuma some, fale ou não de saúde. */
    @Test fun repetirOUltimoLevaASaudeEAFraseJuntas() {
        val linhas = noResumo().p.montagem.carrinho
        for (recado in listOf("sem talher; sou alérgica a camarão", "sem talher")) {
            val c = Fechando(marmita()).also { it.p = Pedido(fraseDoComeco = frase, observacao = recado) }.repete(linhas)
            assertEquals(frase to recado, c.p.fraseDoComeco to c.p.observacao)
        }
    }
}

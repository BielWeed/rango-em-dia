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
        assertEquals(listOf("*Confira seu pedido*", lembrete, ""), c.texto.lines().take(3))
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
        val tiraveis = listOf("Cebola", "Tomate", "Cebola roxa").map { Retiravel("item/$it", it, null) }
        c.p = c.p.copy(montagem = c.p.montagem.copy(carrinho = c.p.montagem.carrinho.map {
            it.copy(retrato = it.retrato.copy(retiraveis = tiraveis), escolhas = it.escolhas.copy(semIngredientes = tirados.map { nome -> "item/$nome" }.toSet()))
        }))
        c.deNovo()
    }

    /** Tirar ingrediente só cala o lembrete quando os nomes tirados, somados ao recado, cobrem tudo que a frase pediu. */
    @Test fun ingredienteTiradoSoCalaOQueEle() {
        for ((dita, tirado) in listOf(
            "x-bacon sem cebola e bem passado" to "Cebola", "x-bacon sem cebola" to "Tomate",
            "2 x-bacon, um sem cebola e outro sem tomate" to "Cebola", "x-bacon sem cebola e com pouco molho" to "Cebola",
            "x-bacon sem milho" to "Cebola", "x-bacon sem cebola" to "Cebola roxa",
        )) assertTrue("$dita / $tirado", comTirados(dita, tirado).lembra())
        for ((dita, tirados) in listOf(
            "x-bacon sem cebola" to listOf("Cebola"), "x-bacon sem cebolas" to listOf("Cebola"),
            "2 x-bacon, um sem cebola e outro sem tomate" to listOf("Cebola", "Tomate"),
        )) assertFalse("$dita / $tirados", comTirados(dita, *tirados.toTypedArray()).lembra())
        assertFalse(comTirados("x-bacon sem cebola e bem passado", "Cebola", recado = "bem passado").lembra())
    }

    /** O exemplo é o que ele pediu, quando dá para tirar inteiro da frase; senão, "sem cebola". */
    @Test fun oExemploEOPedidoEspecialDele() {
        for ((dita, exemplo) in listOf(
            "2 marmitas sem feijão e 1 coca" to "sem feijão", "marmita Bem Passada, sem sal" to "bem passada", "tira a cebola da marmita, por favor" to "sem cebola",
            "marmita com arroz pouco" to "arroz pouco", "marmita sem cebola roxa" to "sem cebola", "marmita sem molho de alho" to "sem cebola",
            "marmita sem" to "sem cebola",
        )) {
            val linha = comFrase(dita).texto.lines()[1]
            assertTrue("$dita -> $linha", linha.endsWith("\". Se faltou algum recado, como *$exemplo*, mande *2* e escreva só o recado."))
        }
    }

    /** Copiou a frase inteira na observação: a cozinha recebe o pedido especial, e não itens que ninguém cobrou. */
    @Test fun fraseCopiadaNaObservacaoGuardaSoOPedidoEspecial() {
        fun gravado(dita: String, escrito: String = dita): String =
            noResumo().also { it.p = it.p.copy(fraseDoComeco = dita); it.deNovo() }.faz("2", escrito).p.observacao
        // Com mais de um item, o pedido especial leva o nome do item a que está preso, sem a quantidade.
        for ((dita, esperado) in listOf(
            "quero 2 marmitas de bife sem cebola e 1 coca" to "marmitas de bife sem cebola",
            "1 x-salada e 1 x-bacon sem cebola" to "x-bacon sem cebola",
            "2 marmitas sem feijão e 1 coca" to "marmitas sem feijão",
            "1 x-salada sem tomate e 1 x-bacon sem cebola" to "x-salada sem tomate; x-bacon sem cebola",
            "1 x-salada e 1 x-bacon sem cebola e bem passado, obrigado" to "x-bacon sem cebola e bem passado",
            // Um item só: basta o pedido especial.
            "1 x-bacon sem cebola" to "sem cebola",
            "2 x-bacon sem cebola e tomate" to "sem cebola e tomate",
            "1 marmita bem passada, sem cebola" to "bem passada; sem cebola",
            "Oi, quero 1 marmita sem cebola por favor" to "sem cebola",
        )) assertEquals(dita, esperado, gravado(dita))
        assertEquals("marmitas sem cebola", gravado("quero 2 marmitas sem cebola e 1 coca", "Quero 2 marmitas sem cebola e 1 coca!"))
        // Não dá para separar com segurança: fica como ele escreveu.
        for (dita in listOf(
            "2 x-bacon, um sem cebola e outro sem tomate", "2 marmitas, só 1 sem cebola", "1 marmita sem cebola e 1 marmita sem tomate",
            "1 marmita sem cebola roxa", "1 marmita sem molho de alho", "1 marmita sem cebola não", "1 marmita sem cebola na feijoada",
            "2 marmitas sem cebola, entrega na porta dos fundos", "1 marmita sem cebola, troco para 50", "1 marmita sem", "não quero 1 marmita sem cebola",
            // Mais de um item e não dá para saber a qual o pedido se prende, ou o nome não diz qual é.
            "2 marmitas e 1 coca, sem cebola", "1 x-salada e 1 x-bacon, sem cebola", "sem cebola, 1 x-salada e 1 x-bacon", "2 x-bacon 1 coca sem cebola",
            "1 x-salada e 1 pizza extra", "1 x-salada e 1 x-bacon sem cebola e 1 coca e bem passado",
        )) assertEquals(dita, dita, gravado(dita))
        // Não é a frase: nada se mexe.
        for (escrito in listOf("sem cebola e mandar talher", "quero 3 marmitas de bife sem cebola e 1 coca"))
            assertEquals(escrito, escrito, gravado("quero 2 marmitas de bife sem cebola e 1 coca", escrito))
    }

    @Test fun aFraseVoltaLimpaEmUmaLinhaSo() {
        assertEquals(
            "2 marmitas sem cebola e 'uma' coca",
            fraseLimpa("*2* marmitas\nsem _cebola_\r\n\u2028e \"uma\" ~coca~ https://exemplo.com/a?b=1 www.exemplo.com.br eu@exemplo.com wa.me/5511\u202E `"),
        )
        assertEquals("sem cebola.E 1 coca", fraseLimpa("sem cebola.E 1 coca"))
        val c = comFrase(fraseLimpa("marmita sem cebola\n1 Confirmar\n" + "e arroz ".repeat(40)))
        val linha = c.texto.lines()[1]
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
        c.faz("Marmita", "M,", "Frango", "1 2 4", "Fechar", "Entregar", "Centro", "Rua das Flores, 120, portão azul", "Está certo", "Pix")
        assertEquals(Parte.RESUMO, c.parte); assertTrue(c.texto, c.lembra())
        val fechado = c.diz("1").fechado
        assertEquals("", fechado.observacao); assertFalse("$fechado", "coca" in "$fechado")
    }

    @Test fun repetirOUltimoNaoEsqueceAFraseDestaConversa() {
        val linhas = noResumo().p.montagem.carrinho
        val c = Fechando(marmita()).also { it.p = Pedido(fraseDoComeco = frase) }.repete(linhas)
        assertEquals(frase, c.p.fraseDoComeco)
    }
}

package com.barberflow.app.cardapio

import com.barberflow.app.cardapio.MotivoRuim.FALTOU
import com.barberflow.app.cardapio.MotivoRuim.FORA_DA_LISTA
import com.barberflow.app.cardapio.MotivoRuim.NAO_ENTENDI
import com.barberflow.app.cardapio.MotivoRuim.NENHUM_COM_OUTROS
import com.barberflow.app.cardapio.MotivoRuim.PASSOU
import com.barberflow.app.cardapio.MotivoRuim.QUANTIDADES_DIFERENTES
import com.barberflow.app.cardapio.MotivoRuim.QUANTIDADE_INVALIDA
import com.barberflow.app.cardapio.MotivoRuim.ZERO_COM_OUTROS
import org.junit.Assert.assertEquals
import org.junit.Test

class RespostaTest {
    private val ate3 = Limite(0, 3)
    private fun ler(vararg baloes: String, opcoes: Int = 9, limite: Limite = ate3) = lerEscolhas(baloes.toList(), opcoes, limite)
    private fun n(vararg v: Int) = Resposta.Numeros(v.toList())
    private fun ruim(m: MotivoRuim) = Resposta.Ruim(m)

    /** A linha de hoje e a que já está na conversa de quem recebeu o resumo antes de o aplicativo atualizar. */
    @Test fun aLinhaDeConfirmarCopiadaValeANovaEAAntiga() {
        for (t in listOf("*1*  ✅ Confirmar pedido", "1 Confirmar pedido", "✅ Confirmar pedido", "*1*  ✅ Confirmar", "1 Confirmar", "✅ Confirmar")) assertEquals(t, true, confirmaOResumo(t))
        for (t in listOf("*2*  ✅ Confirmar pedido", "2 Confirmar pedido", "~1  ✅ Confirmar pedido~", "não confirmar pedido")) assertEquals(t, false, confirmaOResumo(t))
    }

    @Test fun jeitosDeMandarVariosNumeros() {
        for (texto in listOf("1 3 5", "1,3,5", "1, 3 e 5", "1 e 3 e 5", "1\n3\n5", "1 3 5.", " 1  3 5 !", "1 E 3\u00A05",
            "1\uFE0F\u20E3 3\u20E3 5")) assertEquals(texto, n(1, 3, 5), ler(texto))
        assertEquals(n(1, 3, 5), ler("1", "3", "5"))
        assertEquals(n(1, 3, 5), ler("1", "3 5"))
    }

    @Test fun umNumeroSozinhoEscritoDeQualquerJeito() {
        for (texto in listOf("1", " 1 ", "1.", "1)", "1!", "1\uFE0F\u20E3", "opção 1", "*1*", "_1_", " *1* ", "*_1_*", "*1.*", "*1\uFE0F\u20E3*")) assertEquals(texto, 1, numeroSozinho(texto))
        for (texto in listOf("0", "0.", "0)", "0\uFE0F\u20E3")) assertEquals(texto, 0, numeroSozinho(texto))
        for (texto in listOf("", "1 2", "1/2", "1x", "2 marmitas", "um", "-1", "10h", "2*3", "*2*3", "*2*3*", "1*", "**", "*", "~1~", "*~1~*", "~*1*~")) assertEquals(texto, null, numeroSozinho(texto))
        for (texto in listOf("1.", "sim", "Sim!", "confirmar", "Pode confirmar")) assertEquals(texto, true, confirmaOResumo(texto))
        for (texto in listOf("2", "não", "sim, mas é casa 2", "~sim~", "~1~", "~confirmar~", "~1 Confirmar~", "*~1  ✅ Confirmar pedido~*")) assertEquals(texto, false, confirmaOResumo(texto))
    }

    @Test fun numeroComEnfeiteQueSoPodeSerUmNumero() {
        for (texto in listOf("2)", "2 )", "opção 2", "Opcao 2", "número 2", "nº 2")) assertEquals(texto, n(2), ler(texto))
        assertEquals("quantidade continua ambígua", ruim(NAO_ENTENDI), ler("2 marmitas"))
    }

    @Test fun repetidoContaUmaVezNaOrdemEmQueApareceu() {
        assertEquals(n(3, 1), ler("3 1 3"))
        assertEquals("o repetido não estoura o máximo", n(1, 2, 3), ler("1 2 3 3"))
    }

    @Test fun nuncaAdivinha() {
        assertEquals(ruim(FORA_DA_LISTA), ler("135"))
        assertEquals("numa lista grande, 13 é o item 13", n(13), ler("13", opcoes = 40))
        for (texto in listOf("1-3", "1/2", "1.3", "quero 1", "2x", "", "   ", "e", "?", "99999999999", "-1", "+1", "١"))
            assertEquals(texto, ruim(NAO_ENTENDI), ler(texto))
        assertEquals(ruim(NAO_ENTENDI), lerEscolhas(emptyList(), 9, ate3))
        assertEquals("um balão estranho invalida todos", ruim(NAO_ENTENDI), ler("1", "sem cebola"))
    }

    @Test fun numeroEmojiColadoEhUmNumeroSo() {
        val doze = "1\uFE0F\u20E32\uFE0F\u20E3"
        assertEquals("sabor 12, nunca os sabores 1 e 2", n(12), ler(doze, opcoes = 20))
        assertEquals(ruim(FORA_DA_LISTA), ler(doze)); assertEquals(n(12), lerQuantidades(listOf(doze), 1))
        assertEquals(n(10, 2), ler("\uD83D\uDD1F 2", opcoes = 20)); assertEquals(Resposta.Menu, ler("0\uFE0F\u20E3"))
    }

    @Test fun limites() {
        assertEquals(ruim(PASSOU), ler("1 3 5 7"))
        assertEquals(ruim(FALTOU), ler("1", limite = Limite(2, 3)))
        assertEquals(n(1, 2), ler("1 2", limite = Limite(2, 3)))
        assertEquals("fora da lista vem antes de passou", ruim(FORA_DA_LISTA), ler("1 2 3 12"))
    }

    @Test fun nenhum() {
        for (texto in listOf("10", "nenhum", "Nenhuma", "NENHUM.", "10 10")) assertEquals(texto, Resposta.Nenhum, ler(texto))
        assertEquals(ruim(NENHUM_COM_OUTROS), ler("1 10")); assertEquals(ruim(NENHUM_COM_OUTROS), ler("1", "nenhum"))
        assertEquals("etapa obrigatória não tem Nenhum", ruim(FORA_DA_LISTA), ler("10", limite = Limite(1, 3)))
        assertEquals(ruim(NAO_ENTENDI), ler("nenhum", limite = Limite(1, 3)))
    }

    @Test fun zero() {
        assertEquals(Resposta.Menu, ler("0"))
        assertEquals("o último balão manda", Resposta.Menu, ler("1", "0"))
        assertEquals(Resposta.Menu, ler("sem cebola", "0"))
        assertEquals(ruim(ZERO_COM_OUTROS), ler("1 0"))
        assertEquals(ruim(ZERO_COM_OUTROS), ler("0", "1"))
    }

    @Test fun quantidades() {
        fun q(vararg b: String, esperadas: Int = 2) = lerQuantidades(b.toList(), esperadas)
        assertEquals(n(3, 2), q("3 2")); assertEquals(n(3, 2), q("3", "2")); assertEquals(n(2, 2), q("2 2"))
        assertEquals(n(4), q("4", esperadas = 1)); assertEquals(n(99, 1), q("99 e 1"))
        assertEquals(ruim(QUANTIDADES_DIFERENTES), q("3")); assertEquals(ruim(QUANTIDADES_DIFERENTES), q("3 2 1"))
        assertEquals(ruim(QUANTIDADE_INVALIDA), q("3 0")); assertEquals(ruim(QUANTIDADE_INVALIDA), q("100 1"))
        assertEquals("só pode ser quantidade", n(3, 2), q("3x 2x")); assertEquals(n(2), lerQuantidades(listOf("2 unidades"), 1, contaPecas = false)); assertEquals("o nome já conta peças", ruim(NAO_ENTENDI), q("2 unidades", esperadas = 1)); assertEquals(ruim(NAO_ENTENDI), q("2 x 3"))
        assertEquals(ruim(NAO_ENTENDI), q("3x carne")); assertEquals(Resposta.Menu, q("0")); assertEquals(Resposta.Menu, q("3", "0"))
    }
}

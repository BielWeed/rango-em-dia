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
        val c = marmitaPronta().casa { it.copy(retirada = null) }.faz("Fechar", "Centro", "Rua das Flores, 120", "Está certo", "Pix", "Escrever").diz("vou buscar")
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
        assertEquals("*Escreva sua observação.*\nEla não muda o preço. Mudou de ideia? Mande *voltar*.", escrevendo().texto)
        val c = noResumo().recado("sem cebola").faz("Escrever")
        assertEquals(
            "*Escreva sua observação.*\nEla não muda o preço. Mudou de ideia? Mande *voltar*.\nRecado de agora: \"sem cebola\". O que você escrever entra junto. Para apagar, mande 1.",
            c.texto,
        )
        assertEquals("", c.diz("1").p.observacao)
    }

    @Test fun passouDoLimiteMantemOAnterior() {
        val c = noResumo().recado("a".repeat(150)).faz("Escrever").diz("b".repeat(60))
        assertEquals(Parte.OBSERVACAO, c.parte); assertFalse(c.falar.entendeu); assertEquals("a".repeat(150), c.p.observacao)
        assertTrue(c.avisos, TelasDoFechamento.TEXTO_LONGO in c.avisos)
        assertEquals("a".repeat(150) + "; " + "b".repeat(48), c.diz("b".repeat(48)).p.observacao)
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
}

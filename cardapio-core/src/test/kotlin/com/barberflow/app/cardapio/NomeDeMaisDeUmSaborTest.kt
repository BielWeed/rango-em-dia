package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Portuguesa" numa casa que só tem a especial e a paulista: o robô mostra as duas e pergunta. Nunca escolhe, porque o preço muda. */
class NomeDeMaisDeUmSaborTest {
    private fun cardapio(vararg nomes: String): CardapioDaCasa = pizza().let { c ->
        val novos = nomes.toList()
        c.copy(
            lista = c.lista.filter { it.id != "portuguesa" } + novos.mapIndexed { i, n -> OpcaoDaCasa("n$i", n) },
            opcoes = c.opcoes.filter { it.id != "sab.portuguesa" } + novos.mapIndexed { i, n ->
                OpcaoDaEtapa("sab.n$i", "sab", "n$i", precoPorTamanho = mapOf("tam.broto" to 3_000L + i * 500L, "tam.grande" to 6_490L + i * 1_000L), ordem = 10 + i)
            },
        )
    }

    private val duas = cardapio("Portuguesa paulista", "Portuguesa especial")
    private fun naGrande(c: CardapioDaCasa = duas) = Fechando(c).comeca().faz("Pizza", "Grande")
    private fun Fechando.numero(nome: String) = opcoes.indexOfFirst { it.startsWith(nome) } + 1

    @Test fun nomeQueServeParaDuasMostraAsDuasEPergunta() {
        for (fala in listOf("portuguesa", "Quero portuguesa", "a portuguesa", "calabresa e portuguesa", "portuguesa, calabresa", "calabresa + portuguesa")) {
            val c = naGrande(); val paulista = c.numero("Portuguesa paulista"); val especial = c.numero("Portuguesa especial"); val antes = c.opcoes
            c.diz(fala)
            assertFalse(fala, "não está nesta lista" in c.avisos)
            assertTrue("$fala: ${c.avisos}", "Tem mais de uma opção com \"portuguesa\"" in c.avisos)
            assertTrue("$fala: ${c.avisos}", "Portuguesa paulista · R$ 64,90: número $paulista" in c.avisos)
            assertTrue("$fala: ${c.avisos}", "Portuguesa especial · R$ 74,90: número $especial" in c.avisos)
            assertTrue("nada entra sozinho: $fala", c.p.montagem.marcados.isEmpty())
            assertEquals(fala, "sab", c.p.montagem.etapaId)
            assertEquals("a lista e os números são os mesmos", antes, c.opcoes)
            assertEquals("não é recado", "", c.p.observacao)
            assertTrue("é pergunta de volta, e não erro: $fala", c.falar.duvida)
        }
    }

    @Test fun oOutroNomeDaMesmaMensagemVemComONumero() {
        val c = naGrande(); val calabresa = c.numero("Calabresa")
        c.diz("calabresa e portuguesa")
        assertTrue(c.avisos, "Calabresa · R$ 48,00: número $calabresa" in c.avisos)
        c.diz("$calabresa ${c.numero("Portuguesa especial")}")
        assertEquals(listOf("sab.calabresa", "sab.n1"), c.p.montagem.rascunho!!.escolhas.porEtapa["sab"])
    }

    @Test fun doisNomesQueServemParaMaisDeUma() {
        val c = naGrande(cardapio("Portuguesa paulista", "Portuguesa especial", "Lombo com bacon", "Lombo com milho")).diz("lombo e portuguesa")
        assertTrue(c.avisos, "com \"lombo\"" in c.avisos); assertTrue(c.avisos, "com \"portuguesa\"" in c.avisos)
        assertTrue(c.p.montagem.marcados.isEmpty())
    }

    @Test fun nomeInteiroContinuaEscolhendo() {
        val comPura = cardapio("Portuguesa", "Portuguesa especial")
        val c = naGrande(comPura).diz("calabresa e portuguesa")
        assertTrue(c.falar.entendeu)
        assertEquals(listOf("sab.calabresa", "sab.n0"), c.p.montagem.rascunho!!.escolhas.porEtapa["sab"])
        assertEquals(listOf("sab.calabresa", "sab.n1"), naGrande(comPura).diz("calabresa e portuguesa especial").p.montagem.rascunho!!.escolhas.porEtapa["sab"])
    }

    @Test fun jaComUmMarcadoAMarcaFica() {
        val c = naGrande(); c.diz("calabresa").diz("portuguesa")
        assertEquals(listOf("sab.calabresa"), c.p.montagem.marcados)
        assertTrue(c.avisos, "Tem mais de uma opção com \"portuguesa\"" in c.avisos)
        c.diz("calabresa e portuguesa")
        assertTrue("repetiu o que já marcou: ${c.avisos}", "Tem mais de uma opção com \"portuguesa\"" in c.avisos)
        assertEquals(listOf("sab.calabresa"), c.p.montagem.marcados)
        c.diz("portuguesa paulista")
        assertEquals(listOf("sab.calabresa", "sab.n0"), c.p.montagem.rascunho!!.escolhas.porEtapa["sab"])
    }

    @Test fun oQueNaoESoNomeSegueComoAntes() {
        for (fala in listOf("sem portuguesa", "calabresa e não portuguesa", "~portuguesa~", "portuguesa e mandioca", "portuguesa e voltar", "portuguesa e portuguesa", "portuguesa, sou alérgico a ovo", "mandioca")) {
            val c = naGrande().diz(fala)
            assertFalse("$fala: ${c.avisos}", "Tem mais de uma opção" in c.avisos)
            assertTrue(fala, c.p.montagem.marcados.isEmpty())
        }
    }

    @Test fun comInterrogacaoNaoEscolheNemMarca() {
        val c = naGrande().diz("tem portuguesa?")
        assertTrue(c.p.montagem.marcados.isEmpty()); assertEquals("sab", c.p.montagem.etapaId)
    }

    /** Os nomes estão na lista: dizer que não estão seria falso. O que não cabe é a quantidade. */
    @Test fun maisNomesDoQueCabemDizQuantosCabem() {
        fun confere(c: Fechando, fala: String, aviso: String) {
            val marcados = c.p.montagem.marcados
            c.diz(fala); assertEquals(fala, aviso, c.avisos); assertEquals(fala, marcados, c.p.montagem.marcados); assertEquals(fala, "sab", c.p.montagem.etapaId)
        }
        val soUm = Avisos.motivo(MotivoRuim.PASSOU, Limite(1, 1), ""); val ateDois = Avisos.motivo(MotivoRuim.PASSOU, Limite(1, 2), "")
        for (fala in listOf("calabresa e portuguesa", "calabresa e frango", "calabresa e portuguesa especial")) confere(Fechando(duas).comeca().faz("Pizza", "Broto"), fala, soUm)
        for (fala in listOf("calabresa, portuguesa e frango", "calabresa, frango e portuguesa especial")) confere(naGrande(), fala, ateDois)
        confere(naGrande().diz("calabresa"), "frango e portuguesa", ateDois)
    }
}

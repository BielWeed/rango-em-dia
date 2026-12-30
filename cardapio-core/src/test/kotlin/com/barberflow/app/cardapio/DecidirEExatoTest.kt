package com.barberflow.app.cardapio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Procurar aceita palavra parecida; decidir, só o número ou a palavra exata da opção. */
class DecidirEExatoTest {
    private val quase = listOf("sin", "confima", "pixx", "parmejiana", "calabreza", "cancela tudo nao", "dinhero", "entrgar")
    /** Aqui o cliente digita à vontade: o endereço, o troco e o recado não são escolha de opção. */
    private val digitadas = setOf(Parte.ENDERECO, Parte.OBSERVACAO, Parte.TROCO)

    @Test fun emTodaTelaDeDecisaoOQuaseNaoDecideNemProcura() {
        val erros = ArrayList<String>(); val vistas = HashSet<String>()
        for ((nome, t) in telasDoCliente()) {
            val c = t.pedido ?: continue; val p = t.estado ?: continue
            if (estaProcurando(p)) continue
            vistas += if (p.parte == Parte.MONTANDO) p.montagem.tela.name else p.parte.name
            for (fala in quase) {
                // "Confima" é um sim claro no resumo e na conferência do endereço, e só lá.
                if (fala == "confima" && (p.parte == Parte.RESUMO || p.parte == Parte.CONFERE_ENDERECO)) continue
                if (procurarNoCardapio(p, fala, t.habitual, c.loja) != null) erros += "$nome: '$fala' virou busca"
                if (p.parte in digitadas) continue
                val a = responder(p, listOf(fala), t.habitual, c.loja)
                if (a is Andamento.Confirmado) { erros += "$nome: '$fala' confirmou o pedido"; continue }
                val d = a.pedido
                val igual = d.parte == p.parte && d.montagem.tela == p.montagem.tela && d.montagem.etapaId == p.montagem.etapaId && d.montagem.carrinho == p.montagem.carrinho &&
                    d.montagem.marcados == p.montagem.marcados && d.pagamento == p.pagamento && d.recebimento == p.recebimento && d.bairroId == p.bairroId
                if (!igual) erros += "$nome: '$fala' mudou o pedido"
            }
        }
        assertEquals(erros.take(20).joinToString("\n"), 0, erros.size)
        val faltam = setOf("QUANTAS", "QUANTIDADE", "IDADE", "ETAPA", "CARRINHO", "RECEBER", "BAIRRO", "ENDERECO", "CONFERE_ENDERECO", "PAGAMENTO", "TROCO", "RESUMO") - vistas
        assertEquals("decisão por onde o teste não passou", emptySet<String>(), faltam)
    }

    /** Quem compara nomes é só a busca, e quem chama a busca de fora é só a porta que barra as decisões. */
    @Test fun soABuscaUsaAComparacaoDeNomes() {
        val pasta = listOf(File("src/main/kotlin"), File("cardapio-core/src/main/kotlin")).first { it.isDirectory }
        val fontes = pasta.walkTopDown().filter { it.extension == "kt" && it.parentFile.name != "nomes" }.toList()
        assertTrue(fontes.size > 10)
        assertEquals(listOf("Busca.kt"), fontes.filter { "findByName" in it.readText() || "cardapio.nomes" in it.readText() }.map { it.name })
        val android = File(pasta, "../../../../android-app/src/main/java").canonicalFile
        assertTrue(android.path, android.isDirectory)
        assertEquals(emptyList<String>(), android.walkTopDown().filter { it.extension == "kt" && "cardapio.nomes" in it.readText() }.map { it.name }.toList())
    }

    private fun comParmegiana() = hamburguer().let { h -> h.copy(itens = h.itens + Item("parm", "cat", "Parmegiana de frango", precoCents = 3_200, ordem = 5)) }
    private fun procurando(fala: String) = Fechando(comParmegiana()).comeca().let { c -> c to requireNotNull(procurarNoCardapio(c.p, fala, null, c.loja)).pedido }

    @Test fun voceQuisDizerSoAceitaNumeroSimNaoOuONomeInteiro() {
        val (c, p) = procurando("parmejiana"); assertEquals(TipoDeAchado.QUIS_DIZER, p.montagem.tipoDeAchado); assertFalse(estaProcurando(p))
        for (fala in listOf("sin", "s", "parmegiana", "parmejiana", "parmegiana de", "simm", "pode ser", "sim?", "sim, sem cebola")) {
            val a = responder(p, listOf(fala), null, c.loja) as Andamento.Falar
            assertFalse(fala, a.entendeu); assertEquals(fala, Tela.BUSCA, a.pedido.montagem.tela); assertEquals(fala, p.montagem.achados, a.pedido.montagem.achados)
            assertTrue(fala, a.pedido.montagem.carrinho.isEmpty()); assertNull(fala, procurarNoCardapio(p, fala, null, c.loja))
        }
        for (fala in listOf("1", "sim", "Sim", "ok", "confima", "👍", "Parmegiana de frango")) assertFalse(fala, responder(p, listOf(fala), null, c.loja).pedido.montagem.tela == Tela.BUSCA)
        for (fala in listOf("2", "não", "nao")) { val d = responder(p, listOf(fala), null, c.loja).pedido.montagem; assertFalse(fala, d.tela == Tela.BUSCA); assertTrue(fala, d.carrinho.isEmpty()) }
    }

    /** Fora do resumo, do endereço e do "você quis dizer?", o sim solto não paga, não soma, não entrega e não apaga. */
    @Test fun oSimClaroSoValeOndeHaUmaCoisaParaConfirmar() {
        for (parte in listOf(Parte.PAGAMENTO, Parte.RECEBER, Parte.BAIRRO)) for (t in telasDoCliente().values) {
            val c = t.pedido ?: continue; val p = t.estado ?: continue
            if (p.parte != parte) continue
            for (fala in listOf("ok", "pode seguir", "👍", "confirma")) {
                val d = responder(p, listOf(fala), t.habitual, c.loja).pedido
                assertEquals("$parte $fala", listOf(p.parte, p.pagamento, p.recebimento, p.bairroId), listOf(d.parte, d.pagamento, d.recebimento, d.bairroId))
            }
        }
        val varios = Fechando(hamburguer().comBebidas()).comeca().let { c -> c to requireNotNull(procurarNoCardapio(c.p, "bebida", null, c.loja)).pedido }
        assertEquals("entre vários o sim não escolhe", Tela.BUSCA, responder(varios.second, listOf("sim"), null, varios.first.loja).pedido.montagem.tela)
    }

    @Test fun nasListasEleProcura() {
        val c = Fechando(comParmegiana()).comeca()
        assertTrue(estaProcurando(c.p)); assertNotNull(procurarNoCardapio(c.p, "parmejiana", null, c.loja))
        val fim = noResumo()
        assertNull(procurarNoCardapio(fim.p, "parmegiana", null, fim.loja)); assertNull(procurarNoCardapio(noResumo().faz("Mudar").p, "marmita", null, fim.loja))
    }

    @Test fun alergiaRecadoESaudeNaoViramBusca() {
        val loja = Fechando(comParmegiana()).loja
        for (fala in listOf(
            "sem cebola", "não gosto de cebola", "tenho alergia a camarão", "sou vegana", "sou vegetariana", "minha filha é celíaca", "minha vó tem crohn", "não posso com lactose",
            "tira o frango", "parmegiana para amanhã às 19h", "sem glúten",
        )) assertFalse(fala, podeProcurar(fala, loja))
        for (fala in listOf("parmejiana", "quero uma parmegiana", "vegetariano", "tem opção vegetariana?", "opção vegana", "bebida")) assertTrue(fala, podeProcurar(fala, loja))
    }
}

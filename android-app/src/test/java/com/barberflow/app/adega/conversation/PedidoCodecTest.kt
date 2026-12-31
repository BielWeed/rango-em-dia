package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.Andamento
import com.barberflow.app.cardapio.ComoVeio
import com.barberflow.app.cardapio.EmConferencia
import com.barberflow.app.cardapio.Mudanca
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Tela
import com.barberflow.app.cardapio.TipoDeAchado
import com.barberflow.app.cardapio.fazerPedido
import com.barberflow.app.cardapio.repetirUltimo
import com.barberflow.app.cardapio.responder
import java.time.Instant
import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Com o JSON de verdade do Android: o da biblioteca de testes aceita coisas que ele recusa. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class PedidoCodecTest {
    private val agora: Instant = Instant.parse("2026-12-25T15:00:00Z")

    private fun volta(p: Pedido): Pedido = PedidoCodec.decode(JSONObject(PedidoCodec.encode(p).toString()))

    /** Conversas ao acaso; cada estado precisa voltar igual. */
    @Test fun todoEstadoVoltaIgual() {
        val partes = mutableSetOf<Parte>(); var estados = 0
        for (modelo in listOf("marmita", "pizza", "hamburguer", "salgados", "acai")) {
            val loja = SampleRestaurante.loja(SampleRestaurante.cardapio(modelo), agora)
            repeat(40) { semente ->
                val r = Random(semente); var p = Pedido(); var a: Andamento = fazerPedido(p, null, loja)
                repeat(40) {
                    p = a.pedido; assertEquals(p, volta(p)); partes += p.parte; estados++
                    val atual = a
                    a = if (atual !is Andamento.Falar) fazerPedido(p, null, loja) else responder(p, listOf(when {
                        p.parte == Parte.ENDERECO -> "Rua das Flores, 120"
                        p.parte == Parte.TROCO -> "500"
                        p.parte == Parte.OBSERVACAO -> "mandar talher"
                        atual.fala.opcoes.isEmpty() -> List(p.montagem.escolhidos.size.coerceAtLeast(1)) { "2" }.joinToString(" ")
                        r.nextInt(3) == 0 -> "1"
                        else -> "${r.nextInt(1, atual.fala.opcoes.size + 1)}"
                    }), null, loja)
                }
            }
        }
        assertTrue("$partes", partes.containsAll(Parte.entries - Parte.IGUAL)); assertTrue(estados > 5_000)
    }

    private fun comUmaLinha(): Pedido {
        val loja = SampleRestaurante.loja(SampleRestaurante.cardapio("marmita"), agora)
        var p = fazerPedido(Pedido(), null, loja).pedido
        for (r in listOf("1", "2", "1", "1 2", "pronto")) p = responder(p, listOf(r), null, loja).pedido
        assertEquals(1, p.montagem.carrinho.size)
        return p
    }

    @Test fun conferenciaComTodasAsMudancas() {
        val p = comUmaLinha(); val linha = p.montagem.carrinho.single()
        val k = EmConferencia(
            fila = listOf(linha), originais = listOf(linha, linha), repetindo = true, idadeAntes = false, atual = linha,
            observacao = "sou alérgica a camarão",
            mudancas = listOf(
                Mudanca.Preco("A", 1, 2), Mudanca.Saiu("B"), Mudanca.Acabou("C", listOf("x", "y")), Mudanca.SoMaior("D"), Mudanca.Refeita("E"), Mudanca.NaoDaParaTirar("F", "cebola"),
            ),
        )
        val com = p.copy(montagem = p.montagem.copy(conferencia = k, maiorDeIdade = null))
        assertEquals(com, volta(com))
    }

    @Test fun campoDesconhecidoEIgnorado() {
        val p = comUmaLinha()
        assertEquals(p, PedidoCodec.decode(PedidoCodec.encode(p).put("campoDeAmanha", 1)))
    }

    /** Atualizar o aplicativo no meio de uma conversa não pode apagar o pedido de ninguém. */
    @Test fun conversaGuardadaPelaVersaoAnteriorAbre() {
        val p = comUmaLinha().copy(endereco = "Rua das Flores, 120")
        val velho = PedidoCodec.encode(p).apply { remove("enderecoConferido"); getJSONObject("montagem").apply { remove("marcados"); remove("lidos") } }
        assertEquals(p.copy(montagem = p.montagem.copy(lidos = emptyList())), PedidoCodec.decode(velho)); assertEquals("pede para conferir uma vez", false, PedidoCodec.decode(velho).enderecoConferido)
        // Rascunho no meio da montagem, sem o campo `perguntadas` que entrou junto do Voltar.
        val loja = SampleRestaurante.loja(SampleRestaurante.cardapio("marmita"), agora)
        var montando = fazerPedido(Pedido(), null, loja).pedido
        for (r in listOf("1", "2", "1")) montando = responder(montando, listOf(r), null, loja).pedido
        assertTrue(montando.montagem.rascunho!!.perguntadas.isNotEmpty())
        assertEquals(montando, volta(montando))
        val rascunhoVelho = PedidoCodec.encode(montando).apply { getJSONObject("montagem").getJSONObject("rascunho").remove("perguntadas") }
        assertEquals(emptyList<String>(), PedidoCodec.decode(rascunhoVelho).montagem.rascunho!!.perguntadas)
    }

    @Test fun oQueNaoFechaERecusado() {
        val p = comUmaLinha()
        fun recusa(nome: String, estraga: (JSONObject) -> Unit) {
            val j = PedidoCodec.encode(p).also(estraga)
            assertTrue(nome, runCatching { PedidoCodec.decode(j) }.isFailure)
        }
        fun linha(j: JSONObject) = j.getJSONObject("montagem").getJSONArray("carrinho").getJSONObject(0)
        recusa("quantidade zero") { linha(it).put("quantidade", 0) }
        recusa("quantidade cem") { linha(it).put("quantidade", 100) }
        recusa("preço negativo") { linha(it).put("unidadeCents", -1) }
        recusa("preço em texto") { linha(it).put("unidadeCents", "2200") }
        recusa("31 linhas") { j -> val c = j.getJSONObject("montagem").getJSONArray("carrinho"); repeat(30) { c.put(linha(j)) } }
        recusa("tela desconhecida") { it.getJSONObject("montagem").put("tela", "OUTRA") }
        recusa("resumo sem total") { it.put("parte", "RESUMO") }
        recusa("sem montagem") { it.remove("montagem") }
    }

    @Test fun linhaDoPedidoGravado() {
        val linha = comUmaLinha().montagem.carrinho.single()
        assertEquals(linha, PedidoCodec.decodeLinha(PedidoCodec.encodeLinha(linha)))
        for (ruim in listOf(null, "", "{}", "[]", "marmita", """{"itemId":"x"}""")) assertNull(ruim, PedidoCodec.decodeLinha(ruim))
    }

    /** Pastel e esfirra de carne: a categoria vai num campo próprio, e o nome gravado fica como sempre foi. */
    @Test fun aCategoriaDoNomeRepetidoVaiAParteESobreviveAGravacao() {
        val umaSo = comUmaLinha(); val nome = umaSo.montagem.carrinho.single().retrato.nome
        assertEquals("sem repetição, nada novo é gravado", false, JSONObject(PedidoCodec.encodeLinha(umaSo.montagem.carrinho.single())).has("categoria"))
        val base = SampleRestaurante.cardapio("marmita"); val item = base.itens.first { it.id == umaSo.montagem.carrinho.single().itemId }
        val repetido = base.copy(categorias = base.categorias + base.categorias.first().copy(id = "fit", nome = "Linha leve", ordem = 99), itens = base.itens + item.copy(id = "fit", categoriaId = "fit"))
        val p = (repetirUltimo(umaSo.montagem.carrinho, emptyList(), Pedido(), null, SampleRestaurante.loja(repetido, agora)) as Andamento.Falar).also { assertEquals(emptyList<String>(), it.fala.avisos) }.pedido
        val gravada = PedidoCodec.encodeLinha(p.montagem.carrinho.single())
        assertEquals(nome, JSONObject(gravada).getString("nome")); assertEquals(base.categorias.first { it.id == item.categoriaId }.nome, JSONObject(gravada).getString("categoria"))
        assertEquals(p, volta(p)); assertEquals(p.montagem.carrinho.single(), PedidoCodec.decodeLinha(gravada))
        // Conversa ou pedido de antes do campo: abre, e é a mesma linha.
        assertEquals(umaSo.montagem.carrinho.single(), PedidoCodec.decodeLinha(JSONObject(gravada).apply { remove("categoria") }.toString()))
    }

    @Test fun estadoDaConversaGuardaOPedido() {
        val s = OrderConversationState(step = OrderStep.PEDIDO, orderKey = "k", pedido = comUmaLinha())
        assertEquals(s, OrderStateCodec.decode(OrderStateCodec.encode(s)) { "nova" })
        val quebrado = OrderStateCodec.encode(s).replace("\"quantidade\":1", "\"quantidade\":0")
        assertNotEquals("o teste precisa mesmo estragar", OrderStateCodec.encode(s), quebrado)
        assertEquals("meio pedido é pior que nenhum", OrderConversationState(orderKey = "nova"), OrderStateCodec.decode(quebrado) { "nova" })
    }

    /** O recado do último pedido sobrevive à gravação, no meio da conferência e no resumo; conversa de antes dele abre sem os campos. */
    @Test fun oRecadoTrazidoSobreviveEConversaAntigaAbre() {
        val linha = comUmaLinha().montagem.carrinho.single()
        val k = EmConferencia(fila = listOf(linha), originais = emptyList(), repetindo = true, idadeAntes = null, observacao = "sou alérgica a camarão")
        val p = comUmaLinha().let { it.copy(observacao = "sou alérgica a camarão", observacaoTrazida = "sou alérgica a camarão", montagem = it.montagem.copy(conferencia = k)) }
        assertEquals(p, volta(p))
        val velho = PedidoCodec.encode(p).apply { remove("observacaoTrazida"); getJSONObject("montagem").getJSONObject("conferencia").remove("observacao") }
        assertEquals(p.copy(observacaoTrazida = "", montagem = p.montagem.copy(conferencia = k.copy(observacao = ""))), PedidoCodec.decode(velho))
        for (como in ComoVeio.entries) assertEquals(p.copy(comoVeio = como), volta(p.copy(comoVeio = como)))
        assertEquals("o estado de antes do campo é o do último pedido", ComoVeio.DO_ULTIMO, PedidoCodec.decode(PedidoCodec.encode(p.copy(comoVeio = ComoVeio.DESTA_CONVERSA)).apply { remove("comoVeio") }).comoVeio)
        val sem = PedidoCodec.encode(comUmaLinha()); assertEquals("de onde veio só é gravado quando muda", false, sem.has("comoVeio")); assertEquals("sem recado trazido, nada novo é gravado", false, sem.has("observacaoTrazida"))
    }

    /** "10 vezes mesmo?" no meio da conversa: o número à espera sobrevive à gravação, e a conversa de antes dele continua abrindo. */
    /** A frase do começo sobrevive à gravação; conversa de antes dela abre sem o campo. */
    @Test fun aFraseDoComecoSobreviveEConversaAntigaAbre() {
        val p = comUmaLinha().copy(fraseDoComeco = "2 marmitas sem cebola")
        assertEquals(p, volta(p))
        assertEquals(false, PedidoCodec.encode(comUmaLinha()).has("fraseDoComeco"))
        assertEquals("", PedidoCodec.decode(PedidoCodec.encode(p).apply { remove("fraseDoComeco") }).fraseDoComeco)
        assertTrue(runCatching { PedidoCodec.decode(PedidoCodec.encode(p).put("fraseDoComeco", 1)) }.isFailure)
    }

    @Test fun quantidadeAEsperaSobreviveEConversaAntigaAbre() {
        val base = comUmaLinha()
        val p = base.copy(montagem = base.montagem.copy(tela = com.barberflow.app.cardapio.Tela.QUANTIDADE, linha = 0, aConfirmar = listOf(10), totaisPerguntados = listOf(12_000L)))
        assertEquals(p, volta(p))
        assertEquals(false, PedidoCodec.encode(base).getJSONObject("montagem").has("totaisPerguntados"))
        val semTotal = PedidoCodec.encode(p).apply { getJSONObject("montagem").remove("totaisPerguntados") }
        assertEquals(emptyList<Long>(), PedidoCodec.decode(semTotal).montagem.totaisPerguntados)
        for (ruim in listOf<Any>(-1, "10", 1.5, 100_000_001L)) {
            val j = PedidoCodec.encode(p).apply { getJSONObject("montagem").put("totaisPerguntados", org.json.JSONArray().put(ruim)) }
            assertTrue("$ruim", runCatching { PedidoCodec.decode(j) }.isFailure)
        }
        assertEquals("sem pergunta, o campo nem é gravado", false, PedidoCodec.encode(base).getJSONObject("montagem").has("aConfirmar"))
        val velho = PedidoCodec.encode(p).apply { getJSONObject("montagem").remove("aConfirmar") }
        assertEquals(emptyList<Int>(), PedidoCodec.decode(velho).montagem.aConfirmar)
        for (ruim in listOf<Any>(0, 100, -1, "10")) {
            val j = PedidoCodec.encode(p).apply { getJSONObject("montagem").put("aConfirmar", org.json.JSONArray().put(ruim)) }
            assertTrue("$ruim", runCatching { PedidoCodec.decode(j) }.isFailure)
        }
    }

    /** A marca de quem veio de "Repetir o último" sobrevive à gravação. Conversa de antes dela lê a tela curta. */
    @Test fun aMarcaDoRepetirSobreviveEConversaAntigaAbre() {
        val p = comUmaLinha().copy(parte = Parte.IGUAL, veioDoRepetir = true)
        assertEquals(p, volta(p)); assertEquals("só é gravada quando vale", false, PedidoCodec.encode(comUmaLinha()).has("veioDoRepetir"))
        assertEquals(p.copy(veioDoRepetir = false), PedidoCodec.decode(PedidoCodec.encode(p).apply { remove("veioDoRepetir") }))
        assertTrue(runCatching { PedidoCodec.decode(PedidoCodec.encode(p).put("veioDoRepetir", "sim")) }.isFailure)
    }

    /** A busca por nome sobrevive à gravação; pedido sem busca não ganha campos novos e conversa antiga abre igual. */
    @Test fun buscaSobreviveAGravacaoEConversaAntigaAbre() {
        val base = comUmaLinha()
        val semBusca = PedidoCodec.encode(base).getJSONObject("montagem")
        assertEquals("sem busca, não grava achados", false, semBusca.has("achados"))
        assertEquals("sem busca, não grava procurado", false, semBusca.has("procurado"))
        assertEquals("sem busca, não grava tipoDeAchado", false, semBusca.has("tipoDeAchado"))

        for (tipo in TipoDeAchado.entries) {
            val p = base.copy(
                montagem = base.montagem.copy(
                    tela = Tela.BUSCA,
                    achados = listOf("item:marmita", "sabor:pizza:sab.calabresa"),
                    procurado = "vegetariano",
                    tipoDeAchado = tipo,
                ),
            )
            assertEquals("$tipo", p, volta(p))
        }

        val comBusca = base.copy(
            montagem = base.montagem.copy(
                tela = Tela.BUSCA,
                achados = listOf("item:marmita"),
                procurado = "marmita",
                tipoDeAchado = TipoDeAchado.EXATO,
            ),
        )
        val velho = PedidoCodec.encode(comBusca).apply {
            getJSONObject("montagem").apply {
                remove("achados")
                remove("procurado")
                remove("tipoDeAchado")
            }
        }
        val lidoVelho = PedidoCodec.decode(velho).montagem
        assertEquals(emptyList<String>(), lidoVelho.achados)
        assertEquals("", lidoVelho.procurado)
        assertNull(lidoVelho.tipoDeAchado)

        for ((nome, estraga) in listOf<Pair<String, (JSONObject) -> Unit>>(
            "tipoDeAchado desconhecido" to { it.put("tipoDeAchado", "OUTRO") },
            "achados não é lista" to { it.put("achados", "item:x") },
            "achados com número" to { it.put("achados", org.json.JSONArray().put(1)) },
            "procurado numérico" to { it.put("procurado", 123) },
        )) {
            val j = PedidoCodec.encode(comBusca).apply { estraga(getJSONObject("montagem")) }
            assertTrue(nome, runCatching { PedidoCodec.decode(j) }.isFailure)
        }
    }

    @Test
    fun itemDePedidoComListaDentroDeListaSemFimNaoDerrubaOAplicativo() {
        val fundo = 100_000
        val texto = """{"v":1,"itens":""" + "[".repeat(fundo) + "]".repeat(fundo) + "}"
        assertTrue("o teste precisa estourar a pilha", runCatching { JSONObject(texto) }.exceptionOrNull() is StackOverflowError)
        assertNull(PedidoCodec.decodeLinha(texto))
    }
}

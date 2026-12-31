package com.barberflow.app.adega.data

import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Cents
import com.barberflow.app.cardapio.Contem
import com.barberflow.app.cardapio.Dias
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Ingrediente
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.MODELOS
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.montar
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private sealed interface Passo {
    data class Chave(val nome: String) : Passo
    data class Indice(val i: Int) : Passo
}

/** Com o JSON de verdade do Android: o da biblioteca de testes aceita coisas que ele recusa. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class CardapioCodecTest {
    private fun volta(c: CardapioDaCasa, turnos: List<Turno> = emptyList()): Pair<CardapioDaCasa, List<Turno>>? =
        CardapioCodec.decode(CardapioCodec.encode(c, turnos))

    /** Arquivo de outro aplicativo: o leitor do Android desce uma chamada por colchete e estoura a pilha, que não é Exception. */
    @Test fun listaDentroDeListaSemFimNaoDerrubaOAplicativo() {
        val fundo = 100_000
        val texto = """{"v":1,"itens":""" + "[".repeat(fundo) + "]".repeat(fundo) + "}"
        assertTrue("o teste precisa estourar a pilha", runCatching { JSONObject(texto) }.exceptionOrNull() is StackOverflowError)
        assertNull(CardapioCodec.decode(texto))
    }

    /** Retrato com TODOS os campos de TODAS as classes diferentes do padrão. */
    private fun retratoCompleto(): Pair<CardapioDaCasa, List<Turno>> {
        val cardapio = CardapioDaCasa(
            cardapios = listOf(
                Cardapio(
                    id = "c1",
                    nome = "Bebidas",
                    tipo = TipoCardapio.ACOMPANHANTE,
                    ordem = 3,
                    ativo = false,
                    fechado = Acabou(LocalDate.of(2026, 12, 25)),
                ),
            ),
            categorias = listOf(
                Categoria(
                    id = "cat1",
                    cardapioId = "c1",
                    nome = "Pizzas",
                    variosDeUmaVez = true,
                    ordem = 2,
                    ativa = false,
                ),
            ),
            itens = listOf(
                Item(
                    id = "it1",
                    categoriaId = "cat1",
                    nome = "Pizza especial",
                    descricao = "Massa fina assada na pedra",
                    ondeFicaOPreco = OndeFicaOPreco.SABORES,
                    precoCents = 4590L,
                    contem = setOf(Contem.GLUTEN, Contem.LEITE),
                    dias = Dias(setOf(1, 3, 5)),
                    acabou = Acabou(LocalDate.of(2026, 12, 31)),
                    alcool = true,
                    retiraveis = listOf(Ingrediente("ing2", "Azeitona")),
                    ordem = 4,
                    ativo = false,
                ),
            ),
            etapas = listOf(
                Etapa(
                    id = "et1",
                    itemId = "it1",
                    tipo = TipoEtapa.SABORES,
                    nome = "sabores",
                    limite = Limite(1, 2),
                    limitePorTamanho = mapOf("tamG" to Limite(1, 3)),
                    ordem = 5,
                    ativa = false,
                    vemTudo = true,
                ),
            ),
            opcoes = listOf(
                OpcaoDaEtapa(
                    id = "op1",
                    etapaId = "et1",
                    opcaoDaCasaId = "casa1",
                    precoCents = 1200L,
                    precoPorTamanho = mapOf("tamG" to 5500L),
                    naoMistura = true,
                    grupo = "Especiais",
                    ordem = 6,
                    ativa = false,
                ),
            ),
            lista = listOf(
                OpcaoDaCasa(
                    id = "casa1",
                    nome = "Calabresa",
                    dias = Dias(setOf(5, 6, 7)),
                    acabou = Acabou(null),
                    alcool = true,
                    retiraveis = listOf(Ingrediente("ing1", "Cebola")),
                ),
            ),
        )
        val turnos = listOf(
            Turno(id = "t1", cardapioId = "c1", diaIso = 5, aceitaDe = 1080, entregaDe = 1110, aceitaAte = 1470),
        )
        return cardapio to turnos
    }

    @Test fun quinzeModelosComTurnosVaoEVoltamIguais() {
        var n = 0
        val cardapio = montar(MODELOS.map { it.id }.toSet()) { "id${++n}" }
        val turnos = cardapio.cardapios
            .filter { it.tipo == TipoCardapio.PRINCIPAL }
            .flatMapIndexed { idx, c ->
                listOf(
                    Turno("t_${idx}_1", c.id, diaIso = 1, aceitaDe = 660, entregaDe = 690, aceitaAte = 900),
                    Turno("t_${idx}_5", c.id, diaIso = 5, aceitaDe = 1080, entregaDe = 1110, aceitaAte = 1470),
                )
            }
        assertEquals(cardapio to turnos, volta(cardapio, turnos))
    }

    @Test fun retratoCompletoVaiEVoltaIgual() {
        val (cardapio, turnos) = retratoCompleto()
        assertEquals(cardapio to turnos, volta(cardapio, turnos))
    }

    @Test fun acabouSempreDataENuloSaoDistintos() {
        val data = LocalDate.of(2026, 12, 25)
        val cardapio = CardapioDaCasa(
            cardapios = listOf(
                Cardapio("c0", "Aberto", fechado = null),
                Cardapio("c1", "Fechado hoje", fechado = Acabou(data)),
                Cardapio("c2", "Fechado sempre", fechado = Acabou(null)),
            ),
            itens = listOf(
                Item("i0", "cat", "Normal", acabou = null),
                Item("i1", "cat", "Hoje", acabou = Acabou(data)),
                Item("i2", "cat", "Sempre", acabou = Acabou(null)),
            ),
            lista = listOf(
                OpcaoDaCasa("o0", "Normal", acabou = null),
                OpcaoDaCasa("o1", "Hoje", acabou = Acabou(data)),
                OpcaoDaCasa("o2", "Sempre", acabou = Acabou(null)),
            ),
        )
        val json = CardapioCodec.encode(cardapio, emptyList())
        assertEquals(cardapio to emptyList<Turno>(), CardapioCodec.decode(json))

        val raiz = JSONObject(json)
        val cs = raiz.getJSONArray("cardapios")
        assertFalse(cs.getJSONObject(0).has("fechado"))
        assertEquals("2026-12-25", cs.getJSONObject(1).getString("fechado"))
        assertEquals("SEMPRE", cs.getJSONObject(2).getString("fechado"))

        val itens = raiz.getJSONArray("itens")
        assertFalse(itens.getJSONObject(0).has("acabou"))
        assertEquals("2026-12-25", itens.getJSONObject(1).getString("acabou"))
        assertEquals("SEMPRE", itens.getJSONObject(2).getString("acabou"))

        val lista = raiz.getJSONArray("lista")
        assertFalse(lista.getJSONObject(0).has("acabou"))
        assertEquals("2026-12-25", lista.getJSONObject(1).getString("acabou"))
        assertEquals("SEMPRE", lista.getJSONObject(2).getString("acabou"))

        for (ruim in listOf("", "hoje", "sempre", "2026-02-30", "25/12/2026")) {
            val estragado = JSONObject(json)
            estragado.getJSONArray("itens").getJSONObject(1).put("acabou", ruim)
            assertNull("data inválida $ruim", CardapioCodec.decode(estragado.toString()))
        }
    }

    @Test fun precoNuloEZeroSaoDistintosEForaDaFaixaNaoAbre() {
        val cardapio = CardapioDaCasa(
            itens = listOf(
                Item("iNull", "cat", "Sem preço", precoCents = null),
                Item("iZero", "cat", "Grátis", precoCents = 0L),
                Item("iMax", "cat", "Teto", precoCents = Cents.MAX),
            ),
            opcoes = listOf(
                OpcaoDaEtapa("oNull", "et", "oc", precoCents = null),
                OpcaoDaEtapa("oZero", "et", "oc", precoCents = 0L, precoPorTamanho = mapOf("p" to 0L, "g" to Cents.MAX)),
            ),
        )
        val json = CardapioCodec.encode(cardapio, emptyList())
        assertEquals(cardapio to emptyList<Turno>(), CardapioCodec.decode(json))

        val raiz = JSONObject(json)
        assertFalse(raiz.getJSONArray("itens").getJSONObject(0).has("precoCents"))
        assertEquals(0, raiz.getJSONArray("itens").getJSONObject(1).getInt("precoCents"))
        assertFalse(raiz.getJSONArray("opcoes").getJSONObject(0).has("precoCents"))
        assertEquals(0, raiz.getJSONArray("opcoes").getJSONObject(1).getInt("precoCents"))

        for (fora in listOf(-1L, Cents.MAX + 1L)) {
            assertNull("item $fora", volta(CardapioDaCasa(itens = listOf(Item("i", "c", "X", precoCents = fora)))))
            assertNull("opção $fora", volta(CardapioDaCasa(opcoes = listOf(OpcaoDaEtapa("o", "e", "oc", precoCents = fora)))))
            assertNull(
                "mapa $fora",
                volta(CardapioDaCasa(opcoes = listOf(OpcaoDaEtapa("o", "e", "oc", precoPorTamanho = mapOf("g" to fora))))),
            )
        }
    }

    @Test fun diasOrdenadosEContemValidamValores() {
        val cardapio = CardapioDaCasa(
            itens = listOf(
                Item("i1", "cat", "Item", dias = Dias(setOf(7, 2, 5)), contem = Contem.entries.toSet()),
            ),
        )
        val json = CardapioCodec.encode(cardapio, emptyList())
        assertEquals(cardapio to emptyList<Turno>(), CardapioCodec.decode(json))

        val diasJson = JSONObject(json).getJSONArray("itens").getJSONObject(0).getJSONArray("dias")
        assertEquals(listOf(2, 5, 7), List(diasJson.length()) { diasJson.getInt(it) })

        for (diasRuins in listOf(JSONArray(), JSONArray(listOf(0)), JSONArray(listOf(8)), JSONArray(listOf("1")))) {
            val j = JSONObject(json)
            j.getJSONArray("itens").getJSONObject(0).put("dias", diasRuins)
            assertNull("dias $diasRuins", CardapioCodec.decode(j.toString()))
        }

        val contemDesconhecido = JSONObject(json).also {
            it.getJSONArray("itens").getJSONObject(0).put("contem", JSONArray(listOf("GLUTEN", "LACTOSE")))
        }
        assertNull(CardapioCodec.decode(contemDesconhecido.toString()))
    }

    @Test fun camposPadraoSaoOmitidosNoEncodeEAusentesUsamPadrao() {
        assertEquals("""{"v":1}""", CardapioCodec.encode(CardapioDaCasa(), emptyList()))
        assertEquals(CardapioDaCasa() to emptyList<Turno>(), CardapioCodec.decode("""{"v":1}"""))

        val minimo = CardapioDaCasa(
            cardapios = listOf(Cardapio("c1", "Almoço")),
            categorias = listOf(Categoria("cat1", "c1", "Pratos")),
            itens = listOf(Item("i1", "cat1", "Prato feito")),
            etapas = listOf(Etapa("e1", "i1", TipoEtapa.ESCOLHA, "molho", Limite(0, 1))),
            opcoes = listOf(OpcaoDaEtapa("o1", "e1", "oc1")),
            lista = listOf(OpcaoDaCasa("oc1", "Barbecue")),
        )
        val json = CardapioCodec.encode(minimo, emptyList())
        assertEquals(minimo to emptyList<Turno>(), CardapioCodec.decode(json))

        val raiz = JSONObject(json)
        assertFalse(raiz.has("turnos"))
        assertEquals(setOf("id", "nome"), raiz.getJSONArray("cardapios").getJSONObject(0).keys().asSequence().toSet())
        assertEquals(setOf("id", "cardapioId", "nome"), raiz.getJSONArray("categorias").getJSONObject(0).keys().asSequence().toSet())
        assertEquals(setOf("id", "categoriaId", "nome"), raiz.getJSONArray("itens").getJSONObject(0).keys().asSequence().toSet())
        assertEquals(setOf("id", "itemId", "tipo", "nome", "limite"), raiz.getJSONArray("etapas").getJSONObject(0).keys().asSequence().toSet())
        assertEquals(setOf("id", "etapaId", "opcaoDaCasaId"), raiz.getJSONArray("opcoes").getJSONObject(0).keys().asSequence().toSet())
        assertEquals(setOf("id", "nome"), raiz.getJSONArray("lista").getJSONObject(0).keys().asSequence().toSet())
    }

    @Test fun trocarCadaCampoPorTipoErradoDevolveNull() {
        val (cardapio, turnos) = retratoCompleto()
        val jsonBase = CardapioCodec.encode(cardapio, turnos)
        val alvos = mutableListOf<Pair<List<Passo>, Any>>()
        coletarCaminhos(JSONObject(jsonBase), emptyList(), alvos)
        assertTrue("esperado percorrer todo o retrato, achou ${alvos.size}", alvos.size >= 80)

        for ((caminho, original) in alvos) {
            for (errado in tiposErrados(original)) {
                val copia = JSONObject(jsonBase)
                trocar(copia, caminho, errado)
                assertNull("caminho=$caminho errado=$errado", CardapioCodec.decode(copia.toString()))
            }
        }
    }

    @Test fun ausenciaDeCampoObrigatorioDevolveNull() {
        val (cardapio, turnos) = retratoCompleto()
        val jsonBase = CardapioCodec.encode(cardapio, turnos)
        val obrigatorios = listOf(
            listOf("v"),
            listOf("cardapios", 0, "id"),
            listOf("cardapios", 0, "nome"),
            listOf("categorias", 0, "id"),
            listOf("categorias", 0, "cardapioId"),
            listOf("categorias", 0, "nome"),
            listOf("lista", 0, "id"),
            listOf("lista", 0, "nome"),
            listOf("lista", 0, "retiraveis", 0, "id"),
            listOf("lista", 0, "retiraveis", 0, "nome"),
            listOf("itens", 0, "id"),
            listOf("itens", 0, "categoriaId"),
            listOf("itens", 0, "nome"),
            listOf("itens", 0, "retiraveis", 0, "id"),
            listOf("itens", 0, "retiraveis", 0, "nome"),
            listOf("etapas", 0, "id"),
            listOf("etapas", 0, "itemId"),
            listOf("etapas", 0, "tipo"),
            listOf("etapas", 0, "nome"),
            listOf("etapas", 0, "limite"),
            listOf("etapas", 0, "limite", "min"),
            listOf("etapas", 0, "limite", "max"),
            listOf("etapas", 0, "limitePorTamanho", "tamG", "min"),
            listOf("etapas", 0, "limitePorTamanho", "tamG", "max"),
            listOf("opcoes", 0, "id"),
            listOf("opcoes", 0, "etapaId"),
            listOf("opcoes", 0, "opcaoDaCasaId"),
            listOf("turnos", 0, "id"),
            listOf("turnos", 0, "cardapioId"),
            listOf("turnos", 0, "diaIso"),
            listOf("turnos", 0, "aceitaDe"),
            listOf("turnos", 0, "entregaDe"),
            listOf("turnos", 0, "aceitaAte"),
        )
        for (caminho in obrigatorios) {
            val copia = JSONObject(jsonBase)
            remover(copia, caminho)
            assertNull("sem $caminho", CardapioCodec.decode(copia.toString()))
        }
    }

    @Test fun entradasInvalidasEVersaoDesconhecidaDevolvemNull() {
        val invalidos = listOf(
            null,
            "",
            "   ",
            "{}",
            "[]",
            "cardapio",
            """{"v":0}""",
            """{"v":2}""",
            """{"v":"1"}""",
            """{"v":null}""",
            """{"v":1""",
        )
        for (ruim in invalidos) {
            assertNull("entrada=$ruim", CardapioCodec.decode(ruim))
        }
    }

    @Test fun campoDesconhecidoEIgnorado() {
        val (cardapio, turnos) = retratoCompleto()
        val comExtra = JSONObject(CardapioCodec.encode(cardapio, turnos)).put("campoDeAmanha", 1)
        assertEquals(cardapio to turnos, CardapioCodec.decode(comExtra.toString()))
    }

    @Test fun vemTudoSoGravaQuandoVerdadeiroEAusenteLeFalso() {
        val comVemTudo = CardapioDaCasa(
            etapas = listOf(
                Etapa("e1", "i1", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 3), ativa = false, vemTudo = true),
                Etapa("e2", "i1", TipoEtapa.ESCOLHA, "mistura", Limite(1, 1)),
            ),
        )
        val json = CardapioCodec.encode(comVemTudo, emptyList())
        assertEquals(comVemTudo to emptyList<Turno>(), CardapioCodec.decode(json))

        val etapasJson = JSONObject(json).getJSONArray("etapas")
        assertTrue(etapasJson.getJSONObject(0).getBoolean("vemTudo"))
        assertFalse(etapasJson.getJSONObject(0).getBoolean("ativa"))
        assertFalse(etapasJson.getJSONObject(1).has("vemTudo"))

        // JSON antigo sem o campo vemTudo volta igual com vemTudo = false e regrava sem o campo.
        val antigo = """{"v":1,"etapas":[{"id":"e2","itemId":"i1","tipo":"ESCOLHA","nome":"mistura","limite":{"min":1,"max":1}}]}"""
        val esperadoAntigo = CardapioDaCasa(
            etapas = listOf(Etapa("e2", "i1", TipoEtapa.ESCOLHA, "mistura", Limite(1, 1))),
        )
        assertEquals(esperadoAntigo to emptyList<Turno>(), CardapioCodec.decode(antigo))
        assertEquals(antigo, CardapioCodec.encode(esperadoAntigo, emptyList()))

        for (ruim in listOf("true", 1, JSONObject.NULL)) {
            val estragado = JSONObject(json)
            estragado.getJSONArray("etapas").getJSONObject(0).put("vemTudo", ruim)
            assertNull("vemTudo inválido $ruim", CardapioCodec.decode(estragado.toString()))
        }
    }

    @Test fun saborMaisCaroSoGravaQuandoLigadoECopiaAntigaAbreNaMedia() {
        fun pizza(maisCaro: Boolean) = CardapioDaCasa(itens = listOf(Item("p", "c", "Pizza", ondeFicaOPreco = OndeFicaOPreco.SABORES, saborMaisCaro = maisCaro)))
        val json = CardapioCodec.encode(pizza(true), emptyList())
        assertTrue(JSONObject(json).getJSONArray("itens").getJSONObject(0).getBoolean("saborMaisCaro"))
        assertEquals(pizza(true) to emptyList<Turno>(), CardapioCodec.decode(json))

        val antigo = CardapioCodec.encode(pizza(false), emptyList())
        assertFalse("quem não escolheu grava como antes", antigo.contains("saborMaisCaro"))
        assertEquals(pizza(false) to emptyList<Turno>(), CardapioCodec.decode(antigo))

        for (ruim in listOf("true", 1, JSONObject.NULL)) {
            val estragado = JSONObject(json)
            estragado.getJSONArray("itens").getJSONObject(0).put("saborMaisCaro", ruim)
            assertNull("saborMaisCaro inválido $ruim", CardapioCodec.decode(estragado.toString()))
        }
    }

    private fun coletarCaminhos(no: Any, atual: List<Passo>, destino: MutableList<Pair<List<Passo>, Any>>) {
        when (no) {
            is JSONObject -> for (k in no.keys().asSequence()) {
                val v = no.get(k)
                val caminho = atual + Passo.Chave(k)
                destino += caminho to v
                coletarCaminhos(v, caminho, destino)
            }
            is JSONArray -> for (i in 0 until no.length()) {
                val v = no.get(i)
                val caminho = atual + Passo.Indice(i)
                destino += caminho to v
                coletarCaminhos(v, caminho, destino)
            }
        }
    }

    private fun tiposErrados(atual: Any): List<Any> = when (atual) {
        is String -> listOf(123, true, JSONObject(), JSONArray(), JSONObject.NULL)
        is Int, is Long -> listOf("1", 1.5, true, JSONObject(), JSONArray(), JSONObject.NULL)
        is Boolean -> listOf("true", 1, JSONObject(), JSONArray(), JSONObject.NULL)
        is JSONObject -> listOf("x", 1, true, JSONArray(), JSONObject.NULL)
        is JSONArray -> listOf("x", 1, true, JSONObject(), JSONObject.NULL)
        else -> error("tipo inesperado no JSON: ${atual::class}")
    }

    private fun trocar(raiz: JSONObject, caminho: List<Passo>, valor: Any) {
        var atual: Any = raiz
        for (passo in caminho.dropLast(1)) {
            atual = when (passo) {
                is Passo.Chave -> (atual as JSONObject).get(passo.nome)
                is Passo.Indice -> (atual as JSONArray).get(passo.i)
            }
        }
        when (val ultimo = caminho.last()) {
            is Passo.Chave -> (atual as JSONObject).put(ultimo.nome, valor)
            is Passo.Indice -> (atual as JSONArray).put(ultimo.i, valor)
        }
    }

    private fun remover(raiz: JSONObject, caminho: List<Any>) {
        var atual: Any = raiz
        for (passo in caminho.dropLast(1)) {
            atual = when (passo) {
                is String -> (atual as JSONObject).get(passo)
                is Int -> (atual as JSONArray).get(passo)
                else -> error("passo inválido: $passo")
            }
        }
        val alvo = atual as JSONObject
        val chave = caminho.last() as String
        assertTrue("chave $chave precisava existir em $caminho", alvo.has(chave))
        alvo.remove(chave)
    }
}

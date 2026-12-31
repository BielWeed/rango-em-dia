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
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.Turno
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/**
 * Retrato do cardápio da casa e dos seus turnos em JSON com versão.
 * [decode] nunca lança e nunca adivinha: tipo errado, campo obrigatório ausente ou versão desconhecida devolvem `null`.
 */
internal object CardapioCodec {
    private const val VERSAO = 1
    private const val SEMPRE = "SEMPRE"

    fun encode(c: CardapioDaCasa, turnos: List<Turno>): String = JSONObject()
        .put("v", VERSAO)
        .se(c.cardapios.isNotEmpty(), "cardapios") { objetos(c.cardapios, ::cardapio) }
        .se(c.categorias.isNotEmpty(), "categorias") { objetos(c.categorias, ::categoria) }
        .se(c.itens.isNotEmpty(), "itens") { objetos(c.itens, ::item) }
        .se(c.etapas.isNotEmpty(), "etapas") { objetos(c.etapas, ::etapa) }
        .se(c.opcoes.isNotEmpty(), "opcoes") { objetos(c.opcoes, ::opcaoDaEtapa) }
        .se(c.lista.isNotEmpty(), "lista") { objetos(c.lista, ::opcaoDaCasa) }
        .se(turnos.isNotEmpty(), "turnos") { objetos(turnos, ::turno) }
        .toString()

    fun decode(texto: String?): Pair<CardapioDaCasa, List<Turno>>? {
        if (texto.isNullOrBlank()) return null
        return try {
            val j = JSONObject(texto)
            require(j.inteiro("v") == VERSAO) { "versão não suportada" }
            CardapioDaCasa(
                cardapios = j.listaOuVazia("cardapios").map(::lerCardapio),
                categorias = j.listaOuVazia("categorias").map(::lerCategoria),
                itens = j.listaOuVazia("itens").map(::lerItem),
                etapas = j.listaOuVazia("etapas").map(::lerEtapa),
                opcoes = j.listaOuVazia("opcoes").map(::lerOpcaoDaEtapa),
                lista = j.listaOuVazia("lista").map(::lerOpcaoDaCasa),
            ) to j.listaOuVazia("turnos").map(::lerTurno)
        } catch (_: Exception) {
            null
        } catch (_: StackOverflowError) {
            // Lista dentro de lista sem fim, num arquivo feito para estragar: o leitor do Android não tem limite.
            null
        }
    }

    // ---- Peças do cardápio

    private fun cardapio(c: Cardapio): JSONObject = JSONObject()
        .put("id", c.id)
        .put("nome", c.nome)
        .se(c.tipo != TipoCardapio.PRINCIPAL, "tipo") { c.tipo.name }
        .se(c.ordem != 0, "ordem") { c.ordem }
        .se(!c.ativo, "ativo") { c.ativo }
        .seTiver("fechado", c.fechado?.let(::acabou))

    private fun lerCardapio(j: JSONObject) = Cardapio(
        id = j.texto("id"),
        nome = j.texto("nome"),
        tipo = if (j.has("tipo")) TipoCardapio.valueOf(j.texto("tipo")) else TipoCardapio.PRINCIPAL,
        ordem = j.inteiroOu("ordem", 0),
        ativo = j.simOu("ativo", true),
        fechado = lerAcabou(j, "fechado"),
    )

    private fun categoria(c: Categoria): JSONObject = JSONObject()
        .put("id", c.id)
        .put("cardapioId", c.cardapioId)
        .put("nome", c.nome)
        .se(c.variosDeUmaVez, "variosDeUmaVez") { c.variosDeUmaVez }
        .se(c.ordem != 0, "ordem") { c.ordem }
        .se(!c.ativa, "ativa") { c.ativa }

    private fun lerCategoria(j: JSONObject) = Categoria(
        id = j.texto("id"),
        cardapioId = j.texto("cardapioId"),
        nome = j.texto("nome"),
        variosDeUmaVez = j.simOu("variosDeUmaVez", false),
        ordem = j.inteiroOu("ordem", 0),
        ativa = j.simOu("ativa", true),
    )

    private fun opcaoDaCasa(o: OpcaoDaCasa): JSONObject = JSONObject()
        .put("id", o.id)
        .put("nome", o.nome)
        .se(o.dias != Dias.TODOS, "dias") { JSONArray(o.dias.iso.sorted()) }
        .seTiver("acabou", o.acabou?.let(::acabou))
        .se(o.alcool, "alcool") { o.alcool }
        .se(o.retiraveis.isNotEmpty(), "retiraveis") { objetos(o.retiraveis, ::ingrediente) }

    private fun lerOpcaoDaCasa(j: JSONObject) = OpcaoDaCasa(
        id = j.texto("id"),
        nome = j.texto("nome"),
        dias = lerDias(j, "dias"),
        acabou = lerAcabou(j, "acabou"),
        alcool = j.simOu("alcool", false),
        retiraveis = j.listaOuVazia("retiraveis").map(::lerIngrediente),
    )

    private fun item(i: Item): JSONObject = JSONObject()
        .put("id", i.id)
        .put("categoriaId", i.categoriaId)
        .put("nome", i.nome)
        .se(i.descricao.isNotEmpty(), "descricao") { i.descricao }
        .se(i.ondeFicaOPreco != OndeFicaOPreco.ITEM, "ondeFicaOPreco") { i.ondeFicaOPreco.name }
        .seTiver("precoCents", i.precoCents)
        .se(i.contem.isNotEmpty(), "contem") { JSONArray(i.contem.sorted().map { it.name }) }
        .se(i.dias != Dias.TODOS, "dias") { JSONArray(i.dias.iso.sorted()) }
        .seTiver("acabou", i.acabou?.let(::acabou))
        .se(i.alcool, "alcool") { i.alcool }
        .se(i.retiraveis.isNotEmpty(), "retiraveis") { objetos(i.retiraveis, ::ingrediente) }
        .se(i.ordem != 0, "ordem") { i.ordem }
        .se(!i.ativo, "ativo") { i.ativo }
        .se(i.saborMaisCaro, "saborMaisCaro") { i.saborMaisCaro }

    private fun lerItem(j: JSONObject) = Item(
        id = j.texto("id"),
        categoriaId = j.texto("categoriaId"),
        nome = j.texto("nome"),
        descricao = j.textoOu("descricao", ""),
        ondeFicaOPreco = if (j.has("ondeFicaOPreco")) OndeFicaOPreco.valueOf(j.texto("ondeFicaOPreco")) else OndeFicaOPreco.ITEM,
        precoCents = j.dinheiroOuNulo("precoCents"),
        contem = lerContem(j, "contem"),
        dias = lerDias(j, "dias"),
        acabou = lerAcabou(j, "acabou"),
        alcool = j.simOu("alcool", false),
        retiraveis = j.listaOuVazia("retiraveis").map(::lerIngrediente),
        ordem = j.inteiroOu("ordem", 0),
        ativo = j.simOu("ativo", true),
        saborMaisCaro = j.simOu("saborMaisCaro", false),
    )

    private fun etapa(e: Etapa): JSONObject = JSONObject()
        .put("id", e.id)
        .put("itemId", e.itemId)
        .put("tipo", e.tipo.name)
        .put("nome", e.nome)
        .put("limite", limite(e.limite))
        .se(e.limitePorTamanho.isNotEmpty(), "limitePorTamanho") {
            JSONObject().also { o -> e.limitePorTamanho.forEach { (id, l) -> o.put(id, limite(l)) } }
        }
        .se(e.ordem != 0, "ordem") { e.ordem }
        .se(!e.ativa, "ativa") { e.ativa }
        .se(e.vemTudo, "vemTudo") { e.vemTudo }

    private fun lerEtapa(j: JSONObject) = Etapa(
        id = j.texto("id"),
        itemId = j.texto("itemId"),
        tipo = TipoEtapa.valueOf(j.texto("tipo")),
        nome = j.texto("nome"),
        limite = lerLimite(j.objeto("limite")),
        limitePorTamanho = if (j.has("limitePorTamanho")) {
            val o = j.objeto("limitePorTamanho")
            o.keys().asSequence().associateWith { lerLimite(o.objeto(it)) }
        } else {
            emptyMap()
        },
        ordem = j.inteiroOu("ordem", 0),
        ativa = j.simOu("ativa", true),
        vemTudo = j.simOu("vemTudo", false),
    )

    private fun opcaoDaEtapa(o: OpcaoDaEtapa): JSONObject = JSONObject()
        .put("id", o.id)
        .put("etapaId", o.etapaId)
        .put("opcaoDaCasaId", o.opcaoDaCasaId)
        .seTiver("precoCents", o.precoCents)
        .se(o.precoPorTamanho.isNotEmpty(), "precoPorTamanho") {
            JSONObject().also { m -> o.precoPorTamanho.forEach { (id, v) -> m.put(id, v) } }
        }
        .se(o.naoMistura, "naoMistura") { o.naoMistura }
        .seTiver("grupo", o.grupo)
        .se(o.ordem != 0, "ordem") { o.ordem }
        .se(!o.ativa, "ativa") { o.ativa }

    private fun lerOpcaoDaEtapa(j: JSONObject) = OpcaoDaEtapa(
        id = j.texto("id"),
        etapaId = j.texto("etapaId"),
        opcaoDaCasaId = j.texto("opcaoDaCasaId"),
        precoCents = j.dinheiroOuNulo("precoCents"),
        precoPorTamanho = if (j.has("precoPorTamanho")) {
            val o = j.objeto("precoPorTamanho")
            o.keys().asSequence().associateWith { dinheiro(o.opt(it), "precoPorTamanho.$it") }
        } else {
            emptyMap()
        },
        naoMistura = j.simOu("naoMistura", false),
        grupo = j.textoOuNulo("grupo"),
        ordem = j.inteiroOu("ordem", 0),
        ativa = j.simOu("ativa", true),
    )

    private fun turno(t: Turno): JSONObject = JSONObject()
        .put("id", t.id)
        .put("cardapioId", t.cardapioId)
        .put("diaIso", t.diaIso)
        .put("aceitaDe", t.aceitaDe)
        .put("entregaDe", t.entregaDe)
        .put("aceitaAte", t.aceitaAte)

    private fun lerTurno(j: JSONObject) = Turno(
        id = j.texto("id"),
        cardapioId = j.texto("cardapioId"),
        diaIso = j.inteiro("diaIso"),
        aceitaDe = j.inteiro("aceitaDe"),
        entregaDe = j.inteiro("entregaDe"),
        aceitaAte = j.inteiro("aceitaAte"),
    )

    // ---- Valores compostos

    private fun ingrediente(i: Ingrediente): JSONObject = JSONObject().put("id", i.id).put("nome", i.nome)
    private fun lerIngrediente(j: JSONObject) = Ingrediente(j.texto("id"), j.texto("nome"))

    private fun limite(l: Limite): JSONObject = JSONObject().put("min", l.min).put("max", l.max)
    private fun lerLimite(j: JSONObject) = Limite(j.inteiro("min"), j.inteiro("max"))

    /** `"SEMPRE"` = até a casa religar (`Acabou(null)`); data ISO = só naquele dia. Ausente = não acabou. */
    private fun acabou(a: Acabou): String = a.soNoDia?.toString() ?: SEMPRE

    private fun lerAcabou(j: JSONObject, chave: String): Acabou? {
        if (!j.has(chave)) return null
        val valor = j.texto(chave)
        return if (valor == SEMPRE) Acabou(null) else Acabou(LocalDate.parse(valor))
    }

    private fun lerDias(j: JSONObject, chave: String): Dias {
        if (!j.has(chave)) return Dias.TODOS
        val a = j.lista(chave)
        val valores = List(a.length()) { a.opt(it) as? Int ?: error("esperado dia inteiro em $chave") }
        return Dias(valores.toSet())
    }

    private fun lerContem(j: JSONObject, chave: String): Set<Contem> {
        if (!j.has(chave)) return emptySet()
        return j.textos(chave).map(Contem::valueOf).toSet()
    }

    // ---- JSON sem adivinhação: tipo errado ou null explícito é erro

    private inline fun <T> objetos(lista: List<T>, converte: (T) -> JSONObject): JSONArray =
        JSONArray().also { a -> lista.forEach { a.put(converte(it)) } }

    private inline fun JSONObject.se(condicao: Boolean, chave: String, valor: () -> Any): JSONObject =
        if (condicao) put(chave, valor()) else this

    private fun JSONObject.seTiver(chave: String, valor: Any?): JSONObject = if (valor == null) this else put(chave, valor)
    private fun JSONObject.texto(chave: String): String = opt(chave) as? String ?: error("esperado texto em $chave")
    private fun JSONObject.textoOu(chave: String, padrao: String): String = if (has(chave)) texto(chave) else padrao
    private fun JSONObject.textoOuNulo(chave: String): String? = if (has(chave)) texto(chave) else null
    private fun JSONObject.sim(chave: String): Boolean = opt(chave) as? Boolean ?: error("esperado sim ou não em $chave")
    private fun JSONObject.simOu(chave: String, padrao: Boolean): Boolean = if (has(chave)) sim(chave) else padrao
    private fun JSONObject.inteiro(chave: String): Int = opt(chave) as? Int ?: error("esperado inteiro em $chave")
    private fun JSONObject.inteiroOu(chave: String, padrao: Int): Int = if (has(chave)) inteiro(chave) else padrao
    private fun JSONObject.dinheiroOuNulo(chave: String): Long? = if (has(chave)) dinheiro(opt(chave), chave) else null
    private fun JSONObject.objeto(chave: String): JSONObject = opt(chave) as? JSONObject ?: error("esperado objeto em $chave")
    private fun JSONObject.lista(chave: String): JSONArray = opt(chave) as? JSONArray ?: error("esperado lista em $chave")
    private fun JSONObject.listaOuVazia(chave: String): List<JSONObject> = if (has(chave)) lista(chave).objetos() else emptyList()
    private fun JSONObject.textos(chave: String): List<String> = lista(chave).let { a -> List(a.length()) { a.opt(it) as? String ?: error("esperado texto em $chave") } }
    private fun JSONArray.objetos(): List<JSONObject> = List(length()) { opt(it) as? JSONObject ?: error("esperado objeto na lista") }

    private fun dinheiro(v: Any?, onde: String): Long {
        val valor = when (v) {
            is Int -> v.toLong()
            is Long -> v
            else -> error("esperado valor em $onde")
        }
        require(Cents.isValid(valor)) { "valor fora da faixa em $onde" }
        return valor
    }
}

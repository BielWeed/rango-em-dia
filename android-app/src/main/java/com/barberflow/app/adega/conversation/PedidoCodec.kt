package com.barberflow.app.adega.conversation

import com.barberflow.app.cardapio.Acao
import com.barberflow.app.cardapio.Cents
import com.barberflow.app.cardapio.ComoVeio
import com.barberflow.app.cardapio.DetalheDaEtapa
import com.barberflow.app.cardapio.EmConferencia
import com.barberflow.app.cardapio.Escolhas
import com.barberflow.app.cardapio.Jeito
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.LinhaDoCarrinho
import com.barberflow.app.cardapio.MAX_LINHAS
import com.barberflow.app.cardapio.Montagem
import com.barberflow.app.cardapio.Mudanca
import com.barberflow.app.cardapio.OpcaoEscolhida
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.QUANTIDADE_MAXIMA
import com.barberflow.app.cardapio.Rascunho
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.Retiravel
import com.barberflow.app.cardapio.Retrato
import com.barberflow.app.cardapio.Tela
import com.barberflow.app.cardapio.TipoDeAchado
import com.barberflow.app.cardapio.Visto
import org.json.JSONArray
import org.json.JSONObject

/**
 * O pedido em andamento, gravado entre uma mensagem e outra. [decode] LANÇA quando algo não fecha: quem chama começa uma conversa
 * limpa, porque meio carrinho é pior que nenhum. Campo desconhecido é ignorado; campo novo precisa de valor padrão aqui.
 */
object PedidoCodec {
    fun encode(p: Pedido): JSONObject = JSONObject()
        .put("montagem", montagem(p.montagem))
        .put("parte", p.parte.name)
        .put("mostrados", textos(p.mostrados))
        .put("pagina", p.pagina)
        .put("temLocalizacao", p.temLocalizacao)
        .put("enderecoConferido", p.enderecoConferido)
        .put("comTroco", p.comTroco)
        .put("observacao", p.observacao)
        .seTiver("fraseDoComeco", p.fraseDoComeco.ifEmpty { null })
        .seTiver("observacaoTrazida", p.observacaoTrazida.ifEmpty { null })
        .seTiver("comoVeio", p.comoVeio.takeIf { it != ComoVeio.DO_ULTIMO }?.name)
        .seTiver("veioDoRepetir", true.takeIf { p.veioDoRepetir })
        .put("igualRespondido", p.igualRespondido)
        .seTiver("recebimento", p.recebimento?.name)
        .seTiver("bairroId", p.bairroId)
        .seTiver("endereco", p.endereco)
        .seTiver("pagamento", p.pagamento?.name)
        .seTiver("trocoCents", p.trocoCents)
        .seTiver("visto", p.visto?.let { JSONObject().put("taxaCents", it.taxaCents).put("totalCents", it.totalCents) })

    fun decode(json: JSONObject): Pedido {
        val pagina = json.inteiro("pagina")
        require(pagina >= 0) { "página inválida: $pagina" }
        return Pedido(
            montagem = lerMontagem(json.objeto("montagem")),
            parte = Parte.valueOf(json.texto("parte")),
            mostrados = json.textos("mostrados"),
            pagina = pagina,
            recebimento = json.textoOuNulo("recebimento")?.let(Recebimento::valueOf),
            bairroId = json.textoOuNulo("bairroId"),
            endereco = json.textoOuNulo("endereco"),
            // Conversa guardada antes de existir a conferência: ela aparece uma vez, e é só confirmar.
            enderecoConferido = if (json.tem("enderecoConferido")) json.sim("enderecoConferido") else false,
            temLocalizacao = json.sim("temLocalizacao"),
            pagamento = json.textoOuNulo("pagamento")?.let(Pagamento::valueOf),
            comTroco = json.sim("comTroco"),
            trocoCents = if (json.tem("trocoCents")) json.dinheiro("trocoCents") else null,
            observacao = json.texto("observacao"),
            fraseDoComeco = if (json.tem("fraseDoComeco")) json.texto("fraseDoComeco") else "",
            // Conversa guardada antes de "Repetir o último" trazer a observação não tem o campo.
            observacaoTrazida = if (json.tem("observacaoTrazida")) json.texto("observacaoTrazida") else "",
            comoVeio = if (json.tem("comoVeio")) ComoVeio.valueOf(json.texto("comoVeio")) else ComoVeio.DO_ULTIMO,
            // Conversa guardada antes de a pergunta dizer a comida: vale a tela curta, que é a que ele leu.
            veioDoRepetir = if (json.tem("veioDoRepetir")) json.sim("veioDoRepetir") else false,
            igualRespondido = json.sim("igualRespondido"),
            visto = if (json.tem("visto")) json.objeto("visto").let { Visto(it.dinheiro("taxaCents"), it.dinheiro("totalCents")) } else null,
        ).also { require(it.parte != Parte.RESUMO || it.visto != null) { "resumo sem total" } }
    }

    /** A linha dentro do pedido gravado, para "Repetir o último". */
    fun encodeLinha(l: LinhaDoCarrinho): String = linha(l).toString()

    /** `null` = não abre mais. Quem repete o pedido diz ao cliente que aquele item saiu. */
    fun decodeLinha(texto: String?): LinhaDoCarrinho? = try {
        texto?.let { lerLinha(JSONObject(it)) }
    } catch (_: Exception) {
        null
    } catch (_: StackOverflowError) {
        // Lista dentro de lista sem fim, só em cópia estragada de propósito: o leitor do Android estoura a pilha.
        null
    }

    // ---- Montagem

    private fun montagem(m: Montagem): JSONObject = JSONObject()
        .put("tela", m.tela.name)
        .put("mostrados", textos(m.mostrados))
        .put("lidos", JSONArray(m.lidos))
        .put("min", m.limite.min).put("max", m.limite.max)
        .put("pagina", m.pagina)
        .put("escolhidos", textos(m.escolhidos))
        .put("marcados", textos(m.marcados))
        .put("destaque", JSONArray(m.destaque))
        .put("carrinho", linhas(m.carrinho))
        .seTiver("cardapioId", m.cardapioId)
        .seTiver("categoriaId", m.categoriaId)
        .seTiver("rascunho", m.rascunho?.let(::rascunho))
        .seTiver("etapaId", m.etapaId)
        .seTiver("acao", m.acao?.name)
        .seTiver("linha", m.linha)
        .seTiver("maiorDeIdade", m.maiorDeIdade)
        .seTiver("conferencia", m.conferencia?.let(::conferencia))
        .seTiver("aConfirmar", m.aConfirmar.takeIf { it.isNotEmpty() }?.let { JSONArray(it) })
        .seTiver("totaisPerguntados", m.totaisPerguntados.takeIf { it.isNotEmpty() }?.let { JSONArray(it) })
        .seTiver("achados", m.achados.takeIf { it.isNotEmpty() }?.let(::textos))
        .seTiver("procurado", m.procurado.ifEmpty { null })
        .seTiver("tipoDeAchado", m.tipoDeAchado?.name)

    private fun lerMontagem(j: JSONObject): Montagem {
        val pagina = j.inteiro("pagina")
        require(pagina >= 0) { "página inválida: $pagina" }
        val carrinho = lerLinhas(j.lista("carrinho"))
        return Montagem(
            tela = Tela.valueOf(j.texto("tela")),
            mostrados = j.textos("mostrados"),
            // Conversa guardada antes de existir a conferência do que ele leu não tem o campo.
            lidos = if (j.tem("lidos")) j.lista("lidos").let { a -> List(a.length()) { a.get(it) as? Int ?: error("lidos inválido") } } else emptyList(),
            limite = Limite(j.inteiro("min"), j.inteiro("max")),
            pagina = pagina,
            cardapioId = j.textoOuNulo("cardapioId"),
            categoriaId = j.textoOuNulo("categoriaId"),
            rascunho = if (j.tem("rascunho")) lerRascunho(j.objeto("rascunho")) else null,
            etapaId = j.textoOuNulo("etapaId"),
            escolhidos = j.textos("escolhidos"),
            // Conversa guardada antes de existir "um por vez" não tem o campo.
            marcados = if (j.tem("marcados")) j.textos("marcados") else emptyList(),
            acao = j.textoOuNulo("acao")?.let(Acao::valueOf),
            linha = if (j.tem("linha")) j.inteiro("linha") else null,
            destaque = j.lista("destaque").let { a -> List(a.length()) { a.get(it) as? Int ?: error("destaque inválido") } }.filter { it in carrinho.indices },
            maiorDeIdade = if (j.tem("maiorDeIdade")) j.sim("maiorDeIdade") else null,
            carrinho = carrinho,
            conferencia = if (j.tem("conferencia")) lerConferencia(j.objeto("conferencia")) else null,
            // Só existe com o "é isso mesmo?" na tela: conversa de antes dele não tem o campo.
            aConfirmar = if (j.tem("aConfirmar")) j.lista("aConfirmar").let { a ->
                List(a.length()) { i -> (a.opt(i) as? Int)?.takeIf { it in 1..QUANTIDADE_MAXIMA } ?: error("quantidade à espera inválida") }
            } else emptyList(),
            totaisPerguntados = if (j.tem("totaisPerguntados")) j.lista("totaisPerguntados").let { a ->
                List(a.length()) { i -> JSONObject().put("total", a.opt(i)).dinheiro("total") }
            } else emptyList(),
            // Conversa guardada antes da busca por nome não tem estes campos.
            achados = if (j.tem("achados")) j.textos("achados") else emptyList(),
            procurado = if (j.tem("procurado")) j.texto("procurado") else "",
            tipoDeAchado = j.textoOuNulo("tipoDeAchado")?.let(TipoDeAchado::valueOf),
        )
    }

    private fun rascunho(r: Rascunho): JSONObject = JSONObject()
        .put("itemId", r.itemId).put("cardapioId", r.cardapioId).put("escolhas", escolhas(r.escolhas))
        .put("quantidade", r.quantidade).put("refazer", textos(r.refazer)).put("doCarrinho", r.doCarrinho)
        .put("perguntadas", textos(r.perguntadas)).put("antesDeMudar", textos(r.antesDeMudar))

    private fun lerRascunho(j: JSONObject) = Rascunho(
        j.texto("itemId"), j.texto("cardapioId"), lerEscolhas(j.objeto("escolhas")), j.inteiro("quantidade"), j.textos("refazer").toSet(), j.sim("doCarrinho"),
        // Conversa guardada antes de existir a volta por etapa não tem o campo.
        perguntadas = if (j.tem("perguntadas")) j.textos("perguntadas") else emptyList(),
        antesDeMudar = if (j.tem("antesDeMudar")) j.textos("antesDeMudar") else emptyList(),
    )

    private fun conferencia(k: EmConferencia): JSONObject = JSONObject()
        .put("fila", linhas(k.fila)).put("originais", linhas(k.originais)).put("repetindo", k.repetindo)
        .put("mudancas", JSONArray().also { a -> k.mudancas.forEach { a.put(mudanca(it)) } })
        .seTiver("idadeAntes", k.idadeAntes)
        .seTiver("atual", k.atual?.let(::linha))
        .seTiver("observacao", k.observacao.ifEmpty { null })

    private fun lerConferencia(j: JSONObject) = EmConferencia(
        fila = lerLinhas(j.lista("fila")),
        originais = lerLinhas(j.lista("originais")),
        repetindo = j.sim("repetindo"),
        idadeAntes = if (j.tem("idadeAntes")) j.sim("idadeAntes") else null,
        atual = if (j.tem("atual")) lerLinha(j.objeto("atual")) else null,
        mudancas = j.lista("mudancas").objetos().map(::lerMudanca),
        observacao = if (j.tem("observacao")) j.texto("observacao") else "",
    )

    private fun mudanca(m: Mudanca): JSONObject = when (m) {
        is Mudanca.Preco -> JSONObject().put("tipo", "PRECO").put("nome", m.nome).put("antes", m.antesCents).put("agora", m.agoraCents)
        is Mudanca.Saiu -> JSONObject().put("tipo", "SAIU").put("nome", m.nome)
        is Mudanca.Acabou -> JSONObject().put("tipo", "ACABOU").put("nome", m.nome).put("opcoes", textos(m.opcoes))
        is Mudanca.SoMaior -> JSONObject().put("tipo", "SO_MAIOR").put("nome", m.nome)
        is Mudanca.Refeita -> JSONObject().put("tipo", "REFEITA").put("nome", m.nome)
        is Mudanca.NaoDaParaTirar -> JSONObject().put("tipo", "NAO_TIRA").put("nome", m.nome).put("ingrediente", m.ingrediente)
    }

    private fun lerMudanca(j: JSONObject): Mudanca {
        val nome = j.texto("nome")
        return when (val tipo = j.texto("tipo")) {
            "PRECO" -> Mudanca.Preco(nome, j.dinheiro("antes"), j.dinheiro("agora"))
            "SAIU" -> Mudanca.Saiu(nome)
            "ACABOU" -> Mudanca.Acabou(nome, j.textos("opcoes"))
            "SO_MAIOR" -> Mudanca.SoMaior(nome)
            "REFEITA" -> Mudanca.Refeita(nome)
            "NAO_TIRA" -> Mudanca.NaoDaParaTirar(nome, j.texto("ingrediente"))
            else -> error("mudança desconhecida: $tipo")
        }
    }

    // ---- Linha

    private fun linhas(l: List<LinhaDoCarrinho>) = JSONArray().also { a -> l.forEach { a.put(linha(it)) } }

    private fun lerLinhas(a: JSONArray): List<LinhaDoCarrinho> {
        require(a.length() <= MAX_LINHAS) { "carrinho com ${a.length()} linhas" }
        return a.objetos().map(::lerLinha)
    }

    private fun linha(l: LinhaDoCarrinho): JSONObject = JSONObject()
        .put("itemId", l.itemId).put("cardapioId", l.cardapioId).put("escolhas", escolhas(l.escolhas))
        .put("quantidade", l.quantidade).put("unidadeCents", l.unidadeCents)
        .put("nome", l.retrato.nome).put("alcool", l.retrato.alcool).put("temEtapas", l.retrato.temEtapas)
        .seTiver("categoria", l.retrato.categoria)
        .put("detalhes", JSONArray().also { a -> l.retrato.detalhes.forEach { a.put(detalhe(it)) } })
        .put("retiraveis", JSONArray().also { a -> l.retrato.retiraveis.forEach { a.put(JSONObject().put("chave", it.chave).put("nome", it.nome).seTiver("de", it.de)) } })

    /** Quantidade e preço fora da faixa são recusados pela própria [LinhaDoCarrinho]. */
    private fun lerLinha(j: JSONObject) = LinhaDoCarrinho(
        itemId = j.texto("itemId"),
        cardapioId = j.texto("cardapioId"),
        escolhas = lerEscolhas(j.objeto("escolhas")),
        quantidade = j.inteiro("quantidade"),
        unidadeCents = j.dinheiro("unidadeCents"),
        retrato = Retrato(
            nome = j.texto("nome"),
            detalhes = j.lista("detalhes").objetos().map(::lerDetalhe),
            retiraveis = j.lista("retiraveis").objetos().map { Retiravel(it.texto("chave"), it.texto("nome"), it.textoOuNulo("de")) },
            alcool = j.sim("alcool"),
            temEtapas = j.sim("temEtapas"),
            // Só existe quando o nome se repete na casa: linha gravada antes dela não tem o campo.
            categoria = j.textoOuNulo("categoria"),
        ),
    )

    private fun detalhe(d: DetalheDaEtapa): JSONObject = JSONObject()
        .put("etapaId", d.etapaId).put("etapa", d.etapa).put("jeito", d.jeito.name)
        .put("opcoes", JSONArray().also { a -> d.opcoes.forEach { a.put(JSONObject().put("id", it.id).put("nome", it.nome)) } })

    private fun lerDetalhe(j: JSONObject) = DetalheDaEtapa(
        j.texto("etapaId"), j.texto("etapa"), Jeito.valueOf(j.texto("jeito")), j.lista("opcoes").objetos().map { OpcaoEscolhida(it.texto("id"), it.texto("nome")) },
    )

    private fun escolhas(e: Escolhas): JSONObject = JSONObject()
        .put("porEtapa", JSONObject().also { o -> e.porEtapa.forEach { (etapa, ids) -> o.put(etapa, textos(ids)) } })
        .put("sem", textos(e.semIngredientes))

    private fun lerEscolhas(j: JSONObject): Escolhas {
        val etapas = j.objeto("porEtapa")
        return Escolhas(etapas.keys().asSequence().associateWith { etapas.textos(it) }, j.textos("sem").toSet())
    }

    // ---- JSON sem adivinhação: tipo errado é erro

    private fun textos(l: Collection<String>) = JSONArray(l)
    private fun JSONObject.seTiver(chave: String, valor: Any?): JSONObject = if (valor == null) this else put(chave, valor)
    private fun JSONObject.tem(chave: String) = has(chave) && !isNull(chave)
    private fun JSONObject.texto(chave: String): String = opt(chave) as? String ?: error("esperado texto em $chave")
    private fun JSONObject.textoOuNulo(chave: String): String? = if (tem(chave)) texto(chave) else null
    private fun JSONObject.sim(chave: String): Boolean = opt(chave) as? Boolean ?: error("esperado sim ou não em $chave")
    private fun JSONObject.inteiro(chave: String): Int = opt(chave) as? Int ?: error("esperado inteiro em $chave")
    private fun JSONObject.dinheiro(chave: String): Long {
        val valor = when (val v = opt(chave)) { is Int -> v.toLong(); is Long -> v; else -> error("esperado valor em $chave") }
        require(Cents.isValid(valor)) { "valor fora da faixa em $chave: $valor" }
        return valor
    }
    private fun JSONObject.objeto(chave: String): JSONObject = opt(chave) as? JSONObject ?: error("esperado objeto em $chave")
    private fun JSONObject.lista(chave: String): JSONArray = opt(chave) as? JSONArray ?: error("esperado lista em $chave")
    private fun JSONObject.textos(chave: String): List<String> = lista(chave).let { a -> List(a.length()) { a.opt(it) as? String ?: error("esperado texto em $chave") } }
    private fun JSONArray.objetos(): List<JSONObject> = List(length()) { opt(it) as? JSONObject ?: error("esperado objeto na lista") }
}

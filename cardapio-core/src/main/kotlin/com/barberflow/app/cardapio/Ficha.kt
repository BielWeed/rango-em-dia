package com.barberflow.app.cardapio

import java.text.Collator
import java.time.LocalDate
import java.util.Locale

// ---- 1. Quadros e criação

enum class FormaDoQuadro { SIMPLES, BEBIDA, COMBO, PASSOS, SALGADOS }

enum class Quadro(val nome: String, val explica: String, val emoji: String, val forma: FormaDoQuadro) {
    MARMITA("Marmita", "P, M e G", "🍱", FormaDoQuadro.PASSOS),
    PIZZA("Pizza", "um ou mais sabores", "🍕", FormaDoQuadro.PASSOS),
    PRATO("Prato", "parmegiana, feijoada", "🍛", FormaDoQuadro.SIMPLES),
    LANCHE("Lanche", "hambúrguer, sanduíche", "🍔", FormaDoQuadro.SIMPLES),
    BEBIDA("Bebida", "lata, garrafa, suco", "🥤", FormaDoQuadro.BEBIDA),
    PORCAO("Porção", "batata, calabresa", "🍟", FormaDoQuadro.SIMPLES),
    SOBREMESA("Sobremesa", "pudim, bolo", "🍮", FormaDoQuadro.SIMPLES),
    ACAI("Açaí", "300 ml, 500 ml", "🍧", FormaDoQuadro.PASSOS),
    SALGADOS("Salgados e doces", "coxinha, brigadeiro", "🥟", FormaDoQuadro.SALGADOS),
    COMBO("Combo", "lanche + bebida", "🎁", FormaDoQuadro.COMBO),
    MACARRAO("Macarrão", "massa e molho", "🍝", FormaDoQuadro.PASSOS),
    POR_PESO("Comida por peso", "300 g, 500 g", "⚖️", FormaDoQuadro.PASSOS),
    OUTRO("Não achei o que eu vendo", "", "", FormaDoQuadro.SIMPLES),
}

fun cardapioDoQuadro(c: CardapioDaCasa, cardapioId: String, quadro: Quadro): String =
    if (quadro == Quadro.BEBIDA) acompanhanteDeBebidas(c, cardapioId)?.nome ?: "Bebidas"
    else c.cardapios.firstOrNull { it.id == cardapioId }?.nome.orEmpty()

fun novoDoQuadro(
    c: CardapioDaCasa,
    cardapioId: String,
    quadro: Quadro,
    caixa: Boolean = false,
    novoId: () -> String,
): Pair<CardapioDaCasa, String> {
    if (c.cardapios.none { it.id == cardapioId }) return c to ""
    return when (quadro) {
        Quadro.BEBIDA -> novaBebida(c, cardapioId, novoId)
        Quadro.MARMITA -> novaMarmita(c, cardapioId, novoId)
        Quadro.PIZZA -> novaPizza(c, cardapioId, novoId)
        Quadro.ACAI -> novoProduto(c, cardapioId, TipoDeProduto.ACAI, novoId)
        Quadro.MACARRAO -> novoProduto(c, cardapioId, TipoDeProduto.MACARRAO, novoId)
        Quadro.POR_PESO -> novoProduto(c, cardapioId, TipoDeProduto.POR_TAMANHO, novoId)
        Quadro.SALGADOS -> novoProduto(c, cardapioId, if (caixa) TipoDeProduto.CAIXA else TipoDeProduto.SIMPLES, novoId)
        Quadro.PRATO, Quadro.LANCHE, Quadro.PORCAO, Quadro.SOBREMESA, Quadro.COMBO, Quadro.OUTRO ->
            novoProduto(c, cardapioId, TipoDeProduto.SIMPLES, novoId)
    }
}

private fun acompanhanteDeBebidas(c: CardapioDaCasa, cardapioId: String): Cardapio? {
    val ativos = c.cardapios.filter { it.ativo }.sortedWith(compareBy<Cardapio> { it.ordem }.thenBy { it.id })
    val acompanhantes = ativos.filter { it.tipo == TipoCardapio.ACOMPANHANTE }
    return ativos.firstOrNull { it.id == cardapioId && (it.tipo == TipoCardapio.ACOMPANHANTE || "bebida" in nomeSimples(it.nome)) }
        ?: acompanhantes.firstOrNull { "bebida" in nomeSimples(it.nome) }
        ?: ativos.firstOrNull { "bebida" in nomeSimples(it.nome) }
        ?: acompanhantes.firstOrNull()
}

private fun novaBebida(c: CardapioDaCasa, cardapioId: String, novoId: () -> String): Pair<CardapioDaCasa, String> {
    val existente = acompanhanteDeBebidas(c, cardapioId)
    if (existente != null) {
        val base = if (c.categorias.any { it.cardapioId == existente.id }) c else c.copy(
            categorias = c.categorias + Categoria(novoId(), existente.id, "Bebidas", ordem = (c.categorias.maxOfOrNull { it.ordem } ?: -1) + 1),
        )
        return novoProduto(base, existente.id, TipoDeProduto.SIMPLES, novoId)
    }
    val bebId = novoId()
    val catId = novoId()
    val comBebidas = c.copy(
        cardapios = c.cardapios + Cardapio(bebId, "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = (c.cardapios.maxOfOrNull { it.ordem } ?: -1) + 1),
        categorias = c.categorias + Categoria(catId, bebId, "Bebidas", ordem = (c.categorias.maxOfOrNull { it.ordem } ?: -1) + 1),
    )
    return novoProduto(comBebidas, bebId, TipoDeProduto.SIMPLES, novoId)
}

private fun novaMarmita(c: CardapioDaCasa, cardapioId: String, novoId: () -> String): Pair<CardapioDaCasa, String> {
    val antesLista = c.lista.mapTo(HashSet()) { it.id }
    val (base, itemId) = novoProduto(c, cardapioId, TipoDeProduto.MARMITA, novoId)
    if (itemId.isEmpty()) return base to ""
    val mis = base.etapas.first { it.itemId == itemId && it.tipo == TipoEtapa.ESCOLHA && ehMistura(it) }
    val aco = base.etapas.first { it.itemId == itemId && it.tipo == TipoEtapa.ESCOLHA && it.id != mis.id }

    var atual = base
    for (op in atual.opcoes.filter { it.etapaId == mis.id }) atual = atual.semOpcao(op.id)
    for (nome in listOf("Frango", "Carne moída", "Bife")) {
        val antes = atual.opcoes.size
        atual = atual.comOpcao(mis.id, nome, novoId)
        atual.opcoes.drop(antes).singleOrNull()?.let { nova -> atual = atual.comPreco(itemId, nova.id, null, 0L) }
    }
    atual = atual.comVemTudo(aco.id, true)
    return semListaSobrando(atual, antesLista) to itemId
}

private fun novaPizza(c: CardapioDaCasa, cardapioId: String, novoId: () -> String): Pair<CardapioDaCasa, String> {
    val antesLista = c.lista.mapTo(HashSet()) { it.id }
    val (base, itemId) = novoProduto(c, cardapioId, TipoDeProduto.PIZZA, novoId)
    if (itemId.isEmpty()) return base to ""
    val tam = base.etapas.first { it.itemId == itemId && it.tipo == TipoEtapa.TAMANHO }
    val sab = base.etapas.first { it.itemId == itemId && it.tipo == TipoEtapa.SABORES }
    val bor = base.etapas.first { it.itemId == itemId && it.tipo == TipoEtapa.ESCOLHA }

    var atual = base
    val listaPorId = atual.lista.associateBy { it.id }
    atual.opcoes.firstOrNull { it.etapaId == tam.id && listaPorId[it.opcaoDaCasaId]?.nome == "Broto" }?.let { broto ->
        atual = atual.comNomeDaOpcao(broto.id, "Pequena", novoId)
    }
    val manterSabores = setOf("calabresa", "muçarela")
    for (op in atual.opcoes.filter { it.etapaId == sab.id }) {
        val nome = atual.lista.firstOrNull { it.id == op.opcaoDaCasaId }?.nome?.trim()?.lowercase()
        if (nome !in manterSabores) atual = atual.semOpcao(op.id)
    }
    atual = atual.copy(opcoes = atual.opcoes.map { if (it.etapaId == sab.id) it.copy(grupo = null) else it })

    for (op in atual.opcoes.filter { it.etapaId == bor.id }) atual = atual.semOpcao(op.id)
    atual = atual.comOpcao(bor.id, "Catupiry", novoId)
    // Borda nasce desligada: só entra no pedido se a casa tocar em "Tenho".
    atual = atual.copy(etapas = atual.etapas.map { if (it.id == bor.id) it.copy(ativa = false) else it })
    return semListaSobrando(atual, antesLista) to itemId
}

/** Tira da lista só o que acabou de ser criado e ficou sem uso depois do ajuste dos nomes do desenho. */
private fun semListaSobrando(c: CardapioDaCasa, antesLista: Set<String>): CardapioDaCasa {
    val usadas = c.opcoes.mapTo(HashSet()) { it.opcaoDaCasaId }
    return c.copy(lista = c.lista.filter { it.id in antesLista || it.id in usadas })
}

// ---- 2. Passos e textos

sealed interface PassoDaFicha {
    val etapaId: String
    data class Tamanhos(override val etapaId: String, val comPreco: Boolean, val saboresId: String?) : PassoDaFicha
    data class Sabores(override val etapaId: String, val comPreco: Boolean) : PassoDaFicha
    data class Opcoes(override val etapaId: String, val pago: Boolean, val podeVirTudo: Boolean, val podeNaoTer: Boolean) : PassoDaFicha
    data class Quantas(override val etapaId: String) : PassoDaFicha
}

fun passosDoItem(c: CardapioDaCasa, itemId: String): List<PassoDaFicha> {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return emptyList()
    val doItem = c.etapas.filter { it.itemId == itemId }
    val tamanhoAtiva = doItem.firstOrNull { it.ativa && it.tipo == TipoEtapa.TAMANHO }
    val saboresAtiva = doItem.firstOrNull { it.ativa && it.tipo == TipoEtapa.SABORES }
    val opcoesPorEtapa = c.opcoes.filter { it.ativa }.groupBy { it.etapaId }

    val visiveis = doItem.filter { e ->
        when (e.tipo) {
            TipoEtapa.TAMANHO, TipoEtapa.SABORES -> e.ativa
            TipoEtapa.ESCOLHA -> e.ativa || e.vemTudo || ehPago(e, opcoesPorEtapa[e.id].orEmpty())
        }
    }.sortedWith(compareBy<Etapa> { it.tipo != TipoEtapa.TAMANHO }.thenBy { it.ordem }.thenBy { it.id })

    return buildList {
        for (etapa in visiveis) {
            when (etapa.tipo) {
                TipoEtapa.TAMANHO -> add(
                    PassoDaFicha.Tamanhos(
                        etapaId = etapa.id,
                        comPreco = item.ondeFicaOPreco == OndeFicaOPreco.TAMANHO,
                        saboresId = saboresAtiva?.id,
                    ),
                )
                TipoEtapa.SABORES -> {
                    add(PassoDaFicha.Sabores(etapa.id, comPreco = item.ondeFicaOPreco == OndeFicaOPreco.SABORES))
                    if (tamanhoAtiva == null) add(PassoDaFicha.Quantas(etapa.id))
                }
                TipoEtapa.ESCOLHA -> {
                    val pago = ehPago(etapa, opcoesPorEtapa[etapa.id].orEmpty())
                    val opcional = ehOpcional(etapa)
                    // Com uma opção paga no meio, "vem tudo" esconderia essa opção do cliente: ali continua sendo pergunta.
                    val temPaga = opcoesPorEtapa[etapa.id].orEmpty().any { op -> (op.precoPorTamanho.values + op.precoCents).any { (it ?: 0L) > 0L } }
                    val podeVirTudo = etapa.vemTudo || (!pago && opcional && !temPaga)
                    add(PassoDaFicha.Opcoes(etapa.id, pago = pago, podeVirTudo = podeVirTudo, podeNaoTer = pago))
                    if (etapa.ativa && temPassoQuantas(etapa, pago, opcional)) {
                        add(PassoDaFicha.Quantas(etapa.id))
                    }
                }
            }
        }
    }
}

data class TextoDoPasso(val pergunta: String, val ajuda: String?, val coluna: String, val mais: String, val linhaNoEditar: String)

fun textoDoPasso(c: CardapioDaCasa, passo: PassoDaFicha): TextoDoPasso {
    val etapa = c.etapas.firstOrNull { it.id == passo.etapaId }
    val item = etapa?.let { e -> c.itens.firstOrNull { it.id == e.itemId } }
    return when (passo) {
        is PassoDaFicha.Tamanhos -> when {
            passo.comPreco -> TextoDoPasso(
                pergunta = "Tamanhos e preços",
                ajuda = if (passo.saboresId != null) "Escreva quanto você cobra e quantos sabores cabem." else "Escreva quanto você cobra.",
                coluna = "Tamanho",
                mais = "+ Outro tamanho",
                linhaNoEditar = "Tamanhos e preços",
            )
            passo.saboresId != null -> TextoDoPasso(
                pergunta = "Tamanhos da pizza",
                ajuda = "E quantos sabores o cliente pode misturar.",
                coluna = "Tamanho",
                mais = "+ Outro tamanho",
                linhaNoEditar = "Tamanhos",
            )
            else -> TextoDoPasso("Tamanhos", null, "Tamanho", "+ Outro tamanho", "Tamanhos")
        }
        is PassoDaFicha.Sabores -> if (passo.comPreco) {
            TextoDoPasso("Sabores e preços", "Escreva quanto você cobra.", "Sabor", "+ Outro sabor", "Sabores e preços")
        } else {
            TextoDoPasso("Quais sabores você tem?", null, "Sabor", "+ Outro sabor", "Sabores")
        }
        is PassoDaFicha.Opcoes -> when {
            etapa != null && ehMistura(etapa) -> TextoDoPasso(
                pergunta = "Quais carnes você tem?",
                ajuda = "Só escreva o valor se cobrar a mais por ela.",
                coluna = "Carne",
                mais = "+ Outra carne",
                linhaNoEditar = "Carnes",
            )
            etapa != null && ehBorda(etapa) -> TextoDoPasso(
                pergunta = "Você tem borda recheada?",
                ajuda = null,
                coluna = "Borda",
                mais = "+ Outra borda",
                linhaNoEditar = "Borda",
            )
            etapa != null && (ehMarmita(item) || c.etapas.any { it.itemId == etapa.itemId && ehMistura(it) }) && (etapa.vemTudo || ehAcompanhamentos(etapa)) -> TextoDoPasso(
                pergunta = "O que mais vem na marmita?",
                ajuda = "Tire ou coloque os seus.",
                coluna = "Opção",
                mais = "+ Outro",
                linhaNoEditar = "O que mais vem",
            )
            etapa != null && etapa.vemTudo -> {
                val nomeItem = item?.nome?.let(::limpo).orEmpty()
                val pergunta = if (nomeItem.isEmpty()) "O que mais vem?" else "O que mais vem em ${minuscula(nomeItem)}?"
                TextoDoPasso(pergunta, "Tire ou coloque os seus.", "Opção", "+ Outro", "O que mais vem")
            }
            else -> {
                val nome = etapa?.nome?.let(::limpo).orEmpty()
                val baixo = minuscula(nome)
                val pergunta = when {
                    baixo.isEmpty() -> "Quais opções você tem?"
                    baixo.length > 1 && baixo.endsWith("s", ignoreCase = true) -> "Quais $baixo você tem?"
                    else -> "Quais opções de $baixo você tem?"
                }
                TextoDoPasso(
                    pergunta = pergunta,
                    ajuda = if (passo.pago) "Escreva quanto você cobra a mais." else "Só escreva o valor se cobrar a mais por ela.",
                    coluna = "Opção",
                    mais = "+ Outra opção",
                    linhaNoEditar = maiuscula(nome),
                )
            }
        }
        is PassoDaFicha.Quantas -> if (etapa != null && ehMistura(etapa)) {
            TextoDoPasso("Quantas carnes o cliente escolhe?", null, "", "", "Quantas carnes")
        } else {
            val baixo = etapa?.nome?.let(::limpo)?.let(::minuscula).orEmpty()
            // Só "os" é masculino certo ("acompanhamentos"); no resto fica "Quantas" opções.
            val quantas = if (baixo.endsWith("os", ignoreCase = true)) "Quantos" else "Quantas"
            val linha = if (baixo.isEmpty()) quantas else "$quantas ($baixo)"
            TextoDoPasso("$quantas o cliente escolhe?", null, "", "", linha)
        }
    }
}

// ---- 3. Linhas e aplicação

/** precos: "" = preço único; senão, o id do tamanho. */
data class LinhaDaFicha(val chave: String, val opcaoId: String?, val nome: String, val precos: Map<String, Long?>)

fun linhasDaFicha(c: CardapioDaCasa, passo: PassoDaFicha): List<LinhaDaFicha> {
    if (passo is PassoDaFicha.Quantas) return emptyList()
    val etapa = c.etapas.firstOrNull { it.id == passo.etapaId } ?: return emptyList()
    val opcoes = opcoesAtivasOrdenadas(c, etapa.id)
    val tamanhos = tamanhosAtivosDoItem(c, etapa.itemId)
    val porTamanho = passo is PassoDaFicha.Opcoes && !etapa.vemTudo && tamanhos.isNotEmpty() && opcoes.any { it.first.precoPorTamanho.isNotEmpty() }

    return opcoes.map { (op, casa) ->
        val precos: Map<String, Long?> = when (passo) {
            is PassoDaFicha.Tamanhos -> if (passo.comPreco) mapOf("" to op.precoCents) else emptyMap()
            is PassoDaFicha.Sabores -> when {
                !passo.comPreco -> emptyMap()
                tamanhos.isEmpty() -> mapOf("" to op.precoCents)
                else -> tamanhos.associate { (tam, _) -> tam.id to op.principalEm(tam.id) }
            }
            is PassoDaFicha.Opcoes -> {
                // Em opção não paga, 0L aparece vazio com a dica "nada"; aplicarLinhas mantém o 0L gravado.
                fun valor(cents: Long?): Long? = if (!passo.pago && cents == 0L) null else cents
                when {
                    etapa.vemTudo -> emptyMap()
                    porTamanho -> tamanhos.associate { (tam, _) -> tam.id to valor(op.acrescimoEm(tam.id)) }
                    else -> mapOf("" to valor(op.precoCents))
                }
            }
            is PassoDaFicha.Quantas -> emptyMap()
        }
        LinhaDaFicha(chave = op.id, opcaoId = op.id, nome = casa.nome, precos = precos)
    }
}

sealed interface ResultadoDaFicha {
    data class Pronto(val cardapio: CardapioDaCasa) : ResultadoDaFicha
    data class Falta(val chave: String, val tamanhoId: String?, val noNome: Boolean, val mensagem: String) : ResultadoDaFicha
}

fun aplicarLinhas(
    c: CardapioDaCasa,
    passo: PassoDaFicha,
    linhas: List<LinhaDaFicha>,
    novoId: () -> String,
    /** Pergunta o valor também da opção paga que já estava sem preço: a borda do modelo nasce assim, e sem ele o cliente não a vê. */
    exigePrecoDoPago: Boolean = false,
): ResultadoDaFicha {
    if (passo is PassoDaFicha.Quantas) return ResultadoDaFicha.Pronto(c)
    val etapa = c.etapas.firstOrNull { it.id == passo.etapaId } ?: return ResultadoDaFicha.Pronto(c)
    val item = c.itens.firstOrNull { it.id == etapa.itemId } ?: return ResultadoDaFicha.Pronto(c)
    val listaPorId = c.lista.associateBy { it.id }
    val opcoesAtivasAntes = opcoesAtivasOrdenadas(c, etapa.id)
    val ativasPorId = opcoesAtivasAntes.associateBy { it.first.id }
    val tamanhos = tamanhosAtivosDoItem(c, item.id)

    val linhasValidas = linhas.filterNot { it.opcaoId == null && it.nome.isBlank() && it.precos.values.all { v -> v == null } }

    val exigeUma = when (passo) {
        is PassoDaFicha.Tamanhos, is PassoDaFicha.Sabores -> true
        is PassoDaFicha.Opcoes -> etapa.ativa && (etapa.limite.min > 0 || etapa.limitePorTamanho.values.any { it.min > 0 })
        is PassoDaFicha.Quantas -> false
    }
    if (exigeUma && linhasValidas.isEmpty()) {
        val msg = when (passo) {
            is PassoDaFicha.Tamanhos -> "Coloque pelo menos um tamanho."
            is PassoDaFicha.Sabores -> "Coloque pelo menos um sabor."
            is PassoDaFicha.Opcoes -> if (ehMistura(etapa)) "Coloque pelo menos uma carne." else "Coloque pelo menos uma opção."
            is PassoDaFicha.Quantas -> ""
        }
        return ResultadoDaFicha.Falta("", null, noNome = false, mensagem = msg)
    }

    val maxOpcoes = if (etapa.tipo == TipoEtapa.SABORES) MAX_SABORES else MAX_OPCOES
    if (linhasValidas.size > maxOpcoes) {
        return ResultadoDaFicha.Falta(
            linhasValidas.last().chave,
            null,
            noNome = false,
            mensagem = mensagemDoProblema(Problema(Defeito.OPCOES_DEMAIS, etapa.nome)),
        )
    }

    // Opção desligada continua na etapa e não aparece nas linhas: evita colidir com o nome dela.
    val inativasPorChave = c.opcoes.filter { it.etapaId == etapa.id && !it.ativa }
        .mapNotNull { listaPorId[it.opcaoDaCasaId]?.nome }
        .associateBy { it.trim().lowercase() }
    val vistos = HashMap<String, String>(linhasValidas.size)
    for (linha in linhasValidas) {
        val nome = linha.nome.trim()
        if (nome.isEmpty()) {
            return ResultadoDaFicha.Falta(linha.chave, null, noNome = true, mensagem = "Escreva o nome ou toque em Tirar.")
        }
        if (nome.length > 60 || nome.any { it == '\n' || it == '\r' }) {
            return ResultadoDaFicha.Falta(linha.chave, null, noNome = true, mensagem = mensagemDoProblema(Problema(Defeito.NOME_INVALIDO, nome.take(60))))
        }
        val chave = nome.lowercase()
        val jaVisto = vistos[chave]
        if (jaVisto != null) {
            return ResultadoDaFicha.Falta(linha.chave, null, noNome = true, mensagem = "${limpo(jaVisto)} já está na lista.")
        }
        vistos[chave] = nome
        val nomeAntes = linha.opcaoId?.let { ativasPorId[it]?.second?.nome }
        val mudouNome = nomeAntes == null || nomeAntes.trim().lowercase() != chave
        if (mudouNome && chave in inativasPorChave) {
            return ResultadoDaFicha.Falta(linha.chave, null, noNome = true, mensagem = "${limpo(inativasPorChave.getValue(chave))} já está na lista.")
        }
    }

    val porTamanho = passo is PassoDaFicha.Opcoes && !etapa.vemTudo && tamanhos.isNotEmpty() &&
        (opcoesAtivasAntes.any { it.first.precoPorTamanho.isNotEmpty() } || linhasValidas.any { l -> tamanhos.any { (t, _) -> t.id in l.precos } })

    for (linha in linhasValidas) {
        val opAntes = linha.opcaoId?.let { ativasPorId[it]?.first }
        validarPrecosDaLinha(linha, opAntes, passo, etapa, tamanhos, porTamanho, exigePrecoDoPago)?.let { return it }
    }

    var atual = c
    val mantidos = linhasValidas.mapNotNull { it.opcaoId }.filterTo(HashSet()) { it in ativasPorId }
    for ((op, _) in opcoesAtivasAntes) {
        if (op.id !in mantidos) atual = atual.semOpcao(op.id)
    }

    // Renomeia quem não bate em irmã primeiro; se duas trocaram de nome entre si, abre caminho com um nome provisório.
    val pendentes = LinkedHashMap<String, String>()
    for (linha in linhasValidas) {
        val id = linha.opcaoId?.takeIf { it in mantidos } ?: continue
        val nomeAntes = ativasPorId.getValue(id).second.nome
        val nomeNovo = linha.nome.trim()
        if (linha.nome != nomeAntes && nomeNovo != nomeAntes) pendentes[id] = nomeNovo
    }
    atual = renomearPendentes(atual, etapa.id, pendentes, novoId)

    val idsFinais = ArrayList<String>(linhasValidas.size)
    for (linha in linhasValidas) {
        val existenteId = linha.opcaoId?.takeIf { it in mantidos }
        if (existenteId != null) {
            idsFinais += existenteId
        } else {
            val antes = atual.opcoes.size
            atual = atual.comOpcao(etapa.id, linha.nome.trim(), novoId)
            val nova = atual.opcoes.drop(antes).singleOrNull()
                ?: return ResultadoDaFicha.Falta(linha.chave, null, noNome = true, mensagem = "${limpo(linha.nome)} já está na lista.")
            idsFinais += nova.id
        }
    }

    for (i in linhasValidas.indices) {
        val linha = linhasValidas[i]
        val opId = idsFinais[i]
        val opAntes = linha.opcaoId?.let { ativasPorId[it]?.first }
        atual = aplicarPrecosDaLinha(atual, item.id, opId, opAntes, linha, passo, etapa, tamanhos, porTamanho)
    }

    // Só mexe em `ordem` se a sequência das linhas diferir da ordem que a tela já mostra: abrir e salvar fica igual.
    if (opcoesAtivasOrdenadas(atual, etapa.id).map { it.first.id } != idsFinais) {
        val ordemPorId = idsFinais.withIndex().associate { (i, id) -> id to i }
        atual = atual.copy(opcoes = atual.opcoes.map { op -> ordemPorId[op.id]?.let { op.copy(ordem = it) } ?: op })
    }

    return ResultadoDaFicha.Pronto(atual)
}

private fun renomearPendentes(
    c: CardapioDaCasa,
    etapaId: String,
    pendentes: MutableMap<String, String>,
    novoId: () -> String,
): CardapioDaCasa {
    if (pendentes.isEmpty()) return c
    val antesLista = c.lista.mapTo(HashSet()) { it.id }
    var atual = c
    var passo = 0
    while (pendentes.isNotEmpty()) {
        val listaPorId = atual.lista.associateBy { it.id }
        val nomesIrmas = atual.opcoes.filter { it.etapaId == etapaId }
            .associate { it.id to (listaPorId[it.opcaoDaCasaId]?.nome?.trim()?.lowercase().orEmpty()) }
        val livre = pendentes.entries.firstOrNull { (id, novo) ->
            val chave = novo.lowercase()
            nomesIrmas.none { (outroId, outroNome) -> outroId != id && outroNome == chave }
        }
        if (livre != null) {
            atual = atual.comNomeDaOpcao(livre.key, livre.value, novoId)
            pendentes.remove(livre.key)
        } else {
            val primeiro = pendentes.keys.first()
            var tmp = "~${++passo}"
            while (tmp in nomesIrmas.values) tmp = "~${++passo}"
            atual = atual.comNomeDaOpcao(primeiro, tmp, novoId)
        }
    }
    return semListaSobrando(atual, antesLista)
}

private fun validarPrecosDaLinha(
    linha: LinhaDaFicha,
    opAntes: OpcaoDaEtapa?,
    passo: PassoDaFicha,
    etapa: Etapa,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    porTamanho: Boolean,
    exigePrecoDoPago: Boolean = false,
): ResultadoDaFicha.Falta? = when (passo) {
    is PassoDaFicha.Tamanhos -> if (passo.comPreco) validarPrecoPrincipal(linha, null, null, linha.precos[""]) else null
    is PassoDaFicha.Sabores -> when {
        !passo.comPreco -> null
        tamanhos.isEmpty() -> validarPrecoPrincipal(linha, null, null, linha.precos[""])
        else -> tamanhos.firstNotNullOfOrNull { (tam, casa) ->
            validarPrecoPrincipal(linha, tam.id, casa.nome, linha.precos[tam.id])
        }
    }
    is PassoDaFicha.Opcoes -> when {
        etapa.vemTudo -> linha.precos.entries.firstOrNull { (_, v) -> v != null && !Cents.isValid(v) }?.let { (k, _) ->
            ResultadoDaFicha.Falta(linha.chave, k.ifEmpty { null }, noNome = false, mensagem = mensagemDoProblema(Problema(Defeito.PRECO_INVALIDO, limpo(linha.nome))))
        }
        porTamanho -> tamanhos.firstNotNullOfOrNull { (tam, casa) ->
            val eraNull = !exigePrecoDoPago && opAntes != null && opAntes.acrescimoEm(tam.id) == null
            validarAcrescimo(linha, tam.id, casa.nome, linha.precos[tam.id], passo.pago, eraNull)
        }
        else -> {
            val eraNull = !exigePrecoDoPago && opAntes != null && opAntes.precoCents == null
            validarAcrescimo(linha, null, null, linha.precos[""], passo.pago, eraNull)
        }
    }
    is PassoDaFicha.Quantas -> null
}

private fun validarPrecoPrincipal(
    linha: LinhaDaFicha,
    tamanhoId: String?,
    nomeTamanho: String?,
    valor: Long?,
): ResultadoDaFicha.Falta? {
    val nome = limpo(linha.nome)
    if (valor != null && !Cents.isValid(valor)) {
        return ResultadoDaFicha.Falta(linha.chave, tamanhoId, noNome = false, mensagem = mensagemDoProblema(Problema(Defeito.PRECO_INVALIDO, nome)))
    }
    if (valor == null || valor == 0L) {
        val onde = if (nomeTamanho == null) nome else "$nome (${limpo(nomeTamanho)})"
        return ResultadoDaFicha.Falta(linha.chave, tamanhoId, noNome = false, mensagem = "Falta o preço de $onde. Escreva ou toque em Tirar.")
    }
    return null
}

private fun validarAcrescimo(
    linha: LinhaDaFicha,
    tamanhoId: String?,
    nomeTamanho: String?,
    valor: Long?,
    pago: Boolean,
    eraNull: Boolean,
): ResultadoDaFicha.Falta? {
    val nome = limpo(linha.nome)
    if (valor != null && !Cents.isValid(valor)) {
        return ResultadoDaFicha.Falta(linha.chave, tamanhoId, noNome = false, mensagem = mensagemDoProblema(Problema(Defeito.PRECO_INVALIDO, nome)))
    }
    if (valor == null && pago && !eraNull) {
        val onde = if (nomeTamanho == null) nome else "$nome (${limpo(nomeTamanho)})"
        return ResultadoDaFicha.Falta(linha.chave, tamanhoId, noNome = false, mensagem = "Quanto você cobra a mais por $onde? Se não cobra, escreva 0.")
    }
    return null
}

private fun aplicarPrecosDaLinha(
    c: CardapioDaCasa,
    itemId: String,
    opId: String,
    opAntes: OpcaoDaEtapa?,
    linha: LinhaDaFicha,
    passo: PassoDaFicha,
    etapa: Etapa,
    tamanhos: List<Pair<OpcaoDaEtapa, OpcaoDaCasa>>,
    porTamanho: Boolean,
): CardapioDaCasa {
    var atual = c
    val opAtual = atual.opcoes.firstOrNull { it.id == opId } ?: return atual
    when (passo) {
        is PassoDaFicha.Tamanhos -> if (passo.comPreco) {
            val preco = linha.precos[""]
            if (opAtual.precoCents != preco) atual = atual.comPreco(itemId, opId, null, preco)
        }
        is PassoDaFicha.Sabores -> if (passo.comPreco) {
            if (tamanhos.isEmpty()) {
                val preco = linha.precos[""]
                if (opAtual.precoCents != preco) atual = atual.comPreco(itemId, opId, null, preco)
            } else {
                for ((tam, _) in tamanhos) {
                    val preco = linha.precos[tam.id]
                    val cur = atual.opcoes.first { it.id == opId }.precoPorTamanho[tam.id]
                    if (cur != preco) atual = atual.comPreco(itemId, opId, tam.id, preco)
                }
            }
        }
        is PassoDaFicha.Opcoes -> when {
            etapa.vemTudo -> if (opAntes == null) {
                atual = atual.comPreco(itemId, opId, null, 0L)
            }
            porTamanho -> {
                val desejados = tamanhos.associate { (tam, _) ->
                    val raw = linha.precos[tam.id]
                    val eraNull = opAntes != null && opAntes.acrescimoEm(tam.id) == null
                    tam.id to when {
                        raw != null -> raw
                        eraNull -> null
                        else -> 0L
                    }
                }
                if (tamanhos.any { (tam, _) -> opAtual.acrescimoEm(tam.id) != desejados[tam.id] }) {
                    if (opAtual.precoCents != null) atual = atual.comPreco(itemId, opId, null, null)
                    for ((tamId, valor) in desejados) {
                        val cur = atual.opcoes.first { it.id == opId }.precoPorTamanho[tamId]
                        if (cur != valor) atual = atual.comPreco(itemId, opId, tamId, valor)
                    }
                }
            }
            else -> {
                val raw = linha.precos[""]
                val eraNull = opAntes != null && opAntes.precoCents == null
                val desejado = when {
                    raw != null -> raw
                    eraNull -> null
                    else -> 0L
                }
                if (opAtual.precoCents != desejado) atual = atual.comPreco(itemId, opId, null, desejado)
            }
        }
        is PassoDaFicha.Quantas -> Unit
    }
    return atual
}

// ---- 4. Quantas o cliente escolhe

data class QuantasNoTamanho(val tamanhoId: String?, val nome: String, val max: Int, val teto: Int)

fun quantasDoPasso(c: CardapioDaCasa, etapaId: String): List<QuantasNoTamanho> {
    val etapa = c.etapas.firstOrNull { it.id == etapaId } ?: return emptyList()
    val teto = tetoDaEtapa(c, etapa)
    val tamanhos = tamanhosAtivosDoItem(c, etapa.itemId)
    if (tamanhos.isEmpty()) {
        val nome = if (ehMistura(etapa)) "Carnes" else maiuscula(limpo(etapa.nome))
        return listOf(QuantasNoTamanho(null, nome, etapa.limite.max.coerceIn(1, teto), teto))
    }
    return tamanhos.map { (tam, casa) ->
        val limite = etapa.limitePorTamanho[tam.id] ?: etapa.limite
        QuantasNoTamanho(tam.id, limpo(casa.nome), limite.max.coerceIn(1, teto), teto)
    }
}

fun CardapioDaCasa.comQuantas(etapaId: String, tamanhoId: String?, max: Int): CardapioDaCasa {
    val etapa = etapas.firstOrNull { it.id == etapaId } ?: return this
    if (etapa.tipo == TipoEtapa.TAMANHO) return this
    val teto = tetoDaEtapa(this, etapa)
    val novoMax = max.coerceIn(1, teto)
    val minPiso = if (etapa.tipo == TipoEtapa.SABORES) 1 else 0
    fun ajustar(l: Limite): Limite = Limite(l.min.coerceIn(minPiso, novoMax), novoMax)

    if (tamanhoId == null) {
        val novoLimite = ajustar(etapa.limite)
        if (novoLimite == etapa.limite) return this
        return copy(etapas = etapas.map { if (it.id == etapaId) it.copy(limite = novoLimite) else it })
    }

    val tamanhosDoItem = etapas.filter { it.itemId == etapa.itemId && it.tipo == TipoEtapa.TAMANHO }
        .flatMap { t -> opcoes.filter { it.etapaId == t.id } }
        .mapTo(HashSet()) { it.id }
    if (tamanhoId !in tamanhosDoItem) return this

    val atual = etapa.limitePorTamanho[tamanhoId] ?: etapa.limite
    val novoLimite = ajustar(atual)
    if (novoLimite == atual && (tamanhoId in etapa.limitePorTamanho || novoLimite == etapa.limite)) return this
    val novoMapa = etapa.limitePorTamanho + (tamanhoId to novoLimite)
    return copy(etapas = etapas.map { if (it.id == etapaId) it.copy(limitePorTamanho = novoMapa) else it })
}

// ---- 5. Mudar preço, preço curto e o que acaba

data class GrupoDePreco(val titulo: String?, val passo: PassoDaFicha?, val linhas: List<LinhaDaFicha>)

fun precosDoItem(c: CardapioDaCasa, itemId: String): List<GrupoDePreco> {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return emptyList()
    val etapasPorId = c.etapas.associateBy { it.id }
    val brutos = buildList {
        if (item.ondeFicaOPreco == OndeFicaOPreco.ITEM) {
            add(GrupoDePreco("Preço", null, listOf(LinhaDaFicha(item.id, null, item.nome, mapOf("" to item.precoCents)))))
        }
        for (passo in passosDoItem(c, itemId)) {
            when (passo) {
                is PassoDaFicha.Tamanhos -> if (passo.comPreco) {
                    val linhas = linhasDaFicha(c, passo)
                    if (linhas.isNotEmpty()) add(GrupoDePreco("Tamanhos", passo, linhas))
                }
                is PassoDaFicha.Sabores -> if (passo.comPreco) {
                    val linhas = linhasDaFicha(c, passo)
                    if (linhas.isNotEmpty()) add(GrupoDePreco("Sabores", passo, linhas))
                }
                is PassoDaFicha.Opcoes -> {
                    val etapa = etapasPorId[passo.etapaId] ?: continue
                    if (!etapa.ativa || etapa.vemTudo) continue
                    val linhas = linhasDaFicha(c, passo)
                    if (linhas.isEmpty()) continue
                    if (passo.pago || linhas.any { l -> l.precos.values.any { v -> (v ?: 0L) > 0L } }) {
                        add(GrupoDePreco(textoDoPasso(c, passo).linhaNoEditar, passo, linhas))
                    }
                }
                is PassoDaFicha.Quantas -> Unit
            }
        }
    }
    return if (brutos.size == 1) listOf(brutos.single().copy(titulo = null)) else brutos
}

fun aplicarPrecos(c: CardapioDaCasa, itemId: String, grupos: List<GrupoDePreco>): ResultadoDaFicha {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return ResultadoDaFicha.Pronto(c)
    val tamanhos = tamanhosAtivosDoItem(c, itemId)
    val etapasDoItem = c.etapas.filter { it.itemId == itemId }
    val opcoesAtivasPorEtapa = c.opcoes.filter { it.ativa }.groupBy { it.etapaId }

    var atual = c
    for (grupo in grupos) {
        val passo = grupo.passo
        if (passo == null) {
            if (item.ondeFicaOPreco != OndeFicaOPreco.ITEM) continue
            val linha = grupo.linhas.firstOrNull() ?: continue
            val preco = linha.precos[""]
            if (preco != null && !Cents.isValid(preco)) {
                return ResultadoDaFicha.Falta(linha.chave, null, noNome = false, mensagem = mensagemDoProblema(Problema(Defeito.PRECO_INVALIDO, limpo(linha.nome))))
            }
            val falta = preco == null || (preco == 0L && item.copy(precoCents = 0L).faltaOPreco(etapasDoItem) { id -> opcoesAtivasPorEtapa[id].orEmpty() })
            if (falta) {
                return ResultadoDaFicha.Falta(linha.chave, null, noNome = false, mensagem = "Falta o preço de ${limpo(linha.nome)}.")
            }
            if (atual.itens.first { it.id == itemId }.precoCents != preco) {
                atual = atual.comPreco(itemId, null, null, preco)
            }
            continue
        }

        val etapa = atual.etapas.firstOrNull { it.id == passo.etapaId && it.itemId == itemId } ?: continue
        val opcoesAtivas = opcoesAtivasOrdenadas(atual, etapa.id)
        val ativasPorId = opcoesAtivas.associateBy { it.first.id }
        val porTamanho = passo is PassoDaFicha.Opcoes && !etapa.vemTudo && tamanhos.isNotEmpty() &&
            (opcoesAtivas.any { it.first.precoPorTamanho.isNotEmpty() } || grupo.linhas.any { l -> tamanhos.any { (t, _) -> t.id in l.precos } })

        for (linha in grupo.linhas) {
            val opId = linha.opcaoId?.takeIf { it in ativasPorId } ?: continue
            val opAntes = ativasPorId.getValue(opId).first
            validarPrecosDaLinha(linha, opAntes, passo, etapa, tamanhos, porTamanho)?.let { return it }
        }
        for (linha in grupo.linhas) {
            val opId = linha.opcaoId?.takeIf { it in ativasPorId } ?: continue
            val opAntes = ativasPorId.getValue(opId).first
            atual = aplicarPrecosDaLinha(atual, itemId, opId, opAntes, linha, passo, etapa, tamanhos, porTamanho)
        }
    }
    return ResultadoDaFicha.Pronto(atual)
}

/** O preço fixo no item está faltando? R$ 0,00 vale quando uma escolha obrigatória sempre cobra. */
fun faltaPrecoNoItem(c: CardapioDaCasa, itemId: String): Boolean {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return false
    if (item.ondeFicaOPreco != OndeFicaOPreco.ITEM) return false
    val etapas = c.etapas.filter { it.itemId == itemId && it.ativa }
    return item.faltaOPreco(etapas) { id -> c.opcoes.filter { it.etapaId == id && it.ativa } }
}

/** A opção ativa está sem preço gravado (ou sem preço neste tamanho): o cliente não a vê. */
fun opcaoSemPreco(c: CardapioDaCasa, opcaoId: String, tamanhoId: String? = null): Boolean {
    val op = c.opcoes.firstOrNull { it.id == opcaoId && it.ativa } ?: return false
    return if (tamanhoId.isNullOrEmpty()) op.precoCents == null && op.precoPorTamanho.isEmpty()
    else op.acrescimoEm(tamanhoId) == null
}

fun precoCurto(c: CardapioDaCasa, itemId: String): String {
    val item = c.itens.firstOrNull { it.id == itemId } ?: return ""
    val etapas = c.etapas.filter { it.itemId == itemId && it.ativa }
    return when (item.ondeFicaOPreco) {
        OndeFicaOPreco.ITEM -> item.precoCents
            ?.takeUnless { item.faltaOPreco(etapas) { id -> c.opcoes.filter { it.etapaId == id && it.ativa } } }
            ?.let(::reais) ?: "Coloque o preço"
        OndeFicaOPreco.TAMANHO -> {
            val tamanhos = tamanhosAtivosDoItem(c, itemId)
            if (tamanhos.isEmpty() || tamanhos.all { (it.first.precoCents ?: 0L) <= 0L }) {
                "Coloque o preço"
            } else {
                // "300 ml 25" confunde; tamanho com número no nome leva "R$" antes do preço, com espaço que não quebra a linha.
                val moeda = if (tamanhos.any { (_, casa) -> casa.nome.any(Char::isDigit) }) "R$\u00A0" else ""
                tamanhos.joinToString(" · ") { (op, casa) ->
                    val nome = limpo(casa.nome)
                    op.precoCents?.takeIf { it > 0L }?.let { "$nome $moeda${valorCurto(it)}" } ?: "$nome sem preço"
                }
            }
        }
        OndeFicaOPreco.SABORES -> {
            val sabores = etapas.firstOrNull { it.tipo == TipoEtapa.SABORES }?.let { opcoesAtivasOrdenadas(c, it.id) }.orEmpty()
            if (sabores.isEmpty()) return "Coloque o preço"
            val tamanhos = tamanhosAtivosDoItem(c, itemId)
            val valores = if (tamanhos.isEmpty()) {
                sabores.mapNotNull { it.first.principalEm(null)?.takeIf { v -> v > 0L } }
            } else {
                tamanhos.flatMap { (tam, _) -> sabores.mapNotNull { it.first.principalEm(tam.id)?.takeIf { v -> v > 0L } } }
            }
            if (valores.isEmpty()) return "Coloque o preço"
            val min = valores.min()
            val max = valores.max()
            if (min == max) reais(min) else "de R$\u00A0${valorCurto(min)} a R$\u00A0${valorCurto(max)}"
        }
    }
}

fun oQueAcabaNoItem(c: CardapioDaCasa, itemId: String, dia: LocalDate): List<LinhaDaOpcao> {
    if (c.itens.none { it.id == itemId }) return emptyList()
    val listaPorId = c.lista.associateBy { it.id }
    val etapas = c.etapas.filter { it.itemId == itemId && (it.ativa || it.vemTudo) && it.tipo != TipoEtapa.TAMANHO }
        .sortedWith(compareBy<Etapa> { it.ordem }.thenBy { it.id })
    val etapasPorOpcao = LinkedHashMap<String, LinkedHashSet<String>>()
    val aparece = HashSet<String>()

    for (etapa in etapas) {
        val nomeEtapa = if (ehMistura(etapa)) "carnes" else minuscula(limpo(etapa.nome))
        for ((op, daCasa) in opcoesAtivasOrdenadas(c, etapa.id)) {
            if (etapa.vemTudo || etapa.tipo != TipoEtapa.ESCOLHA || op.precoCents != null || op.precoPorTamanho.isNotEmpty()) {
                aparece += daCasa.id
            }
            val nomes = etapasPorOpcao.getOrPut(daCasa.id) { LinkedHashSet() }
            if (nomeEtapa.isNotEmpty()) nomes += nomeEtapa
        }
    }

    return etapasPorOpcao.map { (id, nomesEtapas) ->
        val daCasa = listaPorId.getValue(id)
        val acabouHoje = daCasa.acabou?.valeEm(dia) == true
        LinhaDaOpcao(
            opcaoDaCasaId = daCasa.id,
            nome = limpo(daCasa.nome),
            detalhe = maiuscula(nomesEtapas.joinToString(", ")),
            alerta = when {
                acabouHoje -> if (daCasa.acabou?.soNoDia != null) "ACABOU · só hoje, volta às 6h" else "ACABOU · até você religar"
                id !in aparece -> "Não aparece: falta o preço"
                dia !in daCasa.dias -> "Hoje não aparece: só ${minuscula(textoDosDias(daCasa.dias.iso))}"
                else -> null
            },
            ligado = !acabouHoje,
        )
    }
}

// ---- Apoio

private val NOMES_MISTURA = setOf("mistura", "misturas", "carne", "carnes")
private val NOMES_PAGOS = setOf("adicionais", "adicional", "extras", "extra", "coberturas", "cobertura", "acrescimos", "acrescimo")

private fun ehMistura(etapa: Etapa): Boolean = nomeSimples(etapa.nome) in NOMES_MISTURA

private fun ehBorda(etapa: Etapa): Boolean = nomeSimples(etapa.nome).let { it == "borda" || it == "bordas" || it.startsWith("borda ") }

private fun ehAcompanhamentos(etapa: Etapa): Boolean = nomeSimples(etapa.nome).let { it == "acompanhamentos" || it == "acompanhamento" }

private fun ehMarmita(item: Item?): Boolean = item != null && nomeSimples(item.nome).let { "marmit" in it || "quentinha" in it }

private fun ehOpcional(etapa: Etapa): Boolean = etapa.limite.min == 0 && etapa.limitePorTamanho.values.all { it.min == 0 }

private fun ehPago(etapa: Etapa, opcoes: List<OpcaoDaEtapa>): Boolean {
    if (etapa.vemTudo) return false
    if (ehBorda(etapa)) return true
    if (!ehOpcional(etapa)) return false
    if (nomeSimples(etapa.nome) in NOMES_PAGOS) return true
    if (opcoes.isEmpty()) return false
    return opcoes.all { op ->
        val valores = if (op.precoPorTamanho.isNotEmpty()) op.precoPorTamanho.values else listOf(op.precoCents)
        valores.all { it == null || it > 0L }
    }
}

private fun temPassoQuantas(etapa: Etapa, pago: Boolean, opcional: Boolean): Boolean =
    ehMistura(etapa) || (!pago && (opcional || etapa.limite.max > 1 || etapa.limitePorTamanho.isNotEmpty())) || (pago && !ehBorda(etapa) && etapa.limitePorTamanho.isNotEmpty())

private fun tetoDaEtapa(c: CardapioDaCasa, etapa: Etapa): Int {
    val ativas = c.opcoes.filter { it.etapaId == etapa.id && it.ativa }
    val cabem = if (etapa.tipo == TipoEtapa.SABORES) {
        maxOf(ativas.count { !it.naoMistura }, if (ativas.isEmpty()) 0 else 1)
    } else {
        ativas.size
    }
    return cabem.coerceAtLeast(1)
}

private fun tamanhosAtivosDoItem(c: CardapioDaCasa, itemId: String): List<Pair<OpcaoDaEtapa, OpcaoDaCasa>> =
    c.etapas.firstOrNull { it.itemId == itemId && it.ativa && it.tipo == TipoEtapa.TAMANHO }
        ?.let { opcoesAtivasOrdenadas(c, it.id) }.orEmpty()

private fun opcoesAtivasOrdenadas(c: CardapioDaCasa, etapaId: String): List<Pair<OpcaoDaEtapa, OpcaoDaCasa>> {
    val listaPorId = c.lista.associateBy { it.id }
    return c.opcoes.filter { it.etapaId == etapaId && it.ativa }
        .mapNotNull { op -> listaPorId[op.opcaoDaCasaId]?.let { op to it } }
        .sortedWith(compareBy<Pair<OpcaoDaEtapa, OpcaoDaCasa>> { it.first.ordem }.thenBy(porNome) { it.second.nome }.thenBy { it.first.id })
        .groupBy { it.first.grupo }.values.flatten()
}

private fun valorCurto(cents: Long): String = reais(cents).removePrefix("R$ ").removeSuffix(",00")

private val porNome: Comparator<String> = run {
    val collator = Collator.getInstance(Locale.forLanguageTag("pt-BR")).apply { strength = Collator.SECONDARY }
    Comparator { a, b -> synchronized(collator) { collator.compare(a, b) } }
}

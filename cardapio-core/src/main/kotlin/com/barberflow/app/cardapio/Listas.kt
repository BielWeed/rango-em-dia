package com.barberflow.app.cardapio

import java.time.LocalDate

internal const val MAIS = "mais"
internal const val ANTES = "antes"
internal const val VOLTAR = "voltar"
internal const val VER_CARRINHO = "carrinho"
internal const val NENHUM = "nenhum"
internal const val MAIOR = "maior"
internal const val MENOR = "menor"
internal const val FECHAR = "fechar"
internal const val PEDIR = "pedir"
internal const val MUDAR_QUANTIDADE = "quantidade"
internal const val TIRAR = "tirar"
internal const val INGREDIENTE = "ingrediente"
internal const val REPETIR = "repetir"

/** Escolha única tem páginas deste tamanho. Resposta com vários números sai sempre com a lista inteira (§4.3). */
internal const val POR_PAGINA = 10

/** Até este tanto de linhas, o carrinho inteiro aparece com o detalhe de cada uma. */
private const val COM_DETALHE = 8

/** Uma opção numerada: o [token] fica no estado, o [texto] vai para o cliente. */
internal data class Opcao(val token: String, val texto: String, val grupo: String? = null)

/** Uma tela pronta. `limite.min == 0` = a última opção é a que vai sozinha ("Nenhum", "Ver carrinho"). */
internal data class Desenho(
    val opcoes: List<Opcao> = emptyList(),
    val limite: Limite = Limite(1, 1),
    val titulo: String? = null,
    val corpo: List<String> = emptyList(),
    val extra: List<String> = emptyList(),
    val pagina: Int = 0,
    val rodape: Boolean = true,
) {
    fun fala(avisos: List<String>) = Fala(avisos.filter { it.isNotEmpty() }.distinct(), titulo, corpo, opcoes.map { OpcaoDaFala(it.texto, it.grupo) }, extra, rodape)
}

/** Escolha única: até [POR_PAGINA] opções por mensagem, e depois as de navegação. */
internal fun paginado(pagina: Int, opcoes: List<Opcao>, fixas: List<Opcao>): Desenho {
    val paginas = opcoes.chunked(POR_PAGINA)
    val atual = pagina.coerceIn(0, paginas.lastIndex.coerceAtLeast(0))
    val mais = if (atual < paginas.lastIndex) listOf(Opcao(MAIS, "Ver mais")) else emptyList()
    val antes = if (atual > 0) listOf(Opcao(ANTES, "Ver os anteriores")) else emptyList()
    return Desenho(paginas.getOrElse(atual) { emptyList() } + mais + antes + fixas, pagina = atual)
}

/** O que cada tela mostra, sempre a partir do que está à venda agora. Não decide nada: só lista. */
internal class Listas(private val casa: CasaNoTurno) {
    private val c = casa.cardapio
    private val hoje: LocalDate = casa.momento.dia

    // ---- Consultas

    fun podeEntrar(cardapioId: String): Boolean = casa.conferencias[cardapioId]?.pode == Confirmacao.PODE

    fun visiveis(cardapioId: String): List<Categoria> = c.categorias.filter { it.cardapioId == cardapioId }.filter { it.ativa }
        .sortedWith(compareBy<Categoria> { it.ordem }.thenBy { it.id })
        .filter { itensDaCategoria(c, it.id, hoje).isNotEmpty() }

    fun nomeDoItem(id: String): String = c.itens.firstOrNull { it.id == id }?.nome.orEmpty()
    fun nomeDaOpcao(id: String): String = daCasa(id)?.nome.orEmpty()
    fun opcaoTemAlcool(id: String): Boolean = daCasa(id)?.alcool == true
    private fun daCasa(opcaoId: String) = c.opcoes.firstOrNull { it.id == opcaoId }?.let { o -> c.lista.firstOrNull { it.id == o.opcaoDaCasaId } }

    fun aVenda(itemId: String, dia: LocalDate = hoje): ItemAVenda? = (situacao(c, itemId, dia) as? Situacao.AVenda)?.item
    fun itemDe(m: Montagem, r: Rascunho): ItemAVenda? = aVenda(r.itemId, casa.diaDe(m, r.cardapioId))

    /** O tamanho escolhido, se ainda está à venda. */
    fun tamanhoDe(item: ItemAVenda, escolhas: Escolhas): String? = item.tamanho?.let { etapa ->
        escolhas.porEtapa[etapa.etapa.id]?.singleOrNull()?.takeIf { id -> etapa.opcoes.any { it.id == id } }
    }

    /** Para quem disse ter menos de 18, a opção com álcool nem aparece. */
    fun possiveis(m: Montagem, etapa: EtapaAVenda, tamanhoId: String?): List<OpcaoAVenda> =
        etapa.opcoesPara(tamanhoId).filter { m.maiorDeIdade != false || !it.casa.alcool }

    fun limite(etapa: EtapaAVenda, tamanhoId: String?, possiveis: List<OpcaoAVenda>): Limite =
        etapa.limitePara(tamanhoId).let { Limite(it.min, minOf(it.max, possiveis.size)) }

    fun comRetiraveis(m: Montagem): List<Int> = m.carrinho.indices.filter { m.carrinho[it].retrato.retiraveis.isNotEmpty() }

    fun etapasDaUltima(m: Montagem): List<EtapaAVenda> {
        val ultima = m.carrinho.lastOrNull() ?: return emptyList()
        val item = aVenda(ultima.itemId) ?: return emptyList()
        val tamanhoId = tamanhoDe(item, ultima.escolhas)
        return item.etapas.filter { possiveis(m, it, tamanhoId).isNotEmpty() }
    }

    // ---- Por onde começa

    private fun principais(): List<String> {
        val valendo = casa.momento.valendo.map { it.cardapioId }.toSet()
        return c.cardapios.filter { it.id in valendo }.sortedBy { it.ordem }.map { it.id }.filter { podeEntrar(it) }.filter { visiveis(it).isNotEmpty() }
    }

    private fun acompanhantes(): List<String> = casa.momento.acompanhantes.filter { podeEntrar(it) }.filter { visiveis(it).isNotEmpty() }

    /** Um principal só: as categorias dele. Dois ou mais: qual cardápio. Os acompanhantes vêm sempre por último. */
    fun entradas(): List<String> {
        val principais = principais()
        val primeiras = if (principais.size == 1) visiveis(principais.single()).map { "categoria:${it.id}" } else principais.map { "cardapio:$it" }
        return primeiras + acompanhantes().map { "cardapio:$it" }
    }

    /** Um principal com uma categoria comum: o robô já lista os itens, sem perguntar a categoria. */
    fun atalho(): String? = principais().singleOrNull()
        ?.let { visiveis(it).singleOrNull() }?.takeIf { !it.variosDeUmaVez }?.id

    // ---- Telas

    fun desenhar(m: Montagem): Desenho? = when (m.tela) {
        Tela.INICIO -> inicio(m)
        Tela.CATEGORIAS -> categorias(m)
        Tela.ITENS -> itens(m)
        Tela.VARIOS -> varios(m)
        Tela.QUANTAS -> quantas(m)
        Tela.ETAPA -> etapa(m)
        Tela.IDADE -> idade(m)
        Tela.CARRINHO -> carrinho(m)
        Tela.QUAL_LINHA -> qualLinha(m)
        Tela.QUANTIDADE -> m.linha?.let(m.carrinho::getOrNull)?.let { Desenho(titulo = "${it.retrato.nome}: quantas?", extra = listOf("Mande um número de 1 a $QUANTIDADE_MAXIMA.")) }
        Tela.INGREDIENTES -> ingredientes(m)
        Tela.QUAL_ETAPA -> qualEtapa(m)
    }

    private fun nomeCardapio(id: String) = c.cardapios.first { it.id == id }.nome
    private fun titulo(m: Montagem) = if (m.carrinho.isEmpty()) "O que vai ser hoje?" else "O que mais?"
    private fun verCarrinho(m: Montagem) = if (m.carrinho.isEmpty()) emptyList() else listOf(Opcao(VER_CARRINHO, "Ver carrinho"))

    private fun entrada(token: String): Opcao {
        val id = token.substringAfter(':')
        return Opcao(token, if (token.startsWith("cardapio:")) nomeCardapio(id) else c.categorias.first { it.id == id }.nome)
    }

    private fun aindaHoje(): List<String> = casa.momento.aindaHoje.map { "${nomeCardapio(it.cardapioId)}: hoje a partir das ${hora(it.aceitaDe, casa.fuso)}" }

    private fun inicio(m: Montagem): Desenho? {
        val entradas = entradas().ifEmpty { return null }
        return paginado(m.pagina, entradas.map(::entrada), verCarrinho(m)).copy(titulo = titulo(m), extra = aindaHoje())
    }

    private fun categorias(m: Montagem): Desenho? {
        val id = m.cardapioId?.takeIf(::podeEntrar) ?: return null
        val categorias = visiveis(id).ifEmpty { return null }
        return paginado(m.pagina, categorias.map { entrada("categoria:${it.id}") }, listOf(Opcao(VOLTAR, "Voltar")) + verCarrinho(m)).copy(titulo = nomeCardapio(id))
    }

    /** A categoria da tela, enquanto o cardápio dela aceita item novo. */
    private fun categoria(m: Montagem) = c.categorias.firstOrNull { it.id == m.categoriaId }?.takeIf { podeEntrar(it.cardapioId) }

    private fun itens(m: Montagem): Desenho? {
        val categoria = categoria(m) ?: return null
        val itens = itensDaCategoria(c, categoria.id, hoje).ifEmpty { return null }
        val direto = atalho() == categoria.id
        val navegar = if (direto) acompanhantes().map { entrada("cardapio:$it") } else listOf(Opcao(VOLTAR, "Voltar"))
        val opcoes = itens.map { aVenda ->
            val item = aVenda.item
            val preco = if (item.ondeFicaOPreco == OndeFicaOPreco.ITEM) ", ${reais(item.precoCents ?: 0L)}" else ""
            Opcao("item:${item.id}", limpo(item.nome) + preco + (if (item.descricao.isBlank()) "" else "\n${limpo(item.descricao)}"))
        }
        return paginado(m.pagina, opcoes, navegar + verCarrinho(m))
            .copy(titulo = if (direto) titulo(m) else limpo(categoria.nome), extra = if (direto) aindaHoje() else emptyList())
    }

    private fun varios(m: Montagem): Desenho? {
        val categoria = categoria(m) ?: return null
        val itens = itensDaCategoria(c, categoria.id, hoje).ifEmpty { return null }
        // A saída vai sozinha, como o "Nenhum": por isso é uma só.
        val saida = verCarrinho(m).ifEmpty { if (entradas().size > 1) listOf(Opcao(VOLTAR, "Voltar")) else emptyList() }
        return Desenho(
            opcoes = itens.map { Opcao("item:${it.item.id}", "${limpo(it.item.nome)}, ${reais(it.item.precoCents ?: 0L)}") } + saida,
            limite = Limite(if (saida.isEmpty()) 1 else 0, itens.size),
            titulo = "${limpo(categoria.nome)}: escolha uma ou mais",
            extra = exemplo("Responda os números juntos.", itens.indices.map { it + 1 }, itens.size),
        )
    }

    private fun quantas(m: Montagem): Desenho {
        val nomes = m.escolhidos.map { limpo(nomeDoItem(it)) }
        if (nomes.size == 1) return Desenho(titulo = "${nomes.single()}: quantas?", extra = listOf("Mande um número de 1 a $QUANTIDADE_MAXIMA."))
        val exemplo = nomes.indices.joinToString(" ") { "${3 - it % 3}" }
        return Desenho(titulo = "Quantas de cada, nesta ordem?", corpo = listOf(nomes.joinToString(", ")), extra = listOf("Exemplo: $exemplo"))
    }

    private fun etapa(m: Montagem): Desenho? {
        val r = m.rascunho ?: return null
        val item = itemDe(m, r) ?: return null
        val etapa = item.etapas.firstOrNull { it.etapa.id == m.etapaId } ?: return null
        val tamanhoId = tamanhoDe(item, r.escolhas)
        val possiveis = possiveis(m, etapa, tamanhoId).ifEmpty { return null }
        val limite = limite(etapa, tamanhoId, possiveis)
        val opcoes = possiveis.map { Opcao("opcao:${it.id}", textoDaOpcao(item, etapa, it, tamanhoId), it.opcao.grupo) }
        val nenhum = if (limite.min > 0) emptyList() else listOf(Opcao(NENHUM, semEscolha(etapa.etapa.nome, limite.max)))
        val nome = limpo(comTamanho(item.item.nome, item.tamanho?.opcoes?.firstOrNull { it.id == tamanhoId }?.nome))
        val primeira = r.escolhas.porEtapa.isEmpty() && m.conferencia == null
        val contem = if (primeira) listOfNotNull(Avisos.contem(listOf(item.item))) else emptyList()
        val titulo = pergunta(nome, etapa, limite)
        if (limite.max == 1 && opcoes.size > POR_PAGINA) return paginado(m.pagina, opcoes, nenhum).copy(titulo = titulo, extra = contem)
        return Desenho(opcoes + nenhum, limite, titulo, extra = ajudaDaEtapa(item, etapa, possiveis, limite) + contem)
    }

    private fun textoDaOpcao(item: ItemAVenda, etapa: EtapaAVenda, opcao: OpcaoAVenda, tamanhoId: String?): String {
        val nome = limpo(opcao.nome)
        return when (etapa.etapa.tipo) {
            TipoEtapa.TAMANHO -> {
                // Só o que muda com o tamanho: "G, até 2 misturas, R$ 27,00".
                val limites = item.etapas.filter { it.etapa.limitePorTamanho.isNotEmpty() }.map { it to it.limitePara(opcao.id) }
                    .filter { it.second.max > 0 }.map { (e, l) -> quantos(limpo(e.etapa.nome), l) }
                val preco = if (item.item.ondeFicaOPreco == OndeFicaOPreco.TAMANHO) listOf(reais(opcao.opcao.precoCents ?: 0L)) else emptyList()
                (listOf(nome) + limites + preco).joinToString(", ")
            }
            TipoEtapa.SABORES -> {
                val preco = if (item.item.ondeFicaOPreco == OndeFicaOPreco.SABORES) ", ${reais(opcao.opcao.principalEm(tamanhoId) ?: 0L)}" else ""
                nome + preco + (if (opcao.opcao.naoMistura) " (só sozinho)" else "")
            }
            TipoEtapa.ESCOLHA -> opcao.opcao.acrescimoEm(tamanhoId)?.takeIf { it > 0 }?.let { "$nome, + ${reais(it)}" } ?: nome
        }
    }

    private fun ajudaDaEtapa(item: ItemAVenda, etapa: EtapaAVenda, possiveis: List<OpcaoAVenda>, limite: Limite): List<String> {
        if (limite.max < 2) return emptyList()
        val media = etapa.etapa.tipo == TipoEtapa.SABORES && item.item.ondeFicaOPreco == OndeFicaOPreco.SABORES
        val frase = when {
            !media -> "Responda os números juntos."
            limite.max == 2 -> "Dois sabores: o preço é a média dos dois."
            else -> "Mais de um sabor: o preço é a média deles."
        }
        return exemplo(frase, possiveis.indices.filter { !possiveis[it].opcao.naoMistura }.map { it + 1 }, limite.max, limite.min)
    }

    private fun idade(m: Montagem): Desenho {
        val r = m.rascunho
        val item = r?.let { nomeDoItem(it.itemId) }.orEmpty()
        val nomes = if (r != null) {
            val opcoes = r.escolhas.porEtapa.values.flatten().filter(::opcaoTemAlcool).map(::nomeDaOpcao)
            if (c.itens.any { it.id == r.itemId && it.alcool }) listOf(item) else opcoes
        } else {
            m.escolhidos.filter { id -> c.itens.any { it.id == id && it.alcool } }.map(::nomeDoItem)
        }
        return Desenho(
            opcoes = listOf(Opcao(MAIOR, "Tenho 18 anos ou mais"), Opcao(MENOR, "Tenho menos de 18")),
            titulo = "Para incluir ${emListaCurta(nomes.map(::limpo))}, confirme: você tem 18 anos ou mais?",
        )
    }

    private fun carrinho(m: Montagem): Desenho? {
        val total = subtotal(m.carrinho.ifEmpty { return null }) ?: return null
        val destaque = m.destaque.mapNotNull(m.carrinho::getOrNull)
        val linhas = when {
            destaque.isNotEmpty() -> destaque.flatMap { listOf("*${tituloDaLinha(it)}*") + listOfNotNull(detalheDaLinha(it)) }
            m.carrinho.size <= COM_DETALHE -> m.carrinho.flatMap { listOf("*${tituloDaLinha(it)}*") + listOfNotNull(detalheCurto(it)) }
            else -> m.carrinho.map { cortado(tituloDaLinha(it), 110) }
        }
        val ingrediente = if (comRetiraveis(m).isEmpty()) emptyList() else listOf(Opcao(INGREDIENTE, "Tirar ingrediente"))
        val repetir = if (m.carrinho.last().retrato.temEtapas) listOf(Opcao(REPETIR, "Repetir com mudança")) else emptyList()
        return Desenho(
            opcoes = listOf(Opcao(FECHAR, "Fechar pedido"), Opcao(PEDIR, "Pedir mais"), Opcao(MUDAR_QUANTIDADE, "Mudar quantidade"), Opcao(TIRAR, "Tirar um item")) +
                ingrediente + repetir,
            corpo = linhas + listOf("", "*Subtotal: ${reais(total)}*"),
        )
    }

    private fun qualLinha(m: Montagem): Desenho? {
        val quais = if (m.acao == Acao.INGREDIENTE) comRetiraveis(m) else m.carrinho.indices.toList()
        if (quais.isEmpty()) return null
        val opcoes = quais.map { i -> Opcao("linha:$i", listOfNotNull(tituloDaLinha(m.carrinho[i]), detalheCurto(m.carrinho[i])).joinToString("\n")) }
        val titulo = when (m.acao) {
            Acao.TIRAR -> "Qual item quer tirar?"
            Acao.INGREDIENTE -> "Tirar ingrediente de qual?"
            else -> "Mudar a quantidade de qual?"
        }
        return paginado(m.pagina, opcoes, verCarrinho(m)).copy(titulo = titulo)
    }

    private fun ingredientes(m: Montagem): Desenho? {
        val linha = m.linha?.let(m.carrinho::getOrNull) ?: return null
        val retiraveis = linha.retrato.retiraveis.ifEmpty { return null }
        return Desenho(
            opcoes = retiraveis.map { Opcao("tirar:${it.chave}", limpo(it.nome) + it.de?.let { de -> ", ${em(limpo(de))}" }.orEmpty()) } + Opcao(NENHUM, "Não tirar nada"),
            limite = Limite(0, retiraveis.size),
            titulo = "O que quer tirar?",
            extra = exemplo("Pode mandar mais de um.", retiraveis.indices.map { it + 1 }, 2),
        )
    }

    private fun qualEtapa(m: Montagem): Desenho? {
        val etapas = etapasDaUltima(m).ifEmpty { return null }
        return Desenho(etapas.map { Opcao("etapa:${it.etapa.id}", maiuscula(limpo(it.etapa.nome))) } + verCarrinho(m), titulo = "O que quer mudar?")
    }
}

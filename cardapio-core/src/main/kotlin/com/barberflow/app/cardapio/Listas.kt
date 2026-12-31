package com.barberflow.app.cardapio

import java.time.LocalDate

internal const val MAIS = "mais"
internal const val ANTES = "antes"
internal const val SO_SOZINHO = " (só sozinho)"
internal const val VOLTAR = "voltar"
internal const val VER_CARRINHO = "carrinho"
internal const val NENHUM = "nenhum"
internal const val PRONTO = "pronto"
internal const val DE_NOVO = "de-novo"
internal const val MAIOR = "maior"
internal const val MENOR = "menor"
internal const val FECHAR = "fechar"
internal const val PEDIR = "pedir"
internal const val MUDAR_QUANTIDADE = "quantidade"
internal const val TIRAR = "tirar"
internal const val INGREDIENTE = "ingrediente"
internal const val REPETIR = "repetir"
internal const val ASSIM = "assim"

/** A tela mostra "Pronto, pode seguir": ali "pronto", "sim" e "certo" respondem a ela, e a mais ninguém. */
val Montagem.esperaPronto: Boolean get() = PRONTO in mostrados || ASSIM in mostrados

/** Escolha única tem páginas deste tamanho. Resposta com vários números sai sempre com a lista inteira (§4.3). */
internal const val POR_PAGINA = 10
/** Até este tanto de linhas, o carrinho inteiro aparece com o detalhe de cada uma. */
private const val COM_DETALHE = 8

/** Até este tanto de escolhas aparece em "Montando". Com mais, vale o fim da lista, que é o que ele acabou de escolher. */
private const val ESCOLHAS_A_VISTA = 15

/** Uma opção numerada: o [token] fica no estado, o [texto] vai para o cliente. */
internal data class Opcao(val token: String, val texto: String, val grupo: String? = null, val nome: String? = null, val emoji: String? = null, val maisCaro: Boolean = false) {
    /** Nome e preço, sem a descrição e sem a marca de escolhido. */
    val rotulo: String get() = texto.substringBefore('\n').removeSuffix(" ✓")
    /** O resumo do [rotulo] de item e de opção, e da conta de mais de um sabor, para saber se a casa mudou o que ele leu. */
    val lido: Int get() = if (token.startsWith("item:") || token.startsWith("opcao:")) rotulo.hashCode() + (if (maisCaro) LIDO_MAIS_CARO else 0) else 0
}

/** Quanto [Opcao.lido] anda quando só a conta de mais de um sabor mudou. Na média não soma nada: a lista lida antes desta versão continua valendo. */
internal const val LIDO_MAIS_CARO = 0x5AB0CA20

/** Uma tela pronta. `limite.min == 0` = há opção de saída ("Nenhum", "Ver carrinho") logo após as escolhas. */
internal data class Desenho(
    val opcoes: List<Opcao> = emptyList(),
    val limite: Limite = Limite(1, 1),
    val titulo: String? = null,
    val corpo: List<String> = emptyList(),
    val extra: List<String> = emptyList(),
    val pagina: Int = 0,
    val rodape: Boolean = true,
    val montando: List<String> = emptyList(),
    val lembrete: String? = null,
    val topo: String? = null,
    val emoji: String? = null,
) {
    fun fala(avisos: List<String>) = Fala(
        avisos.filter { it.isNotEmpty() }.distinct(), titulo, corpo, opcoes.map { OpcaoDaFala(it.texto, it.grupo, it.token.startsWith("item:"), it.nome, it.emoji ?: EMOJI_DA_ACAO[it.token], it.token in NAVEGA && !it.texto.startsWith("Mudar ")) },
        extra, rodape, montando = montando, lembrete = lembrete, topo = topo, emoji = emoji,
    )
}

/** Um emoji por ação do carrinho, do resumo e de mudança, para nenhuma opção da lista destoar sem ele. */
private val EMOJI_DA_ACAO = mapOf(
    FECHAR to Estilo.CERTO, PEDIR to Estilo.MAIS_UM, MUDAR_QUANTIDADE to Estilo.QUANTIDADE, TIRAR to Estilo.REMOVER, REPETIR to Estilo.DE_NOVO,
    "confirmar" to Estilo.CERTO, "observacao" to Estilo.ESCREVER, "itens" to Estilo.CARRINHO, "mudar-entrega" to Estilo.DE_NOVO,
    "mudar:entrega" to Estilo.ENTREGA, "mudar:pagamento" to Estilo.PAGAR,
)
/** Quem repete o último não tem de onde voltar: ali [VOLTAR] é "Mudar o pedido", uma escolha como as outras. */
private val NAVEGA = setOf(MAIS, ANTES, VER_CARRINHO, VOLTAR)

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

    /** Sem acento, maiúscula nem enfeite: a casa escreve o mesmo nome de vários jeitos. */
    private fun chave(nome: String) = textoSimples(limpo(nome)).ifEmpty { limpo(nome) }

    /** Em que categorias cada nome aparece, no que está ligado na casa em qualquer cardápio e dia. Duas de mesmo nome são uma. */
    private val categoriasDoNome: Map<String, Set<String>> by lazy {
        val cardapios = c.cardapios.filter { it.ativo }.map { it.id }.toSet()
        val categorias = c.categorias.filter { it.ativa }.filter { it.cardapioId in cardapios }.associate { it.id to chave(it.nome) }
        c.itens.filter { it.ativo }.mapNotNull { i -> categorias[i.categoriaId]?.let { chave(i.nome) to it } }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
    }

    /** A categoria do item, só quando o nome sozinho não diz qual é: "Carne" em Pastéis e em Esfirras. */
    fun categoriaADizer(item: Item): String? = c.categorias.firstOrNull { it.id == item.categoriaId }?.nome?.let(::limpo)?.ifEmpty { null }
        ?.takeIf { (categoriasDoNome[chave(item.nome)].orEmpty() - chave(it)).isNotEmpty() }

    /** O nome da linha num aviso. A gravada antes de existir a categoria não a tem: ela vem do cardápio de agora, e só para escrever. */
    fun nomeNoAviso(l: LinhaDoCarrinho): String =
        if (l.retrato.categoria != null) l.retrato.nomeEscrito else l.retrato.copy(categoria = c.itens.firstOrNull { it.id == l.itemId }?.let(::categoriaADizer)).nomeEscrito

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
        etapa.limitePara(tamanhoId).let { l ->
            // Sem o sabor com álcool, pode sobrar um que mistura e um que só vai sozinho: aí cabe um, e não dois.
            val cabem = if (etapa.etapa.tipo == TipoEtapa.SABORES) maxOf(possiveis.count { !it.opcao.naoMistura }, minOf(possiveis.size, 1)) else possiveis.size
            Limite(l.min, minOf(l.max, cabem))
        }

    /** O que foi pedido nesta etapa ainda cabe nela, do tamanho de agora. */
    fun serve(pedidas: List<String>, possiveis: List<OpcaoAVenda>, limite: Limite): Boolean {
        val escolhidas = possiveis.filter { it.id in pedidas }
        val misturaErrada = escolhidas.size > 1 && escolhidas.any { it.opcao.naoMistura }
        return escolhidas.size == pedidas.size && pedidas.size in limite.min..limite.max && !misturaErrada
    }

    /** Pago e opcional: bacon a mais, bebida do combo. */
    fun adicional(etapa: EtapaAVenda): Boolean = etapa.paga && etapa.etapa.limite.min == 0

    /**
     * O produto que já vem pronto (sem tamanho e sem sabores para escolher), com algo que se põe ou se tira. O "monte o seu" segue
     * parte por parte. Quem repete uma linha do carrinho, ou confere o pedido, já respondeu isto.
     */
    fun perguntaComoQuer(m: Montagem, r: Rascunho, item: ItemAVenda): Boolean {
        val jaVemPronto = item.etapas.none { it.etapa.tipo != TipoEtapa.ESCOLHA }
        val temOQueMudar = item.item.retiraveis.isNotEmpty() || item.etapas.any { adicional(it) }
        return m.conferencia == null && !r.doCarrinho && jaVemPronto && temOQueMudar
    }

    /** O que dá para tirar agora: do item sendo montado ou da linha do carrinho. */
    fun retiraveisAgora(m: Montagem): List<Retiravel> = when (val r = m.rascunho) {
        null -> m.linha?.let(m.carrinho::getOrNull)?.retrato?.retiraveis.orEmpty()
        else -> itemDe(m, r)?.let { retiraveis(it, r.escolhas) }.orEmpty()
    }

    fun comRetiraveis(m: Montagem): List<Int> = m.carrinho.indices.filter { m.carrinho[it].retrato.retiraveis.isNotEmpty() }

    /** A linha que "Repetir com mudança" copia: a já escolhida em `linha`, a única do destaque com etapas, ou a última. */
    fun linhaParaRepetir(m: Montagem): Int? {
        if (m.carrinho.isEmpty()) return null
        m.linha?.takeIf { it in m.carrinho.indices }?.let { return it }
        m.destaque.singleOrNull()?.takeIf { m.carrinho.getOrNull(it)?.retrato?.temEtapas == true }?.let { return it }
        return m.carrinho.lastIndex
    }

    fun etapasParaRepetir(m: Montagem): List<EtapaAVenda> {
        val alvo = linhaParaRepetir(m)?.let(m.carrinho::getOrNull) ?: return emptyList()
        val item = aVenda(alvo.itemId) ?: return emptyList()
        val tamanhoId = tamanhoDe(item, alvo.escolhas)
        return item.etapas.filter { possiveis(m, it, tamanhoId).isNotEmpty() }
    }

    // ---- Por onde começa

    private fun principais(): List<String> {
        val valendo = casa.momento.valendo.map { it.cardapioId }.toSet()
        return c.cardapios.filter { it.id in valendo }.sortedBy { it.ordem }.map { it.id }.filter { podeEntrar(it) }.filter { visiveis(it).isNotEmpty() }
    }

    private fun acompanhantes(): List<String> = casa.momento.acompanhantes.filter { podeEntrar(it) }.filter { visiveis(it).isNotEmpty() }

    /** Um principal só: as categorias dele. Dois ou mais: qual cardápio. Os acompanhantes vêm sempre por último. */
    fun entradas(m: Montagem): List<String> {
        val principais = principais()
        // Acabou a comida: refrigerante sozinho não é o que a casa entrega. Quem já tem algo no carrinho ainda pode juntar um.
        if (principais.isEmpty() && m.carrinho.isEmpty()) return emptyList()
        val primeiras = if (principais.size == 1) visiveis(principais.single()).map { "categoria:${it.id}" } else principais.map { "cardapio:$it" }
        return primeiras + acompanhantes().map { "cardapio:$it" }
    }

    /** Todos os itens à venda agora, pela mesma regra da lista que o cliente vê ([entradas], [visiveis] e [itensDaCategoria]). */
    fun itensAVenda(m: Montagem): List<ItemAVenda> = entradas(m).flatMap { token ->
        val id = token.substringAfter(':')
        if (token.startsWith("categoria:")) itensDaCategoria(c, id, hoje)
        else visiveis(id).flatMap { itensDaCategoria(c, it.id, hoje) }
    }

    /** Sabores do item que podem ser escolhidos agora em pelo menos um tamanho disponível. */
    fun saboresDisponiveis(m: Montagem, aVenda: ItemAVenda): List<OpcaoAVenda> = opcoesDaEtapa(m, aVenda, TipoEtapa.SABORES)

    /** Opções de etapas ESCOLHA do item que podem ser escolhidas agora em pelo menos um tamanho disponível. */
    fun escolhasDisponiveis(m: Montagem, aVenda: ItemAVenda): List<OpcaoAVenda> = opcoesDaEtapa(m, aVenda, TipoEtapa.ESCOLHA)

    private fun opcoesDaEtapa(m: Montagem, aVenda: ItemAVenda, tipo: TipoEtapa): List<OpcaoAVenda> {
        val tamanhos = aVenda.tamanho?.let { possiveis(m, it, null).map { t -> t.id } } ?: listOf(null)
        val vistos = HashSet<String>()
        val saida = ArrayList<OpcaoAVenda>()
        for (etapa in aVenda.etapas) {
            if (etapa.etapa.tipo != tipo) continue
            for (tid in tamanhos) {
                for (op in possiveis(m, etapa, tid)) {
                    if (vistos.add(op.id)) saida += op
                }
            }
        }
        return saida
    }

    /** O preço do item com [reais], somando o mínimo das etapas obrigatórias pagas; usa "a partir de" só quando as combinações variam de valor. */
    fun precoDe(m: Montagem, a: ItemAVenda): String? {
        fun somaValida(valores: List<Long>): Long? = valores.fold(0L) { acc, v ->
            if (!Cents.isValid(v) || v > Cents.MAX - acc) return null
            acc + v
        }
        fun soma(x: Long, y: Long): Long? = if (Cents.isValid(x) && Cents.isValid(y) && y <= Cents.MAX - x) x + y else null

        val tamanhos: List<OpcaoAVenda?> = a.tamanho?.let { possiveis(m, it, null) } ?: listOf(null)
        var menor = Long.MAX_VALUE
        var maior = Long.MIN_VALUE
        var achou = false
        for (t in tamanhos) {
            val tid = t?.id
            var lo = 0L
            var hi = 0L
            var serve = true
            for (e in a.etapas.filter { it.etapa.tipo == TipoEtapa.ESCOLHA }) {
                val psOp = possiveis(m, e, tid)
                val l = limite(e, tid, psOp).takeIf { it.min >= 1 } ?: continue
                val ps = psOp.mapNotNull { it.opcao.acrescimoEm(tid) }.sorted()
                if (ps.any { !Cents.isValid(it) }) return null
                if (l.min > l.max || ps.size < l.min) { serve = false; break }
                val sLo = somaValida(ps.take(l.min)) ?: return null
                val sHi = somaValida(ps.takeLast(minOf(l.max, ps.size))) ?: return null
                lo = soma(lo, sLo) ?: return null
                hi = soma(hi, sHi) ?: return null
            }
            if (!serve) continue
            // Etapa SABORES obrigatória (mesmo com preço no item/tamanho): sem sabores suficientes para o menor de 18, o tamanho não vale.
            val sabores = a.etapas.firstOrNull { it.etapa.tipo == TipoEtapa.SABORES }
            if (a.item.ondeFicaOPreco != OndeFicaOPreco.SABORES && sabores != null) {
                val psS = possiveis(m, sabores, tid)
                val lS = limite(sabores, tid, psS)
                val kS = maxOf(1, lS.min)
                val elegS = if (kS > 1) psS.filter { !it.opcao.naoMistura } else psS
                if (lS.min > 0 && (kS > lS.max || elegS.size < kS)) continue
            }
            val bases: List<Long> = when (a.item.ondeFicaOPreco) {
                OndeFicaOPreco.ITEM -> {
                    val p = a.item.precoCents ?: return null
                    if (!Cents.isValid(p)) return null
                    listOf(p)
                }
                OndeFicaOPreco.TAMANHO -> {
                    val p = t?.opcao?.precoCents ?: return null
                    if (p <= 0L || !Cents.isValid(p)) return null
                    listOf(p)
                }
                OndeFicaOPreco.SABORES -> {
                    val s = sabores ?: return null
                    val psOp = possiveis(m, s, tid)
                    val l = limite(s, tid, psOp)
                    val k = maxOf(1, l.min)
                    if (k > l.max) continue
                    val elegiveis = if (k > 1) psOp.filter { !it.opcao.naoMistura } else psOp
                    if (elegiveis.size < k) continue
                    val ps = elegiveis.map { it.opcao.principalEm(tid) ?: return null }.sorted()
                    if (ps.any { it <= 0L || !Cents.isValid(it) }) return null
                    // Com ps ordenado, o menor e o maior preço em k..l.max ocorrem em k (k menores e k maiores), na média e no mais caro.
                    val minBase = precoDosSabores(ps.take(k), a.item.saborMaisCaro)
                    val maxBase = precoDosSabores(ps.takeLast(k), a.item.saborMaisCaro)
                    if (minBase == maxBase) listOf(minBase) else listOf(minBase, maxBase)
                }
            }
            for (b in bases) {
                val vLo = soma(b, lo) ?: return null
                val vHi = soma(b, hi) ?: return null
                if (vLo <= 0L) continue
                menor = minOf(menor, vLo)
                maior = maxOf(maior, vHi)
                achou = true
            }
        }
        return if (!achou) null else if (maior > menor) "a partir de ${reais(menor)}" else reais(menor)
    }

    /** Um principal com uma categoria comum: o robô já lista os itens, sem perguntar a categoria. */
    fun atalho(): String? = principais().singleOrNull()
        ?.let { visiveis(it).singleOrNull() }?.takeIf { !it.variosDeUmaVez }?.id

    /**
     * O único item da categoria, quando a lista não diria nada além do nome dele. Preço no próprio item, descrição e bebida alcoólica
     * precisam ser vistos antes de escolher: aí a lista fica.
     */
    fun soRepeteONome(categoriaId: String): String? = itensDaCategoria(c, categoriaId, hoje).singleOrNull()?.item
        ?.takeIf { it.ondeFicaOPreco != OndeFicaOPreco.ITEM && it.descricao.isBlank() && !it.alcool }?.id

    // ---- Telas

    fun desenhar(m: Montagem): Desenho? = tela(m)?.let { it.copy(emoji = emoji(m)) }

    /** O do título. Na idade e no "10 vezes mesmo?", nenhum: são perguntas para ler com calma. */
    private fun emoji(m: Montagem): String? = if (m.aConfirmar.isNotEmpty()) null else when (m.tela) {
        Tela.INICIO, Tela.BUSCA -> Estilo.CARDAPIO
        Tela.CATEGORIAS -> c.cardapios.firstOrNull { it.id == m.cardapioId }?.let { Estilo.daCategoria(it.nome) } ?: Estilo.CARDAPIO
        Tela.ITENS -> (if (atalho() == m.categoriaId) Estilo.CARDAPIO else daCategoria(m.categoriaId)) ?: Estilo.CARDAPIO
        Tela.VARIOS, Tela.QUANTAS -> daCategoria(m.categoriaId) ?: Estilo.CARDAPIO
        Tela.CARRINHO, Tela.QUAL_LINHA -> Estilo.CARRINHO
        Tela.IDADE -> null
        Tela.COMO_QUER, Tela.ETAPA, Tela.QUANTIDADE, Tela.INGREDIENTES, Tela.QUAL_ETAPA -> {
            val itemId = m.rascunho?.itemId ?: (m.linha ?: linhaParaRepetir(m))?.let(m.carrinho::getOrNull)?.itemId
            daCategoria(c.itens.firstOrNull { it.id == itemId }?.categoriaId) ?: Estilo.CARDAPIO
        }
    }

    private fun daCategoria(id: String?): String? = c.categorias.firstOrNull { it.id == id }?.let { cat -> Estilo.daCategoria(cat.nome, c.cardapios.firstOrNull { it.id == cat.cardapioId }?.nome) }

    private fun tela(m: Montagem): Desenho? = when (m.tela) {
        Tela.INICIO -> inicio(m)
        Tela.CATEGORIAS -> categorias(m)
        Tela.ITENS -> itens(m)
        Tela.VARIOS -> varios(m)
        Tela.QUANTAS -> quantas(m)
        Tela.COMO_QUER -> comoQuer(m)
        Tela.ETAPA -> etapa(m)
        Tela.IDADE -> idade(m)
        Tela.CARRINHO -> carrinho(m)
        Tela.QUAL_LINHA -> qualLinha(m)
        Tela.QUANTIDADE -> m.linha?.let(m.carrinho::getOrNull)?.let { linha ->
            aPerguntar(m)?.let(::vezesMesmo) ?: quantasDe(linha.retrato.nomeEscrito, linha.unidadeCents, jaContaPecas(linha))
        }
        Tela.INGREDIENTES -> ingredientes(m)
        Tela.QUAL_ETAPA -> qualEtapa(m)
        Tela.BUSCA -> busca(m)
    }

    private fun nomeCardapio(id: String) = c.cardapios.first { it.id == id }.nome
    private fun titulo(m: Montagem) = if (m.carrinho.isEmpty()) "O que vai ser hoje?" else "O que mais?"
    private fun verCarrinho(m: Montagem) = if (m.carrinho.isEmpty()) emptyList() else listOf(Opcao(VER_CARRINHO, "Ver carrinho"))

    private fun entrada(token: String): Opcao {
        val id = token.substringAfter(':')
        val doCardapio = token.startsWith("cardapio:")
        return Opcao(
            token,
            if (doCardapio) nomeCardapio(id) else c.categorias.first { it.id == id }.nome,
            emoji = (if (doCardapio) Estilo.daCategoria(nomeCardapio(id)) else daCategoria(id)) ?: Estilo.CARDAPIO,
        )
    }

    /** Só o que terá algo à venda. O turno da madrugada é do dia da casa de hoje, mas às 20h "hoje às 0h30" já teria passado. */
    fun aindaHoje(): List<String> = casa.momento.aindaHoje.filter { visiveis(it.cardapioId).isNotEmpty() }.map {
        val mesmoDia = it.aceitaDe.atZone(casa.fuso).toLocalDate() == casa.agora.atZone(casa.fuso).toLocalDate()
        "${limpo(nomeCardapio(it.cardapioId))}: ${if (mesmoDia) "hoje" else "amanhã"} a partir das ${hora(it.aceitaDe, casa.fuso)}"
    }

    private fun inicio(m: Montagem): Desenho? {
        val entradas = entradas(m).ifEmpty { return null }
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
            Opcao("item:${item.id}", limpo(item.nome) + preco + (if (item.descricao.isBlank()) "" else "\n${limpo(item.descricao)}"), nome = limpo(item.nome))
        }
        return paginado(m.pagina, opcoes, navegar + verCarrinho(m))
            .copy(titulo = if (direto) titulo(m) else limpo(categoria.nome), extra = if (direto) aindaHoje() else emptyList())
    }

    private fun varios(m: Montagem): Desenho? {
        val categoria = categoria(m) ?: return null
        val itens = itensDaCategoria(c, categoria.id, hoje).ifEmpty { return null }
        val temVolta = entradas(m).size > 1 || visiveis(categoria.cardapioId).size > 1
        // "Ver carrinho" vem na posição de saída de `lerEscolhas` e "Voltar" por último, só quando há para onde voltar.
        val saidas = verCarrinho(m) + if (temVolta) listOf(Opcao(VOLTAR, "Voltar")) else emptyList()
        // Se a lista não couber numa mensagem, [texto] deixa só nome e preço em todos.
        fun descricao(i: Item) = if (i.descricao.isNotBlank()) "\n${limpo(i.descricao)}" else ""
        return Desenho(
            opcoes = itens.map { Opcao("item:${it.item.id}", "${limpo(it.item.nome)}, ${reais(it.item.precoCents ?: 0L)}${descricao(it.item)}", nome = limpo(it.item.nome)) } + saidas,
            limite = Limite(if (saidas.isEmpty()) 1 else 0, itens.size),
            titulo = "${limpo(categoria.nome)}: ${if (casa.umPorVez) "qual vai ser?" else "escolha uma ou mais"}",
            extra = when {
                !casa.umPorVez -> exemplo(TUDO_JUNTO, itens.indices.map { it + 1 }, itens.size)
                itens.size > 1 -> listOf("$UM_POR_VEZ Depois dá para pedir mais.")
                else -> emptyList()
            },
        )
    }

    /** "Sushi, 4 unidades: quantas unidades?" faria o cliente responder em peças e pagar em porções: nome que já conta peças diz o que o 1 leva. */
    private fun quantasDe(nome: String, precoCents: Long?, conta: Boolean = jaContaPecas(nome)): Desenho {
        // Sem opção numerada nesta tela: ensina a palavra que volta à lista ou ao carrinho.
        val faixa = "Mande um número de 1 a $QUANTIDADE_MAXIMA, ou *voltar*."
        if (!conta) return Desenho(titulo = "$nome: quantas unidades?", extra = listOf(faixa))
        return Desenho(titulo = "$nome: quantas vezes?", extra = listOf(umaVez(nome, precoCents), faixa))
    }

    /** Verdade com qualquer nome: "já leva" prometia peças em "15 Quatro queijos" e "18 Brócolis". */
    private fun umaVez(nome: String, precoCents: Long?) = "Cada vez é: *${limpo(nome)}*${precoCents?.let { ", ${reais(it)}" }.orEmpty()}."

    /**
     * "*10 mini coxinhas*: 10 vezes mesmo?" [linhas]: o que entraria no pedido, com o preço da conta do carrinho. Neste robô número no
     * começo da linha é opção: aqui nenhuma linha começa com um, nem a do nome que a casa cadastrou assim.
     */
    private fun vezesMesmo(linhas: List<LinhaDoCarrinho>): Desenho {
        fun vezes(n: Int) = "$n ${if (n == 1) "vez" else "vezes"}"
        val numeros = linhas.joinToString(" ") { "${it.quantidade}" }
        val deNovo = "Se é isso, mande *$numeros* de novo. Se não, mande"
        val linha = linhas.singleOrNull() ?: return Desenho(
            titulo = "São essas quantidades mesmo?",
            extra = linhas.map { "*${limpo(it.retrato.nomeEscrito)}*: ${vezes(it.quantidade)}, ${reais(it.totalCents)}" } +
                UMA_VEZ_DE_CADA + "$deNovo as quantidades certas, na mesma ordem, ou *voltar*.",
        )
        val nome = limpo(linha.retrato.nomeEscrito)
        return Desenho(
            // Sem título: ele sairia todo em negrito, e o negrito aqui é o do nome.
            corpo = listOf("*$nome*: ${vezes(linha.quantidade)} mesmo?"),
            extra = listOf("Dá ${reais(linha.totalCents)}.", umaVez(nome, linha.unidadeCents), "$deNovo quantas vezes você quer, ou *voltar*."),
        )
    }

    /** As linhas que o "é isso mesmo?" mostra, ao preço de agora. `null` = não há pergunta, ou um dos itens saiu. */
    internal fun aPerguntar(m: Montagem): List<LinhaDoCarrinho>? {
        if (m.aConfirmar.isEmpty()) return null
        if (m.tela == Tela.QUANTIDADE) return m.linha?.let(m.carrinho::getOrNull)?.let { linha -> m.aConfirmar.singleOrNull()?.let { listOf(linha.copy(quantidade = it)) } }
        if (m.aConfirmar.size != m.escolhidos.size) return null
        return m.escolhidos.zip(m.aConfirmar).map { (id, n) -> aVenda(id)?.let { montarLinha(it, m.cardapioId.orEmpty(), Escolhas(), n) } ?: return null }
    }

    /** "10 mini coxinhas" sozinho na linha se lê como a opção 10. */
    private fun emNegritoSeComecaComNumero(nomes: List<String>) = nomes.map { if (it.firstOrNull()?.isDigit() == true) "*$it*" else it }

    private fun quantas(m: Montagem): Desenho {
        aPerguntar(m)?.let { return vezesMesmo(it) }
        val nomes = m.escolhidos.map { limpo(nomeDoItem(it)) }
        if (nomes.size == 1) return quantasDe(nomes.single(), c.itens.firstOrNull { it.id == m.escolhidos.single() }?.precoCents)
        val exemplo = nomes.indices.joinToString(" ") { "${3 - it % 3}" }
        val temContagem = nomes.any(::jaContaPecas)
        // Nome com contagem já leva várias peças por 1: sem avisar, quem quer 8 peças responde 8 e paga 8 porções.
        val porcao = if (temContagem) listOf(UMA_VEZ_DE_CADA) else emptyList()
        return Desenho(
            titulo = "Quantas de cada, nesta ordem?",
            corpo = emNegritoSeComecaComNumero(nomes).let { if (temContagem || nomes.any { n -> ',' in n }) it else listOf(it.joinToString(", ")) },
            // Sem opção numerada nesta tela: ensina a palavra que volta à lista.
            extra = porcao + "Exemplo: $exemplo. Ou mande *voltar*.",
        )
    }

    private fun comoQuer(m: Montagem): Desenho? {
        val r = m.rascunho ?: return null
        val item = itemDe(m, r) ?: return null
        val preco = (calcular(item, r.escolhas) as? ResultadoDaConta.Ok)?.preco?.unidadeCents
        val comPreco = limpo(item.item.nome) + preco?.let { ", ${reais(it)}" }.orEmpty()
        val montando = montando(m, limpo(item.item.nome), item, r, emptyList())
        val adicionais = item.etapas.filter { adicional(it) }.map { it to possiveis(m, it, null) }.filter { it.second.isNotEmpty() }.map { (etapa, opcoes) ->
            val verbo = if (r.escolhas.porEtapa[etapa.etapa.id].isNullOrEmpty()) "Colocar" else "Mudar"
            Opcao("por:${etapa.etapa.id}", "$verbo ${minuscula(limpo(etapa.etapa.nome))}\n${cortado(opcoes.joinToString(", ") { limpo(it.nome) }, 90)}")
        }
        val daParaTirar = retiraveisAgora(m)
        val tirar = if (daParaTirar.isEmpty()) emptyList() else listOf(Opcao(INGREDIENTE, "Tirar ingrediente\n${cortado(daParaTirar.map { limpo(it.nome) }.distinct().joinToString(", "), 90)}"))
        val primeira = r.escolhas.porEtapa.isEmpty() && montando.isEmpty()
        return Desenho(
            opcoes = listOf(Opcao(ASSIM, if (montando.isEmpty()) "Quero assim mesmo" else "Pronto, pode seguir")) + adicionais + tirar + Opcao(VOLTAR, "Voltar"),
            titulo = if (montando.isEmpty()) "$comPreco. Como você quer?" else "Ficou ${preco?.let(::reais).orEmpty()}. Quer mudar mais alguma coisa?",
            extra = if (primeira) listOfNotNull(Avisos.contem(listOf(item.item))) else emptyList(),
            montando = montando,
        )
    }

    private fun etapa(m: Montagem): Desenho? {
        val r = m.rascunho ?: return null
        val item = itemDe(m, r) ?: return null
        val etapa = item.etapas.firstOrNull { it.etapa.id == m.etapaId } ?: return null
        val tamanhoId = tamanhoDe(item, r.escolhas)
        val possiveis = possiveis(m, etapa, tamanhoId).ifEmpty { return null }
        val limite = limite(etapa, tamanhoId, possiveis)
        val marcados = m.marcados.toSet()
        // A numeração não muda enquanto ele escolhe: quem olha a primeira lista e manda 1, 2 e 4 recebe exatamente esses três.
        // Pela regra da casa, e não pelo que sobrou à venda: sabor que acaba não é a conta que mudou.
        val maisCaro = etapa.aceitaVarios(tamanhoId) && contaDosSabores(item, etapa) && item.item.saborMaisCaro
        // No tamanho o robô acrescenta "até 2 misturas" depois do nome; no sabor e no adicional, o nome é o da casa, inteiro.
        val opcoes = possiveis.map {
            val daCasa = limpo(it.nome).takeIf { _ -> etapa.etapa.tipo != TipoEtapa.TAMANHO }
            Opcao("opcao:${it.id}", textoDaOpcao(item, etapa, it, tamanhoId) + (if (it.id in marcados) " ✓" else ""), it.opcao.grupo, daCasa, maisCaro = maisCaro && !it.opcao.naoMistura)
        }
        val nenhum = saida(marcados.size, limite.min, semEscolha(etapa.etapa.nome, limite.max))
        val nome = limpo(comTamanho(item.item.nome, item.tamanho?.opcoes?.firstOrNull { it.id == tamanhoId }?.nome))
        val primeira = r.escolhas.porEtapa.isEmpty() && m.conferencia == null && !(perguntaComoQuer(m, r, item) && adicional(etapa))
        val contem = if (primeira) listOfNotNull(Avisos.contem(listOf(item.item))) else emptyList()
        val montando = montando(m, nome, item, r, m.marcados)
        val cabem = minOf(limite.max - marcados.size, possiveis.count { it.id !in marcados && !it.opcao.naoMistura })
        val primeiraPergunta = pergunta(nome, etapa, limite)
        val titulo = when {
            marcados.isNotEmpty() && cabem <= 0 && marcados.size >= limite.min -> "Está certo assim?"
            marcados.isNotEmpty() -> perguntaDeNovo(etapa.etapa.nome, limite.min - marcados.size, cabem)
            montando.isNotEmpty() -> maiuscula(primeiraPergunta.removePrefix("$nome: "))
            else -> primeiraPergunta
        }
        val fim = nenhum + Opcao(VOLTAR, "Voltar")
        if (limite.max == 1 && opcoes.size > POR_PAGINA) return paginado(m.pagina, opcoes, fim).copy(titulo = titulo, extra = contem, montando = montando)
        return Desenho(opcoes + fim, limite, titulo, extra = ajudaDaEtapa(item, etapa, possiveis, limite) + contem, montando = montando)
    }

    /** As últimas opções de quem escolhe um por vez: "Nenhum" antes da primeira, "Pronto" quando já dá para seguir, e sempre como recomeçar. */
    private fun saida(marcados: Int, min: Int, nenhum: String): List<Opcao> = when {
        marcados == 0 && min == 0 -> listOf(Opcao(NENHUM, nenhum))
        marcados > 0 && marcados >= min -> listOf(Opcao(PRONTO, "Pronto, pode seguir"), Opcao(DE_NOVO, "Escolher de novo"))
        // Ainda falta escolher, mas o que ele marcou errado tem conserto.
        marcados > 0 -> listOf(Opcao(DE_NOVO, "Escolher de novo"))
        else -> emptyList()
    }

    /** "Montando: Marmita G" e o que já foi escolhido ou tirado, na ordem das perguntas. Vazio enquanto só há o tamanho. */
    private fun montando(m: Montagem, nome: String, item: ItemAVenda, r: Rascunho, marcados: List<String>): List<String> {
        val tamanhoId = tamanhoDe(item, r.escolhas)
        // Repetiu trocando G por P: o que não cabe no P será perguntado de novo, e com "✓" ele acharia que já entrou.
        fun cabe(etapa: EtapaAVenda): Boolean {
            if (item.tamanho != null && tamanhoId == null) return true
            val possiveis = possiveis(m, etapa, tamanhoId)
            return serve(r.escolhas.porEtapa[etapa.etapa.id].orEmpty(), possiveis, limite(etapa, tamanhoId, possiveis))
        }
        val cabem = item.etapas.filter { it.etapa.tipo == TipoEtapa.TAMANHO || cabe(it) }.map { it.etapa.id }.toSet()
        val ids = item.etapas.filter { it.etapa.tipo != TipoEtapa.TAMANHO && it.etapa.id in cabem }.flatMap { r.escolhas.porEtapa[it.etapa.id].orEmpty() } + marcados
        // Quem disse ser menor não vê "✓ Chope" logo depois de ouvir que ele não vai.
        val nomes = ids.distinct().filter { m.maiorDeIdade != false || !opcaoTemAlcool(it) }.map { limpo(nomeDaOpcao(it)) }.filter { it.isNotEmpty() }
        val tiraveis = retiraveis(item, r.escolhas.copy(porEtapa = r.escolhas.porEtapa.filterKeys { it in cabem }))
        val sem = tiraveis.filter { it.chave in r.escolhas.semIngredientes }.map { semIsto(it, tiraveis) }
        val linhas = nomes.map { "✓ ${cortado(it, 60)}" } + sem
        return if (linhas.isEmpty()) emptyList() else listOf("Montando: $nome") + linhas.takeLast(ESCOLHAS_A_VISTA)
    }

    /** "SEM cebola, na calabresa": com cebola nas duas metades, só o nome não diz de qual ela saiu. */
    private fun semIsto(r: Retiravel, todos: List<Retiravel>) =
        "SEM ${minuscula(limpo(r.nome))}" + r.de?.takeIf { todos.count { t -> t.nome == r.nome } > 1 }?.let { ", ${em(limpo(it))}" }.orEmpty()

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
                nome + preco + (if (opcao.opcao.naoMistura) SO_SOZINHO else "")
            }
            TipoEtapa.ESCOLHA -> opcao.opcao.acrescimoEm(tamanhoId)?.takeIf { it > 0 }?.let { "$nome, + ${reais(it)}" } ?: nome
        }
    }

    /** Mais de um sabor aqui muda o preço: a casa cobra a média ou o mais caro. */
    private fun contaDosSabores(item: ItemAVenda, etapa: EtapaAVenda) = etapa.etapa.tipo == TipoEtapa.SABORES && item.item.ondeFicaOPreco == OndeFicaOPreco.SABORES

    private fun ajudaDaEtapa(item: ItemAVenda, etapa: EtapaAVenda, possiveis: List<OpcaoAVenda>, limite: Limite): List<String> {
        if (limite.max < 2) return emptyList()
        val preco = when {
            !contaDosSabores(item, etapa) -> emptyList()
            item.item.saborMaisCaro -> listOf(if (limite.max == 2) "Dois sabores: o preço é o do mais caro." else "Mais de um sabor: o preço é o do mais caro.")
            limite.max == 2 -> listOf("Dois sabores: o preço é a média dos dois.")
            else -> listOf("Mais de um sabor: o preço é a média deles.")
        }
        val juntos = possiveis.indices.filter { !possiveis[it].opcao.naoMistura }.map { it + 1 }
        return preco + (if (casa.umPorVez) listOf(UM_POR_VEZ) else exemplo(TUDO_JUNTO, juntos, limite.max, limite.min))
    }

    private fun idade(m: Montagem): Desenho {
        val r = m.rascunho
        val item = r?.let { nomeDoItem(it.itemId) }.orEmpty()
        val nomes = if (r != null) {
            val opcoes = r.escolhas.porEtapa.values.flatten().filter(::opcaoTemAlcool).map(::nomeDaOpcao)
            // Opção com álcool em "vem tudo" marca o item à venda, sem mudar o item gravado em `c.itens`.
            if (itemDe(m, r)?.item?.alcool == true || c.itens.any { it.id == r.itemId && it.alcool }) listOf(item) else opcoes
        } else {
            m.escolhidos.filter { id -> aVenda(id)?.item?.alcool == true || c.itens.any { it.id == id && it.alcool } }.map(::nomeDoItem)
        }
        return Desenho(
            opcoes = listOf(Opcao(MAIOR, "Tenho 18 anos ou mais"), Opcao(MENOR, "Tenho menos de 18"), Opcao(VOLTAR, "Voltar")),
            titulo = "Para incluir ${emListaCurta(nomes.map(::limpo))}, confirme: você tem 18 anos ou mais?",
        )
    }

    private fun carrinho(m: Montagem): Desenho? {
        val total = subtotal(m.carrinho.ifEmpty { return null }) ?: return null
        val destaque = m.destaque.mapNotNull(m.carrinho::getOrNull)
        val outros = m.carrinho.filterIndexed { i, _ -> i !in m.destaque }
        val linhas = when {
            // Só o que acabou de entrar aparece inteiro. Sem dizer dos outros, o subtotal parece o preço dele, e a marmita, perdida.
            destaque.isNotEmpty() -> destaque.flatMap { noCarrinho(it, detalheDaLinha(it)) } + when {
                outros.isEmpty() -> emptyList()
                m.carrinho.size <= 3 -> listOf("", "Já no pedido: ${emLista(outros.map { "${it.quantidade}x ${limpo(it.retrato.nomeEscrito)}" })}.")
                outros.size == 1 -> listOf("", "E mais 1 item que já estava no pedido.")
                else -> listOf("", "E mais ${outros.size} itens que já estavam no pedido.")
            }
            m.carrinho.size <= COM_DETALHE -> m.carrinho.flatMap { noCarrinho(it, detalheCurto(it)) }
            else -> linhasDoCarrinho(m.carrinho).map { Estilo.comPreco(it.simples) }
        }
        val ingrediente = if (comRetiraveis(m).isEmpty()) emptyList() else listOf(Opcao(INGREDIENTE, "Tirar ingrediente", emoji = Estilo.MENOS_UM))
        val alvo = linhaParaRepetir(m)?.let(m.carrinho::getOrNull)
        val repetir = if (alvo?.retrato?.temEtapas == true) listOf(Opcao(REPETIR, "Repetir com mudança")) else emptyList()
        return Desenho(
            opcoes = listOf(Opcao(FECHAR, "Fechar pedido"), Opcao(PEDIR, "Pedir mais"), Opcao(MUDAR_QUANTIDADE, "Mudar quantidade"), Opcao(TIRAR, "Tirar um item")) +
                ingrediente + repetir,
            titulo = "Seu pedido até agora",
            corpo = linhas + "" + Estilo.total("Subtotal", total),
        )
    }

    private fun qualLinha(m: Montagem): Desenho? {
        val quais = if (m.acao == Acao.INGREDIENTE) comRetiraveis(m) else m.carrinho.indices.toList()
        if (quais.isEmpty()) return null
        val opcoes = quais.map { i ->
            val linha = m.carrinho[i]
            val nome = (if (linha.quantidade > 1) "${linha.quantidade}x " else "") + limpo(linha.retrato.nome)
            Opcao("linha:$i", listOfNotNull(tituloDaLinha(linha), detalheCurto(linha)).joinToString("\n"), nome = nome)
        }
        val titulo = when (m.acao) {
            Acao.TIRAR -> "Qual item quer tirar?"
            Acao.INGREDIENTE -> "Tirar ingrediente de qual?"
            else -> "Mudar a quantidade de qual?"
        }
        return paginado(m.pagina, opcoes, verCarrinho(m)).copy(titulo = titulo)
    }

    private fun ingredientes(m: Montagem): Desenho? {
        val nome = m.rascunho?.let { nomeDoItem(it.itemId) } ?: m.linha?.let(m.carrinho::getOrNull)?.retrato?.nomeEscrito ?: return null
        val retiraveis = retiraveisAgora(m).ifEmpty { return null }
        val marcados = retiraveis.filter { it.chave in m.marcados }
        val iguais = if (m.rascunho == null) m.linha?.let(m.carrinho::getOrNull)?.quantidade ?: 1 else 1
        return Desenho(
            opcoes = retiraveis.map { Opcao("tirar:${it.chave}", limpo(it.nome) + it.de?.let { de -> ", ${em(limpo(de))}" }.orEmpty() + (if (it in marcados) " ✓" else ""), nome = limpo(it.nome)) } +
                saida(marcados.size, 0, "Não tirar nada") + Opcao(VOLTAR, "Voltar"),
            limite = Limite(0, retiraveis.size),
            titulo = when (marcados.size) { 0 -> "O que quer tirar?"; retiraveis.size -> "Está certo assim?"; else -> "Quer tirar mais algum?" },
            extra = (if (iguais > 1) listOf("Vale para os $iguais.") else emptyList()) + when {
                !casa.umPorVez -> exemplo("Pode mandar mais de um, com espaço.", retiraveis.indices.map { it + 1 }, 2)
                retiraveis.size > 1 -> listOf(UM_POR_VEZ)
                else -> emptyList()
            },
            montando = if (marcados.isEmpty()) emptyList() else listOf(limpo(nome)) + marcados.takeLast(ESCOLHAS_A_VISTA).map { semIsto(it, retiraveis) },
        )
    }

    private fun qualEtapa(m: Montagem): Desenho? {
        val alvo = linhaParaRepetir(m)?.let(m.carrinho::getOrNull) ?: return null
        val etapas = etapasParaRepetir(m).ifEmpty { return null }
        return Desenho(
            etapas.map { Opcao("etapa:${it.etapa.id}", maiuscula(limpo(it.etapa.nome))) } + verCarrinho(m),
            titulo = "Mais um: ${limpo(alvo.retrato.nomeEscrito)} (o primeiro continua). O que quer mudar?",
        )
    }

    private fun busca(m: Montagem): Desenho? {
        val aVenda = itensAVenda(m).filter { m.maiorDeIdade != false || !it.item.alcool }.associateBy { it.item.id }
        val saboresPorItem = HashMap<String, Map<String, OpcaoAVenda>>()
        val opcoes = m.achados.mapNotNull { token ->
            when {
                token.startsWith("item:") -> {
                    val itemAVenda = aVenda[token.removePrefix("item:")] ?: return@mapNotNull null
                    opcaoDeItemDaBusca(m, itemAVenda)
                }
                else -> {
                    val (itemId, opcaoId) = parseSabor(token) ?: return@mapNotNull null
                    val itemAVenda = aVenda[itemId] ?: return@mapNotNull null
                    val sabores = saboresPorItem.getOrPut(itemId) { saboresDisponiveis(m, itemAVenda).associateBy { it.id } }
                    val sabor = sabores[opcaoId] ?: return@mapNotNull null
                    Opcao(token, "${nomeComCategoria(itemAVenda.item)}, sabor ${limpo(sabor.nome)}", nome = limpo(sabor.nome))
                }
            }
        }.ifEmpty { return null }
        val titulo = when (m.tipoDeAchado) {
            TipoDeAchado.QUIS_DIZER -> "Você quis dizer?"
            TipoDeAchado.EXATO -> "É esse?"
            TipoDeAchado.TALVEZ -> "É um desses?"
            // O que ele quer está em falta. "Parecidos" enganaria quem procura o vegetariano.
            TipoDeAchado.NO_LUGAR -> "Temos também"
            TipoDeAchado.VARIOS, null -> "Achei no cardápio"
        }
        val extra = if (ehBuscaAlimentar(m.procurado)) listOf(AVISO_ALIMENTAR) else emptyList()
        return paginado(m.pagina, opcoes, listOf(Opcao(VOLTAR, "Ver o cardápio")) + verCarrinho(m))
            .copy(titulo = titulo, extra = extra)
    }

    private fun nomeComCategoria(item: Item): String {
        val cat = categoriaADizer(item)
        return if (cat == null) limpo(item.nome) else "${limpo(item.nome)} ($cat)"
    }

    private fun opcaoDeItemDaBusca(m: Montagem, aVenda: ItemAVenda): Opcao {
        val item = aVenda.item
        val nome = nomeComCategoria(item)
        val preco = if (item.ondeFicaOPreco == OndeFicaOPreco.ITEM) {
            ", ${reais(item.precoCents ?: 0L)}"
        } else {
            precoDe(m, aVenda)?.let { ", $it" }.orEmpty()
        }
        val desc = if (item.descricao.isBlank()) "" else "\n${limpo(item.descricao)}"
        return Opcao("item:${item.id}", nome + preco + desc, nome = nome)
    }
}

/** Algum item desta pergunta de quantidade já diz no nome quantas peças vêm? Sem o cardápio à mão, supõe que sim: ali só o número vale. */
internal fun contaPecas(m: Montagem, cardapio: CardapioDaCasa?): Boolean = when (m.tela) {
    Tela.QUANTAS -> m.escolhidos.any { id -> cardapio?.itens?.firstOrNull { it.id == id }?.nome?.let(::jaContaPecas) != false }
    else -> m.linha?.let(m.carrinho::getOrNull)?.let(::jaContaPecas) != false
}

private const val UMA_VEZ_DE_CADA = "Cada vez é a porção inteira."

/** Medida, nome de receita ou de marca: número seguido disto não conta peças. O nome chega aqui sem acento. */
private const val NAO_E_PECA = "(ml|mls|l|lt|lts|litros?|g|gr|gramas?|kg|kilos?|quilos?|cm|oz|polegadas|em|a|ou|anos|pessoas?|queijos|estacoes|carnes" +
    "|chocolates|sabores|coracoes|folhas|cereais|molhos|estrelas|graus|amores|porquinhos|reais)(?![\\p{L}\\d])"
/** Coisas no plural, na primeira ou na segunda palavra ("8 hot rolls", "10 mini coxinhas"). "12 Calabresa" e "7 Belo" são nomes. */
private const val COISAS = "(?!$NAO_E_PECA)(\\p{L}+[\\s-]+)?\\p{L}+s(?![\\p{L}\\d])"
private const val DOIS_OU_MAIS = "([2-9]|[1-9]\\d+)"

/**
 * O nome já conta peças: "4 unidades", "Cento de coxinha", "Copo 10 mini coxinhas", "Coxinha (10)", "Mini coxinha 10". "350 ml",
 * "4 queijos", "Combo 2" e o código "12 - Calabresa" não contam. Contar a mais só troca "unidades" por "vezes" e confirma número alto.
 */
private val CONTAGEM = Regex(
    "(?<!por )\\b(cento|centos|d[uú]zias?)\\b" +
        "|\\d+ ?(un|und|unid|unidades?|peças?|pecas?|pçs?|pcs?|fatias?|pedaços?|pedacos?|bolas?|doces|docinhos|salgados|salgadinhos|espetos|espetinhos)(?![\\p{L}\\d])" +
        // Em qualquer lugar do nome: "10 mini coxinhas", "Box 12 nuggets", "Combo família 10 esfihas".
        "|(?<![\\p{L}\\d,.])$DOIS_OU_MAIS\\s+$COISAS" +
        "|\\b(combo|kit|porcao|bandeja|pack|fardo|caixa|balde|barca)s?\\s+(de|com|c/)\\s*$DOIS_OU_MAIS(?![\\d,.])(?!\\s*$NAO_E_PECA)" +
        // "Mini coxinha 10". De 2 a 9 no fim é o número do combo ou do prato ("Combo 2").
        "|\\p{L}{2,}\\s+[1-9]\\d+$" +
        // No fim: "(10)", "x10", "c/ 10".
        "|(\\(\\s*|(?<=\\s)x ?|(?<!\\p{L})(c/|com) ?)$DOIS_OU_MAIS\\)?$",
    RegexOption.IGNORE_CASE,
)

/** Olha o nome sem o negrito e sem o que ninguém vê: a tela e a leitura da resposta têm de concordar. */
private fun paraContar(nome: String) = nomeSimples(limpo(nome))
private fun jaContaPecas(nome: String) = CONTAGEM.containsMatchIn(paraContar(nome))

/** O nome do item e o do tamanho escolhido, que na linha do carrinho vêm juntos ("Coxinha 50 unidades"): cada um conta por si. */
private fun itemETamanho(r: Retrato): Pair<String, String?> {
    val tamanho = r.detalhes.firstOrNull { it.jeito == Jeito.TAMANHO }?.opcoes?.firstOrNull()?.nome
    return r.nome.removeSuffix(tamanho?.let { comTamanho("", it) }.orEmpty()) to tamanho
}

private fun jaContaPecas(linha: LinhaDoCarrinho): Boolean = itemETamanho(linha.retrato).let { (item, tamanho) -> jaContaPecas(item) || (tamanho != null && jaContaPecas(tamanho)) }

private val NUMERO = Regex("\\d+")
/** A pizza de 8 fatias é uma pizza: no tamanho, o número das fatias não faz de "8" uma resposta suspeita. */
private val FATIAS = Regex("\\d+ ?(fatias?|pedacos?)")

private fun pecasNoNome(nome: String): List<Int> = CONTAGEM.findAll(nome).mapNotNull { NUMERO.find(it.value)?.value?.toIntOrNull() }.toList()

/**
 * Esta resposta pode ser de peças, e não de vezes? Só em nome que conta peças: dez ou mais, ou, quando o nome diz 4 peças ou mais, do número
 * dele em diante ("8" em "Hot roll, 8 unidades").
 */
internal fun pedeConfirmacao(nome: String, vezes: Int): Boolean =
    jaContaPecas(nome) && (vezes >= 10 || pecasNoNome(paraContar(nome)).any { it in 4..vezes })

internal fun pedeConfirmacao(linha: LinhaDoCarrinho, vezes: Int): Boolean {
    if (!jaContaPecas(linha)) return false
    val (item, tamanho) = itemETamanho(linha.retrato)
    val pecas = pecasNoNome(paraContar(item)) + tamanho?.let { pecasNoNome(FATIAS.replace(paraContar(it), "")) }.orEmpty()
    return vezes >= 10 || pecas.any { it in 4..vezes }
}

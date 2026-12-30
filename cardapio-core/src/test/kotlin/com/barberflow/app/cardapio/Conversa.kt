package com.barberflow.app.cardapio

/** Uma conversa de teste: guarda o estado como o aplicativo vai guardar e deixa o cardápio mudar no meio. */
internal class Conversa(
    var cardapio: CardapioDaCasa, var quando: String = "2026-12-25T12:00:00", var turnos: List<Turno> = oDiaTodo(cardapio), var umPorVez: Boolean = true,
) {
    var casaAgora = CasaAgora()
    var vendeAlcool = true
    var m = Montagem()
    lateinit var passo: Passo
    val casa: CasaNoTurno get() = casaNoTurno(cardapio, turnos, casaAgora, hora(quando), SP, vendeAlcool, umPorVez)

    private fun vai(p: Passo): Conversa { passo = p; m = p.montagem; return this }

    fun comeca() = vai(comecar(m, casa))
    fun busca(texto: String): Conversa = vai(requireNotNull(buscar(m, texto, casa)) { "busca devolveu null para: $texto" })
    fun diz(vararg baloes: String) = vai(responder(m, baloes.toList(), casa))
    /** Uma resposta por turno. */
    fun dizTudo(vararg respostas: String): Conversa { respostas.forEach { diz(it) }; return this }
    fun confere() = vai(reconferir(m, casa))
    fun repete(linhas: List<LinhaDoCarrinho>, perdidas: List<String> = emptyList()) = vai(repetir(linhas, m, casa, perdidas))
    fun deNovo() = vai(reexibir(m, casa))
    fun muda(f: (CardapioDaCasa) -> CardapioDaCasa): Conversa { cardapio = f(cardapio); return this }

    val fala: Fala get() = when (val p = passo) { is Passo.Mostrar -> p.fala; is Passo.NaoEntendi -> p.fala; else -> error("sem fala: $p") }
    val texto: String get() = texto(fala)
    val avisos: String get() = fala.avisos.joinToString(" ")
    val opcoes: List<String> get() = fala.opcoes.map { it.texto }
    val refeita: Boolean get() = when (val p = passo) { is Passo.Mostrar -> p.refeita; is Passo.NaoEntendi -> p.refeita; else -> false }
    val carrinho: List<LinhaDoCarrinho> get() = m.carrinho
    val total: Long get() = subtotal(m.carrinho)!!
    val motivo: MotivoRuim get() = (passo as Passo.NaoEntendi).motivo
    val conferido: Passo.Conferido get() = passo as Passo.Conferido

    /** O número da opção cujo texto começa assim. */
    fun numero(comeco: String): String = opcoes.indexOfFirst { it.startsWith(comeco) }.also { check(it >= 0) { "$comeco não está em $opcoes" } }.let { "${it + 1}" }
    /** Escolhe e termina a pergunta: onde cabe mais de um, manda também o "Pronto". Para ver o robô somando um por um, use [diz]. */
    fun escolhe(vararg comecos: String): Conversa { val antes = m; diz(comecos.joinToString(" ") { numero(it) }); return if (m.tela == antes.tela && m.etapaId == antes.etapaId) pronto() else this }
    fun pronto(): Conversa = if (m.tela != Tela.COMO_QUER && passo is Passo.Mostrar && PRONTO in m.mostrados) diz(numero("Pronto")) else this
}

internal fun oDiaTodo(c: CardapioDaCasa): List<Turno> = c.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
    .flatMap { cardapio -> (1..7).map { Turno("${cardapio.id}$it", cardapio.id, it, 360, 360, 1800) } }

/** Mais um cardápio, que só acompanha: água, cerveja e refrigerante, vários de uma vez. */
internal fun CardapioDaCasa.comBebidas() = copy(
    cardapios = cardapios + Cardapio("beb", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 9),
    categorias = categorias + Categoria("bebidas", "beb", "Bebidas", variosDeUmaVez = true),
    itens = itens + listOf(
        Item("agua", "bebidas", "Água", precoCents = 400, ordem = 0),
        Item("cerveja", "bebidas", "Cerveja 600 ml", precoCents = 1_600, alcool = true, ordem = 1),
        Item("refri", "bebidas", "Refrigerante lata", precoCents = 600, ordem = 2),
    ),
)

/** Junta outra casa inteira como segundo principal. Serve para fixtures com ids que não batem (marmita ou pizza, com esfirras). */
internal fun CardapioDaCasa.mais(outra: CardapioDaCasa, id: String) = copy(
    cardapios = cardapios + outra.cardapios.map { it.copy(id = id, ordem = 1) },
    categorias = categorias + outra.categorias.map { it.copy(id = "$id-cat", cardapioId = id) },
    itens = itens + outra.itens.map { it.copy(categoriaId = "$id-cat") },
    etapas = etapas + outra.etapas, opcoes = opcoes + outra.opcoes, lista = lista + outra.lista,
)

/** Preenche todo preço vazio: o principal onde ele mora e os adicionais. */
internal fun CardapioDaCasa.comTodosOsPrecos(): CardapioDaCasa {
    val etapaDe = etapas.associateBy { it.id }
    val itemDe = itens.associateBy { it.id }
    return copy(
        itens = itens.mapIndexed { i, it -> if (it.ondeFicaOPreco == OndeFicaOPreco.ITEM) it.copy(precoCents = 1_000L + i) else it },
        opcoes = opcoes.mapIndexed { i, o ->
            val etapa = etapaDe.getValue(o.etapaId)
            val onde = itemDe.getValue(etapa.itemId).ondeFicaOPreco
            when (etapa.tipo) {
                TipoEtapa.ESCOLHA -> o.copy(precoCents = o.precoCents ?: (300L + i))
                TipoEtapa.TAMANHO -> if (onde == OndeFicaOPreco.TAMANHO) o.copy(precoCents = 2_000L + i) else o
                TipoEtapa.SABORES -> if (onde != OndeFicaOPreco.SABORES) o else {
                    val tamanhos = etapas.filter { it.itemId == etapa.itemId }.filter { it.tipo == TipoEtapa.TAMANHO }.map { it.id }
                    o.copy(precoPorTamanho = opcoes.filter { it.etapaId in tamanhos }.withIndex().associate { (n, t) -> t.id to 3_000L + i + n * 1_000 })
                }
            }
        },
    )
}
